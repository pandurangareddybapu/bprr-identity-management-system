# BPRR Identity mobile app

React Native (Expo SDK 58, TypeScript) client for approvers and employees.

## Features
- **Sign-in:** OIDC authorization code + PKCE (S256) against the tenant's Keycloak realm with the public
  `bprr-mobile` client (created in every tenant realm, redirect `tech.bprr.iam:/oauthredirect`). MFA and passkeys
  are handled by Keycloak in the system browser.
- **Token handling:** the refresh token is stored in the iOS Keychain / Android Keystore
  (`WHEN_UNLOCKED_THIS_DEVICE_ONLY`, not backed up); access tokens stay in memory. Rotated refresh tokens are
  persisted immediately; sign-out revokes the refresh token at Keycloak.
- **Biometric lock:** opening the app with a stored session requires Face ID / fingerprint / device passcode.
  Approving a request requires a fresh local confirmation.
- **Device registry:** a random per-install key (only its hash leaves the device) registers the device with BPRR;
  devices can be trusted or revoked from the app or the web portal.
- **Screens:** approvals inbox (approve with biometric confirmation, reject with mandatory reason), access reviews
  (keep/remove), my access and access requests, account (profile, notifications, sessions, devices,
  sign out here / everywhere, link to Keycloak account security).

## Develop
```bash
npm ci
```
```bash
npx expo start            # use a development build: npx expo run:android | run:ios
```
The API server defaults to `extra.apiBaseUrl` in `app.json` and can be changed on the sign-in screen
(https only; http allowed for localhost / Android emulator `10.0.2.2`).

## Quality
```bash
npm run typecheck && npm run lint && npm test
```
```bash
npx expo export --platform android --platform ios   # bundles both platforms
```

## Release
Build signed binaries with EAS Build or the native projects from `npx expo prebuild`; keep signing keys out of
Git. Store-ready icons, splash screens and push notifications are not yet configured (see `docs/status.md`).
