package vn.hust.taskmanager.common;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ErrorCodeTest {

    @Test
    void fromCodeFindsKnownCodes() {
        assertEquals(ErrorCode.MALFORMED_MESSAGE, ErrorCode.fromCode(100));
        assertEquals(ErrorCode.NOT_PROJECT_OWNER, ErrorCode.fromCode(302));
        assertEquals(ErrorCode.INTERNAL_ERROR, ErrorCode.fromCode(900));
    }

    @Test
    void fromCodeReturnsNullForUnknown() {
        assertNull(ErrorCode.fromCode(999));
        assertNull(ErrorCode.fromCode(0));
    }

    @Test
    void codesAreUniqueAndMatchSection13Count() {
        Set<Integer> seen = new HashSet<>();
        for (ErrorCode e : ErrorCode.values()) {
            assertTrue(seen.add(e.code()), "duplicate code " + e.code());
        }
        assertEquals(31, seen.size()); // section 13 table has 31 rows (305 added with UC-20)
    }

    @Test
    void protocolExceptionCarriesCode() {
        ProtocolException e = new ProtocolException(ErrorCode.USER_BUSY, "callee busy");
        assertEquals(ErrorCode.USER_BUSY, e.error());
        assertEquals("callee busy", e.getMessage());
    }
}
