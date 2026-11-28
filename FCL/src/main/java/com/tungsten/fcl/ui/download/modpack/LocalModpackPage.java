package com.tungsten.fcl.ui.download.modpack;

import static com.tungsten.fclcore.util.Logging.LOG;

import android.content.Context;
import android.text.Html;
import android.view.View;
import android.widget.Toast;

import com.tungsten.fcl.R;
import com.tungsten.fcl.game.FCLGameRepository;
import com.tungsten.fcl.game.ManuallyCreatedModpackException;
import com.tungsten.fcl.game.ModpackHelper;
import com.tungsten.fcl.setting.Profile;
import com.tungsten.fcl.setting.Profiles;
import com.tungsten.fcl.ui.UIManager;
import com.tungsten.fclcore.fakefx.beans.property.BooleanProperty;
import com.tungsten.fclcore.fakefx.beans.property.SimpleBooleanProperty;
import com.tungsten.fclcore.mod.Modpack;
import com.tungsten.fclcore.task.Schedulers;
import com.tungsten.fclcore.task.Task;
import com.tungsten.fclcore.util.StringUtils;
import com.tungsten.fclcore.util.io.CompressingUtils;
import com.tungsten.fclcore.util.io.FileUtils;
import com.tungsten.fcllibrary.component.dialog.FCLAlertDialog;
import com.tungsten.fcllibrary.component.ui.FCLPage;

import java.io.File;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.logging.Level;

public class LocalModpackPage extends ModpackPage implements View.OnClickListener {

    private final String updateVersion;
    private final File modpackFile;

    private final BooleanProperty installAsVersion = new SimpleBooleanProperty(true);
    private boolean isManuallyCreated = false;
    private Modpack manifest = null;
    private Charset charset;
    private com.maplecraft.ImportLease importLease;
    private Runnable importConsumed;
    private volatile boolean disposed;
    private boolean remoteArchive;
    private boolean submitted, restoringDraft, manifestRead;
    private String restoredName;

    /** Only the external-import flow transfers ownership; ordinary selected files remain untouched. */
    public LocalModpackPage(Context context, int id, Profile profile, File file,
                            String displayName, String draft, Runnable consumed) throws java.io.IOException {
        this(context, id, profile, null, file,
                new com.maplecraft.ImportLease(context.getCacheDir(), file), displayName, draft, consumed);
    }

    public boolean isPendingImport() { return importLease != null && !submitted && !disposed; }

    public static LocalModpackPage downloaded(Context context, Profile profile, String updateVersion, File archive)
            throws java.io.IOException {
        File owned = com.maplecraft.ImportLease.requireManagedFile(context.getCacheDir(), archive);
        LocalModpackPage page = new LocalModpackPage(context, FCLPage.PAGE_ID_TEMP, profile, updateVersion,
                owned, new com.maplecraft.ImportLease(context.getCacheDir(), owned), null, null, null);
        page.remoteArchive = true;
        return page;
    }

    @Override public void onRemoved(boolean hostDestroyed) {
        if (!hostDestroyed || remoteArchive) disposeImport(false);
    }
    public String getImportPath() { return modpackFile.getAbsolutePath(); }
    public String getImportDraft() { return manifestRead ? editText.getText().toString() : restoredName; }
    private void consumeImport() {
        Runnable action = importConsumed;
        importConsumed = null;
        if (action != null) action.run();
    }
    public void disposeImport(boolean preserveForRecreation) {
        if (disposed) return;
        disposed = true;
        if (importLease != null && !preserveForRecreation) {
            importLease.discard();
            consumeImport();
        }
    }

    public LocalModpackPage(Context context, int id, Profile profile, String updateVersion, File modpackFile) {
        this(context, id, profile, updateVersion, modpackFile, null, null, null, null);
    }

