package com.tungsten.fcl.activity;

import android.media.MediaPlayer;
import android.view.View;
import android.widget.VideoView;

import java.io.File;

/** Owns the launcher wallpaper decoder on the main thread. */
final class LiveBackgroundPlayer {
    private final VideoView video;
    private String source;
    private MediaPlayer player;
    private boolean resumed;
    private boolean opened;
    private boolean failed;
    private long generation;
    private int savedPosition;
    private float volume = 1f;

    LiveBackgroundPlayer(VideoView video) {
        this.video = video;
        video.setVisibility(View.GONE);
    }

    void setSource(String source) {
        unload();
        this.source = source;
        savedPosition = 0;
        failed = false;
        openIfNeeded();
    }

    void setVolume(float volume) {
        this.volume = volume;
        if (player != null) player.setVolume(volume, volume);
    }

    void resume() {
        resumed = true;
        if (opened) {
            if (player != null) video.start();
        } else {
            openIfNeeded();
        }
    }

    void pause() {
        resumed = false;
        if (opened) {
            if (video.isPlaying()) savedPosition = video.getCurrentPosition();
            video.pause();
        }
    }

    void release() {
        pause();
        unload();
    }

    private void openIfNeeded() {
        if (!resumed || source == null || failed || !new File(source).isFile()) return;

        opened = true;
        long request = ++generation;
        video.setOnPreparedListener(prepared -> {
            if (request != generation) return;
            player = prepared;
            prepared.setLooping(true);
            prepared.setVolume(volume, volume);
            if (savedPosition > 0) video.seekTo(savedPosition);
            if (resumed) video.start();
        });
        video.setOnErrorListener((media, what, extra) -> {
            if (request == generation) {
                failed = true;
                unload();
            }
            return true;
        });
        video.setVideoPath(source);
        if (opened) video.setVisibility(View.VISIBLE);
    }

    private void unload() {
        if (!opened) return;
        opened = false;
        generation++;
        player = null;
        video.setOnPreparedListener(null);
        video.setOnErrorListener(null);
        // A surface recreation can reopen VideoView's URI, even after releasing its decoder.
        video.suspend();
        video.setVideoURI(null);
        video.setVisibility(View.GONE);
    }
}
