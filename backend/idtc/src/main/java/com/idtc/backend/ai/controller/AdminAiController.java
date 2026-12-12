package com.idtc.backend.ai.controller;

import com.idtc.backend.ai.dto.AiModelTestResponse;
import com.idtc.backend.ai.dto.AiStatusResponse;
import com.idtc.backend.ai.service.AiDiagnosticsService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("admin/ai")
public class AdminAiController {

    private final AiDiagnosticsService diagnosticsService;

    public AdminAiController(AiDiagnosticsService diagnosticsService) {
        this.diagnosticsService = diagnosticsService;
    }

    @GetMapping("/status")
    public AiStatusResponse status() {
        return diagnosticsService.status();
    }

    @PostMapping("/test-model")
    public AiModelTestResponse testModel() {
        return diagnosticsService.testModel();
    }

    @PostMapping("/prompt")
    public AiModelTestResponse promptModel(@RequestBody String prompt) {
        return diagnosticsService.promptModel(prompt);
    }
}
