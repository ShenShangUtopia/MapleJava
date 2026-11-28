package com.maplecraft;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.Assert.*;

public class InstanceBackupsTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private Path backup(Path root, String folder, String id, long time) throws IOException {
        Path dir = Files.createDirectories(root.resolve(folder));
        write(dir.resolve(id + ".json"), "{\"id\":\"" + id + "\",\"mainClass\":\"net.minecraft.client.main.Main\"}");
        write(dir.resolve(id + ".jar"), "jar");
        write(dir.resolve("mods/a.jar"), "0123456789");
        write(dir.resolve("saves/World/level.dat"), "level");
        Files.setLastModifiedTime(dir, FileTime.fromMillis(time));
        return dir;
    }

    private static void write(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Files.write(file, text.getBytes(StandardCharsets.UTF_8));
    }

    @Test public void listsOnlyBackupsOfThatInstanceNewestFirst() throws IOException {
        Path root = tmp.newFolder("backup").toPath();
        backup(root, "Pack-111", "Pack", 1000);
        backup(root, "Pack-222", "Pack", 5000);
        backup(root, "Pack-Extra-333", "Pack-Extra", 9000);  // 另一个实例 Pack-Extra
        Files.createDirectories(root.resolve("Pack-444"));      // 没有 Pack.json，不是完整备份
        backup(root, "Pack-abc", "Pack", 7000);                 // 后缀不是数字

        List<InstanceBackups.Entry> list = InstanceBackups.list(root, "Pack");
        assertEquals(2, list.size());
        assertEquals("Pack-222", list.get(0).folder.getFileName().toString());
        assertEquals("Pack-111", list.get(1).folder.getFileName().toString());
        assertEquals(4, list.get(0).fileCount);
        assertTrue(list.get(0).sizeBytes > 10);

        assertEquals(1, InstanceBackups.list(root, "Pack-Extra").size());
        assertTrue(InstanceBackups.list(root.resolve("missing"), "Pack").isEmpty());
    }

    @Test public void restoresAsRenamedCopyWithoutTouchingBackup() throws IOException {
        Path root = tmp.newFolder("backup").toPath();
        Path versions = tmp.newFolder("versions").toPath();
        backup(root, "Pack-1", "Pack", 1000);
        InstanceBackups.Entry entry = InstanceBackups.list(root, "Pack").get(0);

        Path restored = InstanceBackups.restoreAsCopy(entry, versions, "Pack-old", () -> Long.MAX_VALUE, null);
        assertEquals(versions.resolve("Pack-old"), restored);
        assertTrue(Files.isRegularFile(restored.resolve("Pack-old.json")));
        assertTrue(Files.isRegularFile(restored.resolve("Pack-old.jar")));
        assertFalse(Files.exists(restored.resolve("Pack.json")));
        assertTrue(Files.isRegularFile(restored.resolve("saves/World/level.dat")));
        String json = new String(Files.readAllBytes(restored.resolve("Pack-old.json")), StandardCharsets.UTF_8);
        assertTrue(json, json.contains("\"id\": \"Pack-old\""));
        assertTrue(json.contains("net.minecraft.client.main.Main"));
        // 备份原样保留
        assertTrue(Files.isRegularFile(entry.folder.resolve("Pack.json")));
        assertNoStaging(versions);
    }

    @Test public void refusesExistingNameAndLeavesItIntact() throws IOException {
        Path root = tmp.newFolder("backup").toPath();
        Path versions = tmp.newFolder("versions").toPath();
        backup(root, "Pack-1", "Pack", 1000);
        write(versions.resolve("Pack/Pack.json"), "{\"id\":\"Pack\",\"live\":true}");
        InstanceBackups.Entry entry = InstanceBackups.list(root, "Pack").get(0);
        try {
            InstanceBackups.restoreAsCopy(entry, versions, "Pack", () -> Long.MAX_VALUE, null);
            fail("must not overwrite");
        } catch (IOException expected) { }
        assertTrue(new String(Files.readAllBytes(versions.resolve("Pack/Pack.json")), StandardCharsets.UTF_8).contains("live"));
        assertNoStaging(versions);
        assertEquals("Pack-恢复", InstanceBackups.suggestName(versions, "Pack"));
        Files.createDirectories(versions.resolve("Pack-恢复"));
        assertEquals("Pack-恢复2", InstanceBackups.suggestName(versions, "Pack"));
    }

    @Test public void insufficientSpaceFailsBeforeWriting() throws IOException {
        Path root = tmp.newFolder("backup").toPath();
        Path versions = tmp.newFolder("versions").toPath();
        backup(root, "Pack-1", "Pack", 1000);
        InstanceBackups.Entry entry = InstanceBackups.list(root, "Pack").get(0);
        try {
            InstanceBackups.restoreAsCopy(entry, versions, "Copy", () -> 1024, null);
            fail("expected space error");
        } catch (InstanceBackups.InsufficientSpaceException e) {
            assertTrue(e.required > e.available);
        }
        assertFalse(Files.exists(versions.resolve("Copy")));
        assertNoStaging(versions);
    }

    @Test public void interruptionMidCopyCleansStagingAndAllowsRetry() throws IOException {
        Path root = tmp.newFolder("backup").toPath();
        Path versions = tmp.newFolder("versions").toPath();
        backup(root, "Pack-1", "Pack", 1000);
        InstanceBackups.Entry entry = InstanceBackups.list(root, "Pack").get(0);
        int[] calls = {0};
        try {
            InstanceBackups.restoreAsCopy(entry, versions, "Copy", () -> Long.MAX_VALUE, (done, total) -> {
                if (++calls[0] == 2) throw new IOException("cancelled");
            });
            fail("expected cancel");
        } catch (IOException expected) {
            assertEquals("cancelled", expected.getMessage());
        }
        assertFalse(Files.exists(versions.resolve("Copy")));
        assertNoStaging(versions);
        // 同名可以重试
        InstanceBackups.restoreAsCopy(entry, versions, "Copy", () -> Long.MAX_VALUE, null);
        assertTrue(Files.isRegularFile(versions.resolve("Copy/Copy.json")));
    }

    @Test public void rejectsUnsafeNames() {
        assertFalse(InstanceBackups.isValidId(""));
        assertFalse(InstanceBackups.isValidId(" a"));
        assertFalse(InstanceBackups.isValidId("../x"));
        assertFalse(InstanceBackups.isValidId("a/b"));
        assertFalse(InstanceBackups.isValidId(".hidden"));
        assertTrue(InstanceBackups.isValidId("整合包 1.20"));
    }

    @Test public void deleteRemovesOnlyThatBackup() throws IOException {
        Path root = tmp.newFolder("backup").toPath();
        backup(root, "Pack-1", "Pack", 1000);
        backup(root, "Pack-2", "Pack", 2000);
        InstanceBackups.delete(InstanceBackups.list(root, "Pack").get(0));
        List<InstanceBackups.Entry> left = InstanceBackups.list(root, "Pack");
        assertEquals(1, left.size());
        assertEquals("Pack-1", left.get(0).folder.getFileName().toString());
    }

    private static void assertNoStaging(Path versions) throws IOException {
        try (Stream<Path> s = Files.list(versions)) {
            assertTrue(s.noneMatch(p -> p.getFileName().toString().startsWith(".restore-")));
        }
    }
}
