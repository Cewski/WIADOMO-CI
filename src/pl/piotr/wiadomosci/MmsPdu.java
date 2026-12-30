package pl.piotr.wiadomosci;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Minimalny encoder/parser PDU MMS (specyfikacja OMA MMS Encapsulation +
 * WAP WSP) — czysta Java bez zależności od Androida, dzięki czemu da się go
 * przetestować jednostkowo na JVM.
 *
 * Obsługuje: budowę m-send-req (tekst + zdjęcie, multipart/related ze SMIL;
 * też MMS grupowy — wielu adresatów To/Cc i wiele załączników, w tym
 * generycznych vCard/PDF/TXT/CSV/ZIP),
 * m-notifyresp-ind i m-acknowledge-ind, parsowanie m-notification-ind
 * (nadawca, content-location, rozmiar, temat, wygaśnięcie), m-retrieve-conf
 * (nadawca, temat, części tekst/obraz) oraz raportów m-delivery-ind
 * i m-read-orig-ind (status doręczenia/odczytu wysłanego MMS) — typy
 * rozróżnia Parsed.messageType i wywołujący NIE może traktować raportu
 * jak nowego MMS do pobrania (audyt A3, v0.14.1).
 */
public final class MmsPdu {
    private MmsPdu() {}

    // Typy wiadomości MMS
    public static final int TYPE_SEND_REQ = 128;
    public static final int TYPE_SEND_CONF = 129;
    public static final int TYPE_NOTIFICATION_IND = 130;
    public static final int TYPE_NOTIFYRESP_IND = 131;
    public static final int TYPE_RETRIEVE_CONF = 132;
    public static final int TYPE_ACKNOWLEDGE_IND = 133;
    public static final int TYPE_DELIVERY_IND = 134;
    public static final int TYPE_READ_ORIG_IND = 135;
    public static final int TYPE_READ_REC_IND = 136;

    // Status w m-delivery-ind / m-notifyresp-ind (pole Status).
    public static final int STATUS_EXPIRED = 128;
    public static final int STATUS_RETRIEVED = 129;
    public static final int STATUS_REJECTED = 130;
    public static final int STATUS_DEFERRED = 131;
    public static final int STATUS_UNRECOGNISED = 132;
    public static final int STATUS_INDETERMINATE = 133;
    public static final int STATUS_FORWARDED = 134;
    public static final int STATUS_UNREACHABLE = 135;

    // Status odczytu w m-read-orig-ind (pole Read-Status).
    public static final int READ_STATUS_READ = 128;
    public static final int READ_STATUS_DELETED = 129;

    /** Czy typ PDU jest raportem o wcześniej wysłanym MMS (nie nowym MMS). */
    public static boolean isReportType(int messageType) {
        return messageType == TYPE_DELIVERY_IND
                || messageType == TYPE_READ_ORIG_IND
                || messageType == TYPE_READ_REC_IND;
    }

    // Kody pól nagłówków MMS (bez bitu 0x80)
    private static final int H_BCC = 0x01;
    private static final int H_CC = 0x02;
    private static final int H_CONTENT_LOCATION = 0x03;
    private static final int H_CONTENT_TYPE = 0x04;
    private static final int H_DATE = 0x05;
    private static final int H_DELIVERY_REPORT = 0x06;
    private static final int H_EXPIRY = 0x08;
    private static final int H_FROM = 0x09;
    private static final int H_MESSAGE_CLASS = 0x0A;
    private static final int H_MESSAGE_ID = 0x0B;
    private static final int H_MESSAGE_TYPE = 0x0C;
    private static final int H_MMS_VERSION = 0x0D;
    private static final int H_MESSAGE_SIZE = 0x0E;
    private static final int H_PRIORITY = 0x0F;
    private static final int H_READ_REPLY = 0x10;
    private static final int H_REPORT_ALLOWED = 0x11;
    private static final int H_RESPONSE_STATUS = 0x12;
    private static final int H_RESPONSE_TEXT = 0x13;
    private static final int H_SENDER_VISIBILITY = 0x14;
    private static final int H_STATUS = 0x15;
    private static final int H_SUBJECT = 0x16;
    private static final int H_TO = 0x17;
    private static final int H_TRANSACTION_ID = 0x18;
    private static final int H_RETRIEVE_STATUS = 0x19;
    private static final int H_RETRIEVE_TEXT = 0x1A;
    private static final int H_READ_STATUS = 0x1B;

    private static final int CHARSET_UTF8 = 106; // kod MIBenum

    /**
     * Charset dla kodu MIBenum (IANA) używanego w MMS/WSP. Nieznany kod
     * daje UTF-8 — dekodowanie nigdy nie rzuca wyjątku z powodu charsetu.
     *
     * Uwaga o kodach z audytu 0.13.1 (A4): wg IANA ISO-8859-2 to 5
     * (111 = ISO-8859-15), windows-1250 to 2250 (2252 = windows-1252),
     * a UTF-16BE/LE/UTF-16 to 1013/1014/1015 (1017/1018 = UTF-32/BE).
     * Obsługujemy poprawne kody IANA, a dodatkowo — świadomie, dla
     * zgodności z nadawcami/audytem — aliasy 111 → ISO-8859-2,
     * 2252 → windows-1250 i 1017/1018 → UTF-16 (w dekodowaniu bajtów
     * o układzie UTF-32 dla 1017/1018/1019 rozpoznajemy jednak UTF-32,
     * patrz decodeCharset). Koszt aliasów: prawdziwy ISO-8859-15 /
     * windows-1252 zdekoduje się jak ISO-8859-2 / windows-1250, co dla
     * polskich tekstów jest bezpieczniejsze niż odwrotnie.
     */
    public static Charset charsetForMib(int mib) {
        String name;
        switch (mib) {
            case 3: name = "US-ASCII"; break;
            case 4: name = "ISO-8859-1"; break;
            case 5: name = "ISO-8859-2"; break;
            case 6: name = "ISO-8859-3"; break;
            case 7: name = "ISO-8859-4"; break;
            case 8: name = "ISO-8859-5"; break;
            case 9: name = "ISO-8859-6"; break;
            case 10: name = "ISO-8859-7"; break;
            case 11: name = "ISO-8859-8"; break;
            case 12: name = "ISO-8859-9"; break;
            case 13: name = "ISO-8859-10"; break;
            case 106: name = "UTF-8"; break;
            case 109: name = "ISO-8859-13"; break;
            case 110: name = "ISO-8859-14"; break;
            case 111: name = "ISO-8859-2"; break;   // alias, patrz wyżej
            case 112: name = "ISO-8859-16"; break;
            case 1000: name = "UTF-16BE"; break;    // UCS-2
            case 1013: name = "UTF-16BE"; break;
            case 1014: name = "UTF-16LE"; break;
            case 1015: name = "UTF-16"; break;
            case 1017: name = "UTF-16"; break;      // alias, patrz wyżej
            case 1018: name = "UTF-16"; break;      // alias, patrz wyżej
            case 1019: name = "UTF-16"; break;      // alias (IANA: UTF-32LE)
            case 2084: name = "KOI8-R"; break;
            case 2250: name = "windows-1250"; break;
            case 2251: name = "windows-1251"; break;
            case 2252: name = "windows-1250"; break; // alias, patrz wyżej
            default: return StandardCharsets.UTF_8;
        }
        return charsetByName(name);
    }

    /** Charset po nazwie (np. z parametru charset="iso-8859-2"); błąd → UTF-8. */
    static Charset charsetByName(String name) {
        if (name == null) return StandardCharsets.UTF_8;
        String n = name.trim().replace("\"", "").replace("'", "");
        if (n.isEmpty()) return StandardCharsets.UTF_8;
        // Częste zapisy spoza rejestru Javy/Androida.
        String lower = n.toLowerCase(Locale.ROOT);
        if (lower.equals("utf8")) n = "UTF-8";
        else if (lower.equals("ucs-2") || lower.equals("ucs2")) n = "UTF-16BE";
        else if (lower.equals("iso8859-2") || lower.equals("latin2")) n = "ISO-8859-2";
        else if (lower.equals("iso8859-1") || lower.equals("latin1")) n = "ISO-8859-1";
        else if (lower.equals("cp1250") || lower.equals("win-1250")) n = "windows-1250";
        try {
            return Charset.forName(n);
        } catch (Exception e) {
            return StandardCharsets.UTF_8;
        }
    }

