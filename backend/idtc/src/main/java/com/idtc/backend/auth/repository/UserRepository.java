package com.idtc.backend.auth.repository;

import com.idtc.backend.auth.entity.User;
import com.idtc.backend.auth.entity.UserStatus;
import com.idtc.backend.collaboration.model.AcademicResourceType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface UserRepository extends JpaRepository<User, Long> {
    Optional<User> findByEmail(String email);

    Optional<User> findByEmailIgnoreCase(String email);

    boolean existsByEmailIgnoreCase(String email);

    boolean existsByEmailIgnoreCaseAndIdNot(String email, Long id);

    long countByStatusAndRole_Name(UserStatus status, String roleName);

    @Modifying
    @Query(
        """
        UPDATE User u SET u.lastLoginAt = :loginAt
        WHERE u.id = :id AND (u.lastLoginAt IS NULL OR u.lastLoginAt < :loginAt)
        """
    )
    void recordLogin(@Param("id") Long id, @Param("loginAt") Instant loginAt);

    @Query(
        """
        SELECT u
        FROM User u
        JOIN u.role r
        WHERE (:search = ''
            OR (:field IN ('ANY', 'FIRST_NAME') AND LOWER(u.firstName) LIKE CONCAT('%', :search, '%'))
            OR (:field IN ('ANY', 'LAST_NAME') AND LOWER(u.lastName) LIKE CONCAT('%', :search, '%'))
            OR (:field = 'FULL_NAME' AND LOWER(CONCAT(CONCAT(u.firstName, ' '), u.lastName))
                LIKE CONCAT('%', :search, '%'))
            OR (:field IN ('ANY', 'EMAIL') AND LOWER(u.email) LIKE CONCAT('%', :search, '%'))
            OR (:field IN ('ANY', 'DOCUMENT') AND LOWER(u.document) LIKE CONCAT('%', :search, '%'))
            OR (:field IN ('ANY', 'INSTITUTION') AND LOWER(u.institution) LIKE CONCAT('%', :search, '%')))
          AND (:role IS NULL OR r.name = :role)
          AND (:status IS NULL OR u.status = :status)
        """
    )
    Page<User> findAdminUsers(
        @Param("search") String search,
        @Param("field") String field,
        @Param("role") String role,
        @Param("status") UserStatus status,
        Pageable pageable
    );

    @Query(
        """
        SELECT u
        FROM User u
        JOIN u.role r
        WHERE u.status = com.idtc.backend.auth.entity.UserStatus.ACTIVE
          AND r.name = 'TEACHER'
          AND LOWER(u.email) <> :ownerEmail
          AND (:search = ''
            OR LOWER(u.firstName) LIKE CONCAT('%', :search, '%')
            OR LOWER(u.lastName) LIKE CONCAT('%', :search, '%')
            OR LOWER(u.email) LIKE CONCAT('%', :search, '%')
            OR LOWER(CONCAT(CONCAT(u.firstName, ' '), u.lastName)) LIKE CONCAT('%', :search, '%')
            OR LOWER(CONCAT(CONCAT(u.lastName, ' '), u.firstName)) LIKE CONCAT('%', :search, '%'))
          AND NOT EXISTS (
            SELECT collaboration.id
            FROM AcademicCollaboration collaboration
            WHERE collaboration.resourceType = :resourceType
              AND collaboration.resourceIri = :resourceIri
              AND collaboration.collaborator.id = u.id
          )
        """
    )
    Page<User> findAcademicCollaboratorCandidates(
        @Param("resourceType") AcademicResourceType resourceType,
        @Param("resourceIri") String resourceIri,
        @Param("ownerEmail") String ownerEmail,
        @Param("search") String search,
        Pageable pageable
    );

    @Query("SELECT u FROM User u WHERE LOWER(u.email) IN :emails")
    List<User> findAllByNormalizedEmails(@Param("emails") Collection<String> emails);
}
