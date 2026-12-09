package ui;

import chess.ChessBoard;
import chess.ChessGame;
import chess.ChessMove;
import chess.ChessPosition;
import chess.ChessPiece;
import client.ServerFacade;
import jakarta.websocket.DeploymentException;
import model.AuthData;
import websocket.ServerMessageObserver;
import websocket.messages.ServerMessage;
import websocket.messages.LoadGameMessage;
import websocket.messages.NotificationMessage;
import websocket.messages.ErrorMessage;

import java.io.IOException;
import java.util.Collection;
import java.util.Locale;
import java.util.Scanner;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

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
    private final CountDownLatch initialBoardLatch = new CountDownLatch(1);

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
                boolean initialLoad = initialBoardLatch.getCount() > 0;
                LoadGameMessage loadMessage = (LoadGameMessage) message;
                this.game = loadMessage.getGame();

                if (!initialLoad) {
                    out.println();
                }
                redraw();
                if (initialLoad) {
                    initialBoardLatch.countDown();
                } else {
                    printPrompt();
                }
            }
            case NOTIFICATION -> {
                out.println();
                NotificationMessage notificationMessage = (NotificationMessage) message;
                System.out.println(notificationMessage.getMessage());
                if (initialBoardLatch.getCount() == 0) {
                    printPrompt();
                }
            }
            case ERROR -> {
                out.println();
                ErrorMessage errorMessage = (ErrorMessage) message;
                System.out.println(errorMessage.getErrorMessage());
                if (initialBoardLatch.getCount() == 0) {
                    printPrompt();
                }
            }
        }
    }

    public void run() throws DeploymentException, IOException {
        facade.connect(
                authData.authToken(),
                gameID,
                this);

        try {
            if (!initialBoardLatch.await(5, TimeUnit.SECONDS)) {
                out.println("Timed out waiting for game to load");
                facade.disconnect();
                return;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            out.println("Game run interrupted");
            facade.disconnect();
            return;
        }

        boolean running = true;

        while (running) {
            printPrompt();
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

            case "move":
                makeMove();
                return true;

            case "resign":
                resign();
                return true;

            case "highlight":
                highlight();
                return true;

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

    private void makeMove() {
        if (playerColor == null) {
            out.println("Observers cannot make moves.");
            return;
        }

        out.print("Starting position: ");
        ChessPosition startPosition = parsePosition(scanner.nextLine());

        if (startPosition == null) {
            return;
        }

        out.print("Ending position: ");
        ChessPosition endingPosition = parsePosition(scanner.nextLine());

        if (endingPosition == null) {
            return;
        }

        ChessPiece piece = game.getBoard().getPiece(startPosition);
        if (piece == null) {
            out.println("Not a moveable piece");
            return;
        }

        if (piece.getTeamColor() != playerColor) {
            out.println("You cannot move an opponent's piece");
            return;
        }

        ChessPiece.PieceType promotionPiece = null;

        if (requiresPromotion(piece, endingPosition)) {
            promotionPiece = getPromotionPiece();

            if (promotionPiece == null) {
                out.println("Move cancelled.");
                return;
            }
        }

        ChessMove move = new ChessMove(
                startPosition,
                endingPosition,
                promotionPiece);

        try {
            facade.makeMove(authData.authToken(), gameID, move);
        } catch (IOException e) {
            out.println("Failed to make move: " + e.getMessage());
        }
    }

    private void resign() {
        if (playerColor == null) {
            out.println("Observers cannot resign");
            return;
        }
        while (true) {
            out.print("Are you sure you want to resign (yes/no): ");
            String confirmation = scanner.nextLine()
                    .trim().toLowerCase(Locale.ROOT);
            switch (confirmation) {
                case "yes":
                case "y":
                    try {
                        facade.resign(authData.authToken(), gameID);
                    } catch (IOException e) {
                        out.println("Failed to resign: " + e.getMessage());
                    }
                    return;
                case "no":
                case "n":
                    out.println("resignation canceled");
                    return;
                case "cancel":
                    out.println("Resignation canceled");
                    return;
                default:
                    out.println("Invalid response");
            }
        }
    }

    private void highlight() {
        out.print("Piece Position: ");
        ChessPosition position = parsePosition(scanner.nextLine());
        if (position == null) {
            return;
        }

        ChessGame currentGame = game;
        ChessPiece piece = game.getBoard().getPiece(position);
        if (piece == null) {
            out.println("Not a moveable piece");
            return;
        }

        Collection<ChessMove> legalMoves = currentGame.validMoves(position);

        boardUI.drawBoard(
                currentGame.getBoard(),
                perspective,
                position,
                legalMoves);
    }

    private void printPrompt() {
        out.print("[GAME] >>> ");
    }

    private ChessPosition parsePosition(String input) {
        if (input == null) {
            out.println("Not a valid position");
            return null;
        }

        input = input.trim().toLowerCase(Locale.ROOT);

        if (input.length() != 2) {
            out.println("Not a valid position");
            return null;
        }

        char file = input.charAt(0);
        char rank = input.charAt(1);

        if (file < 'a' || file > 'h'
                || rank < '1' || rank > '8') {
            out.println("Not a valid position");
            return null;
        }

        int col = file - 'a' + 1;
        int row = rank - '0';

        return new ChessPosition(row, col);
    }

    private ChessPiece.PieceType getPromotionPiece() {
        while (true) {
            out.print("Promote to (queen, rook, bishop, knight): ");
            String pieceType = scanner.nextLine().trim().toLowerCase(Locale.ROOT);
            switch (pieceType) {
                case "queen":
                    return ChessPiece.PieceType.QUEEN;

                case "rook":
                    return ChessPiece.PieceType.ROOK;

                case "bishop":
                    return ChessPiece.PieceType.BISHOP;

                case "knight":
                    return ChessPiece.PieceType.KNIGHT;

                case "cancel":
                    return null;

                default:
                    out.println("Not a valid promotion");
            }
        }
    }

    private boolean requiresPromotion(
            ChessPiece piece, ChessPosition endingPosition) {

        if (piece.getPieceType() != ChessPiece.PieceType.PAWN) {
            return false;
        }

        return (piece.getTeamColor() == ChessGame.TeamColor.WHITE
                && endingPosition.getRow() == 8)
                || (piece.getTeamColor() == ChessGame.TeamColor.BLACK
                && endingPosition.getRow() == 1);
    }
}
