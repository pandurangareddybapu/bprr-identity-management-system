# BPRR.TECH Identity and Access Management Platform

Multi-tenant enterprise IAM for BPRR.TECH: identity lifecycle, authentication and SSO (via Keycloak),
authorization (RBAC + ABAC with Open Policy Agent), identity governance, provisioning, federation, privileged
access workflows, risk, audit, privacy, notifications and reporting, with an administrator / self-service /
approver / developer web portal.

The platform follows the build specification's core rule: **it does not implement cryptography or identity
protocols itself**. Keycloak owns credentials, MFA, passkeys, sessions, OIDC/OAuth 2.0/SAML and brokering;
OPA evaluates policy; OpenBao encrypts stored secrets; midPoint/SCIM/LDAP targets receive provisioning.
BPRR owns the business workflows, governance experience, administration, tenant configuration, reporting and
integration orchestration.

| Component | Path | Stack |
|---|---|---|
| API (modular monolith, 24 modules) | `backend/` | Java 25, Spring Boot 4.2, Spring Modulith 2.2, Spring Security 7, JPA/Hibernate 7, Flyway, PostgreSQL, Kafka, Valkey, Resilience4j, MapStruct |
| Mobile app | `mobile/` | Expo SDK 58, React Native 0.88, TypeScript, Expo Router, expo-auth-session (PKCE), SecureStore, LocalAuthentication |
| Web portal | `web/` | React 19, TypeScript, Vite, MUI, React Router, TanStack Query, Zustand, React Hook Form + Zod, Axios, oidc-client-ts |
| Policies | `deploy/opa/policies` | Rego (OPA 1.x) with unit tests |
| Local stack | `deploy/compose` | Docker Compose: PostgreSQL, Keycloak, OPA, OpenBao, Valkey, Kafka, Mailpit |
| Kubernetes | `deploy/helm/bprr-iam`, `deploy/argocd` | Helm chart (hardened), Argo CD application |
| CI/CD | `Jenkinsfile` | Build, tests, OPA tests, Trivy, SBOM, Harbor, GitOps promotion |

## Quick start (local)

Prerequisites: Docker, Java 25, Node 22.

```bash
cd deploy/compose && cp .env.example .env   # fill every value; never commit .env
```

```bash
docker compose up -d postgres keycloak opa openbao openbao-init valkey kafka mailpit
```

```bash
KC_CONTAINER=bprr-iam-keycloak-1 ../keycloak/bootstrap.sh   # creates the admin service client and first platform operator
```

Put the printed client secret into `.env` as `IAM_KEYCLOAK_ADMIN_CLIENT_SECRET`, then:

```bash
docker compose up -d --build iam-api web
```

Open http://localhost:5173, organisation `platform`, sign in as the operator (TOTP enrolment is mandatory),
onboard a tenant, and complete the invitation email in Mailpit (http://localhost:8025).

## Tests

```bash
cd backend && mvn verify                       # unit, modularity, Testcontainers integration tests
```

```bash
opa test deploy/opa/policies -v
```

```bash
cd web && npm ci && npm run lint && npm run typecheck && npx vitest run
```

```bash
cd mobile && npm ci && npm run typecheck && npm run lint && npm test
```

```bash
cd web && npx playwright test                  # end-to-end against a running stack (see e2e/onboarding.spec.ts for env vars)
```

Without Docker, integration tests can target an existing database: set `IAM_TEST_DB_URL`,
`IAM_TEST_DB_USERNAME`, `IAM_TEST_DB_PASSWORD`.

## Documentation

- [Architecture](docs/architecture.md) and [ADRs](docs/adr)
- [Security model](docs/security.md)
- [API guide](docs/api.md)
- [Operations runbook](docs/operations.md)
- [Licence inventory](docs/licenses.md)
- [Implementation status and roadmap](docs/status.md)
