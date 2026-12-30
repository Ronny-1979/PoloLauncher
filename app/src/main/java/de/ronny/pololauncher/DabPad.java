package de.ronny.pololauncher;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * PAD decoding of DAB+ access units: X-PAD data subfields to the dynamic label (DLS) and MOT slideshow pictures.
 * Java port of the decoder in DABplay+ (MIT, see THIRD_PARTY.md); DL Plus tags are left out.
 */
final class DabPad {
    interface Listener {
        void onLabel(String text);
        void onSlide(byte[] body);
    }

    private static final int MOT_IN_FLIGHT = 4;
    private static final int MOT_MAX_SEGMENTS = 1024;
    private static final int MOT_MAX_BYTES = 512 * 1024;
    private static final int[] XPAD_LEN = {4, 6, 8, 12, 16, 24, 32, 48};

    private final Listener listener;
    private int lastApp = -1;
    private final Assembler dlAsm = new Assembler();
    private final Assembler motAsm = new Assembler();
    private int motLen = 0;
    private int dlToggle = -1;
    private final TreeMap<Integer, byte[]> dlSegs = new TreeMap<>();
    private final Map<Integer, Boolean> dlLast = new HashMap<>();
    private int dlCharset = 0;
    private String label;
    private int lastXpadLen = 0;
    private final LinkedHashMap<Integer, MotObject> mot = new LinkedHashMap<Integer, MotObject>(8, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Integer, MotObject> eldest) { return size() > MOT_IN_FLIGHT; }
    };

    DabPad(Listener listener) { this.listener = listener; }

    private static final class Assembler {
        private byte[] buf;
        private int need;
        byte[] start(byte[] d, int need) { buf = d; this.need = need; return done(); }
        byte[] cont(byte[] d) {
            if (buf == null) return null;
            byte[] nb = new byte[buf.length + d.length];
            System.arraycopy(buf, 0, nb, 0, buf.length);
            System.arraycopy(d, 0, nb, buf.length, d.length);
            buf = nb;
            return done();
        }
        private byte[] done() {
            if (buf == null || buf.length < need) return null;
            byte[] r = Arrays.copyOf(buf, need);
            buf = null;
            return r;
        }
        void reset() { buf = null; }
    }

    private static final class MotObject {
        final Map<Integer, byte[]> hdr = new HashMap<>();
        final Map<Integer, byte[]> body = new HashMap<>();
        int lastHdr = -1, lastBody = -1;
        int bytes = 0;
    }

    /** After a reception gap: drop half-received groups and segments. */
    void resetPartial() {
        dlAsm.reset();
        motAsm.reset();
        dlSegs.clear();
        dlLast.clear();
        dlToggle = -1;
        mot.clear();
        lastXpadLen = 0;
    }

    private static int u(byte[] b, int i) { return b[i] & 0xFF; }

    /** Extracts the PAD from a DAB+ AU (data_stream_element first) and processes it. */
    void feedAu(byte[] au) {
        if (au.length < 2 || (u(au, 0) >> 5) != 4) return;
        int n = u(au, 1);
        int st = 2;
        if (n == 255) {
            if (au.length < 3) return;
            n = 255 + u(au, 2);
            st = 3;
        }
        int end = Math.min(st + n, au.length);
        if (end - st >= 2) feedPad(Arrays.copyOfRange(au, st, end - 2), Arrays.copyOfRange(au, end - 2, end));
    }

    void feedPad(byte[] xpadReversed, byte[] fpad) {
        int ind = (u(fpad, 0) >> 4) & 3;
        boolean ci = ((u(fpad, 1) >> 1) & 1) == 1;
        byte[] x = new byte[xpadReversed.length];
        for (int i = 0; i < x.length; i++) x[i] = xpadReversed[x.length - 1 - i];
        if (ind == 0 || x.length == 0) return;
        List<int[]> apps = new ArrayList<>();
        List<byte[]> data = new ArrayList<>();
        if (ci) {
            int i = 0;
            List<int[]> cis = new ArrayList<>();
            if (ind == 1) {
                cis.add(new int[]{u(x, 0) & 0x1F, 3});
                i = 1;
            } else {
                while (i < x.length && cis.size() < 4) {
                    int app = u(x, i) & 0x1F;
                    int len = XPAD_LEN[u(x, i) >> 5];
                    i++;
                    if (app == 0) break;
                    cis.add(new int[]{app, len});
                }
            }
            int total = 0;
            for (int[] c : cis) {
                apps.add(new int[]{c[0]});
                data.add(Arrays.copyOfRange(x, Math.min(i, x.length), Math.min(i + c[1], x.length)));
                i += c[1];
                total += c[1];
            }
            lastXpadLen = ind == 1 ? 3 : total;
        } else if (lastApp >= 0) {
            int n = x.length;
            if (n > 0) {
                apps.add(new int[]{contType(lastApp)});
                data.add(Arrays.copyOfRange(x, 0, Math.min(n, x.length)));
            }
        }
        for (int k = 0; k < apps.size(); k++) {
            subfield(apps.get(k)[0], data.get(k));
            lastApp = apps.get(k)[0];
        }
    }

    private static int contType(int app) { return app == 2 ? 3 : app == 12 ? 13 : app == 14 ? 15 : app; }

    private void subfield(int app, byte[] d) {
        if (app == 1 && d.length >= 2) {
            motLen = ((u(d, 0) & 0x3F) << 8) | u(d, 1);
        } else if (app == 2 && d.length >= 2) {
            int b0 = u(d, 0);
            int need = (b0 & 0x10) != 0
                    ? ((b0 & 0x0F) == 1 ? 4 : 2 + (u(d, 1) & 0x0F) + 1 + 2)
                    : 2 + (b0 & 0x0F) + 1 + 2;
            byte[] g = dlAsm.start(d, need);
            if (g != null) dlGroup(g);
        } else if (app == 3) {
            byte[] g = dlAsm.cont(d);
            if (g != null) dlGroup(g);
        } else if (app == 12 && motLen != 0) {
            byte[] g = motAsm.start(d, motLen);
            if (g != null) motGroup(g);
        } else if (app == 13) {
            byte[] g = motAsm.cont(d);
            if (g != null) motGroup(g);
        }
    }

    private static boolean crcOk(byte[] dg) {
        return dg.length >= 2 && (DabSuperframe.crc16(dg, 0, dg.length - 2) ^ 0xFFFF) == ((u(dg, dg.length - 2) << 8) | u(dg, dg.length - 1));
    }

    private void dlGroup(byte[] dg) {
        if (dg.length < 4 || !crcOk(dg)) return;
        int b0 = u(dg, 0), b1 = u(dg, 1);
        int toggle = b0 >> 7;
        boolean first = ((b0 >> 6) & 1) == 1;
        boolean last = ((b0 >> 5) & 1) == 1;
        if (((b0 >> 4) & 1) == 1) {
            if ((b0 & 0x0F) == 1) { label = null; listener.onLabel(""); }
            return;
        }
        if (toggle != dlToggle) { dlToggle = toggle; dlSegs.clear(); dlLast.clear(); }
        int seg = first ? 0 : (b1 >> 4) & 7;
        if (first) dlCharset = b1 >> 4;
        dlSegs.put(seg, Arrays.copyOfRange(dg, 2, dg.length - 2));
        dlLast.put(seg, last);
        int lastSeg = -1;
        for (Map.Entry<Integer, Boolean> e : dlLast.entrySet()) if (e.getValue()) { lastSeg = e.getKey(); break; }
        if (lastSeg < 0) return;
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        for (int k = 0; k <= lastSeg; k++) {
            byte[] part = dlSegs.get(k);
            if (part == null) return;
            raw.write(part, 0, part.length);
        }
        byte[] r = raw.toByteArray();
        String text = DabText.decode(r, 0, r.length, dlCharset);
        if (!text.equals(label)) { label = text; listener.onLabel(text); }
    }

    private void motGroup(byte[] dg) {
        if (dg.length < 2) return;
        int b0 = u(dg, 0);
        boolean ext = (b0 >> 7) == 1;
        boolean crcf = ((b0 >> 6) & 1) == 1;
        boolean segf = ((b0 >> 5) & 1) == 1;
        boolean uaf = ((b0 >> 4) & 1) == 1;
        int type = b0 & 0x0F;
        if (crcf && !crcOk(dg)) return;
        int i = 2 + (ext ? 2 : 0);
        boolean last = false;
        int segNo = 0;
        if (segf) {
            if (i + 2 > dg.length) return;
            last = (u(dg, i) >> 7) == 1;
            segNo = ((u(dg, i) & 0x7F) << 8) | u(dg, i + 1);
            i += 2;
        }
        int tid = -1;
        if (uaf) {
            if (i >= dg.length) return;
            int li = u(dg, i) & 0x0F;
            if ((u(dg, i) & 0x10) != 0 && li >= 2 && i + 2 < dg.length) tid = (u(dg, i + 1) << 8) | u(dg, i + 2);
            i += 1 + li;
        }
        int end = dg.length - (crcf ? 2 : 0);
        if (tid < 0 || (type != 3 && type != 4) || i + 2 > end || segNo >= MOT_MAX_SEGMENTS) return;
        MotObject o = mot.get(tid);
        if (o == null) { o = new MotObject(); mot.put(tid, o); }
        byte[] seg = Arrays.copyOfRange(dg, i + 2, end);
        Map<Integer, byte[]> parts = type == 3 ? o.hdr : o.body;
        byte[] old = parts.get(segNo);
        o.bytes += seg.length - (old == null ? 0 : old.length);
        if (o.bytes > MOT_MAX_BYTES) { mot.remove(tid); return; }
        parts.put(segNo, seg);
        if (last) { if (type == 3) o.lastHdr = segNo; else o.lastBody = segNo; }
        motTry(tid, o);
    }

    private static byte[] join(Map<Integer, byte[]> parts, int last) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int k = 0; k <= last; k++) { byte[] p = parts.get(k); out.write(p, 0, p.length); }
        return out.toByteArray();
    }

    private void motTry(int tid, MotObject o) {
        if (o.lastHdr < 0 || o.lastBody < 0) return;
        for (int k = 0; k <= o.lastHdr; k++) if (!o.hdr.containsKey(k)) return;
        for (int k = 0; k <= o.lastBody; k++) if (!o.body.containsKey(k)) return;
        byte[] hdr = join(o.hdr, o.lastHdr);
        byte[] body = join(o.body, o.lastBody);
        if (hdr.length < 7) return;
        int bodySize = (u(hdr, 0) << 20) | (u(hdr, 1) << 12) | (u(hdr, 2) << 4) | (u(hdr, 3) >> 4);
        mot.remove(tid);
        if (body.length != bodySize) return;
        listener.onSlide(body);
    }
}
