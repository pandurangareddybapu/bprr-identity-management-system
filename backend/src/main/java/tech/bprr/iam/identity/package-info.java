/**
 * Identity registry and account management: immutable identity ids, types, profiles, identifiers,
 * relationships, lifecycle state machine with history, duplicate detection and merge, search and bulk
 * operations. Accounts are mirrored to the tenant's Keycloak realm, which owns credentials.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Identity registry")
package tech.bprr.iam.identity;
