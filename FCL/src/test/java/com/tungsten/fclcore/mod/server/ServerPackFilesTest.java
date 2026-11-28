package com.tungsten.fclcore.mod.server;

import com.tungsten.fclcore.mod.ModManager;
import com.tungsten.fclcore.util.DigestUtils;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.Assert.*;

public class ServerPackFilesTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    @Test public void downloadOnlyMissingOrUnmodifiedTrackedFiles() throws Exception {
        Path root = folder.getRoot().toPath().toRealPath();
        Path mods = Files.createDirectory(root.resolve("mods"));
        Path file = ServerPackFiles.resolve(root, "mods/test.jar");
        Files.write(file, new byte[]{1});
        String original = DigestUtils.digestToString("SHA-1", file);
        String next = DigestUtils.digestToString("SHA-1", new byte[]{2});
        assertFalse(ServerPackFiles.needsDownload(file, mods, original, original));
        assertFalse(ServerPackFiles.needsDownload(file, mods, null, next));
        assertTrue(ServerPackFiles.needsDownload(file, mods, original, next));
        Files.write(file, new byte[]{3});
        assertFalse(ServerPackFiles.needsDownload(file, mods, original, next));
        Files.move(file, file.resolveSibling("test.jar" + ModManager.DISABLED_EXTENSION));
        assertFalse(ServerPackFiles.needsDownload(file, mods, original, next));
        assertTrue(ServerPackFiles.needsDownload(mods.resolve("new.jar"), mods, null, next));
    }

    @Test public void obsoleteFilesAreDeletedOnlyWhenTheyStillMatch() throws Exception {
        Path file = folder.newFile().toPath();
        Files.write(file, new byte[]{7});
        String original = DigestUtils.digestToString("SHA-1", file);
        ServerPackFiles.removeIfUnmodified(file, null);
        ServerPackFiles.removeIfUnmodified(file, "unknown");
        Files.write(file, new byte[]{8});
        ServerPackFiles.removeIfUnmodified(file, original);
        assertArrayEquals(new byte[]{8}, Files.readAllBytes(file));
        Files.write(file, new byte[]{7});
        ServerPackFiles.removeIfUnmodified(file, original);
        assertFalse(Files.exists(file));
    }
}
