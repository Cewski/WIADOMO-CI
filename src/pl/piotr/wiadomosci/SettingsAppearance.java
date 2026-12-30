package pl.piotr.wiadomosci;

import android.graphics.Typeface;
import android.widget.ImageView;
import android.widget.Toast;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Wygląd: czcionka systemowa, gotowe motywy i paleta kolorów.
 *
 * Wydzielone z SettingsActivity bez zmiany zachowania: stan i cykl życia
 * trzyma aktywność (host), ta klasa tylko buduje/obsługuje swoją część.
 */
final class SettingsAppearance {

    private final SettingsActivity host;

    SettingsAppearance(SettingsActivity host) {
        this.host = host;
    }

    /**
     * Podgląd stylu na żywo (v0.31.0): miniatura listy i rozmowy
     * w aktualnym stylu/motywie/trybie/gęstości. Zmiana stylu,
     * motywu, trybu albo gęstości odtwarza ustawienia, więc
     * podgląd zawsze pokazuje bieżący wygląd.
     */
    void stylePreviewRow() {
        LinearLayout row = new LinearLayout(host);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setBackground(Ui.cardBg(host, Ui.surface(host), 20));
        Ui.applyShadow(host, row, Ui.cardElevationDp(host));
        row.setPadding(Util.dp(host, 14), Ui.pad(host, 10),
                Util.dp(host, 14), Ui.pad(host, 12));
        String styleName = Ui.soft(host) ? "Soft UI" : "Klasyczny";
        TextView title = new TextView(host);
        title.setText("Podgląd na żywo: " + styleName
                + (Ui.amoled(host) ? " · AMOLED" : ""));
        title.setTextSize(16);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(Ui.text(host));
        row.addView(title);
        TextView desc = new TextView(host);
        desc.setText("Tak wyglądają lista rozmów i dymki w wybranym "
                + "stylu, motywie, trybie i gęstości.");
        desc.setTextSize(13);
        desc.setTextColor(Ui.muted(host));
        desc.setPadding(0, Util.dp(host, 3), 0, Ui.pad(host, 10));
        row.addView(desc);

        // Miniatura ekranu: tło rozmowy, wiersz listy i dwa dymki.
        LinearLayout screen = new LinearLayout(host);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setBackground(Ui.cardBg(host, Ui.chatBg(host), 20));
        screen.setPadding(Util.dp(host, 12), Ui.pad(host, 10),
                Util.dp(host, 12), Ui.pad(host, 10));
        LinearLayout listRow = new LinearLayout(host);
        listRow.setOrientation(LinearLayout.HORIZONTAL);
        listRow.setGravity(Gravity.CENTER_VERTICAL);
        listRow.addView(Ui.avatar(host, "Anna", 40));
        LinearLayout texts = new LinearLayout(host);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(Util.dp(host, 10), 0, 0, 0);
        TextView name = new TextView(host);
        name.setText("Anna");
        name.setTextSize(15);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setTextColor(Ui.text(host));
        texts.addView(name);
        TextView snippet = new TextView(host);
        snippet.setText("Do zobaczenia o 18:00");
        snippet.setTextSize(13);
        snippet.setTextColor(Ui.muted(host));
        texts.addView(snippet);
        listRow.addView(texts);
        screen.addView(listRow);
        screen.addView(previewBubble("Cześć! Widziałaś nową wersję?",
                false));
        screen.addView(previewBubble("Tak, wygląda świetnie 😊", true));
        row.addView(screen);
        row.setContentDescription("Podgląd na żywo stylu " + styleName
                + ". Miniatura listy rozmów i dymków wiadomości.");
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Util.dp(host, 4);
        host.currentCategory.addView(row, lp);
        host.settingsRows.registerSearchable(row,
                "Podgląd na żywo styl wyglądu Soft UI Klasyczny");
        Ui.animateIn(row);
    }

