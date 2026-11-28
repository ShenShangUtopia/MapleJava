/*
 * Hello Minecraft! Launcher
 * Copyright (C) 2020  huangyuhui <huanghongxun2008@126.com> and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package com.tungsten.fcl.setting;

import static com.tungsten.fclcore.util.Logging.LOG;

import com.google.gson.JsonParseException;
import com.tungsten.fclauncher.utils.FCLPath;
import com.tungsten.fclcore.util.InvocationDispatcher;
import com.tungsten.fclcore.util.Lang;
import com.tungsten.fclcore.util.io.FileUtils;

import java.io.File;
import java.io.IOException;
import java.nio.file.*;
import java.util.logging.Level;

public final class ConfigHolder {

    private ConfigHolder() {
    }

    // 首页等入口可能在 FCLPath.loadPaths 之前触发本类加载；FILES_DIR 未就绪时回退应用 filesDir，避免路径固化成 /null
    public static final Path CONFIG_PATH = new File((FCLPath.FILES_DIR != null ? FCLPath.FILES_DIR
            : com.tungsten.fcl.FCLApp.getAppContext().getFilesDir().getAbsolutePath()) + "/config.json").toPath();

    private static Config configInstance;
    private static volatile boolean initialized;
    private static boolean settingsInitialized;
    private static boolean newlyCreated;

    public static boolean isInit() {
        return initialized;
    }

    public static Config config() {
        if (configInstance == null) {
            throw new IllegalStateException("Configuration hasn't been loaded");
        }
        return configInstance;
    }

    public static boolean isNewlyCreated() {
        return newlyCreated;
    }

    public synchronized static void init() throws IOException {
        if (initialized) return;
        if (configInstance == null) {
            configInstance = loadConfig();
            configInstance.addListener(source -> markConfigDirty());
        }
        if (!settingsInitialized) {
            Settings.init();
            settingsInitialized = true;
        }
        if (newlyCreated) saveConfigSync();
        initialized = true;
    }

    /** Flush after a setup action on a background thread, before clearing its pending flags. */
    public static void flushNow() throws IOException {
        if (!initialized) throw new IOException("启动器配置尚未初始化完成");
        synchronized (configWriter) { saveConfigSync(); }
    }

    private static Config loadConfig() throws IOException {
        if (Files.exists(CONFIG_PATH)) {
            try {
                String content = FileUtils.readText(CONFIG_PATH);
                Config deserialized = Config.fromJson(content);
                if (deserialized == null) {
                    LOG.info("Config is empty");
                } else {
                    return deserialized;
                }
            } catch (JsonParseException e) {
                LOG.log(Level.WARNING, "Malformed config.", e);
            }
            java.nio.file.Path backup = com.maplecraft.CorruptConfigRecovery.preserve(CONFIG_PATH);
            throw new com.maplecraft.CorruptConfigRecovery.Damaged(CONFIG_PATH, backup);
        }

        LOG.info("Creating an empty config");
        newlyCreated = true;
        return new Config();
    }

    private static final InvocationDispatcher<String> configWriter = InvocationDispatcher.runOn(Lang::thread, content -> {
        try {
            writeToConfig(content);
        } catch (IOException e) {
            LOG.log(Level.SEVERE, "Failed to save config", e);
        }
    });

    private static void writeToConfig(String content) throws IOException {
        LOG.info("Saving config");
        synchronized (CONFIG_PATH) {
            FileUtils.saveSafely(CONFIG_PATH, content);
        }
    }

    static void markConfigDirty() {
        configWriter.accept(configInstance.toJson());
    }

    private static void saveConfigSync() throws IOException {
        writeToConfig(configInstance.toJson());
    }

}
