package com.maplecraft;

import android.app.*;
import android.content.*;
import android.os.Build;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.Assume;
import org.junit.runner.RunWith;
import org.json.JSONObject;
import java.net.*;
import java.io.*;
import java.util.concurrent.*;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class RoomAndroidTest {
 private final Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
 private static final class JavaStatus implements AutoCloseable {
  final ServerSocket socket=new ServerSocket(0,16,InetAddress.getByAddress(new byte[]{127,0,0,1}));final ExecutorService work=Executors.newCachedThreadPool();
  JavaStatus()throws Exception{work.execute(()->{while(!socket.isClosed())try{Socket s=socket.accept();work.execute(()->{try(Socket client=s){client.setSoTimeout(5000);DataInputStream in=new DataInputStream(client.getInputStream());int n=MinecraftStatus.readVarInt(in);if(n<1||n>4096)return;byte[] b=new byte[n];in.readFully(b);MinecraftStatus.readVarInt(in);in.readUnsignedByte();byte[] json="{\"version\":{\"name\":\"Maple Android Test\",\"protocol\":763},\"players\":{\"online\":0,\"max\":8}}".getBytes("UTF-8");ByteArrayOutputStream bytes=new ByteArrayOutputStream();DataOutputStream data=new DataOutputStream(bytes);MinecraftStatus.varInt(data,0);MinecraftStatus.varInt(data,json.length);data.write(json);DataOutputStream out=new DataOutputStream(client.getOutputStream());MinecraftStatus.varInt(out,bytes.size());out.write(bytes.toByteArray());out.flush();}catch(Exception ignored){}});}catch(Exception end){break;}});}
  public void close()throws Exception{socket.close();work.shutdownNow();}
 }
 private RoomService.State ready()throws Exception{long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(40);while(System.nanoTime()<end){RoomService.State s=RoomService.state();if(s.ready)return s;if(!s.running)fail(s.message);Thread.sleep(100);}throw new AssertionError("room not ready within test deadline");}
 private void stop()throws Exception{RoomService.stop(context);long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);while(RoomService.state().running&&System.nanoTime()<end)Thread.sleep(50);assertFalse(RoomService.state().running);Thread.sleep(150);}
 @Test public void androidKeyStorePinnedTLSCarriesJavaStatus()throws Exception{
  try(JavaStatus world=new JavaStatus();RoomKeys keys=RoomKeys.create();DirectRoom host=DirectRoom.host(keys.tls,InetAddress.getByAddress(new byte[]{127,0,0,1}),0,world.socket.getLocalPort(),"test",keys.pin);DirectRoom guest=DirectRoom.guest(RoomCode.decode(host.ticket().encode()),0)){
   JSONObject result=new JSONObject(MinecraftStatus.query(ServerAddress.parse("127.0.0.1:"+guest.localPort()),null,20000));assertEquals("Maple Android Test",result.getJSONObject("version").getString("name"));
  }
 }
 @Test public void androidRoomPreservesReplyAfterPlayerEndsSending() throws Exception {
  Assume.assumeTrue(Build.VERSION.SDK_INT >= 29);
  InetAddress loopback = InetAddress.getByName("127.0.0.1");
  ExecutorService worker = Executors.newSingleThreadExecutor();
  try (ServerSocket world = new ServerSocket(0, 1, loopback);
       RoomKeys keys = RoomKeys.create();
       DirectRoom host = DirectRoom.host(keys.tls, loopback, 0, world.getLocalPort(), "half-close", keys.pin);
       DirectRoom guest = DirectRoom.guest(RoomCode.decode(host.ticket().encode()), 0)) {
   Future<?> response = worker.submit(() -> {
    try (Socket backend = world.accept()) {
     backend.setSoTimeout(12000);
     assertEquals(37, backend.getInputStream().read());
     assertEquals(-1, backend.getInputStream().read());
     backend.getOutputStream().write(91);
     backend.shutdownOutput();
    }
    return null;
   });
   try (Socket player = new Socket(loopback, guest.localPort())) {
    player.setSoTimeout(12000);
    player.getOutputStream().write(37);
    player.shutdownOutput();
    assertEquals(91, player.getInputStream().read());
    assertEquals(-1, player.getInputStream().read());
   }
   response.get(3, TimeUnit.SECONDS);
  } finally {
   worker.shutdownNow();
  }
 }
 @Test public void identitiesNeverDeleteAnotherLiveRoomsKey()throws Exception{
  try(JavaStatus world=new JavaStatus();RoomKeys first=RoomKeys.create();RoomKeys second=RoomKeys.create()){
   try(DirectRoom old=DirectRoom.host(first.tls,InetAddress.getLoopbackAddress(),0,world.socket.getLocalPort(),"old",first.pin);DirectRoom current=DirectRoom.host(second.tls,InetAddress.getLoopbackAddress(),0,world.socket.getLocalPort(),"new",second.pin)){
    DirectRoom.verify(old.ticket());first.close();DirectRoom.verify(current.ticket());
   }
  }
 }
 @Test public void foregroundHostSurvivesPanelClosureAndStops()throws Exception{
  try(JavaStatus world=new JavaStatus()){
   assertTrue(RoomService.host(context,"127.0.0.1",world.socket.getLocalPort(),0));RoomService.State state=ready();assertTrue(state.host);RoomCode invitation=RoomCode.decode(state.code);DirectRoom.verify(invitation);
   Instrumentation i=InstrumentationRegistry.getInstrumentation();RoomActivity panel=(RoomActivity)i.startActivitySync(new Intent(context,RoomActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));i.runOnMainSync(panel::finish);assertTrue(RoomService.state().ready);DirectRoom.verify(invitation);stop();
   try{DirectRoom.verify(invitation);fail("stopped room still accepts");}catch(IOException expected){}
  }finally{if(RoomService.state().running)stop();}
 }
 @Test public void guestServicePreservesAddressAndExposesManualEndpoint()throws Exception{
  SharedPreferences p=context.getSharedPreferences(MapleIntegration.PREFS,0);String old=p.getString("server","");boolean pending=p.getBoolean("pending_server",false);
  try(JavaStatus world=new JavaStatus();RoomKeys keys=RoomKeys.create();DirectRoom host=DirectRoom.host(keys.tls,InetAddress.getByAddress(new byte[]{127,0,0,1}),0,world.socket.getLocalPort(),"test",keys.pin)){
   p.edit().putString("server","192.168.50.2:25565").commit();assertTrue(RoomService.join(context,host.ticket().encode()));RoomService.State state=ready();assertFalse(state.host);assertEquals("192.168.50.2:25565",p.getString("server",""));assertEquals(pending,p.getBoolean("pending_server",false));
   assertTrue(new JSONObject(MinecraftStatus.query(ServerAddress.parse("127.0.0.1:"+state.localPort),null,20000)).has("version"));
   Instrumentation i=InstrumentationRegistry.getInstrumentation();RoomActivity panel=(RoomActivity)i.startActivitySync(new Intent(context,RoomActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));i.waitForIdleSync();
   i.runOnMainSync(()->{try{
    java.lang.reflect.Field address=RoomActivity.class.getDeclaredField("invitation"),button=RoomActivity.class.getDeclaredField("copy");address.setAccessible(true);button.setAccessible(true);
    assertTrue(((android.widget.TextView)address.get(panel)).getText().toString().contains("127.0.0.1:"+state.localPort));assertTrue(((android.widget.Button)button.get(panel)).isEnabled());panel.finish();
   }catch(Exception error){throw new AssertionError(error);}});
   stop();assertEquals("192.168.50.2:25565",p.getString("server",""));assertFalse(p.contains("room_auto_endpoint"));
  }finally{if(RoomService.state().running)stop();p.edit().putString("server",old).putBoolean("pending_server",pending).commit();}
 }

 @Test public void foregroundHostMarksClosedWorldUnavailable() throws Exception {
  try (JavaStatus world = new JavaStatus()) {
   assertTrue(RoomService.host(context, "127.0.0.1", world.socket.getLocalPort(), 0));
   RoomService.State original = ready();
   world.socket.close();
   long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(35);
   while (RoomService.state().ready && System.nanoTime() < deadline) Thread.sleep(100);
   RoomService.State unavailable = RoomService.state();
   assertTrue(unavailable.running);
   assertFalse(unavailable.ready);
   assertEquals("", unavailable.code);
   assertEquals(original.localPort, unavailable.localPort);
  } finally {
   if (RoomService.state().running) stop();
  }
 }

 @Test public void stoppedRoomCanRestartAsSoonAsObserverReceivesIdle() throws Exception {
  Instrumentation ui = InstrumentationRegistry.getInstrumentation();
  CountDownLatch idle = new CountDownLatch(1);
  java.util.function.Consumer<RoomService.State> listener = state -> {
   if (!state.running) idle.countDown();
  };
  try (JavaStatus world = new JavaStatus()) {
   assertTrue(RoomService.host(context, "127.0.0.1", world.socket.getLocalPort(), 0));
   ready();
   ui.runOnMainSync(() -> RoomService.observe(listener));
   RoomService.stop(context);
   assertTrue(idle.await(5, TimeUnit.SECONDS));
   assertTrue(RoomService.host(context, "127.0.0.1", world.socket.getLocalPort(), 0));
   assertTrue(ready().ready);
  } finally {
   ui.runOnMainSync(() -> RoomService.removeObserver(listener));
   if (RoomService.state().running) stop();
  }
 }
}
