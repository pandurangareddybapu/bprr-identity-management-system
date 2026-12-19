package tech.bprr.iam.security;

import java.util.Collection;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import tech.bprr.iam.shared.security.CurrentActor;

/** Authenticated principal: the {@link CurrentActor} plus the validated token. */
class IamAuthentication extends AbstractAuthenticationToken {

    private final CurrentActor actor;
    private final Jwt jwt;

    IamAuthentication(CurrentActor actor, Jwt jwt, Collection<? extends GrantedAuthority> authorities) {
        super(authorities);
        this.actor = actor;
        this.jwt = jwt;
        setAuthenticated(true);
    }

    @Override
    public Object getCredentials() {
        return jwt;
    }

    @Override
    public Object getPrincipal() {
        return actor;
    }

    @Override
    public String getName() {
        return actor.subject();
    }
}
