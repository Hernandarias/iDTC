package com.idtc.backend.integration.zotero;

import com.idtc.backend.auth.service.ActiveSessionService;
import com.idtc.backend.auth.service.SessionInvalidatedEvent;
import com.idtc.backend.integration.zotero.ZoteroDtos.Actor;
import com.idtc.backend.integration.zotero.ZoteroDtos.Collection;
import com.idtc.backend.integration.zotero.ZoteroDtos.ImportTarget;
import com.idtc.backend.integration.zotero.ZoteroDtos.Item;
import com.idtc.backend.integration.zotero.ZoteroDtos.ItemPage;
import com.idtc.backend.integration.zotero.ZoteroDtos.Library;
import com.idtc.backend.integration.zotero.ZoteroDtos.OAuthComplete;
import com.idtc.backend.integration.zotero.ZoteroDtos.OAuthStart;
import com.idtc.backend.integration.zotero.ZoteroDtos.PrepareRequest;
import com.idtc.backend.integration.zotero.ZoteroDtos.PreparedItem;
import com.idtc.backend.integration.zotero.ZoteroDtos.Selection;
import com.idtc.backend.integration.zotero.ZoteroDtos.Status;
import com.idtc.backend.shared.api.ApiException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

@Service
public class ZoteroService {

    private final ZoteroProperties properties;
    private final ZoteroHttpClient http;
    private final ActiveSessionService sessions;
    private final ResourceImporterService importers;
    private final ZoteroBibliographyMapper mapper;
    private final Map<String, Pending> pending = new ConcurrentHashMap<>();
    private final Map<Actor, Connection> connections = new ConcurrentHashMap<>();

    public ZoteroService(
        ZoteroProperties properties,
        ZoteroHttpClient http,
        ActiveSessionService sessions,
        ResourceImporterService importers,
        ZoteroBibliographyMapper mapper
    ) {
        this.properties = properties;
        this.http = http;
        this.sessions = sessions;
        this.importers = importers;
        this.mapper = mapper;
    }

    public Status status(Actor actor) {
        requireActive(actor);
        Connection connection = connections.get(actor);
        String username = null;
        if (connection != null) {
            username = connection.username;
        }
        return new Status(properties.available(), connection != null, username);
    }

    public OAuthStart start(Actor actor) {
        requireAvailable();
        requireActive(actor);
        pending.entrySet().removeIf(entry -> entry.getValue().actor.equals(actor));
        String attempt = UUID.randomUUID().toString();
        String callback = properties.callbackUrl() + "?attemptId=" + attempt;
        var result = http.oauth("request", null, null, Map.of("oauth_callback", callback));
        String token = required(result, "oauth_token");
        String secret = required(result, "oauth_token_secret");
        if (!"true".equals(result.get("oauth_callback_confirmed"))) {
            throw authFailed();
        }
        pending.put(attempt, new Pending(actor, token, secret, Instant.now().plusSeconds(600)));
        return new OAuthStart(
            attempt,
            "https://www.zotero.org/oauth/authorize?oauth_token=" +
                ZoteroHttpClient.encode(token) +
                "&name=iDTC&library_access=1&notes_access=0&write_access=0&all_groups=read"
        );
    }

    public Status complete(Actor actor, OAuthComplete request) {
        requireAvailable();
        requireActive(actor);
        Pending attempt = pending.get(request.attemptId());
        if (
            attempt == null ||
            !attempt.actor.equals(actor) ||
            !attempt.expires.isAfter(Instant.now()) ||
            !attempt.token.equals(request.oauthToken())
        ) {
            throw authFailed();
        }
        if (!pending.remove(request.attemptId(), attempt)) {
            throw authFailed();
        }
        var result = http.oauth(
            "access",
            attempt.token,
            attempt.secret,
            Map.of("oauth_verifier", request.oauthVerifier())
        );
        String key = required(result, "oauth_token");
        String userId = required(result, "userID");
        if (!userId.matches("[0-9]+")) {
            http.revoke(key);
            throw authFailed();
        }
        if (!sessions.hasActiveSession(actor.sessionId(), actor.email())) {
            http.revoke(key);
            throw authFailed();
        }
        Connection previous = connections.put(
            actor,
            new Connection(key, userId, result.getOrDefault("username", "Zotero"))
        );
        if (previous != null) {
            http.revoke(previous.key);
        }
        return status(actor);
    }

