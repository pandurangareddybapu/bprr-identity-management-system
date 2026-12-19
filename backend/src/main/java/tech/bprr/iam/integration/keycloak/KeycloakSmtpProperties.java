package tech.bprr.iam.integration.keycloak;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * SMTP relay that Keycloak uses for tenant realm emails (invitations, verification, password reset). Applied to
 * every tenant realm at creation; the password is passed to Keycloak and never stored by BPRR.
 */
@ConfigurationProperties("iam.keycloak.smtp")
public record KeycloakSmtpProperties(String host, Integer port, String from, String fromDisplayName, boolean auth,
                                     String username, String password, boolean starttls, boolean ssl) {

    public Map<String, String> toRealmConfig() {
        Map<String, String> m = new LinkedHashMap<>();
        if (host == null || host.isBlank()) {
            return m;
        }
        m.put("host", host);
        m.put("port", String.valueOf(port == null ? 587 : port));
        m.put("from", from == null ? "no-reply@bprr.tech" : from);
        m.put("fromDisplayName", fromDisplayName == null ? "BPRR Identity" : fromDisplayName);
        m.put("auth", String.valueOf(auth));
        m.put("starttls", String.valueOf(starttls));
        m.put("ssl", String.valueOf(ssl));
        if (auth) {
            m.put("user", username);
            m.put("password", password);
        }
        return m;
    }
}
