package com.idtc.backend.ai.retrieval.model;

import com.idtc.backend.ai.academic.model.AcademicContextRequest;
import com.idtc.backend.ai.model.AssistantImage;
import com.idtc.backend.ai.prompt.PromptMode;
import java.util.List;

public record RagQuery(
    String question,
    List<ConversationMessage> history,
    AcademicContextRequest academicContext,
    PromptMode mode,
    String summary,
    List<AttachmentEvidence> attachments,
    List<AssistantImage> images
) {
    public RagQuery {
        if (question == null || question.isBlank()) {
            throw new IllegalArgumentException("question es obligatoria");
        }
        question = question.trim();
        if (history == null) {
            history = List.of();
        } else {
            history = List.copyOf(history);
        }
        if (summary == null) {
            summary = "";
        } else {
            summary = summary.trim();
        }
        if (attachments == null) {
            attachments = List.of();
        } else {
            attachments = List.copyOf(attachments);
        }
        if (images == null) {
            images = List.of();
        } else {
            images = List.copyOf(images);
        }
        if (mode == null) {
            if (academicContext == null) {
                mode = PromptMode.GENERAL;
            } else {
                mode = switch (academicContext.type()) {
                    case PROGRAM -> PromptMode.PROGRAM;
                    case PLANNING, PLANNING_REVISION -> PromptMode.PLANNING;
                    case DEVELOPMENT -> PromptMode.DEVELOPMENT;
                };
            }
        }
    }

    public RagQuery(String question, AcademicContextRequest academicContext) {
        this(question, List.of(), academicContext, null, "", List.of(), List.of());
    }

    public RagQuery(
        String question,
        List<ConversationMessage> history,
        AcademicContextRequest academicContext
    ) {
        this(question, history, academicContext, null, "", List.of(), List.of());
    }

    public RagQuery(
        String question,
        List<ConversationMessage> history,
        AcademicContextRequest academicContext,
        PromptMode mode
    ) {
        this(question, history, academicContext, mode, "", List.of(), List.of());
    }

    public RagQuery(
        String question,
        List<ConversationMessage> history,
        AcademicContextRequest academicContext,
        PromptMode mode,
        String summary
    ) {
        this(question, history, academicContext, mode, summary, List.of(), List.of());
    }

    public RagQuery(
        String question,
        List<ConversationMessage> history,
        AcademicContextRequest academicContext,
        PromptMode mode,
        String summary,
        List<AttachmentEvidence> attachments
    ) {
        this(question, history, academicContext, mode, summary, attachments, List.of());
    }
}
