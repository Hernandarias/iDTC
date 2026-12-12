package com.idtc.backend.integration.zotero;

import com.idtc.formmaker.submission.dto.SemanticResourceSubmission;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;

public final class ZoteroDtos {

    private ZoteroDtos() {}

    public record Actor(String email, String sessionId) {}

    public record Status(boolean available, boolean connected, String username) {}

    public record OAuthStart(String attemptId, String authorizationUrl) {}

    public record OAuthComplete(
        @NotBlank String attemptId,
        @NotBlank String oauthToken,
        @NotBlank String oauthVerifier
    ) {}

    public record Library(String type, String id, String name) {}

    public record Collection(String key, String name, String parentKey) {}

    public record Item(
        String key,
        String title,
        String creators,
        String date,
        String itemType,
        String link
    ) {}

    public record ItemPage(List<Item> items, int total, int start, int limit) {}

    public record ImportTarget(
        String providerId,
        String nodeKey,
        String classIri,
        Map<String, String> fields,
        Map<String, List<String>> options
    ) {}

    public record Selection(
        @Pattern(regexp = "[A-Z0-9]{8}") @NotBlank String itemKey,
        @NotBlank @Size(max = 10000) String title,
        @NotBlank String bibliographyType
    ) {}

    public record PrepareRequest(
        @NotBlank String formKey,
        @NotNull Long formVersionId,
        @NotBlank String nodeKey,
        @Pattern(regexp = "user|group") @NotBlank String libraryType,
        @Pattern(regexp = "[0-9]+") @NotBlank String libraryId,
        @NotEmpty @Size(max = 50) List<@Valid Selection> selections
    ) {}

    public record PreparedItem(String itemKey, SemanticResourceSubmission resource, List<String> warnings) {}
}
