package vn.hust.taskmanager.server.handlers;

import java.util.List;
import vn.hust.taskmanager.common.Command;
import vn.hust.taskmanager.common.ErrorCode;
import vn.hust.taskmanager.common.Message;
import vn.hust.taskmanager.common.ProtocolException;
import vn.hust.taskmanager.server.CallManager;
import vn.hust.taskmanager.server.Dispatcher;
import vn.hust.taskmanager.server.Session;
import vn.hust.taskmanager.server.db.Database;

/**
 * UC-18 signalling over TCP: CALL_INVITE, CALL_RESPOND, CALL_END, CALL_MEDIA_STATE.
 * Database checks (project, membership) here; call state lives in CallManager.
 * Media itself never goes over TCP: it goes over UDP through UdpRelay.
 */
public final class CallHandler {
    private final Database db;
    private final CallManager calls;

    public CallHandler(Database db, CallManager calls) {
        this.db = db;
        this.calls = calls;
    }

    public void registerAll(Dispatcher dispatcher) {
        dispatcher.register(Command.CALL_INVITE, this::invite);
        dispatcher.register(Command.CALL_RESPOND, this::respond);
        dispatcher.register(Command.CALL_END, this::end);
        dispatcher.register(Command.CALL_MEDIA_STATE, this::mediaState);
    }

    /** REQ|id|CALL_INVITE|projectId|calleeUsername -> RES|id|OK|callId (+ EVT|CALL_INCOMING to the callee) */
    List<String> invite(Session session, Message request) throws ProtocolException {
        long projectId = Long.parseLong(request.field(0));
        String callee = request.field(1);
        db.inTransaction(c -> {
            Access.requireMember(c, projectId, session.userId());                    // E5: 402 / 301
            if (callee.equals(session.username())) {
                throw new ProtocolException(ErrorCode.CANNOT_TARGET_SELF, "you cannot call yourself"); // E4
            }
            long calleeId = Access.userId(c, callee);
            if (calleeId == 0 || Access.roleOf(c, projectId, calleeId) == null) {
                throw new ProtocolException(ErrorCode.TARGET_NOT_PROJECT_MEMBER,
                        callee + " is not a member of this project");               // E4
            }
            return null;
        });
        long callId = calls.invite(session, projectId, callee);                     // E1 504, E2 505, E3 506
        return List.of(Long.toString(callId));
    }

    /**
     * REQ|id|CALL_RESPOND|callId|ACCEPT -> RES|id|OK|callId|calleeMediaToken|udpPort (+ EVT|CALL_ACCEPTED to the caller)
     * REQ|id|CALL_RESPOND|callId|REJECT -> RES|id|OK|callId (+ EVT|CALL_REJECTED to the caller)
     */
    List<String> respond(Session session, Message request) throws ProtocolException {
        long callId = Long.parseLong(request.field(0));
        CallManager.Accepted a = calls.respond(session, callId, "ACCEPT".equals(request.field(1)));
        if (a == null) return List.of(Long.toString(callId));
        return List.of(Long.toString(callId), a.calleeToken(), Integer.toString(a.udpPort()));
    }

    /** REQ|id|CALL_END|callId|HANG_UP or MEDIA_FAILED -> RES|id|OK|callId (+ EVT|CALL_ENDED to the other side) */
    List<String> end(Session session, Message request) throws ProtocolException {
        long callId = Long.parseLong(request.field(0));
        calls.end(session, callId, request.field(1));
        return List.of(Long.toString(callId));
    }

    /** REQ|id|CALL_MEDIA_STATE|callId|kind|state -> RES|id|OK|callId (+ EVT|CALL_MEDIA_STATE to the other side) */
    List<String> mediaState(Session session, Message request) throws ProtocolException {
        long callId = Long.parseLong(request.field(0));
        calls.mediaState(session, callId, request.field(1), request.field(2));
        return List.of(Long.toString(callId));
    }
}
