package com.idtc.backend.planning.model;

import com.idtc.backend.program.model.Program;
import com.idtc.backend.semantic.model.ExtensibleSemanticResource;
import com.idtc.backend.semantic.model.Vocabulary;
import cz.cvut.kbss.jopa.model.annotations.CascadeType;
import cz.cvut.kbss.jopa.model.annotations.FetchType;
import cz.cvut.kbss.jopa.model.annotations.Id;
import cz.cvut.kbss.jopa.model.annotations.OWLClass;
import cz.cvut.kbss.jopa.model.annotations.OWLDataProperty;
import cz.cvut.kbss.jopa.model.annotations.OWLObjectProperty;
import cz.cvut.kbss.jopa.model.annotations.Properties;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

@OWLClass(iri = Vocabulary.PLANNING)
public class Planning implements ExtensibleSemanticResource {

    @Id
    private URI id;

    @OWLDataProperty(iri = Vocabulary.NAME)
    private String name;

    @OWLDataProperty(iri = Vocabulary.YEAR)
    private Integer year;

    @OWLDataProperty(iri = Vocabulary.PERIOD)
    private String period;

    @OWLObjectProperty(iri = Vocabulary.PLANS_PROGRAM, fetch = FetchType.EAGER)
    private Program program;

    @OWLObjectProperty(
        iri = Vocabulary.HAS_PLANNING_REVISION,
        fetch = FetchType.EAGER,
        cascade = CascadeType.ALL
    )
    private Set<PlanningRevision> revisions = new LinkedHashSet<>();

    @OWLDataProperty(iri = Vocabulary.USES_FORM_VERSION)
    private Long formVersionId;

    @OWLDataProperty(iri = Vocabulary.OWNER_EMAIL)
    private String ownerEmail;

    @OWLDataProperty(iri = Vocabulary.STATUS)
    private String status;

    @OWLDataProperty(iri = Vocabulary.CREATED_AT)
    private String createdAt;

    @OWLDataProperty(iri = Vocabulary.UPDATED_AT)
    private String updatedAt;

    @OWLDataProperty(iri = Vocabulary.PUBLISHED_AT)
    private String publishedAt;

    @OWLDataProperty(iri = Vocabulary.CONTENT_VERSION)
    private Long contentVersion;

    @Properties(fetchType = FetchType.EAGER)
    private Map<String, Set<Object>> properties = new LinkedHashMap<>();

    @Override
    public URI getId() {
        return id;
    }

    public void setId(URI id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public Integer getYear() {
        return year;
    }

    public void setYear(Integer year) {
        this.year = year;
    }

    public String getPeriod() {
        return period;
    }

    public void setPeriod(String period) {
        this.period = period;
    }

    public Program getProgram() {
        return program;
    }

    public void setProgram(Program program) {
        this.program = program;
    }

    public Set<PlanningRevision> getRevisions() {
        if (revisions == null) {
            revisions = new LinkedHashSet<>();
        }
        return revisions;
    }

    public void setRevisions(Set<PlanningRevision> revisions) {
        if (revisions == null) {
            this.revisions = new LinkedHashSet<>();
            return;
        }
        this.revisions = revisions;
    }

    public Long getFormVersionId() {
        return formVersionId;
    }

    public void setFormVersionId(Long formVersionId) {
        this.formVersionId = formVersionId;
    }

    public String getOwnerEmail() {
        return ownerEmail;
    }

    public void setOwnerEmail(String ownerEmail) {
        this.ownerEmail = ownerEmail;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(String createdAt) {
        this.createdAt = createdAt;
    }

    public String getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(String updatedAt) {
        this.updatedAt = updatedAt;
    }

    public String getPublishedAt() {
        return publishedAt;
    }

    public void setPublishedAt(String publishedAt) {
        this.publishedAt = publishedAt;
    }

    public Long getContentVersion() {
        return contentVersion;
    }

    public void setContentVersion(Long contentVersion) {
        this.contentVersion = contentVersion;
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
