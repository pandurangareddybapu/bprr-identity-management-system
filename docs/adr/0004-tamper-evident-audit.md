# ADR-0004: Hash-chained, append-only audit store

Status: accepted

Decision: audit events are stored in PostgreSQL with a per-tenant sequence and SHA-256 chain covering every
stored column; triggers reject UPDATE/DELETE/TRUNCATE except the retention job, which records a checkpoint so the
remaining chain stays verifiable. Sensitive keys are redacted before persistence. `/api/v1/audit/verify`
recomputes the chain.
Consequences: tampering by application users or a compromised app account is detected; a DBA with DDL rights
can still alter data, so production should also ship audit events to WORM/object-lock storage (see
operations.md).
