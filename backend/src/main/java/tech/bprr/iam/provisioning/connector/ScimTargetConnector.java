package tech.bprr.iam.provisioning.connector;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * SCIM 2.0 client (RFC 7643/7644). Users are created with the core User schema; activation uses PATCH replace
 * of {@code active}; groups are managed with PATCH add/remove on {@code members} of the Group resource whose id
 * is the entitlement's external key.
 */
public class ScimTargetConnector implements TargetConnector {

    static final MediaType SCIM = MediaType.parseMediaType("application/scim+json");
    static final String USER_SCHEMA = "urn:ietf:params:scim:schemas:core:2.0:User";
    static final String PATCH_SCHEMA = "urn:ietf:params:scim:api:messages:2.0:PatchOp";

    private final RestClient http;

    public ScimTargetConnector(RestClient http) {
        this.http = http;
    }

    @Override
    @SuppressWarnings("unchecked")
    public Optional<TargetAccount> findByUserName(String userName) {
        try {
            Map<String, Object> res = http.get().uri(u -> u.path("/Users")
                            .queryParam("filter", "userName eq \"" + userName.replace("\"", "") + "\"").build())
                    .accept(SCIM, MediaType.APPLICATION_JSON).retrieve().body(Map.class);
            List<Map<String, Object>> resources = res == null ? List.of()
                    : (List<Map<String, Object>>) res.getOrDefault("Resources", List.of());
            return resources.stream().findFirst().map(ScimTargetConnector::toAccount);
        } catch (RestClientException e) {
            throw HttpSupport.classify("SCIM", e);
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public String create(Map<String, Object> attributes, boolean active) {
        Map<String, Object> body = toScimUser(attributes);
        body.put("active", active);
        try {
            Map<String, Object> res = http.post().uri("/Users").contentType(SCIM).accept(SCIM, MediaType.APPLICATION_JSON)
                    .body(body).retrieve().body(Map.class);
            if (res == null || res.get("id") == null) {
                throw new ConnectorException("SCIM create returned no id", false);
            }
            return res.get("id").toString();
        } catch (HttpClientErrorException.Conflict e) {
            return findByUserName((String) attributes.get("userName")).map(TargetAccount::externalId)
                    .orElseThrow(() -> new ConnectorException("SCIM reported conflict but user not found", false));
        } catch (RestClientException e) {
            throw HttpSupport.classify("SCIM", e);
        }
    }

    @Override
    public void update(String externalId, Map<String, Object> attributes) {
        List<Map<String, Object>> ops = new ArrayList<>();
        toScimUser(attributes).forEach((k, v) -> {
            if (!k.equals("schemas") && !k.equals("userName")) {
                ops.add(Map.of("op", "replace", "path", k, "value", v));
            }
        });
        patch("/Users/" + externalId, ops);
    }

    @Override
    public void setActive(String externalId, boolean active) {
        patch("/Users/" + externalId, List.of(Map.of("op", "replace", "path", "active", "value", active)));
    }

    @Override
    public void delete(String externalId) {
        try {
            http.delete().uri("/Users/{id}", externalId).retrieve().toBodilessEntity();
        } catch (HttpClientErrorException.NotFound e) {
            // already gone
        } catch (RestClientException e) {
            throw HttpSupport.classify("SCIM", e);
        }
    }

    @Override
    public void addToGroup(String externalId, String groupKey) {
        patch("/Groups/" + groupKey, List.of(Map.of("op", "add", "path", "members",
                "value", List.of(Map.of("value", externalId)))));
    }

    @Override
    public void removeFromGroup(String externalId, String groupKey) {
        patch("/Groups/" + groupKey, List.of(Map.of("op", "remove", "path",
                "members[value eq \"" + externalId + "\"]")));
    }

    @Override
    @SuppressWarnings("unchecked")
    public List<TargetAccount> listAccounts(int max) {
        List<TargetAccount> out = new ArrayList<>();
        int start = 1;
        try {
            while (out.size() < max) {
                final int s = start;
                Map<String, Object> res = http.get().uri(u -> u.path("/Users").queryParam("startIndex", s)
                        .queryParam("count", 100).build()).accept(SCIM, MediaType.APPLICATION_JSON).retrieve()
                        .body(Map.class);
                List<Map<String, Object>> page = res == null ? List.of()
                        : (List<Map<String, Object>>) res.getOrDefault("Resources", List.of());
                page.forEach(r -> out.add(toAccount(r)));
                int total = res == null || res.get("totalResults") == null ? 0
                        : ((Number) res.get("totalResults")).intValue();
                start += page.size();
                if (page.isEmpty() || start > total) {
                    break;
                }
            }
            return out;
        } catch (RestClientException e) {
            throw HttpSupport.classify("SCIM", e);
        }
    }

    @Override
    public void testConnection() {
        try {
            http.get().uri("/ServiceProviderConfig").accept(SCIM, MediaType.APPLICATION_JSON).retrieve()
                    .body(new ParameterizedTypeReference<Map<String, Object>>() {
                    });
        } catch (RestClientException e) {
            throw HttpSupport.classify("SCIM", e);
        }
    }

    private void patch(String path, List<Map<String, Object>> ops) {
        if (ops.isEmpty()) {
            return;
        }
        try {
            http.patch().uri(path).contentType(SCIM).body(Map.of("schemas", List.of(PATCH_SCHEMA), "Operations", ops))
                    .retrieve().toBodilessEntity();
        } catch (RestClientException e) {
            throw HttpSupport.classify("SCIM", e);
        }
    }

    /** Maps flat attribute names (userName, givenName, familyName, displayName, email, phone, ...) to SCIM. */
    static Map<String, Object> toScimUser(Map<String, Object> a) {
        Map<String, Object> u = new LinkedHashMap<>();
        u.put("schemas", List.of(USER_SCHEMA));
        Map<String, Object> name = new LinkedHashMap<>();
        a.forEach((k, v) -> {
            if (v == null) {
                return;
            }
            switch (k) {
                case "givenName" -> name.put("givenName", v);
                case "familyName" -> name.put("familyName", v);
                case "email" -> u.put("emails", List.of(Map.of("value", v, "type", "work", "primary", true)));
                case "phone" -> u.put("phoneNumbers", List.of(Map.of("value", v, "type", "work")));
                default -> u.put(k, v);
            }
        });
        if (!name.isEmpty()) {
            u.put("name", name);
        }
        return u;
    }

    private static TargetAccount toAccount(Map<String, Object> r) {
        return new TargetAccount(String.valueOf(r.get("id")), (String) r.get("userName"),
                !Boolean.FALSE.equals(r.get("active")));
    }
}
