package pl.piotr.wiadomosci;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Załączniki generyczne MMS (vCard, PDF, TXT, CSV, ZIP) — czysta
 * logika bez Androida, testowalna na JVM
 * (tests/AttachmentLogicTest.java).
 *
 * Bezpieczna lista typów do WYSYŁKI jest świadomie krótka: kontakt
 * vCard, dokument PDF, plik tekstowy, CSV i archiwum ZIP, obok
 * dotychczasowych mediów (zdjęcie/wideo/audio). Pliki wykonywalne,
 * HTML, APK, skrypty i application/octet-stream nie przechodzą —
 * MMS i tak przycina je większość operatorów, a w rozmowie wyglądałyby
 * jak podejrzany załącznik. ODBIÓR jest łagodniejszy: część generyczna
 * od nadawcy zapisujemy w providerze niezależnie od listy wysyłkowej
 * (nie gubimy cudzej wiadomości), a typ rozpoznajemy po nagłówku
 * części, sygnaturze pliku i rozszerzeniu nazwy — UI decyduje, co
 * wolno otworzyć.
 *
 * Rozmiar: plik generyczny nie daje się skompresować jak zdjęcie,
 * więc limit to budżet załącznika wybranej jakości MMS
 * (MmsQuality.mediaBudgetBytes); końcową bramką i tak jest rozmiar
 * całego PDU z limitem operatora (SimLogic.checkPduSize).
 */
public final class AttachmentLogic {
    private AttachmentLogic() {}

    // Klasy załącznika do UI (ikona/etykieta/otwieranie).
    public static final int KIND_UNKNOWN = 0;
    public static final int KIND_IMAGE = 1;
    public static final int KIND_AUDIO = 2;
    public static final int KIND_VIDEO = 3;
    public static final int KIND_TEXT = 4;    // text/plain jako załącznik
    public static final int KIND_VCARD = 5;
    public static final int KIND_PDF = 6;
    public static final int KIND_ZIP = 7;
    public static final int KIND_CSV = 8;
    public static final int KIND_GENERIC = 9; // inny plik (tylko odbiór)

    /** Maksymalna długość nazwy pliku załącznika (z rozszerzeniem). */
    public static final int MAX_FILE_NAME_LENGTH = 64;

    /**
     * Normalizuje typ MIME: małe litery, bez parametrów po ';',
     * aliasy na kanoniczne formy (text/vcard → text/x-vcard itd.).
     * null/pusty/niekształtny (bez '/') daje "".
     */
    public static String normalizeMime(String mime) {
        if (mime == null) return "";
        String m = mime.trim().toLowerCase(Locale.ROOT);
        int semi = m.indexOf(';');
        if (semi >= 0) m = m.substring(0, semi).trim();
        if (!m.contains("/")) return "";
        switch (m) {
            case "text/vcard":
            case "text/x-v-card":
            case "text/directory":
                return "text/x-vcard";
            case "application/x-pdf":
                return "application/pdf";
            case "application/x-zip-compressed":
            case "application/x-zip":
            case "multipart/x-zip":
                return "application/zip";
            case "text/comma-separated-values":
            case "application/csv":
                return "text/csv";
            case "image/jpg":
                return "image/jpeg";
            default:
                return m;
        }
    }

    /** Czy typ wolno wysłać jako załącznik generyczny (bezpieczna lista). */
    public static boolean isAllowedGeneric(String mime) {
        switch (normalizeMime(mime)) {
            case "text/x-vcard":
            case "application/pdf":
            case "text/plain":
            case "text/csv":
            case "application/zip":
                return true;
            default:
                return false;
        }
    }

    /**
     * Czy typ wolno wysłać jako część MMS w ogóle: media obsługiwane
     * dotąd (zdjęcie/wideo/audio w formatach MMS) albo załącznik
     * generyczny z bezpiecznej listy. Używane przy MMS grupowym
     * z wieloma załącznikami.
     */
    public static boolean isAllowedSendType(String mime) {
        if (isAllowedGeneric(mime)) return true;
        switch (normalizeMime(mime)) {
            case "image/jpeg":
            case "image/png":
            case "image/gif":
            case "image/webp":
            case "video/mp4":
            case "video/3gpp":
            case "audio/amr":
            case "audio/mpeg":
            case "audio/mp4":
            case "audio/ogg":
            case "audio/aac":
                return true;
            default:
                return false;
        }
    }

