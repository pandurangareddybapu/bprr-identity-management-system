package tech.bprr.iam.scim;

import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tech.bprr.iam.authorization.AuthorizationService;
import tech.bprr.iam.authorization.AuthorizationService.AssignCommand;
import tech.bprr.iam.authorization.AuthorizationService.AssignmentSource;
import tech.bprr.iam.identity.IdentityDirectory;
import tech.bprr.iam.identity.IdentityDirectory.CreateIdentity;
import tech.bprr.iam.identity.IdentityDirectory.ProfileUpdate;
import tech.bprr.iam.identity.IdentitySummary;
import tech.bprr.iam.identity.IdentityType;
import tech.bprr.iam.identity.LifecycleStatus;
import tech.bprr.iam.shared.error.ApiException;

/** SCIM 2.0 Users and Groups endpoints. Requires the {@code scim:provision} permission (service account). */
@RestController
@RequestMapping(path = "/scim/v2", produces = {"application/scim+json", "application/json"})
@PreAuthorize("hasAuthority('scim:provision')")
@Transactional
class ScimController {

    static final String USER = "urn:ietf:params:scim:schemas:core:2.0:User";
    static final String GROUP = "urn:ietf:params:scim:schemas:core:2.0:Group";
    static final String ENTERPRISE = "urn:ietf:params:scim:schemas:extension:enterprise:2.0:User";
    static final String LIST = "urn:ietf:params:scim:api:messages:2.0:ListResponse";
    static final String ERROR = "urn:ietf:params:scim:api:messages:2.0:Error";
    private static final Pattern EQ_FILTER = Pattern.compile("^\\s*(userName|externalId|emails\\.value|displayName)"
            + "\\s+eq\\s+\"([^\"]*)\"\\s*$", Pattern.CASE_INSENSITIVE);

    private final IdentityDirectory identities;
    private final AuthorizationService authorization;
    private final ScimQueries queries;

    ScimController(IdentityDirectory identities, AuthorizationService authorization, ScimQueries queries) {
        this.identities = identities;
        this.authorization = authorization;
        this.queries = queries;
    }

    // ------------------------------------------------------------------ discovery

    @GetMapping("/ServiceProviderConfig")
    Map<String, Object> config() {
        return Map.of("schemas", List.of("urn:ietf:params:scim:schemas:core:2.0:ServiceProviderConfig"),
                "patch", Map.of("supported", true), "bulk", Map.of("supported", false, "maxOperations", 0,
                        "maxPayloadSize", 0), "filter", Map.of("supported", true, "maxResults", 200),
                "changePassword", Map.of("supported", false), "sort", Map.of("supported", false),
                "etag", Map.of("supported", false), "authenticationSchemes", List.of(Map.of("type", "oauthbearertoken",
                        "name", "OAuth Bearer Token", "description", "Client-credentials access token from Keycloak")));
    }

    @GetMapping("/ResourceTypes")
    Map<String, Object> resourceTypes() {
        return listResponse(List.of(
                Map.of("schemas", List.of("urn:ietf:params:scim:schemas:core:2.0:ResourceType"), "id", "User",
                        "name", "User", "endpoint", "/Users", "schema", USER),
                Map.of("schemas", List.of("urn:ietf:params:scim:schemas:core:2.0:ResourceType"), "id", "Group",
                        "name", "Group", "endpoint", "/Groups", "schema", GROUP)), 2, 1);
    }

    @GetMapping("/Schemas")
    Map<String, Object> schemas() {
        return listResponse(List.of(Map.of("id", USER, "name", "User"), Map.of("id", GROUP, "name", "Group")), 2, 1);
    }

    // ------------------------------------------------------------------ users

    @GetMapping("/Users")
    Map<String, Object> listUsers(@RequestParam(required = false) String filter,
                                  @RequestParam(defaultValue = "1") int startIndex,
                                  @RequestParam(defaultValue = "100") int count) {
        int size = Math.clamp(count, 0, 200);
        int start = Math.max(1, startIndex);
        if (filter != null && !filter.isBlank()) {
            Matcher m = EQ_FILTER.matcher(filter);
            if (!m.matches()) {
                throw new ScimError(HttpStatus.BAD_REQUEST, "invalidFilter", "Only 'attr eq \"value\"' is supported");
            }
            String attr = m.group(1).toLowerCase(Locale.ROOT);
            String value = m.group(2);
            Optional<IdentitySummary> found = switch (attr) {
                case "username" -> identities.findByIdentifier("USERNAME", value);
                case "externalid" -> identities.findByIdentifier("EXTERNAL_ID", value);
                case "emails.value" -> identities.findByIdentifier("EMAIL", value);
                default -> Optional.empty();
            };
            List<Map<String, Object>> res = found.filter(i -> i.status() != LifecycleStatus.MERGED)
                    .map(i -> List.of(toScim(i))).orElse(List.of());
            return listResponse(res, res.size(), 1);
        }
        Page<IdentitySummary> page = queries.page(start - 1, size);
        return listResponse(page.getContent().stream().map(this::toScim).toList(), page.getTotalElements(), start);
    }

