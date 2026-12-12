package com.idtc.formmaker.semantic.service;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import org.apache.jena.rdf.model.Property;
import org.apache.jena.rdf.model.RDFNode;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.rdf.model.Statement;
import org.apache.jena.vocabulary.RDFS;
import org.springframework.stereotype.Component;

@Component
public class SemanticLabelResolver {

    public String label(Resource resource, String language) {
        return text(resource, RDFS.label, language, humanize(localName(resource)));
    }

    public String description(Resource resource, String language) {
        return text(resource, RDFS.comment, language, "");
    }

    public String text(Resource resource, Property property, String language, String fallback) {
        if (resource == null) {
            return fallback;
        }
        List<Statement> statements = resource
            .listProperties(property)
            .toList()
            .stream()
            .filter(statement -> statement.getObject().isLiteral())
            .toList();
        String requested = normalizeLanguage(language);
        Statement exact = statements
            .stream()
            .filter(statement -> requested.equalsIgnoreCase(statement.getLanguage()))
            .findFirst()
            .orElse(null);
        Statement spanish = statements
            .stream()
            .filter(statement -> "es".equalsIgnoreCase(statement.getLanguage()))
            .findFirst()
            .orElse(null);
        Statement neutral = statements
            .stream()
            .filter(statement -> statement.getLanguage().isBlank())
            .findFirst()
            .orElse(null);
        Statement selected = exact;
        if (selected == null) {
            selected = spanish;
        }
        if (selected == null) {
            selected = neutral;
        }
        if (selected == null) {
            selected = statements.stream().findFirst().orElse(null);
        }
        if (selected == null) {
            return fallback;
        }
        return selected.getString();
    }

    public String nodeLabel(RDFNode node, String language) {
        if (node == null) {
            return "";
        }
        if (node.isLiteral()) {
            String lexical = node.asLiteral().getLexicalForm();
            if (lexical.matches(".*(?:[_-]|[\\p{Ll}\\d][\\p{Lu}]).*")) {
                return humanize(lexical);
            }
            return lexical;
        }
        if (node.isURIResource()) {
            return label(node.asResource(), language);
        }
        return node.toString();
    }

    public String humanize(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        String decoded = value
            .replace('_', ' ')
            .replace('-', ' ')
            .replaceAll("([\\p{Ll}\\d])([\\p{Lu}])", "$1 $2")
            .replaceAll("\\s+", " ")
            .trim();
        if (decoded.isBlank()) {
            return decoded;
        }
        return decoded.substring(0, 1).toUpperCase(Locale.ROOT) + decoded.substring(1);
    }

    public String slug(String value) {
        if (value == null) {
            return "";
        }
        return Normalizer.normalize(value, Normalizer.Form.NFD)
            .replaceAll("\\p{M}", "")
            .toLowerCase(Locale.ROOT)
            .replaceAll("[^a-z0-9]+", "-")
            .replaceAll("(^-|-$)", "");
    }

    private String localName(Resource resource) {
        if (resource == null) {
            return "";
        }
        if (resource.getLocalName() != null) {
            return resource.getLocalName();
        }
        String uri = resource.getURI();
        if (uri == null) {
            return "";
        }
        int split = Math.max(uri.lastIndexOf('#'), uri.lastIndexOf('/'));
        if (split < 0) {
            return uri;
        }
        return uri.substring(split + 1);
    }

    protected String normalizeLanguage(String language) {
        if (language == null || language.isBlank()) {
            return "es";
        }
        int separator = language.indexOf('-');
        if (separator < 0) {
            return language;
        }
        return language.substring(0, separator);
    }
}
