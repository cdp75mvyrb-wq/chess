package server.websocket;
import dataaccess.DataAccess;
import dataaccess.DataAccessException;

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
import websocket.messages.ErrorMessage;
import websocket.messages.LoadGameMessage;
import websocket.messages.NotificationMessage;

import java.io.IOException;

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
    public void handleClose(WsCloseContext ctx) {
        System.out.println("Websocket closed");
    }

    @Override
    public void handleConnect(WsConnectContext ctx) {
        System.out.println("Websocket connected");
        ctx.enableAutomaticPings();
    }

    @Override
    public void handleMessage(WsMessageContext ctx) {
        UserGameCommand command = new Gson().fromJson(ctx.message(), UserGameCommand.class);
        if (ctx.session != null) {
            try {
                AuthData auth = this.authService.authenticate(command.getAuthToken());
                GameData game = this.dataAccess.getGame(command.getGameID());
                if (game == null) {
                    sendError(ctx.session, "Error: game not found");
                }
                switch (command.getCommandType()) {
                    case CONNECT -> connect(game, auth.username(), ctx.session);
                    case LEAVE -> leave(game, auth.username(), ctx.session);
                    case RESIGN -> resign(game, auth.username(), ctx.session);
                    case MAKE_MOVE -> make_move(game, auth.username(), ctx.session);
                }
            } catch (UnauthorizedException | DataAccessException e) {
                sendError(ctx.session, e.getMessage());
            } catch (IOException e) {
            }
        }
    }

    private void make_move(GameData game, String username, Session session) {

    }

    private void resign(GameData game, String username, Session session) throws DataAccessException, IOException {
        String color = getPlayerColor(game, username);
        if (color == null) {
            connectionManager.send(session, new ErrorMessage("You are an observer and cannot resign"));
            return;
        }
        if (!game.game().isGameOver()) {
            game.game().setGameOver();
            dataAccess.updateGame(game);
            connectionManager.broadcastAll(
                    game.gameID(),
                    new NotificationMessage(String.format("%s has resigned", username))
            );
        } else {
            connectionManager.send(session, new ErrorMessage("You cannot resign on a finished game"));
        }
    }

    private String getPlayerColor(GameData game, String username) {
        if (username.equals(game.whiteUsername())) {
            return "WHITE";
        } else if (username.equals(game.blackUsername())) {
            return "BLACK";
        } else {
            return null;
        }
    }

    private void connect(GameData game, String username, Session session) throws IOException {
        connectionManager.add(game.gameID(), session);
        String message;
        String color = getPlayerColor(game, username);
        if (color != null) {
            message = String.format("%s joined as %s", username, color);
        } else {
            message = String.format("%s joined as an observer", username);
        }
        var notification = new NotificationMessage(message);
        connectionManager.broadcastAll(game.gameID(), notification, session);
        connectionManager.send(session, new LoadGameMessage(game.game()));
    }

    private void leave(GameData game, String username, Session session) throws DataAccessException {
        connectionManager.remove(game.gameID(), session);
        String color = getPlayerColor(game, username);
        GameData newGame = game;
        if (color != null) {
            switch (color) {
                case "WHITE" -> newGame = new GameData(
                        game.gameID(),
                        null,
                        game.blackUsername(),
                        game.gameName(),
                        game.game()
                );
                case "BLACK" -> newGame = new GameData(
                        game.gameID(),
                        game.whiteUsername(),
                        null,
                        game.gameName(),
                        game.game()
                );
            }
        dataAccess.updateGame(newGame);}
        var message = String.format("%s has left the game", username);
        var notification = new NotificationMessage(message);
        connectionManager.broadcastAll(game.gameID(), notification);
    }

    private void sendError(Session session, String errorMessage) {
        try {
            connectionManager.send(session, new ErrorMessage(errorMessage));
        } catch (IOException e) {
            // the root client's connection is broken, so there's no one to tell
        }
    }
}
