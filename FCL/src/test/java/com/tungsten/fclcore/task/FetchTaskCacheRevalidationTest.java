package com.tungsten.fclcore.task;

import com.tungsten.fclcore.util.CacheRepository;
import com.tungsten.fclcore.util.io.ResponseCodeException;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

public class FetchTaskCacheRevalidationTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    @Test public void anotherNotModifiedAfterUnconditionalRetryFailsInOneAttempt() throws Exception {
        URL url = url("missing");
        CacheRepository repository = repository();
        Reply initial = new Reply(url, 304);
        Reply retry = new Reply(url, 304);
        AtomicInteger retries = new AtomicInteger();
        assertThrows(ResponseCodeException.class, () -> FetchTask.revalidateCachedResponse(
                url, initial, true, repository, ignored -> fail("cache does not exist"), () -> {
                    assertEquals("only one unconditional attempt is allowed", 1, retries.incrementAndGet());
                    return retry;
                }));
        assertEquals(1, retries.get());
        assertTrue(initial.disconnected);
        assertTrue(retry.disconnected);
    }

    @Test public void unsolicitedNotModifiedDoesNotReadCacheOrReconnect() throws Exception {
        URL url = url("unconditional");
        Reply initial = new Reply(url, 304);
        assertThrows(ResponseCodeException.class, () -> FetchTask.revalidateCachedResponse(
                url, initial, false, repository(), ignored -> fail("request sent no validator"), () -> {
                    throw new AssertionError("unsolicited 304 must count as a normal failed attempt");
                }));
        assertTrue(initial.disconnected);
    }

    @Test public void staleRedirectClearsBothValidatorsAndAcceptsFullRetry() throws Exception {
        URL origin = url("origin");
        URL redirect = url("redirect");
        CacheRepository repository = repository();
        repository.cacheText("stale", new Reply(origin, 200));
        Reply initial = new Reply(redirect, 304);
        Reply retry = new Reply(origin, 200);
        assertSame(retry, FetchTask.revalidateCachedResponse(origin, initial, true, repository,
                ignored -> fail("redirect has no cache"), () -> {
                    repository.injectConnection(retry);
                    assertNull(retry.getRequestProperty("If-None-Match"));
                    return retry;
                }));
        assertTrue(initial.disconnected);
        assertFalse(retry.disconnected);
    }

    @Test public void validConditionalCacheAvoidsTheNetworkRetry() throws Exception {
        URL url = url("cached");
        CacheRepository repository = repository();
        repository.cacheBytes(new byte[]{27}, new Reply(url, 200));
        Reply initial = new Reply(url, 304);
        AtomicReference<Path> reused = new AtomicReference<>();
        assertNull(FetchTask.revalidateCachedResponse(url, initial, true, repository, reused::set, () -> {
            throw new AssertionError("a valid cache must avoid retry");
        }));
        assertArrayEquals(new byte[]{27}, Files.readAllBytes(reused.get()));
        assertTrue(initial.disconnected);
    }

    private CacheRepository repository() {
        CacheRepository repository = new CacheRepository();
        repository.changeDirectory(folder.getRoot().toPath());
        return repository;
    }

    private static URL url(String id) throws Exception {
        return URI.create("https://example.invalid/" + id).toURL();
    }

    private static final class Reply extends HttpURLConnection {
        private final int status;
        private boolean disconnected;

        Reply(URL url, int status) {
            super(url);
            this.status = status;
        }

        @Override public int getResponseCode() { return status; }
        @Override public String getHeaderField(String name) { return "ETag".equalsIgnoreCase(name) ? "\"tag\"" : null; }
        @Override public void connect() { throw new AssertionError("network is unavailable in this test"); }
        @Override public void disconnect() { disconnected = true; }
        @Override public boolean usingProxy() { return false; }
    }
}
