package pl.piotr.wiadomosci;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.provider.Telephony;
import android.telephony.SmsManager;
import android.widget.Toast;

import java.io.File;

/**
 * Wyniki wysyłki i pobierania MMS zgłaszane przez systemową usługę MMS.
 * Błędy pokazujemy jako czytelny komunikat — aplikacja nie może się wysypać
 * z powodu APN/MMSC operatora.
 *
 * Niezawodność (v0.14.1): wpis z listy oczekujących jest usuwany dopiero
 * po skutecznym zapisie pobranej wiadomości (potem m-acknowledge-ind);
 * błąd pobrania/zapisu zostawia wpis z backoffem i automatycznym
 * ponowieniem. Z odpowiedzi m-send-conf zapisujemy message-id, po którym
 * dopasowujemy raporty doręczenia/odczytu MMS.
 */
public class MmsStatusReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        try {
            onReceiveInternal(context, intent);
        } catch (RuntimeException e) {
            // Wynik wysyłki/pobrania MMS (także uszkodzona treść, audyt
            // A1) nie może ubijać procesu; szczegóły błędu zapisu
            // pokazuje ścieżka pobierania, tu tylko nie crashujemy.
            showToast(context, "Wystąpił błąd obsługi MMS. "
                    + "Sprawdź zasięg, dane mobilne i ustawienia APN/MMS u operatora.");
        }
    }

    private void onReceiveInternal(Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        int result = getResultCode();
        String filePath = intent.getStringExtra("file");
        // Potwierdzenie ack/notifyresp: tylko sprzątamy plik PDU.
        if (MmsManager.ACTION_MMS_ACK.equals(action)) {
            deleteQuietly(filePath);
            return;
        }
        // Akcje powiadomienia o ponowieniu w jakości Wysokiej.
        if (MmsRetry.ACTION_RETRY_DISMISS.equals(action)) {
            MmsRetry.dismiss(context, intent.getStringExtra("retry_id"),
                    intent.getIntExtra("notif_id", 0));
            return;
        }
        if (MmsRetry.ACTION_RETRY_HIGH.equals(action)) {
            final String retryId = intent.getStringExtra("retry_id");
            final int notifId = intent.getIntExtra("notif_id", 0);
            final PendingResult pending = goAsync();
            new Thread(() -> {
                try {
                    MmsRetry.retryInHigh(context, retryId, notifId);
                } finally {
                    pending.finish();
                }
            }).start();
            return;
        }
        if (MmsManager.ACTION_MMS_SENT.equals(action)) {
            long mmsId = intent.getLongExtra("mms_id", -1);
            String retryId = intent.getStringExtra("retry_id");
            // Odpowiedź MMSC (m-send-conf): message-id do raportów
            // doręczenia + response-status (128 = Ok).
            int responseStatus = MmsManager.recordSendConf(context, mmsId,
                    intent.getByteArrayExtra(SmsManager.EXTRA_MMS_DATA));
            boolean ok = result == Activity.RESULT_OK
                    && (responseStatus < 0 || responseStatus == 128);
            if (ok) {
                MmsRetry.clear(context, retryId);
                MmsManager.updateMessageBox(context, mmsId,
                        Telephony.Mms.MESSAGE_BOX_SENT);
                if (mmsId > 0) {
                    DeliveryReceiver.setState(context, -mmsId, DeliveryReceiver.STATE_SENT);
                }
                Toast.makeText(context, "MMS wysłany.", Toast.LENGTH_SHORT).show();
            } else {
                MmsManager.updateMessageBox(context, mmsId,
                        Telephony.Mms.MESSAGE_BOX_FAILED);
                if (mmsId > 0) {
                    DeliveryReceiver.setState(context, -mmsId, DeliveryReceiver.STATE_FAILED);
                }
                String error = result != Activity.RESULT_OK
                        ? errorText(result, intent)
                        : "operator odrzucił wiadomość (status "
                                + responseStatus + ")";
                // Jakość Maksymalna mogła przekroczyć limit operatora:
                // proponujemy ponowienie w Wysokiej (bez automatycznej
                // drugiej wysyłki — decyduje użytkownik w powiadomieniu).
                if (!MmsRetry.offerRetryInHigh(context, retryId)) {
                    Toast.makeText(context,
                            "Nie udało się wysłać MMS (" + error + "). "
                                    + "Sprawdź zasięg, dane mobilne i ustawienia APN/MMS u operatora.",
                            Toast.LENGTH_LONG).show();
                } else {
                    Toast.makeText(context,
                            "Nie udało się wysłać MMS w jakości Maksymalnej. "
                                    + "W powiadomieniu możesz wysłać ponownie "
                                    + "w jakości Wysokiej.",
                            Toast.LENGTH_LONG).show();
                }
            }
            deleteQuietly(filePath);
        } else if (MmsManager.ACTION_MMS_DOWNLOADED.equals(action)) {
            String from = intent.getStringExtra("from");
            String subject = intent.getStringExtra("subject");
            String location = intent.getStringExtra("location");
            String transactionId = intent.getStringExtra("transaction_id");
            long size = intent.getLongExtra("size", 0);
            long expiryMs = intent.getLongExtra("expiry", 0);
            if (result == Activity.RESULT_OK && filePath != null) {
                final PendingResult pending = goAsync();
                new Thread(() -> {
                    try {
                        long threadId = MmsManager.storeDownloadedMms(
                                context, new File(filePath), from, subject,
                                location);
                        // Dopiero po skutecznym zapisie: wpis znika
                        // z listy oczekujących, a MMSC dostaje ack.
                        MmsManager.removePendingByLocation(context, location);
                        MmsManager.sendAcknowledge(context, location,
                                transactionId);
                        String title = Util.contactName(context, from);
                        // Jedno powiadomienie na rozmowę: wariant
                        // adresowy „MMS do pobrania” znika, treść
                        // pokazuje powiadomienie wątku (albo żadne,
                        // gdy rozmowa jest otwarta na ekranie).
                        Util.cancelNotification(context, -1,
                                from == null ? "" : from);
                        int mask = ThreadStates.onIncoming(context, from);
                        if (ThreadStateLogic.shouldNotify(mask)) Util.notifyMessage(context, title,
                                subject != null && !subject.isEmpty()
                                        ? "✉️ MMS: " + subject : "✉️ Wiadomość MMS",
                                threadId, from == null ? "" : from);
                    } catch (Exception e) {
                        // Zapis się nie udał: adres pobrania ZOSTAJE na
                        // liście (backoff + ponowienie), treść nie ginie.
                        MmsManager.markPendingFailed(context, location, from,
                                subject, size, expiryMs, transactionId,
                                e.getMessage());
                        showToast(context, "Pobrano MMS, ale nie udało się go zapisać: "
                                + e.getMessage() + ". Wiadomość zostaje na liście "
                                + "oczekujących — spróbuj ponownie przyciskiem "
                                + "„Pobierz MMS” w rozmowie.");
                    } finally {
                        deleteQuietly(filePath);
                        pending.finish();
                    }
                }).start();
            } else {
                // Błąd pobrania: wpis zostaje z backoffem; automatyczne
                // ponowienie planuje job (przy auto-pobieraniu).
                MmsManager.markPendingFailed(context, location, from, subject,
                        size, expiryMs, transactionId, errorText(result, intent));
                showToast(context,
                        "Nie udało się pobrać MMS (" + errorText(result, intent) + "). "
                                + "Sprawdź zasięg, dane mobilne i ustawienia APN/MMS "
                                + "u operatora, a potem kliknij „Pobierz MMS” w rozmowie.");
                int mask = ThreadStates.onIncoming(context, from);
                if (ThreadStateLogic.shouldNotify(mask)) {
                    Util.notifyMessage(context, Util.contactName(context, from),
                            "📷 MMS do pobrania — otwórz rozmowę i kliknij „Pobierz MMS”.",
                            -1, from == null ? "" : from);
                }
                deleteQuietly(filePath);
            }
        }
    }

    private void showToast(Context context, String text) {
        // Toast z wątku tła (goAsync) wymaga głównego Looper-a.
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                Toast.makeText(context, text, Toast.LENGTH_LONG).show();
            } catch (Exception ignored) {}
        });
    }

    private void deleteQuietly(String path) {
        if (path == null) return;
        try {
            new File(path).delete();
        } catch (Exception ignored) {}
    }

    /**
     * Czytelny opis kodów błędów SmsManager dla MMS (MMS_ERROR_*,
     * inne niż kody SMS) wraz ze statusem HTTP, gdy system go podał.
     */
    static String errorText(int code, Intent intent) {
        String base = errorText(code);
        int http = intent == null ? 0
                : intent.getIntExtra(SmsManager.EXTRA_MMS_HTTP_STATUS, 0);
        return http > 0 ? base + ", HTTP " + http : base;
    }

    static String errorText(int code) {
        switch (code) {
            case Activity.RESULT_OK: return "OK";
            case SmsManager.MMS_ERROR_UNSPECIFIED: return "błąd ogólny";
            case SmsManager.MMS_ERROR_INVALID_APN:
                return "nieprawidłowy APN MMS";
            case SmsManager.MMS_ERROR_UNABLE_CONNECT_MMS:
                return "brak połączenia z serwerem MMS operatora";
            case SmsManager.MMS_ERROR_HTTP_FAILURE:
                return "błąd HTTP serwera MMS";
            case SmsManager.MMS_ERROR_IO_ERROR: return "błąd odczytu/zapisu";
            case SmsManager.MMS_ERROR_RETRY: return "operator prosi o ponowienie";
            case SmsManager.MMS_ERROR_CONFIGURATION_ERROR:
                return "błąd konfiguracji MMS";
            case SmsManager.MMS_ERROR_NO_DATA_NETWORK:
                return "brak sieci danych (w roamingu sprawdź, czy dane "
                        + "w roamingu są włączone)";
            case SmsManager.MMS_ERROR_INVALID_SUBSCRIPTION_ID:
                return "wybrana karta SIM jest niedostępna (sprawdź "
                        + "ustawienie karty SIM dla SMS/MMS)";
            case SmsManager.MMS_ERROR_INACTIVE_SUBSCRIPTION:
                return "wybrana karta SIM jest nieaktywna (sprawdź "
                        + "ustawienie karty SIM dla SMS/MMS)";
            case SmsManager.MMS_ERROR_DATA_DISABLED:
                return "dane mobilne wyłączone (w roamingu: dane "
                        + "w roamingu wyłączone)";
            default: return "kod błędu " + code;
        }
    }
}
