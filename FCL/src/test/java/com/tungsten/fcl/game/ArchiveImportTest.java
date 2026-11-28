package com.tungsten.fcl.game;

import com.maplecraft.ImportLease;
import com.maplecraft.PackPreparation;
import com.tungsten.fclcore.mod.UnsupportedModpackException;
import com.tungsten.fclcore.util.io.Unzipper;
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

public final class ArchiveImportTest {
    @Rule public final TemporaryFolder temp = new TemporaryFolder();

    @Test public void manualZipAndOrdinaryZipAreClassifiedSeparately() throws Exception {
        File manual = zip("manual.zip", ".minecraft/versions/sample/sample.json");
        assertThrows(ManuallyCreatedModpackException.class,
                () -> ModpackHelper.readModpackManifest(manual.toPath(), StandardCharsets.UTF_8));
        File unrelated = zip("unrelated.zip", "readme.txt");
        assertThrows(UnsupportedModpackException.class,
                () -> ModpackHelper.readModpackManifest(unrelated.toPath(), StandardCharsets.UTF_8));
    }

    @Test public void validSevenZKeepsItsFormatAndCanBeDiscarded() throws Exception {
        File archive = temp.newFile("manual.7z");
        File contents = temp.newFile("sample.json");
        Files.write(contents.toPath(), new byte[]{'{', '}'});
        try (SevenZOutputFile output = new SevenZOutputFile(archive)) {
            output.putArchiveEntry(output.createArchiveEntry(contents, ".minecraft/versions/sample/sample.json"));
            output.write(Files.readAllBytes(contents.toPath()));
            output.closeArchiveEntry();
        }
        File cache = temp.newFolder("cache");
        File ready;
        try (InputStream stream = Files.newInputStream(archive.toPath())) {
            ready = PackPreparation.prepare(stream, cache, "Manual.7Z", archive.length(),
                    PackPreparation.RESERVE + 4096, () -> false, ignored -> {});
        }
        assertTrue(ready.getName().endsWith(".7z"));
        assertArrayEquals(Files.readAllBytes(archive.toPath()), Files.readAllBytes(ready.toPath()));
        assertThrows(ManuallyCreatedModpackException.class,
                () -> ModpackHelper.readModpackManifest(ready.toPath(), StandardCharsets.UTF_8));
        File installed = new File(temp.newFolder("games"), "Sample");
        ManuallyCreatedModpackInstallTask.installArchive(ready.toPath(), installed.toPath(), StandardCharsets.UTF_8, () -> false);
        assertTrue(new File(installed, "versions/sample/sample.json").isFile());
        assertArrayEquals(new String[]{"Sample"}, installed.getParentFile().list());
        new ImportLease(cache, ready).discard();
        assertFalse(ready.exists());
        assertThrows(PackPreparation.Problem.class,
                () -> PackPreparation.prepare(new ByteArrayInputStream(new byte[40]), cache, "bad.7z", 40,
                        PackPreparation.RESERVE + 4096, () -> false, ignored -> {}));
        assertArrayEquals(new String[0], cache.list());
    }

    @Test public void damagedZipLeavesNoInstalledInstanceOrStagingDirectory() throws Exception {
        String entryName = ".minecraft/versions/sample/sample.json";
        Path archive = damagedZip(entryName);
        Path games = temp.newFolder("games").toPath();
        Path destination = games.resolve("Sample");

        assertThrows(ZipException.class, () -> ManuallyCreatedModpackInstallTask.installArchive(
                archive, destination, StandardCharsets.UTF_8, () -> false));
        assertFalse(Files.exists(destination));
        assertArrayEquals(new String[0], games.toFile().list());
        assertTrue(Files.isRegularFile(archive));
    }

    @Test public void invalidReplacementLeavesOriginalFileAndNoTemporaryCopy() throws Exception {
        Path archive = damagedZip("settings.txt");
        Path target = temp.newFolder("target").toPath();
        byte[] originalBytes = "original".getBytes(StandardCharsets.UTF_8);
        Path original = Files.write(target.resolve("settings.txt"), originalBytes);

        assertThrows(ZipException.class, () -> new Unzipper(archive, target).setReplaceExistentFile(true).unzip());
        assertArrayEquals(originalBytes, Files.readAllBytes(original));
        assertArrayEquals(new String[]{"settings.txt"}, target.toFile().list());
    }

    @Test public void validManualZipPublishesOnlyOnce() throws Exception {
        Path archive = zip("healthy.zip", ".minecraft/versions/sample/sample.json").toPath();
        Path games = temp.newFolder("games").toPath();
        Path destination = games.resolve("Sample");
        ManuallyCreatedModpackInstallTask.installArchive(archive, destination, StandardCharsets.UTF_8, () -> false);
        Path config = destination.resolve("versions/sample/sample.json");
        assertArrayEquals(new byte[]{'{', '}'}, Files.readAllBytes(config));
        byte[] userEdits = "user edits".getBytes(StandardCharsets.UTF_8);
        Files.write(config, userEdits);

        assertThrows(FileAlreadyExistsException.class, () -> ManuallyCreatedModpackInstallTask.installArchive(
                archive, destination, StandardCharsets.UTF_8, () -> false));
        assertArrayEquals(userEdits, Files.readAllBytes(config));
        assertArrayEquals(new String[]{"Sample"}, games.toFile().list());
    }

    @Test public void cancellationFlagAbortsZipExtractionAndClearsStaging() throws Exception {
        Path archive = zip("cancel.zip", ".minecraft/versions/sample/sample.json").toPath();
        Path games = temp.newFolder("games").toPath();
        AtomicInteger checks = new AtomicInteger();
        assertThrows(InterruptedIOException.class, () -> ManuallyCreatedModpackInstallTask.installArchive(
                archive, games.resolve("Sample"), StandardCharsets.UTF_8, () -> checks.incrementAndGet() == 4));
        assertEquals(4, checks.get());
        assertArrayEquals(new String[0], games.toFile().list());
        assertTrue(Files.isRegularFile(archive));
    }

    private Path damagedZip(String entryName) throws Exception {
        Path path = temp.newFile("damaged.zip").toPath();
        byte[] entryBytes = "original payload".getBytes(StandardCharsets.UTF_8);
        CRC32 crc = new CRC32();
        crc.update(entryBytes);
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(path))) {
            ZipEntry entry = new ZipEntry(entryName);
            entry.setMethod(ZipEntry.STORED);
            entry.setSize(entryBytes.length);
            entry.setCrc(crc.getValue());
            zip.putNextEntry(entry);
            zip.write(entryBytes);
            zip.closeEntry();
        }
        byte[] archiveBytes = Files.readAllBytes(path);
        int payloadOffset = 30 + entryName.getBytes(StandardCharsets.UTF_8).length;
        assertEquals(entryBytes[0], archiveBytes[payloadOffset]);
        archiveBytes[payloadOffset] ^= 1;
        Files.write(path, archiveBytes);
        return path;
    }

    private File zip(String name, String entry) throws Exception {
        File path = temp.newFile(name);
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(path.toPath()))) {
            zip.putNextEntry(new ZipEntry(entry));
            zip.write(new byte[]{'{', '}'});
            zip.closeEntry();
        }
        return path;
    }
}
