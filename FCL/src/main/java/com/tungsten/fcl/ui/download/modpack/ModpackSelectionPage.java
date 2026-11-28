package com.tungsten.fcl.ui.download.modpack;

import android.content.Context;
import android.view.View;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatDialog;

import com.tungsten.fcl.R;
import com.tungsten.fcl.activity.MainActivity;
import com.tungsten.fcl.setting.Profile;
import com.tungsten.fcl.ui.TaskDialog;
import com.tungsten.fcl.ui.UIManager;
import com.tungsten.fcl.util.TaskCancellationAction;
import com.tungsten.fclauncher.utils.FCLPath;
import com.tungsten.fclcore.mod.server.ServerModpackManifest;
import com.tungsten.fclcore.task.AsyncTaskExecutor;
import com.tungsten.fclcore.task.FileDownloadTask;
import com.tungsten.fclcore.task.GetTask;
import com.tungsten.fclcore.task.Schedulers;
import com.tungsten.fclcore.util.gson.JsonUtils;
import com.tungsten.fcllibrary.component.ui.FCLPage;
import com.tungsten.fcllibrary.component.view.FCLLinearLayout;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.util.ArrayList;

public class ModpackSelectionPage extends FCLPage implements View.OnClickListener {

    private final Profile profile;
    private final String updateVersion;

    private FCLLinearLayout local;
    private FCLLinearLayout remote;

    public ModpackSelectionPage(Context context, int id, Profile profile, String updateVersion) {
        super(context, id, R.layout.page_modpack_selection);
        this.profile = profile;
        this.updateVersion = updateVersion;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        local = findViewById(R.id.local);
        remote = findViewById(R.id.remote);

        local.setOnClickListener(this);
        remote.setOnClickListener(this);
    }

    private void onChooseLocalFile() {
        ArrayList<String> suffix = new ArrayList<>();
        suffix.add(".zip");
        suffix.add(".mrpack");
        suffix.add(".7z");
        suffix.add(".rar");
        MainActivity.getInstance().fileLauncher.launchSingleSelection(null, suffix, files -> {
            if (files == null) return;
            File selectedFile = files.get(0).toFile(getActivity(), new File(FCLPath.CACHE_DIR));
            Schedulers.androidUIThread().execute(() -> {
                LocalModpackPage page = new LocalModpackPage(getContext(), FCLPage.PAGE_ID_TEMP, profile, updateVersion, selectedFile);
                if (updateVersion == null) {
                    UIManager.getInstance().getDownloadUI().dismissCurrentTempPage();
                    UIManager.getInstance().getDownloadUI().showTempPage(page);
                } else {
                    UIManager.getInstance().getManageUI().dismissCurrentTempPage();
                    UIManager.getInstance().getManageUI().showTempPage(page);
                }
            });
        });
    }

    private AsyncTaskExecutor activeDownload;
    private boolean removed;

    @Override public void onRemoved(boolean hostDestroyed) {
        removed = true;
        if (activeDownload != null) activeDownload.cancel();
    }

    private boolean canPresent(AsyncTaskExecutor executor) {
        if (removed || executor.isCancelled() || getActivity().isFinishing()
                || getActivity().isDestroyed() || !isShowing()) return false;
        var manager = ((MainActivity) getActivity()).getUiManager();
        return manager.getCurrentUI() == (updateVersion == null ? manager.getDownloadUI() : manager.getManageUI());
    }

    private boolean replaceSelection(FCLPage next) {
        var manager = ((MainActivity) getActivity()).getUiManager();
        if (updateVersion == null) {
            var download = manager.getDownloadUI();
            if (!download.dismissTempPage(this)) return false;
            download.showTempPage(next);
        } else {
            var manage = manager.getManageUI();
            if (!manage.dismissTempPage(this)) return false;
            manage.showTempPage(next);
        }
        return true;
    }

