package com.tungsten.fclcore.mod.server;

import com.tungsten.fclcore.download.DefaultDependencyManager;
import com.tungsten.fclcore.game.DefaultGameRepository;
import com.tungsten.fclcore.mod.ModpackConfiguration;
import com.tungsten.fclcore.mod.ModpackUpdateTask;
import com.tungsten.fclcore.task.Task;
import com.tungsten.fclcore.util.DigestUtils;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import static org.junit.Assert.*;

public class ServerPackUpdateTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    @Test public void updatedManifestKeepsChangedRetiredFileAndUntrackedWorld() throws Exception {
        DefaultGameRepository repo = new DefaultGameRepository(temp.getRoot());
        Path root = Files.createDirectories(repo.getVersionRoot("demo").toPath());
        Files.write(root.resolve("demo.json"), "{\"id\":\"demo\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        Path changed = Files.write(root.resolve("settings.txt"), new byte[]{9});
        Path retire = Files.write(root.resolve("retired.txt"), new byte[]{1});
        Path world = Files.write(root.resolve("world.dat"), new byte[]{7});
        String oldHash = DigestUtils.digestToString("SHA-1", retire);
        List<ModpackConfiguration.FileInformation> files = List.of(
                new ModpackConfiguration.FileInformation("settings.txt", oldHash),
                new ModpackConfiguration.FileInformation("retired.txt", oldHash));
        ServerModpackManifest previous = manifest("1", files);
        ServerModpackManifest next = manifest("2", List.of());
        ServerModpackCompletionTask apply = ServerModpackCompletionTask.fromDownloadedManifest(
                new DefaultDependencyManager(repo, null, null), "demo",
                new ModpackConfiguration<>(previous, "Server", "Pack", "1", files), next);
        assertTrue(new ModpackUpdateTask(repo, "demo", apply).executor().test());
        assertArrayEquals(new byte[]{9}, Files.readAllBytes(changed));
        assertArrayEquals(new byte[]{7}, Files.readAllBytes(world));
        assertFalse(Files.exists(retire));
        String updated = new String(Files.readAllBytes(repo.getModpackConfiguration("demo").toPath()),
                java.nio.charset.StandardCharsets.UTF_8);
        assertEquals("2", com.tungsten.fclcore.util.gson.JsonUtils.GSON.fromJson(updated,
                com.google.gson.JsonObject.class).get("version").getAsString());
        try (var backups = Files.list(temp.getRoot().toPath().resolve("backup"))) {
            assertArrayEquals(new byte[]{1}, Files.readAllBytes(backups.filter(java.nio.file.Files::isDirectory).findFirst().orElseThrow().resolve("retired.txt")));
        }
    }

    @Test public void unsuccessfulDependenciesDoNotCommitNewManifestOrRemoveOldFiles() throws Exception {
        DefaultGameRepository repo = new DefaultGameRepository(temp.getRoot());
        Path root = Files.createDirectories(repo.getVersionRoot("demo").toPath());
        Files.write(root.resolve("demo.json"), "{\"id\":\"demo\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        Path previousConfig = Files.write(repo.getModpackConfiguration("demo").toPath(), new byte[]{4});
        Path tracked = Files.write(root.resolve("previous.dat"), new byte[]{5});
        var entries = List.of(new ModpackConfiguration.FileInformation("previous.dat", DigestUtils.digestToString("SHA-1", tracked)));
        var old = new ModpackConfiguration<>(manifest("1", entries), "Server", "Pack", "1", entries);
        var manager = new DefaultDependencyManager(repo, null, null);
        var update = ServerModpackCompletionTask.fromDownloadedManifest(manager, "demo", old, manifest("2", List.of()));
        update.getDependencies().add(Task.runAsync(() -> { throw new IOException("injected local failure"); }));
        assertFalse(update.executor().test());
        assertArrayEquals(new byte[]{4}, Files.readAllBytes(previousConfig));
        assertArrayEquals(new byte[]{5}, Files.readAllBytes(tracked));
    }

    @Test public void failedBackupLeavesOriginalInstanceAndSkipsUpdate() throws Exception {
        DefaultGameRepository repo = new DefaultGameRepository(temp.getRoot());
        Path root = Files.createDirectories(repo.getVersionRoot("demo").toPath());
        Files.write(root.resolve("demo.json"), "{\"id\":\"demo\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        Path world = Files.write(root.resolve("world.dat"), new byte[]{7});
        Files.createFile(temp.getRoot().toPath().resolve("backup"));
        var update = new ModpackUpdateTask(repo, "demo", Task.runAsync(() -> Files.delete(world)));
        assertFalse(update.executor().test());
        assertArrayEquals(new byte[]{7}, Files.readAllBytes(world));
    }

    private static ServerModpackManifest manifest(String version, List<ModpackConfiguration.FileInformation> entries) {
        return new ServerModpackManifest("Pack", "", version, "", "https://example.invalid", entries, List.of());
    }

    @Test public void failedUpdateRestoresOnlyTheSelectedInstance() throws Exception {
        DefaultGameRepository repo = new DefaultGameRepository(temp.getRoot());
        repo.refreshVersions();
        Path root = Files.createDirectories(repo.getVersionRoot("demo").toPath());
        Files.write(root.resolve("demo.json"), "{\"id\":\"demo\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        Path world = Files.write(root.resolve("world.dat"), new byte[]{4});
        Path other = Files.createDirectories(repo.getVersionRoot("other").toPath()).resolve("world.dat");
        Files.write(other, new byte[]{9});
        var update = new ModpackUpdateTask(repo, "demo", Task.runAsync(() -> {
            Files.write(world, new byte[]{7});
            Files.createFile(root.resolve("partial"));
            throw new IOException("interrupted update");
        }));
        assertFalse(update.executor().test());
        assertArrayEquals(new byte[]{4}, Files.readAllBytes(world));
        assertFalse(Files.exists(root.resolve("partial")));
        assertArrayEquals(new byte[]{9}, Files.readAllBytes(other));
    }

    @Test public void overlappingUpdatesCannotMutateTheSameInstance() throws Exception {
        DefaultGameRepository repo = new DefaultGameRepository(temp.getRoot());
        Path root = Files.createDirectories(repo.getVersionRoot("demo").toPath());
        Files.write(root.resolve("demo.json"), "{\"id\":\"demo\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var started = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        var first = new ModpackUpdateTask(repo, "demo", Task.runAsync(() -> {
            started.countDown();
            if (!release.await(10, java.util.concurrent.TimeUnit.SECONDS)) throw new IOException("timeout");
        }));
        var second = new ModpackUpdateTask(repo, "demo", Task.runAsync(() -> Files.createFile(root.resolve("conflict"))));
        var executor = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            var finished = executor.submit(() -> first.executor().test());
            assertTrue(started.await(10, java.util.concurrent.TimeUnit.SECONDS));
            assertFalse(second.executor().test());
            assertFalse(Files.exists(root.resolve("conflict")));
            release.countDown();
            assertTrue(finished.get(10, java.util.concurrent.TimeUnit.SECONDS));
            assertTrue(new ModpackUpdateTask(repo, "demo", Task.completed(null)).executor().test());
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }
}
