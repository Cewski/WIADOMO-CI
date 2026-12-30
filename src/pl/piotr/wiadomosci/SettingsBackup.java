package pl.piotr.wiadomosci;

import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.text.InputType;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/**
 * Kopia zapasowa: folder, automatyczna kopia, hasło, lista kopii i usuwanie.
 *
 * Wydzielone z SettingsActivity bez zmiany zachowania: stan i cykl życia
 * trzyma aktywność (host), ta klasa tylko buduje/obsługuje swoją część.
 */
final class SettingsBackup {

    private final SettingsActivity host;

    SettingsBackup(SettingsActivity host) {
        this.host = host;
    }

    String folderSummary() {
        String uri = Backup.folderUri(host);
        if (uri.isEmpty()) {
            return "Pamięć aplikacji (bez wybranego folderu)"
                    + (Backup.hasPassword(host)
                            ? " — kopie szyfrowane hasłem."
                            : " — kopie jawne, ale w prywatnej pamięci aplikacji.");
        }
        String state = Backup.hasPassword(host)
                ? "kopie szyfrowane hasłem"
                : Backup.plainFolderConsent(host)
                        ? "UWAGA: kopie jawne (niezaszyfrowane) za Twoją zgodą"
                        : "automatyczna kopia wstrzymana (brak hasła i zgody"
                                + " na jawne kopie)";
        return "Wybrany folder: " + Uri.decode(uri) + "\n" + state + ".";
    }

    String backupStatusText() {
        long last = Backup.lastBackupAt(host);
        String err = Backup.lastError(host);
        String base = last > 0
                ? Util.formatDateTime(last)
                : "jeszcze nie wykonano";
        String paused = Backup.autoEnabled(host)
                ? Backup.safPlainBlockedReason(host) : null;
        if (paused != null) {
            return base + "\n⚠ " + paused;
        }
        if (err != null && !err.isEmpty()) {
            return base + "\n⚠ " + err;
        }
        return base;
    }

    /**
     * Wyraźny przełącznik automatycznej kopii. Wyłączenie zatrzymuje
     * harmonogram (JobScheduler) i nadrabianie przy otwarciu oraz pyta,
     * czy usunąć też dotychczasowe kopie.
     */
    void backupAutoRow() {
        String paused = Backup.safPlainBlockedReason(host);
        LinearLayout row = host.settingsRows.rowBase("Automatyczna kopia zapasowa",
                "Włączone: aplikacja sama zapisuje kopię wszystkich SMS-ów "
                        + "i MMS-ów (ze zdjęciami, nagraniami i wideo) — "
                        + "tylko lokalnie, nic nie wysyła w sieć. Wyłączone: "
                        + "żadna kopia nie powstanie sama. "
                        + (Backup.hasPassword(host)
                                ? "Kopie są szyfrowane hasłem."
                                : "Bez hasła plik kopii jest jawny i zawiera "
                                        + "treść wszystkich wiadomości.")
                        + (paused != null ? "\n⚠ " + paused : ""));
        Switch sw = new Switch(host);
        host.settingsRows.tintSwitch(sw);
        sw.setContentDescription("Automatyczna kopia zapasowa");
        sw.setChecked(Backup.autoEnabled(host));
        sw.setOnCheckedChangeListener((button, checked) -> {
            Prefs.putBool(host, Prefs.BACKUP_AUTO, checked);
            Backup.schedule(host); // wyłączenie kasuje zadanie JobScheduler
            if (checked) {
                Toast.makeText(host, "Automatyczna kopia zapasowa włączona.",
                        Toast.LENGTH_SHORT).show();
            } else {
                askDeleteBackupsAfterDisable();
            }
            host.settingsMaintenance.refreshStatuses();
        });
        row.setOnClickListener(v -> sw.setChecked(!sw.isChecked()));
        row.addView(sw);
    }

