package com.maplecraft;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.RadialGradient;
import android.graphics.Typeface;
import android.widget.EditText;
import android.widget.TextView;
import com.tungsten.fcl.R;
import android.animation.ValueAnimator;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;

public final class MapleVisuals {
    static final int BACKGROUND = 0xff070914;
    static final int NAVY = 0xff0b0f24;
    static final int SURFACE = 0xe610142c;
    static final int BORDER = 0x14ffffff;
    static final int TEXT = 0xfff3f4f8;
    static final int MUTED = 0xff8a90b4;
    static final int LABEL = 0xff858db2;
    static final int ICON = 0xffd6d8e4;
    static final int INPUT = 0xff0e1228;
    static final int BUTTON = 0xff161a33;
    static final int SURFACE_HIGH = 0xff141834;
    static final int STATUS_TEXT = 0xffa9e8cc;
    static final int STATUS_SURFACE = 0xff10262b;
    static int ACCENT = 0xff7c83f7;

    private MapleVisuals() {}

    static void loadAccent(Context context) {
        String name = context.getSharedPreferences(MapleIntegration.PREFS, Context.MODE_PRIVATE)
                .getString("home_accent", "");
        ACCENT = HomeLayout.accent(name);
    }

    static int withAlpha(int color, int alpha) {
        return (color & 0x00ffffff) | (alpha << 24);
    }

    public static void reveal(View view) {
        if (!ValueAnimator.areAnimatorsEnabled()) return;
        view.setAlpha(0f);
        view.setTranslationY(dp(view.getContext(), 8));
        view.animate().alpha(1f).translationY(0f).setDuration(220).start();
    }

