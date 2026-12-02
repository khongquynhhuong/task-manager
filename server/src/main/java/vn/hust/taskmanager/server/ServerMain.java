package vn.hust.taskmanager.server;

/**
 * Entry point of the central server.
 *   mvn -pl server exec:java -Dexec.args="--tcp-port 5000 --udp-port 5001 --data ./data"
 *
 * Starts, in this order: WireLog file output (logs/server.log), Database (step 06),
 * UdpRelay thread (step 18), then TcpServer.run() on the main thread (step 03).
 *
 * STEP 03 - parse the arguments and start TcpServer. Later steps add their parts here.
 */
public final class ServerMain {
    public static void main(String[] args) throws Exception {
        throw new UnsupportedOperationException("TODO STEP 03");
    }
}
