package com.maplecraft;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Process;
import android.widget.Toast;

import com.tungsten.fcl.activity.SplashActivity;

/** File-manager entry point. Only a user-approved read URI crosses into the launcher. */
public final class ExternalImportActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Intent incoming = getIntent();
        Uri uri = incoming.getData();
        int read = Intent.FLAG_GRANT_READ_URI_PERMISSION;
        if (!Intent.ACTION_VIEW.equals(incoming.getAction()) || uri == null
                || !"content".equals(uri.getScheme()) || uri.getAuthority() == null
                || checkUriPermission(uri, Process.myPid(), Process.myUid(), read)
                        != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "请从文件选择器选择有读取权限的整合包", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("导入整合包")
                .setMessage("仅安装你信任来源的整合包。模组会在启动游戏时运行代码。")
                .setPositiveButton("继续导入", (dialog, which) -> {
                    Intent verified = new Intent(this, SplashActivity.class)
                            .setAction(Intent.ACTION_VIEW).setData(uri).addFlags(read)
                            .putExtra("maple_page", 2);
                    try {
                        startActivity(verified);
                    } catch (SecurityException revoked) {
                        Toast.makeText(this, "文件读取权限已失效，请重新选择整合包", Toast.LENGTH_LONG).show();
                    }
                    finish();
                })
                .setNegativeButton("取消", (dialog, which) -> finish())
                .setOnCancelListener(dialog -> finish())
                .show();
    }
}
