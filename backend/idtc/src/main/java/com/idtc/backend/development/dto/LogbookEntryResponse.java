package com.idtc.backend.development.dto;

import java.time.Instant;

public record LogbookEntryResponse(
    String id,
    Instant date,
    String description,
    LogbookAuthorResponse author,
    boolean editable
) {}
