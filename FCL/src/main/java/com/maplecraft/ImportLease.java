package com.maplecraft;

import java.io.*;
import java.util.HashMap;
import java.util.Map;

/** Deletes only an app-generated copy, and only after its readers finish. */
public final class ImportLease {
    private static final Map<File, Shared> ACTIVE = new HashMap<>();
    private static final class Shared {
        final File file;
        final boolean owned;
        int readers;
        boolean discarded;
        Shared(File file, boolean owned) { this.file = file; this.owned = owned; }
    }
    private final Shared shared;
    private int readers;
    public ImportLease(File cache, File file) throws IOException {
        File canonical = file.getCanonicalFile();
        boolean owned = isManaged(cache, canonical);
        synchronized (ACTIVE) {
            shared = ACTIVE.computeIfAbsent(canonical, f -> new Shared(f, owned));
        }
    }

    public static File requireManagedFile(File cache, File file) throws IOException {
        File canonical = file.getCanonicalFile();
        if (!isManaged(cache, canonical) || !canonical.isFile()) {
            throw new IOException("Invalid managed import file");
        }
        return canonical;
    }

    private static boolean isManaged(File cache, File canonical) throws IOException {
        String name = canonical.getName();
        return cache.getCanonicalFile().equals(canonical.getParentFile())
                && name.startsWith("maple-import-")
                && (name.endsWith(".zip") || name.endsWith(".mrpack") || name.endsWith(".7z"));
    }
    public void acquire() {
        synchronized (ACTIVE) {
            if (shared.discarded) throw new IllegalStateException("整合包导入已关闭");
            readers++;
            shared.readers++;
        }
    }
    public void release() {
        synchronized (ACTIVE) {
            if (readers <= 0) throw new IllegalStateException("整合包读取计数不匹配");
            readers--;
            shared.readers--;
            clean();
        }
    }
    public void discard() {
        synchronized (ACTIVE) { shared.discarded = true; clean(); }
    }
    private void clean() {
        if (shared.discarded && shared.readers == 0) {
            if (shared.owned) shared.file.delete();
            ACTIVE.remove(shared.file, shared);
        }
    }
}
