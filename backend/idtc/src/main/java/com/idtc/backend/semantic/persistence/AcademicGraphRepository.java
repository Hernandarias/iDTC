package com.idtc.backend.semantic.persistence;

import com.idtc.backend.development.model.Development;
import com.idtc.backend.development.model.DevelopmentStatus;
import com.idtc.backend.development.model.LogbookEntry;
import com.idtc.backend.planning.model.Planning;
import com.idtc.backend.planning.model.PlanningRevision;
import com.idtc.backend.program.model.Program;
import com.idtc.backend.semantic.model.SemanticEditableResource;
import com.idtc.backend.semantic.model.Vocabulary;
import cz.cvut.kbss.jopa.model.EntityManager;
import cz.cvut.kbss.jopa.model.EntityManagerFactory;
import cz.cvut.kbss.ontodriver.model.LangString;
import cz.cvut.kbss.ontodriver.model.Literal;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Repository;

@Repository
public class AcademicGraphRepository {

    private final EntityManagerFactory entityManagerFactory;
    private final ConcurrentHashMap<URI, Object> resourceLocks = new ConcurrentHashMap<>();

    public AcademicGraphRepository(EntityManagerFactory entityManagerFactory) {
        this.entityManagerFactory = entityManagerFactory;
    }

    public List<Program> findProgramsByOwner(String ownerEmail) {
        return findByOwner(Program.class, Vocabulary.PROGRAM, ownerEmail);
    }

    public Optional<Program> findProgram(URI id) {
        return find(Program.class, id);
    }

    public Map<URI, String> findProgramAreaNames(Collection<URI> programIds) {
        if (programIds == null || programIds.isEmpty()) {
            return Map.of();
        }
        StringBuilder values = new StringBuilder();
        for (URI programId : programIds) {
            if (programId == null) {
                continue;
            }
            String raw = programId.toString();
            if (raw.contains("<") || raw.contains(">") || raw.chars().anyMatch(Character::isWhitespace)) {
                continue;
            }
            if (!values.isEmpty()) {
                values.append(' ');
            }
            values.append('<').append(raw).append('>');
        }
        if (values.isEmpty()) {
            return Map.of();
        }
        String sparql = """
        SELECT ?program ?areaName WHERE {
          VALUES ?program { %s }
          ?program <%s> ?area .
          ?area <%s> ?areaName .
        }
        """.formatted(values, Vocabulary.HAS_AREA, Vocabulary.NAME);
        EntityManager entityManager = entityManagerFactory.createEntityManager();
        try {
            Map<URI, String> areas = new LinkedHashMap<>();
            List<?> rows = entityManager.createNativeQuery(sparql).getResultList();
            for (Object row : rows) {
                if (
                    row instanceof Object[] columns &&
                    columns.length >= 2 &&
                    columns[0] != null &&
                    columns[1] != null
                ) {
                    URI programUri = URI.create(columns[0].toString());
                    String areaName = literalText(columns[1]);
                    if (areaName != null && !areaName.isBlank()) {
                        areas.putIfAbsent(programUri, areaName);
                    }
                }
            }
            return areas;
        } finally {
            entityManager.close();
        }
    }

    private String literalText(Object value) {
        if (value instanceof Literal literal) {
            return literal.getLexicalForm();
        }
        if (value instanceof LangString langString) {
            return langString.getValue();
        }
        return String.valueOf(value);
    }

    public List<Planning> findPlanningsByOwner(String ownerEmail) {
        return findByOwner(Planning.class, Vocabulary.PLANNING, ownerEmail);
    }

    public Optional<Planning> findPlanning(URI id) {
        return find(Planning.class, id);
    }

    public Optional<PlanningRevision> findRevision(URI id) {
        return find(PlanningRevision.class, id);
    }

    public List<Development> findDevelopmentsByOwner(String ownerEmail) {
        return findByOwner(Development.class, Vocabulary.DEVELOPMENT, ownerEmail);
    }

    public Optional<Development> findDevelopment(URI id) {
        return find(Development.class, id);
    }

    public Optional<SemanticEditableResource> findSemanticResource(URI id) {
        return find(SemanticEditableResource.class, id);
    }

    public void persistProgram(Program program, Collection<SemanticEditableResource> resources) {
        write(entityManager -> {
            upsertResources(entityManager, resources);
            entityManager.persist(program);
        });
    }

    public void mergeProgram(
        Program program,
        Collection<SemanticEditableResource> resources,
        Collection<OwnedResourceRemoval> removals
    ) {
        mergeProgramAtVersion(program, contentVersion(program), resources, removals);
    }

