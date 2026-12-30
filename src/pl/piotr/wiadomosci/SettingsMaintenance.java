package pl.piotr.wiadomosci;

import android.content.Intent;
import android.content.pm.PackageInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.PowerManager;
import android.provider.Settings;
import android.provider.Telephony;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Statusy, bateria, ekran „O aplikacji”, reset, statystyki oraz eksport/import kopii.
 *
 * Wydzielone z SettingsActivity bez zmiany zachowania: stan i cykl życia
 * trzyma aktywność (host), ta klasa tylko buduje/obsługuje swoją część.
 */
final class SettingsMaintenance {

    private final SettingsActivity host;

    SettingsMaintenance(SettingsActivity host) {
        this.host = host;
    }

    void refreshStatuses() {
        Trash.purgeExpired(host);
        if (host.trashView != null) {
            int n = Trash.count(host);
            host.trashView.setText(n == 0
                    ? "Kosz jest pusty."
                    : "W koszu: " + n + (n == 1 ? " wpis" : " wpisów")
                            + " do przywrócenia.");
        }
        if (host.backupStatusView != null) {
            host.backupStatusView.setText(host.settingsBackup.backupStatusText());
        }
        host.settingsBackup.refreshBackupsInfo();
        if (host.folderView != null) {
            host.folderView.setText(host.settingsBackup.folderSummary());
        }
        if (host.defaultStatusView != null) {
            host.defaultStatusView.setText(Util.isDefaultSmsApp(host)
                    ? "✅ Ta aplikacja jest domyślną aplikacją SMS."
                    : "⚠ Ta aplikacja nie jest domyślną aplikacją SMS.");
        }
        if (host.batteryStatusView != null) {
            host.batteryStatusView.setText(isBatteryExempt()
                    ? "✅ Wyłączona dla tej aplikacji — powiadomienia nie będą opóźniane."
                    : "⚠ Włączona — system może opóźniać powiadomienia o SMS-ach.");
        }
    }

