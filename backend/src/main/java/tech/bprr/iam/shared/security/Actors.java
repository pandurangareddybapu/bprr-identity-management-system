package tech.bprr.iam.shared.security;

import java.util.Optional;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import tech.bprr.iam.shared.error.ApiException;

/** Access to the current {@link CurrentActor}. */
public final class Actors {

    /** Identity id recorded for actions performed by the platform itself (schedulers, event handlers). */
    public static final UUID SYSTEM = new UUID(0L, 1L);

    private Actors() {
    }

    public static Optional<CurrentActor> current() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof CurrentActor actor) {
            return Optional.of(actor);
        }
        return Optional.empty();
    }

    public static CurrentActor require() {
        return current().orElseThrow(() -> ApiException.forbidden("Authentication required"));
    }

    /** Identity id of the caller; system id for background work. */
    public static UUID actorIdOrSystem() {
        return current().map(CurrentActor::identityId).orElse(SYSTEM);
    }

    public static UUID requireIdentity() {
        UUID id = require().identityId();
        if (id == null) {
            throw ApiException.forbidden("This operation requires a tenant identity");
        }
        return id;
    }
}
