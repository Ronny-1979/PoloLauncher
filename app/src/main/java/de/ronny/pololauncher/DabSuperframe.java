package de.ronny.pololauncher;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;

/**
 * DAB+ superframe decoding (ETSI TS 102 563): firecode sync, Reed-Solomon per column, access-unit split with CRC.
 * Input is the raw sub-channel stream, output are AAC access units with their AudioSpecificConfig.
 * Java port of the decoder in DABplay+ (MIT, see THIRD_PARTY.md).
 */
final class DabSuperframe {
    static final int MIN_KBPS = 8;
    static final int MAX_KBPS = 1128;

    static final class AccessUnit {
        final byte[] asc;
        final byte[] data;
        final int outputRate;
        final int ausPerSuperframe;
        AccessUnit(byte[] asc, byte[] data, int outputRate, int ausPerSuperframe) {
            this.asc = asc; this.data = data; this.outputRate = outputRate; this.ausPerSuperframe = ausPerSuperframe;
        }
    }

    interface Out { void accessUnit(AccessUnit au); }
    interface Lost { void lost(int count); }

    private final int s;
    private final int sfLen;
    private final DabRs rs = new DabRs();
    private byte[] buf = new byte[0];
    private boolean synced = false;
    private int unsyncedBytes = 0;
    private int ausPerSuperframe = 0;

    int superframes, rsFixed, rsFail, ausOk, ausBad, resyncs;

    /** AUs per superframe of the last good superframe; 0 before the first. */
    int ausPerSuperframe() { return ausPerSuperframe; }

    DabSuperframe(int bitrateKbps) {
        if (bitrateKbps < MIN_KBPS || bitrateKbps > MAX_KBPS) throw new IllegalArgumentException("Bitrate " + bitrateKbps);
        s = bitrateKbps / 8;
        sfLen = 120 * s;
    }

    static int crc16(byte[] d, int from, int to) {
        int crc = 0xFFFF;
        for (int i = from; i < to; i++) {
            crc ^= (d[i] & 0xFF) << 8;
            for (int k = 0; k < 8; k++) crc = (crc & 0x8000) != 0 ? (crc << 1) ^ 0x1021 : crc << 1;
            crc &= 0xFFFF;
        }
        return crc;
    }

    static boolean fibOk(byte[] fib, int off) {
        int crc = crc16(fib, off, off + 30) ^ 0xFFFF;
        return crc == (((fib[off + 30] & 0xFF) << 8) | (fib[off + 31] & 0xFF));
    }

    static int firecode(byte[] d, int from, int len) {
        int crc = 0;
        for (int i = from; i < from + len; i++) {
            crc ^= (d[i] & 0xFF) << 8;
            for (int k = 0; k < 8; k++) crc = (crc & 0x8000) != 0 ? (crc << 1) ^ 0x782F : crc << 1;
            crc &= 0xFFFF;
        }
        return crc;
    }

    private static boolean fireOk(byte[] b, int o) {
        return firecode(b, o + 2, 9) == (((b[o] & 0xFF) << 8) | (b[o + 1] & 0xFF));
    }

    /** Feeds raw sub-channel bytes; out gets every CRC-valid AU, lost the number of AUs that did not make it. */
    void feed(byte[] data, Lost lost, Out out) {
        byte[] nb = new byte[buf.length + data.length];
        System.arraycopy(buf, 0, nb, 0, buf.length);
        System.arraycopy(data, 0, nb, buf.length, data.length);
        buf = nb;
        int pos = 0;
        while (true) {
            if (!synced) {
                int limit = Math.max(0, buf.length - pos - 11);
                int found = -1;
                for (int off = 0; off < limit; off++) if (fireOk(buf, pos + off)) { found = off; break; }
                if (found < 0) { pos += limit; skipped(limit, lost); break; }
                if (found > 0) resyncs++;
                pos += found;
                skipped(found, lost);
                synced = true;
                if (unsyncedBytes * 2 >= sfLen) reportLost(lost, true);
                unsyncedBytes = 0;
            }
            if (buf.length - pos < sfLen) break;
            byte[] sf = Arrays.copyOfRange(buf, pos, pos + sfLen);
            if (!fireOk(sf, 0)) {
                correct(sf);
                if (!fireOk(sf, 0)) { synced = false; pos += 1; skipped(1, lost); continue; }
            } else {
                correct(sf);
            }
            pos += sfLen;
            superframes++;
            accessUnits(sf, lost, out);
        }
        buf = Arrays.copyOfRange(buf, pos, buf.length);
    }

