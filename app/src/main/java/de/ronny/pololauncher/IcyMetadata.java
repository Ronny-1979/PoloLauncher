package de.ronny.pololauncher;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads the current title ("StreamTitle") out of a SHOUTcast/Icecast stream. */
final class IcyMetadata {
    private static final Pattern TITLE = Pattern.compile("StreamTitle='(.*?)';", Pattern.DOTALL);
    static final int MAX_META_INTERVAL = 65_536;

    private IcyMetadata() {}

    /** Title from a metadata block like {@code StreamTitle='Artist - Song';StreamUrl='';}; null if none. */
    static String streamTitle(String block) {
        if (block == null) return null;
        Matcher m = TITLE.matcher(block);
        if (!m.find()) return null;
        return cleanTitle(m.group(1));
    }

    static String cleanTitle(String raw) {
        if (raw == null) return null;
        String t = raw.replace('\n', ' ').replace('\r', ' ').trim();
        if (t.isEmpty() || t.equals("-") || t.equals("--")) return null;
        return t.length() > 140 ? t.substring(0, 140) : t;
    }

    /**
     * Skips {@code metaInt} audio bytes, then reads one metadata block. Returns its title or null.
     * Throws IOException if the stream ends early.
     */
    static String readTitle(InputStream in, int metaInt) throws IOException {
        if (metaInt <= 0 || metaInt > MAX_META_INTERVAL) return null;
        skipFully(in, metaInt);
        int blocks = in.read();
        if (blocks < 0) throw new IOException("Stream zu Ende");
        if (blocks == 0) return null;
        byte[] data = new byte[blocks * 16];
        int off = 0;
        while (off < data.length) {
            int n = in.read(data, off, data.length - off);
            if (n < 0) throw new IOException("Stream zu Ende");
            off += n;
        }
        int len = data.length;
        while (len > 0 && data[len - 1] == 0) len--;
        Charset cs = StandardCharsets.UTF_8;
        String text = new String(data, 0, len, cs);
        if (text.indexOf('\uFFFD') >= 0) text = new String(data, 0, len, StandardCharsets.ISO_8859_1);
        return streamTitle(text);
    }

    /** Value of the icy-metaint header (0 if missing/invalid). Header lines are given without line breaks. */
    static int parseMetaInt(java.util.List<String> headerLines) {
        for (String line : headerLines) {
            int colon = line.indexOf(':');
            if (colon <= 0) continue;
            if (line.substring(0, colon).trim().toLowerCase(java.util.Locale.ROOT).equals("icy-metaint")) {
                try { return Integer.parseInt(line.substring(colon + 1).trim()); } catch (NumberFormatException e) { return 0; }
            }
        }
        return 0;
    }

    /** Value of a header (case-insensitive) or null. */
    static String header(java.util.List<String> headerLines, String name) {
        for (String line : headerLines) {
            int colon = line.indexOf(':');
            if (colon > 0 && line.substring(0, colon).trim().equalsIgnoreCase(name)) return line.substring(colon + 1).trim();
        }
        return null;
    }

    /** Status code from "HTTP/1.1 200 OK" or "ICY 200 OK"; 0 if unreadable. */
    static int statusCode(String statusLine) {
        if (statusLine == null) return 0;
        String[] parts = statusLine.trim().split("\\s+");
        if (parts.length < 2) return 0;
        try { return Integer.parseInt(parts[1]); } catch (NumberFormatException e) { return 0; }
    }

    /** {artist, title} from "Artist - Title"; without separator {"", whole text}. */
    static String[] splitArtistTitle(String text) {
        if (text == null) return new String[]{"", ""};
        int i = text.indexOf(" - ");
        if (i <= 0 || i + 3 >= text.length()) return new String[]{"", text};
        return new String[]{text.substring(0, i).trim(), text.substring(i + 3).trim()};
    }

    private static void skipFully(InputStream in, long count) throws IOException {
        byte[] sink = new byte[4096];
        long left = count;
        while (left > 0) {
            int n = in.read(sink, 0, (int) Math.min(sink.length, left));
            if (n < 0) throw new IOException("Stream zu Ende");
            left -= n;
        }
    }
}
