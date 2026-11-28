package com.tungsten.fcl.ui.download.modpack;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatDialog;

import com.tungsten.fcl.R;
import com.tungsten.fcl.activity.MainActivity;
import com.tungsten.fcl.game.ManuallyCreatedModpackException;
import com.tungsten.fcl.game.ModpackHelper;
import com.tungsten.fcl.setting.Profile;
import com.tungsten.fcl.ui.TaskDialog;
import com.tungsten.fcl.ui.UIManager;
import com.tungsten.fcl.ui.download.version.VersionInstallInfoPage;
import com.tungsten.fcl.util.TaskCancellationAction;
import com.tungsten.fclcore.fakefx.beans.value.ChangeListener;
import com.tungsten.fclcore.mod.MismatchedModpackTypeException;
import com.tungsten.fclcore.mod.Modpack;
import com.tungsten.fclcore.mod.ModpackCompletionException;
import com.tungsten.fclcore.mod.UnsupportedModpackException;
import com.tungsten.fclcore.mod.server.ServerModpackManifest;
import com.tungsten.fclcore.task.Schedulers;
import com.tungsten.fclcore.task.Task;
import com.tungsten.fclcore.task.TaskExecutor;
import com.tungsten.fclcore.task.TaskListener;
import com.tungsten.fcllibrary.component.dialog.FCLAlertDialog;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.charset.Charset;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

public class ModpackInstaller {
    private static final long STALL_TIMEOUT_MS = 30 * 60 * 1000L;

    public static void installModpack(Context context, Task<?> task, boolean update, String versionId) {
        installModpack(context, task, update, versionId, () -> { }, null, 0);
    }

