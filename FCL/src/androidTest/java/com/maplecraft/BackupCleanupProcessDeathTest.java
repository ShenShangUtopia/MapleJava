package com.maplecraft;

import androidx.test.platform.app.InstrumentationRegistry;
import com.tungsten.fclauncher.utils.FCLPath;
import org.junit.Test;
import java.nio.file.*;
import java.io.IOException;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeNotNull;

/** Host stops this real transaction at intent, recycle rename, or partial purge; Splash recovers it. */
public class BackupCleanupProcessDeathTest {
    private static final String ID="MapleBackupKill0645";
    @Test public void hostControlledCleanup() throws Exception {
        String action=InstrumentationRegistry.getArguments().getString("backupKillAction"); assumeNotNull(action);
        var instrument=InstrumentationRegistry.getInstrumentation(); var c=instrument.getTargetContext(); FCLPath.loadPaths(c);
        Path base=Paths.get(FCLPath.PRIVATE_COMMON_DIR), marker=c.getFilesDir().toPath().resolve("backup-kill-0645-checkpoint");
        BackupStore good=new BackupStore(base);
        if(action.equals("prepare")) {
            assertTrue("dedicated backup fixture must be fresh",good.list(ID).isEmpty());
            assertTrue(good.recentlyDeleted(ID).isEmpty());
            BackupStoreDeviceTest.fixture(base,ID,1,System.currentTimeMillis()-50*BackupStore.DAY);
            Path live=Files.createDirectories(base.resolve("versions/"+ID));
            Files.write(live.resolve("sentinel"),"existing-instance-untouched".getBytes(UTF_8));
            return;
        }
        if(action.equals("coldStart")) {
            instrument.startActivitySync(new android.content.Intent(c,com.tungsten.fcl.activity.SplashActivity.class)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
            long end=android.os.SystemClock.elapsedRealtime()+60_000;
            while(android.os.SystemClock.elapsedRealtime()<end) {
                try { if(com.tungsten.fcl.activity.MainActivity.getInstance()!=null) { Thread.sleep(500); return; } }
                catch(RuntimeException ignored) { }
                Thread.sleep(100);
            }
            fail("Production startup did not reach MainActivity");
        }
        if(action.startsWith("verify-")) {
            assertEquals("existing-instance-untouched",new String(Files.readAllBytes(base.resolve("versions/"+ID+"/sentinel")),UTF_8));
            if(action.equals("verify-metadata")) {
                assertEquals(1,good.list(ID).size());assertTrue(good.recentlyDeleted(ID).isEmpty());
                String checkpoint=new String(Files.readAllBytes(marker),UTF_8);
                Path temp=Paths.get(checkpoint.substring("metadata-written ".length()));
                assertFalse("startup removed unpublished metadata-only intent",Files.exists(temp.getParent()));
            }
            else if(action.equals("verify-intent")) {
                assertEquals(1,good.list(ID).size());assertTrue(good.recentlyDeleted(ID).isEmpty());
                String checkpoint=new String(Files.readAllBytes(marker),UTF_8);
                assertFalse(Files.exists(Paths.get(checkpoint.substring("trash-intent ".length()))));
            }
            else if(action.equals("verify-trash")) {
                assertTrue(good.list(ID).isEmpty());assertEquals(1,good.recentlyDeleted(ID).size());
                Path restored=good.restoreDeleted(good.recentlyDeleted(ID).get(0));
                assertEquals(ID+"1",new String(Files.readAllBytes(restored.resolve("keep.txt")),UTF_8));
            } else {
                assertTrue(good.list(ID).isEmpty());assertTrue(good.recentlyDeleted(ID).isEmpty());
                String checkpoint=new String(Files.readAllBytes(marker),UTF_8);
                Path hidden=Paths.get(checkpoint.substring("purge-file ".length()));
                while(!hidden.getParent().getFileName().toString().equals(BackupStore.PURGING))hidden=hidden.getParent();
                assertFalse("startup completed this expired partial purge",Files.exists(hidden));
            }
            System.out.println("PASS "+action+"; production startup recovered journal; live instance unchanged");return;
        }
        var backup=good.list(ID).get(0);
        if(action.equals("purge")) {
            new BackupStore(base,()->System.currentTimeMillis()-8*BackupStore.DAY,new BackupStore.FileOps()).trash(backup);
        }
        BackupStore probe=new BackupStore(base,System::currentTimeMillis,new BackupStore.FileOps(){
            @Override public void checkpoint(String phase,Path path)throws IOException{
                if((action.equals("metadata")&&phase.equals("metadata-written")&&path.getParent().getParent().getFileName().toString().equals(BackupStore.RECENT)) ||
                        (action.equals("intent")&&phase.equals("trash-intent")) ||
                        (action.equals("trash")&&phase.equals("trash-moved")) ||
                        (action.equals("purge")&&phase.equals("purge-file"))) {
                    Files.write(marker,(phase+" "+path).getBytes(UTF_8));
                    try{Thread.sleep(120_000);}catch(InterruptedException e){throw new IOException(e);}
                    throw new IOException("Host did not stop process");
                }
            }
        });
        if(action.equals("purge"))probe.recover();else probe.trash(backup);
        fail("Host should stop the process at checkpoint");
    }
}
