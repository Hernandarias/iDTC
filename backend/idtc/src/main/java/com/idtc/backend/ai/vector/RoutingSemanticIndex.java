package com.idtc.backend.ai.vector;

import com.idtc.backend.ai.catalog.port.ControlledSourceCatalog;
import com.idtc.backend.ai.config.AiEmbeddingProfileService;
import com.idtc.backend.ai.config.EmbeddingProfile;
import com.idtc.backend.ai.model.SemanticDocument;
import com.idtc.backend.ai.model.SemanticMatch;
import com.idtc.backend.ai.model.SemanticQuery;
import com.idtc.backend.ai.port.SemanticIndex;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

//las revisiones activas siguen disponibles mientras sus reemplazos se indexan en otro espacio de embeddings;
public class RoutingSemanticIndex implements SemanticIndex {

    private final Map<EmbeddingProfile, SemanticIndex> indexes;
    private final AiEmbeddingProfileService profiles;
    private final ControlledSourceCatalog catalog;

    public RoutingSemanticIndex(
        Map<EmbeddingProfile, SemanticIndex> indexes,
        AiEmbeddingProfileService profiles,
        ControlledSourceCatalog catalog
    ) {
        this.indexes = Map.copyOf(indexes);
        this.profiles = profiles;
        this.catalog = catalog;
        for (EmbeddingProfile profile : EmbeddingProfile.values()) {
            if (!indexes.containsKey(profile)) {
                throw new IllegalArgumentException("Falta el índice " + profile);
            }
        }
    }

    @Override
    public void upsert(List<SemanticDocument> documents) {
        indexes.get(profiles.current()).upsert(documents);
    }

    @Override
    public List<SemanticMatch> search(SemanticQuery query) {
        if (query.allowedRevisionIds().isEmpty()) {
            return indexes.get(profiles.current()).search(query);
        }
        Map<EmbeddingProfile, Set<String>> groups = new EnumMap<>(EmbeddingProfile.class);
        for (String revisionId : query.allowedRevisionIds()) {
            catalog.findRevision(revisionId).ifPresent(revision -> {
                EmbeddingProfile profile = EmbeddingProfile.forRevision(revision);
                if (profile != null) {
                    groups.computeIfAbsent(profile, ignored -> new HashSet<>()).add(revisionId);
                }
            });
        }
        List<SemanticMatch> matches = new ArrayList<>();
        groups.forEach((profile, revisions) ->
            matches.addAll(
                indexes
                    .get(profile)
                    .search(
                        new SemanticQuery(query.text(), query.topK(), query.similarityThreshold(), revisions)
                    )
            )
        );
        return matches
            .stream()
            .sorted(
                Comparator.comparingDouble((SemanticMatch match) -> {
                    if (match.score() == null) {
                        return 0;
                    } else {
                        return match.score();
                    }
                }).reversed()
            )
            .limit(query.topK())
            .toList();
    }

    @Override
    public long countByRevision(String revisionId, String revisionChecksum) {
        return indexes.get(profiles.current()).countByRevision(revisionId, revisionChecksum);
    }

    @Override
    public void deleteBySource(String sourceId) {
        indexes.values().forEach(index -> index.deleteBySource(sourceId));
    }

    @Override
    public void deleteByRevision(String revisionId) {
        indexes.values().forEach(index -> index.deleteByRevision(revisionId));
    }
}
