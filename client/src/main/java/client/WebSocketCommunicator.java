package client;

import chess.ChessMove;
import com.google.gson.Gson;
import jakarta.websocket.*;
import websocket.commands.MakeMoveCommand;
import websocket.commands.UserGameCommand;
import websocket.messages.ErrorMessage;
import websocket.messages.LoadGameMessage;
import websocket.messages.NotificationMessage;
import websocket.messages.ServerMessage;

import java.io.IOException;
import java.net.URI;

import static websocket.messages.ServerMessage.ServerMessageType.LOAD_GAME;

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
        try {
            ServerMessage base = gson.fromJson(message, ServerMessage.class);
            switch (base.getServerMessageType()) {
                case LOAD_GAME -> {
                    LoadGameMessage loadMessage = new Gson().fromJson(message, LoadGameMessage.class);
                    observer.notify(loadMessage);
                }
                case NOTIFICATION -> {
                    NotificationMessage notificationMessage = new Gson().fromJson(message, NotificationMessage.class);
                    observer.notify(notificationMessage);
                }
                case ERROR -> {
                    ErrorMessage errorMessage = new Gson().fromJson(message, ErrorMessage.class);
                    observer.notify(errorMessage);
                }
            }
        } catch (Throwable t) {
            t.printStackTrace();
        }
    }

    @Override
    public void onOpen(Session session, EndpointConfig config) { }

    public void connect(String authToken, int gameID) throws IOException {
        send(new UserGameCommand(UserGameCommand.CommandType.CONNECT, authToken, gameID));
    }
    public void makeMove(String authToken, int gameID, ChessMove move) throws IOException {
        send(new MakeMoveCommand(authToken, gameID, move));
    }

    public void leave(String authToken, int gameID) throws IOException {
        send(new UserGameCommand(UserGameCommand.CommandType.LEAVE, authToken, gameID));
    }

    public void resign(String authToken, int gameID) throws IOException {
        send(new UserGameCommand(UserGameCommand.CommandType.RESIGN, authToken, gameID));
    }

    private void send(UserGameCommand command) throws IOException {
        this.session.getBasicRemote().sendText(new Gson().toJson(command));
    }
}
