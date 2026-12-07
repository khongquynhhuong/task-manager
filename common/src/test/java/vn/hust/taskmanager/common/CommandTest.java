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
        assertEquals(4, Command.GET_TASK_DESCRIPTION.fieldCount());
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
        assertEquals(4, Command.DELETE_ATTACHMENT.fieldCount());
        assertEquals(5, Command.SEND_CHAT.fieldCount());
        assertEquals(6, Command.GET_CHAT_HISTORY.fieldCount());
        assertEquals(5, Command.CALL_INVITE.fieldCount());
        assertEquals(5, Command.CALL_RESPOND.fieldCount());
        assertEquals(5, Command.CALL_END.fieldCount());
        assertEquals(6, Command.CALL_MEDIA_STATE.fieldCount());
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
    void rulesMatchDesignTables() {
        Command.Param pw = Command.REGISTER.params().get(1);
        assertEquals(FieldType.PASSWORD, pw.type());
        assertEquals(8, pw.min());
        assertEquals(1, Command.LOGIN.params().get(1).min()); // UC-02: not re-checked
        assertEquals(java.util.List.of("ACCEPT", "DECLINE"), Command.RESPOND_INVITE.params().get(1).allowed());
        assertEquals(java.util.List.of("ACCEPT", "REJECT"), Command.CALL_RESPOND.params().get(1).allowed());
        assertEquals(java.util.List.of("AUDIO", "VIDEO"), Command.CALL_MEDIA_STATE.params().get(1).allowed());
        assertEquals(java.util.List.of("ON", "OFF"), Command.CALL_MEDIA_STATE.params().get(2).allowed());
        assertEquals(FieldType.B64_LONG_TEXT, Command.ADD_COMMENT.params().get(1).type());
        assertEquals(FieldType.FILE_NAME, Command.UPLOAD_START.params().get(1).type());
        Command.Param limit = Command.GET_CHAT_HISTORY.params().get(2);
        assertEquals(1, limit.min());
        assertEquals(100, limit.max());
    }

    @Test
    void fromWireIsExactAndCaseSensitive() {
        assertEquals(Command.PING, Command.fromWire("PING"));
        assertNull(Command.fromWire("ping"));
        assertNull(Command.fromWire("FOO"));
    }
}
