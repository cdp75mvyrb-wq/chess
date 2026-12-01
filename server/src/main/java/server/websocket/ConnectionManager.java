package server.websocket;

import com.google.gson.Gson;
import org.eclipse.jetty.websocket.api.Session;
import websocket.messages.ServerMessage;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class ConnectionManager {

    private final Gson gson = new Gson();

    private final Map<Integer, Set<Session>> games = new ConcurrentHashMap<>();

    public void add(int gameID, Session session) {
        Set<Session> sessions = games.get(gameID);
        if (sessions == null) {
            sessions = ConcurrentHashMap.newKeySet();
            games.put(gameID, sessions);
        }
        sessions.add(session);
    }

    public void remove(int gameID, Session session) {
        Set<Session> sessions = games.get(gameID);
        if (sessions != null) {
            sessions.remove(session);
        }
    }

    public void send(Session session, ServerMessage message) throws IOException {
        if (!session.isOpen()) {return;}
        else {
            String json = gson.toJson(message);
            synchronized (session) {
                session.getRemote().sendString(json);
            }
        }
    }

    public void broadcastAll(int gameID, ServerMessage message) {
        broadcastAll(gameID, message, null);
    }

    public void broadcastAll(int gameID, ServerMessage message, Session excludeSession) {
        Set<Session> sessions = games.get(gameID);
        if (sessions == null) {return;}
        for (Session session : sessions) {
            if (session.equals(excludeSession)) {
                continue;
            }
            try {
                send(session, message);
            } catch (IOException ex) {
                sessions.remove(session);
            }
        }
    }
}