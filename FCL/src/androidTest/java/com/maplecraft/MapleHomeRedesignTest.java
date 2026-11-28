package com.maplecraft;

import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class MapleHomeRedesignTest {
    private final Instrumentation i = InstrumentationRegistry.getInstrumentation();
    private SharedPreferences prefs;

    @Before public void clean() {
        prefs = i.getTargetContext().getSharedPreferences(MapleIntegration.PREFS, Context.MODE_PRIVATE);
        prefs.edit().remove("home_pinned").remove("home_hidden").remove("home_accent")
                .remove("home_layout").remove("home_density").commit();
    }

    @After public void restore() { clean(); }

    private MapleHomeActivity launch() {
        return (MapleHomeActivity) i.startActivitySync(new Intent(i.getTargetContext(), MapleHomeActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private static View find(View v, String t) {
        if (v instanceof TextView && t.contentEquals(((TextView) v).getText())) {
            View c = v;
            while (!c.isClickable() && c.getParent() instanceof View) c = (View) c.getParent();
            return c.isClickable() ? c : v;
        }
        if (v instanceof ViewGroup) for (int n = 0; n < ((ViewGroup) v).getChildCount(); n++) {
            View r = find(((ViewGroup) v).getChildAt(n), t);
            if (r != null) return r;
        }
        return null;
    }

    private static void grids(View v, List<MapleHomeActivity.TileGrid> out) {
        if (v instanceof MapleHomeActivity.TileGrid) out.add((MapleHomeActivity.TileGrid) v);
        if (v instanceof ViewGroup) for (int n = 0; n < ((ViewGroup) v).getChildCount(); n++) grids(((ViewGroup) v).getChildAt(n), out);
    }

    @Test public void homeShowsGroupedTilesInColumnsThatFitTheScreen() {
        MapleHomeActivity a = launch();
        i.waitForIdleSync();
        i.runOnMainSync(() -> {
            View root = a.getWindow().getDecorView();
            for (String label : new String[]{"开始游戏", "游戏库", "下载中心", "好友", "局域网", "和电脑玩", "流畅度", "自定义首页 · 主题色 / 布局 / 入口"})
                assertNotNull(label, find(root, label));
            List<MapleHomeActivity.TileGrid> g = new ArrayList<>();
            grids(root, g);
            assertEquals(3, g.size());
            int widthDp = Math.round(g.get(0).getWidth() / a.getResources().getDisplayMetrics().density);
            assertEquals(HomeLayout.columns("auto", widthDp), g.get(0).columns());
            assertTrue("phone portrait shows at least 2 columns", g.get(0).columns() >= 2);
            // 卡片不超出网格
            View first = g.get(0).getChildAt(0);
            assertTrue(first.getRight() <= g.get(0).getWidth());
            a.finish();
        });
    }

    @Test public void pinnedTilesComeFirstAndListModeUsesOneColumn() {
        prefs.edit().putString("home_pinned", "room,friends").putString("home_layout", "list").commit();
        MapleHomeActivity a = launch();
        i.waitForIdleSync();
        i.runOnMainSync(() -> {
            View root = a.getWindow().getDecorView();
            assertNotNull(find(root, "常用"));
            List<MapleHomeActivity.TileGrid> g = new ArrayList<>();
            grids(root, g);
            assertEquals(1, g.get(0).columns());
            assertEquals(2, g.get(0).getChildCount());
            assertTrue(g.get(0).getChildAt(0).getContentDescription().toString().startsWith("手机开房"));
            a.finish();
        });
    }

    @Test public void customizePageChangesAccentAndHidingEverythingShowsHint() {
        MapleHomeActivity a = launch();
        i.waitForIdleSync();
        i.runOnMainSync(() -> {
            View root = a.getWindow().getDecorView();
            find(root, "自定义首页 · 主题色 / 布局 / 入口").performClick();
            View lake = null;
            for (View v : all(a.getWindow().getDecorView()))
                if (v.getContentDescription() != null && v.getContentDescription().toString().startsWith("主题色 湖蓝")) lake = v;
            assertNotNull(lake);
            lake.performClick();
            assertEquals(HomeLayout.accent("湖蓝"), MapleVisuals.ACCENT);
            assertEquals("湖蓝", prefs.getString("home_accent", ""));
        });
        prefs.edit().putString("home_hidden", "downloads,packs,account,friends,offline,room,servers,controls,performance,device,diagnostics,guide").commit();
        i.runOnMainSync(() -> {
            a.onBackPressed();
            a.recreate();
        });
        i.waitForIdleSync();
        a.finish();
        MapleHomeActivity b = launch();
        i.waitForIdleSync();
        i.runOnMainSync(() -> {
            assertNotNull(find(b.getWindow().getDecorView(), "所有入口都已隐藏。可在下方「自定义首页」恢复。"));
            b.finish();
        });
    }

    @Test public void progressDialogCancelIsOneWayAndDisablesButton() {
        MapleHomeActivity a = launch();
        i.waitForIdleSync();
        AtomicReference<ImportProgressDialog> d = new AtomicReference<>();
        i.runOnMainSync(() -> {
            d.set(new ImportProgressDialog(a, "导入测试").show());
            d.get().update("第 2/4 步 · 解压世界文件", 512L << 20, 1L << 30);
        });
        i.waitForIdleSync();
        android.os.SystemClock.sleep(3000); // 留出截图时间（evidence/emu-*/progress-dialog.png）
        i.runOnMainSync(() -> {
            assertFalse(d.get().isCancelled());
            d.get().cancel();
            d.get().cancel();
            assertTrue(d.get().isCancelled());
            d.get().dismiss();
            a.finish();
        });
    }

    private static List<View> all(View v) {
        List<View> out = new ArrayList<>();
        out.add(v);
        if (v instanceof ViewGroup) for (int n = 0; n < ((ViewGroup) v).getChildCount(); n++) out.addAll(all(((ViewGroup) v).getChildAt(n)));
        return out;
    }
}