    /** Po wyłączeniu kopii: zapytaj, czy usunąć dotychczasowe pliki kopii. */
    void askDeleteBackupsAfterDisable() {
        new Thread(() -> {
            java.util.List<Backup.BackupFile> files = Backup.listBackups(host);
            long bytes = 0;
            for (Backup.BackupFile b : files) if (b.size > 0) bytes += b.size;
            final int count = files.size();
            final long total = bytes;
            host.runOnUiThread(() -> {
                if (count == 0) {
                    Toast.makeText(host,
                            "Automatyczna kopia zapasowa wyłączona. Brak kopii do usunięcia.",
                            Toast.LENGTH_LONG).show();
                    return;
                }
                Ui.dialog(host)
                        .setTitle("Automatyczna kopia wyłączona")
                        .setMessage("Na telefonie jest " + count
                                + (count == 1 ? " kopia" : " kopii")
                                + " (" + Backup.formatSize(total) + "). "
                                + "Usunąć też dotychczasowe kopie? "
                                + "Wiadomości w telefonie zostaną.")
                        .setPositiveButton("Usuń kopie", (d, w) -> deleteAllBackups())
                        .setNegativeButton("Zostaw kopie", null)
                        .show();
            });
        }).start();
    }

    void refreshBackupsInfo() {
        if (host.backupsView == null) return;
        new Thread(() -> {
            java.util.List<Backup.BackupFile> files = Backup.listBackups(host);
            long bytes = 0;
            for (Backup.BackupFile b : files) if (b.size > 0) bytes += b.size;
            final String text = files.isEmpty()
                    ? "Brak kopii zapasowych."
                    : files.size() + (files.size() == 1 ? " kopia" : " kopii")
                            + " · razem " + Backup.formatSize(bytes)
                            + (Backup.folderUri(host).isEmpty()
                                    ? " (pamięć aplikacji)" : " (pamięć aplikacji i wybrany folder)");
            host.runOnUiThread(() -> {
                if (host.backupsView != null) host.backupsView.setText(text);
            });
        }).start();
    }

