package de.ronny.pololauncher;

public final class AppCategoryTest {
    private static int failures;
    private static void is(int expected, String label, String pkg) {
        int got = AppCategory.of(label, pkg);
        if (got != expected) { failures++; System.err.println("FAIL: " + label + " expected " + expected + " got " + got); }
    }

    public static void main(String[] args) {
        is(AppCategory.DRIVING, "CarPlay", "com.carplay");
        is(AppCategory.DRIVING, "Android Auto", "com.google.android.projection.gearhead");
        is(AppCategory.DRIVING, "DABdream+", "de.x.dabdream");
        is(AppCategory.DRIVING, "DAB-Z", "com.dabz");
        is(AppCategory.DRIVING, "Blitzer.de", "de.blitzer");
        is(AppCategory.DRIVING, "clever-tanken", "de.cleverTanken");
        is(AppCategory.DRIVING, "Fahrzeug", "com.car");
        is(AppCategory.DRIVING, "Front Cam", "com.cam");
        is(AppCategory.MEDIA, "BT Music", "com.btmusic");
        is(AppCategory.MEDIA, "Bluetooth", "com.bt");
        is(AppCategory.MEDIA, "Galerie", "com.gallery");
        is(AppCategory.MEDIA, "AV-IN", "com.avin");
        is(AppCategory.TOOLS, "Chrome", "com.android.chrome");
        is(AppCategory.TOOLS, "Gmail", "com.google.android.gm");
        is(AppCategory.TOOLS, "Dateimanager", "com.files");
        is(AppCategory.TOOLS, "Einstellungen", "com.android.settings");
        is(AppCategory.TOOLS, "CPU-Z", "com.cpuz");
        is(AppCategory.TOOLS, "Apkinstaller", "com.apk");
        if (!AppCategory.matches(AppCategory.ALL, "Chrome", "x") || AppCategory.matches(AppCategory.DRIVING, "Chrome", "x")) {
            failures++; System.err.println("FAIL: matches");
        }
        if (failures > 0) { System.err.println(failures + " failures"); System.exit(1); }
        System.out.println("AppCategoryTest: all cases passed");
    }
}
