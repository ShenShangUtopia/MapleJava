package com.maplecraft;

import org.junit.Test;
import static org.junit.Assert.*;

public class RoomPanelPortTest {
    @Test public void worldPortIsRequiredAndAllowsFullRange() {
        assertEquals(1, RoomActivity.parsePort("1", false));
        assertEquals(25565, RoomActivity.parsePort(" 25565 ", false));
        assertEquals(65535, RoomActivity.parsePort("65535", false));
        for (String invalid : new String[]{"", "0", "65536", "-1", "abc", "99999999999"}) {
            assertThrows(IllegalArgumentException.class, () -> RoomActivity.parsePort(invalid, false));
        }
    }

    @Test public void optionalListenerAcceptsBlankAndZeroAsAutomatic() {
        assertEquals(0, RoomActivity.parsePort(" ", true));
        assertEquals(0, RoomActivity.parsePort("0", true));
        assertEquals(1024, RoomActivity.parsePort("1024", true));
        assertEquals(65535, RoomActivity.parsePort("65535", true));
        assertThrows(IllegalArgumentException.class, () -> RoomActivity.parsePort("1023", true));
    }
}
