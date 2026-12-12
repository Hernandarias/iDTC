package com.idtc.backend.admin.dto;

public record CreatedUserResponse(AdminUserResponse user, String temporaryPassword) {}
