package pl.piotr.wiadomosci;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Automatyczna kopia zapasowa SMS+MMS do pliku JSON (format BackupFormat,
 * ten sam co eksport/import), opcjonalnie zaszyfrowana hasłem
 * użytkownika (format v3, BackupCrypto). Kopia trafia wyłącznie
 * lokalnie: do folderu wybranego przez użytkownika (Storage Access
 * Framework) albo — bez wyboru — do pamięci aplikacji. Nic nie jest
 * wysyłane w sieć.
 *
 * Bezpieczeństwo (audyt W2/H5/H6/H18):
 * - nowi użytkownicy: automatyczna kopia domyślnie WYŁĄCZONA;
 * - jawna kopia w wybranym folderze SAF powstaje tylko przy świadomej
 *   zgodzie (Prefs.BACKUP_PLAIN_OK) albo po ustawieniu hasła — inaczej
 *   automatyczna kopia do folderu jest wstrzymana z komunikatem;
 *   kopia do prywatnej pamięci aplikacji działa jak dotąd;
 * - pusta/podejrzana kopia (0 wiadomości, brak READ_SMS/roli, błąd
 *   odczytu) nie rotuje plików i nie aktualizuje daty ostatniej kopii,
 *   tylko zapisuje błąd;
 * - zapis jest atomowy (plik tymczasowy + rename lokalnie; w SAF zapis
 *   do dokumentu tymczasowego, walidacja odczytu i rename), a rotacja
 *   następuje dopiero po walidacji nowej kopii;
 * - harmonogram to trwały (persisted) job JobScheduler, którego nie
 *   przestawiamy bez potrzeby.
 */
public final class Backup {
    private Backup() {}

    /** Ile kopii zachowywać (indeks zapisywany w Prefs.BACKUP_KEEP). */
    public static final int[] KEEP_OPTIONS = {3, 7, 14, 30};
    /** Prefiks nowych kopii (v0.30.0: Cewski zamiast Cewskiego). */
    public static final String FILE_PREFIX = "wiadomosci-cewskiego-kopia-";
    /** Prefiks kopii sprzed v0.30.0 — nadal rozpoznawany przy liście,
     * rotacji i usuwaniu, żeby stare kopie nie zostały osierocone. */
    static final String LEGACY_FILE_PREFIX = "wiadomosci-piotra-kopia-";

    /** Czy nazwa pliku jest kopią tej aplikacji (nowy albo dawny prefiks). */
    static boolean isBackupFileName(String name) {
        return name != null && name.endsWith(".json")
                && (name.startsWith(FILE_PREFIX)
                        || name.startsWith(LEGACY_FILE_PREFIX));
    }
    private static final int JOB_ID = 1101;
    private static final AtomicBoolean RUNNING = new AtomicBoolean(false);
    private static final String KEYSTORE_ALIAS = "wiadomosci-kopia-haslo";

    /**
     * Czy automatyczna kopia jest włączona. Brak zapisanego ustawienia
     * u nowego użytkownika = wyłączona. Wyjątek migracyjny: kto ma już
     * wybrany folder kopii albo wykonaną kopię, miał ją włączoną
     * domyślnie w starszej wersji — nie wyłączamy mu jej po cichu
     * (jawne kopie do folderu i tak wstrzymuje safPlainBlockedReason).
     */
    public static boolean autoEnabled(Context ctx) {
        if (Prefs.has(ctx, Prefs.BACKUP_AUTO)) {
            return Prefs.getBool(ctx, Prefs.BACKUP_AUTO, false);
        }
        return !folderUri(ctx).isEmpty() || lastBackupAt(ctx) > 0;
    }

    /** Okres kopii w ms: 0 = codziennie, 1 = co tydzień. */
    public static long intervalMs(Context ctx) {
        int freq = Prefs.getInt(ctx, Prefs.BACKUP_FREQ, 0);
        return (freq == 1 ? 7L : 1L) * 24L * 60L * 60L * 1000L;
    }

    public static int keepCount(Context ctx) {
        int idx = Prefs.getInt(ctx, Prefs.BACKUP_KEEP, 1);
        if (idx < 0 || idx >= KEEP_OPTIONS.length) idx = 1;
        return KEEP_OPTIONS[idx];
    }

