package com.idtc.backend.ai.access.academic;

import com.idtc.backend.ai.access.port.PlanningAccessReader;
import com.idtc.backend.auth.repository.UserRepository;
import com.idtc.backend.collaboration.model.AcademicAccessRole;
import com.idtc.backend.collaboration.model.AcademicResourceType;
import com.idtc.backend.collaboration.service.AcademicAccessService;
import com.idtc.backend.semantic.model.Vocabulary;
import com.idtc.backend.semantic.persistence.AcademicGraphRepository;
import java.net.URI;
import org.springframework.stereotype.Component;

@Component
public class AcademicPlanningAccessReader implements PlanningAccessReader {

    private final AcademicGraphRepository repository;
    private final UserRepository userRepository;
    private final AcademicAccessService access;

    public AcademicPlanningAccessReader(
        AcademicGraphRepository repository,
        UserRepository userRepository,
        AcademicAccessService access
    ) {
        this.repository = repository;
        this.userRepository = userRepository;
        this.access = access;
    }

    @Override
    public boolean programBelongsToInstitution(String programId, String institutionKey) {
        if (institutionKey == null || institutionKey.isBlank()) {
            return false;
        }
        URI programUri = resourceUri("programs", programId);
        if (programUri == null) {
            return false;
        }
        return repository
            .findProgram(programUri)
            .map(program -> program.getOwnerEmail())
            .flatMap(userRepository::findByEmailIgnoreCase)
            .map(user -> institutionKey.equalsIgnoreCase(user.getInstitution()))
            .orElse(false);
    }

    @Override
    public boolean canTeacherManageProgram(String teacherEmail, String programId) {
        if (teacherEmail == null || teacherEmail.isBlank()) {
            return false;
        }
        URI programUri = resourceUri("programs", programId);
        if (programUri == null) {
            return false;
        }
        return repository
            .findProgram(programUri)
            .map(program ->
                access.roleForEmail(
                    AcademicResourceType.PROGRAM,
                    program.getId(),
                    program.getOwnerEmail(),
                    teacherEmail
                )
            )
            .map(AcademicAccessRole::canEdit)
            .orElse(false);
    }

    @Override
    public boolean canTeacherConsultProgram(String teacherEmail, String programId) {
        URI programUri = resourceUri("programs", programId);
        if (programUri == null) {
            return false;
        }
        return repository
            .findProgram(programUri)
            .map(program ->
                access.roleForEmail(
                    AcademicResourceType.PROGRAM,
                    program.getId(),
                    program.getOwnerEmail(),
                    teacherEmail
                )
            )
            .isPresent();
    }

    @Override
    public boolean belongsToInstitution(String planningId, String institutionKey) {
        if (institutionKey == null || institutionKey.isBlank()) {
            return false;
        }
        URI planningUri = planningUri(planningId);
        if (planningUri == null) {
            return false;
        }
        return repository
            .findPlanning(planningUri)
            .map(planning -> planning.getOwnerEmail())
            .flatMap(userRepository::findByEmailIgnoreCase)
            .map(user -> institutionKey.equalsIgnoreCase(user.getInstitution()))
            .orElse(false);
    }

    @Override
    public boolean canTeacherManage(String teacherEmail, String planningId) {
        if (teacherEmail == null || teacherEmail.isBlank()) {
            return false;
        }
        URI planningUri = planningUri(planningId);
        if (planningUri == null) {
            return false;
        }
        return repository
            .findPlanning(planningUri)
            .map(planning ->
                access.roleForEmail(
                    AcademicResourceType.PLANNING,
                    planning.getId(),
                    planning.getOwnerEmail(),
                    teacherEmail
                )
            )
            .map(AcademicAccessRole::canEdit)
            .orElse(false);
    }

    @Override
    public boolean canTeacherConsult(String teacherEmail, String planningId) {
        URI planningUri = planningUri(planningId);
        if (planningUri == null) {
            return false;
        }
        return repository
            .findPlanning(planningUri)
            .map(planning ->
                access.roleForEmail(
                    AcademicResourceType.PLANNING,
                    planning.getId(),
                    planning.getOwnerEmail(),
                    teacherEmail
                )
            )
            .isPresent();
    }

    @Override
    public boolean canStudentConsult(String studentEmail, String planningId) {
        //la matricula a una planificacion todavia no esta modelada en el dominio academico
        return false;
    }

    @Override
    public boolean canTeacherConsultDevelopment(String teacherEmail, String developmentId) {
        if (teacherEmail == null || teacherEmail.isBlank()) {
            return false;
        }
        URI uri = resourceUri("developments", developmentId);
        if (uri == null) {
            return false;
        }
        return repository
            .findDevelopment(uri)
            .map(development ->
                access.roleForEmail(
                    AcademicResourceType.DEVELOPMENT,
                    development.getId(),
                    development.getOwnerEmail(),
                    teacherEmail
                )
            )
            .isPresent();
    }

    @Override
    public boolean developmentBelongsToInstitution(String developmentId, String institutionKey) {
        if (institutionKey == null || institutionKey.isBlank()) {
            return false;
        }
        URI uri = resourceUri("developments", developmentId);
        if (uri == null) {
            return false;
        }
        return repository
            .findDevelopment(uri)
            .map(development -> development.getOwnerEmail())
            .flatMap(userRepository::findByEmailIgnoreCase)
            .map(user -> institutionKey.equalsIgnoreCase(user.getInstitution()))
            .orElse(false);
    }

    private URI planningUri(String planningId) {
        return resourceUri("plannings", planningId);
    }

    private URI resourceUri(String collection, String resourceId) {
        if (resourceId == null || resourceId.isBlank()) {
            return null;
        }
        try {
            return URI.create(Vocabulary.DATA + collection + "/" + resourceId.trim());
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }
}