    boolean isBatteryExempt() {
        try {
            PowerManager pm = (PowerManager) host.getSystemService(host.POWER_SERVICE);
            return pm != null && pm.isIgnoringBatteryOptimizations(host.getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    void requestBatteryExemption() {
        if (isBatteryExempt()) {
            Toast.makeText(host, "Optymalizacja baterii jest już wyłączona dla tej aplikacji.",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            i.setData(Uri.parse("package:" + host.getPackageName()));
            host.startActivity(i);
        } catch (Exception e) {
            try {
                host.startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Exception e2) {
                Toast.makeText(host, "Nie udało się otworzyć ustawień baterii.",
                        Toast.LENGTH_LONG).show();
            }
        }
    }

    void openAppSettings() {
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            i.setData(Uri.parse("package:" + host.getPackageName()));
            host.startActivity(i);
        } catch (Exception e) {
            Toast.makeText(host, "Nie udało się otworzyć ustawień aplikacji.",
                    Toast.LENGTH_LONG).show();
        }
    }

    String appVersion() {
        try {
            PackageInfo info = host.getPackageManager().getPackageInfo(host.getPackageName(), 0);
            return info.versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    /** Ekran „O aplikacji” (Compose, AboutActivity) zamiast dawnego dialogu. */
    void showAbout() {
        host.startActivity(new Intent(host, AboutActivity.class));
    }

    void confirmReset() {
        Ui.dialog(host)
                .setTitle("Resetuj ustawienia?")
                .setMessage("Ustawienia wrócą do domyślnych. Wiadomości "
                        + "i rozmowy nie zostaną usunięte, a ustawienia "
                        + "prywatności, blokady aplikacji i kopii zapasowej "
                        + "(w tym hasło kopii i wybrany folder) zostaną "
                        + "zachowane.")
                .setPositiveButton("Resetuj", (d, w) -> {
                    Prefs.reset(host);
                    ChatBackground.clearPhoto(host);
                    Toast.makeText(host, "Ustawienia zresetowane.", Toast.LENGTH_SHORT).show();
                    host.recreate();
                })
                .setNegativeButton("Anuluj", null)
                .show();
    }

    void loadStats() {
        new Thread(() -> {
            int threads = countRows(Uri.parse("content://mms-sms/conversations?simple=true"));
            int sms = countRows(Telephony.Sms.CONTENT_URI);
            int mms = countRows(Telephony.Mms.CONTENT_URI);
            int unread = 0;
            try {
                Cursor c = host.getContentResolver().query(Telephony.Sms.CONTENT_URI,
                        new String[]{"_id"}, Telephony.Sms.READ + "=0", null, null);
                if (c != null) { unread = c.getCount(); c.close(); }
            } catch (Exception ignored) {}
            final String text = "Rozmów: " + threads + " · SMS-ów: " + sms
                    + " · MMS-ów: " + mms + " · nieprzeczytanych SMS: " + unread;
            host.runOnUiThread(() -> { if (host.statsView != null) host.statsView.setText(text); });
        }).start();
    }

    int countRows(Uri uri) {
        try {
            Cursor c = host.getContentResolver().query(uri, new String[]{"_id"}, null, null, null);
            if (c != null) {
                int n = c.getCount();
                c.close();
                return n;
            }
        } catch (Exception ignored) {}
        return 0;
    }

    void startExport() {
        // Eksport całej historii wymaga ponownej autoryzacji przy
        // włączonej blokadzie (S8).
        AppLock.reauthenticate(host, "Eksportuj kopię zapasową", () -> {
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("application/json");
            i.putExtra(Intent.EXTRA_TITLE, "wiadomosci-cewskiego-kopia.json");
            try {
                host.startActivityForResult(i, host.REQ_EXPORT);
            } catch (Exception e) {
                Toast.makeText(host, "Nie udało się otworzyć wyboru pliku.",
                        Toast.LENGTH_LONG).show();
            }
        });
    }

    void startImport() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try {
            host.startActivityForResult(i, host.REQ_IMPORT);
        } catch (Exception e) {
            Toast.makeText(host, "Nie udało się otworzyć wyboru pliku.",
                    Toast.LENGTH_LONG).show();
        }
    }

    void exportTo(Uri uri) {
        new Thread(() -> {
            try {
                BackupFormat.Backup b = MessageStore.captureAll(host);
                if (b.total() == 0) {
                    throw new Exception("brak wiadomości do wyeksportowania");
                }
                String json = BackupFormat.writeBackup(b);
                boolean encrypted = false;
                if (Backup.hasPassword(host)) {
                    char[] password = Backup.storedPassword(host);
                    if (password == null) {
                        throw new Exception("nie udało się odczytać hasła "
                                + "kopii — ustaw hasło ponownie; eksport "
                                + "jawny nie został wykonany");
                    }
                    try {
                        json = BackupCrypto.encrypt(password, json);
                        encrypted = true;
                    } finally {
                        java.util.Arrays.fill(password, '\0');
                    }
                }
                try (OutputStream out = host.getContentResolver().openOutputStream(uri)) {
                    if (out == null) throw new Exception("brak dostępu do pliku");
                    out.write(json.getBytes(StandardCharsets.UTF_8));
                }
                final boolean wasEncrypted = encrypted;
                host.runOnUiThread(() -> Toast.makeText(host,
                        "Wyeksportowano " + b.sms.size() + " SMS i "
                                + b.mms.size() + " MMS"
                                + (wasEncrypted
                                        ? " (plik zaszyfrowany hasłem kopii)."
                                        : " (plik JAWNY — każdy z dostępem "
                                                + "do niego odczyta wiadomości)."),
                        Toast.LENGTH_LONG).show());
            } catch (Throwable e) {
                host.runOnUiThread(() -> Toast.makeText(host,
                        "Eksport nie powiódł się: " + e.getMessage(),
                        Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    void importFrom(Uri uri) {
        if (!Util.isDefaultSmsApp(host)) {
            Toast.makeText(host,
                    "Import działa, gdy aplikacja jest domyślną aplikacją SMS.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        new Thread(() -> {
            try {
                String content;
                try (InputStream in = host.getContentResolver().openInputStream(uri)) {
                    if (in == null) throw new Exception("brak dostępu do pliku");
                    ByteArrayOutputStream buf = new ByteArrayOutputStream();
                    byte[] chunk = new byte[65536];
                    int total = 0;
                    int n;
                    while ((n = in.read(chunk)) > 0) {
                        total += n;
                        // Kopia z MMS-ami (zdjęcia base64) bywa duża.
                        if (total > 100 * 1024 * 1024) {
                            throw new Exception("plik jest za duży (ponad 100 MB)");
                        }
                        buf.write(chunk, 0, n);
                    }
                    content = buf.toString("UTF-8");
                }
                if (BackupCrypto.isEncrypted(content)) {
                    host.runOnUiThread(() -> askImportPassword(content));
                } else {
                    // Stara jawna kopia v1/v2: import z ostrzeżeniem.
                    BackupFormat.Backup backup = parseImport(content);
                    host.runOnUiThread(() -> confirmImport(backup, false));
                }
            } catch (Throwable e) {
                // Też StackOverflowError/OutOfMemoryError ze złośliwego
                // pliku (S4) — komunikat zamiast crasha.
                host.runOnUiThread(() -> Toast.makeText(host,
                        "Import nie powiódł się: " + e.getMessage(),
                        Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    /** Parsowanie kopii z walidacją; błąd = wyjątek, zero częściowego importu. */
    BackupFormat.Backup parseImport(String json) throws Exception {
        BackupFormat.Backup backup = BackupFormat.readBackup(json);
        if (backup.sms.isEmpty() && backup.mms.isEmpty()) {
            throw new Exception("w pliku nie ma wiadomości");
        }
        return backup;
    }

    /** Dialog hasła dla zaszyfrowanej kopii v3. */
    void askImportPassword(String content) {
        EditText field = host.settingsBackup.passwordField("Hasło kopii zapasowej");
        LinearLayout form = new LinearLayout(host);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(Util.dp(host, 16), Util.dp(host, 6),
                Util.dp(host, 20), 0);
        form.addView(field);
        Ui.dialog(host)
                .setTitle("Kopia zaszyfrowana hasłem")
                .setMessage("Ten plik kopii jest zaszyfrowany. Podaj hasło "
                        + "ustawione przy tworzeniu kopii.")
                .setView(form)
                .setPositiveButton("Odszyfruj", (d, w) -> {
                    char[] password = field.getText().toString().toCharArray();
                    new Thread(() -> {
                        try {
                            String json = BackupCrypto.decrypt(password, content);
                            BackupFormat.Backup backup = parseImport(json);
                            host.runOnUiThread(() -> confirmImport(backup, true));
                        } catch (Throwable e) {
                            host.runOnUiThread(() -> Ui.dialog(host)
                                    .setTitle("Import nie powiódł się")
                                    .setMessage(e.getMessage()
                                            + "\n\nNic nie zostało "
                                            + "zaimportowane.")
                                    .setPositiveButton("Spróbuj ponownie",
                                            (d2, w2) -> askImportPassword(content))
                                    .setNegativeButton("Anuluj", null)
                                    .show());
                        } finally {
                            java.util.Arrays.fill(password, '\0');
                        }
                    }).start();
                })
                .setNegativeButton("Anuluj", null)
                .show();
    }

    void confirmImport(BackupFormat.Backup backup, boolean encrypted) {
        long min = Long.MAX_VALUE, max = 0;
        for (BackupFormat.SmsMsg m : backup.sms) {
            if (m.date > 0) { min = Math.min(min, m.date); max = Math.max(max, m.date); }
        }
        for (BackupFormat.MmsMsg m : backup.mms) {
            if (m.date > 0) { min = Math.min(min, m.date); max = Math.max(max, m.date); }
        }
        String range = max > 0
                ? "\nZakres dat: " + Util.formatDateTime(min)
                        + " – " + Util.formatDateTime(max) + "."
                : "";
        String warning = encrypted
                ? ""
                : "\n\n⚠ To jawna (niezaszyfrowana) kopia w starym "
                        + "formacie. Plik mógł zostać spreparowany — "
                        + "wiadomości z importu będą wyglądać jak prawdziwe, "
                        + "także jako wysłane przez Ciebie. Importuj tylko "
                        + "własne kopie z zaufanego źródła.";
        Ui.dialog(host)
                .setTitle("Importować kopię?")
                .setMessage("Plik zawiera " + backup.sms.size() + " SMS i "
                        + backup.mms.size() + " MMS." + range
                        + "\nWiadomości już obecne w telefonie zostaną "
                        + "pominięte." + warning)
                .setPositiveButton("Importuj", (d, w) -> doImport(backup))
                .setNegativeButton("Anuluj", null)
                .show();
    }

    void doImport(BackupFormat.Backup backup) {
        new Thread(() -> {
            try {
                MessageStore.RestoreResult r =
                        MessageStore.restore(host, backup.sms, backup.mms);
                host.runOnUiThread(() -> Toast.makeText(host,
                        "Zaimportowano " + r.imported + " wiadomości, pominięto "
                                + r.skipped + " (już były w telefonie).",
                        Toast.LENGTH_LONG).show());
            } catch (Throwable e) {
                host.runOnUiThread(() -> Toast.makeText(host,
                        "Import nie powiódł się: " + e.getMessage(),
                        Toast.LENGTH_LONG).show());
            }
        }).start();
    }
}
