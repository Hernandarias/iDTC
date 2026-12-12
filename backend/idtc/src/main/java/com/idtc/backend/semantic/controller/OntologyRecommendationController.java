package com.idtc.backend.semantic.controller;

import com.idtc.formmaker.semantic.dto.OntologyRecommendationRequest;
import com.idtc.formmaker.semantic.dto.OntologyRecommendationResponse;
import com.idtc.formmaker.semantic.service.OntologyRecommendationService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("semantic-recommendations")
public class OntologyRecommendationController {

    private final OntologyRecommendationService recommendations;

    public OntologyRecommendationController(OntologyRecommendationService recommendations) {
        this.recommendations = recommendations;
    }

    @PostMapping
    public OntologyRecommendationResponse recommend(
        @Valid @RequestBody OntologyRecommendationRequest request
    ) {
        return recommendations.recommend(request);
    }
}
