package com.tungsten.fclcore.mod;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.tungsten.fclcore.util.DigestUtils;
import com.tungsten.fclcore.util.io.FileUtils;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class ModpackOverrideUpgradeTest {
    @Test public void upgradeUsesInstalledDigestAndPreservesUserDeletionAndEdits() throws Exception {
        Path root = Files.createTempDirectory(InstrumentationRegistry.getInstrumentation()
                .getTargetContext().getCacheDir().toPath(), "override-upgrade-");
        try {
            Path installed = Files.createDirectory(root.resolve("installed"));
            Path unchanged = Files.write(installed.resolve("unchanged.txt"), new byte[]{1});
            Path modified = Files.write(installed.resolve("modified.txt"), new byte[]{9});
            String oldDigest = DigestUtils.digestToString("SHA-1", unchanged);
            var previous = new ModpackConfiguration<>(null, "test", "Pack", "1",
                    List.of("unchanged.txt", "deleted.txt", "modified.txt").stream()
                            .map(name -> new ModpackConfiguration.FileInformation(name, oldDigest)).toList());
            Path archive = root.resolve("new.zip");
            try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(archive))) {
                for (String name : List.of("unchanged.txt", "deleted.txt", "modified.txt")) {
                    out.putNextEntry(new ZipEntry("overrides/" + name));
                    out.write(2);
                    out.closeEntry();
                }
            }
            new ModpackInstallTask<>(archive.toFile(), installed.toFile(), StandardCharsets.UTF_8,
                    List.of("/overrides"), name -> true, previous).execute();
            assertArrayEquals(new byte[]{2}, Files.readAllBytes(unchanged));
            assertArrayEquals(new byte[]{9}, Files.readAllBytes(modified));
            assertFalse(Files.exists(installed.resolve("deleted.txt")));
        } finally {
            FileUtils.deleteDirectoryQuietly(root.toFile());
        }
    }
}
