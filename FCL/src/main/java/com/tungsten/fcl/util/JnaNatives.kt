package com.tungsten.fcl.util

import android.content.Context
import com.tungsten.fclauncher.utils.Architecture
import com.tungsten.fclauncher.utils.FCLPath
import com.tungsten.fclcore.util.Logging
import com.tungsten.fclcore.util.io.NetworkUtils
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.logging.Level
import java.util.zip.ZipFile

/**
 * JNA natives 兜底。MC 升级引入 assets 未携带的 JNA 版本时（如 26.4 快照的 5.19.1），
 * jna.boot.library.path 指向的 RUNTIME_DIR/jna/<版本> 会缺失 libjnidispatch.so，
 * JNA 转而从 jar 内抽取 glibc 链接的桌面版 so，在 Android 上 dlopen 必然失败。
 * 此处保证该 so 存在：优先复制 APK 内 assets（应对未触发重装的升级），缺失再从
 * Maven Central 的 jna-<版本>.aar 提取当前架构 natives。全程失败仅记日志，不阻塞启动。
 */
object JnaNatives {

    private const val AAR_PATH = $$"net/java/dev/jna/jna/%1$s/jna-%1$s.aar"

    /**
     * Maven Central 镜像候选，按国内可达性排序，均为 central 原始路径的直通代理。
     * 注意 BMCLAPI 的 /maven 只代理启动器常用产物，不含 aar，不可作候选。
     */
    private val MIRRORS = listOf(
        "https://maven.aliyun.com/repository/central/",
        "https://repo.huaweicloud.com/repository/maven/",
        "https://repo1.maven.org/maven2/",
    )

    private var indexedApk: String? = null
    private var bundledSizes: Map<String, Long> = emptyMap()

    @Synchronized
    internal fun bundledSize(apk: String, asset: String): Long? {
        if (indexedApk != apk) {
            bundledSizes = try {
                ZipFile(apk).use { zip ->
                    zip.entries().asSequence()
                        .filter { it.name.startsWith("assets/app_runtime/jna/") && it.name.endsWith("/libjnidispatch.so") }
                        .associate { it.name to it.size }
                }
            } catch (_: IOException) {
                return null
            }
            indexedApk = apk
        }
        return bundledSizes["assets/$asset"]
    }

    @JvmStatic
    fun ensureNativeLibrary(context: Context, jnaVersion: String?) {
        if (jnaVersion.isNullOrEmpty()) {
            return
        }
        val abi = Architecture.archAsStringAndroid(Architecture.getApplicationArchitecture())
        val directory = JnaLibraryDirectory.resolve(File(FCLPath.JNA_PATH), jnaVersion) ?: return
        val target = File(directory, JnaLibraryDirectory.LIBRARY)
        val asset = "app_runtime/jna/$jnaVersion/natives/$abi/libjnidispatch.so"
        try {
            val available = prepareLocalNative(target, bundledSize(context.applicationInfo.sourceDir, asset)) {
                try {
                    context.assets.open(asset)
                } catch (_: IOException) {
                    null
                }
            }
            if (!available) {
                downloadFromMavenCentral(jnaVersion, abi, target)
                Logging.LOG.log(Level.INFO, "JNA natives downloaded from Maven Central: $jnaVersion/$abi")
            }
        } catch (e: IOException) {
            Logging.LOG.log(Level.WARNING, "Unable to provide JNA natives $jnaVersion, will fall back to JNA's own resolution", e)
        }
    }

    internal fun prepareLocalNative(target: File, expectedSize: Long?, openAsset: () -> InputStream?): Boolean {
        val size = target.length()
        if (target.isFile && size > 0 && (expectedSize == null || size == expectedSize)) return true
        val input = openAsset() ?: return false
        input.use {
            val directory = target.parentFile ?: throw IOException("Missing JNA destination directory")
            if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) {
                throw IOException("Unable to create JNA destination directory")
            }
            val tmp = File.createTempFile("jnidispatch-", ".tmp", directory)
            try {
                copy(input, tmp)
                if (tmp.length() == 0L || (expectedSize != null && tmp.length() != expectedSize)) {
                    throw IOException("Incomplete bundled JNA native library")
                }
                move(tmp, target)
            } finally {
                tmp.delete()
            }
        }
        return true
    }

    private fun downloadFromMavenCentral(jnaVersion: String, abi: String, target: File) {
        val versionDir = target.parentFile
        versionDir?.mkdirs()
        val aar = File.createTempFile("jna-", ".aar.tmp", versionDir)
        try {
            var failure: IOException? = null
            for (mirror in MIRRORS) {
                val url = mirror + String.format(AAR_PATH, jnaVersion)
                try {
                    download(NetworkUtils.toURL(url), aar)
                    extract(aar, "jni/$abi/libjnidispatch.so", target)
                    return
                } catch (e: IOException) {
                    Logging.LOG.log(Level.WARNING, "JNA natives mirror unavailable: $url", e)
                    failure = e
                }
            }
            throw failure ?: IOException("No Maven Central mirror available")
        } finally {
            aar.delete()
        }
    }

    internal fun download(url: URL, dest: File, open: (URL) -> HttpURLConnection = NetworkUtils::createHttpConnection) {
        var current = url
        for (hop in 0..20) {
            if (!current.protocol.equals("https", ignoreCase = true)) throw IOException("HTTPS required for JNA mirrors")
            val conn = open(current)
            try {
                conn.instanceFollowRedirects = false
                conn.connectTimeout = 8000
                conn.readTimeout = 20000
                when (val code = conn.responseCode) {
                    HttpURLConnection.HTTP_OK -> {
                        conn.inputStream.use { copy(it, dest) }
                        return
                    }
                    300, 301, 302, 303, 307, 308 -> {
                        val location = conn.getHeaderField("Location")
                        if (location.isNullOrBlank()) throw IOException("Missing JNA redirect location")
                        current = URL(current, NetworkUtils.encodeLocation(location))
                    }
                    else -> {
                        conn.errorStream?.close()
                        throw IOException("HTTP $code from JNA mirror")
                    }
                }
            } finally {
                conn.disconnect()
            }
        }
        throw IOException("Too many JNA mirror redirects")
    }

    private fun extract(aar: File, entryName: String, target: File) {
        val tmp = File.createTempFile("jnidispatch-", ".tmp", target.parentFile)
        try {
            ZipFile(aar).use { zip ->
                val entry = zip.getEntry(entryName)
                    ?: throw IOException("Entry not found in ${aar.name}: $entryName")
                zip.getInputStream(entry).use { copy(it, tmp) }
                move(tmp, target)
            }
        } finally {
            tmp.delete()
        }
    }

    private fun copy(input: InputStream, dest: File) {
        FileOutputStream(dest).use { output ->
            input.copyTo(output, DEFAULT_BUFFER_SIZE)
        }
    }

    private fun move(source: File, target: File) {
        Files.move(source.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }
}

