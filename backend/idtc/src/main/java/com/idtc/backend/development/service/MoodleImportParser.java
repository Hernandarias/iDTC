package com.idtc.backend.development.service;

import com.idtc.backend.development.config.MoodleBackupProperties;
import com.idtc.backend.development.dto.MoodleImportWarningResponse;
import com.idtc.backend.development.model.MoodleImportDatasetType;
import com.idtc.backend.shared.api.ApiErrorIssue;
import com.idtc.backend.shared.api.ApiException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoField;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamReader;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.apache.poi.openxml4j.util.ZipSecureFile;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

@Component
public class MoodleImportParser {

    private static final int MAX_TABULAR_FILE_BYTES = 10 * 1024 * 1024;
    private static final int MAX_UNCOMPRESSED_XML_BYTES = 20 * 1024 * 1024;
    private static final int MAX_ROWS = 20_000;
    private static final int MAX_COLUMNS = 500;
    private static final int MAX_CELLS = 200_000;
    private static final int MAX_WARNINGS = 200;
    private static final Pattern DYNAMIC_GRADE = Pattern.compile(
        "^(assignment|tarea|quiz|cuestionario)\\s*:\\s*(.+?)(?:\\s*\\(([^)]*)\\))?$",
        Pattern.CASE_INSENSITIVE
    );
    private static final Pattern QUESTION_GRADE = Pattern.compile(
        "^(?:q\\.|pregunta)\\s*(.+?)\\s*/\\s*([0-9]+(?:[.,][0-9]+)?)$",
        Pattern.CASE_INSENSITIVE
    );
    private static final Set<String> FIRST_NAME = Set.of("firstname", "nombre", "nombres");
    private static final Set<String> LAST_NAME = Set.of("lastname", "apellido", "apellidos");
    private static final Set<String> EMAIL = Set.of(
        "emailaddress",
        "email",
        "direcciondecorreo",
        "correoelectronico",
        "correo"
    );
    private static final Set<String> EXTERNAL_ID = Set.of(
        "idnumber",
        "numerodeid",
        "identificador",
        "idexterno"
    );
    private static final Set<String> STATUS = Set.of("status", "estado");
    private static final Set<String> STARTED = Set.of("started", "comenzado", "iniciado", "inicio");
    private static final Set<String> COMPLETED = Set.of("completed", "finalizado", "completado", "terminado");
    private static final Set<String> LOG_TIME = Set.of("time", "hora", "fecha");
    private static final Set<String> LOG_USER = Set.of(
        "userfullname",
        "nombrecompletodelusuario",
        "nombrecompletousuario"
    );
    private static final Set<String> LOG_AFFECTED_USER = Set.of("affecteduser", "usuarioafectado");
    private static final Set<String> LOG_CONTEXT = Set.of("eventcontext", "contextodelevento", "contexto");
    private static final Set<String> LOG_COMPONENT = Set.of("component", "componente");
    private static final Set<String> LOG_EVENT = Set.of("eventname", "nombreevento", "nombredelevento");
    private final ZoneId importZone;
    private final MoodleBackupParser backupParser;
    private final MoodleBackupProperties backup;

    @Autowired
    public MoodleImportParser(
        @Value("${app.moodle.import-zone:America/Montevideo}") String importZone,
        MoodleBackupProperties backup
    ) {
        this.importZone = ZoneId.of(importZone);
        this.backupParser = new MoodleBackupParser();
        this.backup = backup;
    }

    MoodleImportParser(String importZone) {
        this(importZone, new MoodleBackupProperties(MoodleBackupProperties.DEFAULT_MAX_BYTES, 0));
    }

    long maxBackupBytes() {
        return backup.maxBytes();
    }

