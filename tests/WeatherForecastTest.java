package de.ronny.pololauncher;

public final class WeatherForecastTest {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        WeatherForecast.Day[] days = {
                new WeatherForecast.Day("2026-09-25", 2, 16, 9),
                new WeatherForecast.Day("2026-09-26", 0, 18, 8),
                new WeatherForecast.Day("2026-09-27", 63, 15, 10)
        };
        WeatherForecast forecast = new WeatherForecast(50.83, 12.92, 1L,
                14, 2, true, Double.NaN, Double.NaN, -1, "", "", days);
        check(forecast.usable(), "Complete current conditions and three days are usable");
        check("FR".equals(WeatherForecast.dayLabel("2026-09-25")), "German Friday label");
        check(WeatherForecast.IconKind.SUN_CLOUD == WeatherForecast.iconKind(2, true), "Partly cloudy kind");
        check(WeatherForecast.IconKind.MOON_CLOUD == WeatherForecast.iconKind(2, false), "Partly cloudy at night kind");
        check(WeatherForecast.IconKind.SUN == WeatherForecast.iconKind(0, true), "Clear day kind");
        check(WeatherForecast.IconKind.MOON == WeatherForecast.iconKind(0, false), "Clear night kind");
        check(WeatherForecast.IconKind.RAIN == WeatherForecast.iconKind(63, true), "Rain kind");
        check(WeatherForecast.IconKind.SNOW == WeatherForecast.iconKind(75, true), "Snow kind");
        check(WeatherForecast.IconKind.THUNDER == WeatherForecast.iconKind(95, true), "Thunderstorm kind");
        check(WeatherForecast.IconKind.FOG == WeatherForecast.iconKind(45, true), "Fog kind");
        check(WeatherForecast.IconKind.CLOUD == WeatherForecast.iconKind(3, true), "Overcast kind");
        check(WeatherForecast.IconKind.UNKNOWN == WeatherForecast.iconKind(-1, true), "Unrecognised code falls back");
        check("Teilweise bewölkt".equals(WeatherForecast.description(2)), "German description");
        check("--".equals(WeatherForecast.dayLabel("kaputt")), "Malformed date is safe");
        check(!new WeatherForecast(0, 0, 1, 10, 0, true, Double.NaN, Double.NaN, -1, "", "",
                new WeatherForecast.Day[0]).usable(), "Missing forecast days rejected");
        check(WeatherForecast.currentCodeChecked(61, 0.0) == 3, "rain code without precipitation -> cloudy");
        check(WeatherForecast.currentCodeChecked(80, 0.05) == 3, "showers below 0.1 mm -> cloudy");
        check(WeatherForecast.currentCodeChecked(61, 0.4) == 61, "real rain stays");
        check(WeatherForecast.currentCodeChecked(61, Double.NaN) == 61, "unknown precipitation keeps code");
        check(WeatherForecast.currentCodeChecked(71, 0.0) == 71 && WeatherForecast.currentCodeChecked(95, 0.0) == 95, "snow/thunder untouched");
        WeatherForecast.Day[] weekDays = new WeatherForecast.Day[7];
        for (int i = 0; i < 7; i++) weekDays[i] = new WeatherForecast.Day("2026-09-" + (24 + i), 0, 10, 5, 30);
        WeatherForecast withWeek = new WeatherForecast(50.83, 12.92, 1L, 14, 2, true, 16, 8, 40, "", "", days, weekDays);
        check(withWeek.weekOrFallback().length == 7 && withWeek.weekOrFallback()[0].precipitation == 30, "week kept");
        WeatherForecast.Day[] fb = forecast.weekOrFallback();
        check(fb.length == 4 && fb[0].weatherCode == 2 && "2026-09-24".equals(fb[0].date), "fallback: today plus three days");
        check("0".equals(WeatherForecast.degrees(-0.3, 0)), "-0.3 shows as 0");
        check("0".equals(WeatherForecast.degrees(-0.0, 0)), "negative zero shows as 0");
        check("0,0".equals(WeatherForecast.degrees(-0.04, 1)), "-0.04 shows as 0,0");
        check("-1".equals(WeatherForecast.degrees(-0.6, 0)), "-0.6 stays -1");
        check("-0,5".equals(WeatherForecast.degrees(-0.5, 1)), "-0.5 keeps its sign");
        check("4".equals(WeatherForecast.halfDegrees(4.0)), "4.0 shows as 4");
        check("4,5".equals(WeatherForecast.halfDegrees(4.5)), "4.5 keeps its half");
        check("-2".equals(WeatherForecast.halfDegrees(-2.0)), "-2.0 shows as -2");
        check("0".equals(WeatherForecast.halfDegrees(-0.04)), "-0.04 shows as 0");
        check("-0,5".equals(WeatherForecast.halfDegrees(-0.5)), "-0.5 keeps its sign as half");
        check("4".equals(WeatherForecast.degrees(4.2, 0)), "positive unchanged");
        System.out.println("WeatherForecastTest: all cases passed");
    }
}
