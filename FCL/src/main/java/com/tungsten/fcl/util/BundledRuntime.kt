package com.tungsten.fcl.util

import com.tungsten.fclauncher.utils.FCLPath
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Each bundled component owns a directory shared by all launcher activities. */
internal class RuntimeInstallGate {
    private val mutex = Mutex()

    fun check(ready: () -> Boolean): Boolean {
        if (!mutex.tryLock()) return false
        try {
            return ready()
        } finally {
            mutex.unlock()
        }
    }

    suspend fun ensure(ready: () -> Boolean, install: () -> Unit) {
        mutex.withLock {
            if (!ready()) install()
        }
    }
}

internal enum class BundledRuntime(val component: String, private val ready: () -> Boolean) {
    LWJGL("lwjgl", {
        RuntimeUtils.isLatest(FCLPath.LWJGL_DIR + "/3.3.3", "/assets/app_runtime/lwjgl/3.3.3") &&
            RuntimeUtils.isLatest(FCLPath.LWJGL_DIR + "/3.4.1", "/assets/app_runtime/lwjgl/3.4.1")
    }),
    CACIO("caciocavallo", { RuntimeUtils.isLatest(FCLPath.CACIOCAVALLO_8_DIR, "/assets/app_runtime/caciocavallo") }),
    CACIO17("caciocavallo17", { RuntimeUtils.isLatest(FCLPath.CACIOCAVALLO_17_DIR, "/assets/app_runtime/caciocavallo17") }),
    JAVA8("jre8", { RuntimeUtils.isJavaLatest(FCLPath.JAVA_8_PATH, "/assets/app_runtime/java/jre8") }),
    JAVA17("jre17", { RuntimeUtils.isJavaLatest(FCLPath.JAVA_17_PATH, "/assets/app_runtime/java/jre17") }),
    JAVA21("jre21", { RuntimeUtils.isJavaLatest(FCLPath.JAVA_21_PATH, "/assets/app_runtime/java/jre21") }),
    JAVA25("jre25", { RuntimeUtils.isJavaLatest(FCLPath.JAVA_25_PATH, "/assets/app_runtime/java/jre25") }),
    JNA("jna", { RuntimeUtils.isLatest(FCLPath.JNA_PATH, "/assets/app_runtime/jna") });

    private val gate = RuntimeInstallGate()

    fun isReady(): Boolean = gate.check(ready)

    suspend fun ensureInstalled(install: () -> Unit) = gate.ensure(ready, install)
}