    public static void installModpack(Context context, Task<?> task, boolean update, String versionId,
                                      Runnable finished, BooleanSupplier closeFailedImport, int retryMessage) {
        TaskDialog pane = new TaskDialog(context, new TaskCancellationAction(AppCompatDialog::dismiss));
        pane.setTitle(context.getString(R.string.install_modpack));
        Schedulers.androidUIThread().execute(() -> {
            if (context instanceof MainActivity activity && (activity.isFinishing() || activity.isDestroyed())) {
                finished.run();
                return;
            }
            Handler handler = new Handler(Looper.getMainLooper());
            AtomicLong lastProgress = new AtomicLong(SystemClock.elapsedRealtime());
            AtomicBoolean timedOut = new AtomicBoolean();
            AtomicBoolean stopped = new AtomicBoolean();
            AtomicBoolean watchStarted = new AtomicBoolean();
            final Runnable[] watchdog = new Runnable[1];
            // Task progress and message properties are updated on the main thread.
            Set<Task<?>> watchedTasks = new HashSet<>();
            ChangeListener<Object> onTaskActivity = (observable, previous, current) ->
                    lastProgress.set(SystemClock.elapsedRealtime());
            Runnable detachWatchers = () -> handler.post(() -> {
                for (Task<?> watched : watchedTasks) {
                    watched.progressProperty().removeListener(onTaskActivity);
                    watched.messageProperty().removeListener(onTaskActivity);
                }
                watchedTasks.clear();
            });
            TaskExecutor executor = task.executor(new TaskListener() {
                @Override
                public void onReady(Task<?> task) {
                    lastProgress.set(SystemClock.elapsedRealtime());
                    handler.post(() -> {
                        if (stopped.get() || !watchedTasks.add(task)) return;
                        task.progressProperty().addListener(onTaskActivity);
                        task.messageProperty().addListener(onTaskActivity);
                    });
                }
                @Override
                public void onRunning(Task<?> task) {
                    lastProgress.set(SystemClock.elapsedRealtime());
                }

                @Override
                public void onFinished(Task<?> task) {
                    lastProgress.set(SystemClock.elapsedRealtime());
                    handler.post(() -> {
                        if (!watchedTasks.remove(task)) return;
                        task.progressProperty().removeListener(onTaskActivity);
                        task.messageProperty().removeListener(onTaskActivity);
                    });
                }

                @Override
                public void onPropertiesUpdate(Task<?> task) {
                    lastProgress.set(SystemClock.elapsedRealtime());
                }

                @Override
                public void onStop(boolean success, TaskExecutor executor) {
                    stopped.set(true);
                    if (watchStarted.get()) handler.removeCallbacks(watchdog[0]);
                    detachWatchers.run();
                    finished.run();
                    Schedulers.androidUIThread().execute(() -> {
                        if (context instanceof MainActivity activity
                                && (activity.isFinishing() || activity.isDestroyed())) return;
                        if (success) {
                            if (!update && context instanceof MainActivity activity) {
                                activity.showPlayAfterInstall(versionId, null);
                                return;
                            }
                            FCLAlertDialog.Builder builder1 = new FCLAlertDialog.Builder(context);
                            builder1.setAlertLevel(FCLAlertDialog.AlertLevel.INFO);
                            builder1.setCancelable(false);
                            builder1.setMessage(context.getString(R.string.install_success));
                            builder1.setNegativeButton(context.getString(R.string.dialog_positive),
                                    () -> dismissInstallPage(update));
                            builder1.create().show();
                        } else {
                            Exception failure = executor.getException();
                            if (closeFailedImport != null) {
                                if (!closeFailedImport.getAsBoolean()) return;
                                Toast.makeText(context, retryMessage,
                                        Toast.LENGTH_LONG).show();
                            }
                            if (timedOut.get()) {
                                new FCLAlertDialog.Builder(context)
                                        .setAlertLevel(FCLAlertDialog.AlertLevel.ALERT)
                                        .setTitle("整合包安装超时")
                                        .setMessage("安装长时间没有进展，已停止。请检查网络和剩余空间，然后重新安装。")
                                        .setNegativeButton("返回安装页", null)
                                        .create().show();
                                return;
                            }
                            if (failure == null || failure instanceof CancellationException) return;
                            int message = dependencyFailureMessage(failure);
                            Runnable closePage = closeFailedImport == null ? () -> dismissInstallPage(update) : () -> {};
                            if (message != 0) {
                                FCLAlertDialog.Builder dialog = new FCLAlertDialog.Builder(context)
                                        .setAlertLevel(FCLAlertDialog.AlertLevel.ALERT)
                                        .setCancelable(false)
                                        .setTitle(context.getString(R.string.install_failed))
                                        .setMessage(context.getString(message))
                                        .setNegativeButton(context.getString(R.string.dialog_positive),
                                                closePage::run);
                                if (!update && message == R.string.maple_modpack_incomplete
                                        && context instanceof MainActivity activity) {
                                    dialog.setPositiveButton(context.getString(R.string.maple_modpack_open_library), () -> {
                                        closePage.run();
                                        activity.getUiManager().switchUI(activity.getUiManager().getVersionUI());
                                    });
                                }
                                dialog.create().show();
                            } else {
                                VersionInstallInfoPage.alertFailureMessage(context, failure, () -> {
                                });
                            }
                        }

                    });
                }
            });
            try {
                pane.setModpackExecutor(executor);
                pane.show();
                watchdog[0] = new Runnable() {
                    @Override
                    public void run() {
                        if (stopped.get() || !pane.isShowing()) return;
                        long remaining = STALL_TIMEOUT_MS - (SystemClock.elapsedRealtime() - lastProgress.get());
                        if (remaining > 0) {
                            handler.postDelayed(this, remaining);
                            return;
                        }
                        timedOut.set(true);
                        executor.cancel();
                        Toast.makeText(context, "安装长时间没有进展，正在停止…", Toast.LENGTH_LONG).show();
                    }
                };
                executor.start();
                watchStarted.set(true);
                if (!stopped.get()) handler.postDelayed(watchdog[0], STALL_TIMEOUT_MS);
            } catch (RuntimeException failure) {
                stopped.set(true);
                detachWatchers.run();
                finished.run();
                pane.dismiss();
                com.tungsten.fclcore.util.Logging.LOG.log(java.util.logging.Level.WARNING,
                        "Could not start modpack installation", failure);
                if (closeFailedImport == null || closeFailedImport.getAsBoolean())
                    Toast.makeText(context, R.string.modpack_task_install_error, Toast.LENGTH_LONG).show();
            }
        });
    }

    static int dependencyFailureMessage(Exception failure) {
        if (!(failure instanceof ModpackCompletionException)) return 0;
        return failure.getCause() instanceof FileNotFoundException
                ? R.string.modpack_type_curse_not_found : R.string.maple_modpack_incomplete;
    }

    private static void dismissInstallPage(boolean update) {
        if (update) {
            UIManager.getInstance().getManageUI().dismissCurrentTempPage();
        } else {
            UIManager.getInstance().getDownloadUI().dismissCurrentTempPage();
        }
    }

