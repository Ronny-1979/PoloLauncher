package de.ronny.pololauncher;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * The Si4684 DAB module (Eonon A503, XFA-DAB220; USB 1a86:5537). The module scans, keeps the station list, decodes and
 * follows services by itself and delivers finished audio (s16le stereo 48 kHz), text and slides.
 *
 * Commands go out on endpoint 0x01; replies and events come in on 0x82 (one reader thread, which also answers them
 * the way DABdream+ does: a status asks for the next status, "new text" asks for the text); audio comes in on 0x81 (a
 * second thread). Protocol and sequences are those documented by the DABplay+ project (MIT, docs/protocol-si4684.md).
 * Plain Java without Android types, so the JVM tests can drive it with a simulated module.
 */
final class DabTuner extends DabReceiver {
    static final int VID = 0x1A86;
    static final int PID = 0x5537;
    static final int EP_COMMANDS = 0x01;
    static final int EP_AUDIO = 0x81;
    static final int EP_REPLIES = 0x82;
    private static final int MAX_SLIDE_BYTES = 512 * 1024;
    private static final long NO_PROGRESS_MS = 30_000L;

    interface Transport {
        int write(int endpoint, byte[] data, int timeoutMs) throws IOException;
        int read(int endpoint, byte[] buffer, int timeoutMs) throws IOException;
        void close();
    }

    interface Listener {
        /** 16-bit little-endian interleaved PCM, whole sample frames; always from the same thread. */
        void onPcm(byte[] data, int sampleRate, int channels);
        default void onStarted() {}
        default void onServiceNotFound() {}
        default void onText(String text) {}
        default void onSlide(byte[] bytes) {}
        /** One AAC access unit with its AudioSpecificConfig (sticks that deliver the raw broadcast). */
        default void onAac(byte[] asc, byte[] accessUnit, int outputRate) {}
        /** Audio that was lost on air: play this many milliseconds of silence to keep time. */
        default void onSilence(int ms) {}
    }

    interface ScanProgress { void onProgress(int percent, int found); }
    interface Sleeper { void sleep(long ms) throws InterruptedException; }
    interface Clock { long nowMs(); }
    interface Log { void line(String text); }

    private final Transport t;
    private final Listener listener;
    private final Log log;
    private final Sleeper sleeper;
    private final Clock clock;
    private final boolean threads;
    private final Runnable audioThreadInit;

    private final Object lock = new Object();
    private final Object writeLock = new Object();
    private final DabFrames.Parser parser = new DabFrames.Parser(this::onFrame);
    private Thread replyThread;
    private Thread audioThread;
    private volatile boolean closed;

    // all guarded by lock
    private String version;
    private boolean ackSeen;
    private long resolvingSid = -1;
    private int resolvingCid = -1;
    private int resolvedIdx = -1;
    private DabEntry current;
    private boolean decoding;
    private boolean scanning;
    private boolean scanListPending;
    private long lastProgressAt;
    private List<DabEntry> scanResult;
    private ScanProgress scanProgress;
    private int level;
    private boolean levelKnown;
    private boolean linkInfo;
    private volatile long lastRxAt;
    private long lastHeartbeatAt;
    private final ByteArrayOutputStream slide = new ByteArrayOutputStream();
    private int slideTag = -1;
    private int slideSeq;
    private byte[] pcmTail = new byte[0];      // audio thread only
    private volatile boolean dropTail;
    private String description = "Si4684-Modul";

    private final byte[] replyBuf = new byte[4096];
    private final byte[] audioBuf = new byte[16384];

    private DabTuner(Transport t, Listener listener, Log log, Sleeper sleeper, Clock clock, boolean threads, Runnable audioThreadInit) {
        this.t = t;
        this.listener = listener;
        this.log = log;
        this.sleeper = sleeper;
        this.clock = clock;
        this.threads = threads;
        this.audioThreadInit = audioThreadInit;
    }

    /** Starts the reader threads and runs the init sequence. */
    static DabTuner open(Transport t, Listener listener, Log log, Runnable audioThreadInit) throws InterruptedException {
        DabTuner m = new DabTuner(t, listener, log, Thread::sleep, System::currentTimeMillis, true, audioThreadInit);
        try { m.init(); } catch (InterruptedException | RuntimeException e) { m.close(); throw e; }
        return m;
    }

    /** For tests: no threads; waiting pumps the replies itself. */
    static DabTuner forTest(Transport t, Listener listener, Clock clock, Sleeper sleeper) {
        return new DabTuner(t, listener, s -> { }, sleeper, clock, false, null);
    }

    String description() { return description; }

