package pl.piotr.wiadomosci;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Telephony;
import android.widget.Toast;

/**
 * Odbiór MMS (WAP push) z rozgałęzieniem po typie PDU (v0.14.1):
 * - m-notification-ind (130): nowy MMS — adres pobrania trafia na listę
 *   oczekujących (deduplikacja, wygaśnięcie), treść pobieramy
 *   automatycznie albo po decyzji użytkownika („Automatyczne
 *   pobieranie MMS” i zgoda na pobieranie w roamingu); przy odłożeniu
 *   wysyłamy m-notifyresp-ind Deferred, a wpis zostaje na liście
 *   oczekujących z powiadomieniem,
 * - m-delivery-ind (134) / m-read-orig-ind (135): raport o wysłanym MMS
 *   — tylko aktualizacja statusu w dymku, BEZ powiadomienia o „braku
 *   adresu pobrania” i bez nowej wiadomości,
 * - pozostałe typy: ignorujemy.
 */
public class MmsReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        final Context app = context.getApplicationContext();
        final PendingResult pending = goAsync();
        new Thread(() -> {
            try {
                onReceiveInternal(app, intent);
            } catch (RuntimeException e) {
                try {
                    android.os.Handler main = new android.os.Handler(
                            android.os.Looper.getMainLooper());
                    main.post(() -> Toast.makeText(app,
                            "Przyszła uszkodzona wiadomość MMS — nie udało się jej odczytać.",
                            Toast.LENGTH_LONG).show());
                } catch (RuntimeException ignored) {}
            } finally {
                pending.finish();
            }
        }).start();
        if (true) return;
        try {
            onReceiveInternal(context, intent);
        } catch (RuntimeException e) {
            // Spreparowany/uszkodzony WAP push nie może ubijać procesu
            // (audyt A1) — przy ponownej notyfikacji MMSC byłaby to
            // pętla crashy. Parser PDU sam jest odporny na złe nagłówki,
            // to jest druga linia obrony dla reszty obsługi.
            try {
                Toast.makeText(context,
                        "Przyszła uszkodzona wiadomość MMS — nie udało się jej odczytać.",
                        Toast.LENGTH_LONG).show();
            } catch (RuntimeException ignored) {}
        }
    }

    private void onReceiveInternal(Context context, Intent intent) {
        if (intent == null
                || !Telephony.Sms.Intents.WAP_PUSH_DELIVER_ACTION.equals(intent.getAction())) return;
        byte[] data = intent.getByteArrayExtra("data");
        MmsPdu.Parsed parsed = MmsPdu.parse(data);
        if (parsed == null) parsed = new MmsPdu.Parsed();

        if (MmsPdu.isReportType(parsed.messageType)) {
            // Raport doręczenia/odczytu naszego MMS: status w dymku,
            // nic więcej (wcześniej: fałszywe „operator nie podał adresu”).
            MmsManager.applyDeliveryReport(context, parsed);
            return;
        }
        if (parsed.messageType != MmsPdu.TYPE_NOTIFICATION_IND) {
            return; // send-conf/notifyresp/ack/nieznane: nie nowy MMS
        }

        String from = parsed.from;
        String subject = parsed.subject;
        String location = parsed.contentLocation;
        String title = from.isEmpty() ? "Nowa wiadomość MMS"
                : Util.contactName(context, from);
        // Nowa wiadomość przywraca rozmowę z archiwum; wyciszona/zablokowana
        // nie pokazuje powiadomienia (treść MMS i tak jest pobierana/zapisywana).
        int mask = ThreadStates.onIncoming(context, from);
        // Filtr spamu dla MMS: temat jako treść do słów kluczowych
        // i nieznany nadawca; kwarantanna bez powiadomienia, treść
        // nadal jest pobierana i zapisywana.
        if (SpamFilter.isSpam(context, from, subject)) {
            mask = SpamFilter.quarantine(context, from);
        }
        boolean notify = ThreadStateLogic.shouldNotify(mask);

        if (!MmsPendingLogic.isValidContentLocation(location)) {
            if (notify) Util.notifyMessage(context, title,
                    "Przyszła wiadomość MMS, ale operator nie podał prawidłowego adresu do pobrania treści.",
                    -1, from);
            return;
        }
        if (parsed.messageSize > MmsManager.MAX_DOWNLOAD_PDU_BYTES) {
            if (notify) Util.notifyMessage(context, title,
                    "Przyszła wiadomość MMS za duża do pobrania ("
                            + Math.round(parsed.messageSize / 1024.0) + " KB).",
                    -1, from);
            return;
        }

        long now = System.currentTimeMillis();
        long expiryMs = parsed.expiryEpochMs(now);
        boolean existed = MmsManager.hasPendingLocation(context, location);
        // Adres pobrania ZAWSZE najpierw na trwałą listę oczekujących
        // (deduplikacja ponownych notyfikacji); wpis znika dopiero po
        // skutecznym zapisie pobranej wiadomości.
        MmsManager.addPending(context, location, from, subject,
                parsed.messageSize, expiryMs, parsed.transactionId);

        boolean auto = Prefs.getBool(context, Prefs.AUTO_MMS, true);
        boolean roamingBlocked = MmsManager.roamingBlocksAutoDownloadNow(context);
        if (auto && !roamingBlocked) {
            int result = MmsManager.startPendingDownload(context, location, false);
            if (result == MmsManager.DOWNLOAD_FAILED) {
                // Wpis zostaje na liście z backoffem i automatycznym
                // ponowieniem; użytkownik widzi, że MMS czeka.
                if (notify) Util.notifyMessage(context, title,
                        "📷 MMS do pobrania — otwórz rozmowę i kliknij „Pobierz MMS”.",
                        -1, from);
            } else if (result == MmsManager.DOWNLOAD_EXPIRED) {
                if (notify) Util.notifyMessage(context, title,
                        "Adres pobrania MMS wygasł u operatora — wiadomość nie jest już dostępna.",
                        -1, from);
            }
            // Powiadomienie o treści pokażemy po pobraniu i zapisaniu.
        } else if (roamingBlocked) {
            // Roaming bez zgody na automatyczne pobieranie: MMS czeka
            // na liście oczekujących (bez backoffu), użytkownik może
            // pobrać ręcznie albo poczekać na sieć macierzystą —
            // job ponowienia sprawdza co godzinę.
            if (!existed) {
                MmsManager.sendNotifyRespDeferred(context, location,
                        parsed.transactionId);
            }
            MmsManager.scheduleRetryJob(context);
            String size = parsed.messageSize > 0
                    ? " (" + Math.max(1, parsed.messageSize / 1024) + " KB)" : "";
            if (notify) Util.notifyMessage(context, title,
                    "📷 MMS do pobrania" + size
                            + " — jesteś w roamingu, więc nie pobrano go "
                            + "automatycznie. Kliknij „Pobierz MMS” w rozmowie "
                            + "albo poczekaj na sieć macierzystą.",
                    -1, from);
        } else {
            if (!existed) {
                // Odłożone pobranie potwierdzamy MMSC, żeby nie ponawiał
                // notyfikacji (best effort, bez raportu dla nadawcy).
                MmsManager.sendNotifyRespDeferred(context, location,
                        parsed.transactionId);
            }
            String size = parsed.messageSize > 0
                    ? " (" + Math.max(1, parsed.messageSize / 1024) + " KB)" : "";
            if (notify) Util.notifyMessage(context, title,
                    "📷 MMS do pobrania" + size
                            + " — otwórz aplikację i kliknij „Pobierz MMS”.",
                    -1, from);
        }
    }
}
