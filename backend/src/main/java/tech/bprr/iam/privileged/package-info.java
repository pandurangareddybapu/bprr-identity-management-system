/**
 * Privileged access workflows: identification of privileged identities, approved time-bound elevation,
 * emergency break-glass with mandatory post-review, SSH public key governance and privileged access reporting.
 * This is not a complete PAM product (no session recording or credential vaulting); integrate a dedicated
 * open-source PAM after evaluation (see docs/adr/0006-privileged-access.md).
 */
@org.springframework.modulith.ApplicationModule(displayName = "Privileged access")
package tech.bprr.iam.privileged;
