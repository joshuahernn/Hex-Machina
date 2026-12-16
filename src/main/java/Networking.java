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
import java.util.ArrayDeque;
import java.util.concurrent.ArrayBlockingQueue;

public class Networking {

    public static final int UPDATES_PER_SECOND = 20;
    public static final int HOST_PLAYER_ID = 1;
    public static final int MAX_PLAYERS = 3;
    private static final int PORT = 54555;
    private static final int MAX_PENDING_MESSAGES = 128;
    // Player positions and attacks are plain JSON. An enemy message carries a complete host snapshot.
    private static final String ENEMY_MESSAGE = "enemies ";
    private static final String HERO_HIT_MESSAGE = "heroHit ";
    private static final String CHEAT_MESSAGE = "cheat "; // a world cheat the joining player typed, for the host to carry out
    private static final int MAX_CHEAT_LENGTH = 64;
    private static final String WEAPON_MESSAGE = "weapon "; // picking up and dropping floor weapons: see WeaponMessage
    private static final String LOOT_MESSAGE = "loot ";

    private static final String WELCOME = "welcome ";
    private static final String SPAWN = "spawn";
    private static final String LEFT = "left ";
    private static final String FULL = "full";

    // The host has a socket for each guest. A guest only connects to the host.
    private final Peer[] peers = new Peer[MAX_PLAYERS + 1];
    private final RemotePlayerBuffer[] history = new RemotePlayerBuffer[MAX_PLAYERS + 1];
    private final Json hostWriter = new Json(JsonWriter.OutputType.json);
    private final ArrayDeque<HeroHit> heroHits = new ArrayDeque<>();
    private EnemyWorldState receivedEnemyState;
    private int pendingSpawns;
    private ServerSocket server;
    private LanDiscovery discovery;
    private int localPlayerId;
    private boolean started;
    private boolean disposed;
    private volatile String status = "H: Host | J: Find game";

    public Networking() {
        for (int id = 1; id <= MAX_PLAYERS; id++) {
            history[id] = new RemotePlayerBuffer();
        }
    }

    public static boolean isClient(int id) {
        return id > HOST_PLAYER_ID && id <= MAX_PLAYERS;
    }

    public void connect() {
        start("Looking for a LAN game...", 0, lan -> {
            String hostAddress = lan.find(PORT);
            synchronized (this) {
                if (disposed) return;
                if (hostAddress == null) {
                    started = false;
                    status = "No game found - J: Retry";
                    return;
                }
                status = "Joining game...";
            }
            SocketHints hints = new SocketHints();
            hints.connectTimeout = 3000;
            Socket connection = Gdx.net.newClientSocket(Net.Protocol.TCP, hostAddress, PORT, hints);
            synchronized (this) {
                if (disposed) {
                    connection.dispose();
                    return;
                }
                Peer host = new Peer(HOST_PLAYER_ID, connection);
                peers[HOST_PLAYER_ID] = host;
                host.start();
            }
        });
    }

    public void host() {
        start("Starting host...", PORT, lan -> {
            ServerSocketHints hints = new ServerSocketHints();
            hints.acceptTimeout = 0;
            ServerSocket listener;
            synchronized (this) {
                if (disposed) return;
                listener = Gdx.net.newServerSocket(Net.Protocol.TCP, "0.0.0.0", PORT, hints);
                server = listener;
                startThread("lan-discovery", () -> lan.answer(this::hasRoom));
                localPlayerId = HOST_PLAYER_ID;
                updateHostStatus();
            }

            // Keep listening so someone can join again after a guest leaves.
            while (true) {
                Socket connection = listener.accept(new SocketHints());
                if (!lan.isLocalPeer(connection.getRemoteAddress())) {
                    connection.dispose();
                    continue;
                }
                if (!addGuest(connection)) {
                    try {
                        connection.getOutputStream().write((FULL + "\n").getBytes(StandardCharsets.UTF_8));
                    } catch (IOException | RuntimeException ignored) {
                        // The guest may already have left.
                    } finally {
                        connection.dispose();
                    }
                }
            }
        });
    }

    private synchronized boolean hasRoom() {
        for (int id = HOST_PLAYER_ID + 1; id <= MAX_PLAYERS; id++) {
            if (peers[id] == null) return true;
        }
        return false;
    }

