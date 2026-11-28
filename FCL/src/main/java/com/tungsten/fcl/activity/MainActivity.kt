package com.tungsten.fcl.activity

import android.Manifest
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.BounceInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.forEach
import androidx.core.view.isVisible
import androidx.core.view.postDelayed
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.mio.device.VulkanCheckManager
import com.mio.device.VulkanEnsureResult
import com.mio.device.normalizeMcVersion
import com.mio.device.supportFor
import com.mio.download.DownloadManager
import com.mio.manager.RendererManager
import com.mio.plugin.DriverPlugin
import com.mio.promo.QuarkPromo
import com.mio.ui.dialog.RendererSelectDialog
import com.mio.ui.dialog.VulkanCheckDialog
import com.mio.ui.popup.VersionSwitchPopup
import com.mio.util.AnimUtil
import com.mio.util.AnimUtil.Companion.interpolator
import com.mio.util.AnimUtil.Companion.startAfter
import com.mio.util.DisplayUtil
import com.mio.util.GuideStep
import com.mio.util.GuideTag
import com.mio.util.GuideUtil
import com.mio.util.ImageUtil
import com.mio.util.getLocalizedText
import com.mio.util.hasStringId
import com.mio.util.pixelAwareIcon
import com.tungsten.fcl.R
import com.tungsten.fcl.databinding.ActivityMainBinding
import com.tungsten.fcl.game.LaunchPreflight
import com.tungsten.fcl.game.LaunchGraphicsRecovery
import com.tungsten.fcl.game.TexturesLoader
import com.tungsten.fcl.setting.Accounts
import com.tungsten.fcl.setting.ConfigHolder
import com.tungsten.fcl.setting.Controllers
import com.tungsten.fcl.setting.Profile
import com.tungsten.fcl.setting.Profiles
import com.tungsten.fcl.ui.UIManager
import com.tungsten.fcl.ui.download.modpack.LocalModpackPage
import com.tungsten.fcl.ui.main.MainUI
import com.tungsten.fcl.ui.version.VersionListViewModel
import com.tungsten.fcl.ui.version.Versions
import com.tungsten.fcl.upgrade.UpdateChecker
import com.tungsten.fcl.util.LegalAgreement
import com.tungsten.fclauncher.utils.FCLPath
import com.tungsten.fclcore.auth.Account
import com.tungsten.fclcore.auth.authlibinjector.AuthlibInjectorAccount
import com.tungsten.fclcore.auth.authlibinjector.AuthlibInjectorServer
import com.tungsten.fclcore.auth.yggdrasil.TextureModel
import com.tungsten.fclcore.download.LibraryAnalyzer
import com.tungsten.fclcore.download.LibraryAnalyzer.LibraryType
import com.tungsten.fclcore.fakefx.beans.binding.Bindings
import com.tungsten.fclcore.fakefx.beans.property.ObjectProperty
import com.tungsten.fclcore.fakefx.beans.property.SimpleObjectProperty
import com.tungsten.fclcore.fakefx.beans.value.ObservableValue
import com.tungsten.fclcore.mod.RemoteMod
import com.tungsten.fclcore.mod.RemoteMod.IMod
import com.tungsten.fclcore.mod.RemoteModRepository
import com.tungsten.fclcore.util.Logging.LOG
import com.tungsten.fclcore.util.fakefx.BindingMapping
import com.tungsten.fcllibrary.component.FCLActivity
import com.tungsten.fcllibrary.component.dialog.FCLAlertDialog
import com.tungsten.fcllibrary.component.theme.ThemeEngine
import com.tungsten.fcllibrary.component.ui.FCLPage
import com.tungsten.fcllibrary.component.view.FCLMenuView
import com.tungsten.fcllibrary.component.view.FCLMenuView.OnSelectListener
import com.tungsten.fcllibrary.util.ConvertUtils
import com.tungsten.fcllibrary.util.shareLogFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.lang.ref.WeakReference
import java.util.function.Consumer
import java.util.logging.Level
import java.util.stream.Stream
import kotlin.math.abs
import kotlin.coroutines.resume

class MainActivity : FCLActivity(), OnSelectListener, View.OnClickListener {
    companion object {
        private lateinit var instance: WeakReference<MainActivity>
        private val launchPreflight = LaunchPreflight()

        @JvmStatic
        fun getInstance(): MainActivity {
            return instance.get()!!
        }
    }

    lateinit var binding: ActivityMainBinding
    private var _uiManager: UIManager? = null
    lateinit var uiManager: UIManager
    private lateinit var currentAccount: ObjectProperty<Account?>
    private lateinit var profile: Profile
    var isVersionLoading = false
    private var modpackHandled = false
    private var importPage: LocalModpackPage? = null
    private var restoredImportPath: String? = null
    private var restoredImportName: String? = null
    lateinit var permissionResultLauncher: ActivityResultLauncher<String>
    private lateinit var sharedPreferences: SharedPreferences
    private var rightMenuWidth = 0
    private var skinViewerWidth = 0

    /** 右菜单显示/隐藏手势：双指在 right_menu 区域内水平滑动切换（左滑显示、右滑隐藏），不消费事件 */
    private var twoFingerStartX = 0f
    private var twoFingerStartY = 0f
    private var secondFingerStartX = 0f
    private var secondFingerStartY = 0f
    private var twoFingerTracking = false

    private lateinit var liveBackground: LiveBackgroundPlayer

    /** 右列内容当前是否为下载面板（true 时波浪/账号等让位给任务列表） */
    private var downloadPanelOpen = false

    /** 是否有下载任务（收起面板时用于决定波浪指示器显隐） */
    private var hasTasks = false

