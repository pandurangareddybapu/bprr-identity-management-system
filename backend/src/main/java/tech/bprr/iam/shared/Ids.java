package tech.bprr.iam.shared;

import java.security.SecureRandom;
import java.util.UUID;

/** Generates RFC 9562 UUIDv7 identifiers (time ordered, index friendly, not guessable). */
public final class Ids {

    private static final SecureRandom RANDOM = new SecureRandom();

    private Ids() {
    }

    public static UUID newId() {
        long millis = System.currentTimeMillis();
        byte[] rnd = new byte[10];
        RANDOM.nextBytes(rnd);
        long msb = (millis & 0xFFFFFFFFFFFFL) << 16;
        msb |= 0x7000L; // version 7
        msb |= ((rnd[0] & 0x0FL) << 8) | (rnd[1] & 0xFFL);
        long lsb = 0x8000000000000000L; // IETF variant
        lsb |= ((long) (rnd[2] & 0x3F)) << 56;
        for (int i = 3; i < 10; i++) {
            lsb |= ((long) (rnd[i] & 0xFF)) << (8 * (9 - i));
        }
        return new UUID(msb, lsb);
    }
}
