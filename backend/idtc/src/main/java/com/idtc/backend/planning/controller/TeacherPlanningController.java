package com.idtc.backend.planning.controller;

import com.idtc.backend.collaboration.dto.AcademicContentStateResponse;
import com.idtc.backend.collaboration.dto.VersionedFormSubmissionRequest;
import com.idtc.backend.planning.dto.CopyPlanningRequest;
import com.idtc.backend.planning.dto.CreatePlanningRequest;
import com.idtc.backend.planning.dto.PlanningResponse;
import com.idtc.backend.planning.dto.PlanningSummaryResponse;
import com.idtc.backend.planning.dto.PlanningTemplateResponse;
import com.idtc.backend.planning.dto.RevisionNameRequest;
import com.idtc.backend.planning.service.PlanningService;
import com.idtc.backend.shared.api.PageResponse;
import com.idtc.backend.shared.model.PublicationStatus;
import com.idtc.formmaker.submission.dto.SemanticValidationResponse;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("teacher/plannings")
public class TeacherPlanningController {

    private final PlanningService plannings;

    public TeacherPlanningController(PlanningService plannings) {
        this.plannings = plannings;
    }

    @GetMapping
    public PageResponse<PlanningSummaryResponse> list(
        @RequestParam(required = false) String search,
        @RequestParam(required = false) List<PublicationStatus> status,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "12") int size
    ) {
        return plannings.list(search, status, page, size);
    }

    @GetMapping("/{id}")
    public PlanningResponse get(@PathVariable String id, @RequestParam(required = false) String revisionId) {
        return plannings.get(id, revisionId);
    }

    @GetMapping("/template")
    public PlanningTemplateResponse template(@RequestParam String programId) {
        return plannings.template(programId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public PlanningResponse create(@Valid @RequestBody CreatePlanningRequest request) {
        return plannings.create(request);
    }

    @PutMapping("/{id}")
    public PlanningResponse update(
        @PathVariable String id,
        @Valid @RequestBody VersionedFormSubmissionRequest request
    ) {
        return plannings.update(id, request);
    }

    @PostMapping("/{id}/copy")
    @ResponseStatus(HttpStatus.CREATED)
    public PlanningResponse copy(@PathVariable String id, @Valid @RequestBody CopyPlanningRequest request) {
        return plannings.copy(id, request);
    }

    @GetMapping("/{id}/content-state")
    public AcademicContentStateResponse contentState(@PathVariable String id) {
        return plannings.contentState(id);
    }

    @PostMapping("/{id}/validate")
    public SemanticValidationResponse validate(
        @PathVariable String id,
        @RequestHeader(value = HttpHeaders.ACCEPT_LANGUAGE, required = false) String language
    ) {
        return plannings.validate(id, language);
    }

    @PostMapping("/{id}/publish")
    public PlanningResponse publish(
        @PathVariable String id,
        @RequestHeader(value = HttpHeaders.ACCEPT_LANGUAGE, required = false) String language
    ) {
        return plannings.publish(id, language);
    }

    @PutMapping("/{id}/revisions/{revisionId}/name")
    public PlanningResponse renameRevision(
        @PathVariable String id,
        @PathVariable String revisionId,
        @Valid @RequestBody RevisionNameRequest request
    ) {
        return plannings.renameRevision(id, revisionId, request.name());
    }

    @DeleteMapping("/{id}")
    public PlanningResponse archive(@PathVariable String id) {
        return plannings.archive(id);
    }
}
