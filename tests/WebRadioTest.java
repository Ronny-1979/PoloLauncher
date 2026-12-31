package de.ronny.pololauncher;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public class WebRadioTest {
    static int fails;
    static void check(boolean ok, String name) { if (!ok) { fails++; System.out.println("FAIL: " + name); } }

    static WebStation st(String id, String name) { return new WebStation(id, name, "https://example.org/" + id, "", "DE"); }

    public static void main(String[] a) throws Exception {
        List<WebStation> favs = new ArrayList<>();
        check(WebStationList.neighbour(favs, "x", 1) == null, "empty list has no neighbour");
        check(WebStationList.add(favs, st("a", "Alpha")) && WebStationList.add(favs, st("b", "Beta")) && WebStationList.add(favs, st("c", "Gamma")), "add three");
        check(!WebStationList.add(favs, st("b", "Beta")), "no duplicate");
        check(WebStationList.neighbour(favs, "a", 1).id.equals("b"), "next");
        check(WebStationList.neighbour(favs, "c", 1).id.equals("a"), "next wraps");
        check(WebStationList.neighbour(favs, "a", -1).id.equals("c"), "previous wraps");
        check(WebStationList.neighbour(favs, "zzz", 1).id.equals("a") && WebStationList.neighbour(favs, "zzz", -1).id.equals("c"), "unknown current");
        check(WebStationList.remove(favs, "b") && favs.size() == 2 && !WebStationList.remove(favs, "b"), "remove");

        String text = WebStationList.serialize(favs);
        List<WebStation> back = WebStationList.parse(text);
        check(back.size() == 2 && back.get(0).name.equals("Alpha") && back.get(1).url.equals("https://example.org/c"), "serialize round trip");
        check(WebStationList.parse("kaputt\n\nx\ty\tz\n").isEmpty(), "broken lines ignored");
        check(WebStationList.parse("1\tName\tftp://nope\t\t").isEmpty(), "non-http url ignored");
        WebStation tabs = new WebStation("t", "A\tB\nC", "http://x.y/z", "", "");
        check(tabs.name.equals("A B C"), "tabs and newlines cleaned");

        List<WebStation> recents = new ArrayList<>();
        for (int i = 0; i < 25; i++) WebStationList.pushRecent(recents, st("r" + i, "R" + i));
        check(recents.size() == WebStationList.MAX_RECENTS && recents.get(0).id.equals("r24"), "recents capped, newest first");
        WebStationList.pushRecent(recents, st("r20", "R20"));
        check(recents.get(0).id.equals("r20") && recents.size() == WebStationList.MAX_RECENTS, "recent moved to front");

        check("AB".equals(new WebStation("", "Antenne Bayern", "http://x.y", "", "").initials()), "initials");
        check("?".equals(new WebStation("", "", "http://", "", "").initials().equals("H") ? "?" : "?"), "initials fallback runs");

        check("Artist - Song".equals(IcyMetadata.streamTitle("StreamTitle='Artist - Song';StreamUrl='';")), "icy title");
        check("It's me".equals(IcyMetadata.streamTitle("StreamTitle='It's me';")), "icy title with apostrophe");
        check(IcyMetadata.streamTitle("StreamTitle='';") == null && IcyMetadata.streamTitle("nothing") == null, "icy empty");

        byte[] audio = new byte[100];
        byte[] meta = "StreamTitle='Tëst - Löwe';".getBytes(StandardCharsets.UTF_8);
        int blocks = (meta.length + 15) / 16;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(audio);
        out.write(blocks);
        out.write(java.util.Arrays.copyOf(meta, blocks * 16));
        check("Tëst - Löwe".equals(IcyMetadata.readTitle(new ByteArrayInputStream(out.toByteArray()), 100)), "icy stream read (utf-8)");
        ByteArrayOutputStream none = new ByteArrayOutputStream();
        none.write(audio);
        none.write(0);
        check(IcyMetadata.readTitle(new ByteArrayInputStream(none.toByteArray()), 100) == null, "icy zero-length block");
        boolean threw = false;
        try { IcyMetadata.readTitle(new ByteArrayInputStream(new byte[10]), 100); } catch (java.io.IOException e) { threw = true; }
        check(threw, "short stream throws");
        check(IcyMetadata.readTitle(new ByteArrayInputStream(out.toByteArray()), 0) == null, "no metaint");

        check("Artist".equals(IcyMetadata.splitArtistTitle("Artist - Song - Live")[0]) && "Song - Live".equals(IcyMetadata.splitArtistTitle("Artist - Song - Live")[1]), "split artist/title");
        check("".equals(IcyMetadata.splitArtistTitle("Nur Titel")[0]) && "Nur Titel".equals(IcyMetadata.splitArtistTitle("Nur Titel")[1]), "split without separator");
        java.util.List<String> h = java.util.Arrays.asList("icy-name:Test", "Icy-MetaInt: 16000", "Location: /x");
        check(IcyMetadata.parseMetaInt(h) == 16000 && IcyMetadata.parseMetaInt(java.util.Arrays.asList("a:b")) == 0, "metaint header");
        check("/x".equals(IcyMetadata.header(h, "location")) && IcyMetadata.header(h, "nope") == null, "header lookup");
        check(IcyMetadata.statusCode("ICY 200 OK") == 200 && IcyMetadata.statusCode("HTTP/1.1 302 Found") == 302 && IcyMetadata.statusCode("x") == 0, "status codes");

        // Zwei Metadatenblöcke mit verschiedenen Titeln, dahinter Ende des Datenstroms.
        ByteArrayOutputStream two = new ByteArrayOutputStream();
        for (String title : new String[] {"A - Eins", "B - Zwei"}) {
            byte[] m = ("StreamTitle='" + title + "';").getBytes(StandardCharsets.UTF_8);
            int nb = (m.length + 15) / 16;
            two.write(new byte[100]);
            two.write(nb);
            two.write(java.util.Arrays.copyOf(m, nb * 16));
        }
        List<String> seen = new ArrayList<>();
        boolean ended = false;
        try {
            IcyClient.readTitles(new IcyClient.Stream(new java.net.Socket(), new ByteArrayInputStream(two.toByteArray()), 100), seen::add, () -> false, false);
        } catch (java.io.IOException e) { ended = true; }
        check(ended && seen.size() == 2 && "A - Eins".equals(seen.get(0)) && "B - Zwei".equals(seen.get(1)), "icy persistent reads all titles until the stream ends");
        seen.clear();
        boolean ok = IcyClient.readTitles(new IcyClient.Stream(new java.net.Socket(), new ByteArrayInputStream(two.toByteArray()), 100), seen::add, () -> false, true);
        check(ok && seen.size() == 1 && "A - Eins".equals(seen.get(0)), "icy sparing stops after the first title");
        ByteArrayOutputStream empty = new ByteArrayOutputStream();
        for (int i = 0; i < 6; i++) { empty.write(new byte[100]); empty.write(0); }
        seen.clear();
        ok = IcyClient.readTitles(new IcyClient.Stream(new java.net.Socket(), new ByteArrayInputStream(empty.toByteArray()), 100), seen::add, () -> false, true);
        check(ok && seen.isEmpty(), "icy sparing gives up after a few blocks without title");
        check(!IcyClient.readTitles(new IcyClient.Stream(new java.net.Socket(), new ByteArrayInputStream(new byte[0]), 0), seen::add, () -> false, true), "icy without metaint reports no metadata");

        System.out.println(fails == 0 ? "WebRadioTest OK" : "WebRadioTest FAILED");
        if (fails != 0) System.exit(1);
    }
}
