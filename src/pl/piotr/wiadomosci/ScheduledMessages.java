package pl.piotr.wiadomosci;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.PersistableBundle;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * Wiadomości zaplanowane na konkretną godzinę (tylko SMS).
 *
 * Trwałość (H1/H2): osobny plik SharedPreferences (przetrwa reset
 * ustawień), format czysty w ScheduledLogic. Każde przejście
 * krytyczne (dodanie/edycja/anulowanie/claim/wynik) zapisujemy
 * commit() i sprawdzamy wynik — apply() mógł zgubić wpis albo
 * „wskrzesić” anulowany po restarcie. Wpis NIE jest kasowany przed
 * wysyłką: przechodzi oczekująca → wysyłana (claim z timestampem,
 * commit przed wysyłką) → wysłana/nieudana po raporcie wysłania
 * (onSmsReport z DeliveryReceiver) albo od razu przy wyjątku.
 * Drugi wyzwalacz (alarm + JobScheduler) widzi stan wysyłana/
 * wysłana/nieudana i nic nie robi, więc nie ma podwójnej wysyłki.
 * Wpis „wysyłana” starszy niż 15 min (crash/restart w trakcie,
 * brak raportu) oznaczamy jako nieudany/niepewny — zostaje na
 * liście z treścią i błędem, do ponowienia albo usunięcia
 * (ScheduledActivity). Wpisy wysłane trzymamy 7 dni.
 *
 * Wyzwalanie: AlarmManager — dokładny (setExactAndAllowWhileIdle),
 * gdy system pozwala (SCHEDULE_EXACT_ALARM), inaczej niedokładny;
 * ZAWSZE dodatkowo trwałe zadanie JobScheduler jako zabezpieczenie
 * (m.in. na wypadek cofnięcia zgody na dokładne alarmy, o którym
 * system nie wysyła broadcastu — broadcast idzie tylko przy
 * przyznaniu zgody). Po restarcie/aktualizacji/zmianie czasu
 * BootReceiver odtwarza alarmy i wysyła zaległe; rescheduleAll
 * wołamy też przy wejściu na ekrany główny i zaplanowanych.
 *
 * Wynik pokazujemy cichym powiadomieniem (Util.notifyInfo) dopiero
 * po raporcie wysłania, nie po samym zakolejkowaniu; treść tylko
 * przy włączonym podglądzie i wyłączonej blokadzie aplikacji.
 */
public final class ScheduledMessages {
    private ScheduledMessages() {}

    public static final String ACTION_SEND = "pl.piotr.wiadomosci.WYSLIJ_ZAPLANOWANA";

    private static final String FILE = "zaplanowane";
    private static final String KEY = "wpisy";
    private static final Object LOCK = new Object();