    private synchronized boolean addGuest(Socket connection) {
        if (disposed) return false;
        for (int id = HOST_PLAYER_ID + 1; id <= MAX_PLAYERS; id++) {
            if (peers[id] != null) continue;
            Peer guest = new Peer(id, connection);
            peers[id] = guest;
            guest.send(WELCOME + id);
            guest.start();
            updateHostStatus();
            return true;
        }
        return false;
    }

    private void updateHostStatus() {
        int players = 1;
        for (Peer peer : peers) {
            if (peer != null) players++;
        }
        status = players == 1 ? "Hosting - waiting for players" : "Host: " + players + "/" + MAX_PLAYERS + " players";
    }

    private synchronized boolean welcome(Peer host, String line) {
        if (peers[HOST_PLAYER_ID] != host) return false;
        if (FULL.equals(line)) {
            disconnected(host);
            status = "Room full - J: Retry join";
            return false;
        }
        if (line == null || !line.startsWith(WELCOME)) return false;
        int id = Integer.parseInt(line.substring(WELCOME.length()));
        if (!isClient(id)) return false;
        localPlayerId = id;
        status = "Joined as P" + id;
        return true;
    }

    // Each connection gets its own writer so a slow guest cannot block the other guest or rendering.
    private final class Peer {
        final int id;
        final Socket socket;
        boolean spawned;
        final ArrayDeque<String> cheats = new ArrayDeque<>();
        final ArrayDeque<WeaponMessage> weapons = new ArrayDeque<>();
        final ArrayDeque<LootMessage> loot = new ArrayDeque<>();
        final ArrayBlockingQueue<String> outgoing = new ArrayBlockingQueue<>(MAX_PENDING_MESSAGES);
        // Slot zero holds the world snapshot. Each other slot holds one player's latest position.
        final String[] pending = new String[MAX_PLAYERS + 1];
        Thread writer;

        Peer(int id, Socket socket) {
            this.id = id;
            this.socket = socket;
        }

        void start() {
            writer = startThread("network-writer-" + id, this::writeMessages);
            startThread("network-reader-" + id, this::readMessages);
        }

        void close() {
            writer.interrupt();
            socket.dispose();
        }

        void sendUpdate(int slot, String message, boolean attack) {
            if (pending[slot] != null) outgoing.remove(pending[slot]);
            pending[slot] = null;
            if (attack) {
                send(message);
            } else if (outgoing.offer(message)) {
                pending[slot] = message;
            }
        }

        // Hits, attacks and item transfers must survive newer positions and world snapshots.
        void send(String message) {
            if (outgoing.offer(message)) return;
            for (int slot = 0; slot < pending.length; slot++) {
                if (pending[slot] != null) outgoing.remove(pending[slot]);
                pending[slot] = null;
            }
            if (!outgoing.offer(message)) disconnected(this);
        }

        void writeMessages() {
            try {
                BufferedWriter output = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
                while (!Thread.currentThread().isInterrupted()) {
                    String line = outgoing.take();
                    output.write(line);
                    output.newLine();
                    output.flush();
                }
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            } catch (IOException | RuntimeException error) {
                disconnected(this);
            }
        }

        void readMessages() {
            try {
                BufferedReader input = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                if (id == HOST_PLAYER_ID && !welcome(this, input.readLine())) return;
                Json json = new Json();
                json.setTypeName(null);
                String line;
                while ((line = input.readLine()) != null) {
                    receive(this, json, line);
                }
            } catch (IOException | RuntimeException error) {
                // Closing the socket also wakes a reader waiting for a line.
            } finally {
                disconnected(this);
            }
        }
    }

