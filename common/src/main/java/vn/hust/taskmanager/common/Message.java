package vn.hust.taskmanager.common;

import java.util.List;

/**
 * One TCP message after it has been split into fields.
 *
 * <pre>
 * REQ|17|CREATE_PROJECT|&lt;b64 name&gt;|&lt;b64 desc&gt;  -> type=REQ, requestId=17, head="CREATE_PROJECT", fields=[name, desc]
 * RES|17|OK|42                                -> type=RES, requestId=17, head="OK",    fields=[42]
 * RES|17|ERROR|302|&lt;b64 msg&gt;                 -> type=RES, requestId=17, head="ERROR", fields=[302, msg]
 * EVT|TASK_CREATED|5|9|...                    -> type=EVT, requestId=0,  head="TASK_CREATED", fields=[5, 9, ...]
 * </pre>
 *
 * Fields are kept exactly as they appear on the wire (Base64URL is NOT decoded here).
 */
public record Message(Type type, long requestId, String head, List<String> fields) {

    public enum Type { REQ, RES, EVT }

    public Message {
        fields = List.copyOf(fields);
    }

    public String field(int index) {
        return fields.get(index);
    }

    public boolean isOk() {
        return type == Type.RES && Protocol.OK.equals(head);
    }

    public boolean isError() {
        return type == Type.RES && Protocol.ERROR.equals(head);
    }
}
