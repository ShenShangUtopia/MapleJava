package com.maplecraft;

import javax.net.ssl.*;
import java.net.*;
import java.io.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

public class DirectRoomTest {
 static int passed;
 static void ok(boolean value,String name){if(!value)throw new AssertionError(name);passed++;}
 static byte[] random(){byte[] b=new byte[32];new SecureRandom().nextBytes(b);return b;}
 public static void main(String[] args)throws Exception{
  boolean tls12Only = args.length > 1 && "TLSv1.2".equals(args[1]);
  if (tls12Only) Security.setProperty("jdk.tls.disabledAlgorithms",
          Security.getProperty("jdk.tls.disabledAlgorithms") + ", TLSv1.3");
  KeyStore store=KeyStore.getInstance("PKCS12");try(InputStream in=new FileInputStream(args[0])){store.load(in,"test-only-pass".toCharArray());}KeyManagerFactory km=KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());km.init(store,"test-only-pass".toCharArray());SSLContext tls=SSLContext.getInstance("TLS");tls.init(km.getKeyManagers(),null,new SecureRandom());byte[] pin=MessageDigest.getInstance("SHA-256").digest(store.getCertificate("room-test").getEncoded());
  RoomCode ipv6=new RoomCode(RoomCode.literal("2001:db8::123"),40404,System.currentTimeMillis()+3600000,"1.20.1",random(),pin);RoomCode decoded=RoomCode.decode(ipv6.encode());ok(decoded.address.equals(ipv6.address)&&decoded.port==40404,"IPv6 self-contained code");ok(!ipv6.toString().contains(ipv6.encode()),"toString redacts invitation");
  String code=ipv6.encode();char changed=code.charAt(32)=='A'?'B':'A';try{RoomCode.decode(code.substring(0,32)+changed+code.substring(33));throw new AssertionError("bad checksum");}catch(IOException expected){passed++;}
  try{RoomCode.literal("example.com");throw new AssertionError("DNS accepted");}catch(IOException expected){passed++;}
  try{RoomCode.decode(new RoomCode(InetAddress.getLoopbackAddress(),12345,System.currentTimeMillis()-1,"",random(),pin).encode());throw new AssertionError("expired accepted");}catch(IOException expected){passed++;}
  ExecutorService echo=Executors.newCachedThreadPool();AtomicInteger backendCount=new AtomicInteger();
  try(ServerSocket server=new ServerSocket(0,16,InetAddress.getLoopbackAddress())){
   echo.submit(()->{try{while(!server.isClosed()){Socket s=server.accept();backendCount.incrementAndGet();echo.submit(()->{try(Socket peer=s){byte[] b=new byte[8192];int n;while((n=peer.getInputStream().read(b))!=-1){peer.getOutputStream().write(b,0,n);peer.getOutputStream().flush();}}catch(IOException ignored){}});}}catch(IOException ignored){}});
   int publicPort;
   try(DirectRoom host=DirectRoom.host(tls,InetAddress.getLoopbackAddress(),0,server.getLocalPort(),"test-world",pin)){
    publicPort=host.localPort();RoomCode invitation=RoomCode.decode(host.ticket().encode());DirectRoom.verify(invitation);ok(backendCount.get()==1,"verified TLS reaches local host");
    int before=backendCount.get();try{DirectRoom.verify(new RoomCode(invitation.address,invitation.port,invitation.expires,"",random(),pin));throw new AssertionError("bad secret accepted");}catch(IOException expected){passed++;}ok(backendCount.get()==before,"wrong secret cannot reach game socket");
    try{DirectRoom.verify(new RoomCode(invitation.address,invitation.port,invitation.expires,"",invitation.secret(),random()));throw new AssertionError("wrong certificate accepted");}catch(IOException expected){passed++;}ok(backendCount.get()==before,"wrong pin cannot reach game socket");
    try(DirectRoom guest=DirectRoom.guest(invitation,0);Socket player=new Socket("127.0.0.1",guest.localPort())){player.setSoTimeout(10000);byte[] payload=new byte[131072];new SecureRandom().nextBytes(payload);player.getOutputStream().write(payload);player.getOutputStream().flush();byte[] received=new byte[payload.length];new DataInputStream(player.getInputStream()).readFully(received);ok(Arrays.equals(payload,received),"128KiB round-trip through pinned TLS peer bridge");}
    for(int invalid=0;invalid<2;invalid++){
     RoomCode denied=new RoomCode(invitation.address,invitation.port,invitation.expires,"",invalid==0?random():invitation.secret(),invalid==1?random():pin);int accepted=backendCount.get();
     try(DirectRoom blocked=DirectRoom.guest(denied,0);Socket client=new Socket("127.0.0.1",blocked.localPort())){client.setSoTimeout(5000);boolean rejected=false;try{client.getOutputStream().write(1);client.getOutputStream().flush();rejected=client.getInputStream().read()==-1;}catch(SocketException expected){rejected=true;}ok(rejected,"cached guest rejects wrong secret or pin");ok(backendCount.get()==accepted,"invalid cached guest cannot reach backend");}
    }
    try(DirectRoom reused=DirectRoom.guest(invitation,0)){for(int n=0;n<3;n++)try(Socket client=new Socket("127.0.0.1",reused.localPort())){client.setSoTimeout(10000);client.getOutputStream().write(40+n);client.getOutputStream().flush();if(client.getInputStream().read()!=40+n)throw new AssertionError("reused TLS factory transfer failed");}ok(true,"one guest factory handles repeated connections");}
    SSLContext bounded=DirectRoom.pinned(pin);ok(bounded.getClientSessionContext().getSessionCacheSize()>0&&bounded.getClientSessionContext().getSessionCacheSize()<=16&&bounded.getClientSessionContext().getSessionTimeout()<=300,"TLS session cache remains bounded");
    try (SSLSocket compatible = (SSLSocket) bounded.getSocketFactory().createSocket("127.0.0.1", publicPort)) {
     compatible.setSoTimeout(5000);
     compatible.setEnabledProtocols(new String[]{"TLSv1.2"});
     compatible.startHandshake();
     SSLSession negotiated = compatible.getSession();
     ok(negotiated.getProtocol().equals("TLSv1.2")
             && negotiated.getCipherSuite().startsWith("TLS_ECDHE_")
             && negotiated.getCipherSuite().contains("_GCM_"), "TLS 1.2 fallback uses ECDHE and AES-GCM");
    }
    try (SSLSocket authenticated = (SSLSocket) bounded.getSocketFactory().createSocket()) {
     RoomCode current = host.ticket();
     DirectRoom.authenticate(authenticated, current, 1000, 5000, 1500);
     String protocol = authenticated.getSession().getProtocol();
     String cipher = authenticated.getSession().getCipherSuite();
     ok(protocol.equals(tls12Only ? "TLSv1.2" : "TLSv1.3"), "host and guest negotiate the expected TLS version");
     ok(tls12Only ? cipher.startsWith("TLS_ECDHE_") && cipher.contains("_GCM_")
             : cipher.equals("TLS_AES_128_GCM_SHA256") || cipher.equals("TLS_AES_256_GCM_SHA384")
             || cipher.equals("TLS_CHACHA20_POLY1305_SHA256"), "negotiated cipher is AEAD");
     Thread.sleep(1600);
     authenticated.getOutputStream().write(72);
     ok(authenticated.getInputStream().read() == 72, "handshake deadline is removed after a successful connection");
    }
    ok(await(() -> host.connections() == 0 && Thread.getAllStackTraces().keySet().stream()
            .noneMatch(thread -> thread.getName().equals("maple-peer"))),
            "an open idle room releases its forwarding workers");
   }
   try(Socket closed=new Socket()){closed.connect(new InetSocketAddress("127.0.0.1",publicPort),1000);throw new AssertionError("stopped host accepts");}catch(IOException expected){passed++;}
  }finally{echo.shutdownNow();}
  checkHealthRecovery(tls, pin);
  checkFailedJoinAcceleratesRecovery(tls, pin);
  checkIdleGuestDetectsRestoredWorld(tls, pin);
  checkHandshakeDeadline(pin);
  checkHalfClose(tls, pin);
  checkMixedPeers(tls, pin);
  if (!tls12Only) checkHalfCloseDrain(tls, pin);
  System.out.println("PASS "+passed+" direct-room assertions: pinned TLS, forwarding, cleanup, disconnect health reporting and rejoin at the original port. Loopback peers only.");
 }

 private static void checkHalfClose(SSLContext tls, byte[] pin) throws Exception {
  InetAddress loopback = InetAddress.getByName("127.0.0.1");
  byte[] request = new byte[70001];
  byte[] response = new byte[53003];
  new Random(35).nextBytes(request);
  new Random(79).nextBytes(response);
  ExecutorService server = Executors.newSingleThreadExecutor();
  try (ServerSocket world = listening(loopback, 0);
       DirectRoom host = DirectRoom.host(tls, loopback, 0, world.getLocalPort(), "half-close", pin);
       DirectRoom guest = DirectRoom.guest(RoomCode.decode(host.ticket().encode()), 0)) {
   Future<byte[]> received = server.submit(() -> {
    try (Socket backend = world.accept()) {
     backend.setSoTimeout(5000);
     byte[] input = backend.getInputStream().readAllBytes();
     backend.getOutputStream().write(response);
     backend.shutdownOutput();
     return input;
    }
   });
   try (Socket player = new Socket(loopback, guest.localPort())) {
    player.setSoTimeout(5000);
    player.getOutputStream().write(request);
    player.shutdownOutput();
    ok(Arrays.equals(response, player.getInputStream().readAllBytes()), "response survives the player's send-side close");
   }
   ok(Arrays.equals(request, received.get(5, TimeUnit.SECONDS)), "request arrives intact before EOF");
   Future<byte[]> reverse = server.submit(() -> {
    try (Socket backend = world.accept()) {
     backend.setSoTimeout(5000);
     backend.getOutputStream().write(response);
     backend.shutdownOutput();
     return backend.getInputStream().readAllBytes();
    }
   });
   try (Socket player = new Socket(loopback, guest.localPort())) {
    player.setSoTimeout(5000);
    ok(Arrays.equals(response, player.getInputStream().readAllBytes()), "server send-side close preserves the local player's ability to write");
    player.getOutputStream().write(request);
    player.shutdownOutput();
   }
   ok(Arrays.equals(request, reverse.get(5, TimeUnit.SECONDS)), "player data still reaches a server that has finished sending");
   ok(await(() -> host.connections() == 0 && guest.connections() == 0), "both half-closes release both connection slots");
  } finally {
   server.shutdownNow();
  }
 }

 private static void checkMixedPeers(SSLContext tls, byte[] pin) throws Exception {
  InetAddress loopback = InetAddress.getByName("127.0.0.1");
  ExecutorService server = Executors.newSingleThreadExecutor();
  try (ServerSocket world = listening(loopback, 0)) {
   Future<?> echo = server.submit(() -> {
    for (int i = 0; i < 2; i++) {
     try (Socket backend = world.accept()) {
      backend.setSoTimeout(5000);
      backend.getOutputStream().write(backend.getInputStream().read());
      backend.getOutputStream().flush();
     }
    }
    return null;
   });
   try (DirectRoom host = DirectRoom.host(tls, loopback, 0, world.getLocalPort(), "mixed", pin);
        com.maplecraft.before.DirectRoom guest = com.maplecraft.before.DirectRoom.guest(host.ticket(), 0)) {
    checkMixedEcho(loopback, guest.localPort(), "legacy guest can join a new host");
   }
   try (com.maplecraft.before.DirectRoom host = com.maplecraft.before.DirectRoom.host(tls, loopback, 0, world.getLocalPort(), "mixed", pin);
        DirectRoom guest = DirectRoom.guest(host.ticket(), 0)) {
    checkMixedEcho(loopback, guest.localPort(), "new guest can join a legacy host");
   }
   echo.get(5, TimeUnit.SECONDS);
  } finally {
   server.shutdownNow();
  }
 }

 private static void checkMixedEcho(InetAddress loopback, int port, String label) throws IOException {
  try (Socket player = new Socket(loopback, port)) {
   player.setSoTimeout(5000);
   player.getOutputStream().write(91);
   ok(player.getInputStream().read() == 91, label);
  }
 }

 private static void checkHalfCloseDrain(SSLContext tls, byte[] pin) throws Exception {
  InetAddress loopback = InetAddress.getByName("127.0.0.1");
  ExecutorService server = Executors.newSingleThreadExecutor();
  CountDownLatch release = new CountDownLatch(1);
  CountDownLatch requestEnded = new CountDownLatch(1);
  try (ServerSocket world = listening(loopback, 0);
       DirectRoom host = DirectRoom.host(tls, loopback, 0, world.getLocalPort(), "drain", pin);
       DirectRoom guest = DirectRoom.guest(host.ticket(), 0);
       Socket player = new Socket(loopback, guest.localPort())) {
   Future<?> heldBackend = server.submit(() -> {
    try (Socket backend = world.accept()) {
     backend.setSoTimeout(5000);
     if (backend.getInputStream().read() != 13 || backend.getInputStream().read() != -1)
      throw new AssertionError("backend never received the request and directional EOF");
     requestEnded.countDown();
     release.await(42, TimeUnit.SECONDS);
    }
    return null;
   });
   player.setSoTimeout(38000);
   player.getOutputStream().write(13);
   long start = System.nanoTime();
   player.shutdownOutput();
   ok(requestEnded.await(5, TimeUnit.SECONDS), "backend gets EOF without immediately closing the game connection");
   ok(player.getInputStream().read() == -1, "a peer that never finishes is closed by the drain deadline");
   long elapsed = TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - start);
   ok(elapsed >= 25 && elapsed < 38, "drain honors the reply window and stays bounded");
   ok(await(() -> guest.connections() == 0 && host.connections() == 0), "stalled half-closed peers release both slots");
   release.countDown();
   heldBackend.get(3, TimeUnit.SECONDS);
  } finally {
   release.countDown();
   server.shutdownNow();
  }
 }

 private static void checkHandshakeDeadline(byte[] pin) throws Exception {
  InetAddress loopback = InetAddress.getByName("127.0.0.1");
  try (ServerSocket silent = listening(loopback, 0);
       SSLSocket client = (SSLSocket) DirectRoom.pinned(pin).getSocketFactory().createSocket()) {
   RoomCode ticket = new RoomCode(loopback, silent.getLocalPort(),
           System.currentTimeMillis() + 60_000, "", random(), pin);
   long start = System.nanoTime();
   try {
    DirectRoom.authenticate(client, ticket, 1000, 5000, 300);
    throw new AssertionError("silent peer unexpectedly authenticated");
   } catch (SocketTimeoutException expected) {
    long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    ok(elapsed < 2500 && client.isClosed(), "total timeout closes the stalled socket before its read timeout");
    System.out.printf("Silent TLS peer cancelled in %d ms (300 ms test budget).%n", elapsed);
   }
  }
 }

 private static void checkHealthRecovery(SSLContext tls, byte[] pin) throws Exception {
  InetAddress loopback = InetAddress.getByName("127.0.0.1");
  try (ServerSocket world = listening(loopback, 0);
       DirectRoom host = DirectRoom.host(tls, loopback, 0, world.getLocalPort(), "health test", pin);
       DirectRoom guest = DirectRoom.guest(host.ticket(), 0)) {
   int gamePort = world.getLocalPort();
   int guestPort = guest.localPort();
   AtomicInteger hostChanges = new AtomicInteger();
   AtomicInteger guestChanges = new AtomicInteger();
   host.observe(hostChanges::incrementAndGet, 300, 150);
   guest.observe(guestChanges::incrementAndGet, 450, 150);
   DirectRoom.verify(host.ticket());
   ok(host.isReachable() && guest.isReachable(), "both endpoints initially ready");

   world.close();
   ok(await(() -> !host.isReachable() && !guest.isReachable()), "both endpoints report an unavailable world");
   ok(!host.isClosed() && !guest.isClosed(), "temporary outage retains both listeners");
   try (ServerSocket restored = listening(loopback, gamePort)) {
    ok(await(() -> host.isReachable() && guest.isReachable()), "both endpoints recover after restart");
    ok(guest.localPort() == guestPort, "recovery retains the original game address");
    DirectRoom.verify(host.ticket());
    ok(hostChanges.get() >= 3 && guestChanges.get() >= 3, "events report ready, unavailable and recovered");
   }
   host.close();
   ok(await(() -> !guest.isReachable()), "joiner notices host listener shutdown");
  }
 }

 private static void checkFailedJoinAcceleratesRecovery(SSLContext tls, byte[] pin) throws Exception {
  InetAddress loopback = InetAddress.getByName("127.0.0.1");
  try (ServerSocket world = listening(loopback, 0);
       DirectRoom host = DirectRoom.host(tls, loopback, 0, world.getLocalPort(), "join retry test", pin);
       DirectRoom guest = DirectRoom.guest(host.ticket(), 0)) {
   int gamePort = world.getLocalPort();
   int guestPort = guest.localPort();
   host.observe(() -> {}, 60_000, 150);
   guest.observe(() -> {}, 60_000, 150);
   DirectRoom.verify(host.ticket());
   world.close();

   RoomCode ticket = host.ticket();
   byte[] wrongSecret = ticket.secret();
   wrongSecret[0] ^= 1;
   try {
    DirectRoom.verify(new RoomCode(ticket.address, ticket.port, ticket.expires, "", wrongSecret, pin));
    throw new AssertionError("invalid ticket passed verification");
   } catch (IOException expected) {
    // The failed authentication is not evidence that the host world is down.
   }
   Thread.sleep(450);
   ok(host.isReachable(), "invalid authentication does not request an immediate world check");

   long started = System.nanoTime();
   try (Socket failed = new Socket(loopback, guestPort)) {
    failed.setSoTimeout(5000);
    try {
     ok(failed.getInputStream().read() == -1, "failed join closes the game connection");
    } catch (SocketException reset) {
     ok(true, "failed join resets the game connection");
    }
   }
   ok(await(() -> !host.isReachable() && !guest.isReachable()),
           "a failed join confirms both paths are unavailable before the idle poll");
   long detectionMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);

   try (ServerSocket restored = listening(loopback, gamePort);
        Socket player = new Socket(loopback, guestPort)) {
    restored.setSoTimeout(5000);
    player.setSoTimeout(5000);
    long rejoined = System.nanoTime();
    try (Socket backend = restored.accept()) {
     backend.getOutputStream().write(97);
     ok(player.getInputStream().read() == 97, "new game traffic reaches the original join address");
     ok(await(() -> host.isReachable() && guest.isReachable()),
             "a successful join restores both paths before the idle poll");
    }
    System.out.printf("Failed join detected in %d ms; rejoin restored state in %d ms (loopback, 150 ms test retry).%n",
            detectionMs, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - rejoined));
   }
  }
 }

 private static void checkIdleGuestDetectsRestoredWorld(SSLContext tls, byte[] pin) throws Exception {
  InetAddress loopback = InetAddress.getByName("127.0.0.1");
  try (ServerSocket world = listening(loopback, 0);
       DirectRoom host = DirectRoom.host(tls, loopback, 0, world.getLocalPort(), "world restart", pin);
       DirectRoom guest = DirectRoom.guest(host.ticket(), 0)) {
   int originalPort = guest.localPort();
   int worldPort = world.getLocalPort();
   host.observe(() -> {}, 60_000, 150);
   guest.observe(() -> {}, 60_000, 150);
   world.close();
   try (Socket firstJoin = new Socket(loopback, originalPort)) {
    firstJoin.setSoTimeout(5000);
    try {
     if (firstJoin.getInputStream().read() != -1) throw new AssertionError("closed world returned game data");
    } catch (SocketException reset) {
     // Closing a pending game connection can also send a TCP reset.
    }
   }
   ok(await(() -> !host.isReachable() && !guest.isReachable()), "idle-recovery fixture observes the outage");
   try (ServerSocket restored = listening(loopback, worldPort)) {
    ok(await(() -> host.isReachable() && guest.isReachable()),
            "restored world becomes available before the idle poll without a manual reconnect");
    ok(guest.localPort() == originalPort && !restored.isClosed(), "automatic recovery keeps both game endpoints");
   }
  }
 }

 private static ServerSocket listening(InetAddress address, int port) throws IOException {
  ServerSocket server = new ServerSocket();
  try {
   server.setReuseAddress(true);
   server.bind(new InetSocketAddress(address, port));
   return server;
  } catch (IOException failure) {
   server.close();
   throw failure;
  }
 }

 private static boolean await(java.util.function.BooleanSupplier condition) throws InterruptedException {
  long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
  while (!condition.getAsBoolean() && System.nanoTime() < deadline) Thread.sleep(20);
  return condition.getAsBoolean();
 }
}
