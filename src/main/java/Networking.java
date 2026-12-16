import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Net;
import com.badlogic.gdx.net.ServerSocket;
import com.badlogic.gdx.net.ServerSocketHints;
import com.badlogic.gdx.net.Socket;
import com.badlogic.gdx.net.SocketHints;
import com.badlogic.gdx.utils.Json;
import com.badlogic.gdx.utils.JsonWriter;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ArrayBlockingQueue;

public class Networking {

    public static final int UPDATES_PER_SECOND = 20;
    public static final int HOST_PLAYER_ID = 1;
    public static final int CLIENT_PLAYER_ID = 2;
    private static final String HOST = "127.0.0.1";
    private static final int PORT = 54555;
    private static final int MAX_PENDING_MESSAGES = 128;
    // Player positions and attacks are plain JSON. An enemy message carries a complete host snapshot.
    private static final String ENEMY_MESSAGE = "enemies ";
    private static final String HERO_HIT_MESSAGE = "heroHit ";
    private static final String CHEAT_MESSAGE = "cheat "; // a world cheat the joining player typed, for the host to carry out
    private static final int MAX_CHEAT_LENGTH = 64;
    private static final String WEAPON_MESSAGE = "weapon "; // picking up and dropping floor weapons: see WeaponMessage
    private static final String LOOT_MESSAGE = "loot "; // opening chests, and powerups the host gives a joined player: see LootMessage
    private final ArrayBlockingQueue<LootMessage> lootMessages = new ArrayBlockingQueue<>(MAX_PENDING_MESSAGES);

    private Socket socket;
    private ServerSocket server;
    private ArrayBlockingQueue<String> outgoing;
    private String pendingPosition;
    private String pendingEnemyMessage;
    private EnemyWorldState receivedEnemyState;
    private final ArrayBlockingQueue<HeroHit> heroHits = new ArrayBlockingQueue<>(MAX_PENDING_MESSAGES);
    private final ArrayBlockingQueue<String> cheats = new ArrayBlockingQueue<>(MAX_PENDING_MESSAGES);
    private final ArrayBlockingQueue<WeaponMessage> weaponMessages = new ArrayBlockingQueue<>(MAX_PENDING_MESSAGES);
    private final Json hostWriter = new Json(JsonWriter.OutputType.json);
    private Thread writerThread;
    private int localPlayerId;
    private final RemotePlayerBuffer remoteHistory = new RemotePlayerBuffer();
    private boolean started;
    private boolean disposed;

    // The game thread can read status changes made by the networking thread.
    private volatile String status = "H: Host | J: Join (same computer)";

    public void connect() {

        Runnable action = () -> {
            SocketHints hints = new SocketHints();
            hints.connectTimeout = 3000;

            Socket connection = Gdx.net.newClientSocket(
                Net.Protocol.TCP,
                HOST,
                PORT,
                hints
            );

            startMessaging(connection, CLIENT_PLAYER_ID, "Client: connected to host");
        };

        start("Connecting to host...", action);
    }

    public void host() {

        Runnable action = () -> {
            ServerSocketHints hints = new ServerSocketHints();
            hints.acceptTimeout = 0; // Keep waiting until a player joins or the game closes.

            ServerSocket listeningServer;

            synchronized (this) {
                if (disposed) {
                    return;
                }

                listeningServer = Gdx.net.newServerSocket(
                    Net.Protocol.TCP,
                    HOST,
                    PORT,
                    hints
                );

                server = listeningServer;
                status = "Host: waiting for a player...";
            }

            SocketHints socketHints = new SocketHints();
            Socket connection = listeningServer.accept(socketHints);

            startMessaging(connection, HOST_PLAYER_ID, "Host: player connected");
        };

        start("Starting host...", action);
    }

