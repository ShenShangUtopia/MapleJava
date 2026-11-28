package com.maplecraft;

import android.app.AlertDialog;
import android.content.Context;
import android.text.InputFilter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.Toast;

import com.tungsten.fcl.setting.Profile;
import com.tungsten.fclcore.task.Schedulers;
import com.tungsten.fclcore.task.Task;
import com.tungsten.fcllibrary.ui.ProgressDialog;

import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** 版本管理页「更新备份」：列出、恢复为新实例、删除。 */
public final class InstanceBackupsUi {
    private InstanceBackupsUi() {}

    private static final class Snapshot {
        final BackupStore store;
        final List<InstanceBackups.Entry> backups;
        final List<BackupStore.Deleted> deleted;
        final BackupStore.Preview preview;
        Snapshot(BackupStore store, String id) throws java.io.IOException {
            this.store = store;
            store.recover();
            backups = store.list(id); deleted = store.recentlyDeleted(id); preview = store.preview();
        }
    }

    public static void show(Context context, Profile profile, String version) {
        if (version == null) return;
        Task.supplyAsync(() -> new Snapshot(new BackupStore(profile.getRepository().getBaseDirectory().toPath()), version))
                .whenComplete(Schedulers.androidUIThread(), (snapshot, error) -> {
                    if (!alive(context)) return;
                    if (error != null) { toast(context, "读取备份失败：" + UiErrors.message(error)); return; }
                    new AlertDialog.Builder(context).setTitle("「" + version + "」的备份管理")
                            .setItems(new String[]{
                                    "更新备份（" + snapshot.backups.size() + "）",
                                    "最近删除（" + snapshot.deleted.size() + "） · 保留 7 天，点击可恢复",
                                    "自动清理：" + (snapshot.preview.enabled ? "已开启" : "已关闭（默认）"),
                                    "预览自动清理 · 游戏库内所有实例"}, (d, which) -> {
                                if (which == 0) showList(context, profile, version, snapshot.backups);
                                else if (which == 1) showDeleted(context, profile, version, snapshot);
                                else if (which == 2) policy(context, profile, version, snapshot);
                                else preview(context, profile, version, snapshot);
                            }).setNegativeButton("关闭", null).show();
                }).start();
    }

    private static boolean alive(Context context) {
        return !(context instanceof android.app.Activity) ||
                (!((android.app.Activity) context).isFinishing() && !((android.app.Activity) context).isDestroyed());
    }

    private static void policy(Context c, Profile p, String id, Snapshot s) {
        new AlertDialog.Builder(c).setTitle(s.preview.enabled ? "关闭自动清理？" : "开启自动清理？")
                .setMessage("此设置作用于当前游戏库。每个实例保留最新 3 份有完成标记的备份；其余超过 30 天的备份在更新成功后移入最近删除。旧格式和未完成备份不自动清理。\n最近删除保留 7 天，之后在下次启动、管理或更新时彻底删除。移入时不会立即释放空间。")
                .setNegativeButton("取消", null).setPositiveButton(s.preview.enabled ? "关闭" : "开启", (d, w) ->
                        operation(c, () -> s.store.setEnabled(!s.preview.enabled), () -> show(c, p, id))).show();
    }

    private static void preview(Context c, Profile p, String id, Snapshot s) {
        StringBuilder message = new StringBuilder("游戏库中将移入最近删除的备份：")
                .append(s.preview.candidates.size()).append(" 份，共 ").append(size(s.preview.totalBytes))
                .append("。\n每个实例保留最新 3 份，且仅整理超过 30 天的完整备份。\n移入后仍占空间，7 天后才会彻底删除。\n");
        for (int i = 0; i < s.preview.candidates.size(); i++) {
            InstanceBackups.Entry e = s.preview.candidates.get(i);
            message.append("\n").append(e.sourceId).append(" · ").append(e.folder.getFileName()).append(" · ").append(size(e.sizeBytes));
        }
        AlertDialog.Builder dialog = new AlertDialog.Builder(c).setTitle("自动清理预览")
                .setMessage(message).setNegativeButton("返回", (d, w) -> show(c, p, id));
        if (!s.preview.enabled) dialog.setPositiveButton("开启自动清理", (d, w) ->
                operation(c, () -> s.store.setEnabled(true), () -> show(c, p, id)));
        else if (!s.preview.candidates.isEmpty()) dialog.setPositiveButton("按预览移入最近删除", (d, w) ->
                operation(c, () -> s.store.apply(s.preview), () -> { toast(c, "已移入最近删除，7 天内可恢复"); show(c, p, id); }));
        dialog.show();
    }

