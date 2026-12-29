package pl.piotr.wiadomosci;

import android.app.IntentService;
import android.content.Intent;
import android.net.Uri;

/** Obsługa ACTION_RESPOND_VIA_MESSAGE (szybka odpowiedź np. przy odrzuceniu połączenia). */
public class RespondService extends IntentService {
    public RespondService() {
        super("RespondService");
    }

    @Override
    protected void onHandleIntent(Intent intent) {
        if (intent == null) return;
        Uri data = intent.getData();
        String body = intent.getStringExtra(Intent.EXTRA_TEXT);
        if (data == null || body == null || body.trim().isEmpty()) return;
        String recipients = Uri.decode(data.getSchemeSpecificPart());
        if (recipients == null) return;
        for (String r : recipients.split("[;,]")) {
            String number = r.trim();
            if (!number.isEmpty()) {
                try {
                    Util.sendSms(this, number, body);
                } catch (Exception ignored) {}
            }
        }
    }
}
