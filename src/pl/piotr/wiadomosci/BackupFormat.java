package pl.piotr.wiadomosci;

import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Format pliku kopii zapasowej i wpisów kosza — czysta logika bez Androida,
 * testowalna na JVM (własny zapis/odczyt JSON, bez org.json).
 *
 * Wersja formatu 2: SMS + MMS (tekst i części binarne w base64).
 * Wersja 1 (stary eksport i plik przywrócenia rozmowy): tylko lista "sms"
 * z polami address/body/date/type/read — nadal wczytywana.
 * Wersja 3 to kopia zaszyfrowana hasłem (BackupCrypto); jej treść po
 * odszyfrowaniu jest zwykłym JSON-em formatu 2, więc readBackup celowo
 * odrzuca wersję 3 — najpierw trzeba ją odszyfrować.
 *
 * Odczyt ma twarde limity (audyt S4/S5): głębokość i liczba węzłów JSON,
 * liczba rekordów i części, rozmiary pól i części binarnych oraz
 * walidację typów/skrzynek/dat i allowlistę MIME części MMS. Naruszenie
 * limitu przy imporcie kopii kończy się IllegalArgumentException
 * z czytelnym komunikatem, zanim cokolwiek trafi do bazy.
 */
public final class BackupFormat {
    private BackupFormat() {}

    public static final int FORMAT_VERSION = 2;

    // Limity odczytu (import kopii i wpisy kosza).
    public static final int MAX_JSON_DEPTH = 32;
    public static final int MAX_JSON_NODES = 2_500_000;
    public static final int MAX_RECORDS = 200_000;       // SMS + MMS razem
    public static final int MAX_PARTS_PER_MMS = 20;
    public static final int MAX_PART_BYTES = 10 * 1024 * 1024;
    public static final long MAX_TOTAL_PART_BYTES = 64L * 1024 * 1024;
    static final int MAX_STRING_CHARS = 20_000_000;      // m.in. base64 części
    static final int MAX_ADDRESS_CHARS = 1024;
    static final int MAX_BODY_CHARS = 100_000;
    static final int MAX_SUBJECT_CHARS = 1000;
    static final int MAX_NAME_CHARS = 255;
    /** Górna granica daty wiadomości (2100-01-01) — odrzuca śmieciowe daty. */
    static final long MAX_DATE_MS = 4102444800000L;

    // ------------------------------------------------------------------
    // Model
    // ------------------------------------------------------------------

    public static final class SmsMsg {
        public String address = "";
        public String body = "";
        public long date;      // ms
        public int type = 1;   // Telephony.Sms.MESSAGE_TYPE_*: 1 inbox, 2 sent, ...
        public int read = 1;

        public boolean outgoing() { return type == 2 || type == 4 || type == 6; }
    }

    public static final class Part {
        public String contentType = "application/octet-stream";
        public String name = "";
        public String text;    // dla części tekstowych
        public byte[] data;    // dla części binarnych (zdjęcie, audio, wideo, ...)

        public boolean isText() {
            return text != null && (contentType == null
                    || contentType.startsWith("text/"));
        }

        public boolean isVideo() {
            return contentType != null && contentType.startsWith("video/");
        }
    }

    public static final class MmsMsg {
        public String address = ""; // druga strona rozmowy (może być lista po przecinku)
        public long date;           // ms
        public int box = 1;         // Telephony.Mms.MESSAGE_BOX_*: 1 inbox, 2 sent, 4 outbox
        public int read = 1;
        public String subject = "";
        public final List<Part> parts = new ArrayList<>();

        public boolean outgoing() { return box == 2 || box == 4 || box == 5; }

        /** Tekst MMS-a (części tekstowe połączone), bez tematu. */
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

    /** Cała kopia: listy SMS i MMS. */
    public static final class Backup {
        public long exportedAt;
        public final List<SmsMsg> sms = new ArrayList<>();
        public final List<MmsMsg> mms = new ArrayList<>();
        public int total() { return sms.size() + mms.size(); }
    }

    /** Wpis kosza: usunięta rozmowa albo pojedyncza wiadomość. */
    public static final class TrashEntry {
        public String id = "";
        public long deletedAt;
        public String kind = "wiadomosc"; // "rozmowa" albo "wiadomosc"
        public String title = "";
        public String address = "";
        public final List<SmsMsg> sms = new ArrayList<>();
        public final List<MmsMsg> mms = new ArrayList<>();
        public int total() { return sms.size() + mms.size(); }

