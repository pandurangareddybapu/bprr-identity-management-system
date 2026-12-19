# Operations runbook

## Deployment
- Images are built and scanned by Jenkins, pushed to Harbor and promoted by updating
  `deploy/helm/bprr-iam/values.yaml`; Argo CD syncs the `identity` namespace.
- Secrets come from an existing Kubernetes secret (External Secrets / OpenBao agent): database credentials,
  Keycloak admin client secret, OpenBao token (prefer Kubernetes auth), SMTP and SMS credentials.
- Database migrations (Flyway) run at start-up; they are forward-only. Take a backup before upgrades.
- Pods run as non-root with a read-only root filesystem, dropped capabilities, seccomp, network policies,
  PDB (min 2) and HPA. Probes: `/actuator/health/liveness|readiness` on the management port 8081.

## Health and monitoring
- `/actuator/health/dependencies` (management port) reports Keycloak, OPA, OpenBao, Valkey and SMTP.
- Metrics at `/actuator/prometheus`; alerts in the chart's `PrometheusRule` (instance down, 5xx rate,
  provisioning dead jobs, Keycloak circuit open). Traces via OTLP (`OTEL_EXPORTER_OTLP_TRACES_ENDPOINT`).
- Logs include `[correlationId]`; every API error returns the same id to the caller.
- Operational dashboards: tenant `/admin/operations`, platform `/platform/operations` (outbox backlog, dead jobs).

## Background jobs (all multi-replica safe)
| Job | Default schedule |
|---|---|
| Provisioning worker / stale-job release | every 5 s / 5 min |
| Notification dispatcher | every 10 s |
| Auth-event ingestion from Keycloak | every 1 min |
| Assignment expiry | every 1 min |
| Workflow SLA reminders/escalation/expiry | every 5 min |
| Lifecycle start/end dates | hourly |
| Governance scan + overdue campaigns | daily 03:00 |
| Audit retention | daily 02:30 |
| Secret-rotation reminders | daily 06:15 |
Disable all with `iam.scheduling.enabled=false` (e.g. for a maintenance replica).

## Failure handling
- Provisioning failures retry with exponential backoff (8 attempts) and then land in DEAD; fix the cause and
  use *Retry* in the portal or `POST /provisioning/jobs/{id}/retry`.
- Domain events that could not be delivered stay incomplete and are resubmitted at restart; monitor
  `outboxIncomplete`.
- Tenant onboarding is idempotent: `POST /platform/tenants/{id}/retry` after fixing the cause (e.g. SMTP).
- Keycloak/OPA/OpenBao outages trip circuit breakers; authorization decisions fail closed.

## Backup and recovery
- PostgreSQL: pgBackRest with WAL archiving and point-in-time recovery; back up the Keycloak database with the
  same policy (both are needed for a consistent restore). Test restores quarterly.
- OpenBao: back up its storage and unseal/recovery keys separately; without the transit key, connector
  credentials must be re-entered.
- Audit: export evidence before retention expiry and replicate to object storage with object lock.

## Key and secret rotation
- Keycloak realm keys: rotate via Keycloak key providers (tokens validate against JWKS automatically).
- Admin client secret: regenerate in Keycloak, update the secret, restart pods.
- OpenBao transit key: `bao write -f transit/keys/bprr-iam/rotate`; existing ciphertext stays decryptable.
- Application client secrets: owners rotate in the developer portal; reminders after 90 days.
