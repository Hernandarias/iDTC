package com.idtc.backend.program.controller;

import com.idtc.backend.collaboration.dto.AcademicContentStateResponse;
import com.idtc.backend.collaboration.dto.VersionedFormSubmissionRequest;
import com.idtc.backend.program.dto.CopyProgramRequest;
import com.idtc.backend.program.dto.ProgramResponse;
import com.idtc.backend.program.dto.ProgramSummaryResponse;
import com.idtc.backend.program.service.ProgramService;
import com.idtc.backend.shared.api.PageResponse;
import com.idtc.backend.shared.model.PublicationStatus;
import com.idtc.formmaker.submission.dto.FormSubmissionRequest;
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
@RequestMapping("teacher/programs")
public class TeacherProgramController {

    private final ProgramService programs;

    public TeacherProgramController(ProgramService programs) {
        this.programs = programs;
    }

    @GetMapping
    public PageResponse<ProgramSummaryResponse> list(
        @RequestParam(required = false) String search,
        @RequestParam(required = false) List<PublicationStatus> status,
        @RequestParam(defaultValue = "false") boolean editable,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "12") int size
    ) {
        return programs.list(search, status, editable, page, size);
    }

    @GetMapping("/{id}")
    public ProgramResponse get(@PathVariable String id) {
        return programs.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ProgramResponse create(@Valid @RequestBody FormSubmissionRequest request) {
        return programs.create(request);
    }

    @PutMapping("/{id}")
    public ProgramResponse update(
        @PathVariable String id,
        @Valid @RequestBody VersionedFormSubmissionRequest request
    ) {
        return programs.update(id, request);
    }

    @GetMapping("/{id}/content-state")
    public AcademicContentStateResponse contentState(@PathVariable String id) {
        return programs.contentState(id);
    }

    @PostMapping("/{id}/validate")
    public SemanticValidationResponse validate(
        @PathVariable String id,
        @RequestHeader(value = HttpHeaders.ACCEPT_LANGUAGE, required = false) String language
    ) {
        return programs.validate(id, language);
    }

    @PostMapping("/{id}/publish")
    public ProgramResponse publish(
        @PathVariable String id,
        @RequestHeader(value = HttpHeaders.ACCEPT_LANGUAGE, required = false) String language
    ) {
        return programs.publish(id, language);
    }

    @PostMapping("/{id}/copy")
    @ResponseStatus(HttpStatus.CREATED)
    public ProgramResponse copy(@PathVariable String id, @Valid @RequestBody CopyProgramRequest request) {
        return programs.copy(id, request);
    }

    @DeleteMapping("/{id}")
    public ProgramResponse archive(@PathVariable String id) {
        return programs.archive(id);
    }
}