    private void downloadArchive(URL url) throws IOException {
        if (removed || activeDownload != null) return;
        File archive = File.createTempFile("maple-import-", ".zip", getContext().getCacheDir());
        try {
            TaskDialog progress = new TaskDialog(getContext(), new TaskCancellationAction(AppCompatDialog::dismiss));
            progress.setTitle(getContext().getString(R.string.message_downloading));
            AsyncTaskExecutor executor = new AsyncTaskExecutor(new FileDownloadTask(url, archive, null));
            progress.setExecutor(executor);
            progress.show();
            executor.start();
            activeDownload = executor;
            executor.whenFinished((success, error) -> Schedulers.androidUIThread().execute(() -> {
                activeDownload = null;
                LocalModpackPage page = null;
                boolean handedOff = false;
                try {
                    if (!canPresent(executor)) return;
                    if (!Boolean.TRUE.equals(success)) {
                        Toast.makeText(getContext(), R.string.maple_modpack_download_failed, Toast.LENGTH_LONG).show();
                        return;
                    }
                    page = LocalModpackPage.downloaded(getContext(), profile, updateVersion, archive);
                    handedOff = replaceSelection(page);
                } catch (IOException failure) {
                    Toast.makeText(getContext(), R.string.maple_modpack_download_failed, Toast.LENGTH_LONG).show();
                } finally {
                    if (!handedOff) {
                        if (page == null) archive.delete();
                        else page.disposeImport(false);
                    }
                }
            }));
        } catch (RuntimeException failure) {
            archive.delete();
            throw new IOException(getContext().getString(R.string.maple_modpack_download_failed), failure);
        }
    }

    private void downloadManifest(URL url) {
        if (removed || activeDownload != null) return;
        GetTask request = new GetTask(url);
        TaskDialog progress = new TaskDialog(getContext(), new TaskCancellationAction(AppCompatDialog::dismiss));
        progress.setTitle(getContext().getString(R.string.message_downloading));
        AsyncTaskExecutor executor = new AsyncTaskExecutor(request);
        progress.setExecutor(executor);
        progress.show();
        executor.start();
        activeDownload = executor;
        executor.whenFinished((success, error) -> Schedulers.androidUIThread().execute(() -> {
            activeDownload = null;
            onManifestFinished(executor, Boolean.TRUE.equals(success), request.getResult());
        }));
    }

    protected void onManifestFinished(AsyncTaskExecutor executor, boolean success, String result) {
        if (!canPresent(executor)) return;
        ServerModpackManifest manifest = success
                ? JsonUtils.fromMaybeMalformedJson(result, ServerModpackManifest.class) : null;
        int message = manifestFailureMessage(success, manifest);
        if (message != 0) {
            Toast.makeText(getContext(), message, Toast.LENGTH_LONG).show();
            return;
        }
        replaceSelection(new RemoteModpackPage(getContext(), FCLPage.PAGE_ID_TEMP, profile, updateVersion, manifest));
    }

    private void onChooseRemoteFile() {
        ModpackUrlDialog dialog = new ModpackUrlDialog(getContext(), urlString -> {
            try {
                URL url = new URL(urlString);
                if (isServerManifest(url)) {
                    downloadManifest(url);
                } else {
                    downloadArchive(url);
                }
            } catch (IOException e) {
                Toast.makeText(getContext(), e.getMessage(), Toast.LENGTH_SHORT).show();
            }
        });
        dialog.show();
    }



    static boolean isServerManifest(URL url) {
        return url.getPath().endsWith("/server-manifest.json");
    }

    static int manifestFailureMessage(boolean success, ServerModpackManifest manifest) {
        if (!success) return R.string.maple_modpack_manifest_download_failed;
        return manifest == null ? R.string.modpack_type_server_malformed : 0;
    }

    @Override
    public void onClick(View v) {
        if (v == local) {
            onChooseLocalFile();
        }
        if (v == remote) {
            onChooseRemoteFile();
        }
    }
}