    private void receive(Peer sender, Json json, String line) {
        boolean fromHost = sender.id == HOST_PLAYER_ID;
        if (line.startsWith(ENEMY_MESSAGE)) {
            if (!fromHost) return;
            EnemyWorldState state = json.fromJson(EnemyWorldState.class, line.substring(ENEMY_MESSAGE.length()));
            if (state == null || !state.isValid()) return;
            synchronized (this) {
                if (peers[sender.id] == sender) receivedEnemyState = state;
            }
        } else if (line.startsWith(HERO_HIT_MESSAGE)) {
            if (!fromHost) return;
            HeroHit hit = json.fromJson(HeroHit.class, line.substring(HERO_HIT_MESSAGE.length()));
            if (hit == null || !hit.isValid()) return;
            synchronized (this) {
                if (peers[sender.id] == sender) enqueue(sender, heroHits, hit);
            }
        } else if (line.startsWith(WEAPON_MESSAGE)) {
            WeaponMessage message = json.fromJson(WeaponMessage.class, line.substring(WEAPON_MESSAGE.length()));
            synchronized (this) {
                if (peers[sender.id] == sender && message != null && message.isValid() && message.isFor(localPlayerId)) {
                    enqueue(sender, sender.weapons, message);
                }
            }
        } else if (line.startsWith(LOOT_MESSAGE)) {
            LootMessage message = json.fromJson(LootMessage.class, line.substring(LOOT_MESSAGE.length()));
            synchronized (this) {
                if (peers[sender.id] == sender && message != null && message.isValid() && message.isFor(localPlayerId)) {
                    enqueue(sender, sender.loot, message);
                }
            }
        } else if (line.startsWith(CHEAT_MESSAGE)) {
            String cheat = line.substring(CHEAT_MESSAGE.length());
            if (fromHost || cheat.isEmpty() || cheat.length() > MAX_CHEAT_LENGTH) return;
            synchronized (this) {
                if (peers[sender.id] == sender) enqueue(sender, sender.cheats, cheat);
            }
        } else if (SPAWN.equals(line)) {
            synchronized (this) {
                if (fromHost && peers[sender.id] == sender) pendingSpawns++;
            }
        } else if (line.startsWith(LEFT)) {
            if (!fromHost) return;
            int id = Integer.parseInt(line.substring(LEFT.length()));
            synchronized (this) {
                if (peers[sender.id] == sender && isClient(id) && id != localPlayerId) history[id].clear();
            }
        } else {
            PlayerState state = json.fromJson(PlayerState.class, line);
            if (validPlayer(state)) receivePlayer(sender, state, line);
        }
    }

    private <T> void enqueue(Peer sender, ArrayDeque<T> messages, T message) {
        if (messages.size() >= MAX_PENDING_MESSAGES) {
            disconnected(sender);
            return;
        }
        messages.add(message);
    }

    private synchronized void receivePlayer(Peer sender, PlayerState state, String line) {
        if (peers[sender.id] != sender || state.id == localPlayerId) return;
        if (sender.id != HOST_PLAYER_ID && state.id != sender.id) return;

        history[state.id].add(state, System.nanoTime());
        // The host forwards each guest's update to the other guest without echoing it back.
        if (localPlayerId == HOST_PLAYER_ID) {
            // Only a new connection's first valid position is an arrival. A joining guest
            // should not hear a separate chime for every hero already in the room.
            if (!sender.spawned) {
                sender.spawned = true;
                pendingSpawns++;
                for (Peer guest : peers) {
                    if (guest != null) guest.send(SPAWN);
                }
            }
            sendToOthers(state.id, line, state.attack != null);
        }
    }

    private boolean validPlayer(PlayerState state) {
        if (state == null || state.id < 1 || state.id > MAX_PLAYERS || state.heroClass == null) return false;
        if (!Float.isFinite(state.x) || !Float.isFinite(state.y)) return false;
        if (!Float.isFinite(state.health) || state.health < 0f || state.health > Hero.MAX_HEALTH) return false;
        if (state.checkpoint < 0 || state.respawns < 0) return false;
        if (!PowerStats.isValid(state)) return false;
        if (!Float.isFinite(state.walkTime) || state.walkTime < 0f) return false;
        if (!Float.isFinite(state.chargeTime) || state.chargeTime < 0f) return false;
        if (state.aimAngle != null && !Float.isFinite(state.aimAngle)) return false;
        return state.attack == null || validAttack(state);
    }

