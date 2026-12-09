package server.websocket;
import chess.*;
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
import websocket.commands.MakeMoveCommand;
import websocket.commands.UserGameCommand;
import websocket.messages.ErrorMessage;
import websocket.messages.LoadGameMessage;
import websocket.messages.NotificationMessage;

import java.io.IOException;

import static chess.ChessGame.TeamColor.WHITE;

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
                    case MAKE_MOVE -> {
                            MakeMoveCommand moveCommand = new Gson().fromJson(ctx.message(), MakeMoveCommand.class);
                            makeMove(game, auth.username(), moveCommand.getChessMove(), ctx.session);
                    }
                }
            } catch (UnauthorizedException | DataAccessException e) {
                sendError(ctx.session, e.getMessage());
            } catch (IOException e) {
            }
        }
    }

    private void makeMove(GameData game, String username, ChessMove move, Session session) throws DataAccessException {
        String color = getPlayerColor(game, username);
        //game over
        if (game.game().isGameOver()) {
            sendError(session, "Error: The game is over");
            return;
        }
        //observer
        if (color == null) {
            sendError(session, "Error: You are an observer and cannot make a move");
            return;
        }
        //not player's turn
        if (!color.equals(game.game().getTeamTurn().toString())) {
            sendError(session, "Error: You cannot make a move, it is not your turn");
            return;
        }
        ChessPiece piece = game.game().getBoard().getPiece(move.getStartPosition());
        try {
            game.game().makeMove(move);
        }
        catch (InvalidMoveException e) {
            sendError(session, "Error: Move invalid");
            return;
        }
        ChessGame.TeamColor opponent = game.game().getTeamTurn();
        String opponentUsername = color.equals(WHITE) ? game.blackUsername() : game.whiteUsername();
        if (game.game().isInCheckmate(opponent) || game.game().isInStalemate(opponent)) {
            game.game().setGameOver();
        }
        dataAccess.updateGame(game);
        connectionManager.broadcastAll(game.gameID(), new LoadGameMessage(game.game()));

        connectionManager.broadcastAll(
                game.gameID(),
                new NotificationMessage(
                        String.format("%s moved %s from %s to %s",
                                username,
                                piece.getPieceType().toString(),
                                toAlgebraic(move.getStartPosition()),
                                toAlgebraic(move.getEndPosition()))
                ),
                session
        );
        //check, checkmate, stalemate messages
        String message = null;
        if (game.game().isInCheckmate(opponent)) {
            message = String.format("%s is in checkmate\n\n%s wins!", opponentUsername, username);
        } else if (game.game().isInStalemate(opponent)) {
            message = String.format("Game reached stalemate, game complete");
        } else if (game.game().isInCheck(opponent)) {
            message = String.format("%s is in check", opponentUsername);
        }
        if (message != null) {
            var notification = new NotificationMessage(message);
            connectionManager.broadcastAll(game.gameID(), notification);
        }
    }

    private String toAlgebraic(ChessPosition position) {
        char file = (char) ('a' + position.getColumn() - 1);
        return "" + file + position.getRow();
    }

    private void resign(GameData game, String username, Session session) throws DataAccessException, IOException {
        String color = getPlayerColor(game, username);
        if (color == null) {
            connectionManager.send(session, new ErrorMessage("Error: You are an observer and cannot resign"));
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
            connectionManager.send(session, new ErrorMessage("Error: You cannot resign on a finished game"));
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
        }
    }
}
