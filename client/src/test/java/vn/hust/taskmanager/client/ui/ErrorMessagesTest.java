package vn.hust.taskmanager.client.ui;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;
import vn.hust.taskmanager.common.ErrorCode;
import vn.hust.taskmanager.common.ProtocolException;

class ErrorMessagesTest {

    @Test
    void everyCodeHasOwnText() {
        for (ErrorCode e : ErrorCode.values()) {
            assertFalse(ErrorMessages.text(e.code()).startsWith("Error "), e.name());
        }
        assertEquals("Wrong username or password", ErrorMessages.text(202));
        assertEquals("Error 777", ErrorMessages.text(777)); // unknown code
    }

    @Test
    void failuresWithoutServerCode() {
        assertEquals(0, ErrorMessages.fromThrowable(new CompletionException(new TimeoutException())).code());
        assertTrue(ErrorMessages.fromThrowable(new IOException("x")).text().contains("Not connected"));
        var f = ErrorMessages.fromThrowable(new ProtocolException(ErrorCode.INVALID_INPUT, "username must be ..."));
        assertEquals(102, f.code());
        assertEquals("username must be ...", f.text());
    }
}
