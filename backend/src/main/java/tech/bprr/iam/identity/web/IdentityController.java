package tech.bprr.iam.identity.web;

import jakarta.validation.Valid;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import tech.bprr.iam.identity.IdentityDirectory.CreateIdentity;
import tech.bprr.iam.identity.IdentityDirectory.ProfileUpdate;
import tech.bprr.iam.identity.IdentityType;
import tech.bprr.iam.identity.LifecycleStatus;
import tech.bprr.iam.identity.internal.BulkOperationService;
import tech.bprr.iam.identity.internal.BulkOperationService.BulkResult;
import tech.bprr.iam.identity.internal.DuplicateAndMergeService;
import tech.bprr.iam.identity.internal.DuplicateAndMergeService.DuplicateCandidate;
import tech.bprr.iam.identity.internal.Identity;
import tech.bprr.iam.identity.internal.IdentityRelationship;
import tech.bprr.iam.identity.internal.IdentityService;
import tech.bprr.iam.identity.internal.KeycloakAccountSync;
import tech.bprr.iam.identity.internal.StatusHistory;
import tech.bprr.iam.identity.web.IdentityDtos.*;
import tech.bprr.iam.shared.error.ApiException;
import tech.bprr.iam.shared.web.PageResponse;
import tech.bprr.iam.shared.web.Pagination;

@RestController
@RequestMapping("/api/v1/identities")
class IdentityController {

    private final IdentityService identities;
    private final DuplicateAndMergeService merge;
    private final BulkOperationService bulk;
    private final KeycloakAccountSync accounts;
    private final StatusHistory history;
    private final IdentityMapper mapper;

