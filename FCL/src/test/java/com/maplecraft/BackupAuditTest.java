package com.maplecraft;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.*;

public class BackupAuditTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    private final AtomicLong now=new AtomicLong(100*BackupStore.DAY);
    private Path base()throws IOException{return temp.getRoot().toPath().toRealPath();}
    private BackupStore store()throws IOException{return new BackupStore(base(),now::get,new BackupStore.FileOps());}
    private Path backup(String id,int n)throws Exception {
        Path p=Files.createDirectories(base().resolve("backup/"+id+"-"+n));
        Files.write(p.resolve(id+".json"),("{\"id\":\""+id+"\"}").getBytes(UTF_8));
        BackupStore old=new BackupStore(base(),()->now.get()-40*BackupStore.DAY,new BackupStore.FileOps());
        try(var lease=old.acquire()){old.begin(p,id);old.complete(p,id,"old");}return p;
    }
    @Test public void sixtyBackupsAreMeasuredOnceDuringApplyAndRetainExactlyThree()throws Exception {
        for(int n=0;n<60;n++){Path p=backup("Pack",n);for(int j=0;j<12;j++)Files.write(p.resolve("config-"+j),new byte[128]);}
        AtomicInteger measures=new AtomicInteger();BackupStore s=new BackupStore(base(),now::get,new BackupStore.FileOps(){
            @Override public long[] measure(Path p)throws IOException{measures.incrementAndGet();return super.measure(p);}
        });s.setEnabled(true);long started=System.nanoTime();var plan=s.preview();long previewNanos=System.nanoTime()-started;
        assertEquals(57,plan.candidates.size());measures.set(0);started=System.nanoTime();var moved=s.apply(plan);long applyNanos=System.nanoTime()-started;
        assertEquals(60,measures.get());assertEquals(57,moved.size());assertEquals(3,s.list("Pack").size());
        System.out.println("BACKUP_PERF_0647 backups=60 files=780 previewMs="+previewNanos/1_000_000.0+" applyMs="+applyNanos/1_000_000.0+" applyMeasureCalls=60");
        assertTrue("small fixture exceeded generous 30s bound",applyNanos<30_000_000_000L);
    }
    @Test public void changedCompletionDuringApplyIsRejectedByLightweightRecheck()throws Exception {
        for(int n=0;n<5;n++)backup("Pack",n);
        AtomicBoolean changed=new AtomicBoolean();BackupStore s=new BackupStore(base(),now::get,new BackupStore.FileOps(){
            @Override public void checkpoint(String phase,Path path)throws IOException {
                if(phase.equals("cleanup-recheck")&&changed.compareAndSet(false,true))Files.write(path.resolve(BackupStore.COMPLETE),"bad".getBytes(UTF_8));
            }
        });s.setEnabled(true);var plan=s.preview();assertThrows(IOException.class,()->s.apply(plan));
        assertTrue(s.recentlyDeleted("Pack").isEmpty());assertEquals(5,s.list("Pack").size());
    }
    @Test public void unreadableBackupProtectsItsInstanceWhileAnotherInstanceCanBeCleaned()throws Exception {
        for(int n=0;n<5;n++){backup("Pack",n);backup("Other",n);}
        BackupStore s=new BackupStore(base(),now::get,new BackupStore.FileOps(){
            @Override public long[] measure(Path p)throws IOException{if(p.getFileName().toString().equals("Pack-0"))throw new IOException("unreadable");return super.measure(p);}
        });s.setEnabled(true);var plan=s.preview();assertEquals(2,plan.candidates.size());
        assertTrue(plan.candidates.stream().allMatch(e->e.sourceId.equals("Other")));s.apply(plan);
        assertEquals(5,store().list("Pack").size());assertEquals(3,store().list("Other").size());
    }
    @Test public void oneRecoveryHandlesManyExpiredEmptyAndPartialMetadataIntents()throws Exception {
        BackupStore s=store();List<BackupStore.Deleted> trash=new ArrayList<>();
        for(int n=0;n<8;n++){Path p=backup("Pack",n);trash.add(s.trash(s.list("Pack").stream().filter(e->e.folder.equals(p)).findFirst().orElseThrow()));}
        Path recent=base().resolve("backup/"+BackupStore.RECENT);
        for(int n=0;n<8;n++){
            Path c=Files.createDirectory(recent.resolve("item-"+String.format("%032x",n)));
            if(n%2==0)Files.write(c.resolve(".maple-meta-12345.part"),"partial".getBytes(UTF_8));
        }
        Path unknown=Files.createDirectory(recent.resolve("item-"+"f".repeat(32)));Files.write(unknown.resolve("precious"),new byte[]{9});
        now.addAndGet(BackupStore.TRASH_AGE);s.recover();
        for(var d:trash)assertFalse(Files.exists(d.container));
        try(var children=Files.list(recent)){assertEquals(List.of(unknown),children.toList());}
        assertArrayEquals(new byte[]{9},Files.readAllBytes(unknown.resolve("precious")));
    }
    @Test public void purgeDeferredByClockRollbackIsRetriedOnceDeadlineIsReached()throws Exception {
        Path p=backup("Pack",0);BackupStore s=store();var d=s.trash(s.list("Pack").get(0));
        now.addAndGet(BackupStore.TRASH_AGE);
        BackupStore paused=new BackupStore(base(),now::get,new BackupStore.FileOps(){
            @Override public void checkpoint(String phase,Path path)throws IOException{if(phase.equals("purge-moved")){now.addAndGet(-BackupStore.DAY);throw new IOException("clock rollback");}}
        });paused.recover();Path hidden=base().resolve("backup/"+BackupStore.PURGING).resolve(d.container.getFileName());
        assertTrue(Files.exists(hidden.resolve("data/Pack.json")));assertTrue(s.recentlyDeleted("Pack").isEmpty());
        now.addAndGet(BackupStore.DAY);s.recover();assertFalse(Files.exists(hidden));
    }
    @Test public void completionWritersRejectMissingLease()throws Exception {
        Path p=backup("Pack",0);BackupStore s=store();
        assertThrows(IllegalStateException.class,()->s.begin(p,"Pack"));assertThrows(IllegalStateException.class,()->s.complete(p,"Pack","new"));
    }
    @Test public void cleanupFailureIsSuppressedBehindOriginalRestoreFailure()throws Exception {
        backup("Pack",0);BackupStore s=store();var entry=s.list("Pack").get(0);IOException copy=new IOException("original copy failure"),cleanup=new IOException("cleanup failed");
        IOException actual=assertThrows(IOException.class,()->InstanceBackups.restoreAsCopy(entry,base().resolve("versions"),"Copy",()->Long.MAX_VALUE,
                (done,total)->{throw copy;},path->{throw cleanup;}));
        assertSame(copy,actual);assertArrayEquals(new Throwable[]{cleanup},actual.getSuppressed());assertTrue(Files.exists(entry.folder.resolve("Pack.json")));
    }
}
