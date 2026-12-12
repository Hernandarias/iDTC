package com.idtc.backend.development.service;

import com.idtc.backend.development.dto.MoodleImportWarningResponse;
import com.idtc.backend.development.model.MoodleImportDatasetType;
import com.idtc.backend.shared.api.ApiErrorIssue;
import com.idtc.backend.shared.api.ApiException;
import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.springframework.http.HttpStatus;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

final class MoodleBackupParser {

    private static final long MAX_EXPANDED_BYTES = 1024L * 1024 * 1024;
    private static final int MAX_RELEVANT_XML_BYTES = 25 * 1024 * 1024;
    private static final int MAX_RELEVANT_XML_TOTAL_BYTES = 150 * 1024 * 1024;
    private static final int MAX_ARCHIVE_ENTRIES = 20_000;
    private static final int MAX_BACKUP_RECORDS = 250_000;
    private static final int MAX_WARNINGS = 200;
    private static final Pattern GRADE_ITEM_REFERENCE = Pattern.compile(
        "s:6:\"itemid\";(?:s:[0-9]+:\"([0-9]+)\"|i:([0-9]+));"
    );

    MoodleImportParser.ParsedImport parse(byte[] content) {
        if (content.length < 2 || !isGzip(content[0] & 0xff, content[1] & 0xff)) {
            throw invalid("El backup no es un archivo MBZ válido de Moodle.", "BACKUP_FORMAT_INVALID");
        }
        Map<String, byte[]> archive = readArchive(new ByteArrayInputStream(content), false);
        return parse(archive, HexFormat.of().formatHex(sha256().digest(content)));
    }

    MoodleImportParser.ParsedImport parse(InputStream content) {
        Map<String, byte[]> archive;
        MessageDigest digest = sha256();
        try (var buffered = new BufferedInputStream(content)) {
            buffered.mark(2);
            if (!isGzip(buffered.read(), buffered.read())) {
                throw invalid("El backup no es un archivo MBZ válido de Moodle.", "BACKUP_FORMAT_INVALID");
            }
            buffered.reset();
            archive = readArchive(new DigestInputStream(buffered, digest), true);
        } catch (IOException exception) {
            throw invalid("No se pudo leer el backup de Moodle.", "BACKUP_FORMAT_INVALID");
        }
        return parse(archive, HexFormat.of().formatHex(digest.digest()));
    }

    private MoodleImportParser.ParsedImport parse(Map<String, byte[]> archive, String contentSha256) {
        Document manifest = document(required(archive, "moodle_backup.xml"), "moodle_backup.xml");
        Map<String, UserInfo> users = users(document(required(archive, "users.xml"), "users.xml"));
        Map<String, String> groupNames = groupNames(archive);
        users.replaceAll((id, user) -> user.withGroupName(groupNames.get(id)));
        Set<String> studentIds = studentIds(archive);
        if (studentIds.isEmpty()) {
            throw invalid(
                "El backup no contiene estudiantes con el rol correspondiente.",
                "BACKUP_STUDENTS_UNAVAILABLE"
            );
        }

        List<UserInfo> students = studentIds
            .stream()
            .map(users::get)
            .filter(value -> value != null)
            .sorted(Comparator.comparing(UserInfo::displayName, String.CASE_INSENSITIVE_ORDER))
            .toList();
        if (students.isEmpty()) {
            throw invalid(
                "El backup no incluye los datos de los estudiantes matriculados.",
                "BACKUP_USERS_UNAVAILABLE"
            );
        }

        List<MoodleImportParser.ParsedRecord> records = new ArrayList<>();
        int rowNumber = 1;
        for (UserInfo student : students) {
            records.add(
                record(rowNumber++, student, null, null, null, null, null, null, null, null, null, List.of())
            );
        }

        List<MoodleImportWarningResponse> warnings = new ArrayList<>();
        List<BackupActivity> activities = activities(manifest, archive);
        int supportedActivities = 0;
        for (BackupActivity activity : activities) {
            if (!"assign".equals(activity.module()) && !"quiz".equals(activity.module())) {
                continue;
            }
            String xmlName = activity.directory() + "/" + activity.module() + ".xml";
            byte[] xml = archive.get(xmlName);
            if (xml == null) {
                warn(
                    warnings,
                    "BACKUP_ACTIVITY_SKIPPED",
                    "No se encontró " + xmlName + " dentro del backup."
                );
                continue;
            }
            if ("assign".equals(activity.module())) {
                rowNumber = assignmentRecords(
                    document(xml, xmlName),
                    activity,
                    students,
                    records,
                    rowNumber,
                    archive.get(activity.directory() + "/grade_history.xml"),
                    archive.get(activity.directory() + "/completion.xml")
                );
                supportedActivities++;
            } else if ("quiz".equals(activity.module())) {
                rowNumber = quizRecords(
                    document(xml, xmlName),
                    activity,
                    students,
                    records,
                    rowNumber,
                    archive.get(activity.directory() + "/grade_history.xml"),
                    archive.get(activity.directory() + "/completion.xml")
                );
                supportedActivities++;
            }
        }
        if (supportedActivities == 0) {
            warn(
                warnings,
                "BACKUP_ACTIVITIES_UNAVAILABLE",
                "El backup no contiene tareas ni cuestionarios que puedan incorporarse al seguimiento."
            );
        }
        int logCount = appendLogRecords(archive, manifest, activities, users, records, rowNumber);
        if (logCount == 0) {
            String message;
            if (settingEnabled(manifest, "logs")) {
                message =
                    "Moodle marcó la inclusión de logs, pero el backup no contiene eventos utilizables.";
            } else {
                message =
                    "El backup fue creado sin incluir los logs del curso; los indicadores de participación y enseñanza no estarán disponibles.";
            }
            warn(warnings, "BACKUP_LOGS_UNAVAILABLE", message);
        }
        if (settingEnabled(manifest, "calendarevents") && calendarEventCount(archive) == 0) {
            warn(
                warnings,
                "BACKUP_CALENDAR_EMPTY",
                "La opción de calendario fue seleccionada, pero Moodle no guardó eventos de calendario en este backup."
            );
        }
        if (settingEnabled(manifest, "userscompletion") && completionRecordCount(archive) == 0) {
            warn(
                warnings,
                "BACKUP_COMPLETION_EMPTY",
                "La opción de finalización fue seleccionada, pero las actividades no contienen estados de finalización."
            );
        }
        if (settingEnabled(manifest, "groups") && groupNames.isEmpty()) {
            warn(
                warnings,
                "BACKUP_GROUPS_EMPTY",
                "La opción de grupos fue seleccionada, pero el backup no contiene integrantes de grupos."
            );
        }
        warn(
            warnings,
            "BACKUP_ACTIVITY_SCOPE",
            "Se incorporaron el padrón y los roles, grupos, tareas, cuestionarios, entregas, intentos, calificaciones y los eventos disponibles en el backup."
        );
        return new MoodleImportParser.ParsedImport(
            MoodleImportDatasetType.BACKUP,
            null,
            contentSha256,
            List.copyOf(records),
            List.copyOf(warnings),
            timestamp(text(first(manifest.getDocumentElement(), "information"), "backup_date"))
        );
    }

