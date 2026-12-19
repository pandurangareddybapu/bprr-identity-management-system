package tech.bprr.iam.risk.internal;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tech.bprr.iam.audit.AuditEntry;
import tech.bprr.iam.audit.AuditLog;
import tech.bprr.iam.identity.IdentityDirectory;
import tech.bprr.iam.identity.LifecycleStatus;
import tech.bprr.iam.risk.RiskEvents.RiskAlertRaised;
import tech.bprr.iam.shared.Ids;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.json.Json;
import tech.bprr.iam.shared.security.Actors;
import tech.bprr.iam.shared.tenant.RiskLevelProvider;
import tech.bprr.iam.shared.tenant.TenantContext;

/**
 * Explainable risk scoring. score = min(100, sum(weight * 0.5^(ageHours/24))) over the last 7 days of signals.
 * Levels: LOW &lt; 25 &lt;= MEDIUM &lt; 50 &lt;= HIGH &lt; 75 &lt;= CRITICAL. HIGH raises an alert; CRITICAL also locks
 * the identity unless a human override is in force. Only behavioural/technical signals are used.
 */
@Service
@Transactional
public class RiskEngine implements RiskLevelProvider {

    public record Factor(String type, int count, double contribution) {
    }

    public record RiskScore(UUID identityId, int score, String level, String computedLevel, List<Factor> factors,
                            Instant computedAt, String overrideLevel, String overrideReason, Instant overrideUntil) {
    }

    private final JdbcTemplate jdbc;
    private final RiskAlertRepository alerts;
    private final IdentityDirectory identities;
    private final AuditLog audit;
    private final ApplicationEventPublisher events;

    RiskEngine(JdbcTemplate jdbc, RiskAlertRepository alerts, IdentityDirectory identities, AuditLog audit,
               ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.alerts = alerts;
        this.identities = identities;
        this.audit = audit;
        this.events = events;
    }

    public void signal(UUID identityId, String type, int weight, Map<String, Object> details, String source) {
        jdbc.update("""
                INSERT INTO risk.signal (id, tenant_id, identity_id, signal_type, weight, details, source, observed_at)
                VALUES (?,?,?,?,?,?::jsonb,?,now())""", Ids.newId(), TenantContext.require(), identityId, type,
                weight, Json.write(details), source);
        RiskScore s = recompute(identityId);
        act(identityId, s);
    }

    public RiskScore recompute(UUID identityId) {
        UUID tenant = TenantContext.require();
        Instant now = Instant.now();
        Map<String, double[]> byType = new LinkedHashMap<>();
        jdbc.query("""
                SELECT signal_type, weight, observed_at FROM risk.signal
                WHERE tenant_id = ? AND identity_id = ? AND observed_at > ?""", rs -> {
            double ageHours = Duration.between(rs.getTimestamp(3).toInstant(), now).toMinutes() / 60.0;
            double contribution = rs.getInt(2) * Math.pow(0.5, ageHours / 24.0);
            double[] agg = byType.computeIfAbsent(rs.getString(1), k -> new double[2]);
            agg[0]++;
            agg[1] += contribution;
        }, tenant, identityId, Timestamp.from(now.minus(Duration.ofDays(7))));
        List<Factor> factors = new ArrayList<>();
        double total = 0;
        for (Map.Entry<String, double[]> e : byType.entrySet()) {
            double c = Math.round(e.getValue()[1] * 10) / 10.0;
            factors.add(new Factor(e.getKey(), (int) e.getValue()[0], c));
            total += e.getValue()[1];
        }
        factors.sort((a, b) -> Double.compare(b.contribution(), a.contribution()));
        int score = (int) Math.min(100, Math.round(total));
        String level = level(score);
        jdbc.update("""
                INSERT INTO risk.score (identity_id, tenant_id, score, level, factors, computed_at)
                VALUES (?,?,?,?,?::jsonb,now())
                ON CONFLICT (identity_id) DO UPDATE SET score = excluded.score, level = excluded.level,
                    factors = excluded.factors, computed_at = excluded.computed_at""", identityId, tenant, score, level,
                Json.write(factors));
        return get(identityId).orElseThrow();
    }

    @Transactional(readOnly = true)
    public Optional<RiskScore> get(UUID identityId) {
        return jdbc.query("""
                SELECT score, level, factors::text, computed_at, override_level, override_reason, override_until
                FROM risk.score WHERE tenant_id = ? AND identity_id = ?""", (rs, i) -> {
            String override = rs.getString(5);
            Timestamp until = rs.getTimestamp(7);
            boolean overrideActive = override != null && until != null && until.toInstant().isAfter(Instant.now());
            List<Factor> factors = List.of(Json.MAPPER.readValue(rs.getString(3), Factor[].class));
            return new RiskScore(identityId, rs.getInt(1), overrideActive ? override : rs.getString(2),
                    rs.getString(2), factors, rs.getTimestamp(4).toInstant(), overrideActive ? override : null,
                    overrideActive ? rs.getString(6) : null, overrideActive ? until.toInstant() : null);
        }, TenantContext.require(), identityId).stream().findFirst();
    }

