package tech.bprr.iam.application.internal;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import tech.bprr.iam.shared.error.ApiException;

/**
 * Exact-match redirect URI allowlist rules (OAuth 2.0 Security BCP, RFC 9700): absolute URIs, no wildcards, no
 * fragments, HTTPS except loopback in development tenants, and private-use schemes only for native apps.
 */
public final class RedirectUriPolicy {

    private static final Set<String> LOOPBACK = Set.of("localhost", "127.0.0.1", "[::1]");
    static final int MAX_URIS = 20;

    private RedirectUriPolicy() {
    }

    public static void validateRedirects(List<String> uris, Application.Type type, boolean allowLoopback) {
        if (uris.size() > MAX_URIS) {
            throw ApiException.badRequest("too_many_redirect_uris", "At most " + MAX_URIS + " redirect URIs");
        }
        for (String raw : uris) {
            validate(raw, type, allowLoopback, "redirect URI");
        }
    }

    public static void validateOrigins(List<String> origins, boolean allowLoopback) {
        for (String raw : origins) {
            URI uri = validate(raw, Application.Type.WEB, allowLoopback, "web origin");
            if ((uri.getPath() != null && !uri.getPath().isEmpty()) || uri.getQuery() != null) {
                throw ApiException.badRequest("invalid_web_origin", "Web origin must be scheme://host[:port] only: "
                        + raw);
            }
        }
    }

    private static URI validate(String raw, Application.Type type, boolean allowLoopback, String what) {
        if (raw == null || raw.isBlank() || raw.length() > 2048) {
            throw ApiException.badRequest("invalid_uri", "Empty or oversized " + what);
        }
        if (raw.contains("*")) {
            throw ApiException.badRequest("wildcard_uri", "Wildcards are not allowed in " + what + ": " + raw);
        }
        URI uri;
        try {
            uri = new URI(raw);
        } catch (URISyntaxException e) {
            throw ApiException.badRequest("invalid_uri", "Malformed " + what + ": " + raw);
        }
        if (!uri.isAbsolute()) {
            throw ApiException.badRequest("invalid_uri", what + " must be absolute: " + raw);
        }
        if (uri.getFragment() != null) {
            throw ApiException.badRequest("invalid_uri", what + " must not contain a fragment: " + raw);
        }
        if (uri.getUserInfo() != null) {
            throw ApiException.badRequest("invalid_uri", what + " must not contain credentials: " + raw);
        }
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        String host = uri.getHost() == null ? null : uri.getHost().toLowerCase(Locale.ROOT);
        switch (scheme) {
            case "https" -> {
                if (host == null) {
                    throw ApiException.badRequest("invalid_uri", what + " requires a host: " + raw);
                }
            }
            case "http" -> {
                if (host == null || !LOOPBACK.contains(host) || !allowLoopback) {
                    throw ApiException.badRequest("insecure_uri", "Plain HTTP is only allowed for loopback in tenants"
                            + " that permit it: " + raw);
                }
            }
            default -> {
                if (type != Application.Type.NATIVE || !scheme.contains(".")) {
                    throw ApiException.badRequest("invalid_scheme", "Custom schemes must be reverse-domain names and"
                            + " are only allowed for native apps: " + raw);
                }
            }
        }
        return uri;
    }
}
