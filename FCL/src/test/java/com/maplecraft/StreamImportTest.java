package com.maplecraft;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.Assert.*;

public class StreamImportTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private static byte[] data(int n) { byte[] b = new byte[n]; for (int i = 0; i < n; i++) b[i] = (byte) i; return b; }

    @Test public void copiesWithMonotonicProgress() throws IOException {
        Path dir = tmp.newFolder().toPath();
        byte[] src = data(3 * StreamImport.REPORT_EVERY + 17);
        List<Long> seen = new ArrayList<>();
        Path out = StreamImport.copy(new ByteArrayInputStream(src), dir.resolve("w.zip"), src.length, () -> false, seen::add);
        assertArrayEquals(src, Files.readAllBytes(out));
        assertEquals(Long.valueOf(src.length), seen.get(seen.size() - 1));
        for (int i = 1; i < seen.size(); i++) assertTrue(seen.get(i) >= seen.get(i - 1));
        assertTrue(seen.size() >= 3);
        assertOnly(dir, "w.zip");
    }

    @Test public void cancelLeavesNothingBehind() throws IOException {
        Path dir = tmp.newFolder().toPath();
        byte[] src = data(2 * StreamImport.REPORT_EVERY);
        boolean[] stop = {false};
        assertThrows(InterruptedIOException.class, () -> StreamImport.copy(new ByteArrayInputStream(src),
                dir.resolve("w.zip"), -1, () -> stop[0], done -> stop[0] = true));
        assertOnly(dir);
    }

    @Test public void truncatedSourceIsRejected() throws IOException {
        Path dir = tmp.newFolder().toPath();
        assertThrows(IOException.class, () -> StreamImport.copy(new ByteArrayInputStream(data(100)),
                dir.resolve("w.zip"), 200, () -> false, null));
        assertOnly(dir);
        assertThrows(IOException.class, () -> StreamImport.copy(null, dir.resolve("w.zip"), -1, () -> false, null));
    }

    @Test public void declaredSizeMismatchPreservesTargetAndRemovesPartialCopy() throws IOException {
        Path dir = tmp.newFolder().toPath();
        Path target = Files.write(dir.resolve("w.zip"), new byte[]{7});
        for (long declared : new long[]{99, 101}) {
            assertThrows(StreamImport.SizeMismatchException.class, () -> StreamImport.copy(
                    new ByteArrayInputStream(data(100)), target, declared, () -> false, null));
            assertArrayEquals(new byte[]{7}, Files.readAllBytes(target));
            assertOnly(dir, "w.zip");
        }
    }

    private static void assertOnly(Path dir, String... names) throws IOException {
        try (Stream<Path> s = Files.list(dir)) {
            assertEquals(List.of(names), s.map(p -> p.getFileName().toString()).sorted().toList());
        }
    }
}
