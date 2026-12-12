package com.idtc.backend.collaboration.dto;

import com.idtc.backend.collaboration.model.AcademicCollaborationRole;
import jakarta.validation.constraints.NotNull;

public record UpdateCollaborationRequest(@NotNull AcademicCollaborationRole role) {}
