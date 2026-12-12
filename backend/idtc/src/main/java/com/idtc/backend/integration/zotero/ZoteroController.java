package com.idtc.backend.integration.zotero;

import com.idtc.backend.auth.service.JwtService;
import com.idtc.backend.integration.zotero.ZoteroDtos.Actor;
import com.idtc.backend.integration.zotero.ZoteroDtos.Collection;
import com.idtc.backend.integration.zotero.ZoteroDtos.ImportTarget;
import com.idtc.backend.integration.zotero.ZoteroDtos.ItemPage;
import com.idtc.backend.integration.zotero.ZoteroDtos.Library;
import com.idtc.backend.integration.zotero.ZoteroDtos.OAuthComplete;
import com.idtc.backend.integration.zotero.ZoteroDtos.OAuthStart;
import com.idtc.backend.integration.zotero.ZoteroDtos.PrepareRequest;
import com.idtc.backend.integration.zotero.ZoteroDtos.PreparedItem;
import com.idtc.backend.integration.zotero.ZoteroDtos.Status;
import com.idtc.backend.shared.api.ApiException;
import com.idtc.backend.shared.util.SecurityContextUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("teacher")
public class ZoteroController {

    private final ZoteroService zotero;
    private final ResourceImporterService importers;
    private final JwtService jwt;

    public ZoteroController(ZoteroService zotero, ResourceImporterService importers, JwtService jwt) {
        this.zotero = zotero;
        this.importers = importers;
        this.jwt = jwt;
    }

    @GetMapping("/resource-importers")
    public List<ImportTarget> targets(
        @RequestParam String formKey,
        @RequestParam Long formVersionId,
        @RequestHeader(name = "Accept-Language", defaultValue = "es-UY") String language
    ) {
        return importers.targets(formKey, formVersionId, locale(language));
    }

    @GetMapping("/integrations/zotero/status")
    public Status status(HttpServletRequest request) {
        return zotero.status(actor(request));
    }

    @PostMapping("/integrations/zotero/oauth/start")
    public OAuthStart start(HttpServletRequest request) {
        return zotero.start(actor(request));
    }

    @PostMapping("/integrations/zotero/oauth/complete")
    public Status complete(HttpServletRequest request, @Valid @RequestBody OAuthComplete body) {
        return zotero.complete(actor(request), body);
    }

    @DeleteMapping("/integrations/zotero/connection")
    public Map<String, Boolean> disconnect(HttpServletRequest request) {
        return Map.of("revoked", zotero.disconnect(actor(request)));
    }

    @GetMapping("/integrations/zotero/libraries")
    public List<Library> libraries(HttpServletRequest request) {
        return zotero.libraries(actor(request));
    }

    @GetMapping("/integrations/zotero/collections")
    public List<Collection> collections(
        HttpServletRequest request,
        @RequestParam String libraryType,
        @RequestParam String libraryId
    ) {
        return zotero.collections(actor(request), libraryType, libraryId);
    }

    @GetMapping("/integrations/zotero/items")
    public ItemPage items(
        HttpServletRequest request,
        @RequestParam String libraryType,
        @RequestParam String libraryId,
        @RequestParam(defaultValue = "") String collectionKey,
        @RequestParam(name = "q", defaultValue = "") String query,
        @RequestParam(defaultValue = "0") int start
    ) {
        return zotero.items(actor(request), libraryType, libraryId, collectionKey, query, start);
    }

    @PostMapping("/integrations/zotero/prepare")
    public List<PreparedItem> prepare(
        HttpServletRequest request,
        @Valid @RequestBody PrepareRequest body,
        @RequestHeader(name = "Accept-Language", defaultValue = "es-UY") String language
    ) {
        return zotero.prepare(actor(request), body, locale(language));
    }

    private Actor actor(HttpServletRequest request) {
        String authorization = request.getHeader("Authorization");
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "Autenticación requerida.");
        }
        String token = authorization.substring(7);
        return new Actor(SecurityContextUtil.getCurrentUserEmail(), jwt.extractSessionId(token));
    }

    private String locale(String language) {
        String tag = language.split("[,;]", 2)[0].trim();
        if (!tag.matches("[a-zA-Z]{2,3}(-[a-zA-Z0-9]{2,8})*")) {
            return "en-US";
        }
        return tag;
    }
}
