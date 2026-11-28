package com.tungsten.fcl.setting;

import static com.tungsten.fcl.util.FXUtils.onInvalidating;
import static com.tungsten.fclcore.fakefx.collections.FXCollections.observableArrayList;

import com.google.gson.JsonParseException;
import com.tungsten.fcl.control.data.ControlViewGroup;
import com.tungsten.fcl.util.Constants;
import com.tungsten.fclauncher.utils.FCLPath;
import com.tungsten.fclcore.fakefx.beans.Observable;
import com.tungsten.fclcore.fakefx.beans.property.ReadOnlyListProperty;
import com.tungsten.fclcore.fakefx.beans.property.ReadOnlyListWrapper;
import com.tungsten.fclcore.fakefx.collections.ObservableList;
import com.tungsten.fclcore.task.Schedulers;
import com.tungsten.fclcore.util.Logging;
import com.tungsten.fclcore.util.io.FileUtils;
import com.tungsten.fclcore.util.io.IOUtils;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Level;
import java.util.stream.Collectors;

public class Controllers {

    private Controllers() {
    }

    private static final ObservableList<Controller> controllers = observableArrayList(controller -> new Observable[]{controller});
    private static final ReadOnlyListWrapper<Controller> controllersWrapper = new ReadOnlyListWrapper<>(controllers);
    public static Controller DEFAULT_CONTROLLER;

    /**
     * 列表结构操作与初始化互斥：init 在后台线程执行（启动预初始化），
     * 主线程读路径与 init 并发时通过该锁串行化，避免双重扫描与列表结构竞争。
     */
    private static final Object LOCK = new Object();

    private static final List<Runnable> CALLBACKS = new CopyOnWriteArrayList<>();

    public static void checkControllers() {
        synchronized (LOCK) {
            if (controllers.contains(null)) {
                controllers.remove(null);
            }
            if (controllers.isEmpty()) {
                try {
                    if (DEFAULT_CONTROLLER == null) {
                        String str = IOUtils.readFullyAsString(Controllers.class.getResourceAsStream("/assets/controllers/00000000.json"));
                        // assets 默认控制器保持完整解析（列表为空场景罕见，一次可接受）
                        DEFAULT_CONTROLLER = Controller.GSON.fromJson(str, Controller.class);
                    }
                    // 必须同步写盘：异步保存未落盘前磁盘上没有布局文件，紧随的扫描会拿到空结果，
                    // 后续兜底逻辑会反复触发保存与清理
                    DEFAULT_CONTROLLER.saveToDiskSync();
                } catch (IOException e) {
                    Logging.LOG.log(Level.SEVERE, "Failed to generate default controller!", e.getMessage());
                }
                addControllersFromDisk();
            }
        }
    }

    /**
     * True if {@link #init()} hasn't been called.
     */
    private static boolean initialized = false;

    public static boolean isInitialized() {
        return initialized;
    }

    private static void updateControllerStorages() {
        // don't update the underlying storage before data loading is completed
        // otherwise it might cause data loss
        if (!initialized)
            return;
        // update storage
        File[] files = new File(FCLPath.CONTROLLER_DIR).listFiles();
        if (files != null) {
            List<String> fileNames = controllers.stream().map(Controller::getFileName).collect(Collectors.toList());
            for (File file : files) {
                // 仅对不在内存列表的布局 json 做孤儿清理：列表加载不完整时（初始化竞态/解析失败），
                // 直接删除会永久丢失用户布局，故改名为 .bak 保留数据；
                // 其余文件（.tmp 在途临时文件、styles/input 等目录）一律不动
                if (file.isFile() && file.getName().endsWith(".json") && !fileNames.contains(file.getName())) {
                    file.renameTo(new File(file.getParentFile(), file.getName() + ".bak"));
                }
            }
        }
        for (Controller controller : controllers) {
            controller.saveToDisk();
        }
    }

    static {
        controllers.addListener(onInvalidating(Controllers::updateControllerStorages));
        controllers.addListener(onInvalidating(Controllers::checkControllers));
    }

