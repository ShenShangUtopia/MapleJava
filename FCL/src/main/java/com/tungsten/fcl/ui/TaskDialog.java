package com.tungsten.fcl.ui;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Looper;
import android.view.View;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;

import com.tungsten.fcl.R;
import com.tungsten.fcl.util.TaskCancellationAction;
import com.tungsten.fclcore.fakefx.beans.property.StringProperty;
import com.tungsten.fclcore.fakefx.beans.value.ChangeListener;
import com.tungsten.fclcore.task.FileDownloadTask;
import com.tungsten.fclcore.task.Schedulers;
import com.tungsten.fclcore.task.Task;
import com.tungsten.fclcore.task.TaskExecutor;
import com.tungsten.fclcore.task.TaskListener;
import com.tungsten.fcllibrary.component.dialog.FCLDialog;
import com.tungsten.fcllibrary.component.view.FCLButton;
import com.tungsten.fcllibrary.component.view.FCLTextView;

import org.jetbrains.annotations.NotNull;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

public class TaskDialog extends FCLDialog implements View.OnClickListener {

    private FCLTextView titleView;
    private FCLTextView speedView;
    private FCLButton cancelButton;
    private ScrollView logScroll;
    private FCLTextView logView;
    private final ProgressBar stageProgress;
    private final TextView stageProgressLabel;
    private Set<String> plannedStages = Set.of();
    private final Set<String> completedStages = new HashSet<>();

    private final Map<Task<?>, ChangeListener<String>> messageListeners = new HashMap<>();

    private TaskExecutor executor;
    private TaskListener autoCloseListener;
    private TaskListener messageUpdateListener;
    private TaskCancellationAction onCancel;
    private final Consumer<FileDownloadTask.SpeedEvent> speedEventHandler;

    /** 当前正在写日志的任务，用于在它结束时清空并隐藏日志区 */
    private Task<?> logTask;

    private TaskListPane taskListPane;
    private ListView taskListView;

    @SuppressLint("DefaultLocale")
    public TaskDialog(@NonNull Context context, @NotNull TaskCancellationAction cancel) {
        super(context);
        setContentView(R.layout.dialog_task);
        setCancelable(false);

        titleView = findViewById(R.id.title);
        taskListView = findViewById(R.id.list);
        speedView = findViewById(R.id.speed);
        cancelButton = findViewById(R.id.cancel);
        logScroll = findViewById(R.id.logScroll);
        logView = findViewById(R.id.logView);
        stageProgress = findViewById(R.id.stage_progress);
        stageProgressLabel = findViewById(R.id.stage_progress_label);

        setCancel(cancel);

        cancelButton.setOnClickListener(this);

        // 对话框关闭时解除所有外部持有（executor 的任务监听、任务消息监听、任务列表 View 树），
        // 避免任务完成后整棵 View 树随页面持有的 executor 泄漏
        setOnDismissListener(dialog -> {
            messageListeners.forEach((task, listener) -> task.messageProperty().removeListener(listener));
            messageListeners.clear();
            if (executor != null) {
                if (autoCloseListener != null) executor.removeTaskListener(autoCloseListener);
                if (messageUpdateListener != null) executor.removeTaskListener(messageUpdateListener);
            }
            if (taskListPane != null) taskListPane.release();
        });

        speedEventHandler = speedEvent -> {
            String unit = "B/s";
            double speed = speedEvent.getSpeed();
            if (speed > 1024) {
                speed /= 1024;
                unit = "KB/s";
            }
            if (speed > 1024) {
                speed /= 1024;
                unit = "MB/s";
            }
            double finalSpeed = speed;
            String finalUnit = unit;
            Schedulers.androidUIThread().execute(() -> {
                speedView.setText(String.format("%.1f %s", finalSpeed, finalUnit));
            });
        };
        FileDownloadTask.speedEvent.channel(FileDownloadTask.SpeedEvent.class).registerWeak(speedEventHandler);
    }

    public void setExecutor(TaskExecutor executor) {
        setExecutor(executor, true);
    }

    public void setExecutor(TaskExecutor executor, boolean autoClose) {
        setExecutor(executor, autoClose, false);
    }

    public void setModpackExecutor(TaskExecutor executor) {
        setExecutor(executor, true, true);
    }

