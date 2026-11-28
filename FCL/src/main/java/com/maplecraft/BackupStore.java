package com.maplecraft;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;
import java.util.logging.Level;
import java.util.logging.Logger;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Library-scoped backup transactions. No recursive operation follows a symbolic link. */
public final class BackupStore {
    public static final String COMPLETE = ".maple-backup.json", INCOMPLETE = ".maple-incomplete";
    public static final String RECENT = ".maple-recently-deleted", PURGING = ".maple-purging";
    static final String POLICY = ".maple-backup-policy.json", RECORD = "record.json";
    public static final long DAY = 86_400_000L, MIN_AGE = 30 * DAY, TRASH_AGE = 7 * DAY;
    private static final Set<Path> BUSY = ConcurrentHashMap.newKeySet();
    private static final Logger LOG = Logger.getLogger(BackupStore.class.getName());
    private final Path base, root;
    private final LongSupplier clock;
    private final FileOps ops;

    /** Injectable filesystem operations exercise actual transaction boundaries in fault/device tests. */
    public static class FileOps {
        public void move(Path from, Path to, boolean replace) throws IOException {
            if (!replace && Files.exists(to, NOFOLLOW_LINKS)) throw new FileAlreadyExistsException(to.toString());
            if (replace) Files.move(from, to, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            else Files.move(from, to, StandardCopyOption.ATOMIC_MOVE);
        }
        public void delete(Path file) throws IOException { Files.delete(file); }
        public void checkpoint(String phase, Path path) throws IOException { }
        public long[] measure(Path folder) throws IOException { return InstanceBackups.measure(folder); }
    }

    public static final class BusyException extends IOException {
        BusyException() { super("这个游戏库正在更新、恢复或整理备份，请稍后再试"); }
    }

    public static final class Lease implements AutoCloseable {
        private final Path key;
        private final FileChannel channel;
        private final FileLock lock;
        private final AtomicBoolean closed = new AtomicBoolean();
        Lease(Path key, FileChannel channel, FileLock lock) { this.key = key; this.channel = channel; this.lock = lock; }
        @Override public void close() throws IOException {
            if (!closed.compareAndSet(false, true)) return;
            try { lock.release(); } finally { try { channel.close(); } finally { BUSY.remove(key); } }
        }
    }

    public static final class Deleted {
        public final Path container;
        public final String sourceId, originalName;
        public final long deletedAt, sizeBytes;
        Deleted(Path container, JsonObject record, long bytes) {
            this.container = container; sourceId = record.get("id").getAsString();
            originalName = record.get("originalName").getAsString();
            deletedAt = record.get("deletedAt").getAsLong(); sizeBytes = bytes;
        }
    }

    public static final class Preview {
        public final boolean enabled;
        public final List<InstanceBackups.Entry> candidates;
        public final long totalBytes;
        private final String state;
        private final Map<Path, String> checks;
        private Preview(boolean enabled, List<InstanceBackups.Entry> entries, String state, Map<Path, String> checks) {
            this.enabled = enabled; candidates = Collections.unmodifiableList(new ArrayList<>(entries));
            totalBytes = entries.stream().mapToLong(e -> e.sizeBytes).sum(); this.state = state;
            this.checks = checks;
        }
    }

    public BackupStore(Path base) throws IOException { this(base, System::currentTimeMillis, new FileOps()); }
    public BackupStore(Path base, LongSupplier clock, FileOps ops) throws IOException {
        this.base = base.toAbsolutePath().toRealPath();
        if (!Files.isDirectory(this.base, NOFOLLOW_LINKS)) throw new IOException("Not a game library");
        this.root = this.base.resolve("backup"); this.clock = clock; this.ops = ops;
        if (Files.exists(root, NOFOLLOW_LINKS)) directory(root);
    }

    public Lease acquire() throws IOException {
        if (!BUSY.add(base)) throw new BusyException();
        FileChannel channel = null;
        try {
            directory(root);
            Path file = root.resolve(".maple-store.lock");
            if (Files.exists(file, NOFOLLOW_LINKS) && !Files.isRegularFile(file, NOFOLLOW_LINKS))
                throw new IOException("Unsafe backup lock file");
            channel = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE, NOFOLLOW_LINKS);
            FileLock lock = channel.tryLock();
            if (lock == null) throw new BusyException();
            return new Lease(base, channel, lock);
        } catch (Exception e) {
            if (channel != null) try { channel.close(); } catch (IOException ignored) { }
            BUSY.remove(base);
            if (e instanceof IOException) throw (IOException) e;
            throw new IOException("Cannot lock backup library", e);
        }
    }

