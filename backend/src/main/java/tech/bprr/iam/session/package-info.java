/**
 * Sessions and devices. Keycloak remains authoritative for sessions; BPRR lists and revokes them through the
 * admin API, ingests authentication events, enforces the tenant concurrent-session policy, and keeps a trusted
 * device registry with history.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Sessions and devices")
package tech.bprr.iam.session;
