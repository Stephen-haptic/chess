package websocket;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import dataaccess.AuthDAO;
import dataaccess.GameDAO;

import io.javalin.websocket.WsMessageContext;
import model.AuthData;
import model.GameData;
import org.eclipse.jetty.websocket.api.Session;

import websocket.commands.UserGameCommand;
import websocket.messages.ErrorMessage;
import websocket.messages.LoadGameMessage;
import websocket.messages.NotificationMessage;

import java.io.IOException;

public class WebSocketHandler {
    private final AuthDAO authDAO;
    private final GameDAO gameDAO;
    private final Gson gson = new Gson();
    private final ConnectionManager connectionManager =
            new ConnectionManager();

    public WebSocketHandler(AuthDAO authDAO, GameDAO gameDAO) {
        this.authDAO = authDAO;
        this.gameDAO = gameDAO;
    }

    public void onMessage(WsMessageContext context)
            throws IOException {
        UserGameCommand command;

        try {
            command = gson.fromJson(
                    context.message(), UserGameCommand.class);
        } catch (JsonSyntaxException e) {
            connectionManager.send(context.session,
                    new ErrorMessage("Invalid Json"));
            return;
        }

        if (command == null || command.getCommandType() == null) {
            connectionManager.send(context.session,
                    new ErrorMessage("Invalid command"));
            return;
        }

        switch (command.getCommandType()) {
            case CONNECT -> connect(command, context.session);
            default -> connectionManager.send(context.session,
                    new ErrorMessage("Not a valid command"));
        }
    }

    private void connect(UserGameCommand command, Session session)
            throws IOException {
        if (command.getAuthToken() == null || command.getGameID() == null) {
            connectionManager.send(session,
                    new ErrorMessage("Missing required fields"));
            return;
        }
        AuthData authData = authDAO.findToken(command.getAuthToken());

        if (authData == null) {
            connectionManager.send(session,
                    new ErrorMessage("Invalid auth token"));
            return;
        }

        GameData gameData = gameDAO.findGame(command.getGameID());

        if (gameData == null) {
            connectionManager.send(session,
                    new ErrorMessage("Invalid game ID"));
            return;
        }

        connectionManager.add(command.getGameID(), authData.username(), session);
        connectionManager.send(session,
                new LoadGameMessage(gameData.game()));

        String username = authData.username();
        String role;
        if (username.equals(gameData.whiteUsername())) {
            role = "white";
        } else if (username.equals(gameData.blackUsername())) {
            role = "black";
        } else {
            role = "an observer";
        }

        connectionManager.broadcast(gameData.gameID(), session,
                new NotificationMessage(username + " joined the game as " + role + "."));
    }
}