    private static void showDeleted(Context c, Profile p, String id, Snapshot s) {
        if (s.deleted.isEmpty()) {
            new AlertDialog.Builder(c).setTitle("最近删除").setMessage("暂无最近删除的备份。手动删除和自动清理均先保留 7 天。")
                    .setPositiveButton("返回", (d, w) -> show(c, p, id)).show(); return;
        }
        String[] labels = new String[s.deleted.size()];
        for (int n = 0; n < labels.length; n++) {
            BackupStore.Deleted e = s.deleted.get(n);
            labels[n] = "恢复 · " + e.originalName + " · " + size(e.sizeBytes) + "\n保留至 " +
                    new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(new Date(e.deletedAt + BackupStore.TRASH_AGE));
        }
        new AlertDialog.Builder(c).setTitle("最近删除 · 点击一项恢复到备份列表")
                .setItems(labels, (d, which) -> operation(c, () -> s.store.restoreDeleted(s.deleted.get(which)), () -> {
                    toast(c, "已恢复到更新备份，原实例不受影响"); show(c, p, id);
                })).setNegativeButton("返回", (d, w) -> show(c, p, id)).show();
    }

    private interface Work { void run() throws java.io.IOException; }
    private static void operation(Context c, Work work, Runnable success) {
        Task.runAsync(work::run).whenComplete(Schedulers.androidUIThread(), error -> {
            if (!alive(c)) return;
            if (error != null) new AlertDialog.Builder(c).setTitle("操作未完成")
                    .setMessage(UiErrors.message(error) + "\n已移入的备份可在最近删除查看。原实例不受影响。")
                    .setPositiveButton("知道了", null).show();
            else success.run();
        }).start();
    }

    static String describe(InstanceBackups.Entry e) {
        String time = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(new Date(e.modifiedMillis));
        return time + " · " + size(e.sizeBytes) + " · " + e.fileCount + " 个文件" + (e.managed ? "" : " · 旧格式，不自动清理");
    }

    static String size(long bytes) {
        if (bytes >= 1L << 30) return String.format(Locale.ROOT, "%.1f GB", bytes / (double) (1L << 30));
        if (bytes >= 1L << 20) return String.format(Locale.ROOT, "%.1f MB", bytes / (double) (1L << 20));
        return Math.max(1, bytes / 1024) + " KB";
    }

