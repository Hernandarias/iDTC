package com.idtc.backend.ai.access.port;

public interface PlanningAccessReader {
    default boolean developmentBelongsToInstitution(String developmentId, String institutionKey) {
        return false;
    }

    default boolean canTeacherConsultDevelopment(String teacherEmail, String developmentId) {
        return false;
    }

    default boolean programBelongsToInstitution(String programId, String institutionKey) {
        return false;
    }

    default boolean canTeacherManageProgram(String teacherEmail, String programId) {
        return false;
    }

    default boolean canTeacherConsultProgram(String teacherEmail, String programId) {
        return canTeacherManageProgram(teacherEmail, programId);
    }

    boolean belongsToInstitution(String planningId, String institutionKey);

    boolean canTeacherManage(String teacherEmail, String planningId);

    default boolean canTeacherConsult(String teacherEmail, String planningId) {
        return canTeacherManage(teacherEmail, planningId);
    }

    boolean canStudentConsult(String studentEmail, String planningId);
}
