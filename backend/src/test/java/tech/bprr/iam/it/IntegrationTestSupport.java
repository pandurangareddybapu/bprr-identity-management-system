package tech.bprr.iam.it;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tech.bprr.iam.authorization.AuthorizationService;
import tech.bprr.iam.identity.IdentityDirectory;
import tech.bprr.iam.integration.keycloak.KeycloakAdminClient;
import tech.bprr.iam.integration.opa.PolicyEngine;
import tech.bprr.iam.integration.opa.PolicyEngine.PolicyDecision;
import tech.bprr.iam.shared.security.CurrentActor;
import tech.bprr.iam.shared.tenant.TenantContext;
import tech.bprr.iam.tenant.internal.Tenant;
import tech.bprr.iam.tenant.internal.TenantService;

/**
 * Full-context integration tests against PostgreSQL. Uses Testcontainers by default; set IAM_TEST_DB_URL
 * (plus IAM_TEST_DB_USERNAME / IAM_TEST_DB_PASSWORD) to run against an existing database instead. Keycloak and
 * OPA are replaced by Mockito beans: their adapters are covered by contract tests, and these tests focus on BPRR
 * business behaviour.
 */
@SpringBootTest
@ActiveProfiles("test")
public abstract class IntegrationTestSupport {

    static PostgreSQLContainer postgres;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        String url = System.getenv("IAM_TEST_DB_URL");
        if (url != null) {
            registry.add("spring.datasource.url", () -> url);
            registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("IAM_TEST_DB_USERNAME",
                    "bprr_iam"));
            registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("IAM_TEST_DB_PASSWORD",
                    "test"));
            return;
        }
        if (postgres == null) {
            postgres = new PostgreSQLContainer("postgres:17-alpine");
            postgres.start();
        }
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @MockitoBean
    protected KeycloakAdminClient keycloak;

    @MockitoBean
    protected PolicyEngine policyEngine;

    @Autowired
    protected TenantService tenantService;

    @Autowired
    protected IdentityDirectory identities;

    @Autowired
    protected AuthorizationService authorization;

    @BeforeEach
    void stubInfrastructure() {
        lenient().when(keycloak.realmExists(anyString())).thenReturn(false);
        lenient().when(keycloak.createUser(anyString(), any())).thenAnswer(i -> UUID.randomUUID().toString());
        lenient().when(keycloak.getUser(anyString(), anyString())).thenAnswer(i -> new tech.bprr.iam.integration
                .keycloak.KeycloakModels.UserRepresentation(i.getArgument(1), "u", null, null, null, true, false,
                Map.of(), List.of(), 0L));
        lenient().when(keycloak.userSessions(anyString(), anyString())).thenReturn(List.of());
        lenient().when(policyEngine.evaluate(any())).thenReturn(new PolicyDecision(true, List.of(), List.of()));
    }

    @Autowired
    protected org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    /** Lets asynchronous module listeners of this test finish before the next test re-stubs the mocks. */
    @AfterEach
    void drainEvents() {
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (System.nanoTime() < deadline) {
            Long open = jdbcTemplate.queryForObject("SELECT count(*) FROM public.event_publication "
                    + "WHERE completion_date IS NULL AND publication_date > now() - interval '2 minutes'", Long.class);
            if (open == null || open == 0) {
                return;
            }
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    @AfterEach
    void clearContexts() {
        SecurityContextHolder.clearContext();
        TenantContext.clear();
    }

    protected Tenant onboard(String prefix) {
        String slug = prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
        return tenantService.onboard(new TenantService.OnboardCommand(slug, "Tenant " + slug, Tenant.Kind.WORKFORCE,
                null, false, "admin@" + slug + ".example", "Ada", "Admin", null));
    }

    /** Authenticates as an identity of the tenant with its real, server-computed permissions. */
    protected void actAs(UUID tenantId, UUID identityId) {
        TenantContext.set(tenantId);
        var access = authorization.effectiveAccess(identityId);
        CurrentActor actor = new CurrentActor(tenantId, identityId, "sub-" + identityId, "user", access.permissions(),
                access.scopedPermissions(), false, Set.of("pwd", "otp"), "1", "bprr-portal");
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(actor, null,
                access.permissions().stream().map(SimpleGrantedAuthority::new).toList()));
    }

    protected UUID adminOf(Tenant t) {
        return TenantContext.callAs(t.getId(), () -> identities.findByIdentifier("EMAIL", t.getAdminEmail())
                .orElseThrow().id());
    }

    protected static void await(String what, BooleanSupplier condition) {
        long deadline = System.nanoTime() + Duration.ofSeconds(15).toNanos();
        while (System.nanoTime() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
        throw new AssertionError("Timed out waiting for: " + what);
    }

    protected static <T> T inTenant(UUID tenantId, Callable<T> work) {
        return TenantContext.callAs(tenantId, work);
    }

    protected static Map<String, Object> none() {
        return Map.of();
    }
}
