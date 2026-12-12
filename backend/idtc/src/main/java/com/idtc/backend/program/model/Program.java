package com.idtc.backend.program.model;

import com.idtc.backend.semantic.model.ExtensibleSemanticResource;
import com.idtc.backend.semantic.model.Vocabulary;
import cz.cvut.kbss.jopa.model.annotations.FetchType;
import cz.cvut.kbss.jopa.model.annotations.Id;
import cz.cvut.kbss.jopa.model.annotations.OWLClass;
import cz.cvut.kbss.jopa.model.annotations.OWLDataProperty;
import cz.cvut.kbss.jopa.model.annotations.Properties;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

@OWLClass(iri = Vocabulary.PROGRAM)
public class Program implements ExtensibleSemanticResource {

    @Id
    private URI id;

    @OWLDataProperty(iri = Vocabulary.NAME)
    private String name;

    @OWLDataProperty(iri = Vocabulary.OWNER_EMAIL)
    private String ownerEmail;

    @OWLDataProperty(iri = Vocabulary.STATUS)
    private String status;

    @OWLDataProperty(iri = Vocabulary.USES_FORM_VERSION)
    private Long formVersionId;

    @OWLDataProperty(iri = Vocabulary.SEMANTIC_RELEASE)
    private String semanticRelease;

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

    public Long getFormVersionId() {
        return formVersionId;
    }

    public void setFormVersionId(Long formVersionId) {
        this.formVersionId = formVersionId;
    }

    public String getSemanticRelease() {
        return semanticRelease;
    }

    public void setSemanticRelease(String semanticRelease) {
        this.semanticRelease = semanticRelease;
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