    public long mergeProgramContent(
        Program program,
        long expectedContentVersion,
        Collection<SemanticEditableResource> resources,
        Collection<OwnedResourceRemoval> removals
    ) {
        return mergeProgramAtVersion(program, expectedContentVersion, resources, removals);
    }

    public void persistPlanning(Planning planning, Collection<SemanticEditableResource> resources) {
        write(entityManager -> {
            upsertResources(entityManager, resources);
            entityManager.persist(planning);
        });
    }

    public void mergePlanning(Planning planning) {
        mergePlanningAtVersion(planning, contentVersion(planning), List.of(), List.of());
    }

    public void mergePlanning(
        Planning planning,
        Collection<SemanticEditableResource> resources,
        Collection<OwnedResourceRemoval> removals
    ) {
        mergePlanningAtVersion(planning, contentVersion(planning), resources, removals);
    }

    public long mergePlanningContent(
        Planning planning,
        long expectedContentVersion,
        Collection<SemanticEditableResource> resources,
        Collection<OwnedResourceRemoval> removals
    ) {
        return mergePlanningAtVersion(planning, expectedContentVersion, resources, removals);
    }

    public void mergePlanningRevision(PlanningRevision revision) {
        synchronized (resourceLock(revision.getPlanningId())) {
            write(entityManager -> {
                PlanningRevision current = entityManager.find(PlanningRevision.class, revision.getId());
                if (current == null) {
                    throw new RevisionCommitException(RevisionCommitFailure.NOT_FOUND);
                }
                current.setName(revision.getName());
                entityManager.merge(current);
            });
        }
    }

    public void persistDevelopment(Development development) {
        write(entityManager -> entityManager.persist(development));
    }

    public void mergeDevelopment(Development development) {
        synchronized (resourceLock(development.getId())) {
            write(entityManager -> {
                Development current = requireDevelopment(entityManager, development.getId());
                if (DevelopmentStatus.ARCHIVED.name().equals(current.getStatus())) {
                    if (DevelopmentStatus.ARCHIVED.name().equals(development.getStatus())) {
                        return;
                    }
                    throw new RevisionCommitException(RevisionCommitFailure.ARCHIVED);
                }
                if (DevelopmentStatus.ACTIVE.name().equals(development.getStatus())) {
                    if (DevelopmentStatus.ACTIVE.name().equals(current.getStatus())) {
                        return;
                    }
                    current.setActivatedAt(development.getActivatedAt());
                }
                current.setStatus(development.getStatus());
                current.setUpdatedAt(development.getUpdatedAt());
                entityManager.merge(current);
            });
        }
    }

    public void renameDevelopment(URI developmentId, String name, String updatedAt) {
        synchronized (resourceLock(developmentId)) {
            write(entityManager -> {
                Development current = requireDevelopment(entityManager, developmentId);
                if (DevelopmentStatus.ARCHIVED.name().equals(current.getStatus())) {
                    throw new RevisionCommitException(RevisionCommitFailure.ARCHIVED);
                }
                current.setName(name);
                current.setUpdatedAt(updatedAt);
                entityManager.merge(current);
            });
        }
    }

    public void addLogbookEntry(URI developmentId, LogbookEntry entry) {
        synchronized (resourceLock(developmentId)) {
            write(entityManager -> {
                Development development = requireActiveDevelopment(entityManager, developmentId);
                entityManager.persist(entry);
                development.getLogbookEntries().add(entry);
                development.setUpdatedAt(Instant.now().toString());
                entityManager.merge(development);
            });
        }
    }

    public void updateLogbookEntry(URI developmentId, LogbookEntry entry) {
        synchronized (resourceLock(developmentId)) {
            write(entityManager -> {
                Development development = requireActiveDevelopment(entityManager, developmentId);
                LogbookEntry current = development
                    .getLogbookEntries()
                    .stream()
                    .filter(value -> entry.getId().equals(value.getId()))
                    .findFirst()
                    .orElseThrow(() -> new RevisionCommitException(RevisionCommitFailure.ENTRY_NOT_FOUND));
                current.setDate(entry.getDate());
                current.setDescription(entry.getDescription());
                entityManager.merge(current);
                development.setUpdatedAt(Instant.now().toString());
                entityManager.merge(development);
            });
        }
    }

    public void removeLogbookEntry(URI developmentId, URI entryId) {
        synchronized (resourceLock(developmentId)) {
            write(entityManager -> {
                Development development = requireActiveDevelopment(entityManager, developmentId);
                LogbookEntry entry = development
                    .getLogbookEntries()
                    .stream()
                    .filter(value -> entryId.equals(value.getId()))
                    .findFirst()
                    .orElseThrow(() -> new RevisionCommitException(RevisionCommitFailure.ENTRY_NOT_FOUND));
                development.getLogbookEntries().removeIf(value -> entryId.equals(value.getId()));
                development.setUpdatedAt(Instant.now().toString());
                entityManager.merge(development);
                entityManager.remove(entry);
            });
        }
    }

