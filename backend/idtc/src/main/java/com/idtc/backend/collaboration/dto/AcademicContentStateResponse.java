package com.idtc.backend.collaboration.dto;

import com.idtc.backend.collaboration.model.AcademicAccessRole;

public record AcademicContentStateResponse(String token, String status, AcademicAccessRole accessRole) {}
