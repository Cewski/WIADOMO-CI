package pl.piotr.wiadomosci;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/** Testy JVM formatu eksportu rozmowy do TXT/PDF. */
public class ConversationExportTest {
    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean ok) {
        if (ok) { passed++; } else { failed++; System.out.println("FAIL: " + name); }
    }

    public static void main(String[] args) {
        long t1 = ScheduledLogic.millisFor(2026, 11, 29, 13, 5);
        long t2 = ScheduledLogic.millisFor(2026, 11, 29, 13, 7);
        List<ConversationExport.Entry> entries = new ArrayList<>();
        entries.add(new ConversationExport.Entry(t1, false, false,
                "Cześć! Ąęść żźćńłó"));
        ConversationExport.Entry mine = new ConversationExport.Entry(
                t2, true, true, "Wysyłam zdjęcie");
        mine.attachments.add("zdjęcie");
        mine.attachments.add("wideo");
        entries.add(mine);
        entries.add(new ConversationExport.Entry(t2, false, true, "(wiadomość MMS)"));

        String txt = ConversationExport.formatTxt(
                "Anna Kowalska", "+48 600 100 200", entries, t2);
        check("nagłówek rozmowy", txt.startsWith("Rozmowa: Anna Kowalska\n"));
        check("numer", txt.contains("Numer: +48 600 100 200\n"));
        check("liczba wiadomości", txt.contains("Wiadomości: 3"));
        check("przychodząca z datą i nazwą",
                txt.contains("[2026-12-29 13:05] Anna Kowalska (SMS):\nCześć! Ąęść żźćńłó"));
        check("wychodząca Ja MMS",
                txt.contains("[2026-12-29 13:07] Ja (MMS):\nWysyłam zdjęcie"));
        check("załączniki opisane",
                txt.contains("[Załącznik: zdjęcie]") && txt.contains("[Załącznik: wideo]"));
        check("pusty MMS zastępnik", txt.contains("[Wiadomość MMS bez treści]"));
        check("bez zastępnika ekranowego", !txt.contains("(wiadomość MMS)"));
        String empty = ConversationExport.formatTxt("", "", new ArrayList<>(), t1);
        check("pusta rozmowa", empty.contains("Rozmowa: Rozmówca")
                && empty.contains("Brak wiadomości"));
        check("senderLabel fallback", "Rozmówca".equals(
                ConversationExport.senderLabel(entries.get(0), "")));
        // Zawijanie
        List<String> wrapped = ConversationExport.wrap(
                "ala ma kota i bardzo długie zdanie do zawinięcia", 12);
        boolean allShort = true;
        for (String l : wrapped) if (l.length() > 12) allShort = false;
        check("wrap limit", allShort && wrapped.size() > 2);
        List<String> longWord = ConversationExport.wrap(
                "https://example.com/bardzo/dlugi/link/bez/spacji", 10);
        boolean lwShort = true;
        for (String l : longWord) if (l.length() > 10) lwShort = false;
        check("wrap długie słowo", lwShort && longWord.size() > 2);
        check("wrap zachowuje linie",
                ConversationExport.wrap("a\n\nb", 80).size() == 3);
        // Nazwa pliku
        check("nazwa pliku", "Rozmowa-Anna-Kowalska-2026-12-29.txt".equals(
                ConversationExport.fileName("Anna Kowalska", "txt", t1)));
        check("nazwa pliku pdf i znaki specjalne",
                ConversationExport.fileName("+48/600:100", ".PDF", t1)
                        .endsWith(".pdf")
                && !ConversationExport.fileName("+48/600:100", "pdf", t1).contains("/"));
        check("nazwa pliku pusta nazwa",
                ConversationExport.fileName("", "txt", t1).contains("rozmowca"));
        // Linie PDF
        List<String> pdf = ConversationExport.pdfLines(
                "Anna", "600", entries, t2);
        check("pdf linie", pdf.get(0).startsWith("Rozmowa: Anna")
                && pdf.toString().contains("Ja (MMS)"));
        // --- PDF ze zdjęciami MMS (v0.15.0) ---
        // TXT bez zmian mimo odnośników zdjęć.
        ConversationExport.Entry withPhoto = new ConversationExport.Entry(
                t2, true, true, "Zobacz");
        withPhoto.attachments.add("zdjęcie");
        ConversationExport.ImageRef ref =
                new ConversationExport.ImageRef(42, "image/jpeg");
        ref.width = 1600;
        ref.height = 1200;
        withPhoto.images.add(ref);
        List<ConversationExport.Entry> photoEntries = new ArrayList<>();
        photoEntries.add(withPhoto);
        String txtPhoto = ConversationExport.formatTxt(
                "Anna", "600", photoEntries, t2);
        check("TXT ze zdjęciem bez zmian (opis tekstowy)",
                txtPhoto.contains("[Załącznik: zdjęcie]")
                        && txtPhoto.contains("Zobacz"));
        check("pdfBodyText usuwa opis osadzonego zdjęcia",
                "Zobacz".equals(
                        ConversationExport.pdfBodyText(withPhoto, 1)));
        check("pdfBodyText zachowuje opis przy broken",
                ConversationExport.pdfBodyText(withPhoto, 0)
                        .contains("[Załącznik: zdjęcie]"));
        ConversationExport.Entry onlyPhoto = new ConversationExport.Entry(
                t2, false, true, "(wiadomość MMS)");
        onlyPhoto.attachments.add("zdjęcie");
        onlyPhoto.attachments.add("wideo");
        check("pdfBodyText: samo zdjęcie + wideo",
                "[Załącznik: wideo]".equals(
                        ConversationExport.pdfBodyText(onlyPhoto, 1)));
        check("embeddableImages pomija broken",
                ConversationExport.embeddableImages(withPhoto) == 1);
        ref.broken = true;
        check("embeddableImages broken = 0",
                ConversationExport.embeddableImages(withPhoto) == 0);
        ref.broken = false;
        // Rozmiar zdjęcia w punktach.
        float[] landscape = ConversationExport.imageSizePt(
                1600, 1200, 499f, 700f);
        check("zdjęcie poziome do szerokości strony",
                Math.abs(landscape[0] - 499f) < 0.01f
                        && Math.abs(landscape[1] - 374.25f) < 0.01f);
        float[] tall = ConversationExport.imageSizePt(
                800, 4000, 499f, 700f);
        check("bardzo wysokie zdjęcie ograniczone wysokością strony",
                Math.abs(tall[1] - 700f) < 0.01f && tall[0] < 499f
                        && Math.abs(tall[0] - 140f) < 0.01f);
        float[] unknown = ConversationExport.imageSizePt(0, 0, 400f, 700f);
        check("nieznane wymiary = proporcja 4:3",
                Math.abs(unknown[0] - 400f) < 0.01f
                        && Math.abs(unknown[1] - 300f) < 0.01f);
        float[] tiny = ConversationExport.imageSizePt(10, 10, 499f, 700f);
        check("małe zdjęcie skalowane do szerokości (kwadrat)",
                Math.abs(tiny[0] - 499f) < 0.01f
                        && Math.abs(tiny[1] - 499f) < 0.01f);
        // Próbkowanie dekodowania (bez OOM).
        check("próbkowanie: duże zdjęcie dzielone",
                ConversationExport.decodeSampleSize(
                        4000, 3000, 499f, 2f, 1200) == 4);
        check("próbkowanie: zdjęcie MMS bez dzielenia",
                ConversationExport.decodeSampleSize(
                        800, 600, 499f, 2f, 1200) == 1);
        check("próbkowanie: panorama ograniczona pikselami",
                ConversationExport.decodeSampleSize(
                        20000, 500, 499f, 2f, 1200) >= 8);
        check("próbkowanie: nieznane wymiary = 1",
                ConversationExport.decodeSampleSize(0, 0, 499f, 2f, 1200)
                        == 1);
        // Plan bloków PDF.
        ConversationExport.LineWrapper charWrapper = (text, kind) ->
                ConversationExport.wrap(text, 80);
        List<ConversationExport.Block> blocks =
                ConversationExport.pdfBlocks("Anna", "600", photoEntries,
                        t2, 499f, 700f, 15f, 22f, charWrapper);
        int imageBlocks = 0;
        int headerBlocks = 0;
        boolean imageAfterBody = false;
        int bodyIdx = -1;
        int imageIdx = -1;
        for (int i = 0; i < blocks.size(); i++) {
            ConversationExport.Block b = blocks.get(i);
            if (b.kind == ConversationExport.BLOCK_IMAGE) {
                imageBlocks++;
                imageIdx = i;
                check("blok zdjęcia: wymiary i podpis",
                        Math.abs(b.widthPt - 499f) < 0.01f
                                && b.heightPt > 374f
                                && b.text.contains("Zdjęcie"));
            }
            if (b.kind == ConversationExport.BLOCK_HEADER) headerBlocks++;
            if (b.kind == ConversationExport.BLOCK_TEXT
                    && "Zobacz".equals(b.text)) bodyIdx = i;
        }
        imageAfterBody = bodyIdx >= 0 && imageIdx > bodyIdx;
        check("plan PDF: nagłówek, treść, zdjęcie po treści",
                headerBlocks == 1 && imageBlocks == 1 && imageAfterBody);
        check("plan PDF: tytuł dokumentu na początku",
                blocks.get(0).kind == ConversationExport.BLOCK_TITLE);
        ref.broken = true;
        List<ConversationExport.Block> brokenBlocks =
                ConversationExport.pdfBlocks("Anna", "600", photoEntries,
                        t2, 499f, 700f, 15f, 22f, charWrapper);
        boolean brokenHasCaption = false;
        boolean brokenHasImage = false;
        for (ConversationExport.Block b : brokenBlocks) {
            if (b.text.contains("[Załącznik: zdjęcie]")) {
                brokenHasCaption = true;
            }
            if (b.kind == ConversationExport.BLOCK_IMAGE) {
                brokenHasImage = true;
            }
        }
        check("plan PDF: broken zdjęcie = opis, bez bloku obrazu",
                brokenHasCaption && !brokenHasImage);
        ref.broken = false;
        // Paginacja.
        List<List<ConversationExport.PlacedBlock>> onePage =
                ConversationExport.paginate(blocks, 746f);
        check("paginacja: krótka rozmowa na jednej stronie",
                onePage.size() == 1);
        List<ConversationExport.Entry> many = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            ConversationExport.Entry e = new ConversationExport.Entry(
                    t1 + i * 60000L, i % 2 == 0, true, "Wiadomość " + i);
            e.attachments.add("zdjęcie");
            ConversationExport.ImageRef r =
                    new ConversationExport.ImageRef(i + 1, "image/jpeg");
            r.width = 1200;
            r.height = 900;
            e.images.add(r);
            many.add(e);
        }
        List<ConversationExport.Block> manyBlocks =
                ConversationExport.pdfBlocks("Anna", "600", many, t2,
                        499f, 700f, 15f, 22f, charWrapper);
        List<List<ConversationExport.PlacedBlock>> pages =
                ConversationExport.paginate(manyBlocks, 746f);
        check("paginacja: wiele zdjęć = wiele stron", pages.size() > 5);
        boolean fits = true;
        boolean headerNotAlone = true;
        boolean noBlankTop = true;
        for (List<ConversationExport.PlacedBlock> page : pages) {
            for (int i = 0; i < page.size(); i++) {
                ConversationExport.PlacedBlock p = page.get(i);
                if (p.yPt + p.block.heightPt > 746f + 0.01f) fits = false;
                if (i == 0 && p.block.kind
                        == ConversationExport.BLOCK_BLANK) {
                    noBlankTop = false;
                }
                if (p.block.keepWithNext && i == page.size() - 1
                        && page != pages.get(pages.size() - 1)) {
                    headerNotAlone = false;
                }
            }
        }
        check("paginacja: bloki mieszczą się na stronach", fits);
        check("paginacja: nagłówek nie zostaje sam na dole strony",
                headerNotAlone);
        check("paginacja: brak pustego odstępu na górze strony",
                noBlankTop);
        check("paginacja pustego planu = jedna strona",
                ConversationExport.paginate(new ArrayList<>(), 746f)
                        .size() == 1);
        check("paginacja null = jedna strona",
                ConversationExport.paginate(null, 746f).size() == 1);
        System.out.println("ConversationExportTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
