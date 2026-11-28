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
package com.tungsten.fcl.game

import android.content.Context
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CoroutineStart
import android.content.Intent
import android.os.Bundle
import android.view.View
import com.google.gson.GsonBuilder
import com.mio.JavaManager
import com.mio.data.Renderer
import com.mio.device.VulkanCheckManager
import com.mio.manager.RendererManager
import com.mio.minecraft.ModCheckException
import com.mio.minecraft.ModChecker
import com.mio.plugin.NativeLibPlugin
import com.mio.plugin.RendererPlugin
import com.mio.util.ParseUtil
import com.mio.util.loginStageText
import com.tungsten.fcl.FCLApp
import com.tungsten.fcl.R
import com.tungsten.fcl.activity.JVMActivity
import com.tungsten.fcl.activity.MainActivity
import com.tungsten.fcl.control.MenuType
import com.tungsten.fcl.setting.GameOption
import com.tungsten.fcl.setting.MenuSetting
import com.tungsten.fcl.setting.Profile
import com.tungsten.fcl.setting.VersionSetting
import com.tungsten.fcl.ui.TaskDialog
import com.tungsten.fcl.ui.UIManager
import com.tungsten.fcl.util.JnaNatives
import com.tungsten.fcl.util.TaskCancellationAction
import com.tungsten.fclauncher.bridge.FCLBridge
import com.tungsten.fclauncher.utils.FCLPath
import com.tungsten.fclcore.auth.Account
import com.tungsten.fclcore.auth.AuthInfo
import com.tungsten.fclcore.auth.AuthenticationException
import com.tungsten.fclcore.auth.CharacterDeletedException
import com.tungsten.fclcore.auth.CredentialExpiredException
import com.tungsten.fclcore.auth.authlibinjector.AuthlibInjectorDownloadException
import com.tungsten.fclcore.auth.microsoft.MicrosoftAccount
import com.tungsten.fclcore.download.DefaultDependencyManager
import com.tungsten.fclcore.download.LibraryAnalyzer
import com.tungsten.fclcore.download.MaintainTask
import com.tungsten.fclcore.download.game.GameAssetIndexDownloadTask
import com.tungsten.fclcore.download.game.GameVerificationFixTask
import com.tungsten.fclcore.download.game.LibraryDownloadException
import com.tungsten.fclcore.game.JavaVersion
import com.tungsten.fclcore.game.Version
import com.tungsten.fclcore.mod.LocalModFile
import com.tungsten.fclcore.mod.ModpackCompletionException
import com.tungsten.fclcore.mod.ModpackConfiguration
import com.tungsten.fclcore.task.DownloadException
import com.tungsten.fclcore.task.Task
import com.tungsten.fclcore.task.AsyncTaskExecutor
import com.tungsten.fclcore.util.DigestUtils
import com.tungsten.fclcore.util.LibFilter
import com.tungsten.fclcore.util.Logging.LOG
import com.tungsten.fclcore.util.StringUtils
import com.tungsten.fclcore.util.io.FileUtils
import com.tungsten.fclcore.util.io.ResponseCodeException
import com.tungsten.fclcore.util.versioning.GameVersionNumber
import com.tungsten.fclcore.util.versioning.VersionNumber
import com.tungsten.fcllibrary.component.dialog.FCLAlertDialog
import com.tungsten.fcllibrary.component.dialog.FCLDialog
import com.tungsten.fcllibrary.component.view.FCLButton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext
import org.lwjgl.glfw.CallbackBridge
import java.io.File
import java.io.IOException
import java.nio.file.AccessDeniedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.atomic.AtomicReference
import java.util.logging.Level
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 启动流程编排：以协程串联版本解析、mod 扫描、依赖补全、登录与启动前检查，
 * 替代原先的 Task 任务链；弹窗以任务列表形式展示各启动阶段并随协程推进打勾，
 * fclcore 子任务（依赖补全等）仍经 [runTracked] 接入 TaskExecutor 以复用进度展示。
 */