    private static SharedPreferences sp(Context ctx) {
        return ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    private static List<ScheduledLogic.Entry> loadLocked(Context ctx) {
        return ScheduledLogic.decode(sp(ctx).getString(KEY, ""));
    }

    /** Zapis krytyczny: commit() i wynik do sprawdzenia przez wołającego. */
    private static boolean saveLocked(Context ctx,
                                      List<ScheduledLogic.Entry> entries) {
        return sp(ctx).edit()
                .putString(KEY, ScheduledLogic.encode(entries))
                .commit();
    }

    /** Wszystkie wpisy (oczekujące, wysyłane, wysłane, nieudane). */
    public static List<ScheduledLogic.Entry> list(Context ctx) {
        synchronized (LOCK) {
            return ScheduledLogic.sorted(loadLocked(ctx));
        }
    }

    /** Liczba oczekujących (aktywnych) zaplanowanych wiadomości. */
    public static int count(Context ctx) {
        int n = 0;
        for (ScheduledLogic.Entry e : list(ctx)) {
            if (e.state == ScheduledLogic.PENDING) n++;
        }
        return n;
    }

    /**
     * Dodaje wpis i ustawia alarm; zwraca id wpisu albo -1, gdy
     * trwałego zapisu nie udało się potwierdzić (wtedy alarmu
     * nie ustawiamy i nic się nie wyśle).
     */
    public static long add(Context ctx, String address, String title,
                           String body, long when) {
        long now = System.currentTimeMillis();
        ScheduledLogic.Entry entry;
        synchronized (LOCK) {
            List<ScheduledLogic.Entry> entries = loadLocked(ctx);
            long id = ScheduledLogic.newId(entries, now, new Random().nextInt());
            entry = new ScheduledLogic.Entry(id, address, title, body, when, now);
            entries.add(entry);
            if (!saveLocked(ctx, entries)) return -1;
        }
        scheduleOne(ctx, entry);
        if (!canExact(ctx)) {
            // Miejsca planowania (rozmowa/nowa wiadomość) obiecują
            // konkretną godzinę — ostrzegamy tutaj, bo bez dokładnych
            // alarmów wysyłka może się spóźnić.
            try {
                Toast.makeText(ctx,
                        "Uwaga: bez zgody na dokładne alarmy zaplanowana "
                                + "wysyłka może spóźnić się o kilka–"
                                + "kilkanaście minut.",
                        Toast.LENGTH_LONG).show();
            } catch (Exception ignored) {}
        }
        return entry.id;
    }

    /**
     * Zmienia treść i/lub czas wpisu oczekującego albo nieudanego
     * (nieudany wraca do oczekujących) i przestawia alarm.
     * False, gdy wpisu nie ma, jest wysyłany/wysłany albo zapis
     * się nie powiódł — UI ma to pokazać użytkownikowi.
     */
    public static boolean update(Context ctx, long id, String body, long when) {
        ScheduledLogic.Entry changed;
        synchronized (LOCK) {
            List<ScheduledLogic.Entry> entries = loadLocked(ctx);
            ScheduledLogic.Entry e = ScheduledLogic.findById(entries, id);
            if (e == null || (e.state != ScheduledLogic.PENDING
                    && e.state != ScheduledLogic.FAILED)) {
                return false;
            }
            e.body = body;
            e.when = when;
            e.state = ScheduledLogic.PENDING;
            e.error = "";
            e.claimAt = 0;
            e.finishedAt = 0;
            changed = e;
            if (!saveLocked(ctx, entries)) return false;
        }
        cancelTriggers(ctx, id);
        scheduleOne(ctx, changed);
        return true;
    }

    /**
     * Anuluje/usuwa wpis (dowolny stan) i jego wyzwalacze.
     * False, gdy wpisu już nie ma albo zapis się nie powiódł.
     */
    public static boolean remove(Context ctx, long id) {
        boolean removed;
        synchronized (LOCK) {
            List<ScheduledLogic.Entry> entries = loadLocked(ctx);
            ScheduledLogic.Entry e = ScheduledLogic.findById(entries, id);
            removed = e != null && entries.remove(e);
            if (removed && !saveLocked(ctx, entries)) return false;
        }
        if (removed) cancelTriggers(ctx, id);
        return removed;
    }

    /**
     * Ponowna wysyłka nieudanego wpisu od razu (claim jak zwykle,
     * więc równoległy wyzwalacz nie wyśle drugi raz).
     * Wołać z wątku tła. False, gdy wpis nie jest nieudany.
     */
    public static boolean retry(Context ctx, long id) {
        synchronized (LOCK) {
            List<ScheduledLogic.Entry> entries = loadLocked(ctx);
            ScheduledLogic.Entry e = ScheduledLogic.findById(entries, id);
            if (e == null || e.state != ScheduledLogic.FAILED) return false;
            e.state = ScheduledLogic.PENDING;
            e.when = System.currentTimeMillis();
            e.error = "";
            e.claimAt = 0;
            e.finishedAt = 0;
            if (!saveLocked(ctx, entries)) return false;
        }
        sendEntry(ctx, id);
        return true;
    }

    /** Czy system pozwala na dokładne alarmy (Android 12+ wymaga zgody). */
    public static boolean canExact(Context ctx) {
        if (Build.VERSION.SDK_INT < 31) return true;
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            return am != null && am.canScheduleExactAlarms();
        } catch (Exception e) {
            return false;
        }
    }

