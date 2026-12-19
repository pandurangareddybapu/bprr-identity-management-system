package tech.bprr.iam.provisioning.internal;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tech.bprr.iam.application.ApplicationDirectory;
import tech.bprr.iam.application.ApplicationDirectory.EntitlementSummary;
import tech.bprr.iam.audit.AuditEntry;
import tech.bprr.iam.audit.AuditLog;
import tech.bprr.iam.authorization.AuthorizationService;
import tech.bprr.iam.identity.IdentityDirectory;
import tech.bprr.iam.identity.IdentitySummary;
import tech.bprr.iam.identity.LifecycleStatus;
import tech.bprr.iam.provisioning.ProvisioningEvents.OrphanAccountDetected;
import tech.bprr.iam.provisioning.connector.ConnectorException;
import tech.bprr.iam.provisioning.connector.TargetConnector;
import tech.bprr.iam.provisioning.connector.TargetConnector.TargetAccount;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.json.Json;
import tech.bprr.iam.shared.tenant.TenantContext;

@Service
@Transactional
public class ProvisioningService {

    private final ConnectorRepository connectors;
    private final AccountRepository accounts;
    private final JobRepository jobs;
    private final JobQueue queue;
    private final ConnectorFactory factory;
    private final IdentityDirectory identities;
    private final ApplicationDirectory applications;
    private final AuthorizationService authorization;
    private final AuditLog audit;
    private final ApplicationEventPublisher events;

    ProvisioningService(ConnectorRepository connectors, AccountRepository accounts, JobRepository jobs, JobQueue queue,
                        ConnectorFactory factory, IdentityDirectory identities, ApplicationDirectory applications,
                        AuthorizationService authorization, AuditLog audit, ApplicationEventPublisher events) {
        this.connectors = connectors;
        this.accounts = accounts;
        this.jobs = jobs;
        this.queue = queue;
        this.factory = factory;
        this.identities = identities;
        this.applications = applications;
        this.authorization = authorization;
        this.audit = audit;
        this.events = events;
    }

    // ------------------------------------------------------------------ connector configuration

    @Transactional(readOnly = true)
    public List<Connector> list() {
        return connectors.findAll();
    }

    @Transactional(readOnly = true)
    public Connector get(UUID id) {
        return connectors.findById(id).orElseThrow(() -> ApiException.notFound("Connector", id));
    }

    public Connector create(UUID applicationId, String name, Connector.Type type, String baseUrl,
                            Connector.AuthType authType, Map<String, String> credentials, Map<String, Object> settings,
                            Map<String, String> mappings, Connector.DeprovisionAction action) {
        applications.require(applicationId);
        if (connectors.existsByName(name)) {
            throw ApiException.conflict("connector_exists", "Connector name already in use");
        }
        factory.validateEndpoint(type, baseUrl);
        ConnectorFactory.validateMappings(mappings);
        if (type == Connector.Type.LDAP && (settings == null || settings.get("usersDn") == null)) {
            throw ApiException.badRequest("ldap_settings", "LDAP connectors require settings.usersDn");
        }
        Connector c = connectors.save(new Connector(applicationId, name, type, baseUrl, authType, settings, mappings,
                action));
        if (credentials != null && !credentials.isEmpty()) {
            c.setEncryptedCredentials(factory.encrypt(c, credentials));
        }
        audit.record(AuditEntry.of("provisioning.connector_created", "connector", c.getId()).detail("name", name)
                .detail("type", type).detail("applicationId", applicationId).build());
        return c;
    }

