/**
 * Provisioning: connector framework (SCIM 2.0, LDAP/FreeIPA/OpenLDAP, Evolveum midPoint REST), desired-state
 * account and group synchronisation driven by lifecycle and access events, idempotent jobs with retries and
 * backoff, failure (dead-letter) queue with manual remediation, reconciliation and full history.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Provisioning")
package tech.bprr.iam.provisioning;
