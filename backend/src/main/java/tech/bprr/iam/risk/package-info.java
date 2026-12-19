/**
 * Risk and security signals: failed logins, brute force, lockouts, new IPs and devices, privileged activity.
 * Scoring is a transparent, documented weighted sum with time decay; every score carries its factor breakdown,
 * never uses personal or protected attributes, and can be overridden by a human with a recorded reason.
 */
@org.springframework.modulith.ApplicationModule(displayName = "Risk and security")
package tech.bprr.iam.risk;
