package com.maplecraft;

import org.junit.Test;
import java.io.IOException;
import java.net.InetAddress;
import java.util.concurrent.TimeUnit;
import static org.junit.Assert.*;

public class RoomCodeInputTest {
    private RoomCode invitation(String address, long expires) throws IOException {
        return new RoomCode(InetAddress.getByName(address), 25565, expires, "1.21", new byte[32], new byte[32]);
    }

    @Test public void copiedRoomCodesSurviveChatFormattingWithoutChangingTheirWireFormat() throws Exception {
        for (String address : new String[]{"192.168.1.4", "2001:db8::4"}) {
            String canonical = invitation(address, System.currentTimeMillis() + TimeUnit.HOURS.toMillis(6)).encode();
            String pasted = "\u3000" + canonical.substring(0, 30) + "\r\n\u00a0" + canonical.substring(30) + "\u202f";
            assertEquals(canonical, RoomCode.decode(pasted).encode());
            IOException error = assertThrows(IOException.class, () -> RoomCode.decode("请加入 " + canonical));
            assertFalse(error.getMessage().contains(canonical));
        }
    }

    @Test public void expiredAndClockMismatchHaveDifferentRecoveryMessages() throws Exception {
        long now = System.currentTimeMillis();
        String expired = invitation("127.0.0.1", now - 1000).encode();
        String farFuture = invitation("127.0.0.1", now + TimeUnit.HOURS.toMillis(25)).encode();
        IOException past = assertThrows(IOException.class, () -> RoomCode.decode(expired));
        IOException future = assertThrows(IOException.class, () -> RoomCode.decode(farFuture));
        assertTrue(past.getMessage().contains("新的房间码"));
        assertTrue(future.getMessage().contains("双方设备时间"));
        assertFalse(past.getMessage().contains(expired));
        assertFalse(future.getMessage().contains(farFuture));
        String compatible = invitation("127.0.0.1", now + TimeUnit.HOURS.toMillis(23)).encode();
        assertEquals(compatible, RoomCode.decode(compatible).encode());
    }
}
