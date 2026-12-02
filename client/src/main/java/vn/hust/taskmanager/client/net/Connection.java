package vn.hust.taskmanager.client.net;

/**
 * The client's single TCP connection to the server.  NETWORK CORE.
 *
 *  - connect(host, port): new Socket(host, port) (TCP handshake), log with WireLog.socket
 *  - one READER thread: reads lines until LF, WireLog.received, MessageCodec.parse, then
 *      RES -> complete the pending request with the same requestId
 *      EVT -> pass to the event listeners
 *      bad line -> log and ignore (client also validates what it receives)
 *  - send(command, fields...): next requestId (AtomicLong), WireLog.sent, write line + LF
 *      (synchronized), returns CompletableFuture&lt;Message&gt; completed by the reader thread,
 *      or failed after Protocol.CLIENT_REQUEST_TIMEOUT_MS (10 s)
 *  - onEvent(listener), onDisconnect(listener)
 *
 * Why a map requestId -> future: events can arrive between a request and its response
 * (e.g. a chat message during a file upload), so responses are matched by id, not by order.
 *
 * STEP 05 - implement.
 */
public class Connection {
    // TODO STEP 05
}