    /** Czy ustawione jest hasło szyfrowania kopii. */
    public static boolean hasPassword(Context ctx) {
        String wrapped = Prefs.getString(ctx, Prefs.BACKUP_PWD_WRAPPED, "");
        return wrapped != null && !wrapped.isEmpty();
    }

    /** Czy użytkownik świadomie zgodził się na jawne kopie w folderze. */
    public static boolean plainFolderConsent(Context ctx) {
        return Prefs.getBool(ctx, Prefs.BACKUP_PLAIN_OK, false);
    }

    /**
     * Powód wstrzymania kopii do wybranego folderu SAF albo null, gdy
     * kopia może powstać. Jawny plik poza piaskownicą aplikacji wymaga
     * hasła albo świadomej zgody użytkownika.
     */
    public static String safPlainBlockedReason(Context ctx) {
        if (folderUri(ctx).isEmpty() || hasPassword(ctx)
                || plainFolderConsent(ctx)) {
            return null;
        }
        return "Automatyczna kopia do wybranego folderu jest wstrzymana:"
                + " plik kopii byłby jawny (niezaszyfrowany) i czytelny"
                + " dla każdego z dostępem do folderu. Ustaw hasło kopii"
                + " albo potwierdź jawne kopie w ustawieniach"
                + " (Dane i kopia zapasowa).";
    }

    public static long lastBackupAt(Context ctx) {
        return Prefs.sp(ctx).getLong(Prefs.BACKUP_LAST, 0);
    }

    public static String lastError(Context ctx) {
        return Prefs.getString(ctx, Prefs.BACKUP_ERROR, "");
    }

    public static String folderUri(Context ctx) {
        return Prefs.getString(ctx, Prefs.BACKUP_FOLDER, "");
    }

    /**
     * Planuje okresowe zadanie kopii (albo je kasuje, gdy automatyczna
     * kopia jest wyłączona). Zadanie jest trwałe (setPersisted), więc
     * przetrwa restart telefonu; istniejącego zadania o tym samym
     * interwale nie przestawiamy, żeby nie przesuwać jego okna (H5).
     * Wywoływać przy starcie i po zmianie ustawień.
     */
    public static void schedule(Context ctx) {
        try {
            JobScheduler js = (JobScheduler) ctx.getSystemService(
                    Context.JOB_SCHEDULER_SERVICE);
            if (js == null) return;
            if (!autoEnabled(ctx)) {
                if (js.getPendingJob(JOB_ID) != null) js.cancel(JOB_ID);
                return;
            }
            JobInfo existing = js.getPendingJob(JOB_ID);
            if (existing != null && existing.isPersisted()
                    && existing.getIntervalMillis() == intervalMs(ctx)) {
                return; // harmonogram już działa — nie przestawiamy
            }
            JobInfo job = new JobInfo.Builder(JOB_ID,
                    new ComponentName(ctx, BackupJobService.class))
                    .setPeriodic(intervalMs(ctx))
                    .setPersisted(true)
                    .setRequiresBatteryNotLow(true)
                    .build();
            js.schedule(job);
        } catch (Exception ignored) {}
    }

    /**
     * Przy otwarciu aplikacji: jeśli termin kopii minął (np. telefon był
     * wyłączony albo zadanie nie przetrwało restartu), robi kopię w tle.
     */
    public static void maybeRunIfDue(Context ctx) {
        schedule(ctx);
        Trash.purgeExpired(ctx);
        if (!autoEnabled(ctx)) return;
        if (!BackupFormat.backupDue(lastBackupAt(ctx),
                System.currentTimeMillis(), intervalMs(ctx))) return;
        runAsync(ctx, null, true);
    }

    /** Kopia ręczna w tle; callback (może być null) dostaje wynik. */
    public static void runAsync(Context ctx,
                                java.util.function.Consumer<String> done) {
        runAsync(ctx, done, false);
    }

    /**
     * Kopia w tle (automatyczna albo ręczna). Równoległe kopie są
     * wykluczone przez AtomicBoolean (H18).
     */
    public static void runAsync(Context ctx,
                                java.util.function.Consumer<String> done,
                                boolean automatic) {
        if (!RUNNING.compareAndSet(false, true)) {
            if (done != null) done.accept("Kopia zapasowa już się wykonuje…");
            return;
        }
        Context app = ctx.getApplicationContext();
        new Thread(() -> {
            String result;
            try {
                result = doBackupInternal(app, automatic);
            } catch (Throwable e) {
                result = "Kopia nie powiodła się: " + e.getMessage();
                saveError(app, result);
            } finally {
                RUNNING.set(false);
            }
            if (done != null) done.accept(result);
        }).start();
    }

