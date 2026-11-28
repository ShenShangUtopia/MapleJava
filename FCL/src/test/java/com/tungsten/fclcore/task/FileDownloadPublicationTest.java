package com.tungsten.fclcore.task;

import com.tungsten.fclcore.util.Hex;
import com.tungsten.fclcore.util.io.ChecksumMismatchException;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;

import static org.junit.Assert.*;

public class FileDownloadPublicationTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    private static final byte[] ORIGINAL = {1, 2, 3};
    private static final byte[] INCOMING = {7, 8, 9};

    @Test public void wrongExplicitChecksumPreservesExistingFile() throws Exception {
        Path target = Files.write(folder.getRoot().toPath().resolve("library.jar"), ORIGINAL);
        Path temporary = Files.write(folder.newFile("staged.part").toPath(), INCOMING);
        FileDownloadTask.IntegrityCheck check = new FileDownloadTask.IntegrityCheck("SHA-256", hash("SHA-256", ORIGINAL));
        assertThrows(ChecksumMismatchException.class,
                () -> FileDownloadTask.publishDownload(temporary, target, check, digest("SHA-256"), null, null));
        assertArrayEquals(ORIGINAL, Files.readAllBytes(target));
    }

    @Test public void wrongMirrorChecksumDoesNotPublishMissingFile() throws Exception {
        Path target = folder.getRoot().toPath().resolve("asset");
        Path temporary = Files.write(folder.newFile("staged.part").toPath(), INCOMING);
        String expected = hash("SHA-1", ORIGINAL);
        assertThrows(ChecksumMismatchException.class,
                () -> FileDownloadTask.publishDownload(temporary, target, null, null, expected, digest("SHA-1")));
        assertFalse(Files.exists(target));
    }

    @Test public void matchingChecksumPublishesNewBytesAndConsumesStagingFile() throws Exception {
        Path target = Files.write(folder.getRoot().toPath().resolve("library.jar"), ORIGINAL);
        Path temporary = Files.write(folder.newFile("staged.part").toPath(), INCOMING);
        FileDownloadTask.IntegrityCheck check = new FileDownloadTask.IntegrityCheck("SHA-256", hash("SHA-256", INCOMING));
        FileDownloadTask.publishDownload(temporary, target, check, digest("SHA-256"), null, null);
        assertArrayEquals(INCOMING, Files.readAllBytes(target));
        assertFalse(Files.exists(temporary));
    }

    @Test public void matchingMirrorChecksumPublishesNewFile() throws Exception {
        Path target = folder.getRoot().toPath().resolve("asset");
        Path temporary = Files.write(folder.newFile("staged.part").toPath(), INCOMING);
        FileDownloadTask.publishDownload(temporary, target, null, null, hash("SHA-1", INCOMING), digest("SHA-1"));
        assertArrayEquals(INCOMING, Files.readAllBytes(target));
        assertFalse(Files.exists(temporary));
    }

    private static MessageDigest digest(String algorithm) throws Exception {
        MessageDigest digest = MessageDigest.getInstance(algorithm);
        digest.update(INCOMING);
        return digest;
    }

    private static String hash(String algorithm, byte[] bytes) throws Exception {
        return Hex.encodeHex(MessageDigest.getInstance(algorithm).digest(bytes));
    }
}
