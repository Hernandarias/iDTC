package com.idtc.backend.development.service;

import com.idtc.backend.development.config.MoodleBackupProperties;
import com.idtc.backend.development.dto.DashboardActivityInsightResponse;
import com.idtc.backend.development.dto.DashboardActivityQuestionsResponse;
import com.idtc.backend.development.dto.DashboardActivitySummaryResponse;
import com.idtc.backend.development.dto.DashboardAvailability;
import com.idtc.backend.development.dto.DashboardEngagementResponse;
import com.idtc.backend.development.dto.DashboardFindingResponse;
import com.idtc.backend.development.dto.DashboardFindingScope;
import com.idtc.backend.development.dto.DashboardFindingType;
import com.idtc.backend.development.dto.DashboardGeneralIndicatorsResponse;
import com.idtc.backend.development.dto.DashboardPendingEvaluationResponse;
import com.idtc.backend.development.dto.DashboardQuestionPerformanceResponse;
import com.idtc.backend.development.dto.DashboardStudentActivityResponse;
import com.idtc.backend.development.dto.DashboardStudentEvaluationResponse;
import com.idtc.backend.development.dto.DashboardStudentEventResponse;
import com.idtc.backend.development.dto.DashboardStudentParticipationResponse;
import com.idtc.backend.development.dto.DashboardStudentQuestionResponse;
import com.idtc.backend.development.dto.DashboardStudentResponse;
import com.idtc.backend.development.dto.DashboardStudentWeeklyActivityResponse;
import com.idtc.backend.development.dto.DashboardWeeklyEngagementResponse;
import com.idtc.backend.development.dto.DashboardWeeklyEventCountResponse;
import com.idtc.backend.development.dto.DevelopmentDashboardResponse;
import com.idtc.backend.development.dto.MoodleConnectionResponse;
import com.idtc.backend.development.model.MoodleConnection;
import com.idtc.backend.development.model.MoodleImportBatch;
import com.idtc.backend.development.model.MoodleImportDatasetType;
import com.idtc.backend.development.model.MoodleImportRecord;
import com.idtc.backend.development.repository.MoodleConnectionRepository;
import com.idtc.backend.development.repository.MoodleImportBatchRepository;
import com.idtc.backend.development.repository.MoodleImportRecordRepository;
import com.idtc.backend.shared.api.ApiException;
import com.idtc.backend.shared.api.PageResponse;
import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Service
public class MoodleAnalyticsService {

    private static final int INACTIVITY_DAYS = 7;

    private static final double LOW_PERFORMANCE_THRESHOLD = 60.0;

    private static final ZoneId TRACKING_ZONE = ZoneId.of("America/Montevideo");

    private final MoodleConnectionRepository connections;

    private final MoodleImportBatchRepository batches;

    private final MoodleImportRecordRepository records;

    private final ObjectMapper objectMapper;

    private final MoodleBackupProperties backup;

    public MoodleAnalyticsService(
        MoodleConnectionRepository connections,
        MoodleImportBatchRepository batches,
        MoodleImportRecordRepository records,
        ObjectMapper objectMapper,
        MoodleBackupProperties backup
    ) {
        this.connections = connections;
        this.batches = batches;
        this.records = records;
        this.objectMapper = objectMapper;
        this.backup = backup;
    }

    @Transactional(readOnly = true)
    public DevelopmentDashboardResponse dashboard(String developmentId, String ownerEmail) {
        MoodleConnection connection = connections
            .findByDevelopmentIdAndOwnerEmailIgnoreCase(developmentId, ownerEmail)
            .orElse(null);
        if (connection == null) {
            return emptyDashboard(MoodleConnectionResponse.disconnected(backup.maxBytes()));
        }
        return fileDashboard(developmentId, ownerEmail, connection, null, null);
    }

    @Transactional(readOnly = true)
    public DevelopmentDashboardResponse dashboardPeriod(
        String developmentId,
        String ownerEmail,
        LocalDate from,
        LocalDate to
    ) {
        validatePeriod(from, to);
        MoodleConnection connection = connections
            .findByDevelopmentIdAndOwnerEmailIgnoreCase(developmentId, ownerEmail)
            .orElse(null);
        if (connection == null) {
            return emptyDashboard(MoodleConnectionResponse.disconnected(backup.maxBytes()));
        }
        return fileDashboard(developmentId, ownerEmail, connection, from, to);
    }

