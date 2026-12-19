package tech.bprr.iam.integration.secrets;

/**
 * Envelope encryption for secrets BPRR must store (e.g. connector credentials). Implementations never log
 * plaintext. Ciphertext is self-describing so the provider can be rotated.
 */
public interface SecretCipher {

    String encrypt(String plaintext, String context);

    String decrypt(String ciphertext, String context);

    boolean healthy();
}
