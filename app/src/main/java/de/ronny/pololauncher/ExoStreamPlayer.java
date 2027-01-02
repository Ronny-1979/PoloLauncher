package de.ronny.pololauncher;

import android.content.Context;
import android.media.AudioManager;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Metadata;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.extractor.metadata.icy.IcyInfo;

/**
 * Web radio through Media3/ExoPlayer: one connection carries audio AND the station's title (ICY metadata), so no second
 * stream is needed. Created, used and released on the main thread only.
 */
final class ExoStreamPlayer implements StreamPlayer {
    private final ExoPlayer player;
    private final int sessionId;
    private boolean started;
    private boolean released;

    ExoStreamPlayer(Context context, String url, final Events events) {
        Context app = context.getApplicationContext();
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                .setUserAgent("PoloLauncher/" + BuildConfig.VERSION_NAME)
                .setAllowCrossProtocolRedirects(true)   // many stations redirect http -> https
                .setConnectTimeoutMs(10_000)
                .setReadTimeoutMs(15_000);
        int[] ms = BufferModes.ms(PlayerSettings.buffer(app));
        player = new ExoPlayer.Builder(app)
                .setLoadControl(new DefaultLoadControl.Builder().setBufferDurationsMs(ms[0], ms[1], ms[2], ms[3]).build())
                .setMediaSourceFactory(new DefaultMediaSourceFactory(app)
                        .setDataSourceFactory(new DefaultDataSource.Factory(app, http)))
                .build();
        // Audio focus is handled by WebRadioService itself.
        player.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), false);
        int id = 0;
        try {
            AudioManager am = app.getSystemService(AudioManager.class);
            if (am != null) id = am.generateAudioSessionId();
        } catch (RuntimeException ignored) { /* levelling is then simply off */ }
        sessionId = Math.max(0, id);
        if (sessionId > 0) player.setAudioSessionId(sessionId);
        player.addListener(new Player.Listener() {
            @Override public void onPlaybackStateChanged(int state) {
                if (released) return;
                if (state == Player.STATE_BUFFERING) {
                    events.onBuffering(true);
                } else if (state == Player.STATE_READY) {
                    events.onBuffering(false);
                    if (!started) { started = true; events.onPlaying(); }
                } else if (state == Player.STATE_ENDED) {
                    events.onEnded();
                }
            }

            @Override public void onPlayerError(PlaybackException error) {
                if (!released) events.onError(error.getErrorCodeName());
            }

            @Override public void onMetadata(Metadata metadata) {
                if (released) return;
                for (int i = 0; i < metadata.length(); i++) {
                    Metadata.Entry entry = metadata.get(i);
                    if (entry instanceof IcyInfo) {
                        String title = ((IcyInfo) entry).title;
                        if (title != null && !title.trim().isEmpty()) events.onTitle(title.trim());
                    }
                }
            }
        });
        player.setMediaItem(MediaItem.fromUri(url));
        player.setPlayWhenReady(true);
        player.prepare();
    }

    @Override public void pause() { if (!released) player.pause(); }

    @Override public void resume() { if (!released) player.play(); }

    @Override public void setVolume(float volume) { if (!released) player.setVolume(volume); }

    @Override public int audioSessionId() { return sessionId; }

    @Override public void release() {
        if (released) return;
        released = true;
        player.release();
    }
}
