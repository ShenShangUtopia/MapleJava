package com.tungsten.fclcore.util;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.net.URI;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.*;

public class CacheETagTest {
    private static final String EARLIER = "Mon, 18 Nov 2024 10:00:00 GMT";
    private static final String LATER = "Tue, 19 Nov 2024 10:00:00 GMT";
    @Rule public TemporaryFolder folder = new TemporaryFolder();
    private Path common;
    private CacheRepository cache;

    @Before public void setup() {
        common = folder.getRoot().toPath();
        cache = openCache();
    }

    @Test public void newValidatorForSameBytesKeepsTheCachedFile() throws Exception {
        cache.cacheText("unchanged", reply("one", "\"first\"", EARLIER));
        cache.cacheText("unchanged", reply("one", "\"second\"", LATER));
        CacheRepository reopened = openCache();
        assertCached(reopened, "one", "unchanged", "\"second\"");
    }

    @Test public void updatingOneUrlKeepsTheContentUsedByAnotherUrl() throws Exception {
        cache.cacheText("shared", reply("one", "\"old\"", EARLIER));
        cache.cacheText("shared", reply("two", "\"mirror\"", EARLIER));
        cache.cacheText("replacement", reply("one", "\"new\"", LATER));
        CacheRepository reopened = openCache();
        assertCached(reopened, "one", "replacement", "\"new\"");
        assertCached(reopened, "two", "shared", "\"mirror\"");
        reopened.removeRemoteEntry(reply("one", null, null));
        URLConnection next = reply("one", null, null);
        reopened.injectConnection(next);
        assertNull(next.getRequestProperty("If-None-Match"));
        assertCached(reopened, "two", "shared", "\"mirror\"");
    }

    @Test public void freshResponseWithoutLastModifiedReplacesTheValidator() throws Exception {
        cache.cacheText("old", reply("one", "\"old\"", null));
        cache.cacheText("new", reply("one", "\"new\"", null));
        assertCached(openCache(), "one", "new", "\"new\"");
    }

    @Test public void anOlderDatedResponseDoesNotReplaceANewerEntry() throws Exception {
        cache.cacheText("new", reply("one", "\"new\"", LATER));
        cache.cacheText("old", reply("one", "\"old\"", EARLIER));
        assertCached(openCache(), "one", "new", "\"new\"");
    }

    private CacheRepository openCache() {
        CacheRepository repository = new CacheRepository();
        repository.changeDirectory(common);
        return repository;
    }

    private static void assertCached(CacheRepository repository, String id, String text, String tag) throws Exception {
        URLConnection request = reply(id, null, null);
        repository.injectConnection(request);
        assertEquals(tag, request.getRequestProperty("If-None-Match"));
        assertArrayEquals(text.getBytes(StandardCharsets.UTF_8),
                Files.readAllBytes(repository.getCachedRemoteFile(request)));
    }

    private static URLConnection reply(String id, String tag, String modified) throws Exception {
        return new URLConnection(URI.create("https://example.invalid/" + id).toURL()) {
            @Override public void connect() {
                throw new AssertionError("ETag tests must not use the network");
            }

            @Override public String getHeaderField(String name) {
                if ("ETag".equalsIgnoreCase(name)) return tag;
                return "Last-Modified".equalsIgnoreCase(name) ? modified : null;
            }
        };
    }
}