    public boolean disconnect(Actor actor) {
        pending.entrySet().removeIf(entry -> entry.getValue().actor.equals(actor));
        Connection connection = connections.remove(actor);
        return connection == null || http.revoke(connection.key);
    }

    public List<Library> libraries(Actor actor) {
        Connection connection = connection(actor);
        var result = new ArrayList<Library>();
        JsonNode privileges = http
            .get(connection.key, "/keys/" + ZoteroHttpClient.encode(connection.key), Map.of())
            .data();
        if (privileges.path("access").path("user").path("library").asBoolean(false)) {
            result.add(new Library("user", connection.userId, connection.username));
        }
        int start = 0;
        while (true) {
            var page = http.get(
                connection.key,
                "/users/" + connection.userId + "/groups",
                Map.of("limit", "100", "start", Integer.toString(start))
            );
            for (JsonNode group : page.data()) {
                String id = group.path("id").asText("");
                if (id.matches("[0-9]+")) {
                    result.add(
                        new Library("group", id, ZoteroBibliographyMapper.text(group.path("data"), "name"))
                    );
                }
            }
            start += page.data().size();
            if (page.data().size() < 100 || start >= page.total()) {
                break;
            }
        }
        return List.copyOf(result);
    }

    public List<Collection> collections(Actor actor, String type, String id) {
        Connection connection = connection(actor);
        String prefix = prefix(actor, type, id);
        var result = new ArrayList<Collection>();
        int start = 0;
        while (true) {
            var page = http.get(
                connection.key,
                prefix + "/collections",
                Map.of("limit", "100", "start", Integer.toString(start), "sort", "title")
            );
            for (JsonNode item : page.data()) {
                JsonNode data = item.path("data");
                String parent = ZoteroBibliographyMapper.text(data, "parentCollection");
                if (parent.equals("false")) {
                    parent = "";
                }
                result.add(
                    new Collection(
                        ZoteroBibliographyMapper.text(item, "key"),
                        ZoteroBibliographyMapper.text(data, "name"),
                        parent
                    )
                );
            }
            start += page.data().size();
            if (page.data().size() < 100 || start >= page.total()) {
                break;
            }
        }
        return List.copyOf(result);
    }

    public ItemPage items(Actor actor, String type, String id, String collection, String query, int start) {
        if (start < 0 || start > 1000000 || query.length() > 500) {
            throw invalidSelection();
        }
        Connection connection = connection(actor);
        String path = prefix(actor, type, id);
        if (collection != null && !collection.isBlank()) {
            if (!collection.matches("[A-Z0-9]{8}")) {
                throw invalidSelection();
            }
            path += "/collections/" + collection;
        }
        path += "/items/top";
        var parameters = new LinkedHashMap<String, String>();
        parameters.put("limit", "18");
        parameters.put("start", Integer.toString(start));
        parameters.put("sort", "title");
        parameters.put("itemType", "-attachment || note || annotation");
        if (!query.isBlank()) {
            parameters.put("q", query);
        }
        var page = http.get(connection.key, path, parameters);
        var result = new ArrayList<Item>();
        for (JsonNode item : page.data()) {
            JsonNode data = item.path("data");
            String kind = ZoteroBibliographyMapper.text(data, "itemType");
            if (List.of("attachment", "note", "annotation").contains(kind)) {
                continue;
            }
            result.add(
                new Item(
                    ZoteroBibliographyMapper.text(item, "key"),
                    ZoteroBibliographyMapper.text(data, "title"),
                    ZoteroBibliographyMapper.creators(data),
                    ZoteroBibliographyMapper.text(data, "date"),
                    kind,
                    ZoteroBibliographyMapper.link(item)
                )
            );
        }
        return new ItemPage(List.copyOf(result), page.total(), start, 18);
    }

