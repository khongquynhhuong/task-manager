package vn.hust.taskmanager.server;

import java.nio.file.Path;
import vn.hust.taskmanager.common.Protocol;
import vn.hust.taskmanager.common.WireLog;
import vn.hust.taskmanager.server.db.Database;
import vn.hust.taskmanager.server.files.FileStore;
import vn.hust.taskmanager.server.handlers.AuthHandler;
import vn.hust.taskmanager.server.handlers.CallHandler;
import vn.hust.taskmanager.server.handlers.ChatHandler;
import vn.hust.taskmanager.server.handlers.CommentHandler;
import vn.hust.taskmanager.server.handlers.FileHandler;
import vn.hust.taskmanager.server.handlers.MemberHandler;
import vn.hust.taskmanager.server.handlers.ProjectHandler;
import vn.hust.taskmanager.server.handlers.TaskHandler;
import vn.hust.taskmanager.server.udp.UdpRelay;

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
        int udpPort = Protocol.DEFAULT_UDP_PORT;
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

        // Every feature step registers its handlers here, BEFORE the server starts accepting.
        Dispatcher dispatcher = new Dispatcher();
        OnlineRegistry online = new OnlineRegistry(db);
        new AuthHandler(db, online).registerAll(dispatcher);        // UC-01, UC-02
        new ProjectHandler(db).registerAll(dispatcher);             // UC-04, UC-05
        new MemberHandler(db, online).registerAll(dispatcher);      // UC-06, UC-07, UC-08
        new TaskHandler(db, online).registerAll(dispatcher);        // UC-09, UC-10, UC-11, UC-13
        new CommentHandler(db, online).registerAll(dispatcher);     // UC-12, UC-14
        FileStore files = new FileStore(dataDir.resolve("files")).init(); // data/files/<fileId>.bin
        files.startTimer();                                          // UC-15 E5: 60 s idle uploads discarded
        new FileHandler(db, online, files).registerAll(dispatcher); // UC-15
        new ChatHandler(db, online).registerAll(dispatcher);        // UC-17
        CallManager calls = new CallManager(online, udpPort);
        new CallHandler(db, calls).registerAll(dispatcher);         // UC-18 signalling (TCP)

        new UdpRelay(udpPort, calls).start();                        // UC-18 media (UDP), own thread

        new TcpServer(tcpPort, dispatcher, online).run(); // blocks forever on the main thread
    }
}
