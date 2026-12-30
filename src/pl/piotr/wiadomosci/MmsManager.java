package pl.piotr.wiadomosci;

import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.os.PersistableBundle;
import android.provider.OpenableColumns;
import android.provider.Telephony;
import android.telephony.CarrierConfigManager;
import android.telephony.SmsManager;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Wysyłanie i pobieranie MMS przez SmsManager (sieć operatora / MMSC).
 * To jedyny powód, dla którego aplikacja ma uprawnienie INTERNET:
 * systemowa usługa MMS łączy się z serwerem MMS operatora (np. Orange).
 * Aplikacja nie łączy się z żadnym serwerem twórcy i nie ma analityki.
 *
 * Niezawodność (v0.14.1): twarda bramka rozmiaru całego PDU przed
 * wysyłką (MmsQuality.checkPduSize), integralność zapisu pobranego MMS
 * (błędy adresów/części propagowane, niekompletny rekord usuwany,
 * adres pobrania zostaje na liście oczekujących), lista oczekujących
 * z deduplikacją/statusem/backoffem/wygaśnięciem (MmsPendingLogic),
 * limit rozmiaru pobieranego PDU i walidacja content-location,
 * potwierdzenia m-acknowledge-ind / m-notifyresp-ind oraz dopasowanie
 * raportów doręczenia/odczytu do wysłanych MMS.
 *
 * v0.15.0: wybrana karta SIM (dual SIM, Util.smsManager), limit MMS
 * operatora z CarrierConfig jako sufit bramki rozmiaru, wstrzymanie
 * automatycznego pobierania w roamingu bez zgody użytkownika,
 * MMS grupowe (wielu adresatów, wiele załączników) i załączniki
 * generyczne (vCard/PDF/TXT/CSV/ZIP). Czysta logika: SimLogic,
 * AttachmentLogic, MmsPdu.
 */
public final class MmsManager {
    private MmsManager() {}

    public static final String ACTION_MMS_SENT = "pl.piotr.wiadomosci.MMS_SENT";
    public static final String ACTION_MMS_DOWNLOADED = "pl.piotr.wiadomosci.MMS_DOWNLOADED";
    public static final String ACTION_MMS_ACK = "pl.piotr.wiadomosci.MMS_ACK";

    /**
     * Limit rozmiaru pobieranego PDU MMS. Operatorzy w PL ograniczają MMS
     * do ok. 300/600 KB; 10 MB to duży zapas na większe MMS z innych sieci,
     * a jednocześnie twarda ochrona pamięci przed spreparowaną odpowiedzią
     * MMSC (wcześniej Files.readAllBytes bez limitu, audyt A12).
     */
    public static final int MAX_DOWNLOAD_PDU_BYTES = 10 * 1024 * 1024;

    /** Wyniki startu pobrania z listy oczekujących. */
    public static final int DOWNLOAD_STARTED = 1;
    public static final int DOWNLOAD_NOT_DUE = 0;
    public static final int DOWNLOAD_EXPIRED = -1;
    public static final int DOWNLOAD_FAILED = -2;
    /** Automatyczne pobranie wstrzymane przez roaming (bez zgody). */
    public static final int DOWNLOAD_ROAMING_BLOCKED = -3;

    /**
     * Unikalny identyfikator jednej operacji MMS (audyt A2). Same
     * milisekundy nie wystarczą: pętla downloadAllPending startuje
     * kilka pobrań w tej samej milisekundzie i kolizja nazwy pliku
     * oraz tożsamości PendingIntenta (extras się nie liczą) gubiła
     * MMS-y albo mieszała nadawców. Id łączy czas, licznik atomowy
     * (unikalność w procesie) i losowy sufiks (unikalność po restarcie
     * procesu, gdy licznik wraca do zera); requestCode pochodzi
     * z licznika, a tożsamość PendingIntenta dodatkowo rozróżnia
     * data URI z tym id.
     */
    private static final AtomicLong MMS_COUNTER = new AtomicLong();
    private static final SecureRandom MMS_RANDOM = new SecureRandom();

    private static final class UniqueId {
        final String id;
        final int requestCode;

        UniqueId(String id, int requestCode) {
            this.id = id;
            this.requestCode = requestCode;
        }
    }

    private static UniqueId nextUniqueId() {
        long seq = MMS_COUNTER.incrementAndGet();
        String id = Long.toString(System.currentTimeMillis(), 36)
                + "-" + Long.toString(seq, 36)
                + "-" + Integer.toHexString(MMS_RANDOM.nextInt());
        int requestCode = (int) (seq & 0x7fffffffL);
        if (requestCode == 0) requestCode = 1;
        return new UniqueId(id, requestCode);
    }

    /**
     * SmsManager wybranej karty SIM (dual SIM) albo systemowy.
     * Fallback do karty domyślnej przy nieprawidłowej/nieaktywnej
     * karcie jest w Util.smsManager.
     */
    private static SmsManager smsManager(Context ctx) {
        return Util.smsManager(ctx);
    }

    /**
     * Limit rozmiaru MMS operatora (CarrierConfigManager
     * KEY_MMS_MAX_MESSAGE_SIZE_INT) dla faktycznej subskrypcji
     * (wybrana karta albo domyślna SMS). Zwraca 0, gdy limitu nie da
     * się odczytać (brak konfiguracji, brak dostępu, błąd) — wtedy
     * obowiązują dotychczasowe limity jakości. Uwaga: gdy operator
     * nie dostarcza konfiguracji, system może zwrócić wartość
     * domyślną AOSP (307200 B); wtedy jakość Maksymalna jest
     * skutecznie ograniczona do ok. 300 KB, co jest bezpieczne
     * dla operatora, ale warto o tym pamiętać przy testach.
     */
    public static long carrierMaxMessageSizeBytes(Context ctx) {
        try {
            CarrierConfigManager ccm = ctx.getSystemService(
                    CarrierConfigManager.class);
            if (ccm == null) return 0;
            int subId = Util.effectiveSubscriptionId(ctx);
            PersistableBundle config = SimLogic.isPlausibleSubId(subId)
                    ? ccm.getConfigForSubId(subId)
                    : ccm.getConfig();
            if (config == null) return 0;
            return config.getInt(
                    CarrierConfigManager.KEY_MMS_MAX_MESSAGE_SIZE_INT, 0);
        } catch (Exception e) {
            // Brak dostępu do konfiguracji operatora (np. wymagane
            // uprawnienie na części telefonów) = fallback do jakości.
            return 0;
        }
    }

    /**
     * Skuteczny sufit rozmiaru całego PDU MMS dla jakości: twardy
     * limit jakości obniżony do limitu operatora, gdy ten jest
     * niższy. Nigdy nie podnosi sufitu ponad wybraną jakość.
     */
    public static int effectiveMmsLimitBytes(Context ctx, int quality) {
        return SimLogic.effectiveLimitBytes(
                MmsQuality.hardLimitBytes(quality),
                carrierMaxMessageSizeBytes(ctx));
    }

    /** Czy faktyczna karta SIM jest teraz w roamingu. */
    public static boolean isRoamingNow(Context ctx) {
        return Util.isRoaming(ctx);
    }

    /**
     * Czy MMS wolno teraz pobrać automatycznie: auto-pobieranie
     * włączone i (brak roamingu albo zgoda na pobieranie
     * w roamingu, Prefs.mmsRoamingAutoDownload).
     */
    public static boolean autoDownloadAllowedNow(Context ctx) {
        return SimLogic.shouldAutoDownload(
                Prefs.getBool(ctx, Prefs.AUTO_MMS, true),
                isRoamingNow(ctx),
                Prefs.mmsRoamingAutoDownload(ctx));
    }

    /** Czy automatyczne pobranie wstrzymuje wyłącznie roaming. */
    public static boolean roamingBlocksAutoDownloadNow(Context ctx) {
        return SimLogic.roamingBlocksAutoDownload(
                Prefs.getBool(ctx, Prefs.AUTO_MMS, true),
                isRoamingNow(ctx),
                Prefs.mmsRoamingAutoDownload(ctx));
    }

    /** Nadaje usłudze MMS systemu dostęp do pliku PDU. */
    private static void grantToTelephony(Context ctx, Uri uri, int flags) {
        String[] packages = {
                "com.android.mms.service",
                "com.android.phone",
                "com.android.providers.telephony",
                "android",
        };
        for (String pkg : packages) {
            try {
                ctx.grantUriPermission(pkg, uri, flags);
            } catch (Exception ignored) {}
        }
    }

    // ------------------------------------------------------------------
    // Wysyłanie MMS
    // ------------------------------------------------------------------

    /**
     * Kompresuje zdjęcie, buduje PDU, zapisuje wiadomość jako wysłaną
     * (gdy aplikacja jest domyślna) i zleca wysyłkę systemowi.
     * Zwraca id zapisanej wiadomości MMS albo -1. Wywoływać poza wątkiem UI.
     */
    public static long sendImageMms(Context ctx, String address, String text, Uri imageUri)
            throws Exception {
        return sendImageMms(ctx, address, text, imageUri, Prefs.mmsQuality(ctx));
    }

    /** Wysyła zdjęcie MMS w wybranej jakości (MmsQuality). Poza wątkiem UI. */
    public static long sendImageMms(Context ctx, String address, String text,
                                    Uri imageUri, int quality) throws Exception {
        quality = MmsQuality.safe(quality);
        // Animowany GIF/WebP (v0.32.0): oryginał bez spłaszczania do
        // JPEG, gdy mieści się w budżecie jakości i limicie operatora.
        // Za duży oryginał idzie jako statyczne zdjęcie — podgląd
        // załącznika uprzedza o tym przed wysyłką.
        AnimatedOriginal animated = animatedOriginal(ctx, imageUri, quality, text);
        String retryId = MmsQuality.shouldOfferRetryInHigh(quality)
                ? MmsRetry.saveSource(ctx, imageUri, MmsRetry.KIND_IMAGE,
                        address, text, quality) : null;
        if (animated != null) {
            boolean gif = "image/gif".equals(animated.mime);
            return sendMediaMms(ctx, address, text, animated.bytes,
                    animated.mime, gif ? "animacja.gif" : "animacja.webp",
                    "<animacja>", retryId, quality);
        }
        byte[] jpeg = compressImage(ctx, imageUri, quality, text);
        return sendMediaMms(ctx, address, text, jpeg, "image/jpeg",
                "zdjecie.jpg", "<zdjecie>", retryId, quality);
    }

