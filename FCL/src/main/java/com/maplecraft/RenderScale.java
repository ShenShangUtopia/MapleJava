package com.maplecraft;

import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

/** Changes only render-size fields; preserves all other FCL menu settings. */
public final class RenderScale {
    private RenderScale() { }

    public static final class Settings {
        public final double scale;
        public final boolean forced, canRestore;
        public final int width, height;

        private Settings(JSONObject data, boolean canRestore) {
            scale = data.optDouble("windowScale", 1);
            forced = data.optBoolean("forceResolution", false);
            width = data.optInt("forceResolutionWidth", 1920);
            height = data.optInt("forceResolutionHeight", 1080);
            this.canRestore = canRestore;
        }
    }

    public static final int MIN_PERCENT = 25, MAX_PERCENT = 100, STEP_PERCENT = 5;

    /** 25%–100%，5% 一档；与游戏内菜单的百分比滑块同一含义。 */
    public static boolean isSupported(double scale) {
        double percent = scale * 100;
        long rounded = Math.round(percent);
        return Math.abs(percent - rounded) < 1e-6 && rounded >= MIN_PERCENT && rounded <= MAX_PERCENT
                && rounded % STEP_PERCENT == 0;
    }

    public static synchronized Settings current(File directory) throws Exception {
        JSONObject data = read(new AtomicFile(new File(directory, "menu_setting.json")));
        return new Settings(data, new File(directory, "maple_render_backup.json").isFile());
    }

    public static synchronized void apply(File directory, double scale) throws Exception {
        if (!isSupported(scale)) throw new IllegalArgumentException("不支持的分辨率比例");
        AtomicFile file = new AtomicFile(new File(directory, "menu_setting.json"));
        JSONObject data = read(file);
        AtomicFile backup = new AtomicFile(new File(directory, "maple_render_backup.json"));
        if (!backup.getBaseFile().exists()) write(backup, new JSONObject().put("windowScale", data.optDouble("windowScale", 1)).put("forceResolution", data.optBoolean("forceResolution", false)));
        data.put("windowScale", scale).put("forceResolution", false); write(file, data);
    }
    public static synchronized void restore(File directory) throws Exception {
        AtomicFile file = new AtomicFile(new File(directory, "menu_setting.json")); JSONObject data = read(file);
        AtomicFile backup = new AtomicFile(new File(directory, "maple_render_backup.json"));
        if (!backup.getBaseFile().exists()) throw new IOException("尚无可恢复的分辨率设置");
        JSONObject old = read(backup);
        data.put("windowScale", old.optDouble("windowScale", 1)).put("forceResolution", old.optBoolean("forceResolution", false)); write(file, data); backup.delete();
    }
    private static JSONObject read(AtomicFile file) throws Exception {
        try (InputStream in = file.openRead(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096]; int n; while ((n = in.read(buf)) != -1) { if (bytes.size() + n > 262144) throw new IOException("菜单设置文件过大，请先检查配置"); bytes.write(buf, 0, n); }
            return new JSONObject(bytes.toString("UTF-8"));
        } catch (FileNotFoundException absent) { return new JSONObject(); }
    }
    private static void write(AtomicFile file, JSONObject data) throws Exception {
        FileOutputStream out = file.startWrite();
        try { out.write(data.toString().getBytes(StandardCharsets.UTF_8)); file.finishWrite(out); }
        catch (Exception e) { file.failWrite(out); throw e; }
    }
}
