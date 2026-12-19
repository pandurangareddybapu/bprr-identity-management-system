package bprr.authz_test

import rego.v1

import data.bprr.authz

base := {
	"subject": {"id": "s", "type": "EMPLOYEE", "status": "ACTIVE", "privileged": false, "tenant": "t1"},
	"resource": {"type": "identity", "id": "r", "tenant": "t1", "attributes": {}},
	"action": "read",
	"context": {"riskLevel": "LOW", "ip": "10.1.2.3", "mfa": false},
	"policy": {
		"requireMfaForPrivileged": true, "denyAboveRiskLevel": "HIGH", "stepUpAboveRiskLevel": "MEDIUM",
		"allowedNetworks": [], "businessHours": {"enabled": false},
	},
	"hour": 12,
}

test_allows_normal_request if {
	d := authz.decision with input as base
	d.allow
	d.reasons == []
}

test_denies_cross_tenant if {
	d := authz.decision with input as object.union(base, {"resource": {"type": "identity", "tenant": "t2"}})
	not d.allow
	"cross_tenant" in d.reasons
}

test_denies_inactive_subject if {
	d := authz.decision with input as object.union(base, {"subject": object.union(base.subject, {"status": "LOCKED"})})
	"subject_inactive" in d.reasons
}

test_privileged_requires_mfa if {
	priv := object.union(base, {"subject": object.union(base.subject, {"privileged": true})})
	d := authz.decision with input as priv
	"mfa_required" in d.reasons
	d2 := authz.decision with input as object.union(priv, {"context": object.union(base.context, {"mfa": true})})
	d2.allow
}

test_critical_risk_denied_medium_needs_step_up if {
	d := authz.decision with input as object.union(base, {"context": object.union(base.context, {"riskLevel": "CRITICAL"})})
	"risk_too_high" in d.reasons
	m := authz.decision with input as object.union(base, {"context": object.union(base.context, {"riskLevel": "MEDIUM"})})
	m.allow
	"step_up_authentication" in m.obligations
}

test_network_allowlist if {
	p := object.union(base, {"policy": object.union(base.policy, {"allowedNetworks": ["192.168.0.0/16"]})})
	d := authz.decision with input as p
	"network_not_allowed" in d.reasons
	ok := authz.decision with input as object.union(p, {"context": object.union(base.context, {"ip": "192.168.4.4"})})
	ok.allow
}

test_business_hours if {
	p := object.union(base, {"policy": object.union(base.policy, {"businessHours": {"enabled": true, "start": 8, "end": 18}})})
	d := authz.decision with input as object.union(p, {"hour": 22})
	"outside_business_hours" in d.reasons
	ok := authz.decision with input as object.union(p, {"hour": 9})
	ok.allow
}
