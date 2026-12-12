package com.idtc.backend.development.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "moodle_import_record")
public class MoodleImportRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "batch_id", nullable = false, updatable = false)
    private Long batchId;

    @Column(name = "row_number", nullable = false, updatable = false)
    private int rowNumber;

    @Column(name = "external_user_id", updatable = false, length = 255)
    private String externalUserId;

    @Column(name = "first_name", updatable = false, length = 255)
    private String firstName;

    @Column(name = "last_name", updatable = false, length = 255)
    private String lastName;

    @Column(name = "email", updatable = false, length = 500)
    private String email;

    @Column(name = "user_display_name", updatable = false, length = 500)
    private String userDisplayName;

    @Column(name = "group_name", updatable = false, length = 1000)
    private String groupName;

    @Column(name = "activity_name", updatable = false, length = 500)
    private String activityName;

    @Column(name = "activity_type", updatable = false, length = 50)
    private String activityType;

    @Column(name = "status", updatable = false, length = 100)
    private String status;

    @Column(name = "grade", updatable = false)
    private Double grade;

    @Column(name = "max_grade", updatable = false)
    private Double maxGrade;

    @Column(name = "activity_start_at", updatable = false)
    private Instant activityStartAt;

    @Column(name = "activity_external_id", updatable = false, length = 255)
    private String activityExternalId;

    @Column(name = "activity_due_at", updatable = false)
    private Instant activityDueAt;

    @Column(name = "activity_visible", updatable = false)
    private Boolean activityVisible;

    @Column(name = "activity_restricted", updatable = false)
    private Boolean activityRestricted;

    @Column(name = "occurred_at", updatable = false)
    private Instant occurredAt;

    @Column(name = "event_name", updatable = false, length = 500)
    private String eventName;

    @Column(name = "component", updatable = false, length = 255)
    private String component;

    @Column(name = "event_context", updatable = false, length = 1000)
    private String eventContext;

    @Column(name = "related_user_display_name", updatable = false, length = 500)
    private String relatedUserDisplayName;

    @JdbcTypeCode(SqlTypes.LONG32VARCHAR)
    @Column(name = "question_results_json", updatable = false)
    private String questionResultsJson;

    public Long getId() {
        return id;
    }

    public Long getBatchId() {
        return batchId;
    }

    public void setBatchId(Long batchId) {
        this.batchId = batchId;
    }

    public int getRowNumber() {
        return rowNumber;
    }

    public void setRowNumber(int rowNumber) {
        this.rowNumber = rowNumber;
    }

    public String getExternalUserId() {
        return externalUserId;
    }

    public void setExternalUserId(String externalUserId) {
        this.externalUserId = externalUserId;
    }

    public String getFirstName() {
        return firstName;
    }

    public void setFirstName(String firstName) {
        this.firstName = firstName;
    }

    public String getLastName() {
        return lastName;
    }

    public void setLastName(String lastName) {
        this.lastName = lastName;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getUserDisplayName() {
        return userDisplayName;
    }

    public void setUserDisplayName(String userDisplayName) {
        this.userDisplayName = userDisplayName;
    }

    public String getGroupName() {
        return groupName;
    }

    public void setGroupName(String groupName) {
        this.groupName = groupName;
    }

    public String getActivityName() {
        return activityName;
    }

    public void setActivityName(String activityName) {
        this.activityName = activityName;
    }

    public String getActivityType() {
        return activityType;
    }

    public void setActivityType(String activityType) {
        this.activityType = activityType;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Double getGrade() {
        return grade;
    }

    public void setGrade(Double grade) {
        this.grade = grade;
    }

    public Double getMaxGrade() {
        return maxGrade;
    }

    public void setMaxGrade(Double maxGrade) {
        this.maxGrade = maxGrade;
    }

    public Instant getActivityStartAt() {
        return activityStartAt;
    }

    public void setActivityStartAt(Instant activityStartAt) {
        this.activityStartAt = activityStartAt;
    }

    public String getActivityExternalId() {
        return activityExternalId;
    }

    public void setActivityExternalId(String value) {
        activityExternalId = value;
    }

    public Instant getActivityDueAt() {
        return activityDueAt;
    }

    public void setActivityDueAt(Instant value) {
        activityDueAt = value;
    }

    public Boolean getActivityVisible() {
        return activityVisible;
    }

    public void setActivityVisible(Boolean value) {
        activityVisible = value;
    }

    public Boolean getActivityRestricted() {
        return activityRestricted;
    }

    public void setActivityRestricted(Boolean value) {
        activityRestricted = value;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public void setOccurredAt(Instant occurredAt) {
        this.occurredAt = occurredAt;
    }

    public String getEventName() {
        return eventName;
    }

    public void setEventName(String eventName) {
        this.eventName = eventName;
    }

    public String getComponent() {
        return component;
    }

    public void setComponent(String component) {
        this.component = component;
    }

    public String getEventContext() {
        return eventContext;
    }

    public void setEventContext(String eventContext) {
        this.eventContext = eventContext;
    }

    public String getRelatedUserDisplayName() {
        return relatedUserDisplayName;
    }

    public void setRelatedUserDisplayName(String relatedUserDisplayName) {
        this.relatedUserDisplayName = relatedUserDisplayName;
    }

    public String getQuestionResultsJson() {
        return questionResultsJson;
    }

    public void setQuestionResultsJson(String questionResultsJson) {
        this.questionResultsJson = questionResultsJson;
    }
}
