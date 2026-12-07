package vn.hust.taskmanager.server;

import java.net.InetSocketAddress;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import vn.hust.taskmanager.common.ErrorCode;
import vn.hust.taskmanager.common.MessageCodec;
import vn.hust.taskmanager.common.Protocol;
import vn.hust.taskmanager.common.ProtocolException;
import vn.hust.taskmanager.common.WireLog;

/**
 * Calls in progress (UC-18). State machine: RINGING -> ACTIVE -> removed.
 * A user with a RINGING or ACTIVE call is busy.
 *
 * Shared by every TCP client thread, the 30 s ring timer thread and the UDP relay thread,
 * so every method is synchronized on this object: one state change at a time, no race
 * between "accept" and "30 s expired" (E6) or between two hang-ups.
 * Events are sent through OnlineRegistry, AFTER the state change.
 */
public class CallManager {

    public enum State { RINGING, ACTIVE }

    /** One call. Sessions (not usernames) so a replaced login does not end the new session's call. */
    static final class Call {
        final long id;
        final long projectId;
        final Session caller;
        final Session callee;
        final String callerName;
        final String calleeName;
        State state = State.RINGING;
        String callerToken;
        String calleeToken;
        InetSocketAddress callerAddr; // set by UDP REGISTER
        InetSocketAddress calleeAddr;
        ScheduledFuture<?> ringTimer;

        Call(long id, long projectId, Session caller, Session callee) {
            this.id = id;
            this.projectId = projectId;
            this.caller = caller;
            this.callee = callee;
            this.callerName = caller.username();
            this.calleeName = callee.username();
        }
    }

    private static final SecureRandom RANDOM = new SecureRandom();

