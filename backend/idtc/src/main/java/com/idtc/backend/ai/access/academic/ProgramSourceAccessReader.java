package com.idtc.backend.ai.access.academic;

import com.idtc.backend.collaboration.model.AcademicResourceType;
import com.idtc.backend.collaboration.service.AcademicAccessService;
import com.idtc.backend.program.model.Program;
import com.idtc.backend.semantic.model.Vocabulary;
import com.idtc.backend.semantic.persistence.AcademicGraphRepository;
import com.idtc.backend.shared.api.ApiException;
import com.idtc.backend.shared.model.PublicationStatus;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
public class ProgramSourceAccessReader {

    private final AcademicGraphRepository repository;
    private final AcademicAccessService access;

    public ProgramSourceAccessReader(AcademicGraphRepository repository, AcademicAccessService access) {
        this.repository = repository;
        this.access = access;
    }

    public PublicationStatus requireManagement(String programId, String teacherEmail, boolean mutation) {
        UUID id;
        try {
            id = UUID.fromString(programId);
            if (!id.toString().equals(programId)) {
                throw new IllegalArgumentException("UUID no canonico");
            }
        } catch (RuntimeException exception) {
            throw new ApiException(HttpStatus.NOT_FOUND, "PROGRAM_NOT_FOUND", "Programa no encontrado");
        }
        URI uri = URI.create(Vocabulary.DATA + "programs/" + id);
        Program program = repository
            .findProgram(uri)
            .orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "PROGRAM_NOT_FOUND", "Programa no encontrado")
            );
        var role = access.roleForEmail(
            AcademicResourceType.PROGRAM,
            uri,
            program.getOwnerEmail(),
            teacherEmail
        );
        if (role == null || !role.canEdit()) {
            throw new ApiException(
                HttpStatus.FORBIDDEN,
                "AI_SOURCE_ACCESS_DENIED",
                "No tiene permisos para administrar las fuentes de este programa"
            );
        }
        PublicationStatus status = PublicationStatus.valueOf(program.getStatus());
        if (mutation && status == PublicationStatus.ARCHIVED) {
            throw new ApiException(HttpStatus.CONFLICT, "PROGRAM_ARCHIVED", "El programa esta archivado");
        }
        return status;
    }
}