    public Connector update(UUID id, String baseUrl, Map<String, String> credentials, Map<String, Object> settings,
                            Map<String, String> mappings, Connector.DeprovisionAction action) {
        Connector c = get(id);
        if (baseUrl != null) {
            factory.validateEndpoint(c.getType(), baseUrl);
        }
        ConnectorFactory.validateMappings(mappings);
        c.update(baseUrl, settings, mappings, action);
        if (credentials != null && !credentials.isEmpty()) {
            c.setEncryptedCredentials(factory.encrypt(c, credentials));
        }
        audit.record(AuditEntry.of("provisioning.connector_updated", "connector", id)
                .detail("credentialsRotated", credentials != null && !credentials.isEmpty()).build());
        return c;
    }

    public Connector setEnabled(UUID id, boolean enabled) {
        Connector c = get(id);
        c.setEnabled(enabled);
        audit.record(AuditEntry.of(enabled ? "provisioning.connector_enabled" : "provisioning.connector_disabled",
                "connector", id).build());
        if (enabled) {
            // Initial load: sync every identity that currently holds an entitlement of this application.
            Set<UUID> holders = authorization.activeAssignmentsForApplication(c.getApplicationId()).stream()
                    .map(AuthorizationService.AssignmentSummary::identityId).collect(Collectors.toSet());
            holders.forEach(h -> queue.enqueue(id, h, ProvisioningJob.Operation.SYNC, "connector enabled"));
        }
        return c;
    }

    public Map<String, Object> test(UUID id) {
        Connector c = get(id);
        try {
            factory.with(c, t -> {
                t.testConnection();
                return null;
            });
            return Map.of("ok", true);
        } catch (ConnectorException e) {
            return Map.of("ok", false, "error", e.getMessage());
        }
    }

    // ------------------------------------------------------------------ triggers

    /** Enqueues a desired-state sync of the identity on every enabled connector of the given applications. */
    public void requestSync(UUID identityId, Set<UUID> applicationIds, String reason) {
        for (UUID appId : applicationIds) {
            connectors.findByApplicationIdAndEnabledTrue(appId).forEach(c -> queue.enqueue(c.getId(), identityId,
                    ProvisioningJob.Operation.SYNC, reason));
        }
    }

    /** Enqueues a sync on every connector where the identity has an account. */
    public void requestSyncExisting(UUID identityId, String reason) {
        accounts.findByIdentityId(identityId).forEach(a -> connectors.findById(a.getConnectorId())
                .filter(Connector::isEnabled)
                .ifPresent(c -> queue.enqueue(c.getId(), identityId, ProvisioningJob.Operation.SYNC, reason)));
    }

    public boolean requestReconcile(UUID connectorId) {
        get(connectorId);
        return queue.enqueue(connectorId, null, ProvisioningJob.Operation.RECONCILE, "manual reconcile");
    }

    Set<UUID> applicationsOf(Set<UUID> entitlementIds) {
        return applications.entitlements(entitlementIds).stream().map(EntitlementSummary::applicationId)
                .collect(Collectors.toSet());
    }

    // ------------------------------------------------------------------ execution (called by worker)

    Map<String, Object> execute(UUID connectorId, UUID identityId, ProvisioningJob.Operation op) {
        Connector c = get(connectorId);
        if (!c.isEnabled()) {
            return Map.of("skipped", "connector disabled");
        }
        return switch (op) {
            case SYNC, DEPROVISION -> sync(c, identityId);
            case RECONCILE -> reconcile(c);
        };
    }

