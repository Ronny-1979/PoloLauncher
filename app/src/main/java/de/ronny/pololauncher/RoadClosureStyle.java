package de.ronny.pololauncher;

/** MapLibre style fragments (source and layers) for the road-closure overlay. Pure string building, no Android. */
final class RoadClosureStyle {
    static final String SOURCE_ID = "closures";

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
        StringBuilder s = new StringBuilder(1200);
        if (restrictions) {
            s.append("{\"id\":\"closure-part\",\"type\":\"line\",\"source\":\"").append(SOURCE_ID)
                    .append("\",\"minzoom\":10,\"filter\":[\"==\",[\"get\",\"k\"],\"p\"],")
                    .append("\"layout\":{\"line-cap\":\"butt\",\"line-join\":\"round\"},")
                    .append("\"paint\":{\"line-color\":\"").append(orange).append("\",\"line-opacity\":0.9,")
                    .append("\"line-dasharray\":[2,1.5],\"line-width\":[\"interpolate\",[\"linear\"],[\"zoom\"],")
                    .append("10,1,13,2.5,16,5,19,8]}},");
        }
        s.append("{\"id\":\"closure-full-casing\",\"type\":\"line\",\"source\":\"").append(SOURCE_ID)
                .append("\",\"filter\":[\"==\",[\"get\",\"k\"],\"f\"],")
                .append("\"layout\":{\"line-cap\":\"round\",\"line-join\":\"round\"},")
                .append("\"paint\":{\"line-color\":\"").append(casing).append("\",\"line-opacity\":0.85,")
                .append("\"line-width\":[\"interpolate\",[\"linear\"],[\"zoom\"],8,2.5,12,6,16,11,19,16]}},");
        s.append("{\"id\":\"closure-full\",\"type\":\"line\",\"source\":\"").append(SOURCE_ID)
                .append("\",\"filter\":[\"==\",[\"get\",\"k\"],\"f\"],")
                .append("\"layout\":{\"line-cap\":\"round\",\"line-join\":\"round\"},")
                .append("\"paint\":{\"line-color\":\"").append(red).append("\",\"line-opacity\":0.95,")
                .append("\"line-width\":[\"interpolate\",[\"linear\"],[\"zoom\"],8,1.2,12,3.5,16,7,19,11]}}");
        return s.toString();
    }
}
