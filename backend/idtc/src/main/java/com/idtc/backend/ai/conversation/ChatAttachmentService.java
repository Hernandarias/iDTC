package com.idtc.backend.ai.conversation;

import com.idtc.backend.ai.access.port.SourceActorProvider;
import com.idtc.backend.ai.catalog.model.SourceArtifact;
import com.idtc.backend.ai.catalog.model.SourceRevision;
import com.idtc.backend.ai.catalog.model.SourceRevisionStatus;
import com.idtc.backend.ai.config.AiSettingsService;
import com.idtc.backend.ai.ingestion.AllowedAiFiles;
import com.idtc.backend.ai.ingestion.port.SourceContentTypeDetector;
import com.idtc.backend.ai.ingestion.port.SourceTextExtractor;
import com.idtc.backend.ai.model.AssistantImage;
import com.idtc.backend.ai.retrieval.model.AttachmentEvidence;
import com.idtc.backend.shared.api.ApiException;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.apache.tika.Tika;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class ChatAttachmentService {

    public static final int MAX_ATTACHMENT_CHARACTERS = 40000;
    private final JdbcTemplate jdbc;
    private final SourceActorProvider actors;
    private final SourceContentTypeDetector detector;
    private final SourceTextExtractor extractor;
    private final AiSettingsService settings;
    private final Tika imageDetector = new Tika();

    @Autowired
    public ChatAttachmentService(
        JdbcTemplate jdbc,
        SourceActorProvider actors,
        SourceContentTypeDetector detector,
        SourceTextExtractor extractor,
        AiSettingsService settings
    ) {
        this.jdbc = jdbc;
        this.actors = actors;
        this.detector = detector;
        this.extractor = extractor;
        this.settings = settings;
    }

    public ChatAttachmentService(
        JdbcTemplate jdbc,
        SourceActorProvider actors,
        SourceContentTypeDetector detector,
        SourceTextExtractor extractor
    ) {
        this(jdbc, actors, detector, extractor, null);
    }

    @Transactional
    public Attachment upload(UUID conversationId, MultipartFile file) {
        long ownerId = actors.currentActor().userId();
        lockOwner(conversationId, ownerId);
        long maxBytes;
        if (settings == null) {
            maxBytes = 5L * 1024 * 1024;
        } else {
            maxBytes = settings.maxAttachmentBytes();
        }
        int maxFiles;
        if (settings == null) {
            maxFiles = 10;
        } else {
            maxFiles = settings.maxAttachmentFiles();
        }
        if (file == null || file.isEmpty() || file.getSize() > maxBytes) {
            throw invalid("AI_ATTACHMENT_TOO_LARGE", "El archivo supera el límite del chat.");
        }
        List<long[]> usage = jdbc.query(
            "SELECT COUNT(*), COALESCE(SUM(size_bytes), 0)" +
                " FROM ai_chat_attachment WHERE conversation_id = ? AND owner_id = ?",
            (row, index) -> new long[] { row.getLong(1), row.getLong(2) },
            conversationId,
            ownerId
        );
        long[] totals = usage.getFirst();
        if (totals[0] >= maxFiles) {
            throw invalid("AI_ATTACHMENT_LIMIT", "Este chat alcanzó el máximo de archivos.");
        }
        if (file.getSize() > maxBytes - totals[1]) {
            throw invalid("AI_ATTACHMENT_TOO_LARGE", "Los archivos superan el tamaño total permitido.");
        }
        String name = file.getOriginalFilename();
        if (
            name == null ||
            name.isBlank() ||
            name.length() > 255 ||
            name.contains("/") ||
            name.contains("\\") ||
            name.indexOf('\u0000') >= 0
        ) {
            throw invalid("El nombre del archivo no es válido.");
        }
        try {
            byte[] bytes = file.getBytes();
            if (bytes.length == 0 || bytes.length > maxBytes - totals[1]) {
                throw invalid("AI_ATTACHMENT_TOO_LARGE", "Los archivos superan el tamaño total permitido.");
            }
            String extension = name.toLowerCase(Locale.ROOT);
            boolean image =
                extension.endsWith(".png") || extension.endsWith(".jpg") || extension.endsWith(".jpeg");
            String mime;
            try {
                if (image) {
                    mime = imageDetector.detect(bytes, name);
                } else {
                    mime = detector.detect(bytes, name);
                }
            } catch (IllegalArgumentException exception) {
                throw invalid("AI_ATTACHMENT_TYPE", "El contenido no corresponde a un formato admitido.");
            }
            if (!AllowedAiFiles.chat(name, mime)) {
                throw invalid(
                    "AI_ATTACHMENT_TYPE",
                    "Podés adjuntar archivos PDF, DOCX, TXT, MD, PNG o JPEG."
                );
            }
            UUID id = UUID.randomUUID();
            String checksum = checksum(bytes);
            Instant now = Instant.now();
            SourceRevision synthetic = new SourceRevision(
                id.toString(),
                conversationId.toString(),
                1,
                checksum,
                name,
                mime,
                bytes.length,
                SourceRevisionStatus.READY,
                null,
                null,
                null,
                true,
                now,
                now,
                now
            );
            String text;
            if (image) {
                text = null;
            } else {
                text = extractor
                    .extract(synthetic, new SourceArtifact(id.toString(), bytes))
                    .stream()
                    .map(part -> part.locator() + ": " + part.content())
                    .reduce((first, second) -> first + "\n" + second)
                    .orElse("");
            }
            if (!image && text.isBlank()) {
                throw invalid("AI_ATTACHMENT_EMPTY", "El archivo no contiene texto que pueda consultarse.");
            }
            boolean truncated = text != null && text.length() > MAX_ATTACHMENT_CHARACTERS;
            jdbc.update(
                "INSERT INTO ai_chat_attachment(id, conversation_id, owner_id, original_name," +
                    " detected_mime, size_bytes, checksum_sha256, content, extracted_text)" +
                    " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                id,
                conversationId,
                ownerId,
                name,
                mime,
                bytes.length,
                checksum,
                bytes,
                text
            );
            return new Attachment(id, name, mime, bytes.length, now, false, truncated);
        } catch (IOException exception) {
            throw invalid("AI_ATTACHMENT_PROCESSING", "No se pudo leer el archivo.");
        } catch (IllegalArgumentException exception) {
            throw invalid("AI_ATTACHMENT_PROCESSING", "El archivo no se pudo procesar.");
        }
    }

    public List<Attachment> list(UUID conversationId) {
        long ownerId = actors.currentActor().userId();
        requireOwner(conversationId, ownerId);
        return jdbc.query(
            "SELECT id, original_name, detected_mime, size_bytes, created_at," +
                " message_id IS NOT NULL, COALESCE(LENGTH(extracted_text), 0) > " +
                MAX_ATTACHMENT_CHARACTERS +
                " FROM ai_chat_attachment WHERE conversation_id = ? AND owner_id = ? ORDER BY created_at",
            (row, index) ->
                new Attachment(
                    row.getObject(1, UUID.class),
                    row.getString(2),
                    row.getString(3),
                    row.getLong(4),
                    row.getTimestamp(5).toInstant(),
                    row.getBoolean(6),
                    row.getBoolean(7)
                ),
            conversationId,
            ownerId
        );
    }

    public List<Attachment> forMessage(UUID messageId) {
        return jdbc.query(
            "SELECT id, original_name, detected_mime, size_bytes, created_at," +
                " COALESCE(LENGTH(extracted_text), 0) > " +
                MAX_ATTACHMENT_CHARACTERS +
                " FROM ai_chat_attachment WHERE message_id = ? ORDER BY created_at",
            (row, index) ->
                new Attachment(
                    row.getObject(1, UUID.class),
                    row.getString(2),
                    row.getString(3),
                    row.getLong(4),
                    row.getTimestamp(5).toInstant(),
                    true,
                    row.getBoolean(6)
                ),
            messageId
        );
    }

    public void delete(UUID conversationId, UUID attachmentId) {
        long ownerId = actors.currentActor().userId();
        requireOwner(conversationId, ownerId);
        if (
            jdbc.update(
                "DELETE FROM ai_chat_attachment WHERE id = ? AND conversation_id = ? AND owner_id = ?" +
                    " AND message_id IS NULL",
                attachmentId,
                conversationId,
                ownerId
            ) != 1
        ) {
            throw new ApiException(
                HttpStatus.CONFLICT,
                "AI_ATTACHMENT_NOT_REMOVABLE",
                "No se puede quitar un archivo que ya forma parte de un mensaje."
            );
        }
    }

    @Transactional
    public void attachToMessage(UUID conversationId, UUID messageId, long ownerId, List<UUID> ids) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        int maxFiles;
        if (settings == null) {
            maxFiles = 10;
        } else {
            maxFiles = settings.maxAttachmentFiles();
        }
        if (ids.size() > maxFiles || ids.stream().distinct().count() != ids.size()) {
            throw invalid("AI_ATTACHMENT_LIMIT", "El mensaje supera el máximo de archivos del chat.");
        }
        long maxBytes;
        if (settings == null) {
            maxBytes = 12L * 1024 * 1024;
        } else {
            maxBytes = settings.maxAttachmentBytes();
        }
        long selectedBytes = 0;
        for (UUID id : ids) {
            Long size = jdbc.query(
                "SELECT size_bytes FROM ai_chat_attachment WHERE id = ?" +
                    " AND conversation_id = ? AND owner_id = ?",
                row -> {
                    if (row.next()) {
                        return row.getLong(1);
                    } else {
                        return null;
                    }
                },
                id,
                conversationId,
                ownerId
            );
            if (size == null) {
                throw invalid("Uno de los archivos adjuntos no pertenece a este chat.");
            }
            selectedBytes += size;
        }
        if (selectedBytes > maxBytes) {
            throw invalid("AI_ATTACHMENT_TOO_LARGE", "Los archivos superan el tamaño total permitido.");
        }
        for (UUID id : ids.stream().distinct().toList()) {
            if (
                jdbc.update(
                    "UPDATE ai_chat_attachment SET message_id = ? WHERE id = ?" +
                        " AND conversation_id = ? AND owner_id = ?" +
                        " AND (message_id IS NULL OR message_id = ?)",
                    messageId,
                    id,
                    conversationId,
                    ownerId,
                    messageId
                ) != 1
            ) {
                throw invalid("Uno de los archivos adjuntos no pertenece a este chat o ya fue utilizado.");
            }
        }
    }

    public List<AttachmentEvidence> evidence(UUID conversationId, long ownerId) {
        requireOwner(conversationId, ownerId);
        return jdbc.query(
            "SELECT id, original_name, detected_mime, extracted_text FROM ai_chat_attachment" +
                " WHERE conversation_id = ? AND owner_id = ? AND message_id IS NOT NULL" +
                " ORDER BY created_at DESC LIMIT 10",
            (row, index) -> {
                String attachmentKind;
                if (row.getString(3).startsWith("image/")) {
                    attachmentKind = "imagen";
                } else {
                    attachmentKind = "archivo adjunto";
                }
                String attachmentText;
                if (row.getString(4) == null) {
                    attachmentText = "Imagen adjunta; analizá su contenido visual.";
                } else {
                    attachmentText = row.getString(4);
                }
                return new AttachmentEvidence(
                    row.getObject(1, UUID.class).toString(),
                    row.getString(2),
                    attachmentKind,
                    attachmentText
                );
            },
            conversationId,
            ownerId
        );
    }

    public List<AssistantImage> images(UUID conversationId, long ownerId) {
        requireOwner(conversationId, ownerId);
        return jdbc.query(
            "SELECT original_name, detected_mime, content FROM ai_chat_attachment" +
                " WHERE conversation_id = ? AND owner_id = ?" +
                " AND message_id IS NOT NULL" +
                " AND detected_mime IN ('image/png', 'image/jpeg') ORDER BY created_at",
            (row, index) -> new AssistantImage(row.getString(1), row.getString(2), row.getBytes(3)),
            conversationId,
            ownerId
        );
    }

    private void requireOwner(UUID conversationId, long ownerId) {
        Integer count = jdbc.queryForObject(
            "SELECT COUNT(*) FROM ai_conversation WHERE id = ?" + " AND owner_id = ? AND status = 'ACTIVE'",
            Integer.class,
            conversationId,
            ownerId
        );
        if (count == null || count != 1) {
            throw new ApiException(
                HttpStatus.NOT_FOUND,
                "AI_CONVERSATION_NOT_FOUND",
                "No se encontró la conversación."
            );
        }
    }

    private String checksum(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 no está disponible.", exception);
        }
    }

    private ApiException invalid(String message) {
        return invalid("AI_ATTACHMENT_INVALID", message);
    }

    private void lockOwner(UUID conversationId, long ownerId) {
        List<UUID> owned = jdbc.query(
            "SELECT id FROM ai_conversation WHERE id = ?" +
                " AND owner_id = ? AND status = 'ACTIVE' FOR UPDATE",
            (row, index) -> row.getObject(1, UUID.class),
            conversationId,
            ownerId
        );
        if (owned.isEmpty()) {
            throw new ApiException(
                HttpStatus.NOT_FOUND,
                "AI_CONVERSATION_NOT_FOUND",
                "No se encontró la conversación."
            );
        }
    }

    private ApiException invalid(String code, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, code, message);
    }

    public record Attachment(
        UUID id,
        String name,
        String mime,
        long sizeBytes,
        Instant createdAt,
        boolean attached,
        boolean truncated
    ) {
        public Attachment(
            UUID id,
            String name,
            String mime,
            long sizeBytes,
            Instant createdAt,
            boolean attached
        ) {
            this(id, name, mime, sizeBytes, createdAt, attached, false);
        }
    }
}
