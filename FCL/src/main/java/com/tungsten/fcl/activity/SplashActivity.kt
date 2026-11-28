package com.tungsten.fcl.activity

import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive

import android.Manifest.permission
import android.annotation.SuppressLint
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.app.ActivityCompat
import androidx.core.app.ActivityOptionsCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.ViewModelProvider
import com.maplecraft.FriendJoinRequest
import com.mio.JavaManager
import com.mio.manager.RendererManager
import com.mio.util.ImageUtil
import com.mio.util.getFileName
import com.mio.util.getSystemDnsServerAddresses
import com.tungsten.fcl.R
import com.tungsten.fcl.databinding.ActivitySplashBinding
import com.tungsten.fcl.fragment.EulaFragment
import com.tungsten.fcl.fragment.RuntimeFragment
import com.tungsten.fcl.setting.ConfigHolder
import com.tungsten.fcl.setting.Controllers
import com.tungsten.fcl.util.LegalAgreement
import com.tungsten.fcl.util.BundledRuntime
import com.tungsten.fclauncher.utils.FCLPath
import com.tungsten.fclcore.util.Logging
import com.tungsten.fclcore.util.io.FileUtils
import com.tungsten.fcllibrary.component.FCLActivity
import com.tungsten.fcllibrary.component.dialog.FCLAlertDialog
import com.tungsten.fcllibrary.component.theme.ThemeEngine
import com.tungsten.fcllibrary.util.LocaleUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.file.Paths
import java.util.Locale
import java.util.logging.Level

@SuppressLint("CustomSplashScreen")
class SplashActivity : FCLActivity() {
    private val importSession = com.maplecraft.ImportSession()
    private val friendPreparation by lazy { ViewModelProvider(this)[FriendJoinRequest.Preparation::class.java] }

    override fun onDestroy() {
        importSession.close()
        super.onDestroy()
    }

    var lwjgl: Boolean = false
    var cacio: Boolean = false
    var cacio17: Boolean = false
    var java8: Boolean = false
    var java17: Boolean = false
    var java21: Boolean = false
    var java25: Boolean = false
    var jna: Boolean = false
    lateinit var binding: ActivitySplashBinding
    private lateinit var sharedPreferences: SharedPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        if (intent.getBooleanExtra(com.maplecraft.MapleHomeActivity.EXTRA_PLAY, false) &&
            !com.maplecraft.MaplePlayRequest.isPending(intent.getStringExtra(com.maplecraft.MaplePlayRequest.EXTRA_TOKEN))) {
            startActivity(Intent(this, com.maplecraft.MapleHomeActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            finish()
            return
        }
        val maplePage = intent.getBooleanExtra(com.maplecraft.MapleHomeActivity.EXTRA_PLAY, false) ||
            intent.getStringExtra("maple_simple_page") != null
        requestedOrientation = if (maplePage) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        FriendJoinRequest.tokenFrom(intent)?.let { friendPreparation.claim(it) }
        binding = ActivitySplashBinding.inflate(layoutInflater)
        sharedPreferences = getSharedPreferences("launcher", MODE_PRIVATE)
        setContentView(binding.root)
        binding.launchPanel.background = com.maplecraft.MapleVisuals.backdrop(this)
        ImageUtil.loadInto(
            binding.background, ThemeEngine.getInstance().getTheme().getBackground(this)
        )
        // 启动流程第一步：确认用户协议与隐私政策。同意前不申请权限、不联网
        if (LegalAgreement.isAccepted(this)) {
            if (savedInstanceState == null) com.maplecraft.MapleVisuals.reveal(binding.launchPanel)
            showStorageNotice()
        } else {
            binding.launchPanel.visibility = android.view.View.GONE
            supportFragmentManager.beginTransaction()
                .setCustomAnimations(R.anim.frag_start_anim, R.anim.frag_stop_anim)
                .replace(R.id.fragment, EulaFragment::class.java, null)
                .commitAllowingStateLoss()
        }
    }

    /** 确认页点击同意后由 EulaFragment 回调：移除确认页，继续权限申请与初始化 */
    fun onLegalAgreementAccepted() {
        supportFragmentManager.findFragmentById(R.id.fragment)?.let {
            supportFragmentManager.beginTransaction().remove(it).commitAllowingStateLoss()
        }
        binding.launchPanel.visibility = android.view.View.VISIBLE
        showStorageNotice()
    }

    /** 存储权限说明（仅首次）→ 权限检查 → 初始化 */
    private fun showStorageNotice() {
        if (sharedPreferences.getBoolean("isAgree", false) ||
            FCLPath.usesPrivateStorage(this) || isNewLibrary()) {
            checkPermission()
        } else {
            com.maplecraft.MapleVisuals.dialog(this)
                .setTitle("游戏文件存储")
                .setMessage(R.string.splash_agreement)
                .setPositiveButton("继续") { _, _ ->
                    sharedPreferences.edit { putBoolean("isAgree", true) }
                    checkPermission()
                }
                .setNegativeButton("返回首页") { _, _ -> finish() }
                .setCancelable(false).show()
        }
    }

    private fun isNewLibrary() = !File(filesDir, "config.json").exists()

    private fun checkPermission() {
        if (FCLPath.hasSharedStoragePermission(this) || FCLPath.usesPrivateStorage(this)) {
            init()
            return
        }
        if (isNewLibrary()) {
            sharedPreferences.edit(commit = true) { putBoolean(FCLPath.PRIVATE_STORAGE, true) }
            init()
            return
        }
        val instruction = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            "你的游戏在共享目录。打开系统设置，开启「允许访问所有文件」，再返回枫叶 Java。"
        } else {
            "你的游戏在共享目录。请允许「存储」权限，再继续。"
        }
        com.maplecraft.MapleVisuals.dialog(this)
            .setTitle("访问已有游戏")
            .setMessage(instruction)
            .setPositiveButton("打开系统设置") { _, _ -> requestPermission() }
            .setNeutralButton("使用应用专用目录") { _, _ ->
                sharedPreferences.edit(commit = true) { putBoolean(FCLPath.PRIVATE_STORAGE, true) }
                init()
            }
            .setNegativeButton("返回首页") { _, _ -> finish() }
            .setCancelable(false).show()
    }

