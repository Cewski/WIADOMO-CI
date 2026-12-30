package pl.piotr.wiadomosci;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.provider.Telephony;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Raporty wysłania i doręczenia SMS (osobny PendingIntent na część,
 * tożsamość przez data URI wiadomosci://raport/<msgId>/<część>/<rodzaj>).
 *
 * Agregacja części jest trwała (commit) i monotoniczna — czysta
 * logika w SmsReportLogic. Ekran rozmowy pokazuje stan zbiorczy
 * w dymku: wysyłanie / wysłano / doręczono / błąd. „Wysłano”
 * dopiero po sukcesie wszystkich części, „doręczono” po raportach
 * doręczenia wszystkich, błąd, gdy choć jedna część padła;
 * duplikaty i spóźnione raporty nie cofają stanu.
 *
 * Wpis w providerze: Util.sendSms wstawia wiadomość jako OUTBOX,
 * tutaj po raporcie zmieniamy ją na SENT. Przy błędzie zostaje
 * OUTBOX ze statusem FAILED (kolumna status), bo typ FAILED
 * renderowałby się w rozmowie jako wiadomość przychodząca
 * (ConversationActivity uznaje za wychodzące SENT/OUTBOX/QUEUED),
 * a dymek i tak pokazuje „⚠ nie wysłano” ze stanu agregacji.
 *
 * Wynik końcowy wiążemy z wpisem zaplanowanym (extra scheduled_id):
 * ScheduledMessages.onSmsReport oznacza wpis jako wysłany/nieudany
 * i pokazuje powiadomienie.
 *
 * Stany MMS (ujemne id) nadal zapisuje setState() jako prosty napis.
 */
public class DeliveryReceiver extends BroadcastReceiver {
    public static final String ACTION_SENT = "pl.piotr.wiadomosci.SMS_SENT";
    public static final String ACTION_DELIVERED = "pl.piotr.wiadomosci.SMS_DELIVERED";

    public static final String STATE_SENDING = "wysylanie";
    public static final String STATE_SENT = "wyslano";
    public static final String STATE_DELIVERED = "doreczono";
    public static final String STATE_READ = "odczytano";
    public static final String STATE_FAILED = "blad";
    public static final String STATE_UNDELIVERED = "niedoreczono";
    public static final String STATE_PARTIAL = "czesciowo";
    public static final long SENDING_TIMEOUT_MS = 30L * 60L * 1000L;

    private static final String FILE = "raporty";
    private static final String AGG_PREFIX = "agg:";
    private static final int MAX_RECORDS = 600;
    private static final int KEEP_RECORDS = 500;
    private static final Object LOCK = new Object();

    @Override
    public void onReceive(Context context, Intent intent) {
        long msgId = intent.getLongExtra("msg_id", 0);
        int part = intent.getIntExtra("part", 0);
        int parts = intent.getIntExtra("parts", 1);
        long scheduledId = intent.getLongExtra("scheduled_id", 0);
        if (msgId == 0) {
            // Awaryjnie: msgId/część z data URI raportu.
            long[] fromUri = parseReportUri(intent.getData());
            if (fromUri == null) return;
            msgId = fromUri[0];
            part = (int) fromUri[1];
        }
        int kind = ACTION_DELIVERED.equals(intent.getAction())
                ? SmsReportLogic.KIND_DELIVERED : SmsReportLogic.KIND_SENT;
        int result = getResultCode();
        boolean ok = result == Activity.RESULT_OK;
        final long fMsgId = msgId;
        final int fPart = part;
        final int fParts = parts;
        final long fScheduledId = scheduledId;
        final Context app = context.getApplicationContext();
        final PendingResult pending = goAsync();
        new Thread(() -> {
            try {
                applyReport(app, fMsgId, kind, fPart, fParts, ok,
                        ok ? 0 : result, fScheduledId);
            } finally {
                pending.finish();
            }
        }).start();
    }

    /** wiadomosci://raport/<msgId>/<część>/<sent|delivered> → {msgId, część}. */
    static long[] parseReportUri(Uri uri) {
        if (uri == null) return null;
        List<String> seg = uri.getPathSegments();
        if (seg == null || seg.size() < 2) return null;
        try {
            return new long[]{Long.parseLong(seg.get(0)),
                    Long.parseLong(seg.get(1))};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * Zakłada rekord agregacji przed wysyłką (stan „wysyłanie”).
     * scheduledId = id wpisu zaplanowanego albo 0.
     */
    public static void begin(Context ctx, long msgId, int parts,
                             long scheduledId) {
        if (msgId == 0) return;
        synchronized (LOCK) {
            SharedPreferences sp = sp(ctx);
            SmsReportLogic.Record r = SmsReportLogic.begin(
                    parts, scheduledId, System.currentTimeMillis());
            SharedPreferences.Editor ed = sp.edit()
                    .putString(AGG_PREFIX + msgId, SmsReportLogic.encode(r))
                    .putString(String.valueOf(msgId), STATE_SENDING);
            pruneLocked(sp, ed, msgId);
            ed.commit();
        }
    }

    /**
     * Synchroniczny błąd wysyłki (wyjątek z SmsManager): całość
     * oznaczamy jako nieudaną. Bez powiadomienia o wpisie
     * zaplanowanym — tym zajmuje się wywołujący (ScheduledMessages),
     * który dostał wyjątek.
     */
    public static void failNow(Context ctx, long msgId, int errorCode) {
        if (msgId == 0) return;
        synchronized (LOCK) {
            SharedPreferences sp = sp(ctx);
            SmsReportLogic.Record r = loadLocked(sp, msgId);
            if (r == null) {
                r = SmsReportLogic.begin(1, 0, System.currentTimeMillis());
            }
            if (SmsReportLogic.failAll(r, errorCode,
                    System.currentTimeMillis())) {
                sp.edit()
                        .putString(AGG_PREFIX + msgId,
                                SmsReportLogic.encode(r))
                        .putString(String.valueOf(msgId), STATE_FAILED)
                        .commit();
                updateProvider(ctx, msgId, false);
            }
        }
    }

    private static void applyReport(Context ctx, long msgId, int kind,
                                    int part, int parts, boolean ok,
                                    int errorCode, long scheduledId) {
        int prevState;
        SmsReportLogic.Record r;
        synchronized (LOCK) {
            SharedPreferences sp = sp(ctx);
            r = loadLocked(sp, msgId);
            if (r == null) {
                r = SmsReportLogic.begin(parts, scheduledId,
                        System.currentTimeMillis());
            }
            if (scheduledId != 0 && r.scheduledId == 0) {
                r.scheduledId = scheduledId;
            }
            prevState = r.state;
            boolean changed = SmsReportLogic.apply(r, kind, part, parts,
                    ok, errorCode, System.currentTimeMillis());
            if (!changed) return; // duplikat raportu części
            SharedPreferences.Editor ed = sp.edit()
                    .putString(AGG_PREFIX + msgId, SmsReportLogic.encode(r))
                    .putString(String.valueOf(msgId), stateName(r.state));
            pruneLocked(sp, ed, msgId);
            ed.commit();
        }
        if (r.state == SmsReportLogic.SENT
                || r.state == SmsReportLogic.DELIVERED
                || r.state == SmsReportLogic.UNDELIVERED) {
            updateProvider(ctx, msgId, true);
        } else if (r.state == SmsReportLogic.FAILED
                || r.state == SmsReportLogic.PARTIAL_FAILED) {
            updateProvider(ctx, msgId, false);
        }
        // Wiązanie z wpisem zaplanowanym tylko przy pierwszym
        // przejściu do stanu końcowego wysyłki.
        if (r.scheduledId != 0 && !SmsReportLogic.isTerminal(prevState)
                && SmsReportLogic.isTerminal(r.state)) {
            boolean success = r.state != SmsReportLogic.FAILED
                    && r.state != SmsReportLogic.PARTIAL_FAILED;
            String error = success ? "" : failureText(r);
            ScheduledMessages.onSmsReport(ctx, r.scheduledId, success, error);
        }
    }

    private static String failureText(SmsReportLogic.Record r) {
        String base = SmsReportLogic.errorText(r.lastErrorCode);
        if (r.parts > 1) {
            return "Nie wysłano " + r.sentFail.size() + " z " + r.parts
                    + " części wiadomości: " + base + ".";
        }
        return "Nie udało się wysłać: " + base + ".";
    }

    /**
     * OUTBOX → SENT po potwierdzonej wysyłce; przy błędzie wpis
     * zostaje OUTBOX, ale ze statusem FAILED (patrz komentarz klasy).
     * Dotykamy tylko wpisów OUTBOX/QUEUED, żeby nie ruszać cudzych.
     */
    private static void updateProvider(Context ctx, long msgId, boolean sent) {
        if (msgId <= 0) return; // syntetyczne id bez wpisu w providerze
        try {
            ContentValues v = new ContentValues();
            if (sent) {
                v.put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_SENT);
                v.put(Telephony.Sms.STATUS, Telephony.Sms.STATUS_COMPLETE);
            } else {
                v.put(Telephony.Sms.STATUS, Telephony.Sms.STATUS_FAILED);
            }
            ctx.getContentResolver().update(Telephony.Sms.CONTENT_URI, v,
                    Telephony.Sms._ID + "=? AND " + Telephony.Sms.TYPE
                            + " IN (?,?)",
                    new String[]{String.valueOf(msgId),
                            String.valueOf(Telephony.Sms.MESSAGE_TYPE_OUTBOX),
                            String.valueOf(Telephony.Sms.MESSAGE_TYPE_QUEUED)});
        } catch (Exception ignored) {}
    }

    private static SharedPreferences sp(Context ctx) {
        return ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    private static SmsReportLogic.Record loadLocked(SharedPreferences sp,
                                                    long msgId) {
        return SmsReportLogic.decode(sp.getString(AGG_PREFIX + msgId, null));
    }

    /**
     * Przycina najstarsze rekordy agregacji (i ich proste stany),
     * zamiast kasować wszystko naraz. Wołane pod LOCK, dopisuje
     * usunięcia do edytora przed commit().
     */
    private static void pruneLocked(SharedPreferences sp,
                                    SharedPreferences.Editor ed,
                                    long keepMsgId) {
        Map<String, ?> all = sp.getAll();
        if (all.size() <= MAX_RECORDS) return;
        List<long[]> agg = new ArrayList<>(); // {updatedAt, msgId}
        for (Map.Entry<String, ?> e : all.entrySet()) {
            String key = e.getKey();
            if (!key.startsWith(AGG_PREFIX)) continue;
            long id;
            try {
                id = Long.parseLong(key.substring(AGG_PREFIX.length()));
            } catch (NumberFormatException bad) {
                continue;
            }
            if (id == keepMsgId) continue;
            SmsReportLogic.Record r = e.getValue() instanceof String
                    ? SmsReportLogic.decode((String) e.getValue()) : null;
            agg.add(new long[]{r == null ? 0 : r.updatedAt, id});
        }
        agg.sort((a, b) -> Long.compare(a[0], b[0]));
        int excess = all.size() - KEEP_RECORDS;
        for (long[] item : agg) {
            if (excess <= 0) break;
            ed.remove(AGG_PREFIX + item[1]);
            ed.remove(String.valueOf(item[1]));
            excess -= 2;
        }
    }

    /**
     * Prosty stan bez agregacji (MMS pod ujemnym id). Zapis commit(),
     * bez kasowania wszystkich stanów przy przekroczeniu limitu.
     * Przejścia monotoniczne (MmsReportLogic.merge): spóźniony callback
     * wysyłki nie cofa „doręczono”/„odczytano” z raportu MMS, a raport
     * doręczenia wygrywa z wcześniejszym błędem wysyłki.
     */
    public static void setState(Context ctx, long msgId, String state) {
        synchronized (LOCK) {
            SharedPreferences sp = sp(ctx);
            String current = sp.getString(String.valueOf(msgId), null);
            String merged = MmsReportLogic.merge(current, state);
            if (merged == null || merged.equals(current)) return;
            SharedPreferences.Editor ed =
                    sp.edit().putString(String.valueOf(msgId), merged)
                            .putLong(msgId + ":at", System.currentTimeMillis());
            pruneLocked(sp, ed, msgId);
            ed.commit();
        }
    }

    /**
     * Kasuje rekord raportu wiadomości (po ponowieniu wysyłki stary
     * wpis znika z rozmowy, więc jego stan „nie wysłano” nie może
     * zostać i straszyć przy nowej wiadomości o tym samym id).
     */
    public static void forget(Context ctx, long msgId) {
        if (msgId == 0) return;
        synchronized (LOCK) {
            sp(ctx).edit()
                    .remove(AGG_PREFIX + msgId)
                    .remove(String.valueOf(msgId))
                    .commit();
        }
    }

    /** Stan z timeoutem „wysyłanie” (30 min): po nim wolno ponowić. */
    public static String getEffectiveState(Context ctx, long msgId, long date) {
        String state = getState(ctx, msgId);
        if (!STATE_SENDING.equals(state)) return state;
        long updated = 0;
        SharedPreferences sp = sp(ctx);
        SmsReportLogic.Record r =
                SmsReportLogic.decode(sp.getString(AGG_PREFIX + msgId, null));
        if (r != null) updated = r.updatedAt;
        if (updated <= 0) updated = sp.getLong(msgId + ":at", 0);
        long basis = updated > 0 ? updated : date;
        if (basis > 0 && System.currentTimeMillis() - basis > SENDING_TIMEOUT_MS) {
            return STATE_FAILED;
        }
        return state;
    }

    public static String getState(Context ctx, long msgId) {
        SharedPreferences sp = sp(ctx);
        SmsReportLogic.Record r =
                SmsReportLogic.decode(sp.getString(AGG_PREFIX + msgId, null));
        if (r != null) return stateName(r.state);
        return sp.getString(String.valueOf(msgId), null);
    }

    static String stateName(int state) {
        switch (state) {
            case SmsReportLogic.SENT: return STATE_SENT;
            case SmsReportLogic.DELIVERED: return STATE_DELIVERED;
            case SmsReportLogic.FAILED: return STATE_FAILED;
            case SmsReportLogic.PARTIAL_FAILED: return STATE_PARTIAL;
            case SmsReportLogic.UNDELIVERED: return STATE_UNDELIVERED;
            default: return STATE_SENDING;
        }
    }

    /** Etykieta statusu po polsku (zgodność; UI używa label(Context, …)). */
    public static String label(String state) {
        if (state == null) return "";
        switch (state) {
            case STATE_SENDING: return " · ⏳ wysyłanie";
            case STATE_SENT: return " · ✓ wysłano";
            case STATE_DELIVERED: return " · ✓✓ doręczono";
            case STATE_READ: return " · ✓✓ odczytano";
            case STATE_FAILED: return " · ⚠ nie wysłano";
            case STATE_UNDELIVERED: return " · ⚠ niedoręczono";
            case STATE_PARTIAL: return " · ⚠ wysłano częściowo";
            default: return "";
        }
    }

    /** Etykieta statusu w języku systemu (strings.xml PL/EN, v0.30.0). */
    public static String label(Context ctx, String state) {
        if (state == null || ctx == null) return label(state);
        switch (state) {
            case STATE_SENDING: return ctx.getString(R.string.status_sending);
            case STATE_SENT: return ctx.getString(R.string.status_sent);
            case STATE_DELIVERED: return ctx.getString(R.string.status_delivered);
            case STATE_READ: return ctx.getString(R.string.status_read);
            case STATE_FAILED: return ctx.getString(R.string.status_failed);
            case STATE_UNDELIVERED:
                return ctx.getString(R.string.status_undelivered);
            case STATE_PARTIAL:
                return " · ⚠ wysłano częściowo";
            default: return "";
        }
    }
}
