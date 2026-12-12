package com.idtc.backend.development.controller;

import com.idtc.backend.collaboration.dto.AcademicContentStateResponse;
import com.idtc.backend.development.dto.CopyDevelopmentRequest;
import com.idtc.backend.development.dto.CreateDevelopmentRequest;
import com.idtc.backend.development.dto.CreatePlanningRevisionRequest;
import com.idtc.backend.development.dto.DashboardInterventionSuggestionsResponse;
import com.idtc.backend.development.dto.DashboardStudentEventResponse;
import com.idtc.backend.development.dto.DevelopmentDashboardResponse;
import com.idtc.backend.development.dto.DevelopmentResponse;
import com.idtc.backend.development.dto.DevelopmentSummaryResponse;
import com.idtc.backend.development.dto.LogbookEntryRequest;
import com.idtc.backend.development.dto.LogbookEntryResponse;
import com.idtc.backend.development.dto.MoodleConnectionResponse;
import com.idtc.backend.development.dto.MoodleImportBatchResponse;
import com.idtc.backend.development.dto.MoodleIntegrationConfigurationRequest;
import com.idtc.backend.development.dto.PlanningRevisionTemplateResponse;
import com.idtc.backend.development.dto.RenameDevelopmentRequest;
import com.idtc.backend.development.model.DevelopmentStatus;
import com.idtc.backend.development.model.MoodleImportDatasetType;
import com.idtc.backend.development.service.DevelopmentService;
import com.idtc.backend.shared.api.PageResponse;
import com.idtc.formmaker.submission.dto.SemanticValidationResponse;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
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
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("teacher/developments")
public class TeacherDevelopmentController {

    private final DevelopmentService developments;

    public TeacherDevelopmentController(DevelopmentService developments) {
        this.developments = developments;
    }

    @GetMapping
    public PageResponse<DevelopmentSummaryResponse> list(
        @RequestParam(required = false) String search,
        @RequestParam(required = false) List<DevelopmentStatus> status,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "12") int size
    ) {
        return developments.list(search, status, page, size);
    }

    @GetMapping("/{id}")
    public DevelopmentResponse get(@PathVariable String id) {
        return developments.get(id);
    }

    @GetMapping("/{id}/dashboard")
    public DevelopmentDashboardResponse dashboard(
        @PathVariable String id,
        @RequestParam(required = false) LocalDate from,
        @RequestParam(required = false) LocalDate to
    ) {
        return developments.dashboardPeriod(id, from, to);
    }

    @GetMapping("/{id}/dashboard/students/{studentId}/events")
    public PageResponse<DashboardStudentEventResponse> studentEvents(
        @PathVariable String id,
        @PathVariable String studentId,
        @RequestParam(required = false) LocalDate from,
        @RequestParam(required = false) LocalDate to,
        @RequestParam(defaultValue = "all") String eventType,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "50") int size
    ) {
        return developments.studentEvents(id, studentId, from, to, eventType, page, size);
    }

    @PostMapping("/{id}/dashboard/intervention-suggestions")
    public DashboardInterventionSuggestionsResponse interventionSuggestions(
        @PathVariable String id,
        @RequestHeader(value = HttpHeaders.ACCEPT_LANGUAGE, required = false) String language
    ) {
        return developments.interventionSuggestions(id, language);
    }

    @PutMapping("/{id}/moodle/configuration")
    public MoodleConnectionResponse configureMoodle(
        @PathVariable String id,
        @Valid @RequestBody MoodleIntegrationConfigurationRequest request
    ) {
        return developments.configureMoodle(id, request);
    }

    @PostMapping(path = "/{id}/moodle/imports", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public MoodleImportBatchResponse importMoodleFile(
        @PathVariable String id,
        @RequestParam("file") MultipartFile file,
        @RequestParam MoodleImportDatasetType datasetType,
        @RequestParam(required = false) String activityName
    ) {
        return developments.importMoodleFile(id, file, datasetType, activityName);
    }

    @GetMapping("/{id}/moodle/imports")
    public List<MoodleImportBatchResponse> moodleImportHistory(@PathVariable String id) {
        return developments.moodleImportHistory(id);
    }

    @DeleteMapping("/{id}/moodle/imports/{batchId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteMoodleImport(@PathVariable String id, @PathVariable Long batchId) {
        developments.deleteMoodleImport(id, batchId);
    }

    @GetMapping("/{id}/content-state")
    public AcademicContentStateResponse contentState(@PathVariable String id) {
        return developments.contentState(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public DevelopmentResponse create(@Valid @RequestBody CreateDevelopmentRequest request) {
        return developments.create(request);
    }

    @GetMapping("/{id}/revision-template")
    public PlanningRevisionTemplateResponse revisionTemplate(@PathVariable String id) {
        return developments.revisionTemplate(id);
    }

    @PostMapping("/{id}/copy")
    @ResponseStatus(HttpStatus.CREATED)
    public DevelopmentResponse copy(
        @PathVariable String id,
        @Valid @RequestBody CopyDevelopmentRequest request
    ) {
        return developments.copy(id, request);
    }

    @PostMapping("/{id}/revisions/validate")
    public SemanticValidationResponse validateRevision(
        @PathVariable String id,
        @Valid @RequestBody CreatePlanningRevisionRequest request,
        @RequestHeader(value = HttpHeaders.ACCEPT_LANGUAGE, required = false) String language
    ) {
        return developments.validateRevision(id, request, language);
    }

    @PostMapping("/{id}/revisions")
    @ResponseStatus(HttpStatus.CREATED)
    public DevelopmentResponse createRevision(
        @PathVariable String id,
        @Valid @RequestBody CreatePlanningRevisionRequest request,
        @RequestHeader(value = HttpHeaders.ACCEPT_LANGUAGE, required = false) String language
    ) {
        return developments.createRevision(id, request, language);
    }

    @PutMapping("/{id}/name")
    public DevelopmentResponse rename(
        @PathVariable String id,
        @Valid @RequestBody RenameDevelopmentRequest request
    ) {
        return developments.rename(id, request.name());
    }

    @PostMapping("/{id}/activate")
    public DevelopmentResponse activate(@PathVariable String id) {
        return developments.activate(id);
    }

    @DeleteMapping("/{id}")
    public DevelopmentResponse archive(@PathVariable String id) {
        return developments.archive(id);
    }

    @PostMapping("/{id}/logbook")
    @ResponseStatus(HttpStatus.CREATED)
    public LogbookEntryResponse addLogbook(
        @PathVariable String id,
        @Valid @RequestBody LogbookEntryRequest request
    ) {
        return developments.addLogbook(id, request);
    }

    @PutMapping("/{id}/logbook/{entryId}")
    public LogbookEntryResponse updateLogbook(
        @PathVariable String id,
        @PathVariable String entryId,
        @Valid @RequestBody LogbookEntryRequest request
    ) {
        return developments.updateLogbook(id, entryId, request);
    }

    @DeleteMapping("/{id}/logbook/{entryId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteLogbook(@PathVariable String id, @PathVariable String entryId) {
        developments.deleteLogbook(id, entryId);
    }
}
