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
package com.tungsten.fclcore.game;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import com.github.steveice10.opennbt.NBTIO;
import com.github.steveice10.opennbt.tag.builtin.CompoundTag;
import com.github.steveice10.opennbt.tag.builtin.IntArrayTag;
import com.github.steveice10.opennbt.tag.builtin.ByteTag;
import com.github.steveice10.opennbt.tag.builtin.LongTag;
import com.github.steveice10.opennbt.tag.builtin.StringTag;
import com.github.steveice10.opennbt.tag.builtin.Tag;
import com.tungsten.fclcore.util.Logging;
import com.tungsten.fclcore.util.io.CompressingUtils;
import com.tungsten.fclcore.util.io.FileUtils;
import com.tungsten.fclcore.util.io.IOUtils;
import com.tungsten.fclcore.util.io.Unzipper;
import com.tungsten.fclcore.util.io.Zipper;
import com.tungsten.fclcore.util.versioning.GameVersionNumber;
import net.jpountz.lz4.LZ4BlockInputStream;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.io.PushbackInputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.logging.Level;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import static com.tungsten.fclcore.util.Logging.LOG;

public final class World {

    private static final byte[] LZ4_BLOCK_MAGIC = "LZ4Block".getBytes(StandardCharsets.US_ASCII);
    private static final Object EXPORT_PUBLICATION = new Object();

    private final Path file;
    private String fileName;
    private Bitmap icon;

    private CompoundTag levelData;
    private CompoundTag dataTag;
    private Path levelDataPath;

    private CompoundTag worldGenSettingsDataBackingTag; // Use for writing back to the file
    private CompoundTag normalizedWorldGenSettingsData; // Use for reading/modification
    private Path worldGenSettingsDataPath;

    private CompoundTag playerData; // Use for both reading/modification and writing back to the file
    private Path playerDataPath;

    public World(Path file) throws IOException {
        this.file = file;

        if (Files.isDirectory(file)) {
            fileName = FileUtils.getName(this.file);
            Path levelDatPath = this.file.resolve("level.dat");
            if (!Files.exists(levelDatPath)) { // version 20w14infinite
                levelDatPath = this.file.resolve("special_level.dat");
            }
            if (!Files.exists(levelDatPath)) {
                throw new IOException("Not a valid world directory since level.dat or special_level.dat cannot be found.");
            }
            this.levelDataPath = levelDatPath;
            loadAndCheckWorldData();

            Path iconFile = this.file.resolve("icon.png");
            if (Files.isRegularFile(iconFile)) {
                try (InputStream inputStream = Files.newInputStream(iconFile)) {
                    BitmapFactory.Options options = new BitmapFactory.Options();
                    options.inScaled = false;
                    icon = BitmapFactory.decodeStream(inputStream, null, options);
                } catch (Exception e) {
                    LOG.warning("Failed to load world icon");
                }
            }
        } else if (Files.isRegularFile(file))
            try (FileSystem fs = CompressingUtils.readonly(this.file).setAutoDetectEncoding(true).build()) {
                Path root = archiveWorldRoot(fs);
                fileName = FileUtils.getName(root.getParent() == null ? file : root);

                Path levelDat = root.resolve("level.dat");
                if (!Files.exists(levelDat)) { //version 20w14infinite
                    levelDat = root.resolve("special_level.dat");
                }
                if (!Files.exists(levelDat)) {
                    throw new IOException("Not a valid world zip file since level.dat or special_level.dat cannot be found.");
                }
                loadAndCheckLevelData(levelDat);

                Path iconFile = root.resolve("icon.png");
                if (Files.isRegularFile(iconFile)) {
                    try (InputStream inputStream = Files.newInputStream(iconFile)) {
                        BitmapFactory.Options options = new BitmapFactory.Options();
                        options.inScaled = false;
                        icon = BitmapFactory.decodeStream(inputStream, null, options);
                    } catch (Exception e) {
                        LOG.warning("Failed to load world icon");
                    }
                }
            }
        else
            throw new IOException("Path " + file + " cannot be recognized as a Minecraft world");
    }

    public Path getFile() {
        return file;
    }

    public String getFileName() {
        return fileName;
    }

    public String getWorldName() {
        if (levelData.get("Data") instanceof CompoundTag data
                && data.get("LevelName") instanceof StringTag levelNameTag)
            return levelNameTag.getValue();
        else
            return "";
    }

