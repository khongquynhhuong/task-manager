package vn.hust.taskmanager.server;

import java.time.LocalDate;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import vn.hust.taskmanager.common.Base64Url;
import vn.hust.taskmanager.common.Command;
import vn.hust.taskmanager.common.ErrorCode;
import vn.hust.taskmanager.common.Message;
import vn.hust.taskmanager.common.MessageCodec;
import vn.hust.taskmanager.common.ProtocolException;
import vn.hust.taskmanager.common.Validators;
import vn.hust.taskmanager.common.WireLog;

/**
 * Applies section 14.0 of docs/DESIGN.md to every request, in this exact order,
 * stopping at the first failure:
 *   1. format REQ|id|COMMAND|... and line size      -> 100 (unknown command: 103)
 *      (line size is enforced while reading, in ClientHandler)
 *   2. session state allows the command              -> 203 / 204
 *   3. field count + every field rule (Command.params) -> 100 / 101 / 102
 *   4. the CommandHandler registered for the command (business checks)
 * Then returns RES|id|OK|... or RES|id|ERROR|code|b64 message.
 * Any unexpected exception -> 900 (and the stack trace in the server log, never to the client).
 *
 * Handlers are registered in a Map<Command, CommandHandler> by each feature step.
 * One Dispatcher is shared by all client threads: register everything in ServerMain
 * BEFORE the server starts accepting, afterwards the map is only read.
 */
public class Dispatcher {
    private final Map<Command, CommandHandler> handlers = new EnumMap<>(Command.class);

    public Dispatcher() {
        // UC-03: the reply is enough; ClientHandler's 45 s timer is reset by ANY received byte (A1).
        register(Command.PING, (session, request) -> List.of("PONG"));
    }

    public void register(Command command, CommandHandler handler) {
        handlers.put(command, handler);
    }

    /** Handles one received line and returns the response line (never null). */
    public String dispatch(Session session, String line) {
        long requestId = 0; // stays 0 while the real id cannot be read
        try {
            // ---- 1. format ----
            Message request = MessageCodec.parse(line);
            if (request.type() != Message.Type.REQ) {
                throw new ProtocolException(ErrorCode.MALFORMED_MESSAGE, "client may only send REQ");
            }
            requestId = request.requestId();
            Command command = Command.fromWire(request.head());
            if (command == null) {
                throw new ProtocolException(ErrorCode.UNKNOWN_COMMAND, "unknown command " + request.head());
            }

            // ---- 2. session state ----
            checkState(command, session);

            // ---- 3. field count + field rules ----
            checkFields(command, request);

            // ---- 4. business (handler) ----
            CommandHandler handler = handlers.get(command);
            if (handler == null) {
                // Only during development, before the step of this command is done.
                throw new ProtocolException(ErrorCode.INTERNAL_ERROR, command + " not implemented yet");
            }
            return MessageCodec.ok(requestId, handler.handle(session, request));

        } catch (ProtocolException e) {
            return MessageCodec.error(requestId, e.error(), e.getMessage());
        } catch (RuntimeException e) {
            // Bug or database/disk failure: details stay in the server log only.
            WireLog.error(Thread.currentThread().getName() + " while handling: " + WireLog.cut(line), e);
            return MessageCodec.error(requestId, ErrorCode.INTERNAL_ERROR, "internal server error");
        }
    }

    private static void checkState(Command command, Session session) throws ProtocolException {
        switch (command.state()) {
            case LOGGED_IN -> {
                if (!session.isLoggedIn()) {
                    throw new ProtocolException(ErrorCode.NOT_AUTHENTICATED, "log in first");
                }
            }
            case LOGGED_OUT -> {
                if (session.isLoggedIn()) {
                    throw new ProtocolException(ErrorCode.ALREADY_AUTHENTICATED, "already logged in");
                }
            }
            case ANY -> { /* PING */ }
        }
    }

    static void checkFields(Command command, Message request) throws ProtocolException {
        List<Command.Param> params = command.params();
        if (request.fields().size() != params.size()) {
            throw new ProtocolException(ErrorCode.MALFORMED_MESSAGE, command + " needs "
                    + command.fieldCount() + " fields, got " + (3 + request.fields().size()));
        }
        for (int i = 0; i < params.size(); i++) {
            checkField(params.get(i), request.field(i));
        }
        checkDateOrder(command, request);
    }

    /** One field against its section 12 rule. Bad Base64URL -> 100, empty -> 101, rule broken -> 102. */
    private static void checkField(Command.Param p, String value) throws ProtocolException {
        if (value.isEmpty()) {
            if (!p.required()) return; // empty optional field, e.g. description
            throw new ProtocolException(ErrorCode.MISSING_REQUIRED_FIELD, p.name() + " is required");
        }
        switch (p.type()) {
            case USERNAME -> Validators.username(value);
            case ID -> Validators.id(value);
            case INT -> Validators.integer(value, p.min(), p.max());
            case DATE -> Validators.date(value);
            case ENUM -> Validators.enumValue(value, p.allowed().toArray(String[]::new));
            case SHA256 -> Validators.sha256Hex(value);
            case B64_TEXT -> Validators.shortText(Base64Url.decodeText(value), (int) p.min(), (int) p.max());
            case B64_LONG_TEXT -> Validators.longText(Base64Url.decodeText(value), (int) p.min(), (int) p.max());
            case FILE_NAME -> Validators.fileName(Base64Url.decodeText(value));
            case PASSWORD -> Validators.password(Base64Url.decodeText(value), (int) p.min(), (int) p.max());
            case B64_BYTES -> Base64Url.decodeBytes(value); // size (602) is checked by the upload handler
        }
    }

    /** Section 12: "startDate <= dueDate when both appear". */
    private static void checkDateOrder(Command command, Message request) throws ProtocolException {
        int start = indexOf(command, "startDate");
        int due = indexOf(command, "dueDate");
        if (start < 0 || due < 0) return;
        LocalDate s = LocalDate.parse(request.field(start)); // already checked by checkField
        LocalDate d = LocalDate.parse(request.field(due));
        if (s.isAfter(d)) {
            throw new ProtocolException(ErrorCode.INVALID_INPUT, "startDate must not be after dueDate");
        }
    }

    private static int indexOf(Command command, String name) {
        for (int i = 0; i < command.params().size(); i++) {
            if (command.params().get(i).name().equals(name)) return i;
        }
        return -1;
    }
}
