package de.ronny.pololauncher;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Drives the Si4684 module driver against a simulated module (no hardware). */
public class DabTunerTest {
    static int fails;
    static void check(boolean ok, String name) { if (!ok) { fails++; System.out.println("FAIL: " + name); } }

    static byte[] frame(int type, byte[] payload) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(0xAA); o.write(type); o.write(payload.length >> 8); o.write(payload.length);
        o.write(payload, 0, payload.length); o.write(0xBB);
        return o.toByteArray();
    }

    static byte[] hex(String s) {
        String[] p = s.trim().split("\\s+");
        byte[] b = new byte[p.length];
        for (int i = 0; i < p.length; i++) b[i] = (byte) Integer.parseInt(p[i], 16);
        return b;
    }

    static byte[] record(int idx, int freqIdx, long sid, int cid, String label, String ens) {
        byte[] r = new byte[44];
        r[0] = (byte) idx; r[1] = (byte) freqIdx;
        r[2] = (byte) (sid >> 24); r[3] = (byte) (sid >> 16); r[4] = (byte) (sid >> 8); r[5] = (byte) sid;
        r[6] = (byte) (cid >> 8); r[7] = (byte) cid; r[8] = 15;
        byte[] l = label.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        System.arraycopy(l, 0, r, 9, Math.min(l.length, 16));
        r[26] = 10; r[27] = 15;
        byte[] e = ens.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        System.arraycopy(e, 0, r, 28, Math.min(e.length, 16));
        return r;
    }

    /** A module that answers like the documented one; records what the host sends. */
    static final class FakeModule implements DabTuner.Transport {
        final List<int[]> sent = new ArrayList<>();          // {cmd, payload...}
        final ByteArrayOutputStream replies = new ByteArrayOutputStream();
        final ByteArrayOutputStream audio = new ByteArrayOutputStream();
        boolean answerVersion = true;
        int selSidIdx = -1; long selSid; int selCid; int level = 4; int statusFlags;
        byte[] list;

        @Override public int write(int ep, byte[] d, int timeout) throws IOException {
            if (ep != DabTuner.EP_COMMANDS) throw new IOException("wrong endpoint");
            // frame check: 55 10 L2 L1 L0 AA cmd NH NL payload BB CS 11
            check((d[0] & 0xFF) == 0x55 && d[1] == 0x10 && (d[d.length - 1] & 0xFF) == 0x11, "host frame header/trailer");
            int n = ((d[7] & 0xFF) << 8) | (d[8] & 0xFF);
            int l = ((d[2] & 0xFF) << 16) | ((d[3] & 0xFF) << 8) | (d[4] & 0xFF);
            check(l == n + 5 && d.length == 5 + l + 2, "host frame length field");
            int sum = 0;
            for (int i = 5; i < 5 + l; i++) sum += d[i] & 0xFF;
            check((d[5 + l] & 0xFF) == (sum & 0xFF), "host frame checksum");
            int cmd = d[6] & 0xFF;
            int[] rec = new int[1 + n];
            rec[0] = cmd;
            for (int i = 0; i < n; i++) rec[1 + i] = d[9 + i] & 0xFF;
            sent.add(rec);
            switch (cmd) {
                case 0x30: if (answerVersion) put(0xB0, "V1.7".getBytes()); break;
                case 0x40: put(0xC0, status()); break;
                case 0x47: if (list != null) put(0xC7, list); break;
                case 0x01: put(0x81, new byte[]{50, 0, 3}); put(0x81, new byte[]{100, 0, 3}); break;
                case 0x48: put(0xC8, new byte[]{1}); break;
                case 0x44:
                    selSidIdx = rec[1];
                    selSid = ((long) rec[3] << 24) | ((long) rec[4] << 16) | ((long) rec[5] << 8) | rec[6];
                    selCid = (rec[7] << 8) | rec[8];
                    put(0xC4, new byte[]{1});
                    break;
                case 0x21: put(0xA1, concat(new byte[]{15}, "Artist - Titel".getBytes())); break;
                default:
            }
            return d.length;
        }

        byte[] status() {
            byte[] s = new byte[21];
            s[0] = (byte) (selSidIdx < 0 ? 0 : 7);
            s[2] = (byte) (selSid >> 24); s[3] = (byte) (selSid >> 16); s[4] = (byte) (selSid >> 8); s[5] = (byte) selSid;
            s[6] = (byte) (selCid >> 8); s[7] = (byte) selCid; s[10] = (byte) level; s[20] = (byte) statusFlags;
            return s;
        }

        void put(int type, byte[] payload) { byte[] f = frame(type, payload); replies.write(f, 0, f.length); }

        @Override public synchronized int read(int ep, byte[] buf, int timeout) {
            ByteArrayOutputStream src = ep == DabTuner.EP_REPLIES ? replies : audio;
            byte[] all = src.toByteArray();
            if (all.length == 0) return 0;
            int n = Math.min(all.length, buf.length);
            System.arraycopy(all, 0, buf, 0, n);
            src.reset();
            src.write(all, n, all.length - n);
            return n;
        }

        @Override public void close() {}
        int count(int cmd) { int c = 0; for (int[] r : sent) if (r[0] == cmd) c++; return c; }
    }

    static byte[] concat(byte[] a, byte[] b) { byte[] o = new byte[a.length + b.length]; System.arraycopy(a, 0, o, 0, a.length); System.arraycopy(b, 0, o, a.length, b.length); return o; }

    static final class Rec implements DabTuner.Listener {
        int pcmBytes; boolean started, notFound; final List<String> texts = new ArrayList<>(); final List<byte[]> slides = new ArrayList<>();
        @Override public void onPcm(byte[] d, int rate, int ch) { pcmBytes += d.length; check(rate == 48000 && ch == 2 && d.length % 4 == 0, "pcm format and whole frames"); }
        @Override public void onStarted() { started = true; }
        @Override public void onServiceNotFound() { notFound = true; }
        @Override public void onText(String t) { texts.add(t); }
        @Override public void onSlide(byte[] b) { slides.add(b); }
    }

    public static void main(String[] args) throws Exception {
        // documented example frame
        byte[] st = DabFrames.command(0x40, null);
        check(java.util.Arrays.equals(st, hex("55 10 00 00 05 AA 40 00 00 BB A5 11")), "status request matches the documented frame");
        byte[] withPayload = DabFrames.command(0x0C, new byte[]{1});
        check(withPayload.length == 13 && (withPayload[4] & 0xFF) == 6, "payload frame length");

        // parser: split reads, two frames in one read, garbage, bad footer
        List<String> got = new ArrayList<>();
        DabFrames.Parser parser = new DabFrames.Parser((type, p) -> got.add(type + ":" + p.length));
        byte[] f1 = frame(0xC0, new byte[21]), f2 = frame(0xC8, new byte[]{1});
        byte[] both = concat(concat(new byte[]{1, 2, 3}, f1), f2);
        parser.feed(both, 10); parser.feed(java.util.Arrays.copyOfRange(both, 10, both.length), both.length - 10);
        check(got.equals(java.util.Arrays.asList("192:21", "200:1")), "parser split reads + garbage: " + got);
        got.clear();
        byte[] bad = frame(0xC8, new byte[]{1}); bad[bad.length - 1] = 0x00;
        parser.feed(concat(bad, frame(0xC8, new byte[]{2})), bad.length + 6);
        check(got.size() == 1, "parser drops frame without 0xBB");

        // EBU text
        check("Café Ärger".equals(DabText.decode(new byte[]{'C', 'a', 'f', (byte) 0x82, ' ', (byte) 0xD1, 'r', 'g', 'e', 'r'}, 0, 10, 0)), "EBU Latin decode");

        // station conversion
        DabEntry e0 = new DabEntry(7, 0xD3A1L, 0x0102, "Sunshine Live", "MDR Sachsen", 10);
        WebStation ws = e0.toStation();
        check(ws.id.equals("dab:0000d3a1") && ws.url.equals("dab://0000d3a1/0102/7") && ws.playable() && ws.isDab(), "dab station fields");
        DabEntry back = DabEntry.fromStation(WebStation.fromLine(ws.toLine()));
        check(back != null && back.sid == 0xD3A1L && back.cid == 0x0102 && back.freqIdx == 7 && back.channel().equals("6D") && back.freqKhz() == 187072, "dab station round trip");
        check(DabEntry.fromStation(new WebStation("x", "n", "https://a/b", "", "")) == null, "web station is not DAB");

        // init + scan + play against the simulated module
        long[] now = {0};
        FakeModule m = new FakeModule();
        ByteArrayOutputStream list = new ByteArrayOutputStream();
        byte[] r1 = record(0, 7, 0xD3A1L, 0x0102, "Sunshine Live", "MDR Sachsen"), r2 = record(1, 7, 0xD3A2L, 0x0103, "MDR Jump", "MDR Sachsen");
        list.write(r1, 0, 44); list.write(r2, 0, 44);
        m.list = list.toByteArray();
        Rec rec = new Rec();
        DabTuner t = DabTuner.forTest(m, rec, () -> now[0]++, ms -> now[0] += ms);
        t.init();
        check(t.description().contains("V1.7"), "version in description: " + t.description());
        check(m.count(0x30) == 1 && m.count(0x32) == 1 && m.count(0x40) >= 1 && m.count(0x47) >= 1, "init sequence");
        int[] pr = {0, 0};
        List<DabEntry> found = t.scan((p, n) -> { pr[0] = p; pr[1] = n; }, 60_000);
        check(pr[0] == 100 && pr[1] == 3, "scan progress reported");
        check(found.size() == 2 && found.get(0).label.equals("Sunshine Live") && found.get(1).sid == 0xD3A2L && found.get(0).ensembleLabel.equals("MDR Sachsen"), "scan list parsed");

        m.sent.clear();
        t.play(found.get(0), true);
        check(m.sent.get(0)[0] == 0x0C && m.sent.get(0)[1] == 1, "play: service following on");
        check(m.sent.get(1)[0] == 0x48 && m.sent.get(1)[1] == 0, "play: audio off first");
        int sel = 0; int[] second = null;
        for (int[] r : m.sent) if (r[0] == 0x44) { sel++; second = r; }
        check(sel == 2, "play: selects twice");
        check(second != null && second[1] == 7, "play: second select uses the index the module reported");
        t.pumpReplies(); t.pumpReplies();
        check(rec.started && m.count(0x48) >= 2, "audio on after the status names the station");
        check(m.selSid == 0xD3A1L && m.selCid == 0x0102 && (m.sent.get(m.sent.size() - 1) != null), "selected the right service");

        // audio: whole frames forwarded, odd tail kept
        m.audio.write(new byte[10], 0, 10);
        t.pumpAudio();
        check(rec.pcmBytes == 8, "pcm: 10 bytes -> 8 forwarded");
        m.audio.write(new byte[6], 0, 6);
        t.pumpAudio();
        check(rec.pcmBytes == 16, "pcm: tail joined with next read");
        t.stop();
        m.audio.write(new byte[64], 0, 64);
        t.pumpAudio();
        check(rec.pcmBytes == 16, "pcm dropped after stop");

        // text and slide
        t.play(found.get(0), false);
        t.pumpReplies(); t.pumpReplies();
        m.statusFlags = 1;
        t.pumpReplies();
        m.put(0xC0, m.status());
        t.pumpReplies(); t.pumpReplies();
        check(rec.texts.contains("Artist - Titel"), "dynamic label text delivered: " + rec.texts);
        byte[] jpeg = {(byte) 0xFF, (byte) 0xD8, 1, 2, 3};
        byte[] hdr = new byte[8]; hdr[0] = 0x73; hdr[6] = 5;
        byte[] ch = new byte[9 + jpeg.length]; ch[0] = 0x74; ch[2] = (byte) 0x80; ch[3] = 0; ch[6] = 5; ch[7] = 0; ch[8] = (byte) jpeg.length;
        System.arraycopy(jpeg, 0, ch, 9, jpeg.length);
        m.put(0xB1, hdr); m.put(0xB1, ch);
        t.pumpReplies();
        check(rec.slides.size() == 1 && java.util.Arrays.equals(rec.slides.get(0), jpeg), "slideshow assembled");
        check(t.level() >= 0 && t.level() <= 5, "level known and in range");

        // no version reply: 0x32 is not sent
        FakeModule silent = new FakeModule(); silent.answerVersion = false;
        DabTuner t2 = DabTuner.forTest(silent, new Rec(), () -> now[0]++, ms -> now[0] += ms);
        t2.init();
        check(silent.count(0x32) == 0 && silent.count(0x40) >= 1, "no version reply: no 0x32");

        System.out.println(fails == 0 ? "DabTunerTest OK" : "DabTunerTest FAILED");
        if (fails != 0) System.exit(1);
    }
}
