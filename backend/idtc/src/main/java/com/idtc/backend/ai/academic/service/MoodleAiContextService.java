package com.idtc.backend.ai.academic.service;

import com.idtc.backend.ai.academic.model.AcademicContextDocument;
import com.idtc.backend.ai.academic.model.AcademicDocumentKind;
import com.idtc.backend.development.dto.DashboardActivityQuestionsResponse;
import com.idtc.backend.development.dto.DashboardActivitySummaryResponse;
import com.idtc.backend.development.dto.DashboardStudentParticipationResponse;
import com.idtc.backend.development.dto.DashboardStudentResponse;
import com.idtc.backend.development.dto.DevelopmentDashboardResponse;
import com.idtc.backend.development.dto.MoodleImportBatchResponse;
import com.idtc.backend.development.service.DashboardEvidenceMapper;
import com.idtc.backend.development.service.DevelopmentService;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Service
public class MoodleAiContextService {

    private static final int SECTION_LIMIT = 24000;
    private final DevelopmentService developments;
    private final ObjectMapper json;

    public MoodleAiContextService(DevelopmentService developments, ObjectMapper json) {
        this.developments = developments;
        this.json = json;
    }

    @Transactional(readOnly = true)
    public List<AcademicContextDocument> documents(String developmentId, String question) {
        //el servicio académico vuelve a comprobar el acceso al desarrollo antes de leer sus importaciones
        DevelopmentDashboardResponse dashboard = developments.dashboard(developmentId);
        List<MoodleImportBatchResponse> activeImports = developments.activeMoodleImports(developmentId);
        Instant readAt = Instant.now();
        String header =
            "Datos de Moodle importados para este desarrollo. Lectura: " +
            readAt +
            ". Última importación: " +
            dashboard.moodle().lastImportedAt() +
            ". Fecha del estado de los datos: " +
            dashboard.updatedAt() +
            ".\n" +
            "Son datos de los archivos importados, no una consulta en vivo a Moodle. null significa no disponible, nunca cero. " +
            "Los promedios de calificaciones están normalizados de 0 a 100; no son una regla institucional de aprobación. " +
            "Los totales del grupo provienen del cálculo completo del dashboard; las listas pueden ser parciales. " +
            "No recalcules totales desde una muestra ni infieras causas, diagnósticos o ausencia de actividad fuera de los archivos.\n";
        var documents = new ArrayList<AcademicContextDocument>();
        if (activeImports.isEmpty()) {
            return List.of(
                document(
                    developmentId,
                    "panorama",
                    header +
                        "No hay importaciones vigentes de Moodle. Los valores previstos en la planificación no son resultados observados.\n",
                    List.of("Estado de asociación: " + dashboard.moodle().status()),
                    readAt
                )
            );
        }
        String normalizedQuestion = normalize(question);
        List<String> queryTerms = Arrays.stream(normalizedQuestion.split("\\W+"))
            .filter(word -> word.length() >= 4)
            .distinct()
            .limit(100)
            .toList();
        Map<String, Integer> relevanceScores = new HashMap<>();
        documents.add(buildOverviewDocument(developmentId, dashboard, activeImports, header, readAt));
        documents.add(
            buildActivitiesDocument(
                developmentId,
                dashboard,
                header,
                normalizedQuestion,
                queryTerms,
                relevanceScores,
                readAt
            )
        );
        documents.add(buildEngagementDocument(developmentId, dashboard, header, readAt));
        documents.add(
            buildStudentsDocument(
                developmentId,
                dashboard,
                header,
                normalizedQuestion,
                queryTerms,
                relevanceScores,
                readAt
            )
        );
        return List.copyOf(documents);
    }

