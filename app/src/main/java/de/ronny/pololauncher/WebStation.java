package de.ronny.pololauncher;

/** One web radio station (from radio-browser.info or a saved favourite). */
final class WebStation {
    final String id;
    final String name;
    final String url;
    final String favicon;
    /** Short extra line, e.g. "DE · MP3 128 kbit/s". */
    final String meta;

    WebStation(String id, String name, String url, String favicon, String meta) {
        this.url = clean(url);
        this.name = clean(name).isEmpty() ? this.url : clean(name);
        this.id = clean(id).isEmpty() ? Integer.toHexString(this.url.hashCode()) : clean(id);
        this.favicon = clean(favicon);
        this.meta = clean(meta);
    }

    boolean playable() { return isDab() || url.startsWith("http://") || url.startsWith("https://"); }

    /** A DAB+ station of the built-in receiver (url dab://sid/cid/freqIdx). */
    boolean isDab() { return url.startsWith("dab://"); }

    String toLine() { return id + "\t" + name + "\t" + url + "\t" + favicon + "\t" + meta; }

    /** Null for lines that are broken or have no usable URL. */
    static WebStation fromLine(String line) {
        if (line == null) return null;
        String[] f = line.split("\t", -1);
        if (f.length < 5) return null;
        WebStation s = new WebStation(f[0], f[1], f[2], f[3], f[4]);
        return s.playable() ? s : null;
    }

    /** One line, no tabs/newlines, bounded length. */
    static String clean(String s) {
        if (s == null) return "";
        String v = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim();
        return v.length() > 300 ? v.substring(0, 300) : v;
    }

    /** First letters of the name for the logo placeholder. */
    String initials() {
        StringBuilder out = new StringBuilder();
        for (String part : name.split("[^\\p{L}\\p{N}]+")) {
            if (part.isEmpty()) continue;
            out.append(Character.toUpperCase(part.charAt(0)));
            if (out.length() >= 2) break;
        }
        return out.length() == 0 ? "?" : out.toString();
    }
}