    /**
     * Dekoduje bajty wg charsetu MIBenum/nazwy. Zakres jest clampowany do
     * tablicy, błędne sekwencje zamieniane na U+FFFD, a nieznany charset
     * daje UTF-8 — metoda nie rzuca wyjątku dla dowolnych bajtów.
     */
    static String decodeCharset(int mib, String charsetName,
                                byte[] data, int off, int len) {
        if (data == null) return "";
        int start = Math.max(0, Math.min(off, data.length));
        int count = Math.max(0, Math.min(len, data.length - start));
        if (count == 0) return "";
        Charset cs;
        if (charsetName != null && !charsetName.trim().isEmpty()) {
            cs = charsetByName(charsetName);
        } else if ((mib == 1017 || mib == 1018 || mib == 1019)
                && looksLikeUtf32(data, start, count)) {
            // Poprawne znaczenie IANA kodów 1017/1018/1019.
            cs = charsetByName(mib == 1018 ? "UTF-32BE"
                    : mib == 1019 ? "UTF-32LE" : "UTF-32");
        } else {
            cs = charsetForMib(mib);
        }
        String s;
        try {
            s = new String(data, start, count, cs);
        } catch (Exception e) {
            s = new String(data, start, count, StandardCharsets.UTF_8);
        }
        // UTF-16BE/LE z BOM zostawia U+FEFF na początku — to nie treść.
        if (!s.isEmpty() && s.charAt(0) == '\uFEFF') s = s.substring(1);
        return s;
    }

    /** Czy bajty wyglądają na UTF-32 (3 bajty zerowe w większości czwórek). */
    private static boolean looksLikeUtf32(byte[] d, int off, int len) {
        if (len < 8 || (len % 4) != 0) return false;
        int groups = len / 4;
        int be = 0, le = 0;
        for (int i = 0; i < groups; i++) {
            int p = off + i * 4;
            if (d[p] == 0 && d[p + 1] == 0 && d[p + 2] == 0) be++;
            if (d[p + 1] == 0 && d[p + 2] == 0 && d[p + 3] == 0) le++;
        }
        // Dla UTF-16BE/LE taki układ oznaczałby same znaki U+0000/U+00xx
        // w co drugiej pozycji — praktycznie niemożliwe w tekście.
        return be > groups / 2 || le > groups / 2;
    }

    /** Ile bajtów ma terminator NUL dla danego charsetu (UTF-16/32: 2/4). */
    private static int nulTerminatorBytes(int mib, String charsetName) {
        if (mib == 1000 || (mib >= 1013 && mib <= 1019)) return 2;
        if (charsetName != null) {
            String n = charsetName.toLowerCase(Locale.ROOT);
            if (n.contains("utf-16") || n.contains("ucs-2") || n.contains("ucs2")) return 2;
            if (n.contains("utf-32")) return 4;
        }
        return 1;
    }

    /** Jedna część treści MMS (tekst, obraz, SMIL…). */
    public static final class Part {
        public String contentType = "";
        public String name = "";
        public String contentId = "";
        public String text;      // dla części tekstowych
        public byte[] data;      // surowe bajty (obraz itd.)
        /** MIBenum charsetu z parametrów content-type (-1 = brak/nieznany). */
        public int charsetMib = -1;
        /** Nazwa charsetu z parametrów content-type ("" = brak). */
        public String charsetName = "";

        public boolean isImage() { return contentType != null && contentType.startsWith("image/"); }
        public boolean isAudio() { return contentType != null && contentType.startsWith("audio/"); }
        public boolean isVideo() { return contentType != null && contentType.startsWith("video/"); }
        public boolean isText() { return "text/plain".equals(contentType); }
        /** Załącznik generyczny (vCard/PDF/TXT/ZIP…), nie media ani SMIL. */
        public boolean isGeneric() { return AttachmentLogic.isGeneric(contentType); }
        public boolean isVCard() {
            return "text/x-vcard".equals(AttachmentLogic.normalizeMime(contentType));
        }
        /** Klasa załącznika (AttachmentLogic.KIND_*) do UI. */
        public int kind() { return AttachmentLogic.classify(contentType, name); }
    }

    /**
     * Jedna część wychodzącego MMS grupowego / z wieloma załącznikami:
     * typ MIME + nazwa pliku + bajty. Nazwa jest sanityzowana przy
     * budowie PDU (AttachmentLogic.sanitizeFileName), a contentId
     * nadawane automatycznie, chyba że podano jawnie (ścieżka
     * pojedynczego medium zachowuje dawne identyfikatory).
     */
    public static final class OutgoingPart {
        public final String contentType;
        public final String name;
        public final byte[] data;
        public final String contentId;

        public OutgoingPart(String contentType, String name, byte[] data) {
            this(contentType, name, data, null);
        }

        public OutgoingPart(String contentType, String name, byte[] data,
                            String contentId) {
            this.contentType = contentType == null ? "" : contentType;
            this.name = name == null ? "" : name;
            this.data = data;
            this.contentId = contentId;
        }
    }

    /** Maksymalna liczba adresatów MMS grupowego (To + Cc). */
    public static final int MAX_GROUP_RECIPIENTS = 20;

    /**
     * Czyści listę adresatów: przycina, usuwa sufiks /TYPE=PLMN,
     * puste wpisy, własny insert-address-token i duplikaty
     * (bez względu na wielkość liter). Kolejność zachowana.
     */
    public static List<String> cleanRecipients(List<String> addresses) {
        List<String> out = new ArrayList<>();
        if (addresses == null) return out;
        for (String a : addresses) {
            if (a == null) continue;
            String clean = stripAddressType(a.trim());
            if (clean.isEmpty()
                    || clean.contains("insert-address-token")) continue;
            boolean duplicate = false;
            for (String existing : out) {
                if (existing.equalsIgnoreCase(clean)) {
                    duplicate = true;
                    break;
                }
            }
            if (!duplicate) out.add(clean);
        }
        return out;
    }

    /** Wynik parsowania nagłówków (+ ewentualnie treści) PDU MMS. */
    public static final class Parsed {
        public int messageType = -1;
        public String transactionId = "";
        public String messageId = "";
        public String from = "";
        /** Pierwszy adresat To (zgodność wsteczna); pełna lista: toList. */
        public String to = "";
        /** Wszyscy adresaci To (MMS grupowy), bez /TYPE=PLMN. */
        public final List<String> toList = new ArrayList<>();
        /** Adresaci Cc (MMS grupowy), bez /TYPE=PLMN. */
        public final List<String> ccList = new ArrayList<>();
        /** Adresaci Bcc, jeśli operator je ujawnił w PDU. */
        public final List<String> bccList = new ArrayList<>();
        public String subject = "";
        public String contentLocation = "";
        public long dateSec = 0;
        public long messageSize = 0;
        public int responseStatus = -1;
        public String responseText = "";
        public int retrieveStatus = -1;
        public String retrieveText = "";
        public String contentType = "";
        /** Status doręczenia z m-delivery-ind (STATUS_*), -1 = brak pola. */
        public int status = -1;
        /** Status odczytu z m-read-orig-ind (READ_STATUS_*), -1 = brak. */
        public int readStatus = -1;
        /** Report-Allowed: 128 = tak, 129 = nie, -1 = brak pola. */
        public int reportAllowed = -1;
        /** Wygaśnięcie adresu pobrania: epoka s (forma bezwzględna), 0 = brak. */
        public long expiryAbsoluteSec = 0;
        /** Wygaśnięcie względne w sekundach od notyfikacji, 0 = brak. */
        public long expiryRelativeSec = 0;
        /**
         * Treść ucięta względem deklarowanych długości (część/nagłówki
         * dłuższe niż całe PDU albo brak kolejnych części) — taki
         * retrieve-conf nie jest kompletny i nie wolno go zapisać jako
         * odebranego MMS (adres pobrania zostaje na liście oczekujących).
         */
        public boolean truncated = false;
        public final List<Part> parts = new ArrayList<>();

        /**
         * Moment wygaśnięcia adresu pobrania (ms epoki) liczony od
         * chwili odebrania notyfikacji; 0, gdy operator go nie podał.
         */
        public long expiryEpochMs(long receivedAtMs) {
            if (expiryAbsoluteSec > 0) return expiryAbsoluteSec * 1000L;
            if (expiryRelativeSec > 0) {
                return receivedAtMs + expiryRelativeSec * 1000L;
            }
            return 0;
        }