    private AcademicContextDocument buildOverviewDocument(
        String developmentId,
        DevelopmentDashboardResponse dashboard,
        List<MoodleImportBatchResponse> activeImports,
        String header,
        Instant readAt
    ) {
        Map<String, Object> overview = new LinkedHashMap<>();
        overview.put("estadoImportacion", dashboard.moodle().status());
        overview.put("cursoMoodle", dashboard.moodle().courseName());
        overview.put("disponibilidadDashboard", dashboard.availability());
        overview.put("indicadoresGrupo", dashboard.general());
        List<String> overviewRows = new ArrayList<>();
        overviewRows.add(json.writeValueAsString(overview));
        for (var batch : activeImports) {
            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put("archivo", batch.fileName());
            metadata.put("tipo", batch.datasetType());
            metadata.put("actividad", batch.activityName());
            metadata.put("importadoEn", batch.importedAt());
            metadata.put("filas", batch.rowCount());
            metadata.put("advertencias", batch.warnings());
            overviewRows.add("Importación vigente: " + json.writeValueAsString(metadata));
        }
        dashboard
            .findings()
            .forEach(row -> overviewRows.add("Situación detectada: " + json.writeValueAsString(row)));
        return document(developmentId, "panorama", header, overviewRows, readAt);
    }

    private AcademicContextDocument buildActivitiesDocument(
        String developmentId,
        DevelopmentDashboardResponse dashboard,
        String header,
        String normalizedQuestion,
        List<String> queryTerms,
        Map<String, Integer> relevanceScores,
        Instant readAt
    ) {
        List<DashboardActivitySummaryResponse> activities = dashboard
            .activitySummaries()
            .stream()
            .sorted(
                Comparator.comparingInt((DashboardActivitySummaryResponse row) ->
                    relevanceScores.computeIfAbsent(row.id(), id ->
                        relevance(id + " " + row.name(), normalizedQuestion, queryTerms)
                    )
                )
                    .reversed()
                    .thenComparing(DashboardActivitySummaryResponse::name)
            )
            .toList();
        var questionsByActivity = dashboard
            .activityQuestions()
            .stream()
            .collect(Collectors.groupingBy(DashboardActivityQuestionsResponse::id));
        List<String> activityRows = new ArrayList<>();
        for (var activity : activities) {
            activityRows.add("Actividad: " + json.writeValueAsString(activity));
            questionsByActivity
                .getOrDefault(activity.id(), List.of())
                .forEach(row -> activityRows.add("Resultados por pregunta: " + json.writeValueAsString(row)));
        }
        return document(
            developmentId,
            "actividades y preguntas",
            header +
                "Actividades disponibles: " +
                activities.size() +
                ". Se priorizan nombres mencionados en la consulta.\n",
            activityRows,
            readAt
        );
    }

    private AcademicContextDocument buildEngagementDocument(
        String developmentId,
        DevelopmentDashboardResponse dashboard,
        String header,
        Instant readAt
    ) {
        var engagement = dashboard.engagement();
        Map<String, Object> participation = new LinkedHashMap<>();
        participation.put("registrosParticipacionImportados", engagement.participationImported());
        participation.put("registrosDocentesImportados", engagement.teachingImported());
        participation.put("estudiantesActivos", engagement.activeStudents());
        participation.put("porcentajeActivos", engagement.activeStudentsPercentage());
        participation.put("estudiantesConMenorActividad", engagement.decliningStudents());
        participation.put("estudiantesInactivos", engagement.inactiveStudents());
        participation.put("ventanaInactividadDias", engagement.inactivityWindowDays());
        participation.put("asistenciaIrregular", engagement.irregularAttendanceStudents());
        participation.put("sinIntervencionesSociales", engagement.isolatedStudents());
        participation.put(
            "porcentajeParticipacionDel20PorCientoMasActivo",
            engagement.topParticipationShare()
        );
        participation.put("horasMediasHastaCalificacion", engagement.averageResponseHours());
        participation.put("trabajosPendientesDeEvaluacion", engagement.pendingEvaluations());
        List<String> engagementRows = new ArrayList<>();
        engagementRows.add(json.writeValueAsString(participation));
        engagement.weekly().forEach(row -> engagementRows.add("Semana: " + json.writeValueAsString(row)));
        engagement
            .weeklyParticipationByType()
            .forEach(row -> engagementRows.add("Participación por tipo: " + json.writeValueAsString(row)));
        engagement
            .pendingEvaluationDetails()
            .forEach(row ->
                engagementRows.add(
                    "Entrega sin evaluación posterior registrada: " + json.writeValueAsString(row)
                )
            );
        engagement
            .resubmissions()
            .forEach(row -> engagementRows.add("Reentregas: " + json.writeValueAsString(row)));
        engagement
            .consultations()
            .forEach(row ->
                engagementRows.add(
                    "Interacciones asociadas a actividades (no confirma consultas): " +
                        json.writeValueAsString(row)
                )
            );
        return document(
            developmentId,
            "participación y comunicación",
            header +
                "Las acciones atribuidas al docente se aproximan mediante actores que no figuran como estudiantes. " +
                "Sin roles ni relaciones entre eventos no se confirma quién respondió a quién.\n",
            engagementRows,
            readAt
        );
    }

