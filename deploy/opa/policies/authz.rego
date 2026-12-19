# BPRR attribute-based conditions evaluated after server-side RBAC has already granted the permission.
# Input contract (built by PolicyService):
#   subject:  {id, type, status, privileged, tenant}
#   resource: {type, id, tenant, attributes}
#   action:   string
#   context:  {riskLevel, ip, mfa, time, ...}
#   policy:   tenant parameters (versioned in BPRR): requireMfaForPrivileged, denyAboveRiskLevel,
#             stepUpAboveRiskLevel, allowedNetworks, businessHours{enabled,start,end,timezone}
#   hour:     current hour in the policy time zone
package bprr.authz

import rego.v1

risk_rank := {"NONE": 99, "LOW": 0, "MEDIUM": 1, "HIGH": 2, "CRITICAL": 3}

default risk_level := "LOW"

risk_level := input.context.riskLevel if input.context.riskLevel

deny contains "cross_tenant" if input.subject.tenant != input.resource.tenant

deny contains "subject_inactive" if not input.subject.status in {"ACTIVE", "INVITED"}

deny contains "risk_too_high" if {
	threshold := object.get(input.policy, "denyAboveRiskLevel", "HIGH")
	threshold != "NONE"
	risk_rank[risk_level] > risk_rank[threshold]
}

deny contains "mfa_required" if {
	object.get(input.policy, "requireMfaForPrivileged", true)
	input.subject.privileged
	not object.get(input.context, "mfa", false)
}

deny contains "network_not_allowed" if {
	networks := object.get(input.policy, "allowedNetworks", [])
	count(networks) > 0
	ip := object.get(input.context, "ip", "")
	not ip_allowed(networks, ip)
}

ip_allowed(networks, ip) if {
	some cidr in networks
	net.cidr_contains(cidr, ip)
}

deny contains "outside_business_hours" if {
	bh := object.get(input.policy, "businessHours", {})
	object.get(bh, "enabled", false)
	not within_hours(bh)
}

within_hours(bh) if {
	input.hour >= object.get(bh, "start", 0)
	input.hour < object.get(bh, "end", 24)
}

obligations contains "step_up_authentication" if {
	threshold := object.get(input.policy, "stepUpAboveRiskLevel", "MEDIUM")
	risk_rank[risk_level] >= risk_rank[threshold]
	count(deny) == 0
}

decision := {
	"allow": count(deny) == 0,
	"reasons": sort([r | some r in deny]),
	"obligations": sort([o | some o in obligations]),
}
