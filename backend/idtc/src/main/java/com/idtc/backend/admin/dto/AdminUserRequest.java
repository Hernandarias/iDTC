package com.idtc.backend.admin.dto;

import com.idtc.backend.auth.dto.PasswordPolicy;
import com.idtc.backend.auth.entity.UserStatus;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record AdminUserRequest(
    @NotBlank @Email @Size(max = 255) String email,
    @NotBlank @Size(max = 50) @Pattern(regexp = "[A-Za-z0-9.-]+") String document,
    @NotBlank @Size(max = 100) String firstName,
    @NotBlank @Size(max = 100) String lastName,
    @NotBlank @Size(max = 255) String institution,
    @NotNull UserStatus status,
    @NotBlank @Pattern(regexp = "[A-Za-z]{2,3}(?:-[A-Za-z0-9]{2,8})*") String preferredLocale,
    @NotBlank @Pattern(regexp = "ADMIN|TEACHER|STUDENT") String role,
    @Size(min = PasswordPolicy.MIN_LENGTH, max = PasswordPolicy.MAX_LENGTH)
    @Pattern(regexp = PasswordPolicy.LETTER_AND_DIGIT)
    String password
) {}