    private AcademicContextDocument buildStudentsDocument(
        String developmentId,
        DevelopmentDashboardResponse dashboard,
        String header,
        String normalizedQuestion,
        List<String> queryTerms,
        Map<String, Integer> relevanceScores,
        Instant readAt
    ) {
        var engagement = dashboard.engagement();
        List<DashboardStudentResponse> students = dashboard
            .students()
            .stream()
            .sorted(
                Comparator.comparingInt((DashboardStudentResponse row) ->
                    relevanceScores.computeIfAbsent(row.id(), id ->
                        relevance(id + " " + row.name(), normalizedQuestion, queryTerms)
                    )
                )
                    .reversed()
                    .thenComparing(DashboardStudentResponse::name)
            )
            .toList();
        var decliningNames = new HashSet<>(engagement.decliningStudentNames());
        var inactiveNames = new HashSet<>(engagement.inactiveStudentNames());
        var socialByStudent = engagement
            .socialParticipation()
            .stream()
            .collect(Collectors.groupingBy(DashboardStudentParticipationResponse::studentName));
        List<String> studentRows = new ArrayList<>();
        studentRows.add(
            "Columnas de las tablas por estudiante: " +
                json.writeValueAsString(DashboardEvidenceMapper.columns()) +
                ". La disponibilidad y las fechas de cada actividad están en la sección actividades y preguntas."
        );
        for (var student : students) {
            Map<String, Object> row = DashboardEvidenceMapper.student(student, false);
            if (engagement.participationImported()) {
                row.put("actividadEnDescenso", decliningNames.contains(student.name()));
                row.put("sinActividadReciente", inactiveNames.contains(student.name()));
            }
            row.put("participacionSocial", socialByStudent.getOrDefault(student.name(), List.of()));
            studentRows.add(json.writeValueAsString(row));
        }
        return document(
            developmentId,
            "estudiantes",
            header +
                "Estudiantes disponibles: " +
                students.size() +
                ". Se priorizan nombres mencionados en la consulta. " +
                "Esta sección contiene resúmenes, no las respuestas individuales a cada pregunta.\n",
            studentRows,
            readAt
        );
    }

    private AcademicContextDocument document(
        String developmentId,
        String section,
        String header,
        List<String> rows,
        Instant readAt
    ) {
        StringBuilder content = new StringBuilder(header);
        int included = 0;
        for (String row : rows) {
            if (content.length() + row.length() > SECTION_LIMIT - 200) {
                continue;
            }
            content.append(row).append('\n');
            included++;
        }
        content.append("Filas incluidas: ").append(included).append(" de ").append(rows.size()).append('.');
        if (included < rows.size()) {
            content.append(
                " Hay filas omitidas por el límite de contexto; no afirmes haber revisado la lista completa."
            );
        }
        String text = content.toString();
        return new AcademicContextDocument(
            "moodle:" + developmentId + ":" + section,
            AcademicDocumentKind.MOODLE,
            "Moodle: " + section,
            false,
            readAt.toString(),
            checksum(text),
            text
        );
    }

    private int relevance(String name, String query, List<String> queryTerms) {
        String candidate = normalize(name);
        if (!candidate.isBlank() && query.contains(candidate)) {
            return 1000;
        }
        int score = 0;
        for (String word : queryTerms) {
            if (candidate.contains(word)) {
                score++;
            }
        }
        return score;
    }

    private String normalize(String value) {
        if (value == null) {
            return "";
        }
        return Normalizer.normalize(value, Normalizer.Form.NFD)
            .replaceAll("\\p{M}", "")
            .toLowerCase(Locale.ROOT);
    }

    private String checksum(String content) {
        try {
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8))
            );
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
