import com.badlogic.gdx.Gdx;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.function.BooleanSupplier;

// UDP locates a host. The game still uses TCP for all player and world updates.
final class LanDiscovery implements AutoCloseable {
    // Earlier builds cannot read loot messages or powerup snapshots.
    private static final String PROTOCOL = "HexMachina/2/";
    private static final String FIND = PROTOCOL + "find";
    private static final String OPEN = PROTOCOL + "open";
    private static final String FULL = PROTOCOL + "full";

    private final DatagramSocket socket;
    private final ArrayList<InterfaceAddress> networks = new ArrayList<>();

    LanDiscovery(int port) throws SocketException {
        for (NetworkInterface adapter : Collections.list(NetworkInterface.getNetworkInterfaces())) {
            if (!adapter.isUp()) continue;
            for (InterfaceAddress link : adapter.getInterfaceAddresses()) {
                if (link.getBroadcast() != null && link.getNetworkPrefixLength() > 0) networks.add(link);
            }
        }
        socket = new DatagramSocket(port);
    }

    // Campus networks can use other address ranges. Compare the actual subnet prefix.
    private boolean isLocal(InetAddress ip) {
        if (!(ip instanceof Inet4Address)) return false;
        if (ip.isLoopbackAddress()) return true;
        int remote = ByteBuffer.wrap(ip.getAddress()).getInt();
        for (InterfaceAddress link : networks) {
            int local = ByteBuffer.wrap(link.getAddress().getAddress()).getInt();
            int hostBits = 32 - link.getNetworkPrefixLength();
            if ((local >>> hostBits) == (remote >>> hostBits)) return true;
        }
        return false;
    }

    // LibGDX desktop reports a TCP peer as /address:port.
    boolean isLocalPeer(String peer) {
        int start = peer.lastIndexOf('/') + 1;
        int end = peer.lastIndexOf(':');
        if (end <= start) return false;
        try {
            return isLocal(InetAddress.getByName(peer.substring(start, end)));
        } catch (UnknownHostException error) {
            return false;
        }
    }

    private void send(String message, InetAddress address, int port) throws IOException {
        byte[] data = message.getBytes(StandardCharsets.US_ASCII);
        socket.send(new DatagramPacket(data, data.length, address, port));
    }

    private String receive(DatagramPacket packet) throws IOException {
        packet.setLength(packet.getData().length);
        socket.receive(packet);
        return new String(packet.getData(), 0, packet.getLength(), StandardCharsets.US_ASCII);
    }

    void answer(BooleanSupplier hasRoom) {
        DatagramPacket request = new DatagramPacket(new byte[64], 64);
        while (!socket.isClosed()) {
            try {
                if (FIND.equals(receive(request)) && isLocal(request.getAddress())) {
                    send(hasRoom.getAsBoolean() ? OPEN : FULL, request.getAddress(), request.getPort());
                }
            } catch (IOException error) {
                if (!socket.isClosed()) Gdx.app.error("Networking", "LAN discovery failed", error);
            }
        }
    }

    String find(int port) throws IOException {
        socket.setBroadcast(true);
        socket.setSoTimeout(500);
        InetAddress loopback = InetAddress.getByName("127.0.0.1");
        DatagramPacket reply = new DatagramPacket(new byte[64], 64);
        for (int attempt = 0; attempt < 6; attempt++) {
            send(FIND, loopback, port);
            for (InterfaceAddress link : networks) {
                try {
                    send(FIND, link.getBroadcast(), port);
                } catch (IOException error) {
                    if (socket.isClosed()) throw error;
                    // One unavailable adapter should not prevent joining over another.
                }
            }

            String fullHost = null;
            long deadline = System.nanoTime() + 500_000_000L;
            while (System.nanoTime() < deadline) {
                try {
                    String response = receive(reply);
                    if (reply.getPort() != port || !isLocal(reply.getAddress())) continue;
                    if (OPEN.equals(response)) return reply.getAddress().getHostAddress();
                    if (FULL.equals(response)) fullHost = reply.getAddress().getHostAddress();
                } catch (SocketTimeoutException timeout) {
                    break;
                }
            }
            // Let the normal TCP handshake report a full room if no open host replied.
            if (fullHost != null) return fullHost;
        }
        return null;
    }

    @Override
    public void close() {
        socket.close();
    }
}
