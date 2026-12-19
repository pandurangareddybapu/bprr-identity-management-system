package tech.bprr.iam.identity.internal;

import jakarta.persistence.criteria.Predicate;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tech.bprr.iam.audit.AuditEntry;
import tech.bprr.iam.audit.AuditLog;
import tech.bprr.iam.identity.IdentityDirectory;
import tech.bprr.iam.identity.IdentityEvents.IdentityCreated;
import tech.bprr.iam.identity.IdentityEvents.IdentityStatusChanged;
import tech.bprr.iam.identity.IdentityEvents.IdentityUpdated;
import tech.bprr.iam.identity.IdentitySummary;
import tech.bprr.iam.identity.IdentityType;
import tech.bprr.iam.identity.LifecycleStatus;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.persistence.Normalizer;
import tech.bprr.iam.shared.tenant.TenantContext;
import tech.bprr.iam.shared.tenant.TenantRegistry;

@Service
@Transactional
public class IdentityService implements IdentityDirectory {

    private static final java.util.regex.Pattern USERNAME = java.util.regex.Pattern.compile(
            "^[a-z0-9][a-z0-9._@+-]{1,254}$");

    private final IdentityRepository identities;
    private final IdentifierRepository identifiers;
    private final RelationshipRepository relationships;
    private final StatusHistory history;
    private final AuditLog audit;
    private final ApplicationEventPublisher events;
    private final TenantRegistry tenants;

    IdentityService(IdentityRepository identities, IdentifierRepository identifiers,
                    RelationshipRepository relationships, StatusHistory history, AuditLog audit,
                    ApplicationEventPublisher events, TenantRegistry tenants) {
        this.identities = identities;
        this.identifiers = identifiers;
        this.relationships = relationships;
        this.history = history;
        this.audit = audit;
        this.events = events;
        this.tenants = tenants;
    }

    // ----------------------------------------------------------------- queries

    @Override
    @Transactional(readOnly = true)
    public Optional<IdentitySummary> find(UUID identityId) {
        return identities.findById(identityId).map(Identity::toSummary);
    }

    @Override
    @Transactional(readOnly = true)
    public IdentitySummary require(UUID identityId) {
        return load(identityId).toSummary();
    }