    /** Czy typ jest załącznikiem generycznym (nie media, nie SMIL). */
    public static boolean isGeneric(String mime) {
        String m = normalizeMime(mime);
        if (m.isEmpty() || "application/smil".equals(m)) return false;
        return !m.startsWith("image/") && !m.startsWith("video/")
                && !m.startsWith("audio/");
    }

    /** Klasa załącznika po typie i (awaryjnie) nazwie pliku. */
    public static int classify(String mime, String fileName) {
        String m = normalizeMime(mime);
        if (m.isEmpty() || "application/octet-stream".equals(m)) {
            String byName = mimeForFileName(fileName);
            if (!byName.isEmpty()) m = byName;
        }
        if (m.startsWith("image/")) return KIND_IMAGE;
        if (m.startsWith("video/")) return KIND_VIDEO;
        if (m.startsWith("audio/")) return KIND_AUDIO;
        switch (m) {
            case "text/plain": return KIND_TEXT;
            case "text/x-vcard": return KIND_VCARD;
            case "application/pdf": return KIND_PDF;
            case "application/zip": return KIND_ZIP;
            case "text/csv": return KIND_CSV;
            case "":
            case "application/smil":
                return KIND_UNKNOWN;
            default:
                return KIND_GENERIC;
        }
    }

    /** Krótka polska etykieta załącznika do UI. */
    public static String displayLabel(String mime, String fileName) {
        switch (classify(mime, fileName)) {
            case KIND_IMAGE: return "Zdjęcie";
            case KIND_AUDIO: return "Nagranie dźwiękowe";
            case KIND_VIDEO: return "Wideo";
            case KIND_TEXT: return "Plik tekstowy";
            case KIND_VCARD: return "Kontakt (vCard)";
            case KIND_PDF: return "Dokument PDF";
            case KIND_ZIP: return "Archiwum ZIP";
            case KIND_CSV: return "Plik CSV";
            case KIND_GENERIC: return "Załącznik";
            default: return "Załącznik";
        }
    }

    /** Kanoniczne rozszerzenie (bez kropki) dla typu albo "". */
    public static String extensionForMime(String mime) {
        switch (normalizeMime(mime)) {
            case "text/x-vcard": return "vcf";
            case "application/pdf": return "pdf";
            case "text/plain": return "txt";
            case "text/csv": return "csv";
            case "application/zip": return "zip";
            case "image/jpeg": return "jpg";
            case "image/png": return "png";
            case "image/gif": return "gif";
            case "image/webp": return "webp";
            case "video/mp4": return "mp4";
            case "video/3gpp": return "3gp";
            case "audio/amr": return "amr";
            case "audio/mpeg": return "mp3";
            case "audio/mp4": return "m4a";
            case "audio/ogg": return "ogg";
            case "audio/aac": return "aac";
            default: return "";
        }
    }

    /** Typ MIME po rozszerzeniu nazwy (tylko znane typy) albo "". */
    public static String mimeForFileName(String fileName) {
        String ext = extensionOf(fileName);
        switch (ext) {
            case "vcf":
            case "vcard":
                return "text/x-vcard";
            case "pdf": return "application/pdf";
            case "txt": return "text/plain";
            case "csv": return "text/csv";
            case "zip": return "application/zip";
            case "jpg":
            case "jpeg":
                return "image/jpeg";
            case "png": return "image/png";
            case "gif": return "image/gif";
            case "webp": return "image/webp";
            case "mp4":
            case "m4v":
                return "video/mp4";
            case "3gp":
            case "3gpp":
                return "video/3gpp";
            case "amr": return "audio/amr";
            case "mp3": return "audio/mpeg";
            case "m4a": return "audio/mp4";
            case "ogg": return "audio/ogg";
            case "aac": return "audio/aac";
            default: return "";
        }
    }

