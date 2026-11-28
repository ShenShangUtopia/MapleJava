package com.tungsten.fclcore.launch;

import com.maplecraft.FriendJoinRequest;
import com.maplecraft.ServerAddress;
import org.junit.Test;
import java.util.List;

import static org.junit.Assert.*;

public final class FriendLaunchTest {
    @Test public void onlyTheLatestLaunchTokenCanBeUsedAndOnlyOnce() {
        ServerAddress first = ServerAddress.parse("first.example");
        ServerAddress second = ServerAddress.parse("[::1]:25566");
        String oldToken = FriendJoinRequest.create(first);
        String token = FriendJoinRequest.create(second);
        assertNull(FriendJoinRequest.take(oldToken));
        assertSame(second, FriendJoinRequest.take(token));
        assertNull(FriendJoinRequest.take(token));
    }

    @Test public void friendJoinTakesPrecedenceOverCustomConnectionOptions() {
        List<String> original = List.of("--server", "other.example", "--port=25570",
                "--quickPlaySingleplayer", "World", "--quickPlayMultiplayer=backup.example",
                "--quickPlayRealms", "123", "--width", "800");
        assertEquals(List.of("--width", "800"), FriendJoinRequest.withoutConflictingConnectionOptions(original));
        assertEquals("other.example", original.get(1));
    }

    @Test public void launcherFormatsBothLegacyAndQuickPlayConnections() {
        assertEquals(List.of("--server", "friend.example", "--port", "25566"),
                DefaultLauncher.serverArguments("friend.example:25566", false));
        assertEquals(List.of("--quickPlayMultiplayer", "[::1]:25566"),
                DefaultLauncher.serverArguments("[::1]:25566", true));
    }
}
