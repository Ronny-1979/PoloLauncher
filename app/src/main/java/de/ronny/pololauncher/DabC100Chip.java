package de.ronny.pololauncher;

import java.io.IOException;
import java.util.Arrays;
import java.util.Locale;

/**
 * Register-level driver for the wRadio C100 / DTR-100 DAB stick (USB 16c0:05dc, bulk OUT 0x02, IN 0x82).
 * Java port of the driver in DABplay+ by jvspier (MIT, see THIRD_PARTY.md), which was ported from the vendor library.
 * Blocking: call it from one dedicated I/O thread.
 */
final class DabC100Chip {
    static final int VID = 0x16C0;
    static final int PID = 0x05DC;
    static final int EP_OUT = 0x02;
    static final int EP_IN = 0x82;
    static final int SIGNAL_NONE = 2000;
    static final int SIGNAL_WEAK = 700;
    private static final int INTERFACE_TRIES = 100;
    private static final int CLOCK_PLAN_FAILED = -14;
    private static final int CHIP_READ = 0x800;
    private static final byte[] EMPTY = new byte[0];
    private static final int[] MODE_1A = {0xB4, 0x44, 0x04, 0x84};

    private final DabTuner.Transport t;
    private final DabTuner.Sleeper sleeper;
    private final DabTuner.Clock clock;

    int firmwareLevel = -1;
    private int plan = -1;
    private int bandMode = 0;
    private int irqMask = 0;
    private boolean ficOpen = false;
    volatile int mcuSignal = -1;
    private int mscSeq = 0;
    private int mscSize = 0;
    private int subch = -1;
    int interfaceChecks = 0;
    boolean chipAudio = false;
    byte[] versionReply = EMPTY;
    byte[] lastMcuStatus = EMPTY;
    int lastChipStatus = 0;

    /** The register write/read-back check failed: this stick does not do register access. */
    static final class NotRegisterLevel extends IOException {
        NotRegisterLevel(String msg) { super(msg); }
    }

    static final class TuneInfo {
        String why;
        int sync = -1;
        int modeBits = -1;
        int polls;
        int u1 = -1;
        int u21 = -1;
        int q = -1;
        @Override public String toString() {
            return String.format(Locale.US, "sync=%d mode=%d polls=%d u1=%d u21=%d q=%d%s", sync, modeBits, polls, u1, u21, q,
                    why == null ? "" : " why=" + why);
        }
    }

    static final class TuneOutcome {
        final int rc;
        final TuneInfo info;
        TuneOutcome(int rc, TuneInfo info) { this.rc = rc; this.info = info; }
        boolean locked() { return rc == 0; }
    }

    DabC100Chip(DabTuner.Transport t, DabTuner.Sleeper sleeper, DabTuner.Clock clock) {
        this.t = t;
        this.sleeper = sleeper;
        this.clock = clock;
    }

    static DabC100Chip create(DabTuner.Transport t) {
        return new DabC100Chip(t, ms -> Thread.sleep(ms), System::currentTimeMillis);
    }

    private void sleep(long ms) throws IOException {
        try {
            sleeper.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("unterbrochen");
        }
    }

    // --- transport ------------------------------------------------------------------------

    private byte[] xfer(byte[] req, int replyLen, int timeoutOut, int timeoutIn) throws IOException {
        t.write(EP_OUT, req, timeoutOut);
        byte[] buf = new byte[Math.max(replyLen, 64)];
        int n = t.read(EP_IN, buf, timeoutIn);
        return Arrays.copyOf(buf, n);
    }

    private byte[] xferT(int replyLen, int timeoutOut, int timeoutIn, int... req) throws IOException {
        byte[] b = new byte[req.length];
        for (int i = 0; i < req.length; i++) b[i] = (byte) req[i];
        return xfer(b, replyLen, timeoutOut, timeoutIn);
    }

    private byte[] xfer(int replyLen, int... req) throws IOException { return xferT(replyLen, 1000, 1000, req); }

