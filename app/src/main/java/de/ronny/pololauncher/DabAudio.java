package de.ronny.pololauncher;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Process;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.ArrayBlockingQueue;

/**
 * Plays the module's finished audio (16-bit PCM) on its own high-priority thread. Feeding never blocks, so the USB thread
 * keeps up with the stick; playback starts after a short pre-roll and, after an underrun, pre-rolls again.
 */
final class DabAudio {
    private static final int PREROLL_MS = 400;
    private static final int BUFFER_MS = 1000;
    private static final int QUEUE_CHUNKS = 64;
    private static final float LEVEL_STEP = 0.2f;

    private static final class Chunk {
        final byte[] data; final int rate; final int channels;
        Chunk(byte[] data, int rate, int channels) { this.data = data; this.rate = rate; this.channels = channels; }
    }

    private final ArrayBlockingQueue<Chunk> queue = new ArrayBlockingQueue<>(QUEUE_CHUNKS);
    private volatile Thread worker;
    private volatile AudioTrack track;
    private volatile float targetLevel = 1f;

    /** Queues one chunk; drops the oldest when full. Call from one thread. */
    synchronized void feedPcm(byte[] data, int rate, int channels) {
        Thread w = worker;
        if (w == null || !w.isAlive()) {
            worker = new Thread(this::loop, "dab-audio");
            worker.setDaemon(true);
            worker.start();
        }
        Chunk c = new Chunk(data, rate, channels);
        if (!queue.offer(c)) { queue.poll(); queue.offer(c); }
    }

    /** 0..1, faded on the audio thread (a call: 0, a navigation prompt: ducked). */
    void setLevel(float level) { targetLevel = Math.max(0f, Math.min(1f, level)); }

    /** Stops now: silences at once and frees the track. */
    synchronized void release() {
        Thread w = worker;
        worker = null;
        if (w != null) {
            w.interrupt();
            AudioTrack t = track;
            if (t != null) { try { t.pause(); t.flush(); } catch (RuntimeException ignored) { /* already gone */ } }
            try { w.join(1000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
        queue.clear();
    }

    private void loop() {
        try { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO); }
        catch (RuntimeException e) { try { Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO); } catch (RuntimeException ignored) { /* default priority */ } }
        AudioTrack own = null;
        int rate = 0, channels = 0, prerollBytes = 0, buffered = 0, underruns = 0;
        float level = 1f;
        short[] shorts = new short[0];
        try {
            while (!Thread.currentThread().isInterrupted()) {
                Chunk c = queue.take();
                try {
                    if (own == null || c.rate != rate || c.channels != channels) {
                        if (own != null) { try { own.release(); } catch (RuntimeException ignored) { /* ignore */ } }
                        rate = c.rate; channels = c.channels;
                        int mask = channels == 1 ? AudioFormat.CHANNEL_OUT_MONO : AudioFormat.CHANNEL_OUT_STEREO;
                        int bytesPerSec = rate * channels * 2;
                        int min = AudioTrack.getMinBufferSize(rate, mask, AudioFormat.ENCODING_PCM_16BIT);
                        prerollBytes = bytesPerSec * PREROLL_MS / 1000;
                        buffered = 0;
                        own = new AudioTrack.Builder()
                                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                                .setAudioFormat(new AudioFormat.Builder().setSampleRate(rate).setChannelMask(mask)
                                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                                .setBufferSizeInBytes(Math.max(min * 4, bytesPerSec * BUFFER_MS / 1000))
                                .setTransferMode(AudioTrack.MODE_STREAM).build();
                        own.setVolume(level);
                        track = own;
                        DiagLog.add("DAB: AudioTrack " + rate + " Hz, " + channels + " Kanäle");
                    }
                    float target = targetLevel;
                    if (level != target) {
                        level = level < target ? Math.min(target, level + LEVEL_STEP) : Math.max(target, level - LEVEL_STEP);
                        own.setVolume(level);
                    }
                    if (own.getPlayState() == AudioTrack.PLAYSTATE_PLAYING && own.getUnderrunCount() != underruns) {
                        underruns = own.getUnderrunCount();
                        own.pause();
                        buffered = 0;
                        DiagLog.add("DAB: Audio-Unterbrechung, puffere neu");
                    }
                    int n = c.data.length / 2;
                    if (shorts.length < n) shorts = new short[n];
                    ByteBuffer.wrap(c.data).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts, 0, n);
                    own.write(shorts, 0, n);
                    if (own.getPlayState() != AudioTrack.PLAYSTATE_PLAYING) {
                        buffered += c.data.length;
                        if (buffered >= prerollBytes) { own.play(); underruns = own.getUnderrunCount(); }
                    }
                } catch (RuntimeException error) {
                    DiagLog.add("DAB: Audiofehler " + error.getClass().getSimpleName() + ": " + error.getMessage());
                    if (own != null) { try { own.release(); } catch (RuntimeException ignored) { /* ignore */ } own = null; }
                }
            }
        } catch (InterruptedException ignored) {
            /* released */
        } finally {
            if (own != null) { try { own.stop(); } catch (RuntimeException ignored) { /* ignore */ } try { own.release(); } catch (RuntimeException ignored) { /* ignore */ } }
            if (track == own) track = null;
        }
    }
}