    /**
     * Wykonuje kopię ręczną synchronicznie (wołać poza wątkiem UI).
     * Zwraca komunikat po polsku; przy błędzie rzuca wyjątek i zapisuje
     * go w Prefs.BACKUP_ERROR, bez rotacji i bez aktualizacji daty.
     */
    public static String doBackup(Context ctx) throws Exception {
        if (!RUNNING.compareAndSet(false, true)) {
            throw new Exception("Kopia zapasowa już się wykonuje…");
        }
        try {
            return doBackupInternal(ctx, false);
        } finally {
            RUNNING.set(false);
        }
    }

    private static String doBackupInternal(Context ctx, boolean automatic)
            throws Exception {
        try {
            return doBackupChecked(ctx, automatic);
        } catch (Exception e) {
            // Błąd jest widoczny w ustawieniach; data ostatniej kopii
            // i rotacja pozostają nietknięte (H6/H18).
            saveError(ctx, "Kopia nie powiodła się: " + e.getMessage());
            throw e;
        }
    }

    private static String doBackupChecked(Context ctx, boolean automatic)
            throws Exception {
        if (!Util.hasPerm(ctx, android.Manifest.permission.READ_SMS)) {
            throw new Exception("brak uprawnienia do odczytu SMS"
                    + " — kopia wstrzymana, poprzednie kopie zachowane");
        }
        if (automatic && !Util.isDefaultSmsApp(ctx)) {
            throw new Exception("aplikacja nie jest domyślną aplikacją SMS"
                    + " — automatyczna kopia wstrzymana,"
                    + " poprzednie kopie zachowane");
        }
        String folder = folderUri(ctx);
        boolean toFolder = folder != null && !folder.isEmpty();
        if (toFolder) {
            String blocked = safPlainBlockedReason(ctx);
            if (blocked != null) throw new Exception(blocked);
        }
        // Ścisły odczyt: błąd providera/uprawnień rzuca wyjątkiem
        // zamiast dawać pustą listę (H6).
        BackupFormat.Backup b = MessageStore.captureAll(ctx);
        int total = b.total();
        if (total == 0) {
            long previous = Prefs.sp(ctx).getLong(Prefs.BACKUP_LAST_COUNT, 0);
            throw new Exception(previous > 0 || lastBackupAt(ctx) > 0
                    ? "odczytano 0 wiadomości, choć poprzednia kopia miała"
                            + " ich " + previous + " — kopia podejrzana,"
                            + " poprzednie kopie zachowane"
                    : "brak wiadomości do skopiowania"
                            + " — kopia nie została zapisana");
        }
        String plainJson = BackupFormat.writeBackup(b);
        String content = plainJson;
        boolean encrypted = false;
        if (hasPassword(ctx)) {
            char[] password = storedPassword(ctx);
            if (password == null) {
                // Nigdy nie zapisujemy jawnej kopii w zastępstwie.
                throw new Exception("nie udało się odczytać hasła kopii"
                        + " z bezpiecznego magazynu — ustaw hasło ponownie"
                        + " w ustawieniach");
            }
            try {
                content = BackupCrypto.encrypt(password, plainJson);
                encrypted = true;
            } finally {
                java.util.Arrays.fill(password, '\0');
            }
        }
        String name = FILE_PREFIX + new SimpleDateFormat("yyyyMMdd-HHmmss-SSS",
                Locale.US).format(new Date()) + ".json";
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        if (toFolder) {
            writeToTreeValidated(ctx, Uri.parse(folder), name, bytes,
                    encrypted, total);
            rotateTree(ctx, Uri.parse(folder));
        } else {
            File dir = localDir(ctx);
            if (!dir.exists()) dir.mkdirs();
            writeLocalAtomic(dir, name, bytes, encrypted, total);
            rotateLocal(ctx, dir);
        }
        // Dopiero po zapisie i walidacji: data, liczba i czyszczenie błędu.
        SharedPreferences.Editor e = Prefs.sp(ctx).edit();
        e.putLong(Prefs.BACKUP_LAST, System.currentTimeMillis());
        e.putLong(Prefs.BACKUP_LAST_COUNT, total);
        e.putString(Prefs.BACKUP_ERROR, "");
        e.apply();
        return "Zapisano kopię: " + b.sms.size() + " SMS, " + b.mms.size()
                + " MMS (" + name + ")"
                + (encrypted ? ", zaszyfrowaną hasłem." : ".");
    }