    @Override
    @Transactional(readOnly = true)
    public String levelOf(UUID identityId) {
        return get(identityId).map(RiskScore::level).orElse("LOW");
    }

    /** Human override with mandatory reason and expiry (documented, reversible, audited). */
    public RiskScore override(UUID identityId, String level, String reason, Instant until) {
        if (!List.of("LOW", "MEDIUM", "HIGH", "CRITICAL").contains(level)) {
            throw ApiException.badRequest("invalid_level", "Unknown risk level");
        }
        if (until == null || until.isBefore(Instant.now()) || until.isAfter(Instant.now().plus(Duration.ofDays(30)))) {
            throw ApiException.badRequest("invalid_until", "Override must expire within 30 days");
        }
        recompute(identityId);
        jdbc.update("""
                UPDATE risk.score SET override_level = ?, override_reason = ?, override_by = ?, override_until = ?
                WHERE tenant_id = ? AND identity_id = ?""", level, reason, Actors.requireIdentity(),
                Timestamp.from(until), TenantContext.require(), identityId);
        audit.record(AuditEntry.of("risk.override", "identity", identityId).subject(identityId)
                .detail("level", level).detail("until", until).reason(reason).build());
        return get(identityId).orElseThrow();
    }

    private void act(UUID identityId, RiskScore s) {
        if (s.level().equals("HIGH") || s.level().equals("CRITICAL")) {
            String title = "Elevated risk (" + s.level() + ") for identity";
            boolean recent = alerts.existsByIdentityIdAndTitleAndStatusAndCreatedAtAfter(identityId, title,
                    RiskAlert.Status.OPEN, Instant.now().minus(Duration.ofHours(6)));
            if (!recent) {
                RiskAlert a = alerts.save(new RiskAlert(identityId, s.level(), title));
                events.publishEvent(new RiskAlertRaised(TenantContext.require(), a.getId(), identityId, s.level(),
                        title));
            }
        }
        if (s.level().equals("CRITICAL") && s.overrideLevel() == null) {
            identities.find(identityId).filter(i -> i.status() == LifecycleStatus.ACTIVE).ifPresent(i -> {
                identities.changeStatus(identityId, LifecycleStatus.LOCKED, "automatic lock: critical risk score "
                        + s.score() + " (" + s.factors().stream().map(Factor::type).toList() + ")");
                audit.record(AuditEntry.of("risk.auto_lock", "identity", identityId).subject(identityId)
                        .detail("score", s.score()).detail("factors", s.factors().stream().map(Factor::type).toList())
                        .build());
            });
        }
    }

    public RiskAlert raiseAlert(UUID identityId, String severity, String title) {
        RiskAlert a = alerts.save(new RiskAlert(identityId, severity, title));
        events.publishEvent(new RiskAlertRaised(TenantContext.require(), a.getId(), identityId, severity, title));
        return a;
    }

    static String level(int score) {
        return score < 25 ? "LOW" : score < 50 ? "MEDIUM" : score < 75 ? "HIGH" : "CRITICAL";
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> timeline(UUID identityId) {
        return jdbc.queryForList("""
                SELECT 'signal' AS kind, signal_type AS type, details::text AS details, observed_at AS at
                  FROM risk.signal WHERE tenant_id = ? AND identity_id = ?
                UNION ALL
                SELECT 'auth', event_type, COALESCE(ip_address, '') || CASE WHEN error IS NULL THEN '' ELSE ' ' || error END,
                       occurred_at FROM session.auth_event WHERE tenant_id = ? AND identity_id = ?
                ORDER BY at DESC LIMIT 500""", TenantContext.require(), identityId, TenantContext.require(),
                identityId);
    }

    @Transactional(readOnly = true)
    public boolean seenIpBefore(UUID identityId, String ip, Instant before) {
        Long n = jdbc.queryForObject("""
                SELECT count(*) FROM session.auth_event WHERE tenant_id = ? AND identity_id = ? AND ip_address = ?
                AND success AND occurred_at < ? AND occurred_at > ?""", Long.class, TenantContext.require(),
                identityId, ip, Timestamp.from(before), Timestamp.from(before.minus(Duration.ofDays(90))));
        return n != null && n > 0;
    }

    @Transactional(readOnly = true)
    public long recentFailures(UUID identityId, Duration window) {
        Long n = jdbc.queryForObject("""
                SELECT count(*) FROM session.auth_event WHERE tenant_id = ? AND identity_id = ? AND NOT success
                AND occurred_at > ?""", Long.class, TenantContext.require(), identityId,
                Timestamp.from(Instant.now().minus(window)));
        return n == null ? 0 : n;
    }
}
