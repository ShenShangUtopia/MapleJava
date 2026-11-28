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
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipFile;

import static org.junit.Assert.*;

public class WorldExportTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();
    private Path source, exports;
    private World world;

    @Before public void createWorld() throws Exception {
        source = folder.newFolder("world").toPath();
        exports = folder.newFolder("exports").toPath();
        CompoundTag data = new CompoundTag("Data");
        data.put(new StringTag("LevelName", "Test world"));
        data.put(new LongTag("LastPlayed", 0));
        CompoundTag root = new CompoundTag("");
        root.put(data);
        try (GZIPOutputStream output = new GZIPOutputStream(Files.newOutputStream(source.resolve("level.dat")))) {
            NBTIO.writeTag(output, root);
        }
        Files.write(source.resolve("region.mca"), new byte[128 * 1024]);
        world = new World(source);
    }

    @Test public void publishesCompleteZipAndPreservesExistingFile() throws Exception {
        Path target = exports.resolve("world.zip");
        world.export(target, "Test world");
        try (ZipFile zip = new ZipFile(target.toFile())) {
            assertNotNull(zip.getEntry("Test world/level.dat"));
            assertEquals(128 * 1024, zip.getEntry("Test world/region.mca").getSize());
            assertNull(zip.getEntry("Test world/session.lock"));
        }
        byte[] published = Files.readAllBytes(target);
        assertThrows(FileAlreadyExistsException.class, () -> world.export(target, "Replacement"));
        assertArrayEquals(published, Files.readAllBytes(target));
    }

    @Test public void refusesLockedWorldWithoutPublishingOrChangingLock() throws Exception {
        Path target = exports.resolve("world.zip");
        Path session = source.resolve("session.lock");
        byte[] marker = {3, 2, 1};
        Files.write(session, marker);
        try (FileChannel owner = FileChannel.open(session, StandardOpenOption.WRITE);
             FileLock ignored = owner.lock()) {
            assertThrows(WorldLockedException.class, () -> world.export(target, "Test world"));
        }
        assertArrayEquals(marker, Files.readAllBytes(session));
        assertExportFolderEmpty();
    }

    @Test public void cancellationMidArchiveCleansTemporaryFileAndReleasesLock() throws Exception {
        Path target = exports.resolve("world.zip");
        AtomicInteger checks = new AtomicInteger();
        assertThrows(InterruptedIOException.class,
                () -> world.export(target, "Test world", () -> checks.incrementAndGet() > 6));
        assertExportFolderEmpty();
        world.export(target, "Retry");
        assertTrue(Files.isRegularFile(target));
    }

    private void assertExportFolderEmpty() throws Exception {
        try (Stream<Path> entries = Files.list(exports)) {
            assertEquals(0, entries.count());
        }
    }

    @Test public void exportedWorldRestoresToFreshSavesAndPreservesExistingCopy() throws Exception {
        Path archive = exports.resolve("world.zip");
        world.export(archive, "Original");
        World selected = new World(archive);
        Path saves = folder.getRoot().toPath().resolve("new-profile/saves");
        selected.install(saves, "Restored");
        assertEquals("Restored", new World(saves.resolve("Restored")).getWorldName());
        assertEquals(128 * 1024, Files.size(saves.resolve("Restored/region.mca")));
        assertThrows(FileAlreadyExistsException.class, () -> selected.install(saves, "Restored"));
    }

    @Test public void incompleteRestoreAllowsRetryWithSameNameAndFlatSpecialWorld() throws Exception {
        Path archive = exports.resolve("special.zip");
        byte[] level = Files.readAllBytes(source.resolve("level.dat"));
        writeSpecialArchive(archive, level);
        World selected = new World(archive);
        writeSpecialArchive(archive, new byte[]{1, 2, 3});
        Path saves = folder.newFolder("saves").toPath();
        assertThrows(IOException.class, () -> selected.install(saves, "Retry"));
        try (Stream<Path> entries = Files.list(saves)) { assertEquals(0, entries.count()); }
        writeSpecialArchive(archive, level);
        selected.install(saves, "Retry");
        assertEquals("Retry", new World(saves.resolve("Retry")).getWorldName());
    }

    private static void writeSpecialArchive(Path archive, byte[] level) throws IOException {
        try (java.util.zip.ZipOutputStream out = new java.util.zip.ZipOutputStream(Files.newOutputStream(archive))) {
            out.putNextEntry(new java.util.zip.ZipEntry("special_level.dat"));
            out.write(level);
        }
    }

    @Test public void duplicateCopiesWholeWorldAndDoesNotOverwriteAnExistingCopy() throws Exception {
        Files.write(source.resolve("session.lock.notes"), new byte[]{4, 5});
        world.copy("Copy");
        Path copy = source.resolveSibling("Copy");
        assertEquals("Copy", new World(copy).getWorldName());
        assertEquals("Test world", new World(source).getWorldName());
        assertFalse(Files.exists(copy.resolve("session.lock")));
        assertArrayEquals(new byte[]{4, 5}, Files.readAllBytes(copy.resolve("session.lock.notes")));
        Files.write(copy.resolve("region.mca"), new byte[]{9});
        assertThrows(FileAlreadyExistsException.class, () -> world.copy("Copy"));
        assertArrayEquals(new byte[]{9}, Files.readAllBytes(copy.resolve("region.mca")));
    }

    @Test public void duplicateRejectsBusyWorldAndCleansUpFailedPreparation() throws Exception {
        try (FileChannel channel = FileChannel.open(source.resolve("session.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             FileLock ignored = channel.lock()) {
            assertThrows(WorldLockedException.class, () -> world.copy("Copy"));
        }
        Files.delete(source.resolve("level.dat"));
        assertThrows(java.io.IOException.class, () -> world.copy("Copy"));
        assertFalse(Files.exists(source.resolveSibling("Copy")));
        try (Stream<Path> entries = Files.list(source.getParent())) {
            assertFalse(entries.anyMatch(path -> path.getFileName().toString().startsWith(".maple-copy-")));
        }
    }
}
