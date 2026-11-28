package com.tungsten.fclcore.mod.server;

import com.tungsten.fclcore.mod.ModManager;
import com.tungsten.fclcore.util.DigestUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

final class ServerPackFiles {
    private ServerPackFiles() {}

    static Path resolve(Path root, String relative) throws IOException {
        Path path = root.resolve(relative);
        if (relative.isEmpty() || root.getFileSystem().getPath(relative).isAbsolute()
                || !path.equals(path.normalize()) || path.equals(root) || !path.startsWith(root)
                || !path.toFile().getCanonicalFile().toPath().equals(path))
            throw new IOException("Invalid server pack file path");
        return path;
    }

    static boolean needsDownload(Path path, Path mods, String oldHash, String newHash) throws IOException {
        if (Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) {
            String name = path.getFileName().toString();
            return !mods.equals(path.getParent()) ||
                    (Files.notExists(path.resolveSibling(name + ModManager.DISABLED_EXTENSION)) &&
                     Files.notExists(path.resolveSibling(name + ModManager.OLD_EXTENSION)));
        }
        // Preserve user-created files, directories and local edits. Unchanged versions need no disk hash.
        return oldHash != null && !oldHash.equalsIgnoreCase(newHash) && matches(path, oldHash);
    }

    static void removeIfUnmodified(Path path, String installedHash) throws IOException {
        if (matches(path, installedHash)) Files.deleteIfExists(path);
    }

    private static boolean matches(Path path, String hash) throws IOException {
        return DigestUtils.isSha1Digest(hash) && Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)
                && hash.equalsIgnoreCase(DigestUtils.digestToString("SHA-1", path));
    }
}