    public static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable surface(Context context, int color, int radius, int stroke) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(context, radius));
        if (stroke != 0) shape.setStroke(dp(context, 1), stroke);
        return shape;
    }

    public static void styleButton(Button button, boolean primary) {
        Context context = button.getContext();
        button.setAllCaps(false);
        button.setTextSize(15);
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(context, 16), dp(context, 8), dp(context, 16), dp(context, 8));
        button.setMinimumHeight(dp(context, 44));
        button.setMinHeight(dp(context, 44));
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setStateListAnimator(null);
        int[][] states = {{-android.R.attr.state_enabled}, {}};
        button.setTextColor(new ColorStateList(states, new int[]{MUTED, primary ? NAVY : TEXT}));
        StateListDrawable background = new StateListDrawable();
        background.addState(states[0], surface(context, BUTTON, 32, BORDER));
        background.addState(states[1], surface(context, primary ? 0xffffffff : BUTTON, 32, primary ? 0 : BORDER));
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(withAlpha(ACCENT, 0x44)), background, null));
    }

    /** 磁贴背景：卡片 + 按压涟漪；selected 时描边用主题色。 */
    static Drawable tileBackground(Context context, boolean selected) {
        GradientDrawable shape = surface(context, SURFACE, 16, selected ? ACCENT : BORDER);
        return new RippleDrawable(ColorStateList.valueOf(withAlpha(ACCENT, 0x40)), shape, null);
    }

    public static AlertDialog.Builder dialog(Context context) {
        return new AlertDialog.Builder(context, R.style.MapleDialog);
    }

    public static void styleInput(EditText input) {
        Context context = input.getContext();
        input.setTextColor(TEXT);
        input.setHintTextColor(MUTED);
        input.setBackground(surface(context, INPUT, 12, 0x1affffff));
        input.setPadding(dp(context, 12), dp(context, 10), dp(context, 12), dp(context, 10));
        input.setMinHeight(dp(context, 44));
    }

    static void icon(Button button, String name, boolean primary) {
        int size = dp(button.getContext(), 20);
        LineIcon icon = new LineIcon(name, primary ? NAVY : ICON, false);
        icon.setBounds(0, 0, size, size);
        button.setCompoundDrawablesRelative(icon, null, null, null);
        button.setCompoundDrawablePadding(dp(button.getContext(), 8));
    }

    static TextView eyebrow(Context context, String value) {
        TextView label = new TextView(context);
        label.setText(value);
        label.setTextSize(11);
        label.setLetterSpacing(.08f);
        label.setTypeface(Typeface.MONOSPACE);
        label.setTextColor(LABEL);
        return label;
    }

    public static Drawable backdrop(Context context) {
        return new PrismBackdrop(dp(context, 290));
    }

    /** 线性图标（24 网格，描边），颜色随主题色；不使用 emoji。 */
    static final class LineIcon extends Drawable {
        private final String name;
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint disc = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final boolean badge;

        LineIcon(String name, int color, boolean badge) {
            this.name = name;
            this.badge = badge;
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setStrokeJoin(Paint.Join.ROUND);
            stroke.setColor(color);
            disc.setColor(0xff1c1e2a);
        }

        @Override public void draw(Canvas c) {
            Rect b = getBounds();
            if (b.isEmpty()) return;
            float size = Math.min(b.width(), b.height());
            c.save();
            c.translate(b.exactCenterX() - size / 2, b.exactCenterY() - size / 2);
            if (badge) {
                c.drawCircle(size / 2, size / 2, size / 2, disc);
                c.translate(size * .2f, size * .2f);
                size *= .6f;
            }
            c.scale(size / 24f, size / 24f);
            stroke.setStrokeWidth(1.6f);
            glyph(c);
            c.restore();
        }

        private void line(Canvas c, float... p) {
            path.reset();
            path.moveTo(p[0], p[1]);
            for (int i = 2; i < p.length; i += 2) path.lineTo(p[i], p[i + 1]);
            c.drawPath(path, stroke);
        }

        private void glyph(Canvas c) {
            switch (name) {
                case "back":
                    line(c, 14, 6, 8, 12, 14, 18); break;
                case "chevron":
                    line(c, 10, 6, 16, 12, 10, 18); break;
                case "search":
                    c.drawCircle(10.5f, 10.5f, 5.5f, stroke);
                    line(c, 14.5f, 14.5f, 20, 20); break;
                case "more":
                    c.drawCircle(5, 12, 1, stroke); c.drawCircle(12, 12, 1, stroke);
                    c.drawCircle(19, 12, 1, stroke); break;
                case "play":
                    line(c, 7, 4.5f, 19, 12, 7, 19.5f, 7, 4.5f); break;
                case "library":
                    c.drawRoundRect(3.5f, 5, 9, 19, 1.5f, 1.5f, stroke);
                    c.drawRoundRect(10.5f, 5, 15.5f, 19, 1.5f, 1.5f, stroke);
                    line(c, 17, 6, 21, 18.5f); break;
                case "download":
                    line(c, 12, 4, 12, 15); line(c, 7.5f, 10.5f, 12, 15, 16.5f, 10.5f);
                    line(c, 4.5f, 19.5f, 19.5f, 19.5f); break;
                case "pack":
                    line(c, 12, 3.5f, 20, 7.5f, 20, 16.5f, 12, 20.5f, 4, 16.5f, 4, 7.5f, 12, 3.5f);
                    line(c, 4, 7.5f, 12, 11.5f, 20, 7.5f); line(c, 12, 11.5f, 12, 20.5f); break;
                case "account":
                    c.drawCircle(12, 8.5f, 4, stroke);
                    path.reset(); path.addArc(5, 14, 19, 26, 180, 180); c.drawPath(path, stroke); break;
                case "friends":
                    c.drawCircle(9, 9, 3.5f, stroke); c.drawCircle(16.5f, 10, 2.8f, stroke);
                    path.reset(); path.addArc(3, 15, 15, 25, 180, 180); c.drawPath(path, stroke);
                    path.reset(); path.addArc(13, 15.5f, 21.5f, 23, 200, 160); c.drawPath(path, stroke); break;
                case "wifi":
                    path.reset(); path.addArc(2.5f, 6, 21.5f, 25, 220, 100); c.drawPath(path, stroke);
                    path.reset(); path.addArc(6.5f, 10, 17.5f, 21, 220, 100); c.drawPath(path, stroke);
                    c.drawCircle(12, 18.5f, 1.2f, stroke); break;
                case "room":
                    line(c, 3.5f, 11, 12, 4, 20.5f, 11); line(c, 5.5f, 9.5f, 5.5f, 20, 18.5f, 20, 18.5f, 9.5f);
                    c.drawRoundRect(10, 14, 14, 20, 1, 1, stroke); break;
                case "desktop":
                    c.drawRoundRect(3, 4.5f, 21, 16, 1.8f, 1.8f, stroke);
                    line(c, 9, 20, 15, 20); line(c, 12, 16, 12, 20); break;
                case "gamepad":
                    c.drawRoundRect(2.5f, 7, 21.5f, 18, 5.5f, 5.5f, stroke);
                    line(c, 7.5f, 10.5f, 7.5f, 14.5f); line(c, 5.5f, 12.5f, 9.5f, 12.5f);
                    c.drawCircle(15.5f, 11.2f, .9f, stroke); c.drawCircle(18, 13.8f, .9f, stroke); break;
                case "gauge":
                    path.reset(); path.addArc(3, 5, 21, 23, 160, 220); c.drawPath(path, stroke);
                    line(c, 12, 14, 16, 9.5f); c.drawCircle(12, 14, 1.2f, stroke); break;
                case "phone":
                    c.drawRoundRect(6.5f, 2.5f, 17.5f, 21.5f, 2.5f, 2.5f, stroke); line(c, 10.5f, 18.5f, 13.5f, 18.5f); break;
                case "pulse":
                    line(c, 2.5f, 12.5f, 7, 12.5f, 9.5f, 6, 13.5f, 19, 16, 12.5f, 21.5f, 12.5f); break;
                case "info":
                    c.drawCircle(12, 12, 9, stroke); line(c, 12, 11, 12, 16.5f); c.drawCircle(12, 7.8f, .6f, stroke); break;
                case "palette":
                    c.drawCircle(12, 12, 8.5f, stroke);
                    c.drawCircle(8.5f, 10, 1, stroke); c.drawCircle(12, 7.5f, 1, stroke);
                    c.drawCircle(15.5f, 10, 1, stroke); c.drawCircle(14, 15.5f, 1.8f, stroke); break;
                case "pin":
                    line(c, 9, 3.5f, 15, 3.5f); line(c, 10, 3.5f, 10, 10, 6.5f, 14, 17.5f, 14, 14, 10, 14, 3.5f);
                    line(c, 12, 14, 12, 21); break;
                default:
                    c.drawCircle(12, 12, 8, stroke);
            }
        }

        @Override public int getIntrinsicWidth() { return -1; }
        @Override public int getIntrinsicHeight() { return -1; }
        @Override public void setAlpha(int alpha) { stroke.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter colorFilter) { stroke.setColorFilter(colorFilter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private static final class PrismBackdrop extends Drawable {
        private static final int[] RAYS = {0xfff3f4f8, 0xff5eead4, 0xff7c83f7, 0xfff4b860};
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float bandHeight;
        private LinearGradient base;
        private RadialGradient glow;
        private LinearGradient grid;
        private final LinearGradient[] rays = new LinearGradient[RAYS.length];

        PrismBackdrop(float bandHeight) {
            this.bandHeight = bandHeight;
        }

        @Override protected void onBoundsChange(Rect bounds) {
            float w = bounds.width();
            float h = Math.min(bandHeight, bounds.height());
            if (w <= 0 || h <= 0) return;
            base = new LinearGradient(0, 0, 0, Math.max(h, bounds.height()), BACKGROUND, NAVY, Shader.TileMode.CLAMP);
            glow = new RadialGradient(w * .78f, 0, Math.max(w * .55f, h),
                    new int[]{0x397c83f7, 0x157c83f7, 0x007c83f7},
                    new float[]{0, .38f, 1}, Shader.TileMode.CLAMP);
            grid = new LinearGradient(0, 0, 0, h, 0x14d6d8e4, 0x00d6d8e4, Shader.TileMode.CLAMP);
            for (int i = 0; i < RAYS.length; i++) {
                rays[i] = new LinearGradient(w * .79f, 0, w * .32f, h * .62f,
                        withAlpha(RAYS[i], 0x8a), withAlpha(RAYS[i], 0), Shader.TileMode.CLAMP);
            }
        }

        @Override public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            if (bounds.isEmpty()) return;
            float w = bounds.width();
            float h = Math.min(bandHeight, bounds.height());
            canvas.save();
            canvas.translate(bounds.left, bounds.top);
            paint.setShader(base);
            canvas.drawRect(0, 0, w, bounds.height(), paint);
            paint.setShader(glow);
            canvas.drawRect(0, 0, w, h, paint);
            paint.setShader(grid);
            paint.setStrokeWidth(0);
            for (int i = 1; i < 12; i++) canvas.drawLine(w * i / 12, 0, w * i / 12, h, paint);
            for (int i = 0; i < 12; i++) {
                paint.setShader(rays[i % rays.length]);
                canvas.drawLine(w * .79f, -h * .045f, w * (.04f + i * .086f), h * (.36f + i * .045f), paint);
            }
            paint.setShader(null);
            canvas.restore();
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
        @Override public int getOpacity() { return PixelFormat.OPAQUE; }
    }
}
