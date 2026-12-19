package tech.bprr.iam.identity.internal;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tech.bprr.iam.audit.AuditEntry;
import tech.bprr.iam.audit.AuditLog;
import tech.bprr.iam.identity.IdentityEvents.IdentityCreated;
import tech.bprr.iam.identity.IdentityEvents.IdentityStatusChanged;
import tech.bprr.iam.identity.IdentityEvents.IdentityUpdated;
import tech.bprr.iam.identity.LifecycleStatus;
import tech.bprr.iam.integration.keycloak.KeycloakAdminClient;
import tech.bprr.iam.integration.keycloak.KeycloakModels.UserRepresentation;
import tech.bprr.iam.integration.keycloak.KeycloakProperties;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.tenant.TenantRegistry;

/**
 * Mirrors identity accounts into the tenant realm. Runs after commit from the event publication registry, so
 * failures are retried (republished) instead of being lost; every operation is idempotent.
 */
@Component
public class KeycloakAccountSync implements tech.bprr.iam.identity.AccountOperations {

    private static final Logger log = LoggerFactory.getLogger(KeycloakAccountSync.class);
    static final int INVITE_LIFESPAN_SECONDS = 72 * 3600;

    private final IdentityRepository identities;
    private final KeycloakAdminClient keycloak;
    private final KeycloakProperties keycloakProps;
    private final TenantRegistry tenants;
    private final AuditLog audit;

    KeycloakAccountSync(IdentityRepository identities, KeycloakAdminClient keycloak, KeycloakProperties keycloakProps,
                        TenantRegistry tenants, AuditLog audit) {
        this.identities = identities;
        this.keycloak = keycloak;
        this.keycloakProps = keycloakProps;
        this.tenants = tenants;
        this.audit = audit;
    }

    @ApplicationModuleListener
    void on(IdentityCreated event) {
        identities.findById(event.identityId()).filter(i -> i.getType().interactive())
                .filter(i -> i.getExternalSubject() == null).ifPresent(this::ensureAccount);
    }

    @ApplicationModuleListener
    void on(IdentityUpdated event) {
        identities.findById(event.identityId()).filter(i -> i.getExternalSubject() != null).ifPresent(i -> {
            String realm = realm(i.getTenantId());
            if (event.changedFields().contains("erased")) {
                deleteQuietly(realm, i);
                i.setExternalSubject(null);
                identities.save(i);
                return;
            }
            UserRepresentation current = keycloak.getUser(realm, i.getExternalSubject());
            if (current == null) {
                log.info("Keycloak account of identity {} no longer exists", i.getId());
                return;
            }
            keycloak.updateUser(realm, i.getExternalSubject(), new UserRepresentation(null, null, i.getEmail(),
                    i.getGivenName(), i.getFamilyName(), current.enabled(),
                    java.util.Objects.equals(current.email(), i.getEmail()) ? current.emailVerified() : Boolean.FALSE,
                    current.attributes(), null, null));
        });
    }

    @ApplicationModuleListener
    void on(IdentityStatusChanged event) {
        identities.findById(event.identityId()).filter(i -> i.getExternalSubject() != null).ifPresent(i -> {
            String realm = realm(i.getTenantId());
            boolean enabled = event.to().accountEnabled();
            UserRepresentation current;
            try {
                current = keycloak.getUser(realm, i.getExternalSubject());
            } catch (ApiException e) {
                if (e.status().value() == 404) {
                    log.info("Keycloak account of identity {} no longer exists", i.getId());
                    return;
                }
                throw e;
            }
            if (current == null) {
                return;
            }
            if (!Boolean.valueOf(enabled).equals(current.enabled())) {
                keycloak.updateUser(realm, i.getExternalSubject(), new UserRepresentation(null, null, null, null, null,
                        enabled, null, null, null, null));
            }
            if (!enabled) {
                keycloak.logoutUser(realm, i.getExternalSubject());
            }
        });
        if (event.to() == LifecycleStatus.ACTIVE) {
            identities.findById(event.identityId()).filter(i -> i.getType().interactive())
                    .filter(i -> i.getExternalSubject() == null).ifPresent(this::ensureAccount);
        }
    }

