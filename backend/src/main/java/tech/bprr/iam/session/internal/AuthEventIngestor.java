package tech.bprr.iam.session.internal;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tech.bprr.iam.identity.IdentityDirectory;
import tech.bprr.iam.identity.IdentitySummary;
import tech.bprr.iam.integration.keycloak.KeycloakAdminClient;
import tech.bprr.iam.integration.keycloak.KeycloakModels.Event;
import tech.bprr.iam.integration.keycloak.RealmTemplate;
import tech.bprr.iam.session.SessionEvents.AuthenticationObserved;
import tech.bprr.iam.shared.Ids;
import tech.bprr.iam.shared.json.Json;
import tech.bprr.iam.shared.tenant.TenantContext;
import tech.bprr.iam.shared.tenant.TenantRegistry;

/**
 * Pulls authentication events from each tenant realm (Keycloak admin events API), de-duplicates them, records
 * them for reporting/risk, updates last-login and MFA enrolment, and enforces concurrent-session limits.
 */
@Component
class AuthEventIngestor {

    private static final Logger log = LoggerFactory.getLogger(AuthEventIngestor.class);
    private static final int PAGE = 500;

    private final KeycloakAdminClient keycloak;
    private final TenantRegistry tenants;
    private final IdentityDirectory identities;
    private final SessionService sessions;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final ApplicationEventPublisher events;

    AuthEventIngestor(KeycloakAdminClient keycloak, TenantRegistry tenants, IdentityDirectory identities,
                      SessionService sessions, JdbcTemplate jdbc, TransactionTemplate tx,
                      ApplicationEventPublisher events) {
        this.keycloak = keycloak;
        this.tenants = tenants;
        this.identities = identities;
        this.sessions = sessions;
        this.jdbc = jdbc;
        this.tx = tx;
        this.events = events;
    }

    @Scheduled(fixedDelayString = "${iam.jobs.auth-event-interval:PT1M}")
    void ingestAll() {
        for (UUID tenantId : tenants.activeTenantIds()) {
            try {
                TenantContext.runAs(tenantId, () -> ingest(tenantId));
            } catch (RuntimeException e) {
                log.warn("Auth event ingestion failed for tenant {}: {}", tenantId, e.getMessage());
            }
        }
    }

    void ingest(UUID tenantId) {
        String realm = tenants.require(tenantId).realm();
        long cursor = jdbc.queryForList("SELECT last_time_ms FROM session.event_cursor WHERE tenant_id = ?",
                Long.class, tenantId).stream().findFirst().orElse(System.currentTimeMillis() - 3_600_000L);
        long newest = cursor;
        int first = 0;
        while (true) {
            List<Event> page = keycloak.events(realm, cursor, first, PAGE, RealmTemplate.AUDITED_EVENT_TYPES);
            for (Event e : page) {
                if (e.time() == null || e.time() < cursor) {
                    continue;
                }
                newest = Math.max(newest, e.time());
                tx.executeWithoutResult(s -> record(tenantId, e));
            }
            if (page.size() < PAGE) {
                break;
            }
            first += PAGE;
        }
        final long n = newest;
        tx.executeWithoutResult(s -> jdbc.update("""
                INSERT INTO session.event_cursor (tenant_id, last_time_ms) VALUES (?, ?)
                ON CONFLICT (tenant_id) DO UPDATE SET last_time_ms = excluded.last_time_ms""", tenantId, n));
    }

    private void record(UUID tenantId, Event e) {
        String hash = SessionService.sha256(e.time() + "|" + e.type() + "|" + e.userId() + "|" + e.sessionId() + "|"
                + e.ipAddress() + "|" + e.clientId() + "|" + e.error());
        Optional<IdentitySummary> identity = e.userId() == null ? Optional.empty()
                : identities.findBySubject(e.userId());
        boolean success = e.error() == null && !e.type().endsWith("_ERROR");
        Map<String, String> details = e.details() == null ? Map.of() : e.details();
        int inserted = jdbc.update("""
                INSERT INTO session.auth_event (id, tenant_id, identity_id, subject, event_type, success, ip_address,
                    client_id, session_id, error, details, occurred_at, event_hash)
                VALUES (?,?,?,?,?,?,?,?,?,?,?::jsonb,?,?) ON CONFLICT (tenant_id, event_hash) DO NOTHING""",
                Ids.newId(), tenantId, identity.map(IdentitySummary::id).orElse(null), e.userId(), e.type(), success,
                e.ipAddress(), e.clientId(), e.sessionId(), e.error(), Json.write(safeDetails(details)),
                Timestamp.from(Instant.ofEpochMilli(e.time())), hash);
        if (inserted == 0) {
            return; // already processed
        }
        Instant at = Instant.ofEpochMilli(e.time());
        identity.ifPresent(i -> {
            switch (e.type()) {
                case "LOGIN" -> {
                    identities.recordAuthentication(i.id(), at);
                    try {
                        sessions.enforceConcurrentLimit(i.id());
                    } catch (RuntimeException ex) {
                        log.warn("Concurrent session enforcement failed for {}: {}", i.id(), ex.getMessage());
                    }
                }
                case "UPDATE_TOTP" -> identities.setMfaEnrolled(i.id(), true);
                case "REMOVE_TOTP" -> identities.setMfaEnrolled(i.id(), false);
                case "UPDATE_CREDENTIAL" -> {
                    String type = details.getOrDefault("credential_type", "");
                    if (type.startsWith("webauthn") || type.equals("otp")) {
                        identities.setMfaEnrolled(i.id(), true);
                    }
                }
                default -> { }
            }
        });
        events.publishEvent(new AuthenticationObserved(tenantId, identity.map(IdentitySummary::id).orElse(null),
                e.type(), success, e.ipAddress(), e.clientId(), e.error(), at));
    }

    /** Keeps only non-sensitive detail keys. */
    private static Map<String, String> safeDetails(Map<String, String> d) {
        Map<String, String> out = new java.util.LinkedHashMap<>();
        for (String k : List.of("auth_method", "auth_type", "redirect_uri", "credential_type", "identity_provider",
                "username", "grant_type")) {
            if (d.get(k) != null) {
                out.put(k, d.get(k));
            }
        }
        return out;
    }
}
