package com.tungsten.fcl;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.Bundle;
import android.os.StrictMode;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.jetbrains.annotations.NotNull;

import java.lang.ref.WeakReference;

public class FCLApp extends Application implements Application.ActivityLifecycleCallbacks {
    private static FCLApp instance;
    private static WeakReference<Activity> currentActivity;

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        // 在 attachBaseContext 赋值，早于任何 Activity/ContentProvider，保证全局可用
        instance = this;
    }

    @Override
    public void onCreate() {
        // enabledStrictMode();
        super.onCreate();
        // 首页（MapleHomeActivity）、手机开房（RoomActivity）等入口不走 SplashActivity 的 loadPaths。
        // ConfigHolder / AuthlibInjectorServers / TexturesLoader / Accounts 在类加载时就读 FCLPath：
        // 首页先碰到它们会把配置路径固化成 /null/...（之后进完整启动器全部报「启动器尚未准备完成」），
        // Accounts 则直接 NPE 崩溃。进程一启动先按当前存储模式加载一次；Splash 进入时仍会按最新权限重载。
        try {
            com.tungsten.fclauncher.utils.FCLPath.loadPaths(this);
        } catch (Throwable failure) {
            android.util.Log.w("FCLApp", "Early path setup failed", failure);
        }
        if (com.tungsten.fclauncher.utils.FCLPath.FILES_DIR == null) {
            // loadPaths 失败（存储异常）时至少补齐不依赖外部存储、又会在类加载期被读的路径
            String files = getFilesDir().getAbsolutePath();
            com.tungsten.fclauncher.utils.FCLPath.FILES_DIR = files;
            com.tungsten.fclauncher.utils.FCLPath.PLUGIN_DIR = files + "/plugins";
            com.tungsten.fclauncher.utils.FCLPath.AUTHLIB_INJECTOR_PATH = files + "/plugins/authlib-injector.jar";
            com.tungsten.fclauncher.utils.FCLPath.LIB_PATCHER_PATH = files + "/plugins/MioLibPatcher.jar";
            com.tungsten.fclauncher.utils.FCLPath.MIO_LAUNCH_WRAPPER = files + "/plugins/MioLaunchWrapper.jar";
            com.tungsten.fclauncher.utils.FCLPath.CACHE_DIR = getCacheDir() + "/fclauncher";
        }
        com.tungsten.fclauncher.utils.Architecture.initializeApplication(getApplicationInfo());
        com.maplecraft.ServerResolver.install(new com.maplecraft.AndroidServerDns(this));
        this.registerActivityLifecycleCallbacks(this);
//        PerfUtil.install();
    }

    @NotNull
    public static Context getAppContext() {
        if (instance == null) {
            throw new IllegalStateException("FCLApp is not initialized");
        }
        return instance;
    }

    public static Activity getActivity() {
        if (currentActivity != null) {
            return currentActivity.get();
        }
        return null;
    }

    private void enabledStrictMode() {
        StrictMode.setThreadPolicy(new StrictMode.ThreadPolicy.Builder().detectNetwork()
                .detectCustomSlowCalls()
                .detectDiskReads()
                .detectDiskWrites()
                .detectAll()
                .penaltyLog()
                .build());

        StrictMode.setVmPolicy(new StrictMode.VmPolicy.Builder().detectLeakedSqlLiteObjects()
                .detectLeakedClosableObjects()
                .detectActivityLeaks()
                .detectAll()
                .penaltyLog()
                .build());
    }

    @Override
    public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle bundle) {
        currentActivity = new WeakReference<>(activity);
    }

    @Override
    public void onActivityStarted(@NonNull Activity activity) {
        currentActivity = new WeakReference<>(activity);
    }

    @Override
    public void onActivityResumed(@NonNull Activity activity) {

    }

    @Override
    public void onActivityPaused(@NonNull Activity activity) {

    }

    @Override
    public void onActivityStopped(@NonNull Activity activity) {

    }

    @Override
    public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle bundle) {

    }

    @Override
    public void onActivityDestroyed(@NonNull Activity activity) {
        if (currentActivity != null && currentActivity.get() == activity) {
            currentActivity = null;
        }
    }
}