    /** Creates (or links an existing) Keycloak user for the identity. Idempotent. */
    @Transactional
    public String ensureAccount(Identity identity) {
        if (identity.getExternalSubject() != null) {
            return identity.getExternalSubject();
        }
        String realm = realm(identity.getTenantId());
        String userId = keycloak.findUserByUsername(realm, identity.getUsername()).map(UserRepresentation::id)
                .orElseGet(() -> {
                    List<String> actions = new ArrayList<>(List.of("VERIFY_EMAIL", "UPDATE_PASSWORD"));
                    if (tenants.require(identity.getTenantId()).policy().mfaRequired()) {
                        actions.add("CONFIGURE_TOTP");
                    }
                    return keycloak.createUser(realm, new UserRepresentation(null, identity.getUsername(),
                            identity.getEmail(), identity.getGivenName(), identity.getFamilyName(),
                            identity.getStatus().accountEnabled(), false,
                            Map.of("bprr_identity_id", List.of(identity.getId().toString())), actions, null));
                });
        identity.setExternalSubject(userId);
        identities.save(identity);
        audit.record(identity.getTenantId(), AuditEntry.of("identity.account_provisioned", "identity",
                identity.getId()).subject(identity.getId()).detail("realm", realm).build());
        return userId;
    }

    /** Sends Keycloak's invitation email (verify email, set password, optional MFA enrolment). */
    @Transactional
    @Override
    public void invite(UUID identityId) {
        Identity identity = identities.findById(identityId).orElseThrow(() -> ApiException.notFound("Identity",
                identityId));
        if (!identity.getType().interactive()) {
            throw ApiException.rule("not_interactive", "Service and workload identities cannot be invited");
        }
        if (identity.getEmail() == null) {
            throw ApiException.rule("email_required", "An email address is required to send an invitation");
        }
        String userId = ensureAccount(identity);
        String realm = realm(identity.getTenantId());
        List<String> actions = new ArrayList<>(List.of("VERIFY_EMAIL", "UPDATE_PASSWORD"));
        if (tenants.require(identity.getTenantId()).policy().mfaRequired()) {
            actions.add("CONFIGURE_TOTP");
        }
        String redirect = keycloakProps.portalBaseUrl() == null ? null : keycloakProps.portalBaseUrl() + "/";
        keycloak.executeActionsEmail(realm, userId, actions, redirect == null ? null : keycloakProps.portalClientId(),
                redirect, INVITE_LIFESPAN_SECONDS);
    }

    /** Admin-initiated credential recovery via Keycloak's reset-password action email. */
    @Transactional
    public void sendRecovery(UUID identityId, boolean resetMfa) {
        Identity identity = identities.findById(identityId).orElseThrow(() -> ApiException.notFound("Identity",
                identityId));
        if (identity.getExternalSubject() == null) {
            throw ApiException.rule("no_account", "Identity has no account");
        }
        String realm = realm(identity.getTenantId());
        List<String> actions = new ArrayList<>(List.of("UPDATE_PASSWORD"));
        if (resetMfa) {
            keycloak.credentials(realm, identity.getExternalSubject()).stream()
                    .filter(c -> "otp".equals(c.type()) || c.type() != null && c.type().startsWith("webauthn"))
                    .forEach(c -> keycloak.deleteCredential(realm, identity.getExternalSubject(), c.id()));
            actions.add("CONFIGURE_TOTP");
            identity.setMfaEnrolled(false);
        }
        keycloak.logoutUser(realm, identity.getExternalSubject());
        keycloak.executeActionsEmail(realm, identity.getExternalSubject(), actions, null, null, 3600);
    }

    private void deleteQuietly(String realm, Identity i) {
        try {
            keycloak.deleteUser(realm, i.getExternalSubject());
        } catch (ApiException e) {
            if (e.status().value() != 404) {
                throw e;
            }
        }
        log.info("Deleted Keycloak account for erased identity {}", i.getId());
    }

    private String realm(UUID tenantId) {
        return tenants.require(tenantId).realm();
    }
}
