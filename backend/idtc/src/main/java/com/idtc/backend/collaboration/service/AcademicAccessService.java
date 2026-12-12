package com.idtc.backend.collaboration.service;

import com.idtc.backend.collaboration.model.AcademicAccessRole;
import com.idtc.backend.collaboration.model.AcademicCollaboration;
import com.idtc.backend.collaboration.model.AcademicResourceType;
import com.idtc.backend.collaboration.repository.AcademicCollaborationRepository;
import com.idtc.backend.shared.api.ApiException;
import com.idtc.backend.shared.util.SecurityContextUtil;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class AcademicAccessService {

    private final AcademicCollaborationRepository collaborations;

    public AcademicAccessService(AcademicCollaborationRepository collaborations) {
        this.collaborations = collaborations;
    }

    public String currentEmail() {
        String email = SecurityContextUtil.getCurrentUserEmail();
        if (email == null || email.isBlank()) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "Autenticación requerida.");
        }
        return normalizeEmail(email);
    }

    public AcademicAccessRole role(AcademicResourceType type, URI resourceId, String ownerEmail) {
        return roleForEmail(type, resourceId, ownerEmail, currentEmail());
    }

    public AcademicAccessRole roleForEmail(
        AcademicResourceType type,
        URI resourceId,
        String ownerEmail,
        String email
    ) {
        if (email == null || email.isBlank()) {
            return null;
        }
        String normalizedEmail = normalizeEmail(email);
        if (ownerEmail != null && normalizedEmail.equals(normalizeEmail(ownerEmail))) {
            return AcademicAccessRole.OWNER;
        }
        return collaborations
            .findByResourceTypeAndResourceIriAndCollaborator_EmailIgnoreCase(
                type,
                resourceId.toString(),
                normalizedEmail
            )
            .map(AcademicCollaboration::getRole)
            .map(value -> AcademicAccessRole.valueOf(value.name()))
            .orElse(null);
    }

    public AcademicAccessRole requireRead(AcademicResourceType type, URI resourceId, String ownerEmail) {
        AcademicAccessRole role = role(type, resourceId, ownerEmail);
        if (role == null) {
            throw new ApiException(
                HttpStatus.NOT_FOUND,
                "ACADEMIC_RESOURCE_NOT_FOUND",
                "No se encontró el recurso académico."
            );
        }
        return role;
    }

    public AcademicAccessRole requireEdit(AcademicResourceType type, URI resourceId, String ownerEmail) {
        AcademicAccessRole role = requireRead(type, resourceId, ownerEmail);
        if (!role.canEdit()) {
            throw new ApiException(
                HttpStatus.FORBIDDEN,
                "ACADEMIC_EDIT_FORBIDDEN",
                "No tenés permisos para editar este recurso."
            );
        }
        return role;
    }

    public void requireOwner(AcademicResourceType type, URI resourceId, String ownerEmail) {
        AcademicAccessRole role = requireRead(type, resourceId, ownerEmail);
        if (!role.canManage()) {
            throw new ApiException(
                HttpStatus.FORBIDDEN,
                "ACADEMIC_OWNER_REQUIRED",
                "Esta acción está reservada al propietario."
            );
        }
    }

    public Map<URI, AcademicAccessRole> sharedRoles(AcademicResourceType type) {
        Map<URI, AcademicAccessRole> roles = new LinkedHashMap<>();
        for (AcademicCollaboration collaboration : collaborations.findAllByResourceTypeAndCollaborator_EmailIgnoreCase(
            type,
            currentEmail()
        )) {
            roles.put(
                URI.create(collaboration.getResourceIri()),
                AcademicAccessRole.valueOf(collaboration.getRole().name())
            );
        }
        return roles;
    }

    public String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
