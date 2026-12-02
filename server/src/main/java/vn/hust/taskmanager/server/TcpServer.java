package vn.hust.taskmanager.server;

/**
 * Owns the ServerSocket.  NETWORK CORE - explain every socket call while coding.
 *
 *  1. new ServerSocket(port) binds to 0.0.0.0:port (all network interfaces, so a
 *     client on another PC of the LAN can connect).
 *  2. loop: Socket s = serverSocket.accept();   // blocks until a client connects
 *     (the TCP three-way handshake is already done by the OS when accept() returns)
 *  3. for each socket: start one ClientHandler thread ("thread per client"),
 *     then go back to accept() immediately.
 *
 * Log with WireLog.socket(...) at bind, at every accept, and on errors.
 *
 * STEP 03 - implement.
 */
public class TcpServer {
    private final int port;

    public TcpServer(int port) {
        this.port = port;
    }

    /** Blocks forever (until the process is stopped). */
    public void run() throws java.io.IOException {
        throw new UnsupportedOperationException("TODO STEP 03");
    }
}
