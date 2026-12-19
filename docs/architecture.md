# Architecture

## System map

```
Users / administrators ──► Web portal (SPA, PKCE) ─┐
Mobile app (planned, PKCE client provisioned) ─────┤
Other BPRR products (PDP, events) ─────────────────┤
HR / identity sources (SCIM 2.0, HR feed) ─────────┤
                                                   ▼
                       Ingress (NGINX/APISIX, TLS, WAF optional)
                                                   ▼
               BPRR IAM API — Spring Boot modular monolith (stateless, N replicas)
        ┌──────────────┬──────────────┬──────────────┬──────────────┬─────────────┐
        ▼              ▼              ▼              ▼              ▼             ▼
   PostgreSQL     Keycloak        OPA           OpenBao        Kafka         Valkey
  (BPRR schemas,  (realm per      (ABAC         (Transit       (domain       (rate
   outbox, audit)  tenant; SSO,    decisions)    encryption)    events)       limits)
                   MFA, sessions,
                   federation)
        Provisioning targets: SCIM 2.0 apps · LDAP/FreeIPA/OpenLDAP · Evolveum midPoint (REST)
        Observability: OpenTelemetry → Jaeger/collector · Prometheus · Grafana · structured logs with correlation ids
```

No component writes to another product's database; every integration uses supported REST APIs, protocols or
events (spec §5).

## Modules (Spring Modulith, verified by `ModularityTests`)

| Module | Responsibility (spec section) |
|---|---|
| `shared` | Tenant context, ids (UUIDv7), errors (RFC 9457), pagination, CSV, SPIs |
| `integration` | Keycloak Admin REST client and realm template, OPA client, OpenBao Transit / local AES-GCM cipher, health |
| `security` | Resource server: multi-issuer JWT validation per tenant realm, actor resolution, `@authz` expressions, rate limiting |
| `tenant` | U – onboarding saga, suspension, domains (DNS TXT verification), branding, policies, quotas |
| `identity` | A, B – registry, identifiers, relationships, lifecycle state machine, duplicates/merge, bulk, Keycloak account sync |
| `organization` | C – legal entities … teams, locations, job roles |
| `lifecycle` | D – joiner/mover/leaver, HR feed, start/end dates, sponsors, birthright rules |
| `application` | H – catalog, OAuth clients (Keycloak), redirect allowlists, API scopes/audiences, service accounts, rotation, entitlements |
| `authorization` | G – permissions, RBAC + hierarchy, scoped (delegated) admin, temporary/JIT, SoD, versioned ABAC policy, PDP API |
| `workflow` | P – multi-stage approvals, quorum, delegation, SLA reminders, escalation, expiry |
| `accessrequest` | I – access requests, SoD checks, approval chains, time-bound fulfilment, resubmission |
| `governance` | I – certification campaigns, auto-revocation, dormant/orphan/SoD findings, evidence |
| `provisioning` | J – SCIM/LDAP/midPoint connectors, desired-state jobs, retries, dead-letter queue, reconciliation |
| `scim` | J – inbound SCIM 2.0 service provider (Users, Groups) |
| `federation` | K – OIDC/SAML IdPs, claim mappers, home-realm discovery, LDAP/FreeIPA/OpenLDAP user federation |
| `privileged` | L – approved elevation, break-glass with post-review, SSH key governance, privileged reporting |
| `session` | M – sessions (Keycloak authoritative), concurrent-session policy, devices, auth-event ingestion |
| `risk` | N – explainable signals and scoring, alerts, automatic lock with human override |
| `audit` | O – append-only hash-chained audit, export, retention with checkpoints, verification |
| `privacy` | O – consent purposes/versions, data-subject requests (access, export, erasure with approval) |
| `notification` | Q – templates/localisation, email (SMTP), pluggable SMS, in-app, retries, event rules |
| `reporting` | T – tenant-scoped reports and CSV export |
| `admin` | R – feature flags, tenant and platform operations dashboards |

Module dependency rules: modules expose an API in their root package (interfaces, records, events); everything
under `internal`/`web` is private. Cross-cutting needs that would create cycles use SPIs in `shared`
(`TenantRegistry`, `SubjectAttributesProvider`, `RiskLevelProvider`).

## Data ownership

PostgreSQL schemas per module (`tenant`, `identity`, `organization`, `lifecycle`, `application`, `authz`,
`workflow`, `access_request`, `governance`, `provisioning`, `federation`, `session`, `risk`, `privileged`,
`privacy`, `notification`, `admin`, `audit`). Every business table carries `tenant_id`; Hibernate discriminator
multi-tenancy (`@TenantId`) filters and stamps it automatically, and requests run with the tenant derived from
the validated token issuer. Credentials and authentication configuration live only in Keycloak; BPRR stores
references (Keycloak ids) and metadata. Connector credentials are stored only as OpenBao ciphertext.

## Events and consistency

Domain events are persisted with the business transaction in the Spring Modulith event publication registry
(transactional outbox), delivered to module listeners after commit with automatic resubmission on restart, and
externalised to Kafka topics (`bprr.iam.identity`, `…authorization`, `…lifecycle`, `…workflow`,
`…access-request`, `…application`) keyed by tenant. Listeners are idempotent (state checks, unique keys,
`ON CONFLICT`). Background jobs (provisioning, notifications) use `FOR UPDATE SKIP LOCKED` so any number of
replicas can run them.

See the ADRs for the key decisions.