    /** Walidacja treści kopii przed rotacją: format i liczba wiadomości. */
    private static void validateContent(String content, boolean encrypted,
                                        int expectedTotal) throws Exception {
        if (encrypted) {
            if (!BackupCrypto.isEncrypted(content)) {
                throw new Exception("walidacja zaszyfrowanej kopii"
                        + " nie powiodła się");
            }
            return;
        }
        BackupFormat.Backup parsed = BackupFormat.readBackup(content);
        if (parsed.total() != expectedTotal) {
            throw new Exception("walidacja kopii nie powiodła się"
                    + " (liczba wiadomości się nie zgadza)");
        }
    }

    /**
     * Zapis lokalny atomowo: plik tymczasowy w tym samym katalogu,
     * walidacja odczytu i rename na nazwę docelową (H18).
     */
    private static void writeLocalAtomic(File dir, String name, byte[] bytes,
                                         boolean encrypted, int total)
            throws Exception {
        File tmp = new File(dir, name + ".tmp");
        File target = new File(dir, name);
        try {
            Files.write(tmp.toPath(), bytes);
            String readBack = new String(Files.readAllBytes(tmp.toPath()),
                    StandardCharsets.UTF_8);
            validateContent(readBack, encrypted, total);
            try {
                Files.move(tmp.toPath(), target.toPath(),
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            } catch (Exception atomicFailed) {
                Files.move(tmp.toPath(), target.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception e) {
            try { tmp.delete(); } catch (Exception ignored) {}
            throw e;
        }
    }

    private static void saveError(Context ctx, String error) {
        Prefs.putString(ctx, Prefs.BACKUP_ERROR, error == null ? "" : error);
    }

    // ------------------------------------------------------------------
    // Folder użytkownika (SAF) i rotacja
    // ------------------------------------------------------------------

    /**
     * Zapis do folderu SAF: najpierw dokument tymczasowy, potem odczyt
     * zwrotny i walidacja, na końcu rename na nazwę docelową. Rotacja
     * następuje dopiero po powrocie z tej metody, więc ucięty zapis
     * nigdy nie wypiera dobrych kopii (H18).
     */
    private static void writeToTreeValidated(Context ctx, Uri treeUri,
                                             String name, byte[] bytes,
                                             boolean encrypted, int total)
            throws Exception {
        String treeId = DocumentsContract.getTreeDocumentId(treeUri);
        Uri parent = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeId);
        String tmpName = name + ".tmp";
        Uri doc = DocumentsContract.createDocument(
                ctx.getContentResolver(), parent, "application/json", tmpName);
        if (doc == null) throw new Exception("nie udało się utworzyć pliku w folderze");
        try {
            try (OutputStream out = ctx.getContentResolver().openOutputStream(doc)) {
                if (out == null) throw new Exception("brak dostępu do pliku kopii");
                out.write(bytes);
                out.flush();
            }
            // Walidacja: odczytujemy zapisany dokument i sprawdzamy treść.
            String readBack;
            try (InputStream in = ctx.getContentResolver().openInputStream(doc)) {
                if (in == null) throw new Exception("nie udało się zweryfikować kopii w folderze");
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                byte[] chunk = new byte[65536];
                int n;
                while ((n = in.read(chunk)) > 0) buf.write(chunk, 0, n);
                readBack = buf.toString("UTF-8");
            }
            if (readBack.getBytes(StandardCharsets.UTF_8).length != bytes.length) {
                throw new Exception("zapis kopii w folderze jest niekompletny");
            }
            validateContent(readBack, encrypted, total);
            Uri renamed = DocumentsContract.renameDocument(
                    ctx.getContentResolver(), doc, name);
            if (renamed == null) {
                throw new Exception("nie udało się zakończyć zapisu kopii w folderze");
            }
        } catch (Exception e) {
            try {
                DocumentsContract.deleteDocument(ctx.getContentResolver(), doc);
            } catch (Exception ignored) {}
            throw e;
        }
    }

    /** Lista plików kopii w folderze SAF: [nazwa, documentId]. */
    private static List<String[]> listTreeBackups(Context ctx, Uri treeUri) {
        List<String[]> out = new ArrayList<>();
        try {
            String treeId = DocumentsContract.getTreeDocumentId(treeUri);
            Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(
                    treeUri, treeId);
            Cursor c = ctx.getContentResolver().query(children,
                    new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                            DocumentsContract.Document.COLUMN_DISPLAY_NAME},
                    null, null, null);
            if (c != null) {
                try {
                    while (c.moveToNext()) {
                        String id = c.getString(0);
                        String name = c.getString(1);
                        if (isBackupFileName(name)) {
                            out.add(new String[]{name, id});
                        }
                    }
                } finally { c.close(); }
            }
        } catch (Exception ignored) {}
        Collections.sort(out, (a, b) -> BackupFormat.compareBackupNames(a[0], b[0]));
        return out;
    }

    private static void rotateTree(Context ctx, Uri treeUri) {
        List<String[]> files = listTreeBackups(ctx, treeUri);
        List<String> names = new ArrayList<>();
        for (String[] f : files) names.add(f[0]);
        List<String> remove = BackupFormat.filesToRotate(names, keepCount(ctx));
        for (String[] f : files) {
            if (remove.contains(f[0])) {
                try {
                    Uri doc = DocumentsContract.buildDocumentUriUsingTree(treeUri, f[1]);
                    DocumentsContract.deleteDocument(ctx.getContentResolver(), doc);
                } catch (Exception ignored) {}
            }
        }
    }

    // ------------------------------------------------------------------
    // Lista i usuwanie kopii (Ustawienia → Dane i kopia zapasowa)
    // ------------------------------------------------------------------

    /** Jedna istniejąca kopia zapasowa (pamięć aplikacji albo folder SAF). */
    public static final class BackupFile {
        public String name = "";
        public long size;          // bajty, -1 gdy nieznany
        public long modified;      // ms, 0 gdy nieznana
        public boolean inFolder;   // true: wybrany folder, false: pamięć aplikacji
        public String documentId = ""; // dla SAF
        public String path = "";       // dla pliku lokalnego
    }

    /** Wynik usuwania kopii. */
    public static final class DeleteResult {
        public int deleted;
        public int failed;
        public long freedBytes;
    }

    private static File localDir(Context ctx) {
        return new File(ctx.getFilesDir(), "kopie");
    }

    /**
     * Wszystkie kopie: z pamięci aplikacji i z wybranego folderu
     * (mogą istnieć w obu miejscach, np. po zmianie folderu).
     * Sortowane od najnowszej (nazwa zawiera datę). Wołać poza UI.
     */
    public static List<BackupFile> listBackups(Context ctx) {
        List<BackupFile> out = new ArrayList<>();
        File[] files = localDir(ctx).listFiles((d, name) ->
                isBackupFileName(name));
        if (files != null) {
            for (File f : files) {
                BackupFile b = new BackupFile();
                b.name = f.getName();
                b.size = f.length();
                b.modified = f.lastModified();
                b.inFolder = false;
                b.path = f.getAbsolutePath();
                out.add(b);
            }
        }
        String folder = folderUri(ctx);
        if (folder != null && !folder.isEmpty()) {
            try {
                Uri treeUri = Uri.parse(folder);
                String treeId = DocumentsContract.getTreeDocumentId(treeUri);
                Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(
                        treeUri, treeId);
                Cursor c = ctx.getContentResolver().query(children,
                        new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                                DocumentsContract.Document.COLUMN_SIZE,
                                DocumentsContract.Document.COLUMN_LAST_MODIFIED},
                        null, null, null);
                if (c != null) {
                    try {
                        while (c.moveToNext()) {
                            String name = c.getString(1);
                            if (!isBackupFileName(name)) continue;
                            BackupFile b = new BackupFile();
                            b.name = name;
                            b.documentId = c.getString(0) == null ? "" : c.getString(0);
                            b.size = c.isNull(2) ? -1 : c.getLong(2);
                            b.modified = c.isNull(3) ? 0 : c.getLong(3);
                            b.inFolder = true;
                            out.add(b);
                        }
                    } finally { c.close(); }
                }
            } catch (Exception ignored) {}
        }
        Collections.sort(out, (a, b) -> BackupFormat.compareBackupNames(b.name, a.name));
        return out;
    }