    void prepareVersions(Path versions) throws IOException {
        if (!versions.getFileName().toString().equals("versions") || !versions.toAbsolutePath().normalize().getParent().toRealPath().equals(base))
            throw new IOException("Restore destination is outside this library");
        if (Files.exists(versions, NOFOLLOW_LINKS)) {
            if (!Files.isDirectory(versions, NOFOLLOW_LINKS) || !versions.toRealPath().equals(base.resolve("versions")))
                throw new IOException("Unsafe restore destination");
            directory(base.resolve("versions"));
        }
    }

    void requireRestorable(InstanceBackups.Entry entry) throws IOException {
        validateFolder(entry.folder, entry.sourceId); checkTree(entry.folder);
        if (Files.exists(entry.folder.resolve(INCOMPLETE), NOFOLLOW_LINKS) && completion(entry.folder, entry.sourceId) == null)
            throw new IOException("Incomplete backup");
    }

    public boolean hasMaintenanceWork() {
        return enabled() || Files.exists(root.resolve(RECENT), NOFOLLOW_LINKS) || Files.exists(root.resolve(PURGING), NOFOLLOW_LINKS);
    }

    /** Best effort, run on Splash's IO dispatcher, never on the UI thread. */
    public static void recoverLibraries(Iterable<java.io.File> libraries) {
        for (java.io.File library : libraries) {
            try {
                if (!library.isAbsolute() || !Files.isDirectory(library.toPath())) continue;
                BackupStore store = new BackupStore(library.toPath());
                if (store.hasMaintenanceWork()) store.recover();
            } catch (IOException e) { LOG.log(Level.WARNING, "Startup backup recovery deferred: " + library, e); }
        }
    }

    private void directory(Path path) throws IOException {
        if (!path.startsWith(base) || path.equals(base)) throw new IOException("Unsafe backup directory");
        Path current = base;
        for (Path part : base.relativize(path)) {
            current = current.resolve(part);
            if (!Files.exists(current, NOFOLLOW_LINKS)) Files.createDirectory(current);
            if (!Files.isDirectory(current, NOFOLLOW_LINKS) || !current.toRealPath().startsWith(base))
                throw new IOException("Unsafe backup directory: " + current);
        }
    }

    static boolean backupName(String name, String id) {
        if (!InstanceBackups.isValidId(id) || !name.startsWith(id + "-")) return false;
        String suffix = name.substring(id.length() + 1);
        return !suffix.isEmpty() && suffix.chars().allMatch(c -> c >= '0' && c <= '9');
    }

    /** Caller must hold this library's lease for the entire update, including rollback. */
    public void begin(Path folder, String id) throws IOException {
        requireLease();
        validateFolder(folder, id);
        Files.write(folder.resolve(INCOMPLETE), new byte[]{1}, StandardOpenOption.CREATE_NEW);
    }

    public void complete(Path folder, String id, String sourceVersion) throws IOException {
        requireLease();
        validateFolder(folder, id); checkTree(folder);
        if (!Files.isRegularFile(folder.resolve(id + ".json"), NOFOLLOW_LINKS)) throw new IOException("Backup has no version json");
        JsonObject meta = new JsonObject(); meta.addProperty("format", 1); meta.addProperty("id", id);
        meta.addProperty("createdAt", clock.getAsLong()); meta.addProperty("sourceVersion", sourceVersion == null ? "" : sourceVersion);
        atomicJson(folder.resolve(COMPLETE), meta);
        Files.deleteIfExists(folder.resolve(INCOMPLETE));
    }

    private void requireLease() {
        if (!BUSY.contains(base)) throw new IllegalStateException("Backup update requires the library lease");
    }

    void validateFolder(Path folder, String id) throws IOException {
        directory(root);
        if (!root.equals(folder.toAbsolutePath().normalize().getParent().toRealPath()) || !backupName(folder.getFileName().toString(), id)
                || !Files.isDirectory(folder, NOFOLLOW_LINKS) || !folder.toRealPath().getParent().equals(root))
            throw new IOException("Invalid backup path: " + folder);
    }

