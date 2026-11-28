package com.maplecraft;

/** Stable, locale-independent requests sent through the launcher bootstrap. */
public final class DownloadNavigation {
    private DownloadNavigation(){}
    public static int page(int id){return id>=15010&&id<=15016?id:15010;}
    public static String source(String value){return "modrinth".equals(value)||"curseforge".equals(value)?value:"aggregate";}
    public static String preference(String value){if(!"DEFAULT".equals(value)&&!"OFFICIAL".equals(value)&&!"MIRROR".equals(value))throw new IllegalArgumentException("下载源选项不正确");return value;}
}
