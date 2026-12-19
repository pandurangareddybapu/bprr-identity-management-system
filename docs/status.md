# Implementation status

## Source document
The provided PDF contains sections 1–6 (product definition, goals, technology baseline, modules A–U,
architecture, data model). Sections 7–15 (API standards, UX, security baseline, operations, testing, roadmap,
artifacts, acceptance criteria, master prompt) are listed in its table of contents but not included; they were
implemented from the principles stated in sections 1–6 and common enterprise practice. Please share the full
document to reconcile any differences.

## Delivered
- Backend: all 24 suggested modules with real integrations (Keycloak Admin REST, OPA, OpenBao Transit, SCIM 2.0,
  LDAP, midPoint REST, SMTP, generic SMS webhook, Kafka externalisation) — no mocks in production code.
- Web portal: self-service, approver, administrator, developer (application owner) and platform operator views.
- Mobile app (`mobile/`, Expo SDK 58 / React Native 0.88): PKCE sign-in, keystore-protected refresh token,
  biometric unlock and approval confirmation, device registration, approvals, reviews, access requests, account.
  Verified: typecheck, lint, 12 Jest tests, Android and iOS bundles built with Metro/Hermes.
- Policies: Rego with unit tests. Deployment: Dockerfiles, Compose, Keycloak bootstrap, Helm, Argo CD, Jenkins.
- Verification performed:
  - 45 backend tests (unit, Spring Modulith boundaries, PostgreSQL integration incl. tenant isolation, approvals,
    SoD, lifecycle, audit tamper detection, HTTP authorization) — passing.
  - 7 OPA policy tests, 8 web unit tests — passing.
  - Playwright end-to-end run against real Keycloak 26.4, OPA 1.4, PostgreSQL 16 and SMTP: operator sign-in with
    PKCE and TOTP enrolment, tenant onboarding (realm creation, invitation email), tenant admin sign-in, identity
    creation/activation, audit-chain verification — passing.
  - Helm chart lint/render — passing. Docker images were not built here (no Docker daemon); build in CI.

## Not yet delivered / next steps
1. Mobile app follow-ups: app icons/splash, push notifications (Expo Notifications + a BPRR push channel), and
   on-device testing on real iOS/Android hardware (only unit tests and Metro bundling were run here).
2. Terraform for cloud infrastructure (Kubernetes, managed PostgreSQL, object storage) — not included.
3. Storybook component catalogue; OWASP ZAP and k6/Gatling stages in the pipeline.
4. Spring Batch was not needed (bulk operations use per-row transactions with job records); Flowable was not
   adopted (the approval engine covers the specified behaviours) — revisit if BPMN modelling is required.
5. Kafka consumers in other BPRR products; WebAuthn-first passwordless flow configuration per tenant;
   role mining (explicitly "later" in the spec); midPoint-native certification if required.
6. Capacity testing of realm-per-tenant at the expected tenant count; i18n of the portal beyond English.
