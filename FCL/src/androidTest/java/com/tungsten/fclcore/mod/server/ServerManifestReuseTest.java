package com.tungsten.fclcore.mod.server;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.tungsten.fclcore.download.DefaultDependencyManager;
import com.tungsten.fclcore.game.DefaultGameRepository;
import com.tungsten.fclcore.mod.ModpackConfiguration;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import java.util.Collections;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class ServerManifestReuseTest {
    @Rule public TemporaryFolder directory = new TemporaryFolder();

    @Test public void initialInstallReusesManifestAndLaterRefreshFetchesIt() throws Exception {
        DefaultDependencyManager manager = new DefaultDependencyManager(
                new DefaultGameRepository(directory.getRoot()), null, null);
        ServerModpackManifest manifest = new ServerModpackManifest("pack", "", "1", "",
                "https://example.invalid/files", Collections.emptyList(), Collections.emptyList());
        ServerModpackCompletionTask first = ServerModpackCompletionTask.fromDownloadedManifest(manager, "pack", manifest);
        first.preExecute();
        assertTrue(first.getDependents().isEmpty());

        ServerModpackCompletionTask refresh = new ServerModpackCompletionTask(manager, "pack",
                new ModpackConfiguration<>(manifest, ServerModpackRemoteInstallTask.MODPACK_TYPE, "pack", "1",
                        Collections.emptyList()));
        refresh.preExecute();
        assertEquals(1, refresh.getDependents().size());
    }
}