    private Map<String, Object> sync(Connector c, UUID identityId) {
        Optional<IdentitySummary> identityOpt = identities.find(identityId);
        Optional<ProvisionedAccount> accountOpt = accounts.findByConnectorIdAndIdentityId(c.getId(), identityId);
        Map<UUID, String> appEntitlements = applications.entitlementsOf(c.getApplicationId()).stream()
                .filter(EntitlementSummary::active)
                .collect(Collectors.toMap(EntitlementSummary::id, EntitlementSummary::externalKey));
        Set<String> desiredGroups = identityOpt.isEmpty() ? Set.of()
                : authorization.effectiveEntitlements(identityId).stream().filter(appEntitlements::containsKey)
                .map(appEntitlements::get).collect(Collectors.toSet());
        IdentitySummary identity = identityOpt.orElse(null);
        boolean gone = identity == null || identity.status() == LifecycleStatus.TERMINATED
                || identity.status() == LifecycleStatus.MERGED;
        boolean enabled = identity != null && identity.status().accountEnabled() && !desiredGroups.isEmpty();
        Map<String, Object> result = new LinkedHashMap<>();
        return factory.with(c, target -> {
            ProvisionedAccount account = accountOpt.orElse(null);
            if (account == null || account.getStatus() == ProvisionedAccount.Status.DELETED
                    || account.getStatus() == ProvisionedAccount.Status.MISSING) {
                if (!enabled) {
                    result.put("action", "none");
                    return result;
                }
                Map<String, Object> attrs = factory.mapAttributes(c, identity);
                String userName = String.valueOf(attrs.get(factory.userNameAttribute(c)));
                Optional<TargetAccount> existing = target.findByUserName(userName);
                String externalId = existing.map(TargetAccount::externalId).orElseGet(() -> target.create(attrs, true));
                result.put("action", existing.isPresent() ? "correlated" : "created");
                if (account == null) {
                    account = accounts.save(new ProvisionedAccount(c.getId(), identityId, externalId,
                            ProvisionedAccount.Status.ACTIVE));
                } else {
                    account.relink(externalId);
                }
                if (existing.isPresent()) {
                    target.update(externalId, attrs);
                    if (!existing.get().active()) {
                        target.setActive(externalId, true);
                    }
                }
                applyGroups(target, externalId, Set.of(), desiredGroups, result);
                account.synced(ProvisionedAccount.Status.ACTIVE, List.copyOf(desiredGroups), hash(attrs));
                return result;
            }
            String externalId = account.getExternalId();
            if (gone && c.getDeprovisionAction() == Connector.DeprovisionAction.DELETE) {
                target.delete(externalId);
                account.synced(ProvisionedAccount.Status.DELETED, List.of(), null);
                result.put("action", "deleted");
                return result;
            }
            if (identity != null) {
                Map<String, Object> attrs = factory.mapAttributes(c, identity);
                String h = hash(attrs);
                if (!h.equals(account.getAttributesHash())) {
                    target.update(externalId, attrs);
                    result.put("attributes", "updated");
                }
                applyGroups(target, externalId, new HashSet<>(account.getGroups()), desiredGroups, result);
                boolean currentlyActive = account.getStatus() == ProvisionedAccount.Status.ACTIVE;
                if (enabled != currentlyActive) {
                    target.setActive(externalId, enabled);
                    result.put("action", enabled ? "enabled" : "disabled");
                }
                account.synced(enabled ? ProvisionedAccount.Status.ACTIVE : ProvisionedAccount.Status.DISABLED,
                        List.copyOf(desiredGroups), h);
            } else {
                target.setActive(externalId, false);
                account.synced(ProvisionedAccount.Status.DISABLED, List.of(), null);
                result.put("action", "disabled");
            }
            return result;
        });
    }

    private static void applyGroups(TargetConnector target, String externalId, Set<String> current, Set<String> desired,
                                    Map<String, Object> result) {
        List<String> added = new ArrayList<>();
        List<String> removed = new ArrayList<>();
        for (String g : desired) {
            if (!current.contains(g)) {
                target.addToGroup(externalId, g);
                added.add(g);
            }
        }
        for (String g : current) {
            if (!desired.contains(g)) {
                target.removeFromGroup(externalId, g);
                removed.add(g);
            }
        }
        if (!added.isEmpty()) {
            result.put("groupsAdded", added);
        }
        if (!removed.isEmpty()) {
            result.put("groupsRemoved", removed);
        }
    }

