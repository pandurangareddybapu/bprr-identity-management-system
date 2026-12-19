# ADR-0005: Provisioning through connectors; midPoint as IGA engine

Status: accepted

Decision: BPRR computes the desired state (account + entitlements) from roles and lifecycle and pushes it
through connectors: SCIM 2.0, LDAP, and Evolveum midPoint REST. midPoint is the engine for complex downstream
provisioning and reconciliation; BPRR does not reimplement its connector framework. BPRR runs lightweight
certification campaigns for the governance experience; midPoint certification can be adopted later if needed.
Consequences: idempotent, retryable jobs with a dead-letter queue; target-specific mapping stays configurable.
