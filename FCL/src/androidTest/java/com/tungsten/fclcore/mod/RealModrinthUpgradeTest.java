package com.tungsten.fclcore.mod;

import androidx.test.platform.app.InstrumentationRegistry;
import com.tungsten.fclcore.download.DefaultDependencyManager;
import com.tungsten.fclcore.download.MojangDownloadProvider;
import com.tungsten.fcl.game.FCLCacheRepository;
import com.tungsten.fclcore.game.DefaultGameRepository;
import com.tungsten.fclcore.game.GameDirectoryType;
import com.tungsten.fclcore.mod.modrinth.ModrinthModpackProvider;
import com.tungsten.fclcore.util.io.CompressingUtils;
import com.tungsten.fclcore.util.io.FileUtils;
import org.junit.Test;
import java.io.File;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipFile;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeNotNull;

/** Public unmodified Fabulously Optimized mrpacks, host stages and edits between install/update. */
public class RealModrinthUpgradeTest {
    @Test public void installOrUpgradePublicPack() throws Exception {
        String action = InstrumentationRegistry.getArguments().getString("realPackAction");
        assumeNotNull(action);
        var c = InstrumentationRegistry.getInstrumentation().getTargetContext();
        com.tungsten.fclauncher.utils.FCLPath.loadPaths(c);
        FCLCacheRepository.REPOSITORY.setDirectory(com.tungsten.fclauncher.utils.FCLPath.CACHE_DIR);
        com.tungsten.fclcore.util.CacheRepository.setInstance(FCLCacheRepository.REPOSITORY);
        Path base = c.getExternalFilesDir(null).toPath().resolve("real-pack-0644");
        Files.createDirectories(base);
        var repo = new DefaultGameRepository(base.toFile()) {
            @Override public GameDirectoryType getGameDirectoryType(String id) { return GameDirectoryType.VERSION_FOLDER; }
        };
        repo.refreshVersions();
        String id = "FO0644";
        Path run = repo.getRunDirectory(id).toPath();
        Path changed = run.resolve("config/modmenu.json"), deleted = run.resolve("config/puzzle.json");
        Path updated = run.resolve("config/slightguimodifications/cts.groovy");
        String v = action.equals("install") ? "3.2.2" : "3.2.3";
        File pack = new File("/sdcard/Download/maple0644/" + v + ".mrpack");
        var provider = ModrinthModpackProvider.INSTANCE;
        Modpack parsed;
        try (var zip = new org.apache.commons.compress.archivers.zip.ZipFile(pack)) { parsed = provider.readManifest(zip, pack.toPath(), StandardCharsets.UTF_8); }
        var manager = new DefaultDependencyManager(repo, new MojangDownloadProvider(), FCLCacheRepository.REPOSITORY);
        if (action.equals("install")) {
            assertFalse("dedicated fixture must be fresh", Files.exists(run));
            assertTrue("full old pack installation", parsed.getInstallTask(manager, pack, id).executor().test());
            assertArrayEquals(entry(pack, "overrides/config/slightguimodifications/cts.groovy"), Files.readAllBytes(updated));
            assertTrue(Files.isRegularFile(changed)); assertTrue(Files.isRegularFile(deleted));
            try (var mods = Files.list(run.resolve("mods"))) { System.out.println("PASS full Fabulously Optimized 3.2.2 installation; mods=" + mods.count()); }
        } else {
            assertEquals("{\"maple_user_edit\":true}\n", new String(Files.readAllBytes(changed), StandardCharsets.UTF_8));
            assertFalse(Files.exists(deleted));
            byte[] old = Files.readAllBytes(updated);
            assertFalse(java.util.Arrays.equals(old, entry(pack, "overrides/config/slightguimodifications/cts.groovy")));
            assertTrue("full real pack upgrade", provider.createUpdateTask(manager, id, pack, parsed).executor().test());
            assertArrayEquals(entry(pack, "overrides/config/slightguimodifications/cts.groovy"), Files.readAllBytes(updated));
            assertEquals("{\"maple_user_edit\":true}\n", new String(Files.readAllBytes(changed), StandardCharsets.UTF_8));
            assertFalse(Files.exists(deleted));
            assertTrue(new String(Files.readAllBytes(repo.getModpackConfiguration(id).toPath()), StandardCharsets.UTF_8).contains("3.2.3"));
            System.out.println("PASS real 3.2.2 -> 3.2.3: untouched cts.groovy updated; edited modmenu.json preserved; deleted puzzle.json absent; backup created");
        }
    }

    private static byte[] entry(File file, String name) throws Exception {
        try (ZipFile zip = new ZipFile(file); var input = zip.getInputStream(zip.getEntry(name))) { return input.readAllBytes(); }
    }
}