    @GetMapping("/Users/{id}")
    Map<String, Object> getUser(@PathVariable UUID id) {
        return toScim(load(id));
    }

    @PostMapping(path = "/Users", consumes = {"application/scim+json", "application/json"})
    ResponseEntity<Map<String, Object>> createUser(@RequestBody Map<String, Object> body) {
        String userName = str(body.get("userName"));
        if (userName == null) {
            throw new ScimError(HttpStatus.BAD_REQUEST, "invalidValue", "userName is required");
        }
        if (identities.findByIdentifier("USERNAME", userName).isPresent()) {
            throw new ScimError(HttpStatus.CONFLICT, "uniqueness", "userName already exists");
        }
        Map<String, String> ids = new LinkedHashMap<>();
        if (str(body.get("externalId")) != null) {
            ids.put("EXTERNAL_ID", str(body.get("externalId")));
        }
        Map<?, ?> ent = body.get(ENTERPRISE) instanceof Map<?, ?> e ? e : Map.of();
        if (str(ent.get("employeeNumber")) != null) {
            ids.put("EMPLOYEE_NUMBER", str(ent.get("employeeNumber")));
        }
        boolean active = !Boolean.FALSE.equals(body.get("active"));
        IdentityType type = parseType(str(body.get("userType")));
        IdentitySummary created = identities.create(new CreateIdentity(type, userName, nameField(body, "givenName"),
                nameField(body, "familyName"), str(body.get("displayName")), primaryEmail(body), primaryPhone(body),
                str(body.get("locale")), str(body.get("timezone")),
                active ? LifecycleStatus.ACTIVE : LifecycleStatus.PENDING, Map.of("source", "scim"), ids));
        Map<String, Object> res = toScim(identities.require(created.id()));
        return ResponseEntity.created(URI.create("/scim/v2/Users/" + created.id())).body(res);
    }

    @PutMapping(path = "/Users/{id}", consumes = {"application/scim+json", "application/json"})
    Map<String, Object> replaceUser(@PathVariable UUID id, @RequestBody Map<String, Object> body) {
        IdentitySummary current = load(id);
        identities.updateProfile(id, new ProfileUpdate(nameField(body, "givenName"), nameField(body, "familyName"),
                str(body.get("displayName")), primaryEmail(body), primaryPhone(body), str(body.get("locale")),
                str(body.get("timezone")), null));
        if (body.containsKey("active")) {
            applyActive(current, Boolean.TRUE.equals(body.get("active")));
        }
        return toScim(identities.require(id));
    }

    @PatchMapping(path = "/Users/{id}", consumes = {"application/scim+json", "application/json"})
    @SuppressWarnings("unchecked")
    Map<String, Object> patchUser(@PathVariable UUID id, @RequestBody Map<String, Object> body) {
        IdentitySummary current = load(id);
        List<Map<String, Object>> ops = (List<Map<String, Object>>) body.getOrDefault("Operations", List.of());
        String given = null, family = null, display = null, email = null, phone = null;
        Boolean active = null;
        for (Map<String, Object> op : ops) {
            String verb = str(op.get("op")) == null ? "" : str(op.get("op")).toLowerCase(Locale.ROOT);
            if (!verb.equals("replace") && !verb.equals("add")) {
                throw new ScimError(HttpStatus.BAD_REQUEST, "invalidSyntax", "Only add/replace are supported on Users");
            }
            String path = str(op.get("path"));
            Object value = op.get("value");
            Map<String, Object> values = path == null && value instanceof Map<?, ?> m ? (Map<String, Object>) m
                    : Map.of(path == null ? "" : path, value == null ? "" : value);
            for (Map.Entry<String, Object> v : values.entrySet()) {
                switch (v.getKey()) {
                    case "active" -> active = Boolean.valueOf(String.valueOf(v.getValue()));
                    case "name.givenName" -> given = str(v.getValue());
                    case "name.familyName" -> family = str(v.getValue());
                    case "displayName" -> display = str(v.getValue());
                    case "emails[type eq \"work\"].value", "emails" -> email = v.getValue() instanceof List<?> l
                            ? primaryEmail(Map.of("emails", l)) : str(v.getValue());
                    case "phoneNumbers[type eq \"work\"].value" -> phone = str(v.getValue());
                    case "name" -> {
                        if (v.getValue() instanceof Map<?, ?> n) {
                            given = str(n.get("givenName"));
                            family = str(n.get("familyName"));
                        }
                    }
                    default -> { /* unsupported attributes are ignored per RFC 7644 3.5.2 leniency */ }
                }
            }
        }
        if (given != null || family != null || display != null || email != null || phone != null) {
            identities.updateProfile(id, new ProfileUpdate(given, family, display, email, phone, null, null, null));
        }
        if (active != null) {
            applyActive(current, active);
        }
        return toScim(identities.require(id));
    }

