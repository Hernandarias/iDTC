package com.idtc.backend.form.config;

import com.idtc.backend.semantic.model.Vocabulary;
import com.idtc.formmaker.spi.SystemManagedFieldContext;
import com.idtc.formmaker.spi.SystemManagedFieldProvider;
import com.idtc.formmaker.submission.dto.SemanticValueSubmission;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class IdtcSystemManagedFieldProvider implements SystemManagedFieldProvider {

    private static final Set<String> PLANNING_REVISION_FIELDS = Set.of(
        Vocabulary.BELONGS_TO_PLANNING,
        Vocabulary.REVISION_NUMBER,
        Vocabulary.REVISION_DATE,
        Vocabulary.REVISION_AUTHOR
    );

    private final Clock clock;

    public IdtcSystemManagedFieldProvider(Clock clock) {
        this.clock = clock;
    }

    @Override
    public boolean supports(SystemManagedFieldContext context) {
        String propertyIri = context.property().iri();
        if (Vocabulary.MODIFIED_AT.equals(propertyIri)) {
            return true;
        }
        if (Vocabulary.PLANNING.equals(context.contextClassIri())) {
            return Vocabulary.PLANS_PROGRAM.equals(propertyIri);
        }
        if (!Vocabulary.PLANNING_REVISION.equals(context.contextClassIri())) {
            return false;
        }
        return PLANNING_REVISION_FIELDS.contains(propertyIri);
    }

    @Override
    public Optional<List<SemanticValueSubmission>> resolve(SystemManagedFieldContext context) {
        if (!Vocabulary.MODIFIED_AT.equals(context.property().iri())) {
            return Optional.empty();
        }
        String timestamp = OffsetDateTime.now(clock).toString();
        return Optional.of(List.of(SemanticValueSubmission.ofLiteral(timestamp)));
    }
}
