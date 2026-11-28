package com.maplecraft;

import androidx.test.platform.app.InstrumentationRegistry;
import com.tungsten.fclcore.game.DefaultGameRepository;
import com.tungsten.fclcore.mod.ModpackUpdateTask;
import com.tungsten.fclcore.task.Task;
import org.junit.*;
import java.nio.file.*;
import java.io.IOException;
import java.util.concurrent.atomic.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.*;

public class BackupStoreDeviceTest {
    private Path root;
    @Before public void setup() throws Exception {
        root = Files.createTempDirectory(InstrumentationRegistry.getInstrumentation().getTargetContext().getFilesDir().toPath(), "backup-device-");
    }
    @After public void cleanup() throws Exception { InstanceBackups.deleteTree(root); }

    private DefaultGameRepository repository(Path game) throws IOException {
        var repo=new DefaultGameRepository(game.toFile()); repo.refreshVersions(); return repo;
    }

    static Path fixture(Path game, String id, int n, long date) throws Exception {
        Path p = Files.createDirectories(game.resolve("backup/" + id + "-" + n));
        Files.write(p.resolve(id + ".json"), ("{\"id\":\"" + id + "\"}").getBytes(UTF_8));
        Files.write(p.resolve("keep.txt"), (id + n).getBytes(UTF_8));
        BackupStore s = new BackupStore(game, () -> date, new BackupStore.FileOps());
        try (var held = s.acquire()) { s.begin(p, id); s.complete(p, id, "old-" + n); }
        return p;
    }

    @Test public void realAndroidSymlinksAndForgedPathsCannotEscapeOrBeAutomaticallyRemoved() throws Exception {
        Path outside = Files.createDirectories(root.resolve("outside"));
        Path sentinel = Files.write(outside.resolve("precious"), new byte[]{8,9});
        Path g1 = Files.createDirectory(root.resolve("g1"));
        Files.createSymbolicLink(g1.resolve("backup"), outside);
        assertThrows(IOException.class, () -> new BackupStore(g1));

        Path g2 = Files.createDirectory(root.resolve("g2"));
        Path p = fixture(g2,"Pack",1,System.currentTimeMillis());
        Files.createSymbolicLink(p.resolve("link"), sentinel);
        BackupStore s = new BackupStore(g2);
        assertTrue(s.list("Pack").isEmpty());
        assertThrows(IOException.class, () -> s.trash(new InstanceBackups.Entry(p,"Pack",1,1,1)));
        Files.delete(p.resolve("link"));
        var e = s.list("Pack").get(0);
        Files.createSymbolicLink(g2.resolve("backup/" + BackupStore.RECENT), outside);
        assertThrows(IOException.class, () -> s.trash(e));
        Files.delete(g2.resolve("backup/" + BackupStore.RECENT));
        Files.createSymbolicLink(g2.resolve("versions"), outside);
        assertThrows(IOException.class, () -> InstanceBackups.restoreAsCopy(e,g2.resolve("versions"),"Escaped"));
        assertFalse(Files.exists(outside.resolve("Escaped")));
        Files.delete(g2.resolve("versions"));

        var d = s.trash(e);
        String malicious = "{\"format\":1,\"id\":\"Pack\",\"originalName\":\"../outside\",\"deletedAt\":1}";
        Files.write(d.container.resolve(BackupStore.RECORD),malicious.getBytes(UTF_8));
        assertThrows(IOException.class, () -> s.restoreDeleted(d)); s.recover();
        assertTrue(s.recentlyDeleted("Pack").isEmpty()); assertTrue(Files.exists(d.container.resolve("data/keep.txt")));
        assertArrayEquals(new byte[]{8,9},Files.readAllBytes(sentinel));
    }

