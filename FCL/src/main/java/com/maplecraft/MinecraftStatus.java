package com.maplecraft;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;

/** Minecraft Java status handshake. This is a status check, not account authentication. */
public final class MinecraftStatus {
    private MinecraftStatus() { }
    static void varInt(DataOutputStream out, int value) throws IOException {
        do { int b = value & 127; value >>>= 7; out.writeByte(value == 0 ? b : b | 128); } while (value != 0);
    }
    static int readVarInt(DataInputStream in) throws IOException {
        int result = 0;
        for (int i = 0; i < 5; i++) { int b = in.readUnsignedByte(); result |= (b & 127) << (7 * i); if ((b & 128) == 0) return result; }
        throw new IOException("服务器返回了无效的数据长度");
    }
    public static String query(ServerAddress address) throws IOException { return query(address, null); }
    public static String query(ServerAddress address, PageTasks.Ticket ticket) throws IOException { return query(address,ticket,5000); }
    public static final class Result {
        public final String json, destination, dnsOutcome;
        public final boolean srv;
        Result(String json,ServerAddress target,ServerResolver.Targets targets){this.json=json;destination=target.toString();dnsOutcome=targets.outcome;srv=targets.srv;}
    }
    public static String query(ServerAddress address, PageTasks.Ticket ticket,int readTimeout) throws IOException {
        return queryDetailed(address,ticket,readTimeout,ServerResolver.system()).json;
    }
    public static Result queryDetailed(ServerAddress address,PageTasks.Ticket ticket,int readTimeout)throws IOException {
        return queryDetailed(address,ticket,readTimeout,ServerResolver.system());
    }
    static Result queryDetailed(ServerAddress address,PageTasks.Ticket ticket,int readTimeout,ServerResolver resolver)throws IOException {
        ServerResolver.Targets targets=resolver.targets(address,ticket); IOException failure=null;
        for(ServerAddress target:targets.entries) {
            ServerResolver.check(ticket);
            InetAddress[] candidates;
            try{candidates=resolver.addresses(target.host,ticket);}catch(IOException failed){ServerResolver.check(ticket);if(failure==null)failure=failed;continue;}
            for(int n=0;n<Math.min(16,candidates.length);n++) {
                ServerResolver.check(ticket);
                try {return new Result(request(address,new InetSocketAddress(candidates[n],target.port),ticket,readTimeout),target,targets);}
                catch(IOException failed){ServerResolver.check(ticket);if(failure==null)failure=failed;else if(failure.getSuppressed().length<16)failure.addSuppressed(failed);}
            }
        }
        throw failure==null?new UnknownHostException(address.host):failure;
    }
    private static String request(ServerAddress address,InetSocketAddress destination,PageTasks.Ticket ticket,int readTimeout)throws IOException {
        try (Socket socket = new Socket()) {
            if (ticket != null) { try { ticket.track(socket); } catch (InterruptedException e) { throw new java.io.InterruptedIOException("操作已取消"); } }
            socket.connect(destination,4000); socket.setSoTimeout(Math.max(1000,Math.min(readTimeout,30000)));
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(); DataOutputStream handshake = new DataOutputStream(bytes);
            // Status virtual-host routing keeps the user-supplied host, independent of DNS transport targets.
            varInt(handshake, 0); varInt(handshake, -1); byte[] host = address.host.getBytes(StandardCharsets.UTF_8);
            varInt(handshake, host.length); handshake.write(host); handshake.writeShort(address.port); varInt(handshake, 1);
            DataOutputStream out = new DataOutputStream(socket.getOutputStream()); varInt(out, bytes.size()); out.write(bytes.toByteArray()); out.write(new byte[] {1, 0}); out.flush();
            DataInputStream in = new DataInputStream(socket.getInputStream()); int packetLength = readVarInt(in);
            if (packetLength < 2 || packetLength > 1024 * 1024) throw new IOException("服务器响应过大或不完整");
            byte[] packet = new byte[packetLength]; in.readFully(packet); DataInputStream body = new DataInputStream(new ByteArrayInputStream(packet));
            if (readVarInt(body) != 0) throw new IOException("这不是 Java 版状态响应");
            int length = readVarInt(body); if (length < 2 || length > body.available()) throw new IOException("服务器状态数据长度不正确");
            byte[] json = new byte[length]; body.readFully(json); return new String(json, StandardCharsets.UTF_8);
        }
    }
}