    private void startMessaging(Socket connection, int playerId, String connectedStatus) {

        ArrayBlockingQueue<String> messages = new ArrayBlockingQueue<>(MAX_PENDING_MESSAGES);

        synchronized (this) {
            if (disposed) {
                connection.dispose();
                return;
            }

            socket = connection;
            outgoing = messages;
            localPlayerId = playerId;

            Runnable action = () -> {
                writeMessages(connection, messages);
            };

            writerThread = new Thread(action, "network-writer");
            writerThread.setDaemon(true);
            writerThread.start();

            status = connectedStatus;
        }

        // This runs on the connection thread, so waiting for a line is safe.
        try {
            InputStreamReader input = new InputStreamReader(
                connection.getInputStream(),
                StandardCharsets.UTF_8
            );

            BufferedReader reader = new BufferedReader(input);
            Json json = new Json();
            json.setTypeName(null); // The message type determines the concrete DTO.

            while (true) {
                String message = reader.readLine();

                if (message == null) {
                    break;
                }

                if (message.startsWith(ENEMY_MESSAGE)) {
                    if (playerId == CLIENT_PLAYER_ID) {
                        EnemyWorldState state = json.fromJson(EnemyWorldState.class, message.substring(ENEMY_MESSAGE.length()));
                        receiveEnemyState(connection, state);
                    }
                    continue;
                }
                if (message.startsWith(CHEAT_MESSAGE)) {
                    if (playerId == HOST_PLAYER_ID) {
                        receiveCheat(connection, message.substring(CHEAT_MESSAGE.length()));
                    }
                    continue;
                }
                if (message.startsWith(WEAPON_MESSAGE)) {
                    receiveWeapon(connection, json.fromJson(WeaponMessage.class, message.substring(WEAPON_MESSAGE.length())));
                    continue;
                }
                if (message.startsWith(LOOT_MESSAGE)) {
                    receiveLoot(connection, json.fromJson(LootMessage.class, message.substring(LOOT_MESSAGE.length())));
                    continue;
                }
                if (message.startsWith(HERO_HIT_MESSAGE)) {
                    if (playerId == CLIENT_PLAYER_ID) {
                        HeroHit hit = json.fromJson(HeroHit.class, message.substring(HERO_HIT_MESSAGE.length()));
                        receiveHeroHit(connection, hit);
                    }
                    continue;
                }

                PlayerState received = json.fromJson(PlayerState.class, message);

                if (received == null) {
                    continue;
                }

                if (!Float.isFinite(received.x)) {
                    continue;
                }

                if (!Float.isFinite(received.y)) {
                    continue;
                }

                if (!Float.isFinite(received.health) || received.health < 0f || received.health > Hero.MAX_HEALTH) {
                    continue;
                }

                if (!Float.isFinite(received.walkTime)) {
                    continue;
                }

                if (received.walkTime < 0f) {
                    continue;
                }

                if (received.heroClass == null) {
                    continue;
                }
                if (!Float.isFinite(received.chargeTime) || received.chargeTime < 0f) {
                    continue;
                }
                if (received.aimAngle != null && !Float.isFinite(received.aimAngle)) {
                    continue;
                }
                if (received.attack != null && !validAttack(received)) {
                    continue;
                }

                if (!Float.isFinite(received.damageMultiplier) || received.damageMultiplier < 1f
                        || received.damageMultiplier > PowerStats.MAX_DAMAGE_MULTIPLIER + 0.001f) {
                    continue;
                }

                synchronized (this) {
                    if (socket != connection) {
                        return;
                    }

                    long receivedAtNanos = System.nanoTime();
                    remoteHistory.add(received, receivedAtNanos);
                }
            }

        } catch (IOException | RuntimeException error) {
            // Closing the socket also wakes a reader waiting for a line.
        } finally {
            disconnected(connection);
        }
    }

    public synchronized int getLocalPlayerId() {
        return localPlayerId;
    }

    private boolean validAttack(PlayerState state) {
        AttackEvent event = state.attack;
        if (event.kind == null || !Float.isFinite(event.targetX) || !Float.isFinite(event.targetY)) {
            return false;
        }
        if (event.kind == AttackEvent.Kind.BOW_SHOT) {
            return state.weapon != null && state.weapon.type == WeaponType.RANGED;
        }
        if (event.kind == AttackEvent.Kind.MELEE_HIT) {
            return state.weapon != null && state.weapon.type == WeaponType.MELEE;
        }
        return true;
    }

    public void sendPosition(String message) {
        queueMessage(message, false);
    }

    public void sendAttack(String message) {
        queueMessage(message, true);
    }

    public synchronized void sendEnemyState(EnemyWorldState state) {
        if (localPlayerId != HOST_PLAYER_ID) return;
        if (pendingEnemyMessage != null) outgoing.remove(pendingEnemyMessage);
        String message = ENEMY_MESSAGE + hostWriter.toJson(state);
        pendingEnemyMessage = outgoing.offer(message) ? message : null;
    }

    private synchronized void receiveEnemyState(Socket connection, EnemyWorldState state) {
        if (socket == connection && state != null && state.isValid()) receivedEnemyState = state;
    }

    public synchronized EnemyWorldState pollEnemyState() {
        EnemyWorldState state = receivedEnemyState;
        receivedEnemyState = null;
        return state;
    }

    public synchronized void sendHeroHit(HeroHit hit) {
        if (localPlayerId == HOST_PLAYER_ID) queueReliableMessage(HERO_HIT_MESSAGE + hostWriter.toJson(hit));
    }

    private synchronized void receiveHeroHit(Socket connection, HeroHit hit) {
        if (socket != connection || hit == null || !hit.isValid()) return;
        if (!heroHits.offer(hit)) disconnected(connection);
    }

    public synchronized HeroHit pollHeroHit() {
        return heroHits.poll();
    }

    public synchronized void sendCheat(String line) {
        if (localPlayerId == CLIENT_PLAYER_ID && line.length() <= MAX_CHEAT_LENGTH) queueReliableMessage(CHEAT_MESSAGE + line);
    }

