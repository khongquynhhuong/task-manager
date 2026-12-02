package vn.hust.taskmanager.server.security;

/**
 * Salted PBKDF2 (PBKDF2WithHmacSHA256, random 16-byte salt, e.g. 120 000 iterations),
 * as in the Password note of section 10. Compare hashes in constant time.
 *
 * STEP 07 - implement.
 */
public final class PasswordHasher {
    private PasswordHasher() {}
}
