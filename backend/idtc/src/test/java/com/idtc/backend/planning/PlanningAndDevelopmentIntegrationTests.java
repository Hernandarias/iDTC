package com.idtc.backend.planning;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.idtc.backend.collaboration.dto.CollaborationItemRequest;
import com.idtc.backend.collaboration.dto.CreateCollaborationsRequest;
import com.idtc.backend.collaboration.model.AcademicCollaborationRole;
import com.idtc.backend.collaboration.model.AcademicResourceType;
import com.idtc.backend.collaboration.service.AcademicCollaborationService;
import com.idtc.backend.development.dto.CreateDevelopmentRequest;
import com.idtc.backend.development.dto.DevelopmentResponse;
import com.idtc.backend.development.dto.LogbookEntryRequest;
import com.idtc.backend.development.dto.PlanningRevisionTemplateResponse;
import com.idtc.backend.development.model.DevelopmentStatus;
import com.idtc.backend.development.service.DevelopmentService;
import com.idtc.backend.planning.dto.PlanningResponse;
import com.idtc.backend.planning.dto.RevisionSummaryResponse;
import com.idtc.backend.program.dto.ProgramResponse;
import com.idtc.backend.shared.api.ApiException;
import com.idtc.backend.shared.model.PublicationStatus;
import com.idtc.backend.support.AcademicTestSupport;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class PlanningAndDevelopmentIntegrationTests extends AcademicTestSupport {

    @Autowired
    private DevelopmentService developments;

    @Autowired
    private AcademicCollaborationService collaborations;

    @Test
    void planningPublishesFromPublishedProgramWithoutCreatingRevisions() {
        ProgramResponse program = createPublishedProgram("Bases de Datos");
        PlanningResponse planning = createPublishedPlanning(program, "Bases de Datos 2026");

        assertThat(planning.status()).isEqualTo(PublicationStatus.PUBLISHED);
        assertThat(planning.programId()).isEqualTo(program.id());
        assertThat(planning.revisions()).isEmpty();
        assertThat(planning.selectedRevision()).isNull();
    }

    @Test
    void developmentStartsActiveFromOriginalAndRecordsLogbookOnFirstRevision() {
        PlanningResponse planning = createPublishedPlanning(
            createPublishedProgram("Redes de Computadoras"),
            "Redes 2026"
        );

        DevelopmentResponse development = developments.create(
            new CreateDevelopmentRequest("Grupo matutino", planning.id(), null)
        );
        assertThat(development.status()).isEqualTo(DevelopmentStatus.ACTIVE);
        assertThat(development.initialRevision()).isNull();
        assertThat(development.currentRevision()).isNull();

        developments.addLogbook(
            development.id(),
            new LogbookEntryRequest("Inicio de clases sin novedades.", Instant.parse("2026-08-10T12:00:00Z"))
        );

        PlanningRevisionTemplateResponse template = developments.revisionTemplate(development.id());
        DevelopmentResponse withRevision = developments.createRevision(
            development.id(),
            revisionRequest(template, "Se ajusta cronograma de laboratorio"),
            "es"
        );

        assertThat(withRevision.initialRevision()).isNull();
        assertThat(withRevision.currentRevision().number()).isEqualTo(1);
        assertThat(withRevision.currentRevision().parentRevisionId()).isNull();
        assertThat(withRevision.logbook()).hasSize(2);
        assertThat(withRevision.logbook())
            .extracting(entry -> entry.description())
            .contains("Se ajusta cronograma de laboratorio");

        DevelopmentResponse renamed = developments.rename(development.id(), "Grupo matutino A");
        assertThat(renamed.name()).isEqualTo("Grupo matutino A");
        assertThat(renamed.currentRevision().number()).isEqualTo(1);
    }

    @Test
    void concurrentChangesAndBranchesPreserveEachDevelopmentHistory() {
        PlanningResponse planning = createPublishedPlanning(
            createPublishedProgram("Sistemas"),
            "Sistemas 2026"
        );
        String morningId = developments
            .create(new CreateDevelopmentRequest("Mañana", planning.id(), null))
            .id();
        var original = developments.revisionTemplate(morningId);
        var first = developments.createRevision(morningId, revisionRequest(original, "Ajuste común"), "es");
        String firstId = first.currentRevision().id();

        assertThatThrownBy(() ->
            developments.createRevision(morningId, revisionRequest(original, "Edición obsoleta"), "es")
        ).isInstanceOfSatisfying(ApiException.class, error ->
            assertThat(error.getCode()).isEqualTo("ACADEMIC_CONTENT_STALE")
        );

        var second = developments.createRevision(
            morningId,
            revisionRequest(developments.revisionTemplate(morningId), "Cambio de horario"),
            "es"
        );
        var evening = developments.create(new CreateDevelopmentRequest("Tarde", planning.id(), firstId));
        var branch = developments.createRevision(
            evening.id(),
            revisionRequest(developments.revisionTemplate(evening.id()), "Cambio de salón"),
            "es"
        );

        var morning = developments.get(morningId);
        assertThat(morning.initialRevision()).isNull();
        assertThat(morning.currentRevision().parentRevisionId()).isEqualTo(firstId);
        assertThat(morning.revisionHistory())
            .extracting(RevisionSummaryResponse::id)
            .containsExactly(firstId, second.currentRevision().id());
        assertThat(morning.logbook()).hasSize(2);
        assertThat(branch.initialRevision().id()).isEqualTo(firstId);
        assertThat(branch.currentRevision().parentRevisionId()).isEqualTo(firstId);
        assertThat(branch.revisionHistory())
            .extracting(RevisionSummaryResponse::number)
            .containsExactly(1, 3);
        assertThat(branch.logbook()).hasSize(1);
    }

    @Test
    void collaboratorPermissionsGrantReadAccessAndBlockOwnerOnlyActions() {
        PlanningResponse planning = createPublishedPlanning(
            createPublishedProgram("Arquitectura de Computadoras"),
            "Arquitectura 2026"
        );
        DevelopmentResponse development = developments.create(
            new CreateDevelopmentRequest("Grupo vespertino", planning.id(), null)
        );
        var reader = createTeacher("Laura", "Gómez");

        collaborations.createBatch(
            AcademicResourceType.DEVELOPMENT,
            development.id(),
            new CreateCollaborationsRequest(
                List.of(new CollaborationItemRequest(reader.getId(), AcademicCollaborationRole.READER))
            )
        );

        authenticate(reader.getEmail());
        assertThat(developments.get(development.id()).name()).isEqualTo("Grupo vespertino");
        assertThatThrownBy(() -> developments.rename(development.id(), "Sin permiso")).isInstanceOf(
            ApiException.class
        );
    }
}
