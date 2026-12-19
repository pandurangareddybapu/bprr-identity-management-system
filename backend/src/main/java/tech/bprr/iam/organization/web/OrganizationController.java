package tech.bprr.iam.organization.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tech.bprr.iam.organization.internal.JobRole;
import tech.bprr.iam.organization.internal.Location;
import tech.bprr.iam.organization.internal.OrgUnit;
import tech.bprr.iam.organization.internal.OrganizationService;

@RestController
@RequestMapping("/api/v1/organization")
class OrganizationController {

    record UnitResponse(UUID id, UUID parentId, String type, String name, String code, String costCenter,
                        UUID managerIdentityId, int depth, String status) {
        static UnitResponse of(OrgUnit u) {
            return new UnitResponse(u.getId(), u.getParentId(), u.getType().name(), u.getName(), u.getCode(),
                    u.getCostCenter(), u.getManagerIdentityId(), (int) u.getPath().chars().filter(c -> c == '/')
                    .count() - 1, u.getStatus().name());
        }
    }

    record CreateUnit(UUID parentId, @NotNull OrgUnit.Type type, @NotBlank @Size(max = 200) String name,
                      @NotBlank String code, @Size(max = 64) String costCenter, UUID managerIdentityId) {
    }

    record UpdateUnit(@Size(max = 200) String name, @Size(max = 64) String costCenter, UUID managerIdentityId) {
    }

    record MoveUnit(UUID newParentId) {
    }

    record CreateLocation(@NotBlank String code, @NotBlank String name, @NotBlank @Size(min = 2, max = 2) String country,
                          String region, String city, @NotBlank String timezone) {
    }

    record CreateJobRole(@NotBlank String code, @NotBlank String title, String jobFamily) {
    }

    private final OrganizationService service;

    OrganizationController(OrganizationService service) {
        this.service = service;
    }

    @GetMapping("/units")
    @PreAuthorize("hasAuthority('organization:read')")
    List<UnitResponse> tree() {
        return service.tree().stream().map(UnitResponse::of).toList();
    }

    @PostMapping("/units")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('organization:manage')")
    UnitResponse create(@Valid @RequestBody CreateUnit r) {
        return UnitResponse.of(service.createUnit(r.parentId(), r.type(), r.name(), r.code(), r.costCenter(),
                r.managerIdentityId()));
    }

    @PatchMapping("/units/{id}")
    @PreAuthorize("hasAuthority('organization:manage')")
    UnitResponse update(@PathVariable UUID id, @Valid @RequestBody UpdateUnit r) {
        return UnitResponse.of(service.updateUnit(id, r.name(), r.costCenter(), r.managerIdentityId()));
    }

    @PostMapping("/units/{id}/move")
    @PreAuthorize("hasAuthority('organization:manage')")
    UnitResponse move(@PathVariable UUID id, @RequestBody MoveUnit r) {
        return UnitResponse.of(service.move(id, r.newParentId()));
    }

    @PostMapping("/units/{id}/deactivate")
    @PreAuthorize("hasAuthority('organization:manage')")
    void deactivate(@PathVariable UUID id) {
        service.deactivate(id);
    }

    @GetMapping("/locations")
    @PreAuthorize("hasAuthority('organization:read')")
    List<Location> locations() {
        return service.locations();
    }

    @PostMapping("/locations")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('organization:manage')")
    Location createLocation(@Valid @RequestBody CreateLocation r) {
        return service.createLocation(r.code(), r.name(), r.country().toUpperCase(), r.region(), r.city(),
                r.timezone());
    }

    @GetMapping("/job-roles")
    @PreAuthorize("hasAuthority('organization:read')")
    List<JobRole> jobRoles() {
        return service.jobRoles();
    }

    @PostMapping("/job-roles")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('organization:manage')")
    JobRole createJobRole(@Valid @RequestBody CreateJobRole r) {
        return service.createJobRole(r.code(), r.title(), r.jobFamily());
    }
}
