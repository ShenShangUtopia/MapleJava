package com.maplecraft

import android.content.ClipData
import android.content.ClipboardManager
import android.os.SystemClock
import com.tungsten.fcl.activity.MainActivity
import com.tungsten.fcl.setting.Profile
import com.tungsten.fclcore.task.Task
import com.tungsten.fclcore.task.TaskExecutor
import com.tungsten.fclcore.task.TaskListener
import com.tungsten.fclcore.util.Logging
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.logging.Level

/** First-play installation uses the same game files, sources and integrity checks as manual downloads. */
internal class QuickPlayInstall(private val activity: MainActivity) {
    companion object {
        const val RECOMMENDED = "1.21.1"
        private val installing = AtomicBoolean()
    }

    private var executor: TaskExecutor? = null
    private var dialog: MapleProgressDialog? = null

    fun start(profile: Profile, gameVersion: String = RECOMMENDED, complete: (String) -> Unit) {
        if (!installing.compareAndSet(false, true)) {
            android.widget.Toast.makeText(activity, "游戏正在下载或取消，请稍后重试。", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        val repository = profile.repository
        // Never overwrite a version folder left by an import, another launcher, or a failed install.
        val id = generateSequence(1) { it + 1 }
            .map { if (it == 1) gameVersion else "$gameVersion-$it" }
            .first { !repository.versionIdConflicts(it) && !repository.getVersionRoot(it).exists() }

        val screen = MapleProgressDialog(activity, "下载游戏",
            "正在下载原版 $gameVersion 和游戏文件。首次下载可能需要几分钟。") {
            dialog?.update("正在结束下载。已校验的共享文件下次可继续使用。")
            executor?.cancel()
        }
        dialog = screen
        screen.show()

        val reportedAssets = AtomicBoolean()
        val assetsStarted = AtomicLong()
        val completedAssets = AtomicInteger()
        val assetTotal = AtomicInteger()
        val lastUpdate = AtomicLong()
        try {
            val task = profile.getDependency().gameBuilder().name(id).gameVersion(gameVersion)
                .buildAsync().whenComplete { repository.refreshVersions() }
            executor = task.executor(object : TaskListener() {
                override fun onRunning(task: Task<*>) {
                    if ((task.inheritedStage == "fcl.install.assets" || task is com.tungsten.fclcore.download.game.GameAssetDownloadTask) && reportedAssets.compareAndSet(false, true)) {
                        activity.runOnUiThread {
                            if (screen.isShowing && executor?.isCancelled != true)
                                screen.update("正在下载并校验游戏资源。")
                        }
                    }
                }

                override fun onPropertiesUpdate(task: Task<*>) {
                    if (task is com.tungsten.fclcore.download.game.GameAssetDownloadTask) {
                        assetTotal.set(task.properties["total"] as? Int ?: 0)
                        assetsStarted.compareAndSet(0, SystemClock.elapsedRealtime())
                    } else if (task is Task<*>.CountTask && task.countStage == "fcl.install.assets") {
                        val done = completedAssets.incrementAndGet()
                        val total = assetTotal.get()
                        val now = SystemClock.elapsedRealtime()
                        val started = assetsStarted.get()
                        val previous = lastUpdate.get()
                        if (total <= 0 || started == 0L || now - previous < 750 ||
                            !lastUpdate.compareAndSet(previous, now)) return
                        val percent = (100L * done / total).toInt().coerceIn(0, 100)
                        val elapsed = now - started
                        val remaining = (elapsed * (total - done).coerceAtLeast(0) / done) / 1000
                        val estimate = when {
                            elapsed < 10_000 || remaining <= 0 -> ""
                            remaining < 60 -> "，预计还需约 $remaining 秒"
                            else -> "，预计还需约 " + ((remaining + 59) / 60) + " 分钟"
                        }
                        activity.runOnUiThread {
                            if (screen.isShowing && executor?.isCancelled != true) {
                                screen.setPercent(percent)
                                screen.update("游戏资源 $percent%（$done / $total 个）$estimate")
                            }
                        }
                    }
                }

                override fun onStop(success: Boolean, finished: TaskExecutor) {
                    installing.set(false)
                    activity.runOnUiThread {
                        if (executor !== finished) return@runOnUiThread
                        executor = null
                        dialog = null
                        screen.dismiss()
                        if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                        if (!finished.isCancelled && success && repository.hasVersion(id)) {
                            complete(id)
                        } else if (!finished.isCancelled) {
                            fail(finished.exception ?: IOException("下载完成后无法读取版本"), profile, gameVersion, complete)
                        }
                    }
                }
            }).also { it.start() }
        } catch (failure: Exception) {
            installing.set(false)
            dialog = null
            screen.dismiss()
            fail(failure, profile, gameVersion, complete)
        }
    }

    private fun fail(failure: Exception, profile: Profile, gameVersion: String, complete: (String) -> Unit) {
        Logging.LOG.log(Level.WARNING, "Recommended version installation failed", failure)
        val reason = if (activity.filesDir.usableSpace < 512L * 1024L * 1024L) {
            "可用空间不足，请腾出空间后重试。"
        } else {
            UiErrors.message(failure)
        }
        MapleVisuals.dialog(activity).setTitle("下载未完成")
            .setMessage(reason + "\n已校验的共享文件会继续使用。")
            .setPositiveButton("重试下载") { _, _ -> start(profile, gameVersion, complete) }
            .setNegativeButton("返回", null)
            .setNeutralButton("复制日志") { _, _ ->
                activity.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(
                    ClipData.newPlainText("游戏下载日志", Logging.filterForbiddenToken(failure.stackTraceToString()))
                )
            }.show()
    }

    fun close() {
        executor?.cancel()
        executor = null
        dialog?.dismiss()
        dialog = null
    }
}
