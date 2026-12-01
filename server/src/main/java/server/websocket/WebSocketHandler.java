package server.websocket;
import dataaccess.DataAccess;
import dataaccess.DataAccessException;
import io.javalin.Javalin;

import com.google.gson.Gson;
import io.javalin.websocket.WsCloseContext;
import io.javalin.websocket.WsCloseHandler;
import io.javalin.websocket.WsConnectContext;
import io.javalin.websocket.WsConnectHandler;
import io.javalin.websocket.WsMessageContext;
import io.javalin.websocket.WsMessageHandler;
import model.AuthData;
import model.GameData;
import org.eclipse.jetty.websocket.api.Session;
import service.AuthService;
import service.exception.UnauthorizedException;
import websocket.commands.UserGameCommand;
import websocket.messages.NotificationMessage;

public class WebSocketHandler implements WsConnectHandler, WsMessageHandler, WsCloseHandler {

    private final ConnectionManager connectionManager;

    private final AuthService authService;

    private final DataAccess dataAccess;

    public WebSocketHandler(ConnectionManager connectionManager, AuthService authService, DataAccess dataAccess) {
        this.connectionManager = connectionManager;
        this.authService = authService;
        this.dataAccess = dataAccess;
    }

    @Override
    public void handleConnect(WsConnectContext ctx) {
        System.out.println("Websocket connected");
        ctx.enableAutomaticPings();
    }

    @Override
    public void handleMessage(WsMessageContext ctx) {
        UserGameCommand command = new Gson().fromJson(ctx.message(), UserGameCommand.class);
        switch (command.getCommandType()) {
            case CONNECT -> {
                try {
                    AuthData auth = this.authService.authenticate(command.getAuthToken());
                    GameData game = this.dataAccess.getGame(command.getGameID());
                    connect(command.getGameID(), auth.username(), ctx.session);
                } catch (UnauthorizedException | DataAccessException e) {
                    sendError(session, e.getMessage());
                }
            }
            case LEAVE -> {
                try {
                    AuthData auth = this.authService.authenticate(command.getAuthToken());
                    GameData game = this.dataAccess.getGame(command.getGameID());
                    leave(command.getGameID(), auth.username(), ctx.session);
                } catch (UnauthorizedException | DataAccessException e) {
                    sendError(session, e.getMessage());
                }
            }
        }
    }

    private void connect(int gameID, String username, Session session) {
        connectionManager.add(gameID, session);
        var message = String.format("%s has entered the game", username);
        var notification = new NotificationMessage(message);
        connectionManager.broadcastAll(gameID, notification);
    }

    private void leave(int gameID, String username, Session session) {
        connectionManager.remove(gameID, session);
        if (session != null) {
            var message = String.format("%s has left the game", username);
            var notification = new NotificationMessage(message);
            connectionManager.broadcastAll(gameID, notification);
        }
    }
}
