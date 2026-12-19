package tech.bprr.iam.identity.web;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tech.bprr.iam.identity.IdentityDirectory.ProfileUpdate;
import tech.bprr.iam.identity.internal.IdentityService;
import tech.bprr.iam.identity.web.IdentityDtos.IdentityResponse;
import tech.bprr.iam.identity.web.IdentityDtos.SelfProfileRequest;
import tech.bprr.iam.shared.security.Actors;

/** Self-service profile. Credential and MFA changes are performed in Keycloak's account console. */
@RestController
@RequestMapping("/api/v1/me")
class SelfServiceController {

    private final IdentityService identities;
    private final IdentityMapper mapper;

    SelfServiceController(IdentityService identities, IdentityMapper mapper) {
        this.identities = identities;
        this.mapper = mapper;
    }

    @GetMapping
    IdentityResponse me() {
        return mapper.toResponse(identities.get(Actors.requireIdentity()));
    }

    @PatchMapping("/profile")
    IdentityResponse update(@Valid @RequestBody SelfProfileRequest r) {
        var id = Actors.requireIdentity();
        identities.updateProfile(id, new ProfileUpdate(null, null, r.displayName(), null, r.phone(), r.locale(),
                r.timezone(), null));
        return mapper.toResponse(identities.get(id));
    }
}
