package com.maplecraft;

import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.json.JSONObject;
import java.io.IOException;
import java.nio.file.*;
import java.util.concurrent.atomic.AtomicInteger;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.*;

public class BackupAuditDeviceTest {
    @Test public void androidRecoveryProcessesEveryExpiredAndUnpublishedEntryInOnePass()throws Exception {
        var c=InstrumentationRegistry.getInstrumentation().getTargetContext();Path base=Files.createTempDirectory(c.getFilesDir().toPath(),"backup-snapshot-0647-").toRealPath();
        try {
            long now=System.currentTimeMillis();BackupStore old=new BackupStore(base,()->now-8*BackupStore.DAY,new BackupStore.FileOps());
            for(int n=0;n<16;n++){
                Path p=BackupStoreDeviceTest.fixture(base,"Pack",n,now-40*BackupStore.DAY);
                old.trash(old.list("Pack").stream().filter(e->e.folder.equals(p)).findFirst().orElseThrow());
            }
            Path recent=base.resolve("backup/"+BackupStore.RECENT);
            for(int n=0;n<16;n++){
                Path intent=Files.createDirectory(recent.resolve("item-"+String.format(java.util.Locale.ROOT,"%032x",n)));
                if(n%2==0)Files.write(intent.resolve(".maple-meta-123.part"),new byte[]{1});
            }
            Path unknown=Files.createDirectory(recent.resolve("item-"+"f".repeat(32)));Files.write(unknown.resolve("precious"),new byte[]{9});
            BackupStore current=new BackupStore(base);current.recover();
            try(var entries=Files.list(recent)){assertEquals(java.util.List.of(unknown),entries.toList());}
            Path purging=base.resolve("backup/"+BackupStore.PURGING);try(var entries=Files.list(purging)){assertEquals(0,entries.count());}
            assertArrayEquals(new byte[]{9},Files.readAllBytes(unknown.resolve("precious")));
        }finally{InstanceBackups.deleteTree(base);}
    }
    @Test public void sixtyBackupsUseOneLibraryScanDuringApplyOnAndroid()throws Exception {
        var c=InstrumentationRegistry.getInstrumentation().getTargetContext();Path base=Files.createTempDirectory(c.getFilesDir().toPath(),"backup-perf-0647-").toRealPath();
        try {
            for(int n=0;n<60;n++){
                Path p=BackupStoreDeviceTest.fixture(base,"Pack",n,System.currentTimeMillis()-40*BackupStore.DAY);
                for(int j=0;j<12;j++)Files.write(p.resolve("config-"+j),new byte[128]);
            }
            AtomicInteger measures=new AtomicInteger();BackupStore s=new BackupStore(base,System::currentTimeMillis,new BackupStore.FileOps(){
                @Override public long[] measure(Path p)throws IOException{measures.incrementAndGet();return super.measure(p);}
            });s.setEnabled(true);long start=System.nanoTime();var plan=s.preview();long previewNanos=System.nanoTime()-start;
            assertEquals(57,plan.candidates.size());measures.set(0);start=System.nanoTime();var deleted=s.apply(plan);long applyNanos=System.nanoTime()-start;
            assertEquals(60,measures.get());assertEquals(57,deleted.size());assertEquals(3,s.list("Pack").size());assertEquals(57,s.recentlyDeleted("Pack").size());
            JSONObject proof=new JSONObject().put("backups",60).put("payloadFiles",840).put("previewMs",previewNanos/1e6).put("applyMs",applyNanos/1e6)
                    .put("applyMeasureCalls",60).put("retained",3).put("moved",57).put("api",android.os.Build.VERSION.SDK_INT);
            Files.write(c.getExternalFilesDir(null).toPath().resolve("backup-performance-0647.json"),proof.toString(2).getBytes(UTF_8));
            assertTrue("small fixture exceeded generous 30s bound",applyNanos<30_000_000_000L);
            s.recover();assertEquals(57,s.recentlyDeleted("Pack").size());
        }finally{InstanceBackups.deleteTree(base);}
    }
}
