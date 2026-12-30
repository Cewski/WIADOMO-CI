package pl.piotr.wiadomosci;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * Lista MMS oczekujących na pobranie — czysta logika bez Androida,
 * testowalna na JVM (tests/MmsPendingLogicTest.java). Magazyn (JSON
 * w SharedPreferences, synchronizacja i commit) jest w MmsManager;
 * tutaj są reguły niezawodności z v0.14.1:
 *
 * - wpis znika dopiero po skutecznym zapisie pobranej wiadomości
 *   (usunięcie robi MmsManager po storeDownloadedMms; błąd pobrania
 *   albo zapisu tylko oznacza wpis jako nieudany z ponowieniem),
 * - deduplikacja ponownych notyfikacji MMSC (ten sam adres pobrania
 *   albo ten sam transaction-id),
 * - status pobierania (oczekuje / pobieranie / błąd / wygasł) i ochrona
 *   przed podwójnym startem tego samego pobrania,
 * - ponawianie z backoffem (1 min → 6 h) i limitem prób automatycznych,
 * - wygaśnięcie adresu pobrania z notyfikacji (po terminie nie próbujemy
 *   pobierać martwego adresu; wpis zostaje oznaczony jako wygasły,
 *   żeby użytkownik dostał czytelny komunikat, a po dobie znika).
 */
public final class MmsPendingLogic {
    private MmsPendingLogic() {}

    public static final int STATE_WAITING = 0;
    public static final int STATE_DOWNLOADING = 1;
    public static final int STATE_FAILED = 2;
    public static final int STATE_EXPIRED = 3;

    /** Maks. liczba wpisów (ochrona przed zalaniem notyfikacjami). */
    public static final int MAX_ENTRIES = 100;
    /** Automatyczne ponowienia: po tylu próbach tylko ręczne pobranie. */
    public static final int MAX_AUTO_ATTEMPTS = 8;
    /** Pobieranie dłuższe niż to uznajemy za zawieszone (śmierć procesu). */
    public static final long DOWNLOADING_STALE_MS = 30L * 60L * 1000L;
    /** Bez expiry od operatora adres uznajemy za martwy po 7 dniach. */
    public static final long MAX_AGE_MS = 7L * 24L * 60L * 60L * 1000L;
    /** Wygasły wpis trzymamy dobę (komunikat dla użytkownika), potem kasujemy. */
    public static final long EXPIRED_KEEP_MS = 24L * 60L * 60L * 1000L;
    /** Maks. długość adresu pobrania (content-location). */
    public static final int MAX_LOCATION_CHARS = 2048;

    /** Jeden MMS oczekujący na pobranie. */
    public static final class Entry {
        public String location = "";
        public String from = "";
        public String subject = "";
        public long size = 0;
        /** Kiedy notyfikacja przyszła (ms epoki). */
        public long addedAtMs = 0;
        /** Wygaśnięcie adresu pobrania (ms epoki), 0 = operator nie podał. */
        public long expiryMs = 0;
        public String transactionId = "";
        public int state = STATE_WAITING;
        public int attempts = 0;
        public long lastAttemptMs = 0;
        public long nextRetryMs = 0;
        public String lastError = "";

        public Entry copy() {
            Entry e = new Entry();
            e.location = location;
            e.from = from;
            e.subject = subject;
            e.size = size;
            e.addedAtMs = addedAtMs;
            e.expiryMs = expiryMs;
            e.transactionId = transactionId;
            e.state = state;
            e.attempts = attempts;
            e.lastAttemptMs = lastAttemptMs;
            e.nextRetryMs = nextRetryMs;
            e.lastError = lastError;
            return e;
        }
    }

    /**
     * Walidacja adresu pobrania z notyfikacji WAP push: tylko http/https
     * z hostem, bez białych znaków i znaków sterujących. Host może być
     * prywatnym adresem w sieci operatora (MMSC/APN) — tego nie blokujemy,
     * pobranie i tak idzie przez systemową usługę MMS, nie bezpośrednio.
     */
    public static boolean isValidContentLocation(String location) {
        if (location == null) return false;
        String loc = location.trim();
        if (loc.isEmpty() || loc.length() > MAX_LOCATION_CHARS) return false;
        for (int i = 0; i < loc.length(); i++) {
            char c = loc.charAt(i);
            if (c <= 0x20 || c == 0x7F) return false;
        }
        String lower = loc.toLowerCase(Locale.ROOT);
        int schemeEnd;
        if (lower.startsWith("http://")) schemeEnd = 7;
        else if (lower.startsWith("https://")) schemeEnd = 8;
        else return false;
        String rest = loc.substring(schemeEnd);
        int hostEnd = rest.length();
        for (char sep : new char[]{'/', '?', '#'}) {
            int i = rest.indexOf(sep);
            if (i >= 0 && i < hostEnd) hostEnd = i;
        }
        String hostPort = rest.substring(0, hostEnd);
        // Bez danych logowania w adresie (user:pass@host).
        if (hostPort.isEmpty() || hostPort.contains("@")) return false;
        String host = hostPort;
        if (host.startsWith("[")) {           // IPv6 [::1]:port
            int close = host.indexOf(']');
            if (close <= 1) return false;
            host = host.substring(1, close);
        } else {
            int colon = host.indexOf(':');
            if (colon >= 0) {
                String port = host.substring(colon + 1);
                host = host.substring(0, colon);
                if (port.isEmpty()) return false;
                for (int i = 0; i < port.length(); i++) {
                    if (!Character.isDigit(port.charAt(i))) return false;
                }
            }
        }
        if (host.isEmpty()) return false;
        for (int i = 0; i < host.length(); i++) {
            char c = host.charAt(i);
            if (!Character.isLetterOrDigit(c) && c != '.' && c != '-'
                    && c != '_' && c != ':') {
                return false;
            }
        }
        return true;
    }

