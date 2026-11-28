package com.maplecraft;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import com.tungsten.fcl.activity.SplashActivity;
import com.tungsten.fcl.activity.JVMActivity;
import com.tungsten.fcl.setting.ConfigHolder;
import com.tungsten.fcl.util.LegalAgreement;
import com.tungsten.fclauncher.utils.FCLPath;
import org.json.*;
import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.function.Consumer;

/** Small native hub; IO and network work never run inside its page transitions. */
public class MapleHomeActivity extends FoldAwareActivity {
    public static final String EXTRA_PLAY = "maple_play";
    private static final int PICK_PACK = 51;
    private static final int STORAGE_SETTINGS = 52;
    private static final int STORAGE_PERMISSION = 53;
    private final PageTasks jobs = new PageTasks(command -> runOnUiThread(command));
    private final Map<String, EditText> fields = new LinkedHashMap<>();
    private final Bundle drafts = new Bundle();
    private final Map<String,CachedPage> cachedPages = new HashMap<>();
    private static final class CachedPage {
        ScrollView scroll; LinearLayout content; Map<String,EditText> fields;
        ProgressBar progress; Button cancel; TextView status;
    }
    private void cacheCurrent(String next) {
        if (content==null || screen.equals(next) || (!screen.equals("home") && !screen.equals("offline"))) return;
        CachedPage saved=new CachedPage();saved.scroll=scroll;saved.content=content;saved.fields=new LinkedHashMap<>(fields);saved.progress=progress;saved.cancel=cancel;saved.status=taskStatus;cachedPages.put(screen,saved);
    }
    private boolean restorePage(String id) {
        if (screen.equals(id)) return false;
        CachedPage saved=cachedPages.remove(id);if(saved==null)return false;
        capture();stopWork(jobs.isBusy()?"操作已取消，可重新尝试":null);cacheCurrent(id);
        screen=id;scroll=saved.scroll;content=saved.content;fields.clear();fields.putAll(saved.fields);progress=saved.progress;cancel=saved.cancel;taskStatus=saved.status;
        refreshRenderScale=null;
        if (scroll.getParent() instanceof ViewGroup parent) parent.removeView(scroll);
        setContentView(scroll);return true;
    }
    private LinearLayout content; private ScrollView scroll; private SharedPreferences prefs;
    private ProgressBar progress; private Button cancel; private TextView taskStatus;
    private Runnable refreshRenderScale;
    private Consumer<Bundle> saveFriendEditor;
    private String friendQuery = "";
    private String homeSummaryVersion;
    private String homeSummaryPlayer;
    private Button storageChangeButton;
    private boolean storageSwitchInProgress;
    private boolean storageRestartRequested;
    private boolean storageRestartUnconfirmed;
    private String screen = "home"; private long lastLaunch; private boolean choosingFile;
    private static final int BG = MapleVisuals.BACKGROUND;
    private static final int INK = MapleVisuals.TEXT;
    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    @Override public void onCreate(Bundle saved) {
        androidx.core.splashscreen.SplashScreen.installSplashScreen(this);
        super.onCreate(saved); RoomService.recoverAddress(this); prefs=getSharedPreferences(MapleIntegration.PREFS, MODE_PRIVATE);
        MapleVisuals.loadAccent(this);
        if (saved != null && saved.getBundle("drafts") != null) drafts.putAll(saved.getBundle("drafts"));
        else for (String key : new String[]{"server_name_draft","server_draft","offline_name_draft","offline_server_draft"}) if (prefs.contains(key)) drafts.putString(key,prefs.getString(key,""));
        if (saved != null) friendQuery = saved.getString("friendQuery", "");
        storageRestartUnconfirmed = (saved != null && saved.getBoolean("storageRestartUnconfirmed"))
                || getIntent().getBooleanExtra(StorageRestartActivity.EXTRA_RESTART_UNCONFIRMED, false);
        String requestedPage = pageFromIntent(getIntent());
        show(saved == null ? requestedPage : saved.getString("screen", "home"));
        if (saved != null && saved.containsKey("friendEditor")) {
            Bundle editor = saved.getBundle("friendEditor");
            String original = editor.getString("original");
            ServerBookmarks.Entry entry = ServerBookmarks.list(friendPrefs()).stream()
                    .filter(friend -> friend.address.equals(original)).findFirst().orElse(null);
            if (original == null || entry != null) editFriend(entry, editor);
        }
        if (saved == null) MapleVisuals.reveal(content.getChildAt(0));
        if (saved != null) { int y=saved.getInt("scroll"); scroll.post(() -> scroll.scrollTo(0,y)); }
        if (saved == null) openFriendShortcut(getIntent());
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        storageRestartUnconfirmed |= intent.getBooleanExtra(StorageRestartActivity.EXTRA_RESTART_UNCONFIRMED, false);
        String requestedPage = pageFromIntent(intent);
        if (!requestedPage.equals("home")) show(requestedPage);
        openFriendShortcut(intent);
    }

    private static String pageFromIntent(Intent intent) {
        if (intent.getBooleanExtra("maple_home_open_import", false)) return "packs";
        String requested = intent.getStringExtra("maple_home_page");
        return requested == null ? "home" : requested;
    }

