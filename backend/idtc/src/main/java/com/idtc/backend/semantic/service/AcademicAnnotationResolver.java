package com.idtc.backend.semantic.service;

import com.idtc.backend.semantic.model.Vocabulary;
import com.idtc.formmaker.semantic.service.SemanticLabelResolver;
import java.util.Locale;
import java.util.Map;
import org.apache.jena.rdf.model.Property;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.vocabulary.RDFS;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

@Component
@Primary
public class AcademicAnnotationResolver extends SemanticLabelResolver {

    //la ontología contiene varias anotaciones para algunos idiomas y RDF no define un orden entre ellas
    private static final Map<String, Map<String, String>> COMMENTS = Map.of(
        Vocabulary.IDTC + "Contenido",
        Map.of(
            "es",
            "Conocimiento, tema o competencia incluido en el diseño académico de un programa.",
            "en",
            "Knowledge, topic, or competence that forms part of the course.",
            "pt",
            "Conhecimento, tema ou competência que faz parte do curso."
        ),
        Vocabulary.IDTC + "Equipamiento",
        Map.of(
            "es",
            "Recurso técnico o material requerido para desarrollar un desarrollo.",
            "en",
            "Equipment planned for carrying out a course plan.",
            "pt",
            "Equipamento previsto para realizar um planejamento."
        ),
        Vocabulary.IDTC + "MarcoPedagogico",
        Map.of(
            "es",
            "Marco de referencia que orienta las decisiones pedagógicas del curso.",
            "en",
            "Pedagogical configuration that guides the academic design of a base course.",
            "pt",
            "Configuração pedagógica que orienta o desenho acadêmico de um programa."
        ),
        Vocabulary.IDTC + "Objetivo",
        Map.of(
            "es",
            "Resultado de aprendizaje que se espera alcanzar en el curso.",
            "en",
            "Learning outcome or purpose defined for the academic design of a base course.",
            "pt",
            "Resultado de aprendizagem ou objetivo definido para o desenho acadêmico de um programa."
        ),
        Vocabulary.IDTC + "Recurso",
        Map.of(
            "es",
            "Material, fuente o elemento de apoyo asociado a contenidos, unidades, cursos base o desarrollos.",
            "en",
            "Material, source or supporting element associated with course contents, units, versions or developments.",
            "pt",
            "Material, fonte ou elemento de apoio associado a conteúdos, unidades, cursos-base ou desenvolvimentos."
        )
    );

    private static final Map<String, Map<String, String>> LABELS = Map.of(
        Vocabulary.IDTC + "tieneRegistroBitacora",
        Map.of("es", "Bitácora", "en", "Logbook", "pt", "Diário de bordo")
    );

    @Override
    public String text(Resource resource, Property property, String language, String fallback) {
        if (resource == null || !resource.isURIResource()) {
            return super.text(resource, property, language, fallback);
        }
        Map<String, String> preferences = Map.of();
        if (RDFS.comment.equals(property)) {
            preferences = COMMENTS.getOrDefault(resource.getURI(), Map.of());
        } else if (RDFS.label.equals(property)) {
            preferences = LABELS.getOrDefault(resource.getURI(), Map.of());
        }
        String lang = normalizeLanguage(language).toLowerCase(Locale.ROOT);
        String preferred = preferences.get(lang);
        if (
            preferred != null &&
            resource.hasProperty(property, resource.getModel().createLiteral(preferred, lang))
        ) {
            return preferred;
        }
        return super.text(resource, property, language, fallback);
    }
}
