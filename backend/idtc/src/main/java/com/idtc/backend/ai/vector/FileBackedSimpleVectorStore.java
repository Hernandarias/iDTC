package com.idtc.backend.ai.vector;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.UUID;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.ai.vectorstore.filter.Filter;

public class FileBackedSimpleVectorStore {

    private final SimpleVectorStore delegate;
    private final Path file;

    public FileBackedSimpleVectorStore(EmbeddingModel embeddingModel, Path file) {
        this.delegate = SimpleVectorStore.builder(embeddingModel).build();
        this.file = file.toAbsolutePath().normalize();
        try {
            Files.createDirectories(this.file.getParent());
            if (Files.exists(this.file)) {
                delegate.load(this.file.toFile());
            }
        } catch (IOException | RuntimeException exception) {
            throw new IllegalStateException(
                "No se pudo abrir el índice vectorial local en " + this.file,
                exception
            );
        }
    }

    public synchronized void add(List<Document> documents) {
        delegate.add(documents);
        save();
    }

    public synchronized void delete(Filter.Expression filter) {
        delegate.delete(filter);
        save();
    }

    public synchronized List<Document> search(SearchRequest request) {
        return delegate.similaritySearch(request);
    }

    private void save() {
        Path temporary = file.resolveSibling(file.getFileName() + "." + UUID.randomUUID() + ".tmp");
        try {
            delegate.save(temporary.toFile());
            try {
                Files.move(
                    temporary,
                    file,
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING
                );
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | RuntimeException exception) {
            throw new IllegalStateException(
                "No se pudo guardar el índice vectorial local en " + file,
                exception
            );
        } finally {
            try {
                Files.deleteIfExists(temporary);
            } catch (IOException ignored) {
                //se conserva el índice anterior si el archivo temporal no pudo borrarse
            }
        }
    }
}
