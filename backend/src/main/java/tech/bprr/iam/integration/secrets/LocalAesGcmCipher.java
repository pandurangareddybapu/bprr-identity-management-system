package tech.bprr.iam.integration.secrets;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * AES-256-GCM using the JDK provider, for development and CI where OpenBao is not deployed. The key must be
 * supplied via configuration (no default). Context is bound as additional authenticated data.
 */
@Component
@ConditionalOnProperty(name = "iam.secrets.provider", havingValue = "local")
public class LocalAesGcmCipher implements SecretCipher {

    private static final String PREFIX = "local:v1:";
    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    public LocalAesGcmCipher(SecretsProperties props) {
        if (props.localKey() == null || props.localKey().isBlank()) {
            throw new IllegalStateException("iam.secrets.local-key must be set when iam.secrets.provider=local");
        }
        byte[] raw = Base64.getDecoder().decode(props.localKey());
        if (raw.length != 32) {
            throw new IllegalStateException("iam.secrets.local-key must be a base64 encoded 256-bit key");
        }
        this.key = new SecretKeySpec(raw, "AES");
    }

    @Override
    public String encrypt(String plaintext, String context) {
        try {
            byte[] iv = new byte[12];
            random.nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
            c.updateAAD(context.getBytes(StandardCharsets.UTF_8));
            byte[] ct = c.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            return PREFIX + Base64.getEncoder().encodeToString(ByteBuffer.allocate(iv.length + ct.length).put(iv)
                    .put(ct).array());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Encryption failed", e);
        }
    }

    @Override
    public String decrypt(String ciphertext, String context) {
        if (!ciphertext.startsWith(PREFIX)) {
            throw new IllegalArgumentException("Ciphertext was not produced by the local provider");
        }
        try {
            byte[] all = Base64.getDecoder().decode(ciphertext.substring(PREFIX.length()));
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, all, 0, 12));
            c.updateAAD(context.getBytes(StandardCharsets.UTF_8));
            return new String(c.doFinal(all, 12, all.length - 12), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Decryption failed (wrong key or context)", e);
        }
    }

    @Override
    public boolean healthy() {
        return true;
    }
}
