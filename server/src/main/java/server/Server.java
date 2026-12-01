package server;
import com.google.gson.Gson;
import dataaccess.DataAccess;
import dataaccess.DataAccessException;
import dataaccess.sql.MySqlDataAccess;
import handler.GameHandler;
import handler.UserHandler;
import io.javalin.*;
import io.javalin.http.Context;
import server.websocket.ConnectionManager;
import server.websocket.WebSocketHandler;
import service.AuthService;
import service.ClearService;
import handler.ClearHandler;
import service.GameService;
import service.UserService;
import service.exception.AlreadyTakenException;
import service.exception.BadRequestException;
import service.exception.UnauthorizedException;
import java.util.Map;

public class Server {

    private final Javalin javalin;

    public Server() {
        javalin = Javalin.create(config -> config.staticFiles.add("web"));
        DataAccess dataAccess;
        try {
            dataAccess = new MySqlDataAccess();
        } catch (DataAccessException e) {
            throw new RuntimeException("Error: unable to initialize database", e);
        }
        ClearService clearService = new ClearService(dataAccess);
        ClearHandler clearHandler = new ClearHandler(clearService);
        AuthService authService = new AuthService(dataAccess);
        GameService gameService = new GameService(dataAccess, authService);
        UserService userService = new UserService(dataAccess, authService);
        UserHandler userHandler = new UserHandler(userService);
        GameHandler gameHandler = new GameHandler(gameService);
        ConnectionManager connectionManager = new ConnectionManager();
        WebSocketHandler webSocketHandler = new WebSocketHandler(connectionManager, authService, dataAccess);
        javalin.ws("/ws", ws -> {
            ws.onConnect(webSocketHandler);
            ws.onMessage(webSocketHandler);
            ws.onClose(webSocketHandler);
        });
        javalin.post("/user", userHandler::register);
        javalin.post("/session", userHandler::login);
        javalin.delete("/session", userHandler::logout);
        javalin.delete("/db", clearHandler::clear);
        javalin.post("/game", gameHandler::create);
        javalin.get("/game", gameHandler::list);
        javalin.put("/game", gameHandler::join);

        // exception handlers

        javalin.exception(BadRequestException.class,   (e, ctx) -> sendError(ctx, 400, e.getMessage()));
        javalin.exception(AlreadyTakenException.class, (e, ctx) -> sendError(ctx, 403, e.getMessage()));
        javalin.exception(DataAccessException.class,   (e, ctx) -> sendError(ctx, 500, e.getMessage()));
        javalin.exception(UnauthorizedException.class,   (e, ctx) -> sendError(ctx, 401, e.getMessage()));
    }

    private void sendError(Context ctx, int status, String message) {
        ctx.status(status);
        ctx.result(new Gson().toJson(Map.of("message", message)));
    }

    public int run(int desiredPort) {
        javalin.start(desiredPort);
        return javalin.port();
    }

    public void stop() {
        javalin.stop();
    }
}