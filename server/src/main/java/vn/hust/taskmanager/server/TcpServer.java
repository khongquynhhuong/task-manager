package vn.hust.taskmanager.server;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import vn.hust.taskmanager.common.WireLog;

/**
 * Owns the ServerSocket.  NETWORK CORE - explain every socket call while coding.
 *
 *  1. new ServerSocket(port) binds to 0.0.0.0:port (all network interfaces, so a
 *     client on another PC of the LAN can connect).
 *  2. loop: Socket s = serverSocket.accept();   // blocks until a client connects
 *     (the TCP three-way handshake is already done by the OS when accept() returns)
 *  3. for each socket: start one ClientHandler thread ("thread per client"),
 *     then go back to accept() immediately.
 */
public class TcpServer {
    private final int port;
    private final Dispatcher dispatcher; // one for all clients
    private final OnlineRegistry online;  // one for all clients
    private int clientCounter = 0;       // only touched by the accept thread

    public TcpServer(int port, Dispatcher dispatcher, OnlineRegistry online) {
        this.port = port;
        this.dispatcher = dispatcher;
        this.online = online;
    }

    /** Blocks forever (until the process is stopped). */
    public void run() throws IOException {
        // Binds to 0.0.0.0:port = every network card, so another PC on the LAN can connect.
        // Throws BindException if the port is already used (e.g. a second server running).
        try (ServerSocket serverSocket = new ServerSocket(port)) {
            WireLog.socket("ServerSocket bound to 0.0.0.0:" + port + ", waiting in accept()");

            while (true) {
                // Blocks until a client connects. The OS has already finished the
                // three-way handshake; accept() just hands us the new connection.
                Socket socket = serverSocket.accept();

                clientCounter++;
                ClientHandler handler = new ClientHandler(socket, dispatcher, online);
                String threadName = "client-" + clientCounter;
                // "-": nobody is logged in yet, so this line is shown only with WIRELOG_PING=1
                WireLog.socket("-", "accept() -> new connection " + handler.peer() + ", thread " + threadName);

                // One thread per client, so this loop goes back to accept() at once
                // while the handler blocks in read() for its own client.
                new Thread(handler, threadName).start();
            }
        }
    }
}