    public List<PreparedItem> prepare(Actor actor, PrepareRequest request, String language) {
        ImportTarget target = importers.requireTarget(
            request.formKey(),
            request.formVersionId(),
            request.nodeKey(),
            language
        );
        Connection connection = connection(actor);
        if (
            request.selections() == null || request.selections().isEmpty() || request.selections().size() > 50
        ) {
            throw invalidSelection();
        }
        var keys = request.selections().stream().map(Selection::itemKey).distinct().toList();
        if (
            keys.size() != request.selections().size() ||
            keys.stream().anyMatch(key -> key == null || !key.matches("[A-Z0-9]{8}"))
        ) {
            throw invalidSelection();
        }
        String prefix = prefix(actor, request.libraryType(), request.libraryId());
        var page = http.get(
            connection.key,
            prefix + "/items",
            Map.of(
                "itemKey",
                String.join(",", keys),
                "include",
                "data,bib",
                "style",
                "apa",
                "locale",
                language,
                "limit",
                "50"
            )
        );
        var indexed = new LinkedHashMap<String, JsonNode>();
        for (JsonNode item : page.data()) {
            indexed.put(ZoteroBibliographyMapper.text(item, "key"), item);
        }
        var result = new ArrayList<PreparedItem>();
        for (Selection selection : request.selections()) {
            JsonNode item = indexed.get(selection.itemKey());
            if (item == null) {
                throw invalidSelection();
            }
            result.add(mapper.map(item, selection, target));
        }
        requireActive(actor);
        return List.copyOf(result);
    }

    private String prefix(Actor actor, String type, String id) {
        if (!List.of("user", "group").contains(type) || id == null || !id.matches("[0-9]+")) {
            throw invalidSelection();
        }
        if (
            libraries(actor)
                .stream()
                .noneMatch(library -> library.type().equals(type) && library.id().equals(id))
        ) {
            throw new ApiException(
                HttpStatus.FORBIDDEN,
                "ZOTERO_ACCESS_DENIED",
                "La biblioteca no está autorizada."
            );
        }
        if (type.equals("user")) {
            return "/users/" + id;
        }
        return "/groups/" + id;
    }

    private Connection connection(Actor actor) {
        requireAvailable();
        requireActive(actor);
        Connection connection = connections.get(actor);
        if (connection == null) {
            throw new ApiException(
                HttpStatus.CONFLICT,
                "ZOTERO_NOT_CONNECTED",
                "Conectá Zotero antes de importar."
            );
        }
        return connection;
    }

    private void requireAvailable() {
        if (!properties.available()) {
            throw new ApiException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "ZOTERO_DISABLED",
                "La integración no está configurada."
            );
        }
    }

    private void requireActive(Actor actor) {
        if (!sessions.hasActiveSession(actor.sessionId(), actor.email())) {
            forget(actor);
            throw new ApiException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "La sesión venció.");
        }
    }

    @EventListener
    public void invalidated(SessionInvalidatedEvent event) {
        connections
            .keySet()
            .stream()
            .filter(actor -> actor.sessionId().equals(event.sessionId()))
            .toList()
            .forEach(this::forget);
        pending.entrySet().removeIf(entry -> entry.getValue().actor.sessionId().equals(event.sessionId()));
    }

    @Scheduled(fixedDelay = 60000)
    public void removeExpired() {
        pending
            .entrySet()
            .removeIf(
                entry ->
                    !entry.getValue().expires.isAfter(Instant.now()) ||
                    !sessions.hasActiveSession(
                        entry.getValue().actor.sessionId(),
                        entry.getValue().actor.email()
                    )
            );
        connections
            .keySet()
            .stream()
            .filter(actor -> !sessions.hasActiveSession(actor.sessionId(), actor.email()))
            .toList()
            .forEach(this::forget);
    }

    private void forget(Actor actor) {
        Connection removed = connections.remove(actor);
        if (removed != null) {
            http.forget(removed.key);
        }
        pending.entrySet().removeIf(entry -> entry.getValue().actor.equals(actor));
    }

    private String required(Map<String, String> response, String field) {
        String value = response.get(field);
        if (value == null || value.isBlank()) {
            throw authFailed();
        }
        return value;
    }

    private ApiException authFailed() {
        return new ApiException(
            HttpStatus.BAD_REQUEST,
            "ZOTERO_AUTH_FAILED",
            "La autorización venció o no es válida."
        );
    }

    private ApiException invalidSelection() {
        return new ApiException(
            HttpStatus.BAD_REQUEST,
            "ZOTERO_INVALID_SELECTION",
            "La selección de referencias no es válida."
        );
    }

    private static final class Pending {

        final Actor actor;
        final String token;
        final String secret;
        final Instant expires;

        Pending(Actor actor, String token, String secret, Instant expires) {
            this.actor = actor;
            this.token = token;
            this.secret = secret;
            this.expires = expires;
        }
    }

    private static final class Connection {

        final String key;
        final String userId;
        final String username;

        Connection(String key, String userId, String username) {
            this.key = key;
            this.userId = userId;
            this.username = username;
        }
    }
}
