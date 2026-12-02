package vn.hust.taskmanager.client.net;

import java.util.ArrayList;
import java.util.List;
import vn.hust.taskmanager.common.Message;
import vn.hust.taskmanager.common.MessageCodec;

/**
 * The client checks what it RECEIVES too (UC-04: "number of items = count, N sub-fields each,
 * role is one of the values; otherwise 'Unexpected server response'").
 */
public final class ResponseReader {
    private ResponseReader() {}

    /** Thrown when a response does not have the shape DESIGN.md promises. */
    public static class UnexpectedResponseException extends Exception {
        public UnexpectedResponseException(String detail) {
            super("Unexpected server response (" + detail + ")");
        }
    }

    /** OK|count|item|item... -> list of items, each split into exactly subFields sub-fields. */
    public static List<List<String>> items(Message res, int subFields) throws UnexpectedResponseException {
        if (res.fields().isEmpty()) throw new UnexpectedResponseException("missing count");
        long count = number(res.field(0));
        if (res.fields().size() != count + 1) {
            throw new UnexpectedResponseException("count " + count + " but " + (res.fields().size() - 1) + " items");
        }
        List<List<String>> out = new ArrayList<>();
        for (int i = 1; i < res.fields().size(); i++) {
            List<String> sub = MessageCodec.splitItem(res.field(i));
            if (sub.size() != subFields) {
                throw new UnexpectedResponseException("item with " + sub.size() + " sub-fields, expected " + subFields);
            }
            out.add(sub);
        }
        return out;
    }

    /** A non-negative integer field. */
    public static long number(String s) throws UnexpectedResponseException {
        try {
            long n = Long.parseLong(s);
            if (n < 0) throw new NumberFormatException();
            return n;
        } catch (NumberFormatException e) {
            throw new UnexpectedResponseException("not a number: " + s);
        }
    }

    /** The value if it is one of allowed. */
    public static String oneOf(String value, String... allowed) throws UnexpectedResponseException {
        for (String a : allowed) {
            if (a.equals(value)) return value;
        }
        throw new UnexpectedResponseException("unexpected value " + value);
    }

    /** Exactly n data fields after OK. */
    public static void fieldCount(Message res, int n) throws UnexpectedResponseException {
        if (res.fields().size() != n) {
            throw new UnexpectedResponseException(n + " fields expected, got " + res.fields().size());
        }
    }
}