    private Map<String, byte[]> readArchive(InputStream content, boolean finishDigest) {
        Map<String, byte[]> result = new HashMap<>();
        long expandedBytes = 0;
        int relevantBytes = 0;
        int entries = 0;
        try (TarArchiveInputStream tar = new TarArchiveInputStream(new GZIPInputStream(content))) {
            TarArchiveEntry entry;
            while ((entry = tar.getNextEntry()) != null) {
                entries++;
                if (entries > MAX_ARCHIVE_ENTRIES) {
                    throw invalid("El backup contiene demasiados archivos.", "BACKUP_CONTENT_TOO_LARGE");
                }
                long size = entry.getSize();
                if (size < 0 || size > MAX_EXPANDED_BYTES || expandedBytes + size > MAX_EXPANDED_BYTES) {
                    throw invalid(
                        "El contenido expandido del backup supera el límite permitido.",
                        "BACKUP_CONTENT_TOO_LARGE"
                    );
                }
                expandedBytes += size;
                if (!entry.isFile() || !relevant(entry.getName())) {
                    continue;
                }
                if (size > MAX_RELEVANT_XML_BYTES || relevantBytes + size > MAX_RELEVANT_XML_TOTAL_BYTES) {
                    throw invalid(
                        "Los datos XML del backup superan el límite permitido.",
                        "BACKUP_CONTENT_TOO_LARGE"
                    );
                }
                byte[] value = tar.readNBytes((int) size);
                if (value.length != size) {
                    throw invalid("El backup está incompleto o dañado.", "BACKUP_FORMAT_INVALID");
                }
                relevantBytes += value.length;
                result.put(entry.getName(), value);
            }
            if (finishDigest) {
                //el TAR puede terminar antes que el archivo original. El hash incluye todos los bytes comprimidos.
                content.transferTo(OutputStream.nullOutputStream());
            }
        } catch (ApiException exception) {
            throw exception;
        } catch (Exception exception) {
            throw invalid("No se pudo leer el backup de Moodle.", "BACKUP_FORMAT_INVALID");
        }
        return result;
    }

    private boolean relevant(String name) {
        if (name == null || name.startsWith("/") || name.contains("../") || name.contains("\\")) {
            return false;
        }
        return (
            "moodle_backup.xml".equals(name) ||
            "users.xml".equals(name) ||
            "roles.xml".equals(name) ||
            "groups.xml".equals(name) ||
            "course/roles.xml".equals(name) ||
            name.matches("sections/[^/]+/section\\.xml") ||
            name.matches("course/(calendar|completiondefaults|enrolments|logs|logstores)\\.xml") ||
            name.matches(
                "activities/[^/]+/(assign|quiz|forum|module|completion|calendar|grades|grade_history|logs|logstores)\\.xml"
            )
        );
    }

    private byte[] required(Map<String, byte[]> archive, String name) {
        byte[] value = archive.get(name);
        if (value == null) {
            throw invalid("El backup no contiene " + name + ".", "BACKUP_FORMAT_INVALID");
        }
        return value;
    }

