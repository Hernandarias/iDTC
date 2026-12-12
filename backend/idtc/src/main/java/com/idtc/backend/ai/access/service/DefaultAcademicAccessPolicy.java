package com.idtc.backend.ai.access.service;

import com.idtc.backend.ai.access.model.SourceActor;
import com.idtc.backend.ai.access.model.SourceActorRole;
import com.idtc.backend.ai.access.port.AcademicAccessPolicy;
import com.idtc.backend.ai.access.port.PlanningAccessReader;
import com.idtc.backend.ai.catalog.model.ControlledSource;
import org.springframework.stereotype.Service;

@Service
public class DefaultAcademicAccessPolicy implements AcademicAccessPolicy {

    private final PlanningAccessReader planningAccessReader;

    public DefaultAcademicAccessPolicy(PlanningAccessReader planningAccessReader) {
        this.planningAccessReader = planningAccessReader;
    }

    @Override
    public boolean canConsultProgram(SourceActor actor, String programId) {
        if (actor == null || programId == null || programId.isBlank()) {
            return false;
        }
        return switch (actor.role()) {
            case ADMIN -> planningAccessReader.programBelongsToInstitution(programId, actor.institutionKey());
            case TEACHER -> planningAccessReader.canTeacherConsultProgram(actor.email(), programId);
            case STUDENT, UNKNOWN -> false;
        };
    }

    @Override
    public boolean canConsultPlanning(SourceActor actor, String planningId) {
        if (actor == null || planningId == null || planningId.isBlank()) {
            return false;
        }
        return switch (actor.role()) {
            case ADMIN -> planningAccessReader.belongsToInstitution(planningId, actor.institutionKey());
            case TEACHER -> planningAccessReader.canTeacherConsult(actor.email(), planningId);
            case STUDENT -> planningAccessReader.canStudentConsult(actor.email(), planningId);
            case UNKNOWN -> false;
        };
    }

    @Override
    public boolean canManage(SourceActor actor, ControlledSource source) {
        if (actor == null || source == null) {
            return false;
        }
        return actor.role() == SourceActorRole.ADMIN && source.programId() == null;
    }

    @Override
    public boolean canConsultDevelopment(SourceActor actor, String developmentId) {
        if (actor == null || developmentId == null || developmentId.isBlank()) {
            return false;
        }
        return switch (actor.role()) {
            case ADMIN -> planningAccessReader.developmentBelongsToInstitution(
                developmentId,
                actor.institutionKey()
            );
            case TEACHER -> planningAccessReader.canTeacherConsultDevelopment(actor.email(), developmentId);
            case STUDENT, UNKNOWN -> false;
        };
    }

    @Override
    public boolean canAudit(SourceActor actor, ControlledSource source) {
        if (actor == null || source == null) {
            return false;
        }
        return actor.role() == SourceActorRole.ADMIN && source.programId() == null;
    }

    @Override
    public boolean canConsult(SourceActor actor, ControlledSource source) {
        if (actor == null || source == null || !source.enabled() || source.programId() != null) {
            return false;
        }
        return switch (actor.role()) {
            case ADMIN, TEACHER -> true;
            case STUDENT, UNKNOWN -> false;
        };
    }
}
