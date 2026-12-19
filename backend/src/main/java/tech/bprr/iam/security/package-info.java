/**
 * API security: OAuth 2.0 resource server accepting access tokens only from Keycloak realms of active tenants
 * (plus the platform realm), mapping tokens to BPRR identities and permissions, method-security expressions,
 * CORS, security headers and rate limiting.
 */
@org.springframework.modulith.ApplicationModule(displayName = "API security")
package tech.bprr.iam.security;
