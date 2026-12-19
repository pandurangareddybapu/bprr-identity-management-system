package tech.bprr.iam.admin.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import tech.bprr.iam.admin.internal.AdminService;

@RestController
class AdminController {

    record FlagRequest(@NotNull Boolean enabled, @Size(max = 500) String description) {
    }

    private final AdminService admin;

    AdminController(AdminService admin) {
        this.admin = admin;
    }

    @GetMapping("/api/v1/admin/feature-flags")
    List<Map<String, Object>> flags() {
        return admin.flags();
    }

    @PutMapping("/api/v1/admin/feature-flags/{key}")
    @PreAuthorize("hasAuthority('tenant:admin')")
    void set(@PathVariable String key, @Valid @RequestBody FlagRequest r) {
        admin.setFlag(key, r.enabled(), r.description());
    }

    @GetMapping("/api/v1/admin/operations")
    @PreAuthorize("hasAuthority('tenant:admin')")
    Map<String, Object> operations() {
        return admin.operations();
    }

    @GetMapping("/api/v1/platform/operations")
    @PreAuthorize("hasAuthority('platform:operator')")
    Map<String, Object> platform() {
        return admin.platform();
    }
}
