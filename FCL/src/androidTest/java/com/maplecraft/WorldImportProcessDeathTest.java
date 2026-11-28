package com.maplecraft;

import androidx.test.platform.app.InstrumentationRegistry;
import com.github.steveice10.opennbt.NBTIO;
import com.github.steveice10.opennbt.tag.builtin.*;
import com.tungsten.fclauncher.utils.FCLPath;
import com.tungsten.fclcore.game.World;
import org.junit.Test;
import java.nio.file.*;
import java.io.*;
import java.util.Random;
import java.util.zip.GZIPOutputStream;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeNotNull;

/** Driven by run-process-death-tests.ps1: the host kills this process at a real IO checkpoint. */
public class WorldImportProcessDeathTest {
    @Test public void hostControlledImport() throws Exception {
        String action = InstrumentationRegistry.getArguments().getString("killAction");
        assumeNotNull(action);
        var context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        FCLPath.loadPaths(context);
        Path evidence = Files.createDirectories(context.getFilesDir().toPath().resolve("kill-0644"));
        Path saves = Files.createDirectories(Paths.get(FCLPath.PRIVATE_COMMON_DIR, "versions", "MapleKill0644", "saves"));
        Path archive = evidence.resolve("large.zip");
        Path marker = evidence.resolve("checkpoint");
        Path existing = saves.resolve("Existing/keep.txt");
        if (action.equals("coldStart")) {
            var instrument = InstrumentationRegistry.getInstrumentation();
            instrument.startActivitySync(new android.content.Intent(context, com.tungsten.fcl.activity.SplashActivity.class)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
            long deadline = android.os.SystemClock.elapsedRealtime() + 60_000;
            boolean dirty;
            do {
                Thread.sleep(500);
                try (var entries = Files.list(Paths.get(FCLPath.CACHE_DIR)); var staged = Files.list(saves)) {
                    dirty = entries.anyMatch(p -> p.getFileName().toString().matches("world-import-[0-9]+\\.zip|\\.maple-pick-[0-9]+\\.part"))
                            || staged.anyMatch(p -> p.getFileName().toString().startsWith(".maple-import-world-"));
                }
            } while (dirty && android.os.SystemClock.elapsedRealtime() < deadline);
            assertFalse("production Splash startup cleaned previous process artifacts", dirty);
            System.out.println("PASS cold process SplashActivity startup removed all import artifacts");
            return;
        }
        if (action.equals("prepare")) {
            Files.createDirectories(existing.getParent());
            Files.write(existing, "existing-world-must-survive".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            Path source = Files.createDirectories(evidence.resolve("source"));
            CompoundTag data = new CompoundTag("Data");
            data.put(new StringTag("LevelName", "ProcessDeath"));
            data.put(new LongTag("LastPlayed", 0));
            CompoundTag tag = new CompoundTag(""); tag.put(data);
            try (var out = new GZIPOutputStream(Files.newOutputStream(source.resolve("level.dat")))) { NBTIO.writeTag(out, tag); }
            Files.copy(source.resolve("level.dat"), existing.resolveSibling("level.dat"), StandardCopyOption.REPLACE_EXISTING);
            byte[] block = new byte[1 << 20]; Random random = new Random(644);
            try (var out = Files.newOutputStream(source.resolve("region.mca"))) {
                for (int n = 0; n < 128; n++) { random.nextBytes(block); out.write(block); }
            }
            new World(source).export(archive, "ProcessDeath");
            System.out.println("PREPARED 128 MiB archive=" + Files.size(archive));
            return;
        }
        if (action.startsWith("verify")) {
            assertEquals("existing-world-must-survive", new String(Files.readAllBytes(existing), java.nio.charset.StandardCharsets.UTF_8));
            assertArrayEquals(Files.readAllBytes(evidence.resolve("source/level.dat")), Files.readAllBytes(existing.resolveSibling("level.dat")));
            assertEquals("ProcessDeath", new World(existing.getParent()).getWorldName());
            try (var entries = Files.list(saves)) {
                assertFalse("startup removed staging", entries.anyMatch(p -> p.getFileName().toString().startsWith(".maple-")));
            }
            try (var entries = Files.list(Paths.get(FCLPath.CACHE_DIR))) {
                assertFalse("startup removed cached ZIP and partial", entries.anyMatch(p -> p.getFileName().toString().matches("world-import-[0-9]+\\.zip|\\.maple-pick-[0-9]+\\.part")));
            }
            assertFalse(Files.exists(saves.resolve("Retry")));
            new World(archive).install(saves, "Retry");
            assertEquals(128L << 20, Files.size(saves.resolve("Retry/region.mca")));
            assertEquals("existing-world-must-survive", new String(Files.readAllBytes(existing), java.nio.charset.StandardCharsets.UTF_8));
            com.tungsten.fclcore.util.io.FileUtils.deleteDirectory(saves.resolve("Retry").toFile());
            System.out.println("PASS " + action + ": startup clean; existing preserved; same-name 128 MiB reimport succeeded");
            return;
        }
        Files.deleteIfExists(marker);
        Path cached = Files.createTempFile(Paths.get(FCLPath.CACHE_DIR), "world-import-", ".zip");
        if (action.equals("copy")) {
            StreamImport.copy(Files.newInputStream(archive), cached, Files.size(archive), () -> false,
                    done -> { if (done >= 8L << 20) hold(marker, "COPY bytes=" + done); });
        } else if (action.equals("extract")) {
            StreamImport.copy(Files.newInputStream(archive), cached, Files.size(archive), () -> false, null);
            new World(cached).install(saves, "Retry", () -> false, (stage, done, total) -> {
                if (stage == World.InstallStage.EXTRACTING && done >= 8L << 20) hold(marker, "EXTRACT bytes=" + done);
            });
        } else fail("Unknown action " + action);
        fail("Host should have killed the process");
    }

    private static void hold(Path marker, String message) {
        try {
            Files.write(marker, message.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            System.out.println("KILL CHECKPOINT " + message);
            Thread.sleep(120_000);
            throw new AssertionError("Host did not kill the process");
        } catch (Exception e) { throw new RuntimeException(e); }
    }
}
