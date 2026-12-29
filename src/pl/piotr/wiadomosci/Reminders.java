package pl.piotr.wiadomosci;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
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

import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * Przypomnienia o nieodpisanej rozmowie (v0.13.0).
 *
 * Trwałość (H1/H2): osobny plik SharedPreferences (przetrwa reset
 * ustawień), format czysty w ReminderLogic; jedno aktywne
 * przypomnienie na rozmowę. Przejścia krytyczne zapisujemy
 * commit() i sprawdzamy wynik. Wpis NIE jest kasowany przed
 * pokazaniem: oczekujące → pokazywanie (claim z timestampem)
 * → pokazane/nieudane. Drugi wyzwalacz widzi stan inny niż
 * oczekujące i nic nie robi. „Pokazywanie” starsze niż 15 min
 * (crash/restart w trakcie) oznaczamy jako nieudane; nieudane
 * (też wyciszone trybem „nie przeszkadzać”, zablokowana rozmowa,
 * wyłączone przypomnienia) zostają na liście zaplanowanych
 * z powodem, do ponownego pokazania albo usunięcia. Pokazane
 * czyścimy po dobie.
 *
 * Wyzwalanie: AlarmManager (dokładny przy zgodzie
 * SCHEDULE_EXACT_ALARM, inaczej niedokładny) + zawsze trwałe
 * zadanie JobScheduler jako zabezpieczenie (m.in. cofnięcie zgody
 * na dokładne alarmy, o którym system nie wysyła broadcastu).
 * Po restarcie BootReceiver odtwarza alarmy, a zaległe
 * przypomnienia pokazują się po włączeniu telefonu. Bez wake locków.
 *
 * Powiadomienie: otwarcie rozmowy + „Oznacz jako przeczytane”
 * (bez akcji i bez nazwy rozmówcy przy włączonej blokadzie
 * aplikacji — W1; tytuł bez nadawcy przy ukrytym podglądzie — S9).
 */
public final class Reminders {
    private Reminders() {}

    public static final String ACTION_FIRE = "pl.piotr.wiadomosci.PRZYPOMNIENIE";

    private static final String FILE = "przypomnienia";
    private static final String KEY = "wpisy";
    private static final Object LOCK = new Object();

