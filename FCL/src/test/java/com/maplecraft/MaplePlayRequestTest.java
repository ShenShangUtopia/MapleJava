package com.maplecraft;

import org.junit.Test;
import static org.junit.Assert.*;

public class MaplePlayRequestTest {
    @Test public void onlyCurrentClickCanBeConsumedOnce() {
        String older = MaplePlayRequest.create();
        String current = MaplePlayRequest.create();
        assertFalse(MaplePlayRequest.consume(older));
        assertFalse(MaplePlayRequest.consume(null));
        assertTrue(MaplePlayRequest.consume(new String(current)));
        assertFalse(MaplePlayRequest.isPending(current));
        assertFalse(MaplePlayRequest.consume(current));
    }

    @Test public void cancelledHandoffCannotStartOrReleaseTheNextLaunch() {
        JvmLaunchGate<String> gate = new JvmLaunchGate<>();
        String first = gate.reserve();
        gate.offer(first, "game");
        assertEquals("game", gate.attach(first));
        gate.cancelHandoff(first);
        String second = gate.reserve();
        assertNotNull(second);
        assertFalse(gate.startRuntime(first));
        gate.cancelHandoff(first);
        assertTrue(gate.isBusy());
        gate.offer(second, "game");
        assertEquals("game", gate.attach(second));
        assertTrue(gate.startRuntime(second));
        gate.cancelHandoff(second);
        assertTrue(gate.isRunning(second));
    }
}
