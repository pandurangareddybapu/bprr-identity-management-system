# API guide

Base path `/api/v1`. Bearer access token from the tenant realm (audience `bprr-iam-api`). Errors are RFC 9457
problem details with `code`, `correlationId` and optional `fields`. Send/receive `X-Correlation-Id`.
OpenAPI is served at `/v3/api-docs` and Swagger UI at `/swagger-ui.html` when `IAM_API_DOCS=true` (local profile).

| Area | Endpoints |
|---|---|
| Discovery (public) | `GET /public/tenants/{slug}/login-config`, `GET /public/tenants/{slug}/idp-hint?email=`, `GET /public/platform/login-config` |
| Self-service | `GET /me`, `PATCH /me/profile`, `GET /me/access`, `GET/POST/DELETE /me/sessions…`, `GET/POST /me/devices…`, `GET/POST/DELETE /me/ssh-keys`, `GET/PUT /me/consents/{purpose}`, `GET /me/notifications`, `GET/POST/DELETE /me/delegations` |
| Identities | `GET/POST /identities`, `GET /identities/{id}`, `PATCH …/profile`, `POST …/lifecycle`, `…/history`, `…/identifiers`, `…/relationships`, `PUT …/manager`, `POST …/invite`, `POST …/recovery`, `GET …/duplicates`, `POST /identities/merge`, `POST /identities/bulk/import` (CSV), `POST /identities/bulk/status` |
| Workforce | `POST /workforce/joiners`, `PATCH /workforce/engagements/{id}`, `POST …/terminate`, `POST /workforce/hr-feed`, `…/birthright-rules` |
| Organization | `/organization/units`, `/organization/locations`, `/organization/job-roles` |
| Applications | `/applications`, `…/{id}/clients`, `…/rotate-secret`, `…/apis`, `…/scopes`, `…/entitlements`, `…/status` |
| Authorization | `/permissions`, `/roles`, `/roles/requestable`, `/identities/{id}/assignments`, `DELETE /assignments/{id}`, `/sod/rules`, `/sod/check`, `/sod/exceptions`, `/jit/eligibilities`, `/jit/activations`, `POST /authz/decisions` (PDP for other products), `/authz/policies` (versioned ABAC parameters, test, activate with four-eyes) |
| Access requests & approvals | `/access-requests`, `/access-requests/mine`, `…/cancel`, `…/resubmit`, `/approvals/tasks`, `…/decision`, `…/reassign`, `/approvals/processes/{id}` |
| Governance | `/governance/reviews` (create, launch, complete, cancel, items, evidence CSV), `/governance/my-review-items`, `/governance/review-items/{id}/decision`, `/governance/findings` |
| Provisioning | `/provisioning/connectors` (create/update/enable/test/reconcile), `/provisioning/jobs` (retry/cancel), `/provisioning/identities/{id}/accounts` |
| SCIM 2.0 (inbound) | `/scim/v2/ServiceProviderConfig`, `/ResourceTypes`, `/Schemas`, `/Users` (filter `eq`, CRUD, PATCH), `/Groups` (list, get, PATCH members) |
| Federation | `/federation/identity-providers/oidc`, `/…/saml`, `/federation/directories` (+ `/sync`) |
| Privileged | `/privileged/requests` (+ cancel, revoke, post-review), `/privileged/identities`, `/privileged/authorized-keys?username=` |
| Sessions & risk | `/identities/{id}/sessions`, `/identities/{id}/devices`, `/risk/identities/{id}` (+ override, timeline), `/risk/alerts` |
| Audit, privacy, reports | `/audit/events`, `/audit/events/export`, `POST /audit/verify`, `/privacy/purposes`, `/privacy/requests`, `/reports`, `/reports/summary`, `/reports/{name}/export` |
| Administration | `/tenant`, `/tenant/domains`, `/admin/feature-flags`, `/admin/operations`, `/platform/tenants` (operators), `/platform/operations` |

Machine clients (HR systems, other products) use a `MACHINE_TO_MACHINE` client; its service-account identity is
created automatically and is granted permissions through roles like any identity (e.g. `scim:provision`,
`workforce:hr-ingest`, `authz:decide`).
