package vn.hust.taskmanager.common;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class CommandTest {

    @Test
    void fieldCountsMatchDesign() {
        // "N fields" written in each use case of DESIGN.md section 14
        assertEquals(6, Command.REGISTER.fieldCount());
        assertEquals(5, Command.LOGIN.fieldCount());
        assertEquals(3, Command.PING.fieldCount());
        assertEquals(3, Command.LOGOUT.fieldCount());
        assertEquals(3, Command.GET_PROJECTS.fieldCount());
        assertEquals(5, Command.CREATE_PROJECT.fieldCount());
        assertEquals(4, Command.GET_MEMBERS.fieldCount());
        assertEquals(5, Command.INVITE_MEMBER.fieldCount());
        assertEquals(5, Command.RESPOND_INVITE.fieldCount());
        assertEquals(8, Command.CREATE_TASK.fieldCount());
        assertEquals(5, Command.ASSIGN_TASK.fieldCount());
        assertEquals(4, Command.GET_TASKS.fieldCount());
        assertEquals(4, Command.GET_COMMENTS.fieldCount());
        assertEquals(4, Command.GET_ATTACHMENTS.fieldCount());
        assertEquals(5, Command.UPDATE_TASK_STATUS.fieldCount());
        assertEquals(5, Command.ADD_COMMENT.fieldCount());
        assertEquals(7, Command.UPLOAD_START.fieldCount());
        assertEquals(6, Command.UPLOAD_CHUNK.fieldCount());
        assertEquals(5, Command.UPLOAD_END.fieldCount());
        assertEquals(4, Command.UPLOAD_ABORT.fieldCount());
        assertEquals(4, Command.DOWNLOAD_START.fieldCount());
        assertEquals(5, Command.DOWNLOAD_CHUNK.fieldCount());
        assertEquals(5, Command.SEND_CHAT.fieldCount());
        assertEquals(6, Command.GET_CHAT_HISTORY.fieldCount());
        assertEquals(5, Command.CALL_INVITE.fieldCount());
        assertEquals(5, Command.CALL_RESPOND.fieldCount());
        assertEquals(5, Command.CALL_END.fieldCount());
    }

    @Test
    void sessionStates() {
        assertEquals(Command.State.LOGGED_OUT, Command.REGISTER.state());
        assertEquals(Command.State.LOGGED_OUT, Command.LOGIN.state());
        assertEquals(Command.State.ANY, Command.PING.state());
        assertEquals(Command.State.LOGGED_IN, Command.LOGOUT.state());
    }

    @Test
    void onlyDescriptionsAreOptional() {
        for (Command c : Command.values()) {
            for (Command.Param p : c.params()) {
                assertEquals(!p.name().equals("description"), p.required(), c + "." + p.name());
            }
        }
    }

    @Test
    void fromWireIsExactAndCaseSensitive() {
        assertEquals(Command.PING, Command.fromWire("PING"));
        assertNull(Command.fromWire("ping"));
        assertNull(Command.fromWire("FOO"));
    }
}
