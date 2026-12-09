package server;

import dataaccess.*;
import dataaccess.sql.MySQLAuthDAO;
import dataaccess.sql.MySQLGameDAO;
import dataaccess.sql.MySQLUserDAO;
import exception.AlreadyTakenException;
import exception.BadRequestException;
import exception.UnauthorizedException;
import handler.*;
import io.javalin.*;
import service.*;
import io.javalin.json.JavalinGson;

import java.time.Duration;
import java.util.Map;
import websocket.WebSocketHandler;

public class Server {

    private final Javalin javalin;

    public Server() {
        try {
            DatabaseManager.createDatabase();
            DatabaseManager.createTables();
        } catch (DataAccessException ex) {
            throw new RuntimeException("Failed to initialize database", ex);
        }

        javalin = Javalin.create(config -> {
            config.staticFiles.add("web");
            config.jsonMapper(new JavalinGson());
        });

        MySQLUserDAO userDAO = new MySQLUserDAO();
        MySQLGameDAO gameDAO = new MySQLGameDAO();
        MySQLAuthDAO authDAO = new MySQLAuthDAO();
        ClearService clearService = new ClearService(userDAO, gameDAO, authDAO);
        ClearHandler clearHandler = new ClearHandler(clearService);
        RegisterService registerService = new RegisterService(userDAO, authDAO);
        RegisterHandler registerHandler = new RegisterHandler(registerService);
        LoginService loginService = new LoginService(userDAO, authDAO);
        LoginHandler loginHandler = new LoginHandler(loginService);
        LogoutService logoutService = new LogoutService(authDAO);
        LogoutHandler logoutHandler = new LogoutHandler(logoutService);
        CreateGameService createGameService = new CreateGameService(authDAO, gameDAO);
        CreateGameHandler createGameHandler = new CreateGameHandler(createGameService);
        ListGamesService listGamesService = new ListGamesService(authDAO, gameDAO);
        ListGamesHandler listGamesHandler = new ListGamesHandler(listGamesService);
        JoinGameService joinGameService = new JoinGameService(authDAO, gameDAO);
        JoinGameHandler joinGameHandler = new JoinGameHandler(joinGameService);
        WebSocketHandler webSocketHandler = new WebSocketHandler(authDAO, gameDAO);

        // Register your endpoints and exception handlers here.
        javalin.exception(BadRequestException.class, (exception, context) -> {
            context.status(400).json(Map.of("message", exception.getMessage()));
        });
        javalin.exception(AlreadyTakenException.class, (exception, context) -> {
            context.status(403).json(Map.of("message", exception.getMessage()));
        });
        javalin.exception(UnauthorizedException.class, (exception, context) -> {
            context.status(401).json(Map.of("message", exception.getMessage()));
        });
        javalin.exception(RuntimeException.class, (exception, context) -> {
            context.status(500).json(Map.of("message", "Error: Internal server error"));
        });
        javalin.ws("/ws", ws -> {
            ws.onConnect(ctx -> {
                ctx.session.setIdleTimeout(Duration.ZERO);
            });
            ws.onMessage(webSocketHandler::onMessage);
        });

        javalin.delete("/db", clearHandler::callClear);
        javalin.post("/user", registerHandler::register);
        javalin.post("/session", loginHandler::login);
        javalin.delete("/session", logoutHandler::logout);
        javalin.post("/game", createGameHandler::createGame);
        javalin.get("/game", listGamesHandler::listGames);
        javalin.put("/game", joinGameHandler::joinGame);
    }

    public int run(int desiredPort) {
        javalin.start(desiredPort);
        return javalin.port();
    }

    public void stop() {
        javalin.stop();
    }
}
