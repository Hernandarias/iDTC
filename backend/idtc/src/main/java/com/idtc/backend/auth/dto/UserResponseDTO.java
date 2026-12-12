package com.idtc.backend.auth.dto;

public record UserResponseDTO(
    Long id,
    String email,
    String document,
    String firstName,
    String lastName,
    String institution,
    String status,
    String preferredLocale,
    boolean mustChangePassword,
    String role
) {}
