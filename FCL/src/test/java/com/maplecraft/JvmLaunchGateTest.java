package com.maplecraft;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

public class JvmLaunchGateTest {
    @Test public void concurrentRequestsReserveExactlyOnePreparation() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            JvmLaunchGate<String> gate = new JvmLaunchGate<>();
            for (int round = 0; round < 50; round++) {
                CountDownLatch start = new CountDownLatch(1);
                List<Future<String>> requests = new ArrayList<>();
                for (int i = 0; i < 16; i++) {
                    requests.add(pool.submit(() -> {
                        start.await();
                        return gate.reserve();
                    }));
                }
                start.countDown();
                String winner = null;
                for (Future<String> request : requests) {
                    String ticket = request.get(3, TimeUnit.SECONDS);
                    if (ticket != null) {
                        assertNull(winner);
                        winner = ticket;
                    }
                }
                assertNotNull(winner);
                gate.releasePreparation(winner);
                assertFalse(gate.isBusy());
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test public void ownershipSurvivesPreparationUntilRuntimeAndRejectsDuplicateActivity() {
        JvmLaunchGate<String> gate = new JvmLaunchGate<>();
        String ticket = gate.reserve();
        gate.offer(ticket, "bridge");
        gate.releasePreparation(ticket);
        assertNull(gate.reserve());
        assertNull(gate.attach("unrelated"));
        assertEquals("bridge", gate.attach(ticket));
        gate.expireHandoff(ticket);
        assertNull(gate.attach(ticket));
        assertNull(gate.reserve());
        assertTrue(gate.startRuntime(ticket));
        assertFalse(gate.startRuntime(ticket));
        gate.releaseUnstartedActivity(ticket);
        assertTrue(gate.isRunning());
        assertNull(gate.reserve());
    }

    @Test public void failedHandoffsAndClosedUnstartedActivitiesAllowRetry() {
        JvmLaunchGate<String> gate = new JvmLaunchGate<>();
        String lost = gate.reserve();
        gate.offer(lost, "expired");
        gate.expireHandoff(lost);
        String replacement = gate.reserve();
        gate.offer(replacement, "live");
        gate.expireHandoff(lost);
        assertNull(gate.attach(lost));
        assertEquals("live", gate.attach(replacement));
        gate.releaseUnstartedActivity(replacement);
        assertFalse(gate.isBusy());
        assertNotNull(gate.reserve());
    }
}
