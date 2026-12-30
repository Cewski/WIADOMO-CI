package pl.piotr.wiadomosci;

import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Typeface;
import android.text.InputType;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * Edytory i podsumowania opcji: tło rozmowy, DND, SIM, szablony, podpis, spam, autoresponder, własny numer.
 *
 * Wydzielone z SettingsActivity bez zmiany zachowania: stan i cykl życia
 * trzyma aktywność (host), ta klasa tylko buduje/obsługuje swoją część.
 */
final class SettingsEditors {

    private final SettingsActivity host;

    SettingsEditors(SettingsActivity host) {
        this.host = host;
    }

    /** Wybór zdjęcia tła rozmowy (SAF, bez uprawnienia do galerii). */
    void pickChatBgPhoto() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("image/*");
        try {
            host.startActivityForResult(i, host.REQ_BG_PHOTO);
        } catch (Exception e) {
            Toast.makeText(host, "Nie udało się otworzyć wyboru zdjęcia.",
                    Toast.LENGTH_LONG).show();
        }
    }

    /** Suwak przyciemnienia zdjęcia tła (0–80%). */
    void dimSliderRow() {
        LinearLayout row = new LinearLayout(host);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setBackground(Ui.ripple(host, Ui.surface(host), 20));
        row.setElevation(Util.dp(host, 1));
        row.setPadding(Util.dp(host, 12), Util.dp(host, 9),
                Util.dp(host, 12), Util.dp(host, 9));
        int current = Prefs.getInt(host, Prefs.CHAT_BG_DIM, 55);
        TextView title = new TextView(host);
        title.setText("Przyciemnienie zdjęcia tła: " + current + "%");
        title.setTextSize(15.5f);
        title.setTextColor(Ui.text(host));
        row.addView(title);
        TextView summary = new TextView(host);
        summary.setText("Zdjęcie jest przykrywane kolorem tła rozmowy — "
                + "wyższa wartość = spokojniejsze zdjęcie i lepsza "
                + "czytelność dymków (w ciemnym trybie przyciemnia, "
                + "w jasnym rozjaśnia).");
        summary.setTextSize(13);
        summary.setTextColor(Ui.muted(host));
        summary.setPadding(0, Util.dp(host, 2), 0, Util.dp(host, 4));
        row.addView(summary);
        SeekBar seek = new SeekBar(host);
        seek.setMax(80);
        seek.setProgress(Math.max(0, Math.min(80, current)));
        seek.setMinHeight(Util.dp(host, 48));
        Ui.squareSeekBar(host, seek);
        seek.setContentDescription("Przyciemnienie zdjęcia tła w procentach");
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value,
                                                    boolean fromUser) {
                title.setText("Przyciemnienie zdjęcia tła: " + value + "%");
                if (fromUser) Prefs.putInt(host,
                        Prefs.CHAT_BG_DIM, value);
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        row.addView(seek);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Util.dp(host, 4);
        (host.currentCategory != null ? host.currentCategory : host.content).addView(row, lp);
        host.settingsRows.registerSearchable(row, "Przyciemnienie zdjęcia tła rozmowy");
    }

    /** Godzina początku/końca trybu „nie przeszkadzać” (dialog systemowy). */
    void dndTimeRow(String title, final String key, int def) {
        int value = Prefs.getInt(host, key, def);
        host.settingsRows.actionRow(title, "Obecnie: " + DndLogic.format(value)
                        + ". Dotknij, aby zmienić godzinę.",
                v -> {
                    int cur = DndLogic.normalize(Prefs.getInt(host, key, def));
                    new android.app.TimePickerDialog(host,
                            (view, hour, minute) -> {
                                Prefs.putInt(host, key, hour * 60 + minute);
                                host.recreate();
                            }, cur / 60, cur % 60, true).show();
                });
    }

    String simSummary() {
        int subId = Prefs.simSubscriptionId(host);
        if (subId < 0) return host.getString(R.string.sim_summary_system);
        for (Util.SimOption o : Util.availableSubscriptions(host)) {
            if (o.subscriptionId == subId) {
                return host.getString(R.string.sim_summary_card, o.label);
            }
        }
        return host.getString(R.string.sim_summary_unknown);
    }

    /**
     * Ekran wyboru karty SIM w Compose (SimPickerActivity, v0.30.0):
     * tam jest wyjaśnienie uprawnienia READ_PHONE_STATE, prośba
     * runtime i lista kart. Po powrocie ustawienia odtwarzają się,
     * żeby podsumowanie wiersza pokazało nowy wybór.
     */
    void showSimPicker() {
        host.startActivityForResult(
                new Intent(host, SimPickerActivity.class),
                SettingsActivity.REQ_SIM);
    }

    String templatesSummary() {
        java.util.List<String> templates = Prefs.quickTemplates(host);
        if (templates.isEmpty()) return "brak szablonów";
        StringBuilder sb = new StringBuilder();
        for (String t : templates) {
            if (sb.length() > 0) sb.append(", ");
            sb.append("„").append(t).append("”");
        }
        return sb.toString();
    }

    /** Edytor szybkich szablonów: lista z edycją, usuwaniem i dodawaniem. */
    void showTemplatesEditor() {
        java.util.List<String> templates = Prefs.quickTemplates(host);
        LinearLayout list = new LinearLayout(host);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(Util.dp(host, 10), Util.dp(host, 6),
                Util.dp(host, 10), Util.dp(host, 8));
        AlertDialog[] holder = new AlertDialog[1];
        if (templates.isEmpty()) {
            TextView empty = new TextView(host);
            empty.setText("Brak szablonów. Dodaj pierwszy przyciskiem poniżej.");
            empty.setTextColor(Ui.muted(host));
            empty.setPadding(Util.dp(host, 8), Util.dp(host, 8),
                    Util.dp(host, 8), Util.dp(host, 8));
            list.addView(empty);
        }
        for (int i = 0; i < templates.size(); i++) {
            final int index = i;
            LinearLayout row = new LinearLayout(host);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(Util.dp(host, 48));
            row.setPadding(Util.dp(host, 8), Util.dp(host, 3),
                    Util.dp(host, 2), Util.dp(host, 3));
            row.setBackground(Ui.ripple(host, Ui.surface(host), 16));
            TextView name = new TextView(host);
            name.setText(templates.get(i));
            // Długi szablon zawija się na kilka linii (v0.15.0),
            // nie jest ucinany; przyciski zostają po prawej.
            name.setSingleLine(false);
            name.setMaxLines(Integer.MAX_VALUE);
            name.setEllipsize(null);
            name.setTextSize(15.5f);
            name.setTextColor(Ui.text(host));
            row.addView(name, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView edit = new TextView(host);
            edit.setText("✎");
            edit.setTextSize(18);
            edit.setTextColor(Ui.accentText(host));
            edit.setGravity(Gravity.CENTER);
            edit.setMinWidth(Util.dp(host, 48));
            edit.setMinHeight(Util.dp(host, 48));
            edit.setContentDescription("Edytuj szablon: " + templates.get(i));
            edit.setOnClickListener(v -> {
                if (holder[0] != null) holder[0].dismiss();
                editTemplate(index);
            });
            row.addView(edit);
            TextView delete = new TextView(host);
            delete.setText("🗑");
            delete.setTextSize(17);
            delete.setGravity(Gravity.CENTER);
            delete.setMinWidth(Util.dp(host, 48));
            delete.setMinHeight(Util.dp(host, 48));
            delete.setContentDescription("Usuń szablon: " + templates.get(i));
            delete.setOnClickListener(v -> {
                Prefs.setQuickTemplates(host, QuickTemplates.removed(
                        Prefs.quickTemplates(host), index));
                if (holder[0] != null) holder[0].dismiss();
                showTemplatesEditor();
            });
            row.addView(delete);
            list.addView(row);
        }
        TextView add = new TextView(host);
        add.setText("＋ Dodaj szablon");
        add.setTextSize(15.5f);
        add.setTypeface(Typeface.DEFAULT_BOLD);
        add.setTextColor(Ui.accentText(host));
        add.setGravity(Gravity.CENTER);
        add.setMinHeight(Util.dp(host, 48));
        add.setBackground(Ui.ripple(host, Ui.surfaceVariant(host), 16));
        add.setContentDescription("Dodaj nowy szybki szablon");
        add.setOnClickListener(v -> {
            if (holder[0] != null) holder[0].dismiss();
            editTemplate(-1);
        });
        LinearLayout.LayoutParams addLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        addLp.topMargin = Util.dp(host, 8);
        list.addView(add, addLp);
        ScrollView scroll = new ScrollView(host);
        scroll.addView(list);
        holder[0] = Ui.dialog(host)
                .setTitle("Szybkie szablony")
                .setView(scroll)
                .setPositiveButton("Gotowe", (d, w) -> host.recreate())
                .show();
        Ui.applyFont(host, list);
    }

    /** Dodawanie (index = -1) albo edycja jednego szablonu. */
    void editTemplate(final int index) {
        java.util.List<String> templates = Prefs.quickTemplates(host);
        EditText input = new EditText(host);
        input.setTextColor(Ui.text(host));
        input.setHintTextColor(Ui.muted(host));
        input.setHint("np. Będę za 10 minut");
        Ui.styleMessageInput(host, input);
        if (index >= 0 && index < templates.size()) {
            input.setText(templates.get(index));
            input.setSelection(input.getText().length());
        }
        input.setSingleLine(false);
        input.setMaxLines(6);
        input.setHorizontallyScrolling(false);
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setPadding(Util.dp(host, 16), Util.dp(host, 10),
                Util.dp(host, 16), Util.dp(host, 10));
        Ui.dialog(host)
                .setTitle(index < 0 ? "Nowy szablon" : "Edytuj szablon")
                .setMessage("Szablon pojawi się jako chip nad polem pisania; "
                        + "dotknięcie wstawi go do wiadomości.")
                .setView(input)
                .setPositiveButton("Zapisz", (d, w) -> {
                    String candidate = input.getText().toString();
                    java.util.List<String> current = Prefs.quickTemplates(host);
                    String error = QuickTemplates.validate(current, candidate,
                            index);
                    if (error != null) {
                        Toast.makeText(host, error, Toast.LENGTH_LONG).show();
                        showTemplatesEditor();
                        return;
                    }
                    Prefs.setQuickTemplates(host, index < 0
                            ? QuickTemplates.added(current, candidate)
                            : QuickTemplates.updated(current, index, candidate));
                    showTemplatesEditor();
                })
                .setNegativeButton("Anuluj", (d, w) -> showTemplatesEditor())
                .show();
    }

    String scheduledSummary() {
        int count = ScheduledMessages.count(host);
        String base = count == 0
                ? "Brak zaplanowanych. W rozmowie: ⋮ → „Zaplanuj wiadomość” "
                        + "albo długie przytrzymanie przycisku ➤. Tylko SMS; "
                        + "MMS-a z załącznikiem nie da się zaplanować."
                : "Czeka na wysyłkę: " + count + ". Dotknij, aby edytować, "
                        + "wysłać od razu albo anulować.";
        if (!ScheduledMessages.canExact(host)) {
            base += " System nie pozwala na dokładne alarmy — wysyłka może "
                    + "spóźnić się o kilka–kilkanaście minut (włączysz je "
                    + "na ekranie zaplanowanych wiadomości).";
        }
        return base;
    }

    String signatureSummary() {
        String sig = Prefs.getString(host, Prefs.SIGNATURE, "").trim();
        return sig.isEmpty()
                ? "Tekst dodawany na końcu każdego wysyłanego SMS-a. Obecnie: brak."
                : "Obecnie: „" + sig + "”";
    }

    String spamKeywordsSummary() {
        java.util.List<String> kw = SpamFilter.keywords(host);
        if (kw.isEmpty()) {
            return "Brak słów — filtr słów kluczowych jest wyłączony. "
                    + "Dotknij, aby dodać słowa (np. kryptowaluty, wygrałeś); "
                    + "wiadomość zawierająca takie słowo trafi do widoku "
                    + "„Spam” bez powiadomienia, nic nie jest kasowane.";
        }
        return "Aktywnych słów: " + kw.size()
                + ". Wiadomość zawierająca któreś z nich trafia do widoku "
                + "„Spam” bez powiadomienia. Dotknij, aby edytować.";
    }

    void editSpamKeywords() {
        EditText input = new EditText(host);
        input.setTextColor(Ui.text(host));
        input.setHintTextColor(Ui.muted(host));
        input.setHint("Jedno słowo lub fraza w linii, np.\nkryptowaluty\nwygrałeś");
        input.setMinLines(4);
        input.setGravity(android.view.Gravity.TOP);
        input.setText(Prefs.getString(host, Prefs.SPAM_KEYWORDS, ""));
        input.setSelection(input.getText().length());
        Ui.dialog(host)
                .setTitle("Słowa kluczowe spamu")
                .setMessage("Wiadomość (SMS, temat MMS) zawierająca któreś "
                        + "z tych słów trafi do widoku „Spam” bez "
                        + "powiadomienia. Wielkość liter i polskie znaki "
                        + "nie mają znaczenia. Pusta lista wyłącza filtr. "
                        + "Nic nie jest kasowane — rozmowę przywrócisz "
                        + "w widoku Spam opcją „Nie spam”.")
                .setView(input)
                .setPositiveButton("Zapisz", (d, w) -> {
                    Prefs.putString(host, Prefs.SPAM_KEYWORDS,
                            input.getText().toString().trim());
                    host.recreate();
                })
                .setNegativeButton("Anuluj", null)
                .show();
    }

    String autoReplySummary() {
        String t = Prefs.getString(host, Prefs.AUTO_REPLY_TEXT, "").trim();
        return t.isEmpty()
                ? "Nie ustawiona — bez treści auto-odpowiedź nie wyśle się."
                : "Obecnie: „" + t + "”";
    }

    void editAutoReplyText() {
        EditText input = new EditText(host);
        input.setTextColor(Ui.text(host));
        input.setHintTextColor(Ui.muted(host));
        input.setHint("np. Jadę autem, oddzwonię później");
        Ui.styleMessageInput(host, input);
        input.setText(Prefs.getString(host, Prefs.AUTO_REPLY_TEXT, ""));
        input.setSelection(input.getText().length());
        Ui.dialog(host)
                .setTitle("Treść auto-odpowiedzi")
                .setMessage("Wysyłana automatycznie, gdy włączysz "
                        + "auto-odpowiedź powyżej. Puste pole = brak wysyłki.")
                .setView(input)
                .setPositiveButton("Zapisz", (d, w) -> {
                    Prefs.putString(host, Prefs.AUTO_REPLY_TEXT,
                            input.getText().toString().trim());
                    host.recreate();
                })
                .setNegativeButton("Anuluj", null)
                .show();
    }

    String ownNumberSummary() {
        String n = Prefs.getString(host, Prefs.OWN_NUMBER, "").trim();
        return n.isEmpty()
                ? "Nie ustawiony. Po ustawieniu przycisk 📝 na liście "
                        + "rozmów otworzy rozmowę z samym sobą."
                : "Obecnie: " + n + ". Przycisk 📝 na liście rozmów "
                        + "otwiera notatkę do siebie.";
    }

    void editOwnNumber() {
        EditText input = new EditText(host);
        input.setHint("Twój numer telefonu");
        input.setInputType(android.text.InputType.TYPE_CLASS_PHONE);
        input.setTextColor(Ui.text(host));
        input.setHintTextColor(Ui.muted(host));
        input.setText(Prefs.getString(host, Prefs.OWN_NUMBER, ""));
        input.setSelection(input.getText().length());
        Ui.dialog(host)
                .setTitle("Własny numer")
                .setMessage("Do „Notatki do siebie” — rozmowy z samym sobą "
                        + "jako schowka. Puste pole usuwa numer.")
                .setView(input)
                .setPositiveButton("Zapisz", (d, w) -> {
                    Prefs.putString(host, Prefs.OWN_NUMBER,
                            input.getText().toString().trim());
                    host.recreate();
                })
                .setNegativeButton("Anuluj", null)
                .show();
    }

    void editSignature() {
        EditText input = new EditText(host);
        input.setTextColor(Ui.text(host));
        input.setHintTextColor(Ui.muted(host));
        input.setHint("np. Pozdrawiam, Cewski");
        Ui.styleMessageInput(host, input);
        input.setText(Prefs.getString(host, Prefs.SIGNATURE, ""));
        input.setSelection(input.getText().length());
        Ui.dialog(host)
                .setTitle("Podpis do SMS-ów")
                .setMessage("Zostanie dodany na końcu każdego wysyłanego SMS-a. "
                        + "Puste pole = brak podpisu.")
                .setView(input)
                .setPositiveButton("Zapisz", (d, w) -> {
                    Prefs.putString(host, Prefs.SIGNATURE, input.getText().toString().trim());
                    host.recreate();
                })
                .setNegativeButton("Anuluj", null)
                .show();
    }
}