    public void setWorldName(String worldName) throws IOException {
        if (levelData.get("Data") instanceof CompoundTag data && data.get("LevelName") instanceof StringTag levelNameTag) {
            levelNameTag.setValue(worldName);
            writeLevelData();
        }
    }

    public Path getSessionLockFile() {
        return file.resolve("session.lock");
    }

    public CompoundTag getLevelData() {
        return levelData;
    }

    public @Nullable CompoundTag getNormalizedWorldGenSettingsData() {
        return normalizedWorldGenSettingsData;
    }

    public @Nullable CompoundTag getPlayerData() {
        return playerData;
    }

    public long getLastPlayed() {
        if (dataTag.get("LastPlayed") instanceof LongTag lastPlayedTag) {
            return lastPlayedTag.getValue();
        } else {
            return 0L;
        }
    }

    public @Nullable GameVersionNumber getGameVersion() {
        if (levelData.get("Data") instanceof CompoundTag data &&
                data.get("Version") instanceof CompoundTag versionTag &&
                versionTag.get("Name") instanceof StringTag nameTag) {
            return GameVersionNumber.asGameVersion(nameTag.getValue());
        }
        return null;
    }

    public @Nullable Long getSeed() {
        // Valid after 1.16(20w20a)
        if (normalizedWorldGenSettingsData != null
                && normalizedWorldGenSettingsData.get("seed") instanceof LongTag seedTag) {
            return seedTag.getValue();
        }
        // Valid before 1.16(20w20a)
        if (dataTag.get("RandomSeed") instanceof LongTag seedTag) {
            return seedTag.getValue();
        }
        return null;
    }

    public boolean isLargeBiomes() {
        // Valid before 1.16(20w20a)
        if (dataTag.get("generatorName") instanceof StringTag generatorNameTag) {
            return "largeBiomes".equals(generatorNameTag.getValue());
        } else if (normalizedWorldGenSettingsData != null
                && normalizedWorldGenSettingsData.get("dimensions") instanceof CompoundTag dimensionsTag) {
            // Unified handling of logic after version 1.16
            if (dimensionsTag.get("minecraft:overworld") instanceof CompoundTag overworldTag
                    && overworldTag.get("generator") instanceof CompoundTag generatorTag) {
                // Valid between 1.16(20w20a) and 1.18(21w37a)
                if (generatorTag.get("biome_source") instanceof CompoundTag biomeSourceTag
                        && biomeSourceTag.get("large_biomes") instanceof ByteTag largeBiomesTag) {
                    return largeBiomesTag.getValue() == (byte) 1;
                } else if (generatorTag.get("settings") instanceof StringTag settingsTag) {
                    // Valid after 1.18(21w37a)
                    return "minecraft:large_biomes".equals(settingsTag.getValue());
                }
            }
        }
        return false;
    }

    public Bitmap getIcon() {
        return icon;
    }

    public boolean isLocked() {
        return isLocked(getSessionLockFile());
    }

    public boolean supportDataPacks() {
        return getGameVersion() != null && getGameVersion().isAtLeast("1.13", "17w43a");
    }

    public boolean supportQuickPlay() {
        return getGameVersion() != null && getGameVersion().isAtLeast("1.20", "23w14a");
    }

    public static boolean supportQuickPlay(GameVersionNumber gameVersionNumber) {
        return gameVersionNumber != null && gameVersionNumber.isAtLeast("1.20", "23w14a");
    }

    private void loadAndCheckWorldData() throws IOException {
        loadAndCheckLevelData(levelDataPath);
        loadOtherData();
    }

    private void loadAndCheckLevelData(Path levelDat) throws IOException {
        this.levelData = readNBTFile(levelDat);
        if (!(levelData.get("Data") instanceof CompoundTag data))
            throw new IOException("level.dat missing Data");

        if (!(data.get("LevelName") instanceof StringTag))
            throw new IOException("level.dat missing LevelName");

        if (!(data.get("LastPlayed") instanceof LongTag))
            throw new IOException("level.dat missing LastPlayed");
        this.dataTag = data;
    }

