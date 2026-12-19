package tech.bprr.iam.integration.secrets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Base64;
import org.junit.jupiter.api.Test;

class LocalAesGcmCipherTest {

    private final LocalAesGcmCipher cipher = new LocalAesGcmCipher(new SecretsProperties("local", null, null, null,
            null, Base64.getEncoder().encodeToString(new byte[32])));

    @Test
    void roundTripsAndBindsContext() {
        String ct = cipher.encrypt("s3cr3t", "connector:1");
        assertThat(ct).startsWith("local:v1:").doesNotContain("s3cr3t");
        assertThat(cipher.decrypt(ct, "connector:1")).isEqualTo("s3cr3t");
        assertThat(cipher.encrypt("s3cr3t", "connector:1")).isNotEqualTo(ct);
        assertThatThrownBy(() -> cipher.decrypt(ct, "connector:2")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void refusesMissingOrShortKeys() {
        assertThatThrownBy(() -> new LocalAesGcmCipher(new SecretsProperties("local", null, null, null, null, null)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new LocalAesGcmCipher(new SecretsProperties("local", null, null, null, null,
                Base64.getEncoder().encodeToString(new byte[16])))).isInstanceOf(IllegalStateException.class);
    }
}