    /** Usuwa jedną kopię; true, gdy się udało. Wołać poza UI. */
    public static boolean deleteBackup(Context ctx, BackupFile b) {
        try {
            if (b.inFolder) {
                Uri treeUri = Uri.parse(folderUri(ctx));
                Uri doc = DocumentsContract.buildDocumentUriUsingTree(
                        treeUri, b.documentId);
                return DocumentsContract.deleteDocument(
                        ctx.getContentResolver(), doc);
            }
            return new File(b.path).delete();
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Usuwa wszystkie kopie z pamięci aplikacji i wybranego folderu.
     * Gdy nic nie zostało, czyści datę ostatniej kopii i błąd.
     * Wołać poza UI.
     */
    public static DeleteResult deleteAllBackups(Context ctx) {
        DeleteResult r = new DeleteResult();
        for (BackupFile b : listBackups(ctx)) {
            if (deleteBackup(ctx, b)) {
                r.deleted++;
                if (b.size > 0) r.freedBytes += b.size;
            } else {
                r.failed++;
            }
        }
        if (listBackups(ctx).isEmpty()) {
            Prefs.sp(ctx).edit()
                    .putLong(Prefs.BACKUP_LAST, 0)
                    .putString(Prefs.BACKUP_ERROR, "")
                    .apply();
        }
        return r;
    }

    /** Czytelny rozmiar pliku, np. „1,2 MB”. */
    public static String formatSize(long bytes) {
        if (bytes < 0) return "rozmiar nieznany";
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) {
            return String.format(Locale.getDefault(), "%.0f KB", bytes / 1024.0);
        }
        return String.format(Locale.getDefault(), "%.1f MB",
                bytes / (1024.0 * 1024.0));
    }

    private static void rotateLocal(Context ctx, File dir) {
        File[] files = dir.listFiles((d, name) ->
                isBackupFileName(name));
        if (files == null) return;
        List<String> names = new ArrayList<>();
        for (File f : files) names.add(f.getName());
        Collections.sort(names, BackupFormat::compareBackupNames);
        for (String name : BackupFormat.filesToRotate(names, keepCount(ctx))) {
            try { new File(dir, name).delete(); } catch (Exception ignored) {}
        }
    }

    // ------------------------------------------------------------------
    // Hasło kopii: opakowane kluczem Android Keystore
    // ------------------------------------------------------------------
    //
    // Hasło NIE jest przechowywane jawnie. Do automatycznych kopii
    // trzymamy je zaszyfrowane kluczem AES/GCM z Android Keystore
    // (bez wymogu biometrii, żeby kopia w tle działała bez pytania).
    // Kompromis: kto ma odblokowany telefon i dostęp do danych
    // aplikacji, może wykonać kopię; natomiast plik kopii poza
    // telefonem (folder, karta SD, chmura) wymaga hasła i bez niego
    // jest bezużyteczny. Zmiana telefonu = import hasłem, Keystore
    // starego telefonu nie jest potrzebny.

    /**
     * Ustawia/zmienia hasło kopii. Zwraca komunikat błędu albo null.
     * Wołać poza wątkiem UI (Keystore bywa wolny).
     */
    public static String setPassword(Context ctx, char[] password) {
        if (password == null || password.length == 0) {
            return "Hasło nie może być puste.";
        }
        try {
            SecretKey key = keystoreKey(true);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key);
            byte[] iv = cipher.getIV();
            byte[] plain = new String(password)
                    .getBytes(StandardCharsets.UTF_8);
            byte[] wrapped = cipher.doFinal(plain);
            java.util.Arrays.fill(plain, (byte) 0);
            String stored = android.util.Base64.encodeToString(
                    iv, android.util.Base64.NO_WRAP) + ":"
                    + android.util.Base64.encodeToString(
                    wrapped, android.util.Base64.NO_WRAP);
            Prefs.putString(ctx, Prefs.BACKUP_PWD_WRAPPED, stored);
            return null;
        } catch (Exception e) {
            return "Nie udało się zapisać hasła kopii: " + e.getMessage();
        }
    }

