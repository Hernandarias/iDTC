package com.idtc.backend.development.repository;

import com.idtc.backend.development.model.MoodleImportRecord;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MoodleImportRecordRepository extends JpaRepository<MoodleImportRecord, Long> {
    List<MoodleImportRecord> findByBatchIdOrderByRowNumberAscIdAsc(Long batchId);

    List<MoodleImportRecord> findByBatchIdInOrderByBatchIdAscRowNumberAscIdAsc(Collection<Long> batchIds);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from MoodleImportRecord record where record.batchId = :batchId")
    int deleteByBatchId(@Param("batchId") Long batchId);
}
