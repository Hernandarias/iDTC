package com.idtc.backend.development.model;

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

@OWLClass(iri = Vocabulary.DEVELOPMENT)
public class Development implements ExtensibleSemanticResource {

    @Id
    private URI id;

    @OWLDataProperty(iri = Vocabulary.NAME)
    private String name;

    @OWLObjectProperty(iri = Vocabulary.DEVELOPS_PLANNING, fetch = FetchType.EAGER)
    private URI planningId;

    @OWLObjectProperty(iri = Vocabulary.INITIAL_PLANNING_REVISION, fetch = FetchType.EAGER)
    private URI initialRevisionId;

    @OWLObjectProperty(iri = Vocabulary.USES_PLANNING_REVISION, fetch = FetchType.EAGER)
    private URI currentRevisionId;

    @OWLObjectProperty(iri = Vocabulary.HAS_LOGBOOK_ENTRY, fetch = FetchType.EAGER, cascade = CascadeType.ALL)
    private Set<LogbookEntry> logbookEntries = new LinkedHashSet<>();

    @OWLDataProperty(iri = Vocabulary.OWNER_EMAIL)
    private String ownerEmail;

    @OWLDataProperty(iri = Vocabulary.STATUS)
    private String status;

    @OWLDataProperty(iri = Vocabulary.CREATED_AT)
    private String createdAt;

    @OWLDataProperty(iri = Vocabulary.UPDATED_AT)
    private String updatedAt;

    @OWLDataProperty(iri = Vocabulary.ACTIVATED_AT)
    private String activatedAt;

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

    public URI getPlanningId() {
        return planningId;
    }

    public void setPlanningId(URI planningId) {
        this.planningId = planningId;
    }

    public URI getInitialRevisionId() {
        return initialRevisionId;
    }

    public void setInitialRevisionId(URI initialRevisionId) {
        this.initialRevisionId = initialRevisionId;
    }

    public URI getCurrentRevisionId() {
        return currentRevisionId;
    }

    public void setCurrentRevisionId(URI currentRevisionId) {
        this.currentRevisionId = currentRevisionId;
    }

    public Set<LogbookEntry> getLogbookEntries() {
        if (logbookEntries == null) {
            logbookEntries = new LinkedHashSet<>();
        }
        return logbookEntries;
    }

    public void setLogbookEntries(Set<LogbookEntry> logbookEntries) {
        if (logbookEntries == null) {
            this.logbookEntries = new LinkedHashSet<>();
            return;
        }
        this.logbookEntries = logbookEntries;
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

    public String getActivatedAt() {
        return activatedAt;
    }

    public void setActivatedAt(String activatedAt) {
        this.activatedAt = activatedAt;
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
