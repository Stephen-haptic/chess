package websocket;

import jakarta.websocket.*;
import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import websocket.messages.ErrorMessage;
import websocket.messages.LoadGameMessage;
import websocket.messages.NotificationMessage;
import websocket.messages.ServerMessage;
import websocket.commands.UserGameCommand;

import java.net.URI;
import java.io.IOException;

public class WebSocketCommunicator extends Endpoint {
    private Session session;
    private final ServerMessageObserver observer;
    private final Gson gson = new Gson();

    public WebSocketCommunicator(
            String serverUrl,
            ServerMessageObserver observer)
            throws DeploymentException, IOException {
        this.observer = observer;
        String webSocketUrl = serverUrl.replaceFirst("^http", "ws") + "/ws";
        URI uri = URI.create(webSocketUrl);

        WebSocketContainer container =
                ContainerProvider.getWebSocketContainer();

        this.session = container.connectToServer(
                this,
                ClientEndpointConfig.Builder.create().build(),
                uri);
    }

    private void onMessage(String message) {
        ServerMessage serverMessage;

        try {
            serverMessage = gson.fromJson(message, ServerMessage.class);

            if (serverMessage == null
                    || serverMessage.getServerMessageType() == null) {
                observer.notify(new ErrorMessage("Invalid server message"));
                return;
            }

            switch (serverMessage.getServerMessageType()) {
                case NOTIFICATION -> serverMessage =
                        gson.fromJson(message, NotificationMessage.class);
                case LOAD_GAME -> serverMessage =
                        gson.fromJson(message, LoadGameMessage.class);
                case ERROR -> serverMessage =
                        gson.fromJson(message, ErrorMessage.class);
            }

        } catch (JsonSyntaxException e) {
            observer.notify(new ErrorMessage("Invalid JSON received from server"));
            return;
        }
        observer.notify(serverMessage);
    }

    public void send(UserGameCommand command) throws IOException {
        if (session == null || !session.isOpen()) {
            throw new IOException("Session not available");
        }

        String commandJson = gson.toJson(command);
        session.getBasicRemote().sendText(commandJson);
    }

    public void close() throws IOException {
        if (session != null || session.isOpen()) {
            session.close();
        }
        session = null;
    }

    @Override
    public void onOpen(Session session, EndpointConfig config) {
        session.addMessageHandler(String.class, this::onMessage);
    }
}
