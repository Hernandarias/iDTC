package com.idtc.backend.integration.zotero;

import com.idtc.backend.integration.zotero.ZoteroDtos.ImportTarget;
import com.idtc.backend.integration.zotero.ZoteroDtos.PreparedItem;
import com.idtc.backend.integration.zotero.ZoteroDtos.Selection;
import com.idtc.backend.shared.api.ApiException;
import com.idtc.formmaker.submission.dto.SemanticResourceSubmission;
import com.idtc.formmaker.submission.dto.SemanticValueSubmission;
import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import org.jsoup.Jsoup;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

@Component
public class ZoteroBibliographyMapper {

    public PreparedItem map(JsonNode item, Selection selection, ImportTarget target) {
        JsonNode data = item.path("data");
        String kind = text(data, "itemType");
        if (
            List.of("attachment", "note", "annotation").contains(kind) || data.path("deleted").asInt(0) == 1
        ) {
            throw invalid();
        }
        if (
            selection.title() == null ||
            selection.title().isBlank() ||
            !target
                .options()
                .getOrDefault("bibliographyType", List.of())
                .contains(selection.bibliographyType())
        ) {
            throw invalid();
        }
        var warnings = new ArrayList<String>();
        String authors = creators(data);
        String citation = plain(text(item, "bib"));
        if (citation.isBlank()) {
            var pieces = new ArrayList<String>();
            if (!authors.isBlank()) {
                pieces.add(authors);
            }
            if (!text(data, "date").isBlank()) {
                pieces.add(text(data, "date"));
            }
            pieces.add(selection.title().trim());
            for (String field : List.of(
                "publicationTitle",
                "publisher",
                "edition",
                "volume",
                "issue",
                "pages"
            )) {
                String value = text(data, field);
                if (!value.isBlank()) {
                    pieces.add(value);
                }
            }
            citation = String.join(". ", pieces);
            warnings.add("ZOTERO_CITATION_FALLBACK");
        }
        for (String field : List.of("DOI", "ISBN", "ISSN")) {
            String value = text(data, field);
            if (
                !value.isBlank() &&
                !citation.toLowerCase(Locale.ROOT).contains(value.toLowerCase(Locale.ROOT))
            ) {
                citation += "\n" + field + ": " + value;
            }
        }
        var values = new LinkedHashMap<String, List<SemanticValueSubmission>>();
        values.put(
            target.fields().get("title"),
            List.of(SemanticValueSubmission.ofLiteral(selection.title().trim()))
        );
        values.put(target.fields().get("comment"), List.of(SemanticValueSubmission.ofLiteral(citation)));
        values.put(
            target.fields().get("bibliographyType"),
            List.of(SemanticValueSubmission.ofLiteral(selection.bibliographyType()))
        );
        if (!authors.isBlank() && target.fields().containsKey("authors")) {
            values.put(target.fields().get("authors"), List.of(SemanticValueSubmission.ofLiteral(authors)));
        }
        String link = link(item);
        if (!link.isBlank() && target.fields().containsKey("link")) {
            values.put(target.fields().get("link"), List.of(SemanticValueSubmission.ofLiteral(link)));
        }
        return new PreparedItem(
            selection.itemKey(),
            new SemanticResourceSubmission(null, target.classIri(), values),
            warnings
        );
    }

    public static String creators(JsonNode data) {
        var names = new ArrayList<String>();
        for (JsonNode creator : data.path("creators")) {
            String name = text(creator, "name");
            if (name.isBlank()) {
                name = (text(creator, "firstName") + " " + text(creator, "lastName")).trim();
            }
            if (!name.isBlank()) {
                names.add(name);
            }
        }
        return String.join("; ", names);
    }

    public static String text(JsonNode node, String field) {
        return node.path(field).asText("").trim();
    }

    private String plain(String html) {
        var document = Jsoup.parseBodyFragment(html);
        document.select("script,style").remove();
        return document.text();
    }

    public static String link(JsonNode item) {
        JsonNode data = item.path("data");
        String doi = text(data, "DOI").replaceFirst("(?i)^(https?://(dx\\.)?doi\\.org/|doi:\\s*)", "");
        if (doi.matches("10\\.[0-9]{4,9}/\\S+")) {
            return "https://doi.org/" + ZoteroHttpClient.encode(doi).replace("%2F", "/");
        }
        for (String candidate : List.of(
            text(data, "url"),
            item.path("links").path("alternate").path("href").asText("")
        )) {
            try {
                URI uri = URI.create(candidate);
                if (
                    ("https".equals(uri.getScheme()) || "http".equals(uri.getScheme())) &&
                    uri.getHost() != null &&
                    uri.getUserInfo() == null
                ) {
                    return uri.toASCIIString();
                }
            } catch (IllegalArgumentException ignored) {
                //un enlace inválido no impide importar una referencia
            }
        }
        return "";
    }

    private ApiException invalid() {
        return new ApiException(
            HttpStatus.BAD_REQUEST,
            "ZOTERO_INVALID_SELECTION",
            "Completá el título y tipo de cada referencia."
        );
    }
}