    private void loadOtherData() throws IOException {
        if (!(levelData.get("Data") instanceof CompoundTag data)) return;

        Path worldGenSettingsDatPath = file.resolve("data/minecraft/world_gen_settings.dat");
        if (data.get("WorldGenSettings") instanceof CompoundTag worldGenSettingsTag) {
            setWorldGenSettingsData(null, worldGenSettingsTag, worldGenSettingsTag);
        } else if (Files.isRegularFile(worldGenSettingsDatPath)) {
            CompoundTag raw = readNBTFile(worldGenSettingsDatPath);
            if (raw.get("data") instanceof CompoundTag compoundTag) {
                setWorldGenSettingsData(worldGenSettingsDatPath, raw, compoundTag);
            } else {
                setWorldGenSettingsData(null, null, null);
            }
        } else {
            setWorldGenSettingsData(null, null, null);
        }

        if (data.get("Player") instanceof CompoundTag playerTag) {
            setPlayerData(null, playerTag);
        } else if (data.get("singleplayer_uuid") instanceof IntArrayTag uuidTag && uuidTag.getValue().length == 4) {
            int[] uuidValue = uuidTag.getValue();
            UUID playerUUID = new UUID(
                    ((long) uuidValue[0] << 32) | (uuidValue[1] & 0xFFFFFFFFL),
                    ((long) uuidValue[2] << 32) | (uuidValue[3] & 0xFFFFFFFFL));
            Path playerDatPath = file.resolve("players/data/" + playerUUID + ".dat");
            if (Files.exists(playerDatPath)) {
                setPlayerData(playerDatPath, readNBTFile(playerDatPath));
            } else {
                setPlayerData(null, null);
            }
        } else {
            setPlayerData(null, null);
        }
    }

    private void setWorldGenSettingsData(Path worldGenSettingsDataPath, CompoundTag worldGenSettingsDataBackingTag, CompoundTag unifiedWorldGenSettingsData) {
        this.worldGenSettingsDataPath = worldGenSettingsDataPath;
        this.worldGenSettingsDataBackingTag = worldGenSettingsDataBackingTag;
        this.normalizedWorldGenSettingsData = unifiedWorldGenSettingsData;
    }

    private void setPlayerData(Path playerDataPath, CompoundTag playerData) {
        this.playerDataPath = playerDataPath;
        this.playerData = playerData;
    }

    public void reloadWorldData() throws IOException {
        loadAndCheckWorldData();
    }

    // The rename method is used to rename temporary world object during installation and copying,
    // so there is no need to modify the `file` field.
    public void rename(String newName) throws IOException {
        if (!Files.isDirectory(file))
            throw new IOException("Not a valid world directory");

        // Change the name recorded in level.dat
        dataTag.put(new StringTag("LevelName", newName));
        writeLevelData();

        // then change the folder's name
        Files.move(file, file.resolveSibling(newName));
    }

    /** 导入阶段：读取（统计大小）→ 解压/复制 → 校验 → 发布。 */
    public enum InstallStage { READING, EXTRACTING, CHECKING, PUBLISHING }

    public interface InstallProgress {
        /** done/total 为字节；READING/CHECKING/PUBLISHING 阶段 total 可能为 0。 */
        void update(InstallStage stage, long done, long total);
    }

    /** 存档所在磁盘空间不足；在写入任何文件前抛出。 */
    public static final class NotEnoughSpaceException extends IOException {
        public final long required, available;

        public NotEnoughSpaceException(long required, long available) {
            super("Not enough space for world import: need " + required + ", have " + available);
            this.required = required;
            this.available = available;
        }
    }

    /** 解压/复制之外预留的余量。 */
    static final long INSTALL_SPACE_MARGIN = 8L * 1024 * 1024;

    public void install(Path savesDir, String name) throws IOException {
        install(savesDir, name, () -> false, null, null);
    }

    public void install(Path savesDir, String name, BooleanSupplier cancelled, InstallProgress progress) throws IOException {
        install(savesDir, name, cancelled, progress, null);
    }

