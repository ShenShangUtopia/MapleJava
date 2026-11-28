package com.maplecraft;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.LongSupplier;

/**
 * 整合包更新前留下的实例备份（游戏库 backup/&lt;id&gt;-&lt;数字&gt;）。
 * 只做三件事：列出、恢复为新副本、删除；恢复永远不覆盖已有实例。
 */
public final class InstanceBackups {
    private InstanceBackups() {}

    /** 恢复所需空间之外再留的余量，避免把存储写满。 */
    static final long SPACE_MARGIN = 16L * 1024 * 1024;

    public static final class Entry {
        public final Path folder;
        public final String sourceId;
        public final long modifiedMillis;
        public final long sizeBytes;
        public final int fileCount;
        public final boolean managed;

        Entry(Path folder, String sourceId, long modifiedMillis, long sizeBytes, int fileCount) {
            this(folder, sourceId, modifiedMillis, sizeBytes, fileCount, false);
        }

        Entry(Path folder, String sourceId, long modifiedMillis, long sizeBytes, int fileCount, boolean managed) {
            this.folder = folder;
            this.sourceId = sourceId;
            this.modifiedMillis = modifiedMillis;
            this.sizeBytes = sizeBytes;
            this.fileCount = fileCount;
            this.managed = managed;
        }
    }

    public static final class InsufficientSpaceException extends IOException {
        public final long required;
        public final long available;

        InsufficientSpaceException(long required, long available) {
            super("Not enough space: need " + required + " bytes, have " + available);
            this.required = required;
            this.available = available;
        }
    }

    /** 每复制完一个文件回调一次；抛出异常即中止恢复（取消或测试中断）。 */
    public interface Progress {
        void copied(long bytesDone, long bytesTotal) throws IOException;
    }

    public static Path backupRoot(Path gameBase) {
        return gameBase.resolve("backup");
    }

    /** 列出属于 id 的备份，新的在前。名字是 id-数字，且根目录里要有 id.json，避免 foo 与 foo-bar 混淆。 */
    public static List<Entry> list(Path backupRoot, String id) throws IOException {
        if (!isValidId(id) || !Files.exists(backupRoot, LinkOption.NOFOLLOW_LINKS)) return new ArrayList<>();
        return storeForRoot(backupRoot).list(id);
    }

    private static BackupStore storeForRoot(Path root) throws IOException {
        if (!"backup".equals(root.getFileName().toString())) throw new IOException("Not a backup root");
        return new BackupStore(root.toAbsolutePath().getParent());
    }

    /** 建议的新实例名：id-恢复，重名时加序号。 */
    public static String suggestName(Path versionsDir, String id) {
        String base = id + "-恢复";
        if (!Files.exists(versionsDir.resolve(base))) return base;
        for (int i = 2; ; i++) {
            String candidate = base + i;
            if (!Files.exists(versionsDir.resolve(candidate))) return candidate;
        }
    }

    public static Path restoreAsCopy(Entry backup, Path versionsDir, String newId) throws IOException {
        return restoreAsCopy(backup, versionsDir, newId, () -> (Files.isDirectory(versionsDir, LinkOption.NOFOLLOW_LINKS)
                ? versionsDir : versionsDir.toAbsolutePath().getParent()).toFile().getUsableSpace(), null);
    }

    /**
     * 先复制到 versions/.restore-* 临时目录，改好 json/jar 名和 id 字段后再一次性改名发布。
     * 任何一步失败（含空间不足、中途取消）都会删掉临时目录，已有实例和备份本身保持不变。
     */
    public static Path restoreAsCopy(Entry backup, Path versionsDir, String newId,
                                     LongSupplier usableSpace, Progress progress) throws IOException {
        return restoreAsCopy(backup, versionsDir, newId, usableSpace, progress, InstanceBackups::deleteTree);
    }

    interface Cleanup { void delete(Path path) throws IOException; }

    static Path restoreAsCopy(Entry backup, Path versionsDir, String newId,
                             LongSupplier usableSpace, Progress progress, Cleanup cleanup) throws IOException {
        BackupStore store = storeForRoot(backup.folder.getParent());
        try (BackupStore.Lease ignored = store.acquire()) {
            store.requireRestorable(backup);
            store.prepareVersions(versionsDir);
            return restoreLocked(backup, versionsDir, newId, usableSpace, progress, cleanup);
        }
    }