    private Map<String, Object> reconcile(Connector c) {
        return factory.with(c, target -> {
            List<TargetAccount> remote = target.listAccounts(100_000);
            Set<String> seen = new HashSet<>();
            int orphans = 0;
            int correlated = 0;
            int resync = 0;
            for (TargetAccount ta : remote) {
                seen.add(ta.externalId());
                Optional<ProvisionedAccount> known = accounts.findByConnectorIdAndExternalId(c.getId(), ta.externalId());
                if (known.isPresent()) {
                    IdentitySummary id = identities.find(known.get().getIdentityId()).orElse(null);
                    boolean shouldBeActive = known.get().getStatus() == ProvisionedAccount.Status.ACTIVE
                            && id != null && id.status().accountEnabled();
                    if (ta.active() != shouldBeActive) {
                        queue.enqueue(c.getId(), known.get().getIdentityId(), ProvisioningJob.Operation.SYNC,
                                "reconciliation drift");
                        resync++;
                    }
                    continue;
                }
                Optional<IdentitySummary> match = ta.userName() == null ? Optional.empty()
                        : identities.findByIdentifier("USERNAME", ta.userName());
                if (match.isPresent() && match.get().status().accountEnabled()
                        && accounts.findByConnectorIdAndIdentityId(c.getId(), match.get().id()).isEmpty()) {
                    accounts.save(new ProvisionedAccount(c.getId(), match.get().id(), ta.externalId(),
                            ta.active() ? ProvisionedAccount.Status.ACTIVE : ProvisionedAccount.Status.DISABLED));
                    queue.enqueue(c.getId(), match.get().id(), ProvisioningJob.Operation.SYNC, "correlated");
                    correlated++;
                } else if (ta.active()) {
                    orphans++;
                    events.publishEvent(new OrphanAccountDetected(TenantContext.require(), c.getId(), c.getName(),
                            ta.externalId(), match.isEmpty() ? "no matching identity"
                            : "identity is " + match.get().status()));
                }
            }
            int missing = 0;
            for (ProvisionedAccount a : accounts.findByConnectorId(c.getId())) {
                if (a.getStatus() != ProvisionedAccount.Status.DELETED && !seen.contains(a.getExternalId())) {
                    a.markMissing();
                    queue.enqueue(c.getId(), a.getIdentityId(), ProvisioningJob.Operation.SYNC, "missing in target");
                    missing++;
                }
            }
            c.reconciled();
            audit.record(AuditEntry.of("provisioning.reconciled", "connector", c.getId())
                    .detail("remoteAccounts", remote.size()).detail("orphans", orphans).detail("missing", missing)
                    .detail("correlated", correlated).build());
            return Map.of("remoteAccounts", remote.size(), "orphans", orphans, "missing", missing,
                    "correlated", correlated, "resynced", resync);
        });
    }

    // ------------------------------------------------------------------ jobs and remediation

    @Transactional(readOnly = true)
    public Page<ProvisioningJob> jobs(ProvisioningJob.Status status, UUID identityId, UUID connectorId,
                                      Pageable pageable) {
        if (identityId != null) {
            return jobs.findByIdentityId(identityId, pageable);
        }
        if (connectorId != null) {
            return jobs.findByConnectorId(connectorId, pageable);
        }
        return status == null ? jobs.findAll(pageable) : jobs.findByStatus(status, pageable);
    }

    @Transactional(readOnly = true)
    public List<ProvisionedAccount> accountsOf(UUID identityId) {
        return accounts.findByIdentityId(identityId);
    }

    public void retry(UUID jobId) {
        queue.retry(jobId);
        audit.record(AuditEntry.of("provisioning.job_retried", "provisioning_job", jobId).build());
    }

    public void cancel(UUID jobId) {
        queue.cancel(jobId);
        audit.record(AuditEntry.of("provisioning.job_cancelled", "provisioning_job", jobId).build());
    }

    static String hash(Map<String, Object> attrs) {
        try {
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(Json.write(new java.util.TreeMap<>(attrs)).getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