    private void skipped(int n, Lost lost) {
        unsyncedBytes += n;
        while (unsyncedBytes >= sfLen) { unsyncedBytes -= sfLen; reportLost(lost, true); }
    }

    private void reportLost(Lost lost, boolean count) {
        int per = ausPerSuperframe;
        if (per == 0) return;
        if (count) ausBad += per;
        lost.lost(per);
    }

    private void correct(byte[] sf) {
        byte[] cw = new byte[120];
        for (int col = 0; col < s; col++) {
            for (int r = 0; r < 120; r++) cw[r] = sf[col + r * s];
            if (rs.check(cw)) continue;
            if (rs.decode(cw) >= 0) {
                for (int r = 0; r < 120; r++) sf[col + r * s] = cw[r];
                rsFixed++;
            } else {
                rsFail++;
            }
        }
    }

    private void accessUnits(byte[] sf, Lost lost, Out out) {
        int f = sf[2] & 0xFF;
        int dac = (f >> 6) & 1;
        int sbr = (f >> 5) & 1;
        int stereo = (f >> 4) & 1;
        int ps = (f >> 3) & 1;
        int nAu = dac * 2 + sbr == 0 ? 4 : dac * 2 + sbr == 1 ? 2 : dac * 2 + sbr == 2 ? 6 : 3;
        long bits = 0;
        for (int k = 3; k < 11; k++) bits = (bits << 8) | (sf[k] & 0xFF);
        int[] starts = new int[nAu + 1];
        starts[0] = nAu == 2 ? 5 : nAu == 3 ? 6 : nAu == 4 ? 8 : 11;
        for (int k = 0; k < nAu - 1; k++) starts[k + 1] = (int) ((bits >>> (64 - 12 * (k + 1))) & 0xFFF);
        starts[nAu] = 110 * s;
        int outRate = dac == 1 ? 48000 : 32000;
        int core = sbr == 1 ? outRate / 2 : outRate;
        byte[] asc = buildAsc(core, outRate, sbr == 1, ps == 1, stereo == 1);
        byte[][] aus = new byte[nAu][];
        int good = 0;
        for (int k = 0; k < nAu; k++) {
            int a = starts[k], b = starts[k + 1];
            if (!(a < b && b <= 110 * s) || b - a < 3) continue;
            if ((crc16(sf, a, b - 2) ^ 0xFFFF) != (((sf[b - 2] & 0xFF) << 8) | (sf[b - 1] & 0xFF))) continue;
            aus[k] = Arrays.copyOfRange(sf, a, b - 2);
            good++;
        }
        ausOk += good;
        ausBad += nAu - good;
        if (good == 0) { reportLost(lost, false); return; }
        ausPerSuperframe = nAu;
        for (byte[] au : aus) {
            if (au != null) out.accessUnit(new AccessUnit(asc, au, outRate, nAu));
            else lost.lost(1);
        }
    }

    private static int srIndex(int rate) {
        switch (rate) {
            case 48000: return 3;
            case 32000: return 5;
            case 24000: return 6;
            default: return 8;
        }
    }

    /** AudioSpecificConfig for DAB+ AUs: AAC-LC core, 960-sample frames, SBR/PS sync extensions. */
    static byte[] buildAsc(int coreRate, int outputRate, boolean sbr, boolean ps, boolean stereo) {
        BitWriter w = new BitWriter();
        w.put(2, 5);
        w.put(srIndex(coreRate), 4);
        w.put(stereo && !ps ? 2 : 1, 4);
        w.put(1, 1);
        w.put(0, 1);
        w.put(0, 1);
        if (sbr) {
            w.put(0x2B7, 11);
            w.put(5, 5);
            w.put(1, 1);
            w.put(srIndex(outputRate), 4);
            if (ps) { w.put(0x548, 11); w.put(1, 1); }
        }
        return w.bytes();
    }

    private static final class BitWriter {
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private int cur = 0, n = 0;
        void put(int v, int bits) {
            for (int i = bits - 1; i >= 0; i--) {
                cur = (cur << 1) | ((v >> i) & 1);
                if (++n == 8) { bytes.write(cur); cur = 0; n = 0; }
            }
        }
        byte[] bytes() {
            if (n > 0) { bytes.write(cur << (8 - n)); cur = 0; n = 0; }
            return bytes.toByteArray();
        }
    }
}