    private static Path restoreLocked(Entry backup, Path versionsDir, String newId,
                                      LongSupplier usableSpace, Progress progress, Cleanup cleanup) throws IOException {
        if (!isValidId(newId)) throw new IOException("Invalid instance name: " + newId);
        Path target = versionsDir.resolve(newId);
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Instance already exists: " + newId);
        if (!Files.isRegularFile(backup.folder.resolve(backup.sourceId + ".json")))
            throw new IOException("Backup is missing " + backup.sourceId + ".json");

        long[] stats = measure(backup.folder);
        long required = stats[0] + SPACE_MARGIN;
        long available = usableSpace.getAsLong();
        if (available < required) throw new InsufficientSpaceException(required, available);

        Files.createDirectories(versionsDir);
        Path staging = Files.createTempDirectory(versionsDir, ".restore-");
        boolean published = false;
        Throwable failure = null;
        try {
            copyTree(backup.folder, staging, stats[0], progress);
            renameEntry(staging, backup.sourceId + ".jar", newId + ".jar");
            Path json = renameEntry(staging, backup.sourceId + ".json", newId + ".json");
            rewriteId(json, newId);
            if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Instance already exists: " + newId);
            try {
                Files.move(staging, target, StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                Files.move(staging, target);
            }
            published = true;
            return target;
        } catch (IOException | RuntimeException | Error original) {
            failure = original;
            throw original;
        } finally {
            if (!published) {
                try { cleanup.delete(staging); }
                catch (IOException | RuntimeException cleanupError) {
                    if (failure != null) failure.addSuppressed(cleanupError);
                    else throw cleanupError;
                }
            }
        }
    }

    public static void delete(Entry backup) throws IOException {
        storeForRoot(backup.folder.getParent()).trash(backup);
    }

    public static boolean isValidId(String id) {
        if (id == null) return false;
        String trimmed = id.trim();
        if (trimmed.isEmpty() || !trimmed.equals(id) || id.startsWith(".")) return false;
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            if (c < 0x20 || "/\\:*?\"<>|".indexOf(c) >= 0) return false;
        }
        return true;
    }

    private static boolean isDigits(String s) {
        if (s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++) if (!Character.isDigit(s.charAt(i))) return false;
        return true;
    }

    private static Path renameEntry(Path dir, String from, String to) throws IOException {
        Path src = dir.resolve(from), dst = dir.resolve(to);
        if (!Files.exists(src)) return dst;
        if (!from.equals(to)) Files.move(src, dst);
        return dst;
    }

    private static void rewriteId(Path json, String newId) throws IOException {
        if (!Files.isRegularFile(json)) throw new IOException("Missing version json");
        JsonObject root;
        try {
            root = JsonParser.parseString(new String(Files.readAllBytes(json), StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (RuntimeException e) {
            throw new IOException("Backup version json is malformed", e);
        }
        root.addProperty("id", newId);
        Gson gson = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
        Files.write(json, gson.toJson(root).getBytes(StandardCharsets.UTF_8));
    }

    /** [总字节, 文件数]；不跟随符号链接。 */
    static long[] measure(Path root) throws IOException {
        long[] stats = new long[2];
        Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
            @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                if (isControlFile(root, file)) return FileVisitResult.CONTINUE;
                if (attrs.isRegularFile()) { stats[0] += attrs.size(); stats[1]++; }
                return FileVisitResult.CONTINUE;
            }
        });
        return stats;
    }

    private static void copyTree(Path from, Path to, long total, Progress progress) throws IOException {
        long[] done = new long[1];
        Files.walkFileTree(from, new SimpleFileVisitor<Path>() {
            @Override public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                Files.createDirectories(to.resolve(from.relativize(dir).toString()));
                return FileVisitResult.CONTINUE;
            }

            @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Restore cancelled");
                if (isControlFile(from, file)) return FileVisitResult.CONTINUE;
                if (!attrs.isRegularFile()) return FileVisitResult.CONTINUE;
                Files.copy(file, to.resolve(from.relativize(file).toString()), StandardCopyOption.COPY_ATTRIBUTES);
                done[0] += attrs.size();
                if (progress != null) progress.copied(done[0], total);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static boolean isControlFile(Path root, Path file) {
        return root.equals(file.getParent()) && (file.getFileName().toString().equals(BackupStore.COMPLETE)
                || file.getFileName().toString().equals(BackupStore.INCOMPLETE));
    }

    static void deleteTree(Path root) throws IOException {
        if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) return;
        Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
            @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                if (exc != null) throw exc;
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