    /** Dymek w podglądzie stylu (przychodzący/wychodzący). */
    private View previewBubble(String text, boolean outgoing) {
        TextView bubble = new TextView(host);
        bubble.setText(text);
        bubble.setTextSize(14);
        bubble.setTextColor(Ui.text(host));
        bubble.setBackground(Ui.bubbleBg(host,
                outgoing ? Ui.bubbleOut(host) : Ui.bubbleIn(host)));
        Ui.applyShadow(host, bubble, Ui.elevationDp(host));
        bubble.setPadding(Util.dp(host, 12), Ui.pad(host, 8),
                Util.dp(host, 12), Ui.pad(host, 8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = outgoing ? Gravity.END : Gravity.START;
        lp.topMargin = Ui.pad(host, 8);
        bubble.setLayoutParams(lp);
        return bubble;
    }

    /** Grubość czcionki — automatyczna, z ustawień systemu (bez suwaka). */
    void fontWeightRow() {
        int adj = Ui.systemWeightAdjustment(host);
        String desc = "Aplikacja zawsze używa czcionki ustawionej w systemie "
                + "telefonu — nie ma osobnego wyboru czcionki. Wielkość "
                + "czcionki, grubość i rozmiary elementów dopasowują się "
                + "automatycznie do ustawień systemu, wielkości ekranu "
                + "i rozdzielczości (np. „Pogrubiony tekst” w Ustawieniach "
                + "systemu). "
                + (adj > 0 ? "System zgłasza pogrubienie +" + adj + "."
                        : "System nie zgłasza pogrubienia.");
        LinearLayout row = host.settingsRows.rowBase("Czcionka: systemowa", desc);
        TextView preview = new TextView(host);
        preview.setText("Aa ąęść 123");
        preview.setTextSize(16);
        preview.setTextColor(Ui.text(host));
        preview.setTypeface(Ui.font(host, false));
        preview.setPadding(Util.dp(host, 10), 0, 0, 0);
        row.addView(preview);
    }

    /**
     * Gotowe motywy jako rozwijana lista (v0.14.3): zwinięta pokazuje
     * aktywny motyw z próbkami kolorów, rozwinięta wszystkie motywy
     * z podglądem i zaznaczeniem wyboru oraz „Własny kolor”.
     * Wybór zwija listę i odświeża ekran w nowym motywie.
     */
    void themePresetRow() {
        LinearLayout row = new LinearLayout(host);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setBackground(Ui.cardBg(host, Ui.surface(host), 20));
        Ui.applyShadow(host, row, Ui.cardElevationDp(host));
        row.setPadding(Util.dp(host, 14), Util.dp(host, 10),
                Util.dp(host, 14), Util.dp(host, 10));
        final int current = Prefs.themePreset(host);
        final boolean expanded = Prefs.getBool(host, "motywy_rozwiniete", false);

        LinearLayout headerRow = new LinearLayout(host);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);
        headerRow.setMinimumHeight(Util.dp(host, 52));
        LinearLayout texts = new LinearLayout(host);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(host);
        title.setText("Gotowy motyw");
        title.setTextSize(16);
        title.setTextColor(Ui.text(host));
        texts.addView(title);
        TextView summary = new TextView(host);
        summary.setText(Palette.isTheme(current)
                ? "Aktywny: " + Palette.THEME_NAMES[current] + ". "
                        + Palette.THEME_DESCRIPTIONS[current] + "."
                : "Aktywny: Własny kolor ("
                        + Ui.COLOR_NAMES[Prefs.colorIndex(host)] + ").");
        summary.setTextSize(13);
        summary.setTextColor(Ui.muted(host));
        summary.setLineSpacing(0, 1.25f);
        summary.setPadding(0, Util.dp(host, 3), 0, 0);
        texts.addView(summary);
        headerRow.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        headerRow.addView(themeSwatchStrip(Palette.isTheme(current)
                ? Ui.themeSwatches(host, current)
                : new int[]{Ui.swatch(host, Prefs.colorIndex(host)),
                        Ui.primaryContainer(host), Ui.bubbleOut(host),
                        Ui.bg(host)}));
        final TextView arrow = new TextView(host);
        arrow.setText(expanded ? "▾" : "▸");
        arrow.setTextSize(20);
        arrow.setTextColor(Ui.accentText(host));
        arrow.setGravity(Gravity.CENTER);
        arrow.setMinWidth(Util.dp(host, 36));
        arrow.setMinHeight(Util.dp(host, 36));
        headerRow.addView(arrow);
        row.addView(headerRow);

        final LinearLayout list = new LinearLayout(host);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setVisibility(expanded ? View.VISIBLE : View.GONE);
        TextView hint = new TextView(host);
        hint.setText("Motyw zmienia akcent, pasek górny, tła i dymki "
                + "w trybie jasnym i ciemnym.");
        hint.setTextSize(13);
        hint.setTextColor(Ui.muted(host));
        hint.setPadding(0, Util.dp(host, 4), 0, 0);
        list.addView(hint);
        for (int i = 0; i < Palette.THEME_NAMES.length; i++) {
            list.addView(themeChoiceRow(i, i == current));
        }
        list.addView(themeChoiceRow(Palette.CUSTOM_THEME,
                !Palette.isTheme(current)));
        row.addView(list);

        headerRow.setContentDescription("Gotowy motyw, aktywny: "
                + (Palette.isTheme(current)
                        ? Palette.THEME_NAMES[current] : "Własny kolor")
                + ". Lista " + (expanded ? "rozwinięta" : "zwinięta")
                + ". Kliknij, aby " + (expanded ? "zwinąć" : "rozwinąć")
                + " listę motywów.");
        headerRow.setClickable(true);
        headerRow.setFocusable(true);
        headerRow.setOnClickListener(v -> {
            boolean now = list.getVisibility() != View.VISIBLE;
            list.setVisibility(now ? View.VISIBLE : View.GONE);
            arrow.setText(now ? "▾" : "▸");
            Prefs.putBool(host, "motywy_rozwiniete", now);
            headerRow.setContentDescription("Gotowy motyw, aktywny: "
                    + (Palette.isTheme(current)
                            ? Palette.THEME_NAMES[current] : "Własny kolor")
                    + ". Lista " + (now ? "rozwinięta" : "zwinięta")
                    + ". Kliknij, aby " + (now ? "zwinąć" : "rozwinąć")
                    + " listę motywów.");
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Util.dp(host, 4);
        host.currentCategory.addView(row, lp);
        host.settingsRows.registerSearchable(row, "Gotowy motyw motywy kolory");
    }

    /** Pasek kwadratowych próbek kolorów motywu. */
    View themeSwatchStrip(int[] swatches) {
        LinearLayout samples = new LinearLayout(host);
        samples.setOrientation(LinearLayout.HORIZONTAL);
        for (int color : swatches) {
            View sample = new View(host);
            android.graphics.drawable.GradientDrawable bg =
                    new android.graphics.drawable.GradientDrawable();
            bg.setColor(color);
            bg.setCornerRadius(Ui.soft(host) ? Util.dp(host, 6) : 0);
            bg.setStroke(Math.max(1, Util.dp(host, 1)), Ui.outline(host));
            sample.setBackground(bg);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    Util.dp(host, 20), Util.dp(host, 20));
            slp.rightMargin = Util.dp(host, 3);
            samples.addView(sample, slp);
        }
        return samples;
    }

    /** Wiersz jednego motywu: próbki kolorów, nazwa, opis i znacznik wyboru. */
    View themeChoiceRow(final int theme, boolean selected) {
        boolean custom = !Palette.isTheme(theme);
        String name = custom ? "Własny kolor" : Palette.THEME_NAMES[theme];
        String desc = custom
                ? "Sam kolor z palety poniżej: "
                        + Ui.COLOR_NAMES[Prefs.colorIndex(host)]
                : Palette.THEME_DESCRIPTIONS[theme];
        LinearLayout item = new LinearLayout(host);
        item.setOrientation(LinearLayout.HORIZONTAL);
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setMinimumHeight(Util.dp(host, 56));
        item.setPadding(Util.dp(host, 12), Util.dp(host, 8),
                Util.dp(host, 12), Util.dp(host, 8));
        item.setBackground(selected
                ? Ui.cardRipple(host, Ui.primaryContainer(host), 16)
                : Ui.cardRipple(host, Ui.surfaceVariant(host), 16));
        // Podgląd: akcent, pasek górny, dymek własny, tło.
        int[] swatches = custom
                ? new int[]{Ui.swatch(host, Prefs.colorIndex(host)),
                        Ui.primaryContainer(host), Ui.bubbleOut(host), Ui.bg(host)}
                : Ui.themeSwatches(host, theme);
        item.addView(themeSwatchStrip(swatches));
        LinearLayout texts = new LinearLayout(host);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(Util.dp(host, 10), 0, Util.dp(host, 8), 0);
        TextView t = new TextView(host);
        t.setText(name);
        t.setTextSize(15.5f);
        t.setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        t.setTextColor(selected ? Ui.onPrimaryContainer(host) : Ui.text(host));
        texts.addView(t);
        TextView d = new TextView(host);
        d.setText(desc);
        d.setTextSize(13);
        d.setLineSpacing(0, 1.2f);
        d.setPadding(0, Util.dp(host, 2), 0, 0);
        d.setTextColor(selected ? Ui.onPrimaryContainer(host) : Ui.muted(host));
        texts.addView(d);
        item.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView check = new TextView(host);
        check.setText(selected ? "✓" : "");
        check.setTextSize(20);
        check.setTypeface(Typeface.DEFAULT_BOLD);
        check.setTextColor(Ui.onPrimaryContainer(host));
        check.setGravity(Gravity.CENTER);
        check.setMinWidth(Util.dp(host, 36));
        check.setMinHeight(Util.dp(host, 36));
        item.addView(check);
        item.setContentDescription("Motyw " + name + ". " + desc
                + (selected ? ". Wybrany." : ". Kliknij, aby wybrać."));
        item.setClickable(true);
        item.setFocusable(true);
        item.setOnClickListener(v -> {
            Prefs.putInt(host, Prefs.THEME_PRESET, theme);
            Prefs.putBool(host, "motywy_rozwiniete", false);
            host.recreate();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Util.dp(host, 4);
        item.setLayoutParams(lp);
        return item;
    }

    /** Wybór koloru aplikacji — paleta kwadratowych próbek. */
    void colorPaletteRow() {
        LinearLayout row = new LinearLayout(host);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setBackground(Ui.cardBg(host, Ui.surface(host), 20));
        Ui.applyShadow(host, row, Ui.cardElevationDp(host));
        row.setPadding(Util.dp(host, 14), Util.dp(host, 10),
                Util.dp(host, 14), Util.dp(host, 10));
        TextView title = new TextView(host);
        title.setText("Własny kolor");
        title.setTextSize(16);
        title.setTextColor(Ui.text(host));
        row.addView(title);
        TextView summary = new TextView(host);
        boolean customActive = !Palette.isTheme(Prefs.themePreset(host));
        summary.setText(customActive
                ? "Aktywny: kolor pasków, przycisków i dymków Twoich wiadomości: "
                        + Ui.COLOR_NAMES[Prefs.colorIndex(host)] + "."
                : "Wybranie koloru przełączy wygląd z gotowego motywu na "
                        + "własny kolor: "
                        + Ui.COLOR_NAMES[Prefs.colorIndex(host)] + ".");
        summary.setTextSize(13);
        summary.setTextColor(Ui.muted(host));
        summary.setLineSpacing(0, 1.25f);
        summary.setPadding(0, Util.dp(host, 3), 0, Util.dp(host, 4));
        row.addView(summary);
        int selected = customActive ? Prefs.colorIndex(host) : -1;
        LinearLayout gridRow = null;
        for (int i = 0; i < Ui.COLOR_NAMES.length; i++) {
            if (i % 5 == 0) {
                gridRow = new LinearLayout(host);
                gridRow.setOrientation(LinearLayout.HORIZONTAL);
                row.addView(gridRow);
            }
            final int idx = i;
            TextView sw = new TextView(host);
            sw.setText(i == selected ? "✓" : "");
            sw.setTextColor(Palette.onAccent(Ui.swatch(host, i)));
            sw.setTextSize(20);
            sw.setTypeface(Typeface.DEFAULT_BOLD);
            sw.setGravity(Gravity.CENTER);
            android.graphics.drawable.GradientDrawable bg =
                    new android.graphics.drawable.GradientDrawable();
            bg.setColor(Ui.swatch(host, i));
            bg.setCornerRadius(Ui.soft(host) ? Util.dp(host, 14) : 0);
            if (i == selected) {
                bg.setStroke(Util.dp(host, 3), Ui.text(host));
            }
            sw.setBackground(bg);
            sw.setContentDescription("Kolor " + Ui.COLOR_NAMES[i]
                    + (i == selected ? ", wybrany" : ""));
            sw.setClickable(true);
            sw.setFocusable(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    Util.dp(host, 48), Util.dp(host, 48));
            lp.setMargins(0, Util.dp(host, 3), Util.dp(host, 6), Util.dp(host, 3));
            sw.setLayoutParams(lp);
            sw.setOnClickListener(v -> {
                Prefs.putInt(host, Prefs.GREEN, idx);
                Prefs.putInt(host, Prefs.THEME_PRESET, Palette.CUSTOM_THEME);
                host.recreate();
            });
            gridRow.addView(sw);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Util.dp(host, 4);
        host.currentCategory.addView(row, lp);
        host.settingsRows.registerSearchable(row, "Własny kolor paleta kolorów");
    }

    /** Wybór ikony aplikacji: niebieska (1) albo bursztynowa (4). */
    void appIconRow() {
        LinearLayout row = new LinearLayout(host);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setBackground(Ui.cardBg(host, Ui.surface(host), 20));
        Ui.applyShadow(host, row, Ui.cardElevationDp(host));
        row.setPadding(Util.dp(host, 14), Util.dp(host, 10),
                Util.dp(host, 14), Util.dp(host, 12));
        TextView title = new TextView(host);
        title.setText("Ikona aplikacji");
        title.setTextSize(16);
        title.setTextColor(Ui.text(host));
        row.addView(title);
        TextView summary = new TextView(host);
        summary.setText("Niebieska albo bursztynowa ikona na ekranie głównym. "
                + "Po zmianie ikona na pulpicie może zniknąć — dodaj ją "
                + "ponownie z listy aplikacji. Skróty długiego przytrzymania "
                + "zostają.");
        summary.setTextSize(13);
        summary.setTextColor(Ui.muted(host));
        summary.setLineSpacing(0, 1.25f);
        summary.setPadding(0, Util.dp(host, 3), 0, Util.dp(host, 8));
        row.addView(summary);
        LinearLayout choices = new LinearLayout(host);
        choices.setOrientation(LinearLayout.HORIZONTAL);
        int current = AppIcon.current(host);
        choices.addView(iconChoice(AppIcon.BLUE, R.drawable.ic_launcher_blue,
                "Niebieska", current == AppIcon.BLUE));
        choices.addView(iconChoice(AppIcon.AMBER, R.drawable.ic_launcher_amber,
                "Bursztynowa", current == AppIcon.AMBER));
        row.addView(choices);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Util.dp(host, 4);
        host.currentCategory.addView(row, lp);
        host.settingsRows.registerSearchable(row,
                "Ikona aplikacji niebieska bursztynowa launcher");
    }

    private View iconChoice(final int icon, int drawableRes,
                            String label, boolean selected) {
        LinearLayout item = new LinearLayout(host);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER);
        item.setMinimumHeight(Util.dp(host, 88));
        item.setPadding(Util.dp(host, 14), Util.dp(host, 8),
                Util.dp(host, 14), Util.dp(host, 8));
        item.setBackground(selected
                ? Ui.cardRipple(host, Ui.primaryContainer(host), 16)
                : Ui.cardRipple(host, Ui.surfaceVariant(host), 16));
        ImageView image = new ImageView(host);
        image.setImageResource(drawableRes);
        item.addView(image, new LinearLayout.LayoutParams(
                Util.dp(host, 52), Util.dp(host, 52)));
        TextView name = new TextView(host);
        name.setText((selected ? "✓ " : "") + label);
        name.setTextSize(14);
        name.setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        name.setTextColor(selected ? Ui.onPrimaryContainer(host) : Ui.text(host));
        name.setGravity(Gravity.CENTER);
        name.setPadding(0, Util.dp(host, 4), 0, 0);
        item.addView(name);
        item.setContentDescription("Ikona aplikacji " + label
                + (selected ? ", wybrana" : ". Kliknij, aby wybrać."));
        item.setClickable(true);
        item.setFocusable(true);
        item.setOnClickListener(v -> {
            if (AppIcon.current(host) == icon) return;
            Ui.dialog(host)
                    .setTitle("Zmienić ikonę na " + label.toLowerCase() + "?")
                    .setMessage("Ikona na ekranie głównym może zniknąć "
                            + "i trzeba będzie dodać ją ponownie z listy "
                            + "aplikacji. Dane i ustawienia zostają.")
                    .setPositiveButton("Zmień ikonę", (d, w) -> {
                        boolean ok = AppIcon.select(host, icon);
                        Toast.makeText(host, ok
                                        ? "Ikona zmieniona na " + label.toLowerCase() + "."
                                        : "Nie udało się zmienić ikony.",
                                Toast.LENGTH_LONG).show();
                        host.recreate();
                    })
                    .setNegativeButton("Anuluj", null)
                    .show();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.rightMargin = Util.dp(host, 8);
        item.setLayoutParams(lp);
        return item;
    }
}
