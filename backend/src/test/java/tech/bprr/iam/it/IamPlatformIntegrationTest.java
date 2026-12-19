package tech.bprr.iam.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import tech.bprr.iam.accessrequest.internal.AccessRequest;
import tech.bprr.iam.accessrequest.internal.AccessRequestService;
import tech.bprr.iam.audit.internal.AuditQueryService;
import tech.bprr.iam.authorization.AuthorizationService.AssignCommand;
import tech.bprr.iam.authorization.AuthorizationService.AssignmentSource;
import tech.bprr.iam.authorization.internal.Role;
import tech.bprr.iam.authorization.internal.RoleService;
import tech.bprr.iam.authorization.internal.SodService;
import tech.bprr.iam.identity.IdentityDirectory.CreateIdentity;
import tech.bprr.iam.identity.IdentitySummary;
import tech.bprr.iam.identity.IdentityType;
import tech.bprr.iam.identity.LifecycleStatus;
import tech.bprr.iam.lifecycle.internal.Employment;
import tech.bprr.iam.lifecycle.internal.WorkforceService;
import tech.bprr.iam.lifecycle.internal.WorkforceService.WorkerData;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.security.Permissions;
import tech.bprr.iam.tenant.internal.Tenant;
import tech.bprr.iam.workflow.internal.ApprovalTask;
import tech.bprr.iam.workflow.internal.WorkflowService;

class IamPlatformIntegrationTest extends IntegrationTestSupport {

    @Autowired RoleService roles;
    @Autowired SodService sod;
    @Autowired AccessRequestService accessRequests;
    @Autowired WorkflowService workflow;
    @Autowired WorkforceService workforce;
    @Autowired AuditQueryService auditQueries;
    @Autowired JdbcTemplate jdbc;

    @Test
    void onboardingProvisionsRealmSeedsCatalogAndGrantsAdministrator() {
        Tenant t = onboard("onb");
        assertThat(t.getStatus()).isEqualTo(Tenant.Status.ACTIVE);
        UUID admin = adminOf(t);
        inTenant(t.getId(), () -> {
            var access = authorization.effectiveAccess(admin);
            assertThat(access.permissions()).containsAll(Permissions.SYSTEM_CATALOG);
            assertThat(access.privileged()).isTrue();
            assertThat(identities.require(admin).externalSubject()).isNotNull();
            return null;
        });
        assertThat(auditQueries.verify(t.getId()).valid()).isTrue();
    }

    @Test
    void tenantDataIsIsolated() {
        Tenant a = onboard("iso-a");
        Tenant b = onboard("iso-b");
        UUID created = inTenant(a.getId(), () -> identities.create(new CreateIdentity(IdentityType.EMPLOYEE, "only-in-a",
                "Only", "A", null, "only@a.example", null, null, null, LifecycleStatus.ACTIVE, Map.of(), Map.of())).id());
        assertThat(inTenant(b.getId(), () -> identities.find(created))).isEmpty();
        assertThat(inTenant(b.getId(), () -> identities.findByIdentifier("EMAIL", "only@a.example"))).isEmpty();
        assertThat(inTenant(a.getId(), () -> identities.find(created))).isPresent();
        // The same username may exist independently in another tenant.
        inTenant(b.getId(), () -> identities.create(new CreateIdentity(IdentityType.EMPLOYEE, "only-in-a", null, null,
                null, null, null, null, null, LifecycleStatus.ACTIVE, Map.of(), Map.of())));
    }

