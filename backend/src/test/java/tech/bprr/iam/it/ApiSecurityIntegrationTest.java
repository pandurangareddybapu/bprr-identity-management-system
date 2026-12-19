package tech.bprr.iam.it;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import tech.bprr.iam.identity.IdentityDirectory.CreateIdentity;
import tech.bprr.iam.identity.IdentityType;
import tech.bprr.iam.identity.LifecycleStatus;
import tech.bprr.iam.shared.security.CurrentActor;
import tech.bprr.iam.tenant.internal.Tenant;

@AutoConfigureMockMvc
class ApiSecurityIntegrationTest extends IntegrationTestSupport {

    @Autowired
    MockMvc mvc;

    @Test
    void rejectsAnonymousCallsToProtectedApis() throws Exception {
        mvc.perform(get("/api/v1/identities")).andExpect(status().isUnauthorized());
        mvc.perform(get("/scim/v2/Users")).andExpect(status().isUnauthorized());
        mvc.perform(get("/internal/anything")).andExpect(status().isUnauthorized());
    }

    @Test
    void enforcesPermissionsServerSideAndReturnsProblemDetails() throws Exception {
        Tenant t = onboard("api");
        UUID admin = adminOf(t);
        UUID plain = inTenant(t.getId(), () -> identities.create(new CreateIdentity(IdentityType.EMPLOYEE,
                "plain-" + UUID.randomUUID().toString().substring(0, 6), "Plain", "User", null, null, null, null, null,
                LifecycleStatus.ACTIVE, Map.of(), Map.of())).id());

        mvc.perform(get("/api/v1/identities").with(authentication(actor(t.getId(), plain, Set.of()))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("forbidden"))
                .andExpect(header().exists("X-Correlation-Id"));

        Set<String> adminPerms = inTenant(t.getId(), () -> authorization.effectiveAccess(admin).permissions());
        mvc.perform(get("/api/v1/identities").with(authentication(actor(t.getId(), admin, adminPerms))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalItems").isNumber());

        // Self-service works without admin permissions, but lifecycle changes on oneself are refused.
        mvc.perform(get("/api/v1/me").with(authentication(actor(t.getId(), plain, Set.of()))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(plain.toString()));
        mvc.perform(post("/api/v1/identities/" + admin + "/lifecycle").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"SUSPEND\",\"reason\":\"self\"}")
                        .with(authentication(actor(t.getId(), admin, adminPerms))))
                .andExpect(status().isForbidden());

        // Validation errors are reported per field without internals.
        mvc.perform(post("/api/v1/identities").contentType(MediaType.APPLICATION_JSON).content("{\"username\":\"\"}")
                        .with(authentication(actor(t.getId(), admin, adminPerms))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("validation_failed"))
                .andExpect(jsonPath("$.fields.type").exists());
    }

    @Test
    void publicDiscoveryDoesNotLeakUnknownTenants() throws Exception {
        mvc.perform(get("/api/v1/public/tenants/does-not-exist/login-config")).andExpect(status().isNotFound());
    }

    private static Authentication actor(UUID tenant, UUID identity, Set<String> perms) {
        CurrentActor a = new CurrentActor(tenant, identity, "sub", "user", perms, Map.of(), false, Set.of("pwd"), "1",
                "bprr-portal");
        return new UsernamePasswordAuthenticationToken(a, null, perms.stream().map(SimpleGrantedAuthority::new)
                .toList());
    }
}
