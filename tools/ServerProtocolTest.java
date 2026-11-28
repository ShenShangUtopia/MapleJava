package com.maplecraft;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;

public final class ServerProtocolTest {
    private static void check(boolean value, String name) { if (!value) throw new AssertionError(name); }
    public static void main(String[] args) throws Exception {
        check(ServerAddress.parse("192.168.1.5").port == 25565, "default port");
        check(ServerAddress.parse("server.example:23456").toString().equals("server.example:23456"), "custom port");
        check(ServerAddress.parse("Server.Example").toString().equals(ServerAddress.parse("server.example:25565").toString()),
                "DNS case and explicit default port normalize to the same address");
        check(ServerAddress.parse("[::1]:25566").host.equals("::1"), "bracketed IPv6");
        check(ServerAddress.parse("::1").toString().equals("[::1]:25565"), "raw IPv6");
        check(ServerAddress.parse("[fe80::1%3]:25566").host.equals("fe80::1%3"), "scoped IPv6");
        check(ServerAddress.parse("fe80::1%wlan-0").toString().equals("[fe80::1%wlan-0]:25565"), "named IPv6 scope");
        ServerAddress compact = ServerAddress.parse("[2001:db8::a]:25565");
        ServerAddress expanded = ServerAddress.parse("[2001:0DB8:0:0:0:0:0:A]");
        check(compact.equals(expanded) && compact.hashCode() == expanded.hashCode(), "IPv6 aliases compare equal");
        check(expanded.toString().equals("[2001:0DB8:0:0:0:0:0:A]:25565"), "keep displayed IPv6 spelling");
        check(!compact.equals(ServerAddress.parse("[2001:db8::a]:25566")), "different IPv6 ports stay separate");
        ServerAddress scoped = ServerAddress.parse("[fe80::1%Wlan-A]");
        check(scoped.equals(ServerAddress.parse("[FE80:0:0:0:0:0:0:1%Wlan-A]")), "IPv6 alias with same named scope");
        check(!scoped.equals(ServerAddress.parse("[fe80::1%wlan-a]")), "scope names stay case sensitive");
        check(scoped.toString().equals("[fe80::1%Wlan-A]:25565"), "keep displayed scope name");
        check(ServerAddress.parse("[::ffff:192.0.2.1]").equals(ServerAddress.parse("[::FFFF:C000:0201]")),
                "IPv4-mapped IPv6 aliases compare equal");
        check(!ServerAddress.parse("192.0.2.1").equals(ServerAddress.parse("[::ffff:192.0.2.1]")),
                "IPv4 hostname and IPv6 literal preserve separate handshake targets");
        check(ServerAddress.parse("bücher.example.").host.equals("xn--bcher-kva.example."), "internationalized hostname");
        for (String invalid : new String[] {"", "https://server.example", "a:0", "a:65536", "a:", "a:x", "host/path", "bad host",
                "[::1", "[example.com]", "2001:::1", "gggg::1", ":::",
                "fe80::1%", "fe80::1%a%b", "[::1]]", "bad\nhost", "bad!host", "."}) {
            boolean rejected = false; try { ServerAddress.parse(invalid); } catch (IllegalArgumentException e) { rejected = true; }
            check(rejected, "reject " + invalid);
        }
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try (ServerSocket listener = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            String answer = "{\"version\":{\"name\":\"Java test 中文\",\"protocol\":767},\"players\":{\"online\":1,\"max\":8}}";
            Future<?> response = executor.submit(() -> {
                try (Socket socket = listener.accept()) {
                    socket.setSoTimeout(3000); DataInputStream in = new DataInputStream(socket.getInputStream());
                    int length = MinecraftStatus.readVarInt(in); byte[] raw = new byte[length]; in.readFully(raw); DataInputStream packet = new DataInputStream(new ByteArrayInputStream(raw));
                    check(MinecraftStatus.readVarInt(packet) == 0, "handshake id"); check(MinecraftStatus.readVarInt(packet) == -1, "status protocol sentinel");
                    int hostLength = MinecraftStatus.readVarInt(packet); byte[] host = new byte[hostLength]; packet.readFully(host);
                    check(new String(host, StandardCharsets.UTF_8).equals("127.0.0.1"), "hostname"); check(packet.readUnsignedShort() == listener.getLocalPort(), "port"); check(MinecraftStatus.readVarInt(packet) == 1, "status state");
                    check(in.readUnsignedByte() == 1 && in.readUnsignedByte() == 0, "status request");
                    byte[] json = answer.getBytes(StandardCharsets.UTF_8); ByteArrayOutputStream b = new ByteArrayOutputStream(); DataOutputStream p = new DataOutputStream(b); MinecraftStatus.varInt(p, 0); MinecraftStatus.varInt(p, json.length); p.write(json);
                    DataOutputStream out = new DataOutputStream(socket.getOutputStream()); MinecraftStatus.varInt(out, b.size()); out.write(b.toByteArray()); out.flush();
                } catch (IOException e) { throw new RuntimeException(e); }
            });
            check(MinecraftStatus.query(ServerAddress.parse("127.0.0.1:" + listener.getLocalPort())).equals(answer), "UTF8 server status"); response.get(5, TimeUnit.SECONDS);
        } finally { executor.shutdownNow(); }
        boolean malformed = false; try { MinecraftStatus.readVarInt(new DataInputStream(new ByteArrayInputStream(new byte[] {-128,-128,-128,-128,-128,-128}))); } catch (IOException e) { malformed = true; }
        check(malformed, "oversized VarInt");
        System.out.println("PASS: server address validation, IPv6, Java status handshake, UTF-8 payload, bounded VarInt. Local mock server only; no account or actual Minecraft session tested.");
    }
}
