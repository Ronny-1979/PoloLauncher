package de.ronny.pololauncher;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.os.Process;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.ArrayBlockingQueue;

/**
 * Plays the module's finished audio (16-bit PCM) on its own high-priority thread. Feeding never blocks, so the USB thread
 * keeps up with the stick; playback starts after a short pre-roll and, after an underrun, pre-rolls again.
 */
final class DabAudio {
    private static final int QUEUE_CHUNKS = 128;
    private static final int MAX_SILENCE_MS = 500;
    private static final float LEVEL_STEP = 0.2f;

    private static final class Chunk {
        static final int PCM = 0, AAC = 1, SILENCE = 2;
        final int kind;
        final byte[] data; final int rate; final int channels;
        final byte[] asc;
        Chunk(int kind, byte[] data, int rate, int channels, byte[] asc) {
            this.kind = kind; this.data = data; this.rate = rate; this.channels = channels; this.asc = asc;
        }
    }

    private final ArrayBlockingQueue<Chunk> queue = new ArrayBlockingQueue<>(QUEUE_CHUNKS);
    private volatile Thread worker;
    private volatile AudioTrack track;
    private volatile float targetLevel = 1f;

    /** Queues PCM (16-bit little-endian, interleaved); drops the oldest when full. Call from one thread. */
    void feedPcm(byte[] data, int rate, int channels) { offer(new Chunk(Chunk.PCM, data, rate, channels, null)); }

    /** Queues one DAB+ access unit with its AudioSpecificConfig; decoded to PCM on the audio thread. */
    void feedAac(byte[] asc, byte[] au, int outputRate) { offer(new Chunk(Chunk.AAC, au, outputRate, 2, asc)); }

    /** Queues silence for audio that was lost on air, so the timeline holds. */
    void feedSilence(int ms) { offer(new Chunk(Chunk.SILENCE, null, ms, 0, null)); }

