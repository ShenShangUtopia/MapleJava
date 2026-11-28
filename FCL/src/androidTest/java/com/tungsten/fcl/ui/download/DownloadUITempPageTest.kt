package com.tungsten.fcl.ui.download

import android.content.Context
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tungsten.fcl.R
import com.tungsten.fcl.activity.MainActivity
import com.maplecraft.ImportLease
import com.tungsten.fcl.setting.Profiles
import com.tungsten.fcl.ui.download.modpack.LocalModpackPage
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import com.tungsten.fclauncher.utils.FCLPath
import com.tungsten.fcllibrary.component.ui.FCLPage
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 临时页栈的挂载/卸载契约验证：
 * 弹出后视图必须【立即】离开覆盖层——留在覆盖层期间的旧页仍可接收触摸，
 * 会用该页旧模式下的回调发起操作（曾导致模组被下到光影包目录、收藏存错类别）。
 */
@RunWith(AndroidJUnit4::class)
class DownloadUITempPageTest {

    @Before
    fun setup() {
        FCLPath.loadPaths(ApplicationProvider.getApplicationContext<Context>())
    }

    private fun withDownloadUI(block: (MainActivity, DownloadUI) -> Unit) {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.use {
            val deadline = SystemClock.uptimeMillis() + 15000
            var activity: MainActivity? = null
            while (SystemClock.uptimeMillis() < deadline) {
                scenario.onActivity { activity = it }
                val a = activity
                if (a != null) {
                    var ui: DownloadUI? = null
                    InstrumentationRegistry.getInstrumentation().runOnMainSync {
                        ui = runCatching { a.uiManager.downloadUI }.getOrNull()
                    }
                    val downloadUI = ui
                    if (downloadUI != null) {
                        block(a, downloadUI)
                        return@use
                    }
                }
                Thread.sleep(100)
            }
            throw AssertionError("DownloadUI 未就绪")
        }
    }

    private fun onMain(action: () -> Unit) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(action)
    }

    @Test
    fun remoteArchiveIsReleasedByDownloadAndUpdateHostsAfterReadersFinish() {
        withDownloadUI { activity, downloadUI ->
            for (update in listOf(null, "existing")) {
                val archive = File.createTempFile("maple-import-test-", ".zip", activity.cacheDir)
                try {
                    ZipOutputStream(archive.outputStream()).use { out ->
                        out.putNextEntry(ZipEntry("modrinth.index.json"))
                        out.write("""{"formatVersion":1,"game":"minecraft","name":"Test","versionId":"1","files":[],"dependencies":{"minecraft":"1.20.1"}}""".toByteArray())
                        out.closeEntry()
                    }
                    val reader = ImportLease(activity.cacheDir, archive)
                    reader.acquire()
                    try {
                        onMain {
                            val page = LocalModpackPage.downloaded(activity, Profiles.getSelectedProfile(), update, archive)
                            if (update == null) {
                                downloadUI.showTempPage(page)
                                downloadUI.dismissTempPage(page)
                            } else {
                                val manageUI = activity.uiManager.manageUI
                                manageUI.showTempPage(page)
                                manageUI.releaseTempPages()
                                manageUI.dismissTempPage(page)
                            }
                        }
                        org.junit.Assert.assertTrue(archive.isFile)
                    } finally {
                        reader.release()
                    }
                    val deadline = SystemClock.uptimeMillis() + 10000
                    while (archive.exists() && SystemClock.uptimeMillis() < deadline) Thread.sleep(25)
                    org.junit.Assert.assertFalse("Remote archive retained after all readers finished", archive.exists())
                } finally {
                    archive.delete()
                }
            }
        }
    }

    @Test
    fun lateManifestDeliveryCannotReplaceTheNextPage() {
        withDownloadUI { activity, download ->
            onMain {
                activity.uiManager.switchUI(download)
                val selection = object : com.tungsten.fcl.ui.download.modpack.ModpackSelectionPage(
                    activity, FCLPage.PAGE_ID_TEMP, Profiles.getSelectedProfile(), null
                ) {
                    fun deliver(executor: com.tungsten.fclcore.task.AsyncTaskExecutor) {
                        onManifestFinished(executor, true,
                            """{"name":"Example","fileApi":"https://example.invalid/","addons":[{"id":"game","version":"1.20.1"}],"files":[]}""")
                    }
                }
                val completed = com.tungsten.fclcore.task.AsyncTaskExecutor(com.tungsten.fclcore.task.Task.completed("done"))
                completed.start()
                download.showTempPage(selection)
                completed.cancel()
                selection.deliver(completed)
                assertNotNull(selection.contentView.parent)
                val replacement = object : FCLPage(activity, FCLPage.PAGE_ID_TEMP, R.layout.item_remote_version) {}
                download.dismissTempPage(selection)
                download.showTempPage(replacement)
                selection.deliver(com.tungsten.fclcore.task.AsyncTaskExecutor(com.tungsten.fclcore.task.Task.completed("done")))
                assertNotNull(replacement.contentView.parent)
                download.dismissTempPage(replacement)
            }
        }
    }

    @Test
    fun dismissedTempPageViewLeavesOverlayImmediately() {
        withDownloadUI { activity, downloadUI ->
            val page = object : FCLPage(activity, FCLPage.PAGE_ID_TEMP, R.layout.item_remote_version) {}
            onMain { downloadUI.showTempPage(page) }
            assertNotNull("临时页应挂到覆盖层", page.contentView.parent)

            onMain { downloadUI.dismissCurrentTempPage() }
            // 关键断言：立即脱离视图树，不留淡出期可点击窗口
            assertNull("弹出后视图必须立即离开覆盖层（否则旧页可被误触）", page.contentView.parent)
        }
    }

    @Test
    fun dismissAllTempPagesClearsEveryView() {
        withDownloadUI { activity, downloadUI ->
            val pages = List(3) {
                object : FCLPage(activity, FCLPage.PAGE_ID_TEMP, R.layout.item_remote_version) {}
            }
            onMain { pages.forEach { downloadUI.showTempPage(it) } }
            pages.forEach { assertNotNull(it.contentView.parent) }

            onMain { downloadUI.dismissAllTempPages() }
            pages.forEach { assertNull("清栈后所有临时页视图都应离开覆盖层", it.contentView.parent) }
        }
    }
}