    private void openFriendShortcut(Intent intent) {
        if (intent == null || !FriendShortcuts.ACTION.equals(intent.getAction())
                || (intent.getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return;
        String id = intent.getStringExtra(FriendShortcuts.EXTRA_ID);
        intent.removeExtra(FriendShortcuts.EXTRA_ID);
        intent.setAction(Intent.ACTION_MAIN);
        ServerBookmarks.Entry friend = ServerBookmarks.findShortcut(friendPrefs(), id);
        friends();
        if (friend == null) Toast.makeText(this, "好友已移除，请重新选择", Toast.LENGTH_LONG).show();
        else joinFriend(friend);
    }
    private void show(String page) { switch(page) {
        case "servers": servers(); break; case "friends": friends(); break; case "offline": offline(); break; case "packs": packs(); break;
        case "downloads": downloads(); break; case "controls": controls(); break; case "device": device(); break; case "performance": performance(); break; case "guide": guide(); break; case "diagnostics": diagnostics(); break; case "customize": customize(); break; default: home();
    } }
    private void capture() { for (Map.Entry<String,EditText> e:fields.entrySet()) drafts.putString(e.getKey(),e.getValue().getText().toString()); }
    private void page(String id,String title,String subtitle) {
        capture(); stopWork(jobs.isBusy()?"操作已取消，可重新尝试":null); cacheCurrent(id); cachedPages.remove(id); fields.clear(); screen=id;
        getWindow().setStatusBarColor(BG); getWindow().setNavigationBarColor(BG);
        scroll=new ScrollView(this); scroll.setFillViewport(true); scroll.setBackground(MapleVisuals.backdrop(this));
        content=new LinearLayout(this) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int width = Math.min(MeasureSpec.getSize(widthSpec), dp(680));
                super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), heightSpec);
            }
        };
        content.setOrientation(LinearLayout.VERTICAL); content.setPadding(dp(20),dp(16),dp(20),dp(24));
        scroll.addView(content, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_HORIZONTAL));
        setContentView(scroll);
        if (!id.equals("home")) {
            Button back = button("返回首页", this::home, false);
            MapleVisuals.icon(back, "back", false);
            back.getLayoutParams().width = ViewGroup.LayoutParams.WRAP_CONTENT;
            TextView heading = text(title, 32, INK);
            androidx.core.view.ViewCompat.setAccessibilityHeading(heading, true);
            heading.setPadding(0, dp(18), 0, dp(4));
            content.addView(heading);
            note(subtitle);
        }
        progress=null; cancel=null; taskStatus=null; refreshRenderScale=null;
    }
    private TextView text(String value,int size,int color) { TextView v=new TextView(this); v.setText(value); v.setTextSize(size); v.setTextColor(color); v.setPadding(0,dp(7),0,dp(9)); v.setLineSpacing(0, size < 17 ? 1.3f : 1f); if(size>=20)v.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL)); return v; }
    private Button button(String title,Runnable action,boolean primary) {
        Button b = actionButton(title, action, primary);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(8);
        content.addView(b, lp);
        return b;
    }

    private Button actionButton(String title, Runnable action, boolean primary) {
        Button b=new Button(this);
        b.setText(title);
        MapleVisuals.styleButton(b, primary);
        if (action != null) b.setOnClickListener(v->action.run());
        return b;
    }
    private void note(String value) { if (!value.isEmpty()) content.addView(text(value,14,MapleVisuals.MUTED)); }

    private void section(String label) {
        TextView heading = MapleVisuals.eyebrow(this, label);
        androidx.core.view.ViewCompat.setAccessibilityHeading(heading, true);
        heading.setPadding(0, dp(22), 0, dp(2));
        content.addView(heading);
    }
    private EditText field(String key,String label,String initial) {
        TextView caption=text(label,13,MapleVisuals.MUTED); content.addView(caption);
        EditText v=new EditText(this); v.setSingleLine(); v.setText(drafts.getString(key,initial)); v.setContentDescription(label); v.setTextSize(16); MapleVisuals.styleInput(v);
        v.setSelectAllOnFocus(false);
        v.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS); v.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        v.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(key.contains("name")?64:255)});
        v.setOnEditorActionListener((view,action,event)->{if(action==android.view.inputmethod.EditorInfo.IME_ACTION_DONE){((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(v.getWindowToken(),0);v.clearFocus();return true;}return false;});
        content.addView(v,new LinearLayout.LayoutParams(-1,-2)); fields.put(key,v); return v;
    }
    private TextView workArea(String initial) {
        TextView status=text(initial,14,MapleVisuals.STATUS_TEXT);
        status.setPadding(dp(14),dp(12),dp(14),dp(12));
        status.setBackground(MapleVisuals.surface(this,MapleVisuals.STATUS_SURFACE,16,MapleVisuals.BORDER));
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        content.addView(status,new LinearLayout.LayoutParams(-1,-2));
        taskStatus=status;
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true);
        progress.setIndeterminateTintList(ColorStateList.valueOf(MapleVisuals.ACCENT));
        progress.setVisibility(View.GONE);
        content.addView(progress,new LinearLayout.LayoutParams(-1,dp(12)));
        cancel=button("取消当前操作",()->stopWork("已取消，可重新尝试"),false); cancel.setVisibility(View.GONE); return status;
    }
    private void stopWork(String message) { jobs.cancel(); if(progress!=null)progress.setVisibility(View.GONE); if(cancel!=null)cancel.setVisibility(View.GONE); if(message!=null && taskStatus!=null)taskStatus.setText(message); if (storageSwitchInProgress && !storageRestartRequested) setStorageSwitchInProgress(false); }
    private <T> void work(TextView status,long timeout,PageTasks.Work<T> task,Consumer<T> done) {
        work(status, timeout, task, done, null);
    }

    private <T> void work(TextView status,long timeout,PageTasks.Work<T> task,Consumer<T> done,Runnable onError) {
        if(jobs.isBusy()) { status.setText("操作正在进行，可先取消再重试"); return; }
        if(progress!=null)progress.setVisibility(View.VISIBLE); if(cancel!=null)cancel.setVisibility(View.VISIBLE);
        jobs.start(task,timeout,(value,error)->{ if(isDestroyed()||isFinishing())return; if(progress!=null)progress.setVisibility(View.GONE); if(cancel!=null)cancel.setVisibility(View.GONE);
            if (error != null) {
                status.setText("未完成：" + UiErrors.message(error));
                if (onError != null) onError.run();
            } else done.accept(value);
        });
    }
    private static String shortLabel(String value) { return value.length()>120?value.substring(0,120)+"…":value; }
    private void homeHero() {
        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.setPadding(0, dp(10), 0, dp(12));
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(MapleVisuals.eyebrow(this, "JAVA 版启动器"), new LinearLayout.LayoutParams(0, -2, 1));
        Button account = actionButton("账号", () -> launcher(6), false);
        MapleVisuals.icon(account, "account", false);
        header.addView(account, new LinearLayout.LayoutParams(-2, -2));
        copy.addView(header);
        TextView name = text("枫叶 Java", 34, INK);
        name.setPadding(0, dp(12), 0, 0);
        androidx.core.view.ViewCompat.setAccessibilityHeading(name, true);
        copy.addView(name);
        TextView subtitle = text("你的游戏库", 28, MapleVisuals.MUTED);
        subtitle.setPadding(0, 0, 0, dp(10));
        copy.addView(subtitle);
        homeSummaryVersion = prefs.getString("home_current_version", "");
        homeSummaryPlayer = prefs.getString("home_current_player", "");
        LinearLayout current = new LinearLayout(this);
        current.setOrientation(LinearLayout.VERTICAL);
        current.setPadding(dp(14), dp(12), dp(14), dp(12));
        current.setBackground(MapleVisuals.tileBackground(this, false));
        current.setOnClickListener(view -> launcher(7));
        current.setFocusable(true);
        current.setContentDescription("游戏库，" + (homeSummaryVersion.isEmpty() ? "安装或选择游戏" : homeSummaryVersion));
        LinearLayout cardHeader = new LinearLayout(this);
        cardHeader.setGravity(Gravity.CENTER_VERTICAL);
        cardHeader.addView(MapleVisuals.eyebrow(this, "当前游戏"), new LinearLayout.LayoutParams(0, -2, 1));
        TextView library = text("游戏库", 13, MapleVisuals.TEXT);
        library.setPadding(0, 0, 0, 0);
        cardHeader.addView(library);
        current.addView(cardHeader);
        String version = homeSummaryVersion.isEmpty() ? "选择或安装游戏" : homeSummaryVersion;
        TextView versionLabel = text(version, 19, INK);
        versionLabel.setMaxLines(2);
        versionLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);
        current.addView(versionLabel);
        if (!homeSummaryPlayer.isEmpty()) {
            TextView player = text(homeSummaryPlayer, 13, MapleVisuals.MUTED);
            player.setPadding(0, 0, 0, 0);
            current.addView(player);
        }
        copy.addView(current, new LinearLayout.LayoutParams(-1, -2));
        content.addView(copy, new LinearLayout.LayoutParams(-1, -2));
    }

    // ---- 首页磁贴 ----
    private List<String> pinnedTiles() { return HomeLayout.parseList(prefs.getString("home_pinned", "")); }
    private Set<String> hiddenTiles() { return new HashSet<>(HomeLayout.parseList(prefs.getString("home_hidden", ""))); }
    private boolean compactHome() { return "compact".equals(prefs.getString("home_density", "comfort")); }
    private String homeLayoutMode() { return prefs.getString("home_layout", "auto"); }

    /** 首页偏好改动后：缓存的页面颜色/排列已过期，全部丢弃。 */
    private void saveHome(SharedPreferences.Editor edit) {
        edit.apply();
        MapleVisuals.loadAccent(this);
        cachedPages.clear();
    }

    private Runnable tileAction(String id) {
        switch (id) {
            case "downloads": return this::downloads;
            case "packs": return this::packs;
            case "account": return () -> launcher(6);
            case "friends": return this::friends;
            case "offline": return this::offline;
            case "room": return () -> startActivity(new Intent(this, RoomActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            case "servers": return this::servers;
            case "controls": return this::controls;
            case "performance": return this::performance;
            case "device": return this::device;
            case "diagnostics": return this::diagnostics;
            case "guide": return this::guide;
            default: return this::home;
        }
    }

    /** 按宽度自动分列的磁贴网格；折叠屏展开/分屏时随实际宽度重排。 */
    static final class TileGrid extends ViewGroup {
        private final String mode;
        private final int gap;
        private int columns = 1;

        TileGrid(Context context, String mode) {
            super(context);
            this.mode = mode;
            gap = Math.round(10 * context.getResources().getDisplayMetrics().density);
        }

        int columns() { return columns; }

        /** 卡片横排（图标在左）或竖排（图标在上）；只改布局参数，不重建视图。 */
        static void setWide(View child, boolean wide) {
            if (!(child instanceof LinearLayout card) || card.getChildCount() < 2) return;
            int orientation = wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL;
            if (card.getOrientation() == orientation) return;
            card.setOrientation(orientation);
            card.setGravity(wide ? Gravity.CENTER_VERTICAL : Gravity.START);
            float d = card.getResources().getDisplayMetrics().density;
            View icon = card.getChildAt(0);
            LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(icon.getLayoutParams().width, icon.getLayoutParams().height);
            if (wide) iconLp.setMarginEnd(Math.round(12 * d)); else iconLp.bottomMargin = Math.round(10 * d);
            icon.setLayoutParams(iconLp);
            card.getChildAt(1).setLayoutParams(new LinearLayout.LayoutParams(wide ? 0 : -1, -2, wide ? 1 : 0));
            if (!(card.getTag() instanceof Integer)) card.setTag(card.getMinimumHeight());
            int original = (Integer) card.getTag();
            card.setMinimumHeight(wide ? Math.min(original, Math.round(68 * d)) : original);
        }

        /** 某行实际有几个格子：最后一行不足时按剩余数量平分整行，避免留空洞。 */
        private int rowItems(int rowStart) { return Math.min(columns, getChildCount() - rowStart); }

        private int cellWidth(int width, int items) { return Math.max(0, (width - gap * (items - 1)) / items); }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int width = MeasureSpec.getSize(widthSpec);
            float density = getResources().getDisplayMetrics().density;
            columns = HomeLayout.columns(mode, Math.round(width / density));
            int count = getChildCount();
            int height = 0;
            for (int start = 0; start < count; start += columns) {
                int items = rowItems(start), cell = cellWidth(width, items), max = 0;
                // 多列网格里单独占一整行的卡片改为横排，免得变成又宽又空的竖卡
                boolean wide = items == 1 && columns > 1;
                for (int i = start; i < start + items; i++) setWide(getChildAt(i), wide || "list".equals(mode));
                for (int i = start; i < start + items; i++) {
                    getChildAt(i).measure(MeasureSpec.makeMeasureSpec(cell, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                    max = Math.max(max, getChildAt(i).getMeasuredHeight());
                }
                // 同一行等高，避免副标题换行时参差
                for (int i = start; i < start + items; i++)
                    getChildAt(i).measure(MeasureSpec.makeMeasureSpec(cell, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(max, MeasureSpec.EXACTLY));
                height += max + (start > 0 ? gap : 0);
            }
            setMeasuredDimension(width, height);
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int width = r - l;
            int y = 0;
            boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
            for (int start = 0; start < getChildCount(); start += columns) {
                int items = rowItems(start), cell = cellWidth(width, items), rowHeight = 0;
                for (int j = start; j < start + items; j++) {
                    View child = getChildAt(j);
                    int col = j - start;
                    int x = rtl ? width - (col + 1) * cell - col * gap : col * (cell + gap);
                    child.layout(x, y, x + cell, y + child.getMeasuredHeight());
                    rowHeight = Math.max(rowHeight, child.getMeasuredHeight());
                }
                y += rowHeight + gap;
            }
        }
    }

    private View tileView(HomeLayout.Tile tile, boolean pinned, boolean list, boolean compact) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(list ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        card.setGravity(list ? Gravity.CENTER_VERTICAL : Gravity.START);
        int pad = dp(compact ? 10 : 14);
        card.setPadding(pad, pad, pad, pad);
        card.setMinimumHeight(dp(compact ? 56 : (list ? 68 : 112)));
        card.setBackground(MapleVisuals.tileBackground(this, pinned));
        card.setClickable(true);
        card.setFocusable(true);
        card.setContentDescription(tile.title + "，" + tile.subtitle + (pinned ? "，已固定" : ""));
        View icon = new View(this);
        icon.setBackground(new MapleVisuals.LineIcon(tile.icon, MapleVisuals.ICON, true));
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        int size = dp(compact ? 32 : 40);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(size, size);
        if (list) iconLp.setMarginEnd(dp(12)); else iconLp.bottomMargin = dp(compact ? 6 : 10);
        card.addView(icon, iconLp);
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setText(tile.title);
        title.setTextSize(compact ? 15 : 16);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setTextColor(MapleVisuals.TEXT);
        title.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        words.addView(title);
        if (!compact || list) {
            TextView sub = new TextView(this);
            sub.setText(tile.subtitle);
            sub.setTextSize(12.5f);
            sub.setTextColor(MapleVisuals.MUTED);
            sub.setPadding(0, dp(2), 0, 0);
            sub.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            words.addView(sub);
        }
        card.addView(words, new LinearLayout.LayoutParams(list ? 0 : -1, -2, list ? 1 : 0));
        Runnable action = tileAction(tile.id);
        card.setOnClickListener(v -> action.run());
        card.setOnLongClickListener(v -> { tileMenu(tile); return true; });
        return card;
    }

    private void tileMenu(HomeLayout.Tile tile) {
        prefs.edit().putBoolean("home_tip_seen", true).apply();
        List<String> pinned = pinnedTiles();
        boolean isPinned = pinned.contains(tile.id);
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        labels.add(isPinned ? "从常用移除" : "固定到常用");
        actions.add(() -> saveHome(prefs.edit().putString("home_pinned", HomeLayout.join(HomeLayout.togglePin(pinned, tile.id)))));
        if (isPinned && pinned.indexOf(tile.id) > 0) {
            labels.add("在常用中前移");
            actions.add(() -> saveHome(prefs.edit().putString("home_pinned", HomeLayout.join(HomeLayout.move(pinned, tile.id, -1)))));
        }
        if (isPinned && pinned.indexOf(tile.id) < pinned.size() - 1) {
            labels.add("在常用中后移");
            actions.add(() -> saveHome(prefs.edit().putString("home_pinned", HomeLayout.join(HomeLayout.move(pinned, tile.id, 1)))));
        }
        labels.add("从首页隐藏");
        actions.add(() -> {
            List<String> hidden = new ArrayList<>(hiddenTiles());
            hidden.add(tile.id);
            saveHome(prefs.edit().putString("home_hidden", HomeLayout.join(hidden)));
            Toast.makeText(this, "已隐藏「" + tile.title + "」，可在自定义首页恢复", Toast.LENGTH_LONG).show();
        });
        labels.add("自定义首页…");
        actions.add(this::customize);
        MapleVisuals.dialog(this).setTitle(tile.title)
                .setItems(labels.toArray(new String[0]), (d, which) -> {
                    int y = scroll.getScrollY();
                    actions.get(which).run();
                    if (screen.equals("home")) { home(); scroll.post(() -> scroll.scrollTo(0, y)); }
                })
                .setNegativeButton("取消", null).show();
    }

    private void home() {
        if (homeSummaryVersion != null && (!homeSummaryVersion.equals(prefs.getString("home_current_version", ""))
                || !homeSummaryPlayer.equals(prefs.getString("home_current_player", "")))) {
            cachedPages.remove("home");
        }
        if(restorePage("home"))return;
        page("home", "", "");
        homeHero();
        Button play = button("开始游戏", () -> launcher(0, null, true), true);
        MapleVisuals.icon(play, "play", true);
        play.setMinHeight(dp(56));
        note(homeSummaryVersion.isEmpty() ? "游戏库为空时会自动下载推荐原版。" : "会自动为你的设备选择画面与运行环境。");

        boolean list = "list".equals(homeLayoutMode());
        boolean compact = compactHome();
        List<String> pinned = pinnedTiles();
        List<HomeLayout.Section> sections = HomeLayout.arrange(pinned, hiddenTiles());
        for (HomeLayout.Section s : sections) {
            section(s.title);
            TileGrid grid = new TileGrid(this, list ? "list" : "auto");
            for (HomeLayout.Tile tile : s.tiles) grid.addView(tileView(tile, pinned.contains(tile.id), list, compact));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = dp(4);
            content.addView(grid, lp);
        }
        if (sections.isEmpty()) note("所有入口都已隐藏。可在下方「自定义首页」恢复。");
        if (pinned.isEmpty() && !prefs.getBoolean("home_tip_seen", false))
            note("提示：长按任一入口可固定到「常用」、调整顺序或隐藏。");
        Button customize = button("自定义首页 · 主题色 / 布局 / 入口", this::customize, false);
        MapleVisuals.LineIcon paletteIcon = new MapleVisuals.LineIcon("palette", MapleVisuals.ICON, false);
        paletteIcon.setBounds(0, 0, dp(20), dp(20));
        customize.setCompoundDrawablesRelative(paletteIcon, null, null, null);
        customize.setCompoundDrawablePadding(dp(10));
        ((LinearLayout.LayoutParams) customize.getLayoutParams()).topMargin = dp(22);
        Button advanced = button("高级设置（专业用户）", this::confirmAdvanced, false);
        MapleVisuals.icon(advanced, "more", false);
    }

    private void confirmAdvanced() {
        MapleVisuals.dialog(this).setTitle("高级设置")
                .setMessage("这里是专业设置。可调整每个版本的运行环境、管理扩展或使用完整布局编辑器。")
                .setPositiveButton("进入高级设置", (dialog, which) -> {
                    capture();
                    stopWork(null);
                    startActivity(new Intent(this, SplashActivity.class).putExtra("maple_advanced", true));
                })
                .setNegativeButton("返回", null).show();
    }

    private void customize() {
        page("customize", "自定义首页", "改动立即保存，返回首页即可看到。长按首页入口也能固定或隐藏。");
        prefs.edit().putBoolean("home_tip_seen", true).apply();

        section("主题色");
        LinearLayout swatches = new LinearLayout(this);
        swatches.setOrientation(LinearLayout.HORIZONTAL);
        String currentAccent = prefs.getString("home_accent", HomeLayout.ACCENTS.keySet().iterator().next());
        if (!HomeLayout.ACCENTS.containsKey(currentAccent)) currentAccent = HomeLayout.ACCENTS.keySet().iterator().next();
        for (Map.Entry<String, Integer> e : HomeLayout.ACCENTS.entrySet()) {
            boolean selected = e.getKey().equals(currentAccent);
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER_HORIZONTAL);
            item.setPadding(0, dp(4), 0, dp(4));
            View dot = new View(this);
            android.graphics.drawable.GradientDrawable circle = new android.graphics.drawable.GradientDrawable();
            circle.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            circle.setColor(e.getValue());
            circle.setStroke(dp(selected ? 3 : 1), selected ? MapleVisuals.TEXT : MapleVisuals.BORDER);
            dot.setBackground(circle);
            item.addView(dot, new LinearLayout.LayoutParams(dp(38), dp(38)));
            TextView name = text(e.getKey(), 12, selected ? MapleVisuals.TEXT : MapleVisuals.MUTED);
            name.setPadding(0, dp(4), 0, 0);
            name.setGravity(Gravity.CENTER_HORIZONTAL);
            item.addView(name, new LinearLayout.LayoutParams(-1, -2));
            item.setClickable(true);
            item.setFocusable(true);
            item.setContentDescription("主题色 " + e.getKey() + (selected ? "，已选" : ""));
            item.setBackground(new android.graphics.drawable.RippleDrawable(
                    ColorStateList.valueOf(MapleVisuals.withAlpha(MapleVisuals.ACCENT, 0x40)), null,
                    MapleVisuals.surface(this, 0xffffffff, 14, 0)));
            String key = e.getKey();
            item.setOnClickListener(v -> { saveHome(prefs.edit().putString("home_accent", key)); customize(); });
            swatches.addView(item, new LinearLayout.LayoutParams(0, -2, 1));
        }
        content.addView(swatches, new LinearLayout.LayoutParams(-1, -2));

        section("布局");
        segmented(new String[]{"自动网格", "单列列表"}, new String[]{"auto", "list"}, "home_layout", homeLayoutMode());
        segmented(new String[]{"舒适", "紧凑"}, new String[]{"comfort", "compact"}, "home_density", compactHome() ? "compact" : "comfort");

        List<String> pinned = pinnedTiles();
        section("常用排序");
        if (pinned.isEmpty()) note("还没有固定的入口。在下方勾选「固定」，或在首页长按入口。");
        for (int i = 0; i < pinned.size(); i++) {
            String id = pinned.get(i);
            HomeLayout.Tile tile = HomeLayout.find(id);
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView label = text((i + 1) + ". " + tile.title, 15, MapleVisuals.TEXT);
            row.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
            Button up = actionButton("上移", () -> { saveHome(prefs.edit().putString("home_pinned", HomeLayout.join(HomeLayout.move(pinned, id, -1)))); customize(); }, false);
            Button down = actionButton("下移", () -> { saveHome(prefs.edit().putString("home_pinned", HomeLayout.join(HomeLayout.move(pinned, id, 1)))); customize(); }, false);
            up.setEnabled(i > 0); down.setEnabled(i < pinned.size() - 1);
            up.setContentDescription(tile.title + " 上移"); down.setContentDescription(tile.title + " 下移");
            up.setGravity(Gravity.CENTER); down.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(-2, -2); b1.setMarginStart(dp(6));
            LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(-2, -2); b2.setMarginStart(dp(6));
            row.addView(up, b1); row.addView(down, b2);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, -2); rowLp.topMargin = dp(6);
            content.addView(row, rowLp);
        }

        section("首页入口");
        note("「显示」控制入口是否出现在首页；「固定」放进最上面的常用区。");
        Set<String> hidden = hiddenTiles();
        String group = "";
        for (HomeLayout.Tile tile : HomeLayout.TILES) {
            if (!tile.group.equals(group)) {
                group = tile.group;
                TextView g = text(group, 13, MapleVisuals.MUTED);
                g.setPadding(0, dp(10), 0, dp(2));
                content.addView(g);
            }
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(12), dp(4), dp(8), dp(4));
            row.setBackground(MapleVisuals.surface(this, MapleVisuals.SURFACE, 14, MapleVisuals.BORDER));
            View icon = new View(this);
            icon.setBackground(new MapleVisuals.LineIcon(tile.icon, MapleVisuals.ICON, false));
            row.addView(icon, new LinearLayout.LayoutParams(dp(22), dp(22)));
            TextView title = text(tile.title, 15, MapleVisuals.TEXT);
            title.setPadding(dp(10), dp(8), 0, dp(8));
            row.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
            CheckBox show = new CheckBox(this);
            show.setText("显示");
            show.setTextColor(MapleVisuals.MUTED);
            show.setButtonTintList(ColorStateList.valueOf(MapleVisuals.ACCENT));
            show.setChecked(!hidden.contains(tile.id));
            show.setContentDescription(tile.title + " 显示在首页");
            CheckBox pin = new CheckBox(this);
            pin.setText("固定");
            pin.setTextColor(MapleVisuals.MUTED);
            pin.setButtonTintList(ColorStateList.valueOf(MapleVisuals.ACCENT));
            pin.setChecked(pinned.contains(tile.id));
            pin.setEnabled(show.isChecked());
            pin.setContentDescription(tile.title + " 固定到常用");
            show.setOnCheckedChangeListener((b, checked) -> {
                List<String> h = new ArrayList<>(hiddenTiles());
                if (checked) h.remove(tile.id); else if (!h.contains(tile.id)) h.add(tile.id);
                saveHome(prefs.edit().putString("home_hidden", HomeLayout.join(h)));
                pin.setEnabled(checked);
            });
            pin.setOnCheckedChangeListener((b, checked) -> {
                List<String> p = pinnedTiles();
                if (checked != p.contains(tile.id)) {
                    saveHome(prefs.edit().putString("home_pinned", HomeLayout.join(HomeLayout.togglePin(p, tile.id))));
                    int y = scroll.getScrollY();
                    customize();
                    scroll.post(() -> scroll.scrollTo(0, y));
                }
            });
            row.addView(show);
            LinearLayout.LayoutParams pinLp = new LinearLayout.LayoutParams(-2, -2); pinLp.setMarginStart(dp(4));
            row.addView(pin, pinLp);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, -2); rowLp.topMargin = dp(6);
            content.addView(row, rowLp);
        }

        section("重置");
        button("恢复默认首页", () -> MapleVisuals.dialog(this).setTitle("恢复默认首页？")
                .setMessage("主题色、布局、常用和隐藏的入口都会恢复默认。游戏、存档和好友不受影响。")
                .setNegativeButton("取消", null)
                .setPositiveButton("恢复", (d, w) -> {
                    saveHome(prefs.edit().remove("home_accent").remove("home_layout").remove("home_density")
                            .remove("home_pinned").remove("home_hidden"));
                    customize();
                }).show(), false);
    }

    /** 两/三段选择；选中项用主色填充。 */
    private void segmented(String[] labels, String[] values, String key, String current) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < labels.length; i++) {
            String value = values[i];
            boolean on = value.equals(current);
            Button b = actionButton(labels[i], () -> {
                int y = scroll.getScrollY();
                saveHome(prefs.edit().putString(key, value));
                customize();
                scroll.post(() -> scroll.scrollTo(0, y));
            }, on);
            b.setGravity(Gravity.CENTER);
            b.setContentDescription(labels[i] + (on ? "，已选" : ""));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            if (i > 0) lp.setMarginStart(dp(8));
            row.addView(b, lp);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(8);
        content.addView(row, lp);
    }
    private void launcher(int page) {
        launcher(page, null);
    }
    private void launcher(int page, ServerAddress friend) {
        launcher(page, friend, false);
    }

    private void launcher(int page, ServerAddress friend, boolean play) {
        if(SystemClock.elapsedRealtime()-lastLaunch<1500 && lastLaunch!=0)return;
        lastLaunch=SystemClock.elapsedRealtime(); capture(); stopWork(null);
        ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(scroll.getWindowToken(),0);
        Intent i=new Intent(this,SplashActivity.class);
        i.putExtra("maple_page",page);
        if (play) i.putExtra(EXTRA_PLAY, true).putExtra(MaplePlayRequest.EXTRA_TOKEN, MaplePlayRequest.create());
        else if (friend == null && page == 7) i.putExtra("maple_simple_page", "versions");
        else if (friend == null && page == 6) i.putExtra("maple_simple_page", "accounts");
        if (friend != null) i.putExtra(FriendJoinRequest.EXTRA_TOKEN, FriendJoinRequest.create(friend));
        startActivity(i);
    }
    private void download(int id,String source) {
        capture();stopWork(null);
        Intent intent=new Intent(this,SplashActivity.class).putExtra("maple_page",2)
            .putExtra("maple_download_page",DownloadNavigation.page(id)).putExtra("maple_download_source",DownloadNavigation.source(source));
        if (id == 15010) intent.putExtra("maple_simple_page", "downloads");
        startActivity(intent);
    }
    private void website(String url){try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}catch(ActivityNotFoundException e){Toast.makeText(this,"未找到浏览器，请先安装或启用浏览器",Toast.LENGTH_LONG).show();}}
    private void curse(int page) {
        // 没有官方 Key 时 CurseForgeRemoteModRepository 自动走 MCIM 镜像，内置搜索可直接用
        download(page,"curseforge");
    }
    private void downloads(){
        page("downloads","下载中心","按任务选择：安装游戏、搜索资源、导入整合包。已安装版本在游戏库管理。");
        button("安装游戏版本 · 正式版 / 快照 / 旧版",()->download(15010,"aggregate"),true);
        note("在版本列表选择基础版本，再选择可用的 Forge、NeoForge、Fabric 或 Quilt。以列表实际提供的兼容组合为准；创建不同名称的实例，避免把模组混装到同一实例。");
        button("Modrinth · 整合包搜索与安装",()->download(15011,"modrinth"),false);
        button("CurseForge · 整合包渠道",()->curse(15011),false);
        button("从手机文件导入整合包",this::packs,false);
        button("模组搜索 · Modrinth",()->download(15012,"modrinth"),false);
        button("资源包搜索 · Modrinth",()->download(15013,"modrinth"),false);
        button("光影搜索 · Modrinth",()->download(15015,"modrinth"),false);
        button("查看下载收藏",()->download(15016,"aggregate"),false);
        note("整合包平台与游戏本体下载源是不同选项。切换下面的源不会绕过平台的API限制或作者禁止第三方下载的设置。光影和电脑原生模组不保证在安卓可用。");
        sourceChoice("版本清单来源","version_source");sourceChoice("游戏文件来源","file_source");
        note(prefs.getBoolean("pending_version_source",false)||prefs.getBoolean("pending_file_source",false)?"下载源偏好已保存，进入完整启动器后应用。":"更改偏好后，下一次进入完整启动器时应用；正在进行的下载不强行切换。旧版未应用的来源选择请重新选择一次。");
        button("打开完整启动器下载设置",()->launcher(5),false);
    }
    private void sourceChoice(String title,String key){
        String[] names={"自动选择","优先官方源","优先 BMCLAPI 镜像"},values={"DEFAULT","OFFICIAL","MIRROR"};
        String current=prefs.getString(key,"DEFAULT");int selected=0;for(int i=0;i<values.length;i++)if(values[i].equals(current))selected=i;
        // 先判 FILES_DIR：路径未加载时触碰 ConfigHolder 会让配置路径固化成 /null
        if(!prefs.getBoolean("pending_"+key,false)&&com.tungsten.fclauncher.utils.FCLPath.FILES_DIR!=null&&com.tungsten.fcl.setting.ConfigHolder.isInit()) {
            current="version_source".equals(key)?com.tungsten.fcl.setting.ConfigHolder.config().getVersionListSource():com.tungsten.fcl.setting.ConfigHolder.config().getFileDownloadSource();
            for(int i=0;i<values.length;i++)if(values[i].equals(current))selected=i;
        }
        final int initial=selected;
        button(title+"："+names[selected],()->MapleVisuals.dialog(this).setTitle(title).setSingleChoiceItems(names,initial,(d,which)->{
            prefs.edit().putString(key,values[which]).putBoolean("pending_"+key,true).apply();d.dismiss();downloads();
        }).setNegativeButton("取消",null).show(),false);
    }
    private SharedPreferences friendPrefs() {
        return getSharedPreferences("maple_friends", MODE_PRIVATE);
    }

    private void friends() {
        page("friends", "好友", "保存好友分享的 Java 游戏地址。点「加入」会使用游戏库当前选中的版本和账号。");
        List<ServerBookmarks.Entry> entries = ServerBookmarks.list(friendPrefs());
        if (entries.isEmpty()) {
            friendQuery = "";
            note("还没有好友。添加一个地址后，就可以从这里直接加入。");
        } else {
            SearchView search = new SearchView(new ContextThemeWrapper(this, android.R.style.Theme_Material));
            search.setIconifiedByDefault(false);
            search.setBackground(MapleVisuals.surface(this, MapleVisuals.INPUT, 12, 0x1affffff));
            search.setQueryHint("搜索昵称或游戏地址");
            search.setQuery(friendQuery, false);
            content.addView(search, new LinearLayout.LayoutParams(-1, -2));
            Map<ServerBookmarks.Entry, View> rows = new LinkedHashMap<>();
            TextView status = workArea("检测可查看好友服务器的版本和玩家人数。");
            for (ServerBookmarks.Entry friend : entries) {
                LinearLayout row = new FriendRow(this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                LinearLayout.LayoutParams rowLayout = new LinearLayout.LayoutParams(-1, -2);
                rowLayout.topMargin = dp(8);
                content.addView(row, rowLayout);
                rows.put(friend, row);
                row.addView(actionButton("加入 " + friend.name + "\n" + friend.address, () -> joinFriend(friend), false),
                        new LinearLayout.LayoutParams(0, -2, 1));
                Button details = actionButton("连接详情", () -> friendDetails(friend, status), false);
                details.setContentDescription(friend.name + "的连接详情");
                LinearLayout.LayoutParams detailsLayout = new LinearLayout.LayoutParams(-2, -2);
                detailsLayout.setMarginStart(dp(8));
                row.addView(details, detailsLayout);
            }
            TextView empty = text("没有匹配的好友", 15, MapleVisuals.MUTED);
            empty.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            content.addView(empty);
            search.setOnQueryTextListener(new SearchView.OnQueryTextListener() {
                @Override public boolean onQueryTextChange(String query) {
                    friendQuery = query;
                    filterFriendRows(rows, empty, query);
                    return true;
                }
                @Override public boolean onQueryTextSubmit(String query) {
                    search.clearFocus();
                    return true;
                }
            });
            filterFriendRows(rows, empty, friendQuery);
        }
        button("添加好友", () -> editFriend(null), true);
        if (!entries.isEmpty()) button("管理好友", () -> manageFriends(entries), false);
        button("用临时房间码加入",
                () -> startActivity(new Intent(this, RoomActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)), false);
        note("好友记录保存在本机。好友开房后若换了地址或端口，可以在管理里更新。");
    }

    private static void filterFriendRows(Map<ServerBookmarks.Entry, View> rows, TextView empty, String query) {
        boolean found = false;
        for (Map.Entry<ServerBookmarks.Entry, View> item : rows.entrySet()) {
            boolean matches = item.getKey().matchesSearch(query);
            item.getValue().setVisibility(matches ? View.VISIBLE : View.GONE);
            found |= matches;
        }
        empty.setVisibility(found ? View.GONE : View.VISIBLE);
    }

    static final class FriendRow extends LinearLayout {
        FriendRow(Context context) { super(context); }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            Button details = (Button) getChildAt(1);
            float density = getResources().getDisplayMetrics().density;
            int gap = Math.round(8 * density);
            int detailsWidth = Math.max(details.getMinimumWidth(),
                    (int) Math.ceil(details.getPaint().measureText(details.getText().toString()))
                            + details.getPaddingLeft() + details.getPaddingRight());
            boolean stacked = MeasureSpec.getSize(widthSpec) < detailsWidth + gap + Math.max(
                    Math.round(200 * density), Math.round(13 * details.getTextSize()));
            if (stacked != (getOrientation() == VERTICAL)) {
                setOrientation(stacked ? VERTICAL : HORIZONTAL);
                View join = getChildAt(0);
                join.setLayoutParams(new LayoutParams(stacked ? LayoutParams.MATCH_PARENT : 0,
                        LayoutParams.WRAP_CONTENT, stacked ? 0 : 1));
                LayoutParams params = new LayoutParams(stacked ? LayoutParams.MATCH_PARENT : LayoutParams.WRAP_CONTENT,
                        LayoutParams.WRAP_CONTENT);
                params.setMarginStart(stacked ? 0 : gap);
                params.topMargin = stacked ? gap : 0;
                details.setLayoutParams(params);
            }
            super.onMeasure(widthSpec, heightSpec);
        }
    }

    private void friendDetails(ServerBookmarks.Entry friend, TextView status) {
        String[] actions = FriendShortcuts.supported(this)
                ? new String[]{"检测连接", "复制地址", "添加到桌面"}
                : new String[]{"检测连接", "复制地址"};
        MapleVisuals.dialog(this).setTitle(friend.toString()).setItems(actions, (dialog, index) -> {
            if (index == 0) checkServer(friend.name, ServerAddress.parse(friend.address), status);
            else if (index == 1) copyFriendAddress(friend.address);
            else {
                ServerBookmarks.Entry saved = ServerBookmarks.forPinning(friendPrefs(), friend.address);
                if (saved == null || !FriendShortcuts.requestPin(this, saved))
                    Toast.makeText(this, "桌面快捷方式暂不可用", Toast.LENGTH_LONG).show();
                friends();
            }
        }).setNegativeButton("取消", null).show();
    }

    private void manageFriends(List<ServerBookmarks.Entry> entries) {
        CharSequence[] names = entries.stream().map(entry -> (CharSequence) entry.toString()).toArray(CharSequence[]::new);
        MapleVisuals.dialog(this).setTitle("管理好友").setItems(names, (dialog, index) -> {
            ServerBookmarks.Entry friend = entries.get(index);
            MapleVisuals.dialog(this).setTitle(friend.name)
                    .setItems(new String[]{"修改资料", "复制游戏地址", "移除好友"}, (actions, action) -> {
                        if (action == 0) editFriend(friend);
                        else if (action == 1) copyFriendAddress(friend.address);
                        else MapleVisuals.dialog(this).setTitle("移除 " + friend.name + "？")
                                .setNegativeButton("取消", null)
                                .setPositiveButton("移除", (confirmation, ignored) -> {
                                    ServerBookmarks.remove(friendPrefs(), friend.address);
                                    FriendShortcuts.refresh(this, friend, true);
                                    friends();
                                }).show();
                    }).show();
        }).setNegativeButton("取消", null).show();
    }

    private void editFriend(ServerBookmarks.Entry existing) {
        editFriend(existing, null);
    }

    private void editFriend(ServerBookmarks.Entry existing, Bundle draft) {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(24), 0, dp(24), 0);
        EditText name = new EditText(this);
        MapleVisuals.styleInput(name);
        name.setHint("好友昵称");
        name.setSingleLine();
        name.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(48)});
        EditText address = new EditText(this);
        MapleVisuals.styleInput(address);
        address.setHint("游戏地址，例如 192.168.1.20:25565");
        address.setSingleLine();
        address.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        address.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(280)});
        if (existing != null) {
            name.setText(existing.name);
            address.setText(existing.address);
        }
        if (draft != null) {
            name.setText(draft.getString("name"));
            address.setText(draft.getString("address"));
        }
        form.addView(name);
        LinearLayout.LayoutParams addressSize = new LinearLayout.LayoutParams(-1, -2);
        addressSize.topMargin = dp(8);
        form.addView(address, addressSize);
        ScrollView editorScroll = new ScrollView(this);
        editorScroll.addView(form);
        AlertDialog dialog = MapleVisuals.dialog(this)
                .setTitle(existing == null ? "添加好友" : "修改好友")
                .setView(editorScroll).setNegativeButton("取消", null).setPositiveButton("保存", null).show();
        saveFriendEditor = state -> {
            Bundle editor = new Bundle();
            if (existing != null) editor.putString("original", existing.address);
            editor.putString("name", name.getText().toString());
            editor.putString("address", address.getText().toString());
            state.putBundle("friendEditor", editor);
        };
        dialog.setOnDismissListener(ignored -> saveFriendEditor = null);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String nickname = name.getText().toString().trim();
            if (nickname.isEmpty()) {
                name.setError("请输入好友昵称");
                return;
            }
            final ServerAddress endpoint;
            try {
                endpoint = ServerAddress.parse(address.getText().toString());
            } catch (IllegalArgumentException invalid) {
                address.setError(invalid.getMessage());
                return;
            }
            String oldAddress = existing == null ? null : existing.address;
            List<ServerBookmarks.Entry> saved = ServerBookmarks.list(friendPrefs());
            if (ServerBookmarks.duplicateFriend(saved, endpoint, oldAddress)) {
                address.setError("已保存这个游戏地址，请在管理好友中修改");
                return;
            }
            if (existing == null && saved.size() >= ServerBookmarks.LIMIT) {
                name.setError("好友列表已满，最多可保存 " + ServerBookmarks.LIMIT + " 个地址");
                return;
            }
            ServerBookmarks.save(friendPrefs(), oldAddress, nickname, endpoint.inputString());
            if (existing != null && existing.shortcutId != null)
                FriendShortcuts.refresh(this, ServerBookmarks.findShortcut(friendPrefs(), existing.shortcutId), false);
            if (!new ServerBookmarks.Entry(nickname, endpoint).matchesSearch(friendQuery)) friendQuery = "";
            dialog.dismiss();
            friends();
        });
    }

    private void joinFriend(ServerBookmarks.Entry friend) {
        if (JVMActivity.hasRunningSession()) {
            MapleVisuals.dialog(this).setTitle("游戏正在运行")
                    .setMessage("复制好友地址，回到游戏后在「多人游戏 → 直接连接」中粘贴。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("复制地址", (dialog, ignored) -> copyFriendAddress(friend.address)).show();
            return;
        }
        launcher(7, ServerAddress.parse(friend.address));
    }

    private void copyFriendAddress(String address) {
        ClipboardManager clipboard = getSystemService(ClipboardManager.class);
        if (clipboard == null) return;
        clipboard.setPrimaryClip(ClipData.newPlainText("好友游戏地址", address));
        Toast.makeText(this, "已复制游戏地址", Toast.LENGTH_SHORT).show();
    }

    private void servers() {
        page("servers","和电脑一起玩","连接同一台 Java 服务器，双方版本和模组需兼容。");
        EditText name=field("server_name_draft","服务器名称",prefs.getString("server_name","我的电脑"));
        EditText address=field("server_draft","地址，例如 192.168.1.20:25565",prefs.getString("server",""));
        TextView status=workArea("可先检测服务器状态，再设置启动加入地址。");
        button("检测 Java 服务器",()->{
            final ServerAddress endpoint; try{endpoint=ServerAddress.parse(address.getText().toString());}catch(Exception e){address.setError(e.getMessage());return;}
            checkServer("Java 服务器", endpoint, status);
        },false);
        button("保存并设置启动加入地址",()->{try{String endpoint=ServerAddress.parse(address.getText().toString()).inputString(); ServerBookmarks.save(prefs,name.getText().toString(),endpoint); prefs.edit().putString("server_name",name.getText().toString()).putString("server",endpoint).putBoolean("pending_server",true).apply();launcher(7);}catch(Exception e){address.setError(e.getMessage());}},true);
        for(ServerBookmarks.Entry saved:ServerBookmarks.list(prefs)) { Button b=button(saved.name+" · "+saved.address,()->{name.setText(saved.name);address.setText(saved.address);},false); b.setOnLongClickListener(v->{MapleVisuals.dialog(this).setTitle("删除常用服务器？").setMessage(saved.name).setPositiveButton("删除",(d,w)->{ServerBookmarks.remove(prefs,saved.address);servers();}).setNegativeButton("取消",null).show();return true;}); }
        note("点击常用地址回填，长按可删除。检测失败时检查电脑 IP、实际端口、防火墙和双方网络；不带端口的域名会先查询 DNS SRV；明确填写端口时直接使用该地址。");
        button("清除自动加入地址",()->{prefs.edit().putString("server","").putBoolean("pending_server",true).apply(); address.setText("");status.setText("已清除；下次进入完整启动器时同步。");},false);
        button("打开房间码直连面板",()->startActivity(new Intent(this,RoomActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)),false);
    }

    private void checkServer(String name, ServerAddress endpoint, TextView status) {
        if (jobs.isBusy()) {
            Toast.makeText(this, "已有检测正在进行，可先取消再重试", Toast.LENGTH_SHORT).show();
            return;
        }
        status.requestRectangleOnScreen(new android.graphics.Rect(0, 0, status.getWidth(), status.getHeight()));
        status.setText("正在检测 " + name + "，最长等待 12 秒…");
        long start = SystemClock.elapsedRealtime();
        work(status, 12000, ticket -> {
            MinecraftStatus.Result resolved = MinecraftStatus.queryDetailed(endpoint, ticket, 5000);
            JSONObject json = new JSONObject(resolved.json);
            JSONObject version = json.optJSONObject("version");
            JSONObject players = json.optJSONObject("players");
            String gameVersion = version == null ? "未提供" : shortLabel(version.optString("name", "未提供"));
            int online = players == null ? -1 : players.optInt("online", -1);
            int capacity = players == null ? -1 : players.optInt("max", -1);
            String population = online < 0 || capacity < 0 ? "未提供" : online + "/" + capacity;
            return name + " · Java 状态响应正常 · " + (SystemClock.elapsedRealtime() - start) + " ms"
                    + "\n版本：" + gameVersion + "\n玩家：" + population
                    + "\n连接地址：" + resolved.destination + (resolved.srv ? "（DNS SRV）" : "");
        }, result -> status.setText(result + "\n加入时仍需匹配游戏版本、账号和模组。"));
    }
    private void offline() {
        if(restorePage("offline"))return;
        page("offline","离线账号与局域网","仅用于允许离线身份的私人 Java 服务器。");
        EditText name=field("offline_name_draft","昵称：3～16位英文、数字或下划线",prefs.getString("offline_name","MaplePlayer"));
        EditText address=field("offline_server_draft","电脑局域网 IP:端口",prefs.getString("server",""));
        TextView status=workArea("连接同一 Wi-Fi；普通正版局域网房间不保证接受离线身份。");
        button("使用此离线账号，进入游戏库",()->{try{String n=OfflineIdentity.name(name.getText().toString());prefs.edit().putString("offline_name",n).putBoolean("pending_offline",true).apply();launcher(7);}catch(Exception e){name.setError(e.getMessage());}},false);
        button("保存账号和局域网地址",()->{
            final String n,input;try{n=OfflineIdentity.name(name.getText().toString());input=ServerAddress.parse(address.getText().toString()).toString();}catch(Exception e){status.setText(e.getMessage());return;}
            status.setText("正在验证局域网地址…");work(status,10000,t->{String endpoint=OfflineIdentity.localEndpoint(input).toString();t.check();return endpoint;},endpoint->{ServerBookmarks.save(prefs,"局域网",endpoint);prefs.edit().putString("offline_name",n).putBoolean("pending_offline",true).putString("server",endpoint).putBoolean("pending_server",true).apply();launcher(7);});
        },true);
        button("发现局域网房间（8秒）",()->{
            status.setText("正在监听房间广播，可随时取消…");
            work(status,10000,t->{LanDiscovery scan=t.track(new LanDiscovery());return scan.discover(getApplicationContext(),8000);},rooms->{
                if(rooms.isEmpty()){status.setText("未发现广播，请手填电脑 IP 和端口。访客 Wi-Fi、路由器隔离和 VPN 可能阻止发现。");return;}
                String[] labels=new String[rooms.size()];for(int i=0;i<labels.length;i++)labels[i]=rooms.get(i).toString();
                MapleVisuals.dialog(this).setTitle("选择局域网房间").setItems(labels,(d,which)->address.setText(rooms.get(which).address.toString())).show();status.setText("已发现 "+rooms.size()+" 个房间；仍需服务器允许离线账号。");
            });
        },false);
        note("同一昵称生成固定离线 UUID；大小写和改名都会影响服务器识别身份。不同玩家请使用不同昵称。本应用不修改服务器认证设置，也不能用离线身份代替微软认证。");
    }
    private void packs() {
        page("packs","安装你的整合包","选好文件后确认名称与空间，再开始导入。");
        TextView status=workArea("支持 MRPACK、ZIP 和 7z。本地空间还需要容纳解压后的文件。");
        button("选择整合包文件",()->{if(choosingFile)return;choosingFile=true;Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("*/*");i.addCategory(Intent.CATEGORY_OPENABLE);try{startActivityForResult(i,PICK_PACK);}catch(ActivityNotFoundException e){choosingFile=false;status.setText("未找到文件选择器，请启用系统文件应用后重试。");}},true);
        section("在线搜索");
        button("搜索 Modrinth 整合包",()->download(15011,"modrinth"),false);
        button("搜索 CurseForge 整合包",()->curse(15011),false);
        button("下载渠道与更多资源",this::downloads,false);
        note("部分下载源需要独立 API 配置或作者许可。电脑专用原生模组、部分光影和大型整合包不保证能在手机运行。");
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if (request == STORAGE_SETTINGS) {
            finishSharedStoragePermission();
            return;
        }
        if(request==PICK_PACK)choosingFile=false;
        if(request!=PICK_PACK||result!=RESULT_OK||data==null||data.getData()==null)return;
        Uri uri=data.getData();try{getContentResolver().takePersistableUriPermission(uri,data.getFlags()&Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(SecurityException ignored){}
        if(!screen.equals("packs"))packs(); TextView status=taskStatus; status.setText("正在读取文件信息…");
        work(status,15000,t->{String name="";long bytes=-1;try(android.database.Cursor c=getContentResolver().query(uri,new String[]{android.provider.OpenableColumns.DISPLAY_NAME,android.provider.OpenableColumns.SIZE},null,null,null)){if(c!=null&&c.moveToFirst()){int ni=c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME),si=c.getColumnIndex(android.provider.OpenableColumns.SIZE);if(ni>=0)name=c.getString(ni);if(si>=0&&!c.isNull(si))bytes=c.getLong(si);}}
            if (name == null || name.isEmpty()) name = uri.getLastPathSegment();
            PackPreparation.extension(name);
            return name+"\n压缩包："+(bytes<0?"大小未知":bytes/1048576+" MB")+"\n应用存储可用："+new StatFs(getFilesDir().getPath()).getAvailableBytes()/1048576+" MB\n解压和下载还需要额外空间。";
        },details->{status.setText("已读取文件，等待确认。");MapleVisuals.dialog(this).setTitle("确认导入整合包").setMessage(details).setPositiveButton("继续导入",(d,w)->{Intent i=new Intent(this,SplashActivity.class);i.setAction(Intent.ACTION_VIEW);i.setData(uri);i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);i.putExtra("maple_page",2);startActivity(i);}).setNegativeButton("取消",null).show();});
    }
    private void controls() {
        page("controls", "触屏操控", "选择习惯的操作方式。进入游戏后还可以调整按键大小和位置。");
        String selected = prefs.getString("controller", "");
        boolean pending = prefs.getBoolean("pending_controls", false);
        TextView status = workArea(presetStatus(selected, pending));
        section("操作方案");
        controlPreset("基岩·触摸点击", "想操作哪里就点哪里。轻点使用，长按破坏。", MapleIntegration.TOUCH_PRESET, status);
        controlPreset("基岩·准星按键", "把准星对准目标，再按使用键或破坏键。", MapleIntegration.CROSSHAIR_PRESET, status);
        section("布局工具");
        Button test = button("检测触点与按键", () -> startActivity(new Intent(this, TouchTestActivity.class)), false);
        MapleVisuals.icon(test, "pulse", false);
    }

    private void controlPreset(String title, String detail, String id, TextView status) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(MapleVisuals.surface(this, MapleVisuals.SURFACE, 16, MapleVisuals.BORDER));
        card.setPadding(dp(14), dp(10), dp(14), dp(12));
        card.addView(text(title, 17, INK));
        card.addView(text(detail, 14, MapleVisuals.MUTED));
        Button apply = actionButton("应用：" + title, () -> preset(id, status), false);
        MapleVisuals.icon(apply, "gamepad", false);
        card.addView(apply, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
        size.topMargin = dp(10);
        content.addView(card, size);
    }

    private static String presetStatus(String id, boolean pending) {
        String title = switch (id) {
            case MapleIntegration.TOUCH_PRESET -> "基岩·触摸点击";
            case MapleIntegration.CROSSHAIR_PRESET -> "基岩·准星按键";
            default -> "";
        };
        if (title.isEmpty()) return "选择布局后，下次进入游戏就会使用。";
        return pending ? "已保存 " + title + "，准备好游戏目录后会应用。"
                : "已应用 " + title + "，下次进入游戏生效。";
    }

    private void preset(String id, TextView status) {
        if (JVMActivity.hasLaunchInProgress()) {
            status.setText("请退出游戏后再切换操控布局。");
            return;
        }
        work(status, 10000, ticket -> {
            ticket.check();
            return MapleIntegration.selectHomePreset(getApplicationContext(), id);
        }, applied -> {
            String result = presetStatus(id, !applied);
            status.setText(result);
            Toast.makeText(this, result, Toast.LENGTH_SHORT).show();
        });
    }
    private void performance(){
        page("performance","流畅度与画面","关闭游戏后调整分辨率，下次启动生效。");
        TextView status=workArea("正在读取分辨率设置…");
        Button smooth=button("流畅优先 · 50% 宽高",null,false);
        Button balanced=button("均衡 · 75% 宽高",null,false);
        Button sharp=button("清晰优先 · 100% 宽高",null,false);
        section("自定义比例");
        TextView customLabel = text("拖动选择 25%～100%，松手后保存", 14, MapleVisuals.MUTED);
        content.addView(customLabel);
        SeekBar custom = new SeekBar(this);
        custom.setMax((RenderScale.MAX_PERCENT - RenderScale.MIN_PERCENT) / RenderScale.STEP_PERCENT);
        custom.setProgressTintList(ColorStateList.valueOf(MapleVisuals.ACCENT));
        custom.setThumbTintList(ColorStateList.valueOf(MapleVisuals.ACCENT));
        custom.setProgressBackgroundTintList(ColorStateList.valueOf(MapleVisuals.BORDER));
        custom.setContentDescription("自定义分辨率比例");
        custom.setPadding(dp(8), dp(12), dp(8), dp(12));
        content.addView(custom, new LinearLayout.LayoutParams(-1, -2));
        Button restore=button("恢复调整前的分辨率",null,false);
        restore.setEnabled(false);
        Consumer<RenderScale.Settings> render = settings -> {
            double scale = settings.forced ? 0 : settings.scale;
            MapleVisuals.styleButton(smooth, scale == .5);
            MapleVisuals.styleButton(balanced, scale == .75);
            MapleVisuals.styleButton(sharp, scale == 1);
            restore.setEnabled(settings.canRestore);
            int percent = (int) Math.round(Math.max(RenderScale.MIN_PERCENT, Math.min(RenderScale.MAX_PERCENT, (settings.forced ? 1 : settings.scale) * 100)));
            custom.setProgress((percent - RenderScale.MIN_PERCENT) / RenderScale.STEP_PERCENT);
            customLabel.setText(settings.forced ? "当前为固定分辨率；拖动后改为按比例缩放" : "自定义：" + percent + "%（拖动后松手保存）");
            status.setText(settings.forced
                    ? "下次启动 · 固定分辨率 " + settings.width + " × " + settings.height
                    : String.format(Locale.ROOT, "下次启动 · 宽高 %.0f%%，约绘制 %.0f%% 的像素",
                        scale * 100, scale * scale * 100));
        };
        smooth.setOnClickListener(view -> saveScale(status, .5, render));
        balanced.setOnClickListener(view -> saveScale(status, .75, render));
        sharp.setOnClickListener(view -> saveScale(status, 1, render));
        custom.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            private int percent(int p) { return RenderScale.MIN_PERCENT + p * RenderScale.STEP_PERCENT; }
            @Override public void onProgressChanged(SeekBar bar, int p, boolean fromUser) {
                if (!fromUser) return;
                int pct = percent(p);
                customLabel.setText(String.format(Locale.ROOT, "自定义：%d%%，约绘制 %.0f%% 的像素（松手保存）", pct, pct * pct / 100.0));
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { saveScale(status, percent(bar.getProgress()) / 100.0, render); }
        });
        restore.setOnClickListener(view -> work(status, 8000, ticket -> {
            ticket.check();
            RenderScale.restore(getFilesDir());
            return RenderScale.current(getFilesDir());
        }, render));
        note("分辨率影响绘制量和清晰度，实际帧率也受视距、模组和设备温度影响。");
        refreshRenderScale = () -> work(status, 8000, ticket -> RenderScale.current(getFilesDir()), render);
        refreshRenderScale.run();
    }
    private void saveScale(TextView status, double scale, Consumer<RenderScale.Settings> render) {
        work(status, 8000, ticket -> {
            ticket.check();
            RenderScale.apply(getFilesDir(), scale);
            return RenderScale.current(getFilesDir());
        }, render);
    }
    private record DeviceInfo(String summary, GameStorageLocation storage) {}

    private void device() {
        page("device", "设备与首次使用", "先确认原版能进入世界，再逐步添加模组。");
        TextView status = workArea("正在读取设备状态…");
        section("游戏文件位置");
        if (storageRestartUnconfirmed) {
            note("切换可能未完成。请重新打开枫叶 Java，再到游戏库确认游戏和存档的位置。");
        }
        String storageProblem = prefs.getString("last_storage_problem", "");
        if (!storageProblem.isEmpty()) {
            TextView problem = text(storageProblem, 14, MapleVisuals.MUTED);
            content.addView(problem);
            Button acknowledge = button("知道了", null, false);
            acknowledge.setOnClickListener(view -> {
                if (storageProblem.equals(prefs.getString("last_storage_problem", ""))) {
                    prefs.edit().remove("last_storage_problem").commit();
                }
                problem.setVisibility(View.GONE);
                view.setVisibility(View.GONE);
            });
        }
        TextView location = text("正在读取游戏文件位置…", 14, MapleVisuals.MUTED);
        content.addView(location);
        Button changeStorage = button("更改游戏文件位置", null, false);
        storageChangeButton = changeStorage;
        changeStorage.setEnabled(false);
        note("① 安装游戏版本和对应 Java 运行库。② 选择账号与操控。③ 先单人启动，再联机。\n\n"
                + "Java 版本以游戏清单和模组加载器的要求为准。首次准备资源仍需网络。");
        button("打开游戏库", () -> launcher(7), true);
        work(status, 8000, ticket -> {
            ActivityManager.MemoryInfo memory = new ActivityManager.MemoryInfo();
            getSystemService(ActivityManager.class).getMemoryInfo(memory);
            String summary = "Android " + Build.VERSION.RELEASE + " / API " + Build.VERSION.SDK_INT
                    + "\n架构：" + Arrays.toString(Build.SUPPORTED_ABIS)
                    + "\n总内存：" + memory.totalMem / 1048576 + " MB；可用：" + memory.availMem / 1048576 + " MB"
                    + "\n应用存储可用：" + new StatFs(getFilesDir().getPath()).getAvailableBytes() / 1048576 + " MB";
            return new DeviceInfo(summary, GameStorageLocation.current(this));
        }, info -> {
            status.setText(info.summary());
            GameStorageLocation storage = info.storage();
            location.setText(storage.label() + "\n" + storage.directory().getAbsolutePath());
            changeStorage.setText("切换到" + GameStorageLocation.label(storage.switchToPrivate()));
            changeStorage.setOnClickListener(view -> confirmStorageSwitch(storage.switchToPrivate()));
            changeStorage.setEnabled(!storageSwitchInProgress);
        });
    }

    private void confirmStorageSwitch(boolean privateMode) {
        if (storageSwitchInProgress) return;
        if (!LegalAgreement.isAccepted(this)) {
            MapleVisuals.dialog(this).setTitle("先完成首次准备")
                    .setMessage("请先打开游戏库，确认用户协议和隐私政策。回到这里后就可以切换文件位置。")
                    .setPositiveButton("打开游戏库", (dialog, which) -> launcher(7))
                    .setNegativeButton("取消", null).show();
            return;
        }
        if (storageSwitchBlocked()) return;
        boolean needsPermission = !privateMode && !FCLPath.hasSharedStoragePermission(this);
        String permission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ? "允许访问所有文件" : "存储";
        MapleVisuals.dialog(this).setTitle("切换到" + GameStorageLocation.label(privateMode))
                .setMessage(GameStorageLocation.directory(this, privateMode).getAbsolutePath()
                        + "\n\n游戏和存档会留在原来的位置，不会自动搬过去。切换后启动器将重新打开。"
                        + (needsPermission ? "\n\n请先在系统中开启「" + permission + "」权限。" : ""))
                .setPositiveButton(needsPermission ? "去授权" : "切换并重启", (dialog, which) -> {
                    if (needsPermission) requestSharedStorage();
                    else switchStorage(privateMode);
                }).setNegativeButton("取消", null).show();
    }

    private boolean storageSwitchBlocked() {
        if (!JVMActivity.hasLaunchInProgress()) return false;
        Toast.makeText(this, "请先退出游戏，再切换文件位置。", Toast.LENGTH_LONG).show();
        return true;
    }

    private void requestSharedStorage() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE}, STORAGE_PERMISSION);
            return;
        }
        try {
            startActivityForResult(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:" + getPackageName())), STORAGE_SETTINGS);
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            openStorageSettings(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
        }
    }

    private void openStorageSettings(Intent intent) {
        try {
            startActivityForResult(intent, STORAGE_SETTINGS);
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            Toast.makeText(this, "无法打开系统权限设置。", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(request, permissions, grantResults);
        if (request != STORAGE_PERMISSION) return;
        if (!FCLPath.hasSharedStoragePermission(this) && grantResults.length > 0
                && !shouldShowRequestPermissionRationale(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                && !shouldShowRequestPermissionRationale(Manifest.permission.READ_EXTERNAL_STORAGE)) {
            MapleVisuals.dialog(this).setTitle("需要存储权限")
                    .setMessage("请在应用权限设置中开启「存储」，然后返回。")
                    .setPositiveButton("打开系统设置", (dialog, which) -> openStorageSettings(
                            new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))))
                    .setNegativeButton("取消", null).show();
            return;
        }
        finishSharedStoragePermission();
    }

    private void finishSharedStoragePermission() {
        if (FCLPath.hasSharedStoragePermission(this)) {
            if (screen.equals("device")) switchStorage(false);
        } else {
            sharedStoragePermissionDenied();
        }
    }

    private void sharedStoragePermissionDenied() {
        Toast.makeText(this, "未获得存储权限，游戏文件位置未切换。", Toast.LENGTH_LONG).show();
    }

    private void setStorageSwitchInProgress(boolean switching) {
        storageSwitchInProgress = switching;
        if (storageChangeButton != null) storageChangeButton.setEnabled(!switching);
    }

    private void switchStorage(boolean privateMode) {
        if (storageSwitchInProgress || storageSwitchBlocked()) return;
        if (!privateMode && !FCLPath.hasSharedStoragePermission(this)) {
            sharedStoragePermissionDenied();
            return;
        }
        if (jobs.isBusy()) stopWork(null);
        setStorageSwitchInProgress(true);
        TextView status = taskStatus;
        status.setText("正在检查游戏目录…");
        work(status, 8000, ticket -> {
            File directory = GameStorageLocation.directory(this, privateMode);
            if ((!directory.isDirectory() && !directory.mkdirs() && !directory.isDirectory()) || !directory.canWrite()) {
                throw new IOException("无法写入目标目录，请检查存储空间和权限。");
            }
            if (ConfigHolder.isInit()) ConfigHolder.flushNow();
            return null;
        }, ignored -> {
            if (storageSwitchBlocked()) {
                setStorageSwitchInProgress(false);
                return;
            }
            if (!privateMode && !FCLPath.hasSharedStoragePermission(this)) {
                setStorageSwitchInProgress(false);
                sharedStoragePermissionDenied();
                return;
            }

            SharedPreferences storage = GameStorageLocation.preferences(this);
            boolean hadMode = storage.contains(FCLPath.PRIVATE_STORAGE);
            boolean previousMode = FCLPath.usesPrivateStorage(this);
            boolean pending = storage.getBoolean(FCLPath.PENDING_LIBRARY_SWITCH, false);
            if (!storage.edit().putBoolean(FCLPath.PRIVATE_STORAGE, privateMode)
                    .putBoolean(FCLPath.PENDING_LIBRARY_SWITCH, true).commit()) {
                SharedPreferences.Editor restore = storage.edit();
                if (hadMode) restore.putBoolean(FCLPath.PRIVATE_STORAGE, previousMode);
                else restore.remove(FCLPath.PRIVATE_STORAGE);
                if (pending) restore.putBoolean(FCLPath.PENDING_LIBRARY_SWITCH, true);
                else restore.remove(FCLPath.PENDING_LIBRARY_SWITCH);
                restore.apply();
                status.setText("无法保存游戏文件位置，请重试。");
                setStorageSwitchInProgress(false);
                return;
            }
            prefs.edit().remove("home_current_version").commit();
            storageRestartRequested = true;
            try {
                StorageRestartActivity.restart(this);
            } catch (ActivityNotFoundException | SecurityException unavailable) {
                Toast.makeText(this, "文件位置已保存，请重新打开枫叶 Java。", Toast.LENGTH_LONG).show();
                finishAffinity();
                android.os.Process.killProcess(android.os.Process.myPid());
            }
        }, () -> setStorageSwitchInProgress(false));
    }
    private void diagnostics(){
        page("diagnostics","启动状态与诊断","查看设置是否待应用，以及运行库文件是否准备。摘要不包含账号凭据。");
        TextView status=workArea("正在读取诊断状态…");
        button("刷新状态",this::diagnostics,false);
        Button copy = button("复制诊断摘要", () -> {
            ClipboardManager clipboard = getSystemService(ClipboardManager.class);
            if (clipboard != null) {
                clipboard.setPrimaryClip(ClipData.newPlainText("枫叶Java诊断", status.getText()));
                Toast.makeText(this, "已复制诊断摘要", Toast.LENGTH_SHORT).show();
            }
        }, false);
        copy.setEnabled(false);
        work(status, 8000, ticket -> Diagnostics.summary(getApplicationContext()), summary -> {
            status.setText(summary);
            copy.setEnabled(true);
        });
        button("打开启动器检查并补全运行库", () -> launcher(7), false);
        note("上次状态为已写入，只表示配置保存完成，不表示游戏已成功启动或入服。首次使用请进入游戏库完成权限和运行库准备。诊断页不会读取或上传原始日志、账号文件或服务器地址。");
    }
    private void guide(){page("guide","联机与兼容性","枫叶 Java · "+getString(com.tungsten.fcl.R.string.app_version));note("需要认证的服务器仍需有效微软账号及游戏授权。本包未配置第三方OAuth凭据；微软登录需要构建者有权使用且已获Minecraft授权的公共客户端ID。\n\n安卓Java客户端不能直接加入普通基岩版或网易手机版服务器；桥接需要服务器单独配置。联机状态检测不证明完整登录成功。\n\n首次游玩前需要下载游戏资源。");button("配置微软登录客户端 ID",this::oauth,false);}
    private void oauth(){EditText value=new EditText(this);MapleVisuals.styleInput(value);value.setSingleLine();value.setHint("Microsoft公共客户端ID");value.setText(prefs.getString("oauth_client_id",""));MapleVisuals.dialog(this).setTitle("开发者登录配置").setMessage("仅填写有权使用、获Minecraft授权的公共客户端ID。").setView(value).setPositiveButton("保存",(d,w)->{String id=value.getText().toString().trim();if(!id.isEmpty()&&!id.matches("[A-Za-z0-9-]{8,80}")){Toast.makeText(this,"客户端ID格式不正确",Toast.LENGTH_LONG).show();return;}prefs.edit().putString("oauth_client_id",id).apply();}).setNegativeButton("取消",null).show();}
    @Override public void onBackPressed(){if(!screen.equals("home"))home();else super.onBackPressed();}
    @Override protected void onSaveInstanceState(Bundle state){capture();state.putBundle("drafts",drafts);state.putString("screen",screen);state.putBoolean("storageRestartUnconfirmed",storageRestartUnconfirmed);state.putInt("scroll",scroll.getScrollY());state.putString("friendQuery",friendQuery);if(saveFriendEditor!=null)saveFriendEditor.accept(state);super.onSaveInstanceState(state);}
    @Override protected void onStop(){capture();SharedPreferences.Editor e=prefs.edit();for(String key:drafts.keySet())e.putString(key,drafts.getString(key));e.apply();stopWork("操作已暂停，可重新尝试");super.onStop();}
    @Override protected void onResume(){
        super.onResume();
        lastLaunch=0;
        if (screen.equals("home") && homeSummaryVersion != null &&
                (!homeSummaryVersion.equals(prefs.getString("home_current_version", "")) ||
                 !homeSummaryPlayer.equals(prefs.getString("home_current_player", "")))) {
            int position = scroll.getScrollY();
            home();
            scroll.post(() -> scroll.scrollTo(0, position));
        }
        if (screen.equals("performance") && refreshRenderScale != null && !jobs.isBusy()) {
            refreshRenderScale.run();
        }
    }
    @Override protected void onDestroy(){jobs.close();super.onDestroy();}
}
