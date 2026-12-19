# Licence inventory (verify before adoption)

The specification requires verifying exact version, edition, plugins and transitive dependencies. This table
records the intended components and their licences as generally published; **confirm each at the pinned
version before production use** and keep the CycloneDX SBOMs produced by CI (`backend/target/bom.json`,
web image SBOM) with each release.

| Component | Use | Licence (to verify) |
|---|---|---|
| Spring Boot / Framework / Security / Modulith / Data | API | Apache-2.0 |
| Hibernate ORM | persistence | Apache-2.0 |
| Flyway (community) | migrations | Apache-2.0 |
| PostgreSQL JDBC | driver | BSD-2-Clause |
| Resilience4j, MapStruct, springdoc-openapi, Caffeine | API | Apache-2.0 |
| UnboundID LDAP SDK | LDAP connector | Apache-2.0 / GPLv2 / LGPLv2.1 (choose Apache-2.0) |
| Keycloak | authentication | Apache-2.0 |
| Open Policy Agent | policy | Apache-2.0 |
| OpenBao | secrets/encryption | MPL-2.0 |
| Evolveum midPoint | IGA/provisioning (external) | EUPL-1.2 / Apache-2.0 (check edition) |
| PostgreSQL | database | PostgreSQL License |
| Valkey | cache/rate limiting | BSD-3-Clause |
| Apache Kafka | events | Apache-2.0 |
| React, React Router, TanStack Query, Zustand, React Hook Form, Zod, Axios, oidc-client-ts, Vite | web | MIT |
| MUI (core packages only) | web UI | MIT (MUI X Pro/Premium not used) |
| NGINX (unprivileged image) | static hosting | BSD-2-Clause |
| Prometheus, Grafana OSS, Jaeger, OpenTelemetry | observability | Apache-2.0 / AGPL-3.0 (Grafana) |
| Mailpit | local dev mail only | MIT |
| Trivy | scanning | Apache-2.0 |

Grafana OSS is AGPL-3.0: running it unmodified internally is common, but review obligations with counsel.
No commercial-only runtime dependency or paid activation is required.
