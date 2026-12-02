package vn.hust.taskmanager.common;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class MessageTest {

    @Test
    void okAndErrorFlags() {
        Message ok = new Message(Message.Type.RES, 1, "OK", List.of("PONG"));
        Message err = new Message(Message.Type.RES, 1, "ERROR", List.of("100", "eA"));
        Message evt = new Message(Message.Type.EVT, 0, "OK", List.of());
        assertTrue(ok.isOk());
        assertFalse(ok.isError());
        assertTrue(err.isError());
        assertFalse(err.isOk());
        assertFalse(evt.isOk()); // only a RES can be OK, even if an event were named "OK"
    }

    @Test
    void fieldsAreCopiedAndReadOnly() {
        List<String> src = new ArrayList<>(List.of("3", "bob"));
        Message m = new Message(Message.Type.EVT, 0, "MEMBER_JOINED", src);
        src.set(0, "999");
        assertEquals("3", m.field(0)); // later changes to the source list do not leak in
        assertThrows(UnsupportedOperationException.class, () -> m.fields().add("x"));
    }
}