    /** Usuwa hasło kopii (kolejne kopie będą jawne). */
    public static void clearPassword(Context ctx) {
        Prefs.sp(ctx).edit().remove(Prefs.BACKUP_PWD_WRAPPED).apply();
        try {
            java.security.KeyStore ks = java.security.KeyStore
                    .getInstance("AndroidKeyStore");
            ks.load(null);
            if (ks.containsAlias(KEYSTORE_ALIAS)) {
                ks.deleteEntry(KEYSTORE_ALIAS);
            }
        } catch (Exception ignored) {}
    }

    /**
     * Hasło kopii odpakowane z Keystore albo null, gdy nie ustawione
     * lub niedostępne. Wywołujący czyści zwróconą tablicę po użyciu.
     */
    public static char[] storedPassword(Context ctx) {
        String stored = Prefs.getString(ctx, Prefs.BACKUP_PWD_WRAPPED, "");
        if (stored == null || stored.isEmpty()) return null;
        try {
            int colon = stored.indexOf(':');
            if (colon <= 0) return null;
            byte[] iv = android.util.Base64.decode(
                    stored.substring(0, colon), android.util.Base64.NO_WRAP);
            byte[] wrapped = android.util.Base64.decode(
                    stored.substring(colon + 1), android.util.Base64.NO_WRAP);
            SecretKey key = keystoreKey(false);
            if (key == null) return null;
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key,
                    new GCMParameterSpec(128, iv));
            byte[] plain = cipher.doFinal(wrapped);
            char[] password = new String(plain, StandardCharsets.UTF_8)
                    .toCharArray();
            java.util.Arrays.fill(plain, (byte) 0);
            return password;
        } catch (Exception e) {
            return null;
        }
    }

    private static SecretKey keystoreKey(boolean create) throws Exception {
        java.security.KeyStore ks = java.security.KeyStore
                .getInstance("AndroidKeyStore");
        ks.load(null);
        java.security.Key existing = ks.getKey(KEYSTORE_ALIAS, null);
        if (existing instanceof SecretKey) return (SecretKey) existing;
        if (!create) return null;
        KeyGenerator generator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(KEYSTORE_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                // Bez wymogu biometrii: automatyczna kopia w tle ma
                // działać bez odblokowywania (kompromis opisany wyżej).
                .setUserAuthenticationRequired(false)
                .build());
        return generator.generateKey();
    }

    // ------------------------------------------------------------------
    // Jawne kopie (po włączeniu szyfrowania)
    // ------------------------------------------------------------------

    /** Czy plik kopii jest jawny (niezaszyfrowany). Wołać poza UI. */
    public static boolean isPlainBackup(Context ctx, BackupFile b) {
        String head = readBackupHead(ctx, b);
        return head == null || !BackupCrypto.isEncrypted(head);
    }

    /** Liczba jawnych kopii (pamięć aplikacji + folder). Wołać poza UI. */
    public static int countPlainBackups(Context ctx) {
        int n = 0;
        for (BackupFile b : listBackups(ctx)) {
            if (isPlainBackup(ctx, b)) n++;
        }
        return n;
    }

    /**
     * Usuwa jawne kopie, zostawia zaszyfrowane — proponowane po
     * włączeniu szyfrowania hasłem. Wołać poza UI.
     */
    public static DeleteResult deletePlainBackups(Context ctx) {
        DeleteResult r = new DeleteResult();
        for (BackupFile b : listBackups(ctx)) {
            if (!isPlainBackup(ctx, b)) continue;
            if (deleteBackup(ctx, b)) {
                r.deleted++;
                if (b.size > 0) r.freedBytes += b.size;
            } else {
                r.failed++;
            }
        }
        return r;
    }

    /** Początek pliku kopii (do wykrycia formatu v3) albo null. */
    private static String readBackupHead(Context ctx, BackupFile b) {
        try {
            InputStream in;
            if (b.inFolder) {
                Uri treeUri = Uri.parse(folderUri(ctx));
                Uri doc = DocumentsContract.buildDocumentUriUsingTree(
                        treeUri, b.documentId);
                in = ctx.getContentResolver().openInputStream(doc);
            } else {
                in = new java.io.FileInputStream(new File(b.path));
            }
            if (in == null) return null;
            try {
                byte[] buf = new byte[8192];
                int n = in.read(buf);
                if (n <= 0) return "";
                return new String(buf, 0, n, StandardCharsets.UTF_8);
            } finally {
                in.close();
            }
        } catch (Exception e) {
            return null;
        }
    }
}
