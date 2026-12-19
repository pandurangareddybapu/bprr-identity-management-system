package tech.bprr.iam.session.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tech.bprr.iam.session.internal.Device;
import tech.bprr.iam.session.internal.SessionService;
import tech.bprr.iam.session.internal.SessionService.SessionView;
import tech.bprr.iam.shared.security.Actors;

@RestController
@RequestMapping("/api/v1")
class SessionController {

    record DeviceRequest(@NotBlank @Size(min = 32, max = 512) String deviceKey,
                         @NotBlank @Size(max = 120) String name, @NotBlank @Size(max = 40) String platform) {
    }

    record DeviceResponse(UUID id, String name, String platform, String userAgent, Instant firstSeenAt,
                          Instant lastSeenAt, String lastIp, boolean trusted, Instant trustedAt, Instant revokedAt) {
        static DeviceResponse of(Device d) {
            return new DeviceResponse(d.getId(), d.getName(), d.getPlatform(), d.getUserAgent(), d.getFirstSeenAt(),
                    d.getLastSeenAt(), d.getLastIp(), d.isTrusted(), d.getTrustedAt(), d.getRevokedAt());
        }
    }

    record ReasonRequest(@NotBlank @Size(max = 500) String reason) {
    }

    private final SessionService service;

    SessionController(SessionService service) {
        this.service = service;
    }

    // ---- self-service

    @GetMapping("/me/sessions")
    List<SessionView> mySessions() {
        return service.sessions(Actors.requireIdentity());
    }

    @DeleteMapping("/me/sessions/{sessionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void revokeMine(@PathVariable String sessionId) {
        service.revokeSession(Actors.requireIdentity(), sessionId);
    }

    @PostMapping("/me/sessions/logout-all")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logoutAll() {
        service.revokeAll(Actors.requireIdentity(), "user signed out everywhere");
    }

    @GetMapping("/me/devices")
    List<DeviceResponse> myDevices() {
        return service.devices(Actors.requireIdentity()).stream().map(DeviceResponse::of).toList();
    }

    @PostMapping("/me/devices")
    DeviceResponse register(@Valid @RequestBody DeviceRequest r) {
        return DeviceResponse.of(service.register(r.deviceKey(), r.name(), r.platform()));
    }

    @PostMapping("/me/devices/{id}/trust")
    DeviceResponse trust(@PathVariable UUID id) {
        return DeviceResponse.of(service.trust(Actors.requireIdentity(), id));
    }

    @DeleteMapping("/me/devices/{id}")
    DeviceResponse revokeMyDevice(@PathVariable UUID id) {
        return DeviceResponse.of(service.revokeDevice(Actors.requireIdentity(), id));
    }

    // ---- administration

    @GetMapping("/identities/{id}/sessions")
    @PreAuthorize("hasAuthority('session:manage')")
    List<SessionView> sessions(@PathVariable UUID id) {
        return service.sessions(id);
    }

    @DeleteMapping("/identities/{id}/sessions/{sessionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('session:manage')")
    void revoke(@PathVariable UUID id, @PathVariable String sessionId) {
        service.revokeSession(id, sessionId);
    }

    @PostMapping("/identities/{id}/sessions/revoke-all")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('session:manage')")
    void revokeAll(@PathVariable UUID id, @Valid @RequestBody ReasonRequest r) {
        service.revokeAll(id, r.reason());
    }

    @GetMapping("/identities/{id}/devices")
    @PreAuthorize("hasAuthority('session:manage')")
    List<DeviceResponse> devices(@PathVariable UUID id) {
        return service.devices(id).stream().map(DeviceResponse::of).toList();
    }

    @DeleteMapping("/identities/{id}/devices/{deviceId}")
    @PreAuthorize("hasAuthority('session:manage')")
    DeviceResponse revokeDevice(@PathVariable UUID id, @PathVariable UUID deviceId) {
        return DeviceResponse.of(service.revokeDevice(id, deviceId));
    }
}