    /** Init as DABdream+ does it: version (≤ 1 s), then only if it answered: 500 ms, 0x32, 500 ms; then status, list. */
    void init() throws InterruptedException {
        lastHeartbeatAt = clock.nowMs();
        lastRxAt = clock.nowMs();
        if (threads) startThreads();
        send(0x30, null);
        if (await(1000, () -> version != null)) {
            String v = version;
            description = "Si4684-Modul, Firmware " + (v == null || v.isEmpty() ? "?" : v);
            sleeper.sleep(500); send(0x32, null); sleeper.sleep(500);
        } else {
            log.line("Si4684: keine Versionsantwort, 0x32 wird nicht gesendet");
        }
        send(0x40, null);
        send(0x47, null);
    }

    /** The module's own band scan. Blocks until it reports 100 % and hands over its list. */
    List<DabEntry> scan(ScanProgress progress, long timeoutMs) throws IOException, InterruptedException {
        synchronized (lock) {
            scanning = true; scanResult = null; scanProgress = progress; current = null; decoding = false;
            lastProgressAt = clock.nowMs();
        }
        send(0x01, null);
        long end = clock.nowMs() + timeoutMs;
        while (!await(1000, () -> scanResult != null) && clock.nowMs() < end) {
            long last;
            synchronized (lock) { last = lastProgressAt; }
            if (clock.nowMs() - last >= NO_PROGRESS_MS) break;
        }
        synchronized (lock) {
            scanning = false; scanProgress = null;
            if (scanResult == null) throw new IOException("Der Suchlauf des Moduls wurde nicht fertig");
            return scanResult;
        }
    }

    /**
     * DABdream+'s start: service following on/off, audio off (≤ 300 ms for the ack), 150 ms, select with list index 0 so
     * the module reports the real index (≤ 2 s), select with that index. Audio on follows from the reply thread as soon
     * as a status names this service.
     */
    void play(DabEntry service, boolean serviceFollowing) throws InterruptedException {
        send(0x0C, new byte[]{(byte) (serviceFollowing ? 1 : 0)});
        synchronized (lock) { current = null; decoding = false; ackSeen = false; }
        dropTail = true;
        send(0x48, new byte[]{0});
        await(300, () -> ackSeen);
        synchronized (lock) { current = service; resolvingSid = service.sid; resolvingCid = service.cid; resolvedIdx = -1; }
        sleeper.sleep(150);
        send(0x44, select(0, service));
        int idx = 0;
        if (await(2000, () -> resolvedIdx >= 0)) synchronized (lock) { idx = resolvedIdx; }
        synchronized (lock) { resolvingSid = -1; resolvingCid = -1; }
        send(0x44, select(idx, service));
    }

    /** Stop forwarding audio, text and slides (DABdream+ sends nothing to the module here either). */
    void stop() {
        synchronized (lock) { current = null; decoding = false; }
    }

    /** The module's level 0..5 smoothed as DABdream+ does; -1 before its first status. */
    int level() { synchronized (lock) { return levelKnown ? level : -1; } }

    boolean following() { synchronized (lock) { return linkInfo; } }

    /** Time since the module last sent anything; it answers continuously while alive, so a long silence is a dead link. */
    long silentForMs() { return clock.nowMs() - lastRxAt; }