    @DeleteMapping("/Users/{id}")
    ResponseEntity<Void> deleteUser(@PathVariable UUID id) {
        IdentitySummary i = load(id);
        if (i.status() != LifecycleStatus.TERMINATED) {
            identities.changeStatus(id, LifecycleStatus.TERMINATED, "deprovisioned via SCIM");
        }
        return ResponseEntity.noContent().build();
    }

    // ------------------------------------------------------------------ groups (roles)

    @GetMapping("/Groups")
    Map<String, Object> listGroups() {
        List<Map<String, Object>> groups = queries.scimRoles().stream().map(r -> group(r, false)).toList();
        return listResponse(groups, groups.size(), 1);
    }

    @GetMapping("/Groups/{id}")
    Map<String, Object> getGroup(@PathVariable UUID id) {
        return group(queries.scimRole(id), true);
    }

    @PatchMapping(path = "/Groups/{id}", consumes = {"application/scim+json", "application/json"})
    @SuppressWarnings("unchecked")
    ResponseEntity<Void> patchGroup(@PathVariable UUID id, @RequestBody Map<String, Object> body) {
        AuthorizationService.RoleSummary role = queries.scimRole(id);
        for (Map<String, Object> op : (List<Map<String, Object>>) body.getOrDefault("Operations", List.of())) {
            String verb = String.valueOf(op.get("op")).toLowerCase(Locale.ROOT);
            String path = str(op.get("path"));
            if ("add".equals(verb) && "members".equals(path)) {
                for (Map<String, Object> m : (List<Map<String, Object>>) op.get("value")) {
                    UUID member = UUID.fromString(String.valueOf(m.get("value")));
                    authorization.assign(new AssignCommand(member, role.id(), null, null, AssignmentSource.SCIM,
                            "scim", null, "SCIM group membership", false));
                }
            } else if ("remove".equals(verb) && path != null && path.startsWith("members")) {
                Matcher m = Pattern.compile("members\\[value eq \"([0-9a-fA-F-]{36})\"]").matcher(path);
                List<UUID> members = new ArrayList<>();
                if (m.matches()) {
                    members.add(UUID.fromString(m.group(1)));
                } else if (op.get("value") instanceof List<?> l) {
                    l.forEach(v -> members.add(UUID.fromString(String.valueOf(((Map<String, Object>) v).get("value")))));
                }
                for (UUID member : members) {
                    authorization.activeAssignments(member).stream()
                            .filter(a -> a.roleId().equals(role.id()) && a.source() == AssignmentSource.SCIM)
                            .forEach(a -> authorization.revoke(a.id(), "SCIM group membership removed",
                                    AssignmentSource.SCIM));
                }
            } else {
                throw new ScimError(HttpStatus.BAD_REQUEST, "invalidSyntax", "Only member add/remove is supported");
            }
        }
        return ResponseEntity.noContent().build();
    }

    // ------------------------------------------------------------------ mapping

    private Map<String, Object> toScim(IdentitySummary i) {
        Map<String, Object> u = new LinkedHashMap<>();
        u.put("schemas", List.of(USER));
        u.put("id", i.id().toString());
        u.put("userName", i.username());
        u.put("displayName", i.displayName());
        Map<String, Object> name = new LinkedHashMap<>();
        if (i.givenName() != null) {
            name.put("givenName", i.givenName());
        }
        if (i.familyName() != null) {
            name.put("familyName", i.familyName());
        }
        u.put("name", name);
        if (i.email() != null) {
            u.put("emails", List.of(Map.of("value", i.email(), "type", "work", "primary", true)));
        }
        if (i.phone() != null) {
            u.put("phoneNumbers", List.of(Map.of("value", i.phone(), "type", "work")));
        }
        u.put("userType", i.type().name());
        u.put("locale", i.locale());
        u.put("active", i.status() == LifecycleStatus.ACTIVE || i.status() == LifecycleStatus.INVITED);
        u.put("meta", Map.of("resourceType", "User", "created", String.valueOf(i.createdAt()),
                "location", "/scim/v2/Users/" + i.id()));
        return u;
    }

