package pl.piotr.wiadomosci;

import android.Manifest;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Build;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Budowanie ekranu listy rozmów (nagłówek, wyszukiwarka, listy, FAB) oraz baner statusu i rola domyślnej aplikacji SMS.
 *
 * Wydzielone z MainActivity bez zmiany zachowania: stan i cykl życia
 * trzyma aktywność (host), ta klasa tylko buduje/obsługuje swoją część.
 */
final class MainUi {

    private final MainActivity host;

    MainUi(MainActivity host) {
        this.host = host;
    }

    void buildUi() {
        // Szerokość bieżącego okna (też w multi-window): zmiana
        // rozmiaru/obrót odtwarza aktywność, więc układ dobiera się
        // od nowa, a wybrana rozmowa wraca z savedInstanceState.
        host.twoPane = host.getResources().getConfiguration().screenWidthDp
                >= host.TWO_PANE_MIN_WIDTH_DP;
        FrameLayout frame = new FrameLayout(host);
        host.rootFrame = frame;
        frame.setBackgroundColor(Ui.bg(host));

        LinearLayout root = new LinearLayout(host);
        root.setOrientation(LinearLayout.VERTICAL);

        // Górny pasek tonalny (Material 3 top app bar).
        LinearLayout header = new LinearLayout(host);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(Ui.topBar(host));
        header.setPadding(Util.dp(host, 16), Util.dp(host, 8),
                Util.dp(host, 8), Util.dp(host, 8));

        TextView title = new TextView(host);
        host.titleView = title;
        title.setText(R.string.title_conversations);
        title.setTextSize(Ui.titleSize(host, 22));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(Ui.onTopBar(host));
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setLetterSpacing(-0.01f);
        header.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        android.widget.FrameLayout noteBox = new android.widget.FrameLayout(host);
        noteBox.setMinimumWidth(Util.dp(host, 48));
        noteBox.setMinimumHeight(Util.dp(host, 48));
        noteBox.setContentDescription("Notatka do siebie");
        noteBox.setBackground(Ui.ripple(host, Ui.topBar(host), 24));
        noteBox.setClickable(true);
        noteBox.setFocusable(true);
        noteBox.setOnClickListener(v -> host.mainFilters.openNoteToSelf());
        noteBox.addView(Ui.icon(host, Ui.ICON_NOTE, Ui.onTopBar(host), 24),
                new android.widget.FrameLayout.LayoutParams(
                        Util.dp(host, 24), Util.dp(host, 24), Gravity.CENTER));
        header.addView(noteBox);

        android.widget.FrameLayout trashBox = new android.widget.FrameLayout(host);
        trashBox.setMinimumWidth(Util.dp(host, 48));
        trashBox.setMinimumHeight(Util.dp(host, 48));
        trashBox.setContentDescription("Kosz usuniętych rozmów");
        trashBox.setBackground(Ui.ripple(host, Ui.topBar(host), 24));
        trashBox.setClickable(true);
        trashBox.setFocusable(true);
        trashBox.setOnClickListener(v ->
                { host.startActivity(new Intent(host, TrashActivity.class)); Ui.transition(host); });
        View trashIcon = Ui.icon(host, Ui.ICON_TRASH, Ui.onTopBar(host), 24);
        trashBox.addView(trashIcon, new android.widget.FrameLayout.LayoutParams(
                Util.dp(host, 24), Util.dp(host, 24), Gravity.CENTER));
        header.addView(trashBox);

        android.widget.FrameLayout infoBox = new android.widget.FrameLayout(host);
        infoBox.setMinimumWidth(Util.dp(host, 48));
        infoBox.setMinimumHeight(Util.dp(host, 48));
        infoBox.setContentDescription("Ustawienia");
        infoBox.setBackground(Ui.ripple(host, Ui.topBar(host), 24));
        infoBox.setClickable(true);
        infoBox.setFocusable(true);
        infoBox.setOnClickListener(v -> { host.startActivity(new Intent(host, SettingsActivity.class)); Ui.transition(host); });
        View gear = Ui.gearIcon(host, 24, Ui.onTopBar(host));
        android.widget.FrameLayout.LayoutParams gearLp =
                new android.widget.FrameLayout.LayoutParams(
                        Util.dp(host, 24), Util.dp(host, 24), Gravity.CENTER);
        infoBox.addView(gear, gearLp);
        header.addView(infoBox);
        root.addView(header);

        // Baner tylko, gdy aplikacja naprawdę nie jest domyślna.
        host.bannerBox = new LinearLayout(host);
        host.bannerBox.setOrientation(LinearLayout.VERTICAL);
        host.bannerBox.setPadding(Util.dp(host, 16), Util.dp(host, 12),
                Util.dp(host, 16), Util.dp(host, 4));
        host.statusView = new TextView(host);
        host.statusView.setTextSize(14.5f);
        host.statusView.setTextColor(Ui.text(host));
        host.statusView.setLineSpacing(0, 1.25f);
        host.bannerBox.addView(host.statusView);
        Button defaultButton = new Button(host);
        defaultButton.setText(R.string.main_set_default);
        defaultButton.setTextColor(Ui.onAccent(host));
        defaultButton.setTextSize(15);
        defaultButton.setTypeface(Typeface.DEFAULT_BOLD);
        defaultButton.setAllCaps(false);
        defaultButton.setMinHeight(Util.dp(host, 52));
        defaultButton.setBackground(Ui.ripple(host, Ui.accent(host), 24));
        defaultButton.setOnClickListener(v -> requestDefaultRole());
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btnLp.topMargin = Util.dp(host, 10);
        host.bannerBox.addView(defaultButton, btnLp);
        root.addView(host.bannerBox);

        // Wyszukiwarka jako prostokątne pole z ostrymi rogami.
        host.searchView = new EditText(host);
        host.searchView.setHint(R.string.hint_search_conversations);
        host.searchView.setContentDescription("Szukaj rozmów i wiadomości");
        host.searchView.setSingleLine(true);
        host.searchView.setTextSize(16);
        host.searchView.setMinHeight(Util.dp(host, 52));
        host.searchView.setImeOptions(
                android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        host.searchView.setTextColor(Ui.text(host));
        host.searchView.setHintTextColor(Ui.muted(host));
        host.searchView.setBackground(Ui.fieldBg(host));
        host.searchView.setPadding(Util.dp(host, 16), Util.dp(host, 12),
                Util.dp(host, 16), Util.dp(host, 12));
        host.searchView.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable s) {
                host.queryRaw = s.toString().trim();
                host.query = host.queryRaw.toLowerCase();
                host.mainSearch.applyFilter();
            }
        });
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        searchLp.setMargins(Util.dp(host, 16), Util.dp(host, 12),
                Util.dp(host, 16), Util.dp(host, 6));
        root.addView(host.searchView, searchLp);

        // Chipy widoków: Rozmowy / Zarchiwizowane / Zablokowane.
        host.viewChips = new LinearLayout(host);
        host.viewChips.setOrientation(LinearLayout.HORIZONTAL);
        host.viewChips.setPadding(Util.dp(host, 16), Util.dp(host, 6),
                Util.dp(host, 16), Util.dp(host, 6));
        root.addView(host.viewChips);


        host.unknownButton = new TextView(host);
        host.unknownButton.setTextSize(14);
        host.unknownButton.setTypeface(Typeface.DEFAULT_BOLD);
        host.unknownButton.setTextColor(Ui.accentText(host));
        host.unknownButton.setGravity(Gravity.CENTER);
        host.unknownButton.setBackground(Ui.cardRipple(host, Ui.surfaceVariant(host), 20));
        host.unknownButton.setMinHeight(Util.dp(host, 48));
        host.unknownButton.setFocusable(true);
        host.unknownButton.setPadding(Util.dp(host, 14), Util.dp(host, 10),
                Util.dp(host, 14), Util.dp(host, 10));
        host.unknownButton.setVisibility(View.GONE);
        host.unknownButton.setOnClickListener(v -> {
            host.showUnknown = !host.showUnknown;
            host.mainSearch.applyFilter();
        });
        LinearLayout.LayoutParams unknownLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        unknownLp.setMargins(Util.dp(host, 16), Util.dp(host, 4),
                Util.dp(host, 16), Util.dp(host, 4));
        root.addView(host.unknownButton, unknownLp);

        host.pendingMmsButton = new TextView(host);
        host.pendingMmsButton.setTextSize(14);
        host.pendingMmsButton.setTypeface(Typeface.DEFAULT_BOLD);
        host.pendingMmsButton.setTextColor(Ui.onAccent(host));
        host.pendingMmsButton.setGravity(Gravity.CENTER);
        host.pendingMmsButton.setBackground(Ui.ripple(host, Ui.accent(host), 20));
        host.pendingMmsButton.setMinHeight(Util.dp(host, 48));
        host.pendingMmsButton.setFocusable(true);
        host.pendingMmsButton.setPadding(Util.dp(host, 14), Util.dp(host, 10),
                Util.dp(host, 14), Util.dp(host, 10));
        host.pendingMmsButton.setVisibility(View.GONE);
        host.pendingMmsButton.setOnClickListener(v -> {
            int started = MmsManager.downloadAllPending(host);
            if (started > 0) {
                Toast.makeText(host, "Pobieranie MMS rozpoczęte…", Toast.LENGTH_SHORT).show();
            }
            host.updatePendingMmsButton();
        });
        LinearLayout.LayoutParams pendingLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pendingLp.setMargins(Util.dp(host, 16), Util.dp(host, 4),
                Util.dp(host, 16), Util.dp(host, 4));
        root.addView(host.pendingMmsButton, pendingLp);

        // Informacja o wynikach wyszukiwarki globalnej.
        host.searchInfo = new TextView(host);
        host.searchInfo.setTextSize(13);
        host.searchInfo.setTextColor(Ui.muted(host));
        host.searchInfo.setLineSpacing(0, 1.25f);
        host.searchInfo.setPadding(Util.dp(host, 20), Util.dp(host, 8),
                Util.dp(host, 20), Util.dp(host, 4));
        host.searchInfo.setVisibility(View.GONE);
        root.addView(host.searchInfo);

        int listSide = host.twoPane ? Util.dp(host, 6) : host.mainFilters.listSidePadding();
        // Lista rozmów: RecyclerView (v0.24.0, wcześniej ListView).
        // Bez animatora elementów — odświeżenia mają być natychmiastowe
        // jak dotąd; klik/długie przytrzymanie obsługuje adapter,
        // gest przesunięcia w bok — MainSwipe na dotyku listy.
        RecyclerView list = new RecyclerView(host);
        host.threadList = list;
        list.setLayoutManager(new LinearLayoutManager(host));
        list.setItemAnimator(null);
        list.setItemViewCacheSize(20);
        list.setPadding(listSide, 0, listSide, Util.dp(host, 92));
        list.setClipToPadding(false);
        list.setOnTouchListener(host.mainSwipe::onThreadListTouch);
        host.adapter = new MainAdapters.ThreadAdapter(host);
        list.setAdapter(host.adapter);
        root.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Lista wyników wyszukiwarki globalnej (zamiast listy rozmów).
        host.searchList = new RecyclerView(host);
        host.searchList.setLayoutManager(new LinearLayoutManager(host));
        host.searchList.setItemAnimator(null);
        host.searchList.setItemViewCacheSize(20);
        host.searchList.setPadding(listSide, 0, listSide, Util.dp(host, 92));
        host.searchList.setClipToPadding(false);
        host.searchAdapter = new MainAdapters.SearchAdapter(host);
        host.searchList.setAdapter(host.searchAdapter);
        host.searchList.setVisibility(View.GONE);
        root.addView(host.searchList, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        host.emptyView = new TextView(host);
        Ui.styleEmptyLabel(host, host.emptyView);
        host.emptyView.setVisibility(View.GONE);
        LinearLayout.LayoutParams emptyLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        emptyLp.setMargins(Util.dp(host, 16), Util.dp(host, 12),
                Util.dp(host, 16), Util.dp(host, 92));
        root.addView(host.emptyView, emptyLp);
        if (host.twoPane) {
            LinearLayout columns = new LinearLayout(host);
            columns.setOrientation(LinearLayout.HORIZONTAL);
            columns.addView(root, new LinearLayout.LayoutParams(
                    Util.dp(host, host.LIST_COLUMN_WIDTH_DP),
                    ViewGroup.LayoutParams.MATCH_PARENT));
            View divider = new View(host);
            divider.setBackgroundColor(Ui.divider(host));
            columns.addView(divider, new LinearLayout.LayoutParams(
                    Math.max(1, Util.dp(host, 1)),
                    ViewGroup.LayoutParams.MATCH_PARENT));
            host.detailBox = new LinearLayout(host);
            host.detailBox.setOrientation(LinearLayout.VERTICAL);
            host.detailBox.setPadding(Util.dp(host, 16), Util.dp(host, 16),
                    Util.dp(host, 16), Util.dp(host, 16));
            // Przewijanie: szeroki, ale niski ekran (telefon w poziomie)
            // nie może uciąć przycisków panelu.
            android.widget.ScrollView detailScroll =
                    new android.widget.ScrollView(host);
            detailScroll.setBackgroundColor(Ui.surface(host));
            detailScroll.setFillViewport(true);
            detailScroll.addView(host.detailBox,
                    new android.widget.ScrollView.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT));
            columns.addView(detailScroll, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
            frame.addView(columns);
            host.mainDetail.renderDetailPanel();
        } else {
            frame.addView(root);
        }

        // FAB: tonalny kwadrat z ostrymi rogami.
        TextView fab = Ui.circleButton(host, "✎", 58,
                Ui.primaryContainer(host), Ui.onPrimaryContainer(host), 24);
        fab.setBackground(Ui.ripple(host, Ui.primaryContainer(host), 18));
        fab.setContentDescription("Nowa wiadomość");
        Ui.applyShadow(host, fab, 6);
        fab.setOnClickListener(v -> { host.startActivity(new Intent(host, ComposeActivity.class)); Ui.transition(host); });
        FrameLayout.LayoutParams fabLp = new FrameLayout.LayoutParams(
                Util.dp(host, 58), Util.dp(host, 58),
                Gravity.BOTTOM | (host.twoPane ? Gravity.START : Gravity.END));
        if (host.twoPane) {
            fabLp.setMargins(Util.dp(host,
                    host.LIST_COLUMN_WIDTH_DP - 58 - 16), 0, 0, Util.dp(host, 16));
        } else {
            fabLp.setMargins(0, 0, Util.dp(host, 16), Util.dp(host, 16));
        }
        frame.addView(fab, fabLp);

        Ui.applySystemBars(host);
        host.setContentView(frame);
        Ui.applyWindowInsets(frame, header, root);
        // FAB nad paskiem nawigacji (edge-to-edge, Android 15).
        frame.setOnApplyWindowInsetsListener((v, insets) -> {
            int top = insets.getSystemWindowInsetTop();
            int bottom = insets.getSystemWindowInsetBottom();
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(
                        android.view.WindowInsets.Type.systemBars()
                                | android.view.WindowInsets.Type.displayCutout());
                top = bars.top;
                bottom = bars.bottom;
            }
            header.setPadding(header.getPaddingLeft(), Util.dp(host, 8) + top,
                    header.getPaddingRight(), header.getPaddingBottom());
            if (host.detailBox != null) {
                host.detailBox.setPadding(host.detailBox.getPaddingLeft(),
                        Util.dp(host, 16) + top, host.detailBox.getPaddingRight(),
                        Util.dp(host, 16) + bottom);
            }
            fabLp.bottomMargin = Util.dp(host, 16) + bottom;
            fab.setLayoutParams(fabLp);
            return insets;
        });
        frame.requestApplyInsets();
        Ui.applyFont(host, frame);
        host.updatePendingMmsButton();
    }

    // Kliknięcie rozmowy na liście (dawniej OnItemClickListener ListView).
    void onThreadClick(int position) {
        if (position < 0 || position >= host.shownThreads.size()) return;
        MainActivity.ThreadItem t = host.shownThreads.get(position);
        if (host.twoPane && t.id != host.selectedThreadId) {
            host.mainDetail.selectThread(t, -1, false, "");
        } else {
            host.mainDetail.openThread(t.id, t.address, t.title, -1, false, "");
        }
    }

    boolean onThreadLongClick(int position) {
        if (position < 0 || position >= host.shownThreads.size()) return false;
        host.mainActions.showThreadMenu(host.shownThreads.get(position));
        return true;
    }

    // Kliknięcie wyniku wyszukiwarki globalnej.
    void onSearchClick(int position) {
        if (position < 0 || position >= host.searchResults.size()) return;
        GlobalSearch.Result r = host.searchResults.get(position);
        boolean sameSelection = host.twoPane
                && r.threadId == host.selectedThreadId
                && r.msgId == host.selectedFocusMsgId;
        if (host.twoPane && !sameSelection) {
            MainActivity.ThreadItem found = null;
            for (MainActivity.ThreadItem t : host.allThreads) {
                if (t.id == r.threadId) { found = t; break; }
            }
            if (found != null) {
                host.mainDetail.selectThread(found, r.msgId, r.isMms, host.queryRaw);
            } else {
                // Rozmowa spoza wczytanej listy (np. zablokowana
                // w innym widoku): panel z danych wyniku.
                host.mainDetail.selectThreadSnapshot(r.threadId, r.address, r.title,
                        r.snippet, r.date, 0, 0, 0, r.isMms,
                        r.msgId, r.isMms, host.queryRaw);
            }
        } else {
            host.mainDetail.openThread(r.threadId, r.address, r.title,
                    r.msgId, r.isMms, host.queryRaw);
        }
    }

    boolean onSearchLongClick(int position) {
        if (position < 0 || position >= host.searchResults.size()) return false;
        long tid = host.searchResults.get(position).threadId;
        for (MainActivity.ThreadItem t : host.allThreads) {
            if (t.id == tid) {
                host.mainActions.showThreadMenu(t);
                return true;
            }
        }
        return false;
    }

    void updateStatus() {
        boolean isDefault = Util.isDefaultSmsApp(host);
        boolean noContacts = !Util.hasPerm(host, Manifest.permission.READ_CONTACTS);
        if (isDefault && !noContacts) {
            host.bannerBox.setVisibility(View.GONE);
            return;
        }
        host.bannerBox.setVisibility(View.VISIBLE);
        StringBuilder sb = new StringBuilder();
        if (!isDefault) {
            sb.append("Ta aplikacja nie jest jeszcze domyślną aplikacją SMS. "
                    + "Bez tego nie będzie odbierać i zapisywać nowych wiadomości.");
        }
        if (noContacts) {
            if (sb.length() > 0) sb.append("\n");
            sb.append("Bez dostępu do kontaktów zamiast nazw osób będą pokazywane numery telefonów.");
        }
        host.statusView.setText(sb.toString());
        // Przycisk ustawiania domyślnej tylko, gdy naprawdę nie jest domyślna.
        host.bannerBox.getChildAt(1).setVisibility(isDefault ? View.GONE : View.VISIBLE);
    }

    void requestDefaultRole() {
        Util.requestDefaultRole(host);
    }
}
