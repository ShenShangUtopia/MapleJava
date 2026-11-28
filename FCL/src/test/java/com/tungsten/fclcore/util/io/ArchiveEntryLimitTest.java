package com.tungsten.fclcore.util.io;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipException;

import static org.junit.Assert.*;

public class ArchiveEntryLimitTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test public void nestedDirectoriesAndEmptyFilesUseEntryBudget() throws Exception {
        Path root = temporary.newFolder().toPath();
        Files.createDirectories(root.resolve("one/two"));
        Files.createFile(root.resolve("one/two/empty"));
        assertEquals(1, Unzipper.countEntries(root, () -> false, 3));
        assertThrows(ZipException.class, () -> Unzipper.countEntries(root, () -> false, 2));
    }
}
