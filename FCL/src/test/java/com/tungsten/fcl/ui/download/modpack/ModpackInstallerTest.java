package com.tungsten.fcl.ui.download.modpack;

import com.tungsten.fcl.R;
import com.tungsten.fclcore.mod.ModpackCompletionException;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.URL;
import com.tungsten.fclcore.mod.server.ServerModpackManifest;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ModpackInstallerTest {
    @Test public void manifestRoutingReadsOnlyTheLastPathSegment() throws Exception {
        String base = "https://example.invalid/packs/server-manifest.json";
        for (String suffix : new String[]{"", "?download=1", "#section", "?download=1#section"}) {
            assertTrue(ModpackSelectionPage.isServerManifest(new URL(base + suffix)));
        }
        assertFalse(ModpackSelectionPage.isServerManifest(new URL("https://example.invalid/archive.zip?file=server-manifest.json")));
        assertFalse(ModpackSelectionPage.isServerManifest(new URL("https://example.invalid/old-server-manifest.json")));
    }

    @Test public void failedManifestRequestShowsDownloadError() {
        assertEquals(R.string.maple_modpack_manifest_download_failed,
                ModpackSelectionPage.manifestFailureMessage(false, null));
        assertEquals(R.string.modpack_type_server_malformed, ModpackSelectionPage.manifestFailureMessage(true, null));
        assertEquals(0, ModpackSelectionPage.manifestFailureMessage(true, new ServerModpackManifest()));
    }

    @Test public void dependencyProblemsUseFailureMessages() {
        assertEquals(R.string.maple_modpack_incomplete,
                ModpackInstaller.dependencyFailureMessage(new ModpackCompletionException(new IOException())));
        assertEquals(R.string.maple_modpack_incomplete,
                ModpackInstaller.dependencyFailureMessage(new ModpackCompletionException()));
        assertEquals(R.string.modpack_type_curse_not_found,
                ModpackInstaller.dependencyFailureMessage(new ModpackCompletionException(new FileNotFoundException())));
        assertEquals(0, ModpackInstaller.dependencyFailureMessage(new IOException()));
        assertEquals(0, ModpackInstaller.dependencyFailureMessage(null));
    }
}
