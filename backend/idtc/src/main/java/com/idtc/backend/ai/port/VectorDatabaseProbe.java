package com.idtc.backend.ai.port;

import com.idtc.backend.ai.model.SemanticIndexStatus;

public interface VectorDatabaseProbe {
    SemanticIndexStatus status();
}
