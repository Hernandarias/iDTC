package com.idtc.backend.collaboration.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import java.util.List;

public record CreateCollaborationsRequest(@NotEmpty List<@Valid CollaborationItemRequest> items) {}
