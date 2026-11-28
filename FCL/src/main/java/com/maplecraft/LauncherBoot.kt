package com.maplecraft

import android.content.Context
import com.mio.manager.RendererManager
import com.tungsten.fcl.setting.ConfigHolder
import com.tungsten.fcl.setting.Controllers
import com.tungsten.fcl.setting.Profiles
import com.mio.JavaManager
import com.tungsten.fclauncher.utils.FCLPath
import com.tungsten.fclcore.util.Logging
import java.io.File
import java.nio.file.Paths

/**
 * 启动器初始化的唯一入口。
 *
 * 以前 SplashActivity、MainActivity（进程被回收后从最近任务恢复）、RoomActivity（首页直接打开）
 * 各写一套「最小初始化」，入口不同、做的事不同：轻则待应用设置不落地、预设没补装、日志不落盘，
 * 重则在路径未加载时触碰配置类，把路径固化成 /null 导致后续全部失败。
 *
 * 必须在后台线程调用（含 IO 与版本目录扫描）。每次调用都会重新应用首页的待应用设置，可重复调用。
 */
object LauncherBoot {

    @JvmStatic
    @Synchronized
    @Throws(Exception::class)
    fun ensureInitialized(context: Context) {
        val app = context.applicationContext
        val storage = app.getSharedPreferences("launcher", Context.MODE_PRIVATE)
        // 切到共享目录后「所有文件访问」被撤销（手动关闭/系统自动回收）：路径层按共享算、Profile 按私有算，
        // 预设写不进去，每次进库都失败。这里回落到应用专用目录并留一条提示，而不是卡在半切换状态。
        if (!FCLPath.usesPrivateStorage(app) && !FCLPath.hasSharedStoragePermission(app) &&
            storage.contains(FCLPath.PRIVATE_STORAGE)) {
            storage.edit().putBoolean(FCLPath.PRIVATE_STORAGE, true)
                .remove(FCLPath.PENDING_LIBRARY_SWITCH).commit()
            app.getSharedPreferences(MapleIntegration.PREFS, Context.MODE_PRIVATE).edit()
                .putString("last_storage_problem", "共享目录的文件访问权限已失效，已切回应用专用目录。原共享目录里的游戏和存档没有删除，重新授权后可在「设备检查」里切回。")
                .apply()
        }
        // 存储模式/权限可能在进程启动后改变，每次按当前状态重载
        FCLPath.loadPaths(app)
        Logging.start(Paths.get(FCLPath.LOG_DIR))
        RendererManager.init(app)
        JavaManager.init()
        try {
            MapleIntegration.installPresets(app)
        } catch (failure: java.io.IOException) {
            // 预设补装失败不应阻断进入游戏库
            Logging.LOG.log(java.util.logging.Level.WARNING, "Failed to install touch presets", failure)
        }
        Controllers.init()
        ConfigHolder.init()
        val privateMode = FCLPath.usesPrivateStorage(app)
        val canUseShared = FCLPath.hasSharedStoragePermission(app)
        if ((privateMode || canUseShared) && storage.getBoolean(FCLPath.PENDING_LIBRARY_SWITCH, false)) {
            Profiles.useStorageLibrary(privateMode)
            // Keep the requested library across another process death until its profile is on disk.
            ConfigHolder.flushNow()
            storage.edit().remove(FCLPath.PENDING_LIBRARY_SWITCH).commit()
        } else if (privateMode && !canUseShared) {
            Profiles.useStorageLibrary(true)
        }
        val roots = (ConfigHolder.config().configurations.values.map { it.gameDir } +
            listOf(File(FCLPath.PRIVATE_COMMON_DIR), File(FCLPath.SHARED_COMMON_DIR))).distinct()
        WorldImportCleanup.clean(File(FCLPath.CACHE_DIR), roots)
        MapleIntegration.apply(app)
        BackupStore.recoverLibraries(roots)
    }
}
