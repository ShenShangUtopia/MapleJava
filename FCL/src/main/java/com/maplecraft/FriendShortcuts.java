package com.maplecraft;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.drawable.Icon;

import java.util.Collections;

/** The launcher stores the invitation's opaque key. The saved friend owns the current endpoint. */
final class FriendShortcuts {
    static final String ACTION = "com.maplecraft.action.OPEN_FRIEND";
    static final String EXTRA_ID = "com.maplecraft.extra.FRIEND_ID";

    private FriendShortcuts() {}

    static boolean supported(Context context) {
        ShortcutManager manager = context.getSystemService(ShortcutManager.class);
        try {
            return manager != null && manager.isRequestPinShortcutSupported();
        } catch (IllegalStateException | SecurityException unavailable) {
            return false;
        }
    }

    private static ShortcutInfo shortcut(Context context, ServerBookmarks.Entry friend) {
        Intent intent = new Intent(context, MapleHomeActivity.class).setAction(ACTION)
                .putExtra(EXTRA_ID, friend.shortcutId);
        return new ShortcutInfo.Builder(context, "friend-" + friend.shortcutId)
                .setShortLabel(friend.name.isBlank() ? "好友" : friend.name)
                .setIcon(Icon.createWithResource(context, com.tungsten.fcl.R.mipmap.ic_launcher))
                .setIntent(intent).build();
    }

    static boolean requestPin(Context context, ServerBookmarks.Entry friend) {
        ShortcutManager manager = context.getSystemService(ShortcutManager.class);
        try {
            return manager != null && manager.requestPinShortcut(shortcut(context, friend), null);
        } catch (IllegalStateException | SecurityException unavailable) {
            return false;
        }
    }

    static void refresh(Context context, ServerBookmarks.Entry friend, boolean removed) {
        if (friend == null || friend.shortcutId == null) return;
        ShortcutManager manager = context.getSystemService(ShortcutManager.class);
        if (manager == null) return;
        try {
            if (removed) manager.disableShortcuts(Collections.singletonList("friend-" + friend.shortcutId), "此好友已移除");
            else manager.updateShortcuts(Collections.singletonList(shortcut(context, friend)));
        } catch (IllegalStateException | SecurityException unavailable) {
            // The shortcut also resolves the current bookmark on every tap.
        }
    }
}