    private fun init() {
        showStartupStage(R.string.maple_start_files)
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    FCLPath.loadPaths(this@SplashActivity)
                    Logging.start(Paths.get(FCLPath.LOG_DIR))
                    initState()
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Logging.LOG.log(Level.WARNING, "Failed to check launcher storage", failure)
                if (isFinishing || isDestroyed) return@launch
                showStartupStage(R.string.maple_start_failed, busy = false)
                com.maplecraft.MapleVisuals.dialog(this@SplashActivity)
                    .setTitle(R.string.maple_start_failed)
                    .setMessage(R.string.maple_start_files_error)
                    .setPositiveButton(R.string.maple_start_retry) { _, _ -> checkPermission() }
                    .setNegativeButton(R.string.maple_start_return) { _, _ -> finish() }
                    .setCancelable(false)
                    .show()
                return@launch
            }
            if (lwjgl && cacio && cacio17 && java8 && java17 && java21 && java25 && jna) {
                enterLauncher()
            } else {
                start()
            }
        }
    }

    private fun showStartupStage(message: Int, busy: Boolean = true) {
        binding.launchPanel.visibility = android.view.View.VISIBLE
        binding.launchStatus.setText(message)
        binding.launchMeter.visibility = if (busy) android.view.View.VISIBLE else android.view.View.INVISIBLE
    }

    fun start() {
        binding.launchPanel.visibility = android.view.View.GONE
        // init 协程可能在 Activity 转后台（onSaveInstanceState 之后）才恢复，Splash 流程无需保留事务状态，允许状态丢失。
        // 用户协议与隐私政策已在启动流程最前面确认，这里直接进入运行库安装
        supportFragmentManager.beginTransaction()
            .setCustomAnimations(R.anim.frag_start_anim, R.anim.frag_stop_anim)
            .replace(R.id.fragment, RuntimeFragment::class.java, null)
            .commitAllowingStateLoss()
    }

    fun enterLauncher() {
        showStartupStage(R.string.maple_start_library)
        lifecycleScope.launch {
            try {
            withContext(Dispatchers.IO) {
                RendererManager.init(this@SplashActivity)
                JavaManager.init()
                com.maplecraft.MapleIntegration.installPresets(this@SplashActivity)
                Controllers.init()
                ConfigHolder.init()
                if (FCLPath.usesPrivateStorage(this@SplashActivity) &&
                    !FCLPath.hasSharedStoragePermission(this@SplashActivity)) {
                    com.tungsten.fcl.setting.Profiles.usePrivateLibrary()
                }
                com.maplecraft.WorldImportCleanup.clean(
                    File(FCLPath.CACHE_DIR),
                    (ConfigHolder.config().configurations.values.map { it.gameDir } +
                        listOf(File(FCLPath.PRIVATE_COMMON_DIR), File(FCLPath.SHARED_COMMON_DIR))).distinct()
                )
                com.maplecraft.MapleIntegration.apply(this@SplashActivity)
                com.maplecraft.BackupStore.recoverLibraries(
                    (ConfigHolder.config().configurations.values.map { it.gameDir } +
                        listOf(File(FCLPath.PRIVATE_COMMON_DIR), File(FCLPath.SHARED_COMMON_DIR))).distinct()
                )
                if (System.currentTimeMillis() - sharedPreferences.getLong(
                        "clear_cache", 0L
                    ) >= 3 * 1000 * 60 * 60 * 24
                ) {
                    FileUtils.cleanDirectoryQuietly(File(FCLPath.CACHE_DIR))
                    sharedPreferences.edit {
                        putLong("clear_cache", System.currentTimeMillis())
                    }
                }
            }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Logging.LOG.log(Level.WARNING, "Launcher setup failed", e)
                showStartupStage(R.string.maple_start_failed, busy = false)
                if (e is com.maplecraft.CorruptConfigRecovery.Damaged) {
                    if (!isFinishing && !isDestroyed) com.maplecraft.MapleVisuals.dialog(this@SplashActivity)
                        .setTitle("配置损坏，原文件已保留")
                        .setMessage("${e.message}\n备份位于应用配置目录。可返回后恢复配置，或保留备份并重建。重建会清空启动器设置与已保存账号，游戏文件不会因此删除。")
                        .setNegativeButton("返回首页") { _, _ -> finish() }
                        .setPositiveButton("保留备份并重建") { _, _ ->
                            lifecycleScope.launch {
                                try {
                                    withContext(Dispatchers.IO) { com.maplecraft.CorruptConfigRecovery.reset(e) }
                                    enterLauncher()
                                } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled
                                } catch (failure: Exception) {
                                    Toast.makeText(this@SplashActivity, "未能重置配置。备份已保留，请检查存储空间后重试。", Toast.LENGTH_LONG).show()
                                    finish()
                                }
                            }
                        }.setCancelable(false).show()
                    return@launch
                }
                getSharedPreferences(com.maplecraft.MapleIntegration.PREFS, MODE_PRIVATE).edit()
                    .putString("last_setup", "启动器初始化或设置应用未完成，请检查存储空间和待应用设置")
                    .putBoolean("last_setup_ok", false).apply()
                if (!isFinishing && !isDestroyed) com.maplecraft.MapleVisuals.dialog(this@SplashActivity)
                    .setTitle("启动器尚未准备完成")
                    .setMessage("配置初始化或设置应用失败，待应用选项仍保留。请返回首页检查昵称、服务器地址和存储空间；诊断页可查看当前状态。")
                    .setPositiveButton("返回首页") { _, _ -> finish() }
                    .setCancelable(false).show()
                return@launch
            }
            if (isFinishing || isDestroyed) return@launch
            val copied = java.util.concurrent.atomic.AtomicLong(0)
            val total = java.util.concurrent.atomic.AtomicLong(-1)
            val importing = intent.action == Intent.ACTION_VIEW && intent.data != null
            val details = if (importing) TextView(this@SplashActivity).apply {
                text = "正在读取整合包信息…"
                textSize = 15f
            } else null
            val meter = if (importing) ProgressBar(this@SplashActivity, null,
                android.R.attr.progressBarStyleHorizontal).apply {
                max = 1000
                isIndeterminate = true
            } else null
            val preparing = if (details != null && meter != null) {
                val content = LinearLayout(this@SplashActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    val inset = (24 * resources.displayMetrics.density).toInt()
                    setPadding(inset, inset / 2, inset, 0)
                    addView(details, LinearLayout.LayoutParams(-1, -2))
                    addView(meter, LinearLayout.LayoutParams(-1, inset))
                }
                com.maplecraft.MapleVisuals.dialog(this@SplashActivity)
                    .setTitle("准备整合包")
                    .setView(content)
                    .setNegativeButton("取消导入") { _, _ -> finish() }
                    .setOnCancelListener { finish() }
                    .show().apply { setCanceledOnTouchOutside(false) }
            } else null
            if (preparing != null) getSharedPreferences(com.maplecraft.MapleIntegration.PREFS, MODE_PRIVATE).edit()
                .putString("last_import", "整合包准备中；取消后需等待文件提供方结束读取").apply()
            val updates = if (preparing != null && details != null && meter != null) launch {
                while (kotlinx.coroutines.currentCoroutineContext().isActive && preparing.isShowing) {
                    val done = copied.get()
                    val size = total.get()
                    meter.isIndeterminate = size <= 0
                    if (size > 0) meter.progress = (1000.0 * done / size).toInt().coerceIn(0, 1000)
                    details.text = when {
                        size > 0 && done >= size -> "复制完成，正在检查压缩包…"
                        size > 0 -> String.format(Locale.ROOT, "已复制 %.1f / %.1f MB", done / 1048576.0, size / 1048576.0)
                        done > 0 -> String.format(Locale.ROOT, "已复制 %.1f MB", done / 1048576.0)
                        else -> "正在读取整合包信息…"
                    }
                    kotlinx.coroutines.delay(300)
                }
            } else null
            val nextIntent = try {
                withContext(Dispatchers.IO) {
                    handleModpack(Intent(this@SplashActivity, MainActivity::class.java)
                        .putExtra(com.tungsten.fcl.game.LaunchGraphicsRecovery.VERSION, intent.getStringExtra(com.tungsten.fcl.game.LaunchGraphicsRecovery.VERSION))
                        .putExtra(com.tungsten.fcl.game.LaunchGraphicsRecovery.DIRECTORY, intent.getStringExtra(com.tungsten.fcl.game.LaunchGraphicsRecovery.DIRECTORY))
                        .putExtra(com.tungsten.fcl.game.LaunchGraphicsRecovery.MODE, intent.getStringExtra(com.tungsten.fcl.game.LaunchGraphicsRecovery.MODE))
                        .putExtra(com.tungsten.fcl.game.LaunchGraphicsRecovery.ATTEMPT, intent.getIntExtra(com.tungsten.fcl.game.LaunchGraphicsRecovery.ATTEMPT, 0))
                        .putExtra("maple_page", intent.getIntExtra("maple_page", 0))
                        .putExtra("maple_simple_page", intent.getStringExtra("maple_simple_page"))
                        .putExtra("maple_advanced", intent.getBooleanExtra("maple_advanced", false))
                        .putExtra(com.maplecraft.MapleHomeActivity.EXTRA_PLAY,
                            intent.getBooleanExtra(com.maplecraft.MapleHomeActivity.EXTRA_PLAY, false))
                        .putExtra(com.maplecraft.MaplePlayRequest.EXTRA_TOKEN,
                            intent.getStringExtra(com.maplecraft.MaplePlayRequest.EXTRA_TOKEN))
                        .putExtra("modpack_cache_path", intent.getStringExtra("modpack_cache_path"))
                        .putExtra("modpack_display_name", intent.getStringExtra("modpack_display_name"))
                        .putExtra("maple_download_page", intent.getIntExtra("maple_download_page", 15010))
                        .putExtra("maple_download_source", intent.getStringExtra("maple_download_source")), copied, total)
                }
            } catch (e: Exception) {
                importSession.close()
                throw e
            } finally {
                updates?.cancel()
                preparing?.dismiss()
            }
            if (isFinishing || isDestroyed) {
                importSession.close()
                return@launch
            }
            showStartupStage(R.string.maple_start_opening)
            FriendJoinRequest.tokenFrom(intent)?.let { original ->
                // Preserve the invalid-request feedback when the process or invitation was replaced.
                nextIntent.putExtra(FriendJoinRequest.EXTRA_TOKEN, friendPreparation.handOff() ?: original)
            }
            try {
                startActivity(
                    nextIntent,
                    ActivityOptionsCompat.makeCustomAnimation(this@SplashActivity, 0, 0).toBundle()
                )
                importSession.handOff()
            } catch (e: RuntimeException) {
                importSession.close()
                Logging.LOG.log(Level.WARNING, "Failed to open launcher activity", e)
                Toast.makeText(this@SplashActivity, "无法打开游戏库，请返回首页重试", Toast.LENGTH_LONG).show()
            }
            finish()
        }
    }

    private suspend fun handleModpack(newIntent: Intent, copied: java.util.concurrent.atomic.AtomicLong, total: java.util.concurrent.atomic.AtomicLong): Intent {
        val intent = intent
        val action = intent.action
        val data = intent.data

        if (Intent.ACTION_VIEW == action && data != null) {
            try {
                val fileName = getFileName(this, data)
                contentResolver.query(data, arrayOf(android.provider.OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val index = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
                        if (index >= 0 && !cursor.isNull(index)) total.set(cursor.getLong(index))
                    }
                }
                val context = kotlinx.coroutines.currentCoroutineContext()
                val input = contentResolver.openInputStream(data) ?: throw IOException("无法打开整合包")
                val cacheFile = input.use { source ->
                    val prepared = com.maplecraft.PackPreparation.prepare(source, cacheDir, fileName, total.get(),
                        android.os.StatFs(cacheDir.absolutePath).availableBytes, { !context.isActive }, { copied.set(it) })
                    importSession.stage(prepared)
                }
                newIntent.putExtra("modpack_cache_path", cacheFile.absolutePath)
                newIntent.putExtra("modpack_display_name", fileName.take(180))
                getSharedPreferences(com.maplecraft.MapleIntegration.PREFS, MODE_PRIVATE).edit()
                    .putString("last_import", "整合包文件复制和基本格式检查已完成；尚不代表安装成功").apply()
            } catch (e: kotlinx.coroutines.CancellationException) {
                importSession.close()
                getSharedPreferences(com.maplecraft.MapleIntegration.PREFS, MODE_PRIVATE).edit()
                    .putString("last_import", "整合包准备已取消，未完成的临时文件已清理").apply()
                throw e
            } catch (e: com.maplecraft.PackPreparation.Cancelled) {
                importSession.close()
                getSharedPreferences(com.maplecraft.MapleIntegration.PREFS, MODE_PRIVATE).edit()
                    .putString("last_import", "整合包准备已取消，未完成的临时文件已清理").apply()
                throw kotlinx.coroutines.CancellationException("整合包准备已取消", e)
            } catch (e: Exception) {
                importSession.close()
                newIntent.removeExtra("modpack_cache_path")
                newIntent.removeExtra("modpack_display_name")
                Logging.LOG.log(Level.WARNING, "Failed to handle modpack intent", e)
                val safeMessage = when (e) {
                    is com.maplecraft.PackPreparation.Problem -> e.message ?: "整合包准备失败"
                    is java.net.SocketTimeoutException -> "读取文件超时，请确认云端文件已下载到本机后重试"
                    else -> "整合包准备失败，请检查文件格式、权限与可用空间后重试"
                }
                getSharedPreferences(com.maplecraft.MapleIntegration.PREFS, MODE_PRIVATE).edit()
                    .putString("last_import", safeMessage).apply()
                newIntent.putExtra("maple_import_error", safeMessage)
            }
        }
        return newIntent
    }

    private fun requestPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                    data = "package:$packageName".toUri()
                    startActivityForResult(this) {
                        checkPermission()
                    }
                }
            } catch (_: Exception) {
                startActivityForResult(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) {
                    checkPermission()
                }
            }
        } else {
            if (!ActivityCompat.shouldShowRequestPermissionRationale(
                    this, permission.WRITE_EXTERNAL_STORAGE
                ) || !ActivityCompat.shouldShowRequestPermissionRationale(
                    this, permission.READ_EXTERNAL_STORAGE
                )
            ) {
                requestPermissions(
                    arrayOf(
                        permission.WRITE_EXTERNAL_STORAGE, permission.READ_EXTERNAL_STORAGE
                    )
                ) {
                    checkPermission()
                }
            } else {
                Toast.makeText(this, R.string.splash_permission_settings_msg, Toast.LENGTH_LONG)
                    .show()
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = "package:$packageName".toUri()
                    startActivityForResult(this) {
                        checkPermission()
                    }
                }
            }
        }
    }

    private fun initState() {
        try {
            lwjgl = BundledRuntime.LWJGL.isReady()
            cacio = BundledRuntime.CACIO.isReady()
            cacio17 = BundledRuntime.CACIO17.isReady()
            java8 = BundledRuntime.JAVA8.isReady()
            java17 = BundledRuntime.JAVA17.isReady()
            java21 = BundledRuntime.JAVA21.isReady()
            java25 = BundledRuntime.JAVA25.isReady()
            jna = BundledRuntime.JNA.isReady()
            val resolvFile = File(FCLPath.JAVA_PATH, "resolv.conf")
            val servers = buildSet {
                getSystemDnsServerAddresses()
                    // JNDI DNS 的 nameserver 解析无法处理裸 IPv6 地址，仅保留 IPv4
                    ?.filterNot { it.contains(':') }
                    ?.let { addAll(it) }

                // 按地区获取公共 DNS
                if (LocaleUtils.getSystemLocale().displayName != Locale.CHINA.displayName) {
                    add("1.1.1.1")
                    add("1.0.0.1")
                } else {
                    add("223.5.5.5")
                    add("119.29.29.29")
                }
            }
            Logging.LOG.log(Level.INFO, "Using DNS servers for game: $servers")
            val configText = servers.joinToString(separator = "\n") { "nameserver $it" }
            runCatching {
                // 配置文件不存在或内容不一致时覆写一次
                if (!resolvFile.exists() || resolvFile.readText().trim() != configText.trim()) {
                    resolvFile.writeText(configText)
                }
            }.onFailure {
                Logging.LOG.log(Level.WARNING, "Failed to create resolv.conf", it)
                resolvFile.delete()
            }
        } catch (e: IOException) {
            e.printStackTrace()
        }
    }
}
