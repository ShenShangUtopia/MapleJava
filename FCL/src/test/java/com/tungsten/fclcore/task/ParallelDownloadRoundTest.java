package com.tungsten.fclcore.task;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;

import static org.junit.Assert.*;

public class ParallelDownloadRoundTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    @Test public void runtimeFailureCannotPassWhenTailAlreadySetTheFullLength() throws Exception {
        Path staged = folder.newFile("download.part").toPath();
        try (RandomAccessFile file = new RandomAccessFile(staged.toFile(), "rw")) {
            file.seek(3);
            file.write(new byte[]{2, 4, 6});
        }
        assertEquals(6, Files.size(staged));
        FileDownloadTask.ChunkState head = new FileDownloadTask.ChunkState(0, 2);
        FileDownloadTask.ChunkState tail = completeChunk(3, 5);
        RuntimeException failure = new IllegalStateException("test chunk stopped");
        IOException result = FileDownloadTask.awaitChunkRound(
                Arrays.asList(failedChunk(failure), CompletableFuture.completedFuture(null)),
                Arrays.asList(head, tail));
        assertNotNull("full file length must not hide the missing head", result);
        assertSame(failure, result.getCause());
    }

    @Test public void nominallySuccessfulFutureStillRequiresItsWholeRange() throws Exception {
        FileDownloadTask.ChunkState partial = new FileDownloadTask.ChunkState(0, 999);
        partial.pos.set(999);
        assertNotNull(FileDownloadTask.awaitChunkRound(
                Collections.singletonList(CompletableFuture.completedFuture(null)),
                Collections.singletonList(partial)));
    }

    @Test public void completeChunksAndRecoverableIoFailureKeepTheirExistingMeaning() throws Exception {
        FileDownloadTask.ChunkState complete = completeChunk(10, 19);
        assertNull(FileDownloadTask.awaitChunkRound(
                Collections.singletonList(CompletableFuture.completedFuture(null)),
                Collections.singletonList(complete)));
        IOException timeout = new IOException("test timeout");
        assertSame(timeout, FileDownloadTask.awaitChunkRound(
                Collections.singletonList(failedChunk(timeout)),
                Collections.singletonList(new FileDownloadTask.ChunkState(10, 19))));
    }

    @Test public void cancellationStillStopsTheRestOfTheRound() {
        CompletableFuture<Void> unfinished = new CompletableFuture<>();
        assertThrows(CancellationException.class, () -> FileDownloadTask.awaitChunkRound(
                Arrays.asList(failedChunk(new CancellationException()), unfinished),
                Collections.emptyList()));
        assertTrue(unfinished.isCancelled());
    }

    @Test public void fatalWorkerErrorIsNotRetriedAndOtherWorkersAreCancelled() {
        AssertionError failure = new AssertionError("test fatal worker failure");
        CompletableFuture<Void> unfinished = new CompletableFuture<>();
        assertSame(failure, assertThrows(AssertionError.class, () -> FileDownloadTask.awaitChunkRound(
                Arrays.asList(failedChunk(failure), unfinished), Collections.emptyList())));
        assertTrue(unfinished.isCancelled());
    }

    private static FileDownloadTask.ChunkState completeChunk(long start, long end) {
        FileDownloadTask.ChunkState chunk = new FileDownloadTask.ChunkState(start, end);
        chunk.pos.set(end + 1);
        return chunk;
    }

    private static CompletableFuture<Void> failedChunk(Throwable failure) {
        CompletableFuture<Void> future = new CompletableFuture<>();
        future.completeExceptionally(failure);
        return future;
    }
}
