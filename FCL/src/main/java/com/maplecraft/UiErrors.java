package com.maplecraft;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.ZipException;
import javax.net.ssl.SSLException;

/** Friendly recovery text for native hub tasks; never exposes exception URLs or raw logs. */
public final class UiErrors {
    private UiErrors() { }
    public static String message(Throwable error) {
        Set<Throwable> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable e = error; e != null && visited.add(e); e = e.getCause()) {
            if (e instanceof PackPreparation.Problem) return e.getMessage();
            if (e instanceof IllegalArgumentException && "离线局域网入口仅接受本机或私有网络地址；公网地址请使用普通服务器入口".equals(e.getMessage()))
                return e.getMessage();
            if (e instanceof SocketTimeoutException || e instanceof TimeoutException)
                return "连接超时，请检查网络后重试；输入内容已保留";
            if (e instanceof UnknownHostException) return "无法解析地址，请检查地址拼写、网络与DNS后重试";
            if (e instanceof SSLException) return "安全连接失败，请检查设备日期、时间及网络后重试";
            if (e instanceof ZipException) return "整合包无法读取，文件可能损坏；请重新下载后导入";
            if (e instanceof SecurityException) return "没有读取权限，请重新选择文件并允许访问";
            if (e instanceof FileNotFoundException) return "文件已移动、被删除或访问权限已过期，请重新选择";
            if (e instanceof ConnectException || e instanceof SocketException) return "连接未建立或已中断，请检查网络、地址与端口后重试";
            if (e instanceof CancellationException || e instanceof InterruptedException || e instanceof InterruptedIOException)
                return "操作已取消，可重新尝试";
        }
        return "未能完成，请检查网络、文件和可用空间后重试";
    }
}
