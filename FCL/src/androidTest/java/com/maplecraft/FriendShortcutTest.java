package com.maplecraft;

import android.content.Context;
import android.content.SharedPreferences;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.util.UUID;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class FriendShortcutTest {
    @Test public void legacyFriendPinFollowsEditsAndCannotReopenAfterDeletion() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String storage = "shortcut-test-" + UUID.randomUUID();
        SharedPreferences prefs = context.getSharedPreferences(storage, Context.MODE_PRIVATE);
        try {
            prefs.edit().putString("server_bookmarks",
                    "[{\"name\":\"小林\",\"address\":\"play.example:25565\"}]").commit();
            ServerBookmarks.Entry original = ServerBookmarks.list(prefs).get(0);
            assertNull(original.shortcutId);
            String id = ServerBookmarks.forPinning(prefs, original.address).shortcutId;
            assertEquals(id, UUID.fromString(id).toString());
            assertEquals(id, ServerBookmarks.forPinning(prefs, original.address).shortcutId);
            ServerBookmarks.save(prefs, original.address, "新昵称", "other.example:25566");
            ServerBookmarks.Entry edited = ServerBookmarks.findShortcut(prefs, id);
            assertEquals("新昵称", edited.name);
            assertEquals("other.example:25566", edited.address);
            ServerBookmarks.remove(prefs, edited.address);
            ServerBookmarks.save(prefs, "同一地址的新好友", edited.address);
            assertNull(ServerBookmarks.findShortcut(prefs, id));
            assertNotEquals(id, ServerBookmarks.forPinning(prefs, edited.address).shortcutId);
        } finally {
            context.deleteSharedPreferences(storage);
        }
    }
}
