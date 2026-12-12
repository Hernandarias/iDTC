package com.idtc.backend.form;

import static org.assertj.core.api.Assertions.assertThat;

import com.idtc.backend.form.service.DefaultFormSeeder;
import com.idtc.backend.semantic.model.Vocabulary;
import com.idtc.backend.support.AcademicTestSupport;
import com.idtc.formmaker.form.dto.FormDraftRequest;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;

class FormDefinitionServiceIntegrationTests extends AcademicTestSupport {

    @Autowired
    private DefaultFormSeeder defaultFormSeeder;

    @Test
    void seedsAllFourAcademicFormsAndCompilesThemWithoutErrors() {
        var expectedRoots = Map.of(
            IdtcFormKeys.PROGRAM_CREATE,
            Vocabulary.PROGRAM,
            IdtcFormKeys.PROGRAM_EDIT,
            Vocabulary.PROGRAM,
            IdtcFormKeys.PLANNING,
            Vocabulary.PLANNING,
            IdtcFormKeys.PLANNING_REVISION,
            Vocabulary.PLANNING_REVISION
        );
        var formsAtStartup = forms.list();
        assertThat(formsAtStartup)
            .extracting("formKey")
            .containsExactlyInAnyOrderElementsOf(expectedRoots.keySet());

        for (var summary : formsAtStartup) {
            String key = summary.formKey();
            assertThat(forms.runtime(key, "es").targetClassIri()).isEqualTo(expectedRoots.get(key));
            var detail = forms.detail(key);
            var preview = forms.preview(key, new FormDraftRequest(detail.draftVersion().nodes()), "es");
            assertThat(preview.issues()).isEmpty();
        }
    }

    @Test
    void rerunningSeedBootstrapPreservesPublishedVersions() throws Exception {
        long programVersionBefore = forms.activeVersionId(IdtcFormKeys.PROGRAM_CREATE);

        defaultFormSeeder.run(new DefaultApplicationArguments());

        assertThat(forms.activeVersionId(IdtcFormKeys.PROGRAM_CREATE)).isEqualTo(programVersionBefore);
    }
}
