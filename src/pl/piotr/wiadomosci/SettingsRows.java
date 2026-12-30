package pl.piotr.wiadomosci;

import android.graphics.Typeface;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Wiersze ustawień (przełączniki, wybory, akcje, informacje) oraz wyszukiwarka ustawień.
 *
 * Wydzielone z SettingsActivity bez zmiany zachowania: stan i cykl życia
 * trzyma aktywność (host), ta klasa tylko buduje/obsługuje swoją część.
 */
final class SettingsRows {

    private final SettingsActivity host;

    SettingsRows(SettingsActivity host) {
        this.host = host;
    }

    /** Przełącznik Material w kolorach aplikacji. */
    void tintSwitch(Switch sw) {
        Ui.tintSwitch(host, sw);
    }

    LinearLayout rowBase(String title, String summary) {
        LinearLayout row = new LinearLayout(host);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Ui.cardRipple(host, Ui.surface(host), 20));
        Ui.applyShadow(host, row, Ui.cardElevationDp(host));
        // Gęstość interfejsu (v0.31.0): zwarty = mniejsze odstępy,
        // cel dotykowy nadal min. 48 dp.
        row.setMinimumHeight(Math.max(Util.dp(host, 48), Ui.pad(host, 56)));
        row.setPadding(Util.dp(host, 14), Ui.pad(host, 10),
                Util.dp(host, 14), Ui.pad(host, 10));
        LinearLayout texts = new LinearLayout(host);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(host);
        t.setText(title);
        t.setSingleLine(false);
        t.setEllipsize(null);
        t.setTextSize(16);
        t.setTextColor(Ui.text(host));
        texts.addView(t);
        if (summary != null && !summary.isEmpty()) {
            TextView s = new TextView(host);
            s.setText(summary);
            s.setSingleLine(false);
            s.setEllipsize(null);
            s.setTextSize(13);
            s.setTextColor(Ui.muted(host));
            s.setLineSpacing(0, 1.25f);
            s.setPadding(0, Util.dp(host, 3), 0, 0);
            texts.addView(s);
        }
        LinearLayout.LayoutParams textsLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textsLp.rightMargin = Util.dp(host, 8);
        row.addView(texts, textsLp);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Util.dp(host, 4);
        (host.currentCategory != null ? host.currentCategory : host.content).addView(row, lp);
        registerSearchable(row, title + " " + (summary == null ? "" : summary));
        return row;
    }

    /** Rejestruje wiersz opcji do wyszukiwarki ustawień. */
    void registerSearchable(View row, String text) {
        host.searchableRows.add(row);
        host.searchableTexts.add(text);
        host.searchableBodies.add(host.currentCategory);
    }

    /** Mały nagłówek sekcji wewnątrz kategorii (v0.18.0). */
    void sectionHeader(String label) {
        TextView t = new TextView(host);
        t.setText(label);
        Ui.styleSectionLabel(host, t);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        (host.currentCategory != null ? host.currentCategory : host.content).addView(t, lp);
        host.sectionHeaders.add(t);
    }

    /** Pole „Szukaj w ustawieniach” na górze ekranu (v0.18.0). */
    void buildSearchField() {
        EditText field = new EditText(host);
        field.setHint(R.string.hint_search_settings);
        field.setSingleLine(true);
        field.setTextSize(16);
        field.setTextColor(Ui.text(host));
        field.setHintTextColor(Ui.muted(host));
        field.setBackground(Ui.fieldBg(host));
        field.setPadding(Util.dp(host, 16), Util.dp(host, 12),
                Util.dp(host, 16), Util.dp(host, 12));
        field.setMinHeight(Util.dp(host, 52));
        field.setContentDescription(host.getString(R.string.hint_search_settings));
        field.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        if (!host.searchQuery.isEmpty()) {
            field.setText(host.searchQuery);
            field.setSelection(host.searchQuery.length());
        }
        field.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence cs, int a,
                    int b, int c) {}
            @Override public void onTextChanged(CharSequence cs, int a,
                    int b, int c) {}
            @Override public void afterTextChanged(android.text.Editable e) {
                host.searchQuery = e == null ? "" : e.toString();
                applySettingsFilter(host.searchQuery);
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Util.dp(host, 4);
        lp.bottomMargin = Util.dp(host, 4);
        host.content.addView(field, lp);
    }

    /**
     * Filtr wyszukiwarki: pokazuje tylko pasujące opcje i ich
     * kategorie (rozwinięte). Puste zapytanie przywraca zapisany
     * stan zwinięcia kategorii. Żadna opcja nie znika na stałe.
     */
    void applySettingsFilter(String query) {
        boolean searching = query != null && !query.trim().isEmpty();
        if (host.toolsRow != null) {
            host.toolsRow.setVisibility(searching ? View.GONE : View.VISIBLE);
        }
        for (View h : host.sectionHeaders) {
            h.setVisibility(searching ? View.GONE : View.VISIBLE);
        }
        boolean anyVisible = false;
        for (int ci = 0; ci < host.categoryBodies.size(); ci++) {
            LinearLayout body = host.categoryBodies.get(ci);
            boolean categoryMatches = searching
                    && SettingsSearchLogic.matches(query, host.categoryTitles.get(ci));
            boolean bodyHasVisible = false;
            for (int ri = 0; ri < host.searchableRows.size(); ri++) {
                if (host.searchableBodies.get(ri) != body) continue;
                boolean show = !searching || categoryMatches
                        || SettingsSearchLogic.matches(query,
                                host.searchableTexts.get(ri));
                host.searchableRows.get(ri).setVisibility(
                        show ? View.VISIBLE : View.GONE);
                if (show) bodyHasVisible = true;
            }
            if (searching) {
                host.categoryHeaders.get(ci).setVisibility(
                        bodyHasVisible ? View.VISIBLE : View.GONE);
                body.setVisibility(bodyHasVisible ? View.VISIBLE : View.GONE);
                host.categoryArrows.get(ci).setText("▾");
                if (bodyHasVisible) anyVisible = true;
            } else {
                boolean expanded = Prefs.getBool(host,
                        "kategoria_" + host.categoryKeys.get(ci), ci < 2);
                host.categoryHeaders.get(ci).setVisibility(View.VISIBLE);
                body.setVisibility(expanded ? View.VISIBLE : View.GONE);
                host.categoryArrows.get(ci).setText(expanded ? "▾" : "▸");
            }
        }
        if (host.noResultsView != null) {
            host.noResultsView.setVisibility(searching && !anyVisible
                    ? View.VISIBLE : View.GONE);
        }
    }

    /**
     * Podgląd linków (v0.18.0): wybór mały (domyślny) / duży /
     * wyłączony. Zasady prywatności bez zmian: pobieranie tylko po
     * zgodzie (LINK_PREVIEW), domyślnie wyłączone, a przy pierwszym
     * linku aplikacja pyta o zgodę. Wybranie rozmiaru w ustawieniach
     * jest świadomą zgodą; „Wyłączony” cofa zgodę.
     */
    void linkPreviewRow() {
        final String[] options = {"Mały", "Duży", "Wyłączony"};
        int current = Prefs.linkPreviewDecided(host)
                && !Prefs.getBool(host, Prefs.LINK_PREVIEW, false)
                ? Prefs.LINK_PREVIEW_OFF : Prefs.linkPreviewSize(host);
        LinearLayout row = rowBase("Automatyczny podgląd linków",
                "W rozmowie pod linkiem pokaże się karta z tytułem i domeną "
                        + "(mała, domyślna) albo z opisem i dużym obrazem "
                        + "(duża). Aplikacja łączy się wtedy ze stroną "
                        + "z linku, co ujawnia tej stronie Twój adres IP "
                        + "i fakt otwarcia rozmowy. Domyślnie wyłączone; "
                        + "przy pierwszym linku aplikacja zapyta o zgodę. "
                        + "Wyłączony: linki nadal są klikalne, ale nic "
                        + "nie jest pobierane.");
        TextView value = new TextView(host);
        value.setText(options[current]);
        value.setTextSize(14);
        value.setTypeface(Typeface.DEFAULT_BOLD);
        value.setTextColor(Ui.accentText(host));
        value.setGravity(Gravity.END);
        value.setPadding(Util.dp(host, 10), 0, 0, 0);
        row.addView(value);
        row.addView(chevron());
        row.setOnClickListener(v -> Ui.dialog(host)
                .setTitle("Automatyczny podgląd linków")
                .setSingleChoiceItems(options, current, (dialog, which) -> {
                    Prefs.putInt(host, Prefs.LINK_PREVIEW_SIZE, which);
                    Prefs.putBool(host, Prefs.LINK_PREVIEW,
                            which != Prefs.LINK_PREVIEW_OFF);
                    dialog.dismiss();
                    value.setText(options[which]);
                })
                .setNegativeButton("Anuluj", null)
                .show());
    }

    /** Główny przełącznik „Podgląd wszystkich treści” z synchronizacją szczegółów. */
    void previewAllRow() {
        LinearLayout row = rowBase("Podgląd wszystkich treści",
                "Jeden przełącznik dla wszystkich podglądów: ostatnia wiadomość "
                        + "na liście rozmów oraz treść powiadomień, także na ekranie "
                        + "blokady. Wyłączone: na liście zobaczysz „🔒 Wiadomość ukryta”, "
                        + "a powiadomienie pokaże tylko „Nowa wiadomość”. "
                        + "Przełączenie ustawia też szczegółowe opcje podglądu poniżej.");
        Switch sw = new Switch(host);
        tintSwitch(sw);
        sw.setContentDescription("Podgląd wszystkich treści");
        sw.setChecked(Prefs.previewAll(host));
        sw.setOnCheckedChangeListener((button, checked) -> {
            Prefs.setPreviewAll(host, checked);
            host.recreate();
        });
        row.setOnClickListener(v -> sw.setChecked(!sw.isChecked()));
        row.addView(sw);
    }

    void switchRow(String title, String summary, String key, boolean def) {
        switchRow(title, summary, key, def, null);
    }

    /** Blokuje rekurencję przełącznika blokady przy re-autoryzacji. */
    boolean lockToggleGuard = false;

    void switchRow(String title, String summary, String key, boolean def,
                           Runnable afterChange) {
        LinearLayout row = rowBase(title, summary);
        Switch sw = new Switch(host);
        tintSwitch(sw);
        sw.setContentDescription(title);
        sw.setChecked(Prefs.getBool(host, key, def));
        sw.setOnCheckedChangeListener((button, checked) -> {
            if (Prefs.APP_LOCK.equals(key) && lockToggleGuard) return;
            if (Prefs.APP_LOCK.equals(key) && checked && !AppLock.deviceSecure(host)) {
                lockToggleGuard = true;
                button.setChecked(false);
                lockToggleGuard = false;
                Toast.makeText(host,
                        "Najpierw ustaw blokadę ekranu (PIN, wzór lub odcisk palca) "
                                + "w ustawieniach telefonu.",
                        Toast.LENGTH_LONG).show();
                return;
            }
            if (Prefs.APP_LOCK.equals(key) && !checked
                    && Prefs.getBool(host, Prefs.APP_LOCK, false)) {
                // Wyłączenie blokady wymaga ponownej autoryzacji (S8):
                // sama odblokowana sesja nie wystarcza.
                lockToggleGuard = true;
                button.setChecked(true);
                lockToggleGuard = false;
                AppLock.reauthenticate(host, "Wyłącz blokadę aplikacji",
                        () -> {
                            Prefs.putBool(host, Prefs.APP_LOCK, false);
                            AppLock.applyFlagSecure(host);
                            lockToggleGuard = true;
                            sw.setChecked(false);
                            lockToggleGuard = false;
                            Toast.makeText(host, "Blokada aplikacji wyłączona.",
                                    Toast.LENGTH_SHORT).show();
                            if (afterChange != null) afterChange.run();
                        });
                return;
            }
            Prefs.putBool(host, key, checked);
            if (Prefs.APP_LOCK.equals(key) && checked) {
                AppLock.markUnlocked();
                AppLock.applyFlagSecure(host);
            }
            if (afterChange != null) afterChange.run();
        });
        row.setOnClickListener(v -> sw.setChecked(!sw.isChecked()));
        row.addView(sw);
    }

    void choiceRow(String title, String summary, String key, int def,
                           String[] options, boolean recreateAfter) {
        LinearLayout row = rowBase(title, summary);
        TextView value = new TextView(host);
        value.setText(options[clamp(Prefs.getInt(host, key, def), options.length)]);
        value.setTextSize(14);
        value.setTypeface(Typeface.DEFAULT_BOLD);
        value.setTextColor(Ui.accentText(host));
        value.setGravity(Gravity.END);
        value.setPadding(Util.dp(host, 10), 0, 0, 0);
        row.addView(value);
        row.addView(chevron());
        row.setOnClickListener(v -> Ui.dialog(host)
                .setTitle(title)
                .setSingleChoiceItems(options, clamp(Prefs.getInt(host, key, def), options.length),
                        (dialog, which) -> {
                            Prefs.putInt(host, key, which);
                            dialog.dismiss();
                            if (recreateAfter) host.recreate();
                            else value.setText(options[which]);
                        })
                .setNegativeButton("Anuluj", null)
                .show());
    }

    /**
     * Wiersz wyboru, w którym etykiety nie odpowiadają wartościom
     * 0..n-1 (np. styl wyglądu: Klasyczny=0, Soft UI=2 po usunięciu
     * dawnego stylu 1). Zapisana wartość spoza listy pokazuje
     * pierwszą opcję (Klasyczny) i dopiero wybór użytkownika ją
     * nadpisuje.
     */
    void choiceRowValues(String title, String summary, String key, int def,
                         String[] options, int[] values,
                         boolean recreateAfter) {
        LinearLayout row = rowBase(title, summary);
        TextView value = new TextView(host);
        value.setText(options[selectedIndex(key, def, values)]);
        value.setTextSize(14);
        value.setTypeface(Typeface.DEFAULT_BOLD);
        value.setTextColor(Ui.accentText(host));
        value.setGravity(Gravity.END);
        value.setPadding(Util.dp(host, 10), 0, 0, 0);
        row.addView(value);
        row.addView(chevron());
        row.setOnClickListener(v -> Ui.dialog(host)
                .setTitle(title)
                .setSingleChoiceItems(options,
                        selectedIndex(key, def, values),
                        (dialog, which) -> {
                            Prefs.putInt(host, key, values[which]);
                            dialog.dismiss();
                            if (recreateAfter) host.recreate();
                            else value.setText(options[which]);
                        })
                .setNegativeButton("Anuluj", null)
                .show());
    }

    private int selectedIndex(String key, int def, int[] values) {
        int current = Prefs.getInt(host, key, def);
        for (int i = 0; i < values.length; i++) {
            if (values[i] == current) return i;
        }
        return 0;
    }

    /** Strzałka „›” wierszy wyboru i akcji (ten sam rozmiar/kolor). */
    TextView chevron() {
        TextView arrow = new TextView(host);
        arrow.setText("›");
        arrow.setTextSize(20);
        arrow.setTextColor(Ui.muted(host));
        arrow.setGravity(Gravity.CENTER);
        arrow.setPadding(Util.dp(host, 4), 0, 0, 0);
        return arrow;
    }

    void actionRow(String title, String summary, View.OnClickListener listener) {
        LinearLayout row = rowBase(title, summary);
        row.addView(chevron());
        row.setOnClickListener(listener);
    }

    TextView infoRow(String title, String summary) {
        LinearLayout row = rowBase(title, summary);
        // Zwracamy TextView podsumowania, żeby dało się je aktualizować.
        LinearLayout texts = (LinearLayout) row.getChildAt(0);
        return (TextView) texts.getChildAt(1);
    }

    int clamp(int v, int size) {
        return (v < 0 || v >= size) ? 0 : v;
    }
}
