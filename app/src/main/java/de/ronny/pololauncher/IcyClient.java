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
                if (tls) ((javax.net.ssl.SSLSocket) socket).startHandshake();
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

    /**
     * Stays connected and reports every new title until {@code stop} is true or the connection ends (IOException).
     * Returns false if the stream carries no metadata at all.
     */
    static boolean watch(String address, TitleSink sink, java.util.function.BooleanSupplier stop) throws IOException {
        try (Stream stream = open(address, 15_000)) {
            if (stream.metaInt <= 0) return false;
            String last = null;
            while (!stop.getAsBoolean()) {
                String title = IcyMetadata.readTitle(stream.in, stream.metaInt);
                if (title != null && !title.equals(last)) { last = title; sink.title(title); }
            }
            return true;
        }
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