    private void setExecutor(TaskExecutor executor, boolean autoClose, boolean compactAssetProgress) {
        // 换绑执行器前摘掉旧执行器上的监听，避免启动流程多次接入任务时监听在旧执行器上残留
        if (this.executor != null) {
            if (autoCloseListener != null) this.executor.removeTaskListener(autoCloseListener);
            if (messageUpdateListener != null) this.executor.removeTaskListener(messageUpdateListener);
            autoCloseListener = null;
            messageUpdateListener = null;
        }
        this.executor = executor;

        if (executor != null) {
            if (autoClose) {
                autoCloseListener = new TaskListener() {
                    @Override
                    public void onStop(boolean success, TaskExecutor executor) {
                        Schedulers.androidUIThread().execute(() -> dismiss());
                    }
                };
                executor.addTaskListener(autoCloseListener);
            }

            // 监听任务消息，实时显示安装器日志
            messageUpdateListener = new TaskListener() {
                @Override
                public void onRunning(Task<?> task) {
                    if (compactAssetProgress && TaskListPane.isAssetRow(task)) return;
                    Schedulers.androidUIThread().execute(() -> {
                        ChangeListener<String> listener = (observable, oldValue, newValue) -> {
                            logTask = task;
                            onInstallerLog(newValue);
                        };
                        task.messageProperty().addListener(listener);
                        messageListeners.put(task, listener);
                    });
                }

                @Override
                public void onFinished(Task<?> task) {
                    if (compactAssetProgress && TaskListPane.isAssetRow(task)) return;
                    Schedulers.androidUIThread().execute(() -> {
                        removeMessageListener(task);
                        // 写日志的任务结束后清空并隐藏日志区，避免最后一条信息一直占据界面
                        if (logTask == task) {
                            logTask = null;
                            clearLog();
                        }
                    });
                }
            };
            executor.addTaskListener(messageUpdateListener);

            if (taskListPane != null && taskListPane.isDisplayOnly()) {
                // 展示模式（如启动流程的阶段列表）：不重建列表，任务行转发至既有列表
                taskListPane.attachExecutor(executor);
            } else {
                // 多次接入执行器时释放上一个任务列表，避免监听与视图树残留
                if (taskListPane != null) taskListPane.release();
                taskListPane = new TaskListPane(getContext(), executor, compactAssetProgress);
                taskListView.setAdapter(taskListPane);
                stageProgress.setIndeterminate(true);
                stageProgress.setVisibility(View.VISIBLE);
                stageProgressLabel.setVisibility(View.GONE);
            }
        }
    }

    /** 纯展示模式：预先固定显示阶段列表，阶段状态由外部流程（如启动协程）驱动 */
    public void setStages(List<String> stages) {
        // 重复调用时释放上一个任务列表，避免监听与视图树残留（与 setExecutor 非展示路径一致）
        if (taskListPane != null) taskListPane.release();
        taskListPane = new TaskListPane(getContext(), stages);
        taskListView.setAdapter(taskListPane);
        plannedStages = new HashSet<>(stages);
        completedStages.clear();
        stageProgress.setIndeterminate(false);
        stageProgress.setMax(plannedStages.size());
        int visibility = plannedStages.isEmpty() ? View.GONE : View.VISIBLE;
        stageProgress.setVisibility(visibility);
        stageProgressLabel.setVisibility(visibility);
        updateStageProgress();
    }

    private void updateStageProgress() {
        stageProgress.setProgress(completedStages.size());
        stageProgressLabel.setText(getContext().getString(
                R.string.maple_launch_progress, completedStages.size(), plannedStages.size()));
    }

    /** 标记阶段开始（任意线程可调，展示模式下生效） */
    public void beginStage(String stage) {
        if (taskListPane != null) taskListPane.beginStage(stage);
    }

    /** 标记阶段成功（任意线程可调，展示模式下生效） */
    public void succeedStage(String stage) {
        if (taskListPane != null) taskListPane.succeedStage(stage);
        Runnable recordCompletion = () -> {
            if (isShowing() && plannedStages.contains(stage) && completedStages.add(stage)) {
                updateStageProgress();
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) {
            recordCompletion.run();
        } else {
            Schedulers.androidUIThread().execute(recordCompletion);
        }
    }

    /** 标记阶段失败（任意线程可调，展示模式下生效） */
    public void failStage(String stage) {
        if (taskListPane != null) taskListPane.failStage(stage);
    }

    /** 更新日志面板内容并滚动到底部 */
    private void onInstallerLog(String message) {
        if (message == null || message.isEmpty())
            return;
        logScroll.setVisibility(View.VISIBLE);
        logView.setText(message);
        logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN));
    }

    /** 清空日志内容并恢复隐藏 */
    private void clearLog() {
        logView.setText("");
        logScroll.setVisibility(View.GONE);
    }

    /** 手动追加一条实时进度文字，供无法接入任务体系的流程使用 */
    public void appendLog(String message) {
        onInstallerLog(message);
    }

    private void removeMessageListener(Task<?> task) {
        ChangeListener<String> listener = messageListeners.remove(task);
        if (listener != null) {
            task.messageProperty().removeListener(listener);
        }
    }

    public StringProperty titleProperty() {
        return titleView.stringProperty();
    }

    public String getTitle() {
        return titleView.getText().toString();
    }

    public void setTitle(String currentState) {
        titleView.setString(currentState);
    }

    public void setCancel(TaskCancellationAction onCancel) {
        this.onCancel = onCancel;

        cancelButton.setEnabled(onCancel != null);
    }

    @Override
    public void onClick(View view) {
        if (view == cancelButton) {
            Optional.ofNullable(executor).ifPresent(TaskExecutor::cancel);
            onCancel.getCancellationAction().accept(this);
            dismiss();
        }
    }
}
