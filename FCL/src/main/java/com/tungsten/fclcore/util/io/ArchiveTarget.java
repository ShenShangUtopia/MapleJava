package com.tungsten.fclcore.util.io;

import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;

/** Resolves a relative archive entry beneath the canonical extraction root. */
final class ArchiveTarget {
    private ArchiveTarget() {}

    static Path resolve(Path root, String name, boolean directory) throws IOException {
        if (name == null || name.indexOf(':') >= 0) {
            throw new UnsafeArchiveEntryException(name);
        }
        final Path relative;
        try {
            relative = Paths.get(name.replace('\\', '/'));
        } catch (InvalidPathException invalid) {
            throw new UnsafeArchiveEntryException(name);
        }
        if (relative.isAbsolute() || relative.getRoot() != null) {
            throw new UnsafeArchiveEntryException(name);
        }
        for (Path component : relative) {
            if ("..".equals(component.toString())) throw new UnsafeArchiveEntryException(name);
        }
        Path target = root.resolve(relative).toFile().getCanonicalFile().toPath();
        if (!target.startsWith(root) || (!directory && target.equals(root))) {
            throw new UnsafeArchiveEntryException(name);
        }
        return target;
    }
}
