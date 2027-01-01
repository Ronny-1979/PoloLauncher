package de.ronny.pololauncher;

import android.Manifest;
import android.app.Activity;
import android.app.role.RoleManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.graphics.Color;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;


public final class SettingsActivity extends Activity {
    private TextView homeStatus;
    private TextView mediaStatus;
    private TextView gpsStatus;
    private TextView notificationStatus;
    private TextView carPlayUsageStatus;
    private String page = "";

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setTitle("Polo Launcher Einstellungen");
        if (state != null) page = state.getString("settings_page", "");
        showPage(page);
    }

    private void showPage(String selected) {
        // Frühere Seitennamen (gespeicherter Zustand) auf die neuen Seiten abbilden.
        if ("Tank & Verbrauch".equals(selected) || "OBD-Verbindung".equals(selected) || "Tank, Verbrauch & OBD".equals(selected))
            selected = "Tank & Fahrzeug";
        else if ("Darstellung & Medien".equals(selected)) selected = "Effekte & Aussehen";
        page = selected;
        homeStatus = mediaStatus = gpsStatus = notificationStatus = carPlayUsageStatus = null;
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.TRANSPARENT);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(10), dp(20), dp(14));
        scroll.addView(root);

        root.addView(text(page.isEmpty() ? "EINSTELLUNGEN" : page, 25, GlassSkin.TEXT, Typeface.BOLD),
                new LinearLayout.LayoutParams(-1, dp(40)));
        if (page.isEmpty()) {
            addCategory(root, "Karte & GPS");
            addCategory(root, "Tank & Fahrzeug");
            addCategory(root, "Effekte & Aussehen");
            addCategory(root, "Medien & CarPlay");
            addCategory(root, "System & Diagnose");
        } else if (page.equals("Karte & GPS")) {
            gpsStatus = addStatusButton(root, this::requestGpsPermission);
            addButton(root, "Kartenstil, Zoom und Fahrtrichtung",
                    () -> startActivity(new Intent(this, MapSettingsActivity.class)));
            addSwitch(root, "Karte im Hintergrund laden (Test)", MapPreferences.backgroundStyle(this),
                    (button, enabled) -> MapPreferences.setBackgroundStyle(this, enabled));
        } else if (page.equals("Tank & Fahrzeug")) {
            section(root, "TANK UND VERBRAUCH");
            addButton(root, "Tank und Reichweite", () -> startActivity(new Intent(this, RangeSettingsActivity.class)));
            addButton(root, "OBD2-Adapter und Verbrauch", () -> startActivity(new Intent(this, Obd2SettingsActivity.class)));
            addSwitch(root, "Fahrt-Zusammenfassung nach dem Abstellen", TripStore.enabled(this),
                    (button, enabled) -> TripStore.setEnabled(this, enabled));
            section(root, "TANKSTELLEN");
            addButton(root, "API-Schlüssel (Tankerkönig)", this::editFuelKey);
            addButton(root, "Aktualisierung alle " + FuelPriceStore.intervalMinutes(this) + " Minuten",
                    this::chooseFuelInterval);
            TextView fuelNote = text("Preise: Tankerkönig / MTS-K (CC BY 4.0)", 12, GlassSkin.MUTED, Typeface.NORMAL);
            fuelNote.setPadding(dp(4), dp(4), dp(4), dp(6));
            root.addView(fuelNote);
            section(root, "FAHRZEUG");
            addSwitch(root, "Tür vorn links: Kontakt defekt",
                    VehiclePreferences.doorFlFault(this), (button, enabled) -> VehiclePreferences.setDoorFlFault(this, enabled));
        } else if (page.equals("Effekte & Aussehen")) {
            section(root, "DAB-KACHEL");
            addButton(root, "Pegelanzeige: " + LevelMeter.MODE_LABELS[MbuxTheme.levelMode(this)], this::chooseLevelMode);
            addButton(root, "Pegel-Empfindlichkeit: " + LevelMeter.STEP_LABELS[MbuxTheme.levelStep(this)],
                    this::chooseLevelStep);
            section(root, "ANZEIGE");
            addSwitch(root, "Abend-Dimmung", MbuxTheme.eveningDim(this),
                    (button, enabled) -> MbuxTheme.setEveningDim(this, enabled));
        } else if (page.equals("Medien & CarPlay")) {
            section(root, "MEDIEN");
            mediaStatus = addStatusButton(root, this::openNotificationAccessSettings);
            section(root, "WEBRADIO");
            addSwitch(root, "Neuer Webradio-Player (Test)", WebRadioPlayerSetting.media3(this),
                    (button, enabled) -> WebRadioPlayerSetting.setMedia3(this, enabled));
            section(root, "CARPLAY");
            addSwitch(root, "CarPlay: nach Verbindung zurück zum Launcher",
                    CarPlayAutoReturn.enabled(this), (button, enabled) -> {
                        CarPlayAutoReturn.setEnabled(this, enabled);
                        if (enabled) {
                            RangeTrackingService.ensureStarted(this);
                            if (!CarPlayAutoReturn.hasUsageAccess(this)) {
                                Toast.makeText(this,
                                        "Bitte einmal Nutzungszugriff für Polo Launcher erlauben",
                                        Toast.LENGTH_LONG).show();
                                openUsageAccessSettings();
                            }
                        }
                        refreshStatus();
                    });
            carPlayUsageStatus = addStatusButton(root, this::openUsageAccessSettings);
            addWaitSlider(root);
        } else if (page.equals("System & Diagnose")) {
            section(root, "BERECHTIGUNGEN");
            homeStatus = addStatusButton(root, this::requestHomeRole);
            if (Build.VERSION.SDK_INT >= 33)
                notificationStatus = addStatusButton(root, this::requestNotificationPermission);
            addButton(root, "Android-Einstellungen", () -> AppLauncher.openAndroidSettings(this));
            section(root, "INFO");
            addButton(root, "Polo-Launcher-Diagnose", () -> startActivity(new Intent(this, DiagnosticsActivity.class)));
            addButton(root, "Für Update beenden", () -> {
                stopService(new Intent(this, WebRadioService.class));
                stopService(new Intent(this, DabService.class));
                stopService(new Intent(this, RangeTrackingService.class));
                finishAffinity();
                new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                        () -> android.os.Process.killProcess(android.os.Process.myPid()), 400L);
            });
            TextView version = text("Version " + appVersion(), 15, GlassSkin.ACCENT, Typeface.BOLD);
            version.setGravity(Gravity.CENTER_VERTICAL);
            version.setPadding(dp(16), 0, dp(16), 0);
            version.setBackground(GlassSkin.panel(this, false));
            LinearLayout.LayoutParams versionParams = new LinearLayout.LayoutParams(-1, dp(46));
            versionParams.topMargin = dp(5);
            root.addView(version, versionParams);
        }
        addButton(root, page.isEmpty() ? "Zurück zum Launcher" : "Zurück zu den Einstellungen",
                this::navigateBack);
        refreshStatus();
        FrameLayout host = new FrameLayout(this);
        host.setBackground(MbuxTheme.background(this));
        host.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        setContentView(host);
    }

    private void addCategory(LinearLayout root, String title) {
        TextView card = addButton(root, title + "  ›", () -> showPage(title));
        card.setTextSize(16);
        card.setMinHeight(dp(54));
    }

    private void chooseLevelMode() {
        GlassSkin.dialog(this)
                .setTitle("Pegelanzeige")
                .setSingleChoiceItems(LevelMeter.MODE_LABELS, MbuxTheme.levelMode(this), (d, which) -> {
                    MbuxTheme.setLevelMode(this, which);
                    if (which != LevelMeter.MODE_OFF
                            && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
                        requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 43);
                    d.dismiss();
                    showPage(page);
                })
                .setNegativeButton("Abbrechen", null)
                .show();
    }

    private void chooseLevelStep() {
        GlassSkin.dialog(this)
                .setTitle("Pegel-Empfindlichkeit")
                .setSingleChoiceItems(LevelMeter.STEP_LABELS, MbuxTheme.levelStep(this), (d, which) -> {
                    MbuxTheme.setLevelStep(this, which);
                    d.dismiss();
                    showPage(page);
                })
                .setNegativeButton("Abbrechen", null)
                .show();
    }

    private void chooseFuelInterval() {
        int[] options = FuelPriceStore.INTERVAL_MINUTES;
        String[] labels = new String[options.length];
        int checked = 0;
        for (int i = 0; i < options.length; i++) {
            labels[i] = options[i] + " Minuten";
            if (options[i] == FuelPriceStore.intervalMinutes(this)) checked = i;
        }
        GlassSkin.dialog(this)
                .setTitle("Preise aktualisieren alle …")
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    FuelPriceStore.setIntervalMinutes(this, options[which]);
                    d.dismiss();
                    showPage(page);
                })
                .setNegativeButton("Abbrechen", null)
                .show();
    }

    private void editFuelKey() {
        android.widget.EditText input = new android.widget.EditText(this);
        input.setSingleLine(true);
        input.setText(FuelPriceStore.apiKey(this));
        input.setHint("xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx");
        GlassSkin.dialog(this)
                .setTitle("Tankerkönig-API-Schlüssel")
                .setView(input)
                .setPositiveButton("Speichern", (d, w) -> {
                    FuelPriceStore.setApiKey(this, input.getText().toString());
                    Toast.makeText(this, "Gespeichert – Preise werden geladen", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Abbrechen", null)
                .show();
    }

    private void navigateBack() {
        if (page.isEmpty()) finish(); else showPage("");
    }

    @Override public void onBackPressed() {
        navigateBack();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString("settings_page", page);
        super.onSaveInstanceState(state);
    }

    @Override protected void onResume() {
        super.onResume();
        refreshStatus();
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == 41 || requestCode == 42) refreshStatus();
    }

    private void refreshStatus() {
        boolean home = isDefaultHome();
        updateStatus(homeStatus, "Standard-Launcher", home,
                home ? "✓ Aktiv" : "⚠ Nicht als Standard festgelegt");
        boolean usage = CarPlayAutoReturn.hasUsageAccess(this);
        updateStatus(carPlayUsageStatus, "CarPlay-Automatik – Nutzungszugriff", usage,
                usage ? "✓ Erlaubt" : "⚠ Einmal erlauben");

        boolean media = DabNotificationListener.accessGranted(this);
        updateStatus(mediaStatus, "Medienzugriff (CarPlay-Erkennung)", media, media ? "✓ Erlaubt" : "⚠ Zugriff fehlt");
        boolean gps = gpsGranted();
        updateStatus(gpsStatus, "GPS-Zugriff", gps,
                gps ? "✓ Erlaubt" : LocationAccess.any(this) ? "⚠ Nur ungefähr – „Genau“ erlauben" : "⚠ Zugriff fehlt");
        boolean notifications = notificationsGranted();
        updateStatus(notificationStatus, "Benachrichtigung (Hintergrunddienst)", notifications,
                notifications ? "✓ Erlaubt" : "⚠ Nicht erlaubt (Dienst läuft trotzdem)");
    }

    private void updateStatus(TextView card, String title, boolean good, String value) {
        if (card == null) return;
        card.setText(title + "\n" + value);
        card.setTextColor(good ? GlassSkin.GREEN : 0xffffa06b);
        card.setBackground(GlassSkin.touch(this, good));
        card.setContentDescription(title + ": " + value);
    }

    private String appVersion() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (PackageManager.NameNotFoundException ignored) { return "unbekannt"; }
    }

    private boolean isDefaultHome() {
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                RoleManager roles = getSystemService(RoleManager.class);
                if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_HOME))
                    return roles.isRoleHeld(RoleManager.ROLE_HOME);
            } catch (Throwable ignored) {}
        }
        try {
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            android.content.pm.ResolveInfo resolved = getPackageManager().resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
            return resolved != null && resolved.activityInfo != null
                    && getPackageName().equals(resolved.activityInfo.packageName);
        } catch (Throwable ignored) { return false; }
    }

    private void requestHomeRole() {
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                RoleManager roles = getSystemService(RoleManager.class);
                if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_HOME)) {
                    if (!roles.isRoleHeld(RoleManager.ROLE_HOME))
                        startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_HOME), 90);
                    else Toast.makeText(this, "Polo Launcher ist bereits Standard", Toast.LENGTH_SHORT).show();
                    return;
                }
            } catch (Throwable ignored) {}
        }
        if (!AppLauncher.startSafely(this, new Intent(Settings.ACTION_HOME_SETTINGS)))
            AppLauncher.openAndroidSettings(this);
    }

    private void openUsageAccessSettings() {
        Intent direct = new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS,
                Uri.parse("package:" + getPackageName()));
        if (AppLauncher.startSafely(this, direct)) return;
        if (AppLauncher.startSafely(this, new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))) return;

        Intent details = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", getPackageName(), null));
        if (AppLauncher.startSafely(this, details)) {
            Toast.makeText(this,
                    "Nutzungszugriff ist auf diesem Radio eventuell unter Spezialzugriff zu finden",
                    Toast.LENGTH_LONG).show();
            return;
        }
        Toast.makeText(this, "Nutzungszugriff-Einstellungen nicht verfügbar",
                Toast.LENGTH_LONG).show();
    }

    /** Notification access screen, with fallbacks for firmware that removed it. */
    private void openNotificationAccessSettings() {
        if (AppLauncher.startSafely(this, new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))) return;
        Intent details = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.fromParts("package", getPackageName(), null));
        if (AppLauncher.startSafely(this, details)) {
            Toast.makeText(this, "Benachrichtigungszugriff dort unter Berechtigungen suchen", Toast.LENGTH_LONG).show();
            return;
        }
        Toast.makeText(this, "Auf diesem Radio nicht verfügbar – Medienzugriff per ADB freigeben", Toast.LENGTH_LONG).show();
    }

    /** GPS needs the PRECISE permission; an approximate-only grant does not count. */
    private boolean gpsGranted() {
        return LocationAccess.fine(this);
    }

    private boolean notificationsGranted() {
        return Build.VERSION.SDK_INT < 33
                || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 && !notificationsGranted())
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 42);
        else Toast.makeText(this, "Benachrichtigungen sind bereits erlaubt", Toast.LENGTH_SHORT).show();
    }

    private void requestGpsPermission() {
        if (!gpsGranted()) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, 41);
        } else Toast.makeText(this, "GPS-Zugriff ist bereits erlaubt", Toast.LENGTH_SHORT).show();
    }

    private void addSwitch(LinearLayout root, String title, boolean checked,
                           android.widget.CompoundButton.OnCheckedChangeListener listener) {
        android.widget.Switch toggle = new android.widget.Switch(this);
        toggle.setText(title);
        toggle.setTextSize(14);
        toggle.setTextColor(GlassSkin.TEXT);
        toggle.setPadding(dp(14), dp(8), dp(14), dp(8));
        toggle.setBackground(GlassSkin.panel(this, false));
        toggle.setChecked(checked);
        toggle.setOnCheckedChangeListener(listener);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(5);
        root.addView(toggle, params);
    }

    private void addWaitSlider(LinearLayout root) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(14), dp(8), dp(14), dp(8));
        box.setBackground(GlassSkin.panel(this, false));
        final TextView label = text("", 14, GlassSkin.TEXT, Typeface.NORMAL);
        box.addView(label);
        android.widget.SeekBar bar = new android.widget.SeekBar(this);
        bar.setMax(25);
        int current = CarPlayAutoReturn.waitSeconds(this);
        bar.setProgress(current - 5);
        label.setText("Wartezeit vor der Rückkehr: " + current + " s");
        bar.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(android.widget.SeekBar b, int progress, boolean fromUser) {
                label.setText("Wartezeit vor der Rückkehr: " + (progress + 5) + " s");
                if (fromUser) CarPlayAutoReturn.setWaitSeconds(SettingsActivity.this, progress + 5);
            }
            @Override public void onStartTrackingTouch(android.widget.SeekBar b) { }
            @Override public void onStopTrackingTouch(android.widget.SeekBar b) { }
        });
        box.addView(bar, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(5);
        root.addView(box, params);
    }

    private TextView addStatusButton(LinearLayout root, Runnable action) {
        TextView card = text("", 14, GlassSkin.TEXT, Typeface.BOLD);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(14), dp(5), dp(14), dp(5));
        card.setElevation(dp(4));
        card.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(50));
        params.topMargin = dp(5);
        root.addView(card, params);
        return card;
    }

    private void section(LinearLayout root, String title) {
        TextView heading = text(title, 15, GlassSkin.ACCENT, Typeface.BOLD);
        heading.setPadding(dp(2), dp(10), 0, dp(2));
        root.addView(heading, new LinearLayout.LayoutParams(-1, dp(36)));
    }

    private TextView addButton(LinearLayout root, String label, Runnable action) {
        TextView button = text(label, 15, GlassSkin.TEXT, Typeface.BOLD);
        button.setGravity(Gravity.CENTER_VERTICAL);
        button.setPadding(dp(14), 0, dp(14), 0);
        button.setBackground(GlassSkin.touch(this, false));
        button.setElevation(dp(4));
        button.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(46));
        params.topMargin = dp(5);
        root.addView(button, params);
        return button;
    }

    private TextView text(String value, float size, int color, int style) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setTypeface(Typeface.create("sans-serif", style));
        return view;
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
