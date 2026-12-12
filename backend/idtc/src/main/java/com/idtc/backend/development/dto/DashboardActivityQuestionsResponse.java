package com.idtc.backend.development.dto;

import java.util.List;

public record DashboardActivityQuestionsResponse(
    String id,
    String name,
    String type,
    int participantCount,
    List<DashboardQuestionPerformanceResponse> questions
) {
    public DashboardActivityQuestionsResponse {
        if (questions == null) {
            questions = List.of();
        } else {
            questions = List.copyOf(questions);
        }
    }
}