    /**
     * 先在 saves/.maple-import-world-* 里完整解压并校验，最后一次性改名发布。
     * 取消（含读取、解压、发布前）或失败时删除临时目录，已有世界和同名目标都不受影响，可原样重试。
     * usableSpace 为 null 时读取 savesDir 所在磁盘的可用空间（测试可注入）。
     */
    public void install(Path savesDir, String name, BooleanSupplier cancelled, InstallProgress progress,
                        java.util.function.LongSupplier usableSpace) throws IOException {
        if (cancelled == null) cancelled = () -> false;
        final BooleanSupplier stop = cancelled;
        InstallProgress report = progress != null ? progress : (stage, done, total) -> { };
        if (!isValidExportName(name))
            throw new IOException("Invalid world folder name", new InvalidPathException(String.valueOf(name), "Expected one folder name"));
        Path worldDir;
        try {
            worldDir = savesDir.resolve(name);
        } catch (InvalidPathException e) {
            throw new IOException(e);
        }

        if (Files.exists(worldDir, LinkOption.NOFOLLOW_LINKS))
            throw new FileAlreadyExistsException(worldDir.toString());
        if (Files.isDirectory(file) && savesDir.toFile().getCanonicalFile().toPath().startsWith(file.toRealPath()))
            throw new IOException("Select a destination outside the source world");

        // 读取：统计将写入的字节数，检查空间
        report.update(InstallStage.READING, 0, 0);
        checkInstallCancelled(stop);
        final boolean archive = Files.isRegularFile(file);
        String root = null;
        long total;
        if (archive) {
            try (FileSystem fs = CompressingUtils.readonly(file).setAutoDetectEncoding(true).build()) {
                Unzipper.countEntries(fs.getPath("/"), stop);
                Path rootPath = archiveWorldRoot(fs);
                root = rootPath.toString();
                total = treeSize(rootPath, stop);
            }
        } else if (Files.isDirectory(file)) {
            total = treeSize(file, stop);
        } else {
            throw new IOException("World source is unavailable");
        }
        Files.createDirectories(savesDir);
        long available = usableSpace != null ? usableSpace.getAsLong() : savesDir.toFile().getUsableSpace();
        long required = total + INSTALL_SPACE_MARGIN;
        if (available < required) throw new NotEnoughSpaceException(required, available);
        report.update(InstallStage.READING, total, total);

        Path staging = Files.createTempDirectory(savesDir, ".maple-import-world-");
        try {
            Path working = staging.resolve("world");
            long[] done = {0};
            long[] lastReport = {0};
            java.util.function.LongConsumer bytes = n -> {
                done[0] += n;
                // 每 1 MB 或结束时回报，避免刷爆界面
                if (done[0] - lastReport[0] >= (1 << 20) || done[0] >= total) {
                    lastReport[0] = done[0];
                    report.update(InstallStage.EXTRACTING, done[0], total);
                }
            };
            report.update(InstallStage.EXTRACTING, 0, total);
            if (archive) {
                new Unzipper(file, working).setSubDirectory(root).setCancellationCheck(stop).setByteProgress(bytes).unzip();
            } else {
                copyTreeCancellable(file, working, stop, bytes);
            }
            report.update(InstallStage.EXTRACTING, total, total);
            checkInstallCancelled(stop);

            report.update(InstallStage.CHECKING, 0, 0);
            World staged = new World(working);
            if (archive) staged.setWorldName(name);
            checkInstallCancelled(stop);

            report.update(InstallStage.PUBLISHING, 0, 0);
            synchronized (EXPORT_PUBLICATION) {
                checkInstallCancelled(stop);
                if (Files.exists(worldDir, LinkOption.NOFOLLOW_LINKS))
                    throw new FileAlreadyExistsException(worldDir.toString());
                Files.move(working, worldDir);
            }
            report.update(InstallStage.PUBLISHING, 1, 1);
        } finally {
            FileUtils.deleteDirectoryQuietly(staging.toFile());
        }
    }

