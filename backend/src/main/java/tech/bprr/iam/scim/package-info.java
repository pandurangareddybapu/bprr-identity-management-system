/**
 * Inbound SCIM 2.0 service provider (RFC 7643/7644) so HR systems and identity sources can push users and group
 * membership into BPRR. Groups map to requestable or application roles; members map to role assignments.
 */
@org.springframework.modulith.ApplicationModule(displayName = "SCIM 2.0 service provider")
package tech.bprr.iam.scim;
