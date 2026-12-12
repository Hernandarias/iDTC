package com.idtc.backend.development.service;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

record MoodleEvent(String key) {
    private static final Map<String, String> EVENT_NAME_ALIASES = Map.ofEntries(
        Map.entry("curso visto", "course viewed"),
        Map.entry("modulo de curso visto", "course module viewed"),
        Map.entry("tema visto", "discussion viewed"),
        Map.entry("discusion vista", "discussion viewed"),
        Map.entry("temas vistos", "discussion viewed"),
        Map.entry("mensaje creado", "post created"),
        Map.entry("publicacion creada", "post created"),
        Map.entry("mensajes creados", "post created"),
        Map.entry("tema creado", "discussion created"),
        Map.entry("discusion creada", "discussion created"),
        Map.entry("mensaje enviado", "message sent"),
        Map.entry("se ha enviado una entrega", "a submission has been submitted"),
        Map.entry("ha comenzado el intento", "quiz attempt started"),
        Map.entry("intento comenzado", "quiz attempt started"),
        Map.entry("attempt started", "quiz attempt started"),
        Map.entry("intento enviado", "quiz attempt submitted"),
        Map.entry("attempt submitted", "quiz attempt submitted"),
        Map.entry("respuesta de consulta anadida", "choice answer added"),
        Map.entry("consulta hecha", "choice answer added"),
        Map.entry("pagina wiki creada", "wiki page created"),
        Map.entry("pagina de la wiki actualizada", "wiki page updated"),
        Map.entry("pagina wiki actualizada", "wiki page updated"),
        Map.entry("comentario creado", "comment created"),
        Map.entry("se ha unido a una sala", "meeting joined"),
        Map.entry("reunion juntada", "meeting joined"),
        Map.entry("se ha calificado el envio", "submission graded"),
        Map.entry("la presentacion ha sido calificada", "submission graded"),
        Map.entry("la entrega ha sido calificada", "submission graded"),
        Map.entry("pregunta calificada manualmente", "question manually graded"),
        Map.entry("pregunta puntuada manualmente", "question manually graded"),
        Map.entry("calificacion manual del intento de cuestionario completada", "manual grading complete"),
        Map.entry("prueba de calificacion manual completa", "manual grading complete"),
        Map.entry("the state of the workflow has been updated", "the submission status has been updated"),
        Map.entry("el estado de la entrega se ha actualizado", "the submission status has been updated"),
        Map.entry(
            "el estado de la presentacion ha sido actualizado",
            "the submission status has been updated"
        )
    );

    private static final Set<String> ATTENDANCE_EVENTS = Set.of("course viewed", "meeting joined");

    private static final Set<String> ACTIVE_EVENTS = Set.of(
        "course viewed",
        "course module viewed",
        "discussion viewed",
        "post created",
        "discussion created",
        "message sent",
        "a submission has been submitted",
        "quiz attempt started",
        "quiz attempt submitted",
        "choice answer added",
        "wiki page created",
        "wiki page updated",
        "comment created"
    );

    private static final Map<String, String> PARTICIPATION_TYPES = Map.ofEntries(
        Map.entry("post created", "FORUM"),
        Map.entry("discussion created", "FORUM"),
        Map.entry("message sent", "CHAT"),
        Map.entry("a submission has been submitted", "ASSIGNMENT"),
        Map.entry("quiz attempt submitted", "QUIZ"),
        Map.entry("choice answer added", "CHOICE"),
        Map.entry("wiki page created", "WIKI"),
        Map.entry("wiki page updated", "WIKI")
    );

    private static final Set<String> SOCIAL_EVENTS = Set.of(
        "post created",
        "discussion created",
        "message sent",
        "comment created"
    );

    private static final Set<String> SUBMISSION_EVENTS = Set.of(
        "a submission has been submitted",
        "quiz attempt submitted"
    );

    private static final Set<String> GRADING_EVENTS = Set.of(
        "user graded",
        "the submission has been graded",
        "submission graded",
        "question manually graded",
        "manual grading complete"
    );

    MoodleEvent {
        String normalized = normalizedKey(key);
        key = EVENT_NAME_ALIASES.getOrDefault(normalized, normalized);
    }

    boolean matchesFilter(String filter) {
        if ("active".equals(filter)) {
            return isActive();
        }
        if ("participation".equals(filter)) {
            return isParticipation();
        }
        if ("social".equals(filter)) {
            return isSocial();
        }
        return true;
    }

    boolean isActive() {
        return ACTIVE_EVENTS.contains(key);
    }

    boolean isParticipation() {
        return PARTICIPATION_TYPES.containsKey(key);
    }

    boolean isSocial() {
        return SOCIAL_EVENTS.contains(key);
    }

    boolean isAttendance() {
        return ATTENDANCE_EVENTS.contains(key);
    }

    boolean isSubmission() {
        return SUBMISSION_EVENTS.contains(key);
    }

    boolean isTeaching() {
        return (
            isSocial() ||
            "the submission status has been updated".equals(key) ||
            (isGrading() && !isUserGrade())
        );
    }

    boolean isForumPost() {
        return "post created".equals(key) || "discussion created".equals(key);
    }

    boolean isUserGrade() {
        return "user graded".equals(key);
    }

    boolean isGrading() {
        return GRADING_EVENTS.contains(key);
    }

    String participationType() {
        return PARTICIPATION_TYPES.get(key);
    }

    static String normalizedKey(String value) {
        if (value == null) {
            return "";
        }
        return Normalizer.normalize(value, Normalizer.Form.NFD)
            .replaceAll("\\p{M}", "")
            .toLowerCase(Locale.ROOT)
            .replaceAll("[^a-z0-9]+", " ")
            .trim();
    }
}
