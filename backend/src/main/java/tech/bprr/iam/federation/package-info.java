/**
 * Federation and directory integration: external OIDC and SAML identity providers, claim/attribute mapping,
 * home-realm discovery, and LDAP / FreeIPA / OpenLDAP user federation with group sync. All protocol handling
 * and trust configuration lives in Keycloak; BPRR stores metadata and orchestrates through the admin API.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Federation and directories")
package tech.bprr.iam.federation;