        /**
         * Wszyscy uczestnicy poza nadawcą (To + Cc, bez duplikatów
         * i bez adresu nadawcy) — podstawa „odpowiedz wszystkim”.
         * Uwaga: lista może zawierać własny numer użytkownika, bo
         * PDU nie mówi, który adresat to my; UI powinno odfiltrować
         * własny numer, jeśli go zna.
         */
        public List<String> allRecipients() {
            List<String> all = new ArrayList<>(toList);
            all.addAll(ccList);
            List<String> clean = cleanRecipients(all);
            clean.removeIf(a -> a.equalsIgnoreCase(from));
            return clean;
        }

        public String textBody() {
            StringBuilder sb = new StringBuilder();
            for (Part p : parts) {
                if (p.isText() && p.text != null && !p.text.trim().isEmpty()) {
                    if (sb.length() > 0) sb.append('\n');
                    sb.append(p.text.trim());
                }
            }
            return sb.toString();
        }
    }

    // ------------------------------------------------------------------
    // Budowa m-send-req
    // ------------------------------------------------------------------

    /**
     * Buduje PDU m-send-req z częścią SMIL, opcjonalnym tekstem i zdjęciem JPEG.
     * Adres odbiorcy zapisujemy w formie „numer/TYPE=PLMN”.
     */
    public static byte[] buildSendReq(String transactionId, String toAddress,
                                      String subject, String text,
                                      byte[] jpeg, boolean deliveryReport) {
        return buildSendReqMedia(transactionId, toAddress, subject, text,
                jpeg, "image/jpeg", "zdjecie.jpg", "<zdjecie>", deliveryReport);
    }

    /** Jak wyżej, ale z dowolną częścią multimedialną (zdjęcie albo audio). */
    public static byte[] buildSendReqMedia(String transactionId, String toAddress,
                                      String subject, String text,
                                      byte[] media, String mediaType,
                                      String mediaName, String mediaId,
                                      boolean deliveryReport) {
        List<String> to = new ArrayList<>();
        if (toAddress != null) to.add(toAddress);
        List<OutgoingPart> parts = new ArrayList<>();
        if (media != null) {
            parts.add(new OutgoingPart(mediaType, mediaName, media, mediaId));
        }
        return buildSendReqGroup(transactionId, to, null, subject, text,
                parts, deliveryReport);
    }

    /**
     * Buduje PDU m-send-req MMS grupowego: wielu adresatów To,
     * opcjonalnych Cc i wiele załączników (media i generyczne —
     * walidację typów robi wywołujący, AttachmentLogic). Część SMIL
     * pokazuje tekst i pierwsze medium (zdjęcie/wideo/audio);
     * pozostałe części jadą jako załączniki multipart/related.
     * Nazwy plików są sanityzowane i unikalne w obrębie wiadomości.
     *
     * Rzuca IllegalArgumentException przy braku adresatów albo
     * przekroczeniu MAX_GROUP_RECIPIENTS — wysyłka bez adresata
     * nie może po cichu pójść „donikąd”.
     */
    public static byte[] buildSendReqGroup(String transactionId,
                                           List<String> toAddresses,
                                           String subject, String text,
                                           List<OutgoingPart> attachments,
                                           boolean deliveryReport) {
        return buildSendReqGroup(transactionId, toAddresses, null, subject,
                text, attachments, deliveryReport);
    }

    /** Jak wyżej, z adresatami Cc (duplikaty względem To są usuwane). */
    public static byte[] buildSendReqGroup(String transactionId,
                                           List<String> toAddresses,
                                           List<String> ccAddresses,
                                           String subject, String text,
                                           List<OutgoingPart> attachments,
                                           boolean deliveryReport) {
        List<String> to = cleanRecipients(toAddresses);
        List<String> cc = cleanRecipients(ccAddresses);
        cc.removeIf(a -> {
            for (String t : to) {
                if (t.equalsIgnoreCase(a)) return true;
            }
            return false;
        });
        if (to.isEmpty()) {
            throw new IllegalArgumentException(
                    "MMS grupowy wymaga co najmniej jednego adresata.");
        }
        if (to.size() + cc.size() > MAX_GROUP_RECIPIENTS) {
            throw new IllegalArgumentException(
                    "Za dużo adresatów MMS (maks. " + MAX_GROUP_RECIPIENTS + ").");
        }

        // Części załączników: sanityzacja nazw, unikalność, content-id.
        List<Part> mediaParts = new ArrayList<>();
        List<String> usedNames = new ArrayList<>();
        usedNames.add("smil.xml");
        usedNames.add("tekst.txt");
        Part smilMedia = null;
        if (attachments != null) {
            int index = 0;
            for (OutgoingPart op : attachments) {
                if (op == null || op.data == null) continue;
                index++;
                Part part = new Part();
                part.contentType = AttachmentLogic.normalizeMime(op.contentType);
                if (part.contentType.isEmpty()) {
                    part.contentType = "application/octet-stream";
                }
                part.name = uniqueName(
                        AttachmentLogic.sanitizeFileName(op.name, part.contentType),
                        usedNames);
                part.contentId = op.contentId != null && !op.contentId.isEmpty()
                        ? op.contentId : "<czesc" + index + ">";
                part.data = op.data;
                mediaParts.add(part);
                if (smilMedia == null && (part.isImage() || part.isVideo()
                        || part.isAudio())) {
                    smilMedia = part;
                }
            }
        }
        boolean hasText = text != null && !text.trim().isEmpty();

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        // Message-Type: m-send-req
        out.write(0x80 | H_MESSAGE_TYPE);
        out.write(TYPE_SEND_REQ);
        // Transaction-ID
        out.write(0x80 | H_TRANSACTION_ID);
        writeTextString(out, transactionId);
        // MMS-Version 1.2
        out.write(0x80 | H_MMS_VERSION);
        out.write(0x92);
        // From: insert-address-token (numer wstawi operator)
        out.write(0x80 | H_FROM);
        out.write(1);        // długość wartości
        out.write(129);      // insert-address-token
        // To: osobny nagłówek na każdego adresata (forma MMS grupowego)
        for (String address : to) {
            out.write(0x80 | H_TO);
            writeEncodedString(out, addressWithType(address));
        }
        for (String address : cc) {
            out.write(0x80 | H_CC);
            writeEncodedString(out, addressWithType(address));
        }
        if (subject != null && !subject.trim().isEmpty()) {
            out.write(0x80 | H_SUBJECT);
            writeEncodedString(out, subject.trim());
        }
        // Date (sekundy)
        out.write(0x80 | H_DATE);
        writeLongInteger(out, System.currentTimeMillis() / 1000L);
        // Delivery-Report: Yes=128, No=129
        out.write(0x80 | H_DELIVERY_REPORT);
        out.write(deliveryReport ? 128 : 129);
        // Read-Reply: No
        out.write(0x80 | H_READ_REPLY);
        out.write(129);
        // Priority: Normal=129
        out.write(0x80 | H_PRIORITY);
        out.write(129);
        // Content-Type: multipart/related ze SMIL (forma ogólna z parametrami)
        out.write(0x80 | H_CONTENT_TYPE);
        writeMultipartRelatedContentType(out);
        // Treść: liczba części + części (SMIL, tekst, załączniki)
        List<Part> parts = new ArrayList<>();
        Part smil = new Part();
        smil.contentType = "application/smil";
        smil.name = "smil.xml";
        smil.contentId = "<smil>";
        smil.data = buildSmil(hasText, smilMedia)
                .getBytes(StandardCharsets.UTF_8);
        parts.add(smil);
        if (hasText) {
            Part t = new Part();
            t.contentType = "text/plain";
            t.name = "tekst.txt";
            t.contentId = "<tekst>";
            t.data = text.trim().getBytes(StandardCharsets.UTF_8);
            parts.add(t);
        }
        parts.addAll(mediaParts);
        writeUintvar(out, parts.size());
        for (Part part : parts) writePart(out, part);
        return out.toByteArray();
    }

