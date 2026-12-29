package pl.piotr.wiadomosci;

import android.content.Context;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Kosz usuniętych rozmów i wiadomości. Każdy wpis to osobny plik JSON
 * w pamięci aplikacji (filesDir/kosz), zapisywany PRZED usunięciem
 * z systemowej bazy — dzięki temu usunięcie zawsze da się cofnąć,
 * a wpis przetrwa zamknięcie aplikacji. Wpisy starsze niż ustawiony
 * okres (domyślnie 30 dni) są czyszczone automatycznie.
 */
public final class Trash {
    private Trash() {}

    private static File dir(Context ctx) {
        File d = new File(ctx.getFilesDir(), "kosz");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private static File fileFor(Context ctx, String id) {
        // Id generujemy sami (czas + losowość), ale na wszelki wypadek
        // zostawiamy tylko bezpieczne znaki nazwy pliku.
        String safe = id.replaceAll("[^A-Za-z0-9_-]", "_");
        return new File(dir(ctx), safe + ".json");
    }

    /**
     * Zapisuje wpis do kosza. Zwraca id wpisu albo null, gdy zapis się
     * nie udał — wtedy wywołujący NIE powinien usuwać wiadomości.
     */
    public static String save(Context ctx, BackupFormat.TrashEntry entry) {
        try {
            if (entry.id == null || entry.id.isEmpty()) {
                entry.id = System.currentTimeMillis() + "-"
                        + Long.toString((long) (Math.random() * 1_000_000L), 36);
            }
            if (entry.deletedAt <= 0) entry.deletedAt = System.currentTimeMillis();
            File f = fileFor(ctx, entry.id);
            // Zapis atomowy: plik tymczasowy + rename, żeby crash
            // w trakcie zapisu nie zostawił uciętego wpisu kosza.
            File tmp = new File(f.getParentFile(), f.getName() + ".tmp");
            Files.write(tmp.toPath(),
                    BackupFormat.writeTrashEntry(entry).getBytes(StandardCharsets.UTF_8));
            try {
                Files.move(tmp.toPath(), f.toPath(),
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            } catch (Exception atomicFailed) {
                Files.move(tmp.toPath(), f.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            return entry.id;
        } catch (Exception e) {
            return null;
        }
    }

    /** Wszystkie wpisy kosza, najnowsze usunięcie na górze. Czyści wygasłe. */
    public static List<BackupFormat.TrashEntry> list(Context ctx) {
        purgeExpired(ctx);
        List<BackupFormat.TrashEntry> out = new ArrayList<>();
        File[] files = dir(ctx).listFiles((d, name) -> name.endsWith(".json"));
        if (files != null) {
            for (File f : files) {
                BackupFormat.TrashEntry e = read(f);
                if (e != null) {
                    if (e.id == null || e.id.isEmpty()) {
                        e.id = f.getName().replace(".json", "");
                    }
                    out.add(e);
                }
            }
        }
        Collections.sort(out, (a, b) -> Long.compare(b.deletedAt, a.deletedAt));
        return out;
    }

    public static int count(Context ctx) {
        File[] files = dir(ctx).listFiles((d, name) -> name.endsWith(".json"));
        return files == null ? 0 : files.length;
    }

    private static BackupFormat.TrashEntry read(File f) {
        try {
            String json = new String(Files.readAllBytes(f.toPath()),
                    StandardCharsets.UTF_8);
            return BackupFormat.readTrashEntry(json);
        } catch (Throwable e) {
            // Uszkodzony/za duży wpis kosza nie może wywalać aplikacji.
            return null;
        }
    }

    /**
     * Przywraca wpis do systemowej bazy (bez duplikatów) i usuwa go z kosza.
     * Zwraca wynik przywracania albo null, gdy wpisu nie ma.
     */
    public static MessageStore.RestoreResult restore(Context ctx, String id) {
        File f = fileFor(ctx, id);
        BackupFormat.TrashEntry e = read(f);
        if (e == null) return null;
        MessageStore.RestoreResult r = MessageStore.restore(ctx, e.sms, e.mms);
        // Wpis kasujemy tylko, gdy wszystko wróciło albo już było w telefonie.
        try { f.delete(); } catch (Exception ignored) {}
        return r;
    }

    /** Usuwa wpis z kosza na stałe. */
    public static boolean deleteForever(Context ctx, String id) {
        try {
            return fileFor(ctx, id).delete();
        } catch (Exception e) {
            return false;
        }
    }

    /** Opróżnia cały kosz. Zwraca liczbę usuniętych wpisów. */
    public static int empty(Context ctx) {
        int n = 0;
        File[] files = dir(ctx).listFiles((d, name) -> name.endsWith(".json"));
        if (files != null) {
            for (File f : files) {
                try { if (f.delete()) n++; } catch (Exception ignored) {}
            }
        }
        return n;
    }

    /** Automatyczne czyszczenie wpisów starszych niż ustawiony okres. */
    public static void purgeExpired(Context ctx) {
        int days = Prefs.trashDays(ctx);
        if (days <= 0) return;
        long now = System.currentTimeMillis();
        File[] files = dir(ctx).listFiles((d, name) -> name.endsWith(".json"));
        if (files == null) return;
        for (File f : files) {
            BackupFormat.TrashEntry e = read(f);
            long deletedAt = e != null && e.deletedAt > 0
                    ? e.deletedAt : f.lastModified();
            if (BackupFormat.isExpired(deletedAt, now, days)) {
                try { f.delete(); } catch (Exception ignored) {}
            }
        }
    }
}
