package de.ronny.pololauncher;

import java.io.ByteArrayOutputStream;

/**
 * Framing of the Si4684 DAB module (Eonon A503, USB 1a86:5537).
 * Host → module: {@code 55 10 L2 L1 L0} + {@code AA cmd NH NL payload BB} + sum of the AA..BB bytes (mod 256) + {@code 11},
 * L = N + 5, lengths big-endian. Module → host: {@code AA type NH NL payload BB}, type = cmd | 0x80.
 * Protocol knowledge from the open-source DABplay+ project (MIT, docs/protocol-si4684.md), implemented here in Java.
 */
final class DabFrames {
    private DabFrames() {}

    /** The module's 41-channel band III list (freqIdx indexes it). */
    static final String[] BAND3_NAME = {
        "5A", "5B", "5C", "5D", "6A", "6B", "6C", "6D", "7A", "7B", "7C", "7D", "8A", "8B", "8C", "8D", "9A", "9B", "9C", "9D",
        "10A", "10N", "10B", "10C", "10D", "11A", "11N", "11B", "11C", "11D", "12A", "12N", "12B", "12C", "12D",
        "13A", "13B", "13C", "13D", "13E", "13F"};
    static final int[] BAND3_KHZ = {
        174928, 176640, 178352, 180064, 181936, 183648, 185360, 187072, 188928, 190640, 192352, 194064, 195936, 197648,
        199360, 201072, 202928, 204640, 206352, 208064, 209936, 210096, 211648, 213360, 215072, 216928, 217088,
        218640, 220352, 222064, 223936, 224096, 225648, 227360, 229072, 230784, 232496, 234208, 235776, 237488, 239200};

    static byte[] command(int cmd, byte[] payload) {
        int n = payload == null ? 0 : payload.length;
        byte[] out = new byte[5 + 4 + n + 1 + 2];
        int l = 4 + n + 1;
        out[0] = 0x55; out[1] = 0x10; out[2] = (byte) (l >> 16); out[3] = (byte) (l >> 8); out[4] = (byte) l;
        out[5] = (byte) 0xAA; out[6] = (byte) cmd; out[7] = (byte) (n >> 8); out[8] = (byte) n;
        if (n > 0) System.arraycopy(payload, 0, out, 9, n);
        out[9 + n] = (byte) 0xBB;
        int sum = 0;
        for (int i = 5; i <= 9 + n; i++) sum += out[i] & 0xFF;
        out[10 + n] = (byte) sum;
        out[11 + n] = 0x11;
        return out;
    }

    interface FrameSink { void onFrame(int type, byte[] payload); }

    /**
     * Module → host frames from a byte stream: a byte-wise state machine whose state survives USB reads. Resynchronises
     * like DABdream+: a length over {@link #MAX} or a missing 0xBB drops that byte and hunts for the next 0xAA.
     */
    static final class Parser {
        static final int MAX = 16384;
        private final FrameSink sink;
        private int state;          // 0 idle, 1 type, 2 len hi, 3 len lo, 4 data, 5 footer
        private int type;
        private int len;
        private int fill;
        private final byte[] buf = new byte[MAX];

        Parser(FrameSink sink) { this.sink = sink; }

        void feed(byte[] b, int n) {
            for (int i = 0; i < n; i++) {
                int v = b[i] & 0xFF;
                switch (state) {
                    case 0: if (v == 0xAA) state = 1; break;
                    case 1: type = v; state = 2; break;
                    case 2: len = v << 8; state = 3; break;
                    case 3:
                        len |= v; fill = 0;
                        state = len > MAX ? 0 : len == 0 ? 5 : 4;
                        break;
                    case 4:
                        buf[fill++] = (byte) v;
                        if (fill >= len) state = 5;
                        break;
                    default:
                        if (v == 0xBB) {
                            byte[] p = new byte[len];
                            System.arraycopy(buf, 0, p, 0, len);
                            sink.onFrame(type, p);
                        }
                        state = 0;
                }
            }
        }
    }

    /** Collects the bytes of a payload (used by the slideshow assembly). */
    static ByteArrayOutputStream newBuffer() { return new ByteArrayOutputStream(); }
}
