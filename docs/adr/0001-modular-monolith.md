# ADR-0001: Modular monolith for BPRR business capabilities

Status: accepted

Context: the specification asks for clear module boundaries but warns against premature microservices.
Decision: a single Spring Boot deployable with 24 Spring Modulith modules. Boundaries are enforced by
`ModularityTests` (no cycles, no access to `internal` packages). Modules communicate through root-package APIs
and domain events; schemas are separated per module.
Consequences: one deployment and transaction boundary keeps workflows consistent; any module can later be
extracted because events are already externalised and APIs are explicit. Identity infrastructure (Keycloak,
OPA, OpenBao, midPoint, Kafka) is deployed independently.
