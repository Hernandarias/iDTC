package com.idtc.backend.ai.academic.rdf;

import com.idtc.backend.ai.academic.model.AcademicContext;
import com.idtc.backend.ai.academic.model.AcademicContextDocument;
import com.idtc.backend.ai.academic.model.AcademicContextException;
import com.idtc.backend.ai.academic.model.AcademicContextRequest;
import com.idtc.backend.ai.academic.model.AcademicContextType;
import com.idtc.backend.ai.academic.model.AcademicDocumentKind;
import com.idtc.backend.ai.academic.port.AcademicContextReader;
import com.idtc.backend.ai.academic.projection.AcademicContextProjector;
import com.idtc.backend.development.model.Development;
import com.idtc.backend.form.IdtcFormKeys;
import com.idtc.backend.planning.model.Planning;
import com.idtc.backend.planning.model.PlanningRevision;
import com.idtc.backend.program.model.Program;
import com.idtc.backend.semantic.model.Vocabulary;
import com.idtc.backend.semantic.persistence.AcademicGraphRepository;
import com.idtc.backend.semantic.service.SemanticGraphPersistenceService;
import com.idtc.formmaker.submission.dto.SemanticResourceSubmission;
import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class Rdf4jAcademicContextReader implements AcademicContextReader {

    private final AcademicGraphRepository repository;
    private final SemanticGraphPersistenceService semanticGraph;
    private final AcademicContextProjector projector;

    public Rdf4jAcademicContextReader(
        AcademicGraphRepository repository,
        SemanticGraphPersistenceService semanticGraph,
        AcademicContextProjector projector
    ) {
        this.repository = repository;
        this.semanticGraph = semanticGraph;
        this.projector = projector;
    }

    @Override
    public String resolvePlanningId(AcademicContextRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("request es obligatorio");
        }
        if (request.type() == AcademicContextType.PROGRAM) {
            return null;
        }
        if (request.type() != AcademicContextType.DEVELOPMENT) {
            return request.planningId();
        }
        Development development = development(request.developmentId());
        if (development.getPlanningId() == null) {
            throw mismatch("El desarrollo no tiene una planificacion relacionada");
        }
        return localId(development.getPlanningId());
    }

    @Override
    public AcademicContext read(AcademicContextRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("request es obligatorio");
        }
        return switch (request.type()) {
            case PROGRAM -> readProgram(request);
            case PLANNING -> readPlanning(request);
            case PLANNING_REVISION -> readRevision(request);
            case DEVELOPMENT -> readDevelopment(request);
        };
    }

    private AcademicContext readProgram(AcademicContextRequest request) {
        Program program = program(request.programId());
        Map<String, String> references = Map.of(
            program.getId().toString(),
            title(program.getName(), "Programa")
        );
        return new AcademicContext(
            request.type(),
            request.programId(),
            null,
            null,
            null,
            List.of(programDocument(program, true, request.language(), references)),
            IdtcFormKeys.PROGRAM_EDIT,
            program.getFormVersionId()
        );
    }

    private AcademicContext readPlanning(AcademicContextRequest request) {
        Planning planning = planning(request.planningId());
        Program program = program(planning);
        Map<String, String> references = references(planning, program, null, null);
        List<AcademicContextDocument> documents = List.of(
            planningDocument(planning, true, request.language(), references),
            programDocument(program, false, request.language(), references)
        );
        return new AcademicContext(
            request.type(),
            localId(program.getId()),
            request.planningId(),
            null,
            null,
            documents,
            IdtcFormKeys.PLANNING,
            planning.getFormVersionId()
        );
    }

    private AcademicContext readRevision(AcademicContextRequest request) {
        Planning planning = planning(request.planningId());
        PlanningRevision revision = revision(request.revisionId());
        requireRevisionInPlanning(revision, planning);
        Program program = program(planning);
        Map<String, String> references = references(planning, program, revision, null);
        List<AcademicContextDocument> documents = List.of(
            revisionDocument(revision, true, request.language(), references),
            programDocument(program, false, request.language(), references)
        );
        return new AcademicContext(
            request.type(),
            localId(program.getId()),
            request.planningId(),
            request.revisionId(),
            null,
            documents,
            IdtcFormKeys.PLANNING_REVISION,
            revision.getFormVersionId()
        );
    }

    private AcademicContext readDevelopment(AcademicContextRequest request) {
        Development development = development(request.developmentId());
        if (development.getPlanningId() == null) {
            throw mismatch("El desarrollo no tiene una planificacion relacionada");
        }
        Planning planning = planning(localId(development.getPlanningId()));
        Program program = program(planning);
        PlanningRevision revision = null;
        if (development.getCurrentRevisionId() != null) {
            revision = revision(localId(development.getCurrentRevisionId()));
            requireRevisionInPlanning(revision, planning);
        }
        Map<String, String> references = references(planning, program, revision, development);
        List<AcademicContextDocument> documents = new ArrayList<>();
        documents.add(developmentDocument(development, request.language(), references));
        if (revision == null) {
            documents.add(planningDocument(planning, false, request.language(), references));
        } else {
            documents.add(revisionDocument(revision, false, request.language(), references));
        }
        documents.add(programDocument(program, false, request.language(), references));
        String currentRevisionId;
        if (revision == null) {
            currentRevisionId = null;
        } else {
            currentRevisionId = localId(revision.getId());
        }
        String designFormKey;
        if (revision == null) {
            designFormKey = IdtcFormKeys.PLANNING;
        } else {
            designFormKey = IdtcFormKeys.PLANNING_REVISION;
        }
        Long designFormVersionId;
        if (revision == null) {
            designFormVersionId = planning.getFormVersionId();
        } else {
            designFormVersionId = revision.getFormVersionId();
        }
        return new AcademicContext(
            request.type(),
            localId(program.getId()),
            localId(planning.getId()),
            currentRevisionId,
            request.developmentId(),
            documents,
            designFormKey,
            designFormVersionId
        );
    }

    private AcademicContextDocument planningDocument(
        Planning planning,
        boolean primary,
        String language,
        Map<String, String> references
    ) {
        SemanticResourceSubmission root = semanticGraph.readFull(
            planning,
            Vocabulary.PLANNING,
            planning.getId()
        );
        return projector.project(
            localId(planning.getId()),
            root,
            AcademicDocumentKind.PLANNING,
            title(planning.getName(), "Planificacion original"),
            primary,
            version(planning.getUpdatedAt(), planning.getId()),
            language,
            references,
            planning.getStatus()
        );
    }

    private AcademicContextDocument revisionDocument(
        PlanningRevision revision,
        boolean primary,
        String language,
        Map<String, String> references
    ) {
        SemanticResourceSubmission root = semanticGraph.readFull(
            revision,
            Vocabulary.PLANNING_REVISION,
            revision.getId()
        );
        return projector.project(
            localId(revision.getId()),
            root,
            AcademicDocumentKind.PLANNING_REVISION,
            revisionTitle(revision),
            primary,
            version(revision.getCreatedAt(), revision.getId()),
            language,
            references,
            null
        );
    }

    private AcademicContextDocument developmentDocument(
        Development development,
        String language,
        Map<String, String> references
    ) {
        SemanticResourceSubmission root = semanticGraph.readFull(
            development,
            Vocabulary.DEVELOPMENT,
            development.getId()
        );
        return projector.project(
            localId(development.getId()),
            root,
            AcademicDocumentKind.DEVELOPMENT,
            title(development.getName(), "Desarrollo"),
            true,
            version(development.getUpdatedAt(), development.getId()),
            language,
            references,
            development.getStatus()
        );
    }

    private AcademicContextDocument programDocument(
        Program program,
        boolean primary,
        String language,
        Map<String, String> references
    ) {
        SemanticResourceSubmission root = semanticGraph.readFull(
            program,
            Vocabulary.PROGRAM,
            program.getId()
        );
        return projector.project(
            localId(program.getId()),
            root,
            AcademicDocumentKind.PROGRAM,
            title(program.getName(), "Programa relacionado"),
            primary,
            version(program.getUpdatedAt(), program.getId()),
            language,
            references,
            program.getStatus()
        );
    }

    private Planning planning(String id) {
        URI uri = resourceUri("plannings", id);
        return repository
            .findPlanning(uri)
            .orElseThrow(() -> notFound("No se encontro la planificacion solicitada"));
    }

    private PlanningRevision revision(String id) {
        URI uri = resourceUri("planning-revisions", id);
        return repository
            .findRevision(uri)
            .orElseThrow(() -> notFound("No se encontro la revision solicitada"));
    }

    private Development development(String id) {
        URI uri = resourceUri("developments", id);
        return repository
            .findDevelopment(uri)
            .orElseThrow(() -> notFound("No se encontro el desarrollo solicitado"));
    }

    private Program program(Planning planning) {
        if (planning.getProgram() == null || planning.getProgram().getId() == null) {
            throw mismatch("La planificacion no tiene un programa relacionado");
        }
        return repository
            .findProgram(planning.getProgram().getId())
            .orElseThrow(() -> mismatch("No se encontro el programa relacionado"));
    }

    private Program program(String id) {
        URI uri = resourceUri("programs", id);
        return repository
            .findProgram(uri)
            .orElseThrow(() -> notFound("No se encontro el programa solicitado"));
    }

    private void requireRevisionInPlanning(PlanningRevision revision, Planning planning) {
        if (!Objects.equals(revision.getPlanningId(), planning.getId())) {
            throw mismatch("La revision no pertenece a la planificacion solicitada");
        }
    }

    private Map<String, String> references(
        Planning planning,
        Program program,
        PlanningRevision revision,
        Development development
    ) {
        Map<String, String> references = new LinkedHashMap<>();
        references.put(planning.getId().toString(), title(planning.getName(), "Planificacion original"));
        references.put(program.getId().toString(), title(program.getName(), "Programa relacionado"));
        if (revision != null) {
            references.put(revision.getId().toString(), revisionTitle(revision));
        }
        if (development != null) {
            references.put(development.getId().toString(), title(development.getName(), "Desarrollo"));
        }
        return Map.copyOf(references);
    }

    private String revisionTitle(PlanningRevision revision) {
        String fallback;
        if (revision.getNumber() == null) {
            fallback = "Revision de planificacion";
        } else {
            fallback = "Revision " + revision.getNumber();
        }
        return title(revision.getName(), fallback);
    }

    private String title(String value, String fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        return value.trim();
    }

    private String version(String value, URI fallback) {
        if (value == null || value.isBlank()) {
            return localId(fallback);
        }
        return value.trim();
    }

    private URI resourceUri(String collection, String id) {
        String localId = requireLocalId(id);
        return URI.create(Vocabulary.DATA + collection + "/" + localId);
    }

    private String requireLocalId(String value) {
        if (value == null || value.isBlank()) {
            throw invalidId();
        }
        String candidate = value.trim();
        try {
            UUID parsed = UUID.fromString(candidate);
            if (!parsed.toString().equalsIgnoreCase(candidate)) {
                throw invalidId();
            }
            return candidate;
        } catch (IllegalArgumentException exception) {
            throw invalidId();
        }
    }

    private String localId(URI id) {
        String value = id.toString();
        int split = value.lastIndexOf('/');
        if (split < 0) {
            return value;
        } else {
            return value.substring(split + 1);
        }
    }

    private AcademicContextException invalidId() {
        return new AcademicContextException(
            AcademicContextException.Reason.INVALID_ID,
            "El identificador academico no es valido"
        );
    }

    private AcademicContextException notFound(String message) {
        return new AcademicContextException(AcademicContextException.Reason.NOT_FOUND, message);
    }

    private AcademicContextException mismatch(String message) {
        return new AcademicContextException(AcademicContextException.Reason.CONTEXT_MISMATCH, message);
    }
}
