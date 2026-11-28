package com.tungsten.fclcore.util.io;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

public class ArchiveTargetTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    @Test public void resolvesNestedEntriesWithEitherSeparator() throws IOException {
        Path root = folder.getRoot().getCanonicalFile().toPath();
        Path expected = root.resolve("mods").resolve("example.jar");
        assertEquals(expected, ArchiveTarget.resolve(root, "mods/example.jar", false));
        assertEquals(expected, ArchiveTarget.resolve(root, "mods\\example.jar", false));
        assertEquals(root, ArchiveTarget.resolve(root, ".", true));
    }

    @Test public void rejectsEntriesOutsideRootAndInvalidFileTargets() throws IOException {
        Path root = folder.newFolder("extract").getCanonicalFile().toPath();
        reject(root, root.resolve("absolute.zip").toString());
        reject(root, "../outside.zip");
        reject(root, "server:backup/level.dat");
        reject(root, ".");
        reject(root, "");
    }

    private static void reject(Path root, String entry) throws IOException {
        try {
            ArchiveTarget.resolve(root, entry, false);
            fail("Expected entry to be rejected");
        } catch (UnsafeArchiveEntryException expected) {
            org.junit.Assert.assertTrue(expected.getMessage().contains(entry));
            // Extraction must never receive an output path for this entry.
        }
    }
}