    /** Czy wpis jest duplikatem istniejącego (adres albo transaction-id). */
    public static boolean isDuplicate(Entry a, Entry b) {
        if (a == null || b == null) return false;
        String la = a.location == null ? "" : a.location.trim();
        String lb = b.location == null ? "" : b.location.trim();
        if (!la.isEmpty() && la.equals(lb)) return true;
        String ta = a.transactionId == null ? "" : a.transactionId.trim();
        String tb = b.transactionId == null ? "" : b.transactionId.trim();
        return !ta.isEmpty() && ta.equals(tb);
    }

    public static Entry find(List<Entry> entries, String location) {
        if (entries == null || location == null) return null;
        for (Entry e : entries) {
            if (e != null && location.equals(e.location)) return e;
        }
        return null;
    }

    /**
     * Dodaje wpis albo scala go z istniejącym duplikatem (ponowna
     * notyfikacja MMSC nie tworzy drugiej pozycji ani nie zeruje licznika
     * prób; uzupełnia brakujące metadane i późniejsze wygaśnięcie).
     * Zwraca wpis z listy (nowy albo istniejący).
     */
    public static Entry addOrMerge(List<Entry> entries, Entry fresh, long nowMs) {
        for (Entry e : entries) {
            if (isDuplicate(e, fresh)) {
                if (e.from.isEmpty()) e.from = fresh.from;
                if (e.subject.isEmpty()) e.subject = fresh.subject;
                if (e.size <= 0) e.size = fresh.size;
                if (e.transactionId.isEmpty()) {
                    e.transactionId = fresh.transactionId;
                }
                if (fresh.expiryMs > e.expiryMs) e.expiryMs = fresh.expiryMs;
                // Ponowna notyfikacja po wygaśnięciu z nowym terminem
                // przywraca wpis do oczekujących.
                if (e.state == STATE_EXPIRED && !isExpired(e, nowMs)) {
                    e.state = STATE_WAITING;
                    e.nextRetryMs = 0;
                }
                return e;
            }
        }
        entries.add(fresh);
        trimToLimit(entries, nowMs);
        return fresh;
    }

    /** Przycina listę do MAX_ENTRIES: najpierw wygasłe/najstarsze błędy. */
    static void trimToLimit(List<Entry> entries, long nowMs) {
        while (entries.size() > MAX_ENTRIES) {
            int victim = -1;
            for (int i = 0; i < entries.size(); i++) {
                Entry e = entries.get(i);
                if (e.state == STATE_EXPIRED || isExpired(e, nowMs)) {
                    victim = i;
                    break;
                }
            }
            if (victim < 0) {
                // Najstarszy wpis niebędący w trakcie pobierania.
                long oldest = Long.MAX_VALUE;
                for (int i = 0; i < entries.size(); i++) {
                    Entry e = entries.get(i);
                    if (e.state != STATE_DOWNLOADING
                            && e.addedAtMs < oldest) {
                        oldest = e.addedAtMs;
                        victim = i;
                    }
                }
            }
            if (victim < 0) return; // wszystkie w trakcie pobierania
            entries.remove(victim);
        }
    }

    /** Czy adres pobrania wygasł (termin operatora albo maks. wiek wpisu). */
    public static boolean isExpired(Entry e, long nowMs) {
        if (e == null) return true;
        if (e.expiryMs > 0) return nowMs > e.expiryMs;
        return e.addedAtMs > 0 && nowMs - e.addedAtMs > MAX_AGE_MS;
    }