    @Override
    @Transactional(readOnly = true)
    public List<IdentitySummary> findAll(Collection<UUID> ids) {
        return ids.isEmpty() ? List.of() : identities.findByIdIn(ids).stream().map(Identity::toSummary).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<IdentitySummary> findBySubject(String externalSubject) {
        return identities.findByExternalSubject(externalSubject).map(Identity::toSummary);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<IdentitySummary> findByIdentifier(String type, String value) {
        if (type.equals("USERNAME")) {
            return identities.findByUsername(value.trim().toLowerCase(Locale.ROOT)).map(Identity::toSummary);
        }
        return identifiers.findByTypeAndNormalizedValue(type, Normalizer.identifier(type, value))
                .flatMap(i -> identities.findById(i.getIdentityId())).map(Identity::toSummary);
    }

    @Transactional(readOnly = true)
    public Page<Identity> search(String q, IdentityType type, LifecycleStatus status, Pageable pageable) {
        Specification<Identity> spec = (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            if (q != null && !q.isBlank()) {
                String like = "%" + q.trim().toLowerCase(Locale.ROOT).replace("%", "\\%").replace("_", "\\_") + "%";
                p.add(cb.or(cb.like(cb.lower(root.get("username")), like, '\\'),
                        cb.like(cb.lower(root.get("displayName")), like, '\\'),
                        cb.like(cb.lower(root.get("email")), like, '\\')));
            }
            if (type != null) {
                p.add(cb.equal(root.get("type"), type));
            }
            if (status != null) {
                p.add(cb.equal(root.get("status"), status));
            } else {
                p.add(cb.notEqual(root.get("status"), LifecycleStatus.MERGED));
            }
            return cb.and(p.toArray(Predicate[]::new));
        };
        return identities.findAll(spec, pageable);
    }

    @Transactional(readOnly = true)
    public Identity get(UUID id) {
        return load(id);
    }

    @Transactional(readOnly = true)
    public List<IdentityIdentifier> identifiersOf(UUID identityId) {
        load(identityId);
        return identifiers.findByIdentityIdOrderByCreatedAt(identityId);
    }

    @Transactional(readOnly = true)
    public List<IdentityRelationship> relationshipsOf(UUID identityId) {
        load(identityId);
        return relationships.findInvolving(identityId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<UUID> activeIdentityIds() {
        return identities.findActiveIds();
    }

    @Override
    @Transactional(readOnly = true)
    public List<IdentitySummary> dormantSince(Instant before) {
        return identities.findDormant(before).stream().map(Identity::toSummary).toList();
    }

    // ----------------------------------------------------------------- commands

    @Override
    public IdentitySummary create(CreateIdentity c) {
        if (c.type() == null || c.username() == null) {
            throw ApiException.badRequest("invalid_identity", "type and username are required");
        }
        String username = c.username().trim().toLowerCase(Locale.ROOT);
        if (!USERNAME.matcher(username).matches()) {
            throw ApiException.badRequest("invalid_username",
                    "Username must be 2-255 chars of lowercase letters, digits and . _ @ + -");
        }
        if (identities.existsByUsername(username)) {
            throw ApiException.conflict("username_taken", "Username is already in use in this tenant");
        }
        enforceQuota();
        LifecycleStatus initial = c.initialStatus() == null ? LifecycleStatus.PENDING : c.initialStatus();
        if (initial != LifecycleStatus.PENDING && initial != LifecycleStatus.ACTIVE) {
            throw ApiException.badRequest("invalid_status", "Identities start as PENDING or ACTIVE");
        }
        Identity identity = new Identity(c.type(), username, initial);
        identity.profile(c.givenName(), c.familyName(), c.displayName(), c.email(), c.phone(), c.locale(),
                c.timezone());
        identity.setAttributes(c.attributes());
        identities.saveAndFlush(identity); // history and identifiers reference the row via FK

        Map<String, String> ids = new LinkedHashMap<>();
        if (identity.getEmail() != null) {
            ids.put("EMAIL", identity.getEmail());
        }
        if (identity.getPhone() != null) {
            ids.put("PHONE", identity.getPhone());
        }
        if (c.identifiers() != null) {
            ids.putAll(c.identifiers());
        }
        ids.forEach((type, value) -> addIdentifierInternal(identity.getId(), type, value,
                type.equals("EMAIL") || type.equals("PHONE")));
        history.append(identity.getId(), null, initial, "created");
        audit.record(AuditEntry.of("identity.created", "identity", identity.getId()).subject(identity.getId())
                .detail("type", c.type()).detail("username", username).detail("status", initial).build());
        events.publishEvent(new IdentityCreated(identity.getTenantId(), identity.getId(), identity.getType(), username,
                initial));
        return identity.toSummary();
    }

    @Override
    public void updateProfile(UUID identityId, ProfileUpdate u) {
        Identity identity = loadMutable(identityId);
        Map<String, Object> before = snapshot(identity);
        String oldEmail = identity.getEmail();
        String oldPhone = identity.getPhone();
        identity.profile(coalesce(u.givenName(), identity.getGivenName()),
                coalesce(u.familyName(), identity.getFamilyName()), coalesce(u.displayName(), null),
                u.email() != null ? u.email() : identity.getEmail(), u.phone() != null ? u.phone() : identity.getPhone(),
                coalesce(u.locale(), identity.getLocale()), coalesce(u.timezone(), identity.getTimezone()));
        if (u.attributes() != null) {
            Map<String, Object> merged = new HashMap<>(identity.getAttributes());
            merged.putAll(u.attributes());
            merged.values().removeIf(java.util.Objects::isNull);
            identity.setAttributes(merged);
        }
        syncContactIdentifier(identityId, "EMAIL", oldEmail, identity.getEmail());
        syncContactIdentifier(identityId, "PHONE", oldPhone, identity.getPhone());
        Map<String, Object> after = snapshot(identity);
        Set<String> changed = new LinkedHashSet<>();
        AuditEntry.Builder entry = AuditEntry.of("identity.profile_updated", "identity", identityId).subject(identityId);
        before.forEach((k, v) -> {
            if (!java.util.Objects.equals(v, after.get(k))) {
                changed.add(k);
                entry.change(k, v, after.get(k));
            }
        });
        if (changed.isEmpty()) {
            return;
        }
        audit.record(entry.build());
        events.publishEvent(new IdentityUpdated(identity.getTenantId(), identityId, changed));
    }

    @Override
    public void changeStatus(UUID identityId, LifecycleStatus target, String reason) {
        Identity identity = load(identityId);
        if (target == LifecycleStatus.MERGED) {
            throw ApiException.rule("invalid_transition", "Use the merge operation");
        }
        LifecycleStatus previous = identity.transitionTo(target);
        history.append(identityId, previous, target, reason);
        audit.record(AuditEntry.of("identity.status_changed", "identity", identityId).subject(identityId)
                .change("status", previous, target).reason(reason).build());
        events.publishEvent(new IdentityStatusChanged(identity.getTenantId(), identityId, previous, target, reason));
    }

    @Override
    public void setManager(UUID identityId, UUID managerId) {
        load(identityId);
        if (managerId != null) {
            if (managerId.equals(identityId)) {
                throw ApiException.rule("invalid_manager", "An identity cannot manage itself");
            }
            load(managerId);
            if (reportsTo(managerId, identityId)) {
                throw ApiException.rule("manager_cycle", "Manager assignment would create a reporting cycle");
            }
        }
        Instant now = Instant.now();
        UUID previous = null;
        for (IdentityRelationship r : relationships.findByFromIdentityIdAndType(identityId,
                IdentityRelationship.Type.MANAGER)) {
            if (r.activeAt(now)) {
                if (r.getToIdentityId().equals(managerId)) {
                    return;
                }
                previous = r.getToIdentityId();
                r.end(now);
            }
        }
        if (managerId != null) {
            relationships.save(new IdentityRelationship(identityId, managerId, IdentityRelationship.Type.MANAGER, now,
                    null));
        }
        audit.record(AuditEntry.of("identity.manager_changed", "identity", identityId).subject(identityId)
                .change("manager", previous, managerId).build());
        events.publishEvent(new IdentityUpdated(TenantContext.require(), identityId, Set.of("manager")));
    }

    private boolean reportsTo(UUID candidate, UUID target) {
        Set<UUID> seen = new java.util.HashSet<>();
        Optional<UUID> cursor = managerOf(candidate);
        while (cursor.isPresent() && seen.add(cursor.get())) {
            if (cursor.get().equals(target)) {
                return true;
            }
            cursor = managerOf(cursor.get());
        }
        return false;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<UUID> managerOf(UUID identityId) {
        Instant now = Instant.now();
        return relationships.findByFromIdentityIdAndType(identityId, IdentityRelationship.Type.MANAGER).stream()
                .filter(r -> r.activeAt(now)).map(IdentityRelationship::getToIdentityId).findFirst();
    }

    public IdentityRelationship addRelationship(UUID from, UUID to, IdentityRelationship.Type type, Instant validFrom,
                                                Instant validUntil) {
        if (type == IdentityRelationship.Type.MANAGER) {
            setManager(from, to);
            return relationships.findByFromIdentityIdAndType(from, type).stream().filter(r -> r.activeAt(Instant.now()))
                    .findFirst().orElseThrow();
        }
        load(from);
        load(to);
        IdentityRelationship r = relationships.save(new IdentityRelationship(from, to, type, validFrom, validUntil));
        audit.record(AuditEntry.of("identity.relationship_added", "identity_relationship", r.getId()).subject(from)
                .detail("type", type).detail("to", to).detail("validUntil", validUntil).build());
        return r;
    }

    public void endRelationship(UUID identityId, UUID relationshipId) {
        IdentityRelationship r = relationships.findById(relationshipId)
                .filter(x -> x.getFromIdentityId().equals(identityId) || x.getToIdentityId().equals(identityId))
                .orElseThrow(() -> ApiException.notFound("Relationship", relationshipId));
        r.end(Instant.now());
        audit.record(AuditEntry.of("identity.relationship_ended", "identity_relationship", relationshipId)
                .subject(identityId).build());
    }

    public IdentityIdentifier addIdentifier(UUID identityId, String type, String value) {
        loadMutable(identityId);
        IdentityIdentifier id = addIdentifierInternal(identityId, type, value, false);
        audit.record(AuditEntry.of("identity.identifier_added", "identity", identityId).subject(identityId)
                .detail("identifierType", type).build());
        return id;
    }

    public void removeIdentifier(UUID identityId, UUID identifierId) {
        IdentityIdentifier id = identifiers.findByIdAndIdentityId(identifierId, identityId)
                .orElseThrow(() -> ApiException.notFound("Identifier", identifierId));
        if (id.isPrimary()) {
            throw ApiException.rule("primary_identifier", "Primary identifiers change through the profile");
        }
        identifiers.delete(id);
        audit.record(AuditEntry.of("identity.identifier_removed", "identity", identityId).subject(identityId)
                .detail("identifierType", id.getType()).build());
    }

    public void verifyIdentifier(UUID identityId, UUID identifierId) {
        IdentityIdentifier id = identifiers.findByIdAndIdentityId(identifierId, identityId)
                .orElseThrow(() -> ApiException.notFound("Identifier", identifierId));
        id.verify();
        if (id.getType().equals("EMAIL") && id.isPrimary()) {
            Identity identity = load(identityId);
            if (identity.getVerificationState() == Identity.VerificationState.UNVERIFIED) {
                identity.setVerificationState(Identity.VerificationState.EMAIL_VERIFIED);
            }
        }
        audit.record(AuditEntry.of("identity.identifier_verified", "identity", identityId).subject(identityId)
                .detail("identifierType", id.getType()).build());
    }

    public void setVerificationState(UUID identityId, Identity.VerificationState state) {
        Identity identity = loadMutable(identityId);
        Identity.VerificationState before = identity.getVerificationState();
        identity.setVerificationState(state);
        audit.record(AuditEntry.of("identity.verification_changed", "identity", identityId).subject(identityId)
                .change("verificationState", before, state).build());
    }

    @Override
    public void recordAuthentication(UUID identityId, Instant at) {
        identities.findById(identityId).ifPresent(i -> {
            if (i.getLastAuthenticatedAt() == null || i.getLastAuthenticatedAt().isBefore(at)) {
                i.setLastAuthenticatedAt(at);
            }
        });
    }

    @Override
    public void setMfaEnrolled(UUID identityId, boolean enrolled) {
        identities.findById(identityId).ifPresent(i -> i.setMfaEnrolled(enrolled));
    }

    @Override
    public void setPrivileged(UUID identityId, boolean privileged) {
        Identity identity = load(identityId);
        if (identity.isPrivileged() != privileged) {
            identity.setPrivileged(privileged);
            audit.record(AuditEntry.of("identity.privileged_flag_changed", "identity", identityId).subject(identityId)
                    .change("privileged", !privileged, privileged).build());
        }
    }

    @Override
    public void linkExternalSubject(UUID identityId, String subject) {
        Identity identity = load(identityId);
        if (subject.equals(identity.getExternalSubject())) {
            return;
        }
        identities.findByExternalSubject(subject).filter(other -> !other.getId().equals(identityId)).ifPresent(o -> {
            throw ApiException.conflict("subject_linked", "Account is already linked to another identity");
        });
        identity.setExternalSubject(subject);
    }

    @Override
    public IdentitySummary linkOrCreateFromToken(String subject, String username, String email, String givenName,
                                                 String familyName, IdentityType defaultType) {
        Optional<Identity> bySubject = identities.findByExternalSubject(subject);
        if (bySubject.isPresent()) {
            return bySubject.get().toSummary();
        }
        // Link to a pre-registered identity only through a unique, matching email identifier without a subject.
        if (email != null) {
            Optional<Identity> byEmail = identifiers.findByTypeAndNormalizedValue("EMAIL", Normalizer.email(email))
                    .flatMap(i -> identities.findById(i.getIdentityId()))
                    .filter(i -> i.getExternalSubject() == null);
            if (byEmail.isPresent()) {
                byEmail.get().setExternalSubject(subject);
                audit.record(AuditEntry.of("identity.account_linked", "identity", byEmail.get().getId())
                        .subject(byEmail.get().getId()).detail("method", "email_match").build());
                return byEmail.get().toSummary();
            }
        }
        String candidate = username == null ? subject : username.toLowerCase(Locale.ROOT);
        if (!USERNAME.matcher(candidate).matches() || identities.existsByUsername(candidate)) {
            candidate = "u-" + subject.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9-]", "");
        }
        IdentitySummary created = create(new CreateIdentity(defaultType, candidate, givenName, familyName, null, email,
                null, null, null, LifecycleStatus.ACTIVE, Map.of("source", "jit"), Map.of()));
        identities.findById(created.id()).ifPresent(i -> i.setExternalSubject(subject));
        return find(created.id()).orElseThrow();
    }

    @Override
    public void anonymize(UUID identityId, String reason) {
        Identity identity = load(identityId);
        if (identity.getStatus() != LifecycleStatus.TERMINATED && identity.getStatus() != LifecycleStatus.MERGED) {
            LifecycleStatus previous = identity.transitionTo(LifecycleStatus.TERMINATED);
            history.append(identityId, previous, LifecycleStatus.TERMINATED, "erasure");
            events.publishEvent(new IdentityStatusChanged(identity.getTenantId(), identityId, previous,
                    LifecycleStatus.TERMINATED, "erasure"));
        }
        identifiers.deleteAll(identifiers.findByIdentityIdOrderByCreatedAt(identityId));
        identity.anonymize();
        audit.record(AuditEntry.of("identity.anonymized", "identity", identityId).subject(identityId).reason(reason)
                .build());
        events.publishEvent(new IdentityUpdated(identity.getTenantId(), identityId, Set.of("erased")));
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, Object> exportPersonalData(UUID identityId) {
        Identity i = load(identityId);
        Map<String, Object> out = new LinkedHashMap<>(snapshot(i));
        out.put("id", i.getId());
        out.put("type", i.getType());
        out.put("status", i.getStatus());
        out.put("username", i.getUsername());
        out.put("createdAt", i.getCreatedAt());
        out.put("lastAuthenticatedAt", i.getLastAuthenticatedAt());
        out.put("identifiers", identifiers.findByIdentityIdOrderByCreatedAt(identityId).stream()
                .map(x -> Map.of("type", x.getType(), "value", x.getValue(), "verified", x.getVerifiedAt() != null))
                .toList());
        out.put("relationships", relationships.findInvolving(identityId).stream().map(r -> Map.of("type",
                r.getType(), "from", r.getFromIdentityId(), "to", r.getToIdentityId())).toList());
        out.put("statusHistory", history.of(identityId));
        return out;
    }

    // ----------------------------------------------------------------- helpers

    Identity load(UUID id) {
        return identities.findById(id).orElseThrow(() -> ApiException.notFound("Identity", id));
    }

    private Identity loadMutable(UUID id) {
        Identity identity = load(id);
        if (identity.getStatus() == LifecycleStatus.MERGED) {
            throw ApiException.rule("identity_merged", "Identity was merged into " + identity.getMergedIntoId());
        }
        return identity;
    }

    IdentityIdentifier addIdentifierInternal(UUID identityId, String type, String value, boolean primary) {
        String normalized = Normalizer.identifier(type, value);
        Optional<IdentityIdentifier> existing = identifiers.findByTypeAndNormalizedValue(type, normalized);
        if (existing.isPresent()) {
            if (existing.get().getIdentityId().equals(identityId)) {
                return existing.get();
            }
            throw ApiException.conflict("identifier_in_use", type + " identifier is already bound to another identity");
        }
        return identifiers.save(new IdentityIdentifier(identityId, type, value, primary));
    }

    private void syncContactIdentifier(UUID identityId, String type, String oldValue, String newValue) {
        if (java.util.Objects.equals(oldValue, newValue)) {
            return;
        }
        if (oldValue != null) {
            identifiers.findByTypeAndNormalizedValue(type, Normalizer.identifier(type, oldValue))
                    .filter(i -> i.getIdentityId().equals(identityId)).ifPresent(i -> {
                        identifiers.delete(i);
                        identifiers.flush();
                    });
        }
        if (newValue != null) {
            addIdentifierInternal(identityId, type, newValue, true);
        }
    }

    private void enforceQuota() {
        UUID tenantId = TenantContext.require();
        int max = tenants.find(tenantId).map(t -> t.policy().maxIdentities()).orElse(Integer.MAX_VALUE);
        if (identities.countByStatusNot(LifecycleStatus.MERGED) >= max) {
            throw ApiException.rule("quota_exceeded", "Tenant identity quota of " + max + " reached");
        }
    }

    private static Map<String, Object> snapshot(Identity i) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("givenName", i.getGivenName());
        m.put("familyName", i.getFamilyName());
        m.put("displayName", i.getDisplayName());
        m.put("email", i.getEmail());
        m.put("phone", i.getPhone());
        m.put("locale", i.getLocale());
        m.put("timezone", i.getTimezone());
        m.put("attributes", i.getAttributes());
        return m;
    }

    private static String coalesce(String value, String fallback) {
        return value != null ? value : fallback;
    }
}