    private Object resourceLock(URI id) {
        return resourceLocks.computeIfAbsent(id, ignored -> new Object());
    }

    private Development requireDevelopment(EntityManager entityManager, URI id) {
        Development development = entityManager.find(Development.class, id);
        if (development == null) {
            throw new RevisionCommitException(RevisionCommitFailure.NOT_FOUND);
        }
        return development;
    }

    private Development requireActiveDevelopment(EntityManager entityManager, URI id) {
        Development development = requireDevelopment(entityManager, id);
        if (DevelopmentStatus.ARCHIVED.name().equals(development.getStatus())) {
            throw new RevisionCommitException(RevisionCommitFailure.ARCHIVED);
        }
        if (!DevelopmentStatus.ACTIVE.name().equals(development.getStatus())) {
            throw new RevisionCommitException(RevisionCommitFailure.NOT_ACTIVE);
        }
        return development;
    }

    public int createRevisionAtomically(
        URI planningId,
        URI developmentId,
        URI expectedRevisionId,
        PlanningRevision revision,
        Collection<SemanticEditableResource> resources,
        LogbookEntry revisionEntry
    ) {
        Object lock = resourceLocks.computeIfAbsent(planningId, ignored -> new Object());
        synchronized (lock) {
            synchronized (resourceLock(developmentId)) {
                return writeWithResult(entityManager -> {
                    Planning planning = entityManager.find(Planning.class, planningId);
                    Development development = entityManager.find(Development.class, developmentId);
                    if (planning == null || development == null) {
                        throw new RevisionCommitException(RevisionCommitFailure.NOT_FOUND);
                    }
                    if (!planningId.equals(development.getPlanningId())) {
                        throw new RevisionCommitException(RevisionCommitFailure.WRONG_PLANNING);
                    }
                    if (DevelopmentStatus.ARCHIVED.name().equals(development.getStatus())) {
                        throw new RevisionCommitException(RevisionCommitFailure.ARCHIVED);
                    }
                    if (!Objects.equals(expectedRevisionId, development.getCurrentRevisionId())) {
                        throw new RevisionCommitException(RevisionCommitFailure.STALE_REVISION);
                    }

                    int nextNumber = 1;
                    for (PlanningRevision existing : planning.getRevisions()) {
                        if (existing.getNumber() != null && existing.getNumber() >= nextNumber) {
                            nextNumber = existing.getNumber() + 1;
                        }
                    }
                    revision.setNumber(nextNumber);
                    revision.setPlanningId(planningId);
                    upsertResources(entityManager, resources);
                    entityManager.persist(revision);
                    planning.getRevisions().add(revision);
                    planning.setUpdatedAt(revision.getCreatedAt());
                    entityManager.merge(planning);
                    development.setCurrentRevisionId(revision.getId());
                    development.setUpdatedAt(revision.getCreatedAt());
                    if (DevelopmentStatus.ACTIVE.name().equals(development.getStatus())) {
                        entityManager.persist(revisionEntry);
                        development.getLogbookEntries().add(revisionEntry);
                    }
                    entityManager.merge(development);
                    return nextNumber;
                });
            }
        }
    }

    private <T> List<T> findByOwner(Class<T> type, String classIri, String ownerEmail) {
        EntityManager entityManager = entityManagerFactory.createEntityManager();
        try {
            return entityManager
                .createNativeQuery(
                    """
                    SELECT ?resource WHERE {
                      ?resource a ?type ; ?ownerProperty ?owner .
                    }
                    """,
                    type
                )
                .setParameter("type", URI.create(classIri))
                .setParameter("ownerProperty", URI.create(Vocabulary.OWNER_EMAIL))
                .setParameter("owner", ownerEmail)
                .getResultList();
        } finally {
            entityManager.close();
        }
    }

    private <T> Optional<T> find(Class<T> type, URI id) {
        EntityManager entityManager = entityManagerFactory.createEntityManager();
        try {
            return Optional.ofNullable(entityManager.find(type, id));
        } finally {
            entityManager.close();
        }
    }

    private void upsertResources(
        EntityManager entityManager,
        Collection<SemanticEditableResource> resources
    ) {
        for (SemanticEditableResource resource : resources) {
            SemanticEditableResource existing = entityManager.find(
                SemanticEditableResource.class,
                resource.getId()
            );
            if (existing == null) {
                entityManager.persist(resource);
            } else {
                entityManager.merge(resource);
            }
        }
    }

