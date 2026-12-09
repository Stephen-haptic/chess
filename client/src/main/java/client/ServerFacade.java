package client;

import com.google.gson.Gson;
import model.*;

import java.io.IOException;
import java.net.URI;
import java.net.UnknownServiceException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpRequest.BodyPublishers;

import websocket.WebSocketCommunicator;
import websocket.ServerMessageObserver;
import websocket.commands.UserGameCommand;
import websocket.commands.MakeMoveCommand;
import jakarta.websocket.DeploymentException;
import chess.ChessMove;

public class ServerFacade {
    private static final HttpClient CLIENT = HttpClient.newHttpClient();
    private WebSocketCommunicator webSocket;
    private final String serverUrl;
    private final Gson gson = new Gson();

    public ServerFacade(String serverUrl) {
        this.serverUrl = serverUrl;
    }

    private <T> T makeRequest(
            String method,
            String endpoint,
            Object requestBody,
            String authToken,
            Class<T> responseType
    ) throws IOException, InterruptedException {
        String url = serverUrl + endpoint;
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url));

        HttpRequest.BodyPublisher publisher;
        if (requestBody != null) {
            String json = gson.toJson(requestBody);
            publisher = BodyPublishers.ofString(json);
        } else {
            publisher = BodyPublishers.noBody();
        }
        builder.method(method, publisher);

        if (requestBody != null) {
            builder.header("Content-Type", "application/json");
        }
        if (authToken != null) {
            builder.header("Authorization", authToken);
        }

        HttpRequest request = builder.build();

        HttpResponse<String> response = CLIENT.send(request, HttpResponse.BodyHandlers.ofString());

        if (response.statusCode() > 199 && response.statusCode() < 300) {
            if (responseType == null) {
                return null;
            }
            return gson.fromJson(response.body(), responseType);
        }
        else {
            throw new IOException(
                    getErrorMessage(response.statusCode(), method, endpoint)
            );
        }
    }

    //Register
    public AuthData register(String username, String password, String email)
            throws IOException, InterruptedException {

        UserData user = new UserData(username, password, email);

        return makeRequest("POST", "/user", user, null, AuthData.class);
    }

    //Login
    public AuthData login(String username, String password)
            throws IOException, InterruptedException {

        LoginRequest loginRequest = new LoginRequest(username, password);

        return makeRequest("POST", "/session", loginRequest, null, AuthData.class);
    }

    //Logout
    public void logout(String authToken)
            throws IOException, InterruptedException {
        makeRequest("DELETE", "/session", null, authToken, null);
    }

    //List Games
    public ListGamesResult listGames (String authToken)
            throws IOException, InterruptedException {
        return makeRequest("GET", "/game", null, authToken, ListGamesResult.class);
    }

    //Create Game
    public CreateGameResult createGame (String gameName, String authToken)
            throws IOException, InterruptedException {
        CreateGameRequest gameRequest = new CreateGameRequest(gameName);

        return makeRequest("POST", "/game", gameRequest, authToken, CreateGameResult.class);
    }

    //Join Game
    public void joinGame(String playerColor, int gameID, String authToken)
            throws IOException, InterruptedException {
        JoinGameRequest joinGameRequest = new JoinGameRequest(playerColor, gameID);

        makeRequest("PUT", "/game", joinGameRequest, authToken, null);
    }

    private String getErrorMessage(int statusCode, String method, String endpoint) {
        switch (statusCode) {
            case 400:
                if (endpoint.equals("/user")) {
                    return "Please enter a valid username, password, and email.";
                }
                if (endpoint.equals("/game") && method.equals("POST")) {
                    return "Please enter a valid game name.";
                }
                if (endpoint.equals("/game") && method.equals("PUT")) {
                    return "Invalid game or player color. Please list the games and try again.";
                }
                return "Please check the information you entered and try again.";

            case 401:
                if (endpoint.equals("/session") && method.equals("POST")) {
                    return "Incorrect username or password. Please try again.";
                }
                return "Your session is no longer valid. Please login again.";

            case 403:
                if (endpoint.equals("/user")) {
                    return "That username is already taken. Please choose another.";
                }
                if (endpoint.equals("/game") && method.equals("PUT")) {
                    return "That color is already taken. Please choose another color or game.";
                }
                return "You do not have permission to perform this action.";

            case 500:
                return "Something went wrong on the chess server. Please try again later.";

            default:
                return "Unable to complete your request. Please try again.";
        }
    }

    public void connect(
            String authToken,
            int gameID,
            ServerMessageObserver observer
    ) throws DeploymentException, IOException {
        webSocket = new WebSocketCommunicator(serverUrl, observer);
        UserGameCommand command = new UserGameCommand(
                UserGameCommand.CommandType.CONNECT,
                authToken,
                gameID);
        sendCommand(command);
    }

    //Clear Database
    public void clearDatabase() throws IOException, InterruptedException {
        makeRequest("DELETE", "/db", null, null, null);
    }

    public void makeMove(String authToken, int gameID, ChessMove move)
            throws IOException {
        MakeMoveCommand command = new MakeMoveCommand(authToken, gameID, move);
        sendCommand(command);
    }

    public void leave(String authToken, int gameID) throws IOException {
        UserGameCommand command = new UserGameCommand(
                UserGameCommand.CommandType.LEAVE,
                authToken,
                gameID);
        sendCommand(command);
    }

    public void resign(String authToken, int gameID) throws IOException {
        UserGameCommand command = new UserGameCommand(
                UserGameCommand.CommandType.RESIGN,
                authToken,
                gameID);
        sendCommand(command);
    }

    public void disconnect() throws IOException {
        if (webSocket != null) {
            webSocket.close();
            webSocket = null;
        }
    }

    private void sendCommand(UserGameCommand command) throws IOException {
        if (webSocket == null) {
            throw new IOException("No active connection");
        }
        webSocket.send(command);
    }
}
