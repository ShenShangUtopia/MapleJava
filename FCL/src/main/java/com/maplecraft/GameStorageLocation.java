package com.maplecraft;

import android.content.Context;
import android.content.SharedPreferences;

import com.tungsten.fcl.R;
import com.tungsten.fcl.setting.ConfigHolder;
import com.tungsten.fcl.setting.Profiles;
import com.tungsten.fclauncher.utils.FCLPath;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

record GameStorageLocation(File directory, String label, boolean switchToPrivate) {
    static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("launcher", Context.MODE_PRIVATE);
    }

    static File directory(Context context, boolean privateMode) {
        return privateMode ? FCLPath.privateLibrary(context) : new File(FCLPath.SHARED_COMMON_DIR);
    }

    static String label(boolean privateMode) {
        return privateMode ? "应用专用目录" : "共享目录";
    }

    static GameStorageLocation current(Context context) {
        File configFile = new File(context.getFilesDir(), "config.json");
        SharedPreferences storage = preferences(context);
        boolean canUseShared = FCLPath.hasSharedStoragePermission(context);
        boolean privateMode = storage.getBoolean(FCLPath.PRIVATE_STORAGE, !configFile.exists() && !canUseShared);
        File privateDirectory = directory(context, true);
        File sharedDirectory = directory(context, false);
        File current = privateMode ? privateDirectory : sharedDirectory;
        if (!storage.getBoolean(FCLPath.PENDING_LIBRARY_SWITCH, false) && (!privateMode || canUseShared)) {
            if (ConfigHolder.isInit()) {
                current = Profiles.getSelectedProfile().getGameDir();
            } else {
                current = savedLibrary(context, configFile, current);
            }
        }

        if (sameDirectory(current, privateDirectory)) return new GameStorageLocation(current, label(true), false);
        if (sameDirectory(current, sharedDirectory)) return new GameStorageLocation(current, label(false), true);
        return new GameStorageLocation(current, "当前游戏库的自定义目录", !privateMode);
    }

    private static File savedLibrary(Context context, File configFile, File fallback) {
        if (!configFile.isFile()) return fallback;
        try {
            JSONObject config = new JSONObject(new String(Files.readAllBytes(configFile.toPath()), StandardCharsets.UTF_8));
            JSONObject profiles = config.optJSONObject("configurations");
            String selected = config.optString("last");
            JSONObject library = profiles == null ? null : profiles.optJSONObject(selected);
            if (library == null && profiles != null && profiles.length() > 0) {
                library = profiles.optJSONObject(profiles.keys().next());
            }
            if (library != null) {
                File path = new File(library.optString("gameDir"));
                if (path.isAbsolute()) return path;
            }
            if (selected.equals(context.getString(R.string.profile_private))) return directory(context, true);
            if (selected.equals(context.getString(R.string.profile_shared))) return directory(context, false);
        } catch (IOException | JSONException ignored) {
            // Reading the location does not initialize or replace configuration.
        }
        return fallback;
    }

    private static boolean sameDirectory(File left, File right) {
        if (left.equals(right)) return true;
        try {
            return left.getCanonicalFile().equals(right.getCanonicalFile());
        } catch (IOException ignored) {
            return false;
        }
    }
}
