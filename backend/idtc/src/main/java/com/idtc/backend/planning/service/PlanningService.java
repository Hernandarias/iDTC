package com.idtc.backend.planning.service;

import com.idtc.backend.collaboration.dto.AcademicContentStateResponse;
import com.idtc.backend.collaboration.dto.VersionedFormSubmissionRequest;
import com.idtc.backend.collaboration.model.AcademicAccessRole;
import com.idtc.backend.collaboration.model.AcademicResourceType;
import com.idtc.backend.collaboration.service.AcademicAccessService;
import com.idtc.backend.development.model.Development;
import com.idtc.backend.development.model.DevelopmentStatus;
import com.idtc.backend.form.IdtcFormKeys;
import com.idtc.backend.planning.dto.CopyPlanningRequest;
import com.idtc.backend.planning.dto.CreatePlanningRequest;
import com.idtc.backend.planning.dto.PlanningResponse;
import com.idtc.backend.planning.dto.PlanningSummaryResponse;
import com.idtc.backend.planning.dto.PlanningTemplateResponse;
import com.idtc.backend.planning.dto.RevisionSummaryResponse;
import com.idtc.backend.planning.model.Planning;
import com.idtc.backend.planning.model.PlanningRevision;
import com.idtc.backend.program.model.Program;
import com.idtc.backend.semantic.model.Vocabulary;
import com.idtc.backend.semantic.persistence.AcademicGraphRepository;
import com.idtc.backend.semantic.persistence.AcademicGraphRepository.ContentCommitException;
import com.idtc.backend.semantic.service.SemanticGraphPersistenceService;
import com.idtc.backend.shared.api.ApiException;
import com.idtc.backend.shared.api.PageResponse;
import com.idtc.backend.shared.model.PublicationStatus;
import com.idtc.formmaker.form.entity.FormOperation;
import com.idtc.formmaker.form.service.FormDefinitionService;
import com.idtc.formmaker.semantic.service.SemanticPublicationValidator;
import com.idtc.formmaker.submission.dto.SemanticResourceSubmission;
import com.idtc.formmaker.submission.dto.SemanticValidationResponse;
import com.idtc.formmaker.submission.dto.SemanticValueSubmission;
import com.idtc.formmaker.submission.service.SemanticSubmissionValidationService;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class PlanningService {

    private final AcademicGraphRepository repository;
    private final SemanticSubmissionValidationService submissionValidation;
    private final SemanticGraphPersistenceService semanticGraph;
    private final SemanticPublicationValidator publicationValidator;
    private final PlanningSubmissionService submissions;
    private final FormDefinitionService forms;
    private final AcademicAccessService access;

    public PlanningService(
        AcademicGraphRepository repository,
        SemanticSubmissionValidationService submissionValidation,
        SemanticGraphPersistenceService semanticGraph,
        SemanticPublicationValidator publicationValidator,
        PlanningSubmissionService submissions,
        FormDefinitionService forms,
        AcademicAccessService access
    ) {
        this.repository = repository;
        this.submissionValidation = submissionValidation;
        this.semanticGraph = semanticGraph;
        this.publicationValidator = publicationValidator;
        this.submissions = submissions;
        this.forms = forms;
        this.access = access;
    }

    public PageResponse<PlanningSummaryResponse> list(
        String search,
        Collection<PublicationStatus> requestedStatuses,
        int page,
        int size
    ) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 50);
        String query = clean(search);
        Set<PublicationStatus> allowedStatuses = EnumSet.noneOf(PublicationStatus.class);
        if (requestedStatuses != null) {
            for (PublicationStatus item : requestedStatuses) {
                if (item != null) {
                    allowedStatuses.add(item);
                }
            }
        }
        Map<URI, List<Development>> developments = developmentsByPlanning();
        List<PlanningSummaryResponse> matches = new ArrayList<>();
        for (Planning planning : accessiblePlanningContexts(developments)) {
            PlanningSummaryResponse summary = summary(planning, developments);
            if (!allowedStatuses.isEmpty() && !allowedStatuses.contains(summary.status())) {
                continue;
            }
            if (
                query != null && !contains(summary.name(), query) && !contains(summary.programName(), query)
            ) {
                continue;
            }
            matches.add(summary);
        }
        matches.sort(Comparator.comparing(PlanningSummaryResponse::updatedAt).reversed());
        int from = Math.min(safePage * safeSize, matches.size());
        int to = Math.min(from + safeSize, matches.size());
        int totalPages;
        if (matches.isEmpty()) {
            totalPages = 0;
        } else {
            totalPages = (int) Math.ceil(matches.size() / (double) safeSize);
        }
        return new PageResponse<>(
            List.copyOf(matches.subList(from, to)),
            safePage,
            safeSize,
            matches.size(),
            totalPages
        );
    }

    public PlanningTemplateResponse template(String programId) {
        Program program = publishedProgram(programId);
        Long formVersionId = forms.activeVersionId(IdtcFormKeys.PLANNING);
        URI draftId = URI.create("urn:idtc:draft:planning:" + UUID.randomUUID());
        SemanticResourceSubmission source = semanticGraph.readFull(
            program,
            Vocabulary.PROGRAM,
            program.getId()
        );
        SemanticResourceSubmission root = submissions.planningFromProgram(source, draftId, formVersionId);
        return new PlanningTemplateResponse(
            localId(program.getId()),
            formVersionId,
            withProgramReference(root, program.getId())
        );
    }

    public PlanningResponse create(CreatePlanningRequest request) {
        Program program = publishedProgram(request.programId());
        SemanticSubmissionValidationService.ValidatedSubmission validated = submissionValidation.validate(
            request.formVersionId(),
            request.root(),
            Vocabulary.PLANNING,
            FormOperation.CREATE
        );
        String now = Instant.now().toString();
        Planning planning = new Planning();
        planning.setId(planningUri(UUID.randomUUID().toString()));
        planning.setProgram(program);
        planning.setFormVersionId(request.formVersionId());
        planning.setOwnerEmail(currentEmail());
        planning.setStatus(PublicationStatus.DRAFT.name());
        planning.setCreatedAt(now);
        planning.setUpdatedAt(now);
        planning.setContentVersion(0L);
        SemanticGraphPersistenceService.GraphChanges changes = semanticGraph.apply(
            planning,
            Vocabulary.PLANNING,
            request.root(),
            validated.form().nodes(),
            planning.getId()
        );
        preserveProgram(planning, program);
        repository.persistPlanning(planning, changes.resources());
        return get(localId(planning.getId()), null);
    }

    public PlanningResponse get(String id, String revisionId) {
        Planning planning = accessiblePlanning(id);
        return response(planning, selectedRevision(planning, revisionId));
    }

    public PlanningResponse copy(String id, CopyPlanningRequest request) {
        Planning source = accessiblePlanning(id);
        if (status(source) == PublicationStatus.DRAFT) {
            throw conflict(
                "PLANNING_COPY_REQUIRES_PUBLISHED_OR_ARCHIVED",
                "Sólo se puede duplicar una planificación publicada o archivada."
            );
        }
        PlanningRevision selected = selectedRevision(source, request.revisionId());
        SemanticResourceSubmission root = submissions.readPlanningFull(source);
        if (selected != null) {
            root = submissions.readRevisionFull(selected);
        }
        URI targetId = planningUri(UUID.randomUUID().toString());
        SemanticResourceSubmission clone = submissions.copyPlanning(root, targetId);
        String requestedName = clean(request.name());
        if (requestedName != null) {
            Map<String, List<SemanticValueSubmission>> properties = new LinkedHashMap<>(clone.properties());
            properties.put(Vocabulary.NAME, List.of(SemanticValueSubmission.ofLiteral(requestedName)));
            clone = new SemanticResourceSubmission(
                clone.id(),
                clone.classIri(),
                properties,
                clone.sourceId()
            );
        }
        String now = Instant.now().toString();
        Planning target = new Planning();
        target.setId(targetId);
        target.setName(source.getName());
        target.setYear(source.getYear());
        target.setPeriod(source.getPeriod());
        target.setOwnerEmail(currentEmail());
        target.setStatus(PublicationStatus.DRAFT.name());
        target.setFormVersionId(forms.activeVersionId(IdtcFormKeys.PLANNING));
        target.setCreatedAt(now);
        target.setUpdatedAt(now);
        target.setContentVersion(0L);
        SemanticGraphPersistenceService.GraphChanges changes = semanticGraph.applyFull(
            target,
            Vocabulary.PLANNING,
            clone,
            targetId
        );
        preserveProgram(target, source.getProgram());
        repository.persistPlanning(target, changes.resources());
        return get(localId(targetId), null);
    }

    public PlanningResponse update(String id, VersionedFormSubmissionRequest request) {
        Planning planning = editableDraft(id);
        requirePlanningRoot(planning.getId(), request.root());
        SemanticSubmissionValidationService.ValidatedSubmission validated = submissionValidation.validate(
            request.formVersionId(),
            request.root(),
            Vocabulary.PLANNING,
            FormOperation.CREATE
        );
        Program program = planning.getProgram();
        SemanticGraphPersistenceService.GraphChanges changes = semanticGraph.apply(
            planning,
            Vocabulary.PLANNING,
            request.root(),
            validated.form().nodes(),
            planning.getId()
        );
        preserveProgram(planning, program);
        planning.setFormVersionId(request.formVersionId());
        planning.setUpdatedAt(Instant.now().toString());
        try {
            repository.mergePlanningContent(
                planning,
                request.expectedContentVersion(),
                changes.resources(),
                changes.removedOwnedResources()
            );
        } catch (AcademicGraphRepository.ContentCommitException exception) {
            throw staleContent();
        }
        return get(id, null);
    }

    public SemanticValidationResponse validate(String id, String language) {
        Planning planning = accessiblePlanning(id);
        access.requireEdit(AcademicResourceType.PLANNING, planning.getId(), planning.getOwnerEmail());
        return publicationValidator.validate(
            submissions.readPlanningFull(planning),
            planningFormVersionFor(planning),
            language
        );
    }

    public PlanningResponse publish(String id, String language) {
        Planning planning = ownerPlanning(id);
        if (status(planning) != PublicationStatus.DRAFT) {
            throw conflict(
                "PLANNING_NOT_EDITABLE",
                "Sólo una planificación en borrador puede modificarse directamente."
            );
        }
        Long activeFormVersionId = planningFormVersionFor(planning);
        publicationValidator.requirePublishable(
            submissions.readPlanningFull(planning),
            activeFormVersionId,
            language,
            "Revisá la planificación antes de publicarla.",
            "Review the planning before publishing it."
        );
        String now = Instant.now().toString();
        planning.setStatus(PublicationStatus.PUBLISHED.name());
        planning.setPublishedAt(now);
        planning.setUpdatedAt(now);
        planning.setFormVersionId(activeFormVersionId);
        try {
            repository.mergePlanning(planning);
        } catch (ContentCommitException exception) {
            throw staleContent();
        }
        return get(id, null);
    }

    public PlanningResponse renameRevision(String id, String revisionId, String name) {
        Planning planning = ownerPlanning(id);
        PlanningRevision revision = revisionIn(planning, revisionId);
        revision.setName(name.trim());
        repository.mergePlanningRevision(revision);
        return get(id, revisionId);
    }

    public PlanningResponse archive(String id) {
        Planning planning = ownerPlanning(id);
        planning.setStatus(PublicationStatus.ARCHIVED.name());
        planning.setUpdatedAt(Instant.now().toString());
        try {
            repository.mergePlanning(planning);
        } catch (ContentCommitException exception) {
            throw staleContent();
        }
        return get(id, null);
    }

    public Planning ownedPlanning(String id) {
        return accessiblePlanning(id);
    }

    public PlanningRevision ownedRevision(String id) {
        PlanningRevision revision = repository
            .findRevision(revisionUri(id))
            .orElseThrow(() ->
                notFound("PLANNING_REVISION_NOT_FOUND", "No se encontró la revisión de planificación.")
            );
        accessiblePlanningByUri(revision.getPlanningId());
        return revision;
    }

    public AcademicContentStateResponse contentState(String id) {
        Planning planning = accessiblePlanning(id);
        AcademicAccessRole role = access.requireRead(
            AcademicResourceType.PLANNING,
            planning.getId(),
            planning.getOwnerEmail()
        );
        return new AcademicContentStateResponse(
            String.valueOf(contentVersion(planning)),
            status(planning).name(),
            role
        );
    }

    public PlanningRevision revisionIn(Planning planning, String revisionId) {
        String normalized = clean(revisionId);
        if (normalized == null) {
            throw notFound(
                "PLANNING_REVISION_NOT_FOUND",
                "No se encontró la revisión dentro de esta planificación."
            );
        }
        URI expected = revisionUri(normalized);
        for (PlanningRevision revision : planning.getRevisions()) {
            if (expected.equals(revision.getId())) {
                return revision;
            }
        }
        throw notFound(
            "PLANNING_REVISION_NOT_FOUND",
            "No se encontró la revisión dentro de esta planificación."
        );
    }

    private PlanningResponse response(Planning planning, PlanningRevision selected) {
        Long planningFormVersionId = planningFormVersionFor(planning);
        SemanticResourceSubmission planningRoot = submissions.readPlanningForForm(
            planning,
            planningFormVersionId
        );
        Long revisionFormVersionId = null;
        SemanticResourceSubmission revisionRoot = null;
        if (selected != null) {
            revisionFormVersionId = selected.getFormVersionId();
            revisionRoot = submissions.readRevisionForForm(selected, revisionFormVersionId);
        }
        Map<URI, Development> developments = developmentsById();
        RevisionSummaryResponse selectedRevisionSummary;
        if (selected == null) {
            selectedRevisionSummary = null;
        } else {
            selectedRevisionSummary = revisionSummary(selected, developments);
        }
        return new PlanningResponse(
            localId(planning.getId()),
            planning.getName(),
            planning.getYear(),
            planning.getPeriod(),
            status(planning),
            planning.getOwnerEmail(),
            access.requireRead(AcademicResourceType.PLANNING, planning.getId(), planning.getOwnerEmail()),
            contentVersion(planning),
            localId(planning.getProgram().getId()),
            planning.getProgram().getName(),
            access.role(
                AcademicResourceType.PROGRAM,
                planning.getProgram().getId(),
                planning.getProgram().getOwnerEmail()
            ),
            instant(planning.getCreatedAt()),
            instant(planning.getUpdatedAt()),
            instant(planning.getPublishedAt()),
            selectedRevisionSummary,
            revisionSummaries(planning, developments),
            developmentItems(planning, developmentsByPlanning()),
            planningFormVersionId,
            planningRoot,
            revisionFormVersionId,
            revisionRoot
        );
    }

    private List<RevisionSummaryResponse> revisionSummaries(
        Planning planning,
        Map<URI, Development> developments
    ) {
        List<PlanningRevision> revisions = new ArrayList<>(planning.getRevisions());
        revisions.sort(
            Comparator.comparing(PlanningRevision::getNumber, Comparator.nullsLast(Comparator.reverseOrder()))
        );
        List<RevisionSummaryResponse> result = new ArrayList<>();
        for (PlanningRevision revision : revisions) {
            result.add(revisionSummary(revision, developments));
        }
        return List.copyOf(result);
    }

    private RevisionSummaryResponse revisionSummary(
        PlanningRevision revision,
        Map<URI, Development> developments
    ) {
        Development origin = developments.get(revision.getOriginDevelopmentId());
        String originDevelopmentName;
        if (origin == null) {
            originDevelopmentName = null;
        } else {
            originDevelopmentName = origin.getName();
        }
        return new RevisionSummaryResponse(
            localId(revision.getId()),
            safeNumber(revision),
            revision.getName(),
            localId(revision.getParentRevisionId()),
            localId(revision.getOriginDevelopmentId()),
            originDevelopmentName,
            revision.getRationale(),
            instant(revision.getCreatedAt()),
            revision.getCreatedBy(),
            revision.getFormVersionId()
        );
    }

    private PlanningSummaryResponse summary(
        Planning planning,
        Map<URI, List<Development>> developmentsByPlanning
    ) {
        return new PlanningSummaryResponse(
            localId(planning.getId()),
            planning.getName(),
            planning.getYear(),
            planning.getPeriod(),
            status(planning),
            access.role(AcademicResourceType.PLANNING, planning.getId(), planning.getOwnerEmail()),
            localId(planning.getProgram().getId()),
            planning.getProgram().getName(),
            access.role(
                AcademicResourceType.PROGRAM,
                planning.getProgram().getId(),
                planning.getProgram().getOwnerEmail()
            ),
            developmentItems(planning, developmentsByPlanning),
            instant(planning.getUpdatedAt())
        );
    }

    private List<PlanningSummaryResponse.DevelopmentItem> developmentItems(
        Planning planning,
        Map<URI, List<Development>> developmentsByPlanning
    ) {
        List<PlanningSummaryResponse.DevelopmentItem> developments = new ArrayList<>();
        for (Development development : developmentsByPlanning.getOrDefault(planning.getId(), List.of())) {
            PlanningRevision current = revisionOrNull(planning, development.getCurrentRevisionId());
            String currentRevisionId;
            if (current == null) {
                currentRevisionId = null;
            } else {
                currentRevisionId = localId(current.getId());
            }
            Integer currentRevisionNumber;
            if (current == null) {
                currentRevisionNumber = null;
            } else {
                currentRevisionNumber = safeNumber(current);
            }
            String currentRevisionName;
            if (current == null) {
                currentRevisionName = null;
            } else {
                currentRevisionName = current.getName();
            }
            developments.add(
                new PlanningSummaryResponse.DevelopmentItem(
                    localId(development.getId()),
                    development.getName(),
                    developmentStatus(development),
                    access.requireRead(
                        AcademicResourceType.DEVELOPMENT,
                        development.getId(),
                        development.getOwnerEmail()
                    ),
                    currentRevisionId,
                    currentRevisionNumber,
                    currentRevisionName,
                    instant(development.getCreatedAt()),
                    instant(development.getUpdatedAt())
                )
            );
        }
        developments.sort(
            Comparator.comparing(
                PlanningSummaryResponse.DevelopmentItem::createdAt,
                Comparator.nullsFirst(Comparator.naturalOrder())
            )
                .thenComparing(
                    PlanningSummaryResponse.DevelopmentItem::updatedAt,
                    Comparator.nullsFirst(Comparator.naturalOrder())
                )
                .thenComparing(PlanningSummaryResponse.DevelopmentItem::id)
        );
        return List.copyOf(developments);
    }

    private PlanningRevision selectedRevision(Planning planning, String revisionId) {
        String requested = clean(revisionId);
        if (requested == null) {
            return null;
        } else {
            return revisionIn(planning, requested);
        }
    }

    private PlanningRevision revisionOrNull(Planning planning, URI revisionId) {
        if (revisionId == null) {
            return null;
        }
        for (PlanningRevision revision : planning.getRevisions()) {
            if (revisionId.equals(revision.getId())) {
                return revision;
            }
        }
        throw conflict(
            "PLANNING_REVISION_HISTORY_INVALID",
            "No se pudo reconstruir el historial de revisiones."
        );
    }

    private Planning editableDraft(String id) {
        Planning planning = accessiblePlanning(id);
        access.requireEdit(AcademicResourceType.PLANNING, planning.getId(), planning.getOwnerEmail());
        if (status(planning) != PublicationStatus.DRAFT) {
            throw conflict(
                "PLANNING_NOT_EDITABLE",
                "Sólo una planificación en borrador puede modificarse directamente."
            );
        }
        return planning;
    }

    private Planning accessiblePlanning(String id) {
        return accessiblePlanningByUri(planningUri(id));
    }

    private Planning accessiblePlanningByUri(URI id) {
        Planning planning = repository
            .findPlanning(id)
            .orElseThrow(() -> notFound("PLANNING_NOT_FOUND", "No se encontró la planificación."));
        access.requireRead(AcademicResourceType.PLANNING, planning.getId(), planning.getOwnerEmail());
        return planning;
    }

    private Planning ownerPlanning(String id) {
        Planning planning = accessiblePlanning(id);
        access.requireOwner(AcademicResourceType.PLANNING, planning.getId(), planning.getOwnerEmail());
        return planning;
    }

    private Program publishedProgram(String id) {
        Program program = repository
            .findProgram(programUri(id))
            .orElseThrow(() -> notFound("PROGRAM_NOT_FOUND", "No se encontró el programa."));
        access.requireRead(AcademicResourceType.PROGRAM, program.getId(), program.getOwnerEmail());
        if (!PublicationStatus.PUBLISHED.name().equals(program.getStatus())) {
            throw conflict(
                "PLANNING_PROGRAM_NOT_PUBLISHED",
                "Publicá el programa antes de crear una planificación."
            );
        }
        return program;
    }

    private Map<URI, List<Development>> developmentsByPlanning() {
        Map<URI, List<Development>> result = new HashMap<>();
        for (Development development : accessibleDevelopments()) {
            if (development.getPlanningId() != null) {
                result
                    .computeIfAbsent(development.getPlanningId(), ignored -> new ArrayList<>())
                    .add(development);
            }
        }
        return result;
    }

    private Map<URI, Development> developmentsById() {
        Map<URI, Development> result = new HashMap<>();
        for (Development development : accessibleDevelopments()) {
            result.put(development.getId(), development);
        }
        return result;
    }

    private List<Development> accessibleDevelopments() {
        Map<URI, Development> result = new LinkedHashMap<>();
        for (Development development : repository.findDevelopmentsByOwner(currentEmail())) {
            result.put(development.getId(), development);
        }
        for (URI id : access.sharedRoles(AcademicResourceType.DEVELOPMENT).keySet()) {
            repository.findDevelopment(id).ifPresent(value -> result.put(value.getId(), value));
        }
        return List.copyOf(result.values());
    }

    private List<Planning> accessiblePlanningContexts(Map<URI, List<Development>> developments) {
        Map<URI, Planning> result = new LinkedHashMap<>();
        for (Planning planning : repository.findPlanningsByOwner(currentEmail())) {
            result.put(planning.getId(), planning);
        }
        for (URI id : access.sharedRoles(AcademicResourceType.PLANNING).keySet()) {
            repository.findPlanning(id).ifPresent(value -> result.put(value.getId(), value));
        }
        for (URI id : developments.keySet()) {
            repository.findPlanning(id).ifPresent(value -> result.put(value.getId(), value));
        }
        return List.copyOf(result.values());
    }

    private SemanticResourceSubmission withProgramReference(SemanticResourceSubmission root, URI programId) {
        Map<String, List<SemanticValueSubmission>> properties = new LinkedHashMap<>(root.properties());
        properties.put(
            Vocabulary.PLANS_PROGRAM,
            List.of(SemanticValueSubmission.ofReference(programId.toString()))
        );
        return new SemanticResourceSubmission(root.id(), root.classIri(), properties);
    }

    private void preserveProgram(Planning planning, Program program) {
        planning.setProgram(program);
        planning.getProperties().remove(Vocabulary.PLANS_PROGRAM);
    }

    private void requirePlanningRoot(URI expected, SemanticResourceSubmission root) {
        if (root.id() == null || !expected.toString().equals(root.id())) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "SUBMISSION_ROOT_ID_INVALID",
                "El formulario no corresponde a esta planificación."
            );
        }
    }

    private Long planningFormVersionFor(Planning planning) {
        if (status(planning) != PublicationStatus.DRAFT && planning.getFormVersionId() != null) {
            return planning.getFormVersionId();
        }
        return forms.activeVersionId(IdtcFormKeys.PLANNING);
    }

    private PublicationStatus status(Planning planning) {
        try {
            return PublicationStatus.valueOf(planning.getStatus());
        } catch (RuntimeException exception) {
            return PublicationStatus.DRAFT;
        }
    }

    private DevelopmentStatus developmentStatus(Development development) {
        try {
            return DevelopmentStatus.valueOf(development.getStatus());
        } catch (RuntimeException exception) {
            return DevelopmentStatus.DRAFT;
        }
    }

    private int safeNumber(PlanningRevision revision) {
        if (revision.getNumber() == null) {
            return 0;
        } else {
            return revision.getNumber();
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

    private URI planningUri(String id) {
        return URI.create(Vocabulary.DATA + "plannings/" + id);
    }

    private URI revisionUri(String id) {
        return URI.create(Vocabulary.DATA + "planning-revisions/" + id);
    }

    private String localId(URI id) {
        if (id == null) {
            return null;
        }
        String value = id.toString();
        int split = value.lastIndexOf('/');
        if (split < 0) {
            return value;
        } else {
            return value.substring(split + 1);
        }
    }

    private Instant instant(String value) {
        if (value == null || value.isBlank()) {
            return null;
        } else {
            return Instant.parse(value);
        }
    }

    private String currentEmail() {
        return access.currentEmail();
    }

    private long contentVersion(Planning planning) {
        if (planning.getContentVersion() == null) {
            return 0L;
        } else {
            return planning.getContentVersion();
        }
    }

    private ApiException staleContent() {
        return new ApiException(
            HttpStatus.CONFLICT,
            "ACADEMIC_CONTENT_STALE",
            "El contenido cambió desde que abriste el formulario. Recargá la página para continuar."
        );
    }

    private ApiException notFound(String code, String message) {
        return new ApiException(HttpStatus.NOT_FOUND, code, message);
    }

    private ApiException conflict(String code, String message) {
        return new ApiException(HttpStatus.CONFLICT, code, message);
    }
}
