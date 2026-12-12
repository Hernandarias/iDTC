package com.idtc.backend.development.service;

import com.idtc.backend.development.dto.MoodleConnectionResponse;
import com.idtc.backend.development.dto.MoodleImportBatchResponse;
import com.idtc.backend.development.dto.MoodleImportWarningResponse;
import com.idtc.backend.development.dto.MoodleIntegrationConfigurationRequest;
import com.idtc.backend.development.model.MoodleConnection;
import com.idtc.backend.development.model.MoodleImportBatch;
import com.idtc.backend.development.model.MoodleImportDatasetType;
import com.idtc.backend.development.model.MoodleImportRecord;
import com.idtc.backend.development.repository.MoodleConnectionRepository;
import com.idtc.backend.development.repository.MoodleImportBatchRepository;
import com.idtc.backend.development.repository.MoodleImportRecordRepository;
import com.idtc.backend.shared.api.ApiException;
import java.net.URI;
import java.text.Normalizer;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Service
public class MoodleImportService {

    private static final Pattern COURSE_ID_QUERY = Pattern.compile(
        "(?:^|&)id=([0-9]+)(?:&|$)",
        Pattern.CASE_INSENSITIVE
    );

    private final MoodleConnectionRepository connections;

    private final MoodleImportBatchRepository batches;

    private final MoodleImportRecordRepository records;

    private final MoodleImportParser parser;

    private final ObjectMapper objectMapper;

