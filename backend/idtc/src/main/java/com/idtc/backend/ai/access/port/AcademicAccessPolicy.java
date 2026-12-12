package com.idtc.backend.ai.access.port;

import com.idtc.backend.ai.access.model.SourceActor;
import com.idtc.backend.ai.catalog.model.ControlledSource;

public interface AcademicAccessPolicy {
    default boolean canConsultProgram(SourceActor actor, String programId) {
        return false;
    }

    boolean canConsultPlanning(SourceActor actor, String planningId);

    default boolean canConsultDevelopment(SourceActor actor, String developmentId) {
        return false;
    }

    boolean canManage(SourceActor actor, ControlledSource source);

    boolean canAudit(SourceActor actor, ControlledSource source);

    boolean canConsult(SourceActor actor, ControlledSource source);
}
