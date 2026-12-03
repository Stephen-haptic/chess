package websocket;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.eclipse.jetty.websocket.api.Session;


public class ConnectionManager {
    private final Map<Integer, Map<Session, String>> connections
            = new ConcurrentHashMap<>();

    public void add(int gameID, String username, Session session) {
        connections.computeIfAbsent(gameID, key -> new ConcurrentHashMap<>());
        connections.get(gameID).put(session, username);
    }
}
