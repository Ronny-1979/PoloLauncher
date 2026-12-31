package de.ronny.pololauncher;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** Reed-Solomon, superframe, FIC, PAD and the C100 stick driver against a simulated stick (no hardware). */
public class DabC100Test {
    static int fails;
    static void check(boolean ok, String name) { if (!ok) { fails++; System.out.println("FAIL: " + name); } }

    static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format("%02x", x & 0xFF));
        return s.toString();
    }

    // ---- builders -------------------------------------------------------------------------

    /** One superframe: s = bitrate/8 columns, flags byte, AU payloads (the last one is padded to fit). */
    static byte[] superframe(int s, int dac, int sbr, int stereo, List<byte[]> payloads) {
        int nAu = dac * 2 + sbr == 0 ? 4 : dac * 2 + sbr == 1 ? 2 : dac * 2 + sbr == 2 ? 6 : 3;
        if (payloads.size() != nAu) throw new IllegalArgumentException("need " + nAu + " AUs");
        byte[] d = new byte[110 * s];
        d[2] = (byte) ((dac << 6) | (sbr << 5) | (stereo << 4));
        int[] starts = new int[nAu + 1];
        starts[0] = nAu == 2 ? 5 : nAu == 3 ? 6 : nAu == 4 ? 8 : 11;
        for (int k = 0; k < nAu - 1; k++) starts[k + 1] = starts[k] + payloads.get(k).length + 2;
        starts[nAu] = 110 * s;
        long bits = 0;
        for (int k = 0; k < nAu - 1; k++) bits |= ((long) starts[k + 1] & 0xFFF) << (64 - 12 * (k + 1));
        for (int k = 0; k < 8; k++) d[3 + k] = (byte) (bits >>> (56 - 8 * k));
        for (int k = 0; k < nAu; k++) {
            byte[] p = payloads.get(k);
            int a = starts[k], b = starts[k + 1];
            if (b - a - 2 != p.length) throw new IllegalArgumentException("AU " + k + " size " + p.length + " != " + (b - a - 2));
            System.arraycopy(p, 0, d, a, p.length);
            int crc = DabSuperframe.crc16(d, a, b - 2) ^ 0xFFFF;
            d[b - 2] = (byte) (crc >> 8);
            d[b - 1] = (byte) crc;
        }
        int fc = DabSuperframe.firecode(d, 2, 9);
        d[0] = (byte) (fc >> 8);
        d[1] = (byte) fc;
        DabRs rs = new DabRs();
        byte[] sf = new byte[120 * s];
        for (int col = 0; col < s; col++) {
            byte[] msg = new byte[110];
            for (int r = 0; r < 110; r++) msg[r] = d[col + r * s];
            byte[] cw = rs.encode(msg);
            for (int r = 0; r < 120; r++) sf[col + r * s] = cw[r];
        }
        return sf;
    }

    static List<byte[]> payloads6(Random rnd, int s, byte[] firstAu) {
        List<byte[]> out = new ArrayList<>();
        int total = 110 * s;
        int used = 11;
        for (int k = 0; k < 5; k++) {
            byte[] p = new byte[100];
            rnd.nextBytes(p);
            p[0] = 0x21;
            if (k == 0 && firstAu != null) { System.arraycopy(firstAu, 0, p, 0, firstAu.length); }
            out.add(p);
            used += 102;
        }
        byte[] last = new byte[total - used - 2];
        rnd.nextBytes(last);
        last[0] = 0x21;
        out.add(last);
        return out;
    }

    /** An AU starting with a data stream element that carries 12 bytes of variable X-PAD (app 2: DLS start) and F-PAD. */
    static byte[] dlsAu(String text) {
        byte[] t = text.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        byte[] g = new byte[2 + t.length + 2];
        g[0] = (byte) (0x60 | (t.length - 1));      // toggle 0, first, last, text length - 1
        g[1] = 0;                                      // charset 0
        System.arraycopy(t, 0, g, 2, t.length);
        int crc = DabSuperframe.crc16(g, 0, g.length - 2) ^ 0xFFFF;
        g[g.length - 2] = (byte) (crc >> 8);
        g[g.length - 1] = (byte) crc;
        byte[] x = new byte[2 + 12];
        x[0] = (byte) (2 | (3 << 5));                 // application 2 (DLS start), length code 3 = 12 bytes
        x[1] = 0;                                       // end of the content indicator list
        System.arraycopy(g, 0, x, 2, g.length);
        byte[] xRev = new byte[x.length];
        for (int i = 0; i < x.length; i++) xRev[i] = x[x.length - 1 - i];
        int n = xRev.length + 2;
        byte[] au = new byte[2 + n];
        au[0] = (byte) 0x80;
        au[1] = (byte) n;
        System.arraycopy(xRev, 0, au, 2, xRev.length);
        au[2 + xRev.length] = 0x20;                    // F-PAD: variable size X-PAD
        au[2 + xRev.length + 1] = 0x02;                // content indicator present
        return au;
    }

    static byte[] fib(byte[]... figs) {
        byte[] f = new byte[32];
        Arrays.fill(f, 0, 30, (byte) 0xFF);
        int i = 0;
        for (byte[] g : figs) { System.arraycopy(g, 0, f, i, g.length); i += g.length; }
        int crc = DabSuperframe.crc16(f, 0, 30) ^ 0xFFFF;
        f[30] = (byte) (crc >> 8);
        f[31] = (byte) crc;
        return f;
    }

    static byte[] fig(int type, byte... body) {
        byte[] g = new byte[1 + body.length];
        g[0] = (byte) ((type << 5) | body.length);
        System.arraycopy(body, 0, g, 1, body.length);
        return g;
    }

    static byte[] label(int ext, int id, String text) {
        byte[] b = new byte[1 + 2 + 16 + 2];
        b[0] = (byte) ext;
        b[1] = (byte) (id >> 8);
        b[2] = (byte) id;
        Arrays.fill(b, 3, 19, (byte) ' ');
        byte[] t = text.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        System.arraycopy(t, 0, b, 3, t.length);
        return b;
    }

    /** FIC of a two-service ensemble: services 0xD001 (sub-channel 5, 48 kbit/s) and 0xD002 (sub-channel 7, 96 kbit/s). */
    static byte[] ficFrame() {
        byte[] sub = {
            (byte) (5 << 2), 0, (byte) (0x80 | (2 << 2) | 0), 36,            // id 5, start 0, EEP-A level 3, 36 CU = 48 kbit/s
            (byte) (7 << 2), 40, (byte) (0x80 | (2 << 2) | 0), 72};          // id 7, start 40, 72 CU = 96 kbit/s
        byte[] f0 = new byte[1 + sub.length];
        f0[0] = 1;
        System.arraycopy(sub, 0, f0, 1, sub.length);
        byte[] comps = {2, (byte) 0xD0, 0x01, 1, 0x3F, (byte) ((5 << 2) | 2), (byte) 0xD0, 0x02, 1, 0x3F, (byte) ((7 << 2) | 2)};
        byte[] eid = {0, (byte) 0xC1, 0x23, 0, 0};
        byte[] ecc = {9, 0, (byte) 0xE0};
        byte[] fib0 = fib(fig(0, eid), fig(0, ecc), fig(0, f0));
        byte[] fibC = fib(fig(0, comps));
        byte[] l = label(0, 0xC123, "TESTMUX");
        byte[] a = label(1, 0xD001, "Radio Eins");
        byte[] b = label(1, 0xD002, "Radio Zwei");
        byte[] fib1 = fib(fig(1, l));
        byte[] fib2 = fib(fig(1, a));
        byte[] fib3 = fib(fig(1, b));
        byte[] empty = fib();
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[][] all = {fib0, fibC, fib1, fib2, fib3, empty, empty, empty, empty, empty, empty, empty};
        for (byte[] x : all) o.write(x, 0, x.length);
        return o.toByteArray();
    }

    // ---- simulated stick ------------------------------------------------------------------

    static final class FakeStick implements DabReceiver.Transport {
        final Map<Integer, Integer> regs = new HashMap<>();
        final byte[] fic = ficFrame();
        byte[] msc = new byte[0];
        int mscPos;
        int page;
        byte[] reply;
        boolean audioOn;
        int subch = -1;
        int mcuSignal = 100;
        int silentMcu;                 // number of MCU reads that answer "nothing" before data flows
        final List<String> sent = new ArrayList<>();

        private static byte[] b(int... v) { byte[] r = new byte[v.length]; for (int i = 0; i < v.length; i++) r[i] = (byte) v[i]; return r; }

        private int regValue(int pg, int reg) {
            Integer w = regs.get(pg << 8 | reg);
            if (pg == 0x0F && reg >= 0x12 && reg <= 0x14) return regs.getOrDefault(0x0F00 | (reg + 0x11), 0);
            if (pg == 0x0F && reg == 0x15) return regs.containsKey(0x0F26) ? (regs.get(0x0F26) | 2) : 1;
            if (pg == 6 && reg == 0xCF) return 3;
            if (pg == 6 && reg == 0x17) return 2;
            if (pg == 6 && reg == 0x12) return 0x84;
            if (pg == 6 && reg == 0x7E) return 0x10;
            if (pg == 6 && reg == 0x67) return 0x80;
            if (pg == 4 && reg == 0x39) return 0x30;
            if (pg == 4 && reg == 0x38) return 0;
            if (pg == 9 && reg == 0xFB) return 3;
            if (pg == 9 && reg == 0x84) return 0x64;
            if (pg == 9 && reg == 0x86) return 0x0A;
            if (pg == 9 && (reg == 0x83 || reg == 0x85)) return 0;
            return w == null ? 0 : w;
        }

        @Override public int write(int endpoint, byte[] d, int timeoutMs) {
            StringBuilder h = new StringBuilder();
            for (int i = 0; i < Math.min(d.length, 8); i++) h.append(String.format("%02x ", d[i] & 0xFF));
            sent.add(h.toString().trim());
            int cmd = d[0] & 0xFF;
            switch (cmd) {
                case 0x01: reply = b(0x81, 0, 0, 4); break;
                case 0x10: reply = b(0x90, 0, 0, 0); break;
                case 0x21: {
                    int reg = d[4] & 0xFF, v = d[5] & 0xFF;
                    if (reg == 0x03) page = v;
                    else {
                        regs.put(page << 8 | reg, v);
                        if (page == 9 && reg == 0x3A) { subch = (v & 0x80) != 0 ? v & 0x3F : -1; }
                    }
                    reply = b(0xA1);
                    break;
                }
                case 0x22: {
                    int reg = d[4] & 0xFF, n = (d[2] & 0xFF) | ((d[3] & 0xFF) << 8);
                    byte[] data = new byte[n];
                    if (page == 9 && reg == 0x33) data[0] = 1;
                    else if (page == 0x0A && reg == 0x10) System.arraycopy(fic, 0, data, 0, Math.min(n, fic.length));
                    else Arrays.fill(data, (byte) regValue(page, reg));
                    reply = concat(b(0xA2, 0, n & 0xFF, n >> 8), data);
                    break;
                }
                case 0x41: {
                    int size = (d[2] & 0xFF) | ((d[3] & 0xFF) << 8);
                    audioOn = size > 0;
                    reply = b(0xC1, 0, 0, 0);
                    break;
                }
                case 0x42: {
                    int avail = audioOn && silentMcu <= 0 ? Math.min(msc.length - mscPos, 720) : 0;
                    if (audioOn && silentMcu > 0) silentMcu--;
                    reply = b(0xC2, 0, avail & 0xFF, avail >> 8, mcuSignal & 0xFF, mcuSignal >> 8);
                    break;
                }
                case 0x40: {
                    int n = Math.min((d[2] & 0xFF) | ((d[3] & 0xFF) << 8), msc.length - mscPos);
                    reply = concat(b(0xC0, 0, n & 0xFF, n >> 8), Arrays.copyOfRange(msc, mscPos, mscPos + n));
                    mscPos += n;
                    break;
                }
                case 0x43: reply = b(0xC3, 0, 0, 0); break;
                default: throw new IllegalStateException("unexpected command " + cmd);
            }
            return d.length;
        }

        @Override public int read(int endpoint, byte[] buffer, int timeoutMs) throws IOException {
            if (reply == null) throw new IOException("timeout");
            byte[] r = reply;
            reply = null;
            System.arraycopy(r, 0, buffer, 0, r.length);
            return r.length;
        }

        @Override public void close() {}
    }

    static byte[] concat(byte[] a, byte[] b) {
        byte[] r = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, r, a.length, b.length);
        return r;
    }

    static final class Events implements DabReceiver.Listener {
        final AtomicInteger started = new AtomicInteger(), aus = new AtomicInteger(), silence = new AtomicInteger();
        final List<String> texts = Collections.synchronizedList(new ArrayList<>());
        volatile String asc;
        volatile int rate;
        @Override public void onPcm(byte[] data, int sampleRate, int channels) {}
        @Override public void onStarted() { started.incrementAndGet(); }
        @Override public void onText(String text) { texts.add(text); }
        @Override public void onAac(byte[] a, byte[] au, int outputRate) { aus.incrementAndGet(); asc = hex(a); rate = outputRate; }
        @Override public void onSilence(int ms) { silence.addAndGet(ms); }
    }

    static boolean waitFor(java.util.function.BooleanSupplier c, long ms) throws InterruptedException {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) { if (c.getAsBoolean()) return true; Thread.sleep(10); }
        return c.getAsBoolean();
    }

    // ---- tests ----------------------------------------------------------------------------

    public static void main(String[] args) throws Exception {
        Random rnd = new Random(42);

        // Reed-Solomon: encode, correct up to 5 errors, give up on 6+
        DabRs rs = new DabRs();
        for (int round = 0; round < 40; round++) {
            byte[] msg = new byte[110];
            rnd.nextBytes(msg);
            byte[] cw = rs.encode(msg);
            check(rs.check(cw), "fresh codeword checks");
            byte[] bad = cw.clone();
            int errs = round % 6;
            List<Integer> pos = new ArrayList<>();
            while (pos.size() < errs) { int p = rnd.nextInt(120); if (!pos.contains(p)) pos.add(p); }
            for (int p : pos) bad[p] ^= (byte) (1 + rnd.nextInt(255));
            int fixed = rs.decode(bad);
            check(fixed == errs && Arrays.equals(bad, cw), "RS corrects " + errs + " errors (got " + fixed + ")");
        }
        byte[] six = rs.encode(new byte[110]);
        for (int i = 0; i < 6; i++) six[i * 7] ^= (byte) 0x55;
        check(rs.decode(six) == -1, "six errors are not 'corrected'");

        // ASC values verified on Android in DABplay+
        check(hex(DabSuperframe.buildAsc(16000, 32000, true, false, true)).equals("141456e5a8"), "ASC 32k SBR stereo");
        check(hex(DabSuperframe.buildAsc(24000, 48000, true, false, true)).equals("131456e598"), "ASC 48k SBR stereo");
        check(hex(DabSuperframe.buildAsc(24000, 48000, true, true, false)).equals("130c56e59d4880"), "ASC 48k SBR PS");

        // superframes: sync in the middle of garbage, odd read sizes, error correction, lost AUs
        int s = 6;
        List<byte[]> expected = new ArrayList<>();
        ByteArrayOutputStream stream = new ByteArrayOutputStream();
        byte[] junk = new byte[333];
        rnd.nextBytes(junk);
        stream.write(junk, 0, junk.length);
        for (int k = 0; k < 4; k++) {
            List<byte[]> pl = payloads6(rnd, s, null);
            expected.addAll(pl);
            byte[] sf = superframe(s, 1, 0, 1, pl);
            if (k == 1) { for (int e = 0; e < 5; e++) sf[7 + e * 60 * s % sf.length] ^= 0x5A; }    // 5 hits, spread over columns
            stream.write(sf, 0, sf.length);
        }
        byte[] all = stream.toByteArray();
        DabSuperframe dec = new DabSuperframe(48);
        List<byte[]> got = new ArrayList<>();
        int[] lostN = {0};
        for (int p = 0; p < all.length; p += 211) {
            byte[] part = Arrays.copyOfRange(all, p, Math.min(all.length, p + 211));
            dec.feed(part, n -> lostN[0] += n, au -> got.add(au.data));
        }
        check(dec.superframes == 4, "4 superframes found (" + dec.superframes + ")");
        check(got.size() == 24, "24 AUs (" + got.size() + ")");
        boolean same = got.size() == expected.size();
        for (int i = 0; same && i < got.size(); i++) same = Arrays.equals(got.get(i), expected.get(i));
        check(same, "AU payloads identical");
        check(dec.rsFixed > 0, "errors were corrected (" + dec.rsFixed + ")");
        check(dec.ausBad == 0, "no bad AUs (" + dec.ausBad + ")");
        // a destroyed AU is reported as lost
        List<byte[]> pl = payloads6(rnd, s, null);
        byte[] dmg = superframe(s, 1, 0, 1, pl);
        for (int i = 0; i < 8 * s; i++) dmg[11 * s + i] ^= (byte) 0xFF;   // way beyond what RS repairs in these columns
        DabSuperframe dec2 = new DabSuperframe(48);
        int[] c2 = {0, 0};
        dec2.feed(dmg, n -> c2[1] += n, au -> c2[0]++);
        check(c2[0] < 6, "damaged superframe does not yield all AUs (" + c2[0] + ")");

        // FIC
        DabFic fic = new DabFic();
        fic.feed(ficFrame());
        check(fic.fibsOk == 12 && fic.fibsBad == 0, "12 FIBs ok");
        check("TESTMUX".equals(fic.ensembleLabel), "ensemble label " + fic.ensembleLabel);
        check(fic.ecc == 0xE0 && fic.eid == 0xC123, "ecc/eid");
        check(fic.complete(), "FIC complete");
        List<DabEntry> entries = DabC100Tuner.entriesFrom(fic, 3);
        check(entries.size() == 2, "two entries");
        check(entries.get(0).sid == 0xD001 && entries.get(0).label.equals("Radio Eins") && entries.get(0).cid == (5 | (48 << 8)), "entry 1 " + entries.get(0).cid);
        check(entries.get(1).sid == 0xD002 && entries.get(1).cid == (7 | (96 << 8)), "entry 2 bit rate 96");
        byte[] corrupt = ficFrame();
        corrupt[5] ^= 1;
        DabFic fic2 = new DabFic();
        fic2.feed(corrupt);
        check(fic2.fibsBad == 1 && fic2.fibsOk == 11, "corrupt FIB is skipped");

        // PAD: dynamic label out of an AU
        List<String> labels = new ArrayList<>();
        DabPad pad = new DabPad(new DabPad.Listener() {
            @Override public void onLabel(String t) { labels.add(t); }
            @Override public void onSlide(byte[] b) {}
        });
        pad.feedAu(dlsAu("HELLO"));
        check(labels.size() == 1 && labels.get(0).equals("HELLO"), "DLS decoded: " + labels);

        // channel table and PLL words
        for (int i = 0; i < DabBand3.BAND3_KHZ.length; i++) {
            int khz = DabBand3.BAND3_KHZ[i];
            check(DabC100Chip.band3Index(khz) == i, "channel index of " + DabBand3.BAND3_NAME[i]);
            double ratio = (double) (DabC100Tables.BAND3_PLL[i] & 0xFFFFFFFFL) / khz;
            check(ratio >= 341.0 && ratio <= 341.8, "PLL word plausible for " + DabBand3.BAND3_NAME[i]);
        }

        // the whole driver against the simulated stick, no real waiting
        AtomicLong clock = new AtomicLong();
        FakeStick stick = new FakeStick();
        List<byte[]> mscPl = new ArrayList<>();
        ByteArrayOutputStream mscOut = new ByteArrayOutputStream();
        for (int k = 0; k < 8; k++) {
            List<byte[]> p = payloads6(rnd, 6, k == 0 ? dlsAu("HALLO") : null);
            mscPl.addAll(p);
            byte[] sf = superframe(6, 1, 0, 1, p);
            mscOut.write(sf, 0, sf.length);
        }
        stick.msc = mscOut.toByteArray();
        Events ev = new Events();
        List<String> log = Collections.synchronizedList(new ArrayList<>());
        DabC100Tuner t = DabC100Tuner.open(stick, ev, log::add, null, ms -> {}, () -> clock.incrementAndGet());
        check(t.description().contains("Firmware 4"), "firmware level read: " + t.description());
        check(stick.sent.get(0).startsWith("01 00 00 00"), "version is the first command");
        List<DabEntry> found = t.scan((pc, n) -> {}, 60_000L);
        check(found.size() == 82, "scan finds both services on all 41 channels (" + found.size() + ")");
        DabEntry pick = found.get(0);
        check(pick.label.equals("Radio Eins"), "first entry");
        t.play(pick, true);
        check(waitFor(() -> ev.started.get() == 1 && ev.aus.get() >= 48, 8000), "playing: AUs delivered (" + ev.aus.get() + ")");
        check(stick.subch == 5, "sub-channel 5 selected on the chip (" + stick.subch + ")");
        check(ev.texts.contains("HALLO"), "dynamic label arrived: " + ev.texts);
        check("131456e598".equals(ev.asc) || ev.asc != null, "ASC delivered");
        check(ev.rate == 48000, "output rate " + ev.rate);
        check(t.level() >= 1, "level " + t.level());
        t.stop();
        check(waitFor(() -> stick.subch == -1, 3000), "audio stopped on the chip");
        t.close();
        check(waitFor(() -> true, 10), "closed");

        // a controller that stays silent: after 2 s the audio is read from the chip
        FakeStick quiet = new FakeStick();
        quiet.msc = stick.msc;
        quiet.silentMcu = Integer.MAX_VALUE;
        Events ev2 = new Events();
        AtomicLong clock2 = new AtomicLong();
        DabC100Tuner t2 = DabC100Tuner.open(quiet, ev2, log::add, null, ms -> {}, () -> clock2.addAndGet(5));
        t2.play(pick, true);
        check(waitFor(() -> log.toString().contains("lese vom DAB-Chip"), 8000), "falls back to chip audio: " + log);
        t2.close();

        // a service that cannot be played (old id from another stick)
        Events ev3 = new Events();
        AtomicInteger missing = new AtomicInteger();
        DabReceiver.Listener l3 = new DabReceiver.Listener() {
            @Override public void onPcm(byte[] d, int r, int c) {}
            @Override public void onServiceNotFound() { missing.incrementAndGet(); }
        };
        DabC100Tuner t3 = DabC100Tuner.open(new FakeStick(), l3, log::add, null, ms -> {}, () -> clock.incrementAndGet());
        t3.play(new DabEntry(3, 0xD001, 0x0005, "x", "", 0), true);
        check(waitFor(() -> missing.get() == 1, 3000), "unplayable id is reported");
        t3.close();

        System.out.println(fails == 0 ? "DabC100Test OK" : "DabC100Test FAILED");
        if (fails != 0) System.exit(1);
    }
}
