package com.idtc.backend.collaboration.service;

import com.idtc.backend.auth.entity.User;
import com.idtc.backend.auth.entity.UserStatus;
import com.idtc.backend.auth.repository.UserRepository;
import com.idtc.backend.collaboration.dto.CollaborationItemRequest;
import com.idtc.backend.collaboration.dto.CollaboratorCandidateResponse;
import com.idtc.backend.collaboration.dto.CollaboratorResponse;
import com.idtc.backend.collaboration.dto.CreateCollaborationsRequest;
import com.idtc.backend.collaboration.model.AcademicCollaboration;
import com.idtc.backend.collaboration.model.AcademicCollaborationRole;
import com.idtc.backend.collaboration.model.AcademicResourceType;
import com.idtc.backend.collaboration.repository.AcademicCollaborationRepository;
import com.idtc.backend.semantic.model.Vocabulary;
import com.idtc.backend.semantic.persistence.AcademicGraphRepository;
import com.idtc.backend.shared.api.ApiException;
import com.idtc.backend.shared.api.PageResponse;
import java.net.URI;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AcademicCollaborationService {

    private static final int MAX_CANDIDATE_PAGE_SIZE = 10;

    private final AcademicCollaborationRepository collaborations;
    private final UserRepository users;
    private final AcademicGraphRepository graph;
    private final AcademicAccessService access;

    public AcademicCollaborationService(
        AcademicCollaborationRepository collaborations,
        UserRepository users,
        AcademicGraphRepository graph,
        AcademicAccessService access
    ) {
        this.collaborations = collaborations;
        this.users = users;
        this.graph = graph;
        this.access = access;
    }

    @Transactional(readOnly = true)
    public List<CollaboratorResponse> list(AcademicResourceType type, String id) {
        AcademicResource resource = ownedResource(type, id);
        return collaborations
            .findAllByResourceTypeAndResourceIriOrderByCollaborator_LastNameAscCollaborator_FirstNameAsc(
                type,
                resource.id().toString()
            )
            .stream()
            .map(this::response)
            .toList();
    }

    @Transactional(readOnly = true)
    public PageResponse<CollaboratorCandidateResponse> candidates(
        AcademicResourceType type,
        String id,
        String search,
        int page,
        int size
    ) {
        AcademicResource resource = ownedResource(type, id);
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), MAX_CANDIDATE_PAGE_SIZE);
        String query;
        if (search == null) {
            query = "";
        } else {
            query = search.trim().toLowerCase(Locale.ROOT);
        }
        Page<User> result = users.findAcademicCollaboratorCandidates(
            type,
            resource.id().toString(),
            access.normalizeEmail(resource.ownerEmail()),
            query,
            PageRequest.of(
                safePage,
                safeSize,
                Sort.by("lastName")
                    .ascending()
                    .and(Sort.by("firstName").ascending())
                    .and(Sort.by("id").ascending())
            )
        );
        return PageResponse.from(result.map(this::candidate));
    }

    @Transactional
    public List<CollaboratorResponse> createBatch(
        AcademicResourceType type,
        String id,
        CreateCollaborationsRequest request
    ) {
        AcademicResource resource = ownedResource(type, id);
        User inviter = currentUser();
        Set<Long> requestedIds = new HashSet<>();
        for (CollaborationItemRequest item : request.items()) {
            if (!requestedIds.add(item.userId())) {
                throw invalidBatch(
                    "COLLABORATOR_DUPLICATED",
                    "No se puede agregar dos veces al mismo docente."
                );
            }
        }

        Map<Long, User> selectedUsers = users
            .findAllById(requestedIds)
            .stream()
            .collect(Collectors.toMap(User::getId, Function.identity()));
        if (selectedUsers.size() != requestedIds.size()) {
            throw invalidBatch("COLLABORATOR_INVALID", "Uno o más docentes no existen.");
        }

        List<AcademicCollaboration> entities = new ArrayList<>();
        for (CollaborationItemRequest item : request.items()) {
            User collaborator = selectedUsers.get(item.userId());
            validateCollaborator(resource, collaborator);
            if (
                collaborations
                    .findByResourceTypeAndResourceIriAndCollaborator_Id(
                        type,
                        resource.id().toString(),
                        collaborator.getId()
                    )
                    .isPresent()
            ) {
                throw invalidBatch("COLLABORATOR_DUPLICATED", "El docente ya colabora en este recurso.");
            }
            AcademicCollaboration entity = new AcademicCollaboration();
            entity.setResourceType(type);
            entity.setResourceIri(resource.id().toString());
            entity.setCollaborator(collaborator);
            entity.setRole(item.role());
            entity.setInvitedBy(inviter);
            entities.add(entity);
        }

        try {
            collaborations.saveAllAndFlush(entities);
        } catch (DataIntegrityViolationException exception) {
            throw invalidBatch("COLLABORATOR_DUPLICATED", "Uno de los docentes ya colabora en este recurso.");
        }
        return entities.stream().map(this::response).toList();
    }

    @Transactional
    public CollaboratorResponse updateRole(
        AcademicResourceType type,
        String id,
        Long userId,
        AcademicCollaborationRole role
    ) {
        AcademicResource resource = ownedResource(type, id);
        AcademicCollaboration collaboration = collaborations
            .findByResourceTypeAndResourceIriAndCollaborator_Id(type, resource.id().toString(), userId)
            .orElseThrow(() ->
                new ApiException(
                    HttpStatus.NOT_FOUND,
                    "COLLABORATOR_NOT_FOUND",
                    "No se encontró el colaborador."
                )
            );
        collaboration.setRole(role);
        return response(collaborations.save(collaboration));
    }

    @Transactional
    public void delete(AcademicResourceType type, String id, Long userId) {
        AcademicResource resource = ownedResource(type, id);
        AcademicCollaboration collaboration = collaborations
            .findByResourceTypeAndResourceIriAndCollaborator_Id(type, resource.id().toString(), userId)
            .orElseThrow(() ->
                new ApiException(
                    HttpStatus.NOT_FOUND,
                    "COLLABORATOR_NOT_FOUND",
                    "No se encontró el colaborador."
                )
            );
        collaborations.delete(collaboration);
    }

    private AcademicResource ownedResource(AcademicResourceType type, String id) {
        AcademicResource resource = resource(type, id);
        access.requireOwner(type, resource.id(), resource.ownerEmail());
        return resource;
    }

    private AcademicResource resource(AcademicResourceType type, String id) {
        return switch (type) {
            case PROGRAM -> graph
                .findProgram(resourceUri(type, id))
                .map(value -> new AcademicResource(value.getId(), value.getOwnerEmail()))
                .orElseThrow(this::notFound);
            case PLANNING -> graph
                .findPlanning(resourceUri(type, id))
                .map(value -> new AcademicResource(value.getId(), value.getOwnerEmail()))
                .orElseThrow(this::notFound);
            case DEVELOPMENT -> graph
                .findDevelopment(resourceUri(type, id))
                .map(value -> new AcademicResource(value.getId(), value.getOwnerEmail()))
                .orElseThrow(this::notFound);
        };
    }

    private URI resourceUri(AcademicResourceType type, String id) {
        String segment = switch (type) {
            case PROGRAM -> "programs/";
            case PLANNING -> "plannings/";
            case DEVELOPMENT -> "developments/";
        };
        return URI.create(Vocabulary.DATA + segment + id);
    }

    private User currentUser() {
        return users
            .findByEmailIgnoreCase(access.currentEmail())
            .orElseThrow(() ->
                new ApiException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "Autenticación requerida.")
            );
    }

    private void validateCollaborator(AcademicResource resource, User collaborator) {
        boolean teacher =
            collaborator.getRole() != null && "TEACHER".equals(collaborator.getRole().getName());
        if (collaborator.getStatus() != UserStatus.ACTIVE || !teacher) {
            throw invalidBatch("COLLABORATOR_INVALID", "Sólo se pueden agregar docentes activos.");
        }
        if (
            access
                .normalizeEmail(resource.ownerEmail())
                .equals(access.normalizeEmail(collaborator.getEmail()))
        ) {
            throw invalidBatch(
                "COLLABORATOR_IS_OWNER",
                "El propietario no puede agregarse como colaborador."
            );
        }
    }

    private CollaboratorResponse response(AcademicCollaboration collaboration) {
        User user = collaboration.getCollaborator();
        return new CollaboratorResponse(
            user.getId(),
            user.getFirstName(),
            user.getLastName(),
            user.getEmail(),
            collaboration.getRole()
        );
    }

    private CollaboratorCandidateResponse candidate(User user) {
        return new CollaboratorCandidateResponse(
            user.getId(),
            user.getFirstName(),
            user.getLastName(),
            user.getEmail()
        );
    }

    private ApiException notFound() {
        return new ApiException(
            HttpStatus.NOT_FOUND,
            "ACADEMIC_RESOURCE_NOT_FOUND",
            "No se encontró el recurso."
        );
    }

    private ApiException invalidBatch(String code, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, code, message);
    }

    private record AcademicResource(URI id, String ownerEmail) {}
}