    /** Lista istniejących kopii z usuwaniem pojedynczej. */
    void showBackupsList() {
        new Thread(() -> {
            java.util.List<Backup.BackupFile> files = Backup.listBackups(host);
            host.runOnUiThread(() -> {
                if (files.isEmpty()) {
                    Ui.dialog(host)
                            .setTitle("Kopie zapasowe")
                            .setMessage("Brak kopii zapasowych.")
                            .setPositiveButton("Zamknij", null)
                            .show();
                    return;
                }
                LinearLayout list = new LinearLayout(host);
                list.setOrientation(LinearLayout.VERTICAL);
                list.setPadding(Util.dp(host, 10), Util.dp(host, 6),
                        Util.dp(host, 10), Util.dp(host, 6));
                final AlertDialog[] holder = new AlertDialog[1];
                for (Backup.BackupFile b : files) {
                    LinearLayout row = new LinearLayout(host);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setMinimumHeight(Util.dp(host, 52));
                    row.setPadding(Util.dp(host, 10), Util.dp(host, 6),
                            Util.dp(host, 6), Util.dp(host, 6));
                    row.setBackground(Ui.ripple(host, Ui.surface(host), 16));
                    LinearLayout texts = new LinearLayout(host);
                    texts.setOrientation(LinearLayout.VERTICAL);
                    TextView name = new TextView(host);
                    name.setText(b.name);
                    name.setTextSize(13.5f);
                    name.setTextColor(Ui.text(host));
                    texts.addView(name);
                    TextView meta = new TextView(host);
                    meta.setText((b.modified > 0
                                    ? Util.formatDateTime(b.modified) + " · " : "")
                            + Backup.formatSize(b.size) + " · "
                            + (b.inFolder ? "wybrany folder" : "pamięć aplikacji"));
                    meta.setTextSize(12.5f);
                    meta.setTextColor(Ui.muted(host));
                    texts.addView(meta);
                    row.addView(texts, new LinearLayout.LayoutParams(0,
                            ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                    TextView del = new TextView(host);
                    del.setText("Usuń");
                    del.setTextSize(14);
                    del.setTypeface(Typeface.DEFAULT_BOLD);
                    del.setTextColor(Util.isDark(host)
                            ? Color.rgb(255, 183, 140) : Color.rgb(186, 26, 26));
                    del.setGravity(Gravity.CENTER);
                    del.setMinWidth(Util.dp(host, 64));
                    del.setMinHeight(Util.dp(host, 48));
                    del.setContentDescription("Usuń kopię " + b.name);
                    del.setOnClickListener(v -> confirmDeleteOneBackup(b, holder));
                    row.addView(del);
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
                    lp.topMargin = Util.dp(host, 4);
                    list.addView(row, lp);
                }
                ScrollView scroll = new ScrollView(host);
                scroll.addView(list);
                Ui.applyFont(host, list);
                holder[0] = Ui.dialog(host)
                        .setTitle("Kopie zapasowe (" + files.size() + ")")
                        .setView(scroll)
                        .setNegativeButton("Zamknij", null)
                        .show();
            });
        }).start();
    }

    void confirmDeleteOneBackup(Backup.BackupFile b, AlertDialog[] holder) {
        Ui.dialog(host)
                .setTitle("Usunąć tę kopię?")
                .setMessage(b.name + "\n" + Backup.formatSize(b.size)
                        + ". Tej operacji nie da się cofnąć.")
                .setPositiveButton("Usuń", (d, w) -> new Thread(() -> {
                    boolean ok = Backup.deleteBackup(host, b);
                    if (ok && Backup.listBackups(host).isEmpty()) {
                        Prefs.sp(host).edit()
                                .putLong(Prefs.BACKUP_LAST, 0)
                                .putString(Prefs.BACKUP_ERROR, "")
                                .apply();
                    }
                    host.runOnUiThread(() -> {
                        Toast.makeText(host, ok
                                        ? "Usunięto kopię (" + Backup.formatSize(b.size) + ")."
                                        : "Nie udało się usunąć kopii.",
                                Toast.LENGTH_SHORT).show();
                        if (holder[0] != null) holder[0].dismiss();
                        host.settingsMaintenance.refreshStatuses();
                        if (ok) showBackupsList();
                    });
                }).start())
                .setNegativeButton("Anuluj", null)
                .show();
    }

    void confirmDeleteAllBackups() {
        new Thread(() -> {
            java.util.List<Backup.BackupFile> files = Backup.listBackups(host);
            long bytes = 0;
            for (Backup.BackupFile b : files) if (b.size > 0) bytes += b.size;
            final int count = files.size();
            final long total = bytes;
            host.runOnUiThread(() -> {
                if (count == 0) {
                    Toast.makeText(host, "Brak kopii zapasowych do usunięcia.",
                            Toast.LENGTH_SHORT).show();
                    return;
                }
                Ui.dialog(host)
                        .setTitle("Usunąć wszystkie kopie?")
                        .setMessage("Zostanie usuniętych " + count
                                + (count == 1 ? " kopia" : " kopii")
                                + " (" + Backup.formatSize(total) + ") z pamięci "
                                + "aplikacji i wybranego folderu. Wiadomości "
                                + "w telefonie zostaną. Tej operacji nie da się cofnąć.")
                        .setPositiveButton("Usuń wszystkie", (d, w) -> deleteAllBackups())
                        .setNegativeButton("Anuluj", null)
                        .show();
            });
        }).start();
    }

    void deleteAllBackups() {
        new Thread(() -> {
            Backup.DeleteResult r = Backup.deleteAllBackups(host);
            host.runOnUiThread(() -> {
                String msg = "Usunięto " + r.deleted
                        + (r.deleted == 1 ? " kopię" : " kopii")
                        + ", zwolniono " + Backup.formatSize(r.freedBytes) + ".";
                if (r.failed > 0) {
                    msg += " Nie udało się usunąć: " + r.failed + ".";
                }
                Toast.makeText(host, msg, Toast.LENGTH_LONG).show();
                host.settingsMaintenance.refreshStatuses();
            });
        }).start();
    }

    /**
     * Przełącznik świadomej zgody na jawne kopie w wybranym folderze.
     * Włączenie wymaga potwierdzenia w dialogu z ostrzeżeniem.
     */
    void plainConsentRow() {
        LinearLayout row = host.settingsRows.rowBase("Zezwalaj na jawne kopie w wybranym folderze",
                "Bez hasła kopii automatyczna kopia do wybranego folderu jest "
                        + "wstrzymana, bo plik jest jawny (niezaszyfrowany): "
                        + "każdy z dostępem do folderu odczyta wszystkie "
                        + "wiadomości. Włącz tylko, jeśli folder jest "
                        + "bezpieczny (np. szyfrowana karta albo prywatna "
                        + "chmura). Lepszy wybór: ustaw hasło kopii powyżej.");
        Switch sw = new Switch(host);
        host.settingsRows.tintSwitch(sw);
        sw.setContentDescription("Zezwalaj na jawne kopie w wybranym folderze");
        sw.setChecked(Backup.plainFolderConsent(host));
        final boolean[] guard = {false};
        sw.setOnCheckedChangeListener((button, checked) -> {
            if (guard[0]) return;
            if (!checked) {
                Prefs.putBool(host, Prefs.BACKUP_PLAIN_OK, false);
                Backup.schedule(host);
                host.recreate();
                return;
            }
            guard[0] = true;
            button.setChecked(false);
            guard[0] = false;
            Ui.dialog(host)
                    .setTitle("Jawne kopie w folderze?")
                    .setMessage("Plik kopii w wybranym folderze NIE będzie "
                            + "zaszyfrowany. Każdy z dostępem do folderu "
                            + "(inna aplikacja z dostępem do pamięci, "
                            + "komputer po USB, synchronizacja chmury) "
                            + "odczyta treść wszystkich SMS-ów i MMS-ów, "
                            + "w tym zdjęcia i nagrania.\n\n"
                            + "Zamiast tego możesz ustawić hasło kopii — "
                            + "wtedy plik w folderze jest zaszyfrowany.")
                    .setPositiveButton("Rozumiem, zezwalaj", (d, w) -> {
                        Prefs.putBool(host, Prefs.BACKUP_PLAIN_OK, true);
                        Backup.schedule(host);
                        host.recreate();
                    })
                    .setNegativeButton("Anuluj", null)
                    .show();
        });
        row.setOnClickListener(v -> sw.setChecked(!sw.isChecked()));
        row.addView(sw);
    }

    /** Ustawianie/zmiana/usuwanie hasła kopii zapasowej. */
    void showBackupPasswordDialog() {
        if (Backup.hasPassword(host)) {
            Ui.dialog(host)
                    .setTitle("Hasło kopii zapasowej")
                    .setMessage("Hasło jest ustawione — kopie automatyczne, "
                            + "ręczne i eksport są szyfrowane (AES-256-GCM, "
                            + "klucz z hasła). Hasło nie jest przechowywane "
                            + "jawnie: do kopii w tle trzyma je opakowane "
                            + "klucz Android Keystore, więc kto ma "
                            + "odblokowany telefon, może wykonać kopię, "
                            + "ale plik kopii poza telefonem wymaga hasła. "
                            + "Bez hasła kopii nie da się odtworzyć "
                            + "i nie ma odzyskiwania hasła.")
                    .setPositiveButton("Zmień hasło", (d, w) ->
                            AppLock.reauthenticate(host, "Zmień hasło kopii",
                                    () -> askNewBackupPassword(true)))
                    .setNeutralButton("Usuń hasło",
                            (d, w) -> confirmRemoveBackupPassword())
                    .setNegativeButton("Anuluj", null)
                    .show();
        } else {
            askNewBackupPassword(false);
        }
    }

    void askNewBackupPassword(boolean changing) {
        LinearLayout form = new LinearLayout(host);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(Util.dp(host, 16), Util.dp(host, 6),
                Util.dp(host, 20), 0);
        TextView warning = new TextView(host);
        warning.setText("Kopie będą szyfrowane tym hasłem (AES-256-GCM). "
                + "Zapamiętaj je: bez hasła kopii nie da się odtworzyć "
                + "na innym telefonie i nie ma odzyskiwania hasła. "
                + "Hasło nie jest przechowywane jawnie — do automatycznych "
                + "kopii trzyma je opakowane klucz Android Keystore.");
        warning.setTextSize(13.5f);
        warning.setTextColor(Ui.muted(host));
        form.addView(warning);
        EditText first = passwordField("Nowe hasło (min. 8 znaków)");
        EditText second = passwordField("Powtórz hasło");
        form.addView(first);
        form.addView(second);
        Ui.dialog(host)
                .setTitle(changing ? "Zmień hasło kopii" : "Ustaw hasło kopii")
                .setView(form)
                .setPositiveButton("Zapisz hasło", (d, w) -> {
                    String a = first.getText().toString();
                    String b = second.getText().toString();
                    if (a.length() < 8) {
                        Toast.makeText(host,
                                "Hasło musi mieć co najmniej 8 znaków.",
                                Toast.LENGTH_LONG).show();
                        return;
                    }
                    if (!a.equals(b)) {
                        Toast.makeText(host, "Hasła się nie zgadzają.",
                                Toast.LENGTH_LONG).show();
                        return;
                    }
                    saveBackupPassword(a.toCharArray());
                })
                .setNegativeButton("Anuluj", null)
                .show();
    }

    EditText passwordField(String hint) {
        EditText field = new EditText(host);
        field.setHint(hint);
        field.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        field.setSingleLine(true);
        field.setMinHeight(Util.dp(host, 52));
        return field;
    }

    void saveBackupPassword(char[] password) {
        new Thread(() -> {
            String error = Backup.setPassword(host, password);
            java.util.Arrays.fill(password, '\0');
            host.runOnUiThread(() -> {
                if (error != null) {
                    Toast.makeText(host, error, Toast.LENGTH_LONG).show();
                    return;
                }
                Toast.makeText(host,
                        "Hasło kopii zapisane — kopie będą szyfrowane.",
                        Toast.LENGTH_LONG).show();
                Backup.schedule(host);
                host.recreate();
                offerDeletePlainBackups();
            });
        }).start();
    }

    void confirmRemoveBackupPassword() {
        Ui.dialog(host)
                .setTitle("Usunąć hasło kopii?")
                .setMessage("Kolejne kopie i eksporty będą jawne "
                        + "(niezaszyfrowane). Automatyczna kopia do "
                        + "wybranego folderu zostanie wstrzymana, dopóki "
                        + "nie ustawisz hasła albo nie potwierdzisz "
                        + "jawnych kopii. Istniejące zaszyfrowane kopie "
                        + "nadal wymagają obecnego hasła przy imporcie.")
                .setPositiveButton("Usuń hasło", (d, w) ->
                        AppLock.reauthenticate(host, "Usuń hasło kopii",
                                () -> {
                                    Backup.clearPassword(host);
                                    Toast.makeText(host,
                                            "Hasło kopii usunięte.",
                                            Toast.LENGTH_SHORT).show();
                                    host.recreate();
                                }))
                .setNegativeButton("Anuluj", null)
                .show();
    }

    /** Po włączeniu szyfrowania: zaproponuj usunięcie jawnych kopii. */
    void offerDeletePlainBackups() {
        new Thread(() -> {
            int plain = Backup.countPlainBackups(host);
            if (plain == 0) return;
            host.runOnUiThread(() -> Ui.dialog(host)
                    .setTitle("Usunąć stare jawne kopie?")
                    .setMessage("Na telefonie jest " + plain
                            + (plain == 1 ? " jawna kopia" : " jawnych kopii")
                            + " (niezaszyfrowanych). Nowe kopie będą "
                            + "szyfrowane hasłem. Usunąć stare jawne kopie, "
                            + "żeby nie leżały czytelne w folderze/pamięci "
                            + "aplikacji? Wiadomości w telefonie zostaną.")
                    .setPositiveButton("Usuń jawne kopie", (d, w) ->
                            new Thread(() -> {
                                Backup.DeleteResult r =
                                        Backup.deletePlainBackups(host);
                                host.runOnUiThread(() -> {
                                    Toast.makeText(host,
                                            "Usunięto jawnych kopii: "
                                                    + r.deleted
                                                    + (r.failed > 0
                                                            ? ", nie udało się: "
                                                                    + r.failed
                                                            : "")
                                                    + ".",
                                            Toast.LENGTH_LONG).show();
                                    host.settingsMaintenance.refreshStatuses();
                                });
                            }).start())
                    .setNegativeButton("Zostaw", null)
                    .show());
        }).start();
    }

    void pickBackupFolder() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            host.startActivityForResult(i, host.REQ_FOLDER);
        } catch (Exception e) {
            Toast.makeText(host, "Nie udało się otworzyć wyboru folderu.",
                    Toast.LENGTH_LONG).show();
        }
    }

    void backupNow() {
        String blocked = Backup.safPlainBlockedReason(host);
        if (blocked != null) {
            Ui.dialog(host)
                    .setTitle("Kopia do folderu wstrzymana")
                    .setMessage(blocked)
                    .setPositiveButton("Ustaw hasło kopii",
                            (d, w) -> showBackupPasswordDialog())
                    .setNegativeButton("Anuluj", null)
                    .show();
            return;
        }
        Toast.makeText(host, "Robię kopię zapasową…", Toast.LENGTH_SHORT).show();
        Backup.runAsync(host, result -> host.runOnUiThread(() -> {
            Toast.makeText(host, result, Toast.LENGTH_LONG).show();
            host.settingsMaintenance.refreshStatuses();
        }));
    }
}
