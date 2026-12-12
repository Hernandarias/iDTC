package com.idtc.backend.development.service;

import com.idtc.backend.development.dto.DashboardStudentResponse;
import com.idtc.backend.development.dto.DevelopmentDashboardResponse;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class DashboardEvidenceMapper {

    private DashboardEvidenceMapper() {}

    public static Map<String, Object> columns() {
        return Map.of(
            "activities",
            List.of(
                "activityId",
                "status",
                "deliveryKnown",
                "delivered",
                "overdue",
                "grade",
                "maximumGrade",
                "gradePercentage",
                "occurredAt",
                "gradedAt",
                "questions"
            ),
            "weeklyActivity",
            List.of("weekStart", "activityCount", "participationCount", "socialCount")
        );
    }

    public static Map<String, Object> student(DashboardStudentResponse student, boolean includeEmail) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", student.id());
        row.put("name", student.name());
        if (includeEmail) {
            row.put("email", student.email());
        }
        row.put("groupName", student.groupName());
        row.put("deliveredActivities", student.deliveredActivities());
        row.put("pendingActivities", student.pendingActivities());
        row.put("averageGrade", student.averageGrade());
        row.put("lastActivity", student.lastActivity());
        row.put("teacherObservations", student.teacherObservations());
        row.put(
            "activities",
            student
                .activities()
                .stream()
                .map(activity ->
                    Arrays.asList(
                        activity.activityId(),
                        activity.status(),
                        activity.deliveryKnown(),
                        activity.delivered(),
                        activity.overdue(),
                        activity.grade(),
                        activity.maximumGrade(),
                        activity.gradePercentage(),
                        activity.occurredAt(),
                        activity.gradedAt(),
                        activity.questions()
                    )
                )
                .toList()
        );
        row.put(
            "weeklyActivity",
            student
                .weeklyActivity()
                .stream()
                .map(week ->
                    Arrays.asList(
                        week.weekStart(),
                        week.activityCount(),
                        week.participationCount(),
                        week.socialCount()
                    )
                )
                .toList()
        );
        return row;
    }

    public static Map<String, Object> dashboard(DevelopmentDashboardResponse dashboard) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("availability", dashboard.availability());
        result.put("updatedAt", dashboard.updatedAt());
        result.put("general", dashboard.general());
        result.put("modules", dashboard.modules());
        result.put("findings", dashboard.findings());
        result.put("studentTableColumns", columns());
        result.put(
            "students",
            dashboard
                .students()
                .stream()
                .map(student -> student(student, true))
                .toList()
        );
        result.put("activitySummaries", dashboard.activitySummaries());
        result.put("activityQuestions", dashboard.activityQuestions());
        result.put("engagement", dashboard.engagement());
        result.put("moodle", dashboard.moodle());
        return result;
    }
}
