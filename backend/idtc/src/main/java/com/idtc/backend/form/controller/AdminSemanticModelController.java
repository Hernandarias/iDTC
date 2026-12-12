package com.idtc.backend.form.controller;

import com.idtc.backend.shared.api.ApiException;
import com.idtc.formmaker.form.dto.SemanticRootResponse;
import com.idtc.formmaker.semantic.model.SemanticClassDescriptor;
import com.idtc.formmaker.semantic.service.SemanticModelRegistry;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("admin/semantic-model")
public class AdminSemanticModelController {

    private final SemanticModelRegistry registry;

    public AdminSemanticModelController(SemanticModelRegistry registry) {
        this.registry = registry;
    }

    @GetMapping("/form-roots")
    public SemanticRootResponse formRoots(@RequestParam(defaultValue = "es") String lang) {
        return new SemanticRootResponse(registry.formRoots(lang));
    }

    @GetMapping("/classes/properties")
    public SemanticClassDescriptor properties(
        @RequestParam String classIri,
        @RequestParam(defaultValue = "es") String lang
    ) {
        try {
            return registry.classDescriptor(classIri, lang);
        } catch (IllegalArgumentException exception) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "SEMANTIC_CLASS_UNKNOWN",
                "La clase semántica solicitada no está instalada."
            );
        }
    }
}