        /** Krótki podgląd treści (pierwsza wiadomość z tekstem). */
        public String preview() {
            for (SmsMsg s : sms) {
                if (s.body != null && !s.body.trim().isEmpty()) return s.body.trim();
            }
            for (MmsMsg m : mms) {
                String t = m.textBody();
                if (!t.isEmpty()) return t;
                if (m.subject != null && !m.subject.trim().isEmpty()) {
                    return m.subject.trim();
                }
                for (Part p : m.parts) {
                    if (p.contentType != null && p.contentType.startsWith("image/")) {
                        return "📷 Zdjęcie MMS";
                    }
                    if (p.contentType != null && p.contentType.startsWith("audio/")) {
                        return "🎤 Wiadomość głosowa";
                    }
                    if (p.isVideo()) {
                        return "🎬 Wideo MMS";
                    }
                }
            }
            return total() > 0 ? "(wiadomość MMS)" : "";
        }
    }

    // ------------------------------------------------------------------
    // Logika kosza i rotacji kopii (czysta, testowalna)
    // ------------------------------------------------------------------

    /** Okresy przechowywania kosza w dniach; 0 = nigdy nie czyść. */
    public static final int[] TRASH_DAYS_OPTIONS = {7, 30, 90, 0};

    /** Czy wpis kosza wygasł. days <= 0 oznacza brak wygasania. */
    public static boolean isExpired(long deletedAt, long now, int days) {
        if (days <= 0) return false;
        return now - deletedAt >= days * 24L * 60L * 60L * 1000L;
    }

    /**
     * Rotacja kopii: z posortowanych rosnąco nazw plików kopii zwraca te
     * najstarsze, które należy usunąć, żeby zostało co najwyżej keep.
     */
    /**
     * Porównanie nazw kopii po dacie osadzonej w nazwie
     * (…-kopia-yyyyMMdd-HHmmss-SSS.json), nie po prefiksie: od
     * v0.30.0 prefiks zmienił się z „wiadomosci-piotra-” na
     * „wiadomosci-cewskiego-”, a leksykograficznie nowy prefiks
     * sortuje się PRZED starym — rotacja po samej nazwie kasowałaby
     * najnowsze kopie zamiast najstarszych. Nazwy bez daty idą na
     * początek (najstarsze), remis rozstrzyga pełna nazwa.
     */
    public static int compareBackupNames(String a, String b) {
        int byDate = backupDateKey(a).compareTo(backupDateKey(b));
        if (byDate != 0) return byDate;
        String sa = a == null ? "" : a;
        String sb = b == null ? "" : b;
        return sa.compareTo(sb);
    }

    /** Klucz daty z nazwy kopii: fragment od „-kopia-” bez rozszerzenia. */
    static String backupDateKey(String name) {
        if (name == null) return "";
        int i = name.indexOf("-kopia-");
        if (i < 0) return "";
        String tail = name.substring(i + "-kopia-".length());
        if (tail.endsWith(".json")) {
            tail = tail.substring(0, tail.length() - ".json".length());
        }
        return tail;
    }

    public static List<String> filesToRotate(List<String> sortedNames, int keep) {
        List<String> out = new ArrayList<>();
        if (sortedNames == null || keep < 0) return out;
        int excess = sortedNames.size() - keep;
        for (int i = 0; i < excess; i++) out.add(sortedNames.get(i));
        return out;
    }

    /** Czy kopia jest już należna (termin minął albo nigdy jej nie było). */
    public static boolean backupDue(long lastBackupAt, long now, long intervalMs) {
        if (intervalMs <= 0) return false;
        if (lastBackupAt <= 0) return true;
        return now - lastBackupAt >= intervalMs;
    }

    // ------------------------------------------------------------------
    // Zapis JSON
    // ------------------------------------------------------------------

    public static String writeBackup(Backup b) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\n");
        field(sb, "aplikacja", "Wiadomości", true);
        numField(sb, "wersja_formatu", FORMAT_VERSION, true);
        numField(sb, "wyeksportowano", b.exportedAt, true);
        sb.append("  \"sms\": [");
        writeSmsList(sb, b.sms);
        sb.append("],\n");
        sb.append("  \"mms\": [");
        writeMmsList(sb, b.mms);
        sb.append("]\n}\n");
        return sb.toString();
    }