    private static PendingIntent alarmIntent(Context ctx, long id) {
        Intent intent = new Intent(ctx, ScheduledReceiver.class)
                .setAction(ACTION_SEND)
                .setData(Uri.parse("wiadomosci://zaplanowana/" + id))
                .putExtra("id", id);
        return PendingIntent.getBroadcast(ctx, ScheduledLogic.requestCode(id),
                intent, PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE);
    }

    /** Ustawia alarm i zadanie JobScheduler dla oczekującego wpisu. */
    public static void scheduleOne(Context ctx, ScheduledLogic.Entry entry) {
        if (entry == null || entry.state != ScheduledLogic.PENDING) return;
        long delay = entry.when - System.currentTimeMillis();
        if (delay <= 0) {
            // Czas już minął (np. telefon był wyłączony) — wyślij od razu.
            sendEntry(ctx, entry.id);
            return;
        }
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            if (am != null) {
                PendingIntent pi = alarmIntent(ctx, entry.id);
                if (canExact(ctx)) {
                    try {
                        am.setExactAndAllowWhileIdle(
                                AlarmManager.RTC_WAKEUP, entry.when, pi);
                    } catch (SecurityException revoked) {
                        // Zgoda cofnięta między sprawdzeniem a ustawieniem.
                        am.setAndAllowWhileIdle(
                                AlarmManager.RTC_WAKEUP, entry.when, pi);
                    }
                } else {
                    am.setAndAllowWhileIdle(
                            AlarmManager.RTC_WAKEUP, entry.when, pi);
                }
            }
        } catch (Exception ignored) {}
        // Job zawsze: zabezpieczenie na cofnięcie zgody na dokładne
        // alarmy (system kasuje wtedy alarmy i nie wysyła broadcastu)
        // oraz na zgubienie alarmu przez producenta telefonu.
        scheduleJob(ctx, entry, delay);
    }

    private static void scheduleJob(Context ctx, ScheduledLogic.Entry entry,
                                    long delayMs) {
        try {
            JobScheduler js = (JobScheduler)
                    ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js == null) return;
            PersistableBundle extras = new PersistableBundle();
            extras.putLong("id", entry.id);
            JobInfo job = new JobInfo.Builder(
                    ScheduledLogic.requestCode(entry.id),
                    new ComponentName(ctx, ScheduledJobService.class))
                    .setMinimumLatency(Math.max(0, delayMs))
                    // Najpóźniej kwadrans po terminie, nawet w trybie Doze.
                    .setOverrideDeadline(delayMs + 15 * 60 * 1000L)
                    .setPersisted(true)
                    .setExtras(extras)
                    .build();
            js.schedule(job);
        } catch (Exception ignored) {}
    }

    private static void cancelTriggers(Context ctx, long id) {
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            if (am != null) am.cancel(alarmIntent(ctx, id));
        } catch (Exception ignored) {}
        try {
            JobScheduler js = (JobScheduler)
                    ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js != null) js.cancel(ScheduledLogic.requestCode(id));
        } catch (Exception ignored) {}
    }

    /**
     * Odtwarza alarmy oczekujących wpisów, wysyła zaległe, oznacza
     * utknięte „wysyłana” jako nieudane i czyści stare wysłane.
     * Wołane po restarcie telefonu, aktualizacji aplikacji, zmianie
     * czasu/strefy, zmianie zgody na dokładne alarmy oraz przy
     * wejściu na ekrany główny i zaplanowanych. Błąd jednego wpisu
     * nie blokuje pozostałych.
     */
    public static void rescheduleAll(Context ctx) {
        long now = System.currentTimeMillis();
        List<ScheduledLogic.Entry> stale = new ArrayList<>();
        synchronized (LOCK) {
            List<ScheduledLogic.Entry> entries = loadLocked(ctx);
            boolean dirty = false;
            Iterator<ScheduledLogic.Entry> it = entries.iterator();
            while (it.hasNext()) {
                ScheduledLogic.Entry e = it.next();
                if (ScheduledLogic.isStaleSending(e, now)) {
                    e.state = ScheduledLogic.FAILED;
                    e.finishedAt = now;
                    e.error = staleErrorText();
                    stale.add(e);
                    dirty = true;
                } else if (ScheduledLogic.sentExpired(e, now)) {
                    it.remove();
                    dirty = true;
                }
            }
            if (dirty) saveLocked(ctx, entries);
        }
        for (ScheduledLogic.Entry e : stale) {
            notifyFailed(ctx, e, e.error);
        }
        for (ScheduledLogic.Entry e : list(ctx)) {
            try {
                if (e.state != ScheduledLogic.PENDING) continue;
                if (e.when <= now) sendEntry(ctx, e.id);
                else scheduleOne(ctx, e);
            } catch (Exception ignored) {}
        }
    }

    private static String staleErrorText() {
        return "Wysyłka nie została potwierdzona (telefon mógł się "
                + "wyłączyć albo aplikacja została zamknięta w trakcie). "
                + "Wiadomość mogła mimo to wyjść — sprawdź rozmowę "
                + "przed ponowną wysyłką.";
    }

    /**
     * Wysyła wpis, jeśli jest oczekujący i termin minął (z tolerancją
     * minuty). Przed terminem (wyścig z edycją) tylko przestawia
     * alarm. Zwraca true, gdy ten wywołujący przejął wysyłkę (claim).
     */
    public static boolean sendEntry(Context ctx, long id) {
        return sendEntry(ctx, id, false);
    }

    /** Wysyłka od razu na żądanie użytkownika („Wyślij teraz”). */
    public static boolean sendNow(Context ctx, long id) {
        return sendEntry(ctx, id, true);
    }

    private static boolean sendEntry(Context ctx, long id, boolean force) {
        long now = System.currentTimeMillis();
        ScheduledLogic.Entry entry;
        synchronized (LOCK) {
            List<ScheduledLogic.Entry> entries = loadLocked(ctx);
            entry = ScheduledLogic.findById(entries, id);
            int decision = ScheduledLogic.claimDecision(entry, now, force);
            if (decision == ScheduledLogic.CLAIM_WAIT) {
                // Alarm/job sprzed edycji: nie wysyłaj przed czasem.
                scheduleOne(ctx, entry);
                return false;
            }
            if (decision == ScheduledLogic.CLAIM_STALE_FAIL) {
                entry.state = ScheduledLogic.FAILED;
                entry.finishedAt = now;
                entry.error = staleErrorText();
                saveLocked(ctx, entries);
                notifyFailed(ctx, entry, entry.error);
                return false;
            }
            if (decision != ScheduledLogic.CLAIM_SEND) return false;
            // Claim PRZED wysyłką, trwale: crash w trakcie zostawia
            // wpis „wysyłana”, a nie lukę bez śladu.
            entry.state = ScheduledLogic.SENDING;
            entry.claimAt = now;
            entry.error = "";
            if (!saveLocked(ctx, entries)) {
                // Bez potwierdzonego trwałego claimu nie wysyłamy
                // (ryzyko duplikatu po restarcie). Wpis w pamięci
                // procesu jest „wysyłana”, więc po 15 min sweep
                // oznaczy go jako niepewny na liście nieudanych.
                return false;
            }
        }
        cancelTriggers(ctx, id);
        String who = who(entry);
        try {
            long msgId = Util.sendSms(ctx, entry.address, entry.body, entry.id);
            synchronized (LOCK) {
                List<ScheduledLogic.Entry> entries = loadLocked(ctx);
                ScheduledLogic.Entry e = ScheduledLogic.findById(entries, id);
                if (e != null && e.state == ScheduledLogic.SENDING) {
                    e.msgId = msgId;
                    saveLocked(ctx, entries);
                }
            }
            // Sukces potwierdzi dopiero raport wysłania (onSmsReport);
            // teraz tylko informacja, że wysyłka trwa.
            Util.notifyInfo(ctx, "Zaplanowana wiadomość jest wysyłana",
                    "Do: " + who + "\n" + entry.body, true);
        } catch (Exception e) {
            String error = sendErrorText(e);
            markFailed(ctx, id, error);
            notifyFailed(ctx, entry, error);
        }
        return true;
    }

    /**
     * Wynik raportu wysłania dla wpisu zaplanowanego
     * (DeliveryReceiver, pierwsze przejście agregacji do stanu
     * końcowego). Oznacza wpis wysłany/nieudany i powiadamia.
     * Spóźniony sukces po oznaczeniu „niepewna” też jest przyjmowany
     * (raport jest prawdą), spóźniony błąd po sukcesie — nie.
     */
    public static void onSmsReport(Context ctx, long id, boolean success,
                                   String error) {
        ScheduledLogic.Entry entry = null;
        boolean changed = false;
        synchronized (LOCK) {
            List<ScheduledLogic.Entry> entries = loadLocked(ctx);
            ScheduledLogic.Entry e = ScheduledLogic.findById(entries, id);
            if (e == null) return;
            entry = e;
            if (success && e.state != ScheduledLogic.SENT) {
                e.state = ScheduledLogic.SENT;
                e.finishedAt = System.currentTimeMillis();
                e.error = "";
                saveLocked(ctx, entries);
                changed = true;
            } else if (!success && e.state == ScheduledLogic.SENDING) {
                e.state = ScheduledLogic.FAILED;
                e.finishedAt = System.currentTimeMillis();
                e.error = error == null || error.isEmpty()
                        ? "Nie udało się wysłać wiadomości." : error;
                saveLocked(ctx, entries);
                changed = true;
            }
        }
        if (!changed || entry == null) return;
        if (success) {
            Util.notifyInfo(ctx, "Zaplanowana wiadomość wysłana",
                    "Do: " + who(entry) + "\n" + entry.body, true);
        } else {
            notifyFailed(ctx, entry, entry.error);
        }
    }

    private static void markFailed(Context ctx, long id, String error) {
        synchronized (LOCK) {
            List<ScheduledLogic.Entry> entries = loadLocked(ctx);
            ScheduledLogic.Entry e = ScheduledLogic.findById(entries, id);
            if (e == null || e.state != ScheduledLogic.SENDING) return;
            e.state = ScheduledLogic.FAILED;
            e.finishedAt = System.currentTimeMillis();
            e.error = error;
            saveLocked(ctx, entries);
        }
    }

    private static void notifyFailed(Context ctx,
                                     ScheduledLogic.Entry entry,
                                     String error) {
        Util.notifyInfo(ctx, "Nie udało się wysłać zaplanowanej wiadomości",
                "Do: " + who(entry) + "\n" + entry.body
                        + "\nBłąd: " + error
                        + "\nWiadomość czeka na liście zaplanowanych — "
                        + "możesz ją wysłać ponownie albo usunąć.",
                true);
    }

    private static String who(ScheduledLogic.Entry e) {
        return e.title == null || e.title.isEmpty() ? e.address : e.title;
    }

    private static String sendErrorText(Exception e) {
        if (e instanceof SecurityException) {
            return "brak uprawnienia do wysyłania SMS "
                    + "(sprawdź uprawnienia aplikacji).";
        }
        String msg = e.getMessage();
        return msg == null || msg.isEmpty()
                ? "nieznany błąd wysyłki (" + e.getClass().getSimpleName() + ")."
                : msg;
    }

    /** Wpisy w danym stanie (pomocnicze dla UI). */
    public static List<ScheduledLogic.Entry> listByState(Context ctx, int state) {
        List<ScheduledLogic.Entry> out = new ArrayList<>();
        for (ScheduledLogic.Entry e : list(ctx)) {
            if (e.state == state) out.add(e);
        }
        return out;
    }
}
