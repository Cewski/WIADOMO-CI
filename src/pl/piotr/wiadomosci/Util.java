package pl.piotr.wiadomosci;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.ContactsContract;
import android.provider.Telephony;
import android.telephony.SmsManager;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import android.app.Activity;
import android.app.AlertDialog;
import android.media.RingtoneManager;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class Util {
    private Util() {}

    public static boolean isDefaultSmsApp(Context ctx) {
        // Dwa źródła prawdy: pakiet domyślnej aplikacji SMS oraz rola ROLE_SMS.
        // Na części telefonów (np. HONOR) jedno z nich może nie odzwierciedlać
        // ustawienia z ekranu „Aplikacje domyślne”, więc wystarczy jedno „tak”.
        try {
            String def = Telephony.Sms.getDefaultSmsPackage(ctx);
            if (def != null && def.equals(ctx.getPackageName())) return true;
        } catch (Exception ignored) {}
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                android.app.role.RoleManager rm =
                        ctx.getSystemService(android.app.role.RoleManager.class);
                if (rm != null && rm.isRoleHeld(android.app.role.RoleManager.ROLE_SMS)) {
                    return true;
                }
            } catch (Exception ignored) {}
        }
        return false;
    }

    public static boolean hasPerm(Context ctx, String perm) {
        return ctx.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED;
    }

    /** Nazwa kontaktu dla numeru albo sam numer. */
    public static String contactName(Context ctx, String address) {
        if (address == null || address.trim().isEmpty()) return "Nieznany nadawca";
        if (hasPerm(ctx, android.Manifest.permission.READ_CONTACTS)) {
            try {
                Uri uri = Uri.withAppendedPath(
                        ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(address));
                Cursor c = ctx.getContentResolver().query(uri,
                        new String[]{ContactsContract.PhoneLookup.DISPLAY_NAME}, null, null, null);
                if (c != null) {
                    try {
                        if (c.moveToFirst()) {
                            String name = c.getString(0);
                            if (name != null && !name.trim().isEmpty()) return name;
                        }
                    } finally { c.close(); }
                }
            } catch (Exception ignored) {}
        }
        return address;
    }


    /** Mapa id -> adres z tabeli canonical_addresses (jedno zapytanie dla wszystkich wątków). */
    public static Map<String, String> canonicalAddresses(Context ctx) {
        Map<String, String> map = new HashMap<>();
        try {
            Cursor c = ctx.getContentResolver().query(
                    Uri.parse("content://mms-sms/canonical-addresses"),
                    new String[]{"_id", "address"}, null, null, null);
            if (c != null) {
                try {
                    int idCol = c.getColumnIndex("_id");
                    int addrCol = c.getColumnIndex("address");
                    while (c.moveToNext()) {
                        if (idCol >= 0 && addrCol >= 0 && c.getString(addrCol) != null) {
                            map.put(String.valueOf(c.getLong(idCol)), c.getString(addrCol).trim());
                        }
                    }
                } finally { c.close(); }
            }
        } catch (Exception ignored) {}
        return map;
    }

    /**
     * Adresy rozmówcy dla wątku. Najpierw recipient_ids -> canonical_addresses,
     * a gdy to nie zadziała (np. producent ogranicza tę tabelę), adres z najnowszego
     * SMS-a w wątku, a dla wątku MMS — z tabeli addr wiadomości MMS.
     */
    public static String resolveThreadAddresses(Context ctx, long threadId,
                                                  String recipientIds,
                                                  Map<String, String> canonical) {
        StringBuilder sb = new StringBuilder();
        if (recipientIds != null) {
            for (String id : recipientIds.trim().split("\\s+")) {
                String addr = canonical != null ? canonical.get(id) : null;
                if (addr == null || addr.isEmpty()) {
                    try {
                        Cursor c = ctx.getContentResolver().query(
                                Uri.parse("content://mms-sms/canonical-addresses/" + id),
                                new String[]{"address"}, null, null, null);
                        if (c != null) {
                            try {
                                if (c.moveToFirst()) addr = c.getString(0);
                            } finally { c.close(); }
                        }
                    } catch (Exception ignored) {}
                }
                if (addr != null && !addr.trim().isEmpty()
                        && sb.indexOf(addr.trim()) < 0) {
                    if (sb.length() > 0) sb.append(", ");
                    sb.append(addr.trim());
                }
            }
        }
        if (sb.length() == 0 && threadId > 0) {
            String addr = latestSmsAddress(ctx, threadId);
            if (addr == null || addr.isEmpty()) addr = latestMmsAddress(ctx, threadId);
            if (addr != null) sb.append(addr.trim());
        }
        return sb.toString();
    }

    private static String latestSmsAddress(Context ctx, long threadId) {
        try {
            Cursor c = ctx.getContentResolver().query(Telephony.Sms.CONTENT_URI,
                    new String[]{Telephony.Sms.ADDRESS},
                    Telephony.Sms.THREAD_ID + "=? AND " + Telephony.Sms.ADDRESS + " IS NOT NULL",
                    new String[]{String.valueOf(threadId)},
                    Telephony.Sms.DATE + " DESC LIMIT 1");
            if (c != null) {
                try {
                    if (c.moveToFirst()) return c.getString(0);
                } finally { c.close(); }
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static String latestMmsAddress(Context ctx, long threadId) {
        long mmsId = -1;
        try {
            Cursor c = ctx.getContentResolver().query(Telephony.Mms.CONTENT_URI,
                    new String[]{Telephony.Mms._ID},
                    Telephony.Mms.THREAD_ID + "=?",
                    new String[]{String.valueOf(threadId)},
                    Telephony.Mms.DATE + " DESC LIMIT 1");
            if (c != null) {
                try {
                    if (c.moveToFirst()) mmsId = c.getLong(0);
                } finally { c.close(); }
            }
        } catch (Exception ignored) {}
        if (mmsId <= 0) return null;
        // type 137 = nadawca (From), 151 = odbiorca (To); pomijamy własny adres insert-address-token.
        String fallback = null;
        try {
            Cursor c = ctx.getContentResolver().query(
                    Uri.parse("content://mms/" + mmsId + "/addr"),
                    new String[]{"address", "type"}, null, null, null);
            if (c != null) {
                try {
                    while (c.moveToNext()) {
                        String addr = c.getString(0);
                        int type = c.getInt(1);
                        if (addr == null || addr.trim().isEmpty()
                                || addr.contains("insert-address-token")) continue;
                        if (type == 137) return addr.trim();
                        if (fallback == null) fallback = addr.trim();
                    }
                } finally { c.close(); }
            }
        } catch (Exception ignored) {}
        return fallback;
    }

    public static String formatDate(long millis) {
        return Dates.formatDate(millis);
    }

    public static String formatTime(long millis) {
        return Dates.formatTime(millis);
    }

    /** Etykieta separatora daty: Dziś / Wczoraj / data. */
    public static String formatDayLabel(long millis) {
        return Dates.formatDayLabel(millis);
    }

    public static String formatDateTime(long millis) {
        return new SimpleDateFormat("d.MM.yyyy HH:mm", Locale.getDefault()).format(new Date(millis));
    }

    // Licznik syntetycznych id raportów (gdy brak wpisu w providerze).
    private static final java.util.concurrent.atomic.AtomicLong SYNTHETIC_SEQ =
            new java.util.concurrent.atomic.AtomicLong();

    // ------------------------------------------------------------------
    // Dual SIM (v0.15.0) — bez nowych uprawnień.
    //
    // Wybór karty zapisuje Prefs (subId albo -1 = systemowa). Lista
    // aktywnych subskrypcji wymaga READ_PHONE_STATE, którego świadomie
    // NIE dodajemy: bez niego availableSubscriptions() zwraca pustą
    // listę (UI pokazuje tylko „Systemowa (domyślna)”), a walidacja
    // wyboru degraduje się do próby użycia wybranej karty — błąd
    // nieaktywnej karty zgłosi system czytelnym kodem, wiadomość
    // zostanie oznaczona jako nieudana. Gdy uprawnienie jest już
    // przyznane z innego powodu, lista i walidacja działają w pełni,
    // a karta na pewno nieaktywna jest omijana na rzecz domyślnej.
    // ------------------------------------------------------------------

    /** Jedna karta SIM do wyboru w ustawieniach. */
    public static final class SimOption {
        public final int subscriptionId;
        /** Etykieta do UI, np. „SIM 1 · Orange” (bez numeru telefonu). */
        public final String label;
        public final boolean isDefaultSms;

        SimOption(int subscriptionId, String label, boolean isDefaultSms) {
            this.subscriptionId = subscriptionId;
            this.label = label;
            this.isDefaultSms = isDefaultSms;
        }
    }

    /** Domyślna subskrypcja SMS systemu albo -1 (bez uprawnień). */
    public static int defaultSmsSubscriptionId(Context ctx) {
        try {
            int id = SubscriptionManager.getDefaultSmsSubscriptionId();
            return SimLogic.isPlausibleSubId(id) ? id : SimLogic.DEFAULT_SUB_ID;
        } catch (Exception e) {
            return SimLogic.DEFAULT_SUB_ID;
        }
    }

    /**
     * Identyfikatory aktywnych subskrypcji albo null, gdy nie da się
     * ich odczytać (zwykle brak READ_PHONE_STATE). Null znaczy
     * „nie wiemy”, a nie „brak kart” — patrz SimLogic.isChosenUsable.
     */
    public static int[] activeSubscriptionIds(Context ctx) {
        if (!hasPerm(ctx, android.Manifest.permission.READ_PHONE_STATE)) {
            return null;
        }
        try {
            SubscriptionManager sm = ctx.getSystemService(
                    SubscriptionManager.class);
            if (sm == null) return null;
            List<SubscriptionInfo> infos = sm.getActiveSubscriptionInfoList();
            if (infos == null) return null;
            int[] ids = new int[infos.size()];
            for (int i = 0; i < infos.size(); i++) {
                ids[i] = infos.get(i).getSubscriptionId();
            }
            return ids;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Karty SIM do wyboru w ustawieniach. Bez READ_PHONE_STATE lista
     * jest pusta — UI ma wtedy pokazać tylko opcję systemową
     * (SimLogic.DEFAULT_LABEL) i ewentualnie wyjaśnić, że lista kart
     * wymaga uprawnienia, którego aplikacja nie prosi.
     */
    public static List<SimOption> availableSubscriptions(Context ctx) {
        List<SimOption> out = new ArrayList<>();
        if (!hasPerm(ctx, android.Manifest.permission.READ_PHONE_STATE)) {
            return out;
        }
        try {
            SubscriptionManager sm = ctx.getSystemService(
                    SubscriptionManager.class);
            if (sm == null) return out;
            List<SubscriptionInfo> infos = sm.getActiveSubscriptionInfoList();
            if (infos == null) return out;
            int defaultId = defaultSmsSubscriptionId(ctx);
            for (SubscriptionInfo info : infos) {
                int subId = info.getSubscriptionId();
                if (!SimLogic.isPlausibleSubId(subId)) continue;
                StringBuilder label = new StringBuilder();
                int slot = info.getSimSlotIndex();
                label.append(slot >= 0 ? "SIM " + (slot + 1) : "Karta SIM");
                CharSequence display = info.getDisplayName();
                CharSequence carrier = info.getCarrierName();
                String name = display != null && display.length() > 0
                        ? display.toString()
                        : carrier != null ? carrier.toString() : "";
                if (!name.trim().isEmpty()) {
                    label.append(" · ").append(name.trim());
                }
                if (subId == defaultId) label.append(" (domyślna SMS)");
                out.add(new SimOption(subId, label.toString(),
                        subId == defaultId));
            }
        } catch (Exception ignored) {
            // Brak dostępu do listy kart nie może psuć ustawień.
            return new ArrayList<>();
        }
        return out;
    }

    /**
     * Faktyczna subskrypcja dla limitów operatora i roamingu:
     * wybrana karta (gdy używalna), inaczej domyślna SMS systemu.
     * Może zwrócić -1, gdy system nie ma domyślnej subskrypcji.
     */
    public static int effectiveSubscriptionId(Context ctx) {
        return SimLogic.effectiveSubId(Prefs.simSubscriptionId(ctx),
                activeSubscriptionIds(ctx), defaultSmsSubscriptionId(ctx));
    }

    /**
     * SmsManager dla wybranej karty SIM. Gdy karta nie jest wybrana,
     * jest nieprawidłowa albo na pewno nieaktywna — manager domyślny
     * (zachowanie sprzed v0.15.0). Błąd utworzenia managera dla karty
     * też kończy się fallbackiem do domyślnego, nigdy wyjątkiem.
     */
    public static SmsManager smsManager(Context ctx) {
        SmsManager base = null;
        if (Build.VERSION.SDK_INT >= 31) {
            base = ctx.getSystemService(SmsManager.class);
        }
        if (base == null) base = SmsManager.getDefault();
        int subId = SimLogic.resolveSubId(Prefs.simSubscriptionId(ctx),
                activeSubscriptionIds(ctx));
        if (subId == SimLogic.DEFAULT_SUB_ID) return base;
        try {
            SmsManager forSub = Build.VERSION.SDK_INT >= 31
                    ? base.createForSubscriptionId(subId)
                    : SmsManager.getSmsManagerForSubscriptionId(subId);
            return forSub != null ? forSub : base;
        } catch (Exception e) {
            return base;
        }
    }

    /**
     * Czy faktyczna karta SIM jest w roamingu. Bez uprawnień:
     * TelephonyManager.isNetworkRoaming ich nie wymaga. Gdy nie da
     * się ustalić, zwracamy false — zachowanie sprzed v0.15.0
     * (auto-pobieranie MMS działa), zamiast blokować pobieranie
     * na podstawie zgadywania.
     */
    public static boolean isRoaming(Context ctx) {
        try {
            TelephonyManager tm = ctx.getSystemService(
                    TelephonyManager.class);
            if (tm == null) return false;
            int subId = effectiveSubscriptionId(ctx);
            if (SimLogic.isPlausibleSubId(subId)) {
                try {
                    TelephonyManager forSub =
                            tm.createForSubscriptionId(subId);
                    if (forSub != null) tm = forSub;
                } catch (Exception ignored) {}
            }
            return tm.isNetworkRoaming();
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Wysyła SMS (dzieląc na części). Stosuje ustawienia: podpis
     * i raporty doręczenia. Zwraca id wiadomości w providerze
     * (dodatnie) albo syntetyczne id raportu (ujemne, gdy nie jesteśmy
     * domyślną aplikacją albo zapis do providera się nie udał).
     *
     * Uczciwe statusy: sentIntent przekazujemy ZAWSZE, niezależnie
     * od ustawienia raportów doręczenia, osobny PendingIntent na
     * każdą część (tożsamość przez data URI
     * wiadomosci://raport/<msgId>/<część>/<sent|delivered>).
     * Wpis w providerze zaczyna jako OUTBOX i dopiero raport
     * wysłania zmienia go na SENT (DeliveryReceiver); przy błędzie
     * zostaje OUTBOX ze statusem FAILED, a dymek pokazuje
     * „⚠ nie wysłano”. Wyjątek z SmsManager (np. brak uprawnienia)
     * oznacza agregację jako nieudaną i leci dalej do wywołującego.
     */
    public static long sendSms(Context ctx, String address, String body,
                               long scheduledId) {
        String signature = Prefs.getString(ctx, Prefs.SIGNATURE, "").trim();
        if (!signature.isEmpty() && !body.endsWith(signature)) {
            body = body + "\n" + signature;
        }
        boolean delivery = Prefs.getBool(ctx, Prefs.DELIVERY, false);
        // Wybrana karta SIM (dual SIM) albo systemowa; fallback
        // do domyślnej przy nieprawidłowej/nieaktywnej karcie.
        SmsManager sm = smsManager(ctx);
        ArrayList<String> parts = sm.divideMessage(body);
        if (parts == null || parts.isEmpty()) {
            throw new IllegalArgumentException("Wiadomość jest pusta.");
        }
        long msgId = 0;
        if (isDefaultSmsApp(ctx)) {
            try {
                long threadId = Telephony.Threads.getOrCreateThreadId(ctx, address);
                ContentValues v = new ContentValues();
                v.put(Telephony.Sms.ADDRESS, address);
                v.put(Telephony.Sms.BODY, body);
                v.put(Telephony.Sms.DATE, System.currentTimeMillis());
                v.put(Telephony.Sms.READ, 1);
                v.put(Telephony.Sms.SEEN, 1);
                v.put(Telephony.Sms.THREAD_ID, threadId);
                v.put(Telephony.Sms.STATUS, Telephony.Sms.STATUS_PENDING);
                Uri inserted = ctx.getContentResolver()
                        .insert(Telephony.Sms.Outbox.CONTENT_URI, v);
                if (inserted != null) {
                    try { msgId = Long.parseLong(inserted.getLastPathSegment()); }
                    catch (Exception ignored) {}
                }
            } catch (Exception ignored) {}
        }
        if (msgId <= 0) {
            // Brak wpisu w providerze: syntetyczne, duże ujemne id
            // (nie koliduje z ujemnymi id MMS w raportach).
            msgId = -((System.currentTimeMillis() << 10)
                    | (SYNTHETIC_SEQ.incrementAndGet() & 0x3ff));
        }
        DeliveryReceiver.begin(ctx, msgId, parts.size(), scheduledId);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT
                | PendingIntent.FLAG_IMMUTABLE;
        ArrayList<PendingIntent> sentList = new ArrayList<>();
        ArrayList<PendingIntent> deliveredList = delivery
                ? new ArrayList<PendingIntent>() : null;
        for (int i = 0; i < parts.size(); i++) {
            Intent sentIntent = new Intent(ctx, DeliveryReceiver.class)
                    .setAction(DeliveryReceiver.ACTION_SENT)
                    .setData(Uri.parse("wiadomosci://raport/" + msgId
                            + "/" + i + "/sent"))
                    .putExtra("msg_id", msgId)
                    .putExtra("part", i)
                    .putExtra("parts", parts.size())
                    .putExtra("scheduled_id", scheduledId);
            sentList.add(PendingIntent.getBroadcast(ctx, i, sentIntent, flags));
            if (delivery) {
                Intent deliveredIntent = new Intent(ctx, DeliveryReceiver.class)
                        .setAction(DeliveryReceiver.ACTION_DELIVERED)
                        .setData(Uri.parse("wiadomosci://raport/" + msgId
                                + "/" + i + "/delivered"))
                        .putExtra("msg_id", msgId)
                        .putExtra("part", i)
                        .putExtra("parts", parts.size())
                        .putExtra("scheduled_id", scheduledId);
                deliveredList.add(PendingIntent.getBroadcast(
                        ctx, i, deliveredIntent, flags));
            }
        }
        try {
            if (parts.size() > 1) {
                sm.sendMultipartTextMessage(address, null, parts,
                        sentList, deliveredList);
            } else {
                sm.sendTextMessage(address, null, body, sentList.get(0),
                        deliveredList == null ? null : deliveredList.get(0));
            }
        } catch (RuntimeException e) {
            DeliveryReceiver.failNow(ctx, msgId, 0);
            throw e;
        }
        return msgId;
    }

    /** Wysyła SMS bez wiązania z wpisem zaplanowanym. */
    public static void sendSms(Context ctx, String address, String body) {
        sendSms(ctx, address, body, 0);
    }

    /** Tekst licznika znaków, np. „123 znaki · 1 SMS (zostało 37)”. */
    public static String counterText(String body) {
        if (body == null || body.isEmpty()) return "0 znaków";
        try {
            int[] r = android.telephony.SmsMessage.calculateLength(body, false);
            int parts = r[0];
            int remaining = r[2];
            return body.length() + " znaków · " + parts + " SMS (zostało " + remaining + ")";
        } catch (Exception e) {
            return body.length() + " znaków";
        }
    }

    /** Prośba o ustawienie jako domyślna aplikacja SMS. */
    public static void requestDefaultRole(Activity activity) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                android.app.role.RoleManager rm =
                        activity.getSystemService(android.app.role.RoleManager.class);
                if (rm != null && rm.isRoleAvailable(android.app.role.RoleManager.ROLE_SMS)
                        && !rm.isRoleHeld(android.app.role.RoleManager.ROLE_SMS)) {
                    activity.startActivityForResult(
                            rm.createRequestRoleIntent(android.app.role.RoleManager.ROLE_SMS), 42);
                    return;
                }
            }
            Intent i = new Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT);
            i.putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, activity.getPackageName());
            activity.startActivity(i);
        } catch (Exception e) {
            Toast.makeText(activity, "Nie udało się otworzyć ustawień: " + e.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    /** Ekran wyjaśniający uprawnienia i prywatność. */
    public static void showPrivacyInfo(Activity activity) {
        String text = "Ta aplikacja zastępuje systemowe Wiadomości, więc Android "
                + "wymaga dla niej dostępu do SMS-ów i MMS-ów:\n\n"
                + "• odczyt wiadomości — żeby pokazać listę rozmów i historię,\n"
                + "• wysyłanie SMS — żeby wysyłać Twoje wiadomości,\n"
                + "• odbiór SMS/MMS — żeby zapisywać nowe wiadomości i pokazywać powiadomienia,\n"
                + "• kontakty — tylko żeby zamiast numeru pokazać nazwę osoby,\n"
                + "• powiadomienia — żeby informować o nowych wiadomościach "
                + "i pozwalać na szybką odpowiedź bez otwierania aplikacji,\n"
                + "• uruchamianie po restarcie telefonu i dokładne alarmy — "
                + "tylko żeby wysłać wiadomości zaplanowane przez Ciebie na "
                + "konkretną godzinę i pokazać ustawione przez Ciebie "
                + "przypomnienia o rozmowach (zgodę na dokładne alarmy "
                + "przyznajesz w ustawieniach systemu; bez niej działa "
                + "alarm niedokładny),\n"
                + "• mikrofon — tylko gdy sam nagrywasz wiadomość głosową; "
                + "nagranie wysyła się jako MMS do wybranego odbiorcy,\n"
                + "• aparat — bez uprawnienia do kamery: wideo nagrywa aplikacja "
                + "aparatu, a my dostajemy tylko gotowy plik do wysyłki MMS,\n"
                + "• internet — do wysyłania i pobierania MMS-ów przez "
                + "serwer MMS Twojego operatora (MMSC), tak jak robi to systemowa "
                + "aplikacja Wiadomości oraz — jeśli włączysz automatyczny podgląd "
                + "linków — do pobrania tytułu i obrazu strony z linku w wiadomości "
                + "(strona zobaczy Twój adres IP; możesz to wyłączyć w Ustawieniach).\n\n"
                + "Zdjęcie tła rozmowy, szybkie szablony, kolory i tła rozmów, "
                + "zaplanowane wiadomości i przypomnienia zapisują się tylko "
                + "w pamięci aplikacji na telefonie. Eksport rozmowy do TXT/PDF "
                + "zapisuje plik wyłącznie w miejscu wybranym przez Ciebie.\n\n"
                + "Wiadomości zostają na Twoim telefonie, w systemowej bazie Androida. "
                + "Aplikacja nie łączy się z żadnym serwerem twórcy, nie ma analityki "
                + "ani reklam i nie wysyła Twoich wiadomości ani kontaktów nigdzie "
                + "poza sieć operatora przy wysyłce SMS/MMS; przy podglądzie linku "
                + "żądanie idzie tylko do strony z tego linku i nie zawiera treści "
                + "wiadomości.\n\n"
                + "Android ostrzega przy instalacji aplikacji spoza Sklepu Play, które "
                + "mają dostęp do SMS-ów — to zabezpieczenie przed szkodliwymi aplikacjami. "
                + "Decyzja o instalacji i przyznaniu uprawnień należy do Ciebie.";
        Ui.dialog(activity)
                .setTitle("Dostęp do wiadomości i prywatność")
                .setMessage(text)
                .setPositiveButton("Zamknij", null)
                .show();
    }

    /** Stabilny identyfikator powiadomienia rozmowy (do anulowania po przeczytaniu). */
    public static int notificationId(long threadId, String address) {
        if (threadId > 0) return 100000 + (int) (threadId & 0xffffff);
        int h = address == null ? 0 : Math.abs(address.hashCode() & 0xffffff);
        return 20000000 + h;
    }

    /** Anuluje powiadomienie rozmowy (np. po szybkiej odpowiedzi). */
    public static void cancelNotification(Context ctx, long threadId, String address) {
        try {
            NotificationManager nm = (NotificationManager)
                    ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(notificationId(threadId, address));
        } catch (Exception ignored) {}
    }

    /**
     * Oznacza całą rozmowę jako przeczytaną (SMS i MMS).
     * Zwraca thread_id albo -1, gdy nie udało się go ustalić.
     */
    public static long markThreadRead(Context ctx, long threadId, String address) {
        long tid = threadId;
        if (tid <= 0 && address != null && !address.trim().isEmpty()) {
            try {
                tid = Telephony.Threads.getOrCreateThreadId(ctx, address.trim());
            } catch (Exception ignored) {}
        }
        if (tid <= 0) return -1;
        try {
            ContentValues v = new ContentValues();
            v.put(Telephony.Sms.READ, 1);
            v.put(Telephony.Sms.SEEN, 1);
            ctx.getContentResolver().update(Telephony.Sms.CONTENT_URI, v,
                    Telephony.Sms.THREAD_ID + "=? AND " + Telephony.Sms.READ + "=0",
                    new String[]{String.valueOf(tid)});
        } catch (Exception ignored) {}
        try {
            ContentValues v = new ContentValues();
            v.put(Telephony.Mms.READ, 1);
            v.put(Telephony.Mms.SEEN, 1);
            ctx.getContentResolver().update(Telephony.Mms.CONTENT_URI, v,
                    Telephony.Mms.THREAD_ID + "=? AND " + Telephony.Mms.READ + "=0",
                    new String[]{String.valueOf(tid)});
        } catch (Exception ignored) {}
        UnreadBadge.refreshAsync(ctx);
        return tid;
    }

    private static String ensureMessageChannel(Context ctx, NotificationManager nm,
                                               boolean preview) {
        boolean vibrate = Prefs.getBool(ctx, Prefs.NOTIF_VIBRATE, true);
        boolean sound = Prefs.getBool(ctx, Prefs.NOTIF_SOUND, true);
        // Kanał powiadomień jest niezmienny po utworzeniu, więc każda kombinacja
        // wibracji/dźwięku ma własny kanał.
        String channelId = "wiadomosci_w" + (vibrate ? 1 : 0) + "_d" + (sound ? 1 : 0);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(channelId, "Wiadomości",
                    NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription("Nowe wiadomości SMS i MMS");
            ch.enableVibration(vibrate);
            if (vibrate) ch.setVibrationPattern(new long[]{0, 250, 120, 250});
            if (sound) {
                ch.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION), null);
            } else {
                ch.setSound(null, null);
            }
            ch.setLockscreenVisibility(preview
                    ? Notification.VISIBILITY_PUBLIC : Notification.VISIBILITY_PRIVATE);
            nm.createNotificationChannel(ch);
        }
        return channelId;
    }

    /**
     * Powiadomienie o nowej wiadomości SMS/MMS. Wywoływane tylko dla
     * rozmów niewyciszonych i niezablokowanych (decyzja w odbiornikach);
     * tutaj respektujemy ustawienia powiadomień i podglądu treści.
     * Akcje: „Odpowiedz” (RemoteInput, wysyła SMS do nadawcy — można
     * wyłączyć w Ustawieniach → Powiadomienia) oraz
     * „Oznacz jako przeczytane”.
     *
     * Blokada aplikacji (W1): przy włączonej blokadzie powiadomienie
     * nie pokazuje nadawcy ani treści i nie ma akcji szybkiej
     * odpowiedzi ani „oznacz jako przeczytane” — dotknięcie otwiera
     * aplikację, która poprosi o odblokowanie. Przy wyłączonym
     * podglądzie tytuł też nie zdradza nadawcy (S9).
     */
    public static void notifyMessage(Context ctx, String title, String text, long threadId, String address) {
        if (!Prefs.getBool(ctx, Prefs.NOTIF, true)) return;
        // Tryb „nie przeszkadzać” w aplikacji (harmonogram nocny):
        // wiadomość jest zapisana i licznik na ikonie się aktualizuje,
        // ale powiadomienie nie budzi — wyjątek: przypięte rozmowy,
        // jeśli użytkownik go włączył.
        if (Prefs.dndSilences(ctx, address)) {
            UnreadBadge.refreshAsync(ctx);
            return;
        }
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        boolean locked = AppLock.enabled(ctx);
        boolean preview = !locked && Prefs.notifPreviewVisible(ctx);
        String channelId = ensureMessageChannel(ctx, nm, preview);
        Intent open;
        if (threadId > 0 || (address != null && !address.isEmpty())) {
            open = new Intent(ctx, ConversationActivity.class);
            open.putExtra("thread_id", threadId);
            open.putExtra("address", address);
            open.putExtra("title", title);
        } else {
            open = new Intent(ctx, MainActivity.class);
        }
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        open.setData(Uri.parse("wiadomosci://rozmowa/" + threadId + "/"
                + Uri.encode(address == null ? "" : address)));
        PendingIntent pi = PendingIntent.getActivity(ctx, (int) (threadId & 0xffff), open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String shownText = preview ? text : "Nowa wiadomość";
        String shownTitle = preview ? title : "Wiadomości";
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(ctx, channelId)
                : new Notification.Builder(ctx);
        b.setSmallIcon(R.drawable.ic_notification)
                .setColor(Ui.accent(ctx))
                .setContentTitle(shownTitle)
                .setContentText(shownText)
                .setContentIntent(pi)
                .setAutoCancel(true)
                // Licznik nieprzeczytanych dla launcherów liczących
                // badge z powiadomień (m.in. HONOR/MagicOS).
                .setNumber(Math.max(1, UnreadBadge.countUnread(ctx)))
                .setVisibility(preview
                        ? Notification.VISIBILITY_PUBLIC : Notification.VISIBILITY_PRIVATE);
        if (preview) b.setStyle(new Notification.BigTextStyle().bigText(text));

        boolean singleAddress = address != null && !address.trim().isEmpty()
                && !address.contains(",");
        int notifId = notificationId(threadId, address);
        if (!locked && singleAddress
                && Prefs.getBool(ctx, Prefs.NOTIF_QUICK_REPLY, true)) {
            android.app.RemoteInput remoteInput =
                    new android.app.RemoteInput.Builder(NotificationActionReceiver.KEY_REPLY)
                            .setLabel("Odpowiedz…")
                            .build();
            Intent replyIntent = new Intent(ctx, NotificationActionReceiver.class)
                    .setAction(NotificationActionReceiver.ACTION_REPLY)
                    .setData(Uri.parse("wiadomosci://odpowiedz/" + threadId + "/"
                            + Uri.encode(address.trim())))
                    .putExtra("thread_id", threadId)
                    .putExtra("address", address.trim())
                    .putExtra("title", title)
                    .putExtra("notif_id", notifId);
            // RemoteInput wymaga mutowalnego PendingIntent (system dopisuje treść).
            int replyFlags = PendingIntent.FLAG_UPDATE_CURRENT
                    | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            PendingIntent replyPi = PendingIntent.getBroadcast(ctx,
                    0x1000000 + (notifId & 0xffffff), replyIntent, replyFlags);
            Notification.Action replyAction = new Notification.Action.Builder(
                    R.drawable.ic_notification, "Odpowiedz", replyPi)
                    .addRemoteInput(remoteInput)
                    .setAllowGeneratedReplies(false)
                    .build();
            b.addAction(replyAction);
        }
        if (!locked && (threadId > 0 || singleAddress)) {
            Intent readIntent = new Intent(ctx, NotificationActionReceiver.class)
                    .setAction(NotificationActionReceiver.ACTION_MARK_READ)
                    .setData(Uri.parse("wiadomosci://przeczytane/" + threadId + "/"
                            + Uri.encode(address == null ? "" : address.trim())))
                    .putExtra("thread_id", threadId)
                    .putExtra("address", address == null ? "" : address.trim())
                    .putExtra("notif_id", notifId);
            PendingIntent readPi = PendingIntent.getBroadcast(ctx,
                    0x2000000 + (notifId & 0xffffff), readIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            b.addAction(new Notification.Action.Builder(
                    R.drawable.ic_notification, "Oznacz jako przeczytane", readPi)
                    .build());
        }
        try {
            nm.notify(notifId, b.build());
        } catch (Exception ignored) {}
    }

    private static final Object INFO_ID_LOCK = new Object();

    /**
     * Unikalne id powiadomienia informacyjnego: trwały licznik
     * (commit) w osobnym zakresie, nie same milisekundy — kilka
     * wyników naraz (np. zaległe po restarcie) się nie nadpisuje.
     */
    private static int nextInfoNotificationId(Context ctx) {
        synchronized (INFO_ID_LOCK) {
            android.content.SharedPreferences sp = ctx.getSharedPreferences(
                    "powiadomienia_info", Context.MODE_PRIVATE);
            int next = sp.getInt("licznik", 0) + 1;
            sp.edit().putInt("licznik", next).commit();
            return 60000000 + (next & 0xffffff);
        }
    }

    /**
     * Ciche powiadomienie informacyjne (np. wynik wysyłki zaplanowanej
     * wiadomości). Treść pokazuje tylko przy włączonym podglądzie
     * i wyłączonej blokadzie aplikacji (W1); tytuł jest ogólny
     * i nie zawiera nadawcy ani treści.
     */
    public static void notifyInfo(Context ctx, String title, String text,
                                  boolean openScheduled) {
        // Powiadomienia informacyjne też respektują tryb nocny.
        if (Prefs.dndSilences(ctx, null)) return;
        NotificationManager nm = (NotificationManager)
                ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        boolean preview = !AppLock.enabled(ctx)
                && Prefs.notifPreviewVisible(ctx);
        String channelId = "zaplanowane";
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(channelId,
                    "Zaplanowane wiadomości", NotificationManager.IMPORTANCE_DEFAULT);
            ch.setDescription("Potwierdzenia wysyłki zaplanowanych wiadomości");
            ch.enableVibration(false);
            ch.setSound(null, null);
            ch.setLockscreenVisibility(preview
                    ? Notification.VISIBILITY_PUBLIC : Notification.VISIBILITY_PRIVATE);
            nm.createNotificationChannel(ch);
        }
        Intent open = new Intent(ctx, openScheduled
                ? ScheduledActivity.class : MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(ctx, 777001, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(ctx, channelId)
                : new Notification.Builder(ctx);
        String shown = preview ? text : "Szczegóły w aplikacji Wiadomości.";
        b.setSmallIcon(R.drawable.ic_notification)
                .setColor(Ui.accent(ctx))
                .setContentTitle(title)
                .setContentText(shown)
                .setContentIntent(pi)
                .setAutoCancel(true)
                // Licznik nieprzeczytanych dla launcherów liczących
                // badge z powiadomień (m.in. HONOR/MagicOS).
                .setNumber(Math.max(1, UnreadBadge.countUnread(ctx)))
                .setVisibility(preview
                        ? Notification.VISIBILITY_PUBLIC : Notification.VISIBILITY_PRIVATE);
        if (preview) b.setStyle(new Notification.BigTextStyle().bigText(text));
        try {
            nm.notify(nextInfoNotificationId(ctx), b.build());
        } catch (Exception ignored) {}
    }

    public static int dp(Context ctx, int value) {
        return Math.round(value * ctx.getResources().getDisplayMetrics().density);
    }

    public static boolean isDark(Context ctx) {
        int theme = Prefs.theme(ctx);
        if (theme == 1) return false;
        if (theme == 2) return true;
        int mode = ctx.getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
        return mode == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }
}
