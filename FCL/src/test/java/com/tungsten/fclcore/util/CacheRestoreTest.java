package com.tungsten.fclcore.util;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.stream.Stream;

import static org.junit.Assert.*;

public class CacheRestoreTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();
    private static final byte[] VERIFIED = {10, 20, 30};
    private final CacheRepository repository = new CacheRepository();

    @Test public void differentFileSystemKeepsVerifiedOriginalAndReturnsCache() throws Exception {
        Path directory = folder.newFolder("library").toPath();
        Path original = Files.write(directory.resolve("asset.jar"), VERIFIED);
        Path archive = folder.getRoot().toPath().resolve("cache.zip");
        try (FileSystem cacheFileSystem = FileSystems.newFileSystem(
                URI.create("jar:" + archive.toUri()), Collections.singletonMap("create", "true"))) {
            Path cached = Files.write(cacheFileSystem.getPath("/asset.jar"), VERIFIED);
            try {
                assertEquals(cached, repository.restore(original, () -> cached));
            } finally {
                assertTrue("original must survive an unsupported link", Files.isRegularFile(original));
                assertArrayEquals(VERIFIED, Files.readAllBytes(original));
            }
        }
        assertOnlyOriginalRemains(directory, original);
    }

    @Test public void vanishedCacheFileKeepsAndReturnsOriginal() throws Exception {
        Path directory = folder.newFolder("library").toPath();
        Path original = Files.write(directory.resolve("asset.jar"), VERIFIED);
        Path missing = folder.getRoot().toPath().resolve("removed-cache.jar");
        try {
            assertEquals(original, repository.restore(original, () -> missing));
        } finally {
            assertTrue("original must survive a missing cache", Files.isRegularFile(original));
            assertArrayEquals(VERIFIED, Files.readAllBytes(original));
        }
        assertOnlyOriginalRemains(directory, original);
    }

    @Test public void successfulHardLinkStillDeduplicatesAndLeavesNoTemporaryFiles() throws Exception {
        Path directory = folder.newFolder("library").toPath();
        Path original = Files.write(directory.resolve("asset.jar"), VERIFIED);
        Path cached = Files.write(folder.newFile("cached.jar").toPath(), VERIFIED);
        assertEquals(cached, repository.restore(original, () -> cached));
        assertTrue(Files.isSameFile(original, cached));
        assertOnlyOriginalRemains(directory, original);
    }

    private void assertOnlyOriginalRemains(Path directory, Path original) throws IOException {
        try (Stream<Path> contents = Files.list(directory)) {
            assertArrayEquals(new Path[]{original}, contents.toArray(Path[]::new));
        }
    }
}
