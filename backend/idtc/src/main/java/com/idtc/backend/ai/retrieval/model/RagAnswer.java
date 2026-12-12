package com.idtc.backend.ai.retrieval.model;

import java.util.List;
import java.util.UUID;

public record RagAnswer(
    String answer,
    List<RagCitation> citations,
    String model,
    int evidenceCount,
    AnswerBasis basis,
    boolean refused,
    UUID promptVersionId
) {
    public RagAnswer {
        if (citations == null) {
            citations = List.of();
        } else {
            citations = List.copyOf(citations);
        }
    }

    public RagAnswer(
        String answer,
        List<RagCitation> citations,
        String model,
        int evidenceCount,
        AnswerBasis basis,
        boolean refused
    ) {
        this(answer, citations, model, evidenceCount, basis, refused, null);
    }
}