    private static void checkInstallCancelled(BooleanSupplier cancelled) throws InterruptedIOException {
        if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted())
            throw new InterruptedIOException("World import was cancelled");
    }

    private static long treeSize(Path root, BooleanSupplier cancelled) throws IOException {
        long[] size = {0};
        Files.walkFileTree(root, new java.nio.file.SimpleFileVisitor<Path>() {
            @Override public java.nio.file.FileVisitResult visitFile(Path f, java.nio.file.attribute.BasicFileAttributes attrs) throws IOException {
                checkInstallCancelled(cancelled);
                if (attrs.isRegularFile()) size[0] += attrs.size();
                return java.nio.file.FileVisitResult.CONTINUE;
            }
        });
        return size[0];
    }

    private static void copyTreeCancellable(Path from, Path to, BooleanSupplier cancelled, java.util.function.LongConsumer bytes) throws IOException {
        byte[] buffer = new byte[64 * 1024];
        Files.walkFileTree(from, new java.nio.file.SimpleFileVisitor<Path>() {
            @Override public java.nio.file.FileVisitResult preVisitDirectory(Path dir, java.nio.file.attribute.BasicFileAttributes attrs) throws IOException {
                checkInstallCancelled(cancelled);
                Files.createDirectories(to.resolve(from.relativize(dir).toString()));
                return java.nio.file.FileVisitResult.CONTINUE;
            }

            @Override public java.nio.file.FileVisitResult visitFile(Path f, java.nio.file.attribute.BasicFileAttributes attrs) throws IOException {
                checkInstallCancelled(cancelled);
                if (!attrs.isRegularFile() || "session.lock".equals(f.getFileName().toString()))
                    return java.nio.file.FileVisitResult.CONTINUE;
                try (InputStream in = Files.newInputStream(f);
                     OutputStream out = Files.newOutputStream(to.resolve(from.relativize(f).toString()))) {
                    int n;
                    while ((n = in.read(buffer)) != -1) {
                        checkInstallCancelled(cancelled);
                        out.write(buffer, 0, n);
                        bytes.accept(n);
                    }
                }
                return java.nio.file.FileVisitResult.CONTINUE;
            }
        });
    }

    private static Path archiveWorldRoot(FileSystem fs) throws IOException {
        Path root = fs.getPath("/");
        if (hasWorldData(root)) return root;
        try (Stream<Path> stream = Files.list(root)) {
            List<Path> worlds = stream.filter(Files::isDirectory)
                    .filter(child -> !child.getFileName().toString().startsWith("."))
                    .filter(child -> !child.getFileName().toString().equals("__MACOSX"))
                    .filter(World::hasWorldData).limit(2).toList();
            if (worlds.size() == 1) return worlds.get(0);
        }
        throw new IOException("Not a single-world ZIP");
    }

    private static boolean hasWorldData(Path directory) {
        return Files.isRegularFile(directory.resolve("level.dat"))
                || Files.isRegularFile(directory.resolve("special_level.dat"));
    }

    public void export(Path zip, String worldName) throws IOException {
        export(zip, worldName, () -> false);
    }

    public void export(Path zip, String worldName, BooleanSupplier cancelled) throws IOException {
        if (!Files.isDirectory(file))
            throw new IOException("Not a valid world directory");
        if (!isValidExportName(worldName))
            throw new IOException("Invalid world name for ZIP export");

        Path destination = zip.toAbsolutePath().normalize();
        Path parent = destination.getParent();
        if (parent == null || parent.toRealPath().startsWith(file.toRealPath()))
            throw new IOException("Select a destination outside the world directory");
        if (Files.exists(destination, LinkOption.NOFOLLOW_LINKS))
            throw new FileAlreadyExistsException(destination.toString());
        checkExportInterrupted(cancelled);

        try (FileChannel channel = FileChannel.open(getSessionLockFile(), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             FileLock worldLock = tryExportLock(channel)) {
            Path temporary = Files.createTempFile(parent, ".maple-world-", ".part");
            try {
                try (Zipper zipper = new Zipper(temporary)) {
                    zipper.putDirectory(file, worldName, path -> !"session.lock".equals(path), cancelled);
                }
                synchronized (EXPORT_PUBLICATION) {
                    checkExportInterrupted(cancelled);
                    Files.move(temporary, destination);
                }
            } finally {
                Files.deleteIfExists(temporary);
            }
        }
    }

    public static boolean isValidExportName(String name) {
        return name != null && !name.trim().isEmpty() && !".".equals(name) && !"..".equals(name)
                && name.indexOf('/') < 0 && name.indexOf('\\') < 0
                && name.indexOf(':') < 0 && name.indexOf('\0') < 0;
    }

    private static FileLock tryExportLock(FileChannel channel) throws IOException {
        try {
            FileLock lock = channel.tryLock();
            if (lock != null) return lock;
        } catch (OverlappingFileLockException locked) {
            throw new WorldLockedException(locked);
        }
        throw new WorldLockedException();
    }

    private static void checkExportInterrupted(BooleanSupplier cancelled) throws InterruptedIOException {
        if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted())
            throw new InterruptedIOException("World export was cancelled");
    }

    public void delete() throws IOException {
        if (isLocked()) {
            throw new WorldLockedException("The world " + getFile() + " has been locked");
        }
        FileUtils.forceDelete(file.toFile());
    }

    public void copy(String newName) throws IOException {
        if (!Files.isDirectory(file) || !isValidExportName(newName))
            throw new IOException("Invalid world copy destination");
        Path destination = file.toAbsolutePath().resolveSibling(newName);
        if (Files.exists(destination, LinkOption.NOFOLLOW_LINKS))
            throw new FileAlreadyExistsException(destination.toString());

        try (FileChannel channel = FileChannel.open(getSessionLockFile(), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             FileLock ignored = tryExportLock(channel)) {
            Path staging = Files.createTempDirectory(destination.getParent(), ".maple-copy-");
            try {
                Path working = staging.resolve("world");
                FileUtils.copyDirectory(file, working, path -> !"session.lock".equals(path));
                new World(working).setWorldName(newName);
                synchronized (EXPORT_PUBLICATION) {
                    Files.move(working, destination);
                }
            } finally {
                FileUtils.deleteDirectoryQuietly(staging.toFile());
            }
        }
    }

    public FileChannel lock() throws WorldLockedException {
        Path lockFile = getSessionLockFile();
        FileChannel channel = null;
        try {
            channel = FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
            channel.write(ByteBuffer.wrap("\u2603".getBytes(StandardCharsets.UTF_8)));
            channel.force(true);
            FileLock fileLock = channel.tryLock();
            if (fileLock != null) {
                return channel;
            } else {
                IOUtils.closeQuietly(channel);
                throw new WorldLockedException("The world " + getFile() + " has been locked");
            }
        } catch (IOException e) {
            IOUtils.closeQuietly(channel);
            throw new WorldLockedException(e);
        }
    }

    public void writeWorldData() throws IOException {
        if (!Files.isDirectory(file)) throw new IOException("Not a valid world directory");

        writeLevelData();

        if (worldGenSettingsDataPath != null && worldGenSettingsDataBackingTag != null) {
            writeTag(worldGenSettingsDataBackingTag, worldGenSettingsDataPath);
        }

        if (playerDataPath != null && playerData != null) {
            writeTag(playerData, playerDataPath);
        }
    }

    public void writeLevelData() throws IOException {
        writeTag(levelData, levelDataPath);
    }

    private void writeTag(CompoundTag nbt, Path path) throws IOException {
        if (!Files.isDirectory(file)) throw new IOException("Not a valid world directory");
        FileUtils.saveSafely(path, os -> {
            try (OutputStream gos = new GZIPOutputStream(os)) {
                NBTIO.writeTag(gos, nbt);
            }
        });
    }

    /**
     * 按文件头识别 NBT 容器的压缩方式并包装为解压后的流，支持 GZip、LZ4 Block 与未压缩格式
     */
    private static InputStream openNBTInputStream(InputStream is) throws IOException {
        PushbackInputStream pis = new PushbackInputStream(is, 8);
        byte[] header = new byte[8];
        int n = 0;
        while (n < header.length) {
            int count = pis.read(header, n, header.length - n);
            if (count < 0) break;
            n += count;
        }
        pis.unread(header, 0, n);
        if (n >= 2 && (header[0] & 0xff) == 0x1f && (header[1] & 0xff) == 0x8b) {
            return new GZIPInputStream(pis);
        }
        if (n >= 8 && Arrays.equals(header, 0, 8, LZ4_BLOCK_MAGIC, 0, 8)) {
            return new LZ4BlockInputStream(pis);
        }
        return pis;
    }

    private static CompoundTag readNBTFile(Path path) throws IOException {
        try (InputStream is = openNBTInputStream(Files.newInputStream(path))) {
            Tag tag = NBTIO.readTag(is);
            if (tag instanceof CompoundTag compoundTag)
                return compoundTag;
            throw new IOException("NBT file malformed");
        }
    }

    private static boolean isLocked(Path sessionLockFile) {
        try (FileChannel fileChannel = FileChannel.open(sessionLockFile, StandardOpenOption.WRITE)) {
            return fileChannel.tryLock() == null;
        } catch (AccessDeniedException | OverlappingFileLockException accessDeniedException) {
            return true;
        } catch (NoSuchFileException noSuchFileException) {
            return false;
        } catch (IOException e) {
            LOG.log(Level.WARNING, "Failed to open the lock file " + sessionLockFile, e);
            return false;
        }
    }

    public static List<World> getWorlds(Path savesDir) {
        if (Files.exists(savesDir)) {
            try (Stream<Path> stream = Files.list(savesDir)) {
                return stream
                        .filter(Files::isDirectory)
                        .flatMap(world -> {
                            try {
                                return Stream.of(new World(world.toAbsolutePath().normalize()));
                            } catch (IOException e) {
                                LOG.warning("Failed to read world " + world);
                                return Stream.empty();
                            }
                        })
                        .toList();
            } catch (IOException e) {
                LOG.log(Level.WARNING, "Failed to read saves", e);
            }
        }
        return List.of();
    }
}
