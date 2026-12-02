package vn.hust.taskmanager.server.security;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * Salted PBKDF2 (PBKDF2WithHmacSHA256, random 16-byte salt, 120 000 iterations),
 * as in the Password note of section 10. Compare hashes in constant time.
 *
 * Why a salt: two users with the same password get different hashes, and a table of
 * pre-computed hashes is useless. Why many iterations: each guess costs ~0.1 s,
 * so trying millions of passwords from a stolen database is very slow.
 */
public final class PasswordHasher {
    private static final String ALGORITHM = "PBKDF2WithHmacSHA256";
    private static final int ITERATIONS = 120_000;
    private static final int KEY_BITS = 256;
    private static final int SALT_BYTES = 16;
    private static final SecureRandom RANDOM = new SecureRandom();

    private PasswordHasher() {}

    /** A new random salt for one user. */
    public static byte[] newSalt() {
        byte[] salt = new byte[SALT_BYTES];
        RANDOM.nextBytes(salt);
        return salt;
    }

    public static byte[] hash(String password, byte[] salt) {
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, ITERATIONS, KEY_BITS);
        try {
            return SecretKeyFactory.getInstance(ALGORITHM).generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("PBKDF2 not available", e); // -> 900
        } finally {
            spec.clearPassword();
        }
    }

    /** True if password matches. MessageDigest.isEqual takes the same time wherever the bytes differ. */
    public static boolean verify(String password, byte[] salt, byte[] expectedHash) {
        return MessageDigest.isEqual(hash(password, salt), expectedHash);
    }
}
