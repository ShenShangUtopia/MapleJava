package com.tungsten.fcl.util;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import java.io.File;
import static org.junit.Assert.*;

public class JnaLibraryDirectoryTest {
    @Rule public TemporaryFolder files = new TemporaryFolder();

    @Test public void ordinaryVersionsResolveBeforeFirstInstall() throws Exception {
        File root = files.getRoot().getCanonicalFile();
        for (String version : new String[]{"5.13.0", "5.19.1", "5.20.0-RC1", "5.20.0+vendor.2"}) {
            File dir = JnaLibraryDirectory.resolve(root, version);
            assertEquals(new File(root, version), dir);
            assertFalse(dir.exists());
        }
        assertEquals(root, JnaLibraryDirectory.resolve(root, null));
        assertEquals(root, JnaLibraryDirectory.resolve(root, ""));
    }

    @Test public void nonVersionLabelsAndNonDirectoriesAreIgnored() throws Exception {
        File root = files.getRoot();
        for (String version : new String[]{" ", "5 release", "v5/rc", "v5\\rc", "5:rc", "5?rc", ".hidden"}) {
            assertNull(JnaLibraryDirectory.resolve(root, version));
        }
        files.newFile("version");
        assertNull(JnaLibraryDirectory.resolve(root, "version"));
    }
}
