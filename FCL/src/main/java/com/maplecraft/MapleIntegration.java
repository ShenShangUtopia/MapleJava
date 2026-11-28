package com.maplecraft;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.AtomicFile;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import com.tungsten.fcl.setting.*;
import com.tungsten.fclauncher.utils.FCLPath;
import java.io.*;

public final class MapleIntegration {
    public static final String PREFS = "maple_options";
    static final String TOUCH_PRESET = "4d424554";
    static final String CROSSHAIR_PRESET = "4d424543";

    private MapleIntegration() { }

    public static void installPresets(Context context) throws IOException {
        for (String id : new String[] {"4d41504c", "4d415044", "4d4a354c", "4d4a3544"}) {
            installMissingPreset(context, id);
        }
        SharedPreferences options = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (options.getBoolean("pending_controls", false)) {
            String selected = options.getString("controller", "");
            // An explicit choice can restore a deleted preset. Normal startup still honors deletions.
            if (TOUCH_PRESET.equals(selected) || CROSSHAIR_PRESET.equals(selected)) {
                installMissingPreset(context, selected);
            }
        }
    }

    private static void installMissingPreset(Context context, String id) throws IOException {
        File file = new File(FCLPath.CONTROLLER_DIR, id + ".json");
        if (file.exists()) return;
        file.getParentFile().mkdirs();
        File temporary = new File(file.getParentFile(), file.getName() + ".tmp");
        try (InputStream in = context.getAssets().open("controllers/" + id + ".json");
             OutputStream out = new FileOutputStream(temporary)) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
        }
        if (!file.exists() && !temporary.renameTo(file)) throw new IOException("无法保存触屏操控预设");
    }

    static void applyPresetInteraction(File directory, String controller) throws Exception {
        if (!TOUCH_PRESET.equals(controller) && !CROSSHAIR_PRESET.equals(controller)) return;
        AtomicFile file = new AtomicFile(new File(directory, "menu_setting.json"));
        JSONObject menu;
        try {
            menu = new JSONObject(new String(file.readFully(), StandardCharsets.UTF_8));
        } catch (FileNotFoundException missing) {
            if (file.getBaseFile().exists()) throw missing;
            menu = new JSONObject();
        }
        menu.put("touchInteraction", TOUCH_PRESET.equals(controller));
        FileOutputStream output = file.startWrite();
        try {
            output.write(menu.toString().getBytes(StandardCharsets.UTF_8));
            file.finishWrite(output);
        } catch (IOException failure) {
            file.failWrite(output);
            throw failure;
        }
    }

    /** Save the choice directly from Home, without opening the layout manager. */
    static synchronized boolean selectHomePreset(Context context, String controller) throws Exception {
        if (!TOUCH_PRESET.equals(controller) && !CROSSHAIR_PRESET.equals(controller)) {
            throw new IOException("未找到操控预设");
        }
        SharedPreferences options = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!options.edit().putString("controller", controller).putBoolean("pending_controls", true).commit()) {
            throw new IOException("无法保存操控选择，请重试");
        }
        if ((!FCLPath.hasSharedStoragePermission(context) && !FCLPath.usesPrivateStorage(context))
                || !com.tungsten.fcl.util.LegalAgreement.isAccepted(context)) return false;
        // FCLApp 已预加载路径，但存储模式/权限可能在那之后改变，这里按当前状态重载
        FCLPath.loadPaths(context);
        installMissingPreset(context, controller);
        Controllers.init();
        ConfigHolder.init();
        Profile profile = Profiles.getSelectedProfile();
        if (profile == null) return false;
        validateController(controller);
        setController(context, controller, profile);
        ConfigHolder.flushNow();
        return options.edit().putBoolean("pending_controls", false).commit();
    }

    private static void validateController(String controller) throws Exception {
        File layout = new File(FCLPath.CONTROLLER_DIR, controller + ".json");
        if (!layout.isFile()) throw new IOException("所选操控布局不存在，请重新选择");
        if ((TOUCH_PRESET.equals(controller) || CROSSHAIR_PRESET.equals(controller))
                && Controllers.getControllers().stream().noneMatch(item -> controller.equals(item.getId()))) {
            Controller restored = Controller.parseLightweight(layout);
            if (restored == null || !controller.equals(restored.getId())) {
                throw new IOException("所选操控布局无法读取，请重新选择");
            }
            Controllers.addController(restored);
        }
    }

    private static void setController(Context context, String controller, Profile profile) throws Exception {
        applyPresetInteraction(context.getFilesDir(), controller);
        profile.getGlobalVersionSetting().setController(controller);
        if (profile.getSelectedVersion() != null) profile.getVersionSetting().setController(controller);
    }

    public static void apply(Context context) throws IOException {
        SharedPreferences options = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!ConfigHolder.isInit()) throw new IOException("启动器配置尚未初始化完成");
        boolean offline = options.getBoolean("pending_offline", false);
        boolean controls = options.getBoolean("pending_controls", false);
        boolean server = options.getBoolean("pending_server", false);
        boolean listPending = options.getBoolean("pending_version_source", false);
        boolean filePending = options.getBoolean("pending_file_source", false);
        boolean downloads = listPending || filePending || options.getBoolean("pending_downloads", false);
        SharedPreferences.Editor sourceSnapshot = options.edit();
        if (!listPending) sourceSnapshot.putString("version_source", ConfigHolder.config().getVersionListSource());
        if (!filePending) sourceSnapshot.putString("file_source", ConfigHolder.config().getFileDownloadSource());
        sourceSnapshot.apply();
        if (!offline && !controls && !server && !downloads) return;
        try {
            // Validate every pending option before changing an account or profile.
            String name = offline ? OfflineIdentity.name(options.getString("offline_name", "")) : "";
            String controller = options.getString("controller", "4d41504c");
            if (controls) validateController(controller);
            String endpoint = options.getString("server", "");
            if (server && !endpoint.isEmpty()) endpoint = ServerAddress.parse(endpoint).inputString();
            String listSource = listPending ? DownloadNavigation.preference(options.getString("version_source", "DEFAULT")) : "";
            String fileSource = filePending ? DownloadNavigation.preference(options.getString("file_source", "DEFAULT")) : "";
            Profile profile = Profiles.getSelectedProfile();
            if (profile == null) throw new IOException("尚未找到可用的版本配置");
            if (controls) setController(context, controller, profile);
            if (offline) {
                com.tungsten.fclcore.auth.Account selected = null;
                for (com.tungsten.fclcore.auth.Account account : Accounts.getAccounts()) {
                    if (account instanceof com.tungsten.fclcore.auth.offline.OfflineAccount && account.getUsername().equals(name)) { selected = account; break; }
                }
                if (selected == null) {
                    selected = Accounts.FACTORY_OFFLINE.create(name, OfflineIdentity.uuid(name));
                    // Offline names have no login secrets; keep a new identity in the durable launcher config.
                    selected.setPortable(true);
                    Accounts.addAccount(selected);
                }
                Accounts.setSelectedAccount(selected);
            }
            if (server) {
                profile.getGlobalVersionSetting().setServerIp(endpoint);
                if (profile.getSelectedVersion() != null) profile.getVersionSetting().setServerIp(endpoint);
            }
            if (downloads) {
                if (listPending) ConfigHolder.config().setVersionListSource(listSource);
                if (filePending) ConfigHolder.config().setFileDownloadSource(fileSource);
            }
            ConfigHolder.flushNow();
            SharedPreferences.Editor edit = options.edit();
            if (offline) edit.putBoolean("pending_offline", false);
            if (controls) edit.putBoolean("pending_controls", false);
            if (server) edit.putBoolean("pending_server", false);
            if (downloads) edit.putBoolean("pending_downloads", false)
                    .putBoolean("pending_version_source", false).putBoolean("pending_file_source", false);
            edit.putString("last_setup", "最近一次启动设置已写入配置").putBoolean("last_setup_ok", true).apply();
        } catch (Exception failure) {
            options.edit().putBoolean("last_setup_ok", false).putString("last_setup", "启动设置未完成，待应用选项已保留；请检查昵称、地址、布局与存储空间").apply();
            throw new IOException("启动设置未完成，已保留待应用选项，请返回首页检查后重试", failure);
        }
    }
}
