package com.idtc.formmaker.submission.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.idtc.formmaker.form.dto.FormNodeDto;
import com.idtc.formmaker.form.entity.FormNodeType;
import com.idtc.formmaker.submission.dto.SemanticResourceSubmission;
import com.idtc.formmaker.submission.dto.SemanticValueSubmission;
import java.net.URI;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SemanticSubmissionTests {

    @Test
    void cloningRemapsInternalReferencesAndPreservesOriginIds() {
        String contentId = "urn:test:source:content";
        var content = new SemanticResourceSubmission(contentId, "urn:test:Content", Map.of());
        var resource = new SemanticResourceSubmission(
            "urn:test:source:resource",
            "urn:test:Resource",
            Map.of("urn:test:associated", List.of(SemanticValueSubmission.ofReference(contentId)))
        );
        var source = new SemanticResourceSubmission(
            "urn:test:source",
            "urn:test:Design",
            Map.of(
                "urn:test:contents",
                List.of(SemanticValueSubmission.ofResource(content)),
                "urn:test:resources",
                List.of(SemanticValueSubmission.ofResource(resource))
            )
        );

        var clone = new SemanticSubmissionCloner().clone(source, URI.create("urn:test:clone"));
        var clonedContent = clone.properties().get("urn:test:contents").getFirst().resource();
        var clonedResource = clone.properties().get("urn:test:resources").getFirst().resource();

        assertThat(clonedContent.id()).isNotEqualTo(contentId);
        assertThat(clonedContent.sourceId()).isEqualTo(contentId);
        assertThat(
            clonedResource.properties().get("urn:test:associated").getFirst().referenceIri()
        ).isEqualTo(clonedContent.id());
    }

    @Test
    void mergeMatchesReorderedOwnedChildrenBySourceId() {
        String relationIri = "urn:test:evaluations";
        String hiddenMark = "urn:test:internalMark";

        var sourceA = new SemanticResourceSubmission(
            "urn:test:rev:a",
            "urn:test:Evaluation",
            Map.of(
                "urn:test:name",
                List.of(SemanticValueSubmission.ofLiteral("A original")),
                hiddenMark,
                List.of(SemanticValueSubmission.ofLiteral("mark-a"))
            ),
            "urn:test:origin:a"
        );
        var sourceB = new SemanticResourceSubmission(
            "urn:test:rev:b",
            "urn:test:Evaluation",
            Map.of(
                "urn:test:name",
                List.of(SemanticValueSubmission.ofLiteral("B original")),
                hiddenMark,
                List.of(SemanticValueSubmission.ofLiteral("mark-b"))
            ),
            "urn:test:origin:b"
        );
        var submittedB = new SemanticResourceSubmission(
            "urn:test:draft:b",
            "urn:test:Evaluation",
            Map.of("urn:test:name", List.of(SemanticValueSubmission.ofLiteral("B editada"))),
            "urn:test:origin:b"
        );
        var submittedA = new SemanticResourceSubmission(
            "urn:test:draft:a",
            "urn:test:Evaluation",
            Map.of("urn:test:name", List.of(SemanticValueSubmission.ofLiteral("A editada"))),
            "urn:test:origin:a"
        );

        var source = new SemanticResourceSubmission(
            "urn:test:rev",
            "urn:test:Element",
            Map.of(
                relationIri,
                List.of(
                    SemanticValueSubmission.ofResource(sourceA),
                    SemanticValueSubmission.ofResource(sourceB)
                )
            )
        );
        var submitted = new SemanticResourceSubmission(
            "urn:test:draft",
            "urn:test:Element",
            Map.of(
                relationIri,
                List.of(
                    SemanticValueSubmission.ofResource(submittedB),
                    SemanticValueSubmission.ofResource(submittedA)
                )
            )
        );
        List<FormNodeDto> nodes = List.of(
            relation("evaluations", relationIri, List.of(relation("name", "urn:test:name", List.of())))
        );

        var merged = new SemanticSubmissionMerger().mergeForForm(source, submitted, nodes);
        var evaluations = merged
            .properties()
            .get(relationIri)
            .stream()
            .map(SemanticValueSubmission::resource)
            .toList();

        assertThat(evaluations)
            .extracting(item -> item.properties().get("urn:test:name").getFirst().literal())
            .containsExactly("B editada", "A editada");
        assertThat(evaluations)
            .extracting(item -> item.properties().get(hiddenMark).getFirst().literal())
            .containsExactly("mark-b", "mark-a");
    }

    private FormNodeDto relation(String key, String propertyIri, List<FormNodeDto> children) {
        return new FormNodeDto(
            key,
            FormNodeType.RELATION,
            propertyIri,
            null,
            null,
            Map.of(),
            Map.of(),
            null,
            null,
            null,
            false,
            false,
            false,
            null,
            children
        );
    }
}
