package com.maplecraft;

import com.tungsten.fclcore.util.io.FileUtils;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.regex.Pattern;

/** Best-effort cleanup of launcher-created files left behind by a previous process. */
public final class WorldImportCleanup {
    private static final long STARTUP = System.currentTimeMillis();
    private static final Pattern STAGING = Pattern.compile("\\.maple-(?:import-world|copy)-[0-9]+");
    private static final Pattern CACHE = Pattern.compile("world-import-[0-9]+\\.zip|\\.maple-pick-[0-9]+\\.part");

    private WorldImportCleanup() {}

    public static void clean(File cache, Iterable<File> gameDirectories) {
        File[] cached = cache.listFiles(file -> CACHE.matcher(file.getName()).matches());
        if (cached != null) {
            for (File file : cached)
                if (file.lastModified() < STARTUP && Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS))
                    file.delete();
        }
        for (File game : gameDirectories) {
            if (!game.isAbsolute() || !isDirectory(game)) continue;
            cleanSaves(new File(game, "saves"));
            File versions = new File(game, "versions");
            if (!isDirectory(versions)) continue;
            File[] instances = versions.listFiles(WorldImportCleanup::isDirectory);
            if (instances != null)
                for (File instance : instances) cleanSaves(new File(instance, "saves"));
        }
    }

    private static void cleanSaves(File saves) {
        if (!isDirectory(saves)) return;
        File[] staging = saves.listFiles(file -> STAGING.matcher(file.getName()).matches()
                && file.lastModified() < STARTUP && isDirectory(file));
        if (staging == null) return;
        for (File directory : staging) {
            File[] children = directory.listFiles();
            if (children != null && (children.length == 0
                    || (children.length == 1 && "world".equals(children[0].getName()) && isDirectory(children[0]))))
                FileUtils.deleteDirectoryQuietly(directory);
        }
    }

    private static boolean isDirectory(File file) {
        return Files.isDirectory(file.toPath(), LinkOption.NOFOLLOW_LINKS);
    }
}