    public static void checkTree(Path folder) throws IOException {
        if (!Files.isDirectory(folder, NOFOLLOW_LINKS)) throw new IOException("Unsafe backup tree");
        Files.walkFileTree(folder, new SimpleFileVisitor<Path>() {
            @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                if (!attrs.isRegularFile()) throw new IOException("Backup contains a link or special file: " + file);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private JsonObject readJson(Path file) throws IOException {
        if (!Files.isRegularFile(file, NOFOLLOW_LINKS) || Files.size(file) > 64 * 1024) throw new IOException("Invalid backup metadata");
        try { return JsonParser.parseString(new String(Files.readAllBytes(file), UTF_8)).getAsJsonObject(); }
        catch (RuntimeException e) { throw new IOException("Damaged backup metadata: " + file, e); }
    }

    private void atomicJson(Path target, JsonObject value) throws IOException {
        if (Files.exists(target, NOFOLLOW_LINKS) && !Files.isRegularFile(target, NOFOLLOW_LINKS)) throw new IOException("Unsafe metadata target");
        Path temp = Files.createTempFile(target.getParent(), ".maple-meta-", ".part");
        try {
            try (FileChannel file = FileChannel.open(temp, StandardOpenOption.WRITE)) {
                java.nio.ByteBuffer bytes = UTF_8.encode(value.toString());
                while (bytes.hasRemaining()) file.write(bytes);
                file.force(true);
            }
            ops.checkpoint("metadata-written", temp);
            ops.move(temp, target, true);
        } finally { Files.deleteIfExists(temp); }
    }

    private JsonObject completion(Path folder, String id) {
        try {
            JsonObject m = readJson(folder.resolve(COMPLETE));
            if (integer(m, "format") != 1 || !id.equals(m.get("id").getAsString())
                    || integer(m, "createdAt") <= 0 || !m.has("sourceVersion")) return null;
            return m;
        } catch (IOException | RuntimeException e) { return null; }
    }

    private static long integer(JsonObject object, String key) {
        var value = object.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber())
            throw new IllegalArgumentException("Expected numeric backup metadata: " + key);
        return value.getAsBigDecimal().longValueExact();
    }

    private List<InstanceBackups.Entry> active(String onlyId) throws IOException {
        return active(onlyId, new HashSet<>());
    }

    private List<InstanceBackups.Entry> active(String onlyId, Set<String> protectedIds) throws IOException {
        List<InstanceBackups.Entry> result = new ArrayList<>();
        try (DirectoryStream<Path> children = Files.newDirectoryStream(root)) {
            for (Path folder : children) {
                String name = folder.getFileName().toString(); int split = name.lastIndexOf('-');
                if (split < 1) continue;
                String id = name.substring(0, split);
                if ((onlyId != null && !onlyId.equals(id)) || !backupName(name, id)) continue;
                try {
                    validateFolder(folder, id); checkTree(folder);
                    if (!Files.isRegularFile(folder.resolve(id + ".json"), NOFOLLOW_LINKS)) continue;
                    JsonObject meta = completion(folder, id);
                    if (meta == null && Files.exists(folder.resolve(INCOMPLETE), NOFOLLOW_LINKS)) continue;
                    long[] stats = ops.measure(folder);
                    long date = meta == null ? Files.getLastModifiedTime(folder).toMillis() : meta.get("createdAt").getAsLong();
                    result.add(new InstanceBackups.Entry(folder, id, date, stats[0], (int) stats[1], meta != null));
                } catch (IOException e) { protectedIds.add(id); LOG.log(Level.WARNING, "Protected unreadable/unsafe backup and instance " + folder, e); }
            }
        }
        result.sort(Comparator.comparingLong((InstanceBackups.Entry e) -> e.modifiedMillis).reversed()
                .thenComparing(e -> e.folder.getFileName().toString()));
        return result;
    }

    public List<InstanceBackups.Entry> list(String id) throws IOException {
        if (!InstanceBackups.isValidId(id)) return Collections.emptyList();
        try (Lease ignored = acquire()) { return active(id); }
    }

    private boolean enabled() {
        if (!Files.exists(root.resolve(POLICY), NOFOLLOW_LINKS)) return false;
        try {
            JsonObject p = readJson(root.resolve(POLICY));
            return integer(p, "format") == 1 && p.get("enabled").isJsonPrimitive()
                    && p.get("enabled").getAsJsonPrimitive().isBoolean() && p.get("enabled").getAsBoolean();
        } catch (IOException | RuntimeException e) { LOG.log(Level.WARNING, "Automatic backup cleanup disabled: invalid policy", e); return false; }
    }

    public void setEnabled(boolean enabled) throws IOException {
        try (Lease ignored = acquire()) {
            JsonObject p = new JsonObject(); p.addProperty("format", 1); p.addProperty("enabled", enabled);
            atomicJson(root.resolve(POLICY), p);
        }
    }

    public Preview preview() throws IOException { try (Lease ignored = acquire()) { return previewLocked(); } }

    private Preview previewLocked() throws IOException {
        Set<String> protectedIds = new TreeSet<>();
        List<InstanceBackups.Entry> all = active(null, protectedIds), candidates = new ArrayList<>();
        Map<String, Integer> kept = new HashMap<>(); StringBuilder state = new StringBuilder("enabled=" + enabled());
        state.append(";protected=").append(protectedIds);
        Map<Path, String> checks = new HashMap<>();
        long now = clock.getAsLong();
        for (InstanceBackups.Entry e : all) {
            if (!e.managed) continue;
            checks.put(e.folder, candidateCheck(e));
            // Include the retained set as well as candidates: stale previews cannot remove a newly retained backup.
            state.append('|').append(e.folder.getFileName()).append(':').append(e.sizeBytes).append(':').append(e.fileCount)
                    .append(':').append(new String(Files.readAllBytes(e.folder.resolve(COMPLETE)), UTF_8));
            try (var files = Files.walk(e.folder)) {
                for (Path p : (Iterable<Path>) files.sorted()::iterator)
                    state.append(':').append(e.folder.relativize(p)).append('@').append(Files.getLastModifiedTime(p, NOFOLLOW_LINKS).toMillis());
            }
            int number = kept.merge(e.sourceId, 1, Integer::sum);
            if (!protectedIds.contains(e.sourceId) && number > 3 && now > e.modifiedMillis && now - e.modifiedMillis > MIN_AGE) candidates.add(e);
        }
        return new Preview(enabled(), candidates, state.toString(), checks);
    }

    private String candidateCheck(InstanceBackups.Entry e) throws IOException {
        validateFolder(e.folder, e.sourceId);
        JsonObject meta = completion(e.folder, e.sourceId);
        if (meta == null) throw new IOException("备份完成标记已变化，请重新预览");
        return meta.toString() + "@" + Files.getLastModifiedTime(e.folder, NOFOLLOW_LINKS).toMillis();
    }

    public List<Deleted> apply(Preview preview) throws IOException {
        try (Lease ignored = acquire()) {
            Preview fresh = previewLocked();
            if (!fresh.enabled) throw new IOException("请先开启自动清理");
            if (!fresh.state.equals(preview.state) || !sameCandidates(fresh, preview)) throw new IOException("备份或设置已变化，请重新预览");
            List<Deleted> result = new ArrayList<>();
            // The lease keeps the precomputed retained set stable for all app operations.
            for (InstanceBackups.Entry e : fresh.candidates) {
                ops.checkpoint("cleanup-recheck", e.folder);
                long now = clock.getAsLong();
                if (!enabled() || now <= e.modifiedMillis || now - e.modifiedMillis <= MIN_AGE
                        || !Objects.equals(fresh.checks.get(e.folder), candidateCheck(e)))
                    throw new IOException("备份或设置已变化，请重新预览");
                result.add(trashLocked(e));
            }
            return result;
        }
    }

    private static boolean sameCandidates(Preview a, Preview b) {
        return a.candidates.stream().map(e -> e.folder).toList().equals(b.candidates.stream().map(e -> e.folder).toList());
    }

    public Deleted trash(InstanceBackups.Entry entry) throws IOException {
        try (Lease ignored = acquire()) { return trashLocked(entry); }
    }

    private Deleted trashLocked(InstanceBackups.Entry entry) throws IOException {
        validateFolder(entry.folder, entry.sourceId); checkTree(entry.folder);
        if (!Files.isRegularFile(entry.folder.resolve(entry.sourceId + ".json"), NOFOLLOW_LINKS)) throw new IOException("Incomplete backup");
        if (Files.exists(entry.folder.resolve(INCOMPLETE), NOFOLLOW_LINKS) && completion(entry.folder, entry.sourceId) == null)
            throw new IOException("Incomplete backup");
        Path recent = root.resolve(RECENT); directory(recent);
        Path container = Files.createDirectory(recent.resolve("item-" + UUID.randomUUID().toString().replace("-", "")));
        JsonObject r = new JsonObject(); r.addProperty("format", 1); r.addProperty("id", entry.sourceId);
        r.addProperty("originalName", entry.folder.getFileName().toString()); r.addProperty("deletedAt", clock.getAsLong());
        atomicJson(container.resolve(RECORD), r); // durable intent always precedes the data rename
        ops.checkpoint("trash-intent", container);
        ops.move(entry.folder, container.resolve("data"), false);
        ops.checkpoint("trash-moved", container);
        LOG.info("Backup moved to recently deleted: " + entry.folder);
        return new Deleted(container, r, entry.sizeBytes);
    }

    private JsonObject record(Path container) throws IOException {
        String name = container.getFileName().toString();
        if (!name.matches("item-[0-9a-f]{32}") || !Files.isDirectory(container, NOFOLLOW_LINKS)
                || !(root.resolve(RECENT).equals(container.getParent()) || root.resolve(PURGING).equals(container.getParent())))
            throw new IOException("Unsafe recently deleted path");
        directory(container.getParent());
        if (!container.toRealPath().getParent().equals(container.getParent())) throw new IOException("Unsafe trash link");
        JsonObject r = readJson(container.resolve(RECORD));
        try {
            if (integer(r, "format") != 1 || !backupName(r.get("originalName").getAsString(), r.get("id").getAsString())
                    || integer(r, "deletedAt") <= 0) throw new IOException("Invalid trash record");
        } catch (RuntimeException e) { throw new IOException("Invalid trash record", e); }
        try (var children = Files.list(container)) {
            if (children.anyMatch(p -> !p.getFileName().toString().equals(RECORD) && !p.getFileName().toString().equals("data")))
                throw new IOException("Unknown files in trash record");
        }
        return r;
    }

    public List<Deleted> recentlyDeleted(String id) throws IOException {
        try (Lease ignored = acquire()) {
            List<Deleted> result = new ArrayList<>();
            Path recent = root.resolve(RECENT);
            if (!Files.exists(recent, NOFOLLOW_LINKS)) return result;
            directory(recent);
            List<Path> folders = snapshot(recent);
            {
                for (Path c : folders) {
                    try {
                        JsonObject r = record(c); Path data = c.resolve("data");
                        if (!id.equals(r.get("id").getAsString()) || !Files.isDirectory(data, NOFOLLOW_LINKS)) continue;
                        checkTree(data);
                        result.add(new Deleted(c, r, InstanceBackups.measure(data)[0]));
                    } catch (IOException e) { LOG.log(Level.WARNING, "Protected invalid trash " + c, e); }
                }
            }
            result.sort(Comparator.comparingLong((Deleted d) -> d.deletedAt).reversed().thenComparing(d -> d.container.toString()));
            return result;
        }
    }

    public Path restoreDeleted(Deleted entry) throws IOException {
        try (Lease ignored = acquire()) {
            if (!entry.container.getParent().equals(root.resolve(RECENT))) throw new IOException("Not a restorable trash item");
            JsonObject r = record(entry.container); Path data = entry.container.resolve("data"); checkTree(data);
            if (!entry.sourceId.equals(r.get("id").getAsString()) || !entry.originalName.equals(r.get("originalName").getAsString())
                    || entry.deletedAt != r.get("deletedAt").getAsLong()) throw new IOException("备份已变化，请刷新列表");
            if (!Files.isRegularFile(data.resolve(r.get("id").getAsString() + ".json"), NOFOLLOW_LINKS)) throw new IOException("Damaged backup");
            Path target = root.resolve(r.get("originalName").getAsString());
            if (Files.exists(target, NOFOLLOW_LINKS)) {
                do { target = root.resolve(r.get("id").getAsString() + "-" + java.util.concurrent.ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE)); }
                while (Files.exists(target, NOFOLLOW_LINKS));
            }
            ops.move(data, target, false);
            ops.checkpoint("trash-restored", entry.container);
            removeEmptyRecord(entry.container);
            LOG.info("Recently deleted backup restored: " + target);
            return target;
        }
    }

    /** Startup/UI recovery never selects new backups for retention. Expired manual/automatic trash shares GC. */
    public void recover() throws IOException { try (Lease ignored = acquire()) { recoverLocked(); } }

    public void afterSuccessfulUpdate() throws IOException {
        recover();
        Preview plan = preview();
        if (plan.enabled) apply(plan);
    }

    private boolean expired(JsonObject r) {
        long at = r.get("deletedAt").getAsLong(), now = clock.getAsLong();
        return now >= at && now - at >= TRASH_AGE;
    }

    private void recoverLocked() throws IOException {
        Path recent = root.resolve(RECENT), purging = root.resolve(PURGING);
        if (Files.exists(recent, NOFOLLOW_LINKS)) {
            directory(recent);
            List<Path> folders = snapshot(recent);
            {
                for (Path c : folders) {
                    try {
                        if (removeUnpublishedIntent(c)) continue;
                        JsonObject r = record(c);
                        if (!Files.exists(c.resolve("data"), NOFOLLOW_LINKS)) { removeEmptyRecord(c); continue; }
                        checkTree(c.resolve("data"));
                        if (!expired(r)) continue;
                        directory(purging);
                        Path hidden = purging.resolve(c.getFileName());
                        ops.move(c, hidden, false); // remove from recoverable UI before deleting any byte
                        ops.checkpoint("purge-moved", hidden);
                        purge(hidden);
                    } catch (IOException e) { LOG.log(Level.WARNING, "Backup cleanup deferred: " + c, e); }
                }
            }
        }
        if (Files.exists(purging, NOFOLLOW_LINKS)) {
            directory(purging);
            List<Path> folders = snapshot(purging);
            {
                for (Path c : folders) {
                    try {
                        if (removeUnpublishedIntent(c)) continue;
                        purge(c);
                    } catch (IOException e) { LOG.log(Level.WARNING, "Backup purge deferred: " + c, e); }
                }
            }
        }
    }

    private void removeEmptyRecord(Path c) throws IOException {
        if (Files.exists(c.resolve("data"), NOFOLLOW_LINKS)) throw new IOException("Trash payload still exists");
        ops.delete(c.resolve(RECORD));
        ops.delete(c);
    }

    private static List<Path> snapshot(Path directory) throws IOException {
        try (var children = Files.list(directory)) { return children.toList(); }
    }

    private boolean removeUnpublishedIntent(Path container) throws IOException {
        if (!container.getFileName().toString().matches("item-[0-9a-f]{32}")
                || !Files.isDirectory(container, NOFOLLOW_LINKS)
                || !container.toRealPath().getParent().equals(container.getParent())) return false;
        List<Path> children = snapshot(container);
        // Only uncommitted metadata, never a payload, journal, link or unknown file.
        for (Path child : children) {
            if (!child.getFileName().toString().matches("\\.maple-meta-[A-Za-z0-9-]+\\.part")
                    || !Files.isRegularFile(child, NOFOLLOW_LINKS) || Files.size(child) > 64 * 1024) return false;
        }
        for (Path child : children) ops.delete(child);
        ops.delete(container);
        return true;
    }

    private void purge(Path container) throws IOException {
        if (!container.getParent().equals(root.resolve(PURGING))) throw new IOException("Not in purge area");
        if (!expired(record(container))) {
            LOG.warning("Backup purge deferred until its seven-day deadline (clock may have moved back): " + container);
            return;
        }
        Path data = container.resolve("data");
        if (Files.exists(data, NOFOLLOW_LINKS)) {
            checkTree(data);
            Files.walkFileTree(data, new SimpleFileVisitor<Path>() {
                @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    ops.delete(file); ops.checkpoint("purge-file", file); return FileVisitResult.CONTINUE;
                }
                @Override public FileVisitResult postVisitDirectory(Path dir, IOException failure) throws IOException {
                    if (failure != null) throw failure;
                    ops.delete(dir); return FileVisitResult.CONTINUE;
                }
            });
        }
        // The journal is deliberately last, so a process death during recursive deletion is retryable.
        removeEmptyRecord(container);
        LOG.info("Expired recently deleted backup purged: " + container);
    }
}