    private final OnlineRegistry online;
    private final int udpPort;
    private final long ringTimeoutMs;
    private final Map<Long, Call> calls = new HashMap<>();
    private long nextCallId = 1;
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "call-timer");
        t.setDaemon(true);
        return t;
    });

    public CallManager(OnlineRegistry online, int udpPort) {
        this(online, udpPort, Protocol.CALL_RING_TIMEOUT_MS);
    }

    /** ringTimeoutMs is shorter in unit tests. */
    CallManager(OnlineRegistry online, int udpPort, long ringTimeoutMs) {
        this.online = online;
        this.udpPort = udpPort;
        this.ringTimeoutMs = ringTimeoutMs;
        online.addLogoutListener(this::endForSession); // E10
    }

    public int udpPort() {
        return udpPort;
    }

    // ---------------------------------------------------------------- TCP signalling (STEP 17)

    /**
     * Main flow step 2, after CallHandler checked 402 / 301 / 503 / 304 in the database.
     * Online / busy are checked here, under the lock, so two callers cannot both get the same callee.
     * Returns the callId; sends EVT|CALL_INCOMING to the callee.
     */
    public synchronized long invite(Session caller, long projectId, String calleeName) throws ProtocolException {
        Session callee = online.get(calleeName);
        if (callee == null) {
            throw new ProtocolException(ErrorCode.USER_OFFLINE, calleeName + " is offline");        // E1
        }
        if (isBusy(calleeName)) {
            throw new ProtocolException(ErrorCode.USER_BUSY, calleeName + " is busy");              // E2
        }
        if (isBusy(caller.username())) {
            throw new ProtocolException(ErrorCode.INVALID_CALL_STATE, "end your current call first"); // E3
        }
        Call call = new Call(nextCallId++, projectId, caller, callee);
        calls.put(call.id, call);
        // A3: no answer in 30 s -> removed, both sides told NO_ANSWER
        call.ringTimer = timer.schedule(() -> ringTimeout(call.id), ringTimeoutMs, TimeUnit.MILLISECONDS);
        WireLog.call("call " + call.id + " RINGING " + call.callerName + " -> " + call.calleeName);
        callee.send(MessageCodec.event("CALL_INCOMING",
                Long.toString(call.id), Long.toString(projectId), call.callerName));
        return call.id;
    }

    /** Result of an accepted CALL_RESPOND: the callee's token and the UDP port. */
    public record Accepted(String calleeToken, int udpPort) {}

    /**
     * Main flow steps 3-4 (ACCEPT) and A1 (REJECT). Returns null for REJECT.
     * 407 if the call is gone (E6), 506 if the sender is not the callee or the call is not RINGING (E7).
     */
    public synchronized Accepted respond(Session session, long callId, boolean accept) throws ProtocolException {
        Call call = calls.get(callId);
        if (call == null) {
            throw new ProtocolException(ErrorCode.CALL_NOT_FOUND, "call no longer exists");          // E6
        }
        if (call.callee != session || call.state != State.RINGING) {
            throw new ProtocolException(ErrorCode.INVALID_CALL_STATE, "you cannot answer this call"); // E7
        }
        call.ringTimer.cancel(false);
        if (!accept) {
            remove(call, "rejected");
            call.caller.send(MessageCodec.event("CALL_REJECTED", Long.toString(callId)));            // A1
            return null;
        }
        call.state = State.ACTIVE;
        call.callerToken = newToken();   // one token per participant: a stranger who learns
        call.calleeToken = newToken();   // one token cannot speak as the other side
        WireLog.call("call " + callId + " ACTIVE (media tokens issued)");
        call.caller.send(MessageCodec.event("CALL_ACCEPTED",
                Long.toString(callId), call.callerToken, Integer.toString(udpPort)));
        return new Accepted(call.calleeToken, udpPort);
    }

    /**
     * Main flow step 10 and A2. Sender must be a participant (else 407, so callIds cannot be probed).
     * The other side gets CALL_ENDED with HANG_UP, CANCELLED (caller hung up while ringing)
     * or MEDIA_FAILED (E8).
     */
    public synchronized void end(Session session, long callId, String reason) throws ProtocolException {
        Call call = calls.get(callId);
        if (call == null || (call.caller != session && call.callee != session)) {
            throw new ProtocolException(ErrorCode.CALL_NOT_FOUND, "call no longer exists");          // E6
        }
        String peerReason = call.state == State.RINGING && call.caller == session && reason.equals("HANG_UP")
                ? "CANCELLED" : reason;
        remove(call, reason.toLowerCase().replace('_', ' '));
        Session peer = call.caller == session ? call.callee : call.caller;
        peer.send(MessageCodec.event("CALL_ENDED", Long.toString(callId), peerReason));
    }

    /**
     * A5: mute / camera on-off. Only forwarded to the other participant; the server keeps no copy
     * (media of that kind simply stops on UDP). 407 if the call is gone or the sender is not in it
     * (same as CALL_END, so callIds cannot be probed), 506 if the call is still RINGING (E11).
     */
    public synchronized void mediaState(Session session, long callId, String kind, String state)
            throws ProtocolException {
        Call call = calls.get(callId);
        if (call == null || (call.caller != session && call.callee != session)) {
            throw new ProtocolException(ErrorCode.CALL_NOT_FOUND, "call no longer exists");          // E11
        }
        if (call.state != State.ACTIVE) {
            throw new ProtocolException(ErrorCode.INVALID_CALL_STATE, "call is not active");        // E11
        }
        Session peer = call.caller == session ? call.callee : call.caller;
        peer.send(MessageCodec.event("CALL_MEDIA_STATE", Long.toString(callId), kind, state));
    }

    /** E10 / UC-19 step 2: the session logged out, closed or missed PING -> peer gets PEER_DISCONNECTED. */
    public synchronized void endForSession(Session session) {
        for (Call call : calls.values().toArray(new Call[0])) {
            if (call.caller == session || call.callee == session) {
                remove(call, "participant disconnected");
                Session peer = call.caller == session ? call.callee : call.caller;
                peer.send(MessageCodec.event("CALL_ENDED", Long.toString(call.id), "PEER_DISCONNECTED"));
            }
        }
    }

    private synchronized void ringTimeout(long callId) {
        Call call = calls.get(callId);
        if (call == null || call.state != State.RINGING) return; // answered or ended meanwhile
        remove(call, "no answer in " + ringTimeoutMs / 1000 + " s");
        String evt = MessageCodec.event("CALL_ENDED", Long.toString(callId), "NO_ANSWER");
        call.caller.send(evt);
        call.callee.send(evt);
    }

    private void remove(Call call, String why) {
        calls.remove(call.id);
        if (call.ringTimer != null) call.ringTimer.cancel(false);
        WireLog.call("call " + call.id + " removed (" + why + "), media tokens no longer valid");
    }

    private boolean isBusy(String username) {
        for (Call c : calls.values()) {
            if (c.callerName.equals(username) || c.calleeName.equals(username)) return true;
        }
        return false;
    }

    /** 16 random bytes -> 22 Base64URL characters (DESIGN: 22-character random string). */
    private static String newToken() {
        byte[] b = new byte[16];
        RANDOM.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    // ---------------------------------------------------------------- UDP relay (STEP 18)

    /**
     * Main flow step 6: callId ACTIVE and token belongs to a participant -> remember the sender's
     * ip:port for that participant. Returns the participant's username, or null (drop).
     * A second REGISTER (lost REGISTER_OK, resent) just stores the address again.
     */
    public synchronized String register(long callId, String token, InetSocketAddress from) {
        Call call = calls.get(callId);
        if (call == null || call.state != State.ACTIVE) return null;
        if (token.equals(call.callerToken)) {
            call.callerAddr = from;
            return call.callerName;
        }
        if (token.equals(call.calleeToken)) {
            call.calleeAddr = from;
            return call.calleeName;
        }
        return null;
    }

    /** Where to forward a MEDIA datagram, plus who sent it (for the log). */
    public record Route(String from, InetSocketAddress to) {}

    /**
     * Main flow step 8 / E9: forward only if the call is ACTIVE, the token matches AND the datagram
     * comes from the address registered with that token, and the other side has registered.
     * Otherwise null = drop.
     */
    public synchronized Route relayTarget(long callId, String token, InetSocketAddress from) {
        Call call = calls.get(callId);
        if (call == null || call.state != State.ACTIVE) return null;
        if (token.equals(call.callerToken) && from.equals(call.callerAddr) && call.calleeAddr != null) {
            return new Route(call.callerName, call.calleeAddr);
        }
        if (token.equals(call.calleeToken) && from.equals(call.calleeAddr) && call.callerAddr != null) {
            return new Route(call.calleeName, call.callerAddr);
        }
        return null;
    }
}
