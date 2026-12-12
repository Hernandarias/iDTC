package com.idtc.backend.ai.controller;

import com.idtc.backend.ai.dto.CreateSourceRequest;
import com.idtc.backend.ai.dto.SourceDetailResponse;
import com.idtc.backend.ai.dto.SourceEnabledRequest;
import com.idtc.backend.ai.dto.SourceResponse;
import com.idtc.backend.ai.dto.SourceRevisionResponse;
import com.idtc.backend.ai.dto.UpdateSourceRequest;
import com.idtc.backend.ai.service.SourceAdministrationService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.PositiveOrZero;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@Validated
@RestController
@RequestMapping("/teacher/programs/{programId}/ai/sources")
@ConditionalOnProperty(prefix = "app.ai", name = "enabled", havingValue = "true")
@ConditionalOnExpression(
    "'${app.ai.vector.provider:none}' == 'pgvector'" + " || '${app.ai.vector.provider:none}' == 'simple'"
)
public class ProgramAiSourceController {

    private final SourceAdministrationService sources;

    public ProgramAiSourceController(SourceAdministrationService sources) {
        this.sources = sources;
    }

    @GetMapping
    public List<SourceResponse> list(@PathVariable String programId) {
        return sources.listForProgram(programId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public SourceResponse create(
        @PathVariable String programId,
        @Valid @RequestBody CreateSourceRequest request
    ) {
        return sources.createForProgram(programId, request);
    }

    @GetMapping("/{sourceId}")
    public SourceDetailResponse get(@PathVariable String programId, @PathVariable String sourceId) {
        return sources.getForProgram(programId, sourceId);
    }

    @PutMapping("/{sourceId}")
    public SourceResponse update(
        @PathVariable String programId,
        @PathVariable String sourceId,
        @Valid @RequestBody UpdateSourceRequest request
    ) {
        return sources.updateForProgram(programId, sourceId, request);
    }

    @PatchMapping("/{sourceId}/enabled")
    public SourceResponse setEnabled(
        @PathVariable String programId,
        @PathVariable String sourceId,
        @Valid @RequestBody SourceEnabledRequest request
    ) {
        return sources.setEnabledForProgram(
            programId,
            sourceId,
            request.expectedVersion(),
            request.enabled()
        );
    }

    @PostMapping(value = "/{sourceId}/revisions", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public SourceRevisionResponse upload(
        @PathVariable String programId,
        @PathVariable String sourceId,
        @RequestPart("file") MultipartFile file
    ) {
        return sources.uploadForProgram(programId, sourceId, file);
    }

    @PostMapping("/{sourceId}/reindex")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public SourceRevisionResponse reindex(@PathVariable String programId, @PathVariable String sourceId) {
        return sources.reindexForProgram(programId, sourceId);
    }

    @DeleteMapping("/{sourceId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(
        @PathVariable String programId,
        @PathVariable String sourceId,
        @RequestParam @PositiveOrZero long expectedVersion
    ) {
        sources.deleteForProgram(programId, sourceId, expectedVersion);
    }
}
