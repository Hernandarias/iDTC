package com.idtc.backend.planning.model;

import com.idtc.backend.semantic.model.ExtensibleSemanticResource;
import com.idtc.backend.semantic.model.Vocabulary;
import cz.cvut.kbss.jopa.model.annotations.FetchType;
import cz.cvut.kbss.jopa.model.annotations.Id;
import cz.cvut.kbss.jopa.model.annotations.OWLClass;
import cz.cvut.kbss.jopa.model.annotations.OWLDataProperty;
import cz.cvut.kbss.jopa.model.annotations.OWLObjectProperty;
import cz.cvut.kbss.jopa.model.annotations.Properties;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

@OWLClass(iri = Vocabulary.PLANNING_REVISION)
public class PlanningRevision implements ExtensibleSemanticResource {

    @Id
    private URI id;

    @OWLObjectProperty(iri = Vocabulary.BELONGS_TO_PLANNING, fetch = FetchType.EAGER)
    private URI planningId;

    @OWLDataProperty(iri = Vocabulary.REVISION_NUMBER)
    private Integer number;

    @OWLDataProperty(iri = Vocabulary.REVISION_NAME)
    private String name;

    @OWLObjectProperty(iri = Vocabulary.DERIVES_FROM_REVISION, fetch = FetchType.EAGER)
    private URI parentRevisionId;

    @OWLObjectProperty(iri = Vocabulary.ORIGINATED_BY_DEVELOPMENT, fetch = FetchType.EAGER)
    private URI originDevelopmentId;

    @OWLDataProperty(iri = Vocabulary.CHANGE_RATIONALE)
    private String rationale;

    @OWLDataProperty(iri = Vocabulary.REVISION_DATE)
    private String createdAt;

    @OWLDataProperty(iri = Vocabulary.REVISION_AUTHOR)
    private String createdBy;

    @OWLDataProperty(iri = Vocabulary.USES_FORM_VERSION)
    private Long formVersionId;

    @Properties(fetchType = FetchType.EAGER)
    private Map<String, Set<Object>> properties = new LinkedHashMap<>();

    @Override
    public URI getId() {
        return id;
    }

    public void setId(URI id) {
        this.id = id;
    }

    public URI getPlanningId() {
        return planningId;
    }

    public void setPlanningId(URI planningId) {
        this.planningId = planningId;
    }

    public Integer getNumber() {
        return number;
    }

    public void setNumber(Integer number) {
        this.number = number;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public URI getParentRevisionId() {
        return parentRevisionId;
    }

    public void setParentRevisionId(URI parentRevisionId) {
        this.parentRevisionId = parentRevisionId;
    }

    public URI getOriginDevelopmentId() {
        return originDevelopmentId;
    }

    public void setOriginDevelopmentId(URI originDevelopmentId) {
        this.originDevelopmentId = originDevelopmentId;
    }

    public String getRationale() {
        return rationale;
    }

    public void setRationale(String rationale) {
        this.rationale = rationale;
    }

    public String getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(String createdAt) {
        this.createdAt = createdAt;
    }

    public String getCreatedBy() {
        return createdBy;
    }

    public void setCreatedBy(String createdBy) {
        this.createdBy = createdBy;
    }

    public Long getFormVersionId() {
        return formVersionId;
    }

    public void setFormVersionId(Long formVersionId) {
        this.formVersionId = formVersionId;
    }

    @Override
    public Map<String, Set<Object>> getProperties() {
        if (properties == null) {
            properties = new LinkedHashMap<>();
        }
        return properties;
    }

    @Override
    public void setProperties(Map<String, Set<Object>> properties) {
        if (properties == null) {
            this.properties = new LinkedHashMap<>();
            return;
        }
        this.properties = properties;
    }
}