    private synchronized void receiveCheat(Socket connection, String line) {
        if (socket != connection || line.isEmpty() || line.length() > MAX_CHEAT_LENGTH) return;
        cheats.offer(line);
    }

    /** The next cheat a joined player sent, or null if there is none. */
    public synchronized String pollCheat() {
        return cheats.poll();
    }

    public synchronized void sendWeapon(WeaponMessage message) {
        if (localPlayerId != 0) queueReliableMessage(WEAPON_MESSAGE + hostWriter.toJson(message));
    }

    private synchronized void receiveWeapon(Socket connection, WeaponMessage message) {
        if (socket != connection || message == null || !message.isValid() || !message.isFor(localPlayerId)) return;
        if (!weaponMessages.offer(message)) disconnected(connection);
    }

    /** The next thing the other player's computer said about a floor weapon, or null if there is none. */
    public synchronized WeaponMessage pollWeapon() {
        return weaponMessages.poll();
    }

    private synchronized void queueMessage(String message, boolean attack) {

        if (outgoing == null) {
            return;
        }

        // Every player message includes a position. An attack can supersede the pending position.
        if (pendingPosition != null) {
            outgoing.remove(pendingPosition);
            pendingPosition = null;
        }
        if (attack) {
            queueReliableMessage(message);
        } else if (outgoing.offer(message)) {
            pendingPosition = message;
        }
    }

    private void queueReliableMessage(String message) {
        if (outgoing.offer(message)) return;
        // Positions and enemy snapshots can be replaced at the next tick. Hits and attacks cannot.
        if (pendingEnemyMessage != null) {
            outgoing.remove(pendingEnemyMessage);
            pendingEnemyMessage = null;
        }
        if (pendingPosition != null) {
            outgoing.remove(pendingPosition);
            pendingPosition = null;
        }
        if (!outgoing.offer(message)) disconnected(socket);
    }

    private void writeMessages(Socket connection, ArrayBlockingQueue<String> messages) {

        try {
            OutputStreamWriter output = new OutputStreamWriter(
                connection.getOutputStream(),
                StandardCharsets.UTF_8
            );

            BufferedWriter writer = new BufferedWriter(output);

            while (!Thread.currentThread().isInterrupted()) {
                String message = messages.take();

                writer.write(message);
                writer.newLine();
                writer.flush();
            }

        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        } catch (IOException | RuntimeException error) {
            disconnected(connection);
        }
    }

    private synchronized void disconnected(Socket connection) {

        if (socket != connection) {
            return;
        }

        closeSockets();

        started = false;
        status = "Disconnected - H: Host | J: Join";
    }

    // Start one connection attempt without making the game wait for it.
    private synchronized void start(String message, Runnable action) {

        if (started) {
            return;
        }

        if (disposed) {
            return;
        }

        started = true;
        status = message;

        Runnable connectionAction = () -> {
            try {
                action.run();

            } catch (RuntimeException error) {
                synchronized (this) {
                    if (disposed) {
                        return;
                    }

                    if (server != null) {
                        server.dispose();
                        server = null;
                    }

                    started = false;
                    status = "Connection failed - H: Host | J: Retry join";

                    Gdx.app.error("Networking", "Connection failed", error);
                }
            }
        };

        Thread thread = new Thread(connectionAction, "networking");
        thread.setDaemon(true);
        thread.start();
    }

    public synchronized void sendLoot(LootMessage message) {
        if (localPlayerId != 0) queueReliableMessage(LOOT_MESSAGE + hostWriter.toJson(message));
    }

    private synchronized void receiveLoot(Socket connection, LootMessage message) {
        if (socket != connection || message == null || !message.isValid() || !message.isFor(localPlayerId)) return;
        if (!lootMessages.offer(message)) disconnected(connection);
    }

    public synchronized LootMessage pollLoot() {
        return lootMessages.poll();
    }

    public String getStatus() {
        return status;
    }

    public synchronized boolean sampleRemoteState(PlayerState result) {

        long nowNanos = System.nanoTime();
        return remoteHistory.sample(nowNanos, result);
    }

    public synchronized PlayerState pollRemoteAttack() {
        return remoteHistory.pollAttack();
    }

    // Synchronizing prevents shutdown from racing with a new connection.
    public synchronized void dispose() {

        if (disposed) {
            return;
        }

        disposed = true;
        closeSockets();
    }

    private void closeSockets() {

        outgoing = null;
        pendingPosition = null;
        pendingEnemyMessage = null;
        receivedEnemyState = null;
        heroHits.clear();
        cheats.clear();
        weaponMessages.clear();
        remoteHistory.clear();
        localPlayerId = 0;
        lootMessages.clear();

        if (writerThread != null) {
            writerThread.interrupt();
        }

        if (socket != null) {
            socket.dispose();
        }

        if (server != null) {
            server.dispose();
        }

        writerThread = null;
        socket = null;
        server = null;
    }
}