    private Map<String, Object> group(AuthorizationService.RoleSummary r, boolean withMembers) {
        Map<String, Object> g = new LinkedHashMap<>();
        g.put("schemas", List.of(GROUP));
        g.put("id", r.id().toString());
        g.put("displayName", r.name());
        if (withMembers) {
            g.put("members", authorization.activeAssignmentsForRoles(List.of(r.id())).stream()
                    .map(a -> Map.of("value", a.identityId().toString())).distinct().toList());
        }
        g.put("meta", Map.of("resourceType", "Group", "location", "/scim/v2/Groups/" + r.id()));
        return g;
    }

    private void applyActive(IdentitySummary current, boolean active) {
        LifecycleStatus s = current.status();
        if (active && s != LifecycleStatus.ACTIVE) {
            identities.changeStatus(current.id(), LifecycleStatus.ACTIVE, "activated via SCIM");
        } else if (!active && (s == LifecycleStatus.ACTIVE || s == LifecycleStatus.INVITED)) {
            identities.changeStatus(current.id(), LifecycleStatus.DISABLED, "deactivated via SCIM");
        }
    }

    private IdentitySummary load(UUID id) {
        return identities.find(id).filter(i -> i.status() != LifecycleStatus.MERGED)
                .orElseThrow(() -> new ScimError(HttpStatus.NOT_FOUND, null, "Resource " + id + " not found"));
    }

    private static Map<String, Object> listResponse(List<Map<String, Object>> resources, long total, int start) {
        return Map.of("schemas", List.of(LIST), "totalResults", total, "startIndex", start,
                "itemsPerPage", resources.size(), "Resources", resources);
    }

    private static IdentityType parseType(String t) {
        if (t == null) {
            return IdentityType.EMPLOYEE;
        }
        try {
            return IdentityType.valueOf(t.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return IdentityType.EMPLOYEE;
        }
    }

    private static String nameField(Map<String, Object> body, String field) {
        return body.get("name") instanceof Map<?, ?> n ? str(n.get(field)) : null;
    }

    private static String primaryEmail(Map<String, Object> body) {
        if (!(body.get("emails") instanceof List<?> list) || list.isEmpty()) {
            return null;
        }
        String first = null;
        for (Object e : list) {
            if (e instanceof Map<?, ?> m) {
                if (Boolean.TRUE.equals(m.get("primary"))) {
                    return str(m.get("value"));
                }
                if (first == null) {
                    first = str(m.get("value"));
                }
            }
        }
        return first;
    }

    private static String primaryPhone(Map<String, Object> body) {
        if (body.get("phoneNumbers") instanceof List<?> l && !l.isEmpty() && l.getFirst() instanceof Map<?, ?> m) {
            return str(m.get("value"));
        }
        return null;
    }

    private static String str(Object o) {
        return o == null || String.valueOf(o).isBlank() ? null : String.valueOf(o);
    }

    // ------------------------------------------------------------------ SCIM errors

    static final class ScimError extends RuntimeException {
        final HttpStatus status;
        final String scimType;

        ScimError(HttpStatus status, String scimType, String detail) {
            super(detail);
            this.status = status;
            this.scimType = scimType;
        }
    }

    @ExceptionHandler(ScimError.class)
    ResponseEntity<Map<String, Object>> scimError(ScimError e) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("schemas", List.of(ERROR));
        body.put("status", String.valueOf(e.status.value()));
        if (e.scimType != null) {
            body.put("scimType", e.scimType);
        }
        body.put("detail", e.getMessage());
        return ResponseEntity.status(e.status).header("Content-Type", "application/scim+json").body(body);
    }

    @ExceptionHandler(ApiException.class)
    ResponseEntity<Map<String, Object>> apiError(ApiException e) {
        return scimError(new ScimError(e.status() == HttpStatus.CONFLICT ? HttpStatus.CONFLICT : e.status(),
                e.status() == HttpStatus.CONFLICT ? "uniqueness" : null, e.getMessage()));
    }
}