    public static void init() {
        synchronized (LOCK) {
            if (initialized)
                return;

            installBuiltinPresets();
            addControllersFromDisk();
            checkControllers();

            initialized = true;
        }
        CALLBACKS.forEach(callback -> Schedulers.androidUIThread().execute(callback));
        CALLBACKS.clear();
    }

    /** 内置预设布局（assets/controllers/&lt;id&gt;.json），老用户升级后也能在布局列表里看到 */
    private static final String[] BUILTIN_PRESETS = {"4d424554", "4d424543"};
    /** 记录已补装过的预设 id：用户删掉某个预设后不再自动加回来 */
    private static final String PRESET_MARKER = ".builtin_presets";

    private static void installBuiltinPresets() {
        File dir = new File(FCLPath.CONTROLLER_DIR);
        if (!dir.isDirectory() && !dir.mkdirs()) return;
        File marker = new File(dir, PRESET_MARKER);
        List<String> installed = new ArrayList<>();
        try {
            if (marker.isFile()) {
                for (String line : IOUtils.readFullyAsString(new java.io.FileInputStream(marker)).split("\n")) {
                    if (!line.trim().isEmpty()) installed.add(line.trim());
                }
            }
        } catch (IOException e) {
            Logging.LOG.log(Level.WARNING, "Failed to read builtin preset marker", e);
        }
        boolean changed = false;
        for (String id : BUILTIN_PRESETS) {
            File target = new File(dir, id + ".json");
            byte[] asset;
            try (java.io.InputStream in = Controllers.class.getResourceAsStream("/assets/controllers/" + id + ".json")) {
                if (in == null) continue;
                asset = IOUtils.readFullyWithoutClosing(in);
            } catch (IOException e) {
                Logging.LOG.log(Level.WARNING, "Failed to read builtin preset " + id, e);
                continue;
            }
            try {
                if (!installed.contains(id)) {
                    if (!target.exists()) {
                        java.nio.file.Files.write(target.toPath(), asset);
                    }
                    installed.add(id);
                    changed = true;
                } else if (target.isFile() && !installed.contains(id + EDITED_SUFFIX)) {
                    // 预设升级：玩家没用编辑器改过、且磁盘版本号更低时换成新版，旧文件改名为 .bak 留底；
                    // 改过的保留玩家版本，想要新版可在游戏菜单点「恢复默认」
                    int diskVersion = presetVersionCode(java.nio.file.Files.readAllBytes(target.toPath()));
                    int assetVersion = presetVersionCode(asset);
                    if (assetVersion > diskVersion) {
                        File backup = new File(dir, id + ".json.v" + diskVersion + ".bak");
                        if (backup.exists() || target.renameTo(backup)) {
                            java.nio.file.Files.write(target.toPath(), asset);
                        }
                    }
                }
                // 已在标记里但文件不存在：玩家删过，不再加回
            } catch (IOException e) {
                Logging.LOG.log(Level.WARNING, "Failed to install builtin preset " + id, e);
            }
        }
        if (changed) {
            try {
                FileUtils.writeText(marker, String.join("\n", installed));
            } catch (IOException e) {
                Logging.LOG.log(Level.WARNING, "Failed to write builtin preset marker", e);
            }
        }
    }

    /** 标记行后缀：「&lt;id&gt;!edited」表示玩家用编辑器改过该预设 */
    private static final String EDITED_SUFFIX = "!edited";

    private static List<String> readMarker(File marker) {
        List<String> lines = new ArrayList<>();
        try {
            if (marker.isFile()) {
                for (String line : IOUtils.readFullyAsString(new java.io.FileInputStream(marker)).split("\n")) {
                    if (!line.trim().isEmpty()) lines.add(line.trim());
                }
            }
        } catch (IOException e) {
            Logging.LOG.log(Level.WARNING, "Failed to read builtin preset marker", e);
        }
        return lines;
    }

