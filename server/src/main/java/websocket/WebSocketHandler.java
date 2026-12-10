package websocket;

import chess.InvalidMoveException;
import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import dataaccess.AuthDAO;
import dataaccess.GameDAO;

import chess.ChessMove;
import chess.ChessGame;
import chess.ChessPosition;

import io.javalin.websocket.WsMessageContext;
import model.AuthData;
import model.GameData;
import org.eclipse.jetty.websocket.api.Session;

import websocket.commands.UserGameCommand;
import websocket.commands.MakeMoveCommand;
import websocket.messages.ErrorMessage;
import websocket.messages.LoadGameMessage;
import websocket.messages.NotificationMessage;
import websocket.messages.ServerMessage;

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
        try {
            UserGameCommand command = gson.fromJson(
                    context.message(), UserGameCommand.class);

            if (command == null || command.getCommandType() == null) {
                connectionManager.send(context.session,
                        new ErrorMessage("Invalid command"));
                return;
            }

            switch (command.getCommandType()) {
                case CONNECT -> connect(command, context.session);
                case MAKE_MOVE -> makeMove(
                        gson.fromJson(context.message(), MakeMoveCommand.class),
                        context.session);
                case LEAVE -> leave(command, context.session);
                case RESIGN -> resign(command, context.session);
                default -> connectionManager.send(context.session,
                        new ErrorMessage("Not a valid command"));
            }
        } catch (JsonSyntaxException e) {
            connectionManager.send(context.session,
                    new ErrorMessage("Invalid Json"));
        }
    }

    private boolean validateRequiredFields(UserGameCommand command,
                                           Session session)
            throws IOException {
        if (command.getAuthToken() == null || command.getGameID() == null) {
            connectionManager.send(session,
                    new ErrorMessage("Missing required fields"));
            return false;
        }
        return true;
    }

    private AuthData validateAuth(UserGameCommand command, Session session)
            throws IOException {
        AuthData authData = authDAO.findToken(command.getAuthToken());

        if (authData == null) {
            connectionManager.send(session,
                    new ErrorMessage("Invalid auth token"));
        }
        return authData;
    }

    private GameData validateGame(UserGameCommand command, Session session)
            throws IOException {
        GameData gameData = gameDAO.findGame(command.getGameID());

        if (gameData == null) {
            connectionManager.send(session,
                    new ErrorMessage("Invalid game ID"));
        }
        return gameData;
    }

    private ChessGame.TeamColor getPlayerColor(
            String username, GameData gameData) {
        if (username.equals(gameData.whiteUsername())) {
            return ChessGame.TeamColor.WHITE;
        } else if (username.equals(gameData.blackUsername())) {
            return ChessGame.TeamColor.BLACK;
        } else {
            return null;
        }
    }

    private boolean isValidPosition(ChessPosition position) {
        if (position == null) {
            return false;
        } else if (position.getRow() > 8 || position.getRow() < 1) {
            return false;
        } else if (position.getColumn() > 8 || position.getColumn() < 1) {
            return false;
        } else {
            return true;
        }
    }

    private String checkGameStatus(GameData gameData) {
        ChessGame game = gameData.game();
        ChessGame.TeamColor playerColor = game.getTeamTurn();

        String playerName = playerColor == ChessGame.TeamColor.WHITE
                ? gameData.whiteUsername()
                : gameData.blackUsername();

        if (playerName == null) {
            playerName = playerColor.toString();
        }

        String response = null;
        if (game.isInCheckmate(playerColor)) {
            game.setGameOver(true);
            response = playerName + " is in checkmate";
        } else if (game.isInStalemate(playerColor)) {
            game.setGameOver(true);
            response = playerName + " is in stalemate";
        } else if (game.isInCheck(playerColor)) {
            response = playerName + " is in check";
        }
        return response;
    }

    private void connect(UserGameCommand command, Session session)
            throws IOException {
        if (!validateRequiredFields(command, session)) {
            return;
        }

        AuthData authData = validateAuth(command, session);
        if (authData == null) {
            return;
        }

        GameData gameData = validateGame(command, session);
        if (gameData == null) {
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

    private void makeMove(MakeMoveCommand command, Session session)
            throws IOException {
        if (!validateRequiredFields(command, session)) {
            return;
        }

        AuthData authData = validateAuth(command, session);
        if (authData == null) {
            return;
        }

        GameData gameData = validateGame(command, session);
        if (gameData == null) {
            return;
        }

        if (!connectionManager.isConnected(
                gameData.gameID(), authData.username(), session)) {
            connectionManager.send(session,
                    new ErrorMessage("Not connected to this game"));
            return;
        }

        ChessGame.TeamColor playerColor =
                getPlayerColor(authData.username(), gameData);

        if (playerColor == null) {
            connectionManager.send(session,
                    new ErrorMessage("Observers can't make moves"));
            return;
        }

        ChessMove move = command.getMove();
        if (move == null
                || !isValidPosition(move.getEndPosition())
                || !isValidPosition(move.getStartPosition())) {
            connectionManager.send(session,
                    new ErrorMessage("Invalid move data"));
            return;
        }

        ChessGame game = gameData.game();

        if (game.isGameOver()) {
            connectionManager.send(session,
                    new ErrorMessage("Game is ended"));
            return;
        }

        if (playerColor != game.getTeamTurn()) {
            connectionManager.send(session,
                    new ErrorMessage("It is not your turn"));
            return;
        }

        try {
            game.makeMove(move);
        } catch (InvalidMoveException e) {
            connectionManager.send(session,
                    new ErrorMessage(e.getMessage()));
            return;
        }
        String statusMessage = checkGameStatus(gameData);
        gameDAO.updateGame(gameData);

        connectionManager.broadcast(
                gameData.gameID(),
                null,
                new LoadGameMessage(game));

        ServerMessage moveMessage = new NotificationMessage(
                authData.username()
                + " moved from " + move.getStartPosition()
                + " to " + move.getEndPosition());
        connectionManager.broadcast(
                gameData.gameID(),
                session,
                moveMessage);

        if (statusMessage != null) {
            connectionManager.broadcast(
                    gameData.gameID(),
                    null,
                    new NotificationMessage(statusMessage));
        }
    }

    private void leave(UserGameCommand command, Session session)
            throws IOException {
        if (!validateRequiredFields(command, session)) {
            return;
        }

        AuthData authData = validateAuth(command, session);
        if (authData == null) {
            return;
        }

        GameData gameData = validateGame(command, session);
        if (gameData == null) {
            return;
        }

        if (!connectionManager.isConnected(
                gameData.gameID(), authData.username(), session)) {
            connectionManager.send(session,
                    new ErrorMessage("Not connected to this game"));
            return;
        }

        ChessGame.TeamColor playerColor =
                getPlayerColor(authData.username(), gameData);

        if (playerColor == ChessGame.TeamColor.WHITE) {
            GameData updatedGame = new GameData(
                    gameData.gameID(),
                    null,
                    gameData.blackUsername(),
                    gameData.gameName(),
                    gameData.game());
            gameDAO.updateGame(updatedGame);
        } else if (playerColor == ChessGame.TeamColor.BLACK) {
            GameData updatedGame = new GameData(
                    gameData.gameID(),
                    gameData.whiteUsername(),
                    null,
                    gameData.gameName(),
                    gameData.game());
            gameDAO.updateGame(updatedGame);
        }

        connectionManager.remove(gameData.gameID(), session);
        ServerMessage leaveMessage = new NotificationMessage(
                authData.username() + " left the game");

        connectionManager.broadcast(gameData.gameID(),
                null,
                leaveMessage);
    }

    private void resign(UserGameCommand command, Session session)
            throws IOException {
        if (!validateRequiredFields(command, session)) {
            return;
        }

        AuthData authData = validateAuth(command, session);
        if (authData == null) {
            return;
        }

        GameData gameData = validateGame(command, session);
        if (gameData == null) {
            return;
        }

        if (!connectionManager.isConnected(
                gameData.gameID(), authData.username(), session)) {
            connectionManager.send(session,
                    new ErrorMessage("Not connected to this game"));
            return;
        }

        ChessGame.TeamColor playerColor =
                getPlayerColor(authData.username(), gameData);
        if (playerColor == null) {
            connectionManager.send(session,
                    new ErrorMessage("Observers cannot resign"));
            return;
        }

        ChessGame game = gameData.game();
        if (game.isGameOver()) {
            connectionManager.send(session,
                    new ErrorMessage("Game is already over"));
            return;
        }

        game.setGameOver(true);
        gameDAO.updateGame(gameData);

        ServerMessage resignMessage = new NotificationMessage(
                authData.username() + " has resigned, game over");

        connectionManager.broadcast(gameData.gameID(),
                null,
                resignMessage);
    }
}
