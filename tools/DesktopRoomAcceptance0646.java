package com.maplecraft;

import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Test adapter: only DirectRoom/RoomCode from the shipped 0.6.39 JAR are on its class path. */
public final class DesktopRoomAcceptance0646 {
    static final String EXPECTED="EEB4528C26D0D3455A8AE99B163917351286958001ADA9554D4B1650C3E36988";
    public static void main(String[] args)throws Exception {
        Path jar=Paths.get(DirectRoom.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        String jarHash=hex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(jar)));
        check(EXPECTED.equals(jarHash),"Desktop must use the unchanged published 0.6.39 JAR");
        String raw=Files.readString(Paths.get(args[0]),UTF_8).trim();RoomCode invitation=RoomCode.decode(raw);
        String codeHash=hex(MessageDigest.getInstance("SHA-256").digest(raw.getBytes(UTF_8)));
        if(args[2].equals("stopped")) {
            boolean rejected=false;try{DirectRoom.verify(invitation);}catch(IOException expected){rejected=true;}
            check(rejected,"Stopped Android room still accepts desktop authentication");
            Files.writeString(Paths.get(args[1]),"{\"publishedJarSha256\":\""+jarHash+"\",\"roomCodeSha256\":\""+codeHash+"\",\"hostStopRejectsNewConnections\":true}\n",UTF_8);return;
        }
        DirectRoom.verify(invitation);
        StringBuilder records=new StringBuilder();
        try(DirectRoom guest=DirectRoom.guest(invitation,0)) {
            guest.observe(()->{});status(guest.localPort());
            String a=login(guest.localPort(),"MapleDeskA",records);String b=login(guest.localPort(),"MapleDeskB",records);String again=login(guest.localPort(),"MapleDeskA",records);
            check(a.equals(again)&&!a.equals(b),"Reconnect and separate-player UUIDs");
            Files.writeString(Paths.get(args[1]),"{\"publishedJarSha256\":\""+jarHash+"\",\"roomCodeSha256\":\""+codeHash+
                    "\",\"route\":\"PC protocol client -> unchanged desktop 0.6.39 guest -> adb TCP forwarding -> Android RoomService host -> Android protocol fixture\",\"minecraftVersion\":\"1.12.2\",\"statusResponse\":true,\"pinnedTlsVerified\":true,\"records\":["+records+"]}\n",UTF_8);
        }
        System.out.println("PASS desktop 0.6.39 -> Android RoomService: pinned TLS, Java status, three logins, join-game/chunk packets, 1.5 MiB down / 96 KiB up and reconnect UUIDs. Protocol fixture; no game rendering.");
    }
    static void status(int port)throws Exception {
        try(Socket socket=new Socket("127.0.0.1",port)) {
            socket.setSoTimeout(20000);DataOutputStream out=new DataOutputStream(socket.getOutputStream());DataInputStream in=new DataInputStream(socket.getInputStream());
            hello(out,port,1);send(out,0,b->{});DataInputStream response=packet(in);check(varInt(response)==0,"status packet id");check(text(response).contains("Android 0646 fixture"),"status must come from Android");
        }
    }
    static String login(int port,String name,StringBuilder records)throws Exception {
        try(Socket socket=new Socket("127.0.0.1",port)) {
            socket.setSoTimeout(20000);DataOutputStream out=new DataOutputStream(socket.getOutputStream());DataInputStream in=new DataInputStream(socket.getInputStream());
            hello(out,port,2);send(out,0,b->string(b,name));
            DataInputStream accepted=packet(in);check(varInt(accepted)==2,"login success");String uuid=text(accepted);check(text(accepted).equals(name),"login name");
            check(uuid.equals(UUID.nameUUIDFromBytes(("OfflinePlayer:"+name).getBytes(UTF_8)).toString()),"offline fixture UUID");
            DataInputStream joined=packet(in);check(varInt(joined)==0x23,"join game");check(joined.readInt()==1,"entity id");check(joined.readUnsignedByte()==0,"gamemode");check(joined.readInt()==0,"overworld");
            joined.readUnsignedByte();joined.readUnsignedByte();check(text(joined).equals("flat"),"level type");joined.readBoolean();
            DataInputStream chunk=packet(in);check(varInt(chunk)==0x20,"chunk packet");check(chunk.readInt()==0&&chunk.readInt()==0&&chunk.readBoolean(),"chunk coords");
            check(varInt(chunk)==0&&varInt(chunk)==256,"empty sections with biome array");for(int n=0;n<256;n++)check(chunk.readUnsignedByte()==1,"biome data");check(varInt(chunk)==0,"block entities");
            DataInputStream probe=packet(in);check(varInt(probe)==0x18&&text(probe).equals("MAPLE|Probe"),"server payload channel");check(probe.available()==524288,"server payload size");
            for(int n=0;n<524288;n++)check(probe.readUnsignedByte()==((n*31+7)&255),"server payload contents");
            send(out,0x09,b->{string(b,"MAPLE|Upload");for(int n=0;n<32768;n++)b.writeByte(n*17+3);});
            DataInputStream ack=packet(in);check(varInt(ack)==0x18&&text(ack).equals("MAPLE|Ack")&&ack.readInt()==32768,"Android verified upload");
            if(records.length()>0)records.append(',');records.append("{\"name\":\"").append(name).append("\",\"uuid\":\"").append(uuid)
                    .append("\",\"login\":true,\"joinGame\":true,\"worldChunkReceived\":true,\"verifiedServerBytes\":524288,\"verifiedClientBytes\":32768}");
            return uuid;
        }
    }
    interface Body{void write(DataOutputStream out)throws IOException;}
    static void hello(DataOutputStream out,int port,int state)throws IOException{send(out,0,b->{varInt(b,340);string(b,"127.0.0.1");b.writeShort(port);varInt(b,state);});}
    static void send(DataOutputStream out,int id,Body body)throws IOException{ByteArrayOutputStream b=new ByteArrayOutputStream();DataOutputStream data=new DataOutputStream(b);varInt(data,id);body.write(data);varInt(out,b.size());out.write(b.toByteArray());out.flush();}
    static DataInputStream packet(DataInputStream in)throws IOException{int n=varInt(in);if(n<1||n>1048576)throw new IOException("packet size");byte[] b=new byte[n];in.readFully(b);return new DataInputStream(new ByteArrayInputStream(b));}
    static void varInt(DataOutputStream out,int n)throws IOException{do{int b=n&127;n>>>=7;out.writeByte(n==0?b:b|128);}while(n!=0);}
    static int varInt(DataInputStream in)throws IOException{int value=0;for(int n=0;n<5;n++){int b=in.readUnsignedByte();value|=(b&127)<<(n*7);if((b&128)==0)return value;}throw new IOException("varint");}
    static String text(DataInputStream in)throws IOException{int n=varInt(in);if(n<0||n>1048576)throw new IOException("string size");byte[] b=new byte[n];in.readFully(b);return new String(b,UTF_8);}
    static void string(DataOutputStream out,String s)throws IOException{byte[] b=s.getBytes(UTF_8);varInt(out,b.length);out.write(b);}
    static void check(boolean ok,String message)throws IOException{if(!ok)throw new IOException(message);}
    static String hex(byte[] b){StringBuilder s=new StringBuilder();for(byte n:b)s.append(String.format("%02X",n));return s.toString();}
}
