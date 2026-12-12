package com.idtc.backend.semantic.storage;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

//comprueba un repositorio cerrado antes de que RDF4J lo abra;
//los índices escritos con el orden de bits incorrecto requieren recuperar su mapa de asignación;
//no depende de RDF4J para poder ejecutarse antes de iniciar el servidor;
public final class NativeStoreIntegrityCheck {

    private NativeStoreIntegrityCheck() {}

    public static void main(String[] args) throws IOException {
        if (args.length == 3 && args[0].equals("--repair-allocation-copy")) {
            copyWithRebuiltAllocation(Path.of(args[1]), Path.of(args[2]));
            System.out.println(
                "Allocation maps rebuilt in NEW COPY. Original unchanged; validate the copy before activation."
            );
            return;
        }
        if (args.length != 1) {
            throw new IllegalArgumentException("Usage: NativeStoreIntegrityCheck <offline RDF directory>");
        }
        verifyDirectory(Path.of(args[0]));
        System.out.println("NativeStore structural/allocation preflight passed (no files modified).");
    }

    public static void verifyDirectory(Path directory) throws IOException {
        if (!Files.exists(directory)) {
            return;
        }
        try (var paths = Files.walk(directory)) {
            for (Path index : paths
                .filter(path -> path.getFileName().toString().matches("triples-[spoc]{4}\\.dat"))
                .toList()) {
                verifyIndex(index, true, false);
            }
        }
    }

    //requiere un repositorio cerrado; reconstruye la metadata de asignación en otra copia sin reparar árboles corruptos;
    public static void copyWithRebuiltAllocation(Path source, Path destination) throws IOException {
        source = source.toRealPath();
        destination = destination.toAbsolutePath().normalize();
        destination = destination.getParent().toRealPath().resolve(destination.getFileName());
        if (!Files.isDirectory(source) || Files.exists(destination) || destination.startsWith(source)) {
            throw new IOException("Destination must be a new directory outside the offline source");
        }
        //el daño estructural o una transacción inconclusa impiden preparar una copia de recuperación;
        try (var paths = Files.walk(source)) {
            for (Path path : paths.toList()) {
                if (Files.isSymbolicLink(path)) {
                    throw new IOException("Symlinks are not supported in an offline recovery copy");
                }
                if (path.getFileName().toString().matches("triples-[spoc]{4}\\.dat")) {
                    verifyIndex(path, false, true);
                }
            }
        }
        Files.createDirectories(destination);
        try (var paths = Files.walk(source)) {
            for (Path path : paths.toList()) {
                Path target = destination.resolve(source.relativize(path));
                if (Files.isDirectory(path)) {
                    Files.createDirectories(target);
                } else {
                    Files.copy(path, target, StandardCopyOption.COPY_ATTRIBUTES);
                }
            }
        }
        try (var paths = Files.walk(destination)) {
            for (Path index : paths
                .filter(path -> path.getFileName().toString().matches("triples-[spoc]{4}\\.dat"))
                .toList()) {
                Set<Integer> blocks = verifyIndex(index, false, true);
                int max = blocks.stream().mapToInt(Integer::intValue).max().orElse(0);
                byte[] bitmap = new byte[4 + max / 8 + 1];
                bitmap[0] = 'a';
                bitmap[1] = 'n';
                bitmap[2] = 'f';
                bitmap[3] = 1;
                for (int block : blocks) {
                    bitmap[4 + block / 8] |= (byte) (0x80 >>> (block % 8));
                }
                Files.write(
                    index.resolveSibling(index.getFileName().toString().replace(".dat", ".alloc")),
                    bitmap
                );
            }
        }
        verifyDirectory(destination);
    }

