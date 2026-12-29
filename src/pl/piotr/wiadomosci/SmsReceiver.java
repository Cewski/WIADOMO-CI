package pl.piotr.wiadomosci;

import android.content.BroadcastReceiver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.provider.Telephony;
import android.telephony.SmsMessage;

import java.util.LinkedHashMap;
import java.util.Map;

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

        for (Map.Entry<String, StringBuilder> e : bySender.entrySet()) {
            String from = e.getKey();
            String body = e.getValue().toString();
            long when = times.get(from);
            long threadId = -1;
            try {
                threadId = Telephony.Threads.getOrCreateThreadId(context, from);
                ContentValues v = new ContentValues();
                v.put(Telephony.Sms.ADDRESS, from);
                v.put(Telephony.Sms.BODY, body);
                v.put(Telephony.Sms.DATE, when);
                v.put(Telephony.Sms.READ, 0);
                v.put(Telephony.Sms.SEEN, 0);
                v.put(Telephony.Sms.THREAD_ID, threadId);
                context.getContentResolver().insert(Telephony.Sms.Inbox.CONTENT_URI, v);
            } catch (Exception ignored) {}
            // Nowa wiadomość przywraca rozmowę z archiwum; wyciszona albo
            // zablokowana rozmowa nie pokazuje powiadomienia (wiadomość
            // i tak jest zapisana powyżej — nic nie kasujemy).
            int mask = ThreadStates.onIncoming(context, from);
            if (ThreadStateLogic.shouldNotify(mask)) {
                String title = Util.contactName(context, from);
                Util.notifyMessage(context, title, body, threadId, from);
            }
        }
        UnreadBadge.refreshAsync(context);
    }
}
