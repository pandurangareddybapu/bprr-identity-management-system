/**
 * Reporting read models: tenant-scoped, permission-protected aggregate queries across module schemas (CQRS read
 * side, justified because reports span modules and must not load aggregates). Read-only by construction.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Reporting")
package tech.bprr.iam.reporting;
