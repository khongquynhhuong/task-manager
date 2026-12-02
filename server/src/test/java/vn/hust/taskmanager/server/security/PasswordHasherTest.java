package vn.hust.taskmanager.server.security;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class PasswordHasherTest {

    @Test
    void rightPasswordVerifiesWrongDoesNot() {
        byte[] salt = PasswordHasher.newSalt();
        byte[] hash = PasswordHasher.hash("mậtkhẩu 123", salt);
        assertTrue(PasswordHasher.verify("mậtkhẩu 123", salt, hash));
        assertFalse(PasswordHasher.verify("mậtkhẩu 124", salt, hash));
        assertFalse(PasswordHasher.verify(" mậtkhẩu 123", salt, hash)); // not trimmed
    }

    @Test
    void samePasswordDifferentSaltDifferentHash() {
        byte[] s1 = PasswordHasher.newSalt();
        byte[] s2 = PasswordHasher.newSalt();
        assertFalse(java.util.Arrays.equals(s1, s2));
        assertFalse(java.util.Arrays.equals(PasswordHasher.hash("password1", s1), PasswordHasher.hash("password1", s2)));
        assertEquals(32, PasswordHasher.hash("password1", s1).length); // 256 bits
    }
}
