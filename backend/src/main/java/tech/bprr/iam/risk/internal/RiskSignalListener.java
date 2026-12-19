package tech.bprr.iam.risk.internal;

import java.time.Duration;
import java.util.Map;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import tech.bprr.iam.risk.RiskEvents.RiskSignalReported;
import tech.bprr.iam.session.SessionEvents.AuthenticationObserved;
import tech.bprr.iam.session.SessionEvents.DeviceRegistered;

/** Converts observed behaviour into weighted, explainable risk signals. Weights are documented in docs/security. */
@Component
class RiskSignalListener {

    static final int FAILED_LOGIN = 8;
    static final int BRUTE_FORCE = 35;
    static final int LOCKOUT = 25;
    static final int NEW_IP = 10;
    static final int NEW_DEVICE = 10;

    private final RiskEngine engine;

    RiskSignalListener(RiskEngine engine) {
        this.engine = engine;
    }

    @ApplicationModuleListener
    void on(AuthenticationObserved e) {
        if (e.identityId() == null) {
            return;
        }
        Map<String, Object> d = Map.of("ip", String.valueOf(e.ipAddress()), "client", String.valueOf(e.clientId()));
        switch (e.type()) {
            case "LOGIN_ERROR" -> {
                engine.signal(e.identityId(), "FAILED_LOGIN", FAILED_LOGIN, d, "keycloak");
                if (engine.recentFailures(e.identityId(), Duration.ofMinutes(15)) >= 5) {
                    engine.signal(e.identityId(), "BRUTE_FORCE_PATTERN", BRUTE_FORCE, d, "keycloak");
                }
            }
            case "USER_DISABLED_BY_TEMPORARY_LOCKOUT", "USER_DISABLED_BY_PERMANENT_LOCKOUT" ->
                    engine.signal(e.identityId(), "LOCKOUT", LOCKOUT, d, "keycloak");
            case "LOGIN" -> {
                if (e.ipAddress() != null && !engine.seenIpBefore(e.identityId(), e.ipAddress(), e.occurredAt())) {
                    engine.signal(e.identityId(), "NEW_IP", NEW_IP, d, "keycloak");
                }
            }
            default -> { }
        }
    }

    @ApplicationModuleListener
    void on(DeviceRegistered e) {
        engine.signal(e.identityId(), "NEW_DEVICE", NEW_DEVICE, Map.of("platform", e.platform()), "device-registry");
    }

    @ApplicationModuleListener
    void on(RiskSignalReported e) {
        engine.signal(e.identityId(), e.type(), Math.clamp(e.weight(), 0, 50), Map.of("detail", e.detail()),
                "platform");
    }
}
