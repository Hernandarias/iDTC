package com.idtc.backend.development.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.idtc.backend.development.dto.CreateDevelopmentRequest;
import com.idtc.backend.development.dto.DevelopmentResponse;
import com.idtc.backend.development.dto.MoodleIntegrationConfigurationRequest;
import com.idtc.backend.development.model.MoodleImportDatasetType;
import com.idtc.backend.development.repository.MoodleImportBatchRepository;
import com.idtc.backend.development.repository.MoodleImportRecordRepository;
import com.idtc.backend.planning.dto.PlanningResponse;
import com.idtc.backend.support.AcademicTestSupport;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.zip.GZIPOutputStream;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;

class MoodleImportDeletionIntegrationTests extends AcademicTestSupport {

    @Autowired
    private DevelopmentService developments;

    @Autowired
    private MoodleImportBatchRepository batches;

    @Autowired
    private MoodleImportRecordRepository records;

    @Test
    void importedBackupPopulatesDashboardAndCanBeDeleted() throws Exception {
        DevelopmentResponse development = createDevelopmentWithMoodle();

        var batch = developments.importMoodleFile(
            development.id(),
            minimalBackupFile(),
            MoodleImportDatasetType.BACKUP,
            null
        );

        assertThat(batch.rowCount()).isGreaterThan(0);
        var dashboard = developments.dashboard(development.id());
        assertThat(dashboard.students()).hasSize(2);
        assertThat(dashboard.activitySummaries()).hasSize(1);

        developments.deleteMoodleImport(development.id(), batch.batchId());

        assertThat(batches.findById(batch.batchId())).isEmpty();
        assertThat(records.findByBatchIdOrderByRowNumberAscIdAsc(batch.batchId())).isEmpty();
    }

    private DevelopmentResponse createDevelopmentWithMoodle() {
        String courseName = "Taller de Programación";
        PlanningResponse planning = createPublishedPlanning(
            createPublishedProgram(courseName),
            courseName + " 2026"
        );
        DevelopmentResponse development = developments.create(
            new CreateDevelopmentRequest("Grupo único", planning.id(), null)
        );
        developments.configureMoodle(
            development.id(),
            new MoodleIntegrationConfigurationRequest(
                "https://moodle.example.edu/course/view.php?id=101",
                courseName,
                false
            )
        );
        return development;
    }

    private MockMultipartFile minimalBackupFile() throws IOException {
        Map<String, String> entries = Map.of(
            "moodle_backup.xml",
            """
            <moodle_backup>
                <information>
                    <backup_date>1746057600</backup_date>
                    <contents>
                        <activities>
                            <activity>
                                <modulename>assign</modulename>
                                <title>Parcial 1</title>
                                <directory>activities/assign_1</directory>
                            </activity>
                        </activities>
                    </contents>
                </information>
            </moodle_backup>
            """,
            "users.xml",
            """
            <users>
                <user id="1"><firstname>Ana</firstname><lastname>Pérez</lastname></user>
                <user id="2"><firstname>Bruno</firstname><lastname>Silva</lastname></user>
            </users>
            """,
            "roles.xml",
            """
            <roles><role id="5"><shortname>student</shortname></role></roles>
            """,
            "course/roles.xml",
            """
            <roles>
                <role_assignments>
                    <assignment><roleid>5</roleid><userid>1</userid></assignment>
                    <assignment><roleid>5</roleid><userid>2</userid></assignment>
                </role_assignments>
            </roles>
            """,
            "activities/assign_1/assign.xml",
            """
            <activity>
                <assign>
                    <grade>100</grade>
                    <grades>
                        <grade><userid>1</userid><grade>85</grade></grade>
                        <grade><userid>2</userid><grade>75</grade></grade>
                    </grades>
                </assign>
            </activity>
            """
        );
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (
            GZIPOutputStream gzip = new GZIPOutputStream(output);
            TarArchiveOutputStream tar = new TarArchiveOutputStream(gzip)
        ) {
            for (var entry : entries.entrySet()) {
                byte[] content = entry.getValue().getBytes(StandardCharsets.UTF_8);
                TarArchiveEntry tarEntry = new TarArchiveEntry(entry.getKey());
                tarEntry.setSize(content.length);
                tar.putArchiveEntry(tarEntry);
                tar.write(content);
                tar.closeArchiveEntry();
            }
        }
        return new MockMultipartFile("file", "curso.mbz", "application/gzip", output.toByteArray());
    }
}
