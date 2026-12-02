package vn.hust.taskmanager.server;

import java.util.List;
import vn.hust.taskmanager.common.Message;
import vn.hust.taskmanager.common.ProtocolException;

/**
 * Business part of one command (14.0 step 4). The Dispatcher has ALREADY checked:
 * format, known command, session state, field count and field rules.
 *
 * Return the data fields of the OK response (empty list for plain "OK"),
 * or throw ProtocolException to answer with an ERROR.
 */
@FunctionalInterface
public interface CommandHandler {
    List<String> handle(Session session, Message request) throws ProtocolException;
}
