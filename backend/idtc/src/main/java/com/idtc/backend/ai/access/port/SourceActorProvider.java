package com.idtc.backend.ai.access.port;

import com.idtc.backend.ai.access.model.SourceActor;

public interface SourceActorProvider {
    SourceActor currentActor();
}
