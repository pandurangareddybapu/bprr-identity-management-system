package tech.bprr.iam.privileged.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import tech.bprr.iam.shared.error.ApiException;

class SshKeysTest {

    @Test
    void parsesEd25519AndComputesOpenSshFingerprint() {
        // Public test vector key (not used anywhere).
        String key = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIOMqqnkVzrm0SdG6UOoqKLsabgH5C9okWi0dh2l9GKJl test@example";
        SshKeys.Parsed p = SshKeys.parse(key);
        assertThat(p.type()).isEqualTo("ssh-ed25519");
        assertThat(p.bits()).isEqualTo(256);
        assertThat(p.fingerprint()).startsWith("SHA256:").doesNotEndWith("=");
        assertThat(p.normalized()).doesNotContain("test@example");
    }

    @Test
    void rejectsShortRsaAndAcceptsStrongRsa() throws Exception {
        assertThatThrownBy(() -> SshKeys.parse(rsa(2048))).isInstanceOf(ApiException.class)
                .hasMessageContaining("3072");
        assertThat(SshKeys.parse(rsa(3072)).bits()).isEqualTo(3072);
    }

    @Test
    void rejectsMismatchedTypeAndGarbage() {
        assertThatThrownBy(() -> SshKeys.parse("ssh-rsa AAAAC3NzaC1lZDI1NTE5AAAAIOMqqnkVzrm0SdG6UOoqKLsabgH5C9okWi0dh2l9GKJl"))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> SshKeys.parse("ssh-ed25519 not-base64!!")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> SshKeys.parse("garbage")).isInstanceOf(ApiException.class);
    }

    private static String rsa(int bits) throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(bits);
        RSAPublicKey pub = (RSAPublicKey) g.generateKeyPair().getPublic();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        write(out, "ssh-rsa".getBytes(StandardCharsets.US_ASCII));
        write(out, pub.getPublicExponent().toByteArray());
        write(out, pub.getModulus().toByteArray());
        return "ssh-rsa " + Base64.getEncoder().encodeToString(bytes.toByteArray());
    }

    private static void write(DataOutputStream out, byte[] b) throws IOException {
        out.writeInt(b.length);
        out.write(b);
    }

    @SuppressWarnings("unused")
    private static BigInteger unused() {
        return BigInteger.ONE;
    }
}
