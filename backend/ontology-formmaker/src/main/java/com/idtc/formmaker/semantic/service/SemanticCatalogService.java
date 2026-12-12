package com.idtc.formmaker.semantic.service;

import com.idtc.formmaker.semantic.model.SemanticOption;
import com.idtc.formmaker.semantic.model.SemanticPropertyDescriptor;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class SemanticCatalogService {

    private final SemanticModelRegistry registry;

    public SemanticCatalogService(SemanticModelRegistry registry) {
        this.registry = registry;
    }

    public List<SemanticOption> options(String classIri, String propertyIri, String language) {
        return registry.requireProperty(classIri, propertyIri, language).options();
    }

    public boolean contains(SemanticPropertyDescriptor descriptor, String value) {
        if (descriptor.options().isEmpty()) {
            return true;
        }
        return descriptor
            .options()
            .stream()
            .anyMatch(option -> option.value().equals(value) || value.equals(option.iri()));
    }
}