    public MoodleImportService(
        MoodleConnectionRepository connections,
        MoodleImportBatchRepository batches,
        MoodleImportRecordRepository records,
        MoodleImportParser parser,
        ObjectMapper objectMapper
    ) {
        this.connections = connections;
        this.batches = batches;
        this.records = records;
        this.parser = parser;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public MoodleConnectionResponse configure(
        String developmentId,
        String ownerEmail,
        MoodleIntegrationConfigurationRequest request
    ) {
        String courseUrl = normalizeCourseUrl(request.baseUrl());
        Long courseId = courseId(URI.create(courseUrl));
        boolean reused = connections.existsByBaseUrlIgnoreCaseAndDevelopmentIdNot(courseUrl, developmentId);
        if (courseId != null) {
            reused =
                reused ||
                connections
                    .findByCourseIdAndDevelopmentIdNot(courseId, developmentId)
                    .stream()
                    .anyMatch(candidate -> sameMoodleSite(courseUrl, candidate.getBaseUrl()));
        }
        if (reused && !request.confirmReuse()) {
            throw new ApiException(
                HttpStatus.CONFLICT,
                "MOODLE_COURSE_REUSE_CONFIRMATION_REQUIRED",
                "La URL o el identificador ya se usa en otro dictado. Confirmá que querés asociarlo sin mezclar sus lotes históricos."
            );
        }
        MoodleConnection connection = connections
            .findByDevelopmentIdAndOwnerEmailIgnoreCase(developmentId, ownerEmail)
            .orElseGet(MoodleConnection::new);
        connection.setDevelopmentId(developmentId);
        connection.setOwnerEmail(ownerEmail);
        connection.setBaseUrl(courseUrl);
        connection.setCourseName(request.courseName().trim());
        connection.setConfiguredBy(ownerEmail);
        connection.setCourseId(courseId);
        List<MoodleImportBatch> history =
            batches.findByDevelopmentIdAndOwnerEmailIgnoreCaseOrderByImportedAtDescIdDesc(
                developmentId,
                ownerEmail
            );
        connection.setLastImportedAt(
            history
                .stream()
                .map(MoodleImportBatch::getImportedAt)
                .filter(value -> value != null)
                .findFirst()
                .orElse(null)
        );
        Instant reuseConfirmedAt = null;
        if (reused) {
            reuseConfirmedAt = Instant.now();
        }
        connection.setReuseConfirmedAt(reuseConfirmedAt);
        return MoodleConnectionResponse.fromConnection(
            connections.save(connection),
            history.stream().anyMatch(batch -> batch.getDatasetType() != MoodleImportDatasetType.BACKUP),
            parser.maxBackupBytes()
        );
    }

    @Transactional
    public MoodleImportBatchResponse importFile(
        String developmentId,
        String ownerEmail,
        MultipartFile file,
        MoodleImportDatasetType requestedType,
        String activityName
    ) {
        MoodleConnection connection = connections
            .findByDevelopmentIdAndOwnerEmailIgnoreCase(developmentId, ownerEmail)
            .orElseThrow(() ->
                new ApiException(
                    HttpStatus.CONFLICT,
                    "MOODLE_FILE_INTEGRATION_REQUIRED",
                    "Configurá el modo de importación por archivo antes de cargar datos."
                )
            );
        if (requestedType != MoodleImportDatasetType.BACKUP && !manualImportsAllowed(connection)) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "MOODLE_BACKUP_REQUIRED",
                "Las nuevas integraciones de Moodle solo admiten backups MBZ."
            );
        }
        String originalFileName = null;
        if (file != null) {
            originalFileName = file.getOriginalFilename();
        }
        String fileName = safeFileName(originalFileName);
        MoodleImportParser.ParsedImport parsed = parser.parseUpload(
            file,
            fileName,
            requestedType,
            activityName
        );
        List<MoodleImportBatch> history =
            batches.findByDevelopmentIdAndOwnerEmailIgnoreCaseOrderByImportedAtDescIdDesc(
                developmentId,
                ownerEmail
            );
        boolean backupImported = history
            .stream()
            .anyMatch(value -> value.getDatasetType() == MoodleImportDatasetType.BACKUP);
        boolean manualFilesImported = history
            .stream()
            .anyMatch(value -> value.getDatasetType() != MoodleImportDatasetType.BACKUP);
        if (
            (parsed.type() == MoodleImportDatasetType.BACKUP && manualFilesImported) ||
            (parsed.type() != MoodleImportDatasetType.BACKUP && backupImported)
        ) {
            throw new ApiException(
                HttpStatus.CONFLICT,
                "MOODLE_IMPORT_MODE_CONFLICT",
                "El backup y los archivos manuales son alternativas excluyentes. Eliminá las importaciones actuales para cambiar de modalidad."
            );
        }
        Instant now = Instant.now();
        MoodleImportBatch batch = new MoodleImportBatch();
        batch.setDevelopmentId(developmentId);
        batch.setOwnerEmail(ownerEmail);
        batch.setDatasetType(parsed.type());
        batch.setActivityName(parsed.activityName());
        batch.setScopeKey(scopeKey(parsed));
        batch.setFileName(fileName);
        batch.setContentSha256(parsed.sha256());
        batch.setRowCount(
            (int) parsed.records().stream().map(MoodleImportParser.ParsedRecord::rowNumber).distinct().count()
        );
        batch.setWarningsJson(writeWarnings(parsed.warnings()));
        batch.setImportedAt(now);
        batch.setSnapshotAt(parsed.snapshotAt());
        batch.setImportedBy(ownerEmail);
        batch = batches.save(batch);