    private Document document(byte[] xml, String name) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            String value = new String(xml, StandardCharsets.UTF_8);
            return factory.newDocumentBuilder().parse(new InputSource(new StringReader(value)));
        } catch (Exception exception) {
            throw invalid("No se pudo leer " + name + " dentro del backup.", "BACKUP_XML_INVALID");
        }
    }

    private Map<String, UserInfo> users(Document document) {
        Map<String, UserInfo> result = new LinkedHashMap<>();
        for (Element user : directChildren(document.getDocumentElement(), "user")) {
            String id = clean(user.getAttribute("id"));
            if (id == null) {
                continue;
            }
            String firstName = text(user, "firstname");
            String lastName = text(user, "lastname");
            String displayName = "";
            if (firstName != null) {
                displayName = firstName;
            }
            if (lastName != null) {
                displayName += " " + lastName;
            }
            displayName = displayName.trim();
            if (displayName.isEmpty()) {
                displayName = "Estudiante " + id;
            }
            String externalId = text(user, "idnumber");
            if (externalId == null) {
                externalId = id;
            }
            result.put(
                id,
                new UserInfo(
                    id,
                    externalId,
                    firstName,
                    lastName,
                    lower(text(user, "email")),
                    displayName,
                    null
                )
            );
        }
        return result;
    }

    private Set<String> studentIds(Map<String, byte[]> archive) {
        Document roles = document(required(archive, "roles.xml"), "roles.xml");
        Set<String> studentRoleIds = new LinkedHashSet<>();
        for (Element role : directChildren(roles.getDocumentElement(), "role")) {
            String shortName = lower(text(role, "shortname"));
            String archetype = lower(text(role, "archetype"));
            if ("student".equals(shortName) || "student".equals(archetype)) {
                studentRoleIds.add(clean(role.getAttribute("id")));
            }
        }
        if (studentRoleIds.isEmpty()) {
            return Set.of();
        }
        Document courseRoles = document(required(archive, "course/roles.xml"), "course/roles.xml");
        Element assignments = first(courseRoles.getDocumentElement(), "role_assignments");
        if (assignments == null) {
            return Set.of();
        }
        Set<String> result = new LinkedHashSet<>();
        for (Element assignment : directChildren(assignments, "assignment")) {
            if (studentRoleIds.contains(text(assignment, "roleid"))) {
                String userId = text(assignment, "userid");
                if (userId != null) {
                    result.add(userId);
                }
            }
        }
        return result;
    }

    private Map<String, String> groupNames(Map<String, byte[]> archive) {
        byte[] xml = archive.get("groups.xml");
        if (xml == null) {
            return Map.of();
        }
        Document groups = document(xml, "groups.xml");
        Map<String, LinkedHashSet<String>> namesByUser = new LinkedHashMap<>();
        for (Element group : directChildren(groups.getDocumentElement(), "group")) {
            String name = text(group, "name");
            Element members = first(group, "group_members");
            if (name == null || members == null) {
                continue;
            }
            for (Element member : directChildren(members, "group_member")) {
                String userId = text(member, "userid");
                if (userId != null) {
                    namesByUser.computeIfAbsent(userId, ignored -> new LinkedHashSet<>()).add(name);
                }
            }
        }
        Map<String, String> result = new LinkedHashMap<>();
        namesByUser.forEach((userId, names) -> result.put(userId, String.join(", ", names)));
        return Map.copyOf(result);
    }

    private List<BackupActivity> activities(Document manifest, Map<String, byte[]> archive) {
        Element information = first(manifest.getDocumentElement(), "information");
        Element contents;
        if (information == null) {
            contents = null;
        } else {
            contents = first(information, "contents");
        }
        Element activities;
        if (contents == null) {
            activities = null;
        } else {
            activities = first(contents, "activities");
        }
        if (activities == null) {
            return List.of();
        }
        List<BackupActivity> result = new ArrayList<>();
        for (Element activity : directChildren(activities, "activity")) {
            String module = lower(text(activity, "modulename"));
            String title = text(activity, "title");
            String directory = text(activity, "directory");
            if (title != null && directory != null) {
                byte[] moduleXml = archive.get(directory + "/module.xml");
                Element metadata;
                if (moduleXml == null) {
                    metadata = null;
                } else {
                    metadata = document(moduleXml, directory + "/module.xml").getDocumentElement();
                }
                String visible;
                if (metadata == null) {
                    visible = null;
                } else {
                    visible = text(metadata, "visible");
                }
                String availability;
                if (metadata == null) {
                    availability = null;
                } else {
                    availability = text(metadata, "availability");
                }
                String sectionId;
                if (metadata == null) {
                    sectionId = null;
                } else {
                    sectionId = text(metadata, "sectionid");
                }
                byte[] sectionXml = archive.get("sections/section_" + sectionId + "/section.xml");
                Element section;
                if (sectionXml == null) {
                    section = null;
                } else {
                    section = document(sectionXml, "section.xml").getDocumentElement();
                }
                String sectionVisible;
                if (section == null) {
                    sectionVisible = null;
                } else {
                    sectionVisible = text(section, "visible");
                }
                Boolean available;
                if (visible == null) {
                    available = null;
                } else {
                    available = "1".equals(visible);
                }
                if ("0".equals(sectionVisible)) {
                    available = false;
                }
                boolean restricted =
                    availability != null || (section != null && text(section, "availability") != null);
                result.add(new BackupActivity(module, title, directory, available, restricted));
            }
        }
        return result;
    }

    private int assignmentRecords(
        Document document,
        BackupActivity activity,
        List<UserInfo> students,
        List<MoodleImportParser.ParsedRecord> records,
        int rowNumber,
        byte[] gradeHistoryXml,
        byte[] completionXml
    ) {
        Element assign = first(document.getDocumentElement(), "assign");
        if (assign == null) {
            throw invalid("Una tarea del backup no tiene la estructura esperada.", "BACKUP_XML_INVALID");
        }
        Double maximum = decimal(text(assign, "grade"));
        Instant activityStartAt = timestamp(text(assign, "allowsubmissionsfromdate"));
        Instant activityDueAt = timestamp(text(assign, "duedate"), text(assign, "cutoffdate"));
        Map<String, SubmissionData> submissions = assignmentSubmissions(assign);
        Map<String, GradeData> grades = assignmentGrades(assign);
        mergeMissingGrades(
            grades,
            gradeHistory(gradeHistoryXml, activity.directory() + "/grade_history.xml")
        );
        Map<String, CompletionData> completions = completionData(
            completionXml,
            activity.directory() + "/completion.xml"
        );
        for (UserInfo student : students) {
            SubmissionData submission = submissions.get(student.id());
            GradeData grade = grades.get(student.id());
            CompletionData completion = completions.get(student.id());
            String status;
            if (submission == null) {
                status = "not submitted";
            } else {
                status = submission.status();
            }
            Instant occurredAt;
            if (submission == null) {
                occurredAt = null;
            } else {
                occurredAt = submission.occurredAt();
            }
            if (submission == null && completion != null && completion.completed()) {
                status = "completed";
                occurredAt = completion.occurredAt();
            }
            if (
                grade != null &&
                grade.occurredAt() != null &&
                (occurredAt == null || grade.occurredAt().isAfter(occurredAt))
            ) {
                occurredAt = grade.occurredAt();
            }
            Double recordGrade;
            if (grade == null) {
                recordGrade = null;
            } else {
                recordGrade = grade.value();
            }
            records.add(
                record(
                    rowNumber++,
                    student,
                    activity.title(),
                    "ASSIGNMENT",
                    status,
                    recordGrade,
                    maximum,
                    activityStartAt,
                    activity,
                    activityDueAt,
                    occurredAt,
                    List.of()
                )
            );
        }
        return rowNumber;
    }

    private Map<String, SubmissionData> assignmentSubmissions(Element assign) {
        Map<String, SubmissionData> result = new HashMap<>();
        Element submissions = first(assign, "submissions");
        if (submissions == null) {
            return result;
        }
        for (Element submission : directChildren(submissions, "submission")) {
            String userId = text(submission, "userid");
            if (userId == null) {
                continue;
            }
            SubmissionData candidate = new SubmissionData(
                text(submission, "status"),
                number(text(submission, "attemptnumber")),
                number(text(submission, "latest")),
                timestamp(text(submission, "timemodified"), text(submission, "timecreated"))
            );
            SubmissionData current = result.get(userId);
            if (current == null || candidate.newerThan(current)) {
                result.put(userId, candidate);
            }
        }
        return result;
    }

    private Map<String, GradeData> assignmentGrades(Element assign) {
        Map<String, GradeData> result = new HashMap<>();
        Element grades = first(assign, "grades");
        if (grades == null) {
            return result;
        }
        for (Element grade : directChildren(grades, "grade")) {
            String userId = text(grade, "userid");
            Double value = decimal(text(grade, "grade"));
            if (userId == null || value == null || value < 0) {
                continue;
            }
            GradeData candidate = new GradeData(
                value,
                number(text(grade, "attemptnumber")),
                timestamp(text(grade, "timemodified"), text(grade, "timecreated"))
            );
            GradeData current = result.get(userId);
            if (current == null || candidate.newerThan(current)) {
                result.put(userId, candidate);
            }
        }
        return result;
    }

    private int quizRecords(
        Document document,
        BackupActivity activity,
        List<UserInfo> students,
        List<MoodleImportParser.ParsedRecord> records,
        int rowNumber,
        byte[] gradeHistoryXml,
        byte[] completionXml
    ) {
        Element quiz = first(document.getDocumentElement(), "quiz");
        if (quiz == null) {
            throw invalid(
                "Un cuestionario del backup no tiene la estructura esperada.",
                "BACKUP_XML_INVALID"
            );
        }
        Double maximum = decimal(text(quiz, "grade"));
        Double rawMaximum = decimal(text(quiz, "sumgrades"));
        Instant activityStartAt = timestamp(text(quiz, "timeopen"));
        Instant activityDueAt = timestamp(text(quiz, "timeclose"));
        Map<String, GradeData> grades = quizGrades(quiz);
        mergeMissingGrades(
            grades,
            gradeHistory(gradeHistoryXml, activity.directory() + "/grade_history.xml")
        );
        Map<String, QuizAttemptData> attempts = quizAttempts(quiz);
        Map<String, CompletionData> completions = completionData(
            completionXml,
            activity.directory() + "/completion.xml"
        );
        for (UserInfo student : students) {
            QuizAttemptData attempt = attempts.get(student.id());
            GradeData grade = grades.get(student.id());
            CompletionData completion = completions.get(student.id());
            Double value;
            if (grade == null) {
                value = null;
            } else {
                value = grade.value();
            }
            if (
                value == null &&
                attempt != null &&
                attempt.sumGrades() != null &&
                rawMaximum != null &&
                rawMaximum > 0 &&
                maximum != null
            ) {
                value = (attempt.sumGrades() * maximum) / rawMaximum;
            }
            String attemptStatus;
            if (attempt == null && completion != null && completion.completed()) {
                attemptStatus = "completed";
            } else {
                if (attempt == null) {
                    attemptStatus = "not attempted";
                } else {
                    attemptStatus = attempt.status();
                }
            }
            Instant attemptOccurredAt;
            if (attempt == null) {
                if (completion == null) {
                    attemptOccurredAt = null;
                } else {
                    attemptOccurredAt = completion.occurredAt();
                }
            } else {
                attemptOccurredAt = attempt.occurredAt();
            }
            List<MoodleImportParser.ParsedQuestionResult> attemptQuestions;
            if (attempt == null) {
                attemptQuestions = List.of();
            } else {
                attemptQuestions = attempt.questions();
            }
            records.add(
                record(
                    rowNumber++,
                    student,
                    activity.title(),
                    "QUIZ",
                    attemptStatus,
                    value,
                    maximum,
                    activityStartAt,
                    activity,
                    activityDueAt,
                    attemptOccurredAt,
                    attemptQuestions
                )
            );
        }
        return rowNumber;
    }

    private Map<String, GradeData> quizGrades(Element quiz) {
        Map<String, GradeData> result = new HashMap<>();
        Element grades = first(quiz, "grades");
        if (grades == null) {
            return result;
        }
        for (Element grade : directChildren(grades, "grade")) {
            String userId = text(grade, "userid");
            Double value = decimal(text(grade, "gradeval"));
            if (userId != null && value != null) {
                result.put(userId, new GradeData(value, 0, timestamp(text(grade, "timemodified"))));
            }
        }
        return result;
    }

    private Map<String, QuizAttemptData> quizAttempts(Element quiz) {
        Map<String, QuizAttemptData> result = new HashMap<>();
        Element attempts = first(quiz, "attempts");
        if (attempts == null) {
            return result;
        }
        for (Element attempt : directChildren(attempts, "attempt")) {
            if (number(text(attempt, "preview")) == 1) {
                continue;
            }
            String userId = text(attempt, "userid");
            if (userId == null) {
                continue;
            }
            QuizAttemptData candidate = new QuizAttemptData(
                number(text(attempt, "attemptnum")),
                text(attempt, "state"),
                decimal(text(attempt, "sumgrades")),
                timestamp(
                    text(attempt, "timefinish"),
                    text(attempt, "timemodified"),
                    text(attempt, "timestart")
                ),
                questionResults(attempt)
            );
            QuizAttemptData current = result.get(userId);
            if (current == null || candidate.newerThan(current)) {
                result.put(userId, candidate);
            }
        }
        return result;
    }

    private Map<String, GradeData> gradeHistory(byte[] xml, String name) {
        if (xml == null) {
            return Map.of();
        }
        Map<String, GradeData> result = new HashMap<>();
        NodeList grades = document(xml, name).getElementsByTagName("grade_grade");
        for (int index = 0; index < grades.getLength(); index++) {
            Element grade = (Element) grades.item(index);
            String userId = text(grade, "userid");
            Double value = decimal(text(grade, "finalgrade"));
            if (value == null) {
                value = decimal(text(grade, "rawgrade"));
            }
            if (userId == null || value == null || value < 0) {
                continue;
            }
            GradeData candidate = new GradeData(value, 0, timestamp(text(grade, "timemodified")));
            GradeData current = result.get(userId);
            if (current == null || candidate.newerThan(current)) {
                result.put(userId, candidate);
            }
        }
        return result;
    }

    private void mergeMissingGrades(Map<String, GradeData> current, Map<String, GradeData> history) {
        history.forEach(current::putIfAbsent);
    }

    private Map<String, CompletionData> completionData(byte[] xml, String name) {
        if (xml == null) {
            return Map.of();
        }
        Map<String, CompletionData> result = new HashMap<>();
        NodeList nodes = document(xml, name).getElementsByTagName("*");
        for (int index = 0; index < nodes.getLength(); index++) {
            Element element = (Element) nodes.item(index);
            String userId = text(element, "userid");
            if (userId == null) {
                continue;
            }
            String state = text(element, "completionstate");
            if (state == null) {
                state = text(element, "status");
            }
            boolean completed = state == null || number(state) > 0 || lower(state).contains("complete");
            CompletionData candidate = new CompletionData(
                completed,
                timestamp(
                    text(element, "timecompleted"),
                    text(element, "timemodified"),
                    text(element, "timecreated")
                )
            );
            CompletionData current = result.get(userId);
            if (current == null || candidate.newerThan(current)) {
                result.put(userId, candidate);
            }
        }
        return result;
    }

    private int appendLogRecords(
        Map<String, byte[]> archive,
        Document manifest,
        List<BackupActivity> activities,
        Map<String, UserInfo> users,
        List<MoodleImportParser.ParsedRecord> records,
        int rowNumber
    ) {
        List<LogSource> sources = new ArrayList<>();
        Map<String, BackupActivity> gradeItems = new HashMap<>();
        Map<String, Instant> attemptFinishTimes = new HashMap<>();
        String courseTitle = courseTitle(manifest);
        if (archive.containsKey("course/logstores.xml")) {
            sources.add(new LogSource("course/logstores.xml", courseTitle, null));
        }
        for (BackupActivity activity : activities) {
            byte[] gradesXml = archive.get(activity.directory() + "/grades.xml");
            if (gradesXml != null) {
                NodeList items = document(
                    gradesXml,
                    activity.directory() + "/grades.xml"
                ).getElementsByTagName("grade_item");
                for (int index = 0; index < items.getLength(); index++) {
                    Element item = (Element) items.item(index);
                    String itemId = clean(item.getAttribute("id"));
                    if (
                        itemId != null &&
                        "mod".equals(text(item, "itemtype")) &&
                        activity.module().equals(text(item, "itemmodule")) &&
                        "0".equals(text(item, "itemnumber"))
                    ) {
                        gradeItems.put(itemId, activity);
                    }
                }
            }
            if ("quiz".equals(activity.module())) {
                byte[] quizXml = archive.get(activity.directory() + "/quiz.xml");
                if (quizXml != null) {
                    NodeList attempts = document(
                        quizXml,
                        activity.directory() + "/quiz.xml"
                    ).getElementsByTagName("attempt");
                    for (int index = 0; index < attempts.getLength(); index++) {
                        Element attempt = (Element) attempts.item(index);
                        String id = clean(attempt.getAttribute("id"));
                        Instant finishedAt = timestamp(text(attempt, "timefinish"));
                        if (
                            id != null &&
                            finishedAt != null &&
                            "finished".equals(text(attempt, "state")) &&
                            number(text(attempt, "preview")) != 1
                        ) {
                            attemptFinishTimes.put(activity.directory() + ":" + id, finishedAt);
                        }
                    }
                }
            }
            String name = activity.directory() + "/logstores.xml";
            if (archive.containsKey(name)) {
                sources.add(new LogSource(name, activity.title(), activity));
            }
        }

        Set<String> seen = new LinkedHashSet<>();
        int imported = 0;
        for (LogSource source : sources) {
            NodeList logs = document(archive.get(source.name()), source.name()).getElementsByTagName(
                "logstore_standard_log"
            );
            for (int index = 0; index < logs.getLength(); index++) {
                Element log = (Element) logs.item(index);
                String id = clean(log.getAttribute("id"));
                String deduplicationKey;
                if (id == null) {
                    deduplicationKey = source.name() + ":" + index;
                } else {
                    deduplicationKey = id;
                }
                if (!seen.add(deduplicationKey)) {
                    continue;
                }
                Instant occurredAt = timestamp(text(log, "timecreated"));
                String eventName = backupEventName(text(log, "eventname"));
                if (occurredAt == null || eventName == null) {
                    continue;
                }
                String actorId = text(log, "userid");
                UserInfo actor = users.get(actorId);
                if (actor == null) {
                    actor = unknownUser(actorId);
                }
                String relatedId = text(log, "relateduserid");
                UserInfo related = users.get(relatedId);
                BackupActivity eventActivity = source.activity();
                if ("user graded".equals(eventName)) {
                    eventActivity = gradeItems.get(gradeItemReference(text(log, "other")));
                }
                if (eventActivity != null && "quiz attempt submitted".equals(eventName)) {
                    Instant finishedAt = attemptFinishTimes.get(
                        eventActivity.directory() + ":" + text(log, "objectid")
                    );
                    if (finishedAt != null && !finishedAt.isAfter(occurredAt)) {
                        occurredAt = finishedAt;
                    }
                }
                String eventActivityId;
                if (eventActivity == null) {
                    eventActivityId = null;
                } else {
                    eventActivityId = eventActivity.directory();
                }
                String eventActivityTitle;
                if (eventActivity == null) {
                    eventActivityTitle = source.context();
                } else {
                    eventActivityTitle = eventActivity.title();
                }
                String relatedUserName;
                if (related == null) {
                    relatedUserName = null;
                } else {
                    relatedUserName = related.displayName();
                }
                records.add(
                    new MoodleImportParser.ParsedRecord(
                        rowNumber + imported,
                        actor.externalId(),
                        actor.firstName(),
                        actor.lastName(),
                        actor.email(),
                        actor.displayName(),
                        actor.groupName(),
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        eventActivityId,
                        null,
                        null,
                        null,
                        occurredAt,
                        eventName,
                        text(log, "component"),
                        eventActivityTitle,
                        relatedUserName,
                        List.of()
                    )
                );
                imported++;
                if (records.size() > MAX_BACKUP_RECORDS) {
                    throw invalid(
                        "El backup contiene demasiados registros para una sola importación.",
                        "BACKUP_RECORD_LIMIT_EXCEEDED"
                    );
                }
            }
        }
        return imported;
    }

    private String gradeItemReference(String value) {
        if (value == null) {
            return null;
        }
        String serialized;
        try {
            serialized = new String(Base64.getDecoder().decode(value), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException exception) {
            return null;
        }
        var match = GRADE_ITEM_REFERENCE.matcher(serialized);
        if (!match.find()) {
            return null;
        }
        if (match.group(1) != null) {
            return match.group(1);
        }
        return match.group(2);
    }

    private String backupEventName(String value) {
        String cleaned = clean(value);
        if (cleaned == null) {
            return null;
        }
        int separator = cleaned.lastIndexOf('\\');
        String result = cleaned;
        if (separator >= 0) {
            result = cleaned.substring(separator + 1);
        }
        result = result.replace('_', ' ').toLowerCase(Locale.ROOT);
        return switch (result) {
            case "assessable submitted" -> "a submission has been submitted";
            case "attempt started" -> "quiz attempt started";
            case "attempt submitted" -> "quiz attempt submitted";
            case "workflow state updated" -> "the submission status has been updated";
            default -> result;
        };
    }

    private UserInfo unknownUser(String id) {
        String value;
        if (id == null) {
            value = "desconocido";
        } else {
            value = id;
        }
        return new UserInfo(value, value, null, null, null, "Usuario Moodle " + value, null);
    }

    private String courseTitle(Document manifest) {
        Element information = first(manifest.getDocumentElement(), "information");
        String title;
        if (information == null) {
            title = null;
        } else {
            title = text(information, "original_course_fullname");
        }
        if (title == null) {
            return "Curso Moodle";
        } else {
            return title;
        }
    }

    private boolean settingEnabled(Document manifest, String settingName) {
        NodeList settings = manifest.getElementsByTagName("setting");
        for (int index = 0; index < settings.getLength(); index++) {
            Element setting = (Element) settings.item(index);
            if (settingName.equals(text(setting, "name"))) {
                return "1".equals(text(setting, "value"));
            }
        }
        return false;
    }

    private int calendarEventCount(Map<String, byte[]> archive) {
        int result = 0;
        for (Map.Entry<String, byte[]> entry : archive.entrySet()) {
            if (entry.getKey().endsWith("/calendar.xml")) {
                result += document(entry.getValue(), entry.getKey())
                    .getElementsByTagName("event")
                    .getLength();
            }
        }
        return result;
    }

    private int completionRecordCount(Map<String, byte[]> archive) {
        int result = 0;
        for (Map.Entry<String, byte[]> entry : archive.entrySet()) {
            if (entry.getKey().endsWith("/completion.xml")) {
                result += completionData(entry.getValue(), entry.getKey()).size();
            }
        }
        return result;
    }

    private List<MoodleImportParser.ParsedQuestionResult> questionResults(Element attempt) {
        NodeList nodes = attempt.getElementsByTagName("question_attempt");
        List<MoodleImportParser.ParsedQuestionResult> result = new ArrayList<>();
        for (int index = 0; index < nodes.getLength(); index++) {
            Element question = (Element) nodes.item(index);
            String slot = text(question, "slot");
            Double maximum = decimal(text(question, "maxmark"));
            Double fraction = null;
            NodeList steps = question.getElementsByTagName("step");
            for (int stepIndex = 0; stepIndex < steps.getLength(); stepIndex++) {
                Double candidate = decimal(text((Element) steps.item(stepIndex), "fraction"));
                if (candidate != null) {
                    fraction = candidate;
                }
            }
            if (slot != null && maximum != null && maximum > 0 && fraction != null) {
                result.add(
                    new MoodleImportParser.ParsedQuestionResult(
                        "Pregunta " + slot,
                        fraction * maximum,
                        maximum,
                        text(question, "questionsummary")
                    )
                );
            }
        }
        return List.copyOf(result);
    }

    private MoodleImportParser.ParsedRecord record(
        int rowNumber,
        UserInfo student,
        String activityName,
        String activityType,
        String status,
        Double grade,
        Double maximum,
        Instant activityStartAt,
        BackupActivity activity,
        Instant activityDueAt,
        Instant occurredAt,
        List<MoodleImportParser.ParsedQuestionResult> questions
    ) {
        String recordActivityId;
        if (activity == null) {
            recordActivityId = null;
        } else {
            recordActivityId = activity.directory();
        }
        Boolean activityVisible;
        if (activity == null) {
            activityVisible = null;
        } else {
            activityVisible = activity.visible();
        }
        Boolean activityRestricted;
        if (activity == null) {
            activityRestricted = null;
        } else {
            activityRestricted = activity.restricted();
        }
        return new MoodleImportParser.ParsedRecord(
            rowNumber,
            student.externalId(),
            student.firstName(),
            student.lastName(),
            student.email(),
            student.displayName(),
            student.groupName(),
            activityName,
            activityType,
            status,
            grade,
            maximum,
            activityStartAt,
            recordActivityId,
            activityDueAt,
            activityVisible,
            activityRestricted,
            occurredAt,
            null,
            null,
            null,
            null,
            questions
        );
    }

    private Element first(Element parent, String name) {
        for (Element child : directChildren(parent, name)) {
            return child;
        }
        return null;
    }

    private List<Element> directChildren(Element parent, String name) {
        List<Element> result = new ArrayList<>();
        if (parent == null) {
            return result;
        }
        NodeList nodes = parent.getChildNodes();
        for (int index = 0; index < nodes.getLength(); index++) {
            Node node = nodes.item(index);
            if (node instanceof Element element && name.equals(element.getTagName())) {
                result.add(element);
            }
        }
        return result;
    }

    private String text(Element parent, String name) {
        Element child = first(parent, name);
        if (child == null) {
            return null;
        } else {
            return clean(child.getTextContent());
        }
    }

    private String clean(String value) {
        if (value == null) {
            return null;
        }
        String result = value
            .replace('\u00a0', ' ')
            .replaceAll("[\\r\\n\\t]+", " ")
            .replaceAll(" +", " ")
            .trim();
        if (result.isEmpty() || "$@NULL@$".equals(result)) {
            return null;
        }
        return result;
    }

    private String lower(String value) {
        String cleaned = clean(value);
        if (cleaned == null) {
            return null;
        } else {
            return cleaned.toLowerCase(Locale.ROOT);
        }
    }

    private Double decimal(String value) {
        String cleaned = clean(value);
        if (cleaned == null) {
            return null;
        }
        try {
            double result = Double.parseDouble(cleaned);
            if (Double.isFinite(result)) {
                return result;
            } else {
                return null;
            }
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private int number(String value) {
        String cleaned = clean(value);
        if (cleaned == null) {
            return 0;
        }
        try {
            return Integer.parseInt(cleaned);
        } catch (NumberFormatException exception) {
            return 0;
        }
    }

    private Instant timestamp(String... values) {
        for (String value : values) {
            String cleaned = clean(value);
            if (cleaned == null) {
                continue;
            }
            try {
                long seconds = Long.parseLong(cleaned);
                if (seconds > 0) {
                    return Instant.ofEpochSecond(seconds);
                }
            } catch (RuntimeException ignored) {}
        }
        return null;
    }

    private void warn(List<MoodleImportWarningResponse> warnings, String code, String message) {
        if (warnings.size() < MAX_WARNINGS) {
            warnings.add(new MoodleImportWarningResponse(code, null, message));
        }
    }

    private ApiException invalid(String message, String issueCode) {
        return new ApiException(
            HttpStatus.BAD_REQUEST,
            "MOODLE_IMPORT_INVALID",
            message,
            List.of(new ApiErrorIssue(issueCode, "ERROR", message, null, List.of(), null))
        );
    }

    private MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private boolean isGzip(int firstByte, int secondByte) {
        return firstByte == 0x1f && secondByte == 0x8b;
    }

    private record UserInfo(
        String id,
        String externalId,
        String firstName,
        String lastName,
        String email,
        String displayName,
        String groupName
    ) {
        private UserInfo withGroupName(String value) {
            return new UserInfo(id, externalId, firstName, lastName, email, displayName, value);
        }
    }

    private record BackupActivity(
        String module,
        String title,
        String directory,
        Boolean visible,
        Boolean restricted
    ) {}

    private record LogSource(String name, String context, BackupActivity activity) {}

    private record CompletionData(boolean completed, Instant occurredAt) {
        private boolean newerThan(CompletionData other) {
            if (occurredAt == null) {
                return other.occurredAt == null && completed && !other.completed;
            }
            return other.occurredAt == null || occurredAt.isAfter(other.occurredAt);
        }
    }

    private record SubmissionData(String status, int attempt, int latest, Instant occurredAt) {
        private boolean newerThan(SubmissionData other) {
            if (latest != other.latest) {
                return latest > other.latest;
            }
            if (attempt != other.attempt) {
                return attempt > other.attempt;
            }
            return occurredAt != null && (other.occurredAt == null || occurredAt.isAfter(other.occurredAt));
        }
    }

    private record GradeData(Double value, int attempt, Instant occurredAt) {
        private boolean newerThan(GradeData other) {
            if (attempt != other.attempt) {
                return attempt > other.attempt;
            }
            return occurredAt != null && (other.occurredAt == null || occurredAt.isAfter(other.occurredAt));
        }
    }

    private record QuizAttemptData(
        int attempt,
        String status,
        Double sumGrades,
        Instant occurredAt,
        List<MoodleImportParser.ParsedQuestionResult> questions
    ) {
        private boolean newerThan(QuizAttemptData other) {
            if (attempt != other.attempt) {
                return attempt > other.attempt;
            }
            return occurredAt != null && (other.occurredAt == null || occurredAt.isAfter(other.occurredAt));
        }
    }
}