    /**
     * Oznacza wygasłe wpisy jako STATE_EXPIRED i usuwa te wygasłe dawno
     * temu. Zwraca liczbę wpisów nowo oznaczonych jako wygasłe
     * (do komunikatu dla użytkownika).
     */
    public static int refreshExpired(List<Entry> entries, long nowMs) {
        int newly = 0;
        Iterator<Entry> it = entries.iterator();
        while (it.hasNext()) {
            Entry e = it.next();
            if (e == null || !isValidContentLocation(e.location)) {
                it.remove(); // uszkodzony wpis bez adresu nie ma jak wrócić
                continue;
            }
            if (isExpired(e, nowMs)) {
                long expiredAt = e.expiryMs > 0 ? e.expiryMs
                        : e.addedAtMs + MAX_AGE_MS;
                if (nowMs - expiredAt > EXPIRED_KEEP_MS) {
                    it.remove();
                    continue;
                }
                if (e.state != STATE_EXPIRED
                        && e.state != STATE_DOWNLOADING) {
                    e.state = STATE_EXPIRED;
                    newly++;
                }
            }
        }
        return newly;
    }

    /** Backoff ponowienia po n-tej nieudanej próbie (n od 1). */
    public static long backoffMs(int attempts) {
        long[] steps = {
                60L * 1000L,          // 1 min
                5L * 60L * 1000L,     // 5 min
                15L * 60L * 1000L,    // 15 min
                60L * 60L * 1000L,    // 1 h
                3L * 60L * 60L * 1000L,   // 3 h
                6L * 60L * 60L * 1000L,   // 6 h (sufit)
        };
        int i = Math.max(0, Math.min(attempts - 1, steps.length - 1));
        return steps[i];
    }

    /**
     * Czy wpis wolno teraz pobrać. Ręczne pobranie (manual) omija backoff
     * i limit prób automatycznych, ale nigdy nie startuje drugiego
     * pobrania równolegle ani nie pobiera wygasłego adresu.
     */
    public static boolean canDownload(Entry e, long nowMs, boolean manual) {
        if (e == null || !isValidContentLocation(e.location)) return false;
        if (isExpired(e, nowMs)) return false;
        if (e.state == STATE_DOWNLOADING) {
            // Zawieszone pobieranie (proces ubity przed callbackiem)
            // wolno ponowić po czasie; duplikatowi wiadomości zapobiega
            // deduplikacja zapisu po message-id/content-location.
            return nowMs - e.lastAttemptMs > DOWNLOADING_STALE_MS;
        }
        if (e.state == STATE_EXPIRED) return false;
        if (manual) return true;
        if (e.attempts >= MAX_AUTO_ATTEMPTS) return false;
        return e.nextRetryMs <= nowMs;
    }

    /** Oznacza start pobrania (przed zleceniem systemowi). */
    public static void markDownloading(Entry e, long nowMs) {
        e.state = STATE_DOWNLOADING;
        e.lastAttemptMs = nowMs;
    }

    /**
     * Oznacza nieudane pobranie/zapis: wpis ZOSTAJE na liście, rośnie
     * licznik prób i termin kolejnej próby (backoff, nie później niż
     * tuż przed wygaśnięciem adresu).
     */
    public static void markFailed(Entry e, long nowMs, String error) {
        e.attempts++;
        e.lastAttemptMs = nowMs;
        e.lastError = error == null ? "" : error;
        if (isExpired(e, nowMs)) {
            e.state = STATE_EXPIRED;
            e.nextRetryMs = 0;
            return;
        }
        e.state = STATE_FAILED;
        long next = nowMs + backoffMs(e.attempts);
        if (e.expiryMs > 0 && next > e.expiryMs) {
            // Ostatnia szansa przed wygaśnięciem adresu u operatora.
            next = Math.max(nowMs + 30L * 1000L, e.expiryMs - 60L * 1000L);
        }
        e.nextRetryMs = next;
    }

    /** Najbliższy termin automatycznego ponowienia (0 = brak). */
    public static long nextAutoRetryMs(List<Entry> entries, long nowMs) {
        long best = 0;
        for (Entry e : entries) {
            if (e == null || e.state == STATE_EXPIRED) continue;
            if (e.attempts >= MAX_AUTO_ATTEMPTS || isExpired(e, nowMs)) {
                continue;
            }
            long when;
            if (e.state == STATE_DOWNLOADING) {
                // Zawieszone pobieranie też dostaje job (v0.32.0):
                // budzimy się, gdy minie próg uznania za zawieszone.
                when = Math.max(nowMs,
                        e.lastAttemptMs + DOWNLOADING_STALE_MS + 1000L);
            } else {
                when = Math.max(e.nextRetryMs, nowMs);
            }
            if (best == 0 || when < best) best = when;
        }
        return best;
    }

    /** Kopie wpisów gotowych do pobrania (bez mutowania listy źródłowej). */
    public static List<Entry> downloadable(List<Entry> entries, long nowMs,
                                           boolean manual) {
        List<Entry> out = new ArrayList<>();
        for (Entry e : entries) {
            if (canDownload(e, nowMs, manual)) out.add(e);
        }
        return out;
    }
}