    ParsedImport parseUpload(
        MultipartFile file,
        String fileName,
        MoodleImportDatasetType requestedType,
        String activityName
    ) {
        if (file == null || file.isEmpty()) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "MOODLE_IMPORT_INVALID",
                "Seleccioná un archivo para importar."
            );
        }
        boolean isBackup = requestedType == MoodleImportDatasetType.BACKUP;
        long maximum = MAX_TABULAR_FILE_BYTES;
        if (isBackup) {
            maximum = backup.maxBytes();
        }
        if (file.getSize() > maximum) {
            throw uploadTooLarge(isBackup);
        }
        try {
            if (isBackup && backup.useLegacyReader() == 0) {
                try (var content = file.getInputStream()) {
                    return backupParser.parse(content);
                }
            }
            byte[] content = file.getBytes();
            if (content.length > maximum) {
                throw uploadTooLarge(isBackup);
            }
            return parse(content, fileName, requestedType, activityName);
        } catch (IOException exception) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "MOODLE_IMPORT_READ_FAILED",
                "No se pudo leer el archivo."
            );
        }
    }

    private ApiException uploadTooLarge(boolean isBackup) {
        String code = "MOODLE_IMPORT_FILE_TOO_LARGE";
        String limit = "10 MB";
        if (isBackup) {
            code = "MOODLE_BACKUP_FILE_TOO_LARGE";
            limit = backup.maxBytes() + " bytes";
        }
        return new ApiException(
            HttpStatus.CONTENT_TOO_LARGE,
            code,
            "El archivo supera el máximo de " + limit + "."
        );
    }

    public ParsedImport parse(
        byte[] content,
        String fileName,
        MoodleImportDatasetType requestedType,
        String requestedActivityName
    ) {
        if (content == null || content.length == 0) {
            throw invalid("El archivo está vacío.", List.of(issue("FILE_EMPTY", "El archivo está vacío.")));
        }
        if (requestedType == MoodleImportDatasetType.BACKUP) {
            if (content.length > backup.maxBytes()) {
                throw uploadTooLarge(true);
            }
            return backupParser.parse(content);
        }
        if (content.length > MAX_TABULAR_FILE_BYTES) {
            throw invalid(
                "El archivo supera el máximo de 10 MB.",
                List.of(issue("FILE_TOO_LARGE", "El archivo supera el máximo de 10 MB."))
            );
        }
        TabularData table = table(content);
        if (isLogType(requestedType)) {
            return logs(table, content);
        }
        MoodleImportDatasetType detected = detect(table.headers());
        if (detected == null) {
            throw invalid(
                "No se reconocieron las columnas de un archivo exportado por Moodle.",
                List.of(
                    issue(
                        "COLUMNS_NOT_RECOGNIZED",
                        "No se reconocieron las columnas requeridas para calificaciones, actividad individual o logs."
                    )
                )
            );
        }
        if (requestedType != null && requestedType != detected) {
            throw invalid(
                "El archivo parece ser de tipo " + detected + ", no " + requestedType + ".",
                List.of(
                    issue(
                        "DATASET_TYPE_MISMATCH",
                        "El archivo parece ser de tipo " + detected + ", no " + requestedType + "."
                    )
                )
            );
        }
        MoodleImportDatasetType type = requestedType;
        if (type == null) {
            type = detected;
        }
        return switch (type) {
            case GRADEBOOK -> gradebook(table, content);
            case ACTIVITY_GRADES -> activityGrades(table, content, fileName, requestedActivityName);
            case LOGS -> logs(table, content);
            case BACKUP -> throw invalid(
                "El archivo no es un backup MBZ válido.",
                List.of(issue("BACKUP_FORMAT_INVALID", "El archivo no es un backup MBZ válido."))
            );
        };
    }

    private ParsedImport gradebook(TabularData table, byte[] content) {
        Columns columns = columns(table.headers());
        require(columns, "nombre", FIRST_NAME);
        require(columns, "apellido", LAST_NAME);
        int emailColumn = columns.find(EMAIL);
        int idColumn = columns.find(EXTERNAL_ID);
        if (emailColumn < 0 && idColumn < 0) {
            throw missing("correo o número de ID");
        }
        List<ActivityColumn> activities = activityColumns(table.headers());
        if (activities.isEmpty()) {
            throw missing("al menos una columna Assignment/Tarea o Quiz/Cuestionario");
        }
        List<ParsedRecord> records = new ArrayList<>();
        List<MoodleImportWarningResponse> warnings = new ArrayList<>();
        for (int rowIndex = 0; rowIndex < table.rows().size(); rowIndex++) {
            List<String> row = table.rows().get(rowIndex);
            String firstName = value(row, columns.find(FIRST_NAME));
            String lastName = value(row, columns.find(LAST_NAME));
            String email = cleanEmail(value(row, emailColumn));
            String externalId = value(row, idColumn);
            if (blank(firstName) || blank(lastName) || (blank(email) && blank(externalId))) {
                warn(
                    warnings,
                    "ROW_SKIPPED",
                    rowIndex + 2,
                    "Falta identidad del estudiante; la fila no fue importada."
                );
                continue;
            }
            for (ActivityColumn activity : activities) {
                String raw = value(row, activity.index());
                Double grade = decimal(raw);
                if (!blank(raw) && !"-".equals(raw) && grade == null) {
                    warn(
                        warnings,
                        "GRADE_INVALID",
                        rowIndex + 2,
                        "La calificación de " + activity.name() + " no es numérica."
                    );
                }
                records.add(
                    new ParsedRecord(
                        rowIndex + 2,
                        externalId,
                        firstName,
                        lastName,
                        email,
                        displayName(firstName, lastName),
                        null,
                        activity.name(),
                        activity.type(),
                        null,
                        grade,
                        activity.maximum(),
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        List.of()
                    )
                );
            }
        }
        requireRecords(records);
        return parsed(MoodleImportDatasetType.GRADEBOOK, null, content, records, warnings);
    }

    private ParsedImport activityGrades(
        TabularData table,
        byte[] content,
        String fileName,
        String requestedActivityName
    ) {
        Columns columns = columns(table.headers());
        require(columns, "nombre", FIRST_NAME);
        require(columns, "apellido", LAST_NAME);
        require(columns, "correo", EMAIL);
        require(columns, "estado", STATUS);
        int gradeColumn = gradeColumn(table.headers());
        if (gradeColumn < 0) {
            throw missing("calificación (por ejemplo Grade/100.00)");
        }
        String activityName = clean(requestedActivityName);
        if (activityName == null) {
            activityName = inferActivityName(fileName);
        }
        if (activityName == null) {
            throw invalid(
                "Indicá el nombre de la actividad para este archivo.",
                List.of(
                    issue("ACTIVITY_NAME_REQUIRED", "Indicá el nombre de la actividad para este archivo.")
                )
            );
        }
        String activityType = activityType(activityName);
        Double maximum = maximumFromGradeHeader(table.headers().get(gradeColumn));
        List<QuestionColumn> questions = questionColumns(table.headers());
        List<ParsedRecord> records = new ArrayList<>();
        List<MoodleImportWarningResponse> warnings = new ArrayList<>();
        for (int index = 0; index < table.rows().size(); index++) {
            List<String> row = table.rows().get(index);
            String firstName = value(row, columns.find(FIRST_NAME));
            String lastName = value(row, columns.find(LAST_NAME));
            String email = cleanEmail(value(row, columns.find(EMAIL)));
            if (blank(firstName) || blank(lastName) || blank(email)) {
                warn(
                    warnings,
                    "ROW_SKIPPED",
                    index + 2,
                    "Falta identidad del estudiante; la fila no fue importada."
                );
                continue;
            }
            String status = value(row, columns.find(STATUS));
            String gradeRaw = value(row, gradeColumn);
            Double grade = decimal(gradeRaw);
            if (!blank(gradeRaw) && !"-".equals(gradeRaw) && grade == null) {
                warn(warnings, "GRADE_INVALID", index + 2, "La calificación no es numérica.");
            }
            Instant completed = date(value(row, columns.find(COMPLETED)));
            Instant started = date(value(row, columns.find(STARTED)));
            List<ParsedQuestionResult> questionResults = new ArrayList<>();
            for (QuestionColumn question : questions) {
                String raw = value(row, question.index());
                Double score = decimal(raw);
                if (!blank(raw) && !"-".equals(raw) && score == null) {
                    warn(
                        warnings,
                        "QUESTION_GRADE_INVALID",
                        index + 2,
                        "El puntaje de " + question.label() + " no es numérico."
                    );
                }
                if (score != null) {
                    questionResults.add(
                        new ParsedQuestionResult(question.label(), score, question.maximum())
                    );
                }
            }
            Instant activityAt = completed;
            if (activityAt == null) {
                activityAt = started;
            }
            records.add(
                new ParsedRecord(
                    index + 2,
                    null,
                    firstName,
                    lastName,
                    email,
                    displayName(firstName, lastName),
                    null,
                    activityName,
                    activityType,
                    status,
                    grade,
                    maximum,
                    null,
                    null,
                    null,
                    null,
                    null,
                    activityAt,
                    null,
                    null,
                    null,
                    null,
                    List.copyOf(questionResults)
                )
            );
        }
        requireRecords(records);
        return parsed(MoodleImportDatasetType.ACTIVITY_GRADES, activityName, content, records, warnings);
    }

    private ParsedImport logs(TabularData table, byte[] content) {
        Columns columns = columns(table.headers());
        require(columns, "fecha y hora", LOG_TIME);
        require(columns, "nombre completo del usuario", LOG_USER);
        require(columns, "contexto del evento", LOG_CONTEXT);
        require(columns, "componente", LOG_COMPONENT);
        require(columns, "nombre del evento", LOG_EVENT);
        List<ParsedRecord> records = new ArrayList<>();
        List<MoodleImportWarningResponse> warnings = new ArrayList<>();
        for (int index = 0; index < table.rows().size(); index++) {
            List<String> row = table.rows().get(index);
            String user = value(row, columns.find(LOG_USER));
            String eventName = value(row, columns.find(LOG_EVENT));
            Instant occurredAt = date(value(row, columns.find(LOG_TIME)));
            if (blank(user) || "-".equals(user) || blank(eventName) || occurredAt == null) {
                warn(
                    warnings,
                    "ROW_SKIPPED",
                    index + 2,
                    "Falta usuario, evento o una fecha válida; la fila no fue importada."
                );
                continue;
            }
            String context = value(row, columns.find(LOG_CONTEXT));
            records.add(
                new ParsedRecord(
                    index + 2,
                    null,
                    null,
                    null,
                    null,
                    user,
                    null,
                    activityFromContext(context),
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    occurredAt,
                    eventName,
                    value(row, columns.find(LOG_COMPONENT)),
                    context,
                    value(row, columns.find(LOG_AFFECTED_USER)),
                    List.of()
                )
            );
        }
        requireRecords(records);
        return parsed(MoodleImportDatasetType.LOGS, null, content, records, warnings);
    }

    private String activityFromContext(String context) {
        String cleaned = clean(context);
        if (cleaned == null) {
            return null;
        }
        int separator = cleaned.indexOf(':');
        if (separator < 0 || separator == cleaned.length() - 1) {
            return cleaned;
        }
        return clean(cleaned.substring(separator + 1));
    }

    private boolean isLogType(MoodleImportDatasetType type) {
        return type == MoodleImportDatasetType.LOGS;
    }

    private boolean logColumns(List<String> headers) {
        Columns columns = columns(headers);
        return (
            columns.find(LOG_TIME) >= 0 &&
            columns.find(LOG_USER) >= 0 &&
            columns.find(LOG_CONTEXT) >= 0 &&
            columns.find(LOG_COMPONENT) >= 0 &&
            columns.find(LOG_EVENT) >= 0
        );
    }

    private String activityType(String activityName) {
        String normalized = normalizedWords(activityName);
        if (normalized.contains("cuestionario") || normalized.contains("quiz")) {
            return "QUIZ";
        }
        if (normalized.contains("tarea") || normalized.contains("assignment")) {
            return "ASSIGNMENT";
        }
        return "EVALUATION";
    }

    private TabularData table(byte[] content) {
        if (isZip(content)) {
            ZipKind kind = zipKind(content);
            if (kind == ZipKind.ODS) {
                return ods(content);
            }
            if (kind == ZipKind.XLSX) {
                return xlsx(content);
            }
            throw invalid(
                "El ZIP no es un XLSX ni un ODS válido.",
                List.of(issue("FILE_FORMAT_INVALID", "El ZIP no es un XLSX ni un ODS válido."))
            );
        }
        return csv(content);
    }

    private TabularData csv(byte[] content) {
        String value;
        try {
            value = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(content))
                .toString();
        } catch (CharacterCodingException exception) {
            throw invalid(
                "El CSV debe estar codificado en UTF-8.",
                List.of(issue("CSV_ENCODING_INVALID", "El CSV debe estar codificado en UTF-8."))
            );
        }
        if (value.startsWith("\uFEFF")) {
            value = value.substring(1);
        }
        char delimiter = delimiter(value);
        CSVFormat format = CSVFormat.DEFAULT.builder()
            .setDelimiter(delimiter)
            .setIgnoreEmptyLines(true)
            .get();
        try (Reader reader = new StringReader(value); CSVParser parser = format.parse(reader)) {
            List<CSVRecord> parsed = parser.getRecords();
            if (parsed.isEmpty()) {
                throw invalid(
                    "El CSV no contiene encabezados.",
                    List.of(issue("FILE_EMPTY", "El CSV no contiene encabezados."))
                );
            }
            List<String> headers = values(parsed.getFirst());
            List<List<String>> rows = new ArrayList<>();
            for (int index = 1; index < parsed.size(); index++) {
                rows.add(values(parsed.get(index)));
                enforceSize(rows.size(), headers.size());
            }
            return new TabularData(headers, rows);
        } catch (IOException | IllegalArgumentException exception) {
            throw invalid(
                "No se pudo leer el CSV.",
                List.of(issue("CSV_INVALID", "No se pudo leer el CSV."))
            );
        }
    }

    private TabularData xlsx(byte[] content) {
        ZipSecureFile.setMinInflateRatio(0.01);
        ZipSecureFile.setMaxEntrySize(MAX_UNCOMPRESSED_XML_BYTES);
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(content))) {
            if (workbook.getNumberOfSheets() == 0) {
                throw new IOException("sin hojas");
            }
            Sheet sheet = workbook.getSheetAt(0);
            DataFormatter formatter = new DataFormatter(Locale.ROOT);
            List<List<String>> matrix = new ArrayList<>();
            int maxColumns = 0;
            for (Row row : sheet) {
                if (matrix.size() >= MAX_ROWS + 1) {
                    throw sizeExceeded();
                }
                int width = Math.max(0, row.getLastCellNum());
                if (width > MAX_COLUMNS) {
                    throw sizeExceeded();
                }
                maxColumns = Math.max(maxColumns, width);
                List<String> values = new ArrayList<>();
                for (int column = 0; column < width; column++) {
                    values.add(formatter.formatCellValue(row.getCell(column)).trim());
                }
                matrix.add(values);
                enforceSize(matrix.size(), Math.max(1, maxColumns));
            }
            return matrix(matrix);
        } catch (ApiException exception) {
            throw exception;
        } catch (Exception exception) {
            throw invalid(
                "No se pudo leer el archivo Excel.",
                List.of(issue("XLSX_INVALID", "No se pudo leer el archivo Excel."))
            );
        }
    }

    private TabularData ods(byte[] content) {
        byte[] xml = odsContent(content);
        List<List<String>> matrix = new ArrayList<>();
        XMLInputFactory factory = XMLInputFactory.newFactory();
        try {
            factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
            factory.setProperty("javax.xml.stream.isSupportingExternalEntities", false);
            XMLStreamReader reader = factory.createXMLStreamReader(new ByteArrayInputStream(xml));
            boolean inFirstTable = false;
            boolean tableCompleted = false;
            List<String> row = null;
            StringBuilder cell = null;
            String cellFallback = null;
            int repeatedCells = 1;
            int repeatedRows = 1;
            while (reader.hasNext() && !tableCompleted) {
                int event = reader.next();
                if (event == XMLStreamConstants.START_ELEMENT) {
                    String local = reader.getLocalName();
                    if ("table".equals(local) && !inFirstTable) {
                        inFirstTable = true;
                    } else if (inFirstTable && "table-row".equals(local)) {
                        row = new ArrayList<>();
                        repeatedRows = positiveAttribute(reader, "number-rows-repeated", 1);
                    } else if (
                        inFirstTable &&
                        row != null &&
                        ("table-cell".equals(local) || "covered-table-cell".equals(local))
                    ) {
                        cell = new StringBuilder();
                        repeatedCells = positiveAttribute(reader, "number-columns-repeated", 1);
                        cellFallback = attribute(reader, "value");
                    } else if (cell != null && "p".equals(local) && cell.length() > 0) {
                        cell.append(' ');
                    }
                } else if (event == XMLStreamConstants.CHARACTERS && cell != null) {
                    cell.append(reader.getText());
                } else if (event == XMLStreamConstants.END_ELEMENT) {
                    String local = reader.getLocalName();
                    if (
                        inFirstTable &&
                        row != null &&
                        cell != null &&
                        ("table-cell".equals(local) || "covered-table-cell".equals(local))
                    ) {
                        if (repeatedCells > MAX_COLUMNS || row.size() + repeatedCells > MAX_COLUMNS) {
                            throw sizeExceeded();
                        }
                        String value = cleanCell(cell.toString());
                        if (value.isEmpty()) {
                            value = cleanCell(cellFallback);
                        }
                        for (int count = 0; count < repeatedCells; count++) {
                            row.add(value);
                        }
                        cell = null;
                        cellFallback = null;
                    } else if (inFirstTable && "table-row".equals(local) && row != null) {
                        if (repeatedRows > MAX_ROWS || matrix.size() + repeatedRows > MAX_ROWS + 1) {
                            throw sizeExceeded();
                        }
                        for (int count = 0; count < repeatedRows; count++) {
                            matrix.add(List.copyOf(row));
                            enforceSize(matrix.size(), Math.max(1, row.size()));
                        }
                        row = null;
                    } else if (inFirstTable && "table".equals(local)) {
                        tableCompleted = true;
                    }
                }
            }
            reader.close();
            return matrix(matrix);
        } catch (ApiException exception) {
            throw exception;
        } catch (Exception exception) {
            throw invalid(
                "No se pudo leer el archivo ODS.",
                List.of(issue("ODS_INVALID", "No se pudo leer el archivo ODS."))
            );
        }
    }

    private byte[] odsContent(byte[] content) {
        int entries = 0;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(content))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                entries++;
                if (entries > 1000) {
                    throw new IOException("demasiadas entradas");
                }
                if ("content.xml".equals(entry.getName())) {
                    byte[] xml = zip.readNBytes(MAX_UNCOMPRESSED_XML_BYTES + 1);
                    if (xml.length > MAX_UNCOMPRESSED_XML_BYTES) {
                        throw new IOException("contenido demasiado grande");
                    }
                    return xml;
                }
            }
        } catch (IOException exception) {
            throw invalid(
                "El archivo ODS no es válido.",
                List.of(issue("ODS_INVALID", "El archivo ODS no es válido."))
            );
        }
        throw invalid(
            "El archivo ODS no contiene content.xml.",
            List.of(issue("ODS_INVALID", "El archivo ODS no contiene content.xml."))
        );
    }

    private ZipKind zipKind(byte[] content) {
        boolean ods = false;
        boolean xlsx = false;
        int entries = 0;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(content))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                entries++;
                if (entries > 1000) {
                    return ZipKind.UNKNOWN;
                }
                if ("mimetype".equals(entry.getName())) {
                    byte[] mime = zip.readNBytes(200);
                    ods = new String(mime, StandardCharsets.US_ASCII).contains(
                        "application/vnd.oasis.opendocument.spreadsheet"
                    );
                }
                if ("[Content_Types].xml".equals(entry.getName()) || entry.getName().startsWith("xl/")) {
                    xlsx = true;
                }
            }
        } catch (IOException exception) {
            return ZipKind.UNKNOWN;
        }
        if (ods) {
            return ZipKind.ODS;
        }
        if (xlsx) {
            return ZipKind.XLSX;
        }
        return ZipKind.UNKNOWN;
    }

    private MoodleImportDatasetType detect(List<String> headers) {
        Columns columns = columns(headers);
        if (columns.find(STATUS) >= 0 && columns.find(EMAIL) >= 0 && gradeColumn(headers) >= 0) {
            return MoodleImportDatasetType.ACTIVITY_GRADES;
        }
        if (!activityColumns(headers).isEmpty()) {
            return MoodleImportDatasetType.GRADEBOOK;
        }
        if (logColumns(headers)) {
            return MoodleImportDatasetType.LOGS;
        }
        return null;
    }

    private List<ActivityColumn> activityColumns(List<String> headers) {
        List<ActivityColumn> result = new ArrayList<>();
        for (int index = 0; index < headers.size(); index++) {
            String header = normalizedWords(headers.get(index));
            Matcher matcher = DYNAMIC_GRADE.matcher(header);
            if (!matcher.matches()) {
                continue;
            }
            String type = matcher.group(1).toLowerCase(Locale.ROOT);
            if (type.equals("tarea")) {
                type = "ASSIGNMENT";
            } else if (type.equals("cuestionario")) {
                type = "QUIZ";
            } else {
                type = type.toUpperCase(Locale.ROOT);
            }
            String original = cleanCell(headers.get(index));
            int colon = original.indexOf(':');
            String name = matcher.group(2);
            if (colon >= 0) {
                name = original.substring(colon + 1);
            }
            name = name.replaceFirst("\\s*\\([^)]*\\)\\s*$", "").trim();
            if (!blank(name)) {
                result.add(new ActivityColumn(index, name, type, maximumFromMode(matcher.group(3))));
            }
        }
        return result;
    }

    private List<QuestionColumn> questionColumns(List<String> headers) {
        List<QuestionColumn> result = new ArrayList<>();
        for (int index = 0; index < headers.size(); index++) {
            String header = cleanCell(headers.get(index));
            Matcher matcher = QUESTION_GRADE.matcher(header);
            if (!matcher.matches()) {
                continue;
            }
            Double maximum = decimal(matcher.group(2));
            if (maximum == null || maximum <= 0) {
                continue;
            }
            String suffix = cleanCell(matcher.group(1));
            String label;
            if (suffix.toLowerCase(Locale.ROOT).startsWith("pregunta")) {
                label = suffix;
            } else {
                label = "Pregunta " + suffix;
            }
            result.add(new QuestionColumn(index, label, maximum));
        }
        return result;
    }

    private int gradeColumn(List<String> headers) {
        for (int index = 0; index < headers.size(); index++) {
            String normalized = normalizedWords(headers.get(index));
            if (normalized.startsWith("grade/") || normalized.startsWith("calificacion/")) {
                return index;
            }
        }
        return -1;
    }

    private Double maximumFromGradeHeader(String header) {
        int slash = header.indexOf('/');
        if (slash < 0) {
            return null;
        }
        return decimal(header.substring(slash + 1));
    }

    private Double maximumFromMode(String mode) {
        if (mode == null) {
            return null;
        }
        String normalized = canonical(mode);
        if (normalized.contains("percentage") || normalized.contains("porcentaje")) {
            return 100.0;
        }
        return null;
    }

    private Columns columns(List<String> headers) {
        Map<String, Integer> indexes = new LinkedHashMap<>();
        for (int index = 0; index < headers.size(); index++) {
            indexes.putIfAbsent(canonical(headers.get(index)), index);
        }
        return new Columns(indexes);
    }

    private void require(Columns columns, String label, Set<String> aliases) {
        if (columns.find(aliases) < 0) {
            throw missing(label);
        }
    }

    private ApiException missing(String column) {
        String message = "Falta la columna requerida: " + column + ".";
        return invalid(message, List.of(issue("COLUMN_REQUIRED", message)));
    }

    private ApiErrorIssue issue(String code, String message) {
        return new ApiErrorIssue(code, "ERROR", message, null, List.of(), null);
    }

    private ApiException invalid(String message, List<ApiErrorIssue> issues) {
        return new ApiException(HttpStatus.BAD_REQUEST, "MOODLE_IMPORT_INVALID", message, issues);
    }

    private ApiException sizeExceeded() {
        return invalid(
            "El archivo supera los límites de filas o celdas permitidos.",
            List.of(issue("FILE_CONTENT_TOO_LARGE", "Máximo: 20.000 filas, 500 columnas y 200.000 celdas."))
        );
    }

    private void enforceSize(int rows, int columns) {
        if (rows > MAX_ROWS + 1 || columns > MAX_COLUMNS || (long) rows * columns > MAX_CELLS) {
            throw sizeExceeded();
        }
    }

    private TabularData matrix(List<List<String>> matrix) {
        while (!matrix.isEmpty() && matrix.getFirst().stream().allMatch(this::blank)) {
            matrix.removeFirst();
        }
        if (matrix.isEmpty()) {
            throw invalid(
                "El archivo no contiene encabezados.",
                List.of(issue("FILE_EMPTY", "El archivo no contiene encabezados."))
            );
        }
        List<String> headers = new ArrayList<>(matrix.getFirst());
        List<List<String>> rows = new ArrayList<>();
        for (int index = 1; index < matrix.size(); index++) {
            List<String> row = matrix.get(index);
            if (row.stream().anyMatch(value -> !blank(value))) {
                rows.add(row);
            }
        }
        return new TabularData(headers, rows);
    }

    private List<String> values(CSVRecord record) {
        List<String> result = new ArrayList<>();
        for (String value : record) {
            result.add(cleanCell(value));
        }
        return result;
    }

    private char delimiter(String csv) {
        int lineEnd = csv.indexOf('\n');
        String firstLine = csv;
        if (lineEnd >= 0) {
            firstLine = csv.substring(0, lineEnd);
        }
        Map<Character, Integer> counts = new HashMap<>();
        counts.put(',', 0);
        counts.put(';', 0);
        counts.put('\t', 0);
        boolean quoted = false;
        for (int index = 0; index < firstLine.length(); index++) {
            char value = firstLine.charAt(index);
            if (value == '"') {
                quoted = !quoted;
            } else if (!quoted && counts.containsKey(value)) {
                counts.put(value, counts.get(value) + 1);
            }
        }
        char best = ',';
        for (char candidate : List.of(',', ';', '\t')) {
            if (counts.get(candidate) > counts.get(best)) {
                best = candidate;
            }
        }
        return best;
    }

    private Instant date(String value) {
        if (blank(value) || "-".equals(value)) {
            return null;
        }
        String normalized = value.replaceAll("\\s+", " ").trim();
        for (DateTimeFormatter formatter : dateFormats()) {
            try {
                return LocalDateTime.parse(normalized, formatter).atZone(importZone).toInstant();
            } catch (DateTimeParseException ignored) {}
        }
        try {
            return Instant.parse(normalized);
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }

    private List<DateTimeFormatter> dateFormats() {
        return List.of(
            formatter("d MMMM uuuu h:mm a", Locale.ENGLISH),
            formatter("d MMMM uuuu HH:mm", Locale.forLanguageTag("es-UY")),
            formatter("d/M/uu, HH:mm:ss", Locale.ROOT),
            formatter("d/M/uu HH:mm:ss", Locale.ROOT),
            formatter("d/M/uuuu, HH:mm:ss", Locale.ROOT),
            formatter("d/M/uuuu HH:mm:ss", Locale.ROOT)
        );
    }

    private DateTimeFormatter formatter(String pattern, Locale locale) {
        return new DateTimeFormatterBuilder()
            .parseCaseInsensitive()
            .appendPattern(pattern)
            .parseDefaulting(ChronoField.SECOND_OF_MINUTE, 0)
            .toFormatter(locale);
    }

    private ParsedImport parsed(
        MoodleImportDatasetType type,
        String activityName,
        byte[] content,
        List<ParsedRecord> records,
        List<MoodleImportWarningResponse> warnings
    ) {
        return new ParsedImport(
            type,
            activityName,
            sha256(content),
            List.copyOf(records),
            List.copyOf(warnings),
            null
        );
    }

    private void requireRecords(List<ParsedRecord> records) {
        if (records.isEmpty()) {
            throw invalid(
                "El archivo no contiene filas válidas.",
                List.of(issue("NO_VALID_ROWS", "El archivo no contiene filas válidas."))
            );
        }
    }

    private void warn(List<MoodleImportWarningResponse> warnings, String code, Integer row, String message) {
        if (warnings.size() < MAX_WARNINGS) {
            warnings.add(new MoodleImportWarningResponse(code, row, message));
        }
    }

    private String inferActivityName(String fileName) {
        String cleaned = clean(fileName);
        if (cleaned == null) {
            return null;
        }
        cleaned = cleaned.replaceFirst("(?i)\\.(csv|txt)$", "");
        cleaned = cleaned.replaceFirst("(?i)[ _-]*(grades?|calificaciones?|resultados?)$", "");
        Matcher activity = Pattern.compile("(?i)(assignment|tarea|quiz|cuestionario)[ _:-].*$").matcher(
            cleaned
        );
        if (activity.find()) {
            cleaned = activity.group();
        }
        return clean(cleaned);
    }

    private String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private String cleanEmail(String value) {
        String cleaned = clean(value);
        if (cleaned == null) {
            return null;
        }
        return cleaned.toLowerCase(Locale.ROOT);
    }

    private String displayName(String firstName, String lastName) {
        return (cleanCell(firstName) + " " + cleanCell(lastName)).trim();
    }

    private String value(List<String> row, int index) {
        if (index < 0 || index >= row.size()) {
            return null;
        }
        return clean(row.get(index));
    }

    private Double decimal(String value) {
        if (blank(value) || "-".equals(value)) {
            return null;
        }
        String normalized = value.trim().replace(" ", "");
        if (normalized.contains(",") && !normalized.contains(".")) {
            normalized = normalized.replace(',', '.');
        } else {
            normalized = normalized.replace(",", "");
        }
        try {
            double result = Double.parseDouble(normalized);
            if (Double.isFinite(result)) {
                return result;
            }
            return null;
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private int positiveAttribute(XMLStreamReader reader, String localName, int fallback) {
        String value = attribute(reader, localName);
        if (value == null) {
            return fallback;
        }
        try {
            int parsed = Integer.parseInt(value);
            if (parsed > 0) {
                return parsed;
            }
            return fallback;
        } catch (NumberFormatException exception) {
            return fallback;
        }
    }

    private String attribute(XMLStreamReader reader, String localName) {
        for (int index = 0; index < reader.getAttributeCount(); index++) {
            if (localName.equals(reader.getAttributeLocalName(index))) {
                return reader.getAttributeValue(index);
            }
        }
        return null;
    }

    private boolean isZip(byte[] content) {
        return content.length >= 4 && content[0] == 'P' && content[1] == 'K';
    }

    private String canonical(String value) {
        String normalized = Normalizer.normalize(cleanCell(value), Normalizer.Form.NFD)
            .replaceAll("\\p{M}", "")
            .toLowerCase(Locale.ROOT);
        return normalized.replaceAll("[^a-z0-9]", "");
    }

    private String normalizedWords(String value) {
        return Normalizer.normalize(cleanCell(value), Normalizer.Form.NFD)
            .replaceAll("\\p{M}", "")
            .toLowerCase(Locale.ROOT)
            .replaceAll("\\s+", " ")
            .trim();
    }

    private String clean(String value) {
        if (value == null) {
            return null;
        }
        String cleaned = cleanCell(value);
        if (cleaned.isEmpty()) {
            return null;
        }
        return cleaned;
    }

    private String cleanCell(String value) {
        if (value == null) {
            return "";
        }
        return value.replace('\u00a0', ' ').replaceAll("[\\r\\n\\t]+", " ").replaceAll(" +", " ").trim();
    }

    private boolean blank(String value) {
        return value == null || value.isBlank();
    }

    public record ParsedImport(
        MoodleImportDatasetType type,
        String activityName,
        String sha256,
        List<ParsedRecord> records,
        List<MoodleImportWarningResponse> warnings,
        Instant snapshotAt
    ) {}

    public record ParsedRecord(
        int rowNumber,
        String externalUserId,
        String firstName,
        String lastName,
        String email,
        String userDisplayName,
        String groupName,
        String activityName,
        String activityType,
        String status,
        Double grade,
        Double maxGrade,
        Instant activityStartAt,
        String activityExternalId,
        Instant activityDueAt,
        Boolean activityVisible,
        Boolean activityRestricted,
        Instant occurredAt,
        String eventName,
        String component,
        String eventContext,
        String relatedUserDisplayName,
        List<ParsedQuestionResult> questionResults
    ) {
        public ParsedRecord {
            if (questionResults == null) {
                questionResults = List.of();
            } else {
                questionResults = List.copyOf(questionResults);
            }
        }
    }

    public record ParsedQuestionResult(String label, Double score, Double maximum, String text) {
        public ParsedQuestionResult(String label, Double score, Double maximum) {
            this(label, score, maximum, null);
        }
    }

    private record TabularData(List<String> headers, List<List<String>> rows) {}

    private record ActivityColumn(int index, String name, String type, Double maximum) {}

    private record QuestionColumn(int index, String label, Double maximum) {}

    private record Columns(Map<String, Integer> indexes) {
        private int find(Set<String> aliases) {
            for (String alias : aliases) {
                Integer index = indexes.get(alias);
                if (index != null) {
                    return index;
                }
            }
            return -1;
        }
    }

    private enum ZipKind {
        XLSX,
        ODS,
        UNKNOWN,
    }
}
