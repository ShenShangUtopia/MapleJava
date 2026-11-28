package com.maplecraft;
import java.net.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

public class RoomStartupCancelTest {
    public static void main(String[] args) throws Exception {
        ExecutorService workers = Executors.newCachedThreadPool();
        CountDownLatch received = new CountDownLatch(1);
        AtomicBoolean progressed = new AtomicBoolean();
        PageTasks.Ticket ticket = new PageTasks.Ticket();
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Future<?> remote = workers.submit(() -> {
                try (Socket peer = server.accept()) {
                    peer.setSoTimeout(2000);
                    if (peer.getInputStream().read() < 0) throw new AssertionError();
                    received.countDown();
                    while (peer.getInputStream().read() >= 0) { }
                } catch (Exception e) { throw new RuntimeException(e); }
            });
            Future<?> start = workers.submit(() -> {
                try {
                    MinecraftStatus.query(ServerAddress.parse("127.0.0.1:" + server.getLocalPort()), ticket);
                    ticket.check();
                    progressed.set(true);
                } catch (Exception cancelled) { }
            });
            if (!received.await(2, TimeUnit.SECONDS)) throw new AssertionError("status query not started");
            long now = System.nanoTime();
            ticket.close();
            start.get(2, TimeUnit.SECONDS); remote.get(2, TimeUnit.SECONDS);
            if (progressed.get()) throw new AssertionError("cancelled startup progressed to identity creation");
            try { ticket.check(); throw new AssertionError("closed ticket allowed work"); }
            catch (InterruptedException expected) { }
            System.out.println("PASS direct startup ticket closes stalled socket in " + (System.nanoTime()-now)/1000000 + "ms; cancelled work cannot progress.");
        } finally { ticket.close(); workers.shutdownNow(); }
    }
}
