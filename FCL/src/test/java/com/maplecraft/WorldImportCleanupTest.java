package com.maplecraft;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;

import static org.junit.Assert.*;

public class WorldImportCleanupTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test public void removesOnlyOldLauncherStagingAndCopies() throws Exception {
        Path game = temporary.newFolder("game").toPath();
        Path cache = temporary.newFolder("cache").toPath();
        Path staged = Files.createDirectories(game.resolve("versions/demo/saves/.maple-import-world-123/world")).getParent();
        Path copy = Files.createDirectories(game.resolve("saves/.maple-copy-456"));
        Path userWorld = Files.createDirectories(game.resolve("saves/.maple-copy-789"));
        Files.createFile(userWorld.resolve("level.dat"));
        Path zip = Files.createFile(cache.resolve("world-import-123.zip"));
        Path partial = Files.createFile(cache.resolve(".maple-pick-123.part"));
        Path recent = Files.createFile(cache.resolve("world-import-456.zip"));
        Files.setLastModifiedTime(recent, FileTime.fromMillis(System.currentTimeMillis() + 60_000));
        for (Path old : List.of(staged, copy, userWorld, zip, partial)) Files.setLastModifiedTime(old, FileTime.fromMillis(1_000));
        WorldImportCleanup.clean(cache.toFile(), List.of(game.toFile()));
        for (Path removed : List.of(staged, copy, zip, partial)) assertFalse(Files.exists(removed));
        assertTrue(Files.isRegularFile(userWorld.resolve("level.dat")));
        assertTrue(Files.isRegularFile(recent));
    }
}
