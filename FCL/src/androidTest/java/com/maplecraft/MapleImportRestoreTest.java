package com.maplecraft;

import android.app.*;
import android.content.*;
import android.widget.EditText;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.tungsten.fcl.R;
import com.tungsten.fcl.activity.MainActivity;
import com.tungsten.fcl.setting.ConfigHolder;
import com.tungsten.fcl.ui.download.modpack.LocalModpackPage;
import com.tungsten.fcl.util.LegalAgreement;
import com.tungsten.fclauncher.utils.FCLPath;
import org.junit.*;
import org.junit.runner.RunWith;
import java.io.*;
import java.lang.reflect.Field;
import java.util.zip.*;
import static org.junit.Assert.*;

/** Run on a disposable initialized test install; never starts a Minecraft download. */
@RunWith(AndroidJUnit4.class)
public class MapleImportRestoreTest {
    private final Instrumentation i = InstrumentationRegistry.getInstrumentation();
    private LocalModpackPage awaitPage(MainActivity activity) throws Exception {
        Field pageField = MainActivity.class.getDeclaredField("importPage");pageField.setAccessible(true);
        Field readyField = LocalModpackPage.class.getDeclaredField("manifestRead");readyField.setAccessible(true);
        long end = android.os.SystemClock.uptimeMillis() + 20000;
        while (android.os.SystemClock.uptimeMillis() < end) {
            LocalModpackPage[] result = {null};
            i.runOnMainSync(() -> {try {
                LocalModpackPage page=(LocalModpackPage)pageField.get(activity);
                if (page != null && readyField.getBoolean(page)) result[0]=page;
            }catch(Exception e){throw new AssertionError(e);}});
            if (result[0] != null) return result[0];
            Thread.sleep(50);
        }
        throw new AssertionError("import wizard not ready");
    }
    @Test public void pendingWizardAndDraftRestoreThenCancelCleansOwnedArchive() throws Exception {
        Context c=i.getTargetContext();
        Assume.assumeTrue("Initialize the disposable launcher and accept its terms first", LegalAgreement.isAccepted(c));
        FCLPath.loadPaths(c);ConfigHolder.init();
        File pack=File.createTempFile("maple-import-recreate-", ".mrpack", c.getCacheDir());
        try(ZipOutputStream out=new ZipOutputStream(new FileOutputStream(pack))){
            out.putNextEntry(new ZipEntry("modrinth.index.json"));
            out.write("{\"formatVersion\":1,\"game\":\"minecraft\",\"name\":\"Maple Restore\",\"versionId\":\"test\",\"files\":[],\"dependencies\":{\"minecraft\":\"1.20.1\"}}".getBytes("UTF-8"));out.closeEntry();
        }
        MainActivity first=null, restored=null;
        Instrumentation.ActivityMonitor monitor=null;
        try {
            first=(MainActivity)i.startActivitySync(new Intent(c,MainActivity.class).putExtra("modpack_cache_path",pack.getAbsolutePath()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            LocalModpackPage page=awaitPage(first);
            i.runOnMainSync(()->((EditText)page.getContentView().findViewById(R.id.name)).setText("保留名称"));
            monitor=i.addMonitor(MainActivity.class.getName(),null,false);
            MainActivity original=first;i.runOnMainSync(original::recreate);
            restored=(MainActivity)monitor.waitForActivityWithTimeout(20000);assertNotNull(restored);
            LocalModpackPage recovered=awaitPage(restored);
            i.runOnMainSync(()->{assertTrue(recovered.isPendingImport());assertEquals("保留名称",recovered.getImportDraft());assertTrue(pack.exists());});
            MainActivity current = restored;
            i.runOnMainSync(() -> {
                var downloadUI = current.getUiManager().getDownloadUI();
                var otherPage = new com.tungsten.fcllibrary.component.ui.FCLPage(
                        current, com.tungsten.fcllibrary.component.ui.FCLPage.PAGE_ID_TEMP,
                        android.R.layout.simple_list_item_1) {};
                downloadUI.showTempPage(otherPage);
                assertFalse(downloadUI.dismissTempPage(recovered));
                assertNull(recovered.getContentView().getParent());
                assertNotNull(otherPage.getContentView().getParent());
                downloadUI.dismissCurrentTempPage();
            });
            i.waitForIdleSync();assertFalse("cancel cleans generated archive",pack.exists());
        } finally {
            if(monitor!=null)i.removeMonitor(monitor);
            MainActivity end=restored!=null?restored:first;if(end!=null)i.runOnMainSync(end::finish);
            pack.delete();
        }
    }
}
