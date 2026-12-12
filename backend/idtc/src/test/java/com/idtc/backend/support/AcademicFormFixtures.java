package com.idtc.backend.support;

import com.idtc.backend.semantic.model.Vocabulary;
import com.idtc.formmaker.submission.dto.SemanticResourceSubmission;
import com.idtc.formmaker.submission.dto.SemanticValueSubmission;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class AcademicFormFixtures {

    private AcademicFormFixtures() {}

    static final String PRESENTIAL = Vocabulary.IDTC + "Presencial";
    private static final String MINIMUM_GRADE = Vocabulary.IDTC + "nota";

    public static SemanticResourceSubmission completeProgramRoot(String id, String name) {
        SemanticResourceSubmission content = resource(
            Vocabulary.CONTENT,
            Map.of(
                Vocabulary.NAME,
                literals("Fundamentos semánticos"),
                Vocabulary.CLASS_HOURS,
                literals(60),
                Vocabulary.PERSONAL_STUDY_HOURS,
                literals(90)
            )
        );
        Map<String, List<SemanticValueSubmission>> properties = new LinkedHashMap<>();
        properties.put(Vocabulary.NAME, literals(name));
        properties.put(Vocabulary.TOTAL_HOURS, literals(150));
        properties.put(Vocabulary.CREDITS, literals(10));
        properties.put(Vocabulary.HAS_ENROLLMENT_LIMIT, literals(false));
        properties.put(
            Vocabulary.HAS_AREA,
            embedded(
                resource(
                    Vocabulary.KNOWLEDGE_AREA,
                    Map.of(
                        Vocabulary.NAME,
                        literals("Computación"),
                        Vocabulary.ONTOLOGY_SUBAREA,
                        literals("Optimización"),
                        Vocabulary.SPECIALIZATION,
                        literals("investigación operativa")
                    )
                )
            )
        );
        properties.put(
            Vocabulary.ASSOCIATED_WITH_CAREER,
            embedded(
                resource(
                    Vocabulary.IDTC + "Carrera",
                    Map.of(Vocabulary.NAME, literals("Ingeniería en Computación"))
                )
            )
        );
        properties.put(Vocabulary.HAS_TEACHING_MODALITY, references(PRESENTIAL));
        properties.put(
            Vocabulary.HAS_APPROVAL_FORM,
            embedded(
                resource(
                    Vocabulary.APPROVAL_FORM,
                    Map.of(
                        Vocabulary.REQUIRES_EXAM,
                        literals(false),
                        Vocabulary.NO_EXAM_APPROVAL_TYPE,
                        literals("Promedio"),
                        MINIMUM_GRADE,
                        literals("Aceptable"),
                        Vocabulary.EXEMPTION_PERCENTAGE,
                        literals(new BigDecimal("60.5"))
                    )
                )
            )
        );
        properties.put(
            Vocabulary.PROGRAM_HAS_OBJECTIVE,
            embedded(
                resource(
                    Vocabulary.OBJECTIVE,
                    Map.of(Vocabulary.DESCRIPTION, literals("comprender fundamentos de optimización"))
                )
            )
        );
        properties.put(
            Vocabulary.PROGRAM_HAS_PEDAGOGICAL_FRAMEWORK,
            embedded(
                resource(
                    Vocabulary.PEDAGOGICAL_FRAMEWORK,
                    Map.of(
                        Vocabulary.CENTRALITY,
                        literals("Contenidos"),
                        Vocabulary.STUDENT_CENTRALITY,
                        literals("Baja"),
                        Vocabulary.SOCIAL_INTERACTION,
                        literals("Baja"),
                        Vocabulary.TEACHER_ROLE,
                        literals("TransmisorConocimiento"),
                        Vocabulary.DIGITAL_TECHNOLOGY,
                        literals("Baja")
                    )
                )
            )
        );
        properties.put(
            Vocabulary.PROGRAM_HAS_RESOURCE,
            embedded(
                resource(
                    Vocabulary.EDUCATIONAL_RESOURCE,
                    Map.of(
                        Vocabulary.NAME,
                        literals("Guía del programa"),
                        Vocabulary.COMMENT,
                        literals("Material principal"),
                        Vocabulary.ASSOCIATED_WITH_CONTENT,
                        references(content.id())
                    )
                )
            )
        );
        properties.put(Vocabulary.PROGRAM_HAS_CONTENT, embedded(content));
        return new SemanticResourceSubmission(id, Vocabulary.PROGRAM, properties);
    }

    public static SemanticResourceSubmission withLiterals(
        SemanticResourceSubmission resource,
        Map<String, Object> values
    ) {
        Map<String, List<SemanticValueSubmission>> properties = new LinkedHashMap<>(resource.properties());
        values.forEach((property, value) -> properties.put(property, literals(value)));
        return new SemanticResourceSubmission(
            resource.id(),
            resource.classIri(),
            properties,
            resource.sourceId()
        );
    }

    static SemanticResourceSubmission withReference(
        SemanticResourceSubmission resource,
        String property,
        String iri
    ) {
        Map<String, List<SemanticValueSubmission>> properties = new LinkedHashMap<>(resource.properties());
        properties.put(property, references(iri));
        return new SemanticResourceSubmission(
            resource.id(),
            resource.classIri(),
            properties,
            resource.sourceId()
        );
    }

    private static SemanticResourceSubmission resource(
        String classIri,
        Map<String, List<SemanticValueSubmission>> properties
    ) {
        return new SemanticResourceSubmission("urn:idtc:draft:" + UUID.randomUUID(), classIri, properties);
    }

    private static List<SemanticValueSubmission> literals(Object value) {
        return List.of(SemanticValueSubmission.ofLiteral(value));
    }

    private static List<SemanticValueSubmission> references(String iri) {
        return List.of(SemanticValueSubmission.ofReference(iri));
    }

    private static List<SemanticValueSubmission> embedded(SemanticResourceSubmission resource) {
        return List.of(SemanticValueSubmission.ofResource(resource));
    }
}
