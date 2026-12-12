package com.idtc.backend.program.service;

import com.idtc.backend.collaboration.dto.AcademicContentStateResponse;
import com.idtc.backend.collaboration.dto.VersionedFormSubmissionRequest;
import com.idtc.backend.collaboration.model.AcademicAccessRole;
import com.idtc.backend.collaboration.model.AcademicResourceType;
import com.idtc.backend.collaboration.service.AcademicAccessService;
import com.idtc.backend.form.IdtcFormKeys;
import com.idtc.backend.program.dto.CopyProgramRequest;
import com.idtc.backend.program.dto.ProgramResponse;
import com.idtc.backend.program.dto.ProgramSummaryResponse;
import com.idtc.backend.program.model.Program;
import com.idtc.backend.semantic.model.Vocabulary;
import com.idtc.backend.semantic.persistence.AcademicGraphRepository;
import com.idtc.backend.semantic.persistence.AcademicGraphRepository.ContentCommitException;
import com.idtc.backend.semantic.service.SemanticGraphPersistenceService;
import com.idtc.backend.shared.api.ApiException;
import com.idtc.backend.shared.api.PageResponse;
import com.idtc.backend.shared.model.PublicationStatus;
import com.idtc.formmaker.form.dto.FormNodeDto;
import com.idtc.formmaker.form.entity.FormOperation;
import com.idtc.formmaker.form.service.FormDefinitionService;
import com.idtc.formmaker.semantic.service.SemanticPublicationValidator;
import com.idtc.formmaker.submission.dto.FormSubmissionRequest;
import com.idtc.formmaker.submission.dto.SemanticResourceSubmission;
import com.idtc.formmaker.submission.dto.SemanticValidationResponse;
import com.idtc.formmaker.submission.dto.SemanticValueSubmission;
import com.idtc.formmaker.submission.service.SemanticSubmissionCloner;
import com.idtc.formmaker.submission.service.SemanticSubmissionValidationService;
import cz.cvut.kbss.ontodriver.model.LangString;
import cz.cvut.kbss.ontodriver.model.Literal;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class ProgramService {

    private final AcademicGraphRepository repository;
    private final SemanticSubmissionValidationService submissionValidation;
    private final SemanticGraphPersistenceService semanticGraph;
    private final SemanticSubmissionCloner submissionCloner;
    private final SemanticPublicationValidator publicationValidator;
    private final FormDefinitionService forms;
    private final AcademicAccessService access;
    private final String semanticRelease;

    public ProgramService(
        AcademicGraphRepository repository,
        SemanticSubmissionValidationService submissionValidation,
        SemanticGraphPersistenceService semanticGraph,
        SemanticSubmissionCloner submissionCloner,
        SemanticPublicationValidator publicationValidator,
        FormDefinitionService forms,
        AcademicAccessService access,
        @Value("${app.semantic.release}") String semanticRelease
    ) {
        this.repository = repository;
        this.submissionValidation = submissionValidation;
        this.semanticGraph = semanticGraph;
        this.submissionCloner = submissionCloner;
        this.publicationValidator = publicationValidator;
        this.forms = forms;
        this.access = access;
        this.semanticRelease = semanticRelease;
    }

    public PageResponse<ProgramSummaryResponse> list(
        String search,
        Collection<PublicationStatus> statuses,
        boolean editableOnly,
        int page,
        int size
    ) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 50);
        String query = clean(search);
        Set<PublicationStatus> allowedStatuses = EnumSet.noneOf(PublicationStatus.class);
        if (statuses != null) {
            for (PublicationStatus item : statuses) {
                if (item != null) {
                    allowedStatuses.add(item);
                }
            }
        }
        List<AccessibleProgram> matches = new ArrayList<>();
        for (AccessibleProgram entry : accessiblePrograms()) {
            Program program = entry.program();
            PublicationStatus programStatus = status(program);
            if (editableOnly && !entry.role().canEdit()) {
                continue;
            }
            if (!allowedStatuses.isEmpty() && !allowedStatuses.contains(programStatus)) {
                continue;
            }
            if (query != null && !contains(program.getName(), query)) {
                continue;
            }
            matches.add(entry);
        }
        matches.sort(
            Comparator.comparing(
                entry -> instant(entry.program().getUpdatedAt()),
                Comparator.nullsLast(Comparator.reverseOrder())
            )
        );
        int from = Math.min(safePage * safeSize, matches.size());
        int to = Math.min(from + safeSize, matches.size());
        List<AccessibleProgram> pageEntries = matches.subList(from, to);
        Map<URI, String> areaNames = repository.findProgramAreaNames(
            pageEntries
                .stream()
                .map(entry -> entry.program().getId())
                .toList()
        );
        List<ProgramSummaryResponse> items = new ArrayList<>(pageEntries.size());
        for (AccessibleProgram entry : pageEntries) {
            Program program = entry.program();
            items.add(
                new ProgramSummaryResponse(
                    localId(program.getId()),
                    program.getName(),
                    status(program),
                    entry.role(),
                    storedDecimal(program, Vocabulary.CREDITS),
                    areaNames.get(program.getId()),
                    instant(program.getUpdatedAt())
                )
            );
        }
        int totalPages = 0;
        if (!matches.isEmpty()) {
            totalPages = (int) Math.ceil(matches.size() / (double) safeSize);
        }
        return new PageResponse<>(List.copyOf(items), safePage, safeSize, matches.size(), totalPages);
    }

    public ProgramResponse get(String id) {
        return response(accessibleProgram(id));
    }

    public ProgramResponse create(FormSubmissionRequest request) {
        SemanticSubmissionValidationService.ValidatedSubmission validated = submissionValidation.validate(
            request.formVersionId(),
            request.root(),
            Vocabulary.PROGRAM,
            FormOperation.CREATE
        );
        String now = Instant.now().toString();
        Program program = new Program();
        program.setId(programUri(UUID.randomUUID().toString()));
        program.setOwnerEmail(currentEmail());
        program.setStatus(PublicationStatus.DRAFT.name());
        program.setFormVersionId(request.formVersionId());
        program.setSemanticRelease(semanticRelease);
        program.setCreatedAt(now);
        program.setUpdatedAt(now);
        program.setContentVersion(0L);

        SemanticGraphPersistenceService.GraphChanges changes = applyProgramGraph(
            program,
            request.root(),
            validated.form().nodes()
        );
        repository.persistProgram(program, changes.resources());
        return response(accessibleProgram(localId(program.getId())));
    }

    public ProgramResponse update(String id, VersionedFormSubmissionRequest request) {
        Program program = editableProgram(id);
        requireRoot(program.getId(), request.root());
        FormOperation operation = FormOperation.CREATE;
        if (status(program) == PublicationStatus.PUBLISHED) {
            operation = FormOperation.EDIT;
        }
        SemanticSubmissionValidationService.ValidatedSubmission validated = submissionValidation.validate(
            request.formVersionId(),
            request.root(),
            Vocabulary.PROGRAM,
            operation
        );
        SemanticGraphPersistenceService.GraphChanges changes = applyProgramGraph(
            program,
            request.root(),
            validated.form().nodes()
        );
        program.setFormVersionId(request.formVersionId());
        program.setUpdatedAt(Instant.now().toString());
        try {
            repository.mergeProgramContent(
                program,
                request.expectedContentVersion(),
                changes.resources(),
                changes.removedOwnedResources()
            );
        } catch (AcademicGraphRepository.ContentCommitException exception) {
            throw staleContent();
        }
        return response(accessibleProgram(id));
    }

    public SemanticValidationResponse validate(String id, String language) {
        Program program = accessibleProgram(id);
        access.requireEdit(AcademicResourceType.PROGRAM, program.getId(), program.getOwnerEmail());
        SemanticResourceSubmission root = semanticGraph.readFull(
            program,
            Vocabulary.PROGRAM,
            program.getId()
        );
        return publicationValidator.validate(root, formVersionFor(program), language);
    }

    public ProgramResponse publish(String id, String language) {
        Program program = ownerProgram(id);
        if (status(program) == PublicationStatus.ARCHIVED) {
            throw conflict("PROGRAM_ARCHIVED", "El programa está archivado.");
        }
        if (status(program) != PublicationStatus.DRAFT) {
            throw conflict("PROGRAM_STATUS_TRANSITION_INVALID", "El programa ya no está en borrador.");
        }
        SemanticResourceSubmission root = semanticGraph.readFull(
            program,
            Vocabulary.PROGRAM,
            program.getId()
        );
        publicationValidator.requirePublishable(
            root,
            formVersionFor(program),
            language,
            "Revisá los datos del programa antes de publicarlo.",
            "Review the program data before publishing it."
        );
        String now = Instant.now().toString();
        program.setStatus(PublicationStatus.PUBLISHED.name());
        program.setPublishedAt(now);
        program.setUpdatedAt(now);
        program.setFormVersionId(forms.activeVersionId(IdtcFormKeys.PROGRAM_EDIT));
        try {
            repository.mergeProgram(program, List.of(), List.of());
        } catch (ContentCommitException exception) {
            throw staleContent();
        }
        return response(accessibleProgram(id));
    }

    public ProgramResponse copy(String id, CopyProgramRequest request) {
        Program source = accessibleProgram(id);

        if (status(source) == PublicationStatus.DRAFT) {
            throw conflict(
                "PROGRAM_COPY_REQUIRES_PUBLISHED_OR_ARCHIVED",
                "Sólo se puede duplicar un programa publicado o archivado."
            );
        }
        URI targetId = programUri(UUID.randomUUID().toString());
        SemanticResourceSubmission sourceRoot = semanticGraph.readFull(
            source,
            Vocabulary.PROGRAM,
            source.getId()
        );
        SemanticResourceSubmission clone = submissionCloner.clone(sourceRoot, targetId);
        String requestedName = clean(request.name());
        if (requestedName != null) {
            clone = withLiteral(clone, Vocabulary.NAME, requestedName);
        }

        String now = Instant.now().toString();
        Program target = new Program();
        target.setId(targetId);
        target.setOwnerEmail(currentEmail());
        target.setStatus(PublicationStatus.DRAFT.name());
        target.setFormVersionId(forms.activeVersionId(IdtcFormKeys.PROGRAM_CREATE));
        target.setSemanticRelease(semanticRelease);
        target.setCreatedAt(now);
        target.setUpdatedAt(now);
        target.setContentVersion(0L);
        SemanticGraphPersistenceService.GraphChanges changes = semanticGraph.applyFull(
            target,
            Vocabulary.PROGRAM,
            clone,
            targetId
        );
        requireName(target.getName());
        repository.persistProgram(target, changes.resources());
        return response(accessibleProgram(localId(targetId)));
    }

    public ProgramResponse archive(String id) {
        Program program = ownerProgram(id);
        if (status(program) == PublicationStatus.ARCHIVED) {
            return response(program);
        }
        program.setStatus(PublicationStatus.ARCHIVED.name());
        program.setUpdatedAt(Instant.now().toString());
        try {
            repository.mergeProgram(program, List.of(), List.of());
        } catch (ContentCommitException exception) {
            throw staleContent();
        }
        return response(accessibleProgram(id));
    }

    public AcademicContentStateResponse contentState(String id) {
        Program program = accessibleProgram(id);
        AcademicAccessRole role = access.requireRead(
            AcademicResourceType.PROGRAM,
            program.getId(),
            program.getOwnerEmail()
        );
        return new AcademicContentStateResponse(
            String.valueOf(contentVersion(program)),
            status(program).name(),
            role
        );
    }

    private ProgramResponse response(Program program) {
        Long formVersionId = formVersionFor(program);
        List<FormNodeDto> nodes = formNodes(formVersionId);
        SemanticResourceSubmission root = semanticGraph.readForForm(
            program,
            Vocabulary.PROGRAM,
            nodes,
            program.getId()
        );
        return new ProgramResponse(
            localId(program.getId()),
            program.getName(),
            status(program),
            program.getOwnerEmail(),
            access.requireRead(AcademicResourceType.PROGRAM, program.getId(), program.getOwnerEmail()),
            contentVersion(program),
            instant(program.getCreatedAt()),
            instant(program.getUpdatedAt()),
            instant(program.getPublishedAt()),
            formVersionId,
            root
        );
    }

    private Long formVersionFor(Program program) {
        if (status(program) == PublicationStatus.DRAFT) {
            return forms.activeVersionId(IdtcFormKeys.PROGRAM_CREATE);
        }
        if (status(program) == PublicationStatus.PUBLISHED) {
            return forms.activeVersionId(IdtcFormKeys.PROGRAM_EDIT);
        }
        return program.getFormVersionId();
    }

    private List<FormNodeDto> formNodes(Long formVersionId) {
        return forms
            .findTreeByVersionId(formVersionId)
            .map(FormDefinitionService.FormTree::nodes)
            .orElseThrow(() ->
                conflict(
                    "FORM_VERSION_NOT_FOUND",
                    "No se encontró la versión del formulario utilizada por el programa."
                )
            );
    }

    private SemanticGraphPersistenceService.GraphChanges applyProgramGraph(
        Program program,
        SemanticResourceSubmission root,
        List<FormNodeDto> nodes
    ) {
        try {
            return semanticGraph.apply(program, Vocabulary.PROGRAM, root, nodes, program.getId());
        } catch (SemanticGraphPersistenceService.ReadOnlyFieldException exception) {
            throw new ApiException(
                HttpStatus.CONFLICT,
                "PROGRAM_FIELD_READ_ONLY",
                "El campo es de solo lectura y no se puede modificar."
            );
        }
    }

    private Program accessibleProgram(String id) {
        Program program = repository
            .findProgram(programUri(id))
            .orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "PROGRAM_NOT_FOUND", "No se encontró el programa.")
            );
        access.requireRead(AcademicResourceType.PROGRAM, program.getId(), program.getOwnerEmail());
        return program;
    }

    private Program ownerProgram(String id) {
        Program program = accessibleProgram(id);
        access.requireOwner(AcademicResourceType.PROGRAM, program.getId(), program.getOwnerEmail());
        return program;
    }

    private Program editableProgram(String id) {
        Program program = accessibleProgram(id);
        access.requireEdit(AcademicResourceType.PROGRAM, program.getId(), program.getOwnerEmail());
        if (status(program) == PublicationStatus.ARCHIVED) {
            throw conflict("PROGRAM_ARCHIVED", "El programa está archivado.");
        }
        return program;
    }

    private List<AccessibleProgram> accessiblePrograms() {
        Map<URI, AccessibleProgram> programs = new LinkedHashMap<>();
        for (Program program : repository.findProgramsByOwner(currentEmail())) {
            programs.put(program.getId(), new AccessibleProgram(program, AcademicAccessRole.OWNER));
        }
        for (Map.Entry<URI, AcademicAccessRole> shared : access
            .sharedRoles(AcademicResourceType.PROGRAM)
            .entrySet()) {
            if (programs.containsKey(shared.getKey())) {
                continue;
            }
            repository
                .findProgram(shared.getKey())
                .ifPresent(program ->
                    programs.put(program.getId(), new AccessibleProgram(program, shared.getValue()))
                );
        }
        return List.copyOf(programs.values());
    }

    private BigDecimal storedDecimal(Program program, String propertyIri) {
        Set<Object> values = program.getProperties().get(propertyIri);
        if (values == null || values.isEmpty()) {
            return null;
        }
        for (Object raw : values) {
            if (raw == null) {
                continue;
            }
            String text;
            if (raw instanceof Literal literal) {
                text = literal.getLexicalForm();
            } else if (raw instanceof LangString langString) {
                text = langString.getValue();
            } else {
                text = String.valueOf(raw);
            }
            try {
                return new BigDecimal(text.trim());
            } catch (NumberFormatException ignored) {
                //omitir valores almacenados no numéricos
            }
        }
        return null;
    }

    private record AccessibleProgram(Program program, AcademicAccessRole role) {}

    private long contentVersion(Program program) {
        if (program.getContentVersion() == null) {
            return 0L;
        } else {
            return program.getContentVersion();
        }
    }

    private PublicationStatus status(Program program) {
        try {
            return PublicationStatus.valueOf(program.getStatus());
        } catch (RuntimeException exception) {
            return PublicationStatus.DRAFT;
        }
    }

    private SemanticResourceSubmission withLiteral(
        SemanticResourceSubmission root,
        String propertyIri,
        Object value
    ) {
        Map<String, List<SemanticValueSubmission>> properties = new LinkedHashMap<>(root.properties());
        properties.put(propertyIri, List.of(SemanticValueSubmission.ofLiteral(value)));
        return new SemanticResourceSubmission(root.id(), root.classIri(), properties);
    }

    private void requireRoot(URI expected, SemanticResourceSubmission root) {
        if (root.id() == null || !expected.toString().equals(root.id())) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "SUBMISSION_ROOT_ID_INVALID",
                "El formulario no corresponde al programa solicitado."
            );
        }
    }

    private void requireName(String name) {
        if (name == null || name.isBlank()) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "PROGRAM_NAME_REQUIRED",
                "El nombre es obligatorio."
            );
        }
    }

    private boolean contains(String value, String query) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT));
    }

    private String clean(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private URI programUri(String id) {
        return URI.create(Vocabulary.DATA + "programs/" + id);
    }

    private String localId(URI id) {
        String value = id.toString();
        int split = value.lastIndexOf('/');
        if (split < 0) {
            return value;
        }
        return value.substring(split + 1);
    }

    private Instant instant(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return Instant.parse(value);
    }

    private String currentEmail() {
        return access.currentEmail();
    }

    private ApiException staleContent() {
        return new ApiException(
            HttpStatus.CONFLICT,
            "ACADEMIC_CONTENT_STALE",
            "El contenido cambió desde que abriste el formulario. Recargá la página para continuar."
        );
    }

    private ApiException conflict(String code, String message) {
        return new ApiException(HttpStatus.CONFLICT, code, message);
    }
}
