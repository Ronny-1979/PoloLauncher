package de.ronny.pololauncher;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * DAB+ reception with a wRadio C100 / DTR-100 stick: the stick delivers the raw ensemble, so tuning, FIC, superframe
 * decoding and PAD are done here; the AAC access units go to the player. One I/O thread owns the stick.
 * Follows the engine of DABplay+ (MIT, see THIRD_PARTY.md), without announcements and service following.
 */
final class DabC100Tuner extends DabReceiver {
    private static final long MCU_GRACE_MS = 2000;
    private static final long RELOCK_MS = 3000;
    private static volatile boolean chipAudioNeeded = false;

    private abstract static class Cmd {}
    private static final class PlayCmd extends Cmd { final DabEntry entry; PlayCmd(DabEntry e) { entry = e; } }
    private static final class StopCmd extends Cmd {}
    private static final class CloseCmd extends Cmd {}
    private static final class ScanCmd extends Cmd {
        final DabReceiver.ScanProgress progress;
        List<DabEntry> result;
        IOException error;
        boolean done;
        ScanCmd(DabReceiver.ScanProgress progress) { this.progress = progress; }
    }

    private final DabC100Chip chip;
    private final DabReceiver.Listener listener;
    private final DabReceiver.Log log;
    private final DabReceiver.Clock clock;
    private final int fw;
    private final LinkedBlockingQueue<Cmd> queue = new LinkedBlockingQueue<>();
    private final Runnable threadInit;
    private final DabReceiver.Sleeper sleeper;
    private Thread io;
    private volatile boolean closed;
    private volatile long lastRxAt;
    private volatile int levelValue = -1;
    private final Object scanLock = new Object();

    // I/O thread only
    private int tunedKhz = -1;
    private boolean ficEnabled;
    private boolean playing;
    private boolean mcuDelivered;
    private long audioAt = -1;
    private int chipSig = -1;
    private long chipSigAt;

    private DabC100Tuner(DabC100Chip chip, int fw, DabReceiver.Listener listener, DabReceiver.Log log, DabReceiver.Clock clock,
                         DabReceiver.Sleeper sleeper, Runnable threadInit) {
        this.sleeper = sleeper;
        this.chip = chip;
        this.fw = fw;
        this.listener = listener;
        this.log = log;
        this.clock = clock;
        this.threadInit = threadInit;
        this.lastRxAt = clock.nowMs();
    }

    /** Opens the stick: init sequence (blocking, a few seconds), then starts the I/O thread. */
    static DabC100Tuner open(DabReceiver.Transport transport, DabReceiver.Listener listener, DabReceiver.Log log, Runnable threadInit)
            throws IOException {
        return open(transport, listener, log, threadInit, ms -> Thread.sleep(ms), System::currentTimeMillis);
    }

    static DabC100Tuner open(DabReceiver.Transport transport, DabReceiver.Listener listener, DabReceiver.Log log, Runnable threadInit,
                             DabReceiver.Sleeper sleeper, DabReceiver.Clock clock) throws IOException {
        final DabC100Tuner[] self = new DabC100Tuner[1];
        final long[] lastRx = {clock.nowMs()};
        DabReceiver.Transport tracked = new DabReceiver.Transport() {
            @Override public int write(int endpoint, byte[] data, int timeoutMs) throws IOException { return transport.write(endpoint, data, timeoutMs); }
            @Override public int read(int endpoint, byte[] buffer, int timeoutMs) throws IOException {
                int n = transport.read(endpoint, buffer, timeoutMs);
                if (self[0] != null) self[0].lastRxAt = clock.nowMs(); else lastRx[0] = clock.nowMs();
                return n;
            }
            @Override public void close() { transport.close(); }
        };
        DabC100Chip chip = new DabC100Chip(tracked, sleeper, clock);
        int dropped = chip.drainStale();
        if (dropped > 0) log.line("DAB: " + dropped + " alte Bytes verworfen");
        int fw = chip.version();
        log.line("DAB: Stick-Version " + DabC100Chip.hex(chip.versionReply));
        chip.powerOn();
        chip.systemInit();
        if (chip.interfaceChecks > 1) log.line("DAB: Chip antwortete nach " + chip.interfaceChecks + " Prüfungen");
        if (chipAudioNeeded && fw > 1) {
            chip.useChipAudio();
            log.line("DAB: Ton direkt vom DAB-Chip, wie vor dem Neuverbinden");
        }
        DabC100Tuner t = new DabC100Tuner(chip, fw, listener, log, clock, sleeper, threadInit);
        t.lastRxAt = lastRx[0];
        self[0] = t;
        t.io = new Thread(t::run, "dab-c100");
        t.io.setDaemon(true);
        t.io.start();
        return t;
    }