    @Test public void successfulUpdateWritesMarkerHoldsLibraryLeaseAndThenAppliesRetention() throws Exception {
        Path game = Files.createDirectory(root.resolve("game"));
        long now = System.currentTimeMillis();
        for(int n=1;n<=4;n++) fixture(game,"Pack",n,now-(50-n)*BackupStore.DAY);
        BackupStore s = new BackupStore(game); s.setEnabled(true);
        var previous = s.list("Pack").get(0);
        Path instance = Files.createDirectories(game.resolve("versions/Pack"));
        Files.write(instance.resolve("Pack.json"),"{\"id\":\"Pack\"}".getBytes(UTF_8));
        Files.write(instance.resolve("modpack.json"),"{\"version\":\"before-update\"}".getBytes(UTF_8));
        var repo = repository(game);
        var invoked = new AtomicBoolean();
        Task<?> apply = Task.runAsync(() -> {
            invoked.set(true);
            assertThrows(BackupStore.BusyException.class, s::recover);
            assertThrows(BackupStore.BusyException.class, () -> s.trash(previous));
            assertThrows(BackupStore.BusyException.class, () -> InstanceBackups.restoreAsCopy(previous,game.resolve("versions"),"Copy"));
            Files.write(instance.resolve("changed"),new byte[]{5});
        });
        var update = new ModpackUpdateTask(repo,"Pack",apply);
        assertTrue(update.executor().test()); assertTrue(invoked.get());
        update.getBackupMaintenance().get(10,java.util.concurrent.TimeUnit.SECONDS);
        assertEquals(2,s.recentlyDeleted("Pack").size()); assertEquals(3,s.list("Pack").size());
        var latest = s.list("Pack").get(0);
        assertTrue(new String(Files.readAllBytes(latest.folder.resolve(BackupStore.COMPLETE)),UTF_8).contains("before-update"));
        assertArrayEquals(new byte[]{5},Files.readAllBytes(instance.resolve("changed")));
    }

    @Test public void failedUpdateRollsBackAndDoesNotStartRetention() throws Exception {
        Path game = Files.createDirectory(root.resolve("game"));
        for(int n=1;n<=4;n++) fixture(game,"Pack",n,System.currentTimeMillis()-50*BackupStore.DAY);
        BackupStore s = new BackupStore(game); s.setEnabled(true);
        Path instance = Files.createDirectories(game.resolve("versions/Pack"));
        Files.write(instance.resolve("Pack.json"),"{\"id\":\"Pack\"}".getBytes(UTF_8));
        Files.write(instance.resolve("keep"),new byte[]{1});
        var invoked = new AtomicBoolean();
        assertFalse(new ModpackUpdateTask(repository(game),"Pack",Task.runAsync(() -> {
            invoked.set(true); Files.write(instance.resolve("keep"),new byte[]{9}); throw new IOException("injected update failure");
        })).executor().test());
        assertTrue(invoked.get()); assertArrayEquals(new byte[]{1},Files.readAllBytes(instance.resolve("keep")));
        assertFalse(Files.exists(instance.resolve(BackupStore.COMPLETE)));
        assertTrue(s.recentlyDeleted("Pack").isEmpty()); assertEquals(5,s.list("Pack").size());
    }

    @Test public void cleanupFailureCannotTurnSuccessfulUpdateIntoFailure() throws Exception {
        Path game = Files.createDirectory(root.resolve("game"));
        for(int n=1;n<=4;n++) fixture(game,"Pack",n,System.currentTimeMillis()-50*BackupStore.DAY);
        BackupStore s = new BackupStore(game); s.setEnabled(true);
        Files.write(game.resolve("backup/"+BackupStore.RECENT),new byte[]{7}); // cannot create trash directory
        Path instance = Files.createDirectories(game.resolve("versions/Pack"));
        Files.write(instance.resolve("Pack.json"),"{\"id\":\"Pack\"}".getBytes(UTF_8));
        var update = new ModpackUpdateTask(repository(game),"Pack",Task.runAsync(() ->
                Files.write(instance.resolve("updated"),new byte[]{6})));
        assertTrue(update.executor().test());
        update.getBackupMaintenance().get(10,java.util.concurrent.TimeUnit.SECONDS);
        assertArrayEquals(new byte[]{6},Files.readAllBytes(instance.resolve("updated")));
        assertEquals(5,s.list("Pack").size());
    }

    @Test public void aRestoreInProgressBlocksUpdatesAndManualDeletesUntilPublication() throws Exception {
        Path game=Files.createDirectory(root.resolve("game"));
        fixture(game,"Pack",1,System.currentTimeMillis()); BackupStore store=new BackupStore(game);
        var entry=store.list("Pack").get(0);
        Path live=Files.createDirectories(game.resolve("versions/Pack"));
        Files.write(live.resolve("Pack.json"),"{\"id\":\"Pack\"}".getBytes(UTF_8));
        AtomicBoolean callback=new AtomicBoolean(), updateRan=new AtomicBoolean();
        Path copy=InstanceBackups.restoreAsCopy(entry,game.resolve("versions"),"Copy",()->Long.MAX_VALUE,(done,total)->{
            if(callback.compareAndSet(false,true)) {
                assertThrows(BackupStore.BusyException.class,()->store.trash(entry));
                assertFalse(new ModpackUpdateTask(repository(game),"Pack",
                        Task.runAsync(()->updateRan.set(true))).executor().test());
            }
        });
        assertTrue(callback.get()); assertFalse(updateRan.get());
        assertTrue(Files.isRegularFile(copy.resolve("Copy.json")));
        assertEquals(1,store.list("Pack").size());
    }
}
