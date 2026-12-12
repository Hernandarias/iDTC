package com.idtc.backend.semantic.model;

import java.net.URI;
import java.util.Map;
import java.util.Set;

public interface ExtensibleSemanticResource {
    URI getId();

    Map<String, Set<Object>> getProperties();

    void setProperties(Map<String, Set<Object>> properties);
}
