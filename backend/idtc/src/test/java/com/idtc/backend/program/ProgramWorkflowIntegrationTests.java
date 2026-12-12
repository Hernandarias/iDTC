package com.idtc.backend.program;

import static com.idtc.backend.support.AcademicFormFixtures.completeProgramRoot;
import static com.idtc.backend.support.AcademicFormFixtures.withLiterals;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.idtc.backend.collaboration.dto.VersionedFormSubmissionRequest;
import com.idtc.backend.form.IdtcFormKeys;
import com.idtc.backend.program.dto.ProgramResponse;
import com.idtc.backend.semantic.model.Vocabulary;
import com.idtc.backend.shared.api.ApiException;
import com.idtc.backend.shared.model.PublicationStatus;
import com.idtc.backend.support.AcademicTestSupport;
import com.idtc.formmaker.submission.dto.FormSubmissionRequest;
import com.idtc.formmaker.submission.dto.SemanticResourceSubmission;
import com.idtc.formmaker.submission.dto.SemanticValueSubmission;
import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ProgramWorkflowIntegrationTests extends AcademicTestSupport {

    @Test
    void draftProgramCanBeUpdatedValidatedAndPublished() {
        long formVersionId = forms.activeVersionId(IdtcFormKeys.PROGRAM_CREATE);
        var draft = programs.create(
            new FormSubmissionRequest(
                formVersionId,
                new SemanticResourceSubmission(null, Vocabulary.PROGRAM, Map.of())
            )
        );
        assertThat(draft.status()).isEqualTo(PublicationStatus.DRAFT);
        assertThat(programs.validate(draft.id(), "es").publishable()).isFalse();

        var completed = programs.update(
            draft.id(),
            new VersionedFormSubmissionRequest(
                draft.contentVersion(),
                formVersionId,
                completeProgramRoot(draft.root().id(), "Algoritmos y Estructuras")
            )
        );
        assertThat(programs.validate(completed.id(), "es").publishable()).isTrue();

        ProgramResponse published = programs.publish(completed.id(), "es");
        assertThat(published.status()).isEqualTo(PublicationStatus.PUBLISHED);
        assertThat(programs.get(published.id()).name()).isEqualTo("Algoritmos y Estructuras");
    }

    @Test
    void publishedProgramRejectsContentEditsAndCanBeArchived() {
        ProgramResponse published = createPublishedProgram("Ingeniería de Software");
        long formVersionId = forms.activeVersionId(IdtcFormKeys.PROGRAM_EDIT);

        assertThatThrownBy(() ->
            programs.update(
                published.id(),
                new VersionedFormSubmissionRequest(
                    published.contentVersion(),
                    formVersionId,
                    withLiterals(published.root(), Map.of(Vocabulary.NAME, "Intento de edición"))
                )
            )
        ).isInstanceOf(ApiException.class);

        ProgramResponse archived = programs.archive(published.id());
        assertThat(archived.status()).isEqualTo(PublicationStatus.ARCHIVED);
        assertThat(
            programs.list("Ingeniería de Software", List.of(PublicationStatus.ARCHIVED), false, 0, 10).items()
        )
            .extracting("id")
            .contains(archived.id());
    }

    @Test
    void derivedCreditsRoundUpFromTotalHoursAndIgnoreSubmittedValue() {
        long formVersionId = forms.activeVersionId(IdtcFormKeys.PROGRAM_CREATE);
        SemanticResourceSubmission submitted = withLiterals(
            completeProgramRoot(null, "Sistemas Distribuidos"),
            Map.of(Vocabulary.TOTAL_HOURS, 151, Vocabulary.CREDITS, 999)
        );

        ProgramResponse draft = programs.create(new FormSubmissionRequest(formVersionId, submitted));

        assertThat(draft.root().properties().get(Vocabulary.CREDITS))
            .extracting(SemanticValueSubmission::literal)
            .containsExactly(BigInteger.valueOf(11));
    }
}
