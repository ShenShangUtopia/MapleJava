package com.tungsten.fcl.fragment

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.content.res.AppCompatResources
import androidx.lifecycle.lifecycleScope
import com.tungsten.fcl.R
import com.tungsten.fcl.activity.SplashActivity
import com.tungsten.fcl.databinding.FragmentRuntimeBinding
import com.tungsten.fcl.util.BundledRuntime
import com.tungsten.fcl.util.RuntimeUtils
import com.tungsten.fclauncher.utils.Architecture
import com.tungsten.fclauncher.utils.FCLPath
import com.tungsten.fclcore.util.Logging
import com.tungsten.fcllibrary.component.FCLFragment
import com.maplecraft.MapleVisuals
import com.tungsten.fcllibrary.component.view.FCLImageView
import com.tungsten.fcllibrary.component.view.FCLProgressBar
import com.tungsten.fcllibrary.component.view.FCLTextView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.logging.Level

class RuntimeFragment : FCLFragment(), View.OnClickListener {
    private lateinit var bind: FragmentRuntimeBinding
    var lwjgl = false
    var cacio = false
    var cacio17 = false
    var java8 = false
    var java25 = false
    var java17 = false
    var java21 = false
    var jna = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        val view = inflater.inflate(R.layout.fragment_runtime, container, false)
        bind = FragmentRuntimeBinding.bind(view)
        bind.root.background = MapleVisuals.backdrop(requireContext())
        MapleVisuals.styleButton(bind.install, true)
        bind.install.setOnClickListener(this)
        remaining = 0
        initState()
        refreshDrawables()
        updateProgress()
        val quickPlay = (activity as? SplashActivity)?.intent
            ?.getBooleanExtra(com.maplecraft.MapleHomeActivity.EXTRA_PLAY, false) == true
        if (quickPlay) {
            bind.title.text = "正在准备游戏"
            bind.runtimeParent.visibility = View.GONE
            bind.install.text = "继续准备"
            if (savedInstanceState == null) view.post {
                if (isAdded && this.view === view) bind.install.performClick()
            }
        }
        return view
    }

    private fun initState() {
        lwjgl = (activity as SplashActivity).lwjgl
        cacio = (activity as SplashActivity).cacio
        cacio17 = (activity as SplashActivity).cacio17
        java8 = (activity as SplashActivity).java8
        java17 = (activity as SplashActivity).java17
        java21 = (activity as SplashActivity).java21
        java25 = (activity as SplashActivity).java25
        jna = (activity as SplashActivity).jna
    }

    private fun refreshDrawables() {
        if (context != null) {
            val stateUpdate =
                AppCompatResources.getDrawable(requireContext(), R.drawable.ic_baseline_update_24)
            val stateDone =
                AppCompatResources.getDrawable(requireContext(), R.drawable.ic_baseline_done_24)

            stateUpdate?.setTint(0xff8a90b4.toInt())
            stateDone?.setTint(0xff4ade80.toInt())

            bind.apply {
                lwjglState.setBackgroundDrawable(if (lwjgl) stateDone else stateUpdate)
                cacioState.setBackgroundDrawable(if (cacio) stateDone else stateUpdate)
                cacio17State.setBackgroundDrawable(if (cacio17) stateDone else stateUpdate)
                java8State.setBackgroundDrawable(if (java8) stateDone else stateUpdate)
                java17State.setBackgroundDrawable(if (java17) stateDone else stateUpdate)
                java21State.setBackgroundDrawable(if (java21) stateDone else stateUpdate)
                java25State.setBackgroundDrawable(if (java25) stateDone else stateUpdate)
                jnaState.setBackgroundDrawable(if (jna) stateDone else stateUpdate)
            }
        }
    }

    private fun readiness() = listOf(lwjgl, cacio, cacio17, java8, java17, java21, java25, jna)

    private fun updateProgress() {
        val components = readiness()
        val ready = components.count { it }
        bind.runtimeMeter.max = components.size
        bind.runtimeMeter.progress = ready
        bind.runtimeCount.text = getString(R.string.maple_runtime_progress, ready, components.size)
    }

    private var remaining = 0
    private val failedComponents = mutableListOf<String>()

    private fun install() {
        if (remaining != 0) return
        remaining = readiness().count { !it }
        if (remaining == 0) {
            bind.root.visibility = View.GONE
            (activity as SplashActivity).enterLauncher()
            return
        }
        failedComponents.clear()
        bind.install.isEnabled = false
        val assetContext = requireContext().applicationContext
        bind.apply {
            if (!lwjgl) {
                launchInstall(BundledRuntime.LWJGL, lwjglState, lwjglProgress, lwjglDetail, { lwjgl = true }) {
                    RuntimeUtils.install(assetContext, FCLPath.LWJGL_DIR, "app_runtime/lwjgl", it)
                }
            }
            if (!cacio) {
                launchInstall(BundledRuntime.CACIO, cacioState, cacioProgress, cacioDetail, { cacio = true }) {
                    RuntimeUtils.install(
                        assetContext,
                        FCLPath.CACIOCAVALLO_8_DIR,
                        "app_runtime/caciocavallo",
                        it
                    )
                }
            }
            if (!cacio17) {
                launchInstall(BundledRuntime.CACIO17, cacio17State, cacio17Progress, cacio17Detail, { cacio17 = true }) {
                    RuntimeUtils.install(
                        assetContext,
                        FCLPath.CACIOCAVALLO_17_DIR,
                        "app_runtime/caciocavallo17",
                        it
                    )
                }
            }
            if (!java8) {
                launchInstall(BundledRuntime.JAVA8, java8State, java8Progress, java8Detail, { java8 = true }) {
                    RuntimeUtils.installJava(assetContext, FCLPath.JAVA_8_PATH, "app_runtime/java/jre8", it)
                }
            }
            if (!java17) {
                launchInstall(BundledRuntime.JAVA17, java17State, java17Progress, java17Detail, { java17 = true }) {
                    RuntimeUtils.installJava(
                        assetContext,
                        FCLPath.JAVA_17_PATH,
                        "app_runtime/java/jre17",
                        it
                    )
                }
            }
            if (!java21) {
                launchInstall(BundledRuntime.JAVA21, java21State, java21Progress, java21Detail, { java21 = true }) {
                    RuntimeUtils.installJava(
                        assetContext,
                        FCLPath.JAVA_21_PATH,
                        "app_runtime/java/jre21",
                        it
                    )
                }
            }
            if (!java25) {
                launchInstall(BundledRuntime.JAVA25, java25State, java25Progress, java25Detail, { java25 = true }) {
                    RuntimeUtils.installJava(
                        assetContext,
                        FCLPath.JAVA_25_PATH,
                        "app_runtime/java/jre25",
                        it
                    )
                }
            }
            if (!jna) {
                launchInstall(BundledRuntime.JNA, jnaState, jnaProgress, jnaDetail, { jna = true }) {
                    RuntimeUtils.installJna(assetContext, FCLPath.JNA_PATH, "app_runtime/jna", it)
                }
            }
        }
    }

    private fun launchInstall(
        component: BundledRuntime,
        state: FCLImageView,
        progress: FCLProgressBar,
        detail: FCLTextView,
        markDone: () -> Unit,
        block: (RuntimeUtils.InstallListener) -> Unit
    ) {
        var finished = false
        val listener = createListener(detail) { !finished }
        state.visibility = View.GONE
        progress.visibility = View.VISIBLE
        viewLifecycleOwner.lifecycleScope.launch {
            val error = withContext(Dispatchers.IO) {
                runCatching { component.ensureInstalled { block(listener) } }.exceptionOrNull()
            }
            finished = true
            state.visibility = View.VISIBLE
            progress.visibility = View.GONE
            detail.visibility = View.GONE
            if (error != null) {
                // 异常 message 可能为空（如 ROM 层 IO 错误），仅 toString 无法定位，须落日志并展示完整栈
                Logging.LOG.log(Level.SEVERE, "Failed to install runtime component: ${component.component}", error)
                failedComponents.add(component.component)
            } else {
                markDone()
            }
            refreshDrawables()
            updateProgress()
            remaining--
            if (remaining == 0) {
                bind.install.isEnabled = true
                if (failedComponents.isEmpty()) {
                    bind.root.visibility = View.GONE
                    (activity as SplashActivity).enterLauncher()
                } else {
                    showErrorDialog(getString(R.string.maple_runtime_failed) + "\n\n" +
                        failedComponents.joinToString())
                }
            }
        }
    }

    private fun createListener(detail: FCLTextView, active: () -> Boolean): RuntimeUtils.InstallListener {
        val mainHandler = Handler(Looper.getMainLooper())
        var lastUpdateTime = 0L
        fun post(text: String, force: Boolean = false) {
            val now = SystemClock.elapsedRealtime()
            // 节流，避免解压大量小文件时刷爆主线程消息队列；阶段文案不节流
            if (!force && now - lastUpdateTime < DETAIL_UPDATE_INTERVAL_MS) return
            lastUpdateTime = now
            mainHandler.post {
                if (isAdded && view != null && active()) {
                    detail.text = text
                    detail.visibility = View.VISIBLE
                }
            }
        }
        return object : RuntimeUtils.InstallListener {
            override fun onUpdate(detailText: String) {
                post(detailText)
            }

            override fun onStage(resId: Int) {
                post(detail.context.getString(resId), force = true)
            }
        }
    }

    override fun onClick(view: View) {
        if (view === bind.install) {
            val deviceArch = Architecture.archAsString(Architecture.getApplicationArchitecture())
            if (!isJavaArchSupported(deviceArch)) {
                showErrorDialog(
                    getString(
                        R.string.missing_runtime_arch_files,
                        deviceArch,
                        "MapleJava-0.7.0-$deviceArch.apk",
                        "MapleJava-0.7.0-all.apk"
                    )
                )
                return
            }
            install()
        }
    }

    private fun isJavaArchSupported(arch: String): Boolean {
        try {
            val javaDirs = listOf("jre8", "jre17", "jre21", "jre25")
            val assetManager = requireContext().assets
            var supportedCount = 0
            for (javaDir in javaDirs) {
                val dirPath = "app_runtime/java/$javaDir"
                val files = assetManager.list(dirPath)
                if (files != null) {
                    val expectedFile = "bin-$arch.tar.xz"
                    if (files.contains(expectedFile)) {
                        supportedCount++
                    }
                }
            }
            return supportedCount > 0
        } catch (e: Exception) {
            Logging.LOG.log(Level.SEVERE, "Failed to check runtime arch support", e)
            showErrorDialog(Log.getStackTraceString(e))
            return false
        }
    }

    private fun showErrorDialog(message: String) {
        context?.let {
            MapleVisuals.dialog(it).setTitle("游戏准备未完成").setMessage(message)
                .setPositiveButton("重试准备") { _, _ -> bind.install.performClick() }
                .setNegativeButton("返回", null).show()
        }
    }

    companion object {
        private const val DETAIL_UPDATE_INTERVAL_MS = 50L
    }
}

