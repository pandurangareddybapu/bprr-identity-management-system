/**
 * Adapters to independently deployed identity infrastructure: Keycloak (authentication, SSO, federation),
 * Open Policy Agent (policy decisions) and OpenBao (encryption services). Integration happens only through the
 * products' supported REST APIs; no other product's database is ever accessed directly.
 */
@org.springframework.modulith.ApplicationModule(type = org.springframework.modulith.ApplicationModule.Type.OPEN)
package tech.bprr.iam.integration;
