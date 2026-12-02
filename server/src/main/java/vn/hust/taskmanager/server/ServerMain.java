package vn.hust.taskmanager.server;

import java.nio.file.Path;
import vn.hust.taskmanager.common.Protocol;
import vn.hust.taskmanager.common.WireLog;
import vn.hust.taskmanager.server.db.Database;

/**
 * Entry point of the central server.
 *   mvn -pl server exec:java -Dexec.args="--tcp-port 5000 --udp-port 5001 --data ./data"
 *
 * Starts, in this order: WireLog file output (logs/server.log), Database (step 06),
 * UdpRelay thread (step 18), then TcpServer.run() on the main thread (step 03).
 */
public final class ServerMain {
    private ServerMain() {}

    public static void main(String[] args) throws Exception {
        int tcpPort = Protocol.DEFAULT_TCP_PORT;
        int udpPort = Protocol.DEFAULT_UDP_PORT; // used from step 18
        Path dataDir = Path.of("./data");

        for (int i = 0; i + 1 < args.length; i += 2) {
            switch (args[i]) {
                case "--tcp-port" -> tcpPort = Integer.parseInt(args[i + 1]);
                case "--udp-port" -> udpPort = Integer.parseInt(args[i + 1]);
                case "--data" -> dataDir = Path.of(args[i + 1]);
                default -> throw new IllegalArgumentException("unknown option " + args[i]);
            }
        }

        WireLog.alsoWriteTo(Path.of("logs", "server.log"));
        WireLog.socket("server starting: tcp=" + tcpPort + " udp=" + udpPort + " data=" + dataDir);

        Database db = new Database(dataDir.resolve("taskmanager.db"));
        db.init(); // creates data/taskmanager.db and the tables on first start
        System.out.println("[DB] ready: " + dataDir.resolve("taskmanager.db").toAbsolutePath().normalize());

        // Every feature step registers its handlers here, BEFORE the server starts accepting.
        Dispatcher dispatcher = new Dispatcher();

        new TcpServer(tcpPort, dispatcher).run(); // blocks forever on the main thread
    }
}
