# ADR-0002: One Keycloak realm per tenant

Status: accepted

Context: tenants need independent login branding, password/MFA policies, identity providers, LDAP federation,
clients and session limits. The spec warns that realms alone do not isolate business data.
Decision: each tenant gets realm `t-<slug>`, created from a secure template (brute-force protection, password
policy, TOTP/WebAuthn, short access tokens, refresh token rotation, event logging, PKCE-only public clients,
audience and `tenant_id` mappers, SMTP). Platform operators use the separate `bprr-platform` realm and can only
manage tenant lifecycle. Business data isolation is enforced independently in BPRR (`tenant_id` +
Hibernate tenant filter + tenant bound from the token issuer, never from a header).
Consequences: strong separation and per-tenant configuration; realm count grows with tenants (Keycloak sizes
well into thousands of realms, but capacity must be load-tested — see status.md). Keycloak Organizations could
be evaluated later for very large numbers of small B2B tenants.
