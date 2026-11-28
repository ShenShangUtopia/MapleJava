package com.maplecraft;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.*;

public class BackupStoreTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private final AtomicLong now = new AtomicLong(100 * BackupStore.DAY);
    private Path base() {
        try { return temp.getRoot().toPath().toRealPath(); } catch (IOException e) { throw new java.io.UncheckedIOException(e); }
    }
    private BackupStore store() throws IOException { return new BackupStore(base(), now::get, new BackupStore.FileOps()); }

    private Path backup(String id, int number, long ageDays, boolean managed) throws Exception {
        Path p = Files.createDirectories(base().resolve("backup/" + id + "-" + number));
        Files.write(p.resolve(id + ".json"), ("{\"id\":\"" + id + "\"}").getBytes(UTF_8));
        Files.write(p.resolve("keep.txt"), (id + number).getBytes(UTF_8));
        if (managed) {
            BackupStore old = new BackupStore(base(), () -> now.get() - ageDays * BackupStore.DAY, new BackupStore.FileOps());
            try (var ignored = old.acquire()) { old.begin(p, id); old.complete(p, id, "old-v" + number); }
        }
        return p;
    }

    private InstanceBackups.Entry entry(BackupStore s, String id, Path p) throws IOException {
        return s.list(id).stream().filter(e -> e.folder.equals(p)).findFirst().orElseThrow();
    }

    @Test public void keepsZeroOneThreeAndSelectsOnlyTheFourthOldCompleteBackup() throws Exception {
        BackupStore s = store();
        assertFalse(s.preview().enabled); assertEquals(0, s.preview().candidates.size());
        backup("Pack", 1, 60, true); assertEquals(0, s.preview().candidates.size());
        backup("Pack", 2, 50, true); backup("Pack", 3, 40, true); assertEquals(0, s.preview().candidates.size());
        backup("Pack", 4, 31, true);
        assertEquals("Pack-1", s.preview().candidates.get(0).folder.getFileName().toString());
        assertEquals(1, s.preview().candidates.size());
        assertThrows(IOException.class, () -> s.apply(s.preview()));
        assertEquals(4, s.list("Pack").size());
    }

    @Test public void ageBoundaryIsStrictAndTiesAreDeterministic() throws Exception {
        for (int n = 1; n <= 4; n++) backup("Pack", n, 30, true);
        BackupStore s = store(); s.setEnabled(true);
        assertTrue(s.preview().candidates.isEmpty());
        now.incrementAndGet();
        assertEquals("Pack-4", s.preview().candidates.get(0).folder.getFileName().toString());
        assertEquals(s.preview().candidates.get(0).folder, s.preview().candidates.get(0).folder);
        s.apply(s.preview()); assertEquals(3, s.list("Pack").size()); assertEquals(1, s.recentlyDeleted("Pack").size());
    }

    @Test public void instancesAreIndependentAndPreviewExactlyMatchesTheMovedSet() throws Exception {
        for (int n = 1; n <= 5; n++) backup("Pack", n, 70 - n, true);
        for (int n = 1; n <= 3; n++) backup("Pack-Extra", n, 70, true);
        BackupStore s = store(); s.setEnabled(true); var plan = s.preview();
        assertEquals(2, plan.candidates.size());
        long bytes = plan.candidates.stream().mapToLong(e -> e.sizeBytes).sum();
        assertEquals(bytes, plan.totalBytes);
        var moved = s.apply(plan);
        assertEquals(plan.candidates.stream().map(e -> e.folder.getFileName().toString()).sorted().toList(),
                moved.stream().map(e -> e.originalName).sorted().toList());
        assertEquals(3, s.list("Pack").size()); assertEquals(3, s.list("Pack-Extra").size());
        assertEquals(bytes, moved.stream().mapToLong(e -> e.sizeBytes).sum());
    }

    @Test public void incompleteLegacyAndMalformedCompletionAreProtected() throws Exception {
        Path legacy = backup("Pack", 1, 80, false);
        Path partial = backup("Pack", 2, 80, false);
        Files.write(partial.resolve(BackupStore.INCOMPLETE), new byte[]{1});
        Path broken = backup("Pack", 3, 80, false);
        Files.write(broken.resolve(BackupStore.COMPLETE), "broken json".getBytes(UTF_8));
        BackupStore s = store(); s.setEnabled(true);
        assertEquals(2, s.list("Pack").size()); assertTrue(s.preview().candidates.isEmpty());
        s.afterSuccessfulUpdate(); assertTrue(Files.exists(legacy)); assertTrue(Files.exists(partial)); assertTrue(Files.exists(broken));
        var forged = new InstanceBackups.Entry(partial, "Pack", 1, 1, 1);
        assertThrows(IOException.class, () -> s.trash(forged));
        assertThrows(IOException.class, () -> InstanceBackups.restoreAsCopy(forged, base().resolve("versions"), "Copy"));
        InstanceBackups.restoreAsCopy(entry(s, "Pack", legacy), base().resolve("versions"), "LegacyCopy");
        assertTrue(Files.isRegularFile(base().resolve("versions/LegacyCopy/LegacyCopy.json")));
    }

    @Test public void completionIsAtomicIncludesProvenanceAndIsNotCopiedIntoRestoredInstance() throws Exception {
        Path p = backup("Pack", 1, 45, true); BackupStore s = store();
        String meta = new String(Files.readAllBytes(p.resolve(BackupStore.COMPLETE)), UTF_8);
        assertTrue(meta.contains("old-v1")); assertTrue(meta.contains("createdAt")); assertFalse(Files.exists(p.resolve(BackupStore.INCOMPLETE)));
        InstanceBackups.restoreAsCopy(entry(s, "Pack", p), base().resolve("versions"), "Copy");
        assertFalse(Files.exists(base().resolve("versions/Copy/" + BackupStore.COMPLETE)));
        assertFalse(Files.exists(base().resolve("versions/Copy/" + BackupStore.INCOMPLETE)));
    }

    @Test public void manualDeleteUsesSameSevenDayTrashEvenWhenAutoIsOff() throws Exception {
        now.set(System.currentTimeMillis());
        Path p = backup("Pack", 1, 0, false); BackupStore s = store();
        InstanceBackups.delete(entry(s, "Pack", p));
        assertFalse(s.preview().enabled); assertTrue(s.list("Pack").isEmpty());
        assertEquals(1, s.recentlyDeleted("Pack").size());
        now.set(s.recentlyDeleted("Pack").get(0).deletedAt + BackupStore.TRASH_AGE - 1); s.recover();
        var d = s.recentlyDeleted("Pack").get(0); assertTrue(Files.exists(d.container.resolve("data/keep.txt")));
        now.incrementAndGet(); s.recover();
        assertTrue(s.recentlyDeleted("Pack").isEmpty()); assertFalse(Files.exists(d.container));
    }

    @Test public void oneClickUndeleteKeepsContentsAndHandlesAnOccupiedOriginalName() throws Exception {
        Path p = backup("Pack", 1, 50, true); BackupStore s = store();
        var d = s.trash(entry(s, "Pack", p));
        Files.createDirectory(p); Files.write(p.resolve("other"), new byte[]{9});
        Path recovered = s.restoreDeleted(d);
        assertNotEquals(p, recovered); assertArrayEquals("Pack1".getBytes(UTF_8), Files.readAllBytes(recovered.resolve("keep.txt")));
        assertArrayEquals(new byte[]{9}, Files.readAllBytes(p.resolve("other")));
        assertTrue(s.recentlyDeleted("Pack").isEmpty());
    }

    @Test public void disablingOrChangingRetainedSetInvalidatesPreviewWithoutMovingAnything() throws Exception {
        for (int n = 1; n <= 4; n++) backup("Pack", n, 40 + n, true);
        BackupStore s = store(); s.setEnabled(true); final var before = s.preview();
        s.setEnabled(false); assertThrows(IOException.class, () -> s.apply(before));
        s.setEnabled(true); final var stale = s.preview();
        backup("Pack", 5, 0, true); assertThrows(IOException.class, () -> s.apply(stale));
        assertTrue(s.recentlyDeleted("Pack").isEmpty()); assertEquals(5, s.list("Pack").size());
    }

    @Test public void changedBackupAfterPreviewRequiresAnotherPreview() throws Exception {
        for (int n = 1; n <= 4; n++) backup("Pack", n, 50, true);
        BackupStore s = store(); s.setEnabled(true); var plan = s.preview();
        Files.write(plan.candidates.get(0).folder.resolve("new-file"), new byte[]{1});
        assertThrows(IOException.class, () -> s.apply(plan)); assertTrue(s.recentlyDeleted("Pack").isEmpty());
    }

    @Test public void leaseSerializesAllOperationsAndCanBeReleasedOnAnotherThread() throws Exception {
        Path p = backup("Pack", 1, 0, true); BackupStore s = store(); var e = entry(s, "Pack", p);
        var held = s.acquire();
        var executor = Executors.newSingleThreadExecutor();
        try {
            assertTrue(executor.submit(() -> {
                assertThrows(BackupStore.BusyException.class, s::preview);
                assertThrows(BackupStore.BusyException.class, () -> s.trash(e));
                assertThrows(BackupStore.BusyException.class, () -> s.restoreDeleted(null));
                assertThrows(BackupStore.BusyException.class, () -> InstanceBackups.restoreAsCopy(e, base().resolve("versions"), "Copy"));
                assertThrows(BackupStore.BusyException.class, s::recover);
                held.close(); return true;
            }).get(5, TimeUnit.SECONDS));
            assertEquals(1, s.list("Pack").size());
        } finally { held.close(); executor.shutdownNow(); }
    }

    @Test public void operatingSystemFileLockIsRespected() throws Exception {
        BackupStore s = store(); s.preview();
        try (var channel = java.nio.channels.FileChannel.open(base().resolve("backup/.maple-store.lock"), StandardOpenOption.WRITE);
             var held = channel.lock()) {
            assertThrows(IOException.class, s::acquire);
        }
        try (var held = s.acquire()) { assertNotNull(held); }
    }

    @Test public void diskFullBeforeCompletionLeavesBackupIncompleteAndProtectsOriginal() throws Exception {
        Path p = backup("Pack", 1, 50, false);
        BackupStore s = new BackupStore(base(), now::get, new BackupStore.FileOps() {
            @Override public void move(Path a, Path b, boolean replace) throws IOException { throw new IOException("No space left on device"); }
        });
        try (var held = s.acquire()) {
            s.begin(p, "Pack"); assertThrows(IOException.class, () -> s.complete(p, "Pack", "1"));
        }
        assertTrue(Files.exists(p.resolve("keep.txt"))); assertTrue(Files.exists(p.resolve(BackupStore.INCOMPLETE)));
        assertFalse(Files.exists(p.resolve(BackupStore.COMPLETE))); assertTrue(store().list("Pack").isEmpty());
    }

    @Test public void diskFullWritingTrashIntentNeverMovesTheBackup() throws Exception {
        Path p = backup("Pack", 1, 50, true); BackupStore good = store(); var e = entry(good, "Pack", p);
        BackupStore full = new BackupStore(base(), now::get, new BackupStore.FileOps() {
            @Override public void move(Path a, Path b, boolean replace) throws IOException { if (b.getFileName().toString().equals(BackupStore.RECORD)) throw new IOException("ENOSPC"); super.move(a,b,replace); }
        });
        assertThrows(IOException.class, () -> full.trash(e)); assertTrue(Files.exists(p.resolve("keep.txt")));
        good.recover(); assertTrue(good.recentlyDeleted("Pack").isEmpty());
    }

    @Test public void renameFailureLeavesSourceIntactAndRecoveryDiscardsOnlyTheIntent() throws Exception {
        Path p = backup("Pack", 1, 50, true); BackupStore good = store(); var e = entry(good, "Pack", p);
        BackupStore failure = new BackupStore(base(), now::get, new BackupStore.FileOps() {
            @Override public void move(Path a, Path b, boolean replace) throws IOException { if (!replace) throw new IOException("rename failed"); super.move(a,b,replace); }
        });
        assertThrows(IOException.class, () -> failure.trash(e)); assertTrue(Files.exists(p));
        good.recover(); assertEquals(1, good.list("Pack").size()); assertTrue(good.recentlyDeleted("Pack").isEmpty());
    }

    @Test public void purgeRenameFailureDoesNotDeleteAnyRecoverableByte() throws Exception {
        Path p = backup("Pack", 1, 0, true); BackupStore good = store(); var d = good.trash(entry(good,"Pack",p));
        now.addAndGet(BackupStore.TRASH_AGE);
        BackupStore failure = new BackupStore(base(), now::get, new BackupStore.FileOps() {
            @Override public void move(Path a, Path b, boolean replace) throws IOException { if (b.getParent().endsWith(BackupStore.PURGING)) throw new IOException("rename failed"); super.move(a,b,replace); }
        });
        failure.recover(); assertTrue(Files.exists(d.container.resolve("data/keep.txt")));
        assertEquals(1, good.recentlyDeleted("Pack").size());
        good.recover(); assertFalse(Files.exists(d.container));
    }

    @Test public void deletionFailureKeepsJournalAndHidesPartialDataUntilRecoveryResumes() throws Exception {
        Path p = backup("Pack", 1, 0, true); BackupStore good = store(); var d = good.trash(entry(good,"Pack",p));
        now.addAndGet(BackupStore.TRASH_AGE);
        AtomicInteger deletes = new AtomicInteger();
        BackupStore failure = new BackupStore(base(), now::get, new BackupStore.FileOps() {
            @Override public void delete(Path path) throws IOException {
                if (path.startsWith(base().resolve("backup/" + BackupStore.PURGING)) && deletes.incrementAndGet() > 1) throw new IOException("delete failed");
                super.delete(path);
            }
        });
        failure.recover();
        Path hidden = base().resolve("backup/" + BackupStore.PURGING).resolve(d.container.getFileName());
        assertTrue(Files.isRegularFile(hidden.resolve(BackupStore.RECORD)));
        assertTrue(good.recentlyDeleted("Pack").isEmpty()); assertTrue(good.list("Pack").isEmpty());
        good.recover(); assertFalse(Files.exists(hidden));
    }

    @Test public void deathAfterRenameIsRecoveredWithoutLosingTheBackupOrItsProvenance() throws Exception {
        Path p = backup("Pack", 1, 50, true); BackupStore good = store(); var e = entry(good,"Pack",p);
        BackupStore failure = new BackupStore(base(), now::get, new BackupStore.FileOps() {
            @Override public void checkpoint(String phase, Path path) throws IOException { if (phase.equals("trash-moved")) throw new IOException("process death"); }
        });
        assertThrows(IOException.class, () -> failure.trash(e)); assertFalse(Files.exists(p));
        good.recover(); Path restored = good.restoreDeleted(good.recentlyDeleted("Pack").get(0));
        assertTrue(Files.isRegularFile(restored.resolve(BackupStore.COMPLETE))); assertEquals(1,good.list("Pack").size());
    }

    @Test public void malformedPolicyAndMaliciousIdsFailClosed() throws Exception {
        for (int n = 1; n <= 4; n++) backup("Pack",n,60,true);
        BackupStore s = store();
        Files.write(base().resolve("backup/" + BackupStore.POLICY), "broken".getBytes(UTF_8));
        assertFalse(s.preview().enabled); s.afterSuccessfulUpdate(); assertEquals(4,s.list("Pack").size());
        for (String id : List.of("../Pack", "/outside", ".", "Pack/../outside", "C:Pack")) {
            assertTrue(s.list(id).isEmpty());
            var forged = new InstanceBackups.Entry(base(),id,1,0,0);
            assertThrows(IOException.class, () -> s.trash(forged));
        }
    }
}