    private synchronized void offer(Chunk c) {
        Thread w = worker;
        if (w == null || !w.isAlive()) {
            worker = new Thread(this::loop, "dab-audio");
            worker.setDaemon(true);
            worker.start();
        }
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
            // No join: the old thread frees its own decoder and track a moment later, a new one gets a track of its own.
            // Waiting here blocked the UI thread on every station change and, inside this lock, the USB thread feeding the audio.
        }
        queue.clear();
    }

    private void loop() {
        try { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO); }
        catch (RuntimeException e) { try { Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO); } catch (RuntimeException ignored) { /* default priority */ } }
        Stream s = new Stream();
        int errors = 0;
        try {
            while (!Thread.currentThread().isInterrupted()) {
                Chunk c = queue.take();
                try {
                    if (c.kind == Chunk.AAC) s.decodeAac(c);
                    else if (c.kind == Chunk.SILENCE) s.silence(c.rate);
                    else s.playPcm(c.data, c.data.length, c.rate, c.channels);
                } catch (RuntimeException error) {
                    errors++;
                    if (errors <= 5 || errors % 100 == 0) DiagLog.add("DAB: Audiofehler " + error.getClass().getSimpleName() + ": " + error.getMessage());
                    s.release();
                    s = new Stream();
                }
            }
        } catch (InterruptedException ignored) {
            /* released */
        } finally {
            s.release();
        }
    }

    /** Decoder and track state; only touched by the audio thread. */
    private final class Stream {
        private AudioTrack own;
        private int rate, channels, prerollBytes, buffered, underruns;
        private float level = 1f;
        private short[] shorts = new short[0];
        private MediaCodec codec;
        private byte[] asc;
        private final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        private long pts;
        private byte[] pcm = new byte[0];
        private final LoudnessLeveler leveler = new LoudnessLeveler();

        void silence(int ms) {
            if (own == null || rate == 0) return;
            int n = (int) ((long) rate * Math.max(0, Math.min(ms, MAX_SILENCE_MS)) / 1000 * channels);
            if (shorts.length < n) shorts = new short[n];
            java.util.Arrays.fill(shorts, 0, n, (short) 0);
            writeShorts(n);
        }

        void playPcm(byte[] data, int len, int r, int ch) {
            if (own == null || r != rate || ch != channels) openTrack(r, ch);
            int n = len / 2;
            if (shorts.length < n) shorts = new short[n];
            ByteBuffer.wrap(data, 0, len).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts, 0, n);
            writeShorts(n);
        }

        void decodeAac(Chunk c) {
            if (codec == null || !java.util.Arrays.equals(asc, c.asc)) configure(c.asc, c.rate);
            MediaCodec m = codec;
            if (m == null) return;
            int i = m.dequeueInputBuffer(20_000);
            if (i >= 0) {
                ByteBuffer in = m.getInputBuffer(i);
                in.clear();
                in.put(c.data);
                m.queueInputBuffer(i, 0, c.data.length, pts, 0);
                pts += 960L * 1_000_000 / c.rate * 2;
            }
            drain();
        }

        private void configure(byte[] newAsc, int outputRate) {
            dropCodec();
            String name = pickDecoder();
            if (name == null) throw new IllegalStateException("kein AAC-Decoder");
            MediaFormat fmt = MediaFormat.createAudioFormat("audio/mp4a-latm", outputRate, 2);
            fmt.setByteBuffer("csd-0", ByteBuffer.wrap(newAsc));
            fmt.setInteger(MediaFormat.KEY_IS_ADTS, 0);
            try {
                MediaCodec m = MediaCodec.createByCodecName(name);
                m.configure(fmt, null, null, 0);
                m.start();
                codec = m;
            } catch (java.io.IOException e) {
                throw new IllegalStateException("AAC-Decoder: " + e.getMessage());
            }
            asc = newAsc.clone();
            DiagLog.add("DAB: AAC-Decoder " + name);
        }

        private String pickDecoder() {
            String fallback = null;
            for (MediaCodecInfo ci : new MediaCodecList(MediaCodecList.ALL_CODECS).getCodecInfos()) {
                if (ci.isEncoder()) continue;
                for (String t : ci.getSupportedTypes()) {
                    if (!t.equalsIgnoreCase("audio/mp4a-latm")) continue;
                    if (ci.getName().equals("c2.android.aac.decoder")) return ci.getName();
                    if (ci.getName().equals("OMX.google.aac.decoder")) fallback = ci.getName();
                    else if (fallback == null) fallback = ci.getName();
                }
            }
            return fallback;
        }

        private void drain() {
            MediaCodec m = codec;
            if (m == null) return;
            while (true) {
                int o = m.dequeueOutputBuffer(info, 0);
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat f = m.getOutputFormat();
                    openTrack(f.getInteger(MediaFormat.KEY_SAMPLE_RATE), f.getInteger(MediaFormat.KEY_CHANNEL_COUNT));
                } else if (o >= 0) {
                    ByteBuffer b = m.getOutputBuffer(o);
                    if (pcm.length < info.size) pcm = new byte[info.size];
                    b.position(info.offset);
                    b.get(pcm, 0, info.size);
                    m.releaseOutputBuffer(o, false);
                    if (own != null) playPcm(pcm, info.size, rate, channels);
                } else {
                    return;
                }
            }
        }

        private void dropCodec() {
            MediaCodec m = codec;
            codec = null;
            asc = null;
            if (m != null) {
                try { m.stop(); } catch (RuntimeException ignored) { /* ignore */ }
                try { m.release(); } catch (RuntimeException ignored) { /* ignore */ }
            }
        }

        private void openTrack(int r, int ch) {
            if (own != null) { try { own.release(); } catch (RuntimeException ignored) { /* ignore */ } }
            rate = r;
            channels = ch;
            leveler.reset();
            int mask = ch == 1 ? AudioFormat.CHANNEL_OUT_MONO : AudioFormat.CHANNEL_OUT_STEREO;
            int bytesPerSec = r * ch * 2;
            int min = AudioTrack.getMinBufferSize(r, mask, AudioFormat.ENCODING_PCM_16BIT);
            int bufferMode = PlayerSettings.dabBufferCached();
            prerollBytes = bytesPerSec * BufferModes.dabPrerollMs(bufferMode) / 1000;
            buffered = 0;
            own = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setAudioFormat(new AudioFormat.Builder().setSampleRate(r).setChannelMask(mask)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                    .setBufferSizeInBytes(Math.max(min * 4, bytesPerSec * BufferModes.dabBufferMs(bufferMode) / 1000))
                    .setTransferMode(AudioTrack.MODE_STREAM).build();
            own.setVolume(level);
            track = own;
            DiagLog.add("DAB: AudioTrack " + r + " Hz, " + ch + " Kanäle, Puffer " + BufferModes.LABELS[bufferMode]);
        }

        private void writeShorts(int n) {
            if (own == null) return;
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
            leveler.process(shorts, n, channels, rate, LoudnessSetting.cached());
            own.write(shorts, 0, n);
            if (own.getPlayState() != AudioTrack.PLAYSTATE_PLAYING) {
                buffered += n * 2;
                if (buffered >= prerollBytes) { own.play(); underruns = own.getUnderrunCount(); }
            }
        }

        void release() {
            dropCodec();
            AudioTrack t = own;
            own = null;
            if (t != null) {
                try { t.stop(); } catch (RuntimeException ignored) { /* ignore */ }
                try { t.release(); } catch (RuntimeException ignored) { /* ignore */ }
            }
            if (track == t) track = null;
        }
    }
}
