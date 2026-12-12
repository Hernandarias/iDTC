package com.idtc.formmaker.form.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.List;

public record FormDraftRequest(@NotNull List<@Valid FormNodeDto> nodes) {}
