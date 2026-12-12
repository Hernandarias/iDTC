package com.idtc.backend.collaboration.controller;

import com.idtc.backend.collaboration.dto.CollaboratorCandidateResponse;
import com.idtc.backend.collaboration.dto.CollaboratorResponse;
import com.idtc.backend.collaboration.dto.CreateCollaborationsRequest;
import com.idtc.backend.collaboration.dto.UpdateCollaborationRequest;
import com.idtc.backend.collaboration.model.AcademicResourceType;
import com.idtc.backend.collaboration.service.AcademicCollaborationService;
import com.idtc.backend.shared.api.ApiException;
import com.idtc.backend.shared.api.PageResponse;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("teacher/{concept}/{id}")
public class TeacherCollaborationController {

    private final AcademicCollaborationService collaborations;

    public TeacherCollaborationController(AcademicCollaborationService collaborations) {
        this.collaborations = collaborations;
    }

    @GetMapping("/collaborator-candidates")
    public PageResponse<CollaboratorCandidateResponse> candidates(
        @PathVariable String concept,
        @PathVariable String id,
        @RequestParam(required = false) String search,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "10") int size
    ) {
        return collaborations.candidates(type(concept), id, search, page, size);
    }

    @GetMapping("/collaborators")
    public List<CollaboratorResponse> list(@PathVariable String concept, @PathVariable String id) {
        return collaborations.list(type(concept), id);
    }

    @PostMapping("/collaborators")
    @ResponseStatus(HttpStatus.CREATED)
    public List<CollaboratorResponse> create(
        @PathVariable String concept,
        @PathVariable String id,
        @Valid @RequestBody CreateCollaborationsRequest request
    ) {
        return collaborations.createBatch(type(concept), id, request);
    }

    @PutMapping("/collaborators/{userId}")
    public CollaboratorResponse update(
        @PathVariable String concept,
        @PathVariable String id,
        @PathVariable Long userId,
        @Valid @RequestBody UpdateCollaborationRequest request
    ) {
        return collaborations.updateRole(type(concept), id, userId, request.role());
    }

    @DeleteMapping("/collaborators/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String concept, @PathVariable String id, @PathVariable Long userId) {
        collaborations.delete(type(concept), id, userId);
    }

    private AcademicResourceType type(String concept) {
        return switch (concept) {
            case "programs" -> AcademicResourceType.PROGRAM;
            case "plannings" -> AcademicResourceType.PLANNING;
            case "developments" -> AcademicResourceType.DEVELOPMENT;
            default -> throw new ApiException(
                HttpStatus.NOT_FOUND,
                "ACADEMIC_RESOURCE_NOT_FOUND",
                "No se encontró el tipo de recurso académico."
            );
        };
    }
}
