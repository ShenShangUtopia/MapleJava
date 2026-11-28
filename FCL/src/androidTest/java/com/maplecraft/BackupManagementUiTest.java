package com.maplecraft;

import android.app.Instrumentation;
import android.content.Intent;
import android.view.*;
import android.view.inspector.WindowInspector;
import android.widget.*;
import androidx.test.platform.app.InstrumentationRegistry;
import com.tungsten.fcl.setting.Profile;
import org.junit.Test;
import java.nio.file.*;
import static org.junit.Assert.*;

public class BackupManagementUiTest {
    private final Instrumentation i = InstrumentationRegistry.getInstrumentation();

    @Test public void groupsTogglePreviewManualDeleteAndOneClickUndeleteWork() throws Exception {
        var c = i.getTargetContext();
        com.tungsten.fclauncher.utils.FCLPath.loadPaths(c);
        Path game = Files.createTempDirectory(c.getFilesDir().toPath(), "backup-ui-");
        for(int n=1;n<=4;n++) BackupStoreDeviceTest.fixture(game,"Pack",n,System.currentTimeMillis()-(40+n)*BackupStore.DAY);
        var profile = new Profile("Backup UI test",game.toFile(),null,null,false);
        var store = new BackupStore(game);
        var activity = i.startActivitySync(new Intent(c,MapleHomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            i.runOnMainSync(() -> InstanceBackupsUi.show(activity,profile,"Pack"));
            click("自动清理：已关闭",false); click("开启",true);
            waitText("自动清理：已开启",false); assertTrue(store.preview().enabled);
            click("预览自动清理",false); waitText("1 份",false);
            click("按预览移入最近删除",true); waitText("最近删除（1）",false);
            assertEquals(3,store.list("Pack").size());
            click("最近删除（1）",false); waitText("恢复 · Pack-4",false);
            try (var out = Files.newOutputStream(c.getExternalFilesDir(null).toPath().resolve("backup-recently-deleted-0645.png"))) {
                var bitmap = i.getUiAutomation().takeScreenshot(); assertNotNull(bitmap);
                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out); bitmap.recycle();
            }
            click("恢复 · Pack-4",false); waitText("最近删除（0）",false);
            assertEquals(4,store.list("Pack").size()); assertTrue(store.recentlyDeleted("Pack").isEmpty());
            click("自动清理：已开启",false); click("关闭",true);
            waitText("自动清理：已关闭",false); assertFalse(store.preview().enabled);

            click("更新备份（4）",false);
            i.runOnMainSync(() -> {
                ListView list = dialogList(); assertNotNull(list);
                list.performItemClick(list.getChildAt(0),0,list.getItemIdAtPosition(0));
            });
            click("删除此备份",true); click("移入最近删除",true);
            waitText("最近删除（1）",false);
            assertFalse(store.preview().enabled); assertEquals(3,store.list("Pack").size());
        } finally {
            i.runOnMainSync(() -> {
                for(View view:WindowInspector.getGlobalWindowViews()) {
                    // Closing the owner also closes all owned dialogs; avoid touching other test activities.
                    if(view.getContext()==activity) view.clearFocus();
                }
                activity.finish();
            });
            i.waitForIdleSync(); InstanceBackups.deleteTree(game);
        }
    }

    private void waitText(String text,boolean exact) throws Exception {
        long end=android.os.SystemClock.elapsedRealtime()+8000;
        while(android.os.SystemClock.elapsedRealtime()<end) {
            View[] found={null}; i.runOnMainSync(() -> found[0]=findText(text,exact));
            if(found[0]!=null) return; Thread.sleep(30);
        }
        fail("Missing backup UI text: "+text);
    }
    private void click(String text,boolean exact) throws Exception {
        waitText(text,exact);
        i.runOnMainSync(() -> {
            View v=findText(text,exact); assertNotNull(v);
            ViewParent p=v.getParent();
            while(p!=null && !(p instanceof ListView)) p=p.getParent();
            if(p instanceof ListView list) { int position=list.getPositionForView(v); list.performItemClick(v,position,list.getItemIdAtPosition(position)); }
            else assertTrue(v.performClick());
        }); i.waitForIdleSync();
    }
    private static ListView dialogList() {
        var roots=WindowInspector.getGlobalWindowViews();
        for(int n=roots.size()-1;n>=0;n--) { View v=roots.get(n).findViewById(android.R.id.list); if(v instanceof ListView)return (ListView)v; }
        for(int n=roots.size()-1;n>=0;n--) { ListView found=listIn(roots.get(n)); if(found!=null)return found; }
        return null;
    }
    private static ListView listIn(View root) {
        if(root instanceof ListView)return (ListView)root;
        if(root instanceof ViewGroup g)for(int n=0;n<g.getChildCount();n++){ListView found=listIn(g.getChildAt(n));if(found!=null)return found;}
        return null;
    }
    private static View findText(String text,boolean exact) {
        var roots=WindowInspector.getGlobalWindowViews();
        for(int n=roots.size()-1;n>=0;n--){View found=find(roots.get(n),text,exact);if(found!=null)return found;}
        return null;
    }
    private static View find(View root,String text,boolean exact) {
        if(root instanceof TextView t && root.isShown() && (exact?t.getText().toString().equals(text):t.getText().toString().contains(text)))return root;
        if(root instanceof ViewGroup g)for(int n=0;n<g.getChildCount();n++){View found=find(g.getChildAt(n),text,exact);if(found!=null)return found;}
        return null;
    }
}
