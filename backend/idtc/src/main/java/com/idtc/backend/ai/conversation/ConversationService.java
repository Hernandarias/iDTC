package com.idtc.backend.ai.conversation;

import com.idtc.backend.ai.academic.model.AcademicContextRequest;
import com.idtc.backend.ai.academic.port.AcademicContextReader;
import com.idtc.backend.ai.access.model.SourceActor;
import com.idtc.backend.ai.access.model.SourceActorRole;
import com.idtc.backend.ai.access.port.AcademicAccessPolicy;
import com.idtc.backend.ai.access.port.SourceActorProvider;
import com.idtc.backend.ai.dto.AssistantAcademicContextRequest;
import com.idtc.backend.ai.prompt.PromptMode;
import com.idtc.backend.ai.retrieval.model.ConversationMessage;
import com.idtc.backend.ai.retrieval.model.ConversationRole;
import com.idtc.backend.ai.retrieval.model.RagAccessException;
import com.idtc.backend.ai.retrieval.model.RagAnswer;
import com.idtc.backend.ai.retrieval.model.RagCitation;
import com.idtc.backend.ai.retrieval.model.RagQuery;
import com.idtc.backend.ai.retrieval.service.AuthorizedRagService;
import com.idtc.backend.shared.api.ApiException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Service
public class ConversationService {

    private static final Logger LOGGER = LoggerFactory.getLogger(ConversationService.class);
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final ObjectMapper json;
    private final SourceActorProvider actors;
    private final AcademicAccessPolicy access;
    private final AcademicContextReader academicReader;
    private final ObjectProvider<AuthorizedRagService> rag;
    private final ConversationSummarizer summarizer;
    private final ChatAttachmentService attachments;
    private final boolean aiEnabled;
    private final int maxMessageCharacters;

    public ConversationService(
        JdbcTemplate jdbc,
        PlatformTransactionManager transactionManager,
        ObjectMapper json,
        SourceActorProvider actors,
        AcademicAccessPolicy access,
        AcademicContextReader academicReader,
        ObjectProvider<AuthorizedRagService> rag,
        ConversationSummarizer summarizer,
        ChatAttachmentService attachments,
        @Value("${app.ai.enabled:false}") boolean aiEnabled,
        @Value("${app.ai.assistant.max-message-characters:200000}") int maxMessageCharacters
    ) {
        this.jdbc = jdbc;
        this.transactions = new TransactionTemplate(transactionManager);
        this.json = json;
        this.actors = actors;
        this.access = access;
        this.academicReader = academicReader;
        this.rag = rag;
        this.summarizer = summarizer;
        this.attachments = attachments;
        this.aiEnabled = aiEnabled;
        this.maxMessageCharacters = maxMessageCharacters;
    }

    public List<Conversation> list(PromptMode mode, String resourceId) {
        SourceActor actor = teacher();
        String sql = conversationSelect() + " WHERE c.owner_id = ? AND c.status = 'ACTIVE'";
        List<Object> parameters = new ArrayList<>();
        parameters.add(actor.userId());
        if (mode != null) {
            sql += " AND mode = ?";
            parameters.add(mode.name());
        }
        if (resourceId != null) {
            sql += " AND resource_id = ?";
            parameters.add(resourceId);
        }
        sql +=
            " ORDER BY COALESCE((SELECT MAX(m.created_at) FROM ai_message m WHERE m.conversation_id = c.id), c.created_at) DESC, c.id DESC";
        return jdbc
            .query(sql, this::mapConversation, parameters.toArray())
            .stream()
            .map(item -> withResourceLabel(item, actor))
            .toList();
    }

