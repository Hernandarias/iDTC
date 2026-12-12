package com.idtc.backend.development.repository;

import com.idtc.backend.development.model.MoodleImportBatch;
import com.idtc.backend.development.model.MoodleImportDatasetType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MoodleImportBatchRepository extends JpaRepository<MoodleImportBatch, Long> {
    boolean existsByDevelopmentIdAndOwnerEmailIgnoreCaseAndDatasetTypeNot(
        String developmentId,
        String ownerEmail,
        MoodleImportDatasetType datasetType
    );

    List<MoodleImportBatch> findByDevelopmentIdAndOwnerEmailIgnoreCaseOrderByImportedAtDescIdDesc(
        String developmentId,
        String ownerEmail
    );

    Optional<MoodleImportBatch> findByIdAndDevelopmentIdAndOwnerEmailIgnoreCase(
        Long id,
        String developmentId,
        String ownerEmail
    );

    Optional<MoodleImportBatch> findFirstByDevelopmentIdAndOwnerEmailIgnoreCaseAndDatasetTypeOrderByImportedAtDescIdDesc(
        String developmentId,
        String ownerEmail,
        MoodleImportDatasetType datasetType
    );

    List<MoodleImportBatch> findByDevelopmentIdAndOwnerEmailIgnoreCaseAndDatasetTypeOrderByImportedAtDescIdDesc(
        String developmentId,
        String ownerEmail,
        MoodleImportDatasetType datasetType
    );
}
