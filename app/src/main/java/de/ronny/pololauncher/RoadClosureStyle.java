package de.ronny.pololauncher;

/** MapLibre style fragments (source and layers) for the road-closure overlay. Pure string building, no Android. */
final class RoadClosureStyle {
    static final String SOURCE_ID = "closures";
    static final String SIGN_FULL = "closure-sign-full-img";
    static final String SIGN_PART = "closure-sign-part-img";

    private RoadClosureStyle() {}

    /** Source member for the "sources" object, without a leading comma. */
    static String source(String featureCollection) {
        return "\"" + SOURCE_ID + "\":{\"type\":\"geojson\",\"data\":" + featureCollection + "}";
    }

    /**
     * Layer objects (comma separated, no leading comma) drawn on top of the map: restrictions as thin dashed
     * orange lines, full closures as red lines with a light casing so they stay visible on every map colour.
     */
    static String layers(boolean night, boolean restrictions) {
        String casing = night ? "#1c1c1c" : "#ffffff";
        String red = night ? "#ff5252" : "#d32f2f";
        String orange = night ? "#ffa040" : "#f57c00";
        // Widths in pixels follow a real road width (about 7 m): thin when zoomed out, as wide as the road when zoomed in.
        String roadWidth = "[\"interpolate\",[\"exponential\",2],[\"zoom\"],8,1.5,12,2.5,14,5,16,12,18,44,20,160]";
        String casingWidth = "[\"interpolate\",[\"exponential\",2],[\"zoom\"],8,3,12,4.5,14,8,16,17,18,54,20,176]";
        StringBuilder s = new StringBuilder(2400);
        if (restrictions) {
            s.append("{\"id\":\"closure-part\",\"type\":\"line\",\"source\":\"").append(SOURCE_ID)
                    .append("\",\"minzoom\":10,\"filter\":[\"==\",[\"get\",\"k\"],\"p\"],")
                    .append("\"layout\":{\"line-cap\":\"butt\",\"line-join\":\"round\"},")
                    .append("\"paint\":{\"line-color\":\"").append(orange).append("\",\"line-opacity\":0.85,")
                    .append("\"line-dasharray\":[3,1.5],\"line-width\":").append(roadWidth).append("}},");
        }
        s.append("{\"id\":\"closure-full-casing\",\"type\":\"line\",\"source\":\"").append(SOURCE_ID)
                .append("\",\"filter\":[\"==\",[\"get\",\"k\"],\"f\"],")
                .append("\"layout\":{\"line-cap\":\"round\",\"line-join\":\"round\"},")
                .append("\"paint\":{\"line-color\":\"").append(casing).append("\",\"line-opacity\":0.85,")
                .append("\"line-width\":").append(casingWidth).append("}},");
        s.append("{\"id\":\"closure-full\",\"type\":\"line\",\"source\":\"").append(SOURCE_ID)
                .append("\",\"filter\":[\"==\",[\"get\",\"k\"],\"f\"],")
                .append("\"layout\":{\"line-cap\":\"round\",\"line-join\":\"round\"},")
                .append("\"paint\":{\"line-color\":\"").append(red).append("\",\"line-opacity\":0.9,")
                .append("\"line-width\":").append(roadWidth).append("}}");
        // Signs (bitmaps added by the map panel): "Verbot der Einfahrt" for full closures, warning triangle for restrictions.
        String size = "\"icon-size\":[\"interpolate\",[\"linear\"],[\"zoom\"],11,0.3,15,0.5,18,0.8]";
        if (restrictions)
            s.append(",{\"id\":\"closure-sign-part\",\"type\":\"symbol\",\"source\":\"").append(SOURCE_ID)
                    .append("\",\"minzoom\":12,\"filter\":[\"==\",[\"get\",\"k\"],\"sp\"],")
                    .append("\"layout\":{\"icon-image\":\"").append(SIGN_PART).append("\",\"icon-allow-overlap\":true,")
                    .append("\"icon-ignore-placement\":true,\"icon-pitch-alignment\":\"viewport\",").append(size).append("}}");
        s.append(",{\"id\":\"closure-sign-full\",\"type\":\"symbol\",\"source\":\"").append(SOURCE_ID)
                .append("\",\"minzoom\":10,\"filter\":[\"==\",[\"get\",\"k\"],\"sf\"],")
                .append("\"layout\":{\"icon-image\":\"").append(SIGN_FULL).append("\",\"icon-allow-overlap\":true,")
                .append("\"icon-ignore-placement\":true,\"icon-pitch-alignment\":\"viewport\",").append(size).append("}}");
        return s.toString();
    }
}
