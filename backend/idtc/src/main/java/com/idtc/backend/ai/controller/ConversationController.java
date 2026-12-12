package com.idtc.backend.ai.controller;

import com.idtc.backend.ai.config.AiSettingsService;
import com.idtc.backend.ai.conversation.ChatAttachmentService;
import com.idtc.backend.ai.conversation.ConversationService;
import com.idtc.backend.ai.dto.AssistantAcademicContextRequest;
import com.idtc.backend.ai.prompt.PromptMode;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("assistant/conversations")
public class ConversationController {

    private final ConversationService conversations;
    private final ChatAttachmentService attachments;
    private final AiSettingsService settings;

    @Autowired
    public ConversationController(
        ConversationService conversations,
        ChatAttachmentService attachments,
        AiSettingsService settings
    ) {
        this.conversations = conversations;
        this.attachments = attachments;
        this.settings = settings;
    }

    public ConversationController(ConversationService conversations, ChatAttachmentService attachments) {
        this(conversations, attachments, null);
    }

    @GetMapping("/attachment-limits")
    public AiSettingsService.AttachmentLimits attachmentLimits() {
        if (settings == null) {
            return new AiSettingsService.AttachmentLimits(3, 3L * 1024 * 1024);
        } else {
            return settings.attachmentLimits();
        }
    }

    @GetMapping
    public List<ConversationService.Conversation> list(
        @RequestParam(required = false) PromptMode mode,
        @RequestParam(required = false) String resourceId
    ) {
        return conversations.list(mode, resourceId);
    }

    @PostMapping
    public ConversationService.Conversation create(@RequestBody CreateRequest request) {
        return conversations.create(request.mode(), request.academicContext(), request.title());
    }

    @GetMapping("/{id}")
    public ConversationService.ConversationDetail detail(@PathVariable UUID id) {
        return conversations.detail(id);
    }

    @PatchMapping("/{id}")
    public ConversationService.Conversation rename(
        @PathVariable UUID id,
        @RequestBody RenameRequest request
    ) {
        return conversations.rename(id, request.title());
    }

    @DeleteMapping("/{id}")
    public void delete(@PathVariable UUID id) {
        conversations.delete(id);
    }

    @PostMapping("/{id}/messages")
    public ConversationService.Message send(@PathVariable UUID id, @RequestBody SendRequest request) {
        return conversations.send(
            id,
            request.content(),
            request.idempotencyKey(),
            request.attachmentIds(),
            request.interventionLabel()
        );
    }

    @PostMapping("/{id}/attachments")
    public ChatAttachmentService.Attachment upload(
        @PathVariable UUID id,
        @RequestPart("file") MultipartFile file
    ) {
        return attachments.upload(id, file);
    }

    @GetMapping("/{id}/attachments")
    public List<ChatAttachmentService.Attachment> attachments(@PathVariable UUID id) {
        return attachments.list(id);
    }

    @DeleteMapping("/{id}/attachments/{attachmentId}")
    public void deleteAttachment(@PathVariable UUID id, @PathVariable UUID attachmentId) {
        attachments.delete(id, attachmentId);
    }

    public record CreateRequest(
        PromptMode mode,
        AssistantAcademicContextRequest academicContext,
        String title
    ) {}

    public record RenameRequest(String title) {}

    public record SendRequest(
        String content,
        String idempotencyKey,
        List<UUID> attachmentIds,
        String interventionLabel
    ) {}
}
