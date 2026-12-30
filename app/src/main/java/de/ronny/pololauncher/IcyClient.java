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

    /** Title of the stream or null (no metadata). Throws IOException on connection problems. */
    static String fetchTitle(String address) throws IOException {
        String current = address;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            URI uri = URI.create(current);
            boolean tls = "https".equalsIgnoreCase(uri.getScheme());
            int port = uri.getPort() > 0 ? uri.getPort() : tls ? 443 : 80;
            String path = (uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath())
                    + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery());
            try (Socket socket = tls ? SSLSocketFactory.getDefault().createSocket() : new Socket()) {
                socket.connect(new InetSocketAddress(uri.getHost(), port), 6_000);
                socket.setSoTimeout(8_000);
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
                int metaInt = IcyMetadata.parseMetaInt(headers);
                if (metaInt <= 0) return null;
                return IcyMetadata.readTitle(in, metaInt);
            }
        }
        throw new IOException("Zu viele Weiterleitungen");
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
