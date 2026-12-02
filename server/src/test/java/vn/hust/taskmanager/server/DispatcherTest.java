package vn.hust.taskmanager.server;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import vn.hust.taskmanager.common.Base64Url;
import vn.hust.taskmanager.common.Command;
import vn.hust.taskmanager.common.ErrorCode;
import vn.hust.taskmanager.common.ProtocolException;

class DispatcherTest {
    private Dispatcher dispatcher;
    private Session loggedOut;
    private Session loggedIn;

    @BeforeEach
    void setUp() {
        dispatcher = new Dispatcher();
        loggedOut = new Session(null);
        loggedIn = new Session(null);
        loggedIn.login(7, "alice");
        // fake handlers so step 4 can be reached
        dispatcher.register(Command.CREATE_PROJECT, (s, r) -> List.of("3"));
        dispatcher.register(Command.LOGIN, (s, r) -> List.of("7", "QWxpY2U"));
        dispatcher.register(Command.CREATE_TASK, (s, r) -> List.of("12"));
        dispatcher.register(Command.GET_MEMBERS,
                (s, r) -> { throw new ProtocolException(ErrorCode.NOT_PROJECT_MEMBER, "not a member"); });
        dispatcher.register(Command.GET_TASKS, (s, r) -> { throw new IllegalStateException("db down"); });
    }

    private static String b64(String s) {
        return Base64Url.encodeText(s);
    }

    /** Asserts the response is RES|id|ERROR|code|... */
    private void assertError(Session s, String line, long id, ErrorCode code) {
        String res = dispatcher.dispatch(s, line);
        assertTrue(res.startsWith("RES|" + id + "|ERROR|" + code.code() + "|"), line + " -> " + res);
    }

    // ---- the nc scenario ----

    @Test
    void pingWorksInAnyState() {
        assertEquals("RES|1|OK|PONG", dispatcher.dispatch(loggedOut, "REQ|1|PING"));
        assertEquals("RES|1|OK|PONG", dispatcher.dispatch(loggedIn, "REQ|1|PING"));
    }

    @Test
    void step1BrokenLineGetsIdZero() {
        assertError(loggedOut, "abc", 0, ErrorCode.MALFORMED_MESSAGE);
        assertError(loggedOut, "", 0, ErrorCode.MALFORMED_MESSAGE);
        assertError(loggedOut, "RES|5|OK", 0, ErrorCode.MALFORMED_MESSAGE); // client may not send RES
    }

    @Test
    void step1UnknownCommand() {
        assertError(loggedOut, "REQ|2|FOO", 2, ErrorCode.UNKNOWN_COMMAND);
        assertError(loggedOut, "REQ|2|ping", 2, ErrorCode.UNKNOWN_COMMAND);
    }

    @Test
    void step2SessionState() {
        assertError(loggedOut, "REQ|3|GET_PROJECTS", 3, ErrorCode.NOT_AUTHENTICATED);
        assertError(loggedIn, "REQ|3|LOGIN|alice|" + b64("secret123"), 3, ErrorCode.ALREADY_AUTHENTICATED);
    }

    @Test
    void step2ComesBeforeStep3() {
        // wrong field count AND not logged in -> 203 wins (stop at first failure)
        assertError(loggedOut, "REQ|3|GET_PROJECTS|x", 3, ErrorCode.NOT_AUTHENTICATED);
    }

    @Test
    void step3FieldCount() {
        assertError(loggedOut, "REQ|4|PING|x", 4, ErrorCode.MALFORMED_MESSAGE);
        assertError(loggedIn, "REQ|4|CREATE_PROJECT|" + b64("A"), 4, ErrorCode.MALFORMED_MESSAGE);
    }

    // ---- step 3 field rules ----

    @Test
    void emptyOptionalOkEmptyRequired101() {
        assertEquals("RES|5|OK|3", dispatcher.dispatch(loggedIn, "REQ|5|CREATE_PROJECT|" + b64("Đồ án") + "|"));
        assertError(loggedIn, "REQ|5|CREATE_PROJECT||", 5, ErrorCode.MISSING_REQUIRED_FIELD);
        assertError(loggedIn, "REQ|5|CREATE_PROJECT|" + b64("   ") + "|", 5, ErrorCode.MISSING_REQUIRED_FIELD);
    }

    @Test
    void badBase64Is100TooLongIs102() {
        assertError(loggedIn, "REQ|6|CREATE_PROJECT|a|", 6, ErrorCode.MALFORMED_MESSAGE);
        assertError(loggedIn, "REQ|6|CREATE_PROJECT|" + b64("x".repeat(101)) + "|", 6, ErrorCode.INVALID_INPUT);
    }

    @Test
    void loginPasswordNotLengthChecked() {
        assertEquals("RES|7|OK|7|QWxpY2U", dispatcher.dispatch(loggedOut, "REQ|7|LOGIN|alice|" + b64("abc")));
        assertError(loggedOut, "REQ|7|LOGIN|Alice|" + b64("abc"), 7, ErrorCode.INVALID_INPUT); // upper case
    }

    @Test
    void registerPasswordMin8() {
        dispatcher.register(Command.REGISTER, (s, r) -> List.of("8"));
        assertError(loggedOut, "REQ|8|REGISTER|bob|" + b64("short") + "|" + b64("Bob"), 8, ErrorCode.INVALID_INPUT);
        assertEquals("RES|8|OK|8",
                dispatcher.dispatch(loggedOut, "REQ|8|REGISTER|bob|" + b64("longenough") + "|" + b64("Bob")));
    }

    @Test
    void enumValuesAreExact() {
        dispatcher.register(Command.RESPOND_INVITE, (s, r) -> List.of());
        assertEquals("RES|9|OK", dispatcher.dispatch(loggedIn, "REQ|9|RESPOND_INVITE|4|ACCEPT"));
        assertError(loggedIn, "REQ|9|RESPOND_INVITE|4|REJECT", 9, ErrorCode.INVALID_INPUT); // REJECT is for calls
        assertError(loggedIn, "REQ|9|RESPOND_INVITE|4|accept", 9, ErrorCode.INVALID_INPUT);
    }

    @Test
    void idRule() {
        assertError(loggedIn, "REQ|10|GET_MEMBERS|0", 10, ErrorCode.INVALID_INPUT);
        assertError(loggedIn, "REQ|10|GET_MEMBERS|abc", 10, ErrorCode.INVALID_INPUT);
    }

    @Test
    void dateOrder() {
        String head = "REQ|11|CREATE_TASK|3|" + b64("Design DB") + "||";
        assertEquals("RES|11|OK|12", dispatcher.dispatch(loggedIn, head + "2026-12-01|2026-12-01"));
        assertError(loggedIn, head + "2026-12-05|2026-12-01", 11, ErrorCode.INVALID_INPUT);
        assertError(loggedIn, head + "2026-02-30|2026-03-01", 11, ErrorCode.INVALID_INPUT);
    }

    // ---- step 4 ----

    @Test
    void handlerErrorIsSentWithItsCode() {
        assertError(loggedIn, "REQ|12|GET_MEMBERS|3", 12, ErrorCode.NOT_PROJECT_MEMBER);
    }

    @Test
    void unexpectedExceptionIs900() {
        assertError(loggedIn, "REQ|13|GET_TASKS|3", 13, ErrorCode.INTERNAL_ERROR);
    }

    @Test
    void commandWithoutHandlerYetIs900() {
        assertError(loggedIn, "REQ|14|GET_PROJECTS", 14, ErrorCode.INTERNAL_ERROR);
    }
}
