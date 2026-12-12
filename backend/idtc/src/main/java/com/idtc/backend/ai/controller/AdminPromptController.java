package com.idtc.backend.ai.controller;

import com.idtc.backend.ai.prompt.PromptMode;
import com.idtc.backend.ai.prompt.PromptVersion;
import com.idtc.backend.ai.prompt.PromptVersionService;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("admin/ai/prompts")
public class AdminPromptController {

    private final PromptVersionService prompts;

    public AdminPromptController(PromptVersionService prompts) {
        this.prompts = prompts;
    }

    @GetMapping
    public List<PromptVersion> list() {
        return prompts.list(null);
    }

    @GetMapping("/{mode}")
    public List<PromptVersion> listMode(@PathVariable PromptMode mode) {
        return prompts.list(mode);
    }

    @PostMapping("/{mode}/versions")
    public PromptVersion draft(@PathVariable PromptMode mode, @RequestBody DraftRequest request) {
        return prompts.createDraft(mode, request.language(), request.content());
    }

    @PostMapping("/{mode}/versions/{id}/publish")
    public PromptVersion publish(@PathVariable PromptMode mode, @PathVariable UUID id) {
        PromptVersion version = prompts.find(id);
        if (version.mode() != mode) {
            throw new IllegalArgumentException("El prompt no pertenece a esa modalidad.");
        }
        return prompts.publish(id);
    }

    public record DraftRequest(String language, String content) {}
}
