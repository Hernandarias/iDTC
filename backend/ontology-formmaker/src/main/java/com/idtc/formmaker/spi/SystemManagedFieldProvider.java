package com.idtc.formmaker.spi;

import com.idtc.formmaker.submission.dto.SemanticValueSubmission;
import java.util.List;
import java.util.Optional;

public interface SystemManagedFieldProvider {
    boolean supports(SystemManagedFieldContext context);

    default Optional<List<SemanticValueSubmission>> resolve(SystemManagedFieldContext context) {
        return Optional.empty();
    }
}
