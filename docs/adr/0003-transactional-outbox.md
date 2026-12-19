# ADR-0003: Transactional outbox via Spring Modulith event publication registry

Status: accepted

Decision: domain events are written to `event_publication` in the same transaction as the business change and
published after commit to module listeners and Kafka. Incomplete publications are resubmitted on restart;
completed ones are archived. Consumers must be idempotent.
Consequences: no dual-write inconsistency between PostgreSQL and Kafka; at-least-once delivery.