    private static Set<Integer> verifyIndex(
        Path path,
        boolean checkAllocation,
        boolean requireCommitted
    ) throws IOException {
        String sequence = path.getFileName().toString().substring(8, 12);
        if (sequence.chars().distinct().count() != 4) {
            throw invalid(path, "invalid index order");
        }
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ)) {
            if (channel.size() == 0) {
                return Set.of();
            }
            ByteBuffer header = read(channel, 0, 16);
            if (header.get() != 'b' || header.get() != 't' || header.get() != 'f' || header.get() != 1) {
                throw invalid(path, "unsupported index header");
            }
            int blockSize = header.getInt();
            int valueSize = header.getInt();
            int root = header.getInt();
            if (blockSize < 29 || blockSize > 1024 * 1024 || valueSize != 17 || root < 0) {
                throw invalid(path, "invalid index parameters");
            }
            var traversal = new Traversal(path, channel, blockSize, sequence, requireCommitted);
            if (root != 0) {
                traversal.visit(root, 0);
            }
            if (!checkAllocation) {
                return traversal.visited;
            }
            Path allocation = path.resolveSibling(path.getFileName().toString().replace(".dat", ".alloc"));
            if (!Files.exists(allocation) || Files.size(allocation) == 0) {
                return traversal.visited;
            }
            byte[] bytes = Files.readAllBytes(allocation);
            if (bytes.length < 4 || bytes[0] != 'a' || bytes[1] != 'n' || bytes[2] != 'f' || bytes[3] != 1) {
                throw invalid(allocation, "unsupported allocation header");
            }
            for (int node : traversal.visited) {
                int offset = 4 + node / 8;
                if (offset >= bytes.length || (bytes[offset] & (0x80 >>> (node % 8))) == 0) {
                    throw invalid(
                        allocation,
                        "live block " + node + " marked free (RDF4J 5.3.2 allocation defect)"
                    );
                }
            }
            return traversal.visited;
        }
    }

    private static final class Traversal {

        final Path path;
        final FileChannel channel;
        final int blockSize;
        final String sequence;
        final boolean requireCommitted;
        final Set<Integer> visited = new HashSet<>();
        byte[] previous;

        Traversal(Path path, FileChannel channel, int blockSize, String sequence, boolean requireCommitted) {
            this.path = path;
            this.channel = channel;
            this.blockSize = blockSize;
            this.sequence = sequence;
            this.requireCommitted = requireCommitted;
        }

        void visit(int id, int depth) throws IOException {
            if (id <= 0 || depth > 64 || !visited.add(id)) {
                throw invalid(path, "invalid/repeated block " + id);
            }
            int maxValues = (blockSize - 8) / 21;
            ByteBuffer node = read(channel, (long) id * blockSize, 8 + maxValues * 21);
            int count = node.getInt(0);
            if (count < 0 || count > maxValues) {
                throw invalid(path, "invalid block size at " + id);
            }
            boolean leaf = node.getInt(4) == 0;
            for (int i = 0; i <= count; i++) {
                int child = node.getInt(4 + i * 21);
                if ((leaf && child != 0) || (!leaf && child == 0)) {
                    throw invalid(path, "mixed child pointers at " + id);
                }
                if (child != 0) {
                    visit(child, depth + 1);
                }
                if (i < count) {
                    byte[] value = Arrays.copyOfRange(node.array(), 8 + i * 21, 25 + i * 21);
                    if (requireCommitted && (value[16] & 14) != 0) {
                        throw invalid(path, "uncommitted transaction flags");
                    }
                    if (previous != null && compare(previous, value) >= 0) {
                        throw invalid(path, "unordered/duplicate records at block " + id);
                    }
                    previous = value;
                }
            }
        }

        int compare(byte[] a, byte[] b) {
            for (char field : sequence.toCharArray()) {
                int offset = "spoc".indexOf(field) * 4;
                int comparison = Arrays.compareUnsigned(a, offset, offset + 4, b, offset, offset + 4);
                if (comparison != 0) {
                    return comparison;
                }
            }
            return 0;
        }
    }

    private static ByteBuffer read(FileChannel channel, long offset, int size) throws IOException {
        if (offset < 0 || offset + size > channel.size()) {
            throw new IOException("Truncated NativeStore index at byte " + offset);
        }
        ByteBuffer buffer = ByteBuffer.allocate(size);
        while (buffer.hasRemaining()) {
            int count = channel.read(buffer, offset + buffer.position());
            if (count <= 0) {
                throw new IOException("Cannot read NativeStore index at byte " + offset);
            }
        }
        return buffer.flip();
    }

    private static IOException invalid(Path path, String reason) {
        return new IOException(
            "Unsafe NativeStore: " +
                path +
                ": " +
                reason +
                ". Startup blocked before writes. Preserve the offline store and rebuild/restore into a new directory;" +
                " upgrading RDF4J alone does not repair existing damage."
        );
    }
}
