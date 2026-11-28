package com.tungsten.fcl.activity;

import android.content.Context;
import android.media.MediaPlayer;
import android.net.Uri;
import android.view.View;
import android.widget.VideoView;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class LiveBackgroundPlayerTest {
    @Test
    public void releaseClearsTheSurfaceSourceAndResumeReopensAtSavedPosition() throws Exception {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        File source = File.createTempFile("wallpaper", ".mp4", context.getCacheDir());
        try {
            instrumentation.runOnMainSync(() -> {
                TrackingVideoView view = new TrackingVideoView(context);
                LiveBackgroundPlayer background = new LiveBackgroundPlayer(view);
                TrackingMedia media = new TrackingMedia();
                try {
                    background.setSource(source.getAbsolutePath());
                    assertEquals(0, view.opens);
                    background.resume();
                    MediaPlayer.OnPreparedListener first = view.prepared;
                    first.onPrepared(media);
                    assertEquals(1, view.starts);
                    view.position = 1835;

                    background.pause();
                    assertFalse(view.isPlaying());
                    assertEquals(0, view.releases);
                    background.resume();
                    assertEquals(1, view.opens);

                    background.release();
                    background.release();
                    assertEquals(1, view.releases);
                    assertNull(view.path);
                    assertEquals(View.GONE, view.getVisibility());
                    first.onPrepared(media);
                    assertEquals(2, view.starts);

                    background.resume();
                    view.prepared.onPrepared(media);
                    assertEquals(2, view.opens);
                    assertEquals(1835, view.seek);
                    assertEquals(3, view.starts);
                } finally {
                    background.release();
                    media.release();
                }
            });
        } finally {
            source.delete();
        }
    }

    @Test
    public void preparationWhilePausedDoesNotStartPlayback() throws Exception {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        File source = File.createTempFile("wallpaper-error", ".mp4", context.getCacheDir());
        try {
            instrumentation.runOnMainSync(() -> {
                TrackingVideoView view = new TrackingVideoView(context);
                LiveBackgroundPlayer background = new LiveBackgroundPlayer(view);
                TrackingMedia media = new TrackingMedia();
                try {
                    background.setVolume(.25f);
                    background.setSource(source.getAbsolutePath());
                    background.resume();
                    background.pause();
                    view.prepared.onPrepared(media);
                    assertEquals(0, view.starts);
                    assertTrue(media.looping);
                    assertEquals(.25f, media.volume, 0f);
                    background.resume();
                    assertEquals(1, view.starts);
                    assertTrue(view.error.onError(media, 1, 0));
                    assertNull(view.path);
                    background.resume();
                    assertEquals(1, view.opens);
                    background.setSource(source.getAbsolutePath());
                    assertEquals(2, view.opens);
                } finally {
                    background.release();
                    media.release();
                }
            });
        } finally {
            source.delete();
        }
    }

    private static final class TrackingVideoView extends VideoView {
        int opens, starts, releases, position, seek;
        boolean playing;
        String path;
        MediaPlayer.OnPreparedListener prepared;
        MediaPlayer.OnErrorListener error;

        TrackingVideoView(Context context) { super(context); }

        @Override public void setVideoPath(String path) { this.path = path; opens++; }
        @Override public void setVideoURI(Uri uri) { path = uri == null ? null : uri.toString(); }
        @Override public void setOnPreparedListener(MediaPlayer.OnPreparedListener listener) { prepared = listener; }
        @Override public void setOnErrorListener(MediaPlayer.OnErrorListener listener) { error = listener; }
        @Override public void start() { playing = true; starts++; }
        @Override public void pause() { playing = false; }
        @Override public void suspend() { playing = false; releases++; }
        @Override public boolean isPlaying() { return playing; }
        @Override public int getCurrentPosition() { return position; }
        @Override public void seekTo(int millis) { seek = millis; }
    }

    private static final class TrackingMedia extends MediaPlayer {
        boolean looping;
        float volume;

        @Override public void setLooping(boolean looping) { this.looping = looping; }
        @Override public void setVolume(float left, float right) { volume = left; }
    }
}
