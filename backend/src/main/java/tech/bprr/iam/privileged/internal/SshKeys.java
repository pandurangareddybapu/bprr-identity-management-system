package tech.bprr.iam.privileged.internal;

import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import tech.bprr.iam.shared.error.ApiException;

/**
 * OpenSSH public key parsing (RFC 4253 wire format) and policy: ed25519, ECDSA P-256/384/521, sk- variants and
 * RSA &gt;= 3072 bits are accepted; DSA and short RSA keys are rejected. Fingerprints use OpenSSH SHA256 form.
 */
public final class SshKeys {

    public record Parsed(String type, int bits, String fingerprint, String normalized) {
    }

    private SshKeys() {
    }

    public static Parsed parse(String line) {
        if (line == null || line.length() > 16_384) {
            throw invalid("Key is missing or too long");
        }
        String[] parts = line.trim().split("\\s+");
        if (parts.length < 2) {
            throw invalid("Expected '<type> <base64> [comment]'");
        }
        String type = parts[0];
        byte[] blob;
        try {
            blob = Base64.getDecoder().decode(parts[1]);
        } catch (IllegalArgumentException e) {
            throw invalid("Key data is not valid base64");
        }
        ByteBuffer buf = ByteBuffer.wrap(blob);
        String embedded = new String(readField(buf), StandardCharsets.US_ASCII);
        if (!embedded.equals(type)) {
            throw invalid("Key type does not match key data");
        }
        int bits = switch (type) {
            case "ssh-ed25519", "sk-ssh-ed25519@openssh.com" -> 256;
            case "ecdsa-sha2-nistp256", "sk-ecdsa-sha2-nistp256@openssh.com" -> 256;
            case "ecdsa-sha2-nistp384" -> 384;
            case "ecdsa-sha2-nistp521" -> 521;
            case "ssh-rsa" -> {
                readField(buf); // public exponent
                int n = new BigInteger(1, readField(buf)).bitLength();
                if (n < 3072) {
                    throw invalid("RSA keys must be at least 3072 bits (found " + n + ")");
                }
                yield n;
            }
            case "ssh-dss" -> throw invalid("DSA keys are not permitted");
            default -> throw invalid("Unsupported key type " + type);
        };
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(blob);
            String fp = "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(digest);
            return new Parsed(type, bits, fp, type + " " + parts[1]);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] readField(ByteBuffer buf) {
        if (buf.remaining() < 4) {
            throw invalid("Truncated key data");
        }
        int len = buf.getInt();
        if (len < 0 || len > buf.remaining()) {
            throw invalid("Corrupt key data");
        }
        byte[] out = new byte[len];
        buf.get(out);
        return out;
    }

    private static ApiException invalid(String msg) {
        return ApiException.badRequest("invalid_ssh_key", msg);
    }
}
