package com.maplecraft;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;

/** Restarts the launcher after its old process has gone away. */
public final class StorageRestartActivity extends Activity {
    private static final String OLD_PID = "old_launcher_pid";
    static final String EXTRA_RESTART_UNCONFIRMED = "maple_storage_restart_unconfirmed";
    private final Handler handler = new Handler(Looper.getMainLooper());

    static void restart(Activity activity) {
        activity.startActivity(new Intent(activity, StorageRestartActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(OLD_PID, Process.myPid()));
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        int oldPid = getIntent().getIntExtra(OLD_PID, -1);
        // The unexported activity is given the requesting launcher's own PID.
        signalLauncher(oldPid);
        reopenWhenStopped(oldPid, SystemClock.uptimeMillis() + 5_000);
    }

    private void reopenWhenStopped(int oldPid, long deadline) {
        if (hasLauncherExited(oldPid)) {
            openDevicePage(false);
        } else if (SystemClock.uptimeMillis() < deadline) {
            handler.postDelayed(() -> reopenWhenStopped(oldPid, deadline), 50);
        } else {
            signalLauncher(oldPid);
            openDevicePage(true);
        }
    }

    private void openDevicePage(boolean unconfirmed) {
        Intent open = Intent.makeRestartActivityTask(new ComponentName(this, MapleHomeActivity.class));
        open.putExtra("maple_home_page", "device");
        open.putExtra(EXTRA_RESTART_UNCONFIRMED, unconfirmed);
        startActivity(open);
        finishAndRemoveTask();
    }

    private void signalLauncher(int pid) {
        if (pid <= 0 || pid == Process.myPid()) return;
        try {
            int uid = Os.stat("/proc/" + pid).st_uid;
            // Linux can report root as the owner of non-dumpable processes.
            if (uid != 0 && uid != Process.myUid()) return;
        } catch (ErrnoException unavailable) {
            // The kernel still enforces signal permissions for the supplied PID.
        }
        Process.killProcess(pid);
    }

    private boolean hasLauncherExited(int pid) {
        if (pid <= 0 || pid == Process.myPid()) return false;
        boolean listAvailable = false;
        try {
            ActivityManager manager = getSystemService(ActivityManager.class);
            var running = manager == null ? null : manager.getRunningAppProcesses();
            if (running != null) {
                for (ActivityManager.RunningAppProcessInfo process : running) {
                    if (process.pid == pid) return false;
                    if (process.pid == Process.myPid()) listAvailable = true;
                }
            }
        } catch (SecurityException unavailable) {
            // Treat restricted enumeration as inconclusive.
        }

        try {
            Os.stat("/proc/" + pid);
            return false;
        } catch (ErrnoException probe) {
            return listAvailable && (probe.errno == OsConstants.ENOENT || probe.errno == OsConstants.ESRCH);
        }
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
