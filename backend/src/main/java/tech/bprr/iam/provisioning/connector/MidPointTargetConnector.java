package tech.bprr.iam.provisioning.connector;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Evolveum midPoint REST connector ({@code /ws/rest}). BPRR pushes focus (user) data and role assignments;
 * midPoint's own resources, mappings and reconciliation then provision downstream systems. Group keys are
 * midPoint RoleType OIDs.
 */
public class MidPointTargetConnector implements TargetConnector {

    private final RestClient http;

    public MidPointTargetConnector(RestClient http) {
        this.http = http;
    }

    @Override
    @SuppressWarnings("unchecked")
    public Optional<TargetAccount> findByUserName(String userName) {
        Map<String, Object> query = Map.of("query", Map.of("filter", Map.of("text",
                "name = \"" + userName.replace("\"", "") + "\"")));
        try {
            Map<String, Object> res = http.post().uri("/users/search").contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON).body(query).retrieve().body(Map.class);
            return objects(res).stream().findFirst().map(MidPointTargetConnector::toAccount);
        } catch (RestClientException e) {
            throw HttpSupport.classify("midPoint", e);
        }
    }

    @Override
    public String create(Map<String, Object> attributes, boolean active) {
        Map<String, Object> user = new LinkedHashMap<>();
        attributes.forEach((k, v) -> {
            if (v != null) {
                user.put(k, v);
            }
        });
        user.put("activation", Map.of("administrativeStatus", active ? "enabled" : "disabled"));
        try {
            ResponseEntity<Void> res = http.post().uri("/users").contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("user", user)).retrieve().toBodilessEntity();
            URI location = res.getHeaders().getLocation();
            if (location == null) {
                throw new ConnectorException("midPoint did not return the new user OID", false);
            }
            String path = location.getPath();
            return path.substring(path.lastIndexOf('/') + 1);
        } catch (HttpClientErrorException.Conflict e) {
            return findByUserName(String.valueOf(attributes.get("name"))).map(TargetAccount::externalId)
                    .orElseThrow(() -> new ConnectorException("midPoint conflict but user not found", false));
        } catch (RestClientException e) {
            throw HttpSupport.classify("midPoint", e);
        }
    }

    @Override
    public void update(String oid, Map<String, Object> attributes) {
        List<Map<String, Object>> deltas = new ArrayList<>();
        attributes.forEach((k, v) -> {
            if (!k.equals("name")) {
                Map<String, Object> d = new LinkedHashMap<>();
                d.put("modificationType", "replace");
                d.put("path", k);
                if (v != null) {
                    d.put("value", v);
                }
                deltas.add(d);
            }
        });
        modify(oid, deltas);
    }

    @Override
    public void setActive(String oid, boolean active) {
        modify(oid, List.of(Map.of("modificationType", "replace", "path", "activation/administrativeStatus",
                "value", active ? "enabled" : "disabled")));
    }

    @Override
    public void delete(String oid) {
        try {
            http.delete().uri("/users/{oid}", oid).retrieve().toBodilessEntity();
        } catch (HttpClientErrorException.NotFound e) {
            // already deleted
        } catch (RestClientException e) {
            throw HttpSupport.classify("midPoint", e);
        }
    }

    @Override
    public void addToGroup(String oid, String roleOid) {
        modify(oid, List.of(Map.of("modificationType", "add", "path", "assignment",
                "value", Map.of("targetRef", Map.of("oid", roleOid, "type", "RoleType")))));
    }

    @Override
    @SuppressWarnings("unchecked")
    public void removeFromGroup(String oid, String roleOid) {
        try {
            Map<String, Object> res = http.get().uri("/users/{oid}", oid).accept(MediaType.APPLICATION_JSON).retrieve()
                    .body(Map.class);
            Map<String, Object> user = res == null ? Map.of() : (Map<String, Object>) res.getOrDefault("user", res);
            Object raw = user.get("assignment");
            List<Map<String, Object>> assignments = raw instanceof List<?> l ? (List<Map<String, Object>>) l
                    : raw instanceof Map<?, ?> m ? List.of((Map<String, Object>) m) : List.of();
            for (Map<String, Object> a : assignments) {
                Object target = a.get("targetRef");
                if (target instanceof Map<?, ?> t && roleOid.equals(t.get("oid")) && a.get("@id") != null) {
                    modify(oid, List.of(Map.of("modificationType", "delete", "path", "assignment",
                            "value", Map.of("@id", a.get("@id")))));
                }
            }
        } catch (RestClientException e) {
            throw HttpSupport.classify("midPoint", e);
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public List<TargetAccount> listAccounts(int max) {
        try {
            Map<String, Object> query = Map.of("query", Map.of("paging", Map.of("maxSize", max)));
            Map<String, Object> res = http.post().uri("/users/search").contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON).body(query).retrieve().body(Map.class);
            return objects(res).stream().map(MidPointTargetConnector::toAccount).toList();
        } catch (RestClientException e) {
            throw HttpSupport.classify("midPoint", e);
        }
    }

    @Override
    public void testConnection() {
        try {
            http.get().uri("/self").accept(MediaType.APPLICATION_JSON).retrieve().toBodilessEntity();
        } catch (RestClientException e) {
            throw HttpSupport.classify("midPoint", e);
        }
    }

    private void modify(String oid, List<Map<String, Object>> deltas) {
        if (deltas.isEmpty()) {
            return;
        }
        try {
            http.patch().uri("/users/{oid}", oid).contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("objectModification", Map.of("itemDelta", deltas))).retrieve().toBodilessEntity();
        } catch (RestClientException e) {
            throw HttpSupport.classify("midPoint", e);
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> objects(Map<String, Object> res) {
        if (res == null) {
            return List.of();
        }
        Object list = res.get("object");
        if (list instanceof Map<?, ?> wrapper) {
            list = wrapper.get("object");
        }
        if (list instanceof List<?> l) {
            return (List<Map<String, Object>>) l;
        }
        return list instanceof Map<?, ?> single ? List.of((Map<String, Object>) single) : List.of();
    }

    @SuppressWarnings("unchecked")
    private static TargetAccount toAccount(Map<String, Object> o) {
        Object activation = o.get("activation");
        boolean active = !(activation instanceof Map<?, ?> a) || !"disabled".equals(a.get("administrativeStatus"));
        return new TargetAccount(String.valueOf(o.get("oid")), String.valueOf(o.get("name")), active);
    }
}