    @Override String description() { return "C100/DTR-100-Stick, Firmware " + fw; }

    @Override int level() { return levelValue; }


    @Override long silentForMs() { return clock.nowMs() - lastRxAt; }

    @Override void play(DabEntry service, boolean serviceFollowing) { queue.add(new PlayCmd(service)); }

    @Override void stop() { queue.add(new StopCmd()); }

    @Override void close() {
        closed = true;
        queue.add(new CloseCmd());
        Thread t = io;
        if (t != null && t != Thread.currentThread()) {
            t.interrupt();
            try { t.join(2500); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
    }

    @Override List<DabEntry> scan(DabReceiver.ScanProgress progress, long timeoutMs) throws IOException, InterruptedException {
        ScanCmd cmd = new ScanCmd(progress);
        queue.add(cmd);
        synchronized (scanLock) {
            long end = clock.nowMs() + 10 * 60_000L;
            while (!cmd.done) {
                long left = end - clock.nowMs();
                if (left <= 0) throw new IOException("Sendersuche dauert zu lange");
                scanLock.wait(Math.min(left, 1000));
                Thread t = io;
                if (!cmd.done && (t == null || !t.isAlive())) throw new IOException("DAB+-Stick antwortet nicht mehr");
            }
            if (cmd.error != null) throw cmd.error;
            return cmd.result;
        }
    }

    // --- I/O thread -----------------------------------------------------------------------

    private void run() {
        try { if (threadInit != null) threadInit.run(); } catch (RuntimeException ignored) { /* default priority */ }
        try {
            while (!closed && !Thread.currentThread().isInterrupted()) {
                Cmd c = queue.poll(200, TimeUnit.MILLISECONDS);
                if (c == null) continue;
                if (c instanceof CloseCmd) break;
                if (c instanceof StopCmd) { stopAudio(); continue; }
                if (c instanceof ScanCmd) { doScan((ScanCmd) c); continue; }
                if (c instanceof PlayCmd) playLoop(((PlayCmd) c).entry);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException | RuntimeException e) {
            log.line("DAB: Stickfehler " + e.getClass().getSimpleName() + ": " + e.getMessage());
            lastRxAt = 0;
        } finally {
            try { stopAudio(); } catch (IOException | RuntimeException ignored) { /* stick is gone */ }
            synchronized (scanLock) { scanLock.notifyAll(); }
        }
    }

    private void stopAudio() throws IOException {
        if (!playing) return;
        playing = false;
        audioAt = -1;
        chip.stopAudio();
    }

    private DabC100Chip.TuneOutcome tune(int khz, boolean retries) throws IOException {
        DabC100Chip.TuneOutcome t = chip.tune(khz);
        int tries = 1;
        while (!t.locked() && retries && tries < (t.info.u1 >= 1000 ? 3 : t.info.sync == 3 ? 2 : 1)) {
            t = chip.tune(khz);
            tries++;
        }
        if (t.locked() && !ficEnabled) { chip.ficEnable(); ficEnabled = true; }
        tunedKhz = t.locked() ? khz : -1;
        if (t.locked()) levelValue = barsToLevel(Math.max(1, lockBars(t.info.u1)));
        return t;
    }

    private static int lockBars(int u1) { return u1 < 4000 ? 1 : u1 < 9000 ? 2 : u1 < 15000 ? 3 : 4; }

    private static int barsToLevel(int bars) { return bars <= 0 ? 0 : bars >= 4 ? 5 : bars; }

    private DabFic readFic() throws IOException {
        DabFic f = new DabFic();
        long t0 = clock.nowMs();
        long lastChange = t0;
        String lastKey = "";
        while (clock.nowMs() - t0 < 3000) {
            byte[] data = chip.ficRead();
            if (data == null) { pause(5); continue; }
            try { f.feed(data); } catch (RuntimeException e) { log.line("DAB: FIC-Fehler " + e); }
            String k = f.signature();
            if (!k.equals(lastKey)) { lastKey = k; lastChange = clock.nowMs(); }
            if (f.complete() && clock.nowMs() - lastChange >= 300) break;
        }
        return f;
    }

    private void pause(long ms) throws IOException {
        try { sleeper.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IOException("unterbrochen"); }
    }

    private void doScan(ScanCmd cmd) {
        List<DabEntry> found = new ArrayList<>();
        IOException error = null;
        try {
            stopAudio();
            int total = DabBand3.BAND3_KHZ.length;
            for (int i = 0; i < total && !closed; i++) {
                int khz = DabBand3.BAND3_KHZ[i];
                cmd.progress.onProgress(i * 100 / total, found.size());
                if (!tune(khz, true).locked()) continue;
                DabFic fic = readFic();
                if (fic.fibsOk == 0 && tune(khz, false).locked()) fic = readFic();
                found.addAll(entriesFrom(fic, i));
            }
            cmd.progress.onProgress(100, found.size());
            log.line("DAB: Sendersuche fertig, " + found.size() + " Sender");
        } catch (IOException e) {
            error = e;
        } catch (RuntimeException e) {
            error = new IOException("Sendersuche: " + e.getMessage());
        }
        synchronized (scanLock) {
            cmd.result = found;
            cmd.error = error;
            cmd.done = true;
            scanLock.notifyAll();
        }
    }

    /** The DAB+ audio services of one ensemble, as station entries (cid = sub-channel | bit rate << 8). */
    static List<DabEntry> entriesFrom(DabFic fic, int freqIdx) {
        List<DabEntry> out = new ArrayList<>();
        String ens = fic.ensembleLabel == null ? "" : fic.ensembleLabel;
        for (java.util.Map.Entry<Long, String> e : fic.services.entrySet()) {
            List<DabFic.Component> cs = fic.components.get(e.getKey());
            if (cs == null || cs.isEmpty()) continue;
            DabFic.Component c = cs.get(0);
            for (DabFic.Component x : cs) if (x.primary) { c = x; break; }
            DabFic.Subchannel sc = fic.subchannels.get(c.subchannel);
            if (sc == null || c.ascty != 63) continue;
            int br = sc.bitrateKbps;
            if (br < DabSuperframe.MIN_KBPS || br > DabSuperframe.MAX_KBPS) continue;
            out.add(new DabEntry(freqIdx, e.getKey(), c.subchannel | (br << 8), e.getValue(), ens, 0));
        }
        return out;
    }

    private byte[] mscRead() throws IOException {
        byte[] data = chip.mscRead();
        long now = clock.nowMs();
        if (chip.chipAudio) {
            if (chipSig < 0 || now - chipSigAt >= 500) { chipSigAt = now; chipSig = chip.chipSignal(); }
        } else if (data.length > 0) {
            mcuDelivered = true;
            audioAt = -1;
        } else if (audioAt >= 0 && now - audioAt >= MCU_GRACE_MS) {
            audioAt = -1;
            log.line("DAB: kein Ton vom Stick-Controller nach 2 s (Status " + DabC100Chip.hex(chip.lastMcuStatus)
                    + String.format(Locale.US, ", Chip 0x%02x), lese vom DAB-Chip", chip.lastChipStatus));
            chipAudioNeeded = true;
            chip.useChipAudio();
        }
        return data;
    }

    private static String cleanText(String t) {
        StringBuilder b = new StringBuilder(t.length());
        for (int i = 0; i < t.length(); i++) b.append(t.charAt(i) < ' ' ? ' ' : t.charAt(i));
        return b.toString().replaceAll("\\s+", " ").trim();
    }

    private boolean commandPending() { return queue.peek() != null; }

    private void playLoop(DabEntry e) throws IOException, InterruptedException {
        int subch = e.cid & 0xFF;
        int bitrate = e.cid >> 8;
        if (subch > 0x3F || bitrate < DabSuperframe.MIN_KBPS || bitrate > DabSuperframe.MAX_KBPS || e.freqKhz() == 0) {
            listener.onServiceNotFound();
            return;
        }
        stopAudio();
        int khz = e.freqKhz();
        if (tunedKhz != khz) tune(khz, true);
        while (tunedKhz != khz) {
            levelValue = 0;
            if (commandPending()) return;
            if (tune(khz, false).locked()) break;
            long until = clock.nowMs() + RELOCK_MS;
            while (clock.nowMs() < until && !commandPending()) pause(50);
        }
        chip.startAudio(subch, bitrate * 3);
        playing = true;
        mcuDelivered = false;
        audioAt = fw > 1 && !chip.chipAudio ? clock.nowMs() : -1;
        listener.onStarted();
        log.line(String.format(Locale.US, "DAB: spielt %s Unterkanal %d, %d kbit/s", e.channel(), subch, bitrate));

        final DabSuperframe dec = new DabSuperframe(bitrate);
        final DabPad pad = new DabPad(new DabPad.Listener() {
            @Override public void onLabel(String text) { listener.onText(cleanText(text)); }
            @Override public void onSlide(byte[] body) { listener.onSlide(body); }
        });
        long checkAt = 0, summaryAt = clock.nowMs();
        int bars = -1;
        while (!closed && !Thread.currentThread().isInterrupted()) {
            if (commandPending()) { stopAudio(); return; }
            long now = clock.nowMs();
            if (now - checkAt >= 500) {
                checkAt = now;
                int sig = chip.chipAudio ? chipSig : chip.mcuSignal;
                boolean lost = sig >= DabC100Chip.SIGNAL_NONE;
                int want = lost ? 0 : sig < 0 ? 4 : DabC100Chip.signalBars(sig);
                bars = bars < 0 ? want : bars + Math.max(-1, Math.min(1, want - bars));
                if (lost && levelValue != 0) pad.resetPartial();
                levelValue = barsToLevel(bars);
                if (now - summaryAt >= 30_000) {
                    summaryAt = now;
                    log.line(String.format(Locale.US, "DAB: 30 s sig=%d Rahmen=%d RS-fehlt=%d AU=%d/%d", sig, dec.superframes, dec.rsFail, dec.ausOk, dec.ausBad));
                }
            }
            byte[] data = mscRead();
            if (data.length == 0) { pause(5); continue; }
            try {
                dec.feed(data, n -> {
                    int per = dec.ausPerSuperframe();
                    if (per > 0) listener.onSilence(n * 120 / per);
                }, au -> {
                    try { pad.feedAu(au.data); } catch (RuntimeException ex) { log.line("DAB: PAD-Fehler " + ex); }
                    listener.onAac(au.asc, au.data, au.outputRate);
                });
            } catch (RuntimeException ex) {
                log.line("DAB: Dekodierfehler " + ex.getClass().getSimpleName() + ": " + ex.getMessage());
            }
        }
    }
}
