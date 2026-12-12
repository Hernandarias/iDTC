package com.idtc.backend.support;

import static com.idtc.backend.support.AcademicFormFixtures.PRESENTIAL;
import static com.idtc.backend.support.AcademicFormFixtures.completeProgramRoot;
import static com.idtc.backend.support.AcademicFormFixtures.withLiterals;
import static com.idtc.backend.support.AcademicFormFixtures.withReference;
import static org.assertj.core.api.Assertions.assertThat;

import com.idtc.backend.auth.entity.User;
import com.idtc.backend.auth.entity.UserStatus;
import com.idtc.backend.auth.repository.RoleRepository;
import com.idtc.backend.auth.repository.UserRepository;
import com.idtc.backend.development.dto.CreatePlanningRevisionRequest;
import com.idtc.backend.development.dto.PlanningRevisionTemplateResponse;
import com.idtc.backend.form.IdtcFormKeys;
import com.idtc.backend.planning.dto.CreatePlanningRequest;
import com.idtc.backend.planning.dto.PlanningResponse;
import com.idtc.backend.planning.service.PlanningService;
import com.idtc.backend.program.dto.ProgramResponse;
import com.idtc.backend.program.service.ProgramService;
import com.idtc.backend.semantic.model.Vocabulary;
import com.idtc.formmaker.form.service.FormDefinitionService;
import com.idtc.formmaker.submission.dto.FormSubmissionRequest;
import com.idtc.formmaker.submission.dto.SemanticResourceSubmission;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

@IdtcIntegrationTest
public abstract class AcademicTestSupport {

    private static final String START_DATE = Vocabulary.IDTC + "fechaInicio";
    private static final String END_DATE = Vocabulary.IDTC + "fechaFin";

    @Autowired
    protected ProgramService programs;

    @Autowired
    protected PlanningService plannings;

    @Autowired
    protected FormDefinitionService forms;

    @Autowired
    private UserRepository users;

    @Autowired
    private RoleRepository roles;

    @BeforeEach
    protected void authenticateTeacher() {
        User teacher = createTeacher("Pablo", "Rodríguez");
        authenticate(teacher.getEmail());
    }

    @AfterEach
    protected void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    protected ProgramResponse createPublishedProgram(String name) {
        long formVersionId = forms.activeVersionId(IdtcFormKeys.PROGRAM_CREATE);
        ProgramResponse draft = programs.create(
            new FormSubmissionRequest(formVersionId, completeProgramRoot(null, name))
        );
        var validation = programs.validate(draft.id(), "es");
        assertThat(validation.publishable()).as(validation.results().toString()).isTrue();
        return programs.publish(draft.id(), "es");
    }

    protected PlanningResponse createPublishedPlanning(ProgramResponse program, String name) {
        PlanningResponse draft = createDraftPlanning(program, name);
        assertThat(draft.revisions()).isEmpty();
        var validation = plannings.validate(draft.id(), "es");
        assertThat(validation.publishable()).as(validation.results().toString()).isTrue();
        return plannings.publish(draft.id(), "es");
    }

    private PlanningResponse createDraftPlanning(ProgramResponse program, String name) {
        var template = plannings.template(program.id());
        SemanticResourceSubmission complete = withLiterals(
            template.root(),
            Map.of(
                Vocabulary.NAME,
                name,
                Vocabulary.YEAR,
                2026,
                Vocabulary.PERIOD,
                "SegundoSemestre",
                START_DATE,
                "2026-08-01T08:00:00Z",
                END_DATE,
                "2026-12-15T18:00:00Z"
            )
        );
        complete = withReference(complete, Vocabulary.PLANNING_MODALITY, PRESENTIAL);
        return plannings.create(new CreatePlanningRequest(program.id(), template.formVersionId(), complete));
    }

    protected User createTeacher(String firstName, String lastName) {
        String id = UUID.randomUUID().toString();
        User user = new User();
        user.setEmail(firstName.toLowerCase(Locale.ROOT) + "." + id + "@idtc.edu.uy");
        user.setDocument("TEST-" + id.substring(0, 18));
        user.setPassword("not-used");
        user.setFirstName(firstName);
        user.setLastName(lastName);
        user.setInstitution("iDTC");
        user.setStatus(UserStatus.ACTIVE);
        user.setRole(roles.findByName("TEACHER").orElseThrow());
        return users.save(user);
    }

    protected void authenticate(String email) {
        var principal = new org.springframework.security.core.userdetails.User(
            email,
            "not-used",
            List.of(new SimpleGrantedAuthority("ROLE_TEACHER"))
        );
        SecurityContextHolder.getContext().setAuthentication(
            new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities())
        );
    }

    protected CreatePlanningRevisionRequest revisionRequest(
        PlanningRevisionTemplateResponse template,
        String rationale
    ) {
        return new CreatePlanningRevisionRequest(
            template.expectedRevisionId(),
            rationale,
            template.formVersionId(),
            template.root()
        );
    }
}
