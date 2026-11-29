package server.websocket;

import org.eclipse.jetty.websocket.api.Session;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class ConnectionManager {

    private final Map<Integer, Set<Session>> games = new ConcurrentHashMap<>();

    public void add(Session session, Integer gameID) {
        Set<Session> sessions = games.get(gameID);
        if (sessions == null) {
            sessions = ConcurrentHashMap.newKeySet();
            games.put(gameID, sessions);
        }
        else {
            sessions.add(session);
        }
    }

    public void remove(Integer gameID, Session session) {
        Set<Session> sessions = games.get(gameID);
        if (sessions != null) {
            games.remove(sessions);
        }
    }


}