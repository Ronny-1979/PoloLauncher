package de.ronny.pololauncher;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import javax.net.ssl.SSLSocketFactory;

/**
 * Reads the current title from a SHOUTcast/Icecast stream over a plain socket (HTTP/1.0). A socket is used because
 * the system HTTP client does not reliably accept the "ICY 200 OK" status line and does not follow http/https redirects.
 */
final class IcyClient {
    private static final int MAX_REDIRECTS = 4;

    private IcyClient() {}

    /** An open stream connection positioned at the first audio byte. */
    static final class Stream implements java.io.Closeable {
        final Socket socket;
        final InputStream in;
        final int metaInt;
        Stream(Socket socket, InputStream in, int metaInt) { this.socket = socket; this.in = in; this.metaInt = metaInt; }
        @Override public void close() { try { socket.close(); } catch (IOException ignored) { /* closed */ } }
    }

    /** Opens the stream (follows redirects). The caller closes it. */
    static Stream open(String address, int readTimeoutMs) throws IOException {
        String current = address;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            URI uri = URI.create(current);
            boolean tls = "https".equalsIgnoreCase(uri.getScheme());
            int port = uri.getPort() > 0 ? uri.getPort() : tls ? 443 : 80;
            String path = (uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath())
                    + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery());
            Socket socket = tls ? SSLSocketFactory.getDefault().createSocket() : new Socket();
            boolean keep = false;
            try {
                socket.connect(new InetSocketAddress(uri.getHost(), port), 6_000);
                socket.setSoTimeout(readTimeoutMs);
                if (tls) {
                    javax.net.ssl.SSLSocket ssl = (javax.net.ssl.SSLSocket) socket;
                    ssl.startHandshake();
                    // The system socket checks the certificate chain but not that it belongs to this host name.
                    if (!javax.net.ssl.HttpsURLConnection.getDefaultHostnameVerifier().verify(uri.getHost(), ssl.getSession()))
                        throw new IOException("Zertifikat passt nicht zum Servernamen");
                }
                OutputStream out = socket.getOutputStream();
                String request = "GET " + path + " HTTP/1.0\r\nHost: " + uri.getHost()
                        + "\r\nIcy-MetaData: 1\r\nUser-Agent: PoloLauncher/" + BuildConfig.VERSION_NAME
                        + "\r\nAccept: */*\r\nConnection: close\r\n\r\n";
                out.write(request.getBytes(StandardCharsets.ISO_8859_1));
                out.flush();
                InputStream in = new BufferedInputStream(socket.getInputStream());
                String status = readLine(in);
                List<String> headers = new ArrayList<>();
                for (String line; (line = readLine(in)) != null && !line.isEmpty();) {
                    headers.add(line);
                    if (headers.size() > 60) throw new IOException("Zu viele Kopfzeilen");
                }
                int code = IcyMetadata.statusCode(status);
                if (code >= 300 && code < 400) {
                    String location = IcyMetadata.header(headers, "location");
                    if (location == null) throw new IOException("Weiterleitung ohne Ziel");
                    current = uri.resolve(location).toString();
                    continue;
                }
                if (code != 200) throw new IOException("Stream HTTP " + code);
                keep = true;
                return new Stream(socket, in, IcyMetadata.parseMetaInt(headers));
            } finally {
                if (!keep) try { socket.close(); } catch (IOException ignored) { /* closed */ }
            }
        }
        throw new IOException("Zu viele Weiterleitungen");
    }

    interface TitleSink { void title(String title); }

    /** Pause between two short looks into the stream while saving data. */
    static final long SPARING_PAUSE_MS = 20_000L;
    /** Metadata blocks looked at per connection while saving data (the first one normally carries the title). */
    static final int SPARING_MAX_BLOCKS = 4;

    /**
     * Reports every new title until {@code stop} is true or the connection ends (IOException). Returns false if the
     * stream carries no metadata at all.
     * <p>
     * {@code sparing=false}: stays connected (titles appear at once, but the whole audio stream is received a second
     * time). {@code sparing=true}: only looks into the stream for about a second every {@link #SPARING_PAUSE_MS},
     * which saves almost all of that data on a mobile connection; a new title shows up a few seconds late.
     */
    static boolean watch(String address, TitleSink sink, java.util.function.BooleanSupplier stop, boolean sparing) throws IOException {
        if (!sparing) {
            try (Stream stream = open(address, 15_000)) {
                return readTitles(stream, sink, stop, false);
            }
        }
        final String[] last = {null};
        TitleSink once = title -> { if (!title.equals(last[0])) { last[0] = title; sink.title(title); } };
        while (!stop.getAsBoolean()) {
            try (Stream stream = open(address, 15_000)) {
                if (!readTitles(stream, once, stop, true)) return false;
            }
            try {
                for (long waited = 0; waited < SPARING_PAUSE_MS && !stop.getAsBoolean(); waited += 500L) Thread.sleep(500L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return true;
            }
        }
        return true;
    }

    /** Reads titles from an open stream. Returns false if it has no metadata. In sparing mode: stops after the first title. */
    static boolean readTitles(Stream stream, TitleSink sink, java.util.function.BooleanSupplier stop, boolean sparing) throws IOException {
        if (stream.metaInt <= 0) return false;
        String last = null;
        int blocks = 0;
        while (!stop.getAsBoolean()) {
            String title = IcyMetadata.readTitle(stream.in, stream.metaInt);
            blocks++;
            if (title != null && !title.equals(last)) { last = title; sink.title(title); }
            if (sparing && (title != null || blocks >= SPARING_MAX_BLOCKS)) break;
        }
        return true;
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream(80);
        for (int b; (b = in.read()) >= 0;) {
            if (b == '\n') break;
            if (b != '\r') line.write(b);
            if (line.size() > 4_096) throw new IOException("Kopfzeile zu lang");
        }
        return line.toString(StandardCharsets.ISO_8859_1.name());
    }
}
