package com.tungsten.fcl.ui.manage

import android.content.Context
import android.provider.OpenableColumns
import android.view.View
import com.maplecraft.ImportProgressDialog
import com.maplecraft.StreamImport
import com.tungsten.fcllibrary.browser.SelectedFile
import java.io.InterruptedIOException
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.mio.util.getLocalizedText
import com.mio.util.showErrorDialog
import com.tungsten.fcl.R
import com.tungsten.fcl.activity.MainActivity
import com.tungsten.fcl.databinding.PageManageWorldBinding
import com.tungsten.fcl.setting.Profile
import com.tungsten.fcl.ui.manage.ManageUI.VersionLoadable
import com.tungsten.fclauncher.utils.FCLPath
import com.tungsten.fclcore.fakefx.beans.Observable
import com.tungsten.fclcore.fakefx.beans.property.BooleanProperty
import com.tungsten.fclcore.fakefx.beans.property.ListProperty
import com.tungsten.fclcore.fakefx.beans.property.SimpleBooleanProperty
import com.tungsten.fclcore.fakefx.beans.property.SimpleListProperty
import com.tungsten.fclcore.fakefx.collections.FXCollections
import com.tungsten.fclcore.game.World
import com.tungsten.fclcore.task.Task
import com.tungsten.fclcore.util.Logging
import com.tungsten.fclcore.util.io.UnsafeArchiveEntryException
import com.tungsten.fclcore.util.versioning.GameVersionNumber
import com.tungsten.fcllibrary.component.dialog.EditDialog
import com.tungsten.fcllibrary.component.dialog.FCLAlertDialog
import com.tungsten.fcllibrary.component.ui.FCLPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path
import java.util.logging.Level
import java.util.stream.Collectors
import kotlin.coroutines.resume
import kotlin.io.path.pathString

class WorldListPage(context: Context?, id: Int) : FCLPage(context, id, R.layout.page_manage_world), VersionLoadable, View.OnClickListener {
    private val itemsProperty: ListProperty<WorldListItem> =
        SimpleListProperty(FXCollections.observableArrayList())

    private val showAll: BooleanProperty = SimpleBooleanProperty(this, "showAll", false)

    private lateinit var savesDir: Path
    private var worlds: MutableList<World?> = mutableListOf()
    private var profile: Profile? = null
    private var id: String? = null
    private var gameVersion: String? = null
    private lateinit var binding: PageManageWorldBinding

    init {
        create()
    }

    fun create() {
        binding = PageManageWorldBinding.bind(contentView)

        showAll.addListener { _: Observable? ->
            val selectedVersion = gameVersion?.let { GameVersionNumber.asGameVersion(it) }
            itemsProperty.setAll(
                worlds.stream()
                    .filter { world: World? -> isShowAll() || world!!.gameVersion == null
                            || (selectedVersion != null && world.gameVersion!!.compareTo(selectedVersion) == 0) }
                    .map { it: World? ->
                        WorldListItem(
                            context,
                            activity,
                            it
                        )
                    }.collect(
                        Collectors.toList()
                    )
            )
        }

        binding.showAll.addCheckedChangeListener()
        binding.showAll.checkProperty().bindBidirectional(showAll)
        binding.add.setOnClickListener(this)
        binding.refresh.setOnClickListener(this)
        binding.fixPrivate.setOnClickListener(this)

        val adapter = WorldListAdapter(context)
        adapter.listProperty().bind(itemsProperty)
        binding.recyclerView.setLayoutManager(LinearLayoutManager(context))
        binding.recyclerView.setAdapter(adapter)
    }


    override fun loadVersion(profile: Profile, version: String?) {
        // null 是合法分发（切到未选版本 Profile 的瞬态）：本页内容依赖具体版本，保持现状等下一个真实版本分发
        if (version == null) {
            return
        }
        this.profile = profile
        this.id = version
        this.savesDir = profile.repository.getRunDirectory(id).toPath().resolve("saves")
        refresh()
    }

