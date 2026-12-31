package de.ronny.pololauncher;

import android.app.Activity;
import android.graphics.Bitmap;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Radio page: favourites, web radio search (radio-browser.info), recently played, DAB+ stations of the USB stick, player bar at the bottom. */
public final class WebRadioActivity extends Activity {
    private static final int TAB_FAVORITES = 0;
    private static final int TAB_SEARCH = 1;
    private static final int TAB_RECENT = 2;
    private static final int TAB_DAB = 3;
    private static final int TAB_SOUND = 4;
    private int columns = 3;
    private boolean classic;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final TextView[] tabs = new TextView[5];
    private TextView dabStatus;
    private TextView dabScanChip;
    private int shownScanVersion;
    private LinearLayout content;
    private LinearLayout searchBar;
    private EditText searchInput;
    private TextView germanyOnly;
    private boolean onlyGermany = true;
    private int tab = TAB_FAVORITES;
    private List<WebStation> searchResults = new ArrayList<>();
    private String searchMessage = "";
    private boolean searchLoaded;
    private int searchToken;

    private ImageView barLogo;
    private TextView barInitials;
    private TextView barName;
    private TextView barTitle;
    private RadioIconView barPlay;
    private RadioIconView barStar;
    private String barStationId = "";
    private boolean barPlaying;
    private String shownHighlightId = "";
    private int focusIndex = -1;
    private List<WebStation> focusList;
    private TextView focusSub;
    private WebStation focusStation;
    private boolean focusActive;
    private android.view.GestureDetector swipe;