    public Conversation create(
        PromptMode mode,
        AssistantAcademicContextRequest suppliedContext,
        String title
    ) {
        SourceActor actor = teacher();
        if (mode == null || mode == PromptMode.COMMON || mode == PromptMode.APPLICATION) {
            throw invalid("Seleccioná una modalidad de chat.");
        }
        AcademicContextRequest context;
        if (suppliedContext == null) {
            context = null;
        } else {
            context = suppliedContext.toDomain();
        }
        requireModeContext(mode, context);
        authorize(actor, context);
        String resourceLabel;
        if (context == null) {
            resourceLabel = null;
        } else {
            resourceLabel = academicReader
                .read(context)
                .documents()
                .stream()
                .filter(document -> document.primary())
                .findFirst()
                .map(document -> document.title())
                .orElse(null);
        }
        String safeTitle;
        if (title == null || title.isBlank()) {
            safeTitle = "Nuevo chat";
        } else {
            safeTitle = title.trim();
        }
        if (safeTitle.length() > 255) {
            throw invalid("El título es demasiado largo.");
        }
        UUID id = UUID.randomUUID();
        String contextJson;
        if (context == null) {
            contextJson = null;
        } else {
            contextJson = encode(context);
        }
        jdbc.update(
            "INSERT INTO ai_conversation(id, owner_id, mode, resource_id, resource_label," +
                " academic_context_json, title, status) VALUES (?, ?, ?, ?, ?, ?, ?, 'ACTIVE')",
            id,
            actor.userId(),
            mode.name(),
            resourceId(context),
            resourceLabel,
            contextJson,
            safeTitle
        );
        return conversation(id);
    }

    private String conversationSelect() {
        return "SELECT c.*, (SELECT MAX(m.created_at) FROM ai_message m WHERE m.conversation_id = c.id) AS last_message_at FROM ai_conversation c";
    }

    public Conversation conversation(UUID id) {
        long ownerId = teacher().userId();
        List<Conversation> matches = jdbc.query(
            conversationSelect() + " WHERE c.id = ? AND c.owner_id = ? AND c.status = 'ACTIVE'",
            this::mapConversation,
            id,
            ownerId
        );
        if (matches.isEmpty()) {
            throw missing();
        }
        return withResourceLabel(matches.getFirst(), actors.currentActor());
    }

    private Conversation withResourceLabel(Conversation conversation, SourceActor actor) {
        if (conversation.resourceLabel() != null || conversation.academicContextJson() == null) {
            return conversation;
        }
        try {
            AcademicContextRequest context = decode(conversation.academicContextJson());
            authorize(actor, context);
            String label = academicReader
                .read(context)
                .documents()
                .stream()
                .filter(document -> document.primary())
                .findFirst()
                .map(document -> document.title())
                .orElse(null);
            if (label == null || label.isBlank()) {
                return conversation;
            }
            jdbc.update(
                "UPDATE ai_conversation SET resource_label = ? WHERE id = ? AND resource_label IS NULL",
                label,
                conversation.id()
            );
            return new Conversation(
                conversation.id(),
                conversation.mode(),
                conversation.resourceId(),
                label,
                conversation.academicContextJson(),
                conversation.title(),
                conversation.createdAt(),
                conversation.updatedAt(),
                conversation.lastMessageAt()
            );
        } catch (RuntimeException exception) {
            LOGGER.debug(
                "No se pudo recuperar el nombre del recurso para la conversación {}",
                conversation.id(),
                exception
            );
            return conversation;
        }
    }

    public ConversationDetail detail(UUID id) {
        Conversation conversation = conversation(id);
        return new ConversationDetail(conversation, messages(id));
    }

    public Conversation rename(UUID id, String title) {
        conversation(id);
        if (title == null || title.isBlank() || title.length() > 255) {
            throw invalid("El título no es válido.");
        }
        jdbc.update(
            "UPDATE ai_conversation SET title = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ?",
            title.trim(),
            id
        );
        return conversation(id);
    }

    public void delete(UUID id) {
        conversation(id);
        jdbc.update("DELETE FROM ai_conversation WHERE id = ?", id);
    }

    public Message send(
        UUID conversationId,
        String content,
        String idempotencyKey,
        List<UUID> attachmentIds
    ) {
        return send(conversationId, content, idempotencyKey, attachmentIds, null);
    }

