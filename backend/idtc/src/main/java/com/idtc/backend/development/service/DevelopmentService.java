package com.idtc.backend.development.service;

import com.idtc.backend.auth.entity.User;
import com.idtc.backend.auth.repository.UserRepository;
import com.idtc.backend.collaboration.dto.AcademicContentStateResponse;
import com.idtc.backend.collaboration.model.AcademicAccessRole;
import com.idtc.backend.collaboration.model.AcademicResourceType;
import com.idtc.backend.collaboration.service.AcademicAccessService;
import com.idtc.backend.development.dto.CopyDevelopmentRequest;
import com.idtc.backend.development.dto.CreateDevelopmentRequest;
import com.idtc.backend.development.dto.CreatePlanningRevisionRequest;
import com.idtc.backend.development.dto.DashboardInterventionSuggestionsResponse;
import com.idtc.backend.development.dto.DashboardStudentEventResponse;
import com.idtc.backend.development.dto.DevelopmentDashboardResponse;
import com.idtc.backend.development.dto.DevelopmentResponse;
import com.idtc.backend.development.dto.DevelopmentSummaryResponse;
import com.idtc.backend.development.dto.LogbookAuthorResponse;
import com.idtc.backend.development.dto.LogbookEntryRequest;
import com.idtc.backend.development.dto.LogbookEntryResponse;
import com.idtc.backend.development.dto.MoodleConnectionResponse;
import com.idtc.backend.development.dto.MoodleImportBatchResponse;
import com.idtc.backend.development.dto.MoodleIntegrationConfigurationRequest;
import com.idtc.backend.development.dto.PlanningRevisionTemplateResponse;
import com.idtc.backend.development.model.Development;
import com.idtc.backend.development.model.DevelopmentStatus;
import com.idtc.backend.development.model.LogbookEntry;
import com.idtc.backend.development.model.MoodleImportDatasetType;
import com.idtc.backend.form.IdtcFormKeys;
import com.idtc.backend.planning.dto.RevisionSummaryResponse;
import com.idtc.backend.planning.model.Planning;
import com.idtc.backend.planning.model.PlanningRevision;
import com.idtc.backend.planning.service.PlanningSubmissionService;
import com.idtc.backend.semantic.model.Vocabulary;
import com.idtc.backend.semantic.persistence.AcademicGraphRepository;
import com.idtc.backend.semantic.persistence.AcademicGraphRepository.RevisionCommitException;
import com.idtc.backend.semantic.persistence.AcademicGraphRepository.RevisionCommitFailure;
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
import com.idtc.formmaker.submission.service.SemanticSubmissionCloner;
import com.idtc.formmaker.submission.service.SemanticSubmissionMerger;
import com.idtc.formmaker.submission.service.SemanticSubmissionValidationService;
import java.net.URI;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class DevelopmentService {

    private final AcademicGraphRepository repository;
    private final PlanningSubmissionService submissions;
    private final SemanticSubmissionValidationService submissionValidation;
    private final SemanticGraphPersistenceService semanticGraph;
    private final SemanticSubmissionCloner submissionCloner;
    private final SemanticSubmissionMerger submissionMerger;
    private final SemanticPublicationValidator publicationValidator;
    private final FormDefinitionService forms;
    private final MoodleImportService moodleImports;
    private final MoodleAnalyticsService moodleAnalytics;
    private final DashboardInterventionSuggestionService interventionSuggestions;
    private final AcademicAccessService access;
    private final UserRepository users;

    public DevelopmentService(
        AcademicGraphRepository repository,
        PlanningSubmissionService submissions,
        SemanticSubmissionValidationService submissionValidation,
        SemanticGraphPersistenceService semanticGraph,
        SemanticSubmissionCloner submissionCloner,
        SemanticSubmissionMerger submissionMerger,
        SemanticPublicationValidator publicationValidator,
        FormDefinitionService forms,
        MoodleImportService moodleImports,
        MoodleAnalyticsService moodleAnalytics,
        DashboardInterventionSuggestionService interventionSuggestions,
        AcademicAccessService access,
        UserRepository users
    ) {
        this.repository = repository;
        this.submissions = submissions;
        this.submissionValidation = submissionValidation;
        this.semanticGraph = semanticGraph;
        this.submissionCloner = submissionCloner;
        this.submissionMerger = submissionMerger;
        this.publicationValidator = publicationValidator;
        this.forms = forms;
        this.moodleImports = moodleImports;
        this.moodleAnalytics = moodleAnalytics;
        this.interventionSuggestions = interventionSuggestions;
        this.access = access;
        this.users = users;
    }

    public PageResponse<DevelopmentSummaryResponse> list(
        String search,
        Collection<DevelopmentStatus> requestedStatuses,
        int page,
        int size
    ) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 50);
        String query = clean(search);
        Set<DevelopmentStatus> allowedStatuses = EnumSet.noneOf(DevelopmentStatus.class);
        if (requestedStatuses != null) {
            for (DevelopmentStatus item : requestedStatuses) {
                if (item != null) {
                    allowedStatuses.add(item);
                }
            }
        }
        List<DevelopmentSummaryResponse> matches = new ArrayList<>();
        for (Development development : accessibleDevelopments()) {
            DevelopmentSummaryResponse item = summary(development);
            if (!allowedStatuses.isEmpty() && !allowedStatuses.contains(item.status())) {
                continue;
            }
            if (query != null && !contains(item.name(), query) && !contains(item.planningName(), query)) {
                continue;
            }
            matches.add(item);
        }
        matches.sort(Comparator.comparing(DevelopmentSummaryResponse::updatedAt).reversed());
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

    public DevelopmentResponse create(CreateDevelopmentRequest request) {
        Planning planning = publishedPlanning(request.planningId());
        PlanningRevision revision = optionalRevisionIn(planning, request.revisionId());
        String now = Instant.now().toString();
        Development development = new Development();
        development.setId(developmentUri(UUID.randomUUID().toString()));
        development.setName(request.name().trim());
        development.setPlanningId(planning.getId());
        URI revisionIri;
        if (revision == null) {
            revisionIri = null;
        } else {
            revisionIri = revision.getId();
        }
        development.setInitialRevisionId(revisionIri);
        development.setCurrentRevisionId(revisionIri);
        development.setOwnerEmail(currentEmail());
        development.setStatus(DevelopmentStatus.ACTIVE.name());
        development.setActivatedAt(now);
        development.setCreatedAt(now);
        development.setUpdatedAt(now);
        repository.persistDevelopment(development);
        return get(localId(development.getId()));
    }

    public DevelopmentResponse get(String id) {
        Development development = accessibleDevelopment(id);
        Planning planning = contextPlanning(development.getPlanningId());
        return response(development, planning);
    }

    public DevelopmentDashboardResponse dashboard(String id) {
        Development development = accessibleDevelopment(id);
        contextPlanning(development.getPlanningId());
        return moodleAnalytics.dashboard(id, development.getOwnerEmail());
    }

    public DevelopmentDashboardResponse dashboardPeriod(String id, LocalDate from, LocalDate to) {
        Development development = accessibleDevelopment(id);
        contextPlanning(development.getPlanningId());
        return moodleAnalytics.dashboardPeriod(id, development.getOwnerEmail(), from, to);
    }

    public PageResponse<DashboardStudentEventResponse> studentEvents(
        String id,
        String studentId,
        LocalDate from,
        LocalDate to,
        String eventType,
        int page,
        int size
    ) {
        Development development = accessibleDevelopment(id);
        return moodleAnalytics.studentEvents(
            id,
            development.getOwnerEmail(),
            studentId,
            from,
            to,
            eventType,
            page,
            size
        );
    }

    public List<MoodleImportBatchResponse> activeMoodleImports(String id) {
        Development development = accessibleDevelopment(id);
        return moodleImports.activeHistory(id, development.getOwnerEmail());
    }

    public DashboardInterventionSuggestionsResponse interventionSuggestions(String id, String language) {
        return interventionSuggestions.suggest(dashboard(id), get(id), language);
    }

    public MoodleConnectionResponse configureMoodle(
        String id,
        MoodleIntegrationConfigurationRequest request
    ) {
        Development development = ownerDevelopment(id);
        if (status(development) == DevelopmentStatus.ARCHIVED) {
            throw conflict("DEVELOPMENT_ARCHIVED", "El desarrollo está archivado.");
        }
        return moodleImports.configure(id, development.getOwnerEmail(), request);
    }

    public MoodleImportBatchResponse importMoodleFile(
        String id,
        MultipartFile file,
        MoodleImportDatasetType datasetType,
        String activityName
    ) {
        Development development = ownerDevelopment(id);
        if (status(development) != DevelopmentStatus.ACTIVE) {
            throw conflict(
                "DEVELOPMENT_NOT_ACTIVE",
                "Los datos de Moodle sólo se pueden importar en un dictado activo."
            );
        }
        return moodleImports.importFile(id, development.getOwnerEmail(), file, datasetType, activityName);
    }

    public List<MoodleImportBatchResponse> moodleImportHistory(String id) {
        Development development = accessibleDevelopment(id);
        return moodleImports.history(id, development.getOwnerEmail());
    }

    public void deleteMoodleImport(String id, Long batchId) {
        Development development = ownerDevelopment(id);
        if (status(development) == DevelopmentStatus.ARCHIVED) {
            throw conflict("DEVELOPMENT_ARCHIVED", "El desarrollo está archivado.");
        }
        moodleImports.deleteBatch(id, development.getOwnerEmail(), batchId);
    }

    public PlanningRevisionTemplateResponse revisionTemplate(String id) {
        Development development = editableDevelopment(id);
        Planning planning = contextPlanning(development.getPlanningId());
        PlanningRevision current = revisionOrNull(planning, development.getCurrentRevisionId());
        Long formVersionId = forms.activeVersionId(IdtcFormKeys.PLANNING_REVISION);
        URI draftId = URI.create("urn:idtc:draft:planning-revision:" + UUID.randomUUID());
        SemanticResourceSubmission draft;
        if (current == null) {
            draft = submissions.revisionFromPlanning(
                submissions.readPlanningFull(planning),
                draftId,
                formVersionId
            );
        } else {
            draft = submissions.revisionFromRevision(
                sourceForNextRevision(planning, current, formVersionId),
                draftId,
                formVersionId
            );
        }
        String currentRevisionId;
        if (current == null) {
            currentRevisionId = null;
        } else {
            currentRevisionId = localId(current.getId());
        }
        return new PlanningRevisionTemplateResponse(currentRevisionId, formVersionId, draft);
    }

    public SemanticValidationResponse validateRevision(
        String id,
        CreatePlanningRevisionRequest request,
        String language
    ) {
        RevisionCandidate candidate = revisionCandidate(id, request);
        return publicationValidator.validate(candidate.revisionRoot(), request.formVersionId(), language);
    }

    public DevelopmentResponse createRevision(
        String id,
        CreatePlanningRevisionRequest request,
        String language
    ) {
        RevisionCandidate candidate = revisionCandidate(id, request);
        publicationValidator.requirePublishable(
            candidate.revisionRoot(),
            request.formVersionId(),
            language,
            "Revisá los cambios de la planificación antes de crear la revisión.",
            "Review the planning changes before creating the revision."
        );
        PlanningRevision revision = candidate.revision();
        SemanticGraphPersistenceService.GraphChanges changes = semanticGraph.applyFull(
            revision,
            Vocabulary.PLANNING_REVISION,
            candidate.revisionRoot(),
            revision.getId()
        );
        setRevisionMetadata(
            revision,
            candidate.planning(),
            candidate.development(),
            candidate.expected(),
            request,
            candidate.provisionalNumber()
        );
        LogbookEntry revisionEntry = new LogbookEntry();
        revisionEntry.setId(logbookUri(candidate.development().getId(), UUID.randomUUID().toString()));
        revisionEntry.setDate(revision.getCreatedAt());
        revisionEntry.setDescription(request.rationale().trim());
        revisionEntry.setAuthorEmail(currentEmail());
        try {
            URI expectedRevisionIri;
            if (candidate.expected() == null) {
                expectedRevisionIri = null;
            } else {
                expectedRevisionIri = candidate.expected().getId();
            }
            repository.createRevisionAtomically(
                candidate.planning().getId(),
                candidate.development().getId(),
                expectedRevisionIri,
                revision,
                changes.resources(),
                revisionEntry
            );
        } catch (RevisionCommitException exception) {
            if (exception.failure() == RevisionCommitFailure.ARCHIVED) {
                throw conflict("DEVELOPMENT_ARCHIVED", "El desarrollo está archivado.");
            }
            if (exception.failure() == RevisionCommitFailure.STALE_REVISION) {
                throw conflict(
                    "ACADEMIC_CONTENT_STALE",
                    "La planificación cambió en este desarrollo. Recargá antes de continuar."
                );
            }
            throw conflict(
                "PLANNING_REVISION_COMMIT_FAILED",
                "No se pudo crear la revisión de planificación."
            );
        }
        return get(id);
    }

    public DevelopmentResponse rename(String id, String name) {
        Development development = ownerDevelopment(id);
        if (status(development) == DevelopmentStatus.ARCHIVED) {
            throw conflict("DEVELOPMENT_ARCHIVED", "El desarrollo está archivado.");
        }
        commitDevelopment(() ->
            repository.renameDevelopment(development.getId(), name.trim(), Instant.now().toString())
        );
        return get(id);
    }

    public DevelopmentResponse activate(String id) {
        Development development = ownerDevelopment(id);
        if (status(development) == DevelopmentStatus.ARCHIVED) {
            throw conflict("DEVELOPMENT_ARCHIVED", "El desarrollo está archivado.");
        }
        if (status(development) == DevelopmentStatus.ACTIVE) {
            return get(id);
        }
        String now = Instant.now().toString();
        development.setStatus(DevelopmentStatus.ACTIVE.name());
        development.setActivatedAt(now);
        development.setUpdatedAt(now);
        commitDevelopment(() -> repository.mergeDevelopment(development));
        return get(id);
    }

    public DevelopmentResponse archive(String id) {
        Development development = ownerDevelopment(id);
        development.setStatus(DevelopmentStatus.ARCHIVED.name());
        development.setUpdatedAt(Instant.now().toString());
        commitDevelopment(() -> repository.mergeDevelopment(development));
        return get(id);
    }

    public LogbookEntryResponse addLogbook(String id, LogbookEntryRequest request) {
        Development development = activeDevelopment(id);
        LogbookEntry entry = new LogbookEntry();
        entry.setId(logbookUri(development.getId(), UUID.randomUUID().toString()));
        entry.setDate(request.date().toString());
        entry.setDescription(request.description().trim());
        entry.setAuthorEmail(currentEmail());
        commitDevelopment(() -> repository.addLogbookEntry(development.getId(), entry));
        return logbookEntry(entry, development, resolvedAuthors(Set.of(entry.getAuthorEmail())));
    }

    public LogbookEntryResponse updateLogbook(String id, String entryId, LogbookEntryRequest request) {
        Development development = activeDevelopment(id);
        LogbookEntry entry = logbookEntry(development, entryId);
        requireLogbookAuthor(development, entry);
        entry.setDate(request.date().toString());
        entry.setDescription(request.description().trim());
        commitDevelopment(() -> repository.updateLogbookEntry(development.getId(), entry));
        return logbookEntry(entry, development, resolvedAuthors(Set.of(entry.getAuthorEmail())));
    }

    public void deleteLogbook(String id, String entryId) {
        Development development = activeDevelopment(id);
        LogbookEntry entry = logbookEntry(development, entryId);
        requireLogbookAuthor(development, entry);
        commitDevelopment(() -> repository.removeLogbookEntry(development.getId(), entry.getId()));
    }

    public DevelopmentResponse copy(String id, CopyDevelopmentRequest request) {
        Development source = accessibleDevelopment(id);
        if (status(source) == DevelopmentStatus.DRAFT) {
            throw conflict(
                "DEVELOPMENT_COPY_REQUIRES_ACTIVE_OR_ARCHIVED",
                "Sólo se puede duplicar un desarrollo en curso o archivado."
            );
        }
        Planning planning = contextPlanning(source.getPlanningId());
        if (!PublicationStatus.PUBLISHED.name().equals(planning.getStatus())) {
            throw conflict(
                "DEVELOPMENT_PLANNING_NOT_PUBLISHED",
                "La planificación debe estar publicada para iniciar un desarrollo."
            );
        }
        PlanningRevision current = revisionOrNull(planning, source.getCurrentRevisionId());
        String now = Instant.now().toString();
        Development target = new Development();
        target.setId(developmentUri(UUID.randomUUID().toString()));
        String name = clean(request.name());
        if (name == null) {
            name = source.getName();
        }
        target.setName(name);
        target.setPlanningId(planning.getId());
        URI currentIri;
        if (current == null) {
            currentIri = null;
        } else {
            currentIri = current.getId();
        }
        target.setInitialRevisionId(currentIri);
        target.setCurrentRevisionId(currentIri);
        target.setOwnerEmail(currentEmail());
        target.setStatus(DevelopmentStatus.ACTIVE.name());
        target.setActivatedAt(now);
        target.setCreatedAt(now);
        target.setUpdatedAt(now);
        repository.persistDevelopment(target);
        return get(localId(target.getId()));
    }

    private void commitDevelopment(Runnable mutation) {
        try {
            mutation.run();
        } catch (RevisionCommitException exception) {
            if (exception.failure() == RevisionCommitFailure.ARCHIVED) {
                throw conflict("DEVELOPMENT_ARCHIVED", "El desarrollo está archivado.");
            }
            if (exception.failure() == RevisionCommitFailure.NOT_ACTIVE) {
                throw conflict("DEVELOPMENT_NOT_ACTIVE", "El desarrollo no está activo.");
            }
            if (exception.failure() == RevisionCommitFailure.ENTRY_NOT_FOUND) {
                throw notFound("LOGBOOK_ENTRY_NOT_FOUND", "No se encontró la entrada de bitácora.");
            }
            throw notFound("DEVELOPMENT_NOT_FOUND", "No se encontró el desarrollo.");
        }
    }

    private RevisionCandidate revisionCandidate(String id, CreatePlanningRevisionRequest request) {
        Development development = editableDevelopment(id);
        Planning planning = contextPlanning(development.getPlanningId());
        PlanningRevision expected = optionalRevisionIn(planning, request.expectedRevisionId());
        URI expectedId;
        if (expected == null) {
            expectedId = null;
        } else {
            expectedId = expected.getId();
        }
        if (!Objects.equals(expectedId, development.getCurrentRevisionId())) {
            throw conflict(
                "ACADEMIC_CONTENT_STALE",
                "La revisión esperada ya no es la revisión actual de este desarrollo."
            );
        }
        submissionValidation.validate(
            request.formVersionId(),
            request.root(),
            Vocabulary.PLANNING_REVISION,
            FormOperation.EDIT
        );

        URI revisionId = revisionUri(UUID.randomUUID().toString());
        SemanticResourceSubmission source;
        if (expected == null) {
            source = submissions.revisionFromPlanning(
                submissions.readPlanningFull(planning),
                revisionId,
                request.formVersionId()
            );
        } else {
            source = submissions.revisionFromRevision(
                sourceForNextRevision(planning, expected, request.formVersionId()),
                revisionId,
                request.formVersionId()
            );
        }
        SemanticResourceSubmission merged = submissionMerger.mergeForForm(
            source,
            request.root(),
            submissions.revisionFormNodes(request.formVersionId())
        );
        SemanticResourceSubmission clone = submissionCloner.clone(merged, revisionId);
        int provisionalNumber = nextRevisionNumber(planning);
        clone = withRevisionMetadata(clone, planning, development, expected, request, provisionalNumber);
        PlanningRevision revision = new PlanningRevision();
        revision.setId(revisionId);
        setRevisionMetadata(revision, planning, development, expected, request, provisionalNumber);
        return new RevisionCandidate(development, planning, expected, revision, clone, provisionalNumber);
    }

    private SemanticResourceSubmission sourceForNextRevision(
        Planning planning,
        PlanningRevision current,
        Long formVersionId
    ) {
        SemanticResourceSubmission currentRoot = submissions.readRevisionFull(current);
        if (publicationValidator.validate(currentRoot, current.getFormVersionId(), "es").publishable()) {
            return currentRoot;
        }
        SemanticResourceSubmission fallback;
        PlanningRevision parent = revisionOrNull(planning, current.getParentRevisionId());
        if (parent == null) {
            fallback = submissions.revisionFromPlanning(
                submissions.readPlanningFull(planning),
                current.getId(),
                formVersionId
            );
        } else {
            fallback = sourceForNextRevision(planning, parent, formVersionId);
        }
        return submissionMerger.restoreMissingForForm(
            fallback,
            currentRoot,
            submissions.revisionFormNodes(formVersionId)
        );
    }

    private SemanticResourceSubmission withRevisionMetadata(
        SemanticResourceSubmission root,
        Planning planning,
        Development development,
        PlanningRevision expected,
        CreatePlanningRevisionRequest request,
        int number
    ) {
        Map<String, List<SemanticValueSubmission>> properties = new LinkedHashMap<>(root.properties());
        properties.put(
            Vocabulary.BELONGS_TO_PLANNING,
            List.of(SemanticValueSubmission.ofReference(planning.getId().toString()))
        );
        if (expected == null) {
            properties.remove(Vocabulary.DERIVES_FROM_REVISION);
        } else {
            properties.put(
                Vocabulary.DERIVES_FROM_REVISION,
                List.of(SemanticValueSubmission.ofReference(expected.getId().toString()))
            );
        }
        properties.put(
            Vocabulary.ORIGINATED_BY_DEVELOPMENT,
            List.of(SemanticValueSubmission.ofReference(development.getId().toString()))
        );
        properties.put(Vocabulary.REVISION_NUMBER, List.of(SemanticValueSubmission.ofLiteral(number)));
        properties.put(
            Vocabulary.REVISION_NAME,
            List.of(SemanticValueSubmission.ofLiteral(revisionName(planning, expected)))
        );
        properties.put(
            Vocabulary.CHANGE_RATIONALE,
            List.of(SemanticValueSubmission.ofLiteral(request.rationale().trim()))
        );
        properties.put(
            Vocabulary.REVISION_DATE,
            List.of(SemanticValueSubmission.ofLiteral(Instant.now().toString()))
        );
        properties.put(
            Vocabulary.REVISION_AUTHOR,
            List.of(SemanticValueSubmission.ofLiteral(currentEmail()))
        );
        return new SemanticResourceSubmission(root.id(), root.classIri(), properties);
    }

    private void setRevisionMetadata(
        PlanningRevision revision,
        Planning planning,
        Development development,
        PlanningRevision expected,
        CreatePlanningRevisionRequest request,
        int number
    ) {
        revision.setPlanningId(planning.getId());
        revision.setNumber(number);
        revision.setName(revisionName(planning, expected));
        URI expectedIri;
        if (expected == null) {
            expectedIri = null;
        } else {
            expectedIri = expected.getId();
        }
        revision.setParentRevisionId(expectedIri);
        revision.setOriginDevelopmentId(development.getId());
        revision.setRationale(request.rationale().trim());
        revision.setCreatedAt(Instant.now().toString());
        revision.setCreatedBy(currentEmail());
        revision.setFormVersionId(request.formVersionId());
    }

    private String revisionName(Planning planning, PlanningRevision expected) {
        if (expected != null && clean(expected.getName()) != null) {
            return expected.getName();
        } else {
            return planning.getName();
        }
    }

    private DevelopmentResponse response(Development development, Planning planning) {
        PlanningRevision initial = revisionOrNull(planning, development.getInitialRevisionId());
        PlanningRevision current = revisionOrNull(planning, development.getCurrentRevisionId());
        Long formVersionId;
        SemanticResourceSubmission root;
        if (current == null) {
            formVersionId = planning.getFormVersionId();
            root = submissions.readPlanningForForm(planning, formVersionId);
        } else {
            formVersionId = current.getFormVersionId();
            root = submissions.readRevisionForForm(current, formVersionId);
        }
        Map<URI, String> developmentNames = developmentNames();
        List<RevisionSummaryResponse> history;
        if (current == null) {
            history = List.of();
        } else {
            history = revisionLineage(planning, current, developmentNames);
        }
        List<LogbookEntryResponse> logbook = new ArrayList<>();
        Set<String> authorEmails = development
            .getLogbookEntries()
            .stream()
            .map(entry -> effectiveAuthorEmail(entry, development))
            .filter(Objects::nonNull)
            .collect(Collectors.toSet());
        Map<String, User> authors = resolvedAuthors(authorEmails);
        for (LogbookEntry entry : development.getLogbookEntries()) {
            logbook.add(logbookEntry(entry, development, authors));
        }
        logbook.sort(Comparator.comparing(LogbookEntryResponse::date).reversed());
        RevisionSummaryResponse initialRevisionSummary;
        if (initial == null) {
            initialRevisionSummary = null;
        } else {
            initialRevisionSummary = revisionSummary(initial, developmentNames);
        }
        RevisionSummaryResponse currentRevisionSummary;
        if (current == null) {
            currentRevisionSummary = null;
        } else {
            currentRevisionSummary = revisionSummary(current, developmentNames);
        }
        return new DevelopmentResponse(
            localId(development.getId()),
            development.getName(),
            status(development),
            development.getOwnerEmail(),
            access.requireRead(
                AcademicResourceType.DEVELOPMENT,
                development.getId(),
                development.getOwnerEmail()
            ),
            localId(planning.getId()),
            planning.getName(),
            planning.getStatus(),
            access.role(AcademicResourceType.PLANNING, planning.getId(), planning.getOwnerEmail()),
            localId(planning.getProgram().getId()),
            planning.getProgram().getName(),
            access.role(
                AcademicResourceType.PROGRAM,
                planning.getProgram().getId(),
                planning.getProgram().getOwnerEmail()
            ),
            initialRevisionSummary,
            currentRevisionSummary,
            List.copyOf(history),
            List.copyOf(logbook),
            formVersionId,
            root,
            instant(development.getCreatedAt()),
            instant(development.getUpdatedAt()),
            instant(development.getActivatedAt())
        );
    }

    private DevelopmentSummaryResponse summary(Development development) {
        Planning planning = contextPlanning(development.getPlanningId());
        PlanningRevision initial = revisionOrNull(planning, development.getInitialRevisionId());
        PlanningRevision current = revisionOrNull(planning, development.getCurrentRevisionId());
        String initialRevisionId;
        if (initial == null) {
            initialRevisionId = null;
        } else {
            initialRevisionId = localId(initial.getId());
        }
        Integer initialRevisionNumber;
        if (initial == null) {
            initialRevisionNumber = null;
        } else {
            initialRevisionNumber = safeNumber(initial);
        }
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
        return new DevelopmentSummaryResponse(
            localId(development.getId()),
            development.getName(),
            status(development),
            access.requireRead(
                AcademicResourceType.DEVELOPMENT,
                development.getId(),
                development.getOwnerEmail()
            ),
            localId(planning.getId()),
            planning.getName(),
            access.role(AcademicResourceType.PLANNING, planning.getId(), planning.getOwnerEmail()),
            initialRevisionId,
            initialRevisionNumber,
            currentRevisionId,
            currentRevisionNumber,
            currentRevisionName,
            instant(development.getUpdatedAt())
        );
    }

    private RevisionSummaryResponse revisionSummary(
        PlanningRevision revision,
        Map<URI, String> developmentNames
    ) {
        return new RevisionSummaryResponse(
            localId(revision.getId()),
            safeNumber(revision),
            revision.getName(),
            localId(revision.getParentRevisionId()),
            localId(revision.getOriginDevelopmentId()),
            developmentNames.get(revision.getOriginDevelopmentId()),
            revision.getRationale(),
            instant(revision.getCreatedAt()),
            revision.getCreatedBy(),
            revision.getFormVersionId()
        );
    }

    private List<RevisionSummaryResponse> revisionLineage(
        Planning planning,
        PlanningRevision current,
        Map<URI, String> developmentNames
    ) {
        Map<URI, PlanningRevision> revisionsById = new LinkedHashMap<>();
        for (PlanningRevision revision : planning.getRevisions()) {
            revisionsById.put(revision.getId(), revision);
        }
        List<RevisionSummaryResponse> history = new ArrayList<>();
        PlanningRevision cursor = current;
        while (cursor != null) {
            history.add(revisionSummary(cursor, developmentNames));
            URI parentId = cursor.getParentRevisionId();
            if (parentId == null) {
                break;
            }
            cursor = revisionsById.get(parentId);
            if (cursor == null) {
                throw conflict(
                    "PLANNING_REVISION_HISTORY_INVALID",
                    "No se pudo reconstruir el historial de la planificación de este desarrollo."
                );
            }
        }
        Collections.reverse(history);
        return List.copyOf(history);
    }

    private Map<URI, String> developmentNames() {
        Map<URI, String> names = new LinkedHashMap<>();
        for (Development development : accessibleDevelopments()) {
            names.put(development.getId(), development.getName());
        }
        return names;
    }

    private int nextRevisionNumber(Planning planning) {
        int next = 1;
        for (PlanningRevision revision : planning.getRevisions()) {
            if (revision.getNumber() != null && revision.getNumber() >= next) {
                next = revision.getNumber() + 1;
            }
        }
        return next;
    }

    private int safeNumber(PlanningRevision revision) {
        if (revision.getNumber() == null) {
            return 0;
        } else {
            return revision.getNumber();
        }
    }

    private Planning publishedPlanning(String id) {
        Planning planning = contextPlanning(planningUri(id));
        access.requireRead(AcademicResourceType.PLANNING, planning.getId(), planning.getOwnerEmail());
        if (!PublicationStatus.PUBLISHED.name().equals(planning.getStatus())) {
            throw conflict(
                "DEVELOPMENT_PLANNING_NOT_PUBLISHED",
                "La planificación debe estar publicada para iniciar un desarrollo."
            );
        }
        return planning;
    }

    private Planning contextPlanning(URI id) {
        return repository
            .findPlanning(id)
            .orElseThrow(() -> notFound("PLANNING_NOT_FOUND", "No se encontró la planificación."));
    }

    private PlanningRevision optionalRevisionIn(Planning planning, String revisionId) {
        String normalized = clean(revisionId);
        if (normalized == null) {
            return null;
        }
        return revisionIn(planning, normalized);
    }

    private PlanningRevision revisionIn(Planning planning, String revisionId) {
        URI expected = revisionUri(revisionId);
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

    private Development accessibleDevelopment(String id) {
        Development development = repository
            .findDevelopment(developmentUri(id))
            .orElseThrow(() -> notFound("DEVELOPMENT_NOT_FOUND", "No se encontró el desarrollo."));
        access.requireRead(
            AcademicResourceType.DEVELOPMENT,
            development.getId(),
            development.getOwnerEmail()
        );
        return development;
    }

    private Development ownerDevelopment(String id) {
        Development development = accessibleDevelopment(id);
        access.requireOwner(
            AcademicResourceType.DEVELOPMENT,
            development.getId(),
            development.getOwnerEmail()
        );
        return development;
    }

    private Development editableDevelopment(String id) {
        Development development = accessibleDevelopment(id);
        access.requireEdit(
            AcademicResourceType.DEVELOPMENT,
            development.getId(),
            development.getOwnerEmail()
        );
        if (status(development) == DevelopmentStatus.ARCHIVED) {
            throw conflict("DEVELOPMENT_ARCHIVED", "El desarrollo está archivado.");
        }
        return development;
    }

    private Development activeDevelopment(String id) {
        Development development = accessibleDevelopment(id);
        if (status(development) != DevelopmentStatus.ACTIVE) {
            throw conflict(
                "DEVELOPMENT_NOT_ACTIVE",
                "La bitácora se habilita cuando el desarrollo está activo."
            );
        }
        return development;
    }

    private LogbookEntry logbookEntry(Development development, String id) {
        URI expected = logbookUri(development.getId(), id);
        for (LogbookEntry entry : development.getLogbookEntries()) {
            if (expected.equals(entry.getId())) {
                return entry;
            }
        }
        throw notFound("LOGBOOK_ENTRY_NOT_FOUND", "No se encontró el registro de bitácora.");
    }

    private LogbookEntryResponse logbookEntry(
        LogbookEntry entry,
        Development development,
        Map<String, User> authors
    ) {
        String authorEmail = effectiveAuthorEmail(entry, development);
        User author;
        if (authorEmail == null) {
            author = null;
        } else {
            author = authors.get(authorEmail);
        }
        LogbookAuthorResponse authorResponse;
        if (author == null) {
            authorResponse = new LogbookAuthorResponse(null, null, authorEmail);
        } else {
            authorResponse = new LogbookAuthorResponse(
                author.getFirstName(),
                author.getLastName(),
                author.getEmail()
            );
        }
        return new LogbookEntryResponse(
            localId(entry.getId()),
            instant(entry.getDate()),
            entry.getDescription(),
            authorResponse,
            canEditLogbookEntry(development, entry)
        );
    }

    private Map<String, User> resolvedAuthors(Set<String> emails) {
        if (emails.isEmpty()) {
            return Map.of();
        }
        return users
            .findAllByNormalizedEmails(emails)
            .stream()
            .collect(
                Collectors.toMap(
                    user -> access.normalizeEmail(user.getEmail()),
                    Function.identity(),
                    (left, right) -> left,
                    LinkedHashMap::new
                )
            );
    }

    private String effectiveAuthorEmail(LogbookEntry entry, Development development) {
        String email = clean(entry.getAuthorEmail());
        if (email == null) {
            email = clean(development.getOwnerEmail());
        }
        if (email == null) {
            return null;
        } else {
            return access.normalizeEmail(email);
        }
    }

    private boolean canEditLogbookEntry(Development development, LogbookEntry entry) {
        AcademicAccessRole role = access.role(
            AcademicResourceType.DEVELOPMENT,
            development.getId(),
            development.getOwnerEmail()
        );
        return role != null && currentEmail().equals(effectiveAuthorEmail(entry, development));
    }

    private void requireLogbookAuthor(Development development, LogbookEntry entry) {
        if (!canEditLogbookEntry(development, entry)) {
            throw new ApiException(
                HttpStatus.FORBIDDEN,
                "LOGBOOK_ENTRY_EDIT_FORBIDDEN",
                "Sólo podés modificar tus propias entradas de bitácora."
            );
        }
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

    public AcademicContentStateResponse contentState(String id) {
        Development development = accessibleDevelopment(id);
        AcademicAccessRole role = access.requireRead(
            AcademicResourceType.DEVELOPMENT,
            development.getId(),
            development.getOwnerEmail()
        );
        return new AcademicContentStateResponse(
            localId(development.getCurrentRevisionId()),
            status(development).name(),
            role
        );
    }

    private DevelopmentStatus status(Development development) {
        try {
            return DevelopmentStatus.valueOf(development.getStatus());
        } catch (RuntimeException exception) {
            return DevelopmentStatus.DRAFT;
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

    private URI planningUri(String id) {
        return URI.create(Vocabulary.DATA + "plannings/" + id);
    }

    private URI revisionUri(String id) {
        return URI.create(Vocabulary.DATA + "planning-revisions/" + id);
    }

    private URI developmentUri(String id) {
        return URI.create(Vocabulary.DATA + "developments/" + id);
    }

    private URI logbookUri(URI developmentId, String id) {
        return URI.create(developmentId + "/logbook/" + id);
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

    private ApiException notFound(String code, String message) {
        return new ApiException(HttpStatus.NOT_FOUND, code, message);
    }

    private ApiException conflict(String code, String message) {
        return new ApiException(HttpStatus.CONFLICT, code, message);
    }

    private record RevisionCandidate(
        Development development,
        Planning planning,
        PlanningRevision expected,
        PlanningRevision revision,
        SemanticResourceSubmission revisionRoot,
        int provisionalNumber
    ) {}
}
