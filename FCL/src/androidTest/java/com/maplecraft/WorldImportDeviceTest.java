package com.maplecraft;

import android.app.Instrumentation;
import android.content.Intent;
import android.os.SystemClock;
import android.util.Log;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.github.steveice10.opennbt.NBTIO;
import com.github.steveice10.opennbt.tag.builtin.CompoundTag;
import com.github.steveice10.opennbt.tag.builtin.LongTag;
import com.github.steveice10.opennbt.tag.builtin.StringTag;
import com.tungsten.fclcore.game.World;
import com.tungsten.fclcore.util.io.FileUtils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import java.util.zip.GZIPOutputStream;

import static org.junit.Assert.*;

/** 在真实安卓文件系统上跑大存档导入：进度对话框、中途取消、清理与完整导入耗时。 */
@RunWith(AndroidJUnit4.class)
public class WorldImportDeviceTest {
    private static final String TAG = "MapleImportDevice";
    private static final int REGION_MB = 24, REGIONS = 4; // 96 MB 不可压缩区块
    private final Instrumentation i = InstrumentationRegistry.getInstrumentation();
    private Path root, archive, saves;

    @Before public void prepare() throws Exception {
        root = new File(i.getTargetContext().getFilesDir(), "import-device-test").toPath();
        FileUtils.deleteDirectory(root.toFile());
        Path world = Files.createDirectories(root.resolve("src/World"));
        CompoundTag data = new CompoundTag("Data");
        data.put(new StringTag("LevelName", "Device world"));
        data.put(new LongTag("LastPlayed", 0));
        CompoundTag tag = new CompoundTag("");
        tag.put(data);
        try (GZIPOutputStream out = new GZIPOutputStream(Files.newOutputStream(world.resolve("level.dat")))) { NBTIO.writeTag(out, tag); }
        Files.createDirectories(world.resolve("region"));
        Random random = new Random(42);
        byte[] chunk = new byte[1 << 20];
        for (int r = 0; r < REGIONS; r++)
            try (OutputStream out = Files.newOutputStream(world.resolve("region/r." + r + ".0.mca"))) {
                for (int m = 0; m < REGION_MB; m++) { random.nextBytes(chunk); out.write(chunk); }
            }
        archive = root.resolve("world.zip");
        new World(world).export(archive, "Device world");
        saves = Files.createDirectories(root.resolve("saves"));
    }

    @After public void cleanup() throws Exception { FileUtils.deleteDirectory(root.toFile()); }

    @Test public void cancelMidwayThenFullImportWithVisibleProgress() throws Exception {
        MapleHomeActivity a = (MapleHomeActivity) i.startActivitySync(new Intent(i.getTargetContext(), MapleHomeActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        AtomicReference<ImportProgressDialog> dialog = new AtomicReference<>();
        i.runOnMainSync(() -> dialog.set(new ImportProgressDialog(a, "导入存档（设备测试）").show()));
        World w = new World(archive);
        long total = (long) REGION_MB * REGIONS << 20;

        // 1) 解压到约 30% 时点取消
        AtomicInteger updates = new AtomicInteger();
        World.InstallProgress cancelAt30 = (stage, done, t) -> {
            dialog.get().update(stage.name(), done, t);
            updates.incrementAndGet();
            if (stage == World.InstallStage.EXTRACTING && t > 0 && done * 10 >= t * 3) dialog.get().cancel();
        };
        long start = SystemClock.elapsedRealtime();
        assertThrows(InterruptedIOException.class, () -> w.install(saves, "Imported", dialog.get()::isCancelled, cancelAt30));
        long cancelMs = SystemClock.elapsedRealtime() - start;
        try (Stream<Path> s = Files.list(saves)) { assertEquals("cancel leaves saves empty", 0, s.count()); }
        assertTrue("several progress updates before cancel", updates.get() >= 10);
        Log.i(TAG, "cancel at 30% after " + cancelMs + " ms, " + updates.get() + " updates, staging cleaned");

        // 2) 同名完整导入，记录耗时与吞吐
        i.runOnMainSync(() -> { dialog.get().dismiss(); dialog.set(new ImportProgressDialog(a, "导入存档（设备测试）").show()); });
        AtomicInteger full = new AtomicInteger();
        long[] lastDone = {0};
        start = SystemClock.elapsedRealtime();
        w.install(saves, "Imported", dialog.get()::isCancelled, (stage, done, t) -> {
            dialog.get().update(stage.name(), done, t);
            full.incrementAndGet();
            if (stage == World.InstallStage.EXTRACTING) {
                assertTrue("monotonic", done >= lastDone[0]);
                lastDone[0] = done;
            }
        });
        long ms = SystemClock.elapsedRealtime() - start;
        assertEquals(total, lastDone[0] >= total ? total : -1);
        assertEquals("Imported", new World(saves.resolve("Imported")).getWorldName());
        for (int r = 0; r < REGIONS; r++)
            assertEquals((long) REGION_MB << 20, Files.size(saves.resolve("Imported/region/r." + r + ".0.mca")));
        try (Stream<Path> s = Files.list(saves)) { assertEquals(1, s.count()); }
        Log.i(TAG, String.format("full import %d MB in %d ms (%.1f MB/s), %d progress updates",
                total >> 20, ms, (total >> 20) * 1000.0 / Math.max(1, ms), full.get()));
        i.runOnMainSync(() -> { dialog.get().dismiss(); a.finish(); });
    }
}
