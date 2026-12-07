package client;

import chess.ChessMove;
import com.google.gson.Gson;
import jakarta.websocket.*;
import websocket.commands.UserGameCommand;
import websocket.messages.LoadGameMessage;
import websocket.messages.ServerMessage;

import java.io.IOException;
import java.net.URI;

public class WebSocketCommunicator extends Endpoint {
    private final Session session;                 // jakarta.websocket.Session
    private final ServerMessageObserver observer;
    private final Gson gson = new Gson();

    public WebSocketCommunicator(String serverUrl, ServerMessageObserver observer) throws Exception {
        this.observer = observer;
        URI uri = new URI(serverUrl.replace("http", "ws") + "/ws");
        session = ContainerProvider.getWebSocketContainer().connectToServer(this, uri);
        session.addMessageHandler(new MessageHandler.Whole<String>() {
            public void onMessage(String message) {
                handleMessage(message);
            }
        });
    }

    private void handleMessage(String message) {
        ServerMessage.ServerMessageType type = new Gson().fromJson(message, ServerMessage.ServerMessageType.class);
        try {
            switch (type) {
                case LOAD_GAME -> {
                    LoadGameMessage loadMessage = new Gson().fromJson(message, LoadGameMessage.class);
                    observer.notify(loadMessage);
                }
            }
        } catch (Throwable t) {
            t.printStackTrace();
        }
    }

    @Override
    public void onOpen(Session session, EndpointConfig config) { }

    public void connect(String authToken, int gameID) throws IOException {
        UserGameCommand command = new UserGameCommand(UserGameCommand.CommandType.CONNECT, authToken, gameID);
        this.session.getBasicRemote().sendText(new Gson().toJson(command));
    }
    public void makeMove(String authToken, int gameID, ChessMove move) throws IOException {}
    public void leave(String authToken, int gameID) throws IOException {}
    public void resign(String authToken, int gameID) throws IOException {}
}