    /** 通知点击进入后待执行的"定位到下载页"请求（uiManager 初始化前先排队） */
    private var pendingOpenDownload = false
    val friendInstallRequest = com.maplecraft.FriendInstallRequest()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val playRequest = intent.getBooleanExtra(com.maplecraft.MapleHomeActivity.EXTRA_PLAY, false)
        val playToken = intent.getStringExtra(com.maplecraft.MaplePlayRequest.EXTRA_TOKEN)
        if (playRequest && !com.maplecraft.MaplePlayRequest.isPending(playToken)) {
            startActivity(Intent(this, com.maplecraft.MapleHomeActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            finish()
            return
        }
        requestedOrientation = if (usesMaplePages()) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        intent.getStringExtra("maple_import_error")?.let {
            android.widget.Toast.makeText(this, it, android.widget.Toast.LENGTH_LONG).show()
        }
        modpackHandled = savedInstanceState?.getBoolean("modpack_handled") ?: false
        restoredImportPath = savedInstanceState?.getString("maple_pending_import")
        restoredImportName = savedInstanceState?.getString("maple_import_name")
        if (restoredImportPath != null) modpackHandled = false
        instance = WeakReference(this)
        binding = ActivityMainBinding.inflate(layoutInflater)
        liveBackground = LiveBackgroundPlayer(binding.videoView)
        sharedPreferences = getSharedPreferences("launcher", MODE_PRIVATE)
        setContentView(binding.root)
        if (usesMaplePages()) {
            val loading = android.widget.TextView(this).apply {
                text = "正在读取游戏库…"
                gravity = android.view.Gravity.CENTER
                setTextSize(20f)
                setTextColor(0xfff3f4f8.toInt())
                background = com.maplecraft.MapleVisuals.backdrop(this@MainActivity)
            }
            showMapleView(loading)
        }
        // 协议版本更新后，进程被回收再由系统直接恢复主界面时不会经过启动页：回到启动页重新确认
        if (!LegalAgreement.isAccepted(this)) {
            startActivity(Intent(intent).setClass(this, SplashActivity::class.java))
            finish()
            return
        }
        if (!usesMaplePages()) {
            loadBackground()
            ThemeEngine.getInstance().addRefreshListener(themeRefreshListener)
        }

        RemoteMod.registerEmptyRemoteMod(
            RemoteMod(
                "",
                "",
                getString(R.string.mods_broken_dependency_title),
                getString(R.string.mods_broken_dependency_desc),
                ArrayList(),
                "",
                "",
                object : IMod {
                    @Throws(IOException::class)
                    override fun loadDependencies(modRepository: RemoteModRepository): List<RemoteMod> {
                        throw IOException()
                    }

                    @Throws(IOException::class)
                    override fun loadVersions(modRepository: RemoteModRepository): Stream<RemoteMod.Version> {
                        throw IOException()
                    }

                    override fun loadScreenshots(modRepository: RemoteModRepository): MutableList<RemoteMod.Screenshot> {
                        throw IOException()
                    }
                },
                114514,
                ""
            )
        )

        if (!ConfigHolder.isInit()) {
            try {
                ConfigHolder.init()
                //当强制关闭进程时，不会经过SplashActivity，此时需要重新初始化
                RendererManager.init(this@MainActivity)
                Controllers.init()
            } catch (e: IOException) {
                LOG.log(Level.WARNING, e.message)
                val retry = Intent(this, SplashActivity::class.java).putExtras(intent)
                restoredImportPath?.let { retry.putExtra("modpack_cache_path", it) }
                startActivity(retry)
                finish()
                return
            }
        }

        // The ordinary play and library paths only need the launch services and Maple views.
        if (isMapleHub()) {
            dashboardEnabled = true
            binding.root.post {
                if (isFinishing || isDestroyed) return@post
                when (intent.getStringExtra("maple_simple_page")) {
                    "versions" -> showDashboardVersions()
                    "accounts" -> showDashboardAccounts()
                    "downloads" -> dashboardDownload()
                    "mods" -> showNativeMods()
                    "worlds" -> showNativeWorlds()
                    else -> showLaunchDashboard()
                }
                if (playRequest && com.maplecraft.MaplePlayRequest.consume(playToken)) {
                    intent.removeExtra(com.maplecraft.MaplePlayRequest.EXTRA_TOKEN)
                    startCurrentGame()
                }
            }
            return
        }

        binding.apply {
            uiLayout.post {
                ThemeEngine.getInstance().registerEvent(leftMenu) {
                    leftMenu.background = GradientDrawable().apply {
                        setColor(ThemeEngine.getInstance().getTheme().getColor())
                        shape = GradientDrawable.RECTANGLE
                        ConvertUtils.dip2px(this@MainActivity, 8f).toFloat().apply {
                            cornerRadii = floatArrayOf(0f, 0f, this, this, this, this, 0f, 0f)
                        }
                    }
                }

                account.setOnClickListener(this@MainActivity)
                versionCard.setOnClickListener(this@MainActivity)
                // 长按版本卡片：就地弹出版本快速切换列表（点击条目切换版本，条目右侧按钮切换并启动）
                versionCard.setOnLongClickListener {
                    VersionSwitchPopup(this@MainActivity)
                        .show(binding.versionCard, binding.rightMenu) { id -> launchVersion(id) }
                    true
                }
                goSetting.setOnClickListener(this@MainActivity)
                start.setOnClickListener(this@MainActivity)
                start.setOnLongClickListener { view ->
                    // RendererSelectDialog 回调前已把选择写入版本设置（usesGlobal 时实为全局设置），
                    // 旧值须在对话框打开前捕获，取消时回滚才有效
                    val previousRenderer = Profiles.getSelectedProfile().versionSetting.renderer
                    RendererSelectDialog(this@MainActivity, false) { picked ->
                        val profile = Profiles.getSelectedProfile()
                        val versionId = profile.selectedVersion
                        val override = versionId?.let { profile.getEffectiveRendererOverride(it) }
                        if (versionId != null && override != null && override != picked.id) {
                            // 该版本有渲染器覆盖：此处修改会被遮蔽，提示后不直接启动，
                            // 只有更新/清除覆盖才沿用本次选择继续启动
                            val builder = FCLAlertDialog.Builder(this@MainActivity)
                            builder.setAlertLevel(FCLAlertDialog.AlertLevel.INFO)
                            builder.setMessage(
                                getString(
                                    R.string.message_warn_renderer_override_shadow,
                                    versionId,
                                    RendererManager.getRenderer(override).des
                                )
                            )
                            builder.setPositiveButton(getString(R.string.renderer_update_override)) {
                                profile.setRendererOverride(versionId, picked.id)
                                onClick(view)
                            }
                            builder.setNeutralButton(getString(R.string.renderer_clear_override)) {
                                profile.setRendererOverride(versionId, null)
                                onClick(view)
                            }
                            builder.setNegativeButton(getString(R.string.dialog_negative)) {
                                profile.versionSetting.renderer = previousRenderer
                            }
                            builder.create().show()
                        } else {
                            onClick(view)
                        }
                    }.show()
                    true
                }

                uiManager = UIManager(this@MainActivity, uiLayout)
                _uiManager = uiManager
                uiManager.registerDefaultBackEvent {
                    if (uiManager.currentUI === uiManager.mainUI) {
                        finish()
                    } else {
                        home.isSelected = true
                        if (dashboardEnabled) showLaunchDashboard()
                    }
                }
                uiManager.init()
                uiLayout.post {
                    val requested = intent.getIntExtra("maple_page", 0)
                    if (!usesMaplePages() && requested in 1..7) uiManager.switchUI(uiManager.getUI(requested))
                    if (!usesMaplePages() && requested == 2) {
                        val download = uiManager.getUI(2) as? com.tungsten.fcl.ui.download.DownloadUI
                        download?.showDownloadPage(com.maplecraft.DownloadNavigation.page(intent.getIntExtra("maple_download_page", 15010)))
                        download?.downloadPage?.selectMapleSource(intent.getStringExtra("maple_download_source"))
                    }
                }
                // 滑动切换页面时同步左侧菜单高亮与标题（复用 setSelected 触发 onSelect 的机制）
                uiManager.pageSelectedListener = { position ->
                    if (position != 2) friendInstallRequest.clear()
                    when (position) {
                        0 -> {
                            refreshMenuView(home)
                            home.setSelected(true)
                            // 主页重建/重新进入时应用皮肤位置状态（right_menu 隐藏则固定；
                            // skinViewerWidth 仅在隐藏右菜单时捕获，未捕获过（为 0）时保持默认百分比布局，
                            // 否则会把皮肤宽度设为 0 导致模型消失
                            fixSkinViewerPosition(binding.rightMenu.visibility != View.VISIBLE && skinViewerWidth > 0)
                        }

                        1 -> {
                            refreshMenuView(manage)
                            manage.setSelected(true)
                        }

                        2 -> {
                            refreshMenuView(download)
                            download.setSelected(true)
                        }

                        3 -> {
                            refreshMenuView(controller)
                            controller.setSelected(true)
                        }

                        4 -> {
                            refreshMenuView(multiplayer)
                            multiplayer.setSelected(true)
                        }

                        5 -> {
                            refreshMenuView(setting)
                            setting.setSelected(true)
                        }

                        6 -> {
                            refreshMenuView(null)
                            title.setTextWithAnim(getString(R.string.account))
                        }

                        7 -> {
                            refreshMenuView(null)
                            title.setTextWithAnim(getString(R.string.version))
                        }
                    }
                }
                // 点击左侧菜单项：始终播放选中动画（已选中时重复点击也能触发），选中与切换逻辑沿用 setSelected
                listOf(home, manage, download, controller, multiplayer, setting).forEach { menu ->
                    menu.setOnClickListener {
                        playMenuAnim(menu)
                        menu.setSelected(true)
                    }
                }
                home.setOnSelectListener(this@MainActivity)
                manage.setOnSelectListener(this@MainActivity)
                download.setOnSelectListener(this@MainActivity)
                controller.setOnSelectListener(this@MainActivity)
                multiplayer.setOnSelectListener(this@MainActivity)
                setting.setOnSelectListener(this@MainActivity)
                home.setSelected(true)
                home.setOnLongClickListener {
                    shareLogFile(this@MainActivity, FCLPath.getLatestGameLog())
                    true
                }
                back.setOnClickListener(this@MainActivity)
                back.setOnLongClickListener {
                    startActivity(Intent(this@MainActivity, ShellActivity::class.java))
                    true
                }
                // Maple builds are updated independently from upstream FCL.
                val openingLayouts = intent.getIntExtra("maple_page", 0) == 3
                val friendRequest = com.maplecraft.FriendJoinRequest.tokenFrom(intent) != null
                val openingImport = restoredImportPath != null || intent.getStringExtra("modpack_cache_path") != null
                if (!usesMaplePages() && !openingLayouts && !friendRequest && !openingImport && !checkNotificationPermission() && getSharedPreferences(
                        "launcher",
                        MODE_PRIVATE
                    ).getBoolean("check_notification_permission", true)
                ) {
                    getSharedPreferences("launcher", MODE_PRIVATE).edit {
                        putBoolean("check_notification_permission", false)
                    }
                    FCLAlertDialog.Builder(this@MainActivity)
                        .setMessage(getString(R.string.notification_permission))
                        .setPositiveButton {
                            requestNotificationPermission()
                        }
                        .setNegativeButton {}
                        .create()
                        .show()
                }
                if (!modpackHandled) {
                    handleModpack(intent)
                }
                setupAccountDisplay()
                setupVersionDisplay()
                playAnim()
                val joiningFriend = handleFriendJoin(intent)
                val recoverVersion = intent.getStringExtra(LaunchGraphicsRecovery.VERSION)
                val recoverMode = intent.getStringExtra(LaunchGraphicsRecovery.MODE)
                val recoverAttempt = intent.getIntExtra(LaunchGraphicsRecovery.ATTEMPT, 0)
                val recover = recoverVersion != null && recoverAttempt in 1..2 &&
                    recoverMode in setOf(LaunchGraphicsRecovery.SYSTEM, LaunchGraphicsRecovery.OPENGL)
                intent.removeExtra(LaunchGraphicsRecovery.VERSION)
                if (recover && recoverVersion != null && !joiningFriend) {
                    dashboardEnabled = true
                    showLaunchDashboard()
                    Controllers.addCallback {
                        runOnUiThread {
                            if (isFinishing || isDestroyed) return@runOnUiThread
                            val profile = Profiles.getSelectedProfile()
                            if (profile.gameDir.absolutePath == intent.getStringExtra(LaunchGraphicsRecovery.DIRECTORY) &&
                                profile.repository.hasVersion(recoverVersion) &&
                                profile.getVersionSetting(recoverVersion).serverIp.isBlank() &&
                                Accounts.getSelectedAccount() != null) {
                                launchVersion(recoverVersion, recoveryMode = recoverMode, recoveryAttempt = recoverAttempt)
                            } else {
                                showPlayFlow()
                            }
                        }
                    }
                } else if (usesMaplePages() && !joiningFriend) {
                    dashboardEnabled = true
                    showLaunchDashboard()
                }
                // 引导在入场动画播完后弹出；动画时长随 animationSpeed 缩放，最末组延迟 700ms。
                // 顺序按视觉动线：右侧（账户/版本卡片/启动）→ 左侧菜单自上而下；
                // account 步骤仅在没有账户时展示（添加过账户的用户无需引导）
                val animationSpeed = ThemeEngine.getInstance().getTheme().animationSpeed
                if (!usesMaplePages() && !openingLayouts && !joiningFriend && !recover && intent.getBooleanExtra("maple_advanced", false)) uiLayout.postDelayed((animationSpeed + 7) * 100L) {
                    GuideUtil.show(
                        activity = this@MainActivity,
                        *buildList {
                            if (Accounts.getAccounts().isEmpty()) {
                                add(
                                    GuideStep(
                                        GuideTag.Account,
                                        account,
                                        getString(R.string.guide_account)
                                    )
                                )
                            }
                            add(
                                GuideStep(
                                    GuideTag.VersionCard,
                                    versionCard,
                                    getString(R.string.guide_version_card)
                                )
                            )
                            add(GuideStep(GuideTag.Start, start, getString(R.string.guide_start)))
                            add(
                                GuideStep(
                                    GuideTag.Manage,
                                    manage,
                                    getString(R.string.guide_manage)
                                )
                            )
                            add(
                                GuideStep(
                                    GuideTag.Download,
                                    download,
                                    getString(R.string.guide_download)
                                )
                            )
                            add(
                                GuideStep(
                                    GuideTag.Controller,
                                    controller,
                                    getString(R.string.guide_controller)
                                )
                            )
                            add(
                                GuideStep(
                                    GuideTag.Multiplayer,
                                    multiplayer,
                                    getString(R.string.guide_multiplayer)
                                )
                            )
                            add(
                                GuideStep(
                                    GuideTag.Theme2,
                                    setting,
                                    getString(R.string.guide_theme2)
                                )
                            )
                            add(
                                GuideStep(
                                    GuideTag.ShareLog,
                                    home,
                                    getString(R.string.guide_share_log)
                                )
                            )
                            // 皮肤模型引导：关闭皮肤模型显示时视图不可见，GuideUtil 自动跳过
                            add(
                                GuideStep(
                                    GuideTag.SkinModel,
                                    UIManager.instance.mainUI.skinViewer,
                                    getString(R.string.guide_skin_model)
                                )
                            )
                        }.toTypedArray()
                    )
                }
            }
        }
        permissionResultLauncher =
            registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            }
        // 下载管理：有任务时右侧菜单顶部显示波浪进度，点击切换为下载面板内容
        binding.downloadPanel.onCloseRequest = { closeDownloadPanel() }
        binding.downloadWaveProgress.setOnClickListener {
            if (downloadPanelOpen) closeDownloadPanel() else openDownloadPanel()
        }
        lifecycleScope.launch {
            var tasksEmpty = true
            DownloadManager.tasks.collect { tasks ->
                binding.downloadPanel.updateTasks(tasks)
                hasTasks = tasks.isNotEmpty()
                if (tasks.isEmpty()) {
                    if (downloadPanelOpen) closeDownloadPanel()
                    else binding.downloadWaveProgress.visibility = View.GONE
                } else if (tasksEmpty) {
                    // 从无任务变为有任务：自动展开面板
                    openDownloadPanel()
                }
                tasksEmpty = tasks.isEmpty()
            }
        }
        // 聚合进度随任务进度变化实时推送，驱动波浪指示器
        lifecycleScope.launch {
            DownloadManager.progress.collect { progress ->
                binding.downloadWaveProgress.setProgress(progress)
            }
        }
        // 通知点击进入：定位到下载页并展开面板（此时 uiManager 可能尚未初始化，先排队）
        handleNotificationIntent(intent)
        applyPendingOpenDownload()
        setupLiveBackground()
    }

