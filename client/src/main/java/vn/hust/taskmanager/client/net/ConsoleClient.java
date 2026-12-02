package vn.hust.taskmanager.client.net;

/**
 * Text client for testing the server WITHOUT the UI:  mvn -pl client exec:java
 * Type a command and its fields; the console adds REQ|id| and prints the response
 * and any events. Helper:  b64 &lt;text&gt;  prints the Base64URL of a text.
 *
 * Example session:
 *   &gt; REGISTER|alice|cGFzc3dvcmQxMjM|QWxpY2U
 *   &lt;&lt; RES|1|OK|1
 *
 * Also useful in the review to show that the SERVER rejects bad input even when the
 * UI checks are bypassed (send an over-long username, a wrong field count...).
 *
 * STEP 05 - implement.
 */
public final class ConsoleClient {
    public static void main(String[] args) throws Exception {
        throw new UnsupportedOperationException("TODO STEP 05");
    }
}
