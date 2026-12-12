package com.idtc.backend.collaboration.repository;

import com.idtc.backend.collaboration.model.AcademicCollaboration;
import com.idtc.backend.collaboration.model.AcademicResourceType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AcademicCollaborationRepository extends JpaRepository<AcademicCollaboration, Long> {
    List<AcademicCollaboration> findAllByResourceTypeAndResourceIriOrderByCollaborator_LastNameAscCollaborator_FirstNameAsc(
        AcademicResourceType resourceType,
        String resourceIri
    );

    Optional<AcademicCollaboration> findByResourceTypeAndResourceIriAndCollaborator_Id(
        AcademicResourceType resourceType,
        String resourceIri,
        Long collaboratorId
    );

    Optional<AcademicCollaboration> findByResourceTypeAndResourceIriAndCollaborator_EmailIgnoreCase(
        AcademicResourceType resourceType,
        String resourceIri,
        String email
    );

    List<AcademicCollaboration> findAllByResourceTypeAndCollaborator_EmailIgnoreCase(
        AcademicResourceType resourceType,
        String email
    );
}
