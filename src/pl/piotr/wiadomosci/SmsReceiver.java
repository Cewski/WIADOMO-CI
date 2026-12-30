package pl.piotr.wiadomosci;

import android.content.BroadcastReceiver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.provider.Telephony;
import android.telephony.SmsMessage;
import android.telephony.SubscriptionManager;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Odbiór SMS (rola domyślnej aplikacji SMS). Cała praca (zapis do
 * providera, kontakt, powiadomienie) idzie w wątku tła przez
 * goAsync() — wątek główny nie może się zacinać przy serii SMS-ów.
 * Powiadomienie pokazuje się tylko po skutecznym zapisie; zapisuje
 * się też subscription_id karty SIM, na którą przyszedł SMS
 * (dual SIM), gdy system go poda. Wiadomość do rozmowy otwartej na
 * ekranie nie pokazuje banera i od razu jest przeczytana
 * (Util.notifyMessage / rejestr widocznej rozmowy).
 */
public class SmsReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Telephony.Sms.Intents.SMS_DELIVER_ACTION.equals(intent.getAction())) return;
        SmsMessage[] messages = Telephony.Sms.Intents.getMessagesFromIntent(intent);
        if (messages == null || messages.length == 0) return;

        // Łączymy części długiego SMS-a od tego samego nadawcy.
        Map<String, StringBuilder> bySender = new LinkedHashMap<>();
        Map<String, Long> times = new LinkedHashMap<>();
        for (SmsMessage m : messages) {
            String from = m.getOriginatingAddress();
            if (from == null) from = "";
            StringBuilder sb = bySender.get(from);
            if (sb == null) {
                sb = new StringBuilder();
                bySender.put(from, sb);
                times.put(from, m.getTimestampMillis());
            }
            if (m.getMessageBody() != null) sb.append(m.getMessageBody());
        }
        final int subscriptionId = subscriptionIdFromIntent(intent);
        final Map<String, StringBuilder> senders = bySender;
        final Map<String, Long> sentTimes = times;
        final PendingResult pending = goAsync();
        new Thread(() -> {
            try {
                for (Map.Entry<String, StringBuilder> e : senders.entrySet()) {
                    String from = e.getKey();
                    String body = e.getValue().toString();
                    long when = SmsSendLogic.saneIncomingDate(
                            sentTimes.get(from), System.currentTimeMillis());
                    long threadId = -1;
                    boolean stored = false;
                    // Filtr spamu oceniamy PRZED zapisem (nieznany
                    // nadawca = brak wcześniejszej rozmowy).
                    boolean spam = SpamFilter.isSpam(context, from, body);
                    try {
                        threadId = Telephony.Threads.getOrCreateThreadId(context, from);
                        ContentValues v = new ContentValues();
                        v.put(Telephony.Sms.ADDRESS, from);
                        v.put(Telephony.Sms.BODY, body);
                        v.put(Telephony.Sms.DATE, when);
                        v.put(Telephony.Sms.READ, 0);
                        v.put(Telephony.Sms.SEEN, 0);
                        v.put(Telephony.Sms.THREAD_ID, threadId);
                        if (SimLogic.isPlausibleSubId(subscriptionId)) {
                            v.put(Telephony.Sms.SUBSCRIPTION_ID, subscriptionId);
                        }
                        Uri inserted = context.getContentResolver()
                                .insert(Telephony.Sms.Inbox.CONTENT_URI, v);
                        stored = inserted != null;
                    } catch (Exception ignored) {}
                    if (!stored) {
                        // Bez zapisu nie ma powiadomienia o wiadomości,
                        // której nie ma w historii (wcześniej powiadomienie
                        // pokazywało się mimo błędu zapisu).
                        continue;
                    }
                    // Nowa wiadomość przywraca rozmowę z archiwum; wyciszona
                    // albo zablokowana rozmowa nie pokazuje powiadomienia
                    // (wiadomość i tak jest zapisana — nic nie kasujemy).
                    int mask = ThreadStates.onIncoming(context, from);
                    if (spam) mask = SpamFilter.quarantine(context, from);
                    // Auto-odpowiedź (v0.22.0, domyślnie wyłączona):
                    // tylko zwykłe numery, nie spam/zablokowane,
                    // maks. raz na 6 h do tego samego nadawcy.
                    boolean spamOrBlocked = spam
                            || ThreadStateLogic.has(mask,
                                    ThreadStateLogic.BLOCKED);
                    android.content.SharedPreferences autoSp =
                            context.getSharedPreferences("auto_odpowiedz",
                                    Context.MODE_PRIVATE);
                    String autoKey = ThreadStateLogic.keyFor(from);
                    long lastAuto = autoSp.getLong(autoKey, 0);
                    if (FeaturesLogic.shouldAutoReply(
                            Prefs.getBool(context, Prefs.AUTO_REPLY, false),
                            from, spamOrBlocked, lastAuto,
                            System.currentTimeMillis(), 6)) {
                        String reply = Prefs.getString(context,
                                Prefs.AUTO_REPLY_TEXT, "").trim();
                        if (!reply.isEmpty()) {
                            try {
                                Util.sendSms(context, from, reply);
                                autoSp.edit().putLong(autoKey,
                                        System.currentTimeMillis()).apply();
                            } catch (Exception ignored) {}
                        }
                    }
                    if (ThreadStateLogic.shouldNotify(mask)) {
                        String title = Util.contactName(context, from);
                        Util.notifyMessage(context, title, body, threadId, from);
                    } else if (Util.isConversationVisible(threadId, from)
                            && Prefs.getBool(context, Prefs.MARK_READ, true)) {
                        // Wyciszona/zablokowana, ale otwarta na ekranie:
                        // użytkownik ją widzi, więc jest przeczytana.
                        Util.markThreadRead(context, threadId, from);
                    }
                }
                UnreadBadge.refreshAsync(context);
            } finally {
                pending.finish();
            }
        }).start();
    }

    /**
     * Subskrypcja (karta SIM), na którą przyszedł SMS. System podaje
     * ją w intencjach SMS_DELIVER pod różnymi kluczami zależnie od
     * wersji/producenta; sprawdzamy znane warianty i walidujemy
     * zakres. Brak = -1 (nie zapisujemy kolumny).
     */
    private static int subscriptionIdFromIntent(Intent intent) {
        String[] keys = {
                SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX,
                "subscription",
                "subscription_id",
        };
        for (String key : keys) {
            try {
                int id = intent.getIntExtra(key, -1);
                if (SimLogic.isPlausibleSubId(id)) return id;
            } catch (Exception ignored) {}
        }
        return -1;
    }
}
