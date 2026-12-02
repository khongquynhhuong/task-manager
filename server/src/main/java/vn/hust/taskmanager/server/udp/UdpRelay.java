package vn.hust.taskmanager.server.udp;

/**
 * UDP media relay for 1-1 calls (UC-18).  NETWORK CORE.
 *  - one DatagramSocket on Protocol.DEFAULT_UDP_PORT, one thread: receive() in a loop
 *  - REGISTER|callId|mediaToken -> remember the sender's ip:port for that participant,
 *    answer REGISTER_OK|callId
 *  - MEDIA|callId|mediaToken|... from a registered address with a valid token
 *    -> forward the same bytes to the other participant's registered address
 *  - anything invalid: drop and log, never reply
 *
 * STEP 18 - implement (signalling over TCP is STEP 17, in CallManager/CallHandler).
 */
public class UdpRelay {
    // TODO STEP 18
}
