package de.ronny.pololauncher;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.KeyStore;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

/**
 * TLS trust that completes an incomplete server chain, like a browser does. Some servers send only their own
 * certificate and leave out the intermediate one; Android then reports "Trust anchor for certification path
 * not found". This manager first asks the normal system trust store. Only when that fails does it download
 * the missing issuer certificates named in the certificate's "Authority Information Access" extension and
 * asks the system trust store again with the completed chain. The result is still checked against the
 * system's trusted roots, so nothing is trusted that the system would not trust.
 */
final class AiaTrust implements X509TrustManager {
    private static final int MAX_STEPS = 4;
    private static final int MAX_CERT_BYTES = 32 * 1024;
    /** DER of OID 1.3.6.1.5.5.7.48.2 (id-ad-caIssuers). */
    private static final byte[] CA_ISSUERS_OID = {0x2B, 0x06, 0x01, 0x05, 0x05, 0x07, 0x30, 0x02};

    private final X509TrustManager system;

    private AiaTrust(X509TrustManager system) { this.system = system; }

    /** Socket factory that trusts what the system trusts, plus servers whose chain is only missing intermediates. */
    static SSLSocketFactory socketFactory() throws Exception {
        TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        factory.init((KeyStore) null);
        X509TrustManager system = null;
        for (TrustManager tm : factory.getTrustManagers())
            if (tm instanceof X509TrustManager) { system = (X509TrustManager) tm; break; }
        if (system == null) throw new IllegalStateException("Kein System-Zertifikatsspeicher");
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, new TrustManager[] {new AiaTrust(system)}, null);
        return context.getSocketFactory();
    }

    @Override public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
        system.checkClientTrusted(chain, authType);
    }

    @Override public X509Certificate[] getAcceptedIssuers() { return system.getAcceptedIssuers(); }

    @Override public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
        try {
            system.checkServerTrusted(chain, authType);
            return;
        } catch (CertificateException first) {
            List<X509Certificate> extended = new ArrayList<>(Arrays.asList(chain));
            StringBuilder note = new StringBuilder("Zertifikatskette des Servers: ").append(describe(chain));
            try {
                for (int step = 0; step < MAX_STEPS; step++) {
                    X509Certificate last = extended.get(extended.size() - 1);
                    if (last.getSubjectX500Principal().equals(last.getIssuerX500Principal())) break;   // self-signed root reached
                    String url = issuerUrl(last);
                    if (url == null) { note.append(" · kein Ausstellerlink im Zertifikat"); break; }
                    X509Certificate issuer = download(url);
                    note.append(" · nachgeladen ").append(url).append(" (")
                            .append(issuer.getSubjectX500Principal().getName()).append(')');
                    extended.add(issuer);
                    try {
                        system.checkServerTrusted(extended.toArray(new X509Certificate[0]), authType);
                        DiagLog.add("TLS: " + note + " → Kette vollständig und vom System vertraut");
                        return;
                    } catch (CertificateException again) {
                        // try the next issuer in the chain
                    }
                }
            } catch (IOException | RuntimeException e) {
                note.append(" · Nachladen fehlgeschlagen: ").append(e.getClass().getSimpleName())
                        .append(e.getMessage() == null ? "" : " " + e.getMessage());
            }
            DiagLog.add("TLS: " + note + " → nicht vertrauenswürdig");
            throw first;
        }
    }

    private static String describe(X509Certificate[] chain) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < chain.length; i++) {
            if (i > 0) s.append(" ← ");
            s.append('[').append(chain[i].getSubjectX500Principal().getName()).append(" | Aussteller ")
                    .append(chain[i].getIssuerX500Principal().getName()).append(']');
        }
        return s.toString();
    }

    private static X509Certificate download(String url) throws IOException {
        try {
            return parse(url.startsWith("https://") ? httpsGet(url) : httpGet(url));
        } catch (CertificateException e) {
            throw new IOException("Zertifikat unlesbar: " + e.getMessage());
        }
    }

    private static byte[] httpsGet(String url) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setConnectTimeout(8_000);
        connection.setReadTimeout(8_000);
        connection.setUseCaches(false);
        try {
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK)
                throw new IOException("HTTP " + connection.getResponseCode());
            try (InputStream in = connection.getInputStream()) { return readLimited(in); }
        } finally {
            connection.disconnect();
        }
    }

    /**
     * Plain HTTP GET over a socket. Issuer links in certificates are almost always http://, which the app's
     * network security policy forbids for HttpURLConnection; the downloaded bytes are only ever used as an
     * untrusted candidate certificate and must verify against the system's trusted roots.
     */
    static byte[] httpGet(String url) throws IOException {
        URL u = new URL(url);
        int port = u.getPort() > 0 ? u.getPort() : 80;
        String path = u.getFile().isEmpty() ? "/" : u.getFile();
        try (java.net.Socket socket = new java.net.Socket()) {
            socket.connect(new java.net.InetSocketAddress(u.getHost(), port), 8_000);
            socket.setSoTimeout(8_000);
            String host = u.getPort() > 0 && u.getPort() != 80 ? u.getHost() + ":" + u.getPort() : u.getHost();
            socket.getOutputStream().write(("GET " + path + " HTTP/1.1\r\nHost: " + host
                    + "\r\nAccept: */*\r\nConnection: close\r\n\r\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            socket.getOutputStream().flush();
            byte[] all = readLimited(socket.getInputStream(), MAX_CERT_BYTES + 4096);
            int split = -1;
            for (int i = 0; i + 3 < all.length; i++)
                if (all[i] == '\r' && all[i + 1] == '\n' && all[i + 2] == '\r' && all[i + 3] == '\n') { split = i; break; }
            if (split < 0) throw new IOException("Antwort ohne Kopf");
            String head = new String(all, 0, split, java.nio.charset.StandardCharsets.ISO_8859_1);
            String status = head.substring(0, Math.max(0, head.indexOf("\r\n") < 0 ? head.length() : head.indexOf("\r\n")));
            if (!status.contains(" 200")) throw new IOException(status.isEmpty() ? "keine Statuszeile" : status);
            byte[] body = Arrays.copyOfRange(all, split + 4, all.length);
            if (head.toLowerCase(java.util.Locale.ROOT).contains("transfer-encoding: chunked")) body = unchunk(body);
            if (body.length > MAX_CERT_BYTES) throw new IOException("Zertifikat zu groß");
            return body;
        }
    }

    private static byte[] unchunk(byte[] data) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(data.length);
        int p = 0;
        while (p < data.length) {
            int eol = p;
            while (eol + 1 < data.length && !(data[eol] == '\r' && data[eol + 1] == '\n')) eol++;
            if (eol + 1 >= data.length) break;
            String size = new String(data, p, eol - p, java.nio.charset.StandardCharsets.US_ASCII).trim();
            int semi = size.indexOf(';');
            if (semi >= 0) size = size.substring(0, semi);
            int n;
            try { n = Integer.parseInt(size, 16); } catch (NumberFormatException e) { throw new IOException("Chunk-Länge ungültig"); }
            p = eol + 2;
            if (n == 0) break;
            if (p + n > data.length) throw new IOException("Chunk unvollständig");
            out.write(data, p, n);
            p += n + 2;
        }
        return out.toByteArray();
    }

    private static byte[] readLimited(InputStream in) throws IOException { return readLimited(in, MAX_CERT_BYTES); }

    private static byte[] readLimited(InputStream in, int limit) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(4096);
        byte[] buf = new byte[4096];
        int total = 0;
        for (int n; (n = in.read(buf)) > 0;) {
            total += n;
            if (total > limit) throw new IOException("Antwort zu groß");
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    /** DER or PEM certificate. */
    static X509Certificate parse(byte[] data) throws CertificateException {
        return (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(data));
    }

    /** First "CA Issuers" address (http or https) from the Authority Information Access extension, or null. */
    static String issuerUrl(X509Certificate certificate) {
        byte[] ext = certificate.getExtensionValue("1.3.6.1.5.5.7.1.1");
        if (ext == null) return null;
        for (int i = 0; i + CA_ISSUERS_OID.length + 3 < ext.length; i++) {
            if (!matches(ext, i, CA_ISSUERS_OID)) continue;
            int p = i + CA_ISSUERS_OID.length;
            if ((ext[p] & 0xFF) != 0x86) continue;          // [6] uniformResourceIdentifier
            p++;
            int len = ext[p++] & 0xFF;
            if (len == 0x81) len = ext[p++] & 0xFF;
            else if (len == 0x82) { len = ((ext[p] & 0xFF) << 8) | (ext[p + 1] & 0xFF); p += 2; }
            else if (len > 0x82) continue;
            if (len <= 0 || p + len > ext.length) continue;
            String url = new String(ext, p, len, java.nio.charset.StandardCharsets.US_ASCII);
            if (url.startsWith("http://") || url.startsWith("https://")) return url;
        }
        return null;
    }

    private static boolean matches(byte[] data, int at, byte[] pattern) {
        for (int i = 0; i < pattern.length; i++) if (data[at + i] != pattern[i]) return false;
        return true;
    }
}
