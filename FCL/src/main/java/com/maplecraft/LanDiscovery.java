package com.maplecraft;

import android.content.Context;
import android.net.wifi.WifiManager;
import java.io.IOException;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Listens only for the standard Minecraft LAN announcement; no port scanning. */
public final class LanDiscovery implements AutoCloseable {
    private volatile MulticastSocket socket;
    private final AtomicBoolean stopped = new AtomicBoolean();
    public List<LanRoom> discover(Context context, long durationMs) throws IOException {
        WifiManager manager = (WifiManager) context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        WifiManager.MulticastLock lock = manager == null ? null : manager.createMulticastLock("maple-java-lan");
        if (lock != null) { lock.setReferenceCounted(false); lock.acquire(); }
        Map<String,LanRoom> rooms = new LinkedHashMap<>();
        try (MulticastSocket listener = new MulticastSocket(null)) {
            socket = listener; listener.setReuseAddress(true); listener.bind(new InetSocketAddress(4445)); listener.setSoTimeout(350);
            listener.joinGroup(InetAddress.getByName("224.0.2.60"));
            long end = System.nanoTime() + Math.min(15000, Math.max(1000, durationMs)) * 1000000L;
            while (!stopped.get() && System.nanoTime() < end) {
                byte[] bytes = new byte[2048]; DatagramPacket packet = new DatagramPacket(bytes, bytes.length);
                try { listener.receive(packet); LanRoom room = LanRoom.parse(new String(packet.getData(), 0, packet.getLength(), StandardCharsets.UTF_8), packet.getAddress()); if (room != null) rooms.put(room.address.toString(), room); if (rooms.size() >= 64) break; }
                catch (SocketTimeoutException ignored) { }
                catch (SocketException e) { if (!stopped.get()) throw e; }
            }
        } finally { socket = null; if (lock != null && lock.isHeld()) lock.release(); }
        return new ArrayList<>(rooms.values());
    }
    @Override public void close() { stopped.set(true); MulticastSocket current = socket; if (current != null) current.close(); }
}
