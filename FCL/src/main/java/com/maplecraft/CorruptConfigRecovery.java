package com.maplecraft;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.*;

/** A malformed existing config is never treated as a first launch. */
public final class CorruptConfigRecovery {
    private CorruptConfigRecovery() { }
    public static final class Damaged extends IOException {
        public final Path original, backup;
        public Damaged(Path original, Path backup) {
            super("启动器配置损坏。已保留原文件，并另存备份：" + backup.getFileName());
            this.original = original;
            this.backup = backup;
        }
    }
    /** Called only after the user explicitly chooses reset; refuse if the config changed. */
    public static synchronized void reset(Damaged failure) throws IOException {
        if (!sameContents(failure.original, failure.backup))
            throw new IOException("配置已发生变化，请重新启动后再处理，未重置配置");
        Files.delete(failure.original);
    }
    public static synchronized Path preserve(Path config) throws IOException {
        Path parent = config.toAbsolutePath().getParent();
        String prefix = config.getFileName() + ".damaged-";
        try (DirectoryStream<Path> backups = Files.newDirectoryStream(parent, candidate -> {
            String name = candidate.getFileName().toString();
            return name.startsWith(prefix) && name.endsWith(".bak")
                    && Files.isRegularFile(candidate, LinkOption.NOFOLLOW_LINKS);
        })) {
            for (Path backup : backups) {
                try {
                    if (sameContents(config, backup)) return backup;
                } catch (IOException unreadable) {
                    // A missing or unreadable old copy cannot be reused.
                }
            }
        }

        Path temporary = Files.createTempFile(parent, prefix, ".part");
        String name = temporary.getFileName().toString();
        Path backup = temporary.resolveSibling(name.substring(0, name.length() - ".part".length()) + ".bak");
        try {
            Files.copy(config, temporary, StandardCopyOption.REPLACE_EXISTING);
            return Files.move(temporary, backup);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static boolean sameContents(Path first, Path second) throws IOException {
        if (Files.size(first) != Files.size(second)) return false;
        try (InputStream left = new BufferedInputStream(Files.newInputStream(first));
             InputStream right = new BufferedInputStream(Files.newInputStream(second))) {
            int value;
            while ((value = left.read()) != -1) {
                if (value != right.read()) return false;
            }
            return right.read() == -1;
        }
    }
}
