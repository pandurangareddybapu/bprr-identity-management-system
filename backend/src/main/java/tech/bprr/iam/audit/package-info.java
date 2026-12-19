/**
 * Tamper-evident, append-only audit trail. Every module records security-relevant actions through
 * {@link tech.bprr.iam.audit.AuditLog}; events are hash-chained per tenant and protected by database triggers.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Audit and compliance")
package tech.bprr.iam.audit;