    private static void expect(byte[] rep, int code, String what) throws IOException {
        if (rep.length == 0 || (rep[0] & 0xFF) != code)
            throw new IOException(String.format(Locale.US, "%s: Antwort 0x%02x erwartet, bekam %s", what, code, hex(rep)));
    }

    static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < b.length && i < 24; i++) s.append(i == 0 ? "" : " ").append(String.format(Locale.US, "%02x", b[i] & 0xFF));
        return s.toString();
    }

    private static int u(byte[] b, int i) { return b[i] & 0xFF; }

    /** Drops replies a previous session left queued on EP 0x82. Reads only. */
    int drainStale() {
        byte[] buf = new byte[16 * 1024];
        int total = 0;
        for (int k = 0; k < 64; k++) {
            int n;
            try { n = t.read(EP_IN, buf, 30); } catch (IOException e) { return total; }
            if (n <= 0) return total;
            total += n;
        }
        return total;
    }

    // --- MCU commands ---------------------------------------------------------------------

    int version() throws IOException {
        byte[] r = xfer(4, 1, 0, 0, 0);
        expect(r, 0x81, "version");
        if (r.length < 4) throw new IOException("version: kurze Antwort " + hex(r));
        versionReply = r;
        firmwareLevel = u(r, 3);
        return firmwareLevel;
    }

    void powerOn() throws IOException { expect(xferT(4, 2000, 4000, 0x10, 0, 0, 1), 0x90, "power on"); }

    void wreg(int reg, int value) throws IOException {
        expect(xferT(1, 1000, 4000, 0x21, 0, 0, 2, reg, value & 0xFF), 0xA1, String.format(Locale.US, "write reg 0x%02x", reg));
    }

    byte[] rreg(int reg, int n) throws IOException {
        byte[] r = xferT(n + 4, 1000, 4000, 0x22, 0, n & 0xFF, n >> 8, reg);
        expect(r, 0xA2, String.format(Locale.US, "read reg 0x%02x", reg));
        int got = u(r, 2) | (u(r, 3) << 8);
        if (got != n || r.length < 4 + n)
            throw new IOException(String.format(Locale.US, "read reg 0x%02x: Größe %d statt %d", reg, got, n));
        return Arrays.copyOfRange(r, 4, 4 + n);
    }

    private int r1(int reg) throws IOException { return rreg(reg, 1)[0] & 0xFF; }

    void page(int p) throws IOException { wreg(0x03, p); }

    private void wlist(int... p) throws IOException {
        for (int i = 0; i + 1 < p.length; i += 2) wreg(p[i], p[i + 1]);
    }

    int checkInterface() throws IOException {
        page(7);
        wreg(0x7D, 0x06);
        return r1(0x7D);
    }

    private void awaitInterface() throws IOException {
        StringBuilder seen = new StringBuilder();
        for (int k = 1; k <= INTERFACE_TRIES; k++) {
            int v;
            try { v = checkInterface(); } catch (IOException e) { throw new NotRegisterLevel("check interface: " + e.getMessage()); }
            if (v == 0x06) { interfaceChecks = k; return; }
            if (seen.indexOf(String.format(Locale.US, "0x%02x", v)) < 0) seen.append(String.format(Locale.US, "0x%02x ", v));
            sleep(5);
        }
        throw new NotRegisterLevel("Schnittstellenprüfung " + INTERFACE_TRIES + "x fehlgeschlagen (gelesen: " + seen + ")");
    }

    private void clockPlanRegs(int p) throws IOException {
        int[] c = DabC100Tables.CLOCK_PLANS[p];
        if (c[0] == 0xFF) throw new IOException("clock plan " + p + " ungültig");
        page(0x0F);
        wlist(0xE8, c[0] | 0x40, 0xE9, c[1] | 0x50, 0xEA, c[2], 0xEB, c[3], 0xEC, c[4], 0xED, c[5], 0xEE, c[6]);
    }

    private static final int[][] PLAN_PAGE6 = {
        {0x3C, 0x4B, 0x3D, 0x37, 0x3E, 0x89, 0x3F, 0x41},
        {0x3C, 0x00, 0x3D, 0x00, 0x3E, 0x00, 0x3F, 0x40},
        {0x3C, 0xB5, 0x3D, 0x14, 0x3E, 0x41, 0x3F, 0x3A},
        {0x3C, 0x69, 0x3D, 0x03, 0x3E, 0x9D, 0x3F, 0x36},
    };
    private static final int[] PLAN_R6A = {0x01, 0x01, 0x21, 0x31};
    private static final int[][] PLAN_R4041 = {{0x8F, 0xC2}, {0x00, 0x00}, {0x0D, 0x74}, {0xCC, 0xCC}};
    private static final int[] PLAN_R42 = {0xF5, 0xF0, 0xDA, 0xCC};

    private int setClockPlan(int p) throws IOException {
        if (p == plan) return 0;
        clockPlanRegs(p);
        boolean ok = false;
        for (int k = 0; k < 10; k++) {
            if ((r1(0x15) & 1) != 0) { ok = true; break; }
            sleep(10);
        }
        if (!ok) return CLOCK_PLAN_FAILED;
        page(4);
        wreg(0x6A, PLAN_R6A[p]);
        page(6);
        wlist(PLAN_PAGE6[p]);
        wlist(0x54, 0x58, 0x40, PLAN_R4041[p][0], 0x41, PLAN_R4041[p][1], 0x42, PLAN_R42[p], 0x43, 0x00);
        plan = p;
        return 0;
    }

    void systemInit() throws IOException {
        awaitInterface();
        page(0x0F);
        wlist(0x54, 0x1C, 0x52, 0x07, 0x30, 0xF4, 0x2F, 0x71);
        clockPlanRegs(0);
        boolean ok = false;
        for (int k = 0; k < 10; k++) {
            if ((r1(0x15) & 1) != 0) { ok = true; break; }
            sleep(1);
        }
        if (!ok) throw new IOException("clock plan 0 nicht übernommen");
        plan = 0;
        page(6);
        wlist(0x07, 0x08, 0x05, 0x17, 0x06, 0x10, 0x0A, 0x00);
        page(4);
        wlist(0x10, 0x91, 0xE1, 0x00, 0x35, 0x7B, 0x3B, 0x3C, 0x36, 0x68, 0x3A, 0x44, 0x3C, 0x20, 0x3D, 0x0B,
                0x3D, 0x09, 0xA6, 0x30, 0xAA, 0x01, 0xAF, 0x07);
        page(7);
        wlist(0x10, 0x00, 0x13, 0x16, 0x14, 0x00, 0x19, 0x0A, 0xF0, 0, 0xF1, 0, 0xF2, 0, 0xF3, 0, 0xF4, 0,
                0xF5, 0, 0xF6, 0, 0xF7, 0, 0xF8, 0, 0xFB, 0xFF);
        page(6);
        wlist(0x12, 0x04, 0x13, 0x72, 0x14, 0x63, 0x15, 0x64, 0x16, 0x6C, 0x38, 0x01, 0x1A, 0xB4, 0x20, 0x5B,
                0x25, 0x09, 0x44, 0x09, 0x46, 0xA0, 0x47, 0x0F, 0x48, 0xB8, 0x49, 0x0B, 0x54, 0x58, 0x55, 0x06,
                0x56, 0x10, 0x59, 0x51, 0x5A, 0x1C, 0x6D, 0x00, 0x8B, 0x34, 0x6A, 0x1C, 0x6B, 0x2D, 0x85, 0x32,
                0x8D, 0x0C, 0x8E, 0x01, 0x33, 0x02, 0x53, 0x06, 0x6F, 0x03, 0xBA, 0x08);
        page(4);
        wreg(0x6A, 0x01);
        page(6);
        wlist(0x3C, 0x4B, 0x3D, 0x37, 0x3E, 0x89, 0x3F, 0x41, 0x40, 0x8F, 0x41, 0xC2, 0x42, 0xF5, 0x43, 0x00);
        wlist(0x94, 0x08, 0x98, 0x05, 0x99, 0x03, 0x9B, 0xCF, 0x9C, 0x10, 0x9D, 0x1C, 0x9F, 0x32, 0xA0, 0x90, 0xA2, 0xA0,
                0xA3, 0x08, 0xA4, 0x01, 0xA8, 0xF6, 0xA9, 0x89, 0xAA, 0x0C, 0xAB, 0x32, 0xAC, 0x14, 0xAD, 0x09, 0xAE, 0xFF,
                0xEB, 0x6B, 0x93, 0x10, 0x94, 0x29, 0xA2, 0x50, 0xA4, 0x02, 0xAF, 0x01);
        page(9);
        wlist(0x80, 0x80, 0x81, 0xFF, 0x87, 0x07, 0x45, 0xA1, 0xDD, 0xD0, 0x39, 0x07, 0xE6, 0x10, 0xA5, 0xA0);
        page(9);
        wreg(0x46, 0x00);
        wlist(0x09, 0x00, 0x0B, 0x00);
        page(7);
        wlist(0x28, 0x01, 0x2A, 0x13);
        page(7);
        wreg(0x29, 0x08);
        page(9);
        int v = r1(0x31);
        wreg(0x31, v & 0xFC);
        page(7);
        wlist(0x77, 0x14, 0x04, 0x28, 0x0C, 0xF5);
        rfInitDab();
        sleep(100);
        page(0x0F);
        wreg(0x6B, 0xC5);
    }

    private void rfInitDab() throws IOException {
        bandMode = 1;
        page(0x0F);
        wlist(DabC100Tables.RF_INIT_DAB);
        wlist(DabC100Tables.RF_INIT_DAB_TAIL);
        int hi = r1(0x10);
        int lo = r1(0x11);
        if (((hi << 8) | lo) == 0xFFFF) wlist(0x2C, 200, 0x47, 0xB0, 0x35, 0x04, 0x2A, 0x07, 0x2D, 0xEC, 0x61, 0x2A);
        else wlist(0x2C, 0x48, 0x47, 0xE0, 0x35, 0x04, 0x2A, 0x05, 0x2D, 0x8C, 0x61, 0x25);
    }

    private void demodRestart() throws IOException {
        page(6);
        wreg(0x10, 0x48);
        sleep(1);
        wreg(0x10, 0xC9);
    }

    private void demodRestartNoWait() throws IOException {
        page(6);
        wreg(0x10, 0x48);
        wreg(0x10, 0xC9);
    }

    /** Channel index in the band III table. */
    static int band3Index(int f) {
        int u = Math.floorDiv(f - 174928, 1712);
        return f < 224096 ? (f < 217008 ? u + 1 - (f < 210096 ? 1 : 0) : u + 2) : u + 3;
    }

    private int pllBand3(int f) throws IOException {
        if (bandMode != 1) { page(0x0F); wlist(DabC100Tables.RF_BAND3); bandMode = 1; }
        int i = band3Index(f);
        if (i < 0 || i >= DabC100Tables.BAND3_PLL.length) throw new IOException(f + " kHz ist kein Band-III-Kanal");
        long w = DabC100Tables.BAND3_PLL[i] & 0xFFFFFFFFL;
        int p = DabC100Tables.BAND3_PLAN[i];
        double ratio = (double) w / f;
        if (ratio < 341.0 || ratio > 341.8) throw new IOException(String.format(Locale.US, "PLL-Wert 0x%x für %d kHz unplausibel", w, f));
        int cp = setClockPlan(p);
        if (cp != 0) return cp;
        page(0x0F);
        wlist(0x23, (int) (w >> 22 & 0xFF), 0x24, (int) (w >> 14 & 0xFF), 0x25, (int) (w >> 6 & 0xFF));
        for (int r : new int[]{0x23, 0x24, 0x25}) rreg(r, 1);
        wreg(0x26, (int) ((w * 4) | 1) & 0xFF);
        sleep(20);
        wreg(0x20, 0x00);
        sleep(20);
        boolean locked = false;
        for (int k = 0; k < 10; k++) {
            int r15 = r1(0x15), r12 = r1(0x12), r13 = r1(0x13), r14 = r1(0x14);
            long rb = (long) r12 * 0x400000 + (long) r13 * 0x4000 + (long) r14 * 0x40 + ((r15 >> 2) & 0x3F);
            if (((w ^ rb) & ~1L) == 0L || (w >> 1) == rb) {
                if ((r15 & 2) != 0) { locked = true; break; }
                wreg(0x20, 0x00);
                sleep(20);
            } else {
                wreg(0x20, 0x00);
                sleep(10);
            }
        }
        demodRestart();
        if (!locked) return -13;
        sleep(1);
        return 0;
    }

    private int[] thresholds(int p, int mode, int f) {
        boolean low = f < 0x3D091;
        int u22, u20;
        int[] special2, special3;
        if (p == 0 || p == 1) {
            u22 = 0x9B5 + (low ? 0xF5 : 0);
            u20 = 0x163 + (low ? 0x23 : 0);
            special2 = new int[]{0x50, 0x140, 0x08, 0xF8};
            special3 = new int[]{1000, 4000, 0x1A, 0xE6};
        } else if (p == 2 || p == 3) {
            u22 = 0x9B5 + (low ? 0xAF : 0);
            u20 = 0x163 + (low ? 0x19 : 0);
            special2 = new int[]{100, 400, 0x08, 0xF8};
            special3 = new int[]{0x4E2, 5000, 0x1A, 0xE6};
        } else {
            return null;
        }
        int[] s = mode == 2 ? special2 : mode == 3 ? special3
                : mode == 1 ? new int[]{0xED, 0x3B6, 0x0E, 0xF2} : new int[]{0x659, 0x1964, 0x37, 0xCE};
        return new int[]{s[0], s[1], s[2], s[3], u20, u22};
    }

    /** Tunes to a band III frequency; port of the vendor's tune sequence. */
    TuneOutcome tune(int f) throws IOException {
        TuneInfo info = new TuneInfo();
        int rc = pllBand3(f);
        if (rc != 0) { info.why = rc == CLOCK_PLAN_FAILED ? "clock plan" : "pll"; return new TuneOutcome(rc, info); }
        page(4);
        wreg(0x55, 0x0D);
        page(6);
        wreg(0x54, plan == 0 ? 0x7B : plan == 1 ? 0x78 : plan == 3 ? 0x7A : 0x78);
        wreg(0x5A, 0x1B);
        page(0x0F);
        wreg(0x4B, 0x8F);
        demodRestart();

        long deadline = clock.nowMs() + 1500;
        int[] th;
        int r38, r39, r66, r67;
        while (true) {
            info.polls++;
            page(6);
            int sync = r1(0xCF);
            if (sync == 0xFF) return fail(info, "sync reg 0xff");
            page(4);
            r38 = r1(0x38);
            r39 = r1(0x39);
            page(6);
            int v = r1(0x53);
            wreg(0x53, v | 0x80);
            r66 = r1(0x66);
            r67 = r1(0x67);
            int mode = (r1(0x27) & 0x30) >> 4;
            wreg(0x1A, MODE_1A[mode]);
            th = thresholds(plan, mode, f);
            if (th == null) return fail(info, "clock plan");
            info.sync = sync;
            info.modeBits = mode;
            if (sync == 3) break;
            if (sync == 1 || clock.nowMs() > deadline) {
                page(6);
                wreg(0x5A, 0x1C);
                return fail(info, sync == 1 ? "no sync" : "sync timeout");
            }
        }
        int u15 = th[0], u17 = th[1], lo = th[2], hi = th[3];
        int u20 = th[4];
        int u22 = th[5];
        int u1 = (r39 << 8) | r38;
        int u21 = (r67 * 4) | (r66 & 3);
        info.u1 = u1;
        info.u21 = u21;
        page(6);
        wreg(0x5A, 0x1C);
        rreg(0x18, 1);
        page(0x0F);
        if ((r1(0x00) >> 6) == 2) u20 = u22;
        if (u21 * 10 < u20 && u21 != 0) return fail(info, "u21 " + u21 + " * 10 < " + u20);
        boolean b23 = u1 != 0;

        for (int i = 0; i < 16; i++) {
            page(0x0F);
            int rf0 = r1(0x00);
            int u16 = ((rf0 >> 6) == 2 && i > 10) ? u15 : u17;
            if (u1 < u16 && b23) return fail(info, "A: u1 " + u1 + " < " + u16);
            boolean weak = u1 < u17;
            page(0x0F);
            rreg(0x00, 1);
            page(6);
            rreg(0xB1, 1);
            rreg(0xB5, 1);
            rreg(0xB6, 1);
            page(0x0F);
            rf0 = r1(0x00);
            if ((rf0 >> 6) != 2 && weak && i > 0x0D && b23) return fail(info, "A: weak");
            if (i == 15) break;
            sleep(10);
        }

        int l1d = 0, cnt37 = 0, cnt30 = 0, l1f = 0;
        int i = 0;
        while (true) {
            sleep(10);
            page(6);
            int r18 = r1(0x18);
            page(0x0F);
            int rf0 = r1(0x00);
            if (u1 < u17 && b23 && (rf0 >> 6) != 2 && i > 0x19 && (r18 < lo || hi < r18)) return fail(info, "B: reg18 " + r18);
            if (u1 < u17 * 2 && b23 && (rf0 >> 6) == 2 && i > 0x19 && (r18 < lo || hi < r18)) return fail(info, "B: reg18 " + r18 + " (rf0 mode 2)");
            page(6);
            int r30 = r1(0x30) & 0x0F;
            if ((r30 > 9 && cnt30 > 4) || (r30 > 8 && cnt30 > 6)) return fail(info, "B: reg30 " + r30);
            if (r30 > 7) {
                if (cnt30 > 8 && i > 0x0F) return fail(info, "B: reg30 " + r30 + " persistent");
                cnt30++;
            }
            page(6);
            int r37 = r1(0x37) & 7;
            boolean check = true;
            if (u1 < 3000 && u21 < 0x226) {
                check = r37 == 1;
                if (check) cnt37++;
            }
            if (check && r37 == 1 && cnt37 > 0x14 && l1f < 2 && i > 0x1E) return fail(info, "B: reg37 == 1 persistent");
            l1f = r1(0x17) & 0x1F;
            int r18b = r1(0x18);
            int v = r1(0x82);
            wreg(0x82, v | 1);
            int r7e = r1(0x7E);
            int r7f = r1(0x7F);
            v = r1(0x1C);
            wreg(0x1C, v | 0x10);
            int r26 = r1(0x26);
            int r27 = r1(0x27);
            v = r1(0x44);
            wreg(0x44, v | 0x80);
            int r4c = r1(0x4C);
            int r4d = r1(0x4D);
            if (l1f == 1 && r37 == 6) {
                if (i > 0x0F && l1d > 1) return fail(info, "B: l1d");
                if ((((r4c - 0x41) + (r4d & 1) * 0x100) & 0xFFFF) > 0x69 || (((r27 & 0x0F) << 8) | r26) == 0) l1d++;
            } else if (l1f > 1 && (r18b < lo || hi < r18b) && (((r7f & 0x1F) << 8) | r7e) <= 0x8B) {
                break;
            }
            i++;
            if (i == 0x4B) return fail(info, "B: kein Einschwingen in 75 Runden");
        }

        int u15b = 0;
        for (int left = 40; left >= 1; left--) {
            sleep(10);
            page(6);
            int r12 = r1(0x12);
            int v = r1(0x82);
            wreg(0x82, v | 1);
            u15b = r1(0x7E) + (r1(0x7F) & 0x1F) * 0x100;
            if (u15b != 0 && (r12 & 0x80) != 0) {
                page(6);
                wreg(0x54, 0x58);
                page(0x0F);
                wreg(0x4B, 0x80);
                page(4);
                wreg(0x55, 0x15);
                break;
            }
            if (left == 1) {
                if ((r12 & 0x80) == 0) { page(6); rreg(0x18, 1); return fail(info, "final: reg12 bit7 never set"); }
                break;
            }
        }

        page(9);
        int fb = r1(0xFB);
        int[] q4 = {r1(0x83), r1(0x84), r1(0x85), r1(0x86)};
        if ((fb & 3) != 3) {
            page(6);
            rreg(0x18, 1);
            page(9);
            q4 = new int[]{r1(0x83), r1(0x84), r1(0x85), r1(0x86)};
        }
        int den = (q4[0] << 8) | q4[1];
        if (den == 0) return fail(info, "quality: zero denominator");
        int q = ((q4[2] << 8) | q4[3]) * 1000 / den;
        info.q = q;
        if ((fb & 3) == 3) { if (q < 0xC4 || u15b > 0xB3) return new TuneOutcome(0, info); }
        else if (q < 0xC3 && u15b < 0xB4) return new TuneOutcome(0, info);
        return fail(info, "quality q=" + q + " u15=" + u15b);
    }

    private static TuneOutcome fail(TuneInfo info, String why) {
        info.why = why;
        return new TuneOutcome(-4, info);
    }

    /** Once after the first successful tune. */
    void ficEnable() throws IOException {
        if (ficOpen) return;
        ficOpen = true;
        page(9);
        wreg(0x35, 0x01);
        page(7);
        irqMask &= 0xFE;
        wreg(0x62, irqMask);
        page(9);
        wreg(0x46, 0x14);
        wreg(0x46, 0x16);
    }

    /** 384 bytes (12 FIBs) or null when no new FIC is available. */
    byte[] ficRead() throws IOException {
        page(9);
        byte[] st = rreg(0x33, 3);
        lastChipStatus = st[0] & 0xFF;
        if ((st[0] & 1) == 0) return null;
        page(0x0A);
        byte[] data = rreg(0x10, 0x180);
        page(9);
        wreg(0x35, 0x01);
        return data;
    }

    /** Starts a sub-channel; [bytesPerCif] = bitrate in kbit/s * 3. */
    void startAudio(int subchannel, int bytesPerCif) throws IOException {
        if (subchannel < 0 || subchannel > 0x3F || bytesPerCif < 1 || bytesPerCif > 0xD38)
            throw new IOException("Unterkanal " + subchannel + " / Größe " + bytesPerCif + " ungültig");
        if (firmwareLevel < 0) throw new IOException("Firmware-Stand unbekannt");
        int fw = firmwareLevel;
        int n = bytesPerCif;
        demodRestartNoWait();
        page(9);
        if (chipAudio) wlist(0x56, 0x08, 0x57, 0x00); else wlist(0x56, (n >> 8) & 0x0F, 0x57, n & 0xFF);
        page(9);
        wlist(0x48, 0x00, 0x48, 0x05);
        page(9);
        wreg(0x35, 0x70);
        page(7);
        irqMask &= 0x8F;
        wreg(0x62, irqMask);
        page(9);
        wreg(0x3A, 0x80 | subchannel);
        page(9);
        wreg(0x35, 0x7E);
        page(7);
        wreg(0x62, irqMask);
        mscSize = n;
        subch = subchannel;
        if (chipAudio) return;
        if (fw > 1) expect(xfer(4, 0x41, 0, n & 0xFF, n >> 8), 0xC1, "set msc size");
        if (fw > 4) expect(xfer(4, 0x43, 0, 0, 1), 0xC3, "msc flag on");
    }

    /** From now on read audio from the chip instead of the stick's controller. */
    void useChipAudio() throws IOException {
        if (chipAudio) return;
        chipAudio = true;
        if (subch < 0) return;
        int fw = firmwareLevel;
        if (fw > 4) expect(xfer(4, 0x43, 0, 0, 0), 0xC3, "msc flag off");
        else if (fw > 1) expect(xfer(4, 0x41, 0, 0, 0), 0xC1, "stop msc");
        page(9);
        wlist(0x56, 0x08, 0x57, 0x00, 0x48, 0x00, 0x48, 0x05, 0x35, 0x04);
    }

    void stopAudio() throws IOException {
        if (subch >= 0) {
            page(9);
            wreg(0x3A, subch);
            page(7);
            irqMask |= 0x70;
            wreg(0x62, irqMask);
            page(7);
            irqMask |= 0x0E;
            wreg(0x62, irqMask);
            subch = -1;
        }
        int fw = firmwareLevel;
        if (fw > 1) {
            for (int k = 0; k < 64; k++) {
                byte[] st = xferT(6, 1000, 1000, 0x42, 0, 0, nextSeq());
                int avail = st.length >= 4 ? u(st, 2) | (u(st, 3) << 8) : 0;
                if (avail == 0) break;
                int m = Math.min(avail, 0x480);
                expect(xfer(4, 0x41, 0, m & 0xFF, m >> 8), 0xC1, "flush size");
                xfer(m + 4, 0x40, 0, m & 0xFF, m >> 8);
            }
        }
        mscSize = 0;
        if (fw > 4) expect(xfer(4, 0x43, 0, 0, 0), 0xC3, "msc flag off");
        else if (fw > 1) expect(xfer(4, 0x41, 0, 0, 0), 0xC1, "stop msc");
    }

    private int nextSeq() {
        int s = mscSeq;
        mscSeq = (s + 1) & 0xFF;
        return s;
    }

    /** Raw sub-channel bytes (possibly empty). */
    byte[] mscRead() throws IOException {
        if (firmwareLevel < 0) throw new IOException("Firmware-Stand unbekannt");
        int fw = firmwareLevel;
        if (fw <= 1 || chipAudio) {
            page(9);
            int st = rreg(0x33, 3)[0] & 0xFF;
            lastChipStatus = st;
            if ((st & 0x70) == 0) return EMPTY;
            if ((st & 0x60) != 0) {
                wlist(0x48, 0x00, 0x48, 0x05);
                page(9);
                wreg(0x35, 0x04);
                return EMPTY;
            }
            page(0x0C);
            byte[] data = rreg(0x10, chipAudio ? CHIP_READ : mscSize);
            page(9);
            wreg(0x35, 0x04);
            return data;
        }
        byte[] st = xferT(6, 1000, 1000, 0x42, 0, 0, nextSeq());
        lastMcuStatus = st;
        if (st.length >= 6) mcuSignal = u(st, 4) | (u(st, 5) << 8);
        int avail = st.length >= 4 ? u(st, 2) | (u(st, 3) << 8) : 0;
        if (avail == 0) return EMPTY;
        int m = Math.min(avail, 4096);
        if (m < mscSize) return EMPTY;
        byte[] r = xfer(m + 4, 0x40, 0, m & 0xFF, m >> 8);
        expect(r, 0xC0, "msc read");
        if (r.length < 4) throw new IOException("msc read: kurze Antwort " + hex(r));
        int got = Math.min(u(r, 2) | (u(r, 3) << 8), r.length - 4);
        return Arrays.copyOfRange(r, 4, 4 + got);
    }

    /** The chip's channel error rate, on the [mcuSignal] scale (0 = perfect, SIGNAL_NONE = nothing). */
    int chipSignal() throws IOException {
        page(9);
        if ((r1(0x37) & 1) == 0) return SIGNAL_NONE;
        long tot = 0;
        for (int r = 0x88; r <= 0x8B; r++) tot = (tot << 8) | r1(r);
        long err = 0;
        for (int r = 0x8C; r <= 0x8F; r++) err = (err << 8) | r1(r);
        int d7 = r1(0xD7);
        int cer;
        if (tot == 0) cer = SIGNAL_NONE;
        else if (err <= 4000) cer = 0;
        else { long x = err * 1000 / tot * 10; cer = x < 1201 ? (int) x : SIGNAL_NONE; }
        if (tot == 0 || (d7 & 0x10) == 0 || cer == SIGNAL_NONE) { page(9); wlist(0x46, 0x1E, 0x35, 0x01, 0x46, 0x16); }
        return cer;
    }

    static int signalBars(int sig) {
        return sig >= SIGNAL_NONE ? 0 : sig >= 700 ? 1 : sig >= 400 ? 2 : sig >= 180 ? 3 : 4;
    }
}
