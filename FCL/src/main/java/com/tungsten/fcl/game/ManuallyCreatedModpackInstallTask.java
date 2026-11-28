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
package com.tungsten.fcl.game;

import android.os.Environment;

import com.tungsten.fcl.setting.Profile;
import com.tungsten.fclcore.task.Task;
import com.tungsten.fclcore.util.io.CompressingUtils;
import com.tungsten.fclcore.util.io.FileUtils;
import com.tungsten.fclcore.util.io.Unzipper;

import java.io.InterruptedIOException;
import java.nio.charset.Charset;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

public class ManuallyCreatedModpackInstallTask extends Task<Path> {

    private final Profile profile;
    private final Path zipFile;
    private final Charset charset;
    private final String name;

    public ManuallyCreatedModpackInstallTask(Profile profile, Path zipFile, Charset charset, String name) {
        this.profile = profile;
        this.zipFile = zipFile;
        this.charset = charset;
        this.name = name;
    }

    @Override
    public void execute() throws Exception {
        Path dest = Paths.get(Environment.getExternalStorageDirectory().getAbsolutePath() + "/FCL").resolve(name);
        try {
            installArchive(zipFile, dest, charset, this::isCancelled);
        } catch (InterruptedIOException failure) {
            if (isCancelled()) throw new CancellationException(failure.getMessage());
            throw failure;
        }
        setResult(dest);
    }

    static void installArchive(Path archive, Path destination, Charset charset, BooleanSupplier cancelled) throws Exception {
        checkCancelled(cancelled);
        if (Files.exists(destination, LinkOption.NOFOLLOW_LINKS)) {
            throw new FileAlreadyExistsException(destination.toString());
        }
        Path parent = Files.createDirectories(destination.toAbsolutePath().getParent());
        Path staging = Files.createTempDirectory(parent, ".maple-install-");
        try {
            String fileName = archive.getFileName().toString().toLowerCase(Locale.ROOT);
            Path game = staging;
            if (fileName.endsWith(".7z")) {
                CompressingUtils.extract7z(archive.toFile(), staging.toFile());
                game = ModpackHelper.findMinecraftDirectoryInManuallyCreatedModpack(archive.toString(), staging);
            } else if (fileName.endsWith(".rar")) {
                CompressingUtils.extractRar(archive.toFile(), staging.toFile());
            } else {
                String subdirectory;
                try (FileSystem fs = CompressingUtils.readonly(archive).setEncoding(charset).build()) {
                    subdirectory = ModpackHelper.findMinecraftDirectoryInManuallyCreatedModpack(archive.toString(), fs).toString();
                }
                new Unzipper(archive, staging)
                        .setSubDirectory(subdirectory)
                        .setEncoding(charset)
                        .setCancellationCheck(cancelled)
                        .unzip();
            }
            checkCancelled(cancelled);
            Files.move(game, destination);
        } finally {
            FileUtils.deleteDirectoryQuietly(staging.toFile());
        }
    }

    private static void checkCancelled(BooleanSupplier cancelled) throws InterruptedIOException {
        if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted())
            throw new InterruptedIOException("安装整合包已取消");
    }
}
