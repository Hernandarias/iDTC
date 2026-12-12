package com.idtc.backend.semantic.service;

import com.idtc.backend.development.model.Development;
import com.idtc.backend.development.model.LogbookEntry;
import com.idtc.backend.planning.model.Planning;
import com.idtc.backend.planning.model.PlanningRevision;
import com.idtc.backend.program.model.Program;
import com.idtc.backend.semantic.model.ExtensibleSemanticResource;
import com.idtc.backend.semantic.model.Vocabulary;
import com.idtc.formmaker.submission.dto.SemanticResourceSubmission;
import com.idtc.formmaker.submission.dto.SemanticValueKind;
import com.idtc.formmaker.submission.dto.SemanticValueSubmission;
import java.net.URI;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class SemanticMappedPropertyAccessor {

    Set<String> properties(ExtensibleSemanticResource resource) {
        if (resource instanceof Program) {
            return Set.of(Vocabulary.NAME);
        }
        if (resource instanceof Planning) {
            return Set.of(
                Vocabulary.NAME,
                Vocabulary.YEAR,
                Vocabulary.PERIOD,
                Vocabulary.PLANS_PROGRAM,
                Vocabulary.HAS_PLANNING_REVISION
            );
        }
        if (resource instanceof PlanningRevision) {
            return Set.of(
                Vocabulary.BELONGS_TO_PLANNING,
                Vocabulary.REVISION_NUMBER,
                Vocabulary.REVISION_NAME,
                Vocabulary.DERIVES_FROM_REVISION,
                Vocabulary.ORIGINATED_BY_DEVELOPMENT,
                Vocabulary.CHANGE_RATIONALE,
                Vocabulary.REVISION_DATE,
                Vocabulary.REVISION_AUTHOR
            );
        }
        if (resource instanceof Development) {
            return Set.of(
                Vocabulary.NAME,
                Vocabulary.DEVELOPS_PLANNING,
                Vocabulary.INITIAL_PLANNING_REVISION,
                Vocabulary.USES_PLANNING_REVISION,
                Vocabulary.HAS_LOGBOOK_ENTRY
            );
        }
        return Set.of();
    }

    List<SemanticValueSubmission> read(ExtensibleSemanticResource resource, String propertyIri) {
        Object value = null;
        boolean reference = false;
        if (resource instanceof Program program && Vocabulary.NAME.equals(propertyIri)) {
            value = program.getName();
        } else if (resource instanceof Planning planning) {
            if (Vocabulary.NAME.equals(propertyIri)) {
                value = planning.getName();
            } else if (Vocabulary.YEAR.equals(propertyIri)) {
                value = planning.getYear();
            } else if (Vocabulary.PERIOD.equals(propertyIri)) {
                value = planning.getPeriod();
            } else if (Vocabulary.PLANS_PROGRAM.equals(propertyIri) && planning.getProgram() != null) {
                value = planning.getProgram().getId();
                reference = true;
            } else if (Vocabulary.HAS_PLANNING_REVISION.equals(propertyIri)) {
                return planning
                    .getRevisions()
                    .stream()
                    .filter(revision -> revision != null && revision.getId() != null)
                    .map(revision -> SemanticValueSubmission.ofReference(revision.getId().toString()))
                    .toList();
            }
        } else if (resource instanceof PlanningRevision revision) {
            if (Vocabulary.BELONGS_TO_PLANNING.equals(propertyIri)) {
                value = revision.getPlanningId();
                reference = true;
            } else if (Vocabulary.REVISION_NUMBER.equals(propertyIri)) {
                value = revision.getNumber();
            } else if (Vocabulary.REVISION_NAME.equals(propertyIri)) {
                value = revision.getName();
            } else if (Vocabulary.DERIVES_FROM_REVISION.equals(propertyIri)) {
                value = revision.getParentRevisionId();
                reference = true;
            } else if (Vocabulary.ORIGINATED_BY_DEVELOPMENT.equals(propertyIri)) {
                value = revision.getOriginDevelopmentId();
                reference = true;
            } else if (Vocabulary.CHANGE_RATIONALE.equals(propertyIri)) {
                value = revision.getRationale();
            } else if (Vocabulary.REVISION_DATE.equals(propertyIri)) {
                value = revision.getCreatedAt();
            } else if (Vocabulary.REVISION_AUTHOR.equals(propertyIri)) {
                value = revision.getCreatedBy();
            }
        } else if (resource instanceof Development development) {
            if (Vocabulary.HAS_LOGBOOK_ENTRY.equals(propertyIri)) {
                return development
                    .getLogbookEntries()
                    .stream()
                    .filter(entry -> entry != null && entry.getId() != null)
                    .sorted(
                        Comparator.comparing(
                            LogbookEntry::getDate,
                            Comparator.nullsFirst(Comparator.naturalOrder())
                        ).thenComparing(entry -> entry.getId().toString())
                    )
                    .map(this::logbookSubmission)
                    .map(SemanticValueSubmission::ofResource)
                    .toList();
            }
            if (Vocabulary.NAME.equals(propertyIri)) {
                value = development.getName();
            } else if (Vocabulary.DEVELOPS_PLANNING.equals(propertyIri)) {
                value = development.getPlanningId();
                reference = true;
            } else if (Vocabulary.INITIAL_PLANNING_REVISION.equals(propertyIri)) {
                value = development.getInitialRevisionId();
                reference = true;
            } else if (Vocabulary.USES_PLANNING_REVISION.equals(propertyIri)) {
                value = development.getCurrentRevisionId();
                reference = true;
            }
        }
        if (value == null) {
            return null;
        }
        if (reference) {
            return List.of(SemanticValueSubmission.ofReference(String.valueOf(value)));
        }
        return List.of(SemanticValueSubmission.ofLiteral(value));
    }

    private SemanticResourceSubmission logbookSubmission(LogbookEntry entry) {
        Map<String, List<SemanticValueSubmission>> properties = new LinkedHashMap<>();
        if (entry.getDate() != null) {
            properties.put(
                Vocabulary.LOGBOOK_DATE,
                List.of(SemanticValueSubmission.ofLiteral(entry.getDate()))
            );
        }
        if (entry.getDescription() != null) {
            properties.put(
                Vocabulary.DESCRIPTION,
                List.of(SemanticValueSubmission.ofLiteral(entry.getDescription()))
            );
        }
        return new SemanticResourceSubmission(entry.getId().toString(), Vocabulary.LOGBOOK_ENTRY, properties);
    }

    boolean writeLiteral(ExtensibleSemanticResource target, String propertyIri, List<Object> values) {
        Object first = null;
        if (!values.isEmpty()) {
            first = values.getFirst();
        }
        if (target instanceof Program program && Vocabulary.NAME.equals(propertyIri)) {
            program.setName(string(first));
            return true;
        }
        if (target instanceof Planning planning) {
            if (Vocabulary.NAME.equals(propertyIri)) {
                planning.setName(string(first));
                return true;
            }
            if (Vocabulary.YEAR.equals(propertyIri)) {
                planning.setYear(integer(first));
                return true;
            }
            if (Vocabulary.PERIOD.equals(propertyIri)) {
                planning.setPeriod(string(first));
                return true;
            }
        }
        if (target instanceof Development development && Vocabulary.NAME.equals(propertyIri)) {
            development.setName(string(first));
            return true;
        }
        if (target instanceof PlanningRevision revision) {
            if (Vocabulary.REVISION_NUMBER.equals(propertyIri)) {
                revision.setNumber(integer(first));
                return true;
            }
            if (Vocabulary.REVISION_NAME.equals(propertyIri)) {
                revision.setName(string(first));
                return true;
            }
            if (Vocabulary.CHANGE_RATIONALE.equals(propertyIri)) {
                revision.setRationale(string(first));
                return true;
            }
            if (Vocabulary.REVISION_DATE.equals(propertyIri)) {
                revision.setCreatedAt(string(first));
                return true;
            }
            if (Vocabulary.REVISION_AUTHOR.equals(propertyIri)) {
                revision.setCreatedBy(string(first));
                return true;
            }
        }
        return false;
    }

    boolean writeReference(
        ExtensibleSemanticResource target,
        String propertyIri,
        List<SemanticValueSubmission> values
    ) {
        URI reference = firstReference(values);
        if (target instanceof PlanningRevision revision) {
            if (Vocabulary.BELONGS_TO_PLANNING.equals(propertyIri)) {
                revision.setPlanningId(reference);
                return true;
            }
            if (Vocabulary.DERIVES_FROM_REVISION.equals(propertyIri)) {
                revision.setParentRevisionId(reference);
                return true;
            }
            if (Vocabulary.ORIGINATED_BY_DEVELOPMENT.equals(propertyIri)) {
                revision.setOriginDevelopmentId(reference);
                return true;
            }
        }
        if (target instanceof Development development) {
            if (Vocabulary.DEVELOPS_PLANNING.equals(propertyIri)) {
                development.setPlanningId(reference);
                return true;
            }
            if (Vocabulary.INITIAL_PLANNING_REVISION.equals(propertyIri)) {
                development.setInitialRevisionId(reference);
                return true;
            }
            if (Vocabulary.USES_PLANNING_REVISION.equals(propertyIri)) {
                development.setCurrentRevisionId(reference);
                return true;
            }
        }
        return false;
    }

    private URI firstReference(List<SemanticValueSubmission> values) {
        for (SemanticValueSubmission value : values) {
            if (
                value != null && value.kind() == SemanticValueKind.REFERENCE && value.referenceIri() != null
            ) {
                return URI.create(value.referenceIri());
            }
        }
        return null;
    }

    private String string(Object value) {
        if (value == null) {
            return null;
        }
        String result = String.valueOf(value).trim();
        if (result.isEmpty()) {
            return null;
        }
        return result;
    }

    private Integer integer(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.intValue();
        }
        try {
            return Integer.valueOf(String.valueOf(value));
        } catch (NumberFormatException exception) {
            return null;
        }
    }
}
