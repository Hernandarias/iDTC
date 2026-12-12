package com.idtc.backend.development.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "moodle_import_batch")
public class MoodleImportBatch {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "development_id", nullable = false, updatable = false, length = 100)
    private String developmentId;

    @Column(name = "owner_email", nullable = false, updatable = false, length = 255)
    private String ownerEmail;

    @Enumerated(EnumType.STRING)
    @Column(name = "dataset_type", nullable = false, updatable = false, length = 30)
    private MoodleImportDatasetType datasetType;

    @Column(name = "scope_key", updatable = false, length = 500)
    private String scopeKey;

    @Column(name = "activity_name", updatable = false, length = 500)
    private String activityName;

    @Column(name = "file_name", nullable = false, updatable = false, length = 500)
    private String fileName;

    @Column(name = "content_sha256", nullable = false, updatable = false, length = 64)
    private String contentSha256;

    @Column(name = "row_count", nullable = false, updatable = false)
    private int rowCount;

    @JdbcTypeCode(SqlTypes.LONG32VARCHAR)
    @Column(name = "warnings_json", updatable = false)
    private String warningsJson;

    @Column(name = "imported_at", nullable = false, updatable = false)
    private Instant importedAt;

    @Column(name = "snapshot_at", updatable = false)
    private Instant snapshotAt;

    @Column(name = "imported_by", nullable = false, updatable = false, length = 255)
    private String importedBy;

    public Instant getSnapshotAt() {
        return snapshotAt;
    }

    public void setSnapshotAt(Instant value) {
        snapshotAt = value;
    }

    public Long getId() {
        return id;
    }

    public String getDevelopmentId() {
        return developmentId;
    }

    public void setDevelopmentId(String developmentId) {
        this.developmentId = developmentId;
    }

    public String getOwnerEmail() {
        return ownerEmail;
    }

    public void setOwnerEmail(String ownerEmail) {
        this.ownerEmail = ownerEmail;
    }

    public MoodleImportDatasetType getDatasetType() {
        return datasetType;
    }

    public void setDatasetType(MoodleImportDatasetType datasetType) {
        this.datasetType = datasetType;
    }

    public String getScopeKey() {
        return scopeKey;
    }

    public void setScopeKey(String scopeKey) {
        this.scopeKey = scopeKey;
    }

    public String getActivityName() {
        return activityName;
    }

    public void setActivityName(String activityName) {
        this.activityName = activityName;
    }

    public String getFileName() {
        return fileName;
    }

    public void setFileName(String fileName) {
        this.fileName = fileName;
    }

    public String getContentSha256() {
        return contentSha256;
    }

    public void setContentSha256(String contentSha256) {
        this.contentSha256 = contentSha256;
    }

    public int getRowCount() {
        return rowCount;
    }

    public void setRowCount(int rowCount) {
        this.rowCount = rowCount;
    }

    public String getWarningsJson() {
        return warningsJson;
    }

    public void setWarningsJson(String warningsJson) {
        this.warningsJson = warningsJson;
    }

    public Instant getImportedAt() {
        return importedAt;
    }

    public void setImportedAt(Instant importedAt) {
        this.importedAt = importedAt;
    }

    public String getImportedBy() {
        return importedBy;
    }

    public void setImportedBy(String importedBy) {
        this.importedBy = importedBy;
    }
}