    @Test
    void accessRequestRunsManagerAndOwnerApprovalAndGrantsTimeBoundRole() {
        Tenant t = onboard("ar");
        UUID admin = adminOf(t);
        actAs(t.getId(), admin);
        IdentitySummary manager = person("manager");
        IdentitySummary owner = person("owner");
        IdentitySummary employee = person("employee");
        identities.setManager(employee.id(), manager.id());
        Role role = roles.create("Finance Reader", "Read finance reports", Role.Type.BUSINESS, null, owner.id(), true,
                false, 90);

        actAs(t.getId(), employee.id());
        AccessRequest request = accessRequests.submit(null, List.of(role.getId()),
                "Need quarterly report access for audit", 30, null);
        assertThat(request.getStatus()).isEqualTo(AccessRequest.Status.PENDING_APPROVAL);

        // Requester cannot act on their own request even if handed a task id.
        ApprovalTask managerTask = pendingTaskOf(manager.id());
        assertThatThrownBy(() -> workflow.decide(managerTask.getId(), true, "self")).isInstanceOf(ApiException.class);

        actAs(t.getId(), manager.id());
        workflow.decide(managerTask.getId(), true, "Approved by manager");
        actAs(t.getId(), owner.id());
        workflow.decide(pendingTaskOf(owner.id()).getId(), true, "Approved by owner");

        actAs(t.getId(), employee.id());
        await("access request fulfilled", () -> inTenant(t.getId(), () -> accessRequests.get(request.getId())
                .getStatus() == AccessRequest.Status.FULFILLED));
        var assignment = inTenant(t.getId(), () -> authorization.activeAssignments(employee.id())).stream()
                .filter(a -> a.roleId().equals(role.getId())).findFirst().orElseThrow();
        assertThat(assignment.source()).isEqualTo(AssignmentSource.ACCESS_REQUEST);
        assertThat(assignment.validUntil()).isNotNull();
    }

    @Test
    void rejectionRequiresCommentAndClosesRequest() {
        Tenant t = onboard("rej");
        actAs(t.getId(), adminOf(t));
        IdentitySummary owner = person("owner");
        IdentitySummary employee = person("employee");
        Role role = roles.create("Payroll Export", null, Role.Type.BUSINESS, null, owner.id(), true, false, null);
        actAs(t.getId(), employee.id());
        AccessRequest request = accessRequests.submit(null, List.of(role.getId()), "Monthly payroll export task", null,
                null);
        actAs(t.getId(), owner.id());
        ApprovalTask task = pendingTaskOf(owner.id());
        assertThatThrownBy(() -> workflow.decide(task.getId(), false, " ")).isInstanceOf(ApiException.class);
        workflow.decide(task.getId(), false, "Not part of your duties");
        actAs(t.getId(), employee.id());
        await("request rejected", () -> inTenant(t.getId(), () -> accessRequests.get(request.getId()).getStatus()
                == AccessRequest.Status.REJECTED));
    }

