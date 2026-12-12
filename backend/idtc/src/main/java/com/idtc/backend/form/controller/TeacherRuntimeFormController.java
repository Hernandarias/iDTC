package com.idtc.backend.form.controller;

import com.idtc.formmaker.form.dto.CompiledFormResponse;
import com.idtc.formmaker.form.service.FormDefinitionService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("teacher/runtime-forms")
public class TeacherRuntimeFormController {

    private final FormDefinitionService forms;

    public TeacherRuntimeFormController(FormDefinitionService forms) {
        this.forms = forms;
    }

    @GetMapping("/{formKey}")
    public CompiledFormResponse runtime(
        @PathVariable String formKey,
        @RequestHeader(name = "Accept-Language", required = false) String language
    ) {
        return forms.runtime(formKey, preferredLanguage(language));
    }

    @GetMapping("/{formKey}/versions/{formVersionId}")
    public CompiledFormResponse runtimeVersion(
        @PathVariable String formKey,
        @PathVariable Long formVersionId,
        @RequestHeader(name = "Accept-Language", required = false) String language
    ) {
        return forms.runtimeVersion(formKey, formVersionId, preferredLanguage(language));
    }

    private String preferredLanguage(String header) {
        if (header == null || header.isBlank()) {
            return "es";
        }
        String first = header.split(",", 2)[0].trim();
        int separator = first.indexOf('-');
        if (separator > 0) {
            return first.substring(0, separator);
        }
        return first;
    }
}
