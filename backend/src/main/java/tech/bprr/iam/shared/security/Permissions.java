package tech.bprr.iam.shared.security;

import java.util.List;

/**
 * System permission catalog for the IAM platform itself ({@code resource:action}). Seeded into every tenant;
 * enforced server-side with method security. Frontend visibility derives from the same catalog but is never
 * relied upon for security.
 */
public final class Permissions {

    private Permissions() {
    }

    public static final String IDENTITY_READ = "identity:read";
    public static final String IDENTITY_MANAGE = "identity:manage";
    public static final String IDENTITY_LIFECYCLE = "identity:lifecycle";
    public static final String IDENTITY_MERGE = "identity:merge";
    public static final String IDENTITY_BULK = "identity:bulk";
    public static final String ORG_READ = "organization:read";
    public static final String ORG_MANAGE = "organization:manage";
    public static final String WORKFORCE_MANAGE = "workforce:manage";
    public static final String HR_INGEST = "workforce:hr-ingest";
    public static final String APP_READ = "application:read";
    public static final String APP_MANAGE = "application:manage";
    public static final String APP_CREDENTIALS = "application:credentials";
    public static final String ROLE_READ = "role:read";
    public static final String ROLE_MANAGE = "role:manage";
    public static final String ROLE_ASSIGN = "role:assign";
    public static final String POLICY_MANAGE = "policy:manage";
    public static final String AUTHZ_DECIDE = "authz:decide";
    public static final String ACCESS_REQUEST_ADMIN = "access-request:admin";
    public static final String APPROVE_PRIVILEGED = "access-request:approve-privileged";
    public static final String WORKFLOW_ADMIN = "workflow:admin";
    public static final String REVIEW_MANAGE = "review:manage";
    public static final String GOVERNANCE_READ = "governance:read";
    public static final String PROVISIONING_MANAGE = "provisioning:manage";
    public static final String SCIM_PROVISION = "scim:provision";
    public static final String FEDERATION_MANAGE = "federation:manage";
    public static final String PRIVILEGED_MANAGE = "privileged:manage";
    public static final String SESSION_MANAGE = "session:manage";
    public static final String RISK_MANAGE = "risk:manage";
    public static final String AUDIT_READ = "audit:read";
    public static final String AUDIT_EXPORT = "audit:export";
    public static final String PRIVACY_MANAGE = "privacy:manage";
    public static final String NOTIFICATION_MANAGE = "notification:manage";
    public static final String REPORT_READ = "report:read";
    public static final String TENANT_ADMIN = "tenant:admin";

    /** Platform-operator authority (platform realm only), never granted inside a tenant. */
    public static final String PLATFORM_OPERATOR = "platform:operator";

    public static final List<String> SYSTEM_CATALOG = List.of(IDENTITY_READ, IDENTITY_MANAGE, IDENTITY_LIFECYCLE,
            IDENTITY_MERGE, IDENTITY_BULK, ORG_READ, ORG_MANAGE, WORKFORCE_MANAGE, HR_INGEST, APP_READ, APP_MANAGE,
            APP_CREDENTIALS, ROLE_READ, ROLE_MANAGE, ROLE_ASSIGN, POLICY_MANAGE, AUTHZ_DECIDE, ACCESS_REQUEST_ADMIN,
            APPROVE_PRIVILEGED, WORKFLOW_ADMIN, REVIEW_MANAGE, GOVERNANCE_READ, PROVISIONING_MANAGE, SCIM_PROVISION,
            FEDERATION_MANAGE, PRIVILEGED_MANAGE, SESSION_MANAGE, RISK_MANAGE, AUDIT_READ, AUDIT_EXPORT,
            PRIVACY_MANAGE, NOTIFICATION_MANAGE, REPORT_READ, TENANT_ADMIN);
}
