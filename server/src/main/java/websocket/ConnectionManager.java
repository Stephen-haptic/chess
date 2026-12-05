package websocket;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.google.gson.Gson;
import org.eclipse.jetty.websocket.api.Session;
import websocket.messages.ServerMessage;


public class ConnectionManager {
    private final Map<Integer, Map<Session, String>> connections
            = new ConcurrentHashMap<>();
    private final Gson gson = new Gson();

    public void add(int gameID, String username, Session session) {
        connections.computeIfAbsent(gameID, key -> new ConcurrentHashMap<>());
        connections.get(gameID).put(session, username);
    }

    public void remove(int gameID, Session session) {
        if (connections.containsKey(gameID)) {
            connections.get(gameID).remove(session);
        }
    }

    public void send(Session session, ServerMessage message)
        throws IOException {
        if (session.isOpen()) {
            String json = gson.toJson(message);
            session.getRemote().sendString(json);
        }
    }

    public void broadcast(int gameID, Session excludeSession,
                          ServerMessage message) throws IOException {
        Map<Session, String> gameConnections = connections.get(gameID);

        if (gameConnections == null) {
            return;
        }

        for (Session session : gameConnections.keySet()) {
            if (!session.equals(excludeSession)) {
                send(session, message);
            }
        }
    }

    public boolean isConnected(int gameID, String username, Session session) {
        Map<Session, String> gameConnections = connections.get(gameID);
        if (gameConnections == null) {
            return false;
        }
        return username.equals(gameConnections.get(session));
    }
}