    public static Task<?> getModpackInstallTask(Profile profile, File selected, String name, Charset charset) {
        return getModpackInstallTaskAsync(null, profile, null, selected, null, null, name, charset, true);
    }

    public static Task<?> getModpackInstallTask(Context context, Profile profile, ServerModpackManifest serverModpackManifest, Modpack modpack, String name) {
        return getModpackInstallTask(context, profile, null, null, serverModpackManifest, modpack, name);
    }

    public static Task<?> getModpackInstallTask(Context context, Profile profile, File selected, Modpack modpack, String name) {
        return getModpackInstallTask(context, profile, null, selected, null, modpack, name);
    }

    public static Task<?> getModpackInstallTask(Context context, Profile profile, String updateVersion, File selected, Modpack modpack, String name) {
        return getModpackInstallTask(context, profile, updateVersion, selected, null, modpack, name);
    }

    public static Task<?> getModpackInstallTask(Context context, Profile profile, String updateVersion, File selected, ServerModpackManifest serverModpackManifest, Modpack modpack, String name) {
        return getModpackInstallTaskAsync(context, profile, updateVersion, selected, serverModpackManifest, modpack, name, null, false);
    }

    private static Task<?> getModpackInstallTaskAsync(Context context, Profile profile, String updateVersion, File selected, ServerModpackManifest serverModpackManifest, Modpack modpack, String name, Charset charset, boolean isManuallyCreated) {
        if (isManuallyCreated) {
            return ModpackHelper.getInstallManuallyCreatedModpackTask(profile, selected, name, charset);
        }

        if ((selected == null && serverModpackManifest == null) || modpack == null || name == null)
            return null;

        if (updateVersion != null) {
            try {
                if (serverModpackManifest != null) {
                    return ModpackHelper.getUpdateTask(profile, serverModpackManifest, updateVersion,
                            ModpackHelper.readModpackConfiguration(profile.getRepository().getModpackConfiguration(updateVersion)));
                } else {
                    return ModpackHelper.getUpdateTask(profile, selected, modpack.getEncoding(), updateVersion,
                            ModpackHelper.readModpackConfiguration(profile.getRepository().getModpackConfiguration(updateVersion)));
                }
            } catch (UnsupportedModpackException | ManuallyCreatedModpackException e) {
                FCLAlertDialog.Builder builder = new FCLAlertDialog.Builder(context);
                builder.setAlertLevel(FCLAlertDialog.AlertLevel.ALERT);
                builder.setCancelable(false);
                builder.setTitle(context.getString(R.string.message_error));
                builder.setMessage(context.getString(R.string.modpack_unsupported));
                builder.setNegativeButton(context.getString(com.tungsten.fcl.R.string.dialog_positive), null);
                builder.create().show();
            } catch (MismatchedModpackTypeException e) {
                FCLAlertDialog.Builder builder = new FCLAlertDialog.Builder(context);
                builder.setAlertLevel(FCLAlertDialog.AlertLevel.ALERT);
                builder.setCancelable(false);
                builder.setTitle(context.getString(R.string.message_error));
                builder.setMessage(context.getString(R.string.modpack_mismatched_type));
                builder.setNegativeButton(context.getString(com.tungsten.fcl.R.string.dialog_positive), null);
                builder.create().show();
            } catch (IOException e) {
                FCLAlertDialog.Builder builder = new FCLAlertDialog.Builder(context);
                builder.setAlertLevel(FCLAlertDialog.AlertLevel.ALERT);
                builder.setCancelable(false);
                builder.setTitle(context.getString(R.string.message_error));
                builder.setMessage(context.getString(R.string.modpack_invalid));
                builder.setNegativeButton(context.getString(com.tungsten.fcl.R.string.dialog_positive), null);
                builder.create().show();
            }
            return null;
        } else {
            if (serverModpackManifest != null) {
                return ModpackHelper.getInstallTask(profile, serverModpackManifest, name, modpack)
                        .thenRunAsync(Schedulers.androidUIThread(), () -> profile.setSelectedVersion(name));
            } else {
                return ModpackHelper.getInstallTask(profile, selected, name, modpack)
                        .thenRunAsync(Schedulers.androidUIThread(), () -> profile.setSelectedVersion(name));
            }
        }
    }

}
