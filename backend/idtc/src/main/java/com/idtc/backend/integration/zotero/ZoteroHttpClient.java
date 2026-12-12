package com.idtc.backend.integration.zotero;

import com.idtc.backend.shared.api.ApiException;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
public class ZoteroHttpClient {

    private static final String API = "https://api.zotero.org";
    private final ZoteroProperties properties;
    private final RestClient client;
    private final ObjectMapper json;
    private final Map<String, Instant> cooldowns = new ConcurrentHashMap<>();

    @Autowired
    public ZoteroHttpClient(ZoteroProperties properties, RestClient.Builder builder, ObjectMapper json) {
        this(properties, configured(builder), json);
    }

    public ZoteroHttpClient(ZoteroProperties properties, RestClient client, ObjectMapper json) {
        this.properties = properties;
        this.json = json;
        this.client = client;
    }

    private static RestClient configured(RestClient.Builder builder) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(15));
        return builder.requestFactory(factory).build();
    }

    public Map<String, String> oauth(
        String endpoint,
        String token,
        String tokenSecret,
        Map<String, String> extra
    ) {
        String url = "https://www.zotero.org/oauth/" + endpoint;
        var parameters = new TreeMap<String, String>();
        parameters.put("oauth_consumer_key", properties.clientKey());
        parameters.put("oauth_nonce", UUID.randomUUID().toString());
        parameters.put("oauth_signature_method", "HMAC-SHA1");
        parameters.put("oauth_timestamp", Long.toString(Instant.now().getEpochSecond()));
        parameters.put("oauth_version", "1.0");
        if (token != null) {
            parameters.put("oauth_token", token);
        }
        parameters.putAll(extra);
        parameters.put(
            "oauth_signature",
            signature("POST", url, parameters, properties.clientSecret(), tokenSecret)
        );
        String authorization =
            "OAuth " +
            parameters
                .entrySet()
                .stream()
                .map(entry -> encode(entry.getKey()) + "=\"" + encode(entry.getValue()) + "\"")
                .collect(Collectors.joining(", "));
        try {
            String response = client
                .post()
                .uri(url)
                .header("Authorization", authorization)
                .retrieve()
                .body(String.class);
            var values = new LinkedHashMap<String, String>();
            if (response != null) {
                for (String part : response.split("&")) {
                    String[] pair = part.split("=", 2);
                    if (pair.length == 2) {
                        values.put(decode(pair[0]), decode(pair[1]));
                    }
                }
            }
            return values;
        } catch (RestClientException | IllegalArgumentException ignored) {
            throw failure("ZOTERO_AUTH_FAILED", HttpStatus.BAD_GATEWAY);
        }
    }

    public ApiPage get(String key, String path, Map<String, String> query) {
        checkCooldown(key);
        String suffix = query
            .entrySet()
            .stream()
            .map(entry -> encode(entry.getKey()) + "=" + encode(entry.getValue()))
            .collect(Collectors.joining("&"));
        URI uri = URI.create(API + path + "?" + suffix);
        try {
            var response = client
                .get()
                .uri(uri)
                .header("Zotero-API-Version", "3")
                .header("Zotero-API-Key", key)
                .retrieve()
                .toEntity(String.class);
            rememberCooldown(key, response.getHeaders().getFirst("Backoff"));
            JsonNode body = json.readTree(response.getBody());
            int total = 0;
            String count = response.getHeaders().getFirst("Total-Results");
            if (count != null && count.matches("[0-9]+")) {
                total = Integer.parseInt(count);
            }
            return new ApiPage(body, total);
        } catch (RestClientResponseException exception) {
            if (exception.getStatusCode().value() == 403 || exception.getStatusCode().value() == 401) {
                throw failure("ZOTERO_ACCESS_DENIED", HttpStatus.FORBIDDEN);
            }
            if (exception.getStatusCode().value() == 429 || exception.getStatusCode().value() == 503) {
                String retry = null;
                if (exception.getResponseHeaders() != null) {
                    retry = exception.getResponseHeaders().getFirst("Retry-After");
                }
                if (retry == null) {
                    retry = "60";
                }
                rememberCooldown(key, retry);
                throw failure("ZOTERO_RATE_LIMITED", HttpStatus.TOO_MANY_REQUESTS);
            }
            throw failure("ZOTERO_UNAVAILABLE", HttpStatus.BAD_GATEWAY);
        } catch (RuntimeException ignored) {
            throw failure("ZOTERO_UNAVAILABLE", HttpStatus.BAD_GATEWAY);
        }
    }

    public boolean revoke(String key) {
        cooldowns.remove(key);
        try {
            client
                .delete()
                .uri(API + "/keys/" + encode(key))
                .header("Zotero-API-Key", key)
                .retrieve()
                .toBodilessEntity();
            return true;
        } catch (RestClientException ignored) {
            return false;
        }
    }

    public void forget(String key) {
        cooldowns.remove(key);
    }

    private void checkCooldown(String key) {
        Instant until = cooldowns.get(key);
        if (until != null && until.isAfter(Instant.now())) {
            throw failure("ZOTERO_RATE_LIMITED", HttpStatus.TOO_MANY_REQUESTS);
        }
        cooldowns.remove(key);
    }

    private void rememberCooldown(String key, String seconds) {
        long delay = 60;
        try {
            if (seconds != null) {
                delay = Math.max(1, Math.min(86400, Long.parseLong(seconds)));
            }
        } catch (NumberFormatException ignored) {
            delay = 60;
        }
        if (seconds != null) {
            cooldowns.put(key, Instant.now().plusSeconds(delay));
        }
    }

    public static String signature(
        String method,
        String url,
        Map<String, String> parameters,
        String clientSecret,
        String tokenSecret
    ) {
        String normalized = parameters
            .entrySet()
            .stream()
            .filter(entry -> !entry.getKey().equals("oauth_signature"))
            .map(entry -> Map.entry(encode(entry.getKey()), encode(entry.getValue())))
            .sorted(Map.Entry.<String, String>comparingByKey().thenComparing(Map.Entry.comparingByValue()))
            .map(entry -> entry.getKey() + "=" + entry.getValue())
            .collect(Collectors.joining("&"));
        String base = method + "&" + encode(url) + "&" + encode(normalized);
        String secret = encode(clientSecret) + "&";
        if (tokenSecret != null) {
            secret += encode(tokenSecret);
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA1"));
            return Base64.getEncoder().encodeToString(mac.doFinal(base.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.GeneralSecurityException exception) {
            throw new IllegalStateException("No se pudo firmar la solicitud OAuth.");
        }
    }

    public static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8)
            .replace("+", "%20")
            .replace("*", "%2A")
            .replace("%7E", "~");
    }

    private static String decode(String value) {
        return URLDecoder.decode(value, StandardCharsets.UTF_8);
    }

    private static ApiException failure(String code, HttpStatus status) {
        return new ApiException(status, code, "No se pudo completar la solicitud a Zotero.");
    }

    public record ApiPage(JsonNode data, int total) {}
}
