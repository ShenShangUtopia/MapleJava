package com.maplecraft;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 长时间导入用的进度框：阶段名、进度条（有总量时为确定进度）、已处理/总量/速度，以及「取消」。
 * update 可在任意线程调用；取消只置标志，由工作线程在安全点停下并清理。
 */
public final class ImportProgressDialog {
    private final AlertDialog dialog;
    private final TextView stage, detail;
    private final ProgressBar bar;
    private final AtomicBoolean cancelled = new AtomicBoolean();
    private final Handler main = new Handler(Looper.getMainLooper());
    private long startedAt = SystemClock.elapsedRealtime();
    private String currentStage = "";

    public ImportProgressDialog(Context context, String title) {
        float d = context.getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(22 * d);
        box.setPadding(pad, Math.round(8 * d), pad, 0);
        stage = new TextView(context);
        stage.setTextSize(15);
        stage.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        box.addView(stage);
        bar = new ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setIndeterminate(true);
        bar.setProgressTintList(ColorStateList.valueOf(MapleVisuals.ACCENT));
        bar.setIndeterminateTintList(ColorStateList.valueOf(MapleVisuals.ACCENT));
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(-1, Math.round(18 * d));
        barLp.topMargin = Math.round(10 * d);
        box.addView(bar, barLp);
        detail = new TextView(context);
        detail.setTextSize(13);
        detail.setAlpha(.75f);
        detail.setPadding(0, Math.round(6 * d), 0, 0);
        box.addView(detail);
        stage.setTextColor(MapleVisuals.TEXT);
        detail.setTextColor(MapleVisuals.MUTED);
        dialog = new AlertDialog.Builder(context, android.R.style.Theme_Material_Dialog_Alert).setTitle(title).setView(box)
                .setCancelable(false)
                .setNegativeButton("取消", null).create();
        if (dialog.getWindow() != null)
            dialog.getWindow().setBackgroundDrawable(MapleVisuals.surface(context, MapleVisuals.SURFACE, 20, MapleVisuals.BORDER));
        dialog.setOnShowListener(x -> {
            android.widget.Button b = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
            b.setTextColor(MapleVisuals.ACCENT);
            b.setOnClickListener(v -> cancel());
        });
    }

    public ImportProgressDialog show() {
        runOnMain(dialog::show);
        return this;
    }

    public boolean isCancelled() {
        return cancelled.get();
    }

    public void cancel() {
        if (!cancelled.compareAndSet(false, true)) return;
        runOnMain(() -> {
            stage.setText("正在取消，清理临时文件…");
            if (dialog.getButton(AlertDialog.BUTTON_NEGATIVE) != null)
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(false);
        });
    }

    /** total ≤ 0 时显示不确定进度。 */
    public void update(String stageLabel, long done, long total) {
        long now = SystemClock.elapsedRealtime();
        runOnMain(() -> {
            if (!dialog.isShowing() || cancelled.get()) return;
            if (!stageLabel.equals(currentStage)) {
                currentStage = stageLabel;
                startedAt = now;
            }
            stage.setText(stageLabel);
            if (total > 0) {
                bar.setIndeterminate(false);
                bar.setProgress(ImportProgressText.permille(done, total));
            } else {
                bar.setIndeterminate(true);
            }
            detail.setText(ImportProgressText.detail(done, total, now - startedAt));
        });
    }

    public void dismiss() {
        runOnMain(() -> { if (dialog.isShowing()) dialog.dismiss(); });
    }

    private void runOnMain(Runnable r) {
        if (Looper.myLooper() == Looper.getMainLooper()) r.run(); else main.post(r);
    }

    /** 纯文本格式化，便于单测。 */
    public static final class ImportProgressText {
        private ImportProgressText() {}

        public static int permille(long done, long total) {
            if (total <= 0) return 0;
            return (int) Math.max(0, Math.min(1000, done * 1000 / total));
        }

        public static String size(long bytes) {
            if (bytes >= 1L << 30) return String.format(Locale.ROOT, "%.2f GB", bytes / (double) (1L << 30));
            if (bytes >= 1L << 20) return String.format(Locale.ROOT, "%.1f MB", bytes / (double) (1L << 20));
            if (bytes >= 1024) return (bytes / 1024) + " KB";
            return bytes + " B";
        }

        /** 例：「1.2 GB / 3.4 GB · 35% · 约 40 秒」；总量未知时只显示已处理。 */
        public static String detail(long done, long total, long elapsedMillis) {
            if (total <= 0) return done > 0 ? "已处理 " + size(done) : "";
            StringBuilder s = new StringBuilder();
            s.append(size(done)).append(" / ").append(size(total)).append(" · ").append(permille(done, total) / 10).append('%');
            if (elapsedMillis >= 1500 && done > 0 && done < total) {
                long remaining = (long) ((total - done) * (elapsedMillis / (double) done) / 1000);
                s.append(" · 约 ").append(remaining >= 60 ? (remaining / 60) + " 分 " + (remaining % 60) + " 秒" : Math.max(1, remaining) + " 秒");
            }
            return s.toString();
        }
    }
}