    private static void showList(Context context, Profile profile, String version, List<InstanceBackups.Entry> list) {
        AlertDialog.Builder b = new AlertDialog.Builder(context).setTitle("「" + version + "」的更新备份");
        if (list.isEmpty()) {
            b.setMessage("还没有备份。整合包更新前会自动备份当前实例，失败时自动回滚。").setPositiveButton("返回", (d, w) -> show(context, profile, version)).show();
            return;
        }
        long total = 0;
        for (InstanceBackups.Entry e : list) total += e.sizeBytes;
        String[] labels = new String[list.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = (i == 0 ? "最新 · " : "") + describe(list.get(i));
        b.setTitle("「" + version + "」的更新备份 · " + list.size() + " 个，共 " + size(total))
                .setItems(labels, (d, which) -> actions(context, profile, version, list.get(which)))
                .setNegativeButton("关闭", null).show();
    }

    private static void actions(Context context, Profile profile, String version, InstanceBackups.Entry entry) {
        new AlertDialog.Builder(context).setTitle(describe(entry))
                .setItems(new String[]{"恢复为新实例", "删除此备份"}, (d, which) -> {
                    if (which == 0) restore(context, profile, version, entry);
                    else delete(context, profile, version, entry);
                }).setNegativeButton("返回", (d, w) -> show(context, profile, version)).show();
    }

    private static void restore(Context context, Profile profile, String version, InstanceBackups.Entry entry) {
        Path versions = profile.getRepository().getVersionRoot(version).toPath().getParent();
        EditText name = new EditText(context);
        name.setSingleLine();
        name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(64)});
        name.setText(InstanceBackups.suggestName(versions, version));
        name.setSelectAllOnFocus(true);
        FrameLayout box = new FrameLayout(context);
        int pad = Math.round(20 * context.getResources().getDisplayMetrics().density);
        box.setPadding(pad, 0, pad, 0);
        box.addView(name);
        AlertDialog dialog = new AlertDialog.Builder(context).setTitle("恢复为新实例")
                .setMessage("备份会复制为一个新实例，原实例「" + version + "」和备份本身都不改动。需要约 " + size(entry.sizeBytes) + " 空间。")
                .setView(box).setNegativeButton("取消", null).setPositiveButton("恢复", null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String id = name.getText().toString();
            if (!InstanceBackups.isValidId(id)) { name.setError("名称不能为空、不能以点开头，也不能含 / \\ : * ? \" < > |"); return; }
            if (profile.getRepository().hasVersion(id) || java.nio.file.Files.exists(versions.resolve(id))) { name.setError("已有同名实例，换一个名字"); return; }
            dialog.dismiss();
            ProgressDialog progress = new ProgressDialog(context);
            Task.supplyAsync(() -> InstanceBackups.restoreAsCopy(entry, versions, id))
                    .whenComplete(Schedulers.androidUIThread(), (path, error) -> {
                        progress.dismiss();
                        if (error == null) {
                            profile.getRepository().refreshVersionsAsync().start();
                            new AlertDialog.Builder(context).setTitle("已恢复")
                                    .setMessage("新实例「" + id + "」已出现在游戏库中，可直接选择启动。")
                                    .setPositiveButton("好", null).show();
                        } else if (error instanceof InstanceBackups.InsufficientSpaceException) {
                            InstanceBackups.InsufficientSpaceException s = (InstanceBackups.InsufficientSpaceException) error;
                            new AlertDialog.Builder(context).setTitle("空间不足")
                                    .setMessage("需要 " + size(s.required) + "，当前可用 " + size(s.available) + "。清理空间后可再试，什么都没有改动。")
                                    .setPositiveButton("知道了", null).show();
                        } else {
                            new AlertDialog.Builder(context).setTitle("恢复未完成")
                                    .setMessage(UiErrors.message(error) + "\n临时文件已清理，原实例和备份未改动，可再试。")
                                    .setPositiveButton("知道了", null).show();
                        }
                    }).start();
        });
    }

    private static void delete(Context context, Profile profile, String version, InstanceBackups.Entry entry) {
        new AlertDialog.Builder(context).setTitle("移入最近删除？")
                .setMessage(describe(entry) + "\n保留 7 天，可在最近删除一键恢复；到期后才会彻底删除。移入时不会立即释放空间，实例本身不受影响。")
                .setNegativeButton("取消", null)
                .setPositiveButton("移入最近删除", (d, w) -> Task.runAsync(() -> InstanceBackups.delete(entry))
                        .whenComplete(Schedulers.androidUIThread(), error -> {
                            if (error != null) toast(context, "删除失败：" + UiErrors.message(error));
                            else toast(context, "已移入最近删除，7 天内可恢复");
                            show(context, profile, version);
                        }).start()).show();
    }

    private static void toast(Context context, String message) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show();
    }
}