    void close() {
        closed = true;
        Thread a = replyThread, b = audioThread;
        if (a != null) a.interrupt();
        if (b != null) b.interrupt();
        try { if (a != null) a.join(1000); if (b != null) b.join(1000); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
    }

    // --- readers ----------------------------------------------------------------------------------------------

    private void startThreads() {
        replyThread = reader("si4684-replies", this::pumpReplies, null);
        audioThread = reader("si4684-audio", this::pumpAudio, audioThreadInit);
    }

    private interface Body { void run() throws InterruptedException; }

    /** A reader thread that can't take the process down: an interrupt ends it, other exceptions cost a log line. */
    private Thread reader(String name, Body body, Runnable init) {
        Thread th = new Thread(() -> {
            if (init != null) { try { init.run(); } catch (RuntimeException ignored) { /* priority is best effort */ } }
            while (!closed) {
                try {
                    body.run();
                } catch (InterruptedException e) {
                    return;
                } catch (RuntimeException e) {
                    log.line("Si4684 " + name + ": " + e.getClass().getSimpleName() + ": " + e.getMessage());
                    try { Thread.sleep(50); } catch (InterruptedException ie) { return; }
                }
            }
        }, name);
        th.setDaemon(true);
        th.start();
        return th;
    }

    /** One read on EP 0x82 (≤ 500 ms), parsed; plus DABdream+'s keep-alive: a status poll after silence, every 2 s. */
    void pumpReplies() throws InterruptedException {
        int n;
        try { n = t.read(EP_REPLIES, replyBuf, 500); } catch (IOException e) { n = 0; }
        if (n > 0) { lastRxAt = clock.nowMs(); parser.feed(replyBuf, n); } else if (threads) sleeper.sleep(10);
        long now = clock.nowMs();
        if (now - lastHeartbeatAt >= 2000) {
            lastHeartbeatAt = now;
            if (now - lastRxAt > 501) send(0x40, null);
        }
    }

    /** One read on EP 0x81 (≤ 500 ms): forwarded while a service plays, else dropped. */
    void pumpAudio() throws InterruptedException {
        int n;
        try { n = t.read(EP_AUDIO, audioBuf, 500); } catch (IOException e) { n = 0; }
        if (n <= 0) { if (threads) sleeper.sleep(5); return; }
        boolean playing;
        synchronized (lock) { playing = decoding && current != null; }
        if (dropTail) { dropTail = false; pcmTail = new byte[0]; }
        if (!playing) return;
        // s16le stereo: forward whole 4-byte frames, keep the rest for the next read
        byte[] all = new byte[pcmTail.length + n];
        System.arraycopy(pcmTail, 0, all, 0, pcmTail.length);
        System.arraycopy(audioBuf, 0, all, pcmTail.length, n);
        int whole = all.length / 4 * 4;
        pcmTail = java.util.Arrays.copyOfRange(all, whole, all.length);
        if (whole > 0) listener.onPcm(java.util.Arrays.copyOf(all, whole), 48000, 2);
    }

    // --- replies and events ------------------------------------------------------------------------------------

    private void onFrame(int type, byte[] p) {
        try { handleFrame(type, p); } catch (RuntimeException e) {
            log.line(String.format("Si4684: Frame 0x%02x verworfen: %s", type, e.getMessage()));
        }
    }

    private void handleFrame(int type, byte[] p) {
        if (p.length == 0) return;
        switch (type) {
            case 0xB0: { String v = text(p, 0, p.length, 15); synchronized (lock) { version = v; lock.notifyAll(); } break; }
            case 0xC8: synchronized (lock) { ackSeen = true; lock.notifyAll(); } break;
            case 0xC4: if (p[0] == 0) listener.onServiceNotFound(); break;
            case 0x81: onScanProgress(p); break;
            case 0xC7: onList(p); break;
            case 0xC0: onStatus(p); break;
            case 0xA1:
                if (p.length > 1) listener.onText(text(p, 1, p.length, charset(p[0])));
                send(0x21, null);
                break;
            case 0xB1: onSlide(p); break;
            default:
        }
    }

    private void onScanProgress(byte[] p) {
        int percent = u(p, 0);
        int found = p.length > 2 ? u(p, 2) : 0;
        ScanProgress cb;
        // only the list asked for at 100 % is the result; a list sent mid-scan (status "list changed") is partial
        synchronized (lock) { lastProgressAt = clock.nowMs(); if (percent >= 100) scanListPending = true; cb = scanProgress; }
        if (cb != null) cb.onProgress(Math.min(percent, 100), found);
        if (percent >= 100) send(0x47, null);
    }

    private void onList(byte[] p) {
        if (p.length % 44 != 0) log.line("Si4684: Senderliste mit " + p.length + " Bytes besteht nicht aus 44-Byte-Einträgen");
        List<DabEntry> list = new ArrayList<>();
        for (int i = 0; i < p.length / 44; i++) {
            DabEntry e = record(p, i * 44);
            if (e != null) list.add(e);
        }
        synchronized (lock) {
            if (scanListPending) { scanResult = list; scanListPending = false; }
            lock.notifyAll();
        }
    }

    /** One 44-byte list record: index, freqIdx, SId (BE), component handle (BE), labels with their charset flags, PTY. */
    private DabEntry record(byte[] p, int o) {
        int fi = u(p, o + 1);
        if (fi >= DabFrames.BAND3_KHZ.length) { log.line("Si4684: Eintrag mit Kanalindex " + fi + " übersprungen"); return null; }
        return new DabEntry(fi, u32(p, o + 2), u16(p, o + 6),
                text(p, o + 9, o + 25, charset(p[o + 8])), text(p, o + 28, o + 44, charset(p[o + 27])), u(p, o + 26));
    }

    /**
     * Status (≥ 21 bytes): [0] list index, [2..5] SId, [6..7] component, [10] level 0..5, [19] 1 = service following
     * running, [20] bit 0 new text, bit 1 list changed. DABdream+ answers every status with the next status request.
     */
    private void onStatus(byte[] p) {
        if (p.length < 21) { send(0x40, null); return; }
        long sid = u32(p, 2);
        int cid = u16(p, 6);
        boolean start = false;
        synchronized (lock) {
            linkInfo = u(p, 19) == 1;
            if (resolvingSid == sid && resolvingCid == cid) resolvedIdx = u(p, 0);
            DabEntry cur = current;
            if (cur != null && !scanning && !decoding && cur.sid == sid && cur.cid == cid) { decoding = true; start = true; }
            // DABdream+'s smoothing: from "unknown" (0) straight to the value, then one step per status
            int target = Math.max(0, Math.min(5, u(p, 10)));
            level = level == 0 ? target : level + Math.max(-1, Math.min(1, target - level));
            levelKnown = true;
            lock.notifyAll();
        }
        if (start) { send(0x48, new byte[]{1}); listener.onStarted(); }
        int flags = u(p, 20);
        if ((flags & 1) != 0) send(0x21, null);
        if ((flags & 2) != 0) send(0x47, null);
        send(0x40, null);
    }

    /** Slideshow: 0x73 header ([6] tag), then 0x74 chunks ([2] bit 7 last, [3] sequence, [6] tag, [7..8] 13-bit length, data). */
    private void onSlide(byte[] p) {
        int kind = u(p, 0);
        if (kind == 0x73) {
            slide.reset();
            if (p.length >= 7) { slideTag = u(p, 6); slideSeq = 0; } else slideTag = -1;
        } else if (kind == 0x74) {
            if (slideTag < 0 || p.length < 9) return;
            if (u(p, 6) != slideTag || u(p, 3) != slideSeq) { slide.reset(); slideTag = -1; return; }
            int len = ((u(p, 7) & 0x1F) << 8) | u(p, 8);
            if (9 + len > p.length || slide.size() + len > MAX_SLIDE_BYTES) { slide.reset(); slideTag = -1; return; }
            slide.write(p, 9, len);
            slideSeq = (slideSeq + 1) & 0xFF;
            if ((u(p, 2) & 0x80) != 0) {
                byte[] img = slide.toByteArray();
                slide.reset(); slideTag = -1;
                boolean has;
                synchronized (lock) { has = current != null; }
                if (has) listener.onSlide(img);
            }
        }
    }

    // --- helpers -----------------------------------------------------------------------------------------------

    private void send(int cmd, byte[] payload) {
        byte[] f = DabFrames.command(cmd, payload);
        synchronized (writeLock) {
            try { t.write(EP_COMMANDS, f, 500); } catch (IOException ignored) { /* DABdream+ ignores write errors */ }
        }
    }

    static byte[] select(int idx, DabEntry s) {
        return new byte[]{(byte) idx, (byte) s.freqIdx,
            (byte) (s.sid >> 24), (byte) (s.sid >> 16), (byte) (s.sid >> 8), (byte) s.sid, (byte) (s.cid >> 8), (byte) s.cid};
    }

    /** Waits for the condition; without reader threads (tests) this pumps the replies itself. */
    private boolean await(long timeoutMs, BooleanSupplier cond) throws InterruptedException {
        long end = clock.nowMs() + timeoutMs;
        while (true) {
            synchronized (lock) { if (cond.getAsBoolean()) return true; }
            long left = end - clock.nowMs();
            if (left <= 0) return false;
            if (!threads) pumpReplies();
            else synchronized (lock) { if (!cond.getAsBoolean()) lock.wait(Math.min(left, 50)); }
        }
    }

    /** Module charset flag: 0 = EBU Latin; anything else is UTF-8 (6 = UCS-2 is honoured too). */
    private static int charset(byte b) {
        int v = b & 0xFF;
        return v == 0 ? 0 : v == 6 ? 6 : 15;
    }

    /** Text up to the first NUL, trailing space/CR/LF/tab trimmed. */
    private static String text(byte[] p, int from, int to, int charset) {
        int end = from;
        while (end < to && p[end] != 0) end++;
        String s = DabText.decode(p, from, end, charset);
        int n = s.length();
        while (n > 0 && " \n\r\t".indexOf(s.charAt(n - 1)) >= 0) n--;
        return s.substring(0, n);
    }

    private static int u(byte[] p, int i) { return p[i] & 0xFF; }
    private static int u16(byte[] p, int i) { return (u(p, i) << 8) | u(p, i + 1); }
    private static long u32(byte[] p, int i) { return ((long) u(p, i) << 24) | ((long) u(p, i + 1) << 16) | ((long) u(p, i + 2) << 8) | u(p, i + 3); }
}
