package ui;

import chess.ChessBoard;
import chess.ChessGame;
import client.ServerFacade;
import jakarta.websocket.DeploymentException;
import model.AuthData;
import websocket.ServerMessageObserver;
import websocket.messages.ServerMessage;
import websocket.messages.LoadGameMessage;
import websocket.messages.NotificationMessage;
import websocket.messages.ErrorMessage;

import java.io.IOException;
import java.util.Locale;
import java.util.Scanner;

import static java.lang.System.out;

public class GameplayUI implements ServerMessageObserver{
    private final ServerFacade facade;
    private final Scanner scanner;
    private final AuthData authData;
    private final int gameID;
    private final ChessGame.TeamColor playerColor;
    private final ChessGame.TeamColor perspective;
    private final ChessBoardUI boardUI;
    private volatile ChessGame game;

    public GameplayUI(
            ServerFacade facade,
            Scanner scanner,
            AuthData authData,
            int gameID,
            ChessGame.TeamColor playerColor) {
        this.facade = facade;
        this.scanner = scanner;
        this.authData = authData;
        this.gameID = gameID;
        this.playerColor = playerColor;
        this.perspective = playerColor == null
                ? ChessGame.TeamColor.WHITE
                : playerColor;
        this.boardUI = new ChessBoardUI();
    }

    @Override
    public void notify(ServerMessage message) {
        switch (message.getServerMessageType()) {
            case LOAD_GAME -> {
                LoadGameMessage loadMessage = (LoadGameMessage) message;
                this.game = loadMessage.getGame();
                redraw();
            }
            case NOTIFICATION -> {
                NotificationMessage notificationMessage = (NotificationMessage) message;
                System.out.println(notificationMessage.getMessage());
            }
            case ERROR -> {
                ErrorMessage errorMessage = (ErrorMessage) message;
                System.out.println(errorMessage.getErrorMessage());
            }
        }
    }

    public void run() throws DeploymentException, IOException {
        facade.connect(
                authData.authToken(),
                gameID,
                this);

        boolean running = true;

        while (running) {
            out.print("[GAME] >>> ");
            String command = scanner.nextLine().trim().toLowerCase(Locale.ROOT);
            running = handleCommand(command);
        }
    }

    private boolean handleCommand(String input) {
        switch (input) {
            case "help":
                help();
                return true;

            case "redraw":
                redraw();
                return true;

            case "leave":
                return leave();

            default:
                out.println("Unknown command. Type 'help' for available commands.");
                return true;
        }
    }

    private void help() {
        out.println("help - displays available commands");
        out.println("redraw - redraws the chessboard");
        out.println("move - make a chess move");
        out.println("leave - leaves the current game");
        out.println("resign - forfeits the current game");
        out.println("highlight - highlights legal moves for a piece");
    }

    private void redraw() {
        if (game == null) {
            out.println("Game has not yet loaded.");
            return;
        }
        ChessBoard board = game.getBoard();
        boardUI.drawBoard(board, perspective);
    }

    private boolean leave() {
        try {
            facade.leave(authData.authToken(), gameID);
        } catch (IOException e) {
            out.println("Failed to leave game: " + e.getMessage());
            return true;
        }
        try {
            facade.disconnect();
        } catch (IOException e) {
            out.println("Failed to disconnect: " + e.getMessage());
        }

        return false;
    }
}
