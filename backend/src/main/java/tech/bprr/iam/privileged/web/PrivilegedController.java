package tech.bprr.iam.privileged.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tech.bprr.iam.privileged.internal.PrivilegedAccessService;
import tech.bprr.iam.privileged.internal.PrivilegedRequest;
import tech.bprr.iam.privileged.internal.SshKey;
import tech.bprr.iam.shared.security.Actors;
import tech.bprr.iam.shared.web.PageResponse;
import tech.bprr.iam.shared.web.Pagination;

@RestController
@RequestMapping("/api/v1")
class PrivilegedController {

    record ElevationRequest(@NotNull UUID roleId, @NotBlank @Size(min = 10, max = 2000) String justification,
                            @Size(max = 100) String ticketRef, @Min(15) @Max(1440) int durationMinutes,
                            boolean emergency) {
    }

    record ReasonRequest(@NotBlank @Size(max = 1000) String reason) {
    }

    record ReviewRequest(boolean accepted, @NotBlank @Size(max = 2000) String comment) {
    }

    record KeyRequest(@NotBlank @Size(max = 16384) String publicKey, @Size(max = 200) String comment,
                      Instant expiresAt) {
    }

    record ElevationResponse(UUID id, UUID requesterId, UUID roleId, String justification, String ticketRef,
                             int durationMinutes, boolean emergency, String status, UUID approvalProcessId,
                             Instant activatedAt, Instant expiresAt, String postReviewStatus, Instant createdAt) {
        static ElevationResponse of(PrivilegedRequest r) {
            return new ElevationResponse(r.getId(), r.getRequesterId(), r.getRoleId(), r.getJustification(),
                    r.getTicketRef(), r.getDurationMinutes(), r.isEmergency(), r.getStatus().name(),
                    r.getApprovalProcessId(), r.getActivatedAt(), r.getExpiresAt(),
                    r.getPostReviewStatus() == null ? null : r.getPostReviewStatus().name(), r.getCreatedAt());
        }
    }

    record KeyResponse(UUID id, String fingerprint, String keyType, int keyBits, String comment, Instant expiresAt,
                       String status, Instant createdAt) {
        static KeyResponse of(SshKey k) {
            return new KeyResponse(k.getId(), k.getFingerprint(), k.getKeyType(), k.getKeyBits(), k.getComment(),
                    k.getExpiresAt(), k.getStatus().name(), k.getCreatedAt());
        }
    }

    private final PrivilegedAccessService service;

    PrivilegedController(PrivilegedAccessService service) {
        this.service = service;
    }

    @PostMapping("/privileged/requests")
    @ResponseStatus(HttpStatus.CREATED)
    ElevationResponse request(@Valid @RequestBody ElevationRequest r) {
        return ElevationResponse.of(service.request(r.roleId(), r.justification(), r.ticketRef(), r.durationMinutes(),
                r.emergency()));
    }

    @GetMapping("/privileged/requests/mine")
    PageResponse<ElevationResponse> mine(@RequestParam(defaultValue = "0") int page,
                                         @RequestParam(defaultValue = "25") int size) {
        return PageResponse.of(service.mine(Pagination.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt"))),
                ElevationResponse::of);
    }

    @GetMapping("/privileged/requests")
    @PreAuthorize("hasAuthority('privileged:manage')")
    PageResponse<ElevationResponse> all(@RequestParam(defaultValue = "0") int page,
                                        @RequestParam(defaultValue = "25") int size) {
        return PageResponse.of(service.all(Pagination.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt"))),
                ElevationResponse::of);
    }

    @GetMapping("/privileged/post-reviews")
    @PreAuthorize("hasAuthority('privileged:manage')")
    List<ElevationResponse> pendingReviews() {
        return service.pendingPostReviews().stream().map(ElevationResponse::of).toList();
    }

    @PostMapping("/privileged/requests/{id}/cancel")
    ElevationResponse cancel(@PathVariable UUID id) {
        return ElevationResponse.of(service.cancel(id));
    }

    @PostMapping("/privileged/requests/{id}/revoke")
    ElevationResponse revoke(@PathVariable UUID id, @Valid @RequestBody ReasonRequest r) {
        return ElevationResponse.of(service.revoke(id, r.reason()));
    }

    @PostMapping("/privileged/requests/{id}/post-review")
    @PreAuthorize("hasAuthority('privileged:manage')")
    ElevationResponse review(@PathVariable UUID id, @Valid @RequestBody ReviewRequest r) {
        return ElevationResponse.of(service.postReview(id, r.accepted(), r.comment()));
    }

    @GetMapping("/privileged/identities")
    @PreAuthorize("hasAuthority('privileged:manage') or hasAuthority('governance:read')")
    List<Map<String, Object>> privilegedIdentities() {
        return service.privilegedIdentities();
    }

    // ---- SSH keys

    @GetMapping("/me/ssh-keys")
    List<KeyResponse> myKeys() {
        return service.keysOf(Actors.requireIdentity()).stream().map(KeyResponse::of).toList();
    }

    @PostMapping("/me/ssh-keys")
    @ResponseStatus(HttpStatus.CREATED)
    KeyResponse register(@Valid @RequestBody KeyRequest r) {
        return KeyResponse.of(service.registerKey(Actors.requireIdentity(), r.publicKey(), r.comment(),
                r.expiresAt()));
    }

    @DeleteMapping("/me/ssh-keys/{id}")
    KeyResponse revokeMine(@PathVariable UUID id) {
        return KeyResponse.of(service.revokeKey(Actors.requireIdentity(), id, "revoked by owner"));
    }

    @GetMapping("/identities/{identityId}/ssh-keys")
    @PreAuthorize("hasAuthority('privileged:manage')")
    List<KeyResponse> keys(@PathVariable UUID identityId) {
        return service.keysOf(identityId).stream().map(KeyResponse::of).toList();
    }

    @PostMapping("/identities/{identityId}/ssh-keys/{id}/revoke")
    @PreAuthorize("hasAuthority('privileged:manage')")
    KeyResponse revokeKey(@PathVariable UUID identityId, @PathVariable UUID id, @Valid @RequestBody ReasonRequest r) {
        return KeyResponse.of(service.revokeKey(identityId, id, r.reason()));
    }

    /** For bastion hosts (OpenSSH AuthorizedKeysCommand) using a service account with privileged:manage. */
    @GetMapping(path = "/privileged/authorized-keys", produces = MediaType.TEXT_PLAIN_VALUE)
    @PreAuthorize("hasAuthority('privileged:manage')")
    String authorizedKeys(@RequestParam String username) {
        return service.authorizedKeys(username);
    }
}