    /** 通知点击进入启动器时，切换到下载页并展开面板 */
    private fun handleNotificationIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(DownloadManager.EXTRA_OPEN_PANEL, false) == true) {
            pendingOpenDownload = true
            applyPendingOpenDownload()
        }
    }

    private fun applyPendingOpenDownload() {
        if (!pendingOpenDownload) return
        if (_uiManager == null) return
        uiManager.switchUI(uiManager.downloadUI)
        openDownloadPanel()
        pendingOpenDownload = false
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleNotificationIntent(intent)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (dashboardView != null) finish()
            else _uiManager?.onBackPressed()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        // 仅分析手势（不消费事件），用于右菜单显示/隐藏
        when (ev.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> {
                // 恰好两根手指按下时记录两指起始位置
                if (ev.pointerCount == 2) {
                    twoFingerStartX = ev.getX(0)
                    twoFingerStartY = ev.getY(0)
                    secondFingerStartX = ev.getX(1)
                    secondFingerStartY = ev.getY(1)
                    twoFingerTracking = true
                } else {
                    twoFingerTracking = false
                }
            }

            MotionEvent.ACTION_MOVE -> {
                if (twoFingerTracking && ev.pointerCount >= 2) {
                    val centerX = (ev.getX(0) + ev.getX(1)) / 2
                    val centerY = (ev.getY(0) + ev.getY(1)) / 2
                    val startCenterX = (twoFingerStartX + secondFingerStartX) / 2
                    val startCenterY = (twoFingerStartY + secondFingerStartY) / 2
                    val dx = centerX - startCenterX
                    val dy = centerY - startCenterY
                    // 水平位移超过阈值且为主导方向时触发，一次手势只触发一次
                    if (abs(dx) > ViewConfiguration.get(this).scaledTouchSlop * 3f && abs(dx) > abs(
                            dy
                        )
                    ) {
                        twoFingerTracking = false
                        // 仅当两指起始位置都在 right_menu 区域内才触发
                        // （菜单隐藏时无布局尺寸，按隐藏前记录的宽度推算右侧区域）
                        val menu = binding.rightMenu
                        val menuWidth = if (menu.width > 0) menu.width else rightMenuWidth
                        val screenWidth = binding.root.width
                        val inRightMenu = { x: Float ->
                            x >= screenWidth - menuWidth && x <= screenWidth
                        }
                        if (inRightMenu(twoFingerStartX) && inRightMenu(secondFingerStartX)) {
                            if (dx < 0) {
                                if (binding.rightMenu.visibility != View.VISIBLE) showRightMenu()
                            } else {
                                if (binding.rightMenu.isVisible) hideRightMenu()
                            }
                        }
                    }
                }
            }

            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_UP,
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> twoFingerTracking = false
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("modpack_handled", modpackHandled)
        importPage?.takeIf { it.isPendingImport }?.let {
            outState.putString("maple_pending_import", it.importPath)
            outState.putString("maple_import_name", it.importDraft)
        }
    }

    override fun onPause() {
        if (::liveBackground.isInitialized) liveBackground.pause()
        super.onPause()
        _uiManager?.onPause()
    }

    override fun onResume() {
        super.onResume()
        _uiManager?.onResume()
        if (::liveBackground.isInitialized && !isFinishing) liveBackground.resume()
    }

    override fun onStop() {
        if (::liveBackground.isInitialized) liveBackground.release()
        super.onStop()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // 亮暗切换时 FCLActivity.onConfigurationChanged 会调 refreshTheme，
        // 背景由 themeRefreshListener 统一刷新；强制亮/暗模式（AppCompat 不触发
        // onConfigurationChanged）由 LauncherSettingPage 切换时显式 refreshTheme
    }

    /** 按当前亮暗模式加载主界面背景（Theme.getBackground 按亮暗动态返回）。
     *  ThemeEngine 的刷新回调是全局 Handler 异步排队，Activity 销毁后仍未执行的
     *  回调会持有已销毁实例，这里需跳过 */
    private fun loadBackground() {
        if (isDestroyed || isFinishing) return
        ImageUtil.loadInto(
            binding.background,
            ThemeEngine.getInstance().getTheme().getBackground(this)
        )
    }

    /** 主题刷新时重新加载背景与按钮配色（onDestroy 注销，防止持有已销毁实例） */
    private val themeRefreshListener = Runnable {
        loadBackground()
        updateColor()
    }

    override fun onDestroy() {
        quickInstall.close()
        importPage?.disposeImport(!isFinishing)
        _uiManager?.releaseTempPages()
        importPage = null
        if (::liveBackground.isInitialized) liveBackground.release()
        super.onDestroy()
        ThemeEngine.getInstance().removeRefreshListener(themeRefreshListener)
    }

    override fun onSelect(view: FCLMenuView) {
        refreshMenuView(view)
        binding.apply {
            when (view) {
                home -> {
                    title.setTextWithAnim(getString(R.string.app_name) + " " + getString(R.string.app_version))
                    uiManager.switchUI(uiManager.mainUI)
                }

                manage -> {
                    val version = Profiles.getSelectedProfile().selectedVersion
                    if (version == null) {
                        refreshMenuView(null)
                        // 标题动画由 pageSelectedListener 的版本页分支统一触发，此处不再重复调用
                        uiManager.switchUI(uiManager.versionUI)
                    } else {
                        title.setTextWithAnim(getString(R.string.manage))
                        uiManager.manageUI.setVersion(version, Profiles.getSelectedProfile())
                        uiManager.switchUI(uiManager.manageUI)
                    }
                }

                download -> {
                    title.setTextWithAnim(getString(R.string.download))
                    uiManager.switchUI(uiManager.downloadUI)
                }

                controller -> {
                    title.setTextWithAnim(getString(R.string.controller))
                    uiManager.switchUI(uiManager.controllerUI)
                }

                multiplayer -> {
                    title.setTextWithAnim(getString(R.string.terracotta))
                    uiManager.switchUI(uiManager.multiplayerUI)
                }

                setting -> {
                    title.setTextWithAnim(getString(R.string.setting))
                    uiManager.switchUI(uiManager.settingUI)
                }
            }
        }
    }

    /**
     * 点击左侧菜单项时播放的选中动画（旋转 + 缩放），重复点击可无限触发
     */
    private fun playMenuAnim(view: FCLMenuView) {
        val speed = ThemeEngine.getInstance().getTheme().animationSpeed
        AnimUtil.playRotation(view, speed * 100L, 0f, 360f)
            .interpolator(OvershootInterpolator()).start()
        AnimUtil.playScaleX(view, speed * 100L, 1f, 2f, 1f).start()
        AnimUtil.playScaleY(view, speed * 100L, 1f, 2f, 1f).start()
    }

    private fun showRightMenu() {
        val menu = binding.rightMenu
        menu.visibility = View.VISIBLE
        menu.translationX = rightMenuWidth.toFloat()
        menu.animate().translationX(0f).setDuration(200).start()
        fixSkinViewerPosition(false)
    }

    private fun hideRightMenu() {
        val menu = binding.rightMenu
        rightMenuWidth = menu.width
        // 记录皮肤当前宽度（隐藏后内容区扩展，用于固定皮肤位置）
        val ui = UIManager.instance.currentUI
        if (ui is MainUI) {
            skinViewerWidth = ui.contentView.findViewById<View>(R.id.skin_viewer).width
        }
        menu.animate().translationX(rightMenuWidth.toFloat()).setDuration(200).withEndAction {
            menu.visibility = View.GONE
            menu.translationX = 0f
            fixSkinViewerPosition(true)
        }.start()
    }

    /**
     * right_menu 隐藏时内容区扩展为全宽，但皮肤预览固定在原位置：
     * 宽度保持原值，end 侧留出菜单宽度。
     */
    private fun fixSkinViewerPosition(fix: Boolean) {
        val ui = UIManager.instance.currentUI
        if (ui !is MainUI) return
        val skin = ui.contentView.findViewById<View>(R.id.skin_viewer)
        val params = skin.layoutParams as ConstraintLayout.LayoutParams
        if (fix) {
            params.width = skinViewerWidth
            params.matchConstraintPercentWidth = -1f
            params.marginEnd = rightMenuWidth
        } else {
            params.width = 0
            params.matchConstraintPercentWidth = 0.5f
            params.marginEnd = 0
        }
        skin.layoutParams = params
    }

    /** 展开下载面板：常规内容向下滑出、面板自上方滑入；右菜单隐藏或尚未布局时静态切换 */
    private fun openDownloadPanel() {
        if (downloadPanelOpen) return
        binding.apply {
            val menuReady = rightMenu.isVisible &&
                    rightMenuContent.height > 0 && downloadPanel.height > 0
            if (!menuReady) {
                // 菜单隐藏或首帧未布局（如通知冷启动）：面板直接作为列内容（随菜单）出现
                rightMenuContent.visibility = View.INVISIBLE
                downloadPanel.apply { visibility = View.VISIBLE; translationY = 0f }
                if (rightMenu.visibility != View.VISIBLE) showRightMenu()
            } else {
                // 常规内容向下滑出
                rightMenuContent.animate().translationY(rightMenuContent.height.toFloat())
                    .setDuration(200)
                    .withEndAction {
                        // 期间可能已被收起，仅在仍处于展开态时收尾
                        if (downloadPanelOpen) {
                            rightMenuContent.visibility = View.INVISIBLE
                            rightMenuContent.translationY = 0f
                        }
                    }
                    .start()
                // 面板自上方滑入
                downloadPanel.visibility = View.VISIBLE
                downloadPanel.translationY = -downloadPanel.height.toFloat()
                downloadPanel.animate().translationY(0f).setDuration(200).start()
            }
            downloadPanelOpen = true
        }
    }

    /** 收起下载面板：面板向上滑出、常规内容自下方滑入；波浪指示器按任务状态恢复 */
    private fun closeDownloadPanel() {
        if (!downloadPanelOpen) return
        binding.apply {
            val menuReady = rightMenu.isVisible &&
                    rightMenuContent.height > 0 && downloadPanel.height > 0
            if (!menuReady) {
                // 菜单隐藏或尚未布局：直接静态恢复内容
                downloadPanel.apply { visibility = View.INVISIBLE; translationY = 0f }
                rightMenuContent.visibility = View.VISIBLE
                downloadWaveProgress.visibility = if (hasTasks) View.VISIBLE else View.GONE
            } else {
                // 面板自上方滑出
                downloadPanel.animate().translationY(-downloadPanel.height.toFloat())
                    .setDuration(200)
                    .withEndAction {
                        // 期间可能已被重新展开，仅在仍处于收起态时收尾
                        if (!downloadPanelOpen) {
                            downloadPanel.visibility = View.INVISIBLE
                            downloadPanel.translationY = 0f
                        }
                    }
                    .start()
                // 常规内容自下方滑入（波浪显隐按当前任务状态决定）
                downloadWaveProgress.visibility = if (hasTasks) View.VISIBLE else View.GONE
                rightMenuContent.visibility = View.VISIBLE
                rightMenuContent.translationY = rightMenuContent.height.toFloat()
                rightMenuContent.animate().translationY(0f).setDuration(200).start()
            }
            downloadPanelOpen = false
        }
    }

    fun refreshMenuView(view: FCLMenuView?) {
        binding.leftMenu.forEach {
            if (it is FCLMenuView && it != view) {
                it.isSelected = false
            }
        }
    }

    override fun onClick(view: View) {
        binding.apply {
            if (view === account && uiManager.currentUI !== uiManager.accountUI) {
                refreshMenuView(null)
                // 标题动画由 pageSelectedListener 的账户页分支统一触发，此处不再重复调用
                uiManager.switchUI(uiManager.accountUI)
            }
            if (view === versionCard && uiManager.currentUI !== uiManager.versionUI) {
                refreshMenuView(null)
                // 标题动画由 pageSelectedListener 的版本页分支统一触发，此处不再重复调用
                uiManager.switchUI(uiManager.versionUI)
            }
            if (view === back) {
                uiManager.onBackPressed()
            }
            if (view === start) {
                val version = Profiles.getSelectedVersion()
                if (Accounts.getSelectedAccount() == null || version == null ||
                    !Profiles.getSelectedProfile().repository.hasVersion(version)) {
                    showPlayFlow()
                } else {
                    launchVersion(version)
                }
            }
            if (view === goSetting) {
                val profile = Profiles.getSelectedProfile()
                // 菜单项已处于选中态时 setSelected(true) 不再触发 onSelect，需兜底完成切页
                if (profile.versionSetting.isUsesGlobal) {
                    setting.isSelected = true
                    if (uiManager.currentUI !== uiManager.settingUI) {
                        title.setTextWithAnim(getString(R.string.setting))
                        uiManager.switchUI(uiManager.settingUI)
                    }
                    val tab = uiManager.settingUI.tabLayout.getTabAt(0)
                    uiManager.settingUI.tabLayout.selectTab(tab)
                } else {
                    manage.isSelected = true
                    if (uiManager.currentUI !== uiManager.manageUI) {
                        title.setTextWithAnim(getString(R.string.manage))
                        // 走到该分支说明选中版本存在独立设置，selectedVersion 必不为 null
                        uiManager.manageUI.setVersion(profile.selectedVersion!!, profile)
                        uiManager.switchUI(uiManager.manageUI)
                    }
                    val tab = uiManager.manageUI.tabLayout.getTabAt(0)
                    uiManager.manageUI.tabLayout.selectTab(tab)
                }
            }
        }
    }

    private fun isMapleHub(): Boolean = intent.getBooleanExtra(com.maplecraft.MapleHomeActivity.EXTRA_PLAY, false) ||
        intent.getStringExtra("maple_simple_page") != null

    private fun usesMaplePages(): Boolean = isMapleHub() || intent.getStringExtra(LaunchGraphicsRecovery.VERSION) != null

    private fun selectDefaultPlayer() {
        if (Accounts.getSelectedAccount() != null) return
        val existing = Accounts.getAccounts().firstOrNull()
        if (existing != null) Accounts.setSelectedAccount(existing)
        else selectLocalPlayer("Maple_" + java.util.UUID.randomUUID().toString().take(8))
    }

    private fun startCurrentGame() {
        val profile = Profiles.getSelectedProfile()
        val version = profile.selectedVersion?.takeIf { profile.repository.hasVersion(it) }
            ?: profile.repository.versions.firstOrNull()?.id
        if (version == null) {
            installRecommendedGame()
            return
        }
        profile.selectedVersion = version
        selectDefaultPlayer()
        showLaunchDashboard()
        launchVersion(version)
    }

    private val quickInstall by lazy { com.maplecraft.QuickPlayInstall(this) }
    private var dashboardEnabled = false

    private fun installRecommendedGame() {
        val profile = Profiles.getSelectedProfile()
        if (profile.repository.versions.isNotEmpty()) {
            showDashboardVersions()
            return
        }
        val gles = getSystemService(android.app.ActivityManager::class.java)?.deviceConfigurationInfo?.reqGlEsVersion ?: 0
        val recommended = if (gles in 1 until 0x30000) "1.12.2" else com.maplecraft.QuickPlayInstall.RECOMMENDED
        quickInstall.start(profile, recommended) { installed ->
            if (Profiles.getSelectedProfile() !== profile) return@start
            profile.selectedVersion = installed
            if (recommended == "1.12.2") profile.setRendererOverride(installed, com.mio.data.Renderer.ID_GL4ES)
            selectDefaultPlayer()
            showLaunchDashboard()
            if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
                launchVersion(installed)
            }
        }
    }

    private fun selectLocalPlayer(input: String) {
        val name = com.maplecraft.OfflineIdentity.name(input)
        val existing = Accounts.getAccounts().filterIsInstance<com.tungsten.fclcore.auth.offline.OfflineAccount>()
            .firstOrNull { it.username == name }
        val player = existing ?: Accounts.FACTORY_OFFLINE.create(name, com.maplecraft.OfflineIdentity.uuid(name)).apply {
            isPortable = true
            Accounts.addAccount(this)
        }
        Accounts.setSelectedAccount(player)
    }

    private fun showDashboardLocalPlayer() {
        val input = android.widget.EditText(this).apply {
            isSingleLine = true
            hint = "昵称，例如 MaplePlayer"
            com.maplecraft.MapleVisuals.styleInput(this)
        }
        val container = android.widget.LinearLayout(this).apply {
            val margin = com.maplecraft.MapleVisuals.dp(context, 24)
            setPadding(margin, 0, margin, 0)
            addView(input, android.widget.LinearLayout.LayoutParams(-1, -2))
        }
        val dialog = com.maplecraft.MapleVisuals.dialog(this)
            .setTitle("创建本地玩家")
            .setMessage("本地昵称可用于单人和允许离线玩家的服务器。")
            .setView(container)
            .setPositiveButton("创建玩家", null)
            .setNegativeButton("返回", null).show()
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            try {
                selectLocalPlayer(input.text.toString())
                dialog.dismiss()
                showDashboardAccounts()
            } catch (invalid: IllegalArgumentException) {
                input.error = invalid.message
            }
        }
    }
    private var dashboardView: android.view.View? = null

    private fun dismissLaunchDashboard() {
        val view = dashboardView ?: return
        (view.parent as? android.view.ViewGroup)?.removeView(view)
        dashboardView = null
        binding.root.importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
    }

    private fun savePlaySummary() {
        val profile = Profiles.getSelectedProfile()
        val version = profile.selectedVersion?.takeIf(profile.repository::hasVersion)
        getSharedPreferences(com.maplecraft.MapleIntegration.PREFS, MODE_PRIVATE).edit()
            .putString("home_current_version", version)
            .putString("home_current_player", Accounts.getSelectedAccount()?.username)
            .apply()
    }

    private fun showLaunchDashboard() {
        if (isFinishing || isDestroyed) return
        savePlaySummary()
        val profile = Profiles.getSelectedProfile()
        val version = profile.selectedVersion?.takeIf { profile.repository.hasVersion(it) }
        val empty = profile.repository.versions.isEmpty()
        val account = Accounts.getSelectedAccount()?.username
        val dashboard = com.maplecraft.MapleLaunchDashboard(
            this, version, account, empty, com.maplecraft.MapleLaunchDashboard.Actions(
                { finish() },
                { showDashboardVersions() },
                { showDashboardAccounts() },
                { if (empty) installRecommendedGame() else if (version != null) launchVersion(version) },
                { dashboardDownload() },
                { startActivity(Intent(this, com.maplecraft.MapleHomeActivity::class.java)
                    .putExtra("maple_home_open_import", true)) },
                { openMaplePage("performance") },
                { showDashboardMore() },
            )
        )
        showMapleView(dashboard)
    }

    private fun showMapleView(view: android.view.View) {
        dismissLaunchDashboard()
        dashboardView = view
        binding.root.importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        findViewById<android.widget.FrameLayout>(android.R.id.content).addView(
            view, android.widget.FrameLayout.LayoutParams(-1, -1)
        )
    }

    private fun simplePage(title: String, detail: String): com.maplecraft.MapleSimplePage =
        com.maplecraft.MapleSimplePage(this, title, detail) {
            if (intent.getStringExtra("maple_simple_page") != null) finish() else showLaunchDashboard()
        }.also(::showMapleView)

    private fun dashboardDownload() {
        val profile = Profiles.getSelectedProfile()
        val page = simplePage("安装游戏", "选择一个原版。下载时会自动检查需要的文件。")
        val versions = listOf(com.maplecraft.QuickPlayInstall.RECOMMENDED to "推荐 · 常用的 Java 版",
            "1.20.1" to "适合旧整合包和旧服务器", "1.12.2" to "适合旧设备和旧存档")
        versions.forEach { (version, description) ->
            page.card(version, description, "download", false) {
                val installed = profile.repository.versions.firstOrNull { it.id == version }
                if (installed != null) {
                    profile.selectedVersion = installed.id
                    showDashboardVersions()
                } else {
                    quickInstall.start(profile, version) { id ->
                        profile.selectedVersion = id
                        if (version == "1.12.2") profile.setRendererOverride(id, com.mio.data.Renderer.ID_GL4ES)
                        showDashboardVersions()
                    }
                }
            }
        }
    }

    fun openVersionSelection() {
        if (dashboardEnabled) showDashboardVersions() else binding.versionCard.performClick()
    }

    private fun showDashboardVersions() {
        savePlaySummary()
        val profile = Profiles.getSelectedProfile()
        val versions = profile.repository.versions.map { it.id }.sortedDescending()
        val page = simplePage("游戏版本", "点选要玩的版本。")
        if (versions.isEmpty()) page.note("游戏库为空。先安装一个版本。")
        else {
            page.action("启动选中的版本", "play", true) { startCurrentGame() }
            page.section("已安装")
            versions.forEach { version ->
                val selected = version == profile.selectedVersion
                page.card(version, if (selected) "当前选中" else "点此选中", "library", selected) {
                    profile.selectedVersion = version
                    showDashboardVersions()
                }
            }
            page.action("模组开关", "pack", false) { showNativeMods() }
            page.action("单人存档", "library", false) { showNativeWorlds() }
        }
        page.action("安装游戏", "download", versions.isEmpty()) { dashboardDownload() }
    }

    private fun showDashboardAccounts() {
        savePlaySummary()
        val accounts = Accounts.getAccounts().toList()
        val page = simplePage("玩家账号", "本地昵称可用于单人，以及允许离线玩家的服务器。")
        accounts.forEach { account ->
            val selected = account === Accounts.getSelectedAccount()
            val type = if (account is com.tungsten.fclcore.auth.offline.OfflineAccount) "本地玩家" else "已登录"
            page.card(account.username, if (selected) "$type · 当前使用" else type, "account", selected) {
                Accounts.setSelectedAccount(account)
                showDashboardAccounts()
            }
        }
        page.action("创建本地玩家", "account", true) { showDashboardLocalPlayer() }
        val clientId = Accounts.OAUTH_CALLBACK.clientId.trim()
        if (clientId.isNotEmpty() && clientId != "null") {
            page.action("微软登录", "account", false) {
                com.tungsten.fcl.ui.account.CreateAccountDialog(this, Accounts.FACTORY_MICROSOFT).apply {
                    setOnDismissListener { showDashboardAccounts() }
                }.show()
            }
        }
    }

    private fun showNativeMods() {
        val profile = Profiles.getSelectedProfile()
        val version = profile.selectedVersion ?: return showDashboardVersions()
        val page = simplePage("模组开关", version)
        page.note("改动会在下次启动时生效。")
        lifecycleScope.launch {
            val items = withContext(Dispatchers.IO) {
                runCatching { profile.repository.getModManager(version).mods.filter { !it.isOld } }
            }
            if (page !== dashboardView) return@launch
            items.onSuccess { mods ->
                if (mods.isEmpty()) page.note("这个版本没有安装模组。")
                mods.forEach { mod ->
                    val enabled = mod.isActive
                    page.card(mod.name.ifBlank { mod.fileName }, if (enabled) "已启用 · 点此停用" else "已停用 · 点此启用",
                        "pack", enabled) {
                        if (JVMActivity.hasLaunchInProgress()) {
                            Toast.makeText(this@MainActivity, "请退出游戏后再修改模组。", Toast.LENGTH_SHORT).show()
                        } else {
                            lifecycleScope.launch {
                                val applied = withContext(Dispatchers.IO) {
                                    runCatching {
                                        val manager = mod.modManager
                                        if (enabled) manager.disableMod(mod.file) else manager.enableMod(mod.file)
                                        manager.refreshMods()
                                    }.isSuccess
                                }
                                if (page === dashboardView) {
                                    if (!applied) Toast.makeText(this@MainActivity, "无法修改这个模组，请检查存储权限。", Toast.LENGTH_SHORT).show()
                                    showNativeMods()
                                }
                            }
                        }
                    }
                }
            }.onFailure { page.note("无法读取模组，请检查游戏目录。") }
        }
    }

    private fun showNativeWorlds() {
        val profile = Profiles.getSelectedProfile()
        val version = profile.selectedVersion ?: return showDashboardVersions()
        val page = simplePage("单人存档", version)
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    com.tungsten.fclcore.game.World.getWorlds(profile.repository.getRunDirectory(version).toPath().resolve("saves"))
                }
            }
            if (page !== dashboardView) return@launch
            result.onSuccess { worlds ->
                if (worlds.isEmpty()) page.note("这个版本还没有单人存档。")
                worlds.sortedByDescending { it.lastPlayed }.forEach { world ->
                    page.card(world.worldName, world.fileName, "library", false, null)
                }
            }.onFailure { page.note("无法读取此版本的存档，请检查文件访问权限。") }
            page.action("启动游戏", "play", true) { startCurrentGame() }
        }
    }

    private fun showDashboardScreenshots() {
        val profile = Profiles.getSelectedProfile()
        val version = profile.selectedVersion
        if (version == null || !profile.repository.hasVersion(version)) {
            showDashboardVersions()
            return
        }
        val folder = java.io.File(profile.repository.getRunDirectory(version), "screenshots")
        if (!folder.isDirectory) {
            com.maplecraft.MapleVisuals.dialog(this).setTitle("还没有游戏截图")
                .setMessage("游戏内保存截图后，就可以从这里查看。")
                .setPositiveButton("返回", null).show()
            return
        }
        com.tungsten.fcllibrary.browser.FileBrowser.Builder(this)
            .setTitle("游戏截图")
            .setInitDir(folder.absolutePath)
            .create().browse(this)
    }

    private fun openMaplePage(page: String) {
        startActivity(Intent(this, com.maplecraft.MapleHomeActivity::class.java)
            .putExtra("maple_home_page", page))
    }

    private fun showDashboardMore() {
        val entries = arrayOf("模组管理 · 查看当前版本的模组", "存档 · 世界与备份",
            "截图 · 查看游戏截图", "联机 · 好友地址与局域网", "触屏操控 · 选择操作布局",
            "日志与反馈 · 分享最近一次游戏日志", "关于 · 开源许可与上游致谢")
        com.maplecraft.MapleVisuals.dialog(this).setTitle("更多")
            .setItems(entries) { _, index ->
                when (index) {
                    0 -> showNativeMods()
                    1 -> showNativeWorlds()
                    2 -> showDashboardScreenshots()
                    3 -> openMaplePage("friends")
                    4 -> openMaplePage("controls")
                    5 -> shareLogFile(this, FCLPath.getLatestGameLog())
                    6 -> showMapleAbout()
                }
            }
            .setNegativeButton("返回", null).show()
    }

    private fun showMapleAbout() {
        val page = simplePage("关于枫叶 Java", getString(R.string.app_version))
        page.note("本应用基于 Fold Craft Launcher（FCL），按 GPL-3.0 分发。感谢 PojavLauncher、MobileGlues、Mesa 和 LWJGL 等上游项目。")
        page.action("查看 GPL-3.0 许可全文", "info", false) {
            lifecycleScope.launch {
                val license = withContext(Dispatchers.IO) {
                    assets.open("licenses/maple-gpl-3.0.txt").bufferedReader().use { it.readText() }
                }
                com.maplecraft.MapleVisuals.dialog(this@MainActivity).setTitle("GPL-3.0")
                    .setMessage(license).setPositiveButton("返回", null).show()
            }
        }
    }

    private fun handleFriendJoin(request: Intent): Boolean {
        val key = com.maplecraft.FriendJoinRequest.EXTRA_TOKEN
        val token = com.maplecraft.FriendJoinRequest.tokenFrom(request) ?: return false
        request.removeExtra(key)
        val endpoint = com.maplecraft.FriendJoinRequest.take(token)
        if (endpoint == null) {
            Toast.makeText(this, "好友加入请求已失效，请返回好友列表重新加入。", Toast.LENGTH_LONG).show()
            return true
        }
        if (JVMActivity.hasRunningSession()) {
            Toast.makeText(this, "游戏已运行，请在多人游戏中直接连接好友地址。", Toast.LENGTH_LONG).show()
            return true
        }
        val profile = Profiles.getSelectedProfile()
        val version = profile.selectedVersion
        if (version != null && profile.repository.isLoaded &&
            profile.repository.hasVersion(version) && Accounts.getSelectedAccount() != null) {
            launchVersion(version, endpoint)
        } else {
            showPlayFlow(version, endpoint)
        }
        return true
    }

    fun showPlayAfterInstall(versionId: String, endpoint: com.maplecraft.ServerAddress?) {
        if (isFinishing || isDestroyed) return
        val downloadUI = uiManager.downloadUI
        FCLAlertDialog.Builder(this)
            .setAlertLevel(FCLAlertDialog.AlertLevel.INFO)
            .setCancelable(false)
            .setMessage(getString(R.string.install_success))
            .setPositiveButton("继续开始游戏") {
                downloadUI.dismissCurrentTempPage()
                uiManager.switchUI(uiManager.mainUI)
                showPlayFlow(versionId, endpoint)
            }
            .setNegativeButton("留在下载中心") { downloadUI.dismissCurrentTempPage() }
            .create().show()
    }

    private fun showPlayFlow(
        versionId: String? = Profiles.getSelectedVersion(),
        endpoint: com.maplecraft.ServerAddress? = null
    ) {
        if (isFinishing || isDestroyed) return
        friendInstallRequest.clear()
        val title = if (endpoint == null) "开始游戏" else "加入好友游戏"
        val target = if (endpoint == null) "" else "好友地址：$endpoint\n\n"
        val repository = Profiles.getSelectedProfile().repository
        if (!repository.isLoaded) {
            android.app.AlertDialog.Builder(this).setTitle(title)
                .setMessage("正在读取游戏库。读取完成后可重试。")
                .setPositiveButton("重试") { _, _ -> showPlayFlow(versionId, endpoint) }
                .setNegativeButton("返回", null).show()
            return
        }

        val versions = repository.versions.map { it.id }.sorted()
        fun install() {
            uiManager.switchUI(uiManager.downloadUI)
            uiManager.downloadUI.showDownloadPage(com.tungsten.fcl.ui.download.DownloadUI.PAGE_ID_DOWNLOAD_GAME)
            friendInstallRequest.begin(endpoint)
        }
        fun chooseVersion() {
            android.app.AlertDialog.Builder(this).setTitle("选择游戏版本")
                .setItems(versions.toTypedArray()) { _, position ->
                    showPlayFlow(versions[position], endpoint)
                }
                .setNegativeButton("返回") { _, _ -> showPlayFlow(versionId, endpoint) }.show()
        }
        if (versionId !in versions) {
            val dialog = android.app.AlertDialog.Builder(this).setTitle(title)
                .setNegativeButton("返回", null)
            if (versions.isEmpty()) {
                dialog.setMessage(target + "先安装一个 Java 版游戏。第一次可选择正式版并保留默认组件。")
                    .setPositiveButton("选择并安装版本") { _, _ -> install() }
            } else {
                dialog.setMessage(target + "选择要启动的游戏版本。")
                    .setPositiveButton("选择版本") { _, _ -> chooseVersion() }
            }
            dialog.show()
            return
        }

        val account = Accounts.getSelectedAccount()
        if (account == null) {
            fun addAccount(factory: com.tungsten.fclcore.auth.AccountFactory<*>) {
                val accountDialog = com.tungsten.fcl.ui.account.CreateAccountDialog(this, factory)
                accountDialog.setOnDismissListener { showPlayFlow(versionId, endpoint) }
                accountDialog.show()
            }
            val clientId = Accounts.OAUTH_CALLBACK.clientId.trim()
            val microsoftAvailable = clientId.isNotEmpty() && clientId != "null"
            val guide = if (endpoint == null) {
                "本地昵称可用于单人游戏。"
            } else {
                "仅当好友的服务器允许离线身份时，才可用本地昵称加入。"
            }
            val login = if (microsoftAvailable) "需要正版认证时请选择微软登录。"
                else "此安装包尚未配置微软登录。需要正版认证时，可回到首页的兼容性与版本信息查看配置。"
            val dialog = android.app.AlertDialog.Builder(this).setTitle("选择玩家身份")
                .setMessage(target + "已选版本：$versionId\n\n$guide\n$login")
                .setPositiveButton("创建本地昵称") { _, _ -> addAccount(Accounts.FACTORY_OFFLINE) }
                .setNegativeButton("返回", null)
            if (microsoftAvailable) {
                dialog.setNeutralButton("微软登录") { _, _ -> addAccount(Accounts.FACTORY_MICROSOFT) }
            }
            dialog.show()
            return
        }

        val details = target + "版本：$versionId\n玩家：${account.username}" +
            if (endpoint == null) "" else "\n\n请确认此版本和模组与好友的游戏一致。"
        android.app.AlertDialog.Builder(this).setTitle(title).setMessage(details)
            .setPositiveButton(if (endpoint == null) "启动" else "加入") { _, _ ->
                launchVersion(versionId, endpoint)
            }
            .setNeutralButton("换版本") { _, _ -> chooseVersion() }
            .setNegativeButton("返回", null).show()
    }

    /** null 表示当前选中版本；控制器未初始化时提示并晃动启动按钮。 */
    internal fun retryGameLaunch(versionId: String, endpoint: com.maplecraft.ServerAddress?) {
        launchVersion(versionId, endpoint)
    }

    private fun launchVersion(
        versionId: String?, endpoint: com.maplecraft.ServerAddress? = null,
        recoveryMode: String? = null, recoveryAttempt: Int = 0,
    ) {
        if (JVMActivity.hasLaunchInProgress()) {
            Toast.makeText(this, R.string.game_launch_busy, Toast.LENGTH_SHORT).show()
            return
        }
        if (!Controllers.isInitialized()) {
            binding.title.setTextWithAnim(getString(R.string.message_loading_controllers))
            AnimUtil.playTranslationX(binding.start, 700, 0f, 50f, -50f, 50f, -50f, 0f)
                .interpolator(OvershootInterpolator()).start()
            return
        }
        val started = launchPreflight.start(lifecycleScope) {
            try {
                VulkanCheckManager.resetLaunchDriver()
                preferCompatibleOpenGl = false
                val selectedProfile = Profiles.getSelectedProfile()
                val launchId = versionId ?: selectedProfile.selectedVersion
                DriverPlugin.selected = runCatching {
                    DriverPlugin.driverList.find {
                        it.driver == selectedProfile.getVersionSetting(launchId).driver
                    }
                }.getOrNull() ?: DriverPlugin.driverList[0]
                refreshScreenSize()
                DisplayUtil.refreshDisplayMetrics(this)
                val canLaunch = when (recoveryMode) {
                    LaunchGraphicsRecovery.SYSTEM -> {
                        val caps = VulkanCheckManager.check(false, null)
                        val version = launchId?.let { selectedProfile.repository.getGameVersion(it).orElse(null) }
                        version != null && caps?.supportFor(normalizeMcVersion(version))?.isSupported == true
                    }
                    LaunchGraphicsRecovery.OPENGL -> true
                    else -> checkVulkanBeforeLaunch(selectedProfile, launchId)
                }
                if (canLaunch) {
                    currentCoroutineContext().ensureActive()
                    doLaunchVersion(selectedProfile, launchId, endpoint, recoveryMode, recoveryAttempt)
                } else if (recoveryMode == LaunchGraphicsRecovery.SYSTEM && recoveryAttempt == 1) {
                    doLaunchVersion(selectedProfile, launchId, endpoint, LaunchGraphicsRecovery.OPENGL, 2)
                } else if (recoveryMode != null) {
                    Toast.makeText(this, "手机系统驱动也无法启动这个版本，请更换画面模式或游戏版本。", Toast.LENGTH_LONG).show()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                LOG.log(Level.WARNING, "Launch preflight failed", failure)
                Toast.makeText(this, R.string.launch_failed, Toast.LENGTH_SHORT).show()
            }
        }
        if (!started) Toast.makeText(this, R.string.game_launch_busy, Toast.LENGTH_SHORT).show()
    }

    /**
     * 启动前校验 26.2+（带 Vulkan 渲染后端）版本的设备支持情况：
     * 缓存判定支持则直接启动，无缓存时询问是否检测，不支持时按版本警告或阻止
     */
    private var preferVerifiedVulkan = false
    private var preferCompatibleOpenGl = false

    private suspend fun checkVulkanBeforeLaunch(profile: Profile, launchId: String?): Boolean {
        preferVerifiedVulkan = false
        if (launchId == null) return true
        val gameVersion = withContext(Dispatchers.IO) {
            runCatching { profile.repository.getGameVersion(launchId).orElse(null) }.getOrNull()
        }
        if (gameVersion == null || !VulkanCheckManager.hasVulkanBackend(gameVersion)) return true
        val setting = profile.getVersionSetting(launchId)
        if (setting.isNotCheckVulkan || setting.graphicsBackend == "opengl") return true
        val gles = getSystemService(android.app.ActivityManager::class.java)?.deviceConfigurationInfo?.reqGlEsVersion ?: 0
        val allowAutomaticOpenGl = dashboardEnabled && setting.graphicsBackend == "default" && gles >= 0x30000
        val useCustomDriver = !setting.isVKDriverSystem
        val driver = if (useCustomDriver) {
            DriverPlugin.driverList.find { it.driver == setting.driver } ?: DriverPlugin.driverList[0]
        } else null
        when (VulkanCheckManager.ensureSupported(gameVersion, useCustomDriver, driver)) {
            VulkanEnsureResult.SUPPORTED -> {
                preferVerifiedVulkan = true
                return true
            }
            VulkanEnsureResult.UNSUPPORTED -> {
                if (allowAutomaticOpenGl) {
                    preferCompatibleOpenGl = true
                    VulkanCheckManager.resetLaunchDriver()
                    return true
                }
            }
            VulkanEnsureResult.NEED_CHECK -> Unit
        }
        val capabilities = withContext(Dispatchers.IO) {
            VulkanCheckManager.check(useCustomDriver, driver)
        }
        val usedCustomDriver = capabilities?.usedCustomDriver == true
        val driverName = if (usedCustomDriver) driver?.driver else null
        val support = capabilities?.supportFor(normalizeMcVersion(gameVersion))
        if (support?.isSupported == true) {
            preferVerifiedVulkan = true
            return true
        }
        if (allowAutomaticOpenGl) {
            preferCompatibleOpenGl = true
            VulkanCheckManager.resetLaunchDriver()
            return true
        }
        val missing = support?.missingRequired
            ?.joinToString("\n") { "· ${it.dependency.name}" }
            .orEmpty()
        val action = awaitLaunchDialog(0) { resolve ->
            val builder = FCLAlertDialog.Builder(this)
            builder.setAlertLevel(FCLAlertDialog.AlertLevel.ALERT)
            builder.setMessage("手机缺少此版本需要的 Vulkan 图形功能。\n" + missing + "\n\n可尝试 OpenGL 兼容模式，或换用 1.21.4 + Krypton Wrapper。保留原世界，不要用旧版打开新版世界。")
            builder.setPositiveButton("改用 OpenGL 重试") { resolve(1) }
            builder.setNeutralButton("系统驱动重试") { resolve(2) }
            builder.setExtraButton("查看检测详情") { resolve(3) }
            builder.setNegativeButton("返回") { resolve(0) }
            builder.create()
        }
        when (action) {
            1 -> {
                val local = profile.repository.specializeVersionSetting(launchId) ?: return false
                local.graphicsBackend = "opengl"
                local.renderer = com.mio.data.Renderer.ID_MOBILEGLUES
                profile.setRendererOverride(launchId, com.mio.data.Renderer.ID_MOBILEGLUES)
                VulkanCheckManager.resetLaunchDriver()
                Toast.makeText(this, "已改用 OpenGL 兼容模式（MobileGlues）", Toast.LENGTH_LONG).show()
                return true
            }
            2 -> {
                val local = profile.repository.specializeVersionSetting(launchId) ?: return false
                local.isVKDriverSystem = true
                val system = VulkanCheckManager.check(false, null)
                if (system?.supportFor(normalizeMcVersion(gameVersion))?.isSupported == true) {
                    preferVerifiedVulkan = true
                    return true
                }
                awaitLaunchDialog(false) { resolve -> VulkanCheckDialog(this, system, false, null) { resolve(true) } }
            }
            3 -> awaitLaunchDialog(false) { resolve ->
                VulkanCheckDialog(this, capabilities, usedCustomDriver, driverName) { resolve(true) }
            }
        }
        return false
    }

    private suspend fun <T> awaitLaunchDialog(onDismiss: T, create: ((T) -> Unit) -> Dialog): T =
        suspendCancellableCoroutine { continuation ->
            val resolve = { value: T -> if (continuation.isActive) continuation.resume(value) }
            val dialog = create(resolve)
            dialog.setOnDismissListener { resolve(onDismiss) }
            continuation.invokeOnCancellation { dialog.dismiss() }
            if (continuation.isActive) dialog.show()
        }

    private fun doLaunchVersion(
        profile: Profile, versionId: String?, endpoint: com.maplecraft.ServerAddress?,
        recoveryMode: String?, recoveryAttempt: Int,
    ) {
        if (endpoint != null && JVMActivity.hasRunningSession()) {
            Toast.makeText(this, "游戏已运行，请在多人游戏中直接连接好友地址。", Toast.LENGTH_LONG).show()
            return
        }
        Versions.launch(this, profile, versionId) { launcher ->
            launcher.oneTimeServer = endpoint
            launcher.simpleInterface = dashboardEnabled || recoveryMode != null
            launcher.preferVerifiedVulkan = preferVerifiedVulkan
            launcher.preferCompatibleOpenGl = preferCompatibleOpenGl
            launcher.recoveryMode = recoveryMode
            launcher.recoveryAttempt = recoveryAttempt
        }
    }

    private fun setupAccountDisplay() {
        binding.apply {
            currentAccount = object : SimpleObjectProperty<Account?>() {
                override fun invalidated() {
                    val account = get()
                    if (account == null) {
                        accountName.stringProperty().unbind()
                        accountHint.stringProperty().unbind()
                        avatar.imageProperty().unbind()
                        accountName.text = getString(R.string.account_state_no_account)
                        accountHint.text = getString(R.string.account_state_add)
                        avatar.setBackgroundDrawable(
                            TexturesLoader.toAvatar(
                                TexturesLoader.getDefaultSkin(TextureModel.ALEX).image(),
                                ConvertUtils.dip2px(
                                    this@MainActivity, 52f
                                )
                            ).toDrawable(resources)
                        )
                    } else {
                        accountName.stringProperty()
                            .bind(BindingMapping.of(account) { obj: Account -> obj.character })
                        accountHint.stringProperty()
                            .bind(accountSubtitle(this@MainActivity, account))
                        avatar.imageProperty().unbind()
                        avatar.imageProperty().bind(
                            TexturesLoader.avatarBinding(
                                account, ConvertUtils.dip2px(
                                    this@MainActivity, 52f
                                )
                            )
                        )
                    }
                }
            }
            (currentAccount as SimpleObjectProperty<Account?>).bind(Accounts.selectedAccountProperty())
        }
    }

    fun refreshAvatar(account: Account) {
        lifecycleScope.launch {
            if (currentAccount.get() === account) {
                binding.avatar.imageProperty().unbind()
                binding.avatar.imageProperty().bind(
                    TexturesLoader.avatarBinding(
                        currentAccount.get(), ConvertUtils.dip2px(
                            this@MainActivity, 52f
                        )
                    )
                )
            }
        }
    }

    private fun loadVersion(version: String?) {
        isVersionLoading = true
        binding.versionProgress.visibility = View.VISIBLE
        profile = Profiles.getSelectedProfile()
        if (version != null && profile.repository.hasVersion(version)) {
            lifecycleScope.launch(Dispatchers.IO) {
                var game: String? = null
                runCatching {
                    game = profile.repository.getGameVersion(version)
                        .orElse(getString(R.string.message_unknown))
                }
                if (game == null) return@launch
                val libraries = StringBuilder(game)
                val analyzer = LibraryAnalyzer.analyze(
                    profile.repository.getResolvedPreservingPatchesVersion(
                        version
                    ),
                    profile.repository.getGameVersion(version).orElse(null)
                )
                for (mark in analyzer) {
                    val libraryId = mark.libraryId
                    val libraryVersion = mark.libraryVersion
                    if (libraryId == LibraryType.MINECRAFT.patchId) continue
                    if (hasStringId(
                            this@MainActivity,
                            "install_installer_" + libraryId.replace("-", "_")
                        )
                    ) {
                        libraries.append(", ").append(
                            getLocalizedText(
                                this@MainActivity,
                                "install_installer_" + libraryId.replace("-", "_")
                            )
                        )
                        if (libraryVersion != null) libraries.append(": ").append(
                            libraryVersion.replace(
                                "(?i)$libraryId".toRegex(), ""
                            )
                        )
                    }
                }
                val drawable = profile.repository.getVersionIconImage(version)
                withContext(Dispatchers.Main) {
                    isVersionLoading = false
                    binding.versionProgress.visibility = View.GONE
                    binding.versionName.text = version
                    binding.versionName.isSelected = true
                    binding.versionHint.text = libraries
                    binding.versionHint.isVisible = true
                    binding.icon.setImageDrawable(drawable)
                }
            }
        } else {
            isVersionLoading = false
            binding.versionProgress.visibility = View.GONE
            binding.versionName.text = getString(R.string.version_no_version)
            binding.versionHint.isVisible = false
            binding.icon.setImageDrawable(pixelAwareIcon(this, R.drawable.img_grass))
        }
    }

    private fun setupVersionDisplay() {
        // 选中版本变化时刷新主界面版本显示（Repository 单例 StateFlow，随 Activity 生命周期取消）
        lifecycleScope.launch {
            Profiles.selectedVersion.collect { s ->
                loadVersion(s)
            }
        }
        // 预创建版本列表 VM（selectedProfile/tick 驱动，自动加载并随版本刷新重算），
        // 主界面快速切换弹窗与版本列表页共享同一份状态
        ViewModelProvider(this).get(VersionListViewModel::class.java)
    }

    private fun accountSubtitle(context: Context, account: Account): ObservableValue<String> {
        return if (account is AuthlibInjectorAccount) {
            BindingMapping.of(account.server) { obj: AuthlibInjectorServer -> obj.name }
        } else {
            Bindings.createStringBinding({
                Accounts.getLocalizedLoginTypeName(
                    context,
                    Accounts.getAccountFactory(account)
                )
            })
        }
    }

    private fun updateColor() {
        if (isDestroyed || isFinishing) return
        binding.apply {
            start.background = createBackground()
        }
    }

    private fun createBackground(): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.TRANSPARENT)
            shape = GradientDrawable.RECTANGLE
            cornerRadius = ConvertUtils.dip2px(this@MainActivity, 8f).toFloat()
            setStroke(
                ConvertUtils.dip2px(this@MainActivity, 1f),
                ThemeEngine.getInstance().getTheme().getColor2()
            )
        }
    }

    private fun playAnim() {
        binding.apply {
            val speed = ThemeEngine.getInstance().getTheme().animationSpeed
            AnimUtil.playTranslationX(
                listOf(leftMenu),
                speed * 100L,
                -100f,
                0f
            ).forEach {
                it.interpolator(BounceInterpolator()).start()
            }
            AnimUtil.playTranslationX(
                listOf(rightMenu),
                speed * 100L,
                100f,
                0f
            ).forEach {
                it.interpolator(BounceInterpolator()).start()
            }
            AnimUtil.playTranslationY(
                listOf(start, versionCard),
                speed * 100L,
                -200f,
                0f
            ).forEachIndexed { index, objectAnimator ->
                objectAnimator.interpolator(BounceInterpolator()).startAfter((index + 1) * 100L)
            }
            AnimUtil.playTranslationY(
                listOf(home, manage, download, controller, multiplayer, setting, back),
                speed * 100L,
                -300f,
                0f
            ).forEachIndexed { index, objectAnimator ->
                objectAnimator.interpolator(BounceInterpolator()).startAfter((index + 1) * 100L)
            }
            AnimUtil.playTranslationX(
                listOf(home, manage, download, controller, multiplayer, setting, back),
                speed * 100L,
                -100f,
                0f
            ).forEachIndexed { index, objectAnimator ->
                objectAnimator.interpolator(BounceInterpolator()).startAfter((index + 1) * 100L)
            }
        }
    }

    fun checkNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            true
        } else {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_DENIED
        }
    }

    fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !ActivityCompat.shouldShowRequestPermissionRationale(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            )
        ) {
            try {
                val intent = Intent()
                intent.action = Settings.ACTION_APP_NOTIFICATION_SETTINGS
                intent.putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                intent.putExtra(Settings.EXTRA_CHANNEL_ID, applicationInfo.uid)
                startActivity(intent)
            } catch (_: Exception) {
                val intent = Intent()
                intent.action = Settings.ACTION_APPLICATION_DETAILS_SETTINGS
                intent.data = Uri.fromParts("package", packageName, null)
                startActivity(intent)
            }
        } else {
            permissionResultLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun setupLiveBackground() {
        liveBackground.setSource(FCLPath.LIVE_BACKGROUND_PATH)
        setLiveBackgroundVolume()
    }

    fun setLiveBackgroundVolume() {
        liveBackground.setVolume(sharedPreferences.getInt("videoBackgroundVolume", 100) / 100f)
    }

    private fun handleModpack(intent: Intent) {
        val path = restoredImportPath ?: intent.getStringExtra("modpack_cache_path") ?: return
        modpackHandled = true
        val file = try {
            com.maplecraft.ImportLease.requireManagedFile(cacheDir, File(path))
        } catch (error: java.io.IOException) {
            intent.removeExtra("modpack_cache_path")
            intent.removeExtra("modpack_display_name")
            restoredImportPath = null
            restoredImportName = null
            Toast.makeText(this, "待安装的整合包缓存无效，请重新选择文件", Toast.LENGTH_LONG).show()
            return
        }
        try {
            val page = LocalModpackPage(this, FCLPage.PAGE_ID_TEMP,
                if (::profile.isInitialized) profile else Profiles.getSelectedProfile(),
                file, intent.getStringExtra("modpack_display_name"), restoredImportName) {
                intent.removeExtra("modpack_cache_path")
                intent.removeExtra("modpack_display_name")
                restoredImportPath = null
                restoredImportName = null
                modpackHandled = true
            }
            importPage = page
            restoredImportPath = null
            restoredImportName = null
            binding.download.isSelected = true
            uiManager.switchUI(uiManager.downloadUI)
            uiManager.downloadUI.showTempPage(page)
        } catch (error: java.io.IOException) {
            Toast.makeText(this, "无法恢复整合包安装，请重新选择文件", Toast.LENGTH_LONG).show()
        }
    }

    private fun refreshScreenSize() {
        val width = binding.root.width
        val height = binding.root.height
        DisplayUtil.screenWidth = if (dashboardEnabled) maxOf(width, height) else width
        DisplayUtil.screenHeight = if (dashboardEnabled) minOf(width, height) else height
    }
}
