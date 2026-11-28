package com.maplecraft;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import static com.maplecraft.MapleVisuals.*;

/** The main play screen, styled with the same components as Maple Home. */
public final class MapleLaunchDashboard extends ScrollView {
    public record Actions(
            Runnable back, Runnable selectVersion, Runnable selectAccount, Runnable start,
            Runnable download, Runnable importPack, Runnable settings, Runnable more) {}

    public MapleLaunchDashboard(Context context, String version, String account, boolean empty, Actions actions) {
        super(context);
        loadAccent(context);
        setFillViewport(true);
        setBackground(backdrop(context));

        LinearLayout page = new LinearLayout(context) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int width = Math.min(MeasureSpec.getSize(widthSpec), size(960));
                super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), heightSpec);
            }
        };
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(size(24), size(20), size(24), size(24));
        addView(page, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL));

        boolean wide = getResources().getConfiguration().screenWidthDp >= 680;
        Button back = button("返回首页", "back", false, actions.back());
        LinearLayout heading = column();
        TextView title = label("开始游戏", 34, TEXT, true);
        androidx.core.view.ViewCompat.setAccessibilityHeading(title, true);
        append(heading, title, 0);
        append(heading, label("版本与账号", wide ? 21 : 28, MUTED, true), 0);
        if (wide) {
            LinearLayout header = new LinearLayout(context);
            header.setGravity(Gravity.CENTER_VERTICAL);
            header.addView(heading, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
            header.addView(back, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
            page.addView(header);
        } else {
            page.addView(back, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
            append(page, heading, 16);
        }

        LinearLayout content = new LinearLayout(context);
        content.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        append(page, content, 16);

        LinearLayout ready = column();
        ready.setPadding(size(16), size(12), size(16), size(16));
        ready.setBackground(surface(context, SURFACE, 16, BORDER));
        LinearLayout.LayoutParams readySize = new LinearLayout.LayoutParams(
                wide ? 0 : LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, wide ? 1 : 0);
        content.addView(ready, readySize);
        append(ready, eyebrow(context, "本次游戏"), 0);
        append(ready, tile("library", "游戏版本", version == null ? "选择或下载要玩的版本" : version,
                actions.selectVersion(), true), 10);
        View separator = new View(context);
        separator.setBackgroundColor(0x0fffffff);
        ready.addView(separator, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, size(1)));
        append(ready, tile("account", "玩家账号", account == null ? "登录或创建离线账号" : account,
                actions.selectAccount(), true), 0);
        if (empty) append(ready, label("推荐原版 1.21.1，下载后可用本地昵称游玩。", 13, MUTED, false), 8);
        String start = empty ? "下载并游玩" : version == null ? "选择游戏版本"
                : account == null ? "选择玩家账号" : "启动游戏";
        Runnable play = empty || (version != null && account != null) ? actions.start()
                : version == null ? actions.selectVersion() : actions.selectAccount();
        append(ready, button(start, "play", true, play), 12);

        LinearLayout shortcuts = column();
        LinearLayout.LayoutParams shortcutsSize = new LinearLayout.LayoutParams(
                wide ? 0 : LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, wide ? 1 : 0);
        if (wide) shortcutsSize.setMarginStart(size(16));
        else shortcutsSize.topMargin = size(16);
        content.addView(shortcuts, shortcutsSize);
        View download = tile("download", "下载中心", "下载游戏版本", actions.download());
        View importPack = tile("pack", "导入整合包", "从手机文件安装", actions.importPack());
        View settings = tile("gauge", "游戏设置", "调整画面与流畅度", actions.settings());
        View more = tile("more", "更多", "模组、存档、截图与关于", actions.more());
        if (wide) {
            addPair(shortcuts, download, importPack);
            addPair(shortcuts, settings, more);
        } else {
            append(shortcuts, download, 0);
            append(shortcuts, importPack, 8);
            append(shortcuts, settings, 8);
            append(shortcuts, more, 8);
        }
    }

    private int size(int dp) {
        return dp(getContext(), dp);
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(getContext());
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private TextView label(String text, int sp, int color, boolean bold) {
        TextView label = new TextView(getContext());
        label.setText(text);
        label.setTextColor(color);
        label.setTextSize(sp);
        if (bold) label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return label;
    }

    private Button button(String text, String icon, boolean primary, Runnable action) {
        Button button = new Button(getContext());
        button.setText(text);
        styleButton(button, primary);
        icon(button, icon, primary);
        button.setOnClickListener(view -> action.run());
        return button;
    }

    private View tile(String icon, String title, String detail, Runnable action) {
        return tile(icon, title, detail, action, false);
    }

    private View tile(String icon, String title, String detail, Runnable action, boolean inset) {
        LinearLayout tile = new LinearLayout(getContext());
        tile.setOrientation(LinearLayout.HORIZONTAL);
        tile.setGravity(Gravity.CENTER_VERTICAL);
        tile.setPadding(size(12), size(10), size(12), size(10));
        tile.setMinimumHeight(size(64));
        tile.setBackground(inset ? new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x20ffffff), null, surface(getContext(), TEXT, 12, 0))
                : tileBackground(getContext(), false));
        ImageView image = new ImageView(getContext());
        image.setImageDrawable(new LineIcon(icon, ICON, true));
        LinearLayout.LayoutParams imageSize = new LinearLayout.LayoutParams(size(36), size(36));
        imageSize.setMarginEnd(size(10));
        tile.addView(image, imageSize);
        LinearLayout labels = column();
        labels.addView(label(title, 16, TEXT, true));
        labels.addView(label(detail, 13, MUTED, false));
        tile.addView(labels, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        if (inset) {
            ImageView arrow = new ImageView(getContext());
            arrow.setImageDrawable(new LineIcon("chevron", LABEL, false));
            arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            tile.addView(arrow, new LinearLayout.LayoutParams(size(18), size(18)));
        }
        tile.setContentDescription(title + "，" + detail);
        tile.setFocusable(true);
        tile.setOnClickListener(view -> action.run());
        return tile;
    }

    private void append(LinearLayout layout, View view, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        params.topMargin = size(top);
        layout.addView(view, params);
    }

    private void addPair(LinearLayout layout, View first, View second) {
        LinearLayout row = new LinearLayout(getContext());
        row.setBaselineAligned(false);
        LinearLayout.LayoutParams left = new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1);
        left.setMarginEnd(size(8));
        row.addView(first, left);
        row.addView(second, new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1));
        append(layout, row, layout.getChildCount() == 0 ? 0 : 8);
    }
}

