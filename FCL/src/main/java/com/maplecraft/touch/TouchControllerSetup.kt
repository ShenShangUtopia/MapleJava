package com.maplecraft.touch

import android.app.Activity
import android.content.Context
import com.google.gson.JsonArray
import com.google.gson.JsonParser
import com.tungsten.fcl.R
import com.tungsten.fclcore.util.Logging
import com.tungsten.fcllibrary.component.dialog.FCLAlertDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale
import java.util.logging.Level
import kotlin.coroutines.resume

/**
 * 基岩版式触控模组 TouchController（LGPL-3.0，github.com/TouchController/TouchController）的一键安装。
 *
 * 启动器已内置它的通信桥（com.mio.touchcontroller），装上模组后触摸事件交给模组处理：
 * 点哪打哪、挖掘进度圈、飞行/游泳/骑乘时按键自动切换，比启动器层模拟更接近基岩版。
 * 模组只在运行时从 Modrinth（优先国内镜像）下载到该版本的 mods 目录，不随 APK 分发。
 *
 * 目前 Modrinth 上 26.x 只有 Fabric / NeoForge 构建，Forge 只有 1.20.1；
 * 没有兼容构建时不打扰用户，游戏内的「触摸模式（基岩版）」由启动器层实现兜底。
 */
object TouchControllerSetup {

    private const val TAG = "TouchControllerSetup"
    private const val PROJECT = "touchcontroller"
    private const val PREFS = "maple_touch_controller"

    /** 先走国内镜像再回落官方：与 BMCLAPIDownloadProvider 的映射一致 */
    private val API_BASES = listOf("https://mod.mcimirror.top/modrinth", "https://api.modrinth.com")
    private val CDN_REWRITE = "https://cdn.modrinth.com" to "https://mod.mcimirror.top"

    data class Candidate(
        val versionNumber: String,
        val fileName: String,
        val url: String,
        val sha1: String,
        val size: Long,
    )

    /** mods 目录里是否已有 TouchController（按文件名判断，启动时 ModChecker 会按 modid 再确认） */
    fun isInstalled(modsDir: File): Boolean {
        val files = modsDir.listFiles() ?: return false
        return files.any { f ->
            val n = f.name.lowercase(Locale.ROOT)
            n.contains("touchcontroller") && n.endsWith(".jar")
        }
    }

    /** 该加载器是否可能有 TouchController 构建 */
    fun isSupportedLoader(loader: String?): Boolean =
        loader?.lowercase(Locale.ROOT) in setOf("fabric", "neoforge", "forge", "quilt")

    private fun declineKey(versionId: String) = "declined:$versionId"

    fun isDeclined(context: Context, versionId: String): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(declineKey(versionId), false)

    private fun setDeclined(context: Context, versionId: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(declineKey(versionId), true).apply()
    }

    /**
     * 查找兼容构建：按 Modrinth 返回顺序（新版本在前）取第一个。
     * Quilt 可以加载 Fabric 模组，查不到 quilt 构建时回落 fabric。
     */
    suspend fun findCompatible(mcVersion: String, loader: String): Candidate? = withContext(Dispatchers.IO) {
        val loaders = when (loader.lowercase(Locale.ROOT)) {
            "quilt" -> listOf("quilt", "fabric")
            else -> listOf(loader.lowercase(Locale.ROOT))
        }
        for (l in loaders) {
            val query = "loaders=" + enc("[\"$l\"]") + "&game_versions=" + enc("[\"$mcVersion\"]")
            for (base in API_BASES) {
                val body = runCatching { httpGet("$base/v2/project/$PROJECT/version?$query") }
                    .onFailure { Logging.LOG.log(Level.INFO, "$TAG: query $base failed: ${it.message}") }
                    .getOrNull() ?: continue
                val arr = runCatching { JsonParser.parseString(body).asJsonArray }.getOrNull() ?: continue
                return@withContext pick(arr)
            }
        }
        null
    }

    private fun pick(arr: JsonArray): Candidate? {
        for (v in arr) {
            val obj = v.asJsonObject
            val files = obj.getAsJsonArray("files") ?: continue
            val file = files.firstOrNull { it.asJsonObject.get("primary")?.asBoolean == true }?.asJsonObject
                ?: files.firstOrNull()?.asJsonObject ?: continue
            val sha1 = file.getAsJsonObject("hashes")?.get("sha1")?.asString ?: continue
            return Candidate(
                versionNumber = obj.get("version_number")?.asString ?: "",
                fileName = file.get("filename").asString,
                url = file.get("url").asString,
                sha1 = sha1.lowercase(Locale.ROOT),
                size = file.get("size")?.asLong ?: -1L,
            )
        }
        return null
    }

