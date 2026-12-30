package de.ronny.pololauncher;

import java.util.Locale;

/** A service from the module's list; converts to and from the app's common station type (url {@code dab://sid/cid/freqIdx}). */
final class DabEntry {
    final int freqIdx;
    final long sid;
    final int cid;
    final String label;
    final String ensembleLabel;
    final int pty;

    DabEntry(int freqIdx, long sid, int cid, String label, String ensembleLabel, int pty) {
        this.freqIdx = freqIdx;
        this.sid = sid;
        this.cid = cid;
        this.label = label;
        this.ensembleLabel = ensembleLabel;
        this.pty = pty;
    }

    int freqKhz() { return freqIdx >= 0 && freqIdx < DabFrames.BAND3_KHZ.length ? DabFrames.BAND3_KHZ[freqIdx] : 0; }

    String channel() { return freqIdx >= 0 && freqIdx < DabFrames.BAND3_NAME.length ? DabFrames.BAND3_NAME[freqIdx] : "?"; }

    static String id(long sid) { return String.format(Locale.US, "dab:%08x", sid); }

    WebStation toStation() {
        String meta = (ensembleLabel.isEmpty() ? "" : ensembleLabel + " · ") + channel();
        return new WebStation(id(sid), label.isEmpty() ? String.format(Locale.US, "%08x", sid) : label,
                String.format(Locale.US, "dab://%08x/%04x/%d", sid, cid, freqIdx), "", "DAB+ · " + meta);
    }

    /** Null if the station is not a DAB station or its url is broken. */
    static DabEntry fromStation(WebStation s) {
        if (s == null || !s.url.startsWith("dab://")) return null;
        String[] p = s.url.substring(6).split("/");
        if (p.length != 3) return null;
        try {
            long sid = Long.parseLong(p[0], 16);
            int cid = Integer.parseInt(p[1], 16);
            int fi = Integer.parseInt(p[2]);
            if (fi < 0 || fi >= DabFrames.BAND3_KHZ.length) return null;
            return new DabEntry(fi, sid, cid, s.name, "", 0);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