    /** Oryginalne bajty animowanego obrazu mieszczące się w limicie. */
    static final class AnimatedOriginal {
        final byte[] bytes;
        final String mime;
        AnimatedOriginal(byte[] bytes, String mime) {
            this.bytes = bytes;
            this.mime = mime;
        }
    }

    /**
     * Wykrywa animowany GIF/WebP i zwraca oryginał, gdy zmieści się
     * w budżecie MMS; inaczej null (statyczna kompresja JPEG).
     * Poza wątkiem UI.
     */
    static AnimatedOriginal animatedOriginal(Context ctx, Uri uri,
                                             int quality, String text) {
        try {
            int budget = MmsQuality.mediaBudgetBytes(quality, textBytes(text));
            long carrierLimit = carrierMaxMessageSizeBytes(ctx);
            if (SimLogic.carrierLimitApplies(
                    MmsQuality.hardLimitBytes(quality), carrierLimit)) {
                int carrierBudget = (int) Math.max(32 * 1024,
                        carrierLimit - MmsQuality.HEADER_RESERVE_BYTES
                                - textBytes(text));
                budget = Math.min(budget, carrierBudget);
            }
            byte[] head = AnimatedImages.readHead(ctx, uri, 64 * 1024);
            if (head == null || !AnimatedImages.isAnimatedBytes(head)) {
                // Nagłówek mógł nie objąć drugiej klatki dużego GIF-a:
                // sam typ GIF/WebP z providera też kwalifikuje do próby.
                String type = ctx.getContentResolver().getType(uri);
                if (!AnimatedImages.maybeAnimatedMime(type)
                        || !(AnimatedImages.isGif(head)
                                || AnimatedImages.isWebp(head))) {
                    return null;
                }
            }
            byte[] bytes;
            try (InputStream in = ctx.getContentResolver().openInputStream(uri)) {
                if (in == null) return null;
                java.io.ByteArrayOutputStream out =
                        new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    if (out.size() > budget) return null;
                }
                bytes = out.toByteArray();
            }
            if (!AnimatedImages.isAnimatedBytes(bytes)) return null;
            String mime = AnimatedImages.isGif(bytes)
                    ? "image/gif" : "image/webp";
            return new AnimatedOriginal(bytes, mime);
        } catch (Exception e) {
            return null;
        }
    }

    /** Rozmiar oryginału animacji albo -1, gdy obraz nie jest animowany. */
    public static long animatedSize(Context ctx, Uri uri) {
        try {
            byte[] head = AnimatedImages.readHead(ctx, uri, 64 * 1024);
            String type = ctx.getContentResolver().getType(uri);
            boolean animated = AnimatedImages.isAnimatedBytes(head)
                    || (AnimatedImages.maybeAnimatedMime(type)
                            && (AnimatedImages.isGif(head)
                                    || AnimatedImages.isWebp(head)));
            if (!animated) return -1;
            try (android.database.Cursor c = ctx.getContentResolver().query(
                    uri, new String[]{android.provider.OpenableColumns.SIZE},
                    null, null, null)) {
                if (c != null && c.moveToFirst() && !c.isNull(0)) {
                    return c.getLong(0);
                }
            }
            long total = 0;
            try (InputStream in = ctx.getContentResolver().openInputStream(uri)) {
                if (in == null) return -1;
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) total += n;
            }
            return total;
        } catch (Exception e) {
            return -1;
        }
    }

    /**
     * Wysyła wideo MP4 jako MMS (część video/mp4). Plik powinien być
     * wcześniej skompresowany do limitu MMS przez VideoTranscoder.
     * Wywoływać poza wątkiem UI.
     */
    public static long sendVideoMms(Context ctx, String address, String text,
                                    byte[] mp4) throws Exception {
        return sendVideoMms(ctx, address, text, mp4, Prefs.mmsQuality(ctx), null);
    }

    /**
     * Wysyła wideo w wybranej jakości. sourceUri (oryginał) pozwala po
     * niepowodzeniu jakości Maksymalnej zaproponować ponowienie w Wysokiej.
     */
    public static long sendVideoMms(Context ctx, String address, String text,
                                    byte[] mp4, int quality, Uri sourceUri)
            throws Exception {
        quality = MmsQuality.safe(quality);
        if (mp4 == null || mp4.length == 0) throw new Exception("Puste wideo.");
        if (mp4.length > VideoPlan.maxBytes(quality)) {
            throw new Exception("Wideo jest za duże na MMS ("
                    + VideoPlan.formatSize(mp4.length) + ", limit jakości "
                    + MmsQuality.name(quality) + " ok. "
                    + Math.round(MmsQuality.hardLimitBytes(quality) / 1000.0)
                    + " KB). Wybierz niższą jakość albo krótsze nagranie.");
        }
        String retryId = MmsQuality.shouldOfferRetryInHigh(quality)
                && sourceUri != null
                ? MmsRetry.saveSource(ctx, sourceUri, MmsRetry.KIND_VIDEO,
                        address, text, quality) : null;
        return sendMediaMms(ctx, address, text, mp4, "video/mp4",
                "wideo.mp4", "<wideo>", retryId, quality);
    }

    /** Jak wyżej, ale wczytuje wideo z pliku przygotowanego kompresją. */
    public static long sendVideoFileMms(Context ctx, String address,
                                        String text, File videoFile)
            throws Exception {
        return sendVideoFileMms(ctx, address, text, videoFile,
                Prefs.mmsQuality(ctx), null);
    }

    /** Jak wyżej, z jakością i oryginałem do ewentualnego ponowienia. */
    public static long sendVideoFileMms(Context ctx, String address,
                                        String text, File videoFile,
                                        int quality, Uri sourceUri)
            throws Exception {
        quality = MmsQuality.safe(quality);
        if (videoFile == null || !videoFile.exists()
                || videoFile.length() == 0) {
            throw new Exception("Brak pliku wideo do wysłania.");
        }
        // Rozmiar sprawdzamy PRZED wczytaniem pliku do pamięci.
        if (videoFile.length() > MmsQuality.hardLimitBytes(quality)) {
            throw new Exception(MmsQuality.checkPduSize(quality,
                    videoFile.length(), textBytes(text)));
        }
        return sendVideoMms(ctx, address, text,
                readLimited(videoFile, MmsQuality.hardLimitBytes(quality)),
                quality, sourceUri);
    }

    /** Wysyła wiadomość głosową (AMR) jako MMS. Wywoływać poza wątkiem UI. */
    public static long sendAudioMms(Context ctx, String address, String text, byte[] amr)
            throws Exception {
        return sendAudioMms(ctx, address, text, amr, Prefs.mmsQuality(ctx));
    }

    /** Wysyła głosówkę w wybranej jakości (limit długości wg MmsQuality). */
    public static long sendAudioMms(Context ctx, String address, String text,
                                    byte[] amr, int quality) throws Exception {
        quality = MmsQuality.safe(quality);
        if (amr == null || amr.length == 0) throw new Exception("Puste nagranie.");
        if (!isAmr(amr)) {
            throw new Exception("Nagranie głosowe ma nieprawidłowy format (AMR).");
        }
        String retryId = MmsQuality.shouldOfferRetryInHigh(quality)
                ? MmsRetry.saveBytes(ctx, amr, MmsRetry.KIND_AUDIO,
                        address, text, quality) : null;
        return sendMediaMms(ctx, address, text, amr, "audio/amr",
                "wiadomosc-glosowa.amr", "<glos>", retryId, quality);
    }

    /** Sygnatura AMR-NB/WB (#!AMR / #!AMR-WB). */
    static boolean isAmr(byte[] data) {
        return data != null && data.length > 6
                && data[0] == '#' && data[1] == '!' && data[2] == 'A'
                && data[3] == 'M' && data[4] == 'R';
    }

    private static int textBytes(String text) {
        return text == null ? 0 : text.trim().getBytes(StandardCharsets.UTF_8).length;
    }

    private static long sendMediaMms(Context ctx, String address, String text,
                                     byte[] media, String mediaType,
                                     String mediaName, String mediaId,
                                     String retryId, int quality)
            throws Exception {
        List<String> to = new ArrayList<>();
        to.add(address);
        List<MmsPdu.OutgoingPart> parts = new ArrayList<>();
        parts.add(new MmsPdu.OutgoingPart(mediaType, mediaName, media, mediaId));
        return sendPartsMms(ctx, to, null, text, parts, retryId, quality);
    }

    /**
     * Wysyła MMS grupowy do wielu adresatów z wieloma załącznikami
     * (media i generyczne: vCard/PDF/TXT/CSV/ZIP). Zwraca id zapisanej
     * wiadomości albo -1. Wywoływać poza wątkiem UI.
     */
    public static long sendGroupMms(Context ctx, List<String> addresses,
                                    String text,
                                    List<MmsPdu.OutgoingPart> parts)
            throws Exception {
        return sendGroupMms(ctx, addresses, null, text, parts,
                Prefs.mmsQuality(ctx));
    }

    /** MMS grupowy w wybranej jakości (MmsQuality). Poza wątkiem UI. */
    public static long sendGroupMms(Context ctx, List<String> addresses,
                                    String text,
                                    List<MmsPdu.OutgoingPart> parts,
                                    int quality) throws Exception {
        return sendGroupMms(ctx, addresses, null, text, parts, quality);
    }

    /**
     * MMS grupowy z adresatami To i Cc. Adresaci są czyszczeni
     * z duplikatów (MmsPdu.cleanRecipients), każdy załącznik musi
     * mieć typ z listy wysyłkowej (AttachmentLogic), a całe PDU
     * przechodzi bramkę rozmiaru jakości i limitu operatora.
     * Zapis do providera obejmuje wszystkich adresatów (To/Cc)
     * i wszystkie części; wątek jest wątkiem grupowym.
     */
    public static long sendGroupMms(Context ctx, List<String> toAddresses,
                                    List<String> ccAddresses, String text,
                                    List<MmsPdu.OutgoingPart> parts,
                                    int quality) throws Exception {
        quality = MmsQuality.safe(quality);
        List<String> to = MmsPdu.cleanRecipients(toAddresses);
        List<String> cc = MmsPdu.cleanRecipients(ccAddresses);
        if (to.isEmpty()) {
            throw new Exception("MMS grupowy wymaga co najmniej jednego adresata.");
        }
        if (to.size() + cc.size() > MmsPdu.MAX_GROUP_RECIPIENTS) {
            throw new Exception("Za dużo adresatów MMS (maks. "
                    + MmsPdu.MAX_GROUP_RECIPIENTS + ").");
        }
        List<MmsPdu.OutgoingPart> safeParts = validateOutgoingParts(parts, quality);
        if (safeParts.isEmpty() && (text == null || text.trim().isEmpty())) {
            throw new Exception("Wiadomość MMS jest pusta.");
        }
        return sendPartsMms(ctx, to, cc, text, safeParts, null, quality);
    }

    /**
     * Wysyła załącznik generyczny (vCard/PDF/TXT/CSV/ZIP) jako MMS
     * do jednego adresata. Plik nie jest kompresowany; limit to
     * budżet jakości i bramka całego PDU z limitem operatora.
     * Wywoływać poza wątkiem UI.
     */
    public static long sendGenericAttachmentMms(Context ctx, String address,
                                                String text, byte[] data,
                                                String mimeType,
                                                String fileName)
            throws Exception {
        return sendGenericAttachmentMms(ctx, address, text, data, mimeType,
                fileName, Prefs.mmsQuality(ctx));
    }

    /** Załącznik generyczny w wybranej jakości. Poza wątkiem UI. */
    public static long sendGenericAttachmentMms(Context ctx, String address,
                                                String text, byte[] data,
                                                String mimeType,
                                                String fileName, int quality)
            throws Exception {
        quality = MmsQuality.safe(quality);
        String mime = AttachmentLogic.normalizeMime(mimeType);
        if (mime.isEmpty()) mime = AttachmentLogic.mimeForFileName(fileName);
        String error = AttachmentLogic.validateGeneric(mime,
                data == null ? 0 : data.length, quality);
        if (error != null) throw new Exception(error);
        List<String> to = new ArrayList<>();
        to.add(address);
        List<MmsPdu.OutgoingPart> parts = new ArrayList<>();
        parts.add(new MmsPdu.OutgoingPart(mime,
                AttachmentLogic.sanitizeFileName(fileName, mime), data));
        return sendPartsMms(ctx, to, null, text, parts, null, quality);
    }

    /**
     * Załącznik generyczny z Uri (np. z systemowego wyboru pliku).
     * mimeType/fileName mogą być null — wtedy bierzemy je
     * z ContentResolvera (typ i OpenableColumns.DISPLAY_NAME),
     * awaryjnie z rozszerzenia nazwy. Plik jest wczytywany
     * z twardym limitem budżetu jakości, nie w całości bez limitu.
     * Wywoływać poza wątkiem UI.
     */
    public static long sendGenericAttachmentMms(Context ctx, String address,
                                                String text, Uri uri,
                                                String mimeType,
                                                String fileName, int quality)
            throws Exception {
        quality = MmsQuality.safe(quality);
        if (uri == null) throw new Exception("Nie wybrano pliku.");
        String mime = AttachmentLogic.normalizeMime(mimeType);
        if (mime.isEmpty()) {
            try {
                mime = AttachmentLogic.normalizeMime(
                        ctx.getContentResolver().getType(uri));
            } catch (Exception ignored) {}
        }
        String name = fileName;
        if (name == null || name.trim().isEmpty()) {
            name = queryDisplayName(ctx, uri);
        }
        if (mime.isEmpty()) mime = AttachmentLogic.mimeForFileName(name);
        if (!AttachmentLogic.isAllowedGeneric(mime)) {
            throw new Exception(AttachmentLogic.validateGeneric(mime, 1, quality));
        }
        byte[] data = readUriLimited(ctx, uri,
                AttachmentLogic.maxGenericBytes(quality));
        return sendGenericAttachmentMms(ctx, address, text, data, mime,
                name, quality);
    }

    /** Wysyła kontakt vCard jako MMS. Wywoływać poza wątkiem UI. */
    public static long sendVCardMms(Context ctx, String address, String text,
                                    String vcardText) throws Exception {
        return sendVCardMms(ctx, address, text, vcardText,
                Prefs.mmsQuality(ctx));
    }

    /** Kontakt vCard w wybranej jakości. Poza wątkiem UI. */
    public static long sendVCardMms(Context ctx, String address, String text,
                                    String vcardText, int quality)
            throws Exception {
        if (vcardText == null
                || !vcardText.trim().toUpperCase(java.util.Locale.ROOT)
                        .startsWith("BEGIN:VCARD")) {
            throw new Exception(
                    "Kontakt nie ma prawidłowego formatu vCard.");
        }
        return sendGenericAttachmentMms(ctx, address, text,
                vcardText.getBytes(StandardCharsets.UTF_8),
                "text/x-vcard", "kontakt.vcf", quality);
    }

    /** Nazwa pliku z ContentResolvera albo ostatni segment Uri. */
    private static String queryDisplayName(Context ctx, Uri uri) {
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(uri,
                    new String[]{OpenableColumns.DISPLAY_NAME},
                    null, null, null);
            if (c != null && c.moveToFirst()) {
                String name = c.getString(0);
                if (name != null && !name.trim().isEmpty()) return name;
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        String segment = uri.getLastPathSegment();
        return segment == null ? "" : segment;
    }

    /** Wczytuje Uri z twardym limitem rozmiaru (bez readAllBytes bez limitu). */
    private static byte[] readUriLimited(Context ctx, Uri uri, int maxBytes)
            throws Exception {
        try (InputStream in = ctx.getContentResolver().openInputStream(uri);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            if (in == null) throw new Exception("Nie udało się otworzyć pliku.");
            byte[] buf = new byte[65536];
            int n;
            long total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > maxBytes) {
                    throw new Exception("Plik jest za duży na MMS (limit ok. "
                            + Math.round(maxBytes / 1024.0)
                            + " KB dla wybranej jakości). "
                            + "Wybierz wyższą jakość MMS albo mniejszy plik.");
                }
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }

    /**
     * Waliduje i normalizuje części wychodzące MMS grupowego:
     * typ z listy wysyłkowej, niepuste dane, nazwa sanityzowana.
     * Puste wpisy listy są pomijane, błędny typ/rozmiar = wyjątek
     * z czytelnym powodem (nic nie wysyłamy częściowo).
     */
    private static List<MmsPdu.OutgoingPart> validateOutgoingParts(
            List<MmsPdu.OutgoingPart> parts, int quality) throws Exception {
        List<MmsPdu.OutgoingPart> out = new ArrayList<>();
        if (parts == null) return out;
        for (MmsPdu.OutgoingPart part : parts) {
            if (part == null) continue;
            String mime = AttachmentLogic.normalizeMime(part.contentType);
            if (mime.isEmpty()) {
                mime = AttachmentLogic.mimeForFileName(part.name);
            }
            String error = AttachmentLogic.validateSendPart(mime, part.name,
                    part.data == null ? 0 : part.data.length, quality);
            if (error != null) throw new Exception(error);
            out.add(new MmsPdu.OutgoingPart(mime,
                    AttachmentLogic.sanitizeFileName(part.name, mime),
                    part.data, part.contentId));
        }
        return out;
    }

    /**
     * Wspólna ścieżka wysyłki MMS (pojedynczy, grupowy, generyczny):
     * budowa PDU, twarda bramka rozmiaru całego PDU (jakość obniżona
     * do limitu operatora z CarrierConfig), zapis do providera ze
     * wszystkimi adresatami i częściami, zlecenie systemowi przez
     * SmsManager wybranej karty SIM. Zwraca id wiadomości albo -1.
     */
    private static long sendPartsMms(Context ctx, List<String> to,
                                     List<String> cc, String text,
                                     List<MmsPdu.OutgoingPart> parts,
                                     String retryId, int quality)
            throws Exception {
        quality = MmsQuality.safe(quality);
        UniqueId unique = nextUniqueId();
        String transactionId = "WP" + unique.id;
        boolean delivery = Prefs.getBool(ctx, Prefs.DELIVERY, false);
        byte[] pdu = MmsPdu.buildSendReqGroup(transactionId, to, cc, "",
                text, parts, delivery);

        // Twarda bramka rozmiaru CAŁEGO PDU (załączniki + tekst +
        // nagłówki) dla każdej jakości, obniżona do limitu operatora
        // wybranej karty SIM — ponad limit nie wysyłamy, tylko
        // czytelny błąd (audyt A7 + CarrierConfig v0.15.0).
        String sizeError = SimLogic.checkPduSize(quality, pdu.length,
                textBytes(text), carrierMaxMessageSizeBytes(ctx));
        if (sizeError != null) {
            if (retryId != null) MmsRetry.clear(ctx, retryId);
            throw new Exception(sizeError);
        }

        // Nazwa pliku zawiera unikalne id (przez transactionId), więc
        // równoległe wysyłki nie nadpisują sobie PDU (audyt A2).
        File file = new File(MmsFileProvider.mmsDir(ctx), "send_" + transactionId + ".mms");
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(pdu);
        }
        Uri uri = MmsFileProvider.uriForFile(file);
        grantToTelephony(ctx, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);

        long mmsId = -1;
        if (Util.isDefaultSmsApp(ctx)) {
            mmsId = storeGroupMms(ctx, to, cc, text, parts, transactionId,
                    System.currentTimeMillis() / 1000L,
                    Telephony.Mms.MESSAGE_BOX_OUTBOX);
        }
        if (mmsId > 0) {
            DeliveryReceiver.setState(ctx, -mmsId, DeliveryReceiver.STATE_SENDING);
        }
        if (retryId != null) MmsRetry.attachMmsId(ctx, retryId, mmsId);
        Intent sentIntent = new Intent(ctx, MmsStatusReceiver.class)
                .setAction(ACTION_MMS_SENT)
                // Data URI z unikalnym id: tożsamość PendingIntenta
                // rozróżnia równoległe wysyłki (extras się nie liczą).
                .setData(Uri.parse("wiadomosci://mms/sent/" + unique.id))
                .putExtra("mms_uid", unique.id)
                .putExtra("mms_id", mmsId)
                .putExtra("retry_id", retryId == null ? "" : retryId)
                .putExtra("file", file.getAbsolutePath());
        PendingIntent sentPi = PendingIntent.getBroadcast(ctx,
                unique.requestCode, sentIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        try {
            smsManager(ctx).sendMultimediaMessage(ctx, uri, null, null, sentPi);
        } catch (RuntimeException e) {
            // Synchroniczny błąd zlecenia: wiadomość nie wisi jako
            // „wysyłanie” w OUTBOX, tylko jest oznaczona jako nieudana.
            updateMessageBox(ctx, mmsId, Telephony.Mms.MESSAGE_BOX_FAILED);
            if (mmsId > 0) {
                DeliveryReceiver.setState(ctx, -mmsId,
                        DeliveryReceiver.STATE_FAILED);
            }
            try { file.delete(); } catch (Exception ignored) {}
            throw e;
        }
        return mmsId;
    }

    /** Kompresuje zdjęcie wg jakości z ustawień. Wywoływać poza wątkiem UI. */
    public static byte[] compressImage(Context ctx, Uri imageUri) throws Exception {
        return compressImage(ctx, imageUri, Prefs.mmsQuality(ctx), "");
    }

    /**
     * Adaptacyjna kompresja zdjęcia do budżetu jakości MMS: rozdzielczość
     * do limitu opcji (800/1280/1920 px, małych zdjęć nie powiększamy),
     * potem próby jakości JPEG i dalszego zmniejszania wg planu
     * MmsQuality.compressionAttempts, aż wynik zmieści się w budżecie
     * z zapasem na nagłówki i tekst. Orientacja EXIF jest stosowana do
     * pikseli, a ponowne kodowanie JPEG usuwa metadane EXIF, w tym
     * lokalizację. Wywoływać poza wątkiem UI. Końcową bramką rozmiaru
     * całego PDU jest checkPduSize w sendMediaMms.
     */
    public static byte[] compressImage(Context ctx, Uri imageUri,
                                       int quality, String text) throws Exception {
        quality = MmsQuality.safe(quality);
        int budget = MmsQuality.mediaBudgetBytes(quality, textBytes(text));
        // Limit operatora wybranej karty może być niższy niż budżet
        // jakości — kompresujemy od razu pod niego, zamiast budować
        // PDU, które bramka rozmiaru i tak odrzuci. Podłoga 32 KB
        // chroni przed absurdalnie małym budżetem przy błędnej
        // konfiguracji operatora.
        long carrierLimit = carrierMaxMessageSizeBytes(ctx);
        if (SimLogic.carrierLimitApplies(
                MmsQuality.hardLimitBytes(quality), carrierLimit)) {
            int carrierBudget = (int) Math.max(32 * 1024,
                    carrierLimit - MmsQuality.HEADER_RESERVE_BYTES
                            - textBytes(text));
            budget = Math.min(budget, carrierBudget);
        }
        int maxDim = MmsQuality.maxImageDim(quality);

        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream in = ctx.getContentResolver().openInputStream(imageUri)) {
            if (in == null) throw new Exception("Nie udało się otworzyć zdjęcia.");
            BitmapFactory.decodeStream(in, null, bounds);
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw new Exception("Wybrany plik nie jest zdjęciem.");
        }
        int orientation = readExifOrientation(ctx, imageUri);
        boolean swapped = orientation == ExifInterface.ORIENTATION_ROTATE_90
                || orientation == ExifInterface.ORIENTATION_ROTATE_270
                || orientation == ExifInterface.ORIENTATION_TRANSPOSE
                || orientation == ExifInterface.ORIENTATION_TRANSVERSE;
        int srcW = swapped ? bounds.outHeight : bounds.outWidth;
        int srcH = swapped ? bounds.outWidth : bounds.outHeight;

        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = MmsQuality.sampleSize(srcW, srcH, maxDim);
        Bitmap decoded;
        try (InputStream in = ctx.getContentResolver().openInputStream(imageUri)) {
            if (in == null) throw new Exception("Nie udało się otworzyć zdjęcia.");
            decoded = BitmapFactory.decodeStream(in, null, opts);
        }
        if (decoded == null) throw new Exception("Nie udało się wczytać zdjęcia.");
        Bitmap base = applyExifOrientation(decoded, orientation);
        if (base != decoded) decoded.recycle();

        byte[] best = null;
        Bitmap scaledCache = null;
        int scaledDim = -1;
        try {
            for (int[] attempt : MmsQuality.compressionAttempts(quality, srcW, srcH)) {
                int dim = attempt[0];
                int jpegQuality = attempt[1];
                Bitmap bmp = base;
                if (Math.max(base.getWidth(), base.getHeight()) > dim) {
                    if (scaledCache == null || scaledDim != dim) {
                        if (scaledCache != null) scaledCache.recycle();
                        int[] dims = MmsQuality.scaledDimensions(
                                base.getWidth(), base.getHeight(), dim);
                        scaledCache = Bitmap.createScaledBitmap(
                                base, dims[0], dims[1], true);
                        scaledDim = dim;
                    }
                    bmp = scaledCache;
                }
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                bmp.compress(Bitmap.CompressFormat.JPEG, jpegQuality, baos);
                byte[] bytes = baos.toByteArray();
                if (best == null || bytes.length < best.length) best = bytes;
                if (bytes.length <= budget) return bytes;
            }
        } finally {
            if (scaledCache != null) scaledCache.recycle();
            base.recycle();
        }
        // Ostatnia awaryjna próba planu praktycznie zawsze mieści się
        // w budżecie; gdyby nie, zwracamy najmniejszy uzyskany wynik
        // zamiast wysyłać oryginał — bramka PDU i tak sprawdzi całość.
        if (best == null || best.length == 0) {
            throw new Exception("Nie udało się skompresować zdjęcia.");
        }
        return best;
    }

    /** Orientacja EXIF zdjęcia (NORMAL, gdy brak/nie da się odczytać). */
    private static int readExifOrientation(Context ctx, Uri uri) {
        try (InputStream in = ctx.getContentResolver().openInputStream(uri)) {
            if (in == null) return ExifInterface.ORIENTATION_NORMAL;
            ExifInterface exif = new ExifInterface(in);
            return exif.getAttributeInt(ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL);
        } catch (Exception e) {
            return ExifInterface.ORIENTATION_NORMAL;
        }
    }

    /** Obraca/odbija bitmapę wg orientacji EXIF (nowa bitmapa albo ta sama). */
    private static Bitmap applyExifOrientation(Bitmap bmp, int orientation) {
        Matrix m = new Matrix();
        switch (orientation) {
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
                m.setScale(-1, 1); break;
            case ExifInterface.ORIENTATION_ROTATE_180:
                m.setRotate(180); break;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL:
                m.setScale(1, -1); break;
            case ExifInterface.ORIENTATION_TRANSPOSE:
                m.setRotate(90); m.postScale(-1, 1); break;
            case ExifInterface.ORIENTATION_ROTATE_90:
                m.setRotate(90); break;
            case ExifInterface.ORIENTATION_TRANSVERSE:
                m.setRotate(270); m.postScale(-1, 1); break;
            case ExifInterface.ORIENTATION_ROTATE_270:
                m.setRotate(270); break;
            default:
                return bmp;
        }
        try {
            Bitmap out = Bitmap.createBitmap(
                    bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), m, true);
            return out == null ? bmp : out;
        } catch (Exception e) {
            return bmp;
        }
    }

    // ------------------------------------------------------------------
    // Pobieranie MMS i zapis pobranej treści
    // ------------------------------------------------------------------

    /** Wczytuje plik z twardym limitem rozmiaru (bez readAllBytes bez limitu). */
    static byte[] readLimited(File file, int maxBytes) throws Exception {
        if (file == null || !file.exists()) {
            throw new Exception("Brak pliku MMS.");
        }
        if (file.length() > maxBytes) {
            throw new Exception("Treść MMS jest za duża ("
                    + Math.round(file.length() / 1024.0) + " KB, limit "
                    + Math.round(maxBytes / 1024.0) + " KB).");
        }
        try (InputStream in = new FileInputStream(file);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[65536];
            int n;
            long total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > maxBytes) {
                    throw new Exception("Treść MMS jest za duża (limit "
                            + Math.round(maxBytes / 1024.0) + " KB).");
                }
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }

    /**
     * Zleca systemowi pobranie treści MMS spod adresu z powiadomienia WAP
     * przez SmsManager wybranej karty SIM. Adres jest walidowany
     * (http/https z hostem) — spreparowana notyfikacja nie wskaże
     * dowolnego schematu/pliku.
     */
    public static void downloadMms(Context ctx, String contentLocation,
                                   String from, String subject) {
        downloadMms(ctx, contentLocation, from, subject, 0, "", 0);
    }

    public static void downloadMms(Context ctx, String contentLocation,
                                   String from, String subject, long size) {
        downloadMms(ctx, contentLocation, from, subject, size, "", 0);
    }

    public static void downloadMms(Context ctx, String contentLocation,
                                   String from, String subject, long size,
                                   String transactionId, long expiryMs) {
        if (!MmsPendingLogic.isValidContentLocation(contentLocation)) {
            throw new IllegalArgumentException(
                    "Operator podał nieprawidłowy adres pobrania MMS.");
        }
        if (size > MAX_DOWNLOAD_PDU_BYTES) {
            throw new IllegalArgumentException("MMS jest za duży do pobrania ("
                    + Math.round(size / 1024.0) + " KB).");
        }
        // Unikalny plik i PendingIntent dla każdego pobrania — także
        // gdy downloadAllPending startuje kilka pobrań w tej samej
        // milisekundzie (audyt A2).
        UniqueId unique = nextUniqueId();
        String name = "recv_" + unique.id + ".mms";
        File file = new File(MmsFileProvider.mmsDir(ctx), name);
        Uri uri = MmsFileProvider.uriForFile(file);
        grantToTelephony(ctx, uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        Intent doneIntent = new Intent(ctx, MmsStatusReceiver.class)
                .setAction(ACTION_MMS_DOWNLOADED)
                .setData(Uri.parse("wiadomosci://mms/download/" + unique.id))
                .putExtra("mms_uid", unique.id)
                .putExtra("file", file.getAbsolutePath())
                .putExtra("from", from == null ? "" : from)
                .putExtra("subject", subject == null ? "" : subject)
                .putExtra("location", contentLocation)
                .putExtra("size", size)
                .putExtra("transaction_id",
                        transactionId == null ? "" : transactionId)
                .putExtra("expiry", expiryMs);
        PendingIntent donePi = PendingIntent.getBroadcast(ctx,
                unique.requestCode, doneIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        smsManager(ctx).downloadMultimediaMessage(ctx, contentLocation, uri, null, donePi);
    }

    /**
     * Po pobraniu: sprawdza typ/kompletność PDU i zapisuje wiadomość
     * z częściami do systemowej bazy MMS. Zwraca id wątku.
     *
     * Integralność (v0.14.1): dowolny błąd zapisu adresu/części usuwa
     * niekompletny rekord i rzuca wyjątek — wywołujący NIE usuwa wtedy
     * wpisu z listy oczekujących, więc treść da się pobrać ponownie.
     * Duplikat (ten sam message-id albo content-location już zapisany)
     * zwraca istniejący wątek bez drugiej kopii wiadomości.
     */
    public static long storeDownloadedMms(Context ctx, File file, String fallbackFrom,
                                          String fallbackSubject) throws Exception {
        return storeDownloadedMms(ctx, file, fallbackFrom, fallbackSubject, null);
    }

    public static long storeDownloadedMms(Context ctx, File file, String fallbackFrom,
                                          String fallbackSubject,
                                          String contentLocation) throws Exception {
        byte[] pdu = readLimited(file, MAX_DOWNLOAD_PDU_BYTES);
        MmsPdu.Parsed parsed;
        try {
            parsed = MmsPdu.parse(pdu);
        } catch (RuntimeException e) {
            throw new Exception("Uszkodzona treść MMS (nie udało się "
                    + "odczytać wiadomości od operatora).", e);
        }
        if (parsed == null) parsed = new MmsPdu.Parsed();
        String invalid = MmsPdu.validateRetrieveConf(parsed, pdu.length);
        if (invalid != null) throw new Exception(invalid);

        String from = !parsed.from.isEmpty() ? parsed.from : fallbackFrom;
        if (from == null || from.isEmpty()) from = "Nieznany nadawca";
        String subject = !parsed.subject.isEmpty() ? parsed.subject : fallbackSubject;
        long nowMs = System.currentTimeMillis();
        long dateSec = parsed.dateSec > 0
                ? SmsSendLogic.saneIncomingDate(parsed.dateSec * 1000L, nowMs) / 1000L
                : nowMs / 1000L;
        long threadId = Telephony.Threads.getOrCreateThreadId(ctx, from);
        if (!Util.isDefaultSmsApp(ctx)) return threadId;

        // Deduplikacja zapisu: ponowne pobranie po częściowym sukcesie
        // albo podwójna notyfikacja nie tworzy drugiej wiadomości.
        long existing = findStoredMms(ctx, parsed.messageId, contentLocation);
        if (existing > 0) return threadId;

        ContentValues v = new ContentValues();
        v.put(Telephony.Mms.THREAD_ID, threadId);
        v.put(Telephony.Mms.DATE, dateSec);
        v.put(Telephony.Mms.MESSAGE_BOX, Telephony.Mms.MESSAGE_BOX_INBOX);
        v.put(Telephony.Mms.READ, 0);
        v.put(Telephony.Mms.SEEN, 0);
        v.put(Telephony.Mms.MESSAGE_TYPE, MmsPdu.TYPE_RETRIEVE_CONF);
        v.put(Telephony.Mms.MMS_VERSION, 0x12);
        v.put(Telephony.Mms.CONTENT_TYPE, "application/vnd.wap.multipart.related");
        if (!parsed.messageId.isEmpty()) v.put(Telephony.Mms.MESSAGE_ID, parsed.messageId);
        if (!parsed.transactionId.isEmpty()) {
            v.put(Telephony.Mms.TRANSACTION_ID, parsed.transactionId);
        }
        if (contentLocation != null && !contentLocation.isEmpty()) {
            v.put(Telephony.Mms.CONTENT_LOCATION, contentLocation);
        }
        if (subject != null && !subject.isEmpty()) v.put(Telephony.Mms.SUBJECT, subject);
        Uri inserted = ctx.getContentResolver().insert(Telephony.Mms.CONTENT_URI, v);
        if (inserted == null) {
            throw new Exception("Nie udało się zapisać MMS w bazie wiadomości.");
        }
        long mmsId = Long.parseLong(inserted.getLastPathSegment());
        try {
            insertAddress(ctx, mmsId, from, 137); // From
            // MMS grupowy: zapisujemy wszystkich adresatów z PDU
            // (To/Cc), żeby UI mogło pokazać uczestników i zrobić
            // „odpowiedz wszystkim”. Wątek zostaje wątkiem nadawcy:
            // PDU nie mówi, który adresat to my, więc wątek grupowy
            // mógłby zawierać własny numer. Bez adresatów w PDU
            // zachowujemy dotychczasowy insert-address-token.
            List<String> toList = MmsPdu.cleanRecipients(parsed.toList);
            List<String> ccList = MmsPdu.cleanRecipients(parsed.ccList);
            if (toList.isEmpty() && ccList.isEmpty()) {
                insertAddress(ctx, mmsId, "insert-address-token", 151); // To
            } else {
                for (String address : toList) {
                    insertAddress(ctx, mmsId, address, 151); // To
                }
                for (String address : ccList) {
                    insertAddress(ctx, mmsId, address, 130); // Cc
                }
            }
            int seq = 0;
            for (MmsPdu.Part part : parsed.parts) {
                if ("application/smil".equals(part.contentType)) continue;
                // Części generyczne (vCard/PDF/TXT/ZIP i inne) też
                // zapisujemy — typ znormalizowany/rozpoznany przez
                // parser, nazwa sanityzowana (bez ścieżek z PDU).
                // Tylko text/plain idzie jako tekst; pozostałe typy
                // tekstowe (vCard, CSV, TXT-załącznik) jako bajty.
                String mime = AttachmentLogic.normalizeMime(part.contentType);
                if (mime.isEmpty()) mime = "application/octet-stream";
                String rawName = part.name == null || part.name.isEmpty()
                        ? "czesc" + seq : part.name;
                insertPart(ctx, mmsId, mime,
                        AttachmentLogic.sanitizeFileName(rawName, mime),
                        part.isText() ? part.text : null,
                        part.isText() ? null : part.data, seq++);
            }
            if (seq == 0) {
                throw new Exception("Treść MMS jest pusta (brak części).");
            }
        } catch (Exception e) {
            // Niekompletny rekord znika; MMS zostaje na liście oczekujących.
            deleteMmsRow(ctx, mmsId);
            if (e instanceof Exception) throw e;
            throw new Exception("Nie udało się zapisać części MMS: "
                    + e.getMessage(), e);
        }
        return threadId;
    }

    /** Id zapisanego MMS o tym message-id/content-location albo -1. */
    private static long findStoredMms(Context ctx, String messageId,
                                      String contentLocation) {
        String[][] queries = {
                {Telephony.Mms.MESSAGE_ID, messageId},
                {Telephony.Mms.CONTENT_LOCATION, contentLocation},
        };
        for (String[] q : queries) {
            if (q[1] == null || q[1].isEmpty()) continue;
            Cursor c = null;
            try {
                c = ctx.getContentResolver().query(Telephony.Mms.CONTENT_URI,
                        new String[]{Telephony.Mms._ID},
                        q[0] + "=? AND " + Telephony.Mms.MESSAGE_BOX + "=?",
                        new String[]{q[1],
                                String.valueOf(Telephony.Mms.MESSAGE_BOX_INBOX)},
                        null);
                if (c != null && c.moveToFirst()) return c.getLong(0);
            } catch (Exception ignored) {
            } finally {
                if (c != null) c.close();
            }
        }
        return -1;
    }

    static void deleteMmsRow(Context ctx, long mmsId) {
        if (mmsId <= 0) return;
        try {
            ctx.getContentResolver().delete(
                    Uri.parse("content://mms/" + mmsId), null, null);
        } catch (Exception ignored) {}
    }

    // ------------------------------------------------------------------
    // Zapis MMS do providera (wysłane) — integralność jak przy odbiorze
    // ------------------------------------------------------------------

    /**
     * Zapisuje wychodzący MMS do providera ze wszystkimi adresatami
     * (To = 151, Cc = 130, From = insert-address-token 137)
     * i wszystkimi częściami. Dla wielu adresatów wątek jest
     * wątkiem grupowym (getOrCreateThreadId ze zbiorem adresatów).
     * Błąd zapisu usuwa częściowy rekord i zwraca -1; sama wysyłka
     * idzie dalej, bo o nią prosił użytkownik (jak dotąd).
     */
    private static long storeGroupMms(Context ctx, List<String> to,
                                      List<String> cc, String text,
                                      List<MmsPdu.OutgoingPart> parts,
                                      String transactionId,
                                      long dateSec, int messageBox) {
        long mmsId = -1;
        try {
            List<String> cleanTo = MmsPdu.cleanRecipients(to);
            List<String> cleanCc = MmsPdu.cleanRecipients(cc);
            long threadId;
            if (cleanTo.size() + cleanCc.size() <= 1) {
                threadId = Telephony.Threads.getOrCreateThreadId(ctx,
                        cleanTo.isEmpty() ? "" : cleanTo.get(0));
            } else {
                java.util.Set<String> recipients = new HashSet<>();
                recipients.addAll(cleanTo);
                recipients.addAll(cleanCc);
                threadId = Telephony.Threads.getOrCreateThreadId(ctx, recipients);
            }
            ContentValues v = new ContentValues();
            v.put(Telephony.Mms.THREAD_ID, threadId);
            v.put(Telephony.Mms.DATE, dateSec);
            v.put(Telephony.Mms.MESSAGE_BOX, messageBox);
            v.put(Telephony.Mms.READ, 1);
            v.put(Telephony.Mms.SEEN, 1);
            v.put(Telephony.Mms.MESSAGE_TYPE, MmsPdu.TYPE_SEND_REQ);
            v.put(Telephony.Mms.MMS_VERSION, 0x12);
            v.put(Telephony.Mms.CONTENT_TYPE, "application/vnd.wap.multipart.related");
            v.put(Telephony.Mms.TRANSACTION_ID, transactionId);
            Uri inserted = ctx.getContentResolver().insert(Telephony.Mms.CONTENT_URI, v);
            if (inserted == null) return -1;
            mmsId = Long.parseLong(inserted.getLastPathSegment());
            insertAddress(ctx, mmsId, "insert-address-token", 137); // From
            for (String address : cleanTo) {
                insertAddress(ctx, mmsId, address, 151); // To
            }
            for (String address : cleanCc) {
                insertAddress(ctx, mmsId, address, 130); // Cc
            }
            int seq = 0;
            if (text != null && !text.trim().isEmpty()) {
                insertPart(ctx, mmsId, "text/plain", "tekst.txt", text.trim(), null, seq++);
            }
            if (parts != null) {
                for (MmsPdu.OutgoingPart part : parts) {
                    if (part == null || part.data == null) continue;
                    String mime = AttachmentLogic.normalizeMime(part.contentType);
                    if (mime.isEmpty()) mime = "application/octet-stream";
                    // Bajty załącznika zapisujemy jako dane części
                    // (też TXT/vCard) — dokładnie tak, jak poszły
                    // w PDU, bez przekodowywania tekstu.
                    insertPart(ctx, mmsId, mime,
                            AttachmentLogic.sanitizeFileName(part.name, mime),
                            null, part.data, seq++);
                }
            }
            return mmsId;
        } catch (Exception e) {
            // Częściowy rekord wysłanego MMS też usuwamy (pusty dymek
            // w historii jest gorszy niż brak wpisu); sama wysyłka idzie
            // dalej, bo o nią prosił użytkownik.
            deleteMmsRow(ctx, mmsId);
            return -1;
        }
    }

    /**
     * Zapisuje adres MMS; błąd jest PROPAGOWANY (v0.14.1) — wcześniej
     * był połykany i MMS wyglądał na odebrany mimo brakującego adresu.
     */
    static void insertAddress(Context ctx, long mmsId, String address, int type)
            throws Exception {
        ContentValues v = new ContentValues();
        v.put("address", address);
        v.put("type", type);
        v.put("charset", 106);
        Uri uri = ctx.getContentResolver().insert(
                Uri.parse("content://mms/" + mmsId + "/addr"), v);
        if (uri == null) {
            throw new Exception("Nie udało się zapisać adresu MMS.");
        }
    }

    /**
     * Zapisuje część MMS; błąd jest PROPAGOWANY (v0.14.1) — wcześniej
     * część mogła zniknąć po cichu, a adres pobrania był kasowany.
     */
    static void insertPart(Context ctx, long mmsId, String contentType,
                           String name, String text, byte[] data, int seq)
            throws Exception {
        ContentValues v = new ContentValues();
        v.put("mid", mmsId);
        v.put("ct", contentType);
        v.put("name", name);
        v.put("seq", seq);
        if (text != null) v.put("text", text);
        Uri partUri = ctx.getContentResolver().insert(
                Uri.parse("content://mms/" + mmsId + "/part"), v);
        if (partUri == null) {
            throw new Exception("Nie udało się zapisać części MMS ("
                    + contentType + ").");
        }
        if (data != null) {
            try (OutputStream out = ctx.getContentResolver().openOutputStream(partUri)) {
                if (out == null) {
                    throw new Exception("Nie udało się zapisać załącznika MMS.");
                }
                out.write(data);
                out.flush();
            }
        }
    }

    /** Aktualizuje folder wiadomości MMS po wyniku wysyłki (wysłane / błąd). */
    public static void updateMessageBox(Context ctx, long mmsId, int box) {
        if (mmsId <= 0) return;
        try {
            ContentValues v = new ContentValues();
            v.put(Telephony.Mms.MESSAGE_BOX, box);
            ctx.getContentResolver().update(
                    Uri.parse("content://mms/" + mmsId), v, null, null);
        } catch (Exception ignored) {}
    }

    // ------------------------------------------------------------------
    // Potwierdzenia do MMSC i raporty doręczenia/odczytu
    // ------------------------------------------------------------------

    /**
     * m-acknowledge-ind po skutecznym pobraniu i zapisie MMS. Best effort:
     * błąd potwierdzenia nie cofa zapisu ani nie pokazuje błędu użytkownikowi.
     * Report-Allowed = nie (prywatność, jak read-reply); samo potwierdzenie
     * zatrzymuje ponowne notyfikacje MMSC. Adres MMSC = content-location.
     */
    public static void sendAcknowledge(Context ctx, String contentLocation,
                                       String transactionId) {
        if (transactionId == null || transactionId.isEmpty()) return;
        if (!MmsPendingLogic.isValidContentLocation(contentLocation)) return;
        sendControlPdu(ctx, contentLocation,
                MmsPdu.buildAcknowledgeInd(transactionId, false), "ack");
    }

    /**
     * m-notifyresp-ind ze statusem Deferred, gdy pobranie odkładamy
     * (auto-pobieranie wyłączone) — MMSC wie, że notyfikacja dotarła
     * i nie musi jej ponawiać. Best effort, jak acknowledge.
     */
    public static void sendNotifyRespDeferred(Context ctx, String contentLocation,
                                              String transactionId) {
        if (transactionId == null || transactionId.isEmpty()) return;
        if (!MmsPendingLogic.isValidContentLocation(contentLocation)) return;
        sendControlPdu(ctx, contentLocation,
                MmsPdu.buildNotifyRespInd(transactionId,
                        MmsPdu.STATUS_DEFERRED, false), "notifyresp");
    }

    private static void sendControlPdu(Context ctx, String contentLocation,
                                       byte[] pdu, String kind) {
        File file = null;
        try {
            UniqueId unique = nextUniqueId();
            file = new File(MmsFileProvider.mmsDir(ctx),
                    kind + "_" + unique.id + ".mms");
            try (FileOutputStream out = new FileOutputStream(file)) {
                out.write(pdu);
            }
            Uri uri = MmsFileProvider.uriForFile(file);
            grantToTelephony(ctx, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Intent done = new Intent(ctx, MmsStatusReceiver.class)
                    .setAction(ACTION_MMS_ACK)
                    .setData(Uri.parse("wiadomosci://mms/ack/" + unique.id))
                    .putExtra("file", file.getAbsolutePath());
            PendingIntent pi = PendingIntent.getBroadcast(ctx,
                    unique.requestCode, done,
                    PendingIntent.FLAG_UPDATE_CURRENT
                            | PendingIntent.FLAG_IMMUTABLE);
            smsManager(ctx).sendMultimediaMessage(ctx, uri, contentLocation,
                    null, pi);
        } catch (Exception e) {
            // Potwierdzenie jest opcjonalne — porażka nie może psuć
            // odbioru MMS. Plik sprząta callback; tu tylko przy błędzie
            // samego zlecenia, gdy callback nie przyjdzie.
            if (file != null) {
                try { file.delete(); } catch (Exception ignored) {}
            }
        }
    }

    /**
     * Zapisuje message-id z odpowiedzi m-send-conf (EXTRA_MMS_DATA
     * w callbacku wysyłki) przy wysłanym MMS — to po nim dopasowujemy
     * późniejszy m-delivery-ind / m-read-orig-ind. Zwraca response-status
     * (128 = Ok) albo -1, gdy odpowiedzi brak/nieczytelna.
     */
    public static int recordSendConf(Context ctx, long mmsId, byte[] responsePdu) {
        if (responsePdu == null || responsePdu.length == 0) return -1;
        MmsPdu.Parsed parsed = MmsPdu.parse(responsePdu);
        if (parsed == null || parsed.messageType != MmsPdu.TYPE_SEND_CONF) {
            return -1;
        }
        if (mmsId > 0 && !parsed.messageId.isEmpty()) {
            try {
                ContentValues v = new ContentValues();
                v.put(Telephony.Mms.MESSAGE_ID, parsed.messageId);
                ctx.getContentResolver().update(
                        Uri.parse("content://mms/" + mmsId), v, null, null);
            } catch (Exception ignored) {}
        }
        return parsed.responseStatus;
    }

    /**
     * Stosuje raport doręczenia/odczytu MMS (m-delivery-ind /
     * m-read-orig-ind) do wysłanej wiadomości: status w dymku zmienia
     * się monotonicznie (MmsReportLogic). Dopasowanie najpierw po
     * message-id z m-send-conf, awaryjnie po odbiorcy i najnowszym
     * wysłanym MMS bez wyższego statusu. Zwraca true, gdy dopasowano.
     * Raport NIE tworzy powiadomienia ani nowej wiadomości.
     */
    public static boolean applyDeliveryReport(Context ctx, MmsPdu.Parsed parsed) {
        if (parsed == null || !MmsPdu.isReportType(parsed.messageType)) {
            return false;
        }
        String newState = MmsReportLogic.stateForReport(parsed.messageType,
                parsed.status, parsed.readStatus);
        if (newState == null) return false;
        long mmsId = findOutgoingByMessageId(ctx, parsed.messageId);
        if (mmsId <= 0) {
            // Raport grupowy może wskazywać dowolnego z adresatów To.
            List<String> candidates = parsed.toList.isEmpty()
                    ? java.util.Collections.singletonList(parsed.to)
                    : parsed.toList;
            for (String recipient : candidates) {
                mmsId = findOutgoingByRecipient(ctx, recipient, newState);
                if (mmsId > 0) break;
            }
        }
        if (mmsId <= 0) return false;
        DeliveryReceiver.setState(ctx, -mmsId, newState);
        if (MmsReportLogic.DELIVERED.equals(newState)
                || MmsReportLogic.READ.equals(newState)) {
            // Doręczony MMS nie może wisieć w OUTBOX/FAILED.
            updateMessageBox(ctx, mmsId, Telephony.Mms.MESSAGE_BOX_SENT);
        }
        return true;
    }

    private static long findOutgoingByMessageId(Context ctx, String messageId) {
        if (messageId == null || messageId.isEmpty()) return -1;
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(Telephony.Mms.CONTENT_URI,
                    new String[]{Telephony.Mms._ID},
                    Telephony.Mms.MESSAGE_ID + "=? AND "
                            + Telephony.Mms.MESSAGE_BOX + " IN (?,?,?)",
                    new String[]{messageId,
                            String.valueOf(Telephony.Mms.MESSAGE_BOX_SENT),
                            String.valueOf(Telephony.Mms.MESSAGE_BOX_OUTBOX),
                            String.valueOf(Telephony.Mms.MESSAGE_BOX_FAILED)},
                    Telephony.Mms.DATE + " DESC");
            if (c != null && c.moveToFirst()) return c.getLong(0);
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        return -1;
    }

    private static long findOutgoingByRecipient(Context ctx, String recipient,
                                                String newState) {
        if (recipient == null || recipient.isEmpty()) return -1;
        long sinceSec = System.currentTimeMillis() / 1000L - 14L * 24 * 3600;
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(Telephony.Mms.CONTENT_URI,
                    new String[]{Telephony.Mms._ID},
                    Telephony.Mms.MESSAGE_BOX + " IN (?,?,?) AND "
                            + Telephony.Mms.DATE + ">=?",
                    new String[]{
                            String.valueOf(Telephony.Mms.MESSAGE_BOX_SENT),
                            String.valueOf(Telephony.Mms.MESSAGE_BOX_OUTBOX),
                            String.valueOf(Telephony.Mms.MESSAGE_BOX_FAILED),
                            String.valueOf(sinceSec)},
                    Telephony.Mms.DATE + " DESC LIMIT 50");
            if (c == null) return -1;
            while (c.moveToNext()) {
                long id = c.getLong(0);
                if (!mmsRecipientMatches(ctx, id, recipient)) continue;
                String current = DeliveryReceiver.getState(ctx, -id);
                // Tylko wiadomość, której status raport faktycznie podnosi.
                if (MmsReportLogic.rank(newState)
                        > MmsReportLogic.rank(current)) {
                    return id;
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        return -1;
    }

    private static boolean mmsRecipientMatches(Context ctx, long mmsId,
                                               String recipient) {
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(
                    Uri.parse("content://mms/" + mmsId + "/addr"),
                    new String[]{"address"}, "type=151", null, null);
            if (c == null) return false;
            while (c.moveToNext()) {
                if (sameNumber(c.getString(0), recipient)) return true;
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        return false;
    }

    static boolean sameNumber(String a, String b) {
        String da = a == null ? "" : a.replaceAll("[^0-9]", "");
        String db = b == null ? "" : b.replaceAll("[^0-9]", "");
        if (da.isEmpty() || db.isEmpty()) {
            return a != null && a.equalsIgnoreCase(b == null ? "" : b);
        }
        int n = Math.min(9, Math.min(da.length(), db.length()));
        return da.substring(da.length() - n).equals(db.substring(db.length() - n));
    }

    // ------------------------------------------------------------------
    // MMS oczekujące na pobranie (lista trwała, v0.14.1)
    //
    // Reguły: wpis usuwany dopiero po skutecznym zapisie pobranej
    // wiadomości; deduplikacja notyfikacji; status pobierania chroni
    // przed podwójnym startem; błąd = wpis zostaje z backoffem;
    // wygasły adres nie jest pobierany. Wszystkie operacje read-modify-
    // write są synchronizowane i zapisywane commit() — zabicie procesu
    // nie gubi adresu pobrania. Reguły czyste: MmsPendingLogic.
    // ------------------------------------------------------------------

    private static final String PENDING_PREFS = "oczekujace_mms";
    private static final String PENDING_KEY = "lista";
    private static final Object PENDING_LOCK = new Object();
    private static final int RETRY_JOB_ID = 1107;

    /** Dodaje/scala wpis oczekujący; zwraca kopię wpisu albo null (zły adres). */
    public static MmsPendingLogic.Entry addPending(Context ctx, String location,
                                                   String from, String subject,
                                                   long size, long expiryMs,
                                                   String transactionId) {
        if (!MmsPendingLogic.isValidContentLocation(location)) return null;
        synchronized (PENDING_LOCK) {
            List<MmsPendingLogic.Entry> entries = loadPendingLocked(ctx);
            MmsPendingLogic.Entry fresh = new MmsPendingLogic.Entry();
            fresh.location = location.trim();
            fresh.from = from == null ? "" : from;
            fresh.subject = subject == null ? "" : subject;
            fresh.size = size;
            fresh.addedAtMs = System.currentTimeMillis();
            fresh.expiryMs = expiryMs;
            fresh.transactionId = transactionId == null ? "" : transactionId;
            MmsPendingLogic.Entry merged = MmsPendingLogic.addOrMerge(
                    entries, fresh, fresh.addedAtMs);
            savePendingLocked(ctx, entries);
            return merged.copy();
        }
    }

    public static void addPending(Context ctx, String location, String from,
                                  String subject, long size) {
        addPending(ctx, location, from, subject, size, 0, "");
    }

    public static boolean hasPendingLocation(Context ctx, String location) {
        synchronized (PENDING_LOCK) {
            return MmsPendingLogic.find(loadPendingLocked(ctx), location) != null;
        }
    }

    public static int pendingCount(Context ctx) {
        synchronized (PENDING_LOCK) {
            List<MmsPendingLogic.Entry> entries = loadPendingLocked(ctx);
            if (MmsPendingLogic.refreshExpired(entries,
                    System.currentTimeMillis()) > 0) {
                savePendingLocked(ctx, entries);
            }
            return entries.size();
        }
    }

    /** Czy jest MMS oczekujący na pobranie od tego nadawcy (też wygasły). */
    public static boolean hasPendingFrom(Context ctx, String address) {
        if (address == null || address.isEmpty()) return false;
        synchronized (PENDING_LOCK) {
            for (MmsPendingLogic.Entry e : loadPendingLocked(ctx)) {
                if (sameNumber(e.from, address)) return true;
            }
            return false;
        }
    }

    /** Czy pobieranie MMS od tego nadawcy już trwa. */
    public static boolean isDownloadingFrom(Context ctx, String address) {
        if (address == null || address.isEmpty()) return false;
        synchronized (PENDING_LOCK) {
            for (MmsPendingLogic.Entry e : loadPendingLocked(ctx)) {
                if (e.state == MmsPendingLogic.STATE_DOWNLOADING
                        && sameNumber(e.from, address)) {
                    return true;
                }
            }
            return false;
        }
    }

    /**
     * Startuje pobranie jednego wpisu (ręcznie albo automatycznie).
     * Wpis jest oznaczany jako „pobieranie” i zapisywany PRZED zleceniem
     * systemowi; błąd startu oznacza wpis jako nieudany z backoffem
     * i wpis ZOSTAJE na liście.
     */
    public static int startPendingDownload(Context ctx, String location,
                                           boolean manual) {
        // Roaming bez zgody użytkownika wstrzymuje TYLKO pobieranie
        // automatyczne. Wpis zostaje na liście bez oznaczenia błędu
        // i bez backoffu (to nie porażka, tylko odłożenie); ręczne
        // „Pobierz MMS” działa zawsze.
        if (!manual && roamingBlocksAutoDownloadNow(ctx)) {
            return DOWNLOAD_ROAMING_BLOCKED;
        }
        MmsPendingLogic.Entry snapshot;
        synchronized (PENDING_LOCK) {
            long now = System.currentTimeMillis();
            List<MmsPendingLogic.Entry> entries = loadPendingLocked(ctx);
            MmsPendingLogic.refreshExpired(entries, now);
            MmsPendingLogic.Entry e = MmsPendingLogic.find(entries, location);
            if (e == null) {
                savePendingLocked(ctx, entries);
                return DOWNLOAD_NOT_DUE;
            }
            if (MmsPendingLogic.isExpired(e, now)
                    || e.state == MmsPendingLogic.STATE_EXPIRED) {
                e.state = MmsPendingLogic.STATE_EXPIRED;
                savePendingLocked(ctx, entries);
                return DOWNLOAD_EXPIRED;
            }
            if (!MmsPendingLogic.canDownload(e, now, manual)) {
                savePendingLocked(ctx, entries);
                return DOWNLOAD_NOT_DUE;
            }
            MmsPendingLogic.markDownloading(e, now);
            savePendingLocked(ctx, entries);
            snapshot = e.copy();
        }
        try {
            downloadMms(ctx, snapshot.location, snapshot.from, snapshot.subject,
                    snapshot.size, snapshot.transactionId, snapshot.expiryMs);
            return DOWNLOAD_STARTED;
        } catch (Exception ex) {
            markPendingFailed(ctx, snapshot.location, snapshot.from,
                    snapshot.subject, snapshot.size, snapshot.expiryMs,
                    snapshot.transactionId,
                    ex.getMessage() == null ? "błąd startu pobierania"
                            : ex.getMessage());
            return DOWNLOAD_FAILED;
        }
    }

    /**
     * Pobiera wszystkie oczekujące MMS-y (ręczna akcja użytkownika).
     * NIE czyści listy: wpisy znikają dopiero po skutecznym zapisie
     * każdej wiadomości; błędy startu i wpisy w trakcie pobierania
     * zostają, wygasłe są usuwane po komunikacie. Zwraca liczbę
     * zleconych pobrań.
     */
    public static int downloadAllPending(Context ctx) {
        return downloadPendingFiltered(ctx, null);
    }

    /** Pobiera oczekujące MMS-y tylko od tego nadawcy; zwraca liczbę pobrań. */
    public static int downloadPendingFrom(Context ctx, String address) {
        return downloadPendingFiltered(ctx, address);
    }

    private static int downloadPendingFiltered(Context ctx, String address) {
        List<String> locations = new ArrayList<>();
        int expired = 0;
        synchronized (PENDING_LOCK) {
            long now = System.currentTimeMillis();
            List<MmsPendingLogic.Entry> entries = loadPendingLocked(ctx);
            MmsPendingLogic.refreshExpired(entries, now);
            List<MmsPendingLogic.Entry> kept = new ArrayList<>();
            for (MmsPendingLogic.Entry e : entries) {
                boolean match = address == null || sameNumber(e.from, address);
                if (match && e.state == MmsPendingLogic.STATE_EXPIRED) {
                    expired++; // ręczna próba: informujemy i usuwamy martwy wpis
                    continue;
                }
                kept.add(e);
                if (match) locations.add(e.location);
            }
            savePendingLocked(ctx, kept);
        }
        int started = 0;
        int failed = 0;
        for (String location : locations) {
            int result = startPendingDownload(ctx, location, true);
            if (result == DOWNLOAD_STARTED) started++;
            else if (result == DOWNLOAD_FAILED) failed++;
            else if (result == DOWNLOAD_EXPIRED) expired++;
        }
        if (expired > 0) {
            Toast.makeText(ctx, expired == 1
                            ? "Adres pobrania MMS wygasł u operatora — "
                                    + "wiadomość nie jest już dostępna."
                            : "Adresy pobrania " + expired + " MMS wygasły "
                                    + "u operatora — wiadomości nie są już dostępne.",
                    Toast.LENGTH_LONG).show();
        }
        if (failed > 0) {
            Toast.makeText(ctx, "Nie udało się rozpocząć pobierania MMS. "
                            + "Wiadomość zostaje na liście do ponowienia.",
                    Toast.LENGTH_LONG).show();
        }
        return started;
    }

    /**
     * Automatyczne ponowienie zaległych pobrań (backoff minął) — tylko
     * przy włączonym auto-pobieraniu MMS. Wołane z joba, po restarcie
     * i przy powrocie do aplikacji. Zwraca liczbę zleconych pobrań.
     */
    public static int retryDuePending(Context ctx) {
        if (!Prefs.getBool(ctx, Prefs.AUTO_MMS, true)) {
            scheduleRetryJob(ctx); // kasuje job przy wyłączonym auto-pobieraniu
            return 0;
        }
        if (roamingBlocksAutoDownloadNow(ctx)) {
            // W roamingu bez zgody nie pobieramy automatycznie; job
            // sprawdzi ponownie za godzinę (powrót do sieci macierzystej
            // nie generuje własnego zdarzenia).
            scheduleRetryJob(ctx);
            return 0;
        }
        List<String> due = new ArrayList<>();
        synchronized (PENDING_LOCK) {
            long now = System.currentTimeMillis();
            List<MmsPendingLogic.Entry> entries = loadPendingLocked(ctx);
            MmsPendingLogic.refreshExpired(entries, now);
            savePendingLocked(ctx, entries);
            for (MmsPendingLogic.Entry e
                    : MmsPendingLogic.downloadable(entries, now, false)) {
                due.add(e.location);
            }
        }
        int started = 0;
        for (String location : due) {
            if (startPendingDownload(ctx, location, false)
                    == DOWNLOAD_STARTED) {
                started++;
            }
        }
        scheduleRetryJob(ctx);
        return started;
    }

    /**
     * Planuje job automatycznego ponowienia na najbliższy termin backoffu
     * (JobScheduler, trwały po restarcie, wymaga sieci). Bez zaległych
     * wpisów albo przy wyłączonym auto-pobieraniu job jest kasowany.
     */
    public static void scheduleRetryJob(Context ctx) {
        try {
            JobScheduler js = (JobScheduler) ctx.getSystemService(
                    Context.JOB_SCHEDULER_SERVICE);
            if (js == null) return;
            long next = 0;
            if (Prefs.getBool(ctx, Prefs.AUTO_MMS, true)) {
                synchronized (PENDING_LOCK) {
                    List<MmsPendingLogic.Entry> entries =
                            loadPendingLocked(ctx);
                    next = MmsPendingLogic.nextAutoRetryMs(entries,
                            System.currentTimeMillis());
                    boolean hasLivePending = false;
                    long nowMs = System.currentTimeMillis();
                    for (MmsPendingLogic.Entry e : entries) {
                        if (e.state != MmsPendingLogic.STATE_EXPIRED
                                && e.attempts < MmsPendingLogic.MAX_AUTO_ATTEMPTS
                                && !MmsPendingLogic.isExpired(e, nowMs)) {
                            hasLivePending = true;
                            break;
                        }
                    }
                    if (roamingBlocksAutoDownloadNow(ctx)
                            && hasLivePending) {
                        // Odłożone przez roaming: sprawdzaj co godzinę,
                        // czy jesteśmy już w sieci macierzystej. Godzinny
                        // termin nadpisuje zaległy backoff — inaczej job
                        // budziłby się co 30 s i nic nie pobierał.
                        next = System.currentTimeMillis()
                                + 60L * 60L * 1000L;
                    }
                }
            }
            if (next <= 0) {
                js.cancel(RETRY_JOB_ID);
                return;
            }
            long latency = Math.max(30L * 1000L,
                    next - System.currentTimeMillis());
            JobInfo job = new JobInfo.Builder(RETRY_JOB_ID,
                    new ComponentName(ctx, MmsDownloadJobService.class))
                    .setMinimumLatency(latency)
                    .setOverrideDeadline(latency + 60L * 60L * 1000L)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPersisted(true)
                    .build();
            js.schedule(job);
        } catch (Exception ignored) {}
    }

    /**
     * Oznacza wpis jako nieudany (błąd pobrania albo zapisu): wpis
     * zostaje na liście z backoffem i planowanym ponowieniem. Gdy wpisu
     * nie ma (np. pobranie startowało spoza listy), jest tworzony.
     */
    public static void markPendingFailed(Context ctx, String location,
                                         String from, String subject, long size,
                                         long expiryMs, String transactionId,
                                         String error) {
        if (!MmsPendingLogic.isValidContentLocation(location)) return;
        synchronized (PENDING_LOCK) {
            long now = System.currentTimeMillis();
            List<MmsPendingLogic.Entry> entries = loadPendingLocked(ctx);
            MmsPendingLogic.Entry e = MmsPendingLogic.find(entries, location);
            if (e == null) {
                e = new MmsPendingLogic.Entry();
                e.location = location.trim();
                e.from = from == null ? "" : from;
                e.subject = subject == null ? "" : subject;
                e.size = size;
                e.addedAtMs = now;
                e.expiryMs = expiryMs;
                e.transactionId = transactionId == null ? "" : transactionId;
                entries.add(e);
            }
            MmsPendingLogic.markFailed(e, now, error);
            savePendingLocked(ctx, entries);
        }
        scheduleRetryJob(ctx);
    }

    /**
     * Usuwa wpis z listy oczekujących — wołane WYŁĄCZNIE po skutecznym
     * zapisie pobranej wiadomości (albo świadomym usunięciu wygasłego).
     */
    public static void removePendingByLocation(Context ctx, String location) {
        if (location == null) return;
        synchronized (PENDING_LOCK) {
            List<MmsPendingLogic.Entry> entries = loadPendingLocked(ctx);
            List<MmsPendingLogic.Entry> kept = new ArrayList<>();
            for (MmsPendingLogic.Entry e : entries) {
                if (!location.equals(e.location)) kept.add(e);
            }
            savePendingLocked(ctx, kept);
        }
        scheduleRetryJob(ctx);
    }

    /** Wczytuje listę (format JSON; stare wpisy 0.14.0 bez nowych pól też). */
    private static List<MmsPendingLogic.Entry> loadPendingLocked(Context ctx) {
        List<MmsPendingLogic.Entry> entries = new ArrayList<>();
        try {
            String s = ctx.getSharedPreferences(PENDING_PREFS, Context.MODE_PRIVATE)
                    .getString(PENDING_KEY, "[]");
            JSONArray arr = new JSONArray(s == null ? "[]" : s);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                MmsPendingLogic.Entry e = new MmsPendingLogic.Entry();
                e.location = o.optString("location", "");
                e.from = o.optString("from", "");
                e.subject = o.optString("subject", "");
                e.size = o.optLong("size", 0);
                e.addedAtMs = o.optLong("date", 0);
                e.expiryMs = o.optLong("expiry", 0);
                e.transactionId = o.optString("tid", "");
                e.state = o.optInt("state", MmsPendingLogic.STATE_WAITING);
                e.attempts = o.optInt("attempts", 0);
                e.lastAttemptMs = o.optLong("last_attempt", 0);
                e.nextRetryMs = o.optLong("next_retry", 0);
                e.lastError = o.optString("last_error", "");
                if (!e.location.isEmpty()) entries.add(e);
            }
        } catch (Exception ignored) {}
        return entries;
    }

    /** Zapisuje listę synchronicznie (commit) — adres pobrania nie ginie. */
    private static boolean savePendingLocked(Context ctx,
                                             List<MmsPendingLogic.Entry> entries) {
        try {
            JSONArray arr = new JSONArray();
            for (MmsPendingLogic.Entry e : entries) {
                JSONObject o = new JSONObject();
                o.put("location", e.location);
                o.put("from", e.from);
                o.put("subject", e.subject);
                o.put("size", e.size);
                o.put("date", e.addedAtMs);
                o.put("expiry", e.expiryMs);
                o.put("tid", e.transactionId);
                o.put("state", e.state);
                o.put("attempts", e.attempts);
                o.put("last_attempt", e.lastAttemptMs);
                o.put("next_retry", e.nextRetryMs);
                o.put("last_error", e.lastError);
                arr.put(o);
            }
            SharedPreferences sp = ctx.getSharedPreferences(
                    PENDING_PREFS, Context.MODE_PRIVATE);
            return sp.edit().putString(PENDING_KEY, arr.toString()).commit();
        } catch (Exception e) {
            return false;
        }
    }
}
