package pl.piotr.wiadomosci;

import android.app.Activity;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Calendar;
import java.util.List;

/**
 * Ekran zaplanowanych wiadomości SMS (lista z edycją treści i czasu,
 * wysyłką od razu oraz anulowaniem) i aktywnych przypomnień
 * o nieodpisanych rozmowach (anulowanie, otwarcie rozmowy).
 * Respektuje blokadę aplikacji i ukrywanie podglądu treści.
 */
public class ScheduledActivity extends Activity {

    public interface WhenCallback {
        void onPicked(long whenMillis);
    }

    private LinearLayout listBox;
    private TextView infoView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (AppLock.gate(this, this::buildUi)) return;
        buildUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (listBox == null) return;
        loadEntries();
        // Odtwórz alarmy (np. po przyznaniu/cofnięciu zgody na
        // dokładne alarmy w ustawieniach systemu) i odśwież listę:
        // zaległe mogły się wysłać, utknięte „wysyłana” przejść
        // do nieudanych.
        new Thread(() -> {
            try {
                ScheduledMessages.rescheduleAll(this);
            } catch (Exception ignored) {}
            try {
                Reminders.rescheduleAll(this);
            } catch (Exception ignored) {}
            runOnUiThread(() -> {
                if (!isFinishing() && listBox != null) loadEntries();
            });
        }).start();
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.bg(this));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(Ui.topBar(this));
        header.setPadding(Util.dp(this, 6), Util.dp(this, 14),
                Util.dp(this, 14), Util.dp(this, 14));
        TextView back = new TextView(this);
        back.setText("←");
        back.setTextSize(22);
        back.setTextColor(Ui.onTopBar(this));
        back.setGravity(Gravity.CENTER);
        back.setMinWidth(Util.dp(this, 48));
        back.setMinHeight(Util.dp(this, 48));
        back.setContentDescription("Wróć");
        back.setOnClickListener(v -> finish());
        header.addView(back);
        TextView title = new TextView(this);
        title.setText("🕐  Zaplanowane i przypomnienia");
        title.setTextSize(19);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(Ui.onTopBar(this));
        header.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(header);

        infoView = new TextView(this);
        infoView.setTextSize(13);
        infoView.setTextColor(Ui.muted(this));
        infoView.setPadding(Util.dp(this, 16), Util.dp(this, 12),
                Util.dp(this, 16), Util.dp(this, 4));
        root.addView(infoView);

        ScrollView scroll = new ScrollView(this);
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        listBox.setPadding(Util.dp(this, 16), Util.dp(this, 8),
                Util.dp(this, 16), Util.dp(this, 28));
        scroll.addView(listBox);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        Ui.applySystemBars(this);
        Ui.applyWindowInsets(root, header, listBox);
        Ui.applyFont(this, root);
        loadEntries();
    }

    private void loadEntries() {
        if (listBox == null) return;
        boolean exact = ScheduledMessages.canExact(this);
        infoView.setText(exact
                ? "Wiadomości wyślą się o wybranej godzinie, także po restarcie "
                        + "telefonu. Jeśli telefon będzie wtedy wyłączony, wyślą się "
                        + "zaraz po jego włączeniu. Po wysyłce dostaniesz powiadomienie."
                : "Uwaga: system nie pozwala tej aplikacji na dokładne alarmy, "
                        + "więc wysyłka może spóźnić się o kilka–kilkanaście minut. "
                        + "Dokładną godzinę włączysz w ustawieniach systemu: "
                        + "Aplikacje → Wiadomości → Alarmy i przypomnienia.");
        listBox.removeAllViews();
        if (!exact && Build.VERSION.SDK_INT >= 31) {
            TextView exactBtn = actionButton("Włącz dokładne alarmy w ustawieniach", true);
            exactBtn.setOnClickListener(v -> {
                try {
                    Intent i = new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                            Uri.parse("package:" + getPackageName()));
                    startActivity(i);
                } catch (Exception e) {
                    Toast.makeText(this,
                            "Nie udało się otworzyć ustawień alarmów.",
                            Toast.LENGTH_LONG).show();
                }
            });
            listBox.addView(exactBtn);
        }
        List<ScheduledLogic.Entry> entries = ScheduledMessages.list(this);
        java.util.List<ScheduledLogic.Entry> active = new java.util.ArrayList<>();
        java.util.List<ScheduledLogic.Entry> failed = new java.util.ArrayList<>();
        java.util.List<ScheduledLogic.Entry> sent = new java.util.ArrayList<>();
        for (ScheduledLogic.Entry e : entries) {
            if (e.state == ScheduledLogic.FAILED) failed.add(e);
            else if (e.state == ScheduledLogic.SENT) sent.add(e);
            else active.add(e); // oczekujące i wysyłane
        }
        boolean hideBody = Prefs.listPreviewHidden(this);
        listBox.addView(sectionTitle("Zaplanowane wiadomości"));
        if (active.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("Brak zaplanowanych wiadomości.\n\n"
                    + "W rozmowie dotknij ⋮ na górze i wybierz "
                    + "„Zaplanuj wiadomość”, albo przytrzymaj dłużej "
                    + "przycisk wysyłki ➤.");
            empty.setTextSize(15);
            empty.setTextColor(Ui.muted(this));
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(Util.dp(this, 16), Util.dp(this, 20),
                    Util.dp(this, 16), Util.dp(this, 16));
            listBox.addView(empty);
        } else {
            for (ScheduledLogic.Entry e : active) {
                listBox.addView(entryCard(e, hideBody));
            }
        }
        if (!failed.isEmpty()) {
            listBox.addView(sectionTitle("Nieudane wysyłki"));
            for (ScheduledLogic.Entry e : failed) {
                listBox.addView(entryCard(e, hideBody));
            }
        }
        if (!sent.isEmpty()) {
            listBox.addView(sectionTitle("Ostatnio wysłane"));
            for (ScheduledLogic.Entry e : sent) {
                listBox.addView(entryCard(e, hideBody));
            }
        }
        // Aktywne i nieudane przypomnienia o nieodpisanych rozmowach.
        listBox.addView(sectionTitle("Przypomnienia o rozmowach"));
        List<ReminderLogic.Entry> reminders = new java.util.ArrayList<>();
        for (ReminderLogic.Entry r : Reminders.list(this)) {
            // Pokazane nie zaśmiecają listy (czyszczone po dobie).
            if (r.state != ReminderLogic.SHOWN) reminders.add(r);
        }
        if (!Reminders.enabled(this) && reminders.isEmpty()) {
            TextView off = new TextView(this);
            off.setText("Przypomnienia są wyłączone (Ustawienia → "
                    + "Powiadomienia). W rozmowie albo po długim "
                    + "przytrzymaniu rozmowy na liście ustawisz "
                    + "przypomnienie: za godzinę, za 3 godziny albo "
                    + "jutro rano.");
            off.setTextSize(14.5f);
            off.setTextColor(Ui.muted(this));
            off.setPadding(Util.dp(this, 4), Util.dp(this, 6),
                    Util.dp(this, 4), Util.dp(this, 6));
            listBox.addView(off);
        } else if (reminders.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("Brak aktywnych przypomnień.\n\n"
                    + "Ustawisz je w rozmowie (⋮ → „Przypomnij o tej "
                    + "rozmowie”) albo po długim przytrzymaniu rozmowy "
                    + "na liście: za godzinę, za 3 godziny albo jutro rano.");
            empty.setTextSize(15);
            empty.setTextColor(Ui.muted(this));
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(Util.dp(this, 16), Util.dp(this, 20),
                    Util.dp(this, 16), Util.dp(this, 16));
            listBox.addView(empty);
        } else {
            for (ReminderLogic.Entry r : reminders) {
                listBox.addView(reminderCard(r));
            }
        }
        Ui.applyFont(this, listBox);
    }

    private TextView sectionTitle(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(16);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(Ui.accentText(this));
        t.setPadding(Util.dp(this, 4), Util.dp(this, 18),
                Util.dp(this, 4), Util.dp(this, 2));
        return t;
    }

    private View reminderCard(final ReminderLogic.Entry r) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.ripple(this, Ui.surface(this), 20));
        card.setElevation(Util.dp(this, 1));
        card.setPadding(Util.dp(this, 16), Util.dp(this, 12),
                Util.dp(this, 16), Util.dp(this, 8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Util.dp(this, 10);
        card.setLayoutParams(lp);
        String who = r.title == null || r.title.isEmpty() ? r.address : r.title;
        TextView head = new TextView(this);
        head.setText("🔔 " + who
                + (who.equals(r.address) ? "" : " (" + r.address + ")"));
        head.setTextSize(15.5f);
        head.setTypeface(Typeface.DEFAULT_BOLD);
        head.setTextColor(Ui.text(this));
        card.addView(head);
        TextView when = new TextView(this);
        if (r.state == ReminderLogic.FAILED) {
            when.setText("⚠ Nie pokazano przypomnienia z "
                    + Util.formatDateTime(r.when)
                    + (r.error == null || r.error.isEmpty()
                            ? "." : ": " + r.error));
        } else if (r.state == ReminderLogic.SHOWING) {
            when.setText("⏳ Pokazywanie przypomnienia…");
        } else {
            when.setText("Przypomnimy: " + Util.formatDateTime(r.when)
                    + " (" + Util.formatDayLabel(r.when) + ")");
        }
        when.setTextSize(13.5f);
        when.setTextColor(Ui.accentText(this));
        when.setPadding(0, Util.dp(this, 2), 0, 0);
        card.addView(when);
        card.setContentDescription("Przypomnienie o rozmowie z " + who
                + ", termin " + Util.formatDateTime(r.when));
        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.END);
        TextView open = actionButton("Otwórz rozmowę", false);
        open.setContentDescription("Otwórz rozmowę z " + who);
        open.setOnClickListener(v -> {
            Intent i = new Intent(this, ConversationActivity.class);
            i.putExtra("thread_id", r.threadId);
            i.putExtra("address", r.address);
            i.putExtra("title", who);
            startActivity(i);
        });
        buttons.addView(open);
        if (r.state == ReminderLogic.FAILED) {
            TextView retry = actionButton("Pokaż teraz", false);
            retry.setContentDescription(
                    "Pokaż teraz przypomnienie o rozmowie z " + who);
            retry.setOnClickListener(v -> new Thread(() -> {
                boolean ok = Reminders.retry(this, r.id);
                runOnUiThread(() -> {
                    Toast.makeText(this, ok
                                    ? "Pokazano przypomnienie."
                                    : "Nie udało się pokazać przypomnienia.",
                            Toast.LENGTH_SHORT).show();
                    loadEntries();
                });
            }).start());
            buttons.addView(retry);
        }
        if (r.state != ReminderLogic.SHOWING) {
            TextView cancel = actionButton(
                    r.state == ReminderLogic.FAILED
                            ? "Usuń" : "Anuluj przypomnienie", false);
            cancel.setContentDescription(
                    "Anuluj przypomnienie o rozmowie z " + who);
            cancel.setOnClickListener(v -> {
                boolean removed = Reminders.remove(this, r.id);
                Toast.makeText(this, removed
                                ? "Anulowano przypomnienie."
                                : "Nie udało się anulować przypomnienia "
                                        + "(mogło już się pokazać).",
                        Toast.LENGTH_SHORT).show();
                loadEntries();
            });
            buttons.addView(cancel);
        }
        card.addView(buttons);
        return card;
    }

    private View entryCard(final ScheduledLogic.Entry e, boolean hideBody) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.ripple(this, Ui.surface(this), 20));
        card.setElevation(Util.dp(this, 1));
        card.setPadding(Util.dp(this, 16), Util.dp(this, 12),
                Util.dp(this, 16), Util.dp(this, 8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Util.dp(this, 10);
        card.setLayoutParams(lp);

        String who = e.title == null || e.title.isEmpty() ? e.address : e.title;
        TextView head = new TextView(this);
        head.setText("Do: " + who
                + (who.equals(e.address) ? "" : " (" + e.address + ")"));
        head.setTextSize(15.5f);
        head.setTypeface(Typeface.DEFAULT_BOLD);
        head.setTextColor(Ui.text(this));
        card.addView(head);

        TextView when = new TextView(this);
        switch (e.state) {
            case ScheduledLogic.SENDING:
                when.setText("⏳ Wysyłanie… (plan: "
                        + Util.formatDateTime(e.when) + ")");
                break;
            case ScheduledLogic.FAILED:
                when.setText("⚠ Nie wysłano (plan: "
                        + Util.formatDateTime(e.when) + ")"
                        + (e.error == null || e.error.isEmpty()
                                ? "" : "\nBłąd: " + e.error));
                break;
            case ScheduledLogic.SENT:
                when.setText("✓ Wysłano: " + Util.formatDateTime(
                        e.finishedAt > 0 ? e.finishedAt : e.when));
                break;
            default:
                when.setText("🕐 Wyśle się: " + Util.formatDateTime(e.when)
                        + " (" + Util.formatDayLabel(e.when) + ")");
                break;
        }
        when.setTextSize(13.5f);
        when.setTextColor(Ui.accentText(this));
        when.setPadding(0, Util.dp(this, 2), 0, 0);
        card.addView(when);

        TextView body = new TextView(this);
        if (hideBody) {
            body.setText("🔒 Treść ukryta");
        } else {
            // Podpis dokładany jest przy wysyłce — pokaż go w podglądzie,
            // żeby treść na liście zgadzała się z wysłaną (H17).
            String shown = e.body;
            String signature = Prefs.getString(this, Prefs.SIGNATURE, "")
                    .trim();
            if ((e.state == ScheduledLogic.PENDING
                    || e.state == ScheduledLogic.FAILED)
                    && !signature.isEmpty() && !shown.endsWith(signature)) {
                shown = shown + "\n" + signature;
            }
            body.setText(shown);
        }
        body.setTextSize(Prefs.messageTextSize(this) - 1f);
        body.setTextColor(Ui.text(this));
        body.setPadding(0, Util.dp(this, 6), 0, Util.dp(this, 4));
        card.addView(body);
        card.setContentDescription("Zaplanowana wiadomość do " + who
                + ", wysyłka " + Util.formatDateTime(e.when));

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.END);
        if (e.state == ScheduledLogic.PENDING
                || e.state == ScheduledLogic.FAILED) {
            TextView edit = actionButton("Edytuj", false);
            edit.setContentDescription("Edytuj zaplanowaną wiadomość do " + who);
            edit.setOnClickListener(v -> editEntry(e));
            buttons.addView(edit);
        }
        if (e.state == ScheduledLogic.PENDING) {
            TextView sendNow = actionButton("Wyślij teraz", false);
            sendNow.setContentDescription("Wyślij teraz wiadomość do " + who);
            sendNow.setOnClickListener(v -> confirmSendNow(e));
            buttons.addView(sendNow);
            TextView cancel = actionButton("Anuluj wysyłkę", false);
            cancel.setContentDescription("Anuluj zaplanowaną wysyłkę do " + who);
            cancel.setOnClickListener(v -> confirmCancel(e));
            buttons.addView(cancel);
        } else if (e.state == ScheduledLogic.FAILED) {
            TextView retry = actionButton("Wyślij ponownie", false);
            retry.setContentDescription(
                    "Wyślij ponownie wiadomość do " + who);
            retry.setOnClickListener(v -> confirmRetry(e));
            buttons.addView(retry);
            TextView delete = actionButton("Usuń", false);
            delete.setContentDescription(
                    "Usuń nieudaną wiadomość do " + who);
            delete.setOnClickListener(v -> confirmDelete(e));
            buttons.addView(delete);
        } else if (e.state == ScheduledLogic.SENT) {
            TextView delete = actionButton("Usuń z listy", false);
            delete.setContentDescription(
                    "Usuń z listy wysłaną wiadomość do " + who);
            delete.setOnClickListener(v -> confirmDelete(e));
            buttons.addView(delete);
        }
        // SENDING: bez przycisków — wysyłka trwa, wynik pokaże
        // powiadomienie i odświeżona lista.
        card.addView(buttons);
        return card;
    }

    private TextView actionButton(String label, boolean filled) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextSize(14);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(filled ? Ui.onAccent(this) : Ui.accentText(this));
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(Util.dp(this, 48));
        b.setPadding(Util.dp(this, 12), Util.dp(this, 8),
                Util.dp(this, 12), Util.dp(this, 8));
        b.setBackground(Ui.ripple(this,
                filled ? Ui.accent(this) : Ui.surfaceVariant(this), 20));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Util.dp(this, 8);
        lp.topMargin = Util.dp(this, 6);
        b.setLayoutParams(lp);
        return b;
    }

    private void editEntry(final ScheduledLogic.Entry e) {
        EditText input = new EditText(this);
        input.setText(e.body);
        input.setSelection(input.getText().length());
        input.setTextColor(Ui.text(this));
        input.setHint("Treść wiadomości");
        input.setMinLines(2);
        input.setPadding(Util.dp(this, 20), Util.dp(this, 12),
                Util.dp(this, 20), Util.dp(this, 12));
        Ui.dialog(this)
                .setTitle("Edytuj zaplanowaną wiadomość")
                .setMessage("Do: " + (e.title.isEmpty() ? e.address : e.title)
                        + "\nObecna wysyłka: " + Util.formatDateTime(e.when)
                        + "\n\nPo zmianie treści wybierzesz datę i godzinę.")
                .setView(input)
                .setPositiveButton("Dalej: data i godzina", (d, w) -> {
                    final String body = input.getText().toString().trim();
                    pickDateTime(this, e.when, when -> {
                        String error = ScheduledLogic.validate(
                                e.address, body, when, System.currentTimeMillis());
                        if (error != null) {
                            Toast.makeText(this, error, Toast.LENGTH_LONG).show();
                            return;
                        }
                        if (ScheduledMessages.update(this, e.id, body, when)) {
                            String msg = "Zaplanowano na "
                                    + Util.formatDateTime(when) + ".";
                            if (!ScheduledMessages.canExact(this)) {
                                msg += " Bez zgody na dokładne alarmy "
                                        + "wysyłka może spóźnić się o kilka–"
                                        + "kilkanaście minut.";
                            }
                            Toast.makeText(this, msg,
                                    Toast.LENGTH_LONG).show();
                        } else {
                            Toast.makeText(this,
                                    "Nie udało się zapisać zmian — wiadomość "
                                            + "mogła już zostać wysłana albo "
                                            + "zapis się nie powiódł. "
                                            + "Sprawdź listę.",
                                    Toast.LENGTH_LONG).show();
                        }
                        loadEntries();
                    });
                })
                .setNegativeButton("Anuluj", null)
                .show();
    }

    private void confirmSendNow(final ScheduledLogic.Entry e) {
        Ui.dialog(this)
                .setTitle("Wysłać teraz?")
                .setMessage("Wiadomość zaplanowana na "
                        + Util.formatDateTime(e.when)
                        + " wyśle się od razu.")
                .setPositiveButton("Wyślij teraz", (d, w) -> {
                    new Thread(() -> {
                        boolean claimed = ScheduledMessages.sendNow(this, e.id);
                        runOnUiThread(() -> {
                            if (!claimed) {
                                Toast.makeText(this,
                                        "Wiadomość nie jest już oczekująca "
                                                + "(mogła się właśnie wysłać).",
                                        Toast.LENGTH_LONG).show();
                            }
                            loadEntries();
                        });
                    }).start();
                })
                .setNegativeButton("Anuluj", null)
                .show();
    }

    private void confirmCancel(final ScheduledLogic.Entry e) {
        Ui.dialog(this)
                .setTitle("Anulować wysyłkę?")
                .setMessage("Zaplanowana wiadomość do "
                        + (e.title.isEmpty() ? e.address : e.title)
                        + " (" + Util.formatDateTime(e.when)
                        + ") nie zostanie wysłana.")
                .setPositiveButton("Anuluj wysyłkę", (d, w) -> {
                    boolean removed = ScheduledMessages.remove(this, e.id);
                    Toast.makeText(this, removed
                                    ? "Anulowano zaplanowaną wysyłkę."
                                    : "Nie udało się anulować — wiadomość "
                                            + "mogła już zostać wysłana. "
                                            + "Sprawdź listę.",
                            Toast.LENGTH_LONG).show();
                    loadEntries();
                })
                .setNegativeButton("Zostaw", null)
                .show();
    }

    private void confirmRetry(final ScheduledLogic.Entry e) {
        Ui.dialog(this)
                .setTitle("Wysłać ponownie?")
                .setMessage("Wiadomość do "
                        + (e.title.isEmpty() ? e.address : e.title)
                        + " wyśle się od razu."
                        + (e.error == null || e.error.isEmpty()
                                ? "" : "\n\nPoprzedni błąd: " + e.error))
                .setPositiveButton("Wyślij ponownie", (d, w) -> {
                    new Thread(() -> {
                        boolean ok = ScheduledMessages.retry(this, e.id);
                        runOnUiThread(() -> {
                            Toast.makeText(this, ok
                                            ? "Wysyłanie wiadomości…"
                                            : "Nie udało się ponowić wysyłki.",
                                    Toast.LENGTH_SHORT).show();
                            loadEntries();
                        });
                    }).start();
                })
                .setNegativeButton("Anuluj", null)
                .show();
    }

    private void confirmDelete(final ScheduledLogic.Entry e) {
        Ui.dialog(this)
                .setTitle("Usunąć wpis?")
                .setMessage("Wpis do "
                        + (e.title.isEmpty() ? e.address : e.title)
                        + " zniknie z listy zaplanowanych. Sama wiadomość "
                        + "w rozmowie (jeśli jest) zostaje.")
                .setPositiveButton("Usuń", (d, w) -> {
                    boolean removed = ScheduledMessages.remove(this, e.id);
                    Toast.makeText(this, removed
                                    ? "Usunięto wpis."
                                    : "Nie udało się usunąć wpisu.",
                            Toast.LENGTH_SHORT).show();
                    loadEntries();
                })
                .setNegativeButton("Zostaw", null)
                .show();
    }

    /**
     * Wybór daty i godziny (dialogi systemowe, format 24 h).
     * Początkowa wartość: podana albo za godzinę, gdy jest w przeszłości.
     */
    public static void pickDateTime(final Activity activity, long initialWhen,
                                    final WhenCallback callback) {
        Calendar cal = Calendar.getInstance();
        long start = initialWhen > System.currentTimeMillis()
                ? initialWhen
                : System.currentTimeMillis() + 3600_000L;
        cal.setTimeInMillis(start);
        final int year = cal.get(Calendar.YEAR);
        final int month = cal.get(Calendar.MONTH);
        final int day = cal.get(Calendar.DAY_OF_MONTH);
        final int hour = cal.get(Calendar.HOUR_OF_DAY);
        final int minute = cal.get(Calendar.MINUTE);
        new DatePickerDialog(activity, (view, y, m, d) -> {
            new TimePickerDialog(activity, (timeView, h, min) -> {
                callback.onPicked(ScheduledLogic.millisFor(y, m, d, h, min));
            }, hour, minute, true).show();
        }, year, month, day).show();
    }
}
