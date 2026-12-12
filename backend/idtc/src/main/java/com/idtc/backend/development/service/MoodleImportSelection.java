package com.idtc.backend.development.service;

import com.idtc.backend.development.model.MoodleImportBatch;
import com.idtc.backend.development.model.MoodleImportDatasetType;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

record MoodleImportSelection(
    List<Long> ids,
    Map<Long, MoodleImportDatasetType> types,
    Long backupId,
    Long gradebookId,
    Set<Long> activityIds,
    Instant latestAt
) {
    static MoodleImportSelection fromHistory(List<MoodleImportBatch> history) {
        MoodleImportBatch backup = null;
        MoodleImportBatch gradebook = null;
        MoodleImportBatch logs = null;
        Map<String, MoodleImportBatch> activities = new LinkedHashMap<>();
        for (MoodleImportBatch batch : history) {
            if (batch.getDatasetType() == MoodleImportDatasetType.BACKUP && backup == null) {
                backup = batch;
            } else if (batch.getDatasetType() == MoodleImportDatasetType.GRADEBOOK && gradebook == null) {
                gradebook = batch;
            } else if (batch.getDatasetType() == MoodleImportDatasetType.ACTIVITY_GRADES) {
                activities.putIfAbsent(batch.getScopeKey(), batch);
            } else if (batch.getDatasetType() == MoodleImportDatasetType.LOGS && logs == null) {
                logs = batch;
            }
        }
        List<MoodleImportBatch> selected = new ArrayList<>();
        if (backup != null) {
            selected.add(backup);
        } else {
            if (gradebook != null) {
                selected.add(gradebook);
            }
            if (logs != null) {
                selected.add(logs);
            }
            selected.addAll(activities.values());
        }
        List<Long> ids = selected.stream().map(MoodleImportBatch::getId).toList();
        Map<Long, MoodleImportDatasetType> types = new HashMap<>();
        Instant latestAt = null;
        for (MoodleImportBatch batch : selected) {
            types.put(batch.getId(), batch.getDatasetType());
            if (latestAt == null || batch.getImportedAt().isAfter(latestAt)) {
                latestAt = batch.getImportedAt();
            }
        }
        Set<Long> activityIds = new LinkedHashSet<>();
        for (MoodleImportBatch batch : activities.values()) {
            activityIds.add(batch.getId());
        }
        Long backupId = null;
        Long gradebookId = null;
        if (backup != null) {
            backupId = backup.getId();
        }
        if (gradebook != null) {
            gradebookId = gradebook.getId();
        }
        return new MoodleImportSelection(
            ids,
            Map.copyOf(types),
            backupId,
            gradebookId,
            Set.copyOf(activityIds),
            latestAt
        );
    }
}
