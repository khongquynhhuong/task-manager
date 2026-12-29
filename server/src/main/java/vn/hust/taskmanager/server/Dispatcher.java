package vn.hust.taskmanager.server;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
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
            Validators.checkRequest(command, request.fields());

            // ---- 4. business (handler) ----
            CommandHandler handler = handlers.get(command);
            if (handler == null) {
                // Only during development, before the step of this command is done.
                throw new ProtocolException(ErrorCode.INTERNAL_ERROR, command + " not implemented yet");
            }
            return MessageCodec.ok(requestId, handler.handle(session, request));

        } catch (ProtocolException e) {
            session.takeAfterResponse(); // a failed request sends no follow-up events
            return MessageCodec.error(requestId, e.error(), e.getMessage());
        } catch (RuntimeException e) {
            session.takeAfterResponse();
            // Bug or database/disk failure: details stay in the server log only.
            WireLog.error(Thread.currentThread().getName() + " while handling: " + WireLog.describeTcp(line), e);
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
}
