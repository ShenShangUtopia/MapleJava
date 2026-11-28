package com.maplecraft;

import com.tungsten.fcl.terracotta.TerracottaState;

import org.junit.Test;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;

import javax.net.ssl.SSLHandshakeException;

import static org.junit.Assert.*;

public class MultiplayerHelperTest {

    @Test
    public void offlineNameNormalizationProducesValidMinecraftUsernames() {
        assertEquals("Steve", MultiplayerHelper.offlineNameFor("Steve"));
        assertEquals("Alex_99", MultiplayerHelper.offlineNameFor("  Alex_99  "));
        assertEquals("Player", MultiplayerHelper.offlineNameFor(""));
        assertEquals("Player", MultiplayerHelper.offlineNameFor("   "));
        assertEquals("Player", MultiplayerHelper.offlineNameFor("中文昵称"));
        assertEquals("abPlayer", MultiplayerHelper.offlineNameFor("ab"));
        assertEquals("1234567890123456", MultiplayerHelper.offlineNameFor("12345678901234567890"));
        assertTrue(MultiplayerHelper.offlineNameFor("A-B!@#C").matches("[A-Za-z0-9_]{3,16}"));
    }

    @Test
    public void extractInviteCodeHandlesChatTextAndWhitespace() {
        assertEquals("MJ1-abcdef1234567890",
                MultiplayerHelper.extractInviteCode("快来进房 MJ1-abcdef1234567890 一起玩"));
        assertEquals("U/ABCD-EFGH-1234",
                MultiplayerHelper.extractInviteCode("邀请码：\n  U/ABCD-EFGH-1234 \u3000"));
        assertEquals("", MultiplayerHelper.extractInviteCode("   \u3000\n"));
        assertEquals("", MultiplayerHelper.extractInviteCode(null));
    }

    @Test
    public void terracottaErrorDescriptionsCoverAllTypesInPlainChinese() {
        for (TerracottaState.Exception.Type type : TerracottaState.Exception.Type.values()) {
            String msg = MultiplayerHelper.describeTerracottaError(type, false);
            assertNotNull(msg);
            assertTrue(msg.length() > 10);
            assertFalse("Should not leak raw enum name", msg.contains(type.name()));
        }
        String hostFail = MultiplayerHelper.describeTerracottaError(TerracottaState.Exception.Type.PING_HOST_FAIL, false);
        assertTrue(hostFail.contains("离线"));
        assertTrue(hostFail.contains("局域网"));
    }

    @Test
    public void directRoomErrorDescriptionsDistinguishCommonFailures() {
        assertTrue(MultiplayerHelper.describeDirectRoomError(new ConnectException("refused"), true, "fallback")
                .contains("对局域网开放"));
        assertTrue(MultiplayerHelper.describeDirectRoomError(new SocketTimeoutException("timed out"), false, "fallback")
                .contains("超时"));
        assertTrue(MultiplayerHelper.describeDirectRoomError(new UnknownHostException("bad"), false, "fallback")
                .contains("解析"));
        assertTrue(MultiplayerHelper.describeDirectRoomError(new SSLHandshakeException("pin"), false, "fallback")
                .contains("校验"));
    }
}