    private final Runnable refresh = new Runnable() {
        @Override public void run() { refreshBar(); handler.postDelayed(this, 500L); }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        // Von der Medien-Kachel geöffnet (Extra "dab"): alte Ansicht mit Reitern oben und Kachelraster.
        classic = getIntent().getBooleanExtra("dab", false);
        columns = classic ? 4 : 3;
        LinearLayout root = new LinearLayout(this);
        root.setBackground(GlassSkin.background(this));
        LinearLayout main;
        String[] names = {"Favoriten", "Suche", "Zuletzt", "DAB+", "Ton"};
        if (classic) {
            root.setOrientation(LinearLayout.VERTICAL);
            root.setPadding(dp(24), dp(14), dp(24), dp(12));
            main = root;
            LinearLayout top = new LinearLayout(this);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);
            top.addView(label("RADIO", 22, GlassSkin.TEXT, true), new LinearLayout.LayoutParams(0, -2, 1f));
            for (int i = 0; i < names.length; i++) {
                final int index = i;
                tabs[i] = chip(names[i], v -> selectTab(index));
                top.addView(tabs[i], chipParams());
            }
            top.addView(chip("Zurück", v -> finish()), chipParams());
            root.addView(top, new LinearLayout.LayoutParams(-1, dp(46)));
        } else {
            root.setOrientation(LinearLayout.HORIZONTAL);
            root.setPadding(dp(16), dp(14), dp(24), dp(12));
            LinearLayout side = new LinearLayout(this);
            side.setOrientation(LinearLayout.VERTICAL);
            side.addView(label("RADIO", 20, GlassSkin.MUTED, true), new LinearLayout.LayoutParams(-1, dp(40)));
            for (int i = 0; i < names.length; i++) {
                final int index = i;
                tabs[i] = chip(names[i], v -> selectTab(index));
                tabs[i].setPadding(dp(8), 0, dp(8), 0);
                LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-1, dp(50));
                tp.bottomMargin = dp(8);
                side.addView(tabs[i], tp);
            }
            side.addView(new View(this), new LinearLayout.LayoutParams(-1, 0, 1f));
            TextView back = chip("Zurück", v -> finish());
            back.setPadding(dp(8), 0, dp(8), 0);
            side.addView(back, new LinearLayout.LayoutParams(-1, dp(50)));
            root.addView(side, new LinearLayout.LayoutParams(dp(130), -1));
            main = new LinearLayout(this);
            main.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams mainLp = new LinearLayout.LayoutParams(0, -1, 1f);
            mainLp.leftMargin = dp(16);
            root.addView(main, mainLp);
        }

        searchBar = new LinearLayout(this);
        searchBar.setOrientation(LinearLayout.HORIZONTAL);
        searchBar.setGravity(Gravity.CENTER_VERTICAL);
        searchInput = new EditText(this);
        searchInput.setSingleLine(true);
        searchInput.setHint("Sender suchen");
        searchInput.setHintTextColor(GlassSkin.MUTED);
        searchInput.setTextColor(GlassSkin.TEXT);
        searchInput.setTextSize(17);
        searchInput.setInputType(InputType.TYPE_CLASS_TEXT);
        searchInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN);
        searchInput.setPadding(dp(14), 0, dp(14), 0);
        searchInput.setBackground(MbuxTheme.tile(this, 14));
        searchInput.setOnEditorActionListener((v, action, event) -> { runSearch(); return true; });
        searchBar.addView(searchInput, new LinearLayout.LayoutParams(0, dp(44), 1f));
        searchBar.addView(chip("Suchen", v -> runSearch()), chipParams());
        germanyOnly = chip("Nur Deutschland", v -> { onlyGermany = !onlyGermany; updateGermanyChip(); });
        searchBar.addView(germanyOnly, chipParams());
        updateGermanyChip();
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(-1, dp(46));
        searchLp.topMargin = dp(8);
        main.addView(searchBar, searchLp);

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content, new FrameLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(-1, 0, 1f);
        scrollLp.topMargin = dp(8);
        main.addView(scroll, scrollLp);

        main.addView(buildPlayerBar(), new LinearLayout.LayoutParams(-1, dp(76)));
        swipe = new android.view.GestureDetector(this, new android.view.GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onFling(android.view.MotionEvent e1, android.view.MotionEvent e2, float vx, float vy) {
                if (!focusActive || e1 == null || e2 == null) return false;
                float dx = e2.getX() - e1.getX();
                float dy = e2.getY() - e1.getY();
                if (Math.abs(dx) < dp(60) || Math.abs(dx) < Math.abs(dy) * 1.5f) return false;
                final int step = dx < 0 ? 1 : -1;
                handler.post(() -> moveFocus(step));
                return true;
            }
        });
        setContentView(root);
        if (getIntent().getBooleanExtra("dab", false)) selectTab(TAB_DAB);
        else selectTab(WebRadioStore.favorites(this).isEmpty() ? TAB_SEARCH : TAB_FAVORITES);
    }

    @Override public boolean dispatchTouchEvent(android.view.MotionEvent ev) {
        if (focusActive && swipe != null) swipe.onTouchEvent(ev);
        return super.dispatchTouchEvent(ev);
    }

    @Override protected void onResume() {
        super.onResume();
        DabUsb.requestIfNeeded(this);
        handler.removeCallbacks(refresh);
        handler.post(refresh);
    }

    @Override protected void onPause() {
        handler.removeCallbacks(refresh);
        super.onPause();
    }

    @Override protected void onDestroy() {
        searchToken++;
        worker.shutdownNow();
        super.onDestroy();
    }

    // ---- Seiten ----

    private void selectTab(int index) {
        tab = index;
        focusIndex = -1;
        for (int i = 0; i < tabs.length; i++) tabs[i].setBackground(GlassSkin.touch(this, i == index));
        searchBar.setVisibility(index == TAB_SEARCH ? View.VISIBLE : View.GONE);
        if (index == TAB_SEARCH && !searchLoaded) { runSearch(); return; }
        showList();
    }

    private void showList() {
        content.removeAllViews();
        dabStatus = null;
        dabScanChip = null;
        focusActive = false;
        focusSub = null;
        if (tab == TAB_SOUND) { showSound(); return; }
        if (tab == TAB_DAB) addDabHeader();
        List<WebStation> list;
        String empty;
        if (tab == TAB_DAB) {
            list = DabStore.stations(this);
            empty = "Noch keine DAB+-Sender.\nStick einstecken und „Sendersuche“ antippen.";
        } else if (tab == TAB_FAVORITES) {
            list = WebRadioStore.favorites(this);
            empty = "Noch keine Favoriten.\nUnter „Suche“ den Stern eines Senders antippen.";
        } else if (tab == TAB_RECENT) {
            list = WebRadioStore.recents(this);
            empty = "Noch kein Sender gespielt.";
        } else {
            list = searchResults;
            empty = searchMessage.isEmpty() ? "Keine Sender gefunden." : searchMessage;
        }
        if (list.isEmpty()) {
            TextView t = label(empty, 17, GlassSkin.MUTED, false);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, dp(40), 0, 0);
            content.addView(t, new LinearLayout.LayoutParams(-1, -2));
            return;
        }
        if (tab != TAB_SEARCH && !classic) { showFocus(list); return; }
        LinearLayout row = null;
        for (int i = 0; i < list.size(); i++) {
            if (i % columns == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, dp(118));
                rowLp.bottomMargin = dp(8);
                content.addView(row, rowLp);
            }
            LinearLayout.LayoutParams cellLp = new LinearLayout.LayoutParams(0, -1, 1f);
            cellLp.leftMargin = i % columns == 0 ? 0 : dp(8);
            row.addView(tile(list.get(i)), cellLp);
        }
        for (int fill = list.size() % columns; fill != 0 && fill < columns; fill++) {
            row.addView(new View(this), new LinearLayout.LayoutParams(0, -1, 1f));
        }
    }

    // ---- Ton ----

    private void showSound() {
        TextView title = label("Lautstärke angleichen", 18, GlassSkin.TEXT, true);
        content.addView(title, new LinearLayout.LayoutParams(-1, dp(34)));
        TextView hint = label("Gleicht laute und leise Sender an.", 15, GlassSkin.MUTED, false);
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(-1, -2);
        hintLp.bottomMargin = dp(14);
        content.addView(hint, hintLp);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        int current = LoudnessSetting.mode(this);
        for (int i = 0; i < LoudnessSetting.LABELS.length; i++) {
            final int mode = i;
            FrameLayout cell = new FrameLayout(this);
            cell.setBackground(GlassSkin.touch(this, i == current));
            cell.setOnClickListener(v -> { LoudnessSetting.set(this, mode); showList(); });
            Fx.press(cell);
            TextView t = label(LoudnessSetting.LABELS[i], 20, GlassSkin.TEXT, true);
            t.setGravity(Gravity.CENTER);
            cell.addView(t, new FrameLayout.LayoutParams(-1, -1));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(96), 1f);
            if (i > 0) lp.leftMargin = dp(8);
            row.addView(cell, lp);
        }
        content.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }

    // ---- DAB+ ----

    private void addDabHeader() {
        shownScanVersion = DabState.scanVersion();
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        dabStatus = label("", 15, GlassSkin.MUTED, false);
        row.addView(dabStatus, new LinearLayout.LayoutParams(0, -2, 1f));
        dabScanChip = chip("Sendersuche", v -> {
            if (DabState.scanning()) return;
            DabService.scan(this);
            Toast.makeText(this, "Sendersuche läuft, das dauert etwa eine Minute", Toast.LENGTH_SHORT).show();
        });
        row.addView(dabScanChip, chipParams());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(46));
        lp.bottomMargin = dp(8);
        content.addView(row, lp);
        updateDabHeader();
    }

    private void updateDabHeader() {
        if (dabStatus == null) return;
        String text;
        if (DabState.scanning()) text = "Sendersuche läuft … " + DabState.scanPercent() + " % · " + DabState.scanFound() + " Sender";
        else if (!DabState.status().isEmpty()) text = DabState.status();
        else {
            int level = DabState.level();
            text = DabStore.stations(this).size() + " Sender" + (WebRadioState.dab() && level >= 0 ? " · Empfang " + level + "/5" : "");
        }
        if (!text.contentEquals(dabStatus.getText())) dabStatus.setText(text);
        if (dabScanChip != null) dabScanChip.setAlpha(DabState.scanning() ? 0.5f : 1f);
    }

    // ---- Fokus-Ansicht: ein Sender groß, Nachbarn daneben ----

    private void moveFocus(int step) {
        if (!focusActive || focusList == null || focusList.isEmpty()) return;
        int next = Math.max(0, Math.min(focusList.size() - 1, focusIndex + step));
        if (next == focusIndex) return;
        focusIndex = next;
        showList();
    }

    private void showFocus(List<WebStation> list) {
        focusList = list;
        if (focusIndex < 0) {
            focusIndex = 0;
            for (int i = 0; i < list.size(); i++) if (list.get(i).id.equals(barStationId)) { focusIndex = i; break; }
        }
        focusIndex = Math.max(0, Math.min(list.size() - 1, focusIndex));
        focusActive = true;
        int[] sizes = {64, 96, 150, 96, 64};
        float[] alphas = {0.4f, 0.7f, 1f, 0.7f, 0.4f};
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        for (int k = 0; k < 5; k++) {
            final int index = focusIndex + k - 2;
            int size = sizes[k];
            if (index < 0 || index >= list.size()) {
                row.addView(new View(this), new LinearLayout.LayoutParams(dp(size), dp(size)));
                continue;
            }
            final WebStation s = list.get(index);
            FrameLayout cell = new FrameLayout(this);
            if (k == 2) { cell.setBackground(GlassSkin.touch(this, true)); cell.setPadding(dp(5), dp(5), dp(5), dp(5)); }
            cell.setAlpha(alphas[k]);
            cell.addView(logoView(s, size), new FrameLayout.LayoutParams(-1, -1));
            cell.setOnClickListener(v -> {
                if (index != focusIndex) { focusIndex = index; showList(); return; }
                WebRadioService.play(this, s);
                if (tab == TAB_FAVORITES) { finish(); return; }
                barStationId = s.id;
                refreshBar();
            });
            if (k == 2) cell.setOnLongClickListener(v -> { askLogo(s); return true; });
            Fx.press(cell);
            int box = k == 2 ? size + 10 : size;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(box), dp(box));
            if (k > 0) lp.leftMargin = dp(k == 2 || k == 3 ? 22 : 14);
            row.addView(cell, lp);
        }
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, dp(170));
        rowLp.topMargin = dp(6);
        content.addView(row, rowLp);

        focusStation = list.get(focusIndex);
        TextView name = label(focusStation.name, 26, GlassSkin.TEXT, true);
        name.setGravity(Gravity.CENTER);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(-1, -2);
        nameLp.topMargin = dp(8);
        content.addView(name, nameLp);
        focusSub = label("", 17, GlassSkin.MUTED, false);
        focusSub.setGravity(Gravity.CENTER);
        focusSub.setSingleLine(true);
        focusSub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(-1, -2);
        subLp.topMargin = dp(6);
        content.addView(focusSub, subLp);
        TextView count = label((focusIndex + 1) + " / " + list.size(), 14, GlassSkin.MUTED, false);
        count.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams countLp = new LinearLayout.LayoutParams(-1, -2);
        countLp.topMargin = dp(8);
        content.addView(count, countLp);
        updateFocusSub();
    }

    private void updateFocusSub() {
        if (focusSub == null || focusStation == null) return;
        String text = focusStation.id.equals(barStationId) && WebRadioState.active() ? String.valueOf(barTitle.getText()) : "Antippen zum Abspielen";
        if (!text.contentEquals(focusSub.getText())) focusSub.setText(text);
    }

    private View tile(WebStation s) {
        FrameLayout cell = new FrameLayout(this);
        boolean current = s.id.equals(barStationId);
        cell.setBackground(GlassSkin.touch(this, current));
        cell.setOnClickListener(v -> {
            WebRadioService.play(this, s);
            // Aus den Favoriten gewählt: Seite schließen, der Sender läuft im Hintergrund weiter.
            if (tab == TAB_FAVORITES) { finish(); return; }
            barStationId = s.id;
            refreshBar();
        });
        cell.setOnLongClickListener(v -> { askLogo(s); return true; });
        Fx.press(cell);

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        column.setPadding(dp(8), dp(8), dp(8), dp(6));
        column.addView(logoView(s, 64), new LinearLayout.LayoutParams(dp(64), dp(64)));
        TextView name = label(s.name, 14, GlassSkin.TEXT, true);
        name.setGravity(Gravity.CENTER);
        name.setMaxLines(2);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(-1, -2);
        nameLp.topMargin = dp(6);
        column.addView(name, nameLp);
        cell.addView(column, new FrameLayout.LayoutParams(-1, -1));

        RadioIconView star = new RadioIconView(this, WebRadioStore.isFavorite(this, s.id) ? RadioIconView.STAR_FILLED : RadioIconView.STAR);
        FrameLayout starHit = new FrameLayout(this);
        starHit.addView(star, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
        starHit.setOnClickListener(v -> {
            boolean now = WebRadioStore.toggleFavorite(this, s);
            star.setKind(now ? RadioIconView.STAR_FILLED : RadioIconView.STAR);
            if (tab == TAB_FAVORITES) showList();
            refreshBar();
        });
        cell.addView(starHit, new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.TOP | Gravity.END));
        return cell;
    }

    /** White rounded tile with the logo, or the station initials while there is none. */
    private View logoView(WebStation s, int sizeDp) {
        FrameLayout box = new FrameLayout(this);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(0xfff2f5fa);
        bg.setCornerRadius(dp(12));
        box.setBackground(bg);
        TextView initials = label(s.initials(), sizeDp > 50 ? 22 : 16, 0xff1a2a44, true);
        initials.setGravity(Gravity.CENTER);
        box.addView(initials, new FrameLayout.LayoutParams(-1, -1));
        ImageView image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setPadding(dp(5), dp(5), dp(5), dp(5));
        box.addView(image, new FrameLayout.LayoutParams(-1, -1));
        Bitmap cached = LogoCache.peek(s);
        if (cached != null) { image.setImageBitmap(cached); initials.setVisibility(View.GONE); }
        else LogoCache.load(this, s, bitmap -> {
            if (isFinishing() || isDestroyed()) return;
            image.setImageBitmap(bitmap);
            initials.setVisibility(View.GONE);
        });
        return box;
    }

    // ---- Eigenes Logo aus der Galerie ----

    private static final int REQUEST_LOGO = 4311;
    private WebStation logoStation;

    private void askLogo(WebStation s) {
        logoStation = s;
        boolean has = LogoCache.hasCustom(this, s);
        android.app.AlertDialog.Builder b = GlassSkin.dialog(this).setTitle(s.name)
                .setItems(has ? new String[]{"Logo aus Galerie wählen", "Eigenes Logo entfernen"} : new String[]{"Logo aus Galerie wählen"},
                        (d, which) -> {
                            if (which == 0) {
                                try {
                                    startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).setType("image/*")
                                            .addCategory(Intent.CATEGORY_OPENABLE), REQUEST_LOGO);
                                } catch (Throwable error) {
                                    Toast.makeText(this, "Keine Galerie gefunden", Toast.LENGTH_SHORT).show();
                                }
                            } else {
                                LogoCache.removeCustom(this, s);
                                logoChanged();
                            }
                        })
                .setNegativeButton("Abbrechen", null);
        b.show();
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_LOGO || resultCode != RESULT_OK || data == null || data.getData() == null || logoStation == null) return;
        final WebStation s = logoStation;
        final android.net.Uri uri = data.getData();
        try {
            worker.execute(() -> {
                boolean ok = LogoCache.setCustom(getApplicationContext(), s, uri);
                handler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (ok) logoChanged(); else Toast.makeText(this, "Bild nicht lesbar", Toast.LENGTH_SHORT).show();
                });
            });
        } catch (Throwable stopped) { /* activity is closing */ }
    }

    private void logoChanged() {
        barStationId = "-";
        shownHighlightId = "-";
        showList();
        refreshBar();
    }

    // ---- Suche ----

    private void hideKeyboard() {
        try {
            android.view.inputmethod.InputMethodManager imm = getSystemService(android.view.inputmethod.InputMethodManager.class);
            if (imm != null) imm.hideSoftInputFromWindow(searchInput.getWindowToken(), 0);
            searchInput.clearFocus();
        } catch (Throwable ignored) { /* keyboard already gone */ }
    }

    private void runSearch() {
        hideKeyboard();
        final int token = ++searchToken;
        final String query = searchInput.getText().toString();
        final boolean germany = onlyGermany;
        searchLoaded = true;
        searchResults = new ArrayList<>();
        searchMessage = "Suche läuft …";
        showList();
        try {
            worker.execute(() -> {
                List<WebStation> found = null;
                String message = "";
                try { found = new RadioBrowserClient().search(query, germany); }
                catch (Throwable error) { message = "Senderverzeichnis nicht erreichbar.\nBitte Internetverbindung prüfen."; DiagLog.add("Webradio: Suche fehlgeschlagen (" + error.getClass().getSimpleName() + ")"); }
                final List<WebStation> result = found == null ? new ArrayList<>() : found;
                final String text = message;
                handler.post(() -> {
                    if (token != searchToken || isFinishing() || isDestroyed()) return;
                    searchResults = result;
                    searchMessage = text;
                    if (tab == TAB_SEARCH) showList();
                });
            });
        } catch (Throwable stopped) { /* activity is closing */ }
    }

    private void updateGermanyChip() {
        germanyOnly.setText(onlyGermany ? "Nur Deutschland ✓" : "Nur Deutschland");
        germanyOnly.setBackground(GlassSkin.touch(this, onlyGermany));
    }

    // ---- Player-Leiste ----

    private View buildPlayerBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(12), dp(8), dp(12), dp(8));
        bar.setBackground(GlassSkin.panel(this, false));
        bar.setOnClickListener(v -> { });

        FrameLayout logoHolder = new FrameLayout(this);
        barLogo = new ImageView(this);
        barLogo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(0xfff2f5fa);
        bg.setCornerRadius(dp(10));
        logoHolder.setBackground(bg);
        barLogo.setPadding(dp(4), dp(4), dp(4), dp(4));
        barInitials = label("", 18, 0xff1a2a44, true);
        barInitials.setGravity(Gravity.CENTER);
        logoHolder.addView(barInitials, new FrameLayout.LayoutParams(-1, -1));
        logoHolder.addView(barLogo, new FrameLayout.LayoutParams(-1, -1));
        bar.addView(logoHolder, new LinearLayout.LayoutParams(dp(56), dp(56)));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        barName = label("Kein Sender", 18, GlassSkin.TEXT, true);
        barName.setSingleLine(true);
        barName.setEllipsize(android.text.TextUtils.TruncateAt.END);
        barTitle = label("", 14, GlassSkin.MUTED, false);
        barTitle.setSingleLine(true);
        barTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(barName);
        texts.addView(barTitle);
        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(0, -2, 1f);
        textLp.leftMargin = dp(12);
        bar.addView(texts, textLp);

        DabSkipButtonView previous = new DabSkipButtonView(this, DabSkipButtonView.PREVIOUS);
        previous.setBackground(GlassSkin.touch(this, false));
        previous.setOnClickListener(v -> skip(-1));
        bar.addView(previous, buttonParams());
        FrameLayout play = new FrameLayout(this);
        play.setBackground(GlassSkin.touch(this, true));
        barPlay = new RadioIconView(this, RadioIconView.PLAY);
        play.addView(barPlay, new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER));
        play.setOnClickListener(v -> WebRadioService.toggle(this));
        bar.addView(play, buttonParams());
        DabSkipButtonView next = new DabSkipButtonView(this, DabSkipButtonView.NEXT);
        next.setBackground(GlassSkin.touch(this, false));
        next.setOnClickListener(v -> skip(1));
        bar.addView(next, buttonParams());
        FrameLayout starButton = new FrameLayout(this);
        starButton.setBackground(GlassSkin.touch(this, false));
        barStar = new RadioIconView(this, RadioIconView.STAR);
        starButton.addView(barStar, new FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER));
        starButton.setOnClickListener(v -> {
            WebStation s = WebRadioState.station();
            if (s == null) s = WebRadioStore.last(this);
            if (s == null) return;
            WebRadioStore.toggleFavorite(this, s);
            if (tab == TAB_FAVORITES) showList();
            refreshBar();
        });
        bar.addView(starButton, buttonParams());
        return bar;
    }

    private void skip(int delta) {
        if (!WebRadioService.skip(this, delta))
            Toast.makeText(this, "Noch keine Favoriten", Toast.LENGTH_SHORT).show();
    }

    private void refreshBar() {
        if (barName == null) return;
        if (tab == TAB_DAB) {
            if (DabState.scanVersion() != shownScanVersion) showList(); else updateDabHeader();
        }
        WebStation s = WebRadioState.active() ? WebRadioState.station() : null;
        WebStation shown = s != null ? s : WebRadioStore.last(this);
        String id = shown == null ? "" : shown.id;
        boolean playing = WebRadioState.playing();
        if (!id.equals(barStationId)) {
            barStationId = id;
            barLogo.setImageBitmap(null);
            barInitials.setText(shown == null ? "" : shown.initials());
            if (shown != null) {
                Bitmap cached = LogoCache.peek(shown);
                if (cached != null) { barLogo.setImageBitmap(cached); barInitials.setText(""); }
                else {
                    final String expected = id;
                    LogoCache.load(this, shown, bitmap -> {
                        if (expected.equals(barStationId)) { barLogo.setImageBitmap(bitmap); barInitials.setText(""); }
                    });
                }
            }
            if (!id.equals(shownHighlightId)) { shownHighlightId = id; focusIndex = -1; if (tab != TAB_SEARCH || !searchResults.isEmpty()) showList(); }
        }
        barName.setText(shown == null ? "Kein Sender gewählt" : shown.name);
        String line;
        if (s == null) line = shown == null ? "" : "Pausiert";
        else if (!WebRadioState.error().isEmpty()) line = WebRadioState.error();
        else if (WebRadioState.buffering()) line = "Verbinde …";
        else if (!WebRadioState.title().isEmpty()) line = WebRadioState.title();
        else line = playing ? "Läuft" : "Pausiert";
        barTitle.setText(line);
        updateFocusSub();
        if (playing != barPlaying || barPlay != null) { barPlaying = playing; barPlay.setKind(playing ? RadioIconView.PAUSE : RadioIconView.PLAY); }
        barStar.setKind(shown != null && WebRadioStore.isFavorite(this, shown.id) ? RadioIconView.STAR_FILLED : RadioIconView.STAR);
    }

    // ---- Hilfen ----

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private TextView label(String text, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        t.setIncludeFontPadding(false);
        return t;
    }

    private TextView chip(String text, View.OnClickListener click) {
        TextView t = label(text, 16, GlassSkin.TEXT, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(18), 0, dp(18), 0);
        t.setBackground(GlassSkin.touch(this, false));
        t.setOnClickListener(click);
        return t;
    }

    private LinearLayout.LayoutParams chipParams() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -1);
        p.leftMargin = dp(8);
        return p;
    }

    private LinearLayout.LayoutParams buttonParams() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(60), dp(56));
        p.leftMargin = dp(8);
        return p;
    }
}
