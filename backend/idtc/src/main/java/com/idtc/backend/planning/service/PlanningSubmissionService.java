package com.idtc.backend.planning.service;

import com.idtc.backend.planning.model.Planning;
import com.idtc.backend.planning.model.PlanningRevision;
import com.idtc.backend.semantic.model.Vocabulary;
import com.idtc.backend.semantic.service.SemanticGraphPersistenceService;
import com.idtc.backend.shared.api.ApiException;
import com.idtc.formmaker.form.dto.FormNodeDto;
import com.idtc.formmaker.form.service.FormDefinitionService;
import com.idtc.formmaker.form.service.SystemManagedValueService;
import com.idtc.formmaker.submission.dto.SemanticResourceSubmission;
import com.idtc.formmaker.submission.dto.SemanticValueSubmission;
import com.idtc.formmaker.submission.service.SemanticSubmissionCloner;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class PlanningSubmissionService {

    private static final Map<String, String> PROGRAM_TO_PLANNING_PROPERTIES = Map.of(
        Vocabulary.PROGRAM_HAS_OBJECTIVE,
        Vocabulary.PLANNING_HAS_OBJECTIVE,
        Vocabulary.PROGRAM_HAS_CONTENT,
        Vocabulary.PLANNING_HAS_CONTENT,
        Vocabulary.PROGRAM_HAS_PEDAGOGICAL_FRAMEWORK,
        Vocabulary.PLANNING_HAS_PEDAGOGICAL_FRAMEWORK,
        Vocabulary.PROGRAM_HAS_RESOURCE,
        Vocabulary.PLANNING_HAS_RESOURCE
    );
    private static final Map<String, String> PLANNING_TO_REVISION_PROPERTIES = Map.of(
        Vocabulary.PLANNING_HAS_OBJECTIVE,
        Vocabulary.REVISION_HAS_OBJECTIVE,
        Vocabulary.PLANNING_HAS_CONTENT,
        Vocabulary.REVISION_HAS_CONTENT,
        Vocabulary.PLANNING_HAS_PEDAGOGICAL_FRAMEWORK,
        Vocabulary.REVISION_HAS_PEDAGOGICAL_FRAMEWORK,
        Vocabulary.PLANNING_HAS_RESOURCE,
        Vocabulary.REVISION_HAS_RESOURCE
    );

    private final SemanticGraphPersistenceService semanticGraph;
    private final SemanticSubmissionCloner submissionCloner;
    private final FormDefinitionService forms;
    private final SystemManagedValueService managedValues;

    public PlanningSubmissionService(
        SemanticGraphPersistenceService semanticGraph,
        SemanticSubmissionCloner submissionCloner,
        FormDefinitionService forms,
        SystemManagedValueService managedValues
    ) {
        this.semanticGraph = semanticGraph;
        this.submissionCloner = submissionCloner;
        this.forms = forms;
        this.managedValues = managedValues;
    }

    public SemanticResourceSubmission readPlanningForForm(Planning planning, Long formVersionId) {
        return semanticGraph.readForForm(
            planning,
            Vocabulary.PLANNING,
            planningFormNodes(formVersionId),
            planning.getId()
        );
    }

    public SemanticResourceSubmission readPlanningFull(Planning planning) {
        return semanticGraph.readFull(planning, Vocabulary.PLANNING, planning.getId());
    }

    public SemanticResourceSubmission readRevisionForForm(PlanningRevision revision, Long formVersionId) {
        return semanticGraph.readForForm(
            revision,
            Vocabulary.PLANNING_REVISION,
            revisionFormNodes(formVersionId),
            revision.getId()
        );
    }

    public SemanticResourceSubmission readRevisionFull(PlanningRevision revision) {
        return semanticGraph.readFull(revision, Vocabulary.PLANNING_REVISION, revision.getId());
    }

    public SemanticResourceSubmission planningFromProgram(
        SemanticResourceSubmission program,
        URI planningId,
        Long formVersionId
    ) {
        SemanticResourceSubmission translated = translate(
            program,
            Vocabulary.PLANNING,
            PROGRAM_TO_PLANNING_PROPERTIES
        );
        SemanticResourceSubmission projected = semanticGraph.projectForForm(
            translated,
            Vocabulary.PLANNING,
            planningFormNodes(formVersionId)
        );
        return submissionCloner.clone(projected, planningId);
    }

    public SemanticResourceSubmission revisionFromPlanning(
        SemanticResourceSubmission planning,
        URI revisionId,
        Long formVersionId
    ) {
        SemanticResourceSubmission translated = translate(
            planning,
            Vocabulary.PLANNING_REVISION,
            PLANNING_TO_REVISION_PROPERTIES
        );
        return cloneRevisionForForm(translated, revisionId, formVersionId);
    }

    public SemanticResourceSubmission copyPlanning(SemanticResourceSubmission source, URI targetId) {
        Map<String, String> mapping = Map.of();
        if (Vocabulary.PLANNING_REVISION.equals(source.classIri())) {
            Map<String, String> reversed = new LinkedHashMap<>();
            PLANNING_TO_REVISION_PROPERTIES.forEach((planning, revision) -> reversed.put(revision, planning));
            mapping = reversed;
        }
        return submissionCloner.clone(translate(source, Vocabulary.PLANNING, mapping), targetId);
    }

    public SemanticResourceSubmission revisionFromRevision(
        SemanticResourceSubmission revision,
        URI revisionId,
        Long formVersionId
    ) {
        return cloneRevisionForForm(revision, revisionId, formVersionId);
    }

    public SemanticResourceSubmission cloneRevisionForForm(
        SemanticResourceSubmission source,
        URI targetRevisionId,
        Long formVersionId
    ) {
        List<FormNodeDto> nodes = revisionFormNodes(formVersionId);
        SemanticResourceSubmission projected = semanticGraph.projectForForm(
            source,
            Vocabulary.PLANNING_REVISION,
            nodes
        );
        SemanticResourceSubmission cloned = submissionCloner.clone(projected, targetRevisionId);
        return managedValues.apply(cloned, Vocabulary.PLANNING_REVISION, nodes);
    }

    public List<FormNodeDto> planningFormNodes(Long formVersionId) {
        return formNodes(formVersionId, Vocabulary.PLANNING, "planificación");
    }

    public List<FormNodeDto> revisionFormNodes(Long formVersionId) {
        return formNodes(formVersionId, Vocabulary.PLANNING_REVISION, "revisión de planificación");
    }

    private SemanticResourceSubmission translate(
        SemanticResourceSubmission source,
        String targetClassIri,
        Map<String, String> propertyMapping
    ) {
        Map<String, List<SemanticValueSubmission>> translated = new LinkedHashMap<>();
        for (Map.Entry<String, List<SemanticValueSubmission>> entry : source.properties().entrySet()) {
            String targetProperty = propertyMapping.getOrDefault(entry.getKey(), entry.getKey());
            translated.put(targetProperty, entry.getValue());
        }
        translated.remove(Vocabulary.PLANS_PROGRAM);
        translated.remove(Vocabulary.HAS_PLANNING_REVISION);
        translated.remove(Vocabulary.BELONGS_TO_PLANNING);
        translated.remove(Vocabulary.DERIVES_FROM_REVISION);
        translated.remove(Vocabulary.ORIGINATED_BY_DEVELOPMENT);
        translated.remove(Vocabulary.REVISION_NUMBER);
        translated.remove(Vocabulary.REVISION_NAME);
        translated.remove(Vocabulary.CHANGE_RATIONALE);
        translated.remove(Vocabulary.REVISION_DATE);
        translated.remove(Vocabulary.REVISION_AUTHOR);
        return new SemanticResourceSubmission(source.id(), targetClassIri, translated);
    }

    private List<FormNodeDto> formNodes(Long formVersionId, String targetClassIri, String label) {
        return forms
            .findTreeByVersionId(formVersionId)
            .filter(tree -> targetClassIri.equals(tree.targetClassIri()))
            .map(FormDefinitionService.FormTree::nodes)
            .orElseThrow(() ->
                new ApiException(
                    HttpStatus.CONFLICT,
                    "FORM_VERSION_NOT_FOUND",
                    "No se encontró la versión del formulario de " + label + "."
                )
            );
    }
}
