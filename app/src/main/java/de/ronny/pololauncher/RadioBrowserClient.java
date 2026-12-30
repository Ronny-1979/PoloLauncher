package de.ronny.pololauncher;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Station search on radio-browser.info (free directory; the favicon field provides the station logos). Not for the UI thread. */
final class RadioBrowserClient {
    private static final String[] SERVERS = {"de1.api.radio-browser.info", "de2.api.radio-browser.info", "fi1.api.radio-browser.info"};
    private static final int MAX_BYTES = 600 * 1024;
    static final int LIMIT = 40;

    /** Empty query returns the most popular stations. */
    List<WebStation> search(String query, boolean germanyOnly) throws IOException {
        String q = query == null ? "" : query.trim();
        StringBuilder path = new StringBuilder("/json/stations/search?hidebroken=true&order=clickcount&reverse=true&limit=" + LIMIT);
        if (!q.isEmpty()) path.append("&name=").append(URLEncoder.encode(q, "UTF-8"));
        if (germanyOnly) path.append("&countrycode=DE");
        IOException last = new IOException("Keine Verbindung");
        for (String server : SERVERS) {
            try {
                return parse(get("https://" + server + path));
            } catch (IOException e) {
                last = e;
            } catch (org.json.JSONException e) {
                last = new IOException("Antwort nicht lesbar");
            }
        }
        throw last;
    }

    static List<WebStation> parse(String json) throws org.json.JSONException {
        JSONArray array = new JSONArray(json);
        List<WebStation> out = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject o = array.optJSONObject(i);
            if (o == null) continue;
            String url = o.optString("url_resolved", "");
            if (url.isEmpty()) url = o.optString("url", "");
            StringBuilder meta = new StringBuilder(o.optString("countrycode", ""));
            String codec = o.optString("codec", "");
            if (!codec.isEmpty()) meta.append(meta.length() > 0 ? " · " : "").append(codec);
            int bitrate = o.optInt("bitrate", 0);
            if (bitrate > 0) meta.append(' ').append(bitrate).append(" kbit/s");
            WebStation s = new WebStation(o.optString("stationuuid", ""), o.optString("name", ""), url,
                    o.optString("favicon", ""), meta.toString());
            if (s.playable()) out.add(s);
        }
        return out;
    }

    private static String get(String address) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(address).openConnection();
        c.setConnectTimeout(8_000);
        c.setReadTimeout(10_000);
        c.setUseCaches(false);
        c.setRequestProperty("User-Agent", "PoloLauncher/" + BuildConfig.VERSION_NAME);
        try {
            int status = c.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK) throw new IOException("Senderverzeichnis HTTP " + status);
            try (InputStream in = c.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream(16_384)) {
                byte[] buffer = new byte[8_192];
                int total = 0;
                for (int n; (n = in.read(buffer)) >= 0;) {
                    total += n;
                    if (total > MAX_BYTES) throw new IOException("Antwort zu groß");
                    out.write(buffer, 0, n);
                }
                return out.toString(StandardCharsets.UTF_8.name());
            }
        } finally {
            c.disconnect();
        }
    }
}
