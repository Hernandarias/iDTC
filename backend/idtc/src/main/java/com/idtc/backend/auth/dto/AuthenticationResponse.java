package com.idtc.backend.auth.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;

public record AuthenticationResponse(
    String jwtToken,
    @JsonIgnore String refreshToken,
    long expiresIn,
    boolean mustChangePassword,
    String sessionId
) {}
