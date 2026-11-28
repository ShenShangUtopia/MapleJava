package com.maplecraft;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 首页磁贴的排列规则，不依赖 Android，便于单测。
 * 用户可以：固定到「常用」（按固定顺序排在最前）、隐藏、调整主题色 / 布局 / 疏密。
 */
public final class HomeLayout {
    private HomeLayout() {}

    public static final class Tile {
        public final String id, group, title, subtitle, icon;

        Tile(String id, String group, String title, String subtitle, String icon) {
            this.id = id; this.group = group; this.title = title; this.subtitle = subtitle; this.icon = icon;
        }
    }

    public static final String GROUP_PINNED = "常用";

    /** 默认顺序；组名即分区标题。 */
    public static final List<Tile> TILES = Collections.unmodifiableList(Arrays.asList(
            new Tile("downloads", "游戏与资源", "下载中心", "版本 · 模组 · 整合包", "download"),
            new Tile("packs", "游戏与资源", "导入整合包", "从手机文件安装", "pack"),
            new Tile("account", "游戏与资源", "账号", "正版登录与离线", "account"),
            new Tile("friends", "联机", "好友", "一键加入", "friends"),
            new Tile("offline", "联机", "局域网", "离线账号 · 发现房间", "wifi"),
            new Tile("room", "联机", "手机开房", "房间码直连", "room"),
            new Tile("servers", "联机", "和电脑玩", "常用服务器", "desktop"),
            new Tile("controls", "操控与设备", "触屏操控", "基岩·触摸点击 / 准星按键", "gamepad"),
            new Tile("performance", "操控与设备", "流畅度", "分辨率比例", "gauge"),
            new Tile("device", "操控与设备", "设备检查", "首次使用", "phone"),
            new Tile("diagnostics", "操控与设备", "启动诊断", "运行库与待应用设置", "pulse"),
            new Tile("guide", "操控与设备", "兼容性与版本", "联机须知 · 关于", "info")));

    public static Tile find(String id) {
        for (Tile t : TILES) if (t.id.equals(id)) return t;
        return null;
    }

    /** 主题色：名称 → 颜色。第一个是默认。 */
    public static final Map<String, Integer> ACCENTS;
    static {
        Map<String, Integer> m = new LinkedHashMap<>();
        m.put("靛蓝", 0xff7c83f7);
        m.put("琥珀", 0xfff4b860);
        m.put("枫红", 0xffef8a6d);
        m.put("苔绿", 0xffa8d58a);
        m.put("湖蓝", 0xff8cc4e8);
        m.put("藤紫", 0xffc3a6f0);
        ACCENTS = Collections.unmodifiableMap(m);
    }

    public static int accent(String name) {
        Integer c = ACCENTS.get(name);
        return c != null ? c : ACCENTS.values().iterator().next();
    }

    /** layout：auto=按宽度自动 2/3 列，list=单列；返回列数。 */
    public static int columns(String layout, int widthDp) {
        if ("list".equals(layout)) return 1;
        if (widthDp >= 600) return 3;
        if (widthDp >= 300) return 2;
        return 1;
    }

    public static final class Section {
        public final String title;
        public final List<Tile> tiles;

        Section(String title, List<Tile> tiles) { this.title = title; this.tiles = tiles; }
    }

    /** 按「常用」+ 默认分组排出可见磁贴；固定项不再在原分组重复出现，空分组省略。 */
    public static List<Section> arrange(List<String> pinned, Set<String> hidden) {
        List<Section> out = new ArrayList<>();
        Set<String> pinnedSet = new LinkedHashSet<>();
        List<Tile> top = new ArrayList<>();
        for (String id : pinned) {
            Tile t = find(id);
            if (t == null || hidden.contains(id) || !pinnedSet.add(id)) continue;
            top.add(t);
        }
        if (!top.isEmpty()) out.add(new Section(GROUP_PINNED, top));
        Map<String, List<Tile>> groups = new LinkedHashMap<>();
        for (Tile t : TILES) {
            if (hidden.contains(t.id) || pinnedSet.contains(t.id)) continue;
            groups.computeIfAbsent(t.group, g -> new ArrayList<>()).add(t);
        }
        for (Map.Entry<String, List<Tile>> e : groups.entrySet()) out.add(new Section(e.getKey(), e.getValue()));
        return out;
    }

    public static List<String> parseList(String stored) {
        List<String> out = new ArrayList<>();
        if (stored == null) return out;
        for (String part : stored.split(",")) {
            String id = part.trim();
            if (!id.isEmpty() && find(id) != null && !out.contains(id)) out.add(id);
        }
        return out;
    }

    public static String join(List<String> ids) {
        return String.join(",", ids);
    }

    public static List<String> togglePin(List<String> pinned, String id) {
        List<String> out = new ArrayList<>(pinned);
        if (!out.remove(id)) out.add(id);
        return out;
    }

    /** 在「常用」里上移(-1)/下移(+1)；越界时不变。 */
    public static List<String> move(List<String> pinned, String id, int delta) {
        List<String> out = new ArrayList<>(pinned);
        int i = out.indexOf(id), j = i + delta;
        if (i < 0 || j < 0 || j >= out.size()) return out;
        Collections.swap(out, i, j);
        return out;
    }
}
