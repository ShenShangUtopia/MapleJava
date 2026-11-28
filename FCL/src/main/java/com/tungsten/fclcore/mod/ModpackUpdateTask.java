/*
 * Hello Minecraft! Launcher
 * Copyright (C) 2020  huangyuhui <huanghongxun2008@126.com> and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package com.tungsten.fclcore.mod;

import com.tungsten.fclcore.game.DefaultGameRepository;
import com.tungsten.fclcore.task.Task;
import com.tungsten.fclcore.util.io.FileUtils;
import com.maplecraft.BackupStore;
import com.maplecraft.InstanceBackups;
import com.google.gson.JsonParser;
import com.tungsten.fclcore.task.Schedulers;
import com.tungsten.fclcore.util.Logging;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class ModpackUpdateTask extends Task<Void> {

    private final DefaultGameRepository repository;
    private final String id;
    private final Task<?> updateTask;
    private static final Set<Path> UPDATING = ConcurrentHashMap.newKeySet();
    private Path claimedRoot;
    private Path backupFolder;
    private boolean backupComplete;
    private BackupStore store;
    private BackupStore.Lease lease;
    private boolean committed;
    private volatile java.util.concurrent.CompletableFuture<Void> maintenance = java.util.concurrent.CompletableFuture.completedFuture(null);

    public java.util.concurrent.CompletableFuture<Void> getBackupMaintenance() { return maintenance; }

    /** 有更新正在进行时，backup/ 里可能有尚未写完的备份。 */
    public static boolean isAnyUpdateRunning() {
        return !UPDATING.isEmpty();
    }

    public ModpackUpdateTask(DefaultGameRepository repository, String id, Task<?> updateTask) {
        this.repository = repository;
        this.id = id;
        this.updateTask = updateTask;

        onDone().register(event -> {
            if (claimedRoot != null) UPDATING.remove(claimedRoot);
            if (lease != null) {
                try { lease.close(); } catch (IOException e) { Logging.LOG.log(java.util.logging.Level.WARNING, "Backup lease release failed", e); }
                lease = null;
                try {
                    if (committed && !event.isFailed() && store.hasMaintenanceWork()) maintenance = java.util.concurrent.CompletableFuture.runAsync(() -> {
                        try { store.afterSuccessfulUpdate(); }
                        catch (IOException | RuntimeException e) { Logging.LOG.log(java.util.logging.Level.WARNING, "Backup maintenance deferred; update remains successful", e); }
                    }, Schedulers.io());
                } catch (RuntimeException e) { Logging.LOG.log(java.util.logging.Level.WARNING, "Backup maintenance was not scheduled; update remains successful", e); }
            }
        });
    }

    @Override
    public Collection<Task<?>> getDependencies() {
        return Collections.singleton(updateTask);
    }

    @Override
    public void execute() throws Exception {
        if (!InstanceBackups.isValidId(id)) throw new IOException("Invalid instance id");
        store = new BackupStore(repository.getBaseDirectory().toPath());
        lease = store.acquire();
        Path root = repository.getVersionRoot(id).toPath().toRealPath();
        if (!Files.isDirectory(repository.getVersionRoot(id).toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)
                || !root.getParent().equals(repository.getBaseDirectory().toPath().toRealPath().resolve("versions")))
            throw new IOException("Instance is outside this library");
        BackupStore.checkTree(root);
        if (!UPDATING.add(root)) throw new IOException("An update is already running for " + id);
        claimedRoot = root;
        Path backup = repository.getBaseDirectory().toPath().resolve("backup");
        Files.createDirectories(backup);
        backupFolder = Files.createTempDirectory(backup, id + "-");
        store.begin(backupFolder, id);
        FileUtils.copyDirectory(root, backupFolder);
        String sourceVersion = "";
        Path config = repository.getModpackConfiguration(id).toPath();
        if (Files.isRegularFile(config)) {
            try { sourceVersion = JsonParser.parseString(FileUtils.readText(config.toFile())).getAsJsonObject().get("version").getAsString(); }
            catch (RuntimeException ignored) { }
        }
        store.complete(backupFolder, id, sourceVersion);
        backupComplete = true;
    }

    @Override
    public boolean doPostExecute() {
        return true;
    }

    @Override
    public void postExecute() throws Exception {
        if (backupComplete && !isDependenciesSucceeded()) {
            // Restore backup
            if (!repository.removeVersionFromDisk(id))
                throw new IOException("Unable to restore " + id + ". Backup: " + backupFolder);

            FileUtils.copyDirectory(backupFolder, repository.getVersionRoot(id).toPath());
            Files.deleteIfExists(repository.getVersionRoot(id).toPath().resolve(BackupStore.COMPLETE));

            repository.refreshVersionsAsync().start();
        }
        committed = backupComplete && isDependenciesSucceeded();
    }
}
