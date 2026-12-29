import pl.piotr.wiadomosci.AttachmentLogic;
import pl.piotr.wiadomosci.MmsQuality;

import java.nio.charset.StandardCharsets;

/** Testy czystej logiki załączników generycznych MMS (JVM). */
public class AttachmentLogicTest {
    static void check(boolean cond, String name) {
        if (!cond) throw new AssertionError("FAIL: " + name);
        System.out.println("OK: " + name);
    }

    public static void main(String[] args) {
        // Normalizacja MIME i aliasy
        check("text/x-vcard".equals(AttachmentLogic.normalizeMime("text/vcard")),
                "vcard alias");
        check("text/x-vcard".equals(
                AttachmentLogic.normalizeMime("Text/X-VCard; charset=utf-8")),
                "vcard params/case");
        check("application/pdf".equals(
                AttachmentLogic.normalizeMime("application/x-pdf")),
                "pdf alias");
        check("application/zip".equals(AttachmentLogic.normalizeMime(
                "application/x-zip-compressed")), "zip alias");
        check("".equals(AttachmentLogic.normalizeMime(null)), "null mime");
        check("".equals(AttachmentLogic.normalizeMime("pdf")), "no slash mime");

        // Bezpieczna lista wysyłki
        check(AttachmentLogic.isAllowedGeneric("text/x-vcard"), "vcard allowed");
        check(AttachmentLogic.isAllowedGeneric("application/pdf"), "pdf allowed");
        check(AttachmentLogic.isAllowedGeneric("text/plain"), "txt allowed");
        check(AttachmentLogic.isAllowedGeneric("text/csv"), "csv allowed");
        check(AttachmentLogic.isAllowedGeneric("application/zip"), "zip allowed");
        check(!AttachmentLogic.isAllowedGeneric("application/octet-stream"),
                "octet-stream not allowed");
        check(!AttachmentLogic.isAllowedGeneric("text/html"), "html not allowed");
        check(!AttachmentLogic.isAllowedGeneric(
                "application/vnd.android.package-archive"), "apk not allowed");
        check(!AttachmentLogic.isAllowedGeneric("application/x-msdownload"),
                "exe not allowed");
        check(AttachmentLogic.isAllowedSendType("image/jpeg"), "jpeg send type");
        check(AttachmentLogic.isAllowedSendType("video/mp4"), "mp4 send type");
        check(AttachmentLogic.isAllowedSendType("audio/amr"), "amr send type");
        check(!AttachmentLogic.isAllowedSendType("image/svg+xml"),
                "svg not send type");

        // Klasyfikacja i etykiety
        check(AttachmentLogic.classify("application/pdf", "a.pdf")
                == AttachmentLogic.KIND_PDF, "classify pdf");
        check(AttachmentLogic.classify("application/octet-stream", "kontakt.vcf")
                == AttachmentLogic.KIND_VCARD, "classify vcf by name");
        check(AttachmentLogic.classify("image/jpeg", "x.jpg")
                == AttachmentLogic.KIND_IMAGE, "classify image");
        check(AttachmentLogic.classify("application/msword", "x.doc")
                == AttachmentLogic.KIND_GENERIC, "classify generic receive");
        check(AttachmentLogic.isGeneric("application/pdf"), "pdf generic");
        check(!AttachmentLogic.isGeneric("image/jpeg"), "jpeg not generic");
        check(!AttachmentLogic.isGeneric("application/smil"), "smil not generic");
        check("Kontakt (vCard)".equals(
                AttachmentLogic.displayLabel("text/x-vcard", "k.vcf")),
                "label vcard");

        // Rozszerzenia
        check("vcf".equals(AttachmentLogic.extensionForMime("text/vcard")),
                "ext vcard");
        check("application/pdf".equals(
                AttachmentLogic.mimeForFileName("Dokument.PDF")), "mime by ext");
        check("".equals(AttachmentLogic.mimeForFileName("plik.exe")),
                "exe no mime");

        // Sanityzacja nazw
        check("kontakt.vcf".equals(AttachmentLogic.sanitizeFileName(
                "/storage/emulated/0/kontakt.vcf", "text/x-vcard")),
                "strip path");
        check("plik.exe.pdf".equals(AttachmentLogic.sanitizeFileName(
                "plik.exe", "application/pdf")), "foreign ext appended");
        check("raport.pdf".equals(AttachmentLogic.sanitizeFileName(
                "raport", "application/pdf")), "missing ext appended");
        check("zalacznik.zip".equals(AttachmentLogic.sanitizeFileName(
                "", "application/zip")), "empty name fallback");
        check("zalacznik.txt".equals(AttachmentLogic.sanitizeFileName(
                "...", "text/plain")), "dots name fallback");
        String weird = AttachmentLogic.sanitizeFileName(
                "a<b>:c\"d|e?f*g.pdf", "application/pdf");
        check(!weird.contains("<") && !weird.contains(">") && weird.endsWith(".pdf"),
                "special chars replaced: " + weird);
        String polish = AttachmentLogic.sanitizeFileName(
                "zażółć gęślą jaźń.pdf", "application/pdf");
        check(polish.contains("ż") && polish.endsWith(".pdf"),
                "polish letters kept: " + polish);
        StringBuilder longName = new StringBuilder();
        for (int i = 0; i < 200; i++) longName.append('a');
        longName.append(".pdf");
        String truncated = AttachmentLogic.sanitizeFileName(
                longName.toString(), "application/pdf");
        check(truncated.length() <= AttachmentLogic.MAX_FILE_NAME_LENGTH
                && truncated.endsWith(".pdf"), "long name truncated");

        // Limity i walidacja
        check(AttachmentLogic.maxGenericBytes(MmsQuality.HIGH)
                == MmsQuality.mediaBudgetBytes(MmsQuality.HIGH, 0),
                "generic limit = media budget");
        check(AttachmentLogic.validateGeneric("application/pdf", 1000,
                MmsQuality.HIGH) == null, "small pdf ok");
        check(AttachmentLogic.validateGeneric("application/pdf", 0,
                MmsQuality.HIGH) != null, "empty pdf rejected");
        String tooBig = AttachmentLogic.validateGeneric("application/pdf",
                AttachmentLogic.maxGenericBytes(MmsQuality.ECO) + 1,
                MmsQuality.ECO);
        check(tooBig != null && tooBig.contains("wyższą jakość"),
                "too big suggests higher quality: " + tooBig);
        String tooBigMax = AttachmentLogic.validateGeneric("application/zip",
                AttachmentLogic.maxGenericBytes(MmsQuality.MAX) + 1,
                MmsQuality.MAX);
        check(tooBigMax != null && tooBigMax.contains("mniejszy plik"),
                "too big MAX suggests smaller file");
        check(AttachmentLogic.validateGeneric("text/html", 100,
                MmsQuality.HIGH) != null, "html rejected with reason");
        check(AttachmentLogic.validateSendPart("image/jpeg", "z.jpg", 1000,
                MmsQuality.HIGH) == null, "jpeg part ok");
        check(AttachmentLogic.validateSendPart("image/jpeg", "z.jpg",
                MmsQuality.hardLimitBytes(MmsQuality.HIGH) + 1,
                MmsQuality.HIGH) != null, "oversize jpeg part rejected");

        // Rozpoznawanie po sygnaturze (odbiór octet-stream)
        check("application/pdf".equals(AttachmentLogic.sniffGenericType(
                "%PDF-1.7 rest".getBytes(StandardCharsets.US_ASCII), "x.bin")),
                "sniff pdf");
        check("application/zip".equals(AttachmentLogic.sniffGenericType(
                new byte[]{'P', 'K', 3, 4, 0, 0}, "x.bin")), "sniff zip");
        check("text/x-vcard".equals(AttachmentLogic.sniffGenericType(
                "BEGIN:VCARD\r\nVERSION:3.0".getBytes(StandardCharsets.US_ASCII),
                "x.bin")), "sniff vcard");
        check("text/plain".equals(AttachmentLogic.sniffGenericType(
                "hello".getBytes(StandardCharsets.US_ASCII), "notatka.txt")),
                "sniff txt by name");
        check(AttachmentLogic.sniffGenericType(
                new byte[]{1, 2, 3, 4}, "plik.exe") == null,
                "sniff unknown null");

        System.out.println("ALL ATTACHMENT LOGIC TESTS PASSED");
    }
}