    /** Rozszerzenie nazwy małymi literami, bez kropki ("" = brak). */
    public static String extensionOf(String fileName) {
        if (fileName == null) return "";
        String name = fileName.trim();
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (slash >= 0) name = name.substring(slash + 1);
        int dot = name.lastIndexOf('.');
        if (dot <= 0 || dot == name.length() - 1) return "";
        return name.substring(dot + 1).trim().toLowerCase(Locale.ROOT);
    }

    /** Czy rozszerzenie pasuje do typu (aliasy jpg/jpeg, vcf/vcard itd.). */
    private static boolean extensionMatches(String ext, String mime) {
        if (ext.isEmpty()) return false;
        String canonical = extensionForMime(mime);
        if (canonical.isEmpty()) return true; // nieznany typ: nie ruszamy
        if (ext.equals(canonical)) return true;
        if ("image/jpeg".equals(normalizeMime(mime))) return "jpeg".equals(ext);
        if ("text/x-vcard".equals(normalizeMime(mime))) return "vcard".equals(ext);
        if ("video/mp4".equals(normalizeMime(mime))) return "m4v".equals(ext);
        if ("video/3gpp".equals(normalizeMime(mime))) return "3gpp".equals(ext);
        return false;
    }

    /**
     * Bezpieczna nazwa pliku załącznika: bez ścieżki, znaków
     * sterujących i znaków specjalnych systemów plików, bez kropek
     * na początku, ograniczona długość, z rozszerzeniem zgodnym
     * z typem (brakujące dokładamy, obce dokładamy po nazwie, np.
     * „plik.exe” + PDF → „plik.exe.pdf”, żeby nazwa nie udawała
     * innego typu). Polskie znaki zostają. Pusta nazwa daje
     * „zalacznik” z właściwym rozszerzeniem.
     */
    public static String sanitizeFileName(String fileName, String mime) {
        String name = fileName == null ? "" : fileName.trim();
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (slash >= 0) name = name.substring(slash + 1);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c < 0x20 || c == 0x7F || "<>:\"|?*".indexOf(c) >= 0) {
                sb.append('_');
            } else {
                sb.append(c);
            }
        }
        name = sb.toString().trim();
        while (name.startsWith(".")) name = name.substring(1).trim();
        while (name.endsWith(".")) name = name.substring(0, name.length() - 1).trim();
        String ext = extensionForMime(mime);
        if (name.isEmpty()) {
            return ext.isEmpty() ? "zalacznik" : "zalacznik." + ext;
        }
        if (!ext.isEmpty() && !extensionMatches(extensionOf(name), mime)) {
            name = name + "." + ext;
        }
        if (name.length() > MAX_FILE_NAME_LENGTH) {
            String suffix = "";
            int dot = name.lastIndexOf('.');
            if (dot > 0 && name.length() - dot <= 8) {
                suffix = name.substring(dot);
                name = name.substring(0, dot);
            }
            int keep = Math.max(1, MAX_FILE_NAME_LENGTH - suffix.length());
            if (name.length() > keep) name = name.substring(0, keep).trim();
            if (name.isEmpty()) name = "zalacznik";
            name = name + suffix;
        }
        return name;
    }

    /**
     * Limit rozmiaru pliku generycznego dla jakości MMS: budżet
     * załącznika (cel jakości minus zapas na nagłówki), bo pliku
     * nie kompresujemy. Tekst wiadomości i limit operatora mogą
     * ten sufit jeszcze obniżyć w bramce całego PDU.
     */
    public static int maxGenericBytes(int quality) {
        return MmsQuality.mediaBudgetBytes(quality, 0);
    }

    /**
     * Walidacja załącznika generycznego przed wysyłką: null = wolno,
     * inaczej czytelny powód (typ spoza bezpiecznej listy, pusty
     * plik, za duży dla jakości). Nazwa nie jest tu odrzucana —
     * sanityzuje ją sanitizeFileName.
     */
    public static String validateGeneric(String mime, long sizeBytes,
                                         int quality) {
        String m = normalizeMime(mime);
        if (!isAllowedGeneric(m)) {
            return "Tego typu pliku nie można wysłać jako MMS"
                    + (m.isEmpty() ? "" : " (" + m + ")")
                    + ". Dozwolone załączniki: kontakt vCard, PDF, "
                    + "plik tekstowy, CSV i ZIP.";
        }
        if (sizeBytes <= 0) return "Wybrany plik jest pusty.";
        int q = MmsQuality.safe(quality);
        int limit = maxGenericBytes(q);
        if (sizeBytes > limit) {
            StringBuilder sb = new StringBuilder();
            sb.append("Plik jest za duży na MMS w jakości ")
                    .append(MmsQuality.name(q)).append(": ok. ")
                    .append(Math.round(sizeBytes / 1024.0))
                    .append(" KB, limit ok. ")
                    .append(Math.round(limit / 1024.0)).append(" KB. ");
            if (q < MmsQuality.MAX) {
                sb.append("Wybierz wyższą jakość MMS albo mniejszy plik.");
            } else {
                sb.append("Wybierz mniejszy plik.");
            }
            return sb.toString();
        }
        return null;
    }

    /**
     * Walidacja jednej części MMS grupowego (media albo generyczna):
     * typ z listy wysyłkowej i rozmiar, który sam nie przekracza
     * twardego limitu jakości (całość sprawdza bramka PDU).
     */
    public static String validateSendPart(String mime, String fileName,
                                          long sizeBytes, int quality) {
        String m = normalizeMime(mime);
        if (!isAllowedSendType(m)) {
            return "Załącznik „" + sanitizeFileName(fileName, m)
                    + "” ma typ, którego nie można wysłać jako MMS"
                    + (m.isEmpty() ? "" : " (" + m + ")") + ".";
        }
        if (sizeBytes <= 0) {
            return "Załącznik „" + sanitizeFileName(fileName, m)
                    + "” jest pusty.";
        }
        int q = MmsQuality.safe(quality);
        if (isAllowedGeneric(m)) {
            // Dla pliku generycznego obowiązuje budżet załącznika,
            // ale w MMS grupowym kilka plików dzieli jeden budżet,
            // więc tu odrzucamy tylko plik większy niż cały budżet;
            // sumę rozstrzyga bramka całego PDU.
            return validateGeneric(m, sizeBytes, q);
        }
        if (sizeBytes > MmsQuality.hardLimitBytes(q)) {
            return "Załącznik „" + sanitizeFileName(fileName, m)
                    + "” jest za duży na MMS w jakości "
                    + MmsQuality.name(q) + " (ok. "
                    + Math.round(sizeBytes / 1024.0) + " KB).";
        }
        return null;
    }

    /**
     * Rozpoznaje typ generyczny po sygnaturze pliku (PDF/ZIP/vCard),
     * awaryjnie po rozszerzeniu nazwy. Zwraca null, gdy nie wiadomo.
     * Używane przy odbiorze, gdy operator oznaczył część jako
     * application/octet-stream albo bez typu.
     */
    public static String sniffGenericType(byte[] data, String fileName) {
        if (data != null && data.length >= 4) {
            if (data[0] == '%' && data[1] == 'P' && data[2] == 'D'
                    && data[3] == 'F') {
                return "application/pdf";
            }
            if (data[0] == 'P' && data[1] == 'K'
                    && ((data[2] == 3 && data[3] == 4)
                            || (data[2] == 5 && data[3] == 6)
                            || (data[2] == 7 && data[3] == 8))) {
                return "application/zip";
            }
            String head = new String(data, 0,
                    Math.min(data.length, 64), StandardCharsets.US_ASCII)
                    .trim().toUpperCase(Locale.ROOT);
            if (head.startsWith("BEGIN:VCARD")) return "text/x-vcard";
        }
        String byName = mimeForFileName(fileName);
        return isAllowedGeneric(byName) ? byName : null;
    }
}