    private long mergeProgramAtVersion(
        Program program,
        long expectedContentVersion,
        Collection<SemanticEditableResource> resources,
        Collection<OwnedResourceRemoval> removals
    ) {
        Object lock = resourceLocks.computeIfAbsent(program.getId(), ignored -> new Object());
        synchronized (lock) {
            return writeWithResult(entityManager -> {
                Program current = entityManager.find(Program.class, program.getId());
                if (current == null) {
                    throw new ContentCommitException(ContentCommitFailure.NOT_FOUND);
                }
                if (contentVersion(current) != expectedContentVersion) {
                    throw new ContentCommitException(ContentCommitFailure.STALE_CONTENT);
                }
                long resultingVersion = expectedContentVersion + 1;
                program.setContentVersion(resultingVersion);
                upsertResources(entityManager, resources);
                entityManager.merge(program);
                removeOwnedResources(entityManager, removals);
                return resultingVersion;
            });
        }
    }

    private long mergePlanningAtVersion(
        Planning planning,
        long expectedContentVersion,
        Collection<SemanticEditableResource> resources,
        Collection<OwnedResourceRemoval> removals
    ) {
        Object lock = resourceLocks.computeIfAbsent(planning.getId(), ignored -> new Object());
        synchronized (lock) {
            return writeWithResult(entityManager -> {
                Planning current = entityManager.find(Planning.class, planning.getId());
                if (current == null) {
                    throw new ContentCommitException(ContentCommitFailure.NOT_FOUND);
                }
                if (contentVersion(current) != expectedContentVersion) {
                    throw new ContentCommitException(ContentCommitFailure.STALE_CONTENT);
                }
                long resultingVersion = expectedContentVersion + 1;
                planning.setContentVersion(resultingVersion);
                planning.setRevisions(current.getRevisions());
                upsertResources(entityManager, resources);
                entityManager.merge(planning);
                removeOwnedResources(entityManager, removals);
                return resultingVersion;
            });
        }
    }

    private long contentVersion(Program program) {
        if (program.getContentVersion() == null) {
            return 0L;
        } else {
            return program.getContentVersion();
        }
    }

    private long contentVersion(Planning planning) {
        if (planning.getContentVersion() == null) {
            return 0L;
        } else {
            return planning.getContentVersion();
        }
    }

    private void removeOwnedResources(
        EntityManager entityManager,
        Collection<OwnedResourceRemoval> removals
    ) {
        List<OwnedResourceRemoval> ordered = new ArrayList<>(removals);
        Collections.reverse(ordered);
        for (OwnedResourceRemoval removal : ordered) {
            Object resource = entityManager.find(removal.entityType(), removal.id());
            if (resource != null) {
                entityManager.remove(resource);
            }
        }
    }

    private void write(RepositoryAction action) {
        writeWithResult(entityManager -> {
            action.run(entityManager);
            return null;
        });
    }

    private <T> T writeWithResult(RepositoryFunction<T> action) {
        EntityManager entityManager = entityManagerFactory.createEntityManager();
        try {
            entityManager.getTransaction().begin();
            T result = action.run(entityManager);
            entityManager.getTransaction().commit();
            entityManagerFactory.getCache().evictAll();
            return result;
        } catch (RuntimeException exception) {
            if (entityManager.getTransaction().isActive()) {
                entityManager.getTransaction().rollback();
            }
            throw exception;
        } finally {
            entityManager.close();
        }
    }

    public record OwnedResourceRemoval(Class<?> entityType, URI id) {}

    public enum RevisionCommitFailure {
        NOT_FOUND,
        WRONG_PLANNING,
        STALE_REVISION,
        ARCHIVED,
        NOT_ACTIVE,
        ENTRY_NOT_FOUND,
    }

    public static final class RevisionCommitException extends RuntimeException {

        private final RevisionCommitFailure failure;

        public RevisionCommitException(RevisionCommitFailure failure) {
            this.failure = failure;
        }

        public RevisionCommitFailure failure() {
            return failure;
        }
    }

    public enum ContentCommitFailure {
        NOT_FOUND,
        STALE_CONTENT,
    }

    public static final class ContentCommitException extends RuntimeException {

        private final ContentCommitFailure failure;

        public ContentCommitException(ContentCommitFailure failure) {
            this.failure = failure;
        }

        public ContentCommitFailure failure() {
            return failure;
        }
    }

    @FunctionalInterface
    private interface RepositoryAction {
        void run(EntityManager entityManager);
    }

    @FunctionalInterface
    private interface RepositoryFunction<T> {
        T run(EntityManager entityManager);
    }
}
