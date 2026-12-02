package vn.hust.taskmanager.client.media;

/**
 * UDP side of a call (UC-18).  NETWORK CORE.
 *  - DatagramSocket bound to any free port; REGISTER|callId|mediaToken to the server's UDP port,
 *    resend every 1 s up to 5 times until REGISTER_OK
 *  - send MEDIA|callId|mediaToken|kind|seq|timestamp|part|totalParts|b64 payload (each datagram &lt;= 1200 bytes)
 *  - receive thread: rebuild video frames from their parts, play audio in timestamp order
 *
 * STEP 18 (REGISTER + test payload) and STEP 19 (real audio/video) - implement.
 */
public class MediaClient {
    // TODO STEP 18
}
