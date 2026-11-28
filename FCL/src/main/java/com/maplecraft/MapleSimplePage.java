package com.maplecraft;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import static com.maplecraft.MapleVisuals.*;

public final class MapleSimplePage extends ScrollView {
    private final LinearLayout body;
    private final TextView heading;

    public MapleSimplePage(Context context, String title, String detail, Runnable back) {
        super(context);
        body = new LinearLayout(context) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int width = Math.min(MeasureSpec.getSize(widthSpec), dp(context, 680));
                super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), heightSpec);
            }
        };
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(context, 24), dp(context, 26), dp(context, 24), dp(context, 24));
        setFillViewport(true);
        setBackground(backdrop(context));
        addView(body, new LayoutParams(-1, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        Button goBack = new Button(context);
        goBack.setText("返回");
        styleButton(goBack, false);
        icon(goBack, "back", false);
        goBack.setOnClickListener(view -> back.run());
        body.addView(goBack, new LinearLayout.LayoutParams(-2, -2));
        heading = text(title, 32, TEXT);
        heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        androidx.core.view.ViewCompat.setAccessibilityHeading(heading, true);
        append(heading, 20);
        if (!detail.isEmpty()) append(text(detail, 14, MUTED), 6);
    }

    private TextView text(String label, int size, int color) {
        TextView text = new TextView(getContext());
        text.setText(label);
        text.setTextSize(size);
        text.setTextColor(color);
        text.setLineSpacing(0, 1.3f);
        return text;
    }

    private void append(android.view.View item, int top) {
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
        size.topMargin = dp(getContext(), top);
        body.addView(item, size);
    }

    public void section(String name) {
        TextView caption = eyebrow(getContext(), name);
        androidx.core.view.ViewCompat.setAccessibilityHeading(caption, true);
        append(caption, 20);
    }

    public void note(String message) {
        append(text(message, 14, MUTED), 8);
    }

    public void card(String title, String detail, String glyph, boolean marked, Runnable action) {
        LinearLayout row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        int padding = dp(getContext(), 12);
        row.setPadding(padding, padding, padding, padding);
        row.setBackground(tileBackground(getContext(), marked));
        android.widget.ImageView image = new android.widget.ImageView(getContext());
        image.setImageDrawable(new LineIcon(glyph, ICON, true));
        image.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        int iconSize = dp(getContext(), 40);
        LinearLayout.LayoutParams imageSize = new LinearLayout.LayoutParams(iconSize, iconSize);
        imageSize.setMarginEnd(padding);
        row.addView(image, imageSize);
        LinearLayout copy = new LinearLayout(getContext());
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.addView(text(title, 16, TEXT));
        if (!detail.isEmpty()) copy.addView(text(detail, 13, MUTED));
        row.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
        if (action != null) {
            row.setContentDescription(title + (detail.isEmpty() ? "" : "，" + detail));
            row.setFocusable(true);
            row.setOnClickListener(view -> action.run());
        }
        append(row, 8);
    }

    public void action(String title, String glyph, boolean primary, Runnable action) {
        Button button = new Button(getContext());
        button.setText(title);
        styleButton(button, primary);
        icon(button, glyph, primary);
        button.setOnClickListener(view -> action.run());
        append(button, 12);
    }
}
