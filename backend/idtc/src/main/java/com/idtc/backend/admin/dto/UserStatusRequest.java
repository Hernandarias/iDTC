package com.idtc.backend.admin.dto;

import com.idtc.backend.auth.entity.UserStatus;
import jakarta.validation.constraints.NotNull;

public record UserStatusRequest(@NotNull UserStatus status) {}