    override fun onClick(v: View?) {
        when (v) {
            binding.add -> add()
            binding.refresh -> refresh()
            binding.fixPrivate -> {
                // use 关闭 Files.walk 的目录流，避免文件描述符泄漏
                Files.walk(savesDir).use { stream ->
                    stream.forEach { path ->
                        Files.setAttribute(
                            path,
                            "unix:mode",
                            1535
                        )
                    }
                }
                Toast.makeText(context, R.string.message_success, Toast.LENGTH_LONG).show()
            }
        }
    }

    fun refresh() {
        if (profile == null || id == null) return
        setLoading(true)
        MainActivity.getInstance().lifecycleScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    gameVersion = profile!!.repository.getGameVersion(id).orElse(null)
                    World.getWorlds(
                        savesDir
                    )
                }
            }.getOrElse {
                worlds.clear()
                return@launch
            }
            setLoading(false)
            worlds.clear()
            worlds.addAll(result)
            val selectedVersion = gameVersion?.let { GameVersionNumber.asGameVersion(it) }
            itemsProperty.setAll(
                result.stream()
                    .filter { isShowAll() || it.gameVersion == null
                            || (selectedVersion != null && it.gameVersion!!.compareTo(selectedVersion) == 0) }
                    .map {
                        WorldListItem(
                            context,
                            activity,
                            it
                        )
                    }.collect(
                        Collectors.toList()
                    )
            )
            if (savesDir.pathString.startsWith(FCLPath.PRIVATE_COMMON_DIR) or savesDir.pathString.contains(
                    "/Android/data/${context.applicationInfo.packageName}/"
                )
            ) {
                if (worlds.isNotEmpty())
                    binding.fixPrivate.visibility = View.VISIBLE
            } else {
                binding.fixPrivate.visibility = View.GONE
            }
        }
    }

    private fun setLoading(loading: Boolean) {
        binding.progress.visibility = if (loading) View.VISIBLE else View.GONE
        binding.recyclerView.visibility = if (loading) View.GONE else View.VISIBLE
        binding.showAll.setEnabled(!loading)
        binding.add.setEnabled(!loading)
        binding.refresh.setEnabled(!loading)
    }

    fun add() {
        val destination = savesDir
        MainActivity.getInstance().fileLauncher.launchSingleSelection(null, listOf(".zip")) {
            val selected = it?.firstOrNull() ?: return@launchSingleSelection
            // content:// 的复制放到后台并显示进度；之前在主线程整份复制，大存档会卡死且吞掉复制错误
            installWorld(selected, destination)
        }
    }

    private fun querySize(selected: SelectedFile): Long {
        selected.file?.let { return it.length() }
        return try {
            context.contentResolver.query(selected.uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                val i = c.getColumnIndex(OpenableColumns.SIZE)
                if (i >= 0 && c.moveToFirst() && !c.isNull(i)) c.getLong(i) else -1L
            } ?: -1L
        } catch (_: Exception) {
            -1L
        }
    }

    private fun stageLabel(stage: World.InstallStage): String = when (stage) {
        World.InstallStage.READING -> "第 1/4 步 · 读取存档大小"
        World.InstallStage.EXTRACTING -> "第 2/4 步 · 解压世界文件"
        World.InstallStage.CHECKING -> "第 3/4 步 · 校验存档"
        World.InstallStage.PUBLISHING -> "第 4/4 步 · 放入存档列表"
    }

    private fun installWorld(selected: SelectedFile, destination: Path) {
        // Only accept one world file because user is required to confirm the new world name
        // Or too many input dialogs are popped.
        val owner = MainActivity.getInstance()
        owner.lifecycleScope.launch(Dispatchers.Main) {
            val context = owner
            val job = coroutineContext.job
            val reading = ImportProgressDialog(context, context.getString(R.string.world_add)).show()
            var visibleProgress = reading
            var copied: File? = null
            var readingSource = false
            try {
                val world = runCatching {
                    withContext(Dispatchers.IO) {
                        val local = selected.file ?: run {
                            readingSource = true
                            val size = querySize(selected)
                            val dest = Files.createTempFile(File(FCLPath.CACHE_DIR).toPath(), "world-import-", ".zip").toFile()
                            copied = dest
                            reading.update("正在复制所选文件", 0, size)
                            StreamImport.copy(selected.openInputStream(context), dest.toPath(), size,
                                { reading.isCancelled || !job.isActive }) { done -> reading.update("正在复制所选文件", done, size) }
                            readingSource = false
                            dest
                        }
                        if (reading.isCancelled) throw InterruptedIOException("已取消")
                        reading.update("正在读取存档信息", 0, 0)
                        World(local.toPath())
                    }
                }.getOrElse {
                    if (it is CancellationException) throw it
                    reading.dismiss()
                    if (owner.isFinishing || owner.isDestroyed) return@launch
                    if (it is InterruptedIOException || reading.isCancelled) {
                        Toast.makeText(context, "已取消导入，原有存档未改动", Toast.LENGTH_SHORT).show()
                        return@launch
                    }
                    if (readingSource) {
                        Logging.LOG.log(Level.WARNING, "Unable to read selected world ${selected.path}", it)
                        val message = when (it) {
                            is SecurityException -> "文件读取授权已失效，请重新选择"
                            is StreamImport.SizeMismatchException -> it.message
                            else -> "无法读取所选文件，请重新选择或先复制到手机存储"
                        }
                        showErrorDialog(context, message ?: "无法读取所选文件")
                        return@launch
                    }
                    Logging.LOG.log(Level.WARNING, "Unable to parse world file ${selected.path}", it)
                    val builder1 = FCLAlertDialog.Builder(context)
                    builder1.setCancelable(false)
                    builder1.setAlertLevel(FCLAlertDialog.AlertLevel.ALERT)
                    builder1.setMessage(context.getString(R.string.world_import_invalid))
                    builder1.setNegativeButton(
                        context.getString(R.string.dialog_positive),
                        null
                    )
                    builder1.create().show()
                    return@launch
                }
                reading.dismiss()
                val name = showEditDialog(world.worldName, owner) ?: return@launch
                val progress = ImportProgressDialog(context, "导入存档「$name」").show()
                visibleProgress = progress
                runCatching {
                    withContext(Dispatchers.IO) {
                        world.install(destination, name, { progress.isCancelled || !job.isActive }) { stage, done, total ->
                            progress.update(stageLabel(stage), done, total)
                        }
                    }
                }.also {
                    progress.dismiss()
                }.onFailure {
                    if (it is CancellationException) throw it
                    if (owner.isFinishing || owner.isDestroyed) return@onFailure
                    if (it is InterruptedIOException || progress.isCancelled) {
                        Toast.makeText(context, "已取消导入，原有存档未改动，可用同名再试", Toast.LENGTH_LONG).show()
                        return@onFailure
                    }
                    if (it is World.NotEnoughSpaceException) {
                        showErrorDialog(context, "存储空间不足：需要 " + ImportProgressDialog.ImportProgressText.size(it.required) +
                                "，可用 " + ImportProgressDialog.ImportProgressText.size(it.available) + "。清理后再试，什么都没有写入。")
                        return@onFailure
                    }
                    val error = when (it) {
                        is UnsafeArchiveEntryException -> it.localizedMessage
                        is FileAlreadyExistsException -> context.getString(
                            R.string.world_import_failed,
                            context.getString(R.string.world_import_already_exists)
                        )
    
                        is IOException if it.cause is InvalidPathException -> getLocalizedText(
                            context,
                            context.getString(R.string.install_new_game_malformed)
                        )
    
                        else -> getLocalizedText(
                            context,
                            it.javaClass.getName() + ": " + it.localizedMessage
                        )
                    }
                    showErrorDialog(context, error)
                }.onSuccess {
                    Toast.makeText(context, "已导入「$name」", Toast.LENGTH_SHORT).show()
                    if (savesDir == destination) refresh()
                }
            } finally {
                visibleProgress.dismiss()
                copied?.delete()
            }
        }
    }

    private suspend fun showEditDialog(worldName: String, owner: Context): String? =
        suspendCancellableCoroutine {
            val dialog = EditDialog(owner, worldName) { name ->
                it.resume(name)
            }
            dialog.onCancelListener = {
                it.resume(null)
            }
            dialog.show()
            it.invokeOnCancellation {
                dialog.dismiss()
            }
        }

    fun isShowAll(): Boolean {
        return showAll.get()
    }
}
