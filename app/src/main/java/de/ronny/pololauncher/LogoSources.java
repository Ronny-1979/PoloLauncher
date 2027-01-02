package de.ronny.pololauncher;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Where a missing web radio logo can be fetched from (pure logic). */
final class LogoSources {
    static final String ATLAS = "https://radio-logos.broadcastatlas.com/stations/";
    private static final String[] EXTENSIONS = {"png", "jpg", "webp", "jpeg"};
    private static final Pattern UUID = Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

    private LogoSources() {}

    /** Radio Browser station ids are UUIDs; other ids (own entries, DAB) have no logo there. */
    static boolean hasAtlasEntry(String stationId) {
        return stationId != null && UUID.matcher(stationId).matches();
    }

    /** Candidate addresses in the order they are tried; empty for ids that are not Radio Browser UUIDs. */
    static List<String> atlasUrls(String stationId) {
        List<String> out = new ArrayList<>();
        if (!hasAtlasEntry(stationId)) return out;
        String id = stationId.toLowerCase(java.util.Locale.ROOT);
        for (String ext : EXTENSIONS) out.add(ATLAS + id + "." + ext);
        return out;
    }
}