    IdentityController(IdentityService identities, DuplicateAndMergeService merge, BulkOperationService bulk,
                       KeycloakAccountSync accounts, StatusHistory history, IdentityMapper mapper) {
        this.identities = identities;
        this.merge = merge;
        this.bulk = bulk;
        this.accounts = accounts;
        this.history = history;
        this.mapper = mapper;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('identity:read')")
    PageResponse<IdentityResponse> search(@RequestParam(required = false) String q,
                                          @RequestParam(required = false) IdentityType type,
                                          @RequestParam(required = false) LifecycleStatus status,
                                          @RequestParam(defaultValue = "0") int page,
                                          @RequestParam(defaultValue = "25") int size) {
        return PageResponse.of(identities.search(q, type, status, Pagination.of(page, size,
                Sort.by("displayName").ascending())), mapper::toResponse);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('identity:manage')")
    IdentityResponse create(@Valid @RequestBody CreateIdentityRequest r) {
        var created = identities.create(new CreateIdentity(r.type(), r.username(), r.givenName(), r.familyName(),
                r.displayName(), r.email(), r.phone(), r.locale(), r.timezone(), r.initialStatus(), r.attributes(),
                r.identifiers()));
        if (r.sendInvitation()) {
            identities.changeStatus(created.id(), LifecycleStatus.INVITED, "invitation sent at creation");
        }
        return mapper.toResponse(identities.get(created.id()));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('identity:read') or @authz.isSelf(#id)")
    IdentityResponse get(@PathVariable UUID id) {
        return mapper.toResponse(identities.get(id));
    }

    @PatchMapping("/{id}/profile")
    @PreAuthorize("@authz.canOnIdentity('identity:manage', #id)")
    IdentityResponse updateProfile(@PathVariable UUID id, @Valid @RequestBody UpdateProfileRequest r) {
        identities.updateProfile(id, new ProfileUpdate(r.givenName(), r.familyName(), r.displayName(), r.email(),
                r.phone(), r.locale(), r.timezone(), r.attributes()));
        return mapper.toResponse(identities.get(id));
    }

    @PostMapping("/{id}/lifecycle")
    @PreAuthorize("@authz.canOnIdentity('identity:lifecycle', #id) and !@authz.isSelf(#id)")
    IdentityResponse lifecycle(@PathVariable UUID id, @Valid @RequestBody LifecycleRequest r) {
        Identity identity = identities.get(id);
        identities.changeStatus(id, target(r.action(), identity.getStatus()), r.reason());
        return mapper.toResponse(identities.get(id));
    }

    @GetMapping("/{id}/history")
    @PreAuthorize("hasAuthority('identity:read')")
    List<StatusHistory.Entry> history(@PathVariable UUID id) {
        identities.get(id);
        return history.of(id);
    }

    @GetMapping("/{id}/identifiers")
    @PreAuthorize("hasAuthority('identity:read') or @authz.isSelf(#id)")
    List<IdentifierResponse> identifiers(@PathVariable UUID id) {
        return identities.identifiersOf(id).stream().map(mapper::toResponse).toList();
    }

    @PostMapping("/{id}/identifiers")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@authz.canOnIdentity('identity:manage', #id)")
    IdentifierResponse addIdentifier(@PathVariable UUID id, @Valid @RequestBody IdentifierRequest r) {
        return mapper.toResponse(identities.addIdentifier(id, r.type(), r.value()));
    }

    @DeleteMapping("/{id}/identifiers/{identifierId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("@authz.canOnIdentity('identity:manage', #id)")
    void removeIdentifier(@PathVariable UUID id, @PathVariable UUID identifierId) {
        identities.removeIdentifier(id, identifierId);
    }

    @PostMapping("/{id}/identifiers/{identifierId}/verify")
    @PreAuthorize("@authz.canOnIdentity('identity:manage', #id)")
    void verifyIdentifier(@PathVariable UUID id, @PathVariable UUID identifierId) {
        identities.verifyIdentifier(id, identifierId);
    }

    @PutMapping("/{id}/verification")
    @PreAuthorize("@authz.canOnIdentity('identity:manage', #id)")
    IdentityResponse setVerification(@PathVariable UUID id, @Valid @RequestBody VerificationRequest r) {
        identities.setVerificationState(id, Identity.VerificationState.valueOf(r.state()));
        return mapper.toResponse(identities.get(id));
    }

    @GetMapping("/{id}/relationships")
    @PreAuthorize("hasAuthority('identity:read') or @authz.isSelf(#id)")
    List<RelationshipResponse> relationships(@PathVariable UUID id) {
        return identities.relationshipsOf(id).stream().map(mapper::toResponse).toList();
    }

    @PostMapping("/{id}/relationships")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@authz.canOnIdentity('identity:manage', #id)")
    RelationshipResponse addRelationship(@PathVariable UUID id, @Valid @RequestBody RelationshipRequest r) {
        IdentityRelationship.Type type;
        try {
            type = IdentityRelationship.Type.valueOf(r.type());
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("invalid_relationship_type", "Unknown relationship type");
        }
        return mapper.toResponse(identities.addRelationship(id, r.toIdentityId(), type, r.validFrom(),
                r.validUntil()));
    }

    @DeleteMapping("/{id}/relationships/{relationshipId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("@authz.canOnIdentity('identity:manage', #id)")
    void endRelationship(@PathVariable UUID id, @PathVariable UUID relationshipId) {
        identities.endRelationship(id, relationshipId);
    }

    @PutMapping("/{id}/manager")
    @PreAuthorize("@authz.canOnIdentity('identity:manage', #id)")
    void setManager(@PathVariable UUID id, @RequestBody ManagerRequest r) {
        identities.setManager(id, r.managerId());
    }

    @PostMapping("/{id}/invite")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @PreAuthorize("@authz.canOnIdentity('identity:lifecycle', #id)")
    void invite(@PathVariable UUID id) {
        Identity identity = identities.get(id);
        if (identity.getStatus() == LifecycleStatus.PENDING) {
            identities.changeStatus(id, LifecycleStatus.INVITED, "invitation sent");
        } else if (identity.getStatus() != LifecycleStatus.INVITED && identity.getStatus() != LifecycleStatus.ACTIVE) {
            throw ApiException.rule("invalid_state", "Only pending, invited or active identities can be invited");
        }
        accounts.invite(id);
    }

    @PostMapping("/{id}/recovery")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @PreAuthorize("@authz.canOnIdentity('identity:lifecycle', #id) and !@authz.isSelf(#id)")
    void recovery(@PathVariable UUID id, @RequestBody RecoveryRequest r) {
        accounts.sendRecovery(id, r.resetMfa());
    }

    @GetMapping("/{id}/duplicates")
    @PreAuthorize("hasAuthority('identity:merge')")
    List<DuplicateCandidate> duplicates(@PathVariable UUID id) {
        return merge.findDuplicates(id);
    }

    @PostMapping("/merge")
    @PreAuthorize("hasAuthority('identity:merge')")
    IdentityResponse merge(@Valid @RequestBody MergeRequest r) {
        merge.merge(r.survivorId(), r.duplicateId(), r.reason());
        return mapper.toResponse(identities.get(r.survivorId()));
    }

    @PostMapping(path = "/bulk/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('identity:bulk')")
    BulkResult bulkImport(@RequestPart("file") MultipartFile file) throws IOException {
        if (file.getSize() > 20L * 1024 * 1024) {
            throw ApiException.badRequest("file_too_large", "CSV exceeds 20 MB");
        }
        return bulk.importCsv(new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8));
    }

    @PostMapping("/bulk/status")
    @PreAuthorize("hasAuthority('identity:bulk') and hasAuthority('identity:lifecycle')")
    BulkResult bulkStatus(@Valid @RequestBody BulkStatusRequest r) {
        LifecycleStatus target = switch (r.action()) {
            case ACTIVATE, UNLOCK, ENABLE -> LifecycleStatus.ACTIVE;
            case SUSPEND -> LifecycleStatus.SUSPENDED;
            case LOCK -> LifecycleStatus.LOCKED;
            case DISABLE -> LifecycleStatus.DISABLED;
            case TERMINATE -> LifecycleStatus.TERMINATED;
            case REHIRE -> LifecycleStatus.PENDING;
        };
        return bulk.changeStatus(r.identityIds(), target, r.reason());
    }

    static LifecycleStatus target(LifecycleAction action, LifecycleStatus current) {
        return switch (action) {
            case ACTIVATE -> LifecycleStatus.ACTIVE;
            case SUSPEND -> LifecycleStatus.SUSPENDED;
            case LOCK -> LifecycleStatus.LOCKED;
            case UNLOCK -> {
                if (current != LifecycleStatus.LOCKED) {
                    throw ApiException.rule("not_locked", "Identity is not locked");
                }
                yield LifecycleStatus.ACTIVE;
            }
            case DISABLE -> LifecycleStatus.DISABLED;
            case ENABLE -> {
                if (current != LifecycleStatus.DISABLED && current != LifecycleStatus.SUSPENDED) {
                    throw ApiException.rule("not_disabled", "Identity is not disabled or suspended");
                }
                yield LifecycleStatus.ACTIVE;
            }
            case TERMINATE -> LifecycleStatus.TERMINATED;
            case REHIRE -> LifecycleStatus.PENDING;
        };
    }
}
