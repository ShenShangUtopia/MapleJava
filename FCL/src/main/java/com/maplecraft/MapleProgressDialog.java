package com.maplecraft;

import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import com.tungsten.fcl.R;

public final class MapleProgressDialog extends Dialog {
    private final TextView status;
    private final Button cancel;
    private final ProgressBar bar;

    public MapleProgressDialog(Context context, String title, String detail, Runnable onCancel) {
        super(context, R.style.MapleFullscreen);
        setCancelable(false);
        getWindow().setStatusBarColor(MapleVisuals.BACKGROUND);
        getWindow().setNavigationBarColor(MapleVisuals.BACKGROUND);
        android.widget.ScrollView root = new android.widget.ScrollView(context);
        root.setFillViewport(true);
        root.setBackground(MapleVisuals.backdrop(context));
        LinearLayout panel = new LinearLayout(context);
        int inset = MapleVisuals.dp(context, 24);
        panel.setPadding(inset, inset, inset, inset);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER_VERTICAL);
        int width = Math.min(MapleVisuals.dp(context, 480), context.getResources().getDisplayMetrics().widthPixels);
        root.addView(panel, new android.widget.FrameLayout.LayoutParams(width, -2, Gravity.CENTER_HORIZONTAL));
        panel.addView(MapleVisuals.eyebrow(context, "枫叶 JAVA"));
        TextView heading = new TextView(context);
        heading.setText(title);
        heading.setTextSize(30);
        heading.setTextColor(MapleVisuals.TEXT);
        heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams titleSize = new LinearLayout.LayoutParams(-1, -2);
        titleSize.topMargin = MapleVisuals.dp(context, 8);
        panel.addView(heading, titleSize);
        status = new TextView(context);
        status.setText(detail);
        status.setTextSize(15);
        status.setTextColor(MapleVisuals.MUTED);
        status.setLineSpacing(0, 1.3f);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        LinearLayout.LayoutParams detailSize = new LinearLayout.LayoutParams(-1, -2);
        detailSize.topMargin = MapleVisuals.dp(context, 8);
        panel.addView(status, detailSize);
        bar = new ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal);
        bar.setIndeterminate(true);
        bar.setIndeterminateTintList(ColorStateList.valueOf(MapleVisuals.ACCENT));
        bar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams barSize = new LinearLayout.LayoutParams(-1, MapleVisuals.dp(context, 8));
        barSize.topMargin = inset;
        panel.addView(bar, barSize);
        cancel = new Button(context);
        cancel.setText("取消并返回");
        MapleVisuals.styleButton(cancel, false);
        cancel.setOnClickListener(view -> {
            cancel.setEnabled(false);
            onCancel.run();
        });
        LinearLayout.LayoutParams cancelSize = new LinearLayout.LayoutParams(-2, -2);
        cancelSize.topMargin = inset;
        panel.addView(cancel, cancelSize);
        setContentView(root);
    }

    public void setPercent(int percent) {
        bar.setIndeterminate(false);
        bar.setProgressTintList(ColorStateList.valueOf(MapleVisuals.ACCENT));
        bar.setProgress(percent, true);
    }

    public void update(String message) {
        status.setText(message);
    }
}
