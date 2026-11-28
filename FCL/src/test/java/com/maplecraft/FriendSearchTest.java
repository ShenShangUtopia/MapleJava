package com.maplecraft;

import org.junit.Test;
import static org.junit.Assert.*;

public class FriendSearchTest {
    @Test public void partialNamesAddressesAndPortsFindSavedFriend() {
        ServerBookmarks.Entry friend = new ServerBookmarks.Entry("阿林 Maple", ServerAddress.parse("play.example:25568"));
        assertTrue(friend.matchesSearch("阿林"));
        assertTrue(friend.matchesSearch(" MAPL "));
        assertTrue(friend.matchesSearch("PLAY.EX"));
        assertTrue(friend.matchesSearch("25568"));
        assertTrue(friend.matchesSearch(" "));
        assertFalse(friend.matchesSearch("someone else"));
    }
}
