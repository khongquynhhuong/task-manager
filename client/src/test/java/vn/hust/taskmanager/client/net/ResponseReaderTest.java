package vn.hust.taskmanager.client.net;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;
import vn.hust.taskmanager.common.MessageCodec;

class ResponseReaderTest {

    @Test
    void readsItemsWithSubFields() throws Exception {
        var res = MessageCodec.parse("RES|4|OK|2|1,UA,OWNER,1|2,UQ,MEMBER,3");
        assertEquals(List.of(List.of("1", "UA", "OWNER", "1"), List.of("2", "UQ", "MEMBER", "3")),
                ResponseReader.items(res, 4));
        assertEquals(List.of(), ResponseReader.items(MessageCodec.parse("RES|4|OK|0"), 4)); // UC-04 A1
    }

    @Test
    void rejectsMalformedLists() throws Exception {
        assertThrows(ResponseReader.UnexpectedResponseException.class,
                () -> ResponseReader.items(MessageCodec.parse("RES|4|OK|2|1,UA,OWNER,1"), 4));     // count
        assertThrows(ResponseReader.UnexpectedResponseException.class,
                () -> ResponseReader.items(MessageCodec.parse("RES|4|OK|1|1,UA,OWNER"), 4));       // sub-fields
        assertThrows(ResponseReader.UnexpectedResponseException.class,
                () -> ResponseReader.items(MessageCodec.parse("RES|4|OK|x"), 4));                  // not a number
        assertThrows(ResponseReader.UnexpectedResponseException.class,
                () -> ResponseReader.oneOf("ADMIN", "OWNER", "MEMBER"));                           // role value
    }
}
