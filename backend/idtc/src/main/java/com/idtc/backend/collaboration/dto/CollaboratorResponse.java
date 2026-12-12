package com.idtc.backend.collaboration.dto;

import com.idtc.backend.collaboration.model.AcademicCollaborationRole;

public record CollaboratorResponse(
    Long userId,
    String firstName,
    String lastName,
    String email,
    AcademicCollaborationRole role
) {}
