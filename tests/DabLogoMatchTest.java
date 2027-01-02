package de.ronny.pololauncher;

import java.util.ArrayList;
import java.util.List;

public class DabLogoMatchTest {
    static int fails;
    static void check(boolean ok, String name) { if (!ok) { fails++; System.out.println("FAIL: " + name); } }

    static WebStation s(String name, String icon) { return new WebStation("", name, "https://x/" + name.hashCode(), icon, ""); }

    public static void main(String[] a) {
        check("mdrjump".equals(DabLogoMatch.normalize("MDR  JUMP!")) && "cafe".equals(DabLogoMatch.normalize("Café")), "normalize");
        List<WebStation> list = new ArrayList<>();
        list.add(s("Sunshine Live - 90s", "https://i/90s.png"));
        list.add(s("SUNSHINE LIVE", "https://i/sl.png"));
        list.add(s("Sunshine Live Classics", ""));
        check("https://i/sl.png".equals(DabLogoMatch.best("Sunshine Live", list).favicon), "exact match wins");
        list.remove(1);
        check("https://i/90s.png".equals(DabLogoMatch.best("Sunshine Live", list).favicon), "prefix match without exact");
        check(DabLogoMatch.best("Antenne", list) == null, "no match");
        check(DabLogoMatch.best("SL", list) == null, "too short");
        List<WebStation> noIcon = new ArrayList<>();
        noIcon.add(s("MDR JUMP", ""));
        check(DabLogoMatch.best("MDR JUMP", noIcon) == null, "entries without logo are ignored");
        List<WebStation> two = new ArrayList<>();
        two.add(s("MDR Jump Sachsen-Anhalt Live", "https://i/long.png"));
        two.add(s("MDR Jump Sachsen", "https://i/short.png"));
        check("https://i/short.png".equals(DabLogoMatch.best("MDR JUMP", two).favicon), "shortest prefix match");
        check(DabLogoMatch.best(null, two) == null && DabLogoMatch.best("MDR JUMP", null) == null, "null safe");
        String id = "962C5F9E-0601-11e8-ae97-52543be04c81";
        check(LogoSources.hasAtlasEntry(id) && !LogoSources.hasAtlasEntry("3f2a9c1b") && !LogoSources.hasAtlasEntry(null), "atlas id check");
        List<String> urls = LogoSources.atlasUrls(id);
        check(urls.size() == 4 && "https://radio-logos.broadcastatlas.com/stations/962c5f9e-0601-11e8-ae97-52543be04c81.png".equals(urls.get(0)), "atlas urls");
        check(LogoSources.atlasUrls("3f2a9c1b").isEmpty(), "no atlas url for own ids");
        System.out.println(fails == 0 ? "DabLogoMatchTest OK" : "DabLogoMatchTest FAILED");
        if (fails != 0) System.exit(1);
    }
}
