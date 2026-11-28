package com.tungsten.fcl.util;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.regex.Pattern;

public final class JnaLibraryDirectory {
    private static final Pattern VERSION = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._+-]{0,127}");
    public static final String LIBRARY = "libjnidispatch.so";

    private JnaLibraryDirectory() {}

    /** Select the legacy root or a single version directory, including before first installation. */
    public static File resolve(File root, String version) {
        if (version != null && !version.isEmpty() && !VERSION.matcher(version).matches()) return null;
        try {
            if (Files.isSymbolicLink(root.toPath())) return null;
            File base = root.getCanonicalFile();
            File dir = version == null || version.isEmpty() ? base : new File(base, version);
            File library = new File(dir, LIBRARY);
            if (Files.isSymbolicLink(dir.toPath()) || Files.isSymbolicLink(library.toPath())
                    || !dir.equals(dir.getCanonicalFile()) || !library.equals(library.getCanonicalFile())
                    || (dir.exists() && !dir.isDirectory())) return null;
            return dir;
        } catch (IOException | SecurityException unavailable) {
            return null;
        }
    }
}
