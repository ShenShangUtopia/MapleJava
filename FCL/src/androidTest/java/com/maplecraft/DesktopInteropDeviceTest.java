package com.maplecraft;

import android.content.*;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeNotNull;

/** Independent ART host for the unmodified desktop 0.6.39 connection engine. Not a running game. */
public class DesktopInteropDeviceTest {
    public static final String DONE="io.maplecraft.launcher.smooth.test.DESKTOP_0646_DONE";
    @Test public void hostForPublishedDesktopCompanion()throws Exception {
        String port=InstrumentationRegistry.getArguments().getString("desktopPort");assumeNotNull(port);
        var i=InstrumentationRegistry.getInstrumentation();var c=i.getTargetContext();
        Path code=c.getFilesDir().toPath().resolve("desktop-0646-code"),ready=c.getFilesDir().toPath().resolve("desktop-0646-ready");
        AtomicBoolean finished=new AtomicBoolean();
        BroadcastReceiver receiver=new BroadcastReceiver(){@Override public void onReceive(Context context,Intent intent){finished.set(true);}};
        c.registerReceiver(receiver,new IntentFilter(DONE),Context.RECEIVER_EXPORTED);
        try(World world=new World()) {
            assertTrue(RoomService.host(c,"127.0.0.1",world.socket.getLocalPort(),Integer.parseInt(port)));
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(35);
            while(!RoomService.state().ready&&System.nanoTime()<deadline){assertTrue(RoomService.state().message,RoomService.state().running);Thread.sleep(50);}
            var state=RoomService.state();assertTrue(state.ready);assertTrue(state.host);
            RoomActivity panel=(RoomActivity)i.startActivitySync(new Intent(c,RoomActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            i.runOnMainSync(panel::finish);assertTrue("foreground room survives panel close",RoomService.state().ready);
            Files.write(code,state.code.getBytes(UTF_8));Files.write(ready,("port="+state.localPort).getBytes(UTF_8));
            deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(120);
            int peak=0;while(!finished.get()&&System.nanoTime()<deadline){peak=Math.max(peak,RoomService.state().connections);Thread.sleep(25);}
            assertTrue("desktop host harness must complete",finished.get());assertEquals(3,world.uploads.get());
            assertEquals(List.of("MapleDeskA","MapleDeskB","MapleDeskA"),new ArrayList<>(world.logins));
            assertTrue(world.status.get()>=2);
            RoomService.stop(c);deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(8);
            while(RoomService.state().running&&System.nanoTime()<deadline)Thread.sleep(30);
            assertFalse(RoomService.state().running);
            JSONObject result=new JSONObject().put("fixture","Android Java 1.12.2 protocol fixture; not running Minecraft game")
                    .put("androidPid",android.os.Process.myPid()).put("hostPort",state.localPort).put("worldPort",world.socket.getLocalPort())
                    .put("statusRequests",world.status.get()).put("loginNames",new JSONArray(world.logins))
                    .put("verifiedClientUploads",world.uploads.get()).put("clientBytes",3*32768).put("serverBytes",3*524288)
                    .put("peakConnections",peak).put("roomSurvivedPanelClosure",true).put("serviceStopped",true);
            Files.write(c.getExternalFilesDir(null).toPath().resolve("desktop-android-0646.json"),result.toString(2).getBytes(UTF_8));
        }finally{
            c.unregisterReceiver(receiver);RoomService.stop(c);Files.deleteIfExists(code);Files.deleteIfExists(ready);
        }
    }

    private static final class World implements AutoCloseable {
        final ServerSocket socket=new ServerSocket(0,8,InetAddress.getByName("127.0.0.1"));
        final ExecutorService workers=Executors.newCachedThreadPool();
        final AtomicInteger status=new AtomicInteger(),uploads=new AtomicInteger();
        final List<String> logins=Collections.synchronizedList(new ArrayList<>());
        World()throws IOException {workers.execute(()->{while(!socket.isClosed())try{Socket peer=socket.accept();workers.execute(()->serve(peer));}catch(IOException stop){break;}});}
        void serve(Socket socket){try(Socket peer=socket){
            peer.setSoTimeout(15000);DataInputStream in=new DataInputStream(peer.getInputStream());DataOutputStream out=new DataOutputStream(peer.getOutputStream());
            DataInputStream hello=packet(in);assertEquals(0,MinecraftStatus.readVarInt(hello));MinecraftStatus.readVarInt(hello);text(hello);hello.readUnsignedShort();int next=MinecraftStatus.readVarInt(hello);
            if(next==1){packet(in);status.incrementAndGet();send(out,0,b->string(b,"{\"version\":{\"name\":\"Android 0646 fixture\",\"protocol\":340},\"players\":{\"max\":8,\"online\":0}}"));return;}
            assertEquals(2,next);DataInputStream login=packet(in);assertEquals(0,MinecraftStatus.readVarInt(login));String name=text(login);assertTrue(name.matches("MapleDesk[AB]"));logins.add(name);
            send(out,2,b->{string(b,UUID.nameUUIDFromBytes(("OfflinePlayer:"+name).getBytes(UTF_8)).toString());string(b,name);});
            send(out,0x23,b->{b.writeInt(1);b.writeByte(0);b.writeInt(0);b.writeByte(1);b.writeByte(8);string(b,"flat");b.writeBoolean(false);});
            send(out,0x20,b->{b.writeInt(0);b.writeInt(0);b.writeBoolean(true);MinecraftStatus.varInt(b,0);MinecraftStatus.varInt(b,256);byte[] biomes=new byte[256];Arrays.fill(biomes,(byte)1);b.write(biomes);MinecraftStatus.varInt(b,0);});
            send(out,0x18,b->{string(b,"MAPLE|Probe");for(int n=0;n<524288;n++)b.writeByte(n*31+7);});
            DataInputStream upload=packet(in);assertEquals(0x09,MinecraftStatus.readVarInt(upload));assertEquals("MAPLE|Upload",text(upload));assertEquals(32768,upload.available());
            for(int n=0;n<32768;n++)assertEquals((n*17+3)&255,upload.readUnsignedByte());uploads.incrementAndGet();
            send(out,0x18,b->{string(b,"MAPLE|Ack");b.writeInt(32768);});
        }catch(Throwable error){if(!socket.isClosed())android.util.Log.e("MapleDesktopFixture","Protocol fixture connection failed",error);}}
        @Override public void close()throws Exception{socket.close();workers.shutdownNow();}
    }
    private interface Body{void write(DataOutputStream out)throws IOException;}
    private static void send(DataOutputStream out,int id,Body write)throws IOException{ByteArrayOutputStream raw=new ByteArrayOutputStream();DataOutputStream body=new DataOutputStream(raw);MinecraftStatus.varInt(body,id);write.write(body);MinecraftStatus.varInt(out,raw.size());out.write(raw.toByteArray());out.flush();}
    private static DataInputStream packet(DataInputStream in)throws IOException{int length=MinecraftStatus.readVarInt(in);if(length<1||length>1048576)throw new IOException("bad packet size");byte[] b=new byte[length];in.readFully(b);return new DataInputStream(new ByteArrayInputStream(b));}
    private static void string(DataOutputStream out,String text)throws IOException{byte[] b=text.getBytes(UTF_8);MinecraftStatus.varInt(out,b.length);out.write(b);}
    private static String text(DataInputStream in)throws IOException{int n=MinecraftStatus.readVarInt(in);if(n<0||n>512)throw new IOException("bad string");byte[] b=new byte[n];in.readFully(b);return new String(b,UTF_8);}
}
