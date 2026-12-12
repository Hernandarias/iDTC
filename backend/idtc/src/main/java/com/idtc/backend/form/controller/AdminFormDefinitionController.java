package com.idtc.backend.form.controller;

import com.idtc.formmaker.form.dto.FormDefinitionCreateRequest;
import com.idtc.formmaker.form.dto.FormDefinitionDetailResponse;
import com.idtc.formmaker.form.dto.FormDefinitionSummaryResponse;
import com.idtc.formmaker.form.dto.FormDraftRequest;
import com.idtc.formmaker.form.dto.FormPreviewResponse;
import com.idtc.formmaker.form.service.FormDefinitionService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("admin/form-definitions")
public class AdminFormDefinitionController {

    private final FormDefinitionService forms;

    public AdminFormDefinitionController(FormDefinitionService forms) {
        this.forms = forms;
    }

    @GetMapping
    public List<FormDefinitionSummaryResponse> list() {
        return forms.list();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public FormDefinitionDetailResponse create(@Valid @RequestBody FormDefinitionCreateRequest request) {
        return forms.createDefinition(request);
    }

    @GetMapping("/{formKey}")
    public FormDefinitionDetailResponse detail(@PathVariable String formKey) {
        return forms.detail(formKey);
    }

    @PutMapping("/{formKey}/draft")
    public FormDefinitionDetailResponse saveDraft(
        @PathVariable String formKey,
        @Valid @RequestBody FormDraftRequest request
    ) {
        return forms.saveDraft(formKey, request);
    }

    @DeleteMapping("/{formKey}/draft")
    public FormDefinitionDetailResponse discardDraft(@PathVariable String formKey) {
        return forms.discardDraft(formKey);
    }

    @PostMapping("/{formKey}/publish")
    public FormDefinitionDetailResponse publish(@PathVariable String formKey) {
        return forms.publish(formKey);
    }

    @PostMapping("/{formKey}/preview")
    public FormPreviewResponse preview(
        @PathVariable String formKey,
        @Valid @RequestBody FormDraftRequest request,
        @RequestHeader(name = "Accept-Language", required = false) String language
    ) {
        return forms.preview(formKey, request, preferredLanguage(language));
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