    private static SharedPreferences sp(Context ctx) {
        return ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    private static List<ReminderLogic.Entry> loadLocked(Context ctx) {
        return ReminderLogic.decode(sp(ctx).getString(KEY, ""));
    }

    /** Zapis krytyczny: commit() i wynik do sprawdzenia. */
    private static boolean saveLocked(Context ctx,
                                      List<ReminderLogic.Entry> entries) {
        return sp(ctx).edit()
                .putString(KEY, ReminderLogic.encode(entries))
                .commit();
    }

    public static boolean enabled(Context ctx) {
        return Prefs.getBool(ctx, Prefs.REMINDERS_ENABLED, true);
    }

    /** Wszystkie wpisy (oczekujące, pokazywane, pokazane, nieudane). */
    public static List<ReminderLogic.Entry> list(Context ctx) {
        synchronized (LOCK) {
            return ReminderLogic.sorted(loadLocked(ctx));
        }
    }

    /** Liczba oczekujących (aktywnych) przypomnień. */
    public static int count(Context ctx) {
        int n = 0;
        for (ReminderLogic.Entry e : list(ctx)) {
            if (e.state == ReminderLogic.PENDING) n++;
        }
        return n;
    }

    public static ReminderLogic.Entry forAddress(Context ctx, String address) {
        return ReminderLogic.findForAddress(list(ctx), address);
    }

    /**
     * Ustawia przypomnienie (zastępuje poprzednie tej rozmowy)
     * i ustawia alarm. Zwraca wpis albo null przy błędzie,
     * wyłączeniu funkcji albo nieudanym trwałym zapisie.
     */
    public static ReminderLogic.Entry add(Context ctx, long threadId,
                                          String address, String title,
                                          long when) {
        if (!enabled(ctx)) return null;
        long now = System.currentTimeMillis();
        if (ReminderLogic.validate(address, when, now) != null) return null;
        ReminderLogic.Entry entry;
        ReminderLogic.Entry replaced;
        synchronized (LOCK) {
            List<ReminderLogic.Entry> entries = loadLocked(ctx);
            replaced = ReminderLogic.findForAddress(entries, address);
            long id = ReminderLogic.newId(entries, now, new Random().nextInt());
            entry = new ReminderLogic.Entry(id, threadId, address, title, when, now);
            if (!saveLocked(ctx, ReminderLogic.withAdded(entries, entry))) {
                return null;
            }
        }
        if (replaced != null) cancelTriggers(ctx, replaced.id);
        scheduleOne(ctx, entry);
        return entry;
    }

    /** Anuluje/usuwa przypomnienie. False, gdy wpisu nie ma/zapis padł. */
    public static boolean remove(Context ctx, long id) {
        boolean removed;
        synchronized (LOCK) {
            List<ReminderLogic.Entry> entries = loadLocked(ctx);
            ReminderLogic.Entry e = ReminderLogic.findById(entries, id);
            removed = e != null && entries.remove(e);
            if (removed && !saveLocked(ctx, entries)) return false;
        }
        if (removed) cancelTriggers(ctx, id);
        return removed;
    }

    /** Usuwa wszystkie przypomnienia (wyłączenie funkcji). */
    public static void cancelAll(Context ctx) {
        for (ReminderLogic.Entry e : list(ctx)) cancelTriggers(ctx, e.id);
        synchronized (LOCK) {
            sp(ctx).edit().putString(KEY, "").commit();
        }
    }

    /**
     * Ponowne pokazanie nieudanego przypomnienia od razu.
     * Wołać z wątku tła. False, gdy wpis nie jest nieudany.
     */
    public static boolean retry(Context ctx, long id) {
        synchronized (LOCK) {
            List<ReminderLogic.Entry> entries = loadLocked(ctx);
            ReminderLogic.Entry e = ReminderLogic.findById(entries, id);
            if (e == null || e.state != ReminderLogic.FAILED) return false;
            e.state = ReminderLogic.PENDING;
            e.when = System.currentTimeMillis();
            e.error = "";
            e.claimAt = 0;
            e.finishedAt = 0;
            if (!saveLocked(ctx, entries)) return false;
        }
        fire(ctx, id);
        return true;
    }

    private static PendingIntent alarmIntent(Context ctx, long id) {
        Intent intent = new Intent(ctx, ReminderReceiver.class)
                .setAction(ACTION_FIRE)
                .setData(Uri.parse("wiadomosci://przypomnienie/" + id))
                .putExtra("id", id);
        return PendingIntent.getBroadcast(ctx, ReminderLogic.requestCode(id),
                intent, PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE);
    }

    /** Ustawia alarm i zadanie JobScheduler dla oczekującego wpisu. */
    public static void scheduleOne(Context ctx, ReminderLogic.Entry entry) {
        if (entry == null || entry.state != ReminderLogic.PENDING) return;
        long delay = entry.when - System.currentTimeMillis();
        if (delay <= 0) {
            fire(ctx, entry.id);
            return;
        }
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            if (am != null) {
                PendingIntent pi = alarmIntent(ctx, entry.id);
                if (ScheduledMessages.canExact(ctx)) {
                    try {
                        am.setExactAndAllowWhileIdle(
                                AlarmManager.RTC_WAKEUP, entry.when, pi);
                    } catch (SecurityException revoked) {
                        am.setAndAllowWhileIdle(
                                AlarmManager.RTC_WAKEUP, entry.when, pi);
                    }
                } else {
                    am.setAndAllowWhileIdle(
                            AlarmManager.RTC_WAKEUP, entry.when, pi);
                }
            }
        } catch (Exception ignored) {}
        // Job zawsze jako zabezpieczenie (jak zaplanowane).
        try {
            JobScheduler js = (JobScheduler)
                    ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js != null) {
                PersistableBundle extras = new PersistableBundle();
                extras.putLong("id", entry.id);
                JobInfo job = new JobInfo.Builder(
                        ReminderLogic.requestCode(entry.id),
                        new ComponentName(ctx, ReminderJobService.class))
                        .setMinimumLatency(Math.max(0, delay))
                        .setOverrideDeadline(delay + 15 * 60 * 1000L)
                        .setPersisted(true)
                        .setExtras(extras)
                        .build();
                js.schedule(job);
            }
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
            if (js != null) js.cancel(ReminderLogic.requestCode(id));
        } catch (Exception ignored) {}
    }

    /**
     * Odtwarza alarmy oczekujących przypomnień, pokazuje zaległe,
     * oznacza utknięte „pokazywanie” jako nieudane i czyści stare
     * pokazane. Błąd jednego wpisu nie blokuje pozostałych.
     */
    public static void rescheduleAll(Context ctx) {
        long now = System.currentTimeMillis();
        synchronized (LOCK) {
            List<ReminderLogic.Entry> entries = loadLocked(ctx);
            boolean dirty = false;
            Iterator<ReminderLogic.Entry> it = entries.iterator();
            while (it.hasNext()) {
                ReminderLogic.Entry e = it.next();
                if (ReminderLogic.isStaleShowing(e, now)) {
                    e.state = ReminderLogic.FAILED;
                    e.finishedAt = now;
                    e.error = "Pokazanie przypomnienia nie zostało "
                            + "potwierdzone (telefon mógł się wyłączyć "
                            + "albo aplikacja została zamknięta w trakcie).";
                    dirty = true;
                } else if (ReminderLogic.shownExpired(e, now)) {
                    it.remove();
                    dirty = true;
                }
            }
            if (dirty) saveLocked(ctx, entries);
        }
        if (!enabled(ctx)) return;
        for (ReminderLogic.Entry e : list(ctx)) {
            try {
                if (e.state != ReminderLogic.PENDING) continue;
                if (e.when <= now) fire(ctx, e.id);
                else scheduleOne(ctx, e);
            } catch (Exception ignored) {}
        }
    }

    /**
     * Pokazuje powiadomienie przypomnienia: claim oczekujące →
     * pokazywanie (commit) przed pokazaniem, potem pokazane albo
     * nieudane z powodem. Przed terminem (wyścig) tylko przestawia
     * alarm; drugi wyzwalacz nic nie robi. Zwraca true, gdy ten
     * wywołujący przejął pokazywanie.
     */
    public static boolean fire(Context ctx, long id) {
        long now = System.currentTimeMillis();
        ReminderLogic.Entry entry;
        synchronized (LOCK) {
            List<ReminderLogic.Entry> entries = loadLocked(ctx);
            entry = ReminderLogic.findById(entries, id);
            int decision = ReminderLogic.claimDecision(entry, now, false);
            if (decision == ReminderLogic.CLAIM_WAIT) {
                scheduleOne(ctx, entry);
                return false;
            }
            if (decision == ReminderLogic.CLAIM_STALE_FAIL) {
                entry.state = ReminderLogic.FAILED;
                entry.finishedAt = now;
                entry.error = "Pokazanie przypomnienia nie zostało "
                        + "potwierdzone (telefon mógł się wyłączyć "
                        + "albo aplikacja została zamknięta w trakcie).";
                saveLocked(ctx, entries);
                return false;
            }
            if (decision != ReminderLogic.CLAIM_FIRE) return false;
            entry.state = ReminderLogic.SHOWING;
            entry.claimAt = now;
            entry.error = "";
            if (!saveLocked(ctx, entries)) return false;
        }
        cancelTriggers(ctx, id);
        String failure = null;
        if (!enabled(ctx)) {
            failure = "Przypomnienia są wyłączone w ustawieniach.";
        } else if (ThreadStateLogic.has(
                ThreadStates.maskFor(ctx, entry.address),
                ThreadStateLogic.BLOCKED)) {
            failure = "Rozmowa jest zablokowana.";
        } else if (Prefs.dndSilences(ctx, entry.address)) {
            failure = "Wyciszone trybem „nie przeszkadzać”.";
        }
        if (failure == null) {
            try {
                if (!showNotification(ctx, entry)) {
                    failure = "Nie udało się pokazać powiadomienia "
                            + "(brak usługi powiadomień).";
                }
            } catch (Exception e) {
                failure = "Nie udało się pokazać powiadomienia: "
                        + e.getMessage();
            }
        }
        synchronized (LOCK) {
            List<ReminderLogic.Entry> entries = loadLocked(ctx);
            ReminderLogic.Entry e = ReminderLogic.findById(entries, id);
            if (e != null && e.state == ReminderLogic.SHOWING) {
                e.state = failure == null
                        ? ReminderLogic.SHOWN : ReminderLogic.FAILED;
                e.finishedAt = System.currentTimeMillis();
                e.error = failure == null ? "" : failure;
                saveLocked(ctx, entries);
            }
        }
        return true;
    }

    /** Buduje i pokazuje powiadomienie; false przy braku NotificationManagera. */
    private static boolean showNotification(Context ctx,
                                            ReminderLogic.Entry entry) {
        NotificationManager nm = (NotificationManager)
                ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return false;
        boolean locked = AppLock.enabled(ctx);
        boolean preview = !locked && Prefs.notifPreviewVisible(ctx);
        String channelId = "przypomnienia";
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(channelId,
                    "Przypomnienia o rozmowach",
                    NotificationManager.IMPORTANCE_DEFAULT);
            ch.setDescription("Przypomnienia o nieodpisanych rozmowach");
            ch.setLockscreenVisibility(preview
                    ? Notification.VISIBILITY_PUBLIC
                    : Notification.VISIBILITY_PRIVATE);
            nm.createNotificationChannel(ch);
        }
        String who = entry.title == null || entry.title.isEmpty()
                ? entry.address : entry.title;
        Intent open = new Intent(ctx, ConversationActivity.class);
        open.putExtra("thread_id", entry.threadId);
        open.putExtra("address", entry.address);
        open.putExtra("title", who);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        open.setData(Uri.parse("wiadomosci://przypomnienie-rozmowa/"
                + entry.threadId + "/" + Uri.encode(entry.address)));
        int notifId = ReminderLogic.notificationId(entry.id);
        PendingIntent openPi = PendingIntent.getActivity(ctx,
                ReminderLogic.requestCode(entry.id), open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String text = preview
                ? "Masz nieodpisaną rozmowę z: " + who + ". Dotknij, aby otworzyć."
                : "Masz nieodpisaną rozmowę. Dotknij, aby otworzyć.";
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(ctx, channelId)
                : new Notification.Builder(ctx);
        b.setSmallIcon(R.drawable.ic_notification)
                .setColor(Ui.accent(ctx))
                // Tytuł bez nadawcy przy ukrytym podglądzie/blokadzie (S9/W1).
                .setContentTitle(preview
                        ? "Przypomnienie: " + who
                        : "Przypomnienie o rozmowie")
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(openPi)
                .setAutoCancel(true)
                .setVisibility(preview
                        ? Notification.VISIBILITY_PUBLIC
                        : Notification.VISIBILITY_PRIVATE);
        if (!locked) {
            Intent readIntent = new Intent(ctx, NotificationActionReceiver.class)
                    .setAction(NotificationActionReceiver.ACTION_MARK_READ)
                    .setData(Uri.parse("wiadomosci://przypomnienie-przeczytane/"
                            + entry.threadId + "/" + Uri.encode(entry.address)))
                    .putExtra("thread_id", entry.threadId)
                    .putExtra("address", entry.address)
                    .putExtra("notif_id", notifId);
            PendingIntent readPi = PendingIntent.getBroadcast(ctx,
                    0x3000000 + (notifId & 0xffffff), readIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT
                            | PendingIntent.FLAG_IMMUTABLE);
            b.addAction(new Notification.Action.Builder(
                    R.drawable.ic_notification, "Oznacz jako przeczytane", readPi)
                    .build());
        }
        nm.notify(notifId, b.build());
        return true;
    }

    /**
     * Dialog wyboru terminu przypomnienia (lista rozmów i ekran rozmowy):
     * za godzinę / za 3 godziny / jutro rano, a gdy przypomnienie już
     * istnieje — także anulowanie. afterChange może być null.
     */
    public static void showPicker(final Activity activity, final long threadId,
                                  final String address, final String title,
                                  final Runnable afterChange) {
        if (!enabled(activity)) {
            Toast.makeText(activity,
                    "Przypomnienia są wyłączone. Włączysz je w Ustawieniach "
                            + "→ Powiadomienia.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        if (address == null || address.trim().isEmpty()) {
            Toast.makeText(activity,
                    "Brak numeru rozmówcy — nie można ustawić przypomnienia.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        final ReminderLogic.Entry existing = forAddress(activity, address);
        String[] items = existing == null
                ? ReminderLogic.OPTION_NAMES.clone()
                : new String[]{
                        ReminderLogic.OPTION_NAMES[0],
                        ReminderLogic.OPTION_NAMES[1],
                        ReminderLogic.OPTION_NAMES[2],
                        "Anuluj obecne przypomnienie ("
                                + Util.formatDateTime(existing.when) + ")",
                };
        String who = title == null || title.isEmpty() ? address : title;
        Ui.dialog(activity)
                .setTitle("Przypomnij o rozmowie: " + who)
                .setItems(items, (d, which) -> {
                    if (existing != null && which == 3) {
                        boolean removed = remove(activity, existing.id);
                        Toast.makeText(activity, removed
                                        ? "Anulowano przypomnienie o rozmowie."
                                        : "Nie udało się anulować przypomnienia "
                                                + "(mogło już się pokazać).",
                                Toast.LENGTH_SHORT).show();
                    } else {
                        long when = ReminderLogic.whenFor(which,
                                System.currentTimeMillis());
                        ReminderLogic.Entry e = add(activity, threadId,
                                address, who, when);
                        String msg = e == null
                                ? "Nie udało się ustawić przypomnienia."
                                : "Przypomnimy " + Util.formatDateTime(when)
                                        + " o rozmowie z: " + who + ".";
                        if (e != null && !ScheduledMessages.canExact(activity)) {
                            msg += " Bez zgody na dokładne alarmy może "
                                    + "spóźnić się o kilka–kilkanaście minut.";
                        }
                        Toast.makeText(activity, msg,
                                Toast.LENGTH_LONG).show();
                    }
                    if (afterChange != null) afterChange.run();
                })
                .setNegativeButton("Anuluj", null)
                .show();
    }
}