    @Test
    void separationOfDutiesBlocksConflictingRolesIncludingInherited() {
        Tenant t = onboard("sod");
        actAs(t.getId(), adminOf(t));
        IdentitySummary clerk = person("clerk");
        Role create = roles.create("Create Vendor", null, Role.Type.BUSINESS, null, null, false, false, null);
        Role pay = roles.create("Approve Payment", null, Role.Type.BUSINESS, null, null, false, false, null);
        Role bundle = roles.create("Payments Bundle", null, Role.Type.BUSINESS, null, null, false, false, null);
        roles.addInheritance(bundle.getId(), pay.getId());
        sod.create("Vendor vs Payment", "Classic P2P conflict", create.getId(), pay.getId(), "HIGH", false);

        authorization.assign(new AssignCommand(clerk.id(), create.getId(), null, null, AssignmentSource.MANUAL, null,
                null, "duty", false));
        assertThatThrownBy(() -> authorization.assign(new AssignCommand(clerk.id(), bundle.getId(), null, null,
                AssignmentSource.MANUAL, null, null, "duty", false)))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("sod_violation"));
        assertThatThrownBy(() -> roles.addInheritance(pay.getId(), bundle.getId()))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("role_cycle"));
    }

    @Test
    void terminatingIdentityRevokesAllAccess() {
        Tenant t = onboard("leaver");
        actAs(t.getId(), adminOf(t));
        IdentitySummary p = person("leaver");
        Role r = roles.create("Wiki Editor", null, Role.Type.BUSINESS, null, null, false, false, null);
        authorization.assign(new AssignCommand(p.id(), r.getId(), null, null, AssignmentSource.MANUAL, null, null,
                "x", false));
        identities.changeStatus(p.id(), LifecycleStatus.TERMINATED, "left the company");
        await("assignments revoked", () -> inTenant(t.getId(), () -> authorization.activeAssignments(p.id()).isEmpty()));
        assertThatThrownBy(() -> identities.changeStatus(p.id(), LifecycleStatus.ACTIVE, "oops"))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void workforceRulesRequireSponsorsAndApplyBirthrightAccess() {
        Tenant t = onboard("jml");
        actAs(t.getId(), adminOf(t));
        IdentitySummary sponsor = person("sponsor");
        Role baseline = roles.create("All Staff", null, Role.Type.BUSINESS, null, null, false, false, null);
        workforce.createRule("Employees baseline", Employment.WorkerType.EMPLOYEE, null, true, null, null,
                baseline.getId());

        assertThatThrownBy(() -> workforce.hire(new WorkerData("C-1", Employment.WorkerType.CONTRACTOR, "contractor1",
                "Con", "Tractor", "c1@x.example", null, null, null, null, null, null, LocalDate.now(),
                LocalDate.now().plusMonths(3)), "test"))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("sponsor_required"));
        workforce.hire(new WorkerData("C-2", Employment.WorkerType.CONTRACTOR, "contractor2", "Con", "Two",
                "c2@x.example", null, null, null, null, null, sponsor.id(), LocalDate.now(),
                LocalDate.now().plusMonths(3)), "test");

        Employment e = workforce.hire(new WorkerData("E-1", Employment.WorkerType.EMPLOYEE, "employee1", "Em",
                "Ployee", "e1@x.example", null, null, null, null, sponsor.id(), null, LocalDate.now(), null), "test");
        assertThat(authorization.activeAssignments(e.getIdentityId())).anyMatch(a -> a.roleId()
                .equals(baseline.getId()) && a.source() == AssignmentSource.BIRTHRIGHT);
        assertThat(identities.managerOf(e.getIdentityId())).contains(sponsor.id());

        workforce.terminate(e.getIdentityId(), LocalDate.now(), "resigned");
        assertThat(identities.require(e.getIdentityId()).status()).isEqualTo(LifecycleStatus.TERMINATED);
    }

    @Test
    void auditTrailIsAppendOnlyAndTamperEvident() {
        Tenant t = onboard("audit");
        actAs(t.getId(), adminOf(t));
        person("audited");
        assertThat(auditQueries.verify(t.getId()).valid()).isTrue();
        assertThatThrownBy(() -> jdbc.update("UPDATE audit.audit_event SET action = 'x' WHERE tenant_id = ?",
                t.getId())).hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM audit.audit_event WHERE tenant_id = ?", t.getId()))
                .hasMessageContaining("append-only");
        // Simulate an attacker with DDL rights bypassing the trigger: verification must detect it.
        jdbc.execute("ALTER TABLE audit.audit_event DISABLE TRIGGER audit_event_append_only");
        try {
            jdbc.update("UPDATE audit.audit_event SET reason = 'tampered' WHERE tenant_id = ? AND sequence_no = 2",
                    t.getId());
        } finally {
            jdbc.execute("ALTER TABLE audit.audit_event ENABLE TRIGGER audit_event_append_only");
        }
        var result = auditQueries.verify(t.getId());
        assertThat(result.valid()).isFalse();
        assertThat(result.firstInvalidSequence()).isEqualTo(2L);
    }

    private IdentitySummary person(String prefix) {
        String u = prefix + "-" + UUID.randomUUID().toString().substring(0, 6);
        return identities.create(new CreateIdentity(IdentityType.EMPLOYEE, u, prefix, "Test", null, u + "@x.example",
                null, null, null, LifecycleStatus.ACTIVE, Map.of(), Map.of()));
    }

    private ApprovalTask pendingTaskOf(UUID assignee) {
        return workflow.inbox(assignee, ApprovalTask.Status.PENDING, org.springframework.data.domain.PageRequest.of(0, 10))
                .getContent().getFirst();
    }
}