class LauncherHelper(
    private val context: Context,
    private val profile: Profile,
    private val account: Account,
    private val selectedVersion: String,
) {

    private val setting: VersionSetting = profile.getVersionSetting(selectedVersion)
    var simpleInterface = false
    private val launchingStepsPane by lazy {
        TaskDialog(context, TaskCancellationAction.NORMAL).apply {
            title = context.getString(R.string.version_launch)
        }
    }
    private val simpleProgress by lazy {
        com.maplecraft.MapleProgressDialog(context, "正在启动游戏", "准备 $selectedVersion…") {
            launchJob?.cancel()
            launchTicket?.let(JVMActivity::cancelUnstartedHandoff)
        }
    }

    private fun dismissLaunchProgress() {
        if (simpleInterface) simpleProgress.dismiss() else launchingStepsPane.dismiss()
    }
    private val ownerJob = (context as? LifecycleOwner)?.lifecycleScope?.coroutineContext?.get(Job)
    private val mainScope = CoroutineScope(Dispatchers.Main + SupervisorJob(ownerJob))
    private var scaleFactor = 1.0
    private var cursorOffset = 0.0
    private var launchJob: Job? = null
    private var launchTicket: String? = null
    var oneTimeServer: com.maplecraft.ServerAddress? = null
    var preferVerifiedVulkan: Boolean = false
    var preferCompatibleOpenGl: Boolean = false
    var recoveryMode: String? = null
    var recoveryAttempt: Int = 0
    private val graphicsBackend: String
        get() = when {
            recoveryMode == LaunchGraphicsRecovery.OPENGL || preferCompatibleOpenGl -> "opengl"
            recoveryMode == LaunchGraphicsRecovery.SYSTEM -> "vulkan"
            preferVerifiedVulkan && setting.graphicsBackend == "default" -> "vulkan"
            else -> setting.graphicsBackend
        }

    /** 启动阶段列表（与原任务链 withStagesHint 一致），驱动弹窗任务列表的阶段行展示 */
    private val checkDependencies = !setting.isNotCheckGame
    private val launchStages = buildList {
        add("launch.state.version")
        add("launch.state.mods")
        add("launch.state.java")
        if (checkDependencies) add("launch.state.dependencies")
        add("launch.state.logging_in")
        add("launch.state.waiting_launching")
    }
    private var currentStage: String? = null

    /** 确认框的按钮位置：默认 POSITIVE 取消启动、NEGATIVE 继续，调用方可通过文案与分支重定义（如 Java 检查中 POSITIVE 为自动选择） */
    private enum class Choice { POSITIVE, NEUTRAL, NEGATIVE }

    /** 登录异常弹窗的按钮选择 */
    private enum class LoginChoice { RETRY, SKIP_OFFLINE, CANCEL }

    fun launch() {
        if (launchJob?.isActive == true) return
        val ticket = JVMActivity.reserveLaunch(context) ?: return
        launchTicket = ticket
        LOG.info("Launching game version: $selectedVersion")
        val job = mainScope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
            try {
                launch0(ticket)
            } catch (_: CancellationException) {
                withContext(NonCancellable + Dispatchers.Main) { dismissLaunchProgress() }
            } catch (error: Throwable) {
                withContext(NonCancellable + Dispatchers.Main) {
                    if (!simpleInterface) currentStage?.let { launchingStepsPane.failStage(it) }
                    dismissLaunchProgress()
                    val activity = context as? android.app.Activity
                    if (activity == null || (!activity.isFinishing && !activity.isDestroyed)) {
                        showLaunchErrorMessage(error)
                    }
                }
            } finally {
                mainScope.cancel()
            }
        }
        launchJob = job
        job.invokeOnCompletion { JVMActivity.releasePreparation(ticket) }
        try {
            if (simpleInterface) {
                simpleProgress.show()
            } else {
                launchingStepsPane.show()
                launchingStepsPane.setStages(launchStages)
                launchingStepsPane.setCancel(TaskCancellationAction(Runnable { job.cancel() }))
            }
        } catch (failure: RuntimeException) {
            job.cancel()
            mainScope.cancel()
            throw failure
        }
        if (!job.start()) dismissLaunchProgress()
    }

    /** 进入下一启动阶段：上一真正进入的阶段打勾，当前阶段标记开始 */
    private fun enterStage(stage: String) {
        // 按 currentStage 而非列表固定前一项打勾，isNotCheckGame 跳过 dependencies 时不会错位
        if (simpleInterface) {
            val description = when (stage) {
                "launch.state.version" -> "正在读取游戏版本。"
                "launch.state.mods" -> "正在检查游戏内容。"
                "launch.state.java" -> "正在准备运行环境。"
                "launch.state.dependencies" -> "正在检查并补齐游戏文件。"
                "launch.state.logging_in" -> "正在准备玩家身份。"
                else -> "正在打开游戏。"
            }
            simpleProgress.update(description)
        } else {
            currentStage?.let { launchingStepsPane.succeedStage(it) }
            launchingStepsPane.beginStage(stage)
        }
        currentStage = stage
    }

    private suspend fun offerTouchController(repository: FCLGameRepository, version: Version) {
        val activity = context as? android.app.Activity ?: return
        val minecraftVersion = repository.getGameVersion(version).orElse(null) ?: return
        val analyzer = LibraryAnalyzer.analyze(version, minecraftVersion)
        val loader = when {
            analyzer.has(LibraryAnalyzer.LibraryType.QUILT) -> "quilt"
            analyzer.has(LibraryAnalyzer.LibraryType.FABRIC) -> "fabric"
            analyzer.has(LibraryAnalyzer.LibraryType.NEO_FORGE) -> "neoforge"
            analyzer.has(LibraryAnalyzer.LibraryType.FORGE) -> "forge"
            else -> return
        }
        try {
            // The normal scan follows the offer, so it sees the newly installed mod.
            com.maplecraft.touch.TouchControllerSetup.offerIfNeeded(
                activity, selectedVersion, minecraftVersion, loader,
                File(repository.getRunDirectory(selectedVersion), "mods"),
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            LOG.log(Level.WARNING, "Could not offer TouchController", failure)
        }
    }

    private suspend fun launch0(ticket: String) {
        val repository = profile.repository
        val dependencyManager = profile.getDependency()

        enterStage("launch.state.version")
        // 版本维护/解析较重，协程已在后台线程执行
        val versionRef = AtomicReference(
            MaintainTask.maintain(repository, repository.getResolvedVersion(selectedVersion))
        )

        enterStage("launch.state.mods")
        offerTouchController(repository, versionRef.get())
        coroutineContext.ensureActive()
        // 全量 mod 扫描一次，供 lwjgl3ify 补丁、modloader 与渲染器检查共用
        val scannedMods = scanMods(repository, selectedVersion)
        // 装有自实现 FPE 模拟的模组（Angelica/Actinium 等）时本次启动跳过 SFPEW 兼容层
        RendererPlugin.setFpeEmulatorModsPresent(scannedMods)
        // GTNH/lwjgl3ify 兼容：mods 目录存在 lwjgl3ify 时在内存中合并 RFB 启动清单（不落盘），以 RFB + Java17+ 启动
        Lwjgl3ifyPatcher.patchIfNeeded(repository, selectedVersion, scannedMods, versionRef)
        val gameVersion = repository.getGameVersion(versionRef.get())
        val integrityCheck = repository.unmarkVersionLaunchedAbnormally(selectedVersion)

        enterStage("launch.state.java")
        val javaVersion = checkGameState(versionRef.get())
        val version = LibFilter.filter(versionRef.get(), false)

        if (checkDependencies) {
            completeDependencies(dependencyManager, version, integrityCheck)
        }

        unpackBuiltinJars()

        if (gameVersion.isPresent) {
            runTracked(GameVerificationFixTask(dependencyManager, gameVersion.get(), version))
        }

        enterStage("launch.state.logging_in")
        val authInfo = logIn()

        enterStage("launch.state.waiting_launching")
        val fclBridge = prepareLaunch(repository, version, javaVersion, authInfo)

        runPreLaunchChecks(repository, fclBridge, scannedMods)
        startGame(repository, version, fclBridge, javaVersion, ticket)
    }

    /** 补全游戏文件与整合包依赖，任务接入弹窗任务列表复用进度展示 */
    private suspend fun completeDependencies(
        dependencyManager: DefaultDependencyManager,
        version: Version,
        integrityCheck: Boolean,
    ) {
        enterStage("launch.state.dependencies")
        // 游戏文件补全与整合包依赖补全（若存在）在同一执行器下并行，进度展示在弹窗任务列表
        val tasks = mutableListOf<Task<*>>(
            dependencyManager.checkGameCompletionAsync(version, integrityCheck)
        )
        try {
            val configuration: ModpackConfiguration<*> =
                ModpackHelper.readModpackConfiguration(
                    profile.repository.getModpackConfiguration(selectedVersion)
                )
            ModpackHelper.getProviderByType(configuration.type)?.let { provider ->
                // 用户已关闭整合包自动补全时不创建补全任务；否则探测将恢复的缺失文件，非空先弹窗确认
                if (setting.isNotRestoreModpack)
                    return@let
                val missing =
                    ModpackHelper.getMissingModpackFiles(profile.repository, selectedVersion, configuration)
                if (missing.isNotEmpty()) {
                    // 文件列表超 20 个折叠，避免弹窗过长
                    val names = if (missing.size > 20)
                        missing.take(20).joinToString("\n") + "\n..."
                    else
                        missing.joinToString("\n")
                    val proceed = when (awaitChoice(
                        context.getString(R.string.modpack_completion_confirm, names),
                        positiveText = context.getString(R.string.modpack_completion_skip),
                        negativeText = context.getString(R.string.modpack_completion_continue),
                        neutralText = context.getString(R.string.modpack_completion_disable),
                    )) {
                        Choice.NEGATIVE -> true
                        Choice.NEUTRAL -> {
                            setting.isNotRestoreModpack = true
                            false
                        }
                        Choice.POSITIVE -> false
                    }
                    if (!proceed)
                        return@let
                }
                // HMCL / MultiMC 整合包无补全任务，provider 返回 null 时不加入
                provider.createCompletionTask(dependencyManager, selectedVersion)?.let { tasks.add(it) }
            }
        } catch (_: IOException) {
        }
        runTracked(Task.allOf(*tasks.toTypedArray()))
    }

    /** 解包内置补丁 jar（MioLibPatcher / MioLaunchWrapper），失败仅记录警告不阻断启动 */
    private fun unpackBuiltinJars() {
        unpackJar("/assets/game/MioLibPatcher.jar", FCLPath.LIB_PATCHER_PATH, "MioLibFixer.jar")
        unpackJar(
            "/assets/game/MioLaunchWrapper.jar",
            FCLPath.MIO_LAUNCH_WRAPPER,
            "MioLaunchWrapper.jar"
        )
    }

    /** 读取菜单设置、装配 FCLGameLauncher 并拉起游戏进程，返回后续检查与界面配置所用的桥接实例 */
    private suspend fun prepareLaunch(
        repository: FCLGameRepository,
        version: Version,
        javaVersion: JavaVersion,
        authInfo: AuthInfo,
    ): FCLBridge {
        var menuSetting: MenuSetting? = null
        try {
            menuSetting = GsonBuilder().setPrettyPrinting().create()
                .fromJson(
                    FileUtils.readText(File(FCLPath.FILES_DIR + "/menu_setting.json")),
                    MenuSetting::class.java
                )
        } catch (_: Throwable) {
        }
        if (menuSetting != null) {
            scaleFactor = menuSetting.windowScale
            cursorOffset = menuSetting.cursorOffset
        } else {
            val longEdge = maxOf(com.mio.util.getScreenWidth(), com.mio.util.getScreenHeight())
            scaleFactor = if (longEdge >= 2200) 0.75 else 1.0
            cursorOffset = 0.0
        }
        // 强制分辨率已迁移到游戏内菜单（MenuSetting），启动前同步进静态配置
        FCLBridge.initForceResolution(menuSetting)
        val launchOptions =
            repository.getLaunchOptions(
                selectedVersion,
                javaVersion,
                profile.gameDir,
                scaleFactor,
                cursorOffset,
                oneTimeServer,
                if (recoveryMode == LaunchGraphicsRecovery.OPENGL || preferCompatibleOpenGl) Renderer.ID_MOBILEGLUES else null,
                recoveryMode != null,
            )
        coroutineContext.ensureActive()
        val launcher = FCLGameLauncher(context, repository, version, authInfo, launchOptions)

        var jnaVersion: String? = null
        var lwjglVersion: String? = null
        var lwjglMax: VersionNumber? = null
        for (library in version.libraries) {
            val name = library.name
            if (name.startsWith("net.java.dev.jna:jna:")) {
                jnaVersion = library.version
            } else if (name.startsWith("org.lwjgl.lwjgl:lwjgl:") || name.startsWith("org.lwjgl:lwjgl:")) {
                // 新旧 LWJGL 声明可能并存(如 lwj3ify 的 3.x 与基础版本的 2.x),取最高版本
                val current = VersionNumber.asVersion(library.version)
                if (lwjglMax == null || current > lwjglMax) {
                    lwjglMax = current
                    lwjglVersion = library.version
                }
            }
        }
        jnaVersion?.let {
            launcher.setJnaVersion(it)
            // assets 未携带的 JNA 版本现场补齐 natives（assets 复制或 Maven Central 下载），
            // 否则 jna.boot.library.path 落空后 JNA 会从 MC jar 抽取 glibc 链接的 so 导致启动崩溃
            JnaNatives.ensureNativeLibrary(context, it)
        }
        lwjglVersion?.let(launcher::setLwjglVersion)

        return launcher.launch()
    }

    /** 启动前检查：路径合法性、渲染器与原生插件版本、modloader 及模组兼容性，并记录启动状态 */
    private suspend fun runPreLaunchChecks(
        repository: FCLGameRepository,
        fclBridge: FCLBridge,
        scannedMods: List<LocalModFile>?,
    ) {
        checkPathValid(repository)
        val renderer = RendererManager.getRenderer(
            if (recoveryMode == LaunchGraphicsRecovery.OPENGL || preferCompatibleOpenGl) Renderer.ID_MOBILEGLUES
            else profile.getEffectiveRendererOverride(selectedVersion) ?: setting.renderer
        )
        fclBridge.renderer = renderer.name
        val gameVersion = repository.getGameVersion(selectedVersion).orElse("")
        if (graphicsBackend != "vulkan") {
            val gles = context.getSystemService(android.app.ActivityManager::class.java)
                ?.deviceConfigurationInfo?.reqGlEsVersion ?: 0
            if (gles in 1 until 0x30000 &&
                (renderer.id == Renderer.ID_NGGL4ES || renderer.id == Renderer.ID_MOBILEGLUES)
            ) throw UnsupportedGlesException()
            checkRenderer(renderer, gameVersion, scannedMods)
        }
        checkNativeLibPlugin(gameVersion)
        if (!setting.isNotCheckMod) {
            checkModLoader(repository, scannedMods)
        }
        checkMod(fclBridge, gameVersion, scannedMods)

        val gameOption = GameOption(repository.getRunDirectory(selectedVersion).absolutePath)
        gameOption.set("preferredGraphicsBackend", graphicsBackend)
        if (gameOption.get("maxFps") == null) gameOption.set("maxFps", "60")
        if (gameOption.get("renderDistance") == null) gameOption.set("renderDistance", "6")
        if (gameOption.get("simulationDistance") == null) gameOption.set("simulationDistance", "5")
        gameOption.set("startedCleanly", "true")
        gameOption.save()
    }

    /** 切回主线程拉起 JVMActivity，并把桥接配置与控制器设置交给游戏进程 */
    private suspend fun startGame(
        repository: FCLGameRepository,
        version: Version,
        fclBridge: FCLBridge,
        javaVersion: JavaVersion,
        ticket: String,
    ) {
        withContext(Dispatchers.Main) {
            coroutineContext.ensureActive()
            val activity = context as? android.app.Activity
            if (activity?.isFinishing == true || activity?.isDestroyed == true) throw CancellationException()
            CallbackBridge.nativeSetUseInputStackQueue(version.arguments.isPresent)
            val intent = Intent(context, JVMActivity::class.java)
            fclBridge.scaleFactor = scaleFactor
            fclBridge.controller = setting.controller
            fclBridge.gameDir = repository.getRunDirectory(selectedVersion).absolutePath
            fclBridge.java = javaVersion.getVersion().toString()
            val bundle = Bundle()
            bundle.putString("controller", setting.controller)
            bundle.putString("TERRACOTTA_PLAYER", account.username)
            if (oneTimeServer == null && setting.serverIp.isBlank() &&
                (setting.graphicsBackend == "default" || recoveryMode != null) &&
                VulkanCheckManager.hasVulkanBackend(repository.getGameVersion(version).orElse(null))) {
                bundle.putString(LaunchGraphicsRecovery.VERSION, selectedVersion)
                bundle.putString(LaunchGraphicsRecovery.DIRECTORY, profile.gameDir.absolutePath)
                bundle.putString(LaunchGraphicsRecovery.MODE, recoveryMode)
                bundle.putInt(LaunchGraphicsRecovery.ATTEMPT, recoveryAttempt)
            }
            intent.putExtras(bundle)
            val graphics = if (graphicsBackend == "vulkan") "Vulkan" else fclBridge.renderer
            val fallback = if (preferCompatibleOpenGl) "已自动使用兼容画面模式"
                else com.mio.device.VulkanCheckManager.driverNotice
            val configuration = "画面：$graphics，运行环境：Java ${javaVersion.getVersion()}"
            LOG.info("Launch configuration: $configuration $fallback")
            val feedback = if (simpleInterface) fallback
                else if (fallback.isEmpty()) configuration else "$configuration\n$fallback"
            if (feedback.isNotEmpty()) android.widget.Toast.makeText(context, feedback, android.widget.Toast.LENGTH_LONG).show()
            LOG.log(Level.INFO, "Start JVMActivity!")
            // Close the cancellable page on the UI thread in the same turn as the handoff.
            // A cancel already received on this thread must win before we enter the game.
            coroutineContext.ensureActive()
            if (!simpleInterface) currentStage?.let { launchingStepsPane.succeedStage(it) }
            dismissLaunchProgress()
            JVMActivity.startReserved(context, intent, ticket, fclBridge, MenuType.GAME)
            if (context.getSharedPreferences("launcher", Context.MODE_PRIVATE)
                    .getBoolean("autoExitLauncher", false)
            ) {
                FCLApp.getActivity()?.finish()
            }
        }
    }

    /**
     * 在独立 TaskExecutor 中执行 fclcore 任务（依赖补全、资源修复等），协程挂起至完成；
     * 执行器接入弹窗既有的阶段列表以复用下载进度展示，协程取消会级联取消任务
     */
    private suspend fun runTracked(task: Task<*>) = withContext(Dispatchers.Main) {
        val executor = AsyncTaskExecutor(task)
        if (!simpleInterface) launchingStepsPane.setExecutor(executor, false)
        executor.executeLaunchTask()
    }

    /** 弹出不可关闭的确认框并挂起等待选择，默认 positive 为取消启动 */
    private suspend fun awaitChoice(
        message: String,
        positiveText: String = context.getString(R.string.button_cancel),
        negativeText: String = context.getString(R.string.mod_check_continue),
        neutralText: String? = null,
    ): Choice = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            // 弹窗按钮与协程取消可能竞争，已完成时不再重复 resume
            fun choose(choice: Choice) {
                if (cont.isActive) cont.resume(choice)
            }

            if (simpleInterface) {
                val builder = com.maplecraft.MapleVisuals.dialog(context).setCancelable(false)
                    .setMessage(message)
                    .setPositiveButton(positiveText) { _, _ -> choose(Choice.POSITIVE) }
                    .setNegativeButton(negativeText) { _, _ -> choose(Choice.NEGATIVE) }
                if (neutralText != null) builder.setNeutralButton(neutralText) { _, _ -> choose(Choice.NEUTRAL) }
                val dialog = builder.create()
                cont.invokeOnCancellation { dialog.dismiss() }
                dialog.show()
                return@suspendCancellableCoroutine
            }
            val builder = FCLAlertDialog.Builder(context)
            builder.setCancelable(false)
            builder.setMessage(message)
            builder.setPositiveButton(positiveText) { choose(Choice.POSITIVE) }
            builder.setNegativeButton(negativeText) { choose(Choice.NEGATIVE) }
            if (neutralText != null) builder.setNeutralButton(neutralText) { choose(Choice.NEUTRAL) }
            val dialog = builder.create()
            // 启动协程被取消（如任务弹窗点取消）时一并收掉停留屏幕上的检查弹窗
            cont.invokeOnCancellation { dialog.dismiss() }
            dialog.show()
        }
    }

    private suspend fun checkPathValid(repository: FCLGameRepository) {
        try {
            val path = repository.getVersionJar(selectedVersion).absolutePath
            if (!ParseUtil.isValidCharacters(path)) {
                if (awaitChoice(
                        context.getString(
                            R.string.message_check_path_valid,
                            path
                        )
                    ) == Choice.POSITIVE
                )
                    throw CancellationException()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // 检查失败时按路径有效处理，不阻断启动
        }
    }

    /** 全量扫描 mod 列表，失败返回 null（调用方按需回退） */
    private fun scanMods(repository: FCLGameRepository, versionId: String): List<LocalModFile>? =
        try {
            repository.getModManager(versionId).mods
        } catch (e: Exception) {
            LOG.log(Level.WARNING, "Failed to scan mods before launch", e)
            null
        }

    private suspend fun checkRenderer(
        renderer: Renderer,
        version: String,
        mods: List<LocalModFile>?
    ) {
        if (Lwjgl3ifyPatcher.shouldSkipRendererCheck(mods)) {
            LOG.log(Level.INFO, "Angelica + lwjgl3ify detected, skip renderer version warning")
            return
        }
        try {
            if (version.isNotEmpty()) {
                // SFPEW 兼容层启用时补齐固定管线能力，旧版 MC 可正常运行，跳过 min 下界判定；
                // max 上界保留——层不扩展渲染器自身的现代 GL 上限
                val sfpewLayer = RendererPlugin.isSfpewLayerEnabled(renderer)
                if (renderer.minMCver.isNotEmpty() && !sfpewLayer && GameVersionNumber.compare(
                        version,
                        renderer.minMCver
                    ) < 0
                ) {
                    if (awaitChoice(
                            context.getString(
                                R.string.message_check_renderer,
                                renderer.name
                            )
                        ) == Choice.POSITIVE
                    )
                        throw CancellationException()
                }
                if (renderer.maxMCver.isNotEmpty() && GameVersionNumber.compare(
                        version,
                        renderer.maxMCver
                    ) > 0
                ) {
                    if (awaitChoice(
                            context.getString(
                                R.string.message_check_renderer,
                                renderer.name
                            )
                        ) == Choice.POSITIVE
                    )
                        throw CancellationException()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            LOG.log(Level.WARNING, "checkRenderer() failed", e)
        }
    }

    private suspend fun checkNativeLibPlugin(version: String) {
        try {
            val unsupportedPlugins = NativeLibPlugin.pluginList
                .filter { plugin ->
                    (plugin.minMCVer.isNotEmpty() && GameVersionNumber.compare(
                        version,
                        plugin.minMCVer
                    ) < 0)
                            || (plugin.maxMCVer.isNotEmpty() && GameVersionNumber.compare(
                        version,
                        plugin.maxMCVer
                    ) > 0)
                }.map { it.appName }
            if (unsupportedPlugins.isNotEmpty()) {
                val fullString = unsupportedPlugins.joinToString(", ")
                if (awaitChoice(
                        context.getString(
                            R.string.message_check_plugin,
                            fullString
                        )
                    ) == Choice.POSITIVE
                )
                    throw CancellationException()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            LOG.log(Level.WARNING, "checkNativeLibPlugin() failed", e)
        }
    }

    private suspend fun checkModLoader(
        repository: FCLGameRepository,
        mods: List<LocalModFile>?
    ) {
        try {
            val modded =
                LibraryAnalyzer.isModded(repository, repository.getVersion(selectedVersion))
            if (!mods.isNullOrEmpty() && !modded) {
                when (awaitChoice(
                    context.getString(R.string.message_check_has_modloader),
                    neutralText = context.getString(R.string.button_install)
                )) {
                    Choice.NEGATIVE -> {}
                    Choice.NEUTRAL -> {
                        // 跳转版本管理页的“游戏”标签页（索引 2）引导安装 modloader，随后取消本次启动。
                        // awaitChoice 自身在主线程执行，但返回后恢复在调用方上下文（IO），界面操作须显式切回；
                        // 跳转失败同样取消启动，避免退化成用户未选择的“继续启动”
                        withContext(Dispatchers.Main) {
                            runCatching {
                                MainActivity.getInstance().binding.manage.isSelected = true
                                val tabLayout = UIManager.instance.manageUI.tabLayout
                                tabLayout.selectTab(tabLayout.getTabAt(2))
                            }.onFailure {
                                LOG.log(Level.WARNING, "Unable to open mod loader install page", it)
                            }
                        }
                        throw CancellationException()
                    }

                    Choice.POSITIVE -> throw CancellationException()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            LOG.log(Level.WARNING, "checkModLoader() failed", e)
        }
    }

    private suspend fun checkMod(bridge: FCLBridge, version: String, mods: List<LocalModFile>?) {
        try {
            // 启动链扫描失败时回退为按当前选中版本自行获取（getModManager 每次返回新实例，此处为全量重扫）
            val modList = mods ?: profile.repository.getModManager(selectedVersion).mods
            val modCheckerInfo = StringBuilder()
            val modSummary = StringBuilder()
            val modChecker = ModChecker(context, version)
            var count = 0
            val flagged = ArrayList<LocalModFile>()
            for (mod in modList) {
                if (!mod.isActive) {
                    continue
                }
                modSummary.append(mod.fileName).append(" | ")
                    .append(mod.id).append(" | ")
                    .append(mod.version).append(" | ")
                    .append(mod.modLoaderType).append('\n')
                try {
                    modChecker.check(bridge, mod)
                } catch (e: ModCheckException) {
                    count++
                    flagged.add(mod)
                    modCheckerInfo.append(count).append('.').append(e.reason).append("\n\n")
                }
            }
            bridge.modSummary = modSummary.toString()
            if (!setting.isNotCheckMod && modCheckerInfo.toString().trim().isNotEmpty()) {
                // 新手装电脑整合包（如 Fabulously Optimized 自带 Ixeris）第一次启动就会卡在这里：
                // 只有「取消 / 无视风险」两个选择都不对，补一个最常用的「停用后启动」（改名为 .disabled，可在模组管理里恢复）
                modCheckerInfo.append("可以先停用这些模组再启动，之后能在模组管理里重新启用。")
                when (awaitChoice(modCheckerInfo.toString(), neutralText = "停用这些模组后启动")) {
                    Choice.POSITIVE -> throw CancellationException()
                    Choice.NEUTRAL -> {
                        for (mod in flagged) {
                            mod.setActive(false)
                            if (mod.isActive) LOG.warning("Failed to disable mod " + mod.fileName)
                        }
                        bridge.modSummary = modList.filter { it.isActive }.joinToString("") {
                            it.fileName + " | " + it.id + " | " + it.version + " | " + it.modLoaderType + "\n"
                        }
                    }
                    Choice.NEGATIVE -> {}
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            LOG.log(Level.WARNING, "CheckMod() failed", e)
        }
    }

    private suspend fun checkGameState(version: Version): JavaVersion {
        val analyzer = LibraryAnalyzer.analyze(version, null)
        val isCleanroom = analyzer.has(LibraryAnalyzer.LibraryType.CLEANROOM)
        val cleanroomVersion: VersionNumber? = if (isCleanroom) {
            analyzer.getVersion(LibraryAnalyzer.LibraryType.CLEANROOM)
                .map { s -> VersionNumber.asVersion(StringUtils.removeSuffix(s, "-alpha")) }
                .orElse(null)
        } else null

        fun suggestedJavaVersion(): JavaVersion =
            if (isCleanroom) {
                if (cleanroomVersion != null && cleanroomVersion >= "0.5.0")
                    JavaManager.getSuitableJavaVersion(25)
                else
                    JavaManager.getJavaFromVersionName("jre21")
            } else if (version.javaVersion?.majorVersion != null) {
                JavaManager.getSuitableJavaVersion(version)
            } else {
                val identifier = profile.repository.getGameVersion(version).orElse("")
                val javaMajor = when {
                    identifier.isBlank() -> 8
                    GameVersionNumber.compare(identifier, "26.1") >= 0 -> 25
                    GameVersionNumber.compare(identifier, "1.20.5") >= 0 -> 21
                    GameVersionNumber.compare(identifier, "1.18") >= 0 -> 17
                    GameVersionNumber.compare(identifier, "1.17") >= 0 -> 16
                    else -> 8
                }
                JavaManager.getSuitableJavaVersion(javaMajor)
            }

        // JavaManager 维护的 Java 列表需在主线程读取；Java 名取入口快照，选定与后续检查使用同一值
        return withContext(Dispatchers.Main) {
            val javaName = setting.java
            val javaVersion =
                if (javaName == "Auto") suggestedJavaVersion()
                else JavaManager.getJavaFromVersionName(javaName)
            if (setting.isNotCheckJVM) return@withContext javaVersion

            val suggested = suggestedJavaVersion()
            if (suggested.getVersion() != -1 &&
                (javaName == "Auto" || javaVersion.getVersion() == suggested.getVersion())
            ) {
                return@withContext if (javaName == "Auto") suggested else javaVersion
            }

            // 当前 Java 不匹配：让用户选择自动切换 / 继续使用 / 不再检查
            when (awaitChoice(
                context.getString(R.string.launch_error_java),
                positiveText = context.getString(R.string.launch_error_java_auto),
                negativeText = context.getString(R.string.launch_error_java_continue),
                neutralText = context.getString(R.string.launch_error_java_continue_disable)
            )) {
                Choice.POSITIVE -> {
                    // “自动选择”：切回 Auto 并采用建议版本
                    setting.java = JavaVersion.JAVA_AUTO.name
                    if (suggested == JavaManager.NO_JAVA_FOUND)
                        throw IllegalArgumentException("Failed to find a suitable Java!")
                    suggested
                }

                Choice.NEUTRAL -> {
                    setting.isNotCheckJVM = true
                    javaVersion
                }

                Choice.NEGATIVE -> javaVersion
            }
        }
    }

    /**
     * 登录账户；微软账户登录期间将认证阶段文字实时写入启动弹窗日志区
     */
    private suspend fun logIn(): AuthInfo {
        val withProgress = account is MicrosoftAccount
        if (withProgress) {
            // 进度回调在后台登录线程触发，需切回主线程写弹窗日志
            account.setProgressCallback { stage ->
                mainScope.launch {
                    val message = loginStageText(context, stage)
                    if (simpleInterface) simpleProgress.update(message) else launchingStepsPane.appendLog(message)
                }
            }
        }
        try {
            while (true) {
                try {
                    return account.logIn()
                } catch (e: CredentialExpiredException) {
                    LOG.log(Level.INFO, "Credential has expired", e)
                    // 凭证过期：跳过则离线进入，确认则取消启动
                    if (awaitLoginChoice { callback ->
                            TipReLoginLoginDialog(
                                context,
                                callback
                            )
                        } == LoginChoice.CANCEL)
                        throw CancellationException()
                    return account.playOffline()
                } catch (e: AuthenticationException) {
                    LOG.log(Level.WARNING, "Authentication failed, try skipping refresh", e)
                    when (awaitLoginChoice { callback -> SkipLoginDialog(context, callback) }) {
                        LoginChoice.RETRY -> {} // 继续循环重试登录
                        LoginChoice.SKIP_OFFLINE -> return account.playOffline()
                        LoginChoice.CANCEL -> throw CancellationException()
                    }
                }
            }
        } finally {
            if (withProgress) {
                account.setProgressCallback(null)
            }
        }
    }

    /** 弹出登录异常处理弹窗并挂起等待选择 */
    private suspend fun awaitLoginChoice(create: ((LoginChoice) -> Unit) -> FCLDialog): LoginChoice =
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                val dialog = create { choice -> if (cont.isActive) cont.resume(choice) }
                // 启动协程被取消（如任务弹窗点取消）时一并收掉停留屏幕上的登录弹窗
                cont.invokeOnCancellation { dialog.dismiss() }
                dialog.show()
            }
        }

    /** 解包内置补丁 jar 到目标路径，本地文件与包内 .sha1 记录一致时跳过，失败仅记录警告不阻断启动 */
    private fun unpackJar(resourcePath: String, targetPath: String, logName: String) {
        try {
            if (isBuiltinJarUpToDate(resourcePath, targetPath)) return
            LauncherHelper::class.java.getResourceAsStream(resourcePath).use { input ->
                Files.copy(input, File(targetPath).toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (e: IOException) {
            LOG.log(Level.WARNING, "Unable to unpack $logName", e)
        }
    }

    /** 本地 jar 已存在且 SHA-1 与安装包内同名 .sha1 记录一致时视为无需更新（.sha1 缺失则回退为总是解包） */
    private fun isBuiltinJarUpToDate(resourcePath: String, targetPath: String): Boolean {
        val expectedSha1 = LauncherHelper::class.java.getResourceAsStream("$resourcePath.sha1")
            ?.use { it.readBytes().decodeToString() }
            ?.trim()
            ?: return false
        val target = File(targetPath)
        return target.isFile && DigestUtils.digestToString("SHA-1", target.toPath()) == expectedSha1
    }

    private class UnsupportedGlesException : RuntimeException("OpenGL ES 3.0 is required")

    private fun showLaunchErrorMessage(error: Throwable) {
        LOG.log(Level.WARNING, "Game launch failed", error)
        val message = when (error) {
            is UnsupportedGlesException -> "所选画面模式需要 OpenGL ES 3.0。请选择较早的游戏版本，或切换画面模式。"
            is OutOfMemoryError -> "手机可用内存不足。退出占用内存较多的应用，再重新启动游戏。"
            is AccessDeniedException, is SecurityException -> "启动器读不到游戏文件。请在系统设置里检查枫叶 Java 的文件访问权限。"
            is ModCheckException -> error.reason
            is ModpackCompletionException -> "有整合包文件无法补全。请检查网络或重试下载整合包文件。"
            is LibraryDownloadException, is DownloadException, is ResponseCodeException,
            is java.net.SocketTimeoutException, is java.net.UnknownHostException ->
                "游戏文件下载失败。检查网络后重试，已校验的文件会保留。"
            is GameAssetIndexDownloadTask.GameAssetIndexMalformedException ->
                context.getString(R.string.assets_index_malformed)
            is AuthlibInjectorDownloadException -> context.getString(R.string.account_failed_injector_download_failure)
            is CharacterDeletedException -> context.getString(R.string.account_failed_character_deleted)
            is IllegalArgumentException -> "运行环境或启动参数与游戏版本不匹配。请在游戏设置里把 Java 版本改成自动选择后重试。"
            else -> "游戏准备未完成。可重试，或复制诊断详情反馈。"
        }
        val dialog = com.maplecraft.MapleVisuals.dialog(context)
            .setTitle("无法启动游戏")
            .setMessage(message)
            .setNegativeButton("返回", null)
            .setNeutralButton("查看详情") { _, _ -> showLaunchDiagnostics(error) }
        val activity = context as? com.tungsten.fcl.activity.MainActivity
        if (error is AccessDeniedException || error is SecurityException) {
            dialog.setPositiveButton("打开应用权限") { _, _ ->
                context.startActivity(android.content.Intent(
                    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.fromParts("package", context.packageName, null)))
            }
        } else if (error is UnsupportedGlesException && activity != null) {
            dialog.setPositiveButton("选择游戏版本") { _, _ ->
                activity.openVersionSelection()
            }
        } else if (activity != null) {
            dialog.setPositiveButton("重新启动游戏") { _, _ ->
                activity.retryGameLaunch(selectedVersion, oneTimeServer)
            }
        }
        dialog.show()
    }

    private fun showLaunchDiagnostics(error: Throwable) {
        val selectedRenderer = profile.getEffectiveRendererOverride(selectedVersion) ?: setting.renderer
        val diagnosis = "设备：${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}\n" +
            "Android ${android.os.Build.VERSION.RELEASE} · 枫叶 Java ${context.getString(R.string.app_version)}\n" +
            "游戏：$selectedVersion · 画面：$graphicsBackend/$selectedRenderer\n\n" +
            com.tungsten.fclcore.util.Logging.filterForbiddenToken(StringUtils.getStackTrace(error)).take(32_768)
        com.maplecraft.MapleVisuals.dialog(context).setTitle("启动详情").setMessage(diagnosis)
            .setNeutralButton("复制日志") { _, _ ->
                context.getSystemService(android.content.ClipboardManager::class.java)
                    ?.setPrimaryClip(android.content.ClipData.newPlainText("枫叶 Java 启动日志", diagnosis))
            }
            .setPositiveButton("分享日志") { _, _ ->
                val share = android.content.Intent(android.content.Intent.ACTION_SEND)
                    .setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, diagnosis)
                context.startActivity(android.content.Intent.createChooser(share, "分享启动日志"))
            }
            .setNegativeButton("返回", null).show()
    }

    /** 认证失败弹窗：重试登录 / 跳过离线进入 / 取消启动 */
    private class SkipLoginDialog(
        context: Context,
        private val onChoice: (LoginChoice) -> Unit,
    ) : FCLDialog(context), View.OnClickListener {

        private val retry: FCLButton
        private val skip: FCLButton
        private val cancel: FCLButton

        init {
            setContentView(R.layout.dialog_skip_login)
            setCancelable(false)
            retry = findViewById(R.id.retry)!!
            skip = findViewById(R.id.skip)!!
            cancel = findViewById(R.id.cancel)!!
            retry.setOnClickListener(this)
            skip.setOnClickListener(this)
            cancel.setOnClickListener(this)
        }

        override fun onClick(view: View) {
            when (view) {
                retry -> onChoice(LoginChoice.RETRY)
                skip -> onChoice(LoginChoice.SKIP_OFFLINE)
                cancel -> onChoice(LoginChoice.CANCEL)
            }
            dismiss()
        }
    }

    /** 凭证过期弹窗：跳过离线进入 / 取消启动 */
    private class TipReLoginLoginDialog(
        context: Context,
        private val onChoice: (LoginChoice) -> Unit,
    ) : FCLDialog(context), View.OnClickListener {

        private val skip: FCLButton
        private val ok: FCLButton

        init {
            setContentView(R.layout.dialog_tip_relogin)
            setCancelable(false)
            skip = findViewById(R.id.skip)!!
            ok = findViewById(R.id.ok)!!
            skip.setOnClickListener(this)
            ok.setOnClickListener(this)
        }

        override fun onClick(view: View) {
            when (view) {
                skip -> onChoice(LoginChoice.SKIP_OFFLINE)
                ok -> onChoice(LoginChoice.CANCEL)
            }
            dismiss()
        }
    }
}