    private LocalModpackPage(Context context, int id, Profile profile, String updateVersion, File modpackFile,
                             com.maplecraft.ImportLease lease, String displayName, String draft, Runnable consumed) {
        super(context, id, R.layout.page_modpack, profile);
        this.updateVersion = updateVersion;
        this.modpackFile = modpackFile;
        String archiveName = StringUtils.isBlank(displayName) ? modpackFile.getName() : displayName;
        importLease = lease;
        if (importLease != null) importLease.acquire();
        importConsumed = consumed;
        restoredName = draft;
        restoringDraft = draft != null;

        // 原 onStart 逻辑：页面构造即读取模组包 manifest
        if (updateVersion != null) {
            editText.setText(updateVersion);
            editText.setEnabled(false);
        }

        progressBar.setVisibility(View.VISIBLE);
        layout.setVisibility(View.GONE);

        Task.supplyAsync(() -> {
                    if (!ModpackHelper.isFileModpackByExtension(modpackFile)) {
                        return StandardCharsets.UTF_8;
                    }
                    return CompressingUtils.findSuitableEncoding(modpackFile.toPath());
                })
                .thenApplyAsync(encoding -> {
                    charset = encoding;
                    manifest = ModpackHelper.readModpackManifest(modpackFile.toPath(), encoding);
                    return manifest;
                })
                .whenComplete(Schedulers.androidUIThread(), (manifest, exception) -> {
                    if (importLease != null) importLease.release();
                    if (disposed) return;
                    if (exception instanceof ManuallyCreatedModpackException) {
                        progressBar.setVisibility(View.GONE);
                        layout.setVisibility(View.VISIBLE);
                        name.setText(archiveName);
                        installAsVersion.set(false);

                        if (updateVersion == null) {
                            editText.setText(FileUtils.getNameWithoutExtension(archiveName));
                        }

                        FCLAlertDialog.Builder builder = new FCLAlertDialog.Builder(getContext());
                        builder.setAlertLevel(FCLAlertDialog.AlertLevel.ALERT);
                        builder.setCancelable(false);
                        builder.setTitle(getContext().getString(R.string.install_modpack));
                        builder.setMessage(getContext().getString(R.string.modpack_type_manual_warning));
                        builder.setPositiveButton(null);
                        builder.setNegativeButton(() -> {
                            if (updateVersion == null) {
                                UIManager.getInstance().getDownloadUI().dismissCurrentTempPage();
                            } else {
                                UIManager.getInstance().getManageUI().dismissCurrentTempPage();
                            }
                        });
                        builder.create().show();

                        this.manifest = null;
                        isManuallyCreated = true;
                        describe.setVisibility(View.GONE);
                    } else if (exception != null) {
                        LOG.log(Level.WARNING, "Failed to read modpack manifest", exception);
                        FCLAlertDialog.Builder builder = new FCLAlertDialog.Builder(getContext());
                        builder.setAlertLevel(FCLAlertDialog.AlertLevel.ALERT);
                        builder.setCancelable(false);
                        builder.setTitle(getContext().getString(R.string.message_error));
                        builder.setMessage(getContext().getString(R.string.modpack_task_install_error));
                        builder.setNegativeButton(getContext().getString(com.tungsten.fcl.R.string.dialog_positive), () -> {
                            if (updateVersion == null) {
                                UIManager.getInstance().getDownloadUI().dismissCurrentTempPage();
                            } else {
                                UIManager.getInstance().getManageUI().dismissCurrentTempPage();
                            }
                        });
                        builder.create().show();
                    } else {
                        progressBar.setVisibility(View.GONE);
                        layout.setVisibility(View.VISIBLE);
                        name.setText(manifest.getName());
                        version.setText(manifest.getVersion());
                        author.setText(manifest.getAuthor());

                        if (updateVersion == null) {
                            editText.setText(manifest.getName().trim());
                        }
                        describe.setVisibility(View.VISIBLE);
                    }
                    if (restoringDraft) editText.setText(restoredName);
                    manifestRead = true;
                }).start();
    }

    @Override
    protected void onInstall() {
        if (disposed || submitted) return;
        String name;
        if (updateVersion != null) {
            name = updateVersion;
        } else {
            String str = editText.getText().toString();
            if (installAsVersion.get()) {
                if (StringUtils.isBlank(str)) {
                    Toast.makeText(getContext(), getContext().getString(R.string.input_not_empty), Toast.LENGTH_SHORT).show();
                    return;
                } else if (profile.getRepository().versionIdConflicts(str)) {
                    Toast.makeText(getContext(), getContext().getString(R.string.install_new_game_already_exists), Toast.LENGTH_SHORT).show();
                    return;
                } else if (!FCLGameRepository.isValidVersionId(str)) {
                    Toast.makeText(getContext(), getContext().getString(R.string.install_new_game_malformed), Toast.LENGTH_SHORT).show();
                    return;
                }
            } else {
                if (StringUtils.isBlank(str)) {
                    Toast.makeText(getContext(), getContext().getString(R.string.input_not_empty), Toast.LENGTH_SHORT).show();
                    return;
                } else if (ModpackHelper.isExternalGameNameConflicts(str) || Profiles.getProfiles().stream().anyMatch(p -> p.getName().equals(str))) {
                    Toast.makeText(getContext(), getContext().getString(R.string.install_new_game_already_exists), Toast.LENGTH_SHORT).show();
                    return;
                } else if (!FCLGameRepository.isValidVersionId(str)) {
                    Toast.makeText(getContext(), getContext().getString(R.string.install_new_game_malformed), Toast.LENGTH_SHORT).show();
                    return;
                }
            }
            name = str;
        }
        Task<?> task;
        if (isManuallyCreated) {
            task = ModpackInstaller.getModpackInstallTask(profile, modpackFile, name, charset);
        } else {
            if (updateVersion == null) {
                task = ModpackInstaller.getModpackInstallTask(getContext(), profile, modpackFile, manifest, name);
            } else {
                task = ModpackInstaller.getModpackInstallTask(getContext(), profile, updateVersion, modpackFile, manifest, name);
            }
        }
        if (task != null) {
            if (importLease == null) {
                ModpackInstaller.installModpack(getContext(), task, updateVersion != null, name);
            } else {
                importLease.acquire();
                submitted = true;
                install.setEnabled(false);
                consumeImport();
                var manager = UIManager.getInstance();
                java.util.function.BooleanSupplier closePage;
                if (updateVersion == null) {
                    var host = manager.getDownloadUI();
                    closePage = () -> host.dismissTempPage(this);
                } else {
                    var host = manager.getManageUI();
                    closePage = () -> host.dismissTempPage(this);
                }
                try {
                    ModpackInstaller.installModpack(getContext(), task, updateVersion != null, name, () -> {
                        importLease.discard();
                        importLease.release();
                        disposed = true;
                    }, closePage, remoteArchive ? R.string.maple_modpack_redownload : R.string.maple_modpack_reselect_file);
                } catch (RuntimeException error) {
                    importLease.discard();
                    importLease.release();
                    disposed = true;
                    throw error;
                }
            }
        }
    }

    @Override
    protected void onDescribe() {
        if (manifest != null) {
            FCLAlertDialog.Builder builder = new FCLAlertDialog.Builder(getContext());
            builder.setAlertLevel(FCLAlertDialog.AlertLevel.ALERT);
            builder.setCancelable(false);
            builder.setTitle(getContext().getString(R.string.modpack_description));
            CharSequence charSequence = Html.fromHtml(manifest.getDescription(), 0);
            builder.setMessage(charSequence);
            builder.setNegativeButton(getContext().getString(com.tungsten.fcl.R.string.dialog_positive), null);
            builder.create().show();
        }
    }
}
