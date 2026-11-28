package com.tungsten.fclcore.task;

import com.tungsten.fclcore.util.Hex;
import com.tungsten.fclcore.util.io.ChecksumMismatchException;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;

import static org.junit.Assert.*;

public class ParallelRevisionIntegrityTest {
    private static final int REMAINING = 3 * 1024 * 1024;
    private static final int TOTAL = 2 * REMAINING;
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    @Test public void sameLengthRevisionsCannotBeJoinedWithoutAWholeFileHash() throws Exception {
        byte[] firstRevision = revision((byte) 5);
        byte[] laterRevision = revision((byte) 7);
        byte[] combined = firstRevision.clone();
        System.arraycopy(laterRevision, REMAINING, combined, REMAINING, REMAINING);
        assertFalse(Arrays.equals(firstRevision, combined));
        assertFalse(Arrays.equals(laterRevision, combined));

        Path temporary = Files.write(folder.newFile("combined.part").toPath(), combined);
        Path destination = folder.getRoot().toPath().resolve("download.jar");
        if (FileDownloadTask.shouldResumeInParallel(REMAINING, null, null))
            FileDownloadTask.publishDownload(temporary, destination, null, null, null, null);
        assertFalse("a mixed revision must not become the official download", Files.exists(destination));
    }

    @Test public void trustedWholeFileHashAllowsParallelResumeAndRejectsMixedBytes() throws Exception {
        byte[] expected = revision((byte) 5);
        byte[] combined = expected.clone();
        Arrays.fill(combined, REMAINING, TOTAL, (byte) 7);
        String hash = Hex.encodeHex(MessageDigest.getInstance("SHA-256").digest(expected));
        FileDownloadTask.IntegrityCheck integrity = new FileDownloadTask.IntegrityCheck("SHA-256", hash);
        assertTrue(FileDownloadTask.shouldResumeInParallel(REMAINING, integrity, null));
        assertFalse(FileDownloadTask.shouldResumeInParallel(1024, integrity, null));

        Path temporary = Files.write(folder.newFile("combined.part").toPath(), combined);
        Path destination = folder.getRoot().toPath().resolve("download.jar");
        MessageDigest actual = integrity.createDigest();
        actual.update(combined);
        assertThrows(ChecksumMismatchException.class, () ->
                FileDownloadTask.publishDownload(temporary, destination, integrity, actual, null, null));
        assertFalse(Files.exists(destination));
    }

    @Test public void mirrorWholeFileHashAllowsParallelResume() {
        assertTrue(FileDownloadTask.shouldResumeInParallel(
                REMAINING, null, "aabbccddeeff0011223344556677889900aabbcc"));
    }

    private static byte[] revision(byte value) {
        byte[] bytes = new byte[TOTAL];
        Arrays.fill(bytes, value);
        return bytes;
    }
}