        List<MoodleImportRecord> importedRecords = new ArrayList<>();
        for (MoodleImportParser.ParsedRecord value : parsed.records()) {
            importedRecords.add(record(batch.getId(), value));
        }
        records.saveAll(importedRecords);
        connection.setLastImportedAt(now);
        connections.save(connection);
        return response(batch, parsed.warnings());
    }

    @Transactional(readOnly = true)
    public List<MoodleImportBatchResponse> activeHistory(String developmentId, String ownerEmail) {
        List<MoodleImportBatch> history =
            batches.findByDevelopmentIdAndOwnerEmailIgnoreCaseOrderByImportedAtDescIdDesc(
                developmentId,
                ownerEmail
            );
        Set<Long> activeIds = new HashSet<>(MoodleImportSelection.fromHistory(history).ids());
        return history
            .stream()
            .filter(batch -> activeIds.contains(batch.getId()))
            .map(batch -> response(batch, readWarnings(batch.getWarningsJson())))
            .toList();
    }

    @Transactional(readOnly = true)
    public List<MoodleImportBatchResponse> history(String developmentId, String ownerEmail) {
        List<MoodleImportBatchResponse> result = new ArrayList<>();
        for (MoodleImportBatch batch : batches.findByDevelopmentIdAndOwnerEmailIgnoreCaseOrderByImportedAtDescIdDesc(
            developmentId,
            ownerEmail
        )) {
            result.add(response(batch, readWarnings(batch.getWarningsJson())));
        }
        return List.copyOf(result);
    }

    @Transactional
    public void deleteBatch(String developmentId, String ownerEmail, Long batchId) {
        MoodleImportBatch batch = batches
            .findByIdAndDevelopmentIdAndOwnerEmailIgnoreCase(batchId, developmentId, ownerEmail)
            .orElseThrow(() ->
                new ApiException(
                    HttpStatus.NOT_FOUND,
                    "MOODLE_IMPORT_BATCH_NOT_FOUND",
                    "No se encontró la importación en este dictado."
                )
            );
        records.deleteByBatchId(batch.getId());
        batches.delete(batch);
        batches.flush();

        Instant latestImport = batches
            .findByDevelopmentIdAndOwnerEmailIgnoreCaseOrderByImportedAtDescIdDesc(developmentId, ownerEmail)
            .stream()
            .map(MoodleImportBatch::getImportedAt)
            .filter(value -> value != null)
            .findFirst()
            .orElse(null);
        connections
            .findByDevelopmentIdAndOwnerEmailIgnoreCase(developmentId, ownerEmail)
            .ifPresent(connection -> {
                connection.setLastImportedAt(latestImport);
                connections.save(connection);
            });
    }

    private MoodleImportRecord record(Long batchId, MoodleImportParser.ParsedRecord value) {
        MoodleImportRecord record = new MoodleImportRecord();
        record.setBatchId(batchId);
        record.setRowNumber(value.rowNumber());
        record.setExternalUserId(value.externalUserId());
        record.setFirstName(value.firstName());
        record.setLastName(value.lastName());
        record.setEmail(value.email());
        record.setUserDisplayName(value.userDisplayName());
        record.setGroupName(value.groupName());
        record.setActivityName(value.activityName());
        record.setActivityType(value.activityType());
        record.setStatus(value.status());
        record.setGrade(value.grade());
        record.setMaxGrade(value.maxGrade());
        record.setActivityStartAt(value.activityStartAt());
        record.setActivityExternalId(value.activityExternalId());
        record.setActivityDueAt(value.activityDueAt());
        record.setActivityVisible(value.activityVisible());
        record.setActivityRestricted(value.activityRestricted());
        record.setOccurredAt(value.occurredAt());
        record.setEventName(value.eventName());
        record.setComponent(value.component());
        record.setEventContext(value.eventContext());
        record.setRelatedUserDisplayName(value.relatedUserDisplayName());
        record.setQuestionResultsJson(writeQuestionResults(value.questionResults()));
        return record;
    }

    private String writeQuestionResults(List<MoodleImportParser.ParsedQuestionResult> questions) {
        if (questions == null || questions.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(questions);
        } catch (JacksonException exception) {
            throw new IllegalStateException(
                "No se pudieron serializar los resultados por pregunta.",
                exception
            );
        }
    }

    private boolean manualImportsAllowed(MoodleConnection connection) {
        return batches.existsByDevelopmentIdAndOwnerEmailIgnoreCaseAndDatasetTypeNot(
            connection.getDevelopmentId(),
            connection.getOwnerEmail(),
            MoodleImportDatasetType.BACKUP
        );
    }

    private String normalizeCourseUrl(String value) {
        URI uri;
        try {
            uri = URI.create(value.trim()).normalize();
        } catch (RuntimeException exception) {
            throw invalidUrl();
        }
        String scheme = uri.getScheme();
        if (
            scheme == null ||
            !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https")) ||
            uri.getHost() == null ||
            uri.getHost().isBlank() ||
            uri.getUserInfo() != null ||
            uri.getFragment() != null
        ) {
            throw invalidUrl();
        }
        try {
            String path = uri.getPath();
            if (path == null || path.isBlank()) {
                path = "/";
            }
            Long courseId = courseId(uri);
            String query = uri.getRawQuery();
            if (courseId != null) {
                query = "id=" + courseId;
            }
            return new URI(
                scheme.toLowerCase(Locale.ROOT),
                null,
                uri.getHost().toLowerCase(Locale.ROOT),
                uri.getPort(),
                path,
                query,
                null
            ).toString();
        } catch (Exception exception) {
            throw invalidUrl();
        }
    }

    private Long courseId(URI uri) {
        String query = uri.getRawQuery();
        if (query == null || query.isBlank()) {
            return null;
        }
        Matcher matcher = COURSE_ID_QUERY.matcher(query);
        if (!matcher.find()) {
            return null;
        }
        try {
            long parsed = Long.parseLong(matcher.group(1));
            if (parsed > 0) {
                return parsed;
            }
            return null;
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private boolean sameMoodleSite(String first, String second) {
        if (second == null || second.isBlank()) {
            return false;
        }
        try {
            URI left = URI.create(first);
            URI right = URI.create(second);
            return (
                left.getScheme().equalsIgnoreCase(right.getScheme()) &&
                left.getHost().equalsIgnoreCase(right.getHost()) &&
                effectivePort(left) == effectivePort(right) &&
                moodleRoot(left.getPath()).equals(moodleRoot(right.getPath()))
            );
        } catch (RuntimeException exception) {
            return false;
        }
    }

    private int effectivePort(URI uri) {
        if (uri.getPort() >= 0) {
            return uri.getPort();
        }
        if ("https".equalsIgnoreCase(uri.getScheme())) {
            return 443;
        }
        return 80;
    }

    private String moodleRoot(String path) {
        if (path == null || path.isBlank() || "/".equals(path)) {
            return "";
        }
        String normalized = path.replaceAll("/+$", "");
        int coursePath = normalized.toLowerCase(Locale.ROOT).indexOf("/course/");
        if (coursePath >= 0) {
            normalized = normalized.substring(0, coursePath);
        }
        return normalized;
    }

    private ApiException invalidUrl() {
        return new ApiException(
            HttpStatus.BAD_REQUEST,
            "MOODLE_COURSE_URL_INVALID",
            "La URL del curso debe ser una URL HTTP o HTTPS válida, sin credenciales ni fragmentos."
        );
    }

    private String scopeKey(MoodleImportParser.ParsedImport parsed) {
        if (parsed.type() != MoodleImportDatasetType.ACTIVITY_GRADES) {
            return null;
        }
        return activityKey(parsed.activityName());
    }

    private String writeWarnings(List<MoodleImportWarningResponse> warnings) {
        try {
            return objectMapper.writeValueAsString(warnings);
        } catch (JacksonException exception) {
            throw new IllegalStateException("No se pudieron serializar las advertencias.", exception);
        }
    }

    private List<MoodleImportWarningResponse> readWarnings(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        try {
            MoodleImportWarningResponse[] parsed = objectMapper.readValue(
                value,
                MoodleImportWarningResponse[].class
            );
            return List.of(parsed);
        } catch (JacksonException exception) {
            return List.of();
        }
    }

    private MoodleImportBatchResponse response(
        MoodleImportBatch batch,
        List<MoodleImportWarningResponse> warnings
    ) {
        return new MoodleImportBatchResponse(
            batch.getId(),
            batch.getDatasetType(),
            batch.getFileName(),
            batch.getActivityName(),
            batch.getImportedAt(),
            batch.getImportedBy(),
            batch.getRowCount(),
            warnings
        );
    }

    private String safeFileName(String value) {
        String name = clean(value);
        if (name == null) {
            return "moodle-export";
        }
        name = name.replace('\\', '_').replace('/', '_').replaceAll("[\\r\\n]", "_");
        if (name.length() > 500) {
            return name.substring(0, 500);
        }
        return name;
    }

    private static String activityKey(String value) {
        if (value == null) {
            return "";
        }
        return Normalizer.normalize(value, Normalizer.Form.NFD)
            .replaceAll("\\p{M}", "")
            .toLowerCase(Locale.ROOT)
            .replaceAll("[^a-z0-9]+", " ")
            .trim();
    }

    private String clean(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