    /** 下载并校验 sha1，成功后放进 mods 目录；先试镜像再试官方 CDN */
    suspend fun install(candidate: Candidate, modsDir: File): File = withContext(Dispatchers.IO) {
        modsDir.mkdirs()
        val target = File(modsDir, candidate.fileName)
        val temp = File(modsDir, candidate.fileName + ".part")
        val urls = buildList {
            if (candidate.url.startsWith(CDN_REWRITE.first)) {
                add(candidate.url.replaceFirst(CDN_REWRITE.first, CDN_REWRITE.second))
            }
            add(candidate.url)
        }
        var lastError: Throwable? = null
        for (u in urls) {
            try {
                download(u, temp)
                val actual = sha1(temp)
                if (actual != candidate.sha1) {
                    throw IllegalStateException("sha1 mismatch: expected ${candidate.sha1}, got $actual")
                }
                if (target.exists()) target.delete()
                if (!temp.renameTo(target)) {
                    temp.copyTo(target, overwrite = true)
                    temp.delete()
                }
                Logging.LOG.log(Level.INFO, "$TAG: installed ${candidate.fileName} (${candidate.versionNumber}) from $u")
                return@withContext target
            } catch (e: Throwable) {
                lastError = e
                temp.delete()
                Logging.LOG.log(Level.WARNING, "$TAG: download from $u failed", e)
            }
        }
        throw lastError ?: IllegalStateException("no download url")
    }

    /**
     * 启动前调用：加载器支持、未安装、用户没拒绝过、能查到兼容构建时弹窗推荐安装。
     * 返回 true 表示本次装上了（调用方无需重新扫描，ModChecker 会在启动时识别）。
     * 任何网络错误都静默放过，不阻塞启动。
     */
    suspend fun offerIfNeeded(
        activity: Activity,
        versionId: String,
        mcVersion: String,
        loader: String?,
        modsDir: File,
    ): Boolean {
        if (!isSupportedLoader(loader) || isInstalled(modsDir) || isDeclined(activity, versionId)) return false
        val candidate = runCatching { findCompatible(mcVersion, loader!!) }.getOrNull() ?: return false
        val choice = ask(activity, candidate)
        if (choice == Choice.NEVER) {
            setDeclined(activity, versionId)
            return false
        }
        if (choice != Choice.INSTALL) return false
        return try {
            install(candidate, modsDir)
            withContext(Dispatchers.Main) {
                android.widget.Toast.makeText(activity, R.string.control_bedrock_tc_installed, android.widget.Toast.LENGTH_LONG).show()
            }
            true
        } catch (e: Throwable) {
            withContext(Dispatchers.Main) {
                android.widget.Toast.makeText(activity, R.string.control_bedrock_tc_failed, android.widget.Toast.LENGTH_LONG).show()
            }
            false
        }
    }

    private enum class Choice { INSTALL, LATER, NEVER }

    private suspend fun ask(activity: Activity, candidate: Candidate): Choice = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            val sizeMb = if (candidate.size > 0) String.format(Locale.ROOT, "%.1f", candidate.size / 1048576.0) else "?"
            val message = activity.getString(R.string.control_bedrock_tc_offer_msg, sizeMb)
            FCLAlertDialog.Builder(activity)
                .setAlertLevel(FCLAlertDialog.AlertLevel.INFO)
                .setCancelable(false)
                .setTitle(activity.getString(R.string.control_bedrock_tc_offer_title))
                .setMessage(message)
                .setPositiveButton(activity.getString(R.string.control_bedrock_tc_install)) {
                    if (cont.isActive) cont.resume(Choice.INSTALL)
                }
                .setNegativeButton(activity.getString(R.string.control_bedrock_tc_later)) {
                    if (cont.isActive) cont.resume(Choice.LATER)
                }
                .setNeutralButton(activity.getString(R.string.control_bedrock_tc_never)) {
                    if (cont.isActive) cont.resume(Choice.NEVER)
                }
                .create().show()
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 20000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "MapleJava-Launcher")
        }

    private fun httpGet(url: String): String {
        val c = open(url)
        try {
            if (c.responseCode !in 200..299) throw IllegalStateException("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    private fun download(url: String, dest: File) {
        val c = open(url)
        try {
            if (c.responseCode !in 200..299) throw IllegalStateException("HTTP ${c.responseCode}")
            c.inputStream.use { input -> dest.outputStream().use { input.copyTo(it) } }
        } finally {
            c.disconnect()
        }
    }

    private fun sha1(file: File): String {
        val md = MessageDigest.getInstance("SHA-1")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
