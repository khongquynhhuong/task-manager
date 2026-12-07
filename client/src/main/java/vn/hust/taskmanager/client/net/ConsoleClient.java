package vn.hust.taskmanager.client.net;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;
import vn.hust.taskmanager.common.Base64Url;
import vn.hust.taskmanager.common.ErrorCode;
import vn.hust.taskmanager.common.Message;
import vn.hust.taskmanager.common.Protocol;
import vn.hust.taskmanager.common.ProtocolException;
import vn.hust.taskmanager.common.WireLog;

/**
 * Text client for testing the server WITHOUT the UI:  ./scripts/run-console.sh [host] [port]
 * Type a command and its fields; the console adds REQ|id| and prints the response
 * and any events. Helpers:  b64 &lt;text&gt;  /  unb64 &lt;base64url&gt;  /  quit
 *
 * Example session:
 *   &gt; REGISTER|alice|cGFzc3dvcmQxMjM|QWxpY2U
 *   &lt;&lt; RES|1|OK|1
 *
 * Also useful in the review to show that the SERVER rejects bad input even when the
 * UI checks are bypassed (send an over-long username, a wrong field count...).
 * No automatic PING here: stay silent 45 s and the server closes the connection (UC-03 E2).
 */
public final class ConsoleClient {
    private ConsoleClient() {}

    public static void main(String[] args) throws Exception {
        String host = args.length > 0 ? args[0] : "127.0.0.1";
        int port = args.length > 1 ? Integer.parseInt(args[1]) : Protocol.DEFAULT_TCP_PORT;

        Connection conn = new Connection();
        try {
            conn.connect(host, port);
        } catch (IOException e) {
            System.out.println("Cannot connect to " + host + ":" + port + " - " + e.getMessage());
            return;
        }
        conn.onEvent(evt -> {
            WireLog.flush();
            System.out.println("   (event " + evt.head() + " " + evt.fields() + ")");
        });
        conn.onDisconnect(reason -> System.out.println("   (disconnected: " + reason + ") - type quit"));

        System.out.println("Type COMMAND|field|...  (REQ|id| is added for you), b64 <text>, unb64 <b64>, quit");
        BufferedReader stdin = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        String input;
        while ((input = prompt(stdin)) != null) {
            if (input.isBlank()) continue;
            if (input.equals("quit")) break;
            if (input.startsWith("b64 ")) {
                System.out.println("   " + Base64Url.encodeText(input.substring(4)));
                continue;
            }
            if (input.startsWith("unb64 ")) {
                printDecoded(input.substring(6).trim());
                continue;
            }
            sendAndWait(conn, input);
        }
        conn.close();
    }

    private static String prompt(BufferedReader stdin) throws IOException {
        System.out.print("> ");
        System.out.flush();
        return stdin.readLine();
    }

    /** Sends one typed request and waits (max 10 s) for its response. */
    private static void sendAndWait(Connection conn, String input) throws InterruptedException {
        try {
            Message res = conn.sendRaw(input).get();
            WireLog.flush(); // log lines of this request first, then the result (WireLog is asynchronous)
            if (res.isError()) {
                ErrorCode code = ErrorCode.fromCode(Integer.parseInt(res.field(0)));
                System.out.println("   ERROR " + res.field(0) + " " + (code == null ? "?" : code.name())
                        + ": " + decodeOrRaw(res.field(1)));
            } else {
                System.out.println("   OK " + res.fields());
                // after a successful LOGIN, show the username in our own log lines too
                if (input.startsWith("LOGIN|")) conn.setUser(input.split("\\|")[1]);
            }
        } catch (ExecutionException e) {
            if (e.getCause() instanceof TimeoutException) {
                System.out.println("   no response within 10 s -> request failed (14.0 Client)");
            } else {
                System.out.println("   failed: " + e.getCause().getMessage());
            }
        }
    }

    private static void printDecoded(String b64) {
        try {
            System.out.println("   " + Base64Url.decodeText(b64));
        } catch (ProtocolException e) {
            System.out.println("   not valid Base64URL: " + e.getMessage());
        }
    }

    private static String decodeOrRaw(String b64) {
        try {
            return Base64Url.decodeText(b64);
        } catch (ProtocolException e) {
            return b64;
        }
    }
}
