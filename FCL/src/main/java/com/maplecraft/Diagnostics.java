package com.maplecraft;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.StatFs;
import com.tungsten.fcl.BuildConfig;
import com.tungsten.fcl.util.RuntimeUtils;
import java.io.File;
import java.io.IOException;

/** Deliberately excludes names, addresses, paths, account files and raw logs. */
public final class Diagnostics {
    private Diagnostics() { }
    public static String summary(Context context) {
        SharedPreferences p = context.getSharedPreferences(MapleIntegration.PREFS, Context.MODE_PRIVATE);
        File runtime = context.getDir("runtime", 0);
        StringBuilder result = new StringBuilder("枫叶 Java 诊断摘要\n版本：").append(BuildConfig.VERSION_NAME)
            .append("\n系统：Android ").append(Build.VERSION.RELEASE).append(" / API ").append(Build.VERSION.SDK_INT)
            .append("\n架构：").append(java.util.Arrays.toString(Build.SUPPORTED_ABIS))
            .append("\n应用存储可用：").append(new StatFs(context.getFilesDir().getPath()).getAvailableBytes()/1048576).append(" MB")
            .append("\n离线账号设置：").append(p.getBoolean("pending_offline", false)?"待应用":"无待应用请求")
            .append("\n服务器设置：").append(p.getBoolean("pending_server", false)?"待应用":"无待应用请求")
            .append("\n操控设置：").append(p.getBoolean("pending_controls", false)?"待应用":"无待应用请求")
            .append("\n下载源设置：").append(p.getBoolean("pending_downloads", false)?"待应用":"无待应用请求")
            .append("\n上次启动设置：").append(p.getString("last_setup", "尚无记录"))
            .append("\n上次整合包准备：").append(p.getString("last_import", "尚无记录"));
        int ready = 0;
        StringBuilder details = new StringBuilder();
        for (int version : new int[]{8,17,21,25}) {
            String name = "jre" + version;
            File directory = new File(runtime, "java/" + name);
            details.append("\nJava ").append(version).append("：");
            try {
                if (RuntimeUtils.isJavaLatest(directory.getPath(), "/assets/app_runtime/java/" + name)) {
                    details.append("已就绪");
                    ready++;
                } else {
                    details.append(new File(directory, "version").isFile() ? "需要更新或修复" : "待完成安装");
                }
            } catch (IOException unreadable) {
                details.append("读取失败，请检查应用存储");
            }
        }
        result.append("\n内置 Java 运行库：").append(ready).append(" / 4 已就绪").append(details);
        result.append("\n直连房间服务：").append(RoomService.state().running?"运行中":"未运行");
        return result.append("\n摘要不包含昵称、账号凭据、服务器地址或原始日志。").toString();
    }
}