    private boolean validAttack(PlayerState state) {
        AttackEvent event = state.attack;
        if (event.kind == null || event.swing == null || !Float.isFinite(event.targetX) || !Float.isFinite(event.targetY)) {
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

    public synchronized int getLocalPlayerId() {
        return localPlayerId;
    }

    public synchronized boolean hasPeers() {
        for (Peer peer : peers) {
            if (peer != null) return true;
        }
        return false;
    }

    private void sendToOthers(int sourceId, String line, boolean attack) {
        for (Peer peer : peers) {
            if (peer != null && peer.id != sourceId) peer.sendUpdate(sourceId, line, attack);
        }
    }

    public synchronized void sendPosition(String message) {
        if (localPlayerId != 0) sendToOthers(localPlayerId, message, false);
    }

    public synchronized void sendAttack(String message) {
        if (localPlayerId != 0) sendToOthers(localPlayerId, message, true);
    }

    public synchronized void sendEnemyState(EnemyWorldState state) {
        if (localPlayerId == HOST_PLAYER_ID) sendToOthers(0, ENEMY_MESSAGE + hostWriter.toJson(state), false);
    }

    public synchronized EnemyWorldState pollEnemyState() {
        EnemyWorldState state = receivedEnemyState;
        receivedEnemyState = null;
        return state;
    }

    public synchronized void sendHeroHit(int id, HeroHit hit) {
        if (localPlayerId == HOST_PLAYER_ID && peers[id] != null) {
            peers[id].send(HERO_HIT_MESSAGE + hostWriter.toJson(hit));
        }
    }

    public synchronized HeroHit pollHeroHit() {
        return heroHits.poll();
    }

    public synchronized boolean pollSpawn() {
        if (pendingSpawns == 0) return false;
        pendingSpawns--;
        return true;
    }

    public synchronized void sendCheat(String line) {
        if (isClient(localPlayerId) && line.length() <= MAX_CHEAT_LENGTH) {
            peers[HOST_PLAYER_ID].send(CHEAT_MESSAGE + line);
        }
    }

    public synchronized String pollCheat(int id) {
        return peers[id] == null ? null : peers[id].cheats.poll();
    }

    public void sendWeapon(WeaponMessage message) {
        sendWeapon(HOST_PLAYER_ID, message);
    }

    public synchronized void sendWeapon(int id, WeaponMessage message) {
        if (peers[id] != null && message.isFor(id)) peers[id].send(WEAPON_MESSAGE + hostWriter.toJson(message));
    }

    public synchronized WeaponMessage pollWeapon(int id) {
        return peers[id] == null ? null : peers[id].weapons.poll();
    }

    public void sendLoot(LootMessage message) {
        sendLoot(HOST_PLAYER_ID, message);
    }

    public synchronized void sendLoot(int id, LootMessage message) {
        if (peers[id] != null && message.isFor(id)) peers[id].send(LOOT_MESSAGE + hostWriter.toJson(message));
    }

    public synchronized LootMessage pollLoot(int id) {
        return peers[id] == null ? null : peers[id].loot.poll();
    }

    public synchronized boolean sampleRemoteState(int id, PlayerState result) {
        return history[id].sample(System.nanoTime(), result);
    }

    public synchronized PlayerState pollRemoteAttack(int id) {
        return history[id].pollAttack();
    }

    private synchronized void disconnected(Peer peer) {
        if (peers[peer.id] != peer) return;

        if (peer.id == HOST_PLAYER_ID) {
            closeSockets();
            status = "Disconnected - H: Host | J: Join";
            return;
        }

        peers[peer.id] = null;
        peer.close();
        history[peer.id].clear();
        for (Peer other : peers) {
            if (other != null) other.send(LEFT + peer.id);
        }
        updateHostStatus();
    }

    private Thread startThread(String name, Runnable action) {
        Thread thread = new Thread(action, name);
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    private interface NetworkTask {
        void run(LanDiscovery lan) throws IOException;
    }

    private synchronized void start(String message, int discoveryPort, NetworkTask action) {
        if (started || disposed) return;
        started = true;
        status = message;
        startThread("networking", () -> {
            try (LanDiscovery lan = new LanDiscovery(discoveryPort)) {
                synchronized (this) {
                    if (disposed) return;
                    discovery = lan;
                }
                action.run(lan);
            } catch (IOException | RuntimeException error) {
                synchronized (this) {
                    if (disposed) return;
                    closeSockets();
                    status = "Connection failed - H: Host | J: Retry join";
                    Gdx.app.error("Networking", "Connection failed", error);
                }
            }
        });
    }

    public String getStatus() {
        return status;
    }

    public synchronized void dispose() {
        if (disposed) return;
        disposed = true;
        closeSockets();
    }

    private void closeSockets() {
        if (discovery != null) {
            discovery.close();
            discovery = null;
        }
        if (server != null) {
            server.dispose();
            server = null;
        }
        for (int id = 1; id <= MAX_PLAYERS; id++) {
            if (peers[id] != null) peers[id].close();
            peers[id] = null;
            history[id].clear();
        }
        receivedEnemyState = null;
        heroHits.clear();
        pendingSpawns = 0;
        localPlayerId = 0;
        started = false;
    }
}