    private void validatePeriod(LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "INVALID_DATE_RANGE",
                "La fecha inicial debe ser anterior a la final."
            );
        }
    }

    private boolean inPeriod(Instant instant, LocalDate from, LocalDate to) {
        if (from == null && to == null) {
            return true;
        }
        if (instant == null) {
            return false;
        }
        LocalDate date = instant.atZone(TRACKING_ZONE).toLocalDate();
        return (from == null || !date.isBefore(from)) && (to == null || !date.isAfter(to));
    }

    @Transactional(readOnly = true)
    public PageResponse<DashboardStudentEventResponse> studentEvents(
        String developmentId,
        String ownerEmail,
        String studentId,
        LocalDate from,
        LocalDate to,
        String eventType,
        int page,
        int size
    ) {
        validatePeriod(from, to);
        List<MoodleImportBatch> history =
            batches.findByDevelopmentIdAndOwnerEmailIgnoreCaseOrderByImportedAtDescIdDesc(
                developmentId,
                ownerEmail
            );
        MoodleImportSelection selected = MoodleImportSelection.fromHistory(history);
        if (selected.ids().isEmpty()) {
            return new PageResponse<>(List.of(), 0, 50, 0, 0);
        }
        List<MoodleImportRecord> imported = records.findByBatchIdInOrderByBatchIdAscRowNumberAscIdAsc(
            selected.ids()
        );
        Map<String, StudentData> students = students(imported, selected.types(), selected);
        StudentData target = students.get(studentId);
        if (target == null) {
            throw new ApiException(
                HttpStatus.NOT_FOUND,
                "STUDENT_NOT_FOUND",
                "No se encontró el estudiante."
            );
        }
        Map<Long, String> sourceFiles = new HashMap<>();
        history.forEach(batch -> sourceFiles.put(batch.getId(), batch.getFileName()));
        List<DashboardStudentEventResponse> events = new ArrayList<>();
        for (MoodleImportRecord record : imported) {
            if (
                clean(record.getEventName()) == null ||
                record.getOccurredAt() == null ||
                !inPeriod(record.getOccurredAt(), from, to)
            ) {
                continue;
            }
            StudentData actor = findStudent(students, record);
            if (actor == null) {
                actor = findStudentByDisplayName(students, record.getUserDisplayName());
            }
            if (actor == null || !studentId.equals(actor.key)) {
                continue;
            }
            MoodleEvent event = new MoodleEvent(record.getEventName());
            if (!event.matchesFilter(eventType)) {
                continue;
            }
            events.add(
                new DashboardStudentEventResponse(
                    event.key(),
                    activityLabel(record),
                    record.getEventContext(),
                    record.getComponent(),
                    record.getOccurredAt(),
                    event.isActive(),
                    event.isParticipation(),
                    event.isSocial(),
                    sourceFiles.get(record.getBatchId()),
                    record.getRowNumber()
                )
            );
        }
        events.sort(Comparator.comparing(DashboardStudentEventResponse::occurredAt).reversed());
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(100, size));
        int start = (int) Math.min(events.size(), (long) safePage * safeSize);
        int end = Math.min(events.size(), start + safeSize);
        return new PageResponse<>(
            List.copyOf(events.subList(start, end)),
            safePage,
            safeSize,
            events.size(),
            (int) Math.ceil(events.size() / (double) safeSize)
        );
    }

    private DevelopmentDashboardResponse fileDashboard(
        String developmentId,
        String ownerEmail,
        MoodleConnection connection,
        LocalDate from,
        LocalDate to
    ) {
        List<MoodleImportBatch> history =
            batches.findByDevelopmentIdAndOwnerEmailIgnoreCaseOrderByImportedAtDescIdDesc(
                developmentId,
                ownerEmail
            );
        boolean manualImportsAllowed = history
            .stream()
            .anyMatch(batch -> batch.getDatasetType() != MoodleImportDatasetType.BACKUP);
        var moodleConnection = MoodleConnectionResponse.fromConnection(
            connection,
            manualImportsAllowed,
            backup.maxBytes()
        );
        MoodleImportSelection selected = MoodleImportSelection.fromHistory(history);
        if (selected.ids().isEmpty()) {
            return emptyDashboard(moodleConnection);
        }
        List<MoodleImportRecord> imported = records.findByBatchIdInOrderByBatchIdAscRowNumberAscIdAsc(
            selected.ids()
        );
        Map<Long, MoodleImportDatasetType> types = selected.types();
        Map<String, StudentData> students = students(imported, types, selected);
        Instant trackingAt;
        if (selected.latestAt() == null) {
            trackingAt = Instant.now();
        } else {
            trackingAt = selected.latestAt();
        }
        if (selected.backupId() != null) {
            trackingAt = history
                .stream()
                .filter(batch -> batch.getId().equals(selected.backupId()))
                .map(MoodleImportBatch::getSnapshotAt)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(trackingAt);
        }
        Map<String, EvaluationData> evaluations = evaluations(
            imported,
            types,
            selected,
            students,
            trackingAt
        );
        List<MoodleImportRecord> periodRecords = imported
            .stream()
            .filter(record -> inPeriod(record.getOccurredAt(), from, to))
            .toList();
        if (from != null || to != null) {
            evaluations.values().forEach(evaluation -> {
                if (!inPeriod(evaluation.gradeAt, from, to)) {
                    evaluation.grade = null;
                    evaluation.questions = List.of();
                }
            });
        }
        List<DashboardActivityQuestionsResponse> activityQuestions = activityQuestions(periodRecords, types);

        Map<String, String> activityTypes = new LinkedHashMap<>();
        Map<String, ActivitySummaryData> activitySummaryData = new LinkedHashMap<>();
        Set<String> deliveryActivityKeys = new LinkedHashSet<>();
        List<Double> grades = new ArrayList<>();
        for (EvaluationData evaluation : evaluations.values()) {
            String key = evaluation.activityId;
            activityTypes.putIfAbsent(key, evaluation.activityType);
            ActivitySummaryData activitySummary = activitySummaryData.computeIfAbsent(key, ignored ->
                new ActivitySummaryData(
                    key,
                    evaluation.activityName,
                    evaluation.activityType,
                    evaluation.opensAt,
                    evaluation.dueAt,
                    evaluation.visible,
                    evaluation.restricted
                )
            );
            if (evaluation.deliveryKnown) {
                deliveryActivityKeys.add(key);
                activitySummary.addDelivery(evaluation.delivered);
                if (!evaluation.delivered && evaluation.overdue) {
                    activitySummary.overdue++;
                }
            }
            if (evaluation.grade != null) {
                double percentage = percentageOrRaw(evaluation.grade, evaluation.maximum);
                grades.add(percentage);
                activitySummary.addGrade(percentage);
            }
            StudentData student = students.get(evaluation.studentKey);
            if (student != null && evaluation.occurredAt != null) {
                student.activity(evaluation.activityName, evaluation.occurredAt);
            }
        }
        DashboardEngagementResponse engagement = engagement(periodRecords, types, students);

        List<DashboardStudentResponse> studentResponses = new ArrayList<>();
        int studentsWithoutActivities = 0;
        boolean completeDeliveryCoverage = !students.isEmpty() && !deliveryActivityKeys.isEmpty();
        for (StudentData student : students.values()) {
            int delivered = 0;
            int knownActivities = 0;
            List<Double> studentGrades = new ArrayList<>();
            List<DashboardStudentEvaluationResponse> studentActivities = new ArrayList<>();
            for (EvaluationData evaluation : evaluations.values()) {
                if (!student.key.equals(evaluation.studentKey)) {
                    continue;
                }
                studentActivities.add(studentEvaluation(evaluation));
                if (evaluation.deliveryKnown) {
                    knownActivities++;
                    if (evaluation.delivered) {
                        delivered++;
                    }
                }
                if (evaluation.grade != null) {
                    studentGrades.add(percentageOrRaw(evaluation.grade, evaluation.maximum));
                }
            }
            if (knownActivities != deliveryActivityKeys.size()) {
                completeDeliveryCoverage = false;
            }
            if (knownActivities > 0 && delivered == 0) {
                studentsWithoutActivities++;
            }
            Integer deliveredValue = null;
            Integer pendingValue = null;
            if (knownActivities > 0) {
                deliveredValue = delivered;
                pendingValue = knownActivities - delivered;
            }
            DashboardStudentActivityResponse lastActivity = null;
            if (student.lastActivityAt != null) {
                lastActivity = new DashboardStudentActivityResponse(
                    student.lastActivityLabel,
                    student.lastActivityAt
                );
            }
            studentResponses.add(
                new DashboardStudentResponse(
                    student.key,
                    student.name,
                    student.email,
                    student.groupName,
                    deliveredValue,
                    pendingValue,
                    average(studentGrades),
                    lastActivity,
                    weeklyActivityResponses(student),
                    null,
                    List.copyOf(studentActivities)
                )
            );
        }
        studentResponses.sort(
            Comparator.comparing(DashboardStudentResponse::name, String.CASE_INSENSITIVE_ORDER)
        );

        int taskCount = 0;
        int quizCount = 0;
        for (String type : activityTypes.values()) {
            if ("ASSIGNMENT".equals(type)) {
                taskCount++;
            } else if ("QUIZ".equals(type) || "EVALUATION".equals(type)) {
                quizCount++;
            }
        }

        Integer studentCount = null;
        Integer taskCountValue = null;
        Integer quizCountValue = null;
        Integer studentsWithoutActivitiesValue = null;
        if (!students.isEmpty()) {
            studentCount = students.size();
        }
        if (!activityTypes.isEmpty()) {
            taskCountValue = taskCount;
            quizCountValue = quizCount;
        }
        if (completeDeliveryCoverage) {
            studentsWithoutActivitiesValue = studentsWithoutActivities;
        }
        Integer lowPerformanceStudents = null;
        int lowPerformanceCount = 0;
        boolean gradesAvailable = false;
        for (DashboardStudentResponse student : studentResponses) {
            if (student.averageGrade() == null) {
                continue;
            }
            gradesAvailable = true;
            if (student.averageGrade() < LOW_PERFORMANCE_THRESHOLD) {
                lowPerformanceCount++;
            }
        }
        if (gradesAvailable) {
            lowPerformanceStudents = lowPerformanceCount;
        }
        Integer openAlertCount = openAlertCount(
            engagement.irregularAttendanceStudents(),
            engagement.inactiveStudents(),
            studentsWithoutActivitiesValue,
            lowPerformanceStudents
        );
        DashboardGeneralIndicatorsResponse general = new DashboardGeneralIndicatorsResponse(
            studentCount,
            null,
            taskCountValue,
            quizCountValue,
            average(grades),
            studentsWithoutActivitiesValue,
            lowPerformanceStudents,
            openAlertCount
        );
        List<DashboardActivitySummaryResponse> activitySummaries = activitySummaries(activitySummaryData);
        List<DashboardFindingResponse> findings = findings(general, activitySummaries, engagement);
        general = new DashboardGeneralIndicatorsResponse(
            general.studentCount(),
            general.plannedStudentCount(),
            general.activityCount(),
            general.evaluationCount(),
            general.averageGrade(),
            general.studentsWithoutSubmissions(),
            general.lowPerformanceStudents(),
            findings.size()
        );
        return new DevelopmentDashboardResponse(
            DashboardAvailability.PARTIAL,
            trackingAt,
            general,
            List.of(),
            findings,
            List.copyOf(studentResponses),
            activitySummaries,
            activityQuestions,
            engagement,
            moodleConnection
        );
    }

    private Map<String, StudentData> students(
        List<MoodleImportRecord> imported,
        Map<Long, MoodleImportDatasetType> types,
        MoodleImportSelection selected
    ) {
        Map<String, StudentData> students = new LinkedHashMap<>();
        if (selected.backupId() != null) {
            for (MoodleImportRecord record : imported) {
                if (
                    types.get(record.getBatchId()) == MoodleImportDatasetType.BACKUP &&
                    clean(record.getEventName()) == null
                ) {
                    addStudent(students, record);
                }
            }
        } else if (selected.gradebookId() != null) {
            for (MoodleImportRecord record : imported) {
                if (types.get(record.getBatchId()) == MoodleImportDatasetType.GRADEBOOK) {
                    addStudent(students, record);
                }
            }
        }
        return students;
    }

    private Map<String, EvaluationData> evaluations(
        List<MoodleImportRecord> imported,
        Map<Long, MoodleImportDatasetType> types,
        MoodleImportSelection selected,
        Map<String, StudentData> students,
        Instant trackingAt
    ) {
        Map<String, EvaluationData> result = new LinkedHashMap<>();
        if (selected.backupId() != null) {
            for (MoodleImportRecord record : imported) {
                if (!selected.backupId().equals(record.getBatchId())) {
                    continue;
                }
                StudentData student = findStudent(students, record);
                if (student != null && clean(record.getActivityName()) != null) {
                    EvaluationData evaluation = evaluation(student, record, true, trackingAt);
                    result.merge(evaluation.key(), evaluation, EvaluationData::merge);
                }
            }
            return result;
        }
        if (selected.gradebookId() != null) {
            for (MoodleImportRecord record : imported) {
                if (!selected.gradebookId().equals(record.getBatchId())) {
                    continue;
                }
                StudentData student = findStudent(students, record);
                if (student != null && clean(record.getActivityName()) != null) {
                    EvaluationData evaluation = evaluation(student, record, true, trackingAt);
                    result.put(evaluation.key(), evaluation);
                }
            }
        }
        Set<Long> activityBatchIds = selected.activityIds();
        for (MoodleImportRecord record : imported) {
            if (!activityBatchIds.contains(record.getBatchId())) {
                continue;
            }
            StudentData student = findStudent(students, record);
            if (student != null && clean(record.getActivityName()) != null) {
                EvaluationData evaluation = evaluation(student, record, true, trackingAt);
                EvaluationData previous = result.get(evaluation.key());
                if (previous != null && "EVALUATION".equals(evaluation.activityType)) {
                    evaluation.activityType = previous.activityType;
                }
                result.put(evaluation.key(), evaluation);
            }
        }
        applySubmissionEvidence(imported, types, students, result);
        return result;
    }

    private void applySubmissionEvidence(
        List<MoodleImportRecord> imported,
        Map<Long, MoodleImportDatasetType> types,
        Map<String, StudentData> students,
        Map<String, EvaluationData> evaluations
    ) {
        for (MoodleImportRecord record : imported) {
            if (types.get(record.getBatchId()) != MoodleImportDatasetType.LOGS) {
                continue;
            }
            MoodleEvent event = new MoodleEvent(record.getEventName());
            if (!event.isSubmission()) {
                continue;
            }
            StudentData student = findStudent(students, record);
            if (student == null) {
                student = findStudentByDisplayName(students, record.getUserDisplayName());
            }
            String activityName = clean(record.getActivityName());
            if (student == null || activityName == null) {
                continue;
            }
            String activityId = MoodleEvent.normalizedKey(activityName);
            EvaluationData evaluation = evaluations.get(student.key + "\u0000" + activityId);
            if (evaluation != null) {
                evaluation.markDelivered(record.getOccurredAt());
            }
        }
    }

    private void addStudent(Map<String, StudentData> students, MoodleImportRecord record) {
        String email = clean(record.getEmail());
        String key = identity(record);
        if (key == null) {
            return;
        }
        String name = clean(record.getUserDisplayName());
        if (name == null) {
            name = "Estudiante";
        }
        String studentName = name;
        StudentData student = students.computeIfAbsent(key, ignored ->
            new StudentData(key, studentName, email, clean(record.getGroupName()))
        );
        if (student.groupName == null) {
            student.groupName = clean(record.getGroupName());
        }
    }

    private StudentData findStudent(Map<String, StudentData> students, MoodleImportRecord record) {
        String key = identity(record);
        StudentData found = null;
        if (key != null) {
            found = students.get(key);
        }
        if (found != null) {
            return found;
        }
        String name = normalized(record.getUserDisplayName());
        for (StudentData student : students.values()) {
            if (name != null && name.equals(normalized(student.name))) {
                return student;
            }
        }
        return null;
    }

    private EvaluationData evaluation(
        StudentData student,
        MoodleImportRecord record,
        boolean deliveryKnown,
        Instant trackingAt
    ) {
        boolean activityStarted =
            record.getActivityStartAt() == null || !record.getActivityStartAt().isAfter(trackingAt);
        String status = normalized(record.getStatus());
        boolean delivered =
            deliveryKnown &&
            (record.getGrade() != null ||
                Set.of(
                    "finished",
                    "completed",
                    "submitted",
                    "submitted for grading",
                    "graded",
                    "finalizado",
                    "finalizada",
                    "completado",
                    "completada",
                    "entregado",
                    "entregada",
                    "calificado",
                    "calificada"
                ).contains(Objects.toString(status, "")));
        boolean available =
            Boolean.TRUE.equals(record.getActivityVisible()) &&
            Boolean.FALSE.equals(record.getActivityRestricted()) &&
            activityStarted;
        EvaluationData evaluation = new EvaluationData(
            student.key,
            record.getActivityName().trim(),
            record.getActivityType(),
            deliveryKnown && (available || delivered),
            delivered,
            record.getGrade(),
            record.getMaxGrade(),
            record.getOccurredAt()
        );
        evaluation.activityId = recordActivityId(record);
        evaluation.opensAt = record.getActivityStartAt();
        evaluation.dueAt = record.getActivityDueAt();
        evaluation.visible = record.getActivityVisible();
        evaluation.restricted = record.getActivityRestricted();
        evaluation.status = record.getStatus();
        evaluation.questions = readQuestionResults(record.getQuestionResultsJson())
            .stream()
            .map(question -> {
                Double questionPercentage;
                if (question.score() == null) {
                    questionPercentage = null;
                } else {
                    questionPercentage = percentageOrRaw(question.score(), question.maximum());
                }
                return new DashboardStudentQuestionResponse(
                    question.label(),
                    question.score(),
                    question.maximum(),
                    questionPercentage
                );
            })
            .toList();
        evaluation.overdue =
            Boolean.TRUE.equals(evaluation.visible) &&
            Boolean.FALSE.equals(evaluation.restricted) &&
            activityStarted &&
            evaluation.dueAt != null &&
            evaluation.dueAt.isBefore(trackingAt);
        return evaluation;
    }

    private String recordActivityId(MoodleImportRecord record) {
        String externalId = clean(record.getActivityExternalId());
        if (externalId == null) {
            return MoodleEvent.normalizedKey(record.getActivityName());
        } else {
            return externalId;
        }
    }

    private DashboardStudentEvaluationResponse studentEvaluation(EvaluationData evaluation) {
        Double evaluationPercentage;
        if (evaluation.grade == null) {
            evaluationPercentage = null;
        } else {
            evaluationPercentage = percentageOrRaw(evaluation.grade, evaluation.maximum);
        }
        return new DashboardStudentEvaluationResponse(
            evaluation.activityId,
            evaluation.activityName,
            evaluation.activityType,
            evaluation.status,
            evaluation.deliveryKnown,
            evaluation.delivered,
            evaluation.overdue && !evaluation.delivered,
            evaluation.grade,
            evaluation.maximum,
            evaluationPercentage,
            evaluation.occurredAt,
            evaluation.opensAt,
            evaluation.dueAt,
            evaluation.visible,
            evaluation.restricted,
            evaluation.gradeAt,
            evaluation.questions
        );
    }

    private String identity(MoodleImportRecord record) {
        String email = clean(record.getEmail());
        if (email != null) {
            return (
                "student:" +
                UUID.nameUUIDFromBytes(email.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8))
            );
        }
        String external = clean(record.getExternalUserId());
        if (external != null) {
            return "external:" + external.toLowerCase(Locale.ROOT);
        }
        String name = normalized(record.getUserDisplayName());
        if (name == null) {
            return null;
        }
        return "name:" + name;
    }

    private List<DashboardActivityQuestionsResponse> activityQuestions(
        List<MoodleImportRecord> imported,
        Map<Long, MoodleImportDatasetType> types
    ) {
        Map<String, ActivityQuestionData> activities = new LinkedHashMap<>();
        for (MoodleImportRecord record : imported) {
            MoodleImportDatasetType type = types.get(record.getBatchId());
            if (type != MoodleImportDatasetType.ACTIVITY_GRADES && type != MoodleImportDatasetType.BACKUP) {
                continue;
            }
            if (clean(record.getActivityName()) == null) {
                continue;
            }
            List<MoodleImportParser.ParsedQuestionResult> questions = readQuestionResults(
                record.getQuestionResultsJson()
            );
            if (questions.isEmpty()) {
                continue;
            }
            String activityId = recordActivityId(record);
            ActivityQuestionData activity = activities.computeIfAbsent(activityId, ignored ->
                new ActivityQuestionData(
                    activityId,
                    record.getActivityName().trim(),
                    record.getActivityType()
                )
            );
            String studentId = identity(record);
            if (studentId == null) {
                studentId = record.getBatchId() + ":" + record.getRowNumber();
            }
            activity.participants.add(studentId);
            for (MoodleImportParser.ParsedQuestionResult question : questions) {
                if (question.score() == null || question.maximum() == null || question.maximum() <= 0) {
                    continue;
                }
                String questionKey = normalized(question.label()) + ":" + question.maximum();
                activity.questions
                    .computeIfAbsent(questionKey, ignored ->
                        new QuestionData(question.label(), question.maximum())
                    )
                    .add(question.score(), question.text());
            }
        }

        List<DashboardActivityQuestionsResponse> result = new ArrayList<>();
        for (ActivityQuestionData activity : activities.values()) {
            List<DashboardQuestionPerformanceResponse> questions = new ArrayList<>();
            for (QuestionData question : activity.questions.values()) {
                questions.add(
                    new DashboardQuestionPerformanceResponse(
                        question.label,
                        rounded(question.scoreSum / question.count),
                        question.maximum,
                        rounded(question.percentageSum / question.count),
                        question.count,
                        question.text
                    )
                );
            }
            result.add(
                new DashboardActivityQuestionsResponse(
                    activity.id,
                    activity.name,
                    activity.type,
                    activity.participants.size(),
                    questions
                )
            );
        }
        result.sort(
            Comparator.comparing(DashboardActivityQuestionsResponse::name, String.CASE_INSENSITIVE_ORDER)
        );
        return List.copyOf(result);
    }

    private List<DashboardActivitySummaryResponse> activitySummaries(
        Map<String, ActivitySummaryData> summaries
    ) {
        List<DashboardActivitySummaryResponse> result = new ArrayList<>();
        for (ActivitySummaryData summary : summaries.values()) {
            Double averageGrade = null;
            if (summary.gradeCount > 0) {
                averageGrade = rounded(summary.gradeSum / summary.gradeCount);
            }
            result.add(
                new DashboardActivitySummaryResponse(
                    summary.id,
                    summary.name,
                    summary.type,
                    summary.delivered,
                    summary.knownDeliveries - summary.delivered,
                    averageGrade,
                    summary.standardDeviation(),
                    summary.gradeCount,
                    summary.overdue,
                    summary.opensAt,
                    summary.dueAt,
                    summary.visible,
                    summary.restricted
                )
            );
        }
        result.sort(
            Comparator.comparing(DashboardActivitySummaryResponse::name, String.CASE_INSENSITIVE_ORDER)
        );
        return List.copyOf(result);
    }

    private DashboardEngagementResponse engagement(
        List<MoodleImportRecord> imported,
        Map<Long, MoodleImportDatasetType> types,
        Map<String, StudentData> students
    ) {
        boolean logsImported =
            types.containsValue(MoodleImportDatasetType.LOGS) ||
            imported
                .stream()
                .anyMatch(
                    record ->
                        types.get(record.getBatchId()) == MoodleImportDatasetType.BACKUP &&
                        clean(record.getEventName()) != null
                );
        if (!logsImported) {
            return DashboardEngagementResponse.empty();
        }

        Map<LocalDate, WeeklyData> weeks = new LinkedHashMap<>();
        Map<LocalDate, Map<String, Integer>> weeklyParticipation = new LinkedHashMap<>();
        Map<LocalDate, Map<String, Map<String, Integer>>> participationActivities = new LinkedHashMap<>();
        Map<String, List<Instant>> activeTimes = new LinkedHashMap<>();
        Map<String, Integer> socialCounts = new LinkedHashMap<>();
        Map<String, String> studentNames = new LinkedHashMap<>();
        Map<String, Set<String>> attendedMeetings = new LinkedHashMap<>();
        Set<String> meetings = new LinkedHashSet<>();
        Map<String, Map<String, Integer>> submissions = new LinkedHashMap<>();
        Map<String, String> activityNames = new LinkedHashMap<>();
        Map<String, Integer> consultations = new LinkedHashMap<>();
        Map<String, List<Instant>> deliveryTimes = new LinkedHashMap<>();
        Map<String, DashboardPendingEvaluationResponse> deliveryDetails = new LinkedHashMap<>();
        Map<String, List<Instant>> gradingTimes = new LinkedHashMap<>();
        Instant latestParticipation = null;

        for (StudentData student : students.values()) {
            studentNames.put(student.key, student.name);
            socialCounts.put(student.key, 0);
        }

        for (MoodleImportRecord record : imported) {
            MoodleImportDatasetType type = types.get(record.getBatchId());
            boolean logRecord =
                type == MoodleImportDatasetType.LOGS ||
                (type == MoodleImportDatasetType.BACKUP && clean(record.getEventName()) != null);
            if (!logRecord || record.getOccurredAt() == null) {
                continue;
            }
            MoodleEvent event = new MoodleEvent(record.getEventName());
            LocalDate week = weekStart(record.getOccurredAt());
            WeeklyData weekly = weeks.computeIfAbsent(week, ignored -> new WeeklyData());
            StudentData student = findStudent(students, record);
            if (student == null) {
                student = findStudentByDisplayName(students, record.getUserDisplayName());
            }
            if (student != null) {
                String studentKey = student.key;
                if (latestParticipation == null || record.getOccurredAt().isAfter(latestParticipation)) {
                    latestParticipation = record.getOccurredAt();
                }
                if (event.isActive()) {
                    weekly.activeStudents.add(studentKey);
                    activeTimes
                        .computeIfAbsent(studentKey, ignored -> new ArrayList<>())
                        .add(record.getOccurredAt());
                    student.activity(record.getEventName(), record.getOccurredAt());
                    student.weeklyActivity.merge(week, 1, Integer::sum);
                }
                if (event.isAttendance()) {
                    weekly.attendanceStudents.add(studentKey);
                    String meeting = contextKey(record);
                    meetings.add(meeting);
                    attendedMeetings
                        .computeIfAbsent(studentKey, ignored -> new LinkedHashSet<>())
                        .add(meeting);
                }
                if (event.isParticipation()) {
                    weekly.participationActions++;
                    student.weeklyParticipation.merge(week, 1, Integer::sum);
                    String eventType = event.participationType();
                    weeklyParticipation
                        .computeIfAbsent(week, ignored -> new LinkedHashMap<>())
                        .merge(eventType, 1, Integer::sum);
                    participationActivities
                        .computeIfAbsent(week, ignored -> new LinkedHashMap<>())
                        .computeIfAbsent(eventType, ignored -> new LinkedHashMap<>())
                        .merge(activityLabel(record), 1, Integer::sum);
                }
                if (event.isSocial()) {
                    socialCounts.merge(studentKey, 1, Integer::sum);
                    student.weeklySocial.merge(week, 1, Integer::sum);
                    String activity = contextKey(record);
                    activityNames.putIfAbsent(activity, activityLabel(record));
                    consultations.merge(activity, 1, Integer::sum);
                }
                if (event.isSubmission()) {
                    String activity = contextKey(record);
                    activityNames.putIfAbsent(activity, activityLabel(record));
                    submissions
                        .computeIfAbsent(activity, ignored -> new LinkedHashMap<>())
                        .merge(studentKey, 1, Integer::sum);
                    String delivery = deliveryKey(studentNames.get(studentKey), record);
                    if (delivery != null) {
                        var detail = new DashboardPendingEvaluationResponse(
                            studentKey,
                            studentNames.get(studentKey),
                            activityLabel(record),
                            record.getOccurredAt()
                        );
                        deliveryDetails.merge(delivery, detail, (previous, next) -> {
                            if (next.submittedAt().isAfter(previous.submittedAt())) {
                                return next;
                            } else {
                                return previous;
                            }
                        });
                        deliveryTimes
                            .computeIfAbsent(delivery, ignored -> new ArrayList<>())
                            .add(record.getOccurredAt());
                    }
                }
            } else {
                if (event.isTeaching()) {
                    weekly.teachingActions++;
                }
                if (event.isForumPost() && announcementContext(record.getEventContext())) {
                    weekly.announcements++;
                }
            }
            boolean unresolvedBackupGrade =
                type == MoodleImportDatasetType.BACKUP &&
                event.isUserGrade() &&
                clean(record.getActivityExternalId()) == null;
            if (event.isGrading() && !unresolvedBackupGrade) {
                String key = deliveryKey(record.getRelatedUserDisplayName(), record);
                if (key != null) {
                    gradingTimes
                        .computeIfAbsent(key, ignored -> new ArrayList<>())
                        .add(record.getOccurredAt());
                }
            }
        }

        List<DashboardWeeklyEngagementResponse> weekly = weeklyResponses(weeks, studentNames.size());
        List<DashboardWeeklyEventCountResponse> weeklyByType = weeklyEventResponses(
            weeklyParticipation,
            participationActivities
        );
        CurrentEngagement current = currentEngagement(activeTimes, studentNames, latestParticipation);
        Integer irregularAttendance = irregularAttendance(studentNames, attendedMeetings, meetings);
        SocialSummary social = socialSummary(socialCounts, studentNames);
        List<DashboardActivityInsightResponse> reentries = resubmissionResponses(submissions, activityNames);
        List<DashboardActivityInsightResponse> consultationResponses = consultationResponses(
            consultations,
            activityNames
        );
        ResponseSummary response = responseSummary(deliveryTimes, gradingTimes, true);

        return new DashboardEngagementResponse(
            true,
            true,
            weekly,
            weeklyByType,
            current.activeStudents,
            current.activePercentage,
            current.decliningStudents,
            current.decliningStudentNames,
            current.inactiveStudents,
            current.inactiveStudentNames,
            INACTIVITY_DAYS,
            irregularAttendance,
            social.isolatedStudents,
            social.topShare,
            social.students,
            reentries,
            consultationResponses,
            response.averageHours,
            response.pendingEvaluations,
            response.pendingKeys.stream().map(deliveryDetails::get).filter(Objects::nonNull).toList()
        );
    }

    private List<DashboardWeeklyEngagementResponse> weeklyResponses(
        Map<LocalDate, WeeklyData> weeks,
        int studentCount
    ) {
        List<LocalDate> dates = new ArrayList<>(weeks.keySet());
        dates.sort(LocalDate::compareTo);
        List<DashboardWeeklyEngagementResponse> result = new ArrayList<>();
        for (LocalDate date : dates) {
            WeeklyData data = weeks.get(date);
            Double attendancePercentage = percentage(data.attendanceStudents.size(), studentCount);
            Double activePercentage = percentage(data.activeStudents.size(), studentCount);
            result.add(
                new DashboardWeeklyEngagementResponse(
                    date,
                    data.attendanceStudents.size(),
                    attendancePercentage,
                    data.activeStudents.size(),
                    activePercentage,
                    data.participationActions,
                    data.teachingActions,
                    data.announcements
                )
            );
        }
        return List.copyOf(result);
    }

    private List<DashboardWeeklyEventCountResponse> weeklyEventResponses(
        Map<LocalDate, Map<String, Integer>> weeklyEvents,
        Map<LocalDate, Map<String, Map<String, Integer>>> activities
    ) {
        List<DashboardWeeklyEventCountResponse> result = new ArrayList<>();
        for (Map.Entry<LocalDate, Map<String, Integer>> week : weeklyEvents.entrySet()) {
            for (Map.Entry<String, Integer> event : week.getValue().entrySet()) {
                result.add(
                    new DashboardWeeklyEventCountResponse(
                        week.getKey(),
                        event.getKey(),
                        event.getValue(),
                        Map.copyOf(
                            activities
                                .getOrDefault(week.getKey(), Map.of())
                                .getOrDefault(event.getKey(), Map.of())
                        )
                    )
                );
            }
        }
        result.sort(
            Comparator.comparing(DashboardWeeklyEventCountResponse::weekStart).thenComparing(
                DashboardWeeklyEventCountResponse::eventType
            )
        );
        return List.copyOf(result);
    }

    private List<DashboardStudentWeeklyActivityResponse> weeklyActivityResponses(StudentData student) {
        List<DashboardStudentWeeklyActivityResponse> result = new ArrayList<>();
        for (Map.Entry<LocalDate, Integer> entry : student.weeklyActivity.entrySet()) {
            result.add(
                new DashboardStudentWeeklyActivityResponse(
                    entry.getKey(),
                    entry.getValue(),
                    student.weeklyParticipation.getOrDefault(entry.getKey(), 0),
                    student.weeklySocial.getOrDefault(entry.getKey(), 0)
                )
            );
        }
        result.sort(Comparator.comparing(DashboardStudentWeeklyActivityResponse::weekStart));
        return List.copyOf(result);
    }

    private CurrentEngagement currentEngagement(
        Map<String, List<Instant>> activeTimes,
        Map<String, String> students,
        Instant latest
    ) {
        if (latest == null || students.isEmpty()) {
            return new CurrentEngagement(null, null, null, List.of(), null, List.of());
        }
        Instant currentStart = latest.minus(Duration.ofDays(INACTIVITY_DAYS));
        Instant historyStart = currentStart.minus(Duration.ofDays(28));
        int active = 0;
        int declining = 0;
        int inactive = 0;
        List<String> decliningStudentNames = new ArrayList<>();
        List<String> inactiveStudentNames = new ArrayList<>();
        for (String student : students.keySet()) {
            List<Instant> times = activeTimes.getOrDefault(student, List.of());
            int currentCount = 0;
            int previousCount = 0;
            Instant last = null;
            for (Instant time : times) {
                if (last == null || time.isAfter(last)) {
                    last = time;
                }
                if (!time.isBefore(currentStart) && !time.isAfter(latest)) {
                    currentCount++;
                } else if (!time.isBefore(historyStart) && time.isBefore(currentStart)) {
                    previousCount++;
                }
            }
            if (currentCount > 0) {
                active++;
            }
            if (last == null || last.isBefore(currentStart)) {
                inactive++;
                inactiveStudentNames.add(students.get(student));
            }
            double previousWeeklyAverage = previousCount / 4.0;
            if (previousWeeklyAverage >= 2 && currentCount < previousWeeklyAverage * 0.5) {
                declining++;
                decliningStudentNames.add(students.get(student));
            }
        }
        decliningStudentNames.sort(String.CASE_INSENSITIVE_ORDER);
        inactiveStudentNames.sort(String.CASE_INSENSITIVE_ORDER);
        return new CurrentEngagement(
            active,
            percentage(active, students.size()),
            declining,
            List.copyOf(decliningStudentNames),
            inactive,
            List.copyOf(inactiveStudentNames)
        );
    }

    private Integer irregularAttendance(
        Map<String, String> students,
        Map<String, Set<String>> attendedMeetings,
        Set<String> meetings
    ) {
        if (students.isEmpty() || meetings.isEmpty()) {
            return null;
        }
        int irregular = 0;
        for (String student : students.keySet()) {
            int attended = attendedMeetings.getOrDefault(student, Set.of()).size();
            if (attended / (double) meetings.size() < 0.75) {
                irregular++;
            }
        }
        return irregular;
    }

    private Integer openAlertCount(Integer... counts) {
        int total = 0;
        boolean available = false;
        for (Integer count : counts) {
            if (count == null) {
                continue;
            }
            available = true;
            total += count;
        }
        if (!available) {
            return null;
        }
        return total;
    }

    private List<DashboardFindingResponse> findings(
        DashboardGeneralIndicatorsResponse general,
        List<DashboardActivitySummaryResponse> activities,
        DashboardEngagementResponse engagement
    ) {
        List<DashboardFindingResponse> result = new ArrayList<>();
        addCountFinding(
            result,
            DashboardFindingType.STUDENTS_WITHOUT_SUBMISSIONS,
            general.studentsWithoutSubmissions(),
            null
        );
        addCountFinding(
            result,
            DashboardFindingType.DECLINING_ACTIVITY,
            engagement.decliningStudents(),
            null
        );
        addCountFinding(
            result,
            DashboardFindingType.NO_RECENT_ACTIVITY,
            engagement.inactiveStudents(),
            engagement.inactivityWindowDays()
        );
        addCountFinding(
            result,
            DashboardFindingType.LOW_STUDENT_PERFORMANCE,
            general.lowPerformanceStudents(),
            null
        );
        addCountFinding(
            result,
            DashboardFindingType.NO_SOCIAL_PARTICIPATION,
            engagement.isolatedStudents(),
            null
        );
        if (engagement.pendingEvaluations() != null && engagement.pendingEvaluations() > 0) {
            result.add(
                finding(
                    result,
                    DashboardFindingType.PENDING_EVALUATIONS,
                    DashboardFindingScope.DEVELOPMENT,
                    null,
                    null,
                    null,
                    engagement.pendingEvaluations().doubleValue(),
                    null,
                    null
                )
            );
        }
        for (DashboardActivitySummaryResponse activity : activities) {
            int deliveryTotal = activity.deliveredStudents() + activity.pendingStudents();
            if (activity.overdueStudents() > 0) {
                result.add(
                    finding(
                        result,
                        DashboardFindingType.ACTIVITY_PENDING_SUBMISSIONS,
                        DashboardFindingScope.ACTIVITY,
                        activity.id(),
                        activity.name(),
                        activity.overdueStudents(),
                        percentage(activity.overdueStudents(), deliveryTotal),
                        null,
                        null
                    )
                );
            }
            if (activity.averageGrade() != null && activity.averageGrade() < LOW_PERFORMANCE_THRESHOLD) {
                result.add(
                    finding(
                        result,
                        DashboardFindingType.ACTIVITY_LOW_AVERAGE,
                        DashboardFindingScope.ACTIVITY,
                        activity.id(),
                        activity.name(),
                        activity.gradedStudents(),
                        activity.averageGrade(),
                        LOW_PERFORMANCE_THRESHOLD,
                        null
                    )
                );
            }
        }
        return List.copyOf(result);
    }

    private void addCountFinding(
        List<DashboardFindingResponse> findings,
        DashboardFindingType type,
        Integer count,
        Integer periodDays
    ) {
        if (count == null || count <= 0) {
            return;
        }
        Double threshold;
        if (type == DashboardFindingType.LOW_STUDENT_PERFORMANCE) {
            threshold = LOW_PERFORMANCE_THRESHOLD;
        } else {
            threshold = null;
        }
        findings.add(
            finding(
                findings,
                type,
                DashboardFindingScope.DEVELOPMENT,
                null,
                null,
                count,
                null,
                threshold,
                periodDays
            )
        );
    }

    private DashboardFindingResponse finding(
        List<DashboardFindingResponse> findings,
        DashboardFindingType type,
        DashboardFindingScope scope,
        String subjectId,
        String subjectLabel,
        Integer affectedStudents,
        Double measuredValue,
        Double threshold,
        Integer periodDays
    ) {
        return new DashboardFindingResponse(
            "finding-" + (findings.size() + 1),
            type,
            scope,
            subjectId,
            subjectLabel,
            affectedStudents,
            measuredValue,
            threshold,
            periodDays
        );
    }

    private SocialSummary socialSummary(Map<String, Integer> counts, Map<String, String> names) {
        if (names.isEmpty()) {
            return new SocialSummary(null, null, List.of());
        }
        int total = 0;
        int isolated = 0;
        List<Map.Entry<String, Integer>> ordered = new ArrayList<>();
        for (String student : names.keySet()) {
            int count = counts.getOrDefault(student, 0);
            total += count;
            if (count == 0) {
                isolated++;
            }
            ordered.add(Map.entry(student, count));
        }
        ordered.sort((first, second) -> Integer.compare(second.getValue(), first.getValue()));
        int topSize = Math.max(1, (int) Math.ceil(ordered.size() * 0.2));
        int topCount = 0;
        List<DashboardStudentParticipationResponse> students = new ArrayList<>();
        for (int index = 0; index < ordered.size(); index++) {
            Map.Entry<String, Integer> entry = ordered.get(index);
            if (index < topSize) {
                topCount += entry.getValue();
            }
            students.add(
                new DashboardStudentParticipationResponse(
                    names.get(entry.getKey()),
                    entry.getValue(),
                    percentage(entry.getValue(), total)
                )
            );
        }
        Double topShare = percentage(topCount, total);
        return new SocialSummary(isolated, topShare, List.copyOf(students));
    }

    private List<DashboardActivityInsightResponse> resubmissionResponses(
        Map<String, Map<String, Integer>> submissions,
        Map<String, String> names
    ) {
        List<DashboardActivityInsightResponse> result = new ArrayList<>();
        for (Map.Entry<String, Map<String, Integer>> activity : submissions.entrySet()) {
            int reentries = 0;
            for (Integer count : activity.getValue().values()) {
                if (count > 1) {
                    reentries++;
                }
            }
            result.add(
                new DashboardActivityInsightResponse(
                    names.getOrDefault(activity.getKey(), activity.getKey()),
                    reentries,
                    activity.getValue().size(),
                    percentage(reentries, activity.getValue().size())
                )
            );
        }
        result.sort((first, second) ->
            Double.compare(safePercentage(second.percentage()), safePercentage(first.percentage()))
        );
        return List.copyOf(result);
    }

    private List<DashboardActivityInsightResponse> consultationResponses(
        Map<String, Integer> consultations,
        Map<String, String> names
    ) {
        List<DashboardActivityInsightResponse> result = new ArrayList<>();
        int total = consultations.values().stream().mapToInt(Integer::intValue).sum();
        for (Map.Entry<String, Integer> activity : consultations.entrySet()) {
            result.add(
                new DashboardActivityInsightResponse(
                    names.getOrDefault(activity.getKey(), activity.getKey()),
                    activity.getValue(),
                    total,
                    percentage(activity.getValue(), total)
                )
            );
        }
        result.sort((first, second) -> Integer.compare(second.count(), first.count()));
        return List.copyOf(result);
    }

    private ResponseSummary responseSummary(
        Map<String, List<Instant>> deliveries,
        Map<String, List<Instant>> grades,
        boolean teachingImported
    ) {
        if (!teachingImported || deliveries.isEmpty()) {
            Integer pending = null;
            if (teachingImported) {
                pending = 0;
            }
            return new ResponseSummary(null, pending, List.of());
        }
        double hours = 0;
        int responses = 0;
        int pending = 0;
        List<String> pendingKeys = new ArrayList<>();
        for (Map.Entry<String, List<Instant>> delivery : deliveries.entrySet()) {
            List<Instant> gradeTimes = grades.getOrDefault(delivery.getKey(), List.of());
            for (Instant submittedAt : delivery.getValue()) {
                Instant firstResponse = null;
                for (Instant gradedAt : gradeTimes) {
                    if (
                        !gradedAt.isBefore(submittedAt) &&
                        (firstResponse == null || gradedAt.isBefore(firstResponse))
                    ) {
                        firstResponse = gradedAt;
                    }
                }
                if (firstResponse != null) {
                    hours += Duration.between(submittedAt, firstResponse).toMinutes() / 60.0;
                    responses++;
                }
            }
            Instant latestDelivery = delivery.getValue().stream().max(Instant::compareTo).orElse(null);
            boolean evaluated = false;
            if (latestDelivery != null) {
                for (Instant gradedAt : gradeTimes) {
                    if (!gradedAt.isBefore(latestDelivery)) {
                        evaluated = true;
                        break;
                    }
                }
            }
            if (!evaluated) {
                pending++;
                pendingKeys.add(delivery.getKey());
            }
        }
        Double averageHours = null;
        if (responses > 0) {
            averageHours = rounded(hours / responses);
        }
        return new ResponseSummary(averageHours, pending, List.copyOf(pendingKeys));
    }

    private StudentData findStudentByDisplayName(Map<String, StudentData> students, String displayName) {
        String name = normalized(displayName);
        if (name == null) {
            return null;
        }
        for (StudentData student : students.values()) {
            if (name.equals(normalized(student.name))) {
                return student;
            }
        }
        return null;
    }

    private String contextKey(MoodleImportRecord record) {
        String activityId = clean(record.getActivityExternalId());
        if (activityId != null) {
            return activityId;
        }
        String context = MoodleEvent.normalizedKey(record.getEventContext());
        if (!context.isBlank()) {
            return context;
        }
        return "course";
    }

    private String activityLabel(MoodleImportRecord record) {
        String activity = clean(record.getActivityName());
        if (activity != null) {
            return activity;
        }
        String context = clean(record.getEventContext());
        if (context != null) {
            return context;
        }
        return "Curso";
    }

    private String deliveryKey(String user, MoodleImportRecord record) {
        String normalizedUser = normalized(user);
        if (normalizedUser == null || "-".equals(normalizedUser)) {
            return null;
        }
        return normalizedUser + "\u0000" + contextKey(record);
    }

    private boolean announcementContext(String context) {
        String key = MoodleEvent.normalizedKey(context);
        return key.contains("announcement") || key.contains("aviso") || key.contains("novedad");
    }

    private LocalDate weekStart(Instant value) {
        return value
            .atZone(TRACKING_ZONE)
            .toLocalDate()
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    private Double percentage(int value, int total) {
        if (total <= 0) {
            return null;
        }
        return rounded((value / (double) total) * 100.0);
    }

    private double safePercentage(Double value) {
        if (value == null) {
            return 0;
        }
        return value;
    }

    private List<MoodleImportParser.ParsedQuestionResult> readQuestionResults(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        try {
            MoodleImportParser.ParsedQuestionResult[] parsed = objectMapper.readValue(
                value,
                MoodleImportParser.ParsedQuestionResult[].class
            );
            return List.of(parsed);
        } catch (JacksonException exception) {
            return List.of();
        }
    }

    private double rounded(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private DevelopmentDashboardResponse emptyDashboard(MoodleConnectionResponse connection) {
        return new DevelopmentDashboardResponse(
            DashboardAvailability.NONE,
            null,
            new DashboardGeneralIndicatorsResponse(null, null, null, null, null, null, null, null),
            List.of(),
            List.of(),
            List.of(),
            List.of(),
            List.of(),
            DashboardEngagementResponse.empty(),
            connection
        );
    }

    private Double percentageOrRaw(double grade, Double maximum) {
        if (maximum == null || maximum <= 0) {
            return grade;
        }
        return Math.round((grade / maximum) * 100.0 * 100.0) / 100.0;
    }

    private Double average(List<Double> values) {
        if (values.isEmpty()) {
            return null;
        }
        double sum = 0;
        int count = 0;
        for (Double value : values) {
            if (value != null && Double.isFinite(value)) {
                sum += value;
                count++;
            }
        }
        if (count == 0) {
            return null;
        }
        return Math.round((sum / count) * 100.0) / 100.0;
    }

    private String normalized(String value) {
        String cleaned = clean(value);
        if (cleaned == null) {
            return null;
        }
        return cleaned.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    private String clean(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private static final class StudentData {

        private final String key;
        private final String name;
        private String email;
        private String groupName;
        private Instant lastActivityAt;
        private String lastActivityLabel;
        private final Map<LocalDate, Integer> weeklyActivity = new LinkedHashMap<>();
        private final Map<LocalDate, Integer> weeklyParticipation = new LinkedHashMap<>();
        private final Map<LocalDate, Integer> weeklySocial = new LinkedHashMap<>();

        private StudentData(String key, String name, String email, String groupName) {
            this.key = key;
            this.name = name;
            this.email = email;
            this.groupName = groupName;
        }

        private void activity(String label, Instant occurredAt) {
            if (occurredAt != null && (lastActivityAt == null || occurredAt.isAfter(lastActivityAt))) {
                lastActivityAt = occurredAt;
                lastActivityLabel = label;
            }
        }
    }

    private static final class ActivityQuestionData {

        private final String id;
        private final String name;
        private final String type;
        private final Set<String> participants = new LinkedHashSet<>();
        private final Map<String, QuestionData> questions = new LinkedHashMap<>();

        private ActivityQuestionData(String id, String name, String type) {
            this.id = id;
            this.name = name;
            this.type = type;
        }
    }

    private static final class ActivitySummaryData {

        private final String id;
        private final String name;
        private final String type;
        private Instant opensAt;
        private Instant dueAt;
        private Boolean visible;
        private Boolean restricted;
        private int overdue;
        private int knownDeliveries;
        private int delivered;
        private double gradeSum;
        private double gradeSquareSum;
        private int gradeCount;

        private ActivitySummaryData(
            String id,
            String name,
            String type,
            Instant opensAt,
            Instant dueAt,
            Boolean visible,
            Boolean restricted
        ) {
            this.id = id;
            this.name = name;
            this.type = type;
            this.opensAt = opensAt;
            this.dueAt = dueAt;
            this.visible = visible;
            this.restricted = restricted;
        }

        private void addDelivery(boolean wasDelivered) {
            knownDeliveries++;
            if (wasDelivered) {
                delivered++;
            }
        }

        private void addGrade(double grade) {
            gradeSum += grade;
            gradeSquareSum += grade * grade;
            gradeCount++;
        }

        private Double standardDeviation() {
            if (gradeCount < 2) {
                return null;
            }
            double average = gradeSum / gradeCount;
            double variance = gradeSquareSum / gradeCount - average * average;
            return Math.round(Math.sqrt(Math.max(0, variance)) * 100.0) / 100.0;
        }
    }

    private static final class QuestionData {

        private final String label;
        private final double maximum;
        private String text;
        private double scoreSum;
        private double percentageSum;
        private int count;

        private QuestionData(String label, double maximum) {
            this.label = label;
            this.maximum = maximum;
        }

        private void add(double score, String questionText) {
            if (count == 0) {
                text = questionText;
            } else if (!Objects.equals(text, questionText)) {
                text = null;
            }
            scoreSum += score;
            percentageSum += (score / maximum) * 100.0;
            count++;
        }
    }

    private static final class EvaluationData {

        private final String studentKey;
        private final String activityName;
        private String activityId;
        private String status;
        private Instant opensAt;
        private Instant dueAt;
        private Boolean visible;
        private Boolean restricted;
        private boolean overdue;
        private String activityType;
        private boolean deliveryKnown;
        private boolean delivered;
        private Double grade;
        private Double maximum;
        private Instant gradeAt;
        private Instant occurredAt;
        private List<DashboardStudentQuestionResponse> questions = List.of();

        private EvaluationData(
            String studentKey,
            String activityName,
            String activityType,
            boolean deliveryKnown,
            boolean delivered,
            Double grade,
            Double maximum,
            Instant occurredAt
        ) {
            this.studentKey = studentKey;
            this.activityName = activityName;
            this.activityId = MoodleEvent.normalizedKey(activityName);
            this.activityType = activityType;
            this.deliveryKnown = deliveryKnown;
            this.delivered = delivered;
            this.grade = grade;
            this.maximum = maximum;
            this.gradeAt = null;
            if (grade != null) {
                this.gradeAt = occurredAt;
            }
            this.occurredAt = occurredAt;
        }

        private String key() {
            return studentKey + "\u0000" + activityId;
        }

        private EvaluationData merge(EvaluationData other) {
            deliveryKnown = deliveryKnown || other.deliveryKnown;
            delivered = delivered || other.delivered;
            if ((activityType == null || "EVALUATION".equals(activityType)) && other.activityType != null) {
                activityType = other.activityType;
            }
            if (other.grade != null && (grade == null || isAfter(other.gradeAt, gradeAt))) {
                grade = other.grade;
                maximum = other.maximum;
                gradeAt = other.gradeAt;
                questions = other.questions;
            } else if (maximum == null && other.maximum != null) {
                maximum = other.maximum;
            }
            if (questions.isEmpty() && !other.questions.isEmpty()) {
                questions = other.questions;
            }
            if (isAfter(other.occurredAt, occurredAt)) {
                occurredAt = other.occurredAt;
            }
            return this;
        }

        private static boolean isAfter(Instant candidate, Instant current) {
            return candidate != null && (current == null || candidate.isAfter(current));
        }

        private void markDelivered(Instant submittedAt) {
            deliveryKnown = true;
            delivered = true;
            if (submittedAt != null && (occurredAt == null || submittedAt.isAfter(occurredAt))) {
                occurredAt = submittedAt;
            }
        }
    }

    private static final class WeeklyData {

        private final Set<String> attendanceStudents = new LinkedHashSet<>();
        private final Set<String> activeStudents = new LinkedHashSet<>();
        private int participationActions;
        private int teachingActions;
        private int announcements;
    }

    private record CurrentEngagement(
        Integer activeStudents,
        Double activePercentage,
        Integer decliningStudents,
        List<String> decliningStudentNames,
        Integer inactiveStudents,
        List<String> inactiveStudentNames
    ) {}

    private record SocialSummary(
        Integer isolatedStudents,
        Double topShare,
        List<DashboardStudentParticipationResponse> students
    ) {}

    private record ResponseSummary(
        Double averageHours,
        Integer pendingEvaluations,
        List<String> pendingKeys
    ) {}
}