    private static void setEditedMark(Controller controller, boolean edited) {
        if (!isBuiltinPreset(controller)) return;
        synchronized (PRESET_MARKER) {
            File marker = new File(FCLPath.CONTROLLER_DIR, PRESET_MARKER);
            List<String> lines = readMarker(marker);
            String mark = controller.getId() + EDITED_SUFFIX;
            boolean has = lines.contains(mark);
            if (has == edited) return;
            if (edited) lines.add(mark); else lines.remove(mark);
            try {
                FileUtils.writeText(marker, String.join("\n", lines));
            } catch (IOException e) {
                Logging.LOG.log(Level.WARNING, "Failed to write builtin preset marker", e);
            }
        }
    }

    /** 编辑器保存时调用：内置预设被玩家改过后，升级不再覆盖 */
    public static void markPresetEdited(Controller controller) {
        setEditedMark(controller, true);
    }

    public static boolean isBuiltinPreset(Controller controller) {
        if (controller == null) return false;
        for (String id : BUILTIN_PRESETS) {
            if (id.equals(controller.getId())) return true;
        }
        return false;
    }

    /**
     * 把内置预设恢复为安装包里的版本（玩家改乱了布局时用）：
     * 覆盖磁盘文件，按磁盘加载路径重新解析，并替换列表里的旧实例。
     * @return 新实例；失败返回 null
     */
    public static Controller resetBuiltinPreset(Controller old) {
        if (!isBuiltinPreset(old)) return null;
        String id = old.getId();
        File target = new File(FCLPath.CONTROLLER_DIR, id + ".json");
        try (java.io.InputStream in = Controllers.class.getResourceAsStream("/assets/controllers/" + id + ".json")) {
            if (in == null) return null;
            byte[] asset = IOUtils.readFullyWithoutClosing(in);
            synchronized (LOCK) {
                java.nio.file.Files.write(target.toPath(), asset);
                Controller fresh = Controller.parseLightweight(target);
                if (fresh == null) return null;
                fresh.setFile(target);
                int index = controllers.indexOf(old);
                if (index >= 0) {
                    controllers.set(index, fresh);
                } else {
                    controllers.add(fresh);
                }
                setEditedMark(fresh, false);
                return fresh;
            }
        } catch (IOException | RuntimeException e) {
            Logging.LOG.log(Level.WARNING, "Failed to reset builtin preset " + id, e);
            return null;
        }
    }

    private static int presetVersionCode(byte[] json) {
        try {
            com.google.gson.JsonElement e = com.google.gson.JsonParser.parseString(
                    new String(json, java.nio.charset.StandardCharsets.UTF_8));
            com.google.gson.JsonElement v = e.isJsonObject() ? e.getAsJsonObject().get("versionCode") : null;
            return v != null && v.isJsonPrimitive() ? v.getAsInt() : 0;
        } catch (RuntimeException ex) {
            return 0;
        }
    }

    /**
     * 扫描磁盘布局加入列表，按 id 去重：init 与 checkControllers 可能先后触发扫描，
     * 重复加入会让同一布局文件出现两个实例并发写盘（内容互相覆盖或 .tmp 竞争失败）。
     */
    private static void addControllersFromDisk() {
        for (Controller controller : getControllersFromDisk()) {
            boolean exist = controllers.stream().anyMatch(it -> it.getId().equals(controller.getId()));
            if (!exist) {
                controllers.add(controller);
            }
        }
    }

