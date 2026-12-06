package vn.hust.taskmanager.client.ui;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import vn.hust.taskmanager.client.net.ResponseReader.UnexpectedResponseException;
import vn.hust.taskmanager.common.Base64Url;

/** UC-12: the client checks every GET_ATTACHMENTS item before showing it. */
class AttachmentItemTest {

    @Test
    void readsOneItem() throws Exception {
        assertEquals(new AttachmentItem(7, "báo cáo.pdf", 2048, "alice", 1764579600000L),
                AttachmentItem.parse("7", Base64Url.encodeText("báo cáo.pdf"), "2048", "alice", "1764579600000"));
    }

    @Test
    void rejectsBadItems() {
        String name = Base64Url.encodeText("a.txt");
        assertThrows(UnexpectedResponseException.class,
                () -> AttachmentItem.parse("7", Base64Url.encodeText("../x"), "1", "alice", "1"));   // path in name
        assertThrows(UnexpectedResponseException.class,
                () -> AttachmentItem.parse("7", name, "big", "alice", "1"));                       // size
        assertThrows(UnexpectedResponseException.class,
                () -> AttachmentItem.parse("7", name, "1", "Alice", "1"));                         // username
        assertThrows(UnexpectedResponseException.class,
                () -> AttachmentItem.parse("7", "a=", "1", "alice", "1"));                         // bad Base64URL
    }

    @Test
    void humanSizes() {
        assertEquals("512 B", AttachmentItem.humanSize(512));
        assertEquals("2.0 KB", AttachmentItem.humanSize(2048));
        assertEquals("10.0 MB", AttachmentItem.humanSize(10L * 1024 * 1024));
    }
}
