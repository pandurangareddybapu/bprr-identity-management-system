package tech.bprr.iam.application.internal;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tech.bprr.iam.shared.error.ApiException;

class RedirectUriPolicyTest {

    @Test
    void acceptsExactHttpsUris() {
        assertThatCode(() -> RedirectUriPolicy.validateRedirects(List.of("https://app.bprr.tech/callback"),
                Application.Type.SPA, false)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://*.bprr.tech/cb", "https://app.bprr.tech/*", "http://app.bprr.tech/cb",
            "https://app.bprr.tech/cb#frag", "https://user:pw@app.bprr.tech/cb", "/relative/cb", "javascript:alert(1)",
            "myapp:/callback"})
    void rejectsUnsafeUris(String uri) {
        assertThatThrownBy(() -> RedirectUriPolicy.validateRedirects(List.of(uri), Application.Type.WEB, false))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void loopbackOnlyWhenTenantAllowsIt() {
        assertThatThrownBy(() -> RedirectUriPolicy.validateRedirects(List.of("http://localhost:5173/cb"),
                Application.Type.SPA, false)).isInstanceOf(ApiException.class);
        assertThatCode(() -> RedirectUriPolicy.validateRedirects(List.of("http://localhost:5173/cb"),
                Application.Type.SPA, true)).doesNotThrowAnyException();
    }

    @Test
    void privateUseSchemesOnlyForNativeApps() {
        assertThatCode(() -> RedirectUriPolicy.validateRedirects(List.of("tech.bprr.app:/oauth"),
                Application.Type.NATIVE, false)).doesNotThrowAnyException();
        assertThatThrownBy(() -> RedirectUriPolicy.validateRedirects(List.of("tech.bprr.app:/oauth"),
                Application.Type.SPA, false)).isInstanceOf(ApiException.class);
    }

    @Test
    void webOriginsHaveNoPath() {
        assertThatThrownBy(() -> RedirectUriPolicy.validateOrigins(List.of("https://app.bprr.tech/x"), false))
                .isInstanceOf(ApiException.class);
        assertThatCode(() -> RedirectUriPolicy.validateOrigins(List.of("https://app.bprr.tech"), false))
                .doesNotThrowAnyException();
    }
}