    public static String writeTrashEntry(TrashEntry e) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\n");
        field(sb, "kosz_id", e.id, true);
        numField(sb, "usunieto", e.deletedAt, true);
        field(sb, "rodzaj", e.kind, true);
        field(sb, "tytul", e.title, true);
        field(sb, "adres", e.address, true);
        sb.append("  \"sms\": [");
        writeSmsList(sb, e.sms);
        sb.append("],\n");
        sb.append("  \"mms\": [");
        writeMmsList(sb, e.mms);
        sb.append("]\n}\n");
        return sb.toString();
    }

    private static void writeSmsList(StringBuilder sb, List<SmsMsg> list) {
        for (int i = 0; i < list.size(); i++) {
            SmsMsg s = list.get(i);
            if (i > 0) sb.append(',');
            sb.append("\n    {");
            field(sb, "address", s.address, true);
            field(sb, "body", s.body, true);
            numField(sb, "date", s.date, true);
            numField(sb, "type", s.type, true);
            numField(sb, "read", s.read, false);
            sb.append('}');
        }
        if (!list.isEmpty()) sb.append("\n  ");
    }

    private static void writeMmsList(StringBuilder sb, List<MmsMsg> list) {
        for (int i = 0; i < list.size(); i++) {
            MmsMsg m = list.get(i);
            if (i > 0) sb.append(',');
            sb.append("\n    {");
            field(sb, "address", m.address, true);
            numField(sb, "date", m.date, true);
            numField(sb, "box", m.box, true);
            numField(sb, "read", m.read, true);
            field(sb, "subject", m.subject, true);
            sb.append("\"parts\": [");
            for (int j = 0; j < m.parts.size(); j++) {
                Part p = m.parts.get(j);
                if (j > 0) sb.append(',');
                sb.append("\n      {");
                field(sb, "ct", p.contentType, true);
                field(sb, "name", p.name, true);
                if (p.isText()) {
                    field(sb, "text", p.text, false);
                } else {
                    String b64 = p.data == null ? ""
                            : Base64.getEncoder().encodeToString(p.data);
                    field(sb, "data_base64", b64, false);
                }
                sb.append('}');
            }
            if (!m.parts.isEmpty()) sb.append("\n    ");
            sb.append("]}");
        }
        if (!list.isEmpty()) sb.append("\n  ");
    }

    private static void field(StringBuilder sb, String key, String value, boolean comma) {
        sb.append('"').append(key).append("\": ");
        writeString(sb, value == null ? "" : value);
        if (comma) sb.append(", ");
    }

    private static void numField(StringBuilder sb, String key, long value, boolean comma) {
        sb.append('"').append(key).append("\": ").append(value);
        if (comma) sb.append(", ");
    }

    private static void writeString(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            switch (ch) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                case '\b': sb.append("\\b"); break;
                case '\f': sb.append("\\f"); break;
                default:
                    if (ch < 0x20) {
                        sb.append(String.format("\\u%04x", (int) ch));
                    } else {
                        sb.append(ch);
                    }
            }
        }
        sb.append('"');
    }

    // ------------------------------------------------------------------
    // Odczyt JSON (format 1 i 2) z limitami i walidacją (S4/S5)
    // ------------------------------------------------------------------

    /** Liczniki limitów wspólne dla jednej operacji odczytu. */
    private static final class Limits {
        int records;
        long partBytes;
        void addRecord() {
            if (++records > MAX_RECORDS) {
                throw new IllegalArgumentException(
                        "plik kopii zawiera za dużo wiadomości (ponad "
                                + MAX_RECORDS + ")");
            }
        }
        void addPartBytes(int n) {
            partBytes += n;
            if (partBytes > MAX_TOTAL_PART_BYTES) {
                throw new IllegalArgumentException(
                        "załączniki w pliku kopii są za duże (razem ponad "
                                + (MAX_TOTAL_PART_BYTES / (1024 * 1024)) + " MB)");
            }
        }
    }

    /**
     * Wczytuje kopię (format 1: samo SMS, format 2: SMS+MMS) ze ścisłą
     * walidacją importu. Zaszyfrowana kopia v3 jest tu odrzucana —
     * najpierw odszyfruj ją przez BackupCrypto.
     */
    public static Backup readBackup(String json) {
        Map<String, Object> root = asObject(new JsonParser(json).parse());
        Backup b = new Backup();
        if (root == null) return b;
        Object version = root.get("wersja_formatu");
        if (version != null) {
            long v = asLong(version, -1);
            if (v == 3) {
                throw new IllegalArgumentException(
                        "kopia jest zaszyfrowana hasłem — najpierw ją odszyfruj");
            }
            if (v < 1 || v > FORMAT_VERSION) {
                throw new IllegalArgumentException(
                        "nieobsługiwana wersja formatu kopii: " + v
                                + " (ta wersja aplikacji czyta format 1 i 2"
                                + " oraz zaszyfrowany format 3)");
            }
        }
        b.exportedAt = asLong(root.get("wyeksportowano"), 0);
        Limits limits = new Limits();
        readSmsList(root.get("sms"), b.sms, limits, true);
        readMmsList(root.get("mms"), b.mms, limits, true);
        return b;
    }

    /** Wczytuje wpis kosza; null, gdy plik jest uszkodzony. */
    public static TrashEntry readTrashEntry(String json) {
        Map<String, Object> root = asObject(new JsonParser(json).parse());
        if (root == null) return null;
        TrashEntry e = new TrashEntry();
        e.id = limitText(asString(root.get("kosz_id"), ""), MAX_NAME_CHARS);
        e.deletedAt = asLong(root.get("usunieto"), 0);
        e.kind = limitText(asString(root.get("rodzaj"), "wiadomosc"), 32);
        e.title = limitText(asString(root.get("tytul"), ""), MAX_SUBJECT_CHARS);
        e.address = limitText(asString(root.get("adres"), ""), MAX_ADDRESS_CHARS);
        // Kosz zapisuje sama aplikacja (może zawierać np. SMS typu
        // „nieudany”), więc walidacja typów jest łagodniejsza niż przy
        // imporcie cudzej kopii; limity rozmiarów obowiązują tak samo.
        Limits limits = new Limits();
        readSmsList(root.get("sms"), e.sms, limits, false);
        readMmsList(root.get("mms"), e.mms, limits, false);
        return e;
    }

    private static void readSmsList(Object value, List<SmsMsg> out,
                                    Limits limits, boolean strict) {
        List<Object> arr = asArray(value);
        if (arr == null) return;
        for (Object item : arr) {
            Map<String, Object> o = asObject(item);
            if (o == null) continue;
            limits.addRecord();
            SmsMsg s = new SmsMsg();
            s.address = checkedText(o.get("address"), MAX_ADDRESS_CHARS,
                    "adres SMS", strict);
            s.body = checkedText(o.get("body"), MAX_BODY_CHARS,
                    "treść SMS", strict);
            s.date = checkedDate(asLong(o.get("date"), 0), strict);
            s.type = (int) asLong(o.get("type"), 1);
            // 1 inbox, 2 sent, 3 draft, 4 outbox, 5 failed, 6 queued.
            if (s.type < 1 || s.type > 6) {
                if (strict) {
                    throw new IllegalArgumentException(
                            "nieprawidłowy typ SMS w kopii: " + s.type);
                }
                s.type = 1;
            }
            s.read = asLong(o.get("read"), 1) == 0 ? 0 : 1;
            out.add(s);
        }
    }

    private static void readMmsList(Object value, List<MmsMsg> out,
                                    Limits limits, boolean strict) {
        List<Object> arr = asArray(value);
        if (arr == null) return;
        for (Object item : arr) {
            Map<String, Object> o = asObject(item);
            if (o == null) continue;
            limits.addRecord();
            MmsMsg m = new MmsMsg();
            m.address = checkedText(o.get("address"), MAX_ADDRESS_CHARS,
                    "adres MMS", strict);
            m.date = checkedDate(asLong(o.get("date"), 0), strict);
            m.box = (int) asLong(o.get("box"), 1);
            // 1 inbox, 2 sent, 3 draft, 4 outbox, 5 failed.
            if (m.box < 1 || m.box > 5) {
                if (strict) {
                    throw new IllegalArgumentException(
                            "nieprawidłowa skrzynka MMS w kopii: " + m.box);
                }
                m.box = 1;
            }
            m.read = asLong(o.get("read"), 1) == 0 ? 0 : 1;
            m.subject = checkedText(o.get("subject"), MAX_SUBJECT_CHARS,
                    "temat MMS", strict);
            List<Object> parts = asArray(o.get("parts"));
            if (parts != null) {
                if (parts.size() > MAX_PARTS_PER_MMS) {
                    throw new IllegalArgumentException(
                            "MMS w kopii ma za dużo części (ponad "
                                    + MAX_PARTS_PER_MMS + ")");
                }
                for (Object po : parts) {
                    Map<String, Object> pm = asObject(po);
                    if (pm == null) continue;
                    Part p = readPart(pm, limits, strict);
                    if (p != null) m.parts.add(p);
                }
            }
            out.add(m);
        }
    }

    /** Jedna część MMS po walidacji; null = część odrzucona (MIME spoza listy). */
    private static Part readPart(Map<String, Object> pm, Limits limits,
                                 boolean strict) {
        Part p = new Part();
        String ct = asString(pm.get("ct"), "application/octet-stream");
        p.name = sanitizePartName(asString(pm.get("name"), ""));
        if (pm.containsKey("text")) {
            p.text = checkedText(pm.get("text"), MAX_BODY_CHARS,
                    "tekst MMS", strict);
            // Tekst wstawiamy wyłącznie jako text/plain — nigdy np.
            // text/html z cudzej kopii (S5).
            p.contentType = "text/plain";
            return p;
        }
        String b64 = asString(pm.get("data_base64"), "");
        // Limit przed dekodowaniem: base64 jest o 1/3 większe od danych.
        if (b64.length() > (MAX_PART_BYTES / 3 + 2) * 4) {
            throw new IllegalArgumentException(
                    "załącznik MMS w kopii jest za duży (ponad "
                            + (MAX_PART_BYTES / (1024 * 1024)) + " MB)");
        }
        try {
            p.data = b64.isEmpty() ? new byte[0]
                    : Base64.getDecoder().decode(b64);
        } catch (IllegalArgumentException e) {
            if (strict) {
                throw new IllegalArgumentException(
                        "uszkodzony załącznik MMS w kopii (błędne base64)");
            }
            p.data = new byte[0];
        }
        if (p.data.length > MAX_PART_BYTES) {
            throw new IllegalArgumentException(
                    "załącznik MMS w kopii jest za duży (ponad "
                            + (MAX_PART_BYTES / (1024 * 1024)) + " MB)");
        }
        limits.addPartBytes(p.data.length);
        p.contentType = sanitizeMime(ct, p.data);
        if (p.contentType == null) return null; // MIME spoza allowlisty
        return p;
    }

    private static String checkedText(Object v, int maxChars, String what,
                                      boolean strict) {
        String s = asString(v, "");
        if (s.length() > maxChars) {
            if (strict) {
                throw new IllegalArgumentException(
                        "za długie pole w kopii: " + what
                                + " (ponad " + maxChars + " znaków)");
            }
            return s.substring(0, maxChars);
        }
        return s;
    }

    private static String limitText(String s, int maxChars) {
        return s.length() <= maxChars ? s : s.substring(0, maxChars);
    }

    private static long checkedDate(long date, boolean strict) {
        if (date < 0 || date > MAX_DATE_MS) {
            if (strict) {
                throw new IllegalArgumentException(
                        "nieprawidłowa data wiadomości w kopii");
            }
            return 0;
        }
        return date;
    }

    /**
     * Allowlista MIME części MMS przy imporcie (S5): text/plain,
     * image/*, audio/*, video/* oraz application/octet-stream po
     * rozpoznaniu sygnatury. Inny deklarowany typ (np. pakiet APK,
     * text/html) jest zastępowany typem z sygnatury, a gdy sygnatury
     * nie da się rozpoznać, część jest odrzucana (null).
     */
    public static String sanitizeMime(String contentType, byte[] data) {
        String ct = contentType == null ? "" : contentType.trim()
                .toLowerCase(java.util.Locale.ROOT);
        int semi = ct.indexOf(';');
        if (semi >= 0) ct = ct.substring(0, semi).trim();
        if (ct.equals("text/plain") || ct.startsWith("image/")
                || ct.startsWith("audio/") || ct.startsWith("video/")) {
            return ct.length() <= 128 ? ct : null;
        }
        String sniffed = sniffMediaType(data);
        if (sniffed != null) return sniffed;
        if (ct.equals("application/octet-stream") || ct.isEmpty()) {
            return "application/octet-stream";
        }
        return null;
    }

    /** Rozpoznaje typ mediów po sygnaturze bajtów albo null. */
    public static String sniffMediaType(byte[] d) {
        if (d == null || d.length < 4) return null;
        if ((d[0] & 0xff) == 0xff && (d[1] & 0xff) == 0xd8) return "image/jpeg";
        if ((d[0] & 0xff) == 0x89 && d[1] == 'P' && d[2] == 'N' && d[3] == 'G') {
            return "image/png";
        }
        if (d[0] == 'G' && d[1] == 'I' && d[2] == 'F' && d[3] == '8') {
            return "image/gif";
        }
        if (d.length >= 12 && d[0] == 'R' && d[1] == 'I' && d[2] == 'F'
                && d[3] == 'F' && d[8] == 'W' && d[9] == 'E'
                && d[10] == 'B' && d[11] == 'P') return "image/webp";
        if (d.length >= 12 && d[0] == 'R' && d[1] == 'I' && d[2] == 'F'
                && d[3] == 'F' && d[8] == 'W' && d[9] == 'A'
                && d[10] == 'V' && d[11] == 'E') return "audio/wav";
        if (d.length >= 12 && d[4] == 'f' && d[5] == 't' && d[6] == 'y'
                && d[7] == 'p') {
            String brand = new String(d, 8, 4,
                    java.nio.charset.StandardCharsets.US_ASCII);
            if (brand.startsWith("3gp") || brand.startsWith("3g2")) {
                return "video/3gpp";
            }
            if (brand.startsWith("M4A") || brand.startsWith("mp4a")) {
                return "audio/mp4";
            }
            return "video/mp4";
        }
        if (d[0] == '#' && d[1] == '!' && d[2] == 'A' && d[3] == 'M') {
            return "audio/amr";
        }
        if (d[0] == 'I' && d[1] == 'D' && d[2] == '3') return "audio/mpeg";
        if ((d[0] & 0xff) == 0xff && (d[1] & 0xe0) == 0xe0) return "audio/mpeg";
        if (d[0] == 'O' && d[1] == 'g' && d[2] == 'g' && d[3] == 'S') {
            return "audio/ogg";
        }
        if (d.length >= 4 && (d[0] & 0xff) == 0x1a && (d[1] & 0xff) == 0x45
                && (d[2] & 0xff) == 0xdf && (d[3] & 0xff) == 0xa3) {
            return "video/webm";
        }
        return null;
    }

    /** Nazwa części MMS: sama nazwa pliku, bez ścieżek i znaków sterujących. */
    public static String sanitizePartName(String name) {
        if (name == null) return "";
        String n = name.replace('\\', '/');
        int slash = n.lastIndexOf('/');
        if (slash >= 0) n = n.substring(slash + 1);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n.length() && sb.length() < 100; i++) {
            char c = n.charAt(i);
            if (c >= 0x20 && c != 0x7f) sb.append(c);
        }
        String out = sb.toString().trim();
        return out.equals(".") || out.equals("..") ? "" : out;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asObject(Object v) {
        return v instanceof Map ? (Map<String, Object>) v : null;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> asArray(Object v) {
        return v instanceof List ? (List<Object>) v : null;
    }

    private static String asString(Object v, String def) {
        return v instanceof String ? (String) v : def;
    }

    private static long asLong(Object v, long def) {
        if (v instanceof Boolean) return (Boolean) v ? 1 : 0;
        if (v instanceof Number) return ((Number) v).longValue();
        if (v instanceof String) {
            try { return Long.parseLong(((String) v).trim()); }
            catch (NumberFormatException e) { return def; }
        }
        return def;
    }

    /**
     * Minimalny parser JSON: obiekty, tablice, teksty, liczby,
     * true/false/null. Limity głębokości/węzłów/długości tekstu chronią
     * przed złośliwym plikiem (rekurencja bez limitu kończyła się
     * StackOverflowError — audyt S4).
     */
    static final class JsonParser {
        private final String s;
        private int pos;
        private int nodes;

        JsonParser(String s) { this.s = s == null ? "" : s; }

        Object parse() {
            skipWs();
            Object v = value(0);
            skipWs();
            return v;
        }

        private void countNode() {
            if (++nodes > MAX_JSON_NODES) {
                throw new IllegalArgumentException(
                        "plik kopii jest za duży lub uszkodzony"
                                + " (za dużo elementów JSON)");
            }
        }

        private void skipWs() {
            while (pos < s.length()) {
                char c = s.charAt(pos);
                if (c == ' ' || c == '\n' || c == '\r' || c == '\t') pos++;
                else break;
            }
        }

        private Object value(int depth) {
            if (depth > MAX_JSON_DEPTH) {
                throw new IllegalArgumentException(
                        "plik kopii jest uszkodzony"
                                + " (za głębokie zagnieżdżenie JSON)");
            }
            countNode();
            if (pos >= s.length()) return null;
            char c = s.charAt(pos);
            switch (c) {
                case '{': return object(depth);
                case '[': return array(depth);
                case '"': return string();
                case 't': expect("true"); return Boolean.TRUE;
                case 'f': expect("false"); return Boolean.FALSE;
                case 'n': expect("null"); return null;
                default: return number();
            }
        }

        private void expect(String word) {
            if (s.regionMatches(pos, word, 0, word.length())) pos += word.length();
            else throw new IllegalArgumentException("Nieprawidłowy JSON na pozycji " + pos);
        }

        private Map<String, Object> object(int depth) {
            Map<String, Object> map = new LinkedHashMap<>();
            pos++; // {
            skipWs();
            if (pos < s.length() && s.charAt(pos) == '}') { pos++; return map; }
            while (pos < s.length()) {
                skipWs();
                String key = string();
                skipWs();
                if (pos < s.length() && s.charAt(pos) == ':') pos++;
                skipWs();
                countNode();
                map.put(key, value(depth + 1));
                skipWs();
                if (pos < s.length() && s.charAt(pos) == ',') { pos++; continue; }
                if (pos < s.length() && s.charAt(pos) == '}') { pos++; break; }
                break;
            }
            return map;
        }

        private List<Object> array(int depth) {
            List<Object> list = new ArrayList<>();
            pos++; // [
            skipWs();
            if (pos < s.length() && s.charAt(pos) == ']') { pos++; return list; }
            while (pos < s.length()) {
                skipWs();
                list.add(value(depth + 1));
                skipWs();
                if (pos < s.length() && s.charAt(pos) == ',') { pos++; continue; }
                if (pos < s.length() && s.charAt(pos) == ']') { pos++; break; }
                break;
            }
            return list;
        }

        private String string() {
            if (pos >= s.length() || s.charAt(pos) != '"') {
                throw new IllegalArgumentException("Oczekiwano tekstu na pozycji " + pos);
            }
            pos++;
            StringBuilder sb = new StringBuilder();
            while (pos < s.length()) {
                if (sb.length() > MAX_STRING_CHARS) {
                    throw new IllegalArgumentException(
                            "plik kopii zawiera za długie pole tekstowe");
                }
                char c = s.charAt(pos++);
                if (c == '"') break;
                if (c == '\\' && pos < s.length()) {
                    char e = s.charAt(pos++);
                    switch (e) {
                        case '"': sb.append('"'); break;
                        case '\\': sb.append('\\'); break;
                        case '/': sb.append('/'); break;
                        case 'n': sb.append('\n'); break;
                        case 'r': sb.append('\r'); break;
                        case 't': sb.append('\t'); break;
                        case 'b': sb.append('\b'); break;
                        case 'f': sb.append('\f'); break;
                        case 'u':
                            if (pos + 4 <= s.length()) {
                                sb.append((char) Integer.parseInt(
                                        s.substring(pos, pos + 4), 16));
                                pos += 4;
                            }
                            break;
                        default: sb.append(e);
                    }
                } else {
                    sb.append(c);
                }
            }
            return sb.toString();
        }

        private Number number() {
            int start = pos;
            while (pos < s.length()) {
                char c = s.charAt(pos);
                if ((c >= '0' && c <= '9') || c == '-' || c == '+'
                        || c == '.' || c == 'e' || c == 'E') pos++;
                else break;
            }
            if (start == pos) {
                throw new IllegalArgumentException("Nieprawidłowy JSON na pozycji " + pos);
            }
            String n = s.substring(start, pos);
            try {
                return Long.parseLong(n);
            } catch (NumberFormatException e) {
                return Double.parseDouble(n);
            }
        }
    }
}