    public Message send(
        UUID conversationId,
        String content,
        String idempotencyKey,
        List<UUID> attachmentIds,
        String interventionLabel
    ) {
        Conversation conversation = conversation(conversationId);
        if (
            interventionLabel != null &&
            (conversation.mode() != PromptMode.DEVELOPMENT ||
                interventionLabel.isBlank() ||
                interventionLabel.length() > 500)
        ) {
            throw invalid("La presentación de la consulta no es válida.");
        }
        if (!aiEnabled || rag.getIfAvailable() == null) {
            throw new ApiException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "AI_DISABLED",
                "La asistencia inteligente no está disponible."
            );
        }
        if (
            content == null ||
            content.isBlank() ||
            content.length() > maxMessageCharacters ||
            idempotencyKey == null ||
            idempotencyKey.isBlank() ||
            idempotencyKey.length() > 64
        ) {
            throw invalid("El mensaje o la clave de reintento no son válidos.");
        }
        AcademicContextRequest context = decode(conversation.academicContextJson());
        authorize(teacher(), context);

        Claim claim = transactions.execute(status ->
            claim(conversationId, content.trim(), idempotencyKey, attachmentIds, interventionLabel)
        );
        if (claim == null) {
            throw new IllegalStateException("No se pudo registrar el mensaje.");
        }
        if (claim.completedMessageId() != null) {
            return message(claim.completedMessageId());
        }
        if (!claim.created()) {
            throw new ApiException(
                HttpStatus.CONFLICT,
                "AI_MESSAGE_IN_PROGRESS",
                "Este mensaje todavía se está procesando."
            );
        }
        try {
            attachments.attachToMessage(
                conversationId,
                claim.userMessageId(),
                teacher().userId(),
                attachmentIds
            );
            Set<String> allowedSources = rag.getObject().authorizedSourceIds(context);
            if (allowedSources == null) {
                allowedSources = Set.of();
            }
            ConversationSummarizer.Summary summary;
            if (conversationHasUnsafeCitations(conversationId, allowedSources)) {
                summary = new ConversationSummarizer.Summary(0, "");
            } else {
                try {
                    summary = summarizer.refreshIfNeeded(conversationId);
                } catch (RuntimeException exception) {
                    LOGGER.warn(
                        "No se pudo actualizar el resumen de la conversación {}",
                        conversationId,
                        exception
                    );
                    summary = summarizer.current(conversationId);
                }
            }
            List<ConversationMessage> history = recentHistory(
                conversationId,
                claim.userMessageId(),
                summary.upToSequence(),
                allowedSources
            );
            RagAnswer answer = rag
                .getObject()
                .query(
                    new RagQuery(
                        content.trim(),
                        history,
                        context,
                        conversation.mode(),
                        summary.text(),
                        attachments.evidence(conversationId, teacher().userId()),
                        attachments.images(conversationId, teacher().userId())
                    )
                );
            return transactions.execute(status -> complete(conversationId, claim.userMessageId(), answer));
        } catch (RagAccessException exception) {
            fail(claim.userMessageId());
            throw new ApiException(
                HttpStatus.FORBIDDEN,
                "AI_ASSISTANT_ACCESS_DENIED",
                "Ya no tenés acceso a este recurso académico."
            );
        } catch (ApiException exception) {
            fail(claim.userMessageId());
            throw exception;
        } catch (ResourceAccessException exception) {
            LOGGER.warn(
                "Tiempo de espera agotado al consultar IA para la conversación {}",
                conversationId,
                exception
            );
            fail(claim.userMessageId());
            throw new ApiException(
                HttpStatus.GATEWAY_TIMEOUT,
                "AI_PROVIDER_TIMEOUT",
                "El proveedor tardó demasiado en responder. Intentá de nuevo."
            );
        } catch (RestClientResponseException exception) {
            String providerDetail = exception.getResponseBodyAsString().replaceAll("[\\r\\n\\t]+", " ");
            String retryAfterHeader;
            if (exception.getResponseHeaders() == null) {
                retryAfterHeader = "";
            } else {
                retryAfterHeader = exception.getResponseHeaders().getFirst("Retry-After");
            }
            LOGGER.warn(
                "El proveedor de IA respondió HTTP {} para la conversación {}. " +
                    "Retry-After: {}. Detalle: {}",
                exception.getStatusCode().value(),
                conversationId,
                retryAfterHeader,
                providerDetail.substring(0, Math.min(700, providerDetail.length()))
            );
            fail(claim.userMessageId());
            if (exception.getStatusCode().value() == 429) {
                throw new ApiException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "AI_PROVIDER_QUOTA",
                    "Se alcanzó el límite del proveedor. Intentá más tarde."
                );
            }
            throw new ApiException(
                HttpStatus.BAD_GATEWAY,
                "AI_PROVIDER_UNAVAILABLE",
                "El proveedor de IA no pudo completar la respuesta."
            );
        } catch (RuntimeException exception) {
            LOGGER.error(
                "Error al generar respuesta de IA para la conversación {}",
                conversationId,
                exception
            );
            fail(claim.userMessageId());
            throw new ApiException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "AI_PROVIDER_UNAVAILABLE",
                "La asistencia inteligente no respondió. Intentá nuevamente."
            );
        }
    }

    private Claim claim(
        UUID conversationId,
        String content,
        String idempotencyKey,
        List<UUID> attachmentIds,
        String interventionLabel
    ) {
        List<UUID> owned = jdbc.query(
            "SELECT id FROM ai_conversation" +
                " WHERE id = ? AND owner_id = ? AND status = 'ACTIVE' FOR UPDATE",
            (row, index) -> row.getObject(1, UUID.class),
            conversationId,
            teacher().userId()
        );
        if (owned.isEmpty()) {
            throw missing();
        }
        List<ExistingUser> existing = jdbc.query(
            "SELECT id, status, content, display_content FROM ai_message WHERE conversation_id = ?" +
                " AND role = 'USER' AND idempotency_key = ?",
            (row, index) ->
                new ExistingUser(
                    row.getObject(1, UUID.class),
                    row.getString(2),
                    row.getString(3),
                    row.getString(4)
                ),
            conversationId,
            idempotencyKey
        );
        if (!existing.isEmpty()) {
            ExistingUser previous = existing.getFirst();
            if (
                !previous.content().equals(content) ||
                !Objects.equals(previous.displayContent(), interventionLabel)
            ) {
                throw invalid("La clave de reintento ya se usó para otro mensaje.");
            }
            UUID userId = previous.id();
            List<UUID> attached = jdbc.query(
                "SELECT id FROM ai_chat_attachment WHERE message_id = ?",
                (row, index) -> row.getObject(1, UUID.class),
                userId
            );
            List<UUID> responses = jdbc.query(
                "SELECT id FROM ai_message WHERE reply_to_id = ?" +
                    " AND role = 'ASSISTANT' AND status = 'COMPLETED'",
                (row, index) -> row.getObject(1, UUID.class),
                userId
            );
            if (!responses.isEmpty()) {
                requireSameAttachments(attached, attachmentIds);
                return new Claim(userId, responses.getFirst(), false);
            }
            if ("FAILED".equals(previous.status())) {
                if (!attached.isEmpty()) {
                    requireSameAttachments(attached, attachmentIds);
                }
                jdbc.update("UPDATE ai_message SET status = 'PENDING' WHERE id = ?", userId);
                return new Claim(userId, null, true);
            }
            return new Claim(userId, null, false);
        }
        Integer pending = jdbc.queryForObject(
            "SELECT COUNT(*) FROM ai_message" +
                " WHERE conversation_id = ? AND role = 'USER' AND status = 'PENDING'",
            Integer.class,
            conversationId
        );
        if (pending != null && pending > 0) {
            throw new ApiException(
                HttpStatus.CONFLICT,
                "AI_MESSAGE_IN_PROGRESS",
                "Esperá a que termine la respuesta anterior."
            );
        }
        Integer sequence = jdbc.queryForObject(
            "SELECT COALESCE(MAX(sequence_number), 0) + 1" + " FROM ai_message WHERE conversation_id = ?",
            Integer.class,
            conversationId
        );
        UUID userId = UUID.randomUUID();
        jdbc.update(
            "INSERT INTO ai_message(id, conversation_id, sequence_number, role, content, status, idempotency_key, display_content)" +
                " VALUES (?, ?, ?, 'USER', ?, 'PENDING', ?, ?)",
            userId,
            conversationId,
            sequence,
            content,
            idempotencyKey,
            interventionLabel
        );
        jdbc.update("UPDATE ai_conversation SET updated_at = CURRENT_TIMESTAMP WHERE id = ?", conversationId);
        String title;
        if (interventionLabel == null) {
            title = content;
        } else {
            title = interventionLabel;
        }
        jdbc.update(
            "UPDATE ai_conversation SET title = ? WHERE id = ? AND title = 'Nuevo chat'",
            title.substring(0, Math.min(title.length(), 80)),
            conversationId
        );
        return new Claim(userId, null, true);
    }

    private void requireSameAttachments(List<UUID> attached, List<UUID> requested) {
        Set<UUID> wanted;
        if (requested == null) {
            wanted = Set.of();
        } else {
            wanted = new HashSet<>(requested);
        }
        if (!new HashSet<>(attached).equals(wanted)) {
            throw invalid("La clave de reintento ya se usó con otros archivos adjuntos.");
        }
    }

    private Message complete(UUID conversationId, UUID userId, RagAnswer answer) {
        Integer sequence = jdbc.queryForObject(
            "SELECT COALESCE(MAX(sequence_number), 0) + 1" + " FROM ai_message WHERE conversation_id = ?",
            Integer.class,
            conversationId
        );
        UUID assistantId = UUID.randomUUID();
        jdbc.update(
            "INSERT INTO ai_message(id, conversation_id, sequence_number, role, content, status," +
                " model, prompt_version_id, reply_to_id)" +
                " VALUES (?, ?, ?, 'ASSISTANT', ?, 'COMPLETED', ?, ?, ?)",
            assistantId,
            conversationId,
            sequence,
            answer.answer(),
            answer.model(),
            answer.promptVersionId(),
            userId
        );
        for (RagCitation citation : answer.citations()) {
            jdbc.update(
                "INSERT INTO ai_message_citation(id, message_id, citation_type, source_id," +
                    " revision_id, locator, visible_label, reference) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                UUID.randomUUID(),
                assistantId,
                citation.type(),
                citation.sourceId(),
                citation.revisionId(),
                citation.locator(),
                citation.sourceName(),
                citation.reference()
            );
        }
        jdbc.update("UPDATE ai_message SET status = 'COMPLETED' WHERE id = ?", userId);
        jdbc.update("UPDATE ai_conversation SET updated_at = CURRENT_TIMESTAMP WHERE id = ?", conversationId);
        return message(assistantId);
    }

    private void fail(UUID userId) {
        jdbc.update("UPDATE ai_message SET status = 'FAILED' WHERE id = ? AND status = 'PENDING'", userId);
    }

    private List<ConversationMessage> recentHistory(
        UUID conversationId,
        UUID currentUserId,
        int afterSequence,
        Set<String> allowedSources
    ) {
        List<HistoricalMessage> messages = jdbc.query(
            "SELECT id, role, content FROM ai_message WHERE conversation_id = ?" +
                " AND id <> ? AND status = 'COMPLETED' AND sequence_number > ?" +
                " ORDER BY sequence_number DESC",
            (row, index) ->
                new HistoricalMessage(
                    row.getObject(1, UUID.class),
                    ConversationRole.valueOf(row.getString(2)),
                    row.getString(3)
                ),
            conversationId,
            currentUserId,
            afterSequence
        );
        return messages
            .reversed()
            .stream()
            .filter(
                message ->
                    message.role() != ConversationRole.ASSISTANT ||
                    !hasUnsafeCitations(message.id(), allowedSources)
            )
            .map(message -> new ConversationMessage(message.role(), message.content()))
            .toList();
    }

    private boolean conversationHasUnsafeCitations(UUID conversationId, Set<String> allowedSources) {
        List<String> sourceIds = jdbc.query(
            "SELECT c.source_id FROM ai_message_citation c" +
                " JOIN ai_message m ON m.id = c.message_id" +
                " WHERE m.conversation_id = ? AND m.role = 'ASSISTANT'" +
                " AND c.citation_type IN ('SYSTEM_DOCUMENT', 'PROGRAM_DOCUMENT')",
            (row, index) -> row.getString(1),
            conversationId
        );
        return sourceIds.stream().anyMatch(id -> id == null || !allowedSources.contains(id));
    }

    private boolean hasUnsafeCitations(UUID messageId, Set<String> allowedSources) {
        List<String> sourceIds = jdbc.query(
            "SELECT source_id FROM ai_message_citation" +
                " WHERE message_id = ? AND citation_type IN ('SYSTEM_DOCUMENT', 'PROGRAM_DOCUMENT')",
            (row, index) -> row.getString(1),
            messageId
        );
        return sourceIds.stream().anyMatch(id -> id == null || !allowedSources.contains(id));
    }

    private List<Message> messages(UUID conversationId) {
        return jdbc
            .query(
                "SELECT * FROM ai_message WHERE conversation_id = ? ORDER BY sequence_number",
                this::mapMessage,
                conversationId
            )
            .stream()
            .map(item -> item.withEvidence(citations(item.id()), attachments.forMessage(item.id())))
            .toList();
    }

    private Message message(UUID id) {
        List<Message> found = jdbc.query("SELECT * FROM ai_message WHERE id = ?", this::mapMessage, id);
        if (found.isEmpty()) {
            throw missing();
        }
        return found.getFirst().withEvidence(citations(id), attachments.forMessage(id));
    }

    private List<Citation> citations(UUID messageId) {
        return jdbc.query(
            "SELECT reference, citation_type, source_id, revision_id, locator, visible_label" +
                " FROM ai_message_citation WHERE message_id = ? ORDER BY reference",
            (row, index) ->
                new Citation(
                    row.getString(1),
                    row.getString(2),
                    row.getString(3),
                    row.getString(4),
                    row.getString(5),
                    row.getString(6)
                ),
            messageId
        );
    }

    private Conversation mapConversation(ResultSet row, int index) throws SQLException {
        Instant lastMessageAt;
        if (row.getTimestamp("last_message_at") == null) {
            lastMessageAt = null;
        } else {
            lastMessageAt = row.getTimestamp("last_message_at").toInstant();
        }
        return new Conversation(
            row.getObject("id", UUID.class),
            PromptMode.valueOf(row.getString("mode")),
            row.getString("resource_id"),
            row.getString("resource_label"),
            row.getString("academic_context_json"),
            row.getString("title"),
            row.getTimestamp("created_at").toInstant(),
            row.getTimestamp("updated_at").toInstant(),
            lastMessageAt
        );
    }

    private Message mapMessage(ResultSet row, int index) throws SQLException {
        return new Message(
            row.getObject("id", UUID.class),
            row.getInt("sequence_number"),
            row.getString("role"),
            row.getString("content"),
            row.getString("status"),
            row.getString("model"),
            row.getTimestamp("created_at").toInstant(),
            List.of(),
            List.of(),
            row.getString("display_content")
        );
    }

    private void requireModeContext(PromptMode mode, AcademicContextRequest context) {
        boolean matches = switch (mode) {
            case GENERAL -> context == null;
            case PROGRAM -> context != null && context.type().name().equals("PROGRAM");
            case PLANNING -> context != null &&
                (context.type().name().equals("PLANNING") ||
                    context.type().name().equals("PLANNING_REVISION"));
            case DEVELOPMENT -> context != null && context.type().name().equals("DEVELOPMENT");
            case COMMON, APPLICATION -> false;
        };
        if (!matches) {
            throw invalid("El contexto no corresponde a la modalidad del chat.");
        }
    }

    private void authorize(SourceActor actor, AcademicContextRequest context) {
        if (context == null) {
            return;
        }
        boolean allowed = switch (context.type()) {
            case PROGRAM -> access.canConsultProgram(actor, context.programId());
            case DEVELOPMENT -> access.canConsultDevelopment(actor, context.developmentId());
            case PLANNING, PLANNING_REVISION -> access.canConsultPlanning(
                actor,
                academicReader.resolvePlanningId(context)
            );
        };
        if (!allowed) {
            throw new ApiException(
                HttpStatus.FORBIDDEN,
                "AI_ASSISTANT_ACCESS_DENIED",
                "Ya no tenés acceso a este recurso académico."
            );
        }
    }

    private SourceActor teacher() {
        SourceActor actor = actors.currentActor();
        if (actor.role() != SourceActorRole.TEACHER && actor.role() != SourceActorRole.ADMIN) {
            throw new ApiException(
                HttpStatus.FORBIDDEN,
                "AI_ASSISTANT_ACCESS_DENIED",
                "La asistencia está disponible para docentes y administradores."
            );
        }
        return actor;
    }

    private String resourceId(AcademicContextRequest context) {
        if (context == null) {
            return null;
        }
        return switch (context.type()) {
            case PROGRAM -> context.programId();
            case PLANNING -> context.planningId();
            case PLANNING_REVISION -> context.revisionId();
            case DEVELOPMENT -> context.developmentId();
        };
    }

    private String encode(AcademicContextRequest context) {
        try {
            return json.writeValueAsString(context);
        } catch (JacksonException exception) {
            throw new IllegalStateException("No se pudo guardar el contexto académico.", exception);
        }
    }

    private AcademicContextRequest decode(String value) {
        if (value == null) {
            return null;
        }
        try {
            return json.readValue(value, AcademicContextRequest.class);
        } catch (JacksonException exception) {
            throw new IllegalStateException("El contexto académico guardado no es válido.", exception);
        }
    }

    private ApiException invalid(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "AI_CONVERSATION_INVALID", message);
    }

    private ApiException missing() {
        return new ApiException(
            HttpStatus.NOT_FOUND,
            "AI_CONVERSATION_NOT_FOUND",
            "No se encontró la conversación."
        );
    }

    private record Claim(UUID userMessageId, UUID completedMessageId, boolean created) {}

    private record HistoricalMessage(UUID id, ConversationRole role, String content) {}

    private record ExistingUser(UUID id, String status, String content, String displayContent) {}

    public record Conversation(
        UUID id,
        PromptMode mode,
        String resourceId,
        String resourceLabel,
        String academicContextJson,
        String title,
        Instant createdAt,
        Instant updatedAt,
        Instant lastMessageAt
    ) {}

    public record ConversationDetail(Conversation conversation, List<Message> messages) {}

    public record Message(
        UUID id,
        int sequenceNumber,
        String role,
        String content,
        String status,
        String model,
        Instant createdAt,
        List<Citation> citations,
        List<ChatAttachmentService.Attachment> attachments,
        String displayContent
    ) {
        Message withEvidence(List<Citation> citations, List<ChatAttachmentService.Attachment> attachments) {
            return new Message(
                id,
                sequenceNumber,
                role,
                content,
                status,
                model,
                createdAt,
                citations,
                attachments,
                displayContent
            );
        }
    }

    public record Citation(
        String reference,
        String citationType,
        String sourceId,
        String revisionId,
        String locator,
        String visibleLabel
    ) {}
}