    private static ArrayList<Controller> getControllersFromDisk() {
        ArrayList<Controller> list = new ArrayList<>();
        List<File> jsons = FileUtils.listFilesByExtension(new File(FCLPath.CONTROLLER_DIR), "json");
        for (File json : jsons) {
            if (json.isFile()) {
                try {
                    // 轻量解析：只读元数据与布局信息，按键数据在使用时按需加载
                    Controller controller = Controller.parseLightweight(json);
                    if (controller == null) {
                        throw new JsonParseException("Controller is null!");
                    }
                    if (controller.getControllerVersion() < Constants.MIN_CONTROLLER_VERSION || controller.getControllerVersion() > Constants.CONTROLLER_VERSION) {
                        // 版本不兼容：跳过该文件（完整加载路径才弹不兼容提示）
                        Logging.LOG.log(Level.WARNING, "File: " + json.getAbsolutePath() + " is incompatible! (controllerVersion " + controller.getControllerVersion() + ")");
                        continue;
                    }
                    if (!json.getName().equals(controller.getFileName())) {
                        controller.renameFile(json.getName(), controller.getFileName());
                        // 文件被重命名，源文件引用同步更新（否则按需加载会读取已删除的旧文件）
                        controller.setFile(new File(FCLPath.CONTROLLER_DIR, controller.getFileName()));
                    }
                    list.add(controller);
                } catch (IOException e) {
                    Logging.LOG.log(Level.WARNING, "Can't read file: " + json.getAbsolutePath(), e.getMessage());
                } catch (JsonParseException e) {
                    Logging.LOG.log(Level.WARNING, "File: " + json.getAbsolutePath(), e.getMessage() + " is broken!");
                    json.renameTo(new File(FCLPath.CONTROLLER_DIR, json.getName() + ".bak"));
                }
            }
        }
        return list;
    }

    public static ObservableList<Controller> getControllers() {
        synchronized (LOCK) {
            if (controllers.contains(null)) {
                controllers.remove(null);
            }
            if (controllers.isEmpty()) {
                // 初始化未完成时先补扫磁盘（内部含默认控制器同步落盘），
                // 仅当磁盘确实无布局时才回退到 assets 默认控制器，避免 assets 数据
                // 进入列表后覆盖磁盘上用户编辑过的同名布局
                checkControllers();
                if (controllers.isEmpty()) controllers.add(DEFAULT_CONTROLLER);
            }
        }
        return controllers;
    }

    public static ReadOnlyListProperty<Controller> controllersProperty() {
        return controllersWrapper.getReadOnlyProperty();
    }

    public static void addController(Controller controller) {
        if (!initialized) return;
        synchronized (LOCK) {
            controllers.add(controller);
        }
    }

    public static void removeControllers(Controller controller) {
        if (!initialized) return;
        synchronized (LOCK) {
            controllers.remove(controller);
        }
    }

    public static Controller findControllerById(String id) {
        synchronized (LOCK) {
            checkControllers();
            return controllers.stream().filter(it -> it.getId().equals(id)).findFirst().orElseGet(() -> {
                Logging.LOG.log(Level.WARNING, "Controller " + id + " not found, fallback to the first one");
                return controllers.get(0);
            });
        }
    }

    public static void addCallback(Runnable callback) {
        if (initialized) {
            callback.run();
            return;
        }
        CALLBACKS.add(callback);
    }

    /**
     * 布局按键数据加载回调（均在主线程回调）。
     */
    public interface ViewGroupLoadCallback {
        void onLoaded(ControlViewGroup viewGroup);

        void onFailed(Throwable e);
    }

    /**
     * 异步申请加载控制器某个布局的完整按键数据：后台线程只解析不触碰模型，
     * 模型填充（setViewData）与监听触发统一回主线程（fakefx 列表监听非线程安全）。
     * 同布局重复申请幂等（已加载直接回调）。
     */
    public static void loadViewGroup(Controller controller, ControlViewGroup viewGroup, ViewGroupLoadCallback callback) {
        if (viewGroup.isDataLoaded()) {
            Schedulers.androidUIThread().execute(() -> callback.onLoaded(viewGroup));
            return;
        }
        Schedulers.io().execute(() -> {
            try {
                ControlViewGroup.ViewData data = controller.loadViewGroupData(viewGroup);
                if (data == null) {
                    throw new IOException("View group not found: " + viewGroup.getId());
                }
                Schedulers.androidUIThread().execute(() -> {
                    viewGroup.setViewData(data);
                    viewGroup.setDataLoaded(true);
                    callback.onLoaded(viewGroup);
                });
            } catch (Exception e) {
                Schedulers.androidUIThread().execute(() -> callback.onFailed(e));
            }
        });
    }

}