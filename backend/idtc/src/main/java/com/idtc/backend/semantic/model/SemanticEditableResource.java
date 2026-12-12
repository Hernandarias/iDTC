package com.idtc.backend.semantic.model;

import cz.cvut.kbss.jopa.model.annotations.FetchType;
import cz.cvut.kbss.jopa.model.annotations.Id;
import cz.cvut.kbss.jopa.model.annotations.OWLClass;
import cz.cvut.kbss.jopa.model.annotations.Properties;
import cz.cvut.kbss.jopa.model.annotations.Types;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

@OWLClass(iri = Vocabulary.SEMANTIC_EDITABLE_RESOURCE)
public class SemanticEditableResource implements ExtensibleSemanticResource {

    @Id
    private URI id;

    @Types
    private Set<String> types = new LinkedHashSet<>();

    @Properties(fetchType = FetchType.EAGER)
    private Map<String, Set<Object>> properties = new LinkedHashMap<>();

    public URI getId() {
        return id;
    }

    public void setId(URI id) {
        this.id = id;
    }

    public Set<String> getTypes() {
        if (types == null) {
            types = new LinkedHashSet<>();
        }
        return types;
    }

    public void setTypes(Set<String> types) {
        this.types = types;
        if (this.types == null) {
            this.types = new LinkedHashSet<>();
        }
    }

    public Map<String, Set<Object>> getProperties() {
        if (properties == null) {
            properties = new LinkedHashMap<>();
        }
        return properties;
    }

    public void setProperties(Map<String, Set<Object>> properties) {
        this.properties = properties;
        if (this.properties == null) {
            this.properties = new LinkedHashMap<>();
        }
    }
}
