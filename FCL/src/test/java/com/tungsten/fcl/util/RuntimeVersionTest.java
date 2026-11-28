package com.tungsten.fcl.util;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RuntimeVersionTest {
    @Rule public TemporaryFolder directory = new TemporaryFolder();

    @Test public void rejectsInterruptedAndOutdatedMarkers() {
        assertFalse(RuntimeUtils.matchesInstalledVersion(42, ""));
        assertFalse(RuntimeUtils.matchesInstalledVersion(42, "partial"));
        assertFalse(RuntimeUtils.matchesInstalledVersion(42, "999999999999999999999"));
        assertFalse(RuntimeUtils.matchesInstalledVersion(42, "41"));
        assertTrue(RuntimeUtils.matchesInstalledVersion(42, " 42\n"));
    }

    @Test public void incompleteJavaRuntimeWithAValidMarkerNeedsRepair() throws IOException {
        Path runtime = directory.newFolder().toPath();
        write(runtime.resolve("version"), "42");
        assertFalse(RuntimeUtils.hasJavaRuntimeFiles(runtime.toString()));
        write(runtime.resolve("bin/java"), "java");
        write(runtime.resolve("lib/libawt_xawt.so"), "awt");
        write(runtime.resolve("lib/server/libjvm.so"), "vm");
        write(runtime.resolve("release"), "OS_ARCH=\n");
        assertFalse(RuntimeUtils.hasJavaRuntimeFiles(runtime.toString()));
        write(runtime.resolve("release"), "OS_ARCH=\"aarch64\"\n");
        assertTrue(RuntimeUtils.hasJavaRuntimeFiles(runtime.toString()));
        Files.write(runtime.resolve("lib/libawt_xawt.so"), new byte[0]);
        assertFalse(RuntimeUtils.hasJavaRuntimeFiles(runtime.toString()));
    }

    @Test public void javaEightAllowsTheExistingArchitectureAndClientVmLayout() throws IOException {
        Path runtime = directory.newFolder().toPath();
        write(runtime.resolve("release"), "OS_ARCH=\"aarch64\"\n");
        write(runtime.resolve("bin/java"), "java");
        write(runtime.resolve("bin/javac"), "javac");
        Files.createDirectories(runtime.resolve("lib/aarch64"));
        write(runtime.resolve("jre/lib/aarch64/libawt_xawt.so"), "awt");
        write(runtime.resolve("jre/lib/aarch64/client/libjvm.so"), "vm");
        assertTrue(RuntimeUtils.hasJavaRuntimeFiles(runtime.toString()));
        Files.delete(runtime.resolve("jre/lib/aarch64/client/libjvm.so"));
        assertFalse(RuntimeUtils.hasJavaRuntimeFiles(runtime.toString()));
    }

    private static void write(Path file, String contents) throws IOException {
        Files.createDirectories(file.getParent());
        Files.write(file, contents.getBytes(StandardCharsets.UTF_8));
    }
}