    /** Unikalna nazwa części w obrębie wiadomości (dopisuje -2, -3…). */
    private static String uniqueName(String name, List<String> usedNames) {
        String candidate = name;
        int suffix = 2;
        while (containsIgnoreCase(usedNames, candidate)) {
            int dot = name.lastIndexOf('.');
            candidate = dot > 0
                    ? name.substring(0, dot) + "-" + suffix + name.substring(dot)
                    : name + "-" + suffix;
            suffix++;
        }
        usedNames.add(candidate);
        return candidate;
    }

    private static boolean containsIgnoreCase(List<String> list, String value) {
        for (String item : list) {
            if (item.equalsIgnoreCase(value)) return true;
        }
        return false;
    }

    /**
     * Buduje m-notifyresp-ind: odpowiedź na notyfikację MMS (status
     * np. STATUS_DEFERRED, gdy pobranie odkładamy, albo STATUS_RETRIEVED).
     * Bez niej część MMSC ponawia notyfikację do wygaśnięcia (duplikaty).
     * reportAllowed=false chroni prywatność: nadawca nie dostaje raportu
     * doręczenia za naszym pośrednictwem (jak read-reply = nie).
     */
    public static byte[] buildNotifyRespInd(String transactionId, int status,
                                            boolean reportAllowed) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0x80 | H_MESSAGE_TYPE);
        out.write(TYPE_NOTIFYRESP_IND);
        out.write(0x80 | H_TRANSACTION_ID);
        writeTextString(out, transactionId == null ? "" : transactionId);
        out.write(0x80 | H_MMS_VERSION);
        out.write(0x92);
        out.write(0x80 | H_STATUS);
        out.write(status >= STATUS_EXPIRED && status <= STATUS_UNREACHABLE
                ? status : STATUS_INDETERMINATE);
        out.write(0x80 | H_REPORT_ALLOWED);
        out.write(reportAllowed ? 128 : 129);
        return out.toByteArray();
    }

    /**
     * Buduje m-acknowledge-ind: potwierdzenie pobrania treści MMS
     * (po skutecznym zapisie wiadomości). Transaction-ID musi być ten
     * sam, co w m-notification-ind.
     */
    public static byte[] buildAcknowledgeInd(String transactionId,
                                             boolean reportAllowed) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0x80 | H_MESSAGE_TYPE);
        out.write(TYPE_ACKNOWLEDGE_IND);
        out.write(0x80 | H_TRANSACTION_ID);
        writeTextString(out, transactionId == null ? "" : transactionId);
        out.write(0x80 | H_MMS_VERSION);
        out.write(0x92);
        out.write(0x80 | H_REPORT_ALLOWED);
        out.write(reportAllowed ? 128 : 129);
        return out.toByteArray();
    }

    /**
     * Sprawdza kompletność i typ pobranego PDU przed zapisem do bazy.
     * Zwraca null, gdy PDU nadaje się do zapisu, albo czytelny powód
     * odrzucenia. Odrzucenie NIE kasuje adresu pobrania — MMS zostaje
     * na liście oczekujących do ponowienia (v0.14.1, integralność).
     */
    public static String validateRetrieveConf(Parsed parsed, int pduBytes) {
        if (parsed == null || pduBytes <= 0) {
            return "Pusta treść MMS od operatora.";
        }
        if (parsed.messageType != TYPE_RETRIEVE_CONF) {
            return "Operator zwrócił nieprawidłowy typ wiadomości MMS ("
                    + parsed.messageType + ") zamiast treści MMS.";
        }
        if (parsed.retrieveStatus >= 0 && parsed.retrieveStatus != 128) {
            // Retrieve-Status: 128 = Ok, wyższe = błędy MMSC.
            return "Operator odmówił pobrania MMS (status "
                    + parsed.retrieveStatus + ")"
                    + (parsed.retrieveText.isEmpty()
                            ? "." : ": " + parsed.retrieveText);
        }
        String ct = parsed.contentType == null ? "" : parsed.contentType;
        if (!isPlausibleMmsContentType(ct)) {
            return "Operator zwrócił nieprawidłową treść zamiast MMS ("
                    + (ct.isEmpty() ? "brak typu" : ct) + ").";
        }
        if (parsed.truncated) {
            return "Treść MMS jest niekompletna (ucięta podczas pobierania).";
        }
        boolean hasContent = false;
        for (Part p : parsed.parts) {
            if ("application/smil".equals(p.contentType)) continue;
            if (p.isText() && p.text != null && !p.text.trim().isEmpty()) {
                hasContent = true;
            } else if (p.data != null && p.data.length > 0) {
                hasContent = true;
            }
        }
        if (!hasContent) {
            return "Treść MMS jest pusta (brak części wiadomości).";
        }
        return null;
    }

    /** Typy treści dopuszczalne w m-retrieve-conf (nie strona błędu HTML). */
    static boolean isPlausibleMmsContentType(String contentType) {
        if (contentType == null) return false;
        String ct = contentType.trim().toLowerCase(Locale.ROOT);
        return ct.startsWith("multipart/")
                || ct.startsWith("application/vnd.wap.multipart")
                || ct.startsWith("image/")
                || ct.startsWith("video/")
                || ct.startsWith("audio/")
                || ct.equals("text/plain")
                // Jednoczęściowy MMS z załącznikiem generycznym.
                || AttachmentLogic.isAllowedGeneric(ct);
    }

    private static String buildSmil(boolean hasText, boolean hasMedia,
                                    boolean isAudio, boolean isVideo,
                                    String mediaName) {
        if (!hasMedia) return buildSmil(hasText, null);
        Part media = new Part();
        media.contentType = isAudio ? "audio/amr"
                : isVideo ? "video/mp4" : "image/jpeg";
        media.name = mediaName;
        return buildSmil(hasText, media);
    }

    /**
     * SMIL z tekstem i co najwyżej jednym medium (pierwszym
     * zdjęciem/wideo/audio). Załączniki generyczne i kolejne media
     * nie występują w SMIL — odbiorca pokazuje je jako załączniki.
     * Nazwa pliku jest escapowana jako atrybut XML.
     */
    private static String buildSmil(boolean hasText, Part media) {
        boolean hasMedia = media != null;
        boolean isAudio = hasMedia && media.isAudio();
        boolean isVideo = hasMedia && media.isVideo();
        String mediaName = hasMedia ? xmlEscapeAttribute(media.name) : "";
        StringBuilder sb = new StringBuilder();
        sb.append("<smil><head><layout>");
        sb.append("<root-layout width=\"320\" height=\"480\"/>");
        if (hasMedia && isVideo) sb.append("<region id=\"Video\" left=\"0\" top=\"0\" width=\"320\" height=\"320\" fit=\"meet\"/>");
        else if (hasMedia && !isAudio) sb.append("<region id=\"Image\" left=\"0\" top=\"0\" width=\"320\" height=\"320\" fit=\"meet\"/>");
        if (hasText) sb.append("<region id=\"Text\" left=\"0\" top=\"320\" width=\"320\" height=\"160\" fit=\"scroll\"/>");
        sb.append("</layout></head><body><par dur=\"30000ms\">");
        if (hasMedia && isAudio) {
            sb.append("<audio src=\"").append(mediaName).append("\"/>");
        } else if (hasMedia && isVideo) {
            sb.append("<video src=\"").append(mediaName).append("\" region=\"Video\"/>");
        } else if (hasMedia) {
            sb.append("<img src=\"").append(mediaName).append("\" region=\"Image\"/>");
        }
        if (hasText) sb.append("<text src=\"tekst.txt\" region=\"Text\"/>");
        sb.append("</par></body></smil>");
        return sb.toString();
    }

    private static String xmlEscapeAttribute(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
    }

    /**
     * Content-Type w formie ogólnej: długość, typ jako tekst, parametry
     * type="application/smil" (parametr 0x83) i start="<smil>" (parametr 0x8A —
     * w WSP parametry powyżej 0x7F zapisuje się jako token z bitem 0x80;
     * „start” ma kod 0x0A w tabeli parametrów MMS).
     */
    private static void writeMultipartRelatedContentType(ByteArrayOutputStream out) {
        ByteArrayOutputStream v = new ByteArrayOutputStream();
        writeTextString(v, "application/vnd.wap.multipart.related");
        v.write(0x80 | 0x03); // parametr Type
        writeTextString(v, "application/smil");
        v.write(0x80 | 0x0A); // parametr Start
        writeTextString(v, "<smil>");
        byte[] bytes = v.toByteArray();
        writeValueLength(out, bytes.length);
        out.write(bytes, 0, bytes.length);
    }

    private static void writePart(ByteArrayOutputStream out, Part p) {
        ByteArrayOutputStream headers = new ByteArrayOutputStream();
        // Content-Type części: forma ogólna z charsetem dla tekstu,
        // krótki kod (short-integer) dla znanych typów, inaczej tekst.
        if ("text/plain".equals(p.contentType)) {
            ByteArrayOutputStream v = new ByteArrayOutputStream();
            v.write(0x80 | 0x03);              // text/plain
            v.write(0x80 | 0x01);              // parametr Charset
            v.write(0x80 | CHARSET_UTF8);      // utf-8 (106 < 128)
            byte[] b = v.toByteArray();
            writeValueLength(headers, b.length);
            headers.write(b, 0, b.length);
        } else if ("image/jpeg".equals(p.contentType)) {
            headers.write(0x80 | 0x1E);        // image/jpeg (kod WSP 0x1E)
        } else {
            // audio/amr, video/mp4 i inne typy bez krótkiego kodu WSP zapisujemy
            // jako text-string — forma dozwolona przez WSP i rozumiana
            // przez MMSC oraz inne aplikacje Wiadomości.
            writeTextString(headers, p.contentType);
        }
        // Content-Location (0x8E) i Content-ID (0xC0) w nagłówkach części (WSP).
        if (p.name != null && !p.name.isEmpty()) {
            headers.write(0x8E);
            writeTextString(headers, p.name);
        }
        if (p.contentId != null && !p.contentId.isEmpty()) {
            headers.write(0xC0);
            writeTextString(headers, p.contentId);
        }
        byte[] h = headers.toByteArray();
        byte[] data = p.data == null ? new byte[0] : p.data;
        writeUintvar(out, h.length);
        writeUintvar(out, data.length);
        out.write(h, 0, h.length);
        out.write(data, 0, data.length);
    }

    private static String addressWithType(String address) {
        String a = address == null ? "" : address.trim();
        if (a.contains("/TYPE=") || a.contains("@")) return a;
        return a + "/TYPE=PLMN";
    }

    /** Usuwa sufiks /TYPE=PLMN z adresu odebranego w PDU. */
    public static String stripAddressType(String address) {
        if (address == null) return "";
        int i = address.indexOf("/TYPE=");
        return (i >= 0 ? address.substring(0, i) : address).trim();
    }

    // ------------------------------------------------------------------
    // Parsowanie PDU (notification-ind / retrieve-conf / send-conf)
    // ------------------------------------------------------------------

    /**
     * Parsuje PDU. Dla dowolnych bajtów (uszkodzony/spreparowany nagłówek
     * z sieci) zwraca to, co udało się odczytać — nie rzuca wyjątku:
     * długości są clampowane do rzeczywistego rozmiaru PDU, a ewentualny
     * nieoczekiwany błąd kończy parsowanie zamiast ubijać proces.
     */
    public static Parsed parse(byte[] pdu) {
        Parsed r = new Parsed();
        if (pdu == null || pdu.length == 0) return r;
        try {
            parseInto(pdu, r);
        } catch (RuntimeException e) {
            // Spreparowane PDU nie może wywalić odbiorcy MMS (audyt A1).
            // Zwracamy częściowy wynik; wywołujący i tak ma try/catch.
        }
        return r;
    }

    private static void parseInto(byte[] pdu, Parsed r) {
        Reader rd = new Reader(pdu);
        boolean bodyStarted = false;
        while (rd.hasMore() && !bodyStarted) {
            int field = rd.readByte();
            if (field < 0x80) {
                // Nieznany format — przerywamy, zwracamy to, co udało się odczytać.
                break;
            }
            int code = field & 0x7F;
            switch (code) {
                case H_MESSAGE_TYPE:
                    r.messageType = rd.readByte();
                    break;
                case H_TRANSACTION_ID:
                    r.transactionId = rd.readTextString();
                    break;
                case H_MMS_VERSION:
                    rd.readByte();
                    break;
                case H_FROM: {
                    int len = rd.readValueLength(); // clampowana, >= 0
                    int end = rd.clampEnd(rd.pos, len);
                    int token = rd.pos < end ? rd.readByte() : 0;
                    if (token == 128 && rd.pos < end) { // address-present
                        r.from = stripAddressType(rd.readEncodedString(end));
                    }
                    rd.pos = end; // nigdy wstecz ani poza PDU
                    break;
                }
                case H_TO: {
                    // MMS grupowy: każdy adresat to osobny nagłówek To.
                    String addr = stripAddressType(
                            rd.readEncodedString(pdu.length));
                    if (!addr.isEmpty()) {
                        r.toList.add(addr);
                        if (r.to.isEmpty()) r.to = addr;
                    }
                    break;
                }
                case H_CC: {
                    String addr = stripAddressType(
                            rd.readEncodedString(pdu.length));
                    if (!addr.isEmpty()) r.ccList.add(addr);
                    break;
                }
                case H_BCC: {
                    String addr = stripAddressType(
                            rd.readEncodedString(pdu.length));
                    if (!addr.isEmpty()) r.bccList.add(addr);
                    break;
                }
                case H_SUBJECT:
                    r.subject = rd.readEncodedString(pdu.length);
                    break;
                case H_DATE:
                    r.dateSec = rd.readLongInteger();
                    break;
                case H_MESSAGE_ID:
                    r.messageId = rd.readTextString();
                    break;
                case H_CONTENT_LOCATION:
                    r.contentLocation = rd.readTextString();
                    break;
                case H_MESSAGE_SIZE:
                    r.messageSize = rd.readLongInteger();
                    break;
                case H_EXPIRY: {
                    // Expiry-value = długość + token (128 = data
                    // bezwzględna, 129 = sekundy względne) + long-integer.
                    int len = rd.readValueLength();
                    int end = rd.clampEnd(rd.pos, len);
                    int token = rd.pos < end ? rd.readByte() : 0;
                    long value = rd.pos < end ? rd.readLongInteger() : 0;
                    if (token == 128 && value > 0) {
                        r.expiryAbsoluteSec = value;
                    } else if (token == 129 && value > 0) {
                        r.expiryRelativeSec = value;
                    }
                    rd.pos = end;
                    break;
                }
                case H_STATUS:
                    r.status = rd.readByte();
                    break;
                case H_READ_STATUS:
                    r.readStatus = rd.readByte();
                    break;
                case H_REPORT_ALLOWED:
                    r.reportAllowed = rd.readByte();
                    break;
                case H_DELIVERY_REPORT:
                case H_READ_REPLY:
                case H_PRIORITY:
                case H_SENDER_VISIBILITY:
                    rd.readByte();
                    break;
                case H_MESSAGE_CLASS: {
                    int b = rd.peekByte();
                    if (b >= 128 && b <= 131) rd.readByte();
                    else rd.readTextString();
                    break;
                }
                case H_RESPONSE_STATUS:
                    r.responseStatus = rd.readByte();
                    break;
                case H_RESPONSE_TEXT:
                    r.responseText = rd.readEncodedString(pdu.length);
                    break;
                case H_RETRIEVE_STATUS:
                    r.retrieveStatus = rd.readByte();
                    break;
                case H_RETRIEVE_TEXT:
                    r.retrieveText = rd.readEncodedString(pdu.length);
                    break;
                case H_CONTENT_TYPE: {
                    r.contentType = rd.readContentType();
                    // Po Content-Type zaczyna się treść (multipart).
                    parseBody(rd, r);
                    bodyStarted = true;
                    break;
                }
                default:
                    // Nieznane pole nagłówka: próbujemy pominąć wartość
                    // (short-integer / forma z długością / text-string),
                    // zamiast porzucać całe PDU — operatorzy dokładają
                    // pola spoza podstawowej listy.
                    if (!rd.skipUnknownValue()) return;
                    break;
            }
        }
    }

    private static void parseBody(Reader rd, Parsed r) {
        if (!rd.hasMore()) {
            // Nagłówki zapowiadają treść, a bajtów brak = ucięte PDU.
            r.truncated = true;
            return;
        }
        String ct = r.contentType == null ? "" : r.contentType;
        boolean multipart = ct.startsWith("multipart/")
                || ct.startsWith("application/vnd.wap.multipart");
        if (!multipart) {
            // Jednokzęściowy retrieve-conf (sam tekst/zdjęcie bez
            // multipart): reszta PDU to dane jednej części.
            Part p = new Part();
            p.contentType = AttachmentLogic.normalizeMime(ct);
            if (p.contentType.isEmpty()) p.contentType = ct;
            p.charsetMib = rd.lastCharsetMib;
            p.charsetName = rd.lastCharsetName;
            p.name = p.isText() ? "tekst.txt" : "zalacznik";
            int start = rd.clampPos(rd.pos);
            p.data = new byte[Math.max(0, rd.data.length - start)];
            System.arraycopy(rd.data, start, p.data, 0, p.data.length);
            if (!p.isImage() && !p.isAudio() && !p.isVideo()) {
                String sniffed = sniffMediaType(p.data, p.name);
                if (sniffed == null) {
                    // Załącznik generyczny oznaczony jako octet-stream
                    // albo bez typu: PDF/ZIP/vCard po sygnaturze,
                    // reszta po rozszerzeniu nazwy.
                    sniffed = AttachmentLogic.sniffGenericType(p.data, p.name);
                }
                if (sniffed != null) p.contentType = sniffed;
            }
            if (p.isText() || p.contentType.startsWith("text/")) {
                p.text = decodeCharset(p.charsetMib, p.charsetName,
                        p.data, 0, p.data.length);
            }
            r.parts.add(p);
            rd.pos = rd.data.length;
            return;
        }
        long count = rd.readUintvar();
        if (count < 0 || count > 64) {
            r.truncated = true;
            return;
        }
        if (count == 0) r.truncated = true;
        for (int i = 0; i < count; i++) {
            if (!rd.hasMore()) {
                r.truncated = true; // deklarowano więcej części, niż jest
                break;
            }
            long headersLen = rd.readUintvar();
            long dataLen = rd.readUintvar();
            int headersStart = rd.clampPos(rd.pos);
            // Deklarowane długości dłuższe niż reszta PDU = ucięta treść
            // (clamp poniżej chroni przed wyjątkiem, flaga przed zapisem
            // niekompletnej wiadomości jako odebranej).
            if (headersLen > (long) rd.data.length - headersStart
                    || dataLen > (long) rd.data.length
                            - Math.min((long) rd.data.length,
                                    headersStart + Math.max(0L, headersLen))) {
                r.truncated = true;
            }
            // Długości deklarowane mogą być ogromne/ujemne po przepełnieniu
            // — końce clampujemy do [start, data.length] bez przepełnienia int.
            int headersEnd = rd.clampEnd(headersStart, headersLen);
            Part p = new Part();
            if (rd.pos < headersEnd) {
                p.contentType = AttachmentLogic.normalizeMime(
                        rd.readContentType(headersEnd));
                p.charsetMib = rd.lastCharsetMib;
                p.charsetName = rd.lastCharsetName;
            }
            // Pozostałe nagłówki części (Content-Location 0x8E, Content-ID 0xC0 itd.)
            while (rd.pos < headersEnd) {
                int hf = rd.readByte();
                if (hf == 0x8E) {          // Content-Location
                    p.name = rd.readTextString(headersEnd);
                } else if (hf == 0xC0) {   // Content-ID
                    p.contentId = rd.readTextString(headersEnd);
                } else if (hf == 0x85 || hf == 0xAD) {
                    // 0xAD = Content-Disposition (WSP), 0x85 spotykane
                    // w praktyce: pomijamy wartość w granicach nagłówków.
                    int len = rd.readValueLength();
                    rd.pos = rd.clampEnd(rd.pos,
                            Math.min((long) len, (long) headersEnd - rd.pos));
                } else {
                    break;
                }
            }
            rd.pos = headersEnd;
            int dataStart = rd.pos;
            int dataEnd = rd.clampEnd(dataStart, dataLen);
            p.data = new byte[Math.max(0, dataEnd - dataStart)];
            System.arraycopy(rd.data, dataStart, p.data, 0, p.data.length);
            // Operator czasem oznacza zdjęcie/wideo jako octet-stream —
            // rozpoznajemy format po sygnaturze pliku i nazwie części,
            // by załącznik nie zginął w UI.
            if (!p.isImage() && !p.isAudio() && !p.isVideo()) {
                String sniffed = sniffMediaType(p.data, p.name);
                if (sniffed == null) {
                    // Załącznik generyczny oznaczony jako octet-stream
                    // albo bez typu: PDF/ZIP/vCard po sygnaturze,
                    // reszta po rozszerzeniu nazwy.
                    sniffed = AttachmentLogic.sniffGenericType(p.data, p.name);
                }
                if (sniffed != null) p.contentType = sniffed;
            }
            if (p.isText() || (p.contentType != null
                    && p.contentType.startsWith("text/"))) {
                // Tekst dekodujemy charsetem z parametrów content-type
                // części (ISO-8859-2, windows-1250, UTF-16…), nie zawsze
                // UTF-8; brak/nieznany charset → UTF-8 (audyt A4).
                p.text = decodeCharset(p.charsetMib, p.charsetName,
                        p.data, 0, p.data.length);
            }
            if (p.name == null || p.name.isEmpty()) {
                p.name = p.contentId == null ? "" : p.contentId.replace("<", "").replace(">", "");
            }
            r.parts.add(p);
            rd.pos = dataEnd;
        }
    }

    // ------------------------------------------------------------------
    // Kodowanie wartości WSP
    // ------------------------------------------------------------------

    static void writeUintvar(ByteArrayOutputStream out, long value) {
        if (value < 0) value = 0;
        // uintvar: 7 bitów na bajt, bit 0x80 = kontynuacja
        int groups = 1;
        long v = value;
        while (v >= 0x80) { v >>= 7; groups++; }
        for (int i = groups - 1; i >= 0; i--) {
            int b = (int) ((value >> (7 * i)) & 0x7F);
            if (i > 0) b |= 0x80;
            out.write(b);
        }
    }

    private static void writeValueLength(ByteArrayOutputStream out, int length) {
        if (length < 31) {
            out.write(length);
        } else {
            out.write(31);
            writeUintvar(out, length);
        }
    }

    private static void writeTextString(ByteArrayOutputStream out, String s) {
        byte[] b = (s == null ? "" : s).getBytes(StandardCharsets.UTF_8);
        // Tekst zaczynający się od bajtu >= 0x80 wymaga cytowania (127).
        if (b.length > 0 && (b[0] & 0xFF) >= 0x80) out.write(127);
        out.write(b, 0, b.length);
        out.write(0);
    }

    /** Encoded-string: czysty ASCII jako text-string, inaczej długość + charset UTF-8 + tekst. */
    private static void writeEncodedString(ByteArrayOutputStream out, String s) {
        String value = s == null ? "" : s;
        boolean ascii = true;
        for (int i = 0; i < value.length(); i++) {
            if (value.charAt(i) > 127) { ascii = false; break; }
        }
        if (ascii) {
            writeTextString(out, value);
        } else {
            byte[] b = value.getBytes(StandardCharsets.UTF_8);
            writeValueLength(out, b.length + 2);
            out.write(0x80 | CHARSET_UTF8);
            out.write(b, 0, b.length);
            out.write(0);
        }
    }

    private static void writeLongInteger(ByteArrayOutputStream out, long value) {
        int bytes = 1;
        long v = value;
        while (v > 0xFF) { v >>= 8; bytes++; }
        out.write(bytes);
        for (int i = bytes - 1; i >= 0; i--) {
            out.write((int) ((value >> (8 * i)) & 0xFF));
        }
    }

    // ------------------------------------------------------------------
    // Czytnik bajtów
    // ------------------------------------------------------------------

    /**
     * Czytnik bajtów odporny na spreparowane nagłówki (audyt A1).
     * Niezmiennik: pos zawsze w [0, data.length]; każda długość z PDU
     * jest clampowana do pozostałych bajtów, więc żaden odczyt ani
     * alokacja nie wychodzi poza rzeczywisty rozmiar PDU.
     */
    static final class Reader {
        final byte[] data;
        int pos;
        /** Charset z parametrów ostatnio czytanego content-type. */
        int lastCharsetMib = -1;
        String lastCharsetName = "";

        Reader(byte[] data) { this.data = data == null ? new byte[0] : data; }

        int clampPos(int p) {
            return Math.max(0, Math.min(p, data.length));
        }

        /** Koniec zakresu start+len clampowany do [start, data.length]. */
        int clampEnd(int start, long len) {
            int s = clampPos(start);
            if (len <= 0) return s;
            long remaining = (long) data.length - s;
            return s + (int) Math.min(len, remaining);
        }

        boolean hasMore() {
            pos = clampPos(pos);
            return pos < data.length;
        }

        int readByte() {
            pos = clampPos(pos);
            return pos < data.length ? data[pos++] & 0xFF : 0;
        }

        int peekByte() {
            pos = clampPos(pos);
            return pos < data.length ? data[pos] & 0xFF : 0;
        }

        void skip(long n) {
            pos = clampEnd(pos, n);
        }

        /** Pomija wartość nieznanego pola nagłówka MMS. */
        boolean skipUnknownValue() {
            if (!hasMore()) return false;
            int b = peekByte();
            if (b >= 0x80) { readByte(); return true; }       // short-integer
            if (b > 0 && b <= 31) {                            // forma z długością
                int len = readValueLength();
                skip(len);
                return true;
            }
            readTextString();                                  // text-string
            return true;
        }

        long readUintvar() {
            long result = 0;
            int b;
            int guard = 0;
            do {
                if (!hasMore()) break;
                b = readByte();
                result = (result << 7) | (b & 0x7F);
            } while ((b & 0x80) != 0 && ++guard < 5);
            // Wynik może przekraczać 2^31 — wywołujący clampują go
            // do rozmiaru PDU (clampEnd/readValueLength), nigdy nie
            // rzutują wprost na int ani nie alokują wg tej wartości.
            return result;
        }

        /**
         * Value-length WSP: bajt < 31 albo 31 + uintvar. Zwraca długość
         * clampowaną do liczby bajtów pozostałych w PDU — spreparowana
         * wartość >= 2^31 nie staje się ujemna ani nie cofa pos.
         */
        int readValueLength() {
            if (!hasMore()) return 0;
            int b = readByte();
            long len = b < 31 ? b : readUintvar();
            long remaining = (long) data.length - clampPos(pos);
            if (len < 0) return 0;
            return (int) Math.min(len, remaining);
        }

        long readLongInteger() {
            if (!hasMore()) return 0;
            int len = readByte();
            long result = 0;
            for (int i = 0; i < len && hasMore(); i++) {
                int b = readByte();
                // Akumulujemy tylko pierwsze 8 bajtów; resztę pomijamy,
                // żeby spreparowana długość nie przepełniała wyniku.
                if (i < 8) result = (result << 8) | b;
            }
            return result;
        }

        String readTextString() {
            return readTextString(data.length);
        }

        /** Text-string do bajtu 0 albo do limit (limit clampowany). */
        String readTextString(int limit) {
            int end = clampPos(limit);
            pos = clampPos(pos);
            if (pos >= end) {
                pos = end;
                return "";
            }
            if (peekByte() == 127) readByte(); // znacznik cytowania
            int start = Math.min(pos, end);
            while (pos < end && data[pos] != 0) pos++;
            String s = decodeCharset(CHARSET_UTF8, "", data, start, pos - start);
            if (pos < end && data[pos] == 0) pos++; // bajt zerowy
            pos = clampPos(pos);
            return s;
        }

        /**
         * Integer-value WSP w granicach end: short-integer (0x80|wartość)
         * albo long-integer (liczba bajtów + bajty big-endian).
         * Zwraca wartość albo -1, gdy forma jest nieprawidłowa/pusta.
         * Przy nieprawidłowej formie pos nie jest przesuwany poza end.
         */
        int readIntegerValue(int end) {
            int limit = clampPos(end);
            pos = clampPos(pos);
            if (pos >= limit) return -1;
            int b = peekByte();
            if (b >= 0x80) {
                readByte();
                return b & 0x7F;
            }
            if (b >= 1 && b <= 4) {
                readByte();
                long value = 0;
                int n = Math.min(b, limit - pos);
                for (int i = 0; i < n; i++) {
                    value = (value << 8) | readByte();
                }
                // Brakujące bajty (ucięte PDU) — wartość częściowa jest
                // bezużyteczna jako charset, zgłaszamy brak.
                if (n < b) return -1;
                return value > Integer.MAX_VALUE ? -1 : (int) value;
            }
            return -1;
        }

        /**
         * Encoded-string-value: text-string albo forma z długością
         * i charsetem (Integer-value MIBenum). Tekst dekodujemy tym
         * charsetem (temat/nadawca w ISO-8859-2, windows-1250, UTF-16…),
         * nie zawsze UTF-8 (audyt A4). Całość w granicach limit.
         * Rozróżniamy po pierwszym bajcie: 1..31 oznacza długość formy
         * z charsetem (adresy/tematy nie zaczynają się od znaków
         * sterujących).
         */
        String readEncodedString(int limit) {
            int endLimit = clampPos(limit);
            pos = clampPos(pos);
            if (pos >= endLimit) {
                pos = endLimit;
                return "";
            }
            int b = peekByte();
            if (b > 0 && b <= 31) {
                int len = readValueLength();
                int end = Math.min(endLimit, clampEnd(pos, len));
                if (end < pos) end = pos;
                int mib = -1;
                String charsetName = "";
                int first = pos < end ? peekByte() : 0;
                if (first >= 0x80 || (first >= 1 && first <= 4)) {
                    mib = readIntegerValue(end);
                } else if (first > 4) {
                    // Brak charsetu (niezgodny nadawca): cała wartość
                    // to tekst — nie zjadamy pierwszego znaku.
                    mib = -1;
                } else if (pos < end) {
                    readByte(); // charsetByte 0 = brak charsetu
                }
                int start = Math.min(pos, end);
                int textEnd = end;
                // Terminator NUL: 1 bajt, dla UTF-16 2 bajty, UTF-32 4.
                int nul = nulTerminatorBytes(mib, charsetName);
                if (textEnd - start >= nul) {
                    boolean allZero = true;
                    for (int i = 1; i <= nul; i++) {
                        if (data[textEnd - i] != 0) { allZero = false; break; }
                    }
                    if (allZero) textEnd -= nul;
                }
                String s = decodeCharset(mib, charsetName, data,
                        start, Math.max(0, textEnd - start));
                pos = end;
                return s;
            }
            return readTextString(endLimit);
        }

        String readContentType() {
            return readContentType(data.length);
        }

        /**
         * Content-Type: short-integer (znany typ), text-string (typ jako
         * tekst) albo forma ogólna z długością i parametrami. Z parametrów
         * wyciągamy charset (parametr 0x01: MIBenum albo nazwa), resztę
         * pomijamy w granicach limit. Wynikowy charset jest w polach
         * lastCharsetMib/lastCharsetName.
         */
        String readContentType(int limit) {
            lastCharsetMib = -1;
            lastCharsetName = "";
            int endLimit = clampPos(limit);
            pos = clampPos(pos);
            if (pos >= endLimit) {
                pos = endLimit;
                return "";
            }
            int b = peekByte();
            if (b >= 0x80) {
                readByte();
                return wellKnownContentType(b & 0x7F);
            }
            if (b > 0 && b <= 31) {
                int len = readValueLength();
                int end = Math.min(endLimit, clampEnd(pos, len));
                if (end < pos) end = pos;
                String type;
                int first = pos < end ? peekByte() : 0;
                if (first >= 0x80) {
                    readByte();
                    type = wellKnownContentType(first & 0x7F);
                } else if (pos < end) {
                    type = readTextString(end);
                } else {
                    type = "";
                }
                type = normalizeContentType(type);
                readContentTypeParams(end);
                pos = end; // pomijamy nieobsłużone parametry
                return type;
            }
            return normalizeContentType(readTextString(endLimit));
        }

        /** Parametry content-type do end; interesuje nas tylko charset. */
        private void readContentTypeParams(int end) {
            int guard = 0;
            while (pos < end && guard++ < 64) {
                int before = pos;
                int param = peekByte();
                if (param < 0x80) {
                    // Parametr jako text-string (forma niestandardowa):
                    // np. "charset" + wartość; inaczej pomijamy token.
                    String name = readTextString(end);
                    if ("charset".equalsIgnoreCase(name.trim()) && pos < end) {
                        readCharsetParamValue(end);
                    } else {
                        skipParamValue(end);
                    }
                } else {
                    readByte();
                    int code = param & 0x7F;
                    if (code == 0x01) {          // Charset
                        readCharsetParamValue(end);
                    } else {
                        skipParamValue(end);
                    }
                }
                if (pos <= before) {
                    // Brak postępu (spreparowane bajty) — przerywamy,
                    // wywołujący ustawi pos na end.
                    break;
                }
                pos = Math.min(pos, end);
            }
        }

        /** Wartość parametru charset: MIBenum (integer) albo nazwa (tekst). */
        private void readCharsetParamValue(int end) {
            if (pos >= end) return;
            int b = peekByte();
            if (b >= 0x80 || (b >= 1 && b <= 4)) {
                int mib = readIntegerValue(end);
                if (mib >= 0) {
                    lastCharsetMib = mib;
                    lastCharsetName = "";
                }
            } else {
                String name = readTextString(end).trim();
                if (!name.isEmpty()) {
                    lastCharsetName = name;
                    lastCharsetMib = -1;
                }
            }
        }

        /** Pomija wartość parametru content-type w granicach end. */
        private void skipParamValue(int end) {
            if (pos >= end) return;
            int b = peekByte();
            if (b >= 0x80) {                     // short-integer
                readByte();
            } else if (b > 0 && b <= 31) {       // forma z długością
                int len = readValueLength();
                pos = Math.min(end, clampEnd(pos, len));
            } else {                             // text-string
                readTextString(end);
            }
            pos = Math.min(clampPos(pos), end);
        }

        /**
         * Normalizuje typ treści: małe litery, bez parametrów po ';'
         * (charset z zapisu "text/plain; charset=iso-8859-2" trafia
         * do lastCharsetName).
         */
        private String normalizeContentType(String type) {
            if (type == null) return "";
            String t = type.trim();
            int semi = t.indexOf(';');
            if (semi >= 0) {
                String params = t.substring(semi + 1);
                t = t.substring(0, semi).trim();
                for (String part : params.split(";")) {
                    String p = part.trim();
                    int eq = p.indexOf('=');
                    if (eq > 0 && "charset".equalsIgnoreCase(
                            p.substring(0, eq).trim())) {
                        String value = p.substring(eq + 1).trim()
                                .replace("\"", "").replace("'", "");
                        if (!value.isEmpty()) {
                            lastCharsetName = value;
                            lastCharsetMib = -1;
                        }
                    }
                }
            }
            return t.toLowerCase(Locale.ROOT);
        }
    }

    /** Rozpoznaje format zdjęcia po pierwszych bajtach (JPEG/PNG/GIF/WebP). */
    static String sniffImageType(byte[] d) {
        if (d == null || d.length < 4) return null;
        if ((d[0] & 0xFF) == 0xFF && (d[1] & 0xFF) == 0xD8) return "image/jpeg";
        if ((d[0] & 0xFF) == 0x89 && d[1] == 'P' && d[2] == 'N' && d[3] == 'G') return "image/png";
        if (AnimatedImages.isGif(d)) return "image/gif";
        if (AnimatedImages.isWebp(d)) return "image/webp";
        return null;
    }

    /** Rozpoznaje format dźwięku po sygnaturze (AMR, M4A, MP3, AAC, OGG). */
    static String sniffAudioType(byte[] d) {
        if (d == null || d.length < 6) return null;
        String head = new String(d, 0, Math.min(d.length, 12),
                StandardCharsets.US_ASCII);
        if (head.startsWith("#!AMR")) return "audio/amr";
        if (head.startsWith("OggS")) return "audio/ogg";
        if (head.startsWith("ID3")) return "audio/mpeg";
        // Kontener ISO-BMFF (ftyp): tylko brandy audio to audio/mp4 —
        // isom/avc1/mp42 itd. to wideo (patrz sniffVideoType), inaczej
        // wideo MP4 byłoby rozpoznawane jako nagranie głosowe.
        String brand = ftypBrand(d);
        if (brand != null && (brand.startsWith("M4A") || brand.startsWith("M4B")
                || brand.startsWith("M4P"))) {
            return "audio/mp4";
        }
        int b0 = d[0] & 0xFF, b1 = d[1] & 0xFF;
        if (b0 == 0xFF && (b1 & 0xF6) == 0xF0) return "audio/aac"; // ADTS
        if (b0 == 0xFF && (b1 & 0xE0) == 0xE0) return "audio/mpeg"; // ramka MP3
        return null;
    }

    /** Brand kontenera ISO-BMFF (bajty 8-11 po „ftyp”), albo null. */
    static String ftypBrand(byte[] d) {
        if (d == null || d.length < 12) return null;
        String head = new String(d, 0, 12, StandardCharsets.US_ASCII);
        if (!head.substring(4, 8).equals("ftyp")) return null;
        return head.substring(8, 12);
    }

    /**
     * Rozpoznaje format wideo po sygnaturze: MP4/3GP/MOV (ftyp),
     * MPEG (kod startu), WebM/Matroska (EBML), AVI (RIFF).
     */
    static String sniffVideoType(byte[] d) {
        if (d == null || d.length < 4) return null;
        String brand = ftypBrand(d);
        if (brand != null) {
            if (brand.startsWith("3gp") || brand.startsWith("3g2")) {
                return "video/3gpp";
            }
            if (brand.startsWith("qt")) return "video/quicktime";
            if (brand.startsWith("M4A") || brand.startsWith("M4B")
                    || brand.startsWith("M4P")) {
                return null; // sam dźwięk, nie wideo
            }
            // isom, iso2, avc1, mp41, mp42, M4V, dash i inne brandy wideo.
            return "video/mp4";
        }
        int b0 = d[0] & 0xFF, b1 = d[1] & 0xFF, b2 = d[2] & 0xFF, b3 = d[3] & 0xFF;
        if (b0 == 0x00 && b1 == 0x00 && b2 == 0x01 && b3 == 0xB3) {
            return "video/mpeg";
        }
        if (b0 == 0x1A && b1 == 0x45 && b2 == 0xDF && b3 == 0xA3) {
            return "video/webm"; // EBML: WebM/Matroska
        }
        if (d.length >= 12) {
            String head = new String(d, 0, 12, StandardCharsets.US_ASCII);
            if (head.startsWith("RIFF") && head.substring(8, 12).equals("AVI ")) {
                return "video/avi";
            }
        }
        return null;
    }

    /** Typ mediów po sygnaturze i (awaryjnie) rozszerzeniu nazwy pliku. */
    static String sniffMediaType(byte[] d, String name) {
        String type = sniffImageType(d);
        if (type == null) type = sniffVideoType(d);
        if (type == null) type = sniffAudioType(d);
        if (type != null) return type;
        if (name == null) return null;
        String n = name.toLowerCase(java.util.Locale.ROOT);
        if (n.endsWith(".mp4") || n.endsWith(".m4v")) return "video/mp4";
        if (n.endsWith(".3gp") || n.endsWith(".3gpp")) return "video/3gpp";
        if (n.endsWith(".mov")) return "video/quicktime";
        if (n.endsWith(".webm")) return "video/webm";
        if (n.endsWith(".mpg") || n.endsWith(".mpeg")) return "video/mpeg";
        if (n.endsWith(".avi")) return "video/avi";
        if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".gif")) return "image/gif";
        if (n.endsWith(".webp")) return "image/webp";
        if (n.endsWith(".amr")) return "audio/amr";
        if (n.endsWith(".m4a")) return "audio/mp4";
        if (n.endsWith(".mp3")) return "audio/mpeg";
        if (n.endsWith(".ogg")) return "audio/ogg";
        return null;
    }

    /** Znane typy treści WSP (wybrane, potrzebne przy MMS). */
    static String wellKnownContentType(int code) {
        switch (code) {
            case 0x03: return "text/plain";
            case 0x0C: return "multipart/mixed";
            case 0x0F: return "multipart/alternative";
            case 0x1C: return "image/*";
            case 0x1D: return "image/gif";
            case 0x1E: return "image/jpeg";
            case 0x1F: return "image/tiff";
            case 0x20: return "image/png";
            case 0x21: return "image/vnd.wap.wbmp";
            case 0x23: return "application/vnd.wap.multipart.mixed";
            case 0x26: return "application/vnd.wap.multipart.alternative";
            case 0x33: return "application/vnd.wap.multipart.related";
            case 0x3E: return "application/vnd.wap.mms-message";
            default: return "application/octet-stream";
        }
    }
}
