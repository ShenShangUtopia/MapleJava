package com.tungsten.fclcore.game;

import com.github.steveice10.opennbt.NBTIO;
import com.github.steveice10.opennbt.tag.builtin.CompoundTag;
import com.github.steveice10.opennbt.tag.builtin.LongTag;
import com.github.steveice10.opennbt.tag.builtin.StringTag;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.InterruptedIOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

public class WorldImportProgressTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();
    private Path source, archive, saves;
    private static final int REGION = 3 * 1024 * 1024 + 123;

    @Before public void createWorldAndArchive() throws Exception {
        source = folder.newFolder("world").toPath();
        CompoundTag data = new CompoundTag("Data");
        data.put(new StringTag("LevelName", "Big world"));
        data.put(new LongTag("LastPlayed", 0));
        CompoundTag root = new CompoundTag("");
        root.put(data);
        try (GZIPOutputStream output = new GZIPOutputStream(Files.newOutputStream(source.resolve("level.dat")))) {
            NBTIO.writeTag(output, root);
        }
        byte[] region = new byte[REGION];
        new Random(7).nextBytes(region); // 不可压缩，模拟真实区块文件
        Files.createDirectories(source.resolve("region"));
        Files.write(source.resolve("region/r.0.0.mca"), region);
        archive = folder.getRoot().toPath().resolve("big.zip");
        new World(source).export(archive, "Big world");
        saves = folder.newFolder("saves").toPath();
    }

    private static final class Recorder implements World.InstallProgress {
        final List<World.InstallStage> stages = new ArrayList<>();
        long lastDone, lastTotal;
        int extractUpdates;

        @Override public void update(World.InstallStage stage, long done, long total) {
            if (stages.isEmpty() || stages.get(stages.size() - 1) != stage) stages.add(stage);
            if (stage == World.InstallStage.EXTRACTING) {
                assertTrue("progress must not go backwards", done >= lastDone || done == 0);
                lastDone = done; lastTotal = total; extractUpdates++;
            }
        }
    }

    @Test public void zipImportReportsStagesInOrderAndBytesReachTotal() throws Exception {
        Recorder r = new Recorder();
        new World(archive).install(saves, "Imported", () -> false, r);
        assertEquals(List.of(World.InstallStage.READING, World.InstallStage.EXTRACTING,
                World.InstallStage.CHECKING, World.InstallStage.PUBLISHING), r.stages);
        assertTrue(r.lastTotal >= REGION);
        assertEquals(r.lastTotal, r.lastDone);
        assertTrue("several byte updates for a 3 MB file", r.extractUpdates >= 3);
        assertEquals("Imported", new World(saves.resolve("Imported")).getWorldName());
        assertEquals(REGION, Files.size(saves.resolve("Imported/region/r.0.0.mca")));
        assertNoStaging();
    }

    @Test public void directoryImportAlsoReportsBytes() throws Exception {
        Recorder r = new Recorder();
        new World(source).install(saves, "Big world", () -> false, r);
        assertEquals(r.lastTotal, r.lastDone);
        assertTrue(r.lastTotal >= REGION);
        assertEquals(REGION, Files.size(saves.resolve("Big world/region/r.0.0.mca")));
    }

    @Test public void macArchiveIgnoresMetadataAndSelectsTheOnlyWorld() throws Exception {
        Path macZip = folder.getRoot().toPath().resolve("mac.zip");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(macZip))) {
            for (String entry : List.of("__MACOSX/World/._level.dat", ".hidden/level.dat",
                    "README.txt", "Other/readme.txt", "World/level.dat")) {
                zip.putNextEntry(new ZipEntry(entry));
                Files.copy(source.resolve("level.dat"), zip);
                zip.closeEntry();
            }
        }
        new World(macZip).install(saves, "Mac world");
        Path imported = saves.resolve("Mac world");
        assertEquals("Mac world", new World(imported).getWorldName());
        try (Stream<Path> entries = Files.list(imported)) {
            assertEquals(List.of("level.dat"), entries.map(path -> path.getFileName().toString()).toList());
        }
    }

    @Test public void cancelWhileReadingWritesNothingAndRetryWorks() throws Exception {
        World world = new World(archive);
        assertThrows(InterruptedIOException.class, () -> world.install(saves, "Retry", () -> true, null));
        assertSavesEmpty();
        world.install(saves, "Retry");
        assertTrue(Files.isDirectory(saves.resolve("Retry")));
    }

    @Test public void cancelMidExtractionKeepsExistingWorldAndCleansStaging() throws Exception {
        World world = new World(archive);
        world.install(saves, "Keep");                       // 已有世界
        byte[] kept = Files.readAllBytes(saves.resolve("Keep/region/r.0.0.mca"));
        AtomicBoolean stop = new AtomicBoolean();
        World.InstallProgress cancelAfterFirstMb = (stage, done, total) -> {
            if (stage == World.InstallStage.EXTRACTING && done > 0 && done < total) stop.set(true);
        };
        assertThrows(InterruptedIOException.class, () -> world.install(saves, "Second", stop::get, cancelAfterFirstMb));
        assertFalse(Files.exists(saves.resolve("Second")));
        assertArrayEquals(kept, Files.readAllBytes(saves.resolve("Keep/region/r.0.0.mca")));
        assertNoStaging();
        world.install(saves, "Second");                    // 同名可再试
        assertEquals("Second", new World(saves.resolve("Second")).getWorldName());
    }

    @Test public void cancelJustBeforePublishPublishesNothing() throws Exception {
        World world = new World(archive);
        AtomicBoolean stop = new AtomicBoolean();
        World.InstallProgress cancelAtCheck = (stage, done, total) -> {
            if (stage == World.InstallStage.CHECKING) stop.set(true);
        };
        assertThrows(InterruptedIOException.class, () -> world.install(saves, "Late", stop::get, cancelAtCheck));
        assertSavesEmpty();
    }

    @Test public void notEnoughSpaceFailsBeforeWriting() throws Exception {
        World world = new World(archive);
        World.NotEnoughSpaceException e = assertThrows(World.NotEnoughSpaceException.class,
                () -> world.install(saves, "Full", () -> false, null, () -> 1024 * 1024));
        assertTrue(e.required > e.available);
        assertSavesEmpty();
    }

    @Test public void existingNameIsRefusedUpFront() throws Exception {
        World world = new World(archive);
        world.install(saves, "Same");
        Recorder r = new Recorder();
        assertThrows(FileAlreadyExistsException.class, () -> world.install(saves, "Same", () -> false, r));
        assertTrue("refused before reading", r.stages.isEmpty());
        assertNoStaging();
    }

    private void assertNoStaging() throws Exception {
        try (Stream<Path> s = Files.list(saves)) {
            assertTrue(s.noneMatch(p -> p.getFileName().toString().startsWith(".maple-import-world-")));
        }
    }

    private void assertSavesEmpty() throws Exception {
        try (Stream<Path> s = Files.list(saves)) {
            assertEquals(0, s.count());
        }
    }
}
