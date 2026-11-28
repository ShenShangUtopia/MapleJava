package com.maplecraft;
import org.junit.Test;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.*;

public class SrvStatusTest {
    @Test public void usesSrvTargetPortAndRetriesButPreservesOriginalStatusHost()throws Exception {
        ExecutorService work=Executors.newSingleThreadExecutor();
        try(ServerSocket server=new ServerSocket(0,4,InetAddress.getByName("127.0.0.1"));ServerSocket unavailable=new ServerSocket(0)) {
            int closedPort=unavailable.getLocalPort();unavailable.close();
            var served=work.submit(()->{
                try(Socket socket=server.accept()) {
                    socket.setSoTimeout(4000);DataInputStream in=new DataInputStream(socket.getInputStream());
                    byte[] raw=new byte[MinecraftStatus.readVarInt(in)];in.readFully(raw);
                    DataInputStream h=new DataInputStream(new ByteArrayInputStream(raw));MinecraftStatus.readVarInt(h);MinecraftStatus.readVarInt(h);
                    byte[] host=new byte[MinecraftStatus.readVarInt(h)];h.readFully(host);assertEquals("play.example",new String(host,UTF_8));assertEquals(25565,h.readUnsignedShort());
                    in.readUnsignedByte();in.readUnsignedByte();byte[] json="{\"version\":{\"name\":\"SRV fixture\"}}".getBytes(UTF_8);
                    ByteArrayOutputStream b=new ByteArrayOutputStream();DataOutputStream body=new DataOutputStream(b);MinecraftStatus.varInt(body,0);MinecraftStatus.varInt(body,json.length);body.write(json);
                    DataOutputStream out=new DataOutputStream(socket.getOutputStream());MinecraftStatus.varInt(out,b.size());out.write(b.toByteArray());out.flush();return true;
                }
            });
            ServerResolver.Dns fake=new ServerResolver.Dns(){
                public List<ServerResolver.Srv> srv(String q){return List.of(new ServerResolver.Srv(0,0,closedPort,"first.example"),new ServerResolver.Srv(1,0,server.getLocalPort(),"second.example"));}
                public InetAddress[] addresses(String host)throws IOException{return new InetAddress[]{InetAddress.getByName("127.0.0.1")};}
            };
            var result=MinecraftStatus.queryDetailed(ServerAddress.parse("play.example"),null,1000,new ServerResolver(fake,n->0,500,500));
            assertTrue(result.srv);assertEquals("second.example:"+server.getLocalPort(),result.destination);assertTrue(result.json.contains("SRV fixture"));assertTrue(served.get(5,TimeUnit.SECONDS));
        }finally{work.shutdownNow();}
    }
}
