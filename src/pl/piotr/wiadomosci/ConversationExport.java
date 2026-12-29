package pl.piotr.wiadomosci;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Czysty format eksportu jednej rozmowy do TXT i plan dokumentu PDF:
 * daty, kierunki „Ja” / „Rozmówca”, załączniki jako opisy w nawiasach
 * (TXT) oraz bloki/strony PDF z osadzonymi zdjęciami MMS (v0.15.0).
 * Bez zależności od Androida — testowalny na JVM
 * (tests/ConversationExportTest.java). Zapis pliku (SAF), dekodowanie
 * zdjęć i generowanie PDF (PdfDocument) obsługuje ExportConversation;
 * tu jest tylko plan: kolejność bloków, rozmiary zdjęć w punktach,
 * próbkowanie dekodowania i paginacja.
 */
public final class ConversationExport {
    private ConversationExport() {}

    /** Jedna wiadomość do eksportu. */
    public static final class Entry {
        public long date;
        public boolean outgoing;
        public boolean isMms;
        public String text = "";
        /** Opisy załączników, np. „zdjęcie”, „wideo”, „nagranie głosowe”. */
        public final List<String> attachments = new ArrayList<>();
        /** Zdjęcia MMS do osadzenia w PDF (TXT ich nie używa). */
        public final List<ImageRef> images = new ArrayList<>();

        public Entry(long date, boolean outgoing, boolean isMms, String text) {
            this.date = date;
            this.outgoing = outgoing;
            this.isMms = isMms;
            this.text = text == null ? "" : text;
        }
    }

    /**
     * Odnośnik do zdjęcia MMS (część wiadomości w providerze).
     * Wymiary wypełnia ExportConversation z nagłówka pliku przed
     * planowaniem PDF (0 = nieznane); broken = nie udało się
     * odczytać wymiarów, więc w PDF zostaje opis tekstowy.
     */
    public static final class ImageRef {
        public final long partId;
        public final String mime;
        public int width;
        public int height;
        public boolean broken;

        public ImageRef(long partId, String mime) {
            this.partId = partId;
            this.mime = mime == null ? "" : mime;
        }
    }

    /** Data i godzina w formacie ISO-podobnym, jednoznacznym w pliku. */
    public static String formatDate(long millis) {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT)
                .format(new Date(millis));
    }

    /** Nagłówek kierunku: „Ja” albo nazwa rozmówcy (fallback „Rozmówca”). */
    public static String senderLabel(Entry e, String peerName) {
        if (e.outgoing) return "Ja";
        String name = peerName == null ? "" : peerName.trim();
        return name.isEmpty() ? "Rozmówca" : name;
    }

    /**
     * Treść jednej wiadomości do eksportu: tekst + opisy załączników.
     * Pusta wiadomość MMS dostaje czytelny zastępnik.
     */
    public static String bodyText(Entry e) {
        StringBuilder sb = new StringBuilder();
        String text = e.text == null ? "" : e.text.trim();
        // Zastępnik z ekranu rozmowy nie wnosi informacji do eksportu.
        if ("(wiadomość MMS)".equals(text)) text = "";
        if (!text.isEmpty()) sb.append(text);
        for (String a : e.attachments) {
            if (sb.length() > 0) sb.append('\n');
            sb.append("[Załącznik: ").append(a).append(']');
        }
        if (sb.length() == 0) {
            sb.append(e.isMms ? "[Wiadomość MMS bez treści]" : "[Pusta wiadomość]");
        }
        return sb.toString();
    }

    /** Jedna linia nagłówkowa wiadomości: „[2026-12-29 13:05] Ja (SMS):”. */
    public static String headerLine(Entry e, String peerName) {
        return "[" + formatDate(e.date) + "] " + senderLabel(e, peerName)
                + (e.isMms ? " (MMS):" : " (SMS):");
    }

    /**
     * Cały plik TXT rozmowy (UTF-8 przy zapisie). Wiadomości w kolejności
     * podanej listy (wołający sortuje rosnąco po dacie).
     */
    public static String formatTxt(String title, String address,
                                   List<Entry> entries, long exportedAt) {
        StringBuilder sb = new StringBuilder();
        sb.append("Rozmowa: ").append(title == null || title.trim().isEmpty()
                ? "Rozmówca" : title.trim()).append('\n');
        if (address != null && !address.trim().isEmpty()) {
            sb.append("Numer: ").append(address.trim()).append('\n');
        }
        sb.append("Wyeksportowano: ").append(formatDate(exportedAt))
                .append(" z aplikacji Wiadomości\n");
        sb.append("Wiadomości: ").append(entries == null ? 0 : entries.size())
                .append("\n\n");
        if (entries == null || entries.isEmpty()) {
            sb.append("Brak wiadomości w tej rozmowie.\n");
            return sb.toString();
        }
        for (Entry e : entries) {
            sb.append(headerLine(e, title)).append('\n');
            sb.append(bodyText(e)).append("\n\n");
        }
        return sb.toString();
    }

    /**
     * Linie do PDF: nagłówek rozmowy i wiadomości, zawijane do
     * maxChars znaków (PDF dodatkowo mierzy szerokość czcionki,
     * więc tu zawijanie jest tylko wstępne dla długich słów).
     */
    public static List<String> pdfLines(String title, String address,
                                        List<Entry> entries, long exportedAt) {
        List<String> lines = new ArrayList<>();
        lines.add("Rozmowa: " + (title == null || title.trim().isEmpty()
                ? "Rozmówca" : title.trim()));
        if (address != null && !address.trim().isEmpty()) {
            lines.add("Numer: " + address.trim());
        }
        lines.add("Wyeksportowano: " + formatDate(exportedAt)
                + " z aplikacji Wiadomości");
        lines.add("Wiadomości: " + (entries == null ? 0 : entries.size()));
        lines.add("");
        if (entries == null || entries.isEmpty()) {
            lines.add("Brak wiadomości w tej rozmowie.");
            return lines;
        }
        for (Entry e : entries) {
            lines.add(headerLine(e, title));
            for (String part : bodyText(e).split("\n", -1)) lines.add(part);
            lines.add("");
        }
        return lines;
    }

    // ------------------------------------------------------------------
    // Plan PDF ze zdjęciami (v0.15.0): bloki, rozmiary, paginacja.
    // ------------------------------------------------------------------

    public static final int BLOCK_TITLE = 0;
    public static final int BLOCK_HEADER = 1;
    public static final int BLOCK_TEXT = 2;
    public static final int BLOCK_IMAGE = 3;
    public static final int BLOCK_BLANK = 4;

    /** Odstęp pod zdjęciem w PDF (pt), wliczony w wysokość bloku. */
    public static final float IMAGE_SPACING_PT = 6f;
    /** Podpis pod osadzonym zdjęciem. */
    public static final String IMAGE_CAPTION = "[Zdjęcie MMS]";

    /**
     * Zawijanie linii do szerokości strony. W aplikacji robi to
     * Paint (rzeczywista szerokość czcionki), w testach JVM proste
     * zawijanie znakowe — plan bloków jest dzięki temu jeden.
     */
    public interface LineWrapper {
        List<String> wrap(String text, int blockKind);
    }

    /** Jeden element dokumentu PDF (linia tekstu, zdjęcie, odstęp). */
    public static final class Block {
        public final int kind;
        public final String text;
        public final int entryIndex; // -1: nagłówek dokumentu
        public final int imageIndex; // tylko BLOCK_IMAGE, inaczej -1
        public final float widthPt;  // tylko BLOCK_IMAGE
        public final float heightPt;
        /** Nagłówek wiadomości nie zostaje sam na dole strony. */
        public final boolean keepWithNext;

        Block(int kind, String text, int entryIndex, int imageIndex,
              float widthPt, float heightPt, boolean keepWithNext) {
            this.kind = kind;
            this.text = text == null ? "" : text;
            this.entryIndex = entryIndex;
            this.imageIndex = imageIndex;
            this.widthPt = widthPt;
            this.heightPt = heightPt;
            this.keepWithNext = keepWithNext;
        }
    }

    /** Blok umieszczony na stronie (yPt = odległość od góry treści). */
    public static final class PlacedBlock {
        public final Block block;
        public final float yPt;

        PlacedBlock(Block block, float yPt) {
            this.block = block;
            this.yPt = yPt;
        }
    }

    /**
     * Rozmiar zdjęcia w PDF (pt): skalowane do szerokości treści,
     * z limitem wysokości (bardzo wysokie zdjęcie jest zwężane
     * proporcjonalnie i mieści się na jednej stronie — zdjęcie
     * nigdy nie jest dzielone między strony). Nieznane wymiary
     * (0) dostają proporcję 4:3. Zwraca {szerokość, wysokość}.
     */
    public static float[] imageSizePt(int imageWidth, int imageHeight,
                                      float maxWidthPt, float maxHeightPt) {
        float maxW = Math.max(1f, maxWidthPt);
        float maxH = Math.max(1f, maxHeightPt);
        int w = imageWidth > 0 ? imageWidth : 4;
        int h = imageHeight > 0 ? imageHeight : 3;
        float width = maxW;
        float height = width * h / w;
        if (height > maxH) {
            height = maxH;
            width = height * w / h;
        }
        return new float[]{width, height};
    }

    /**
     * Próbkowanie dekodowania zdjęcia do PDF (potęga dwójki):
     * zdekodowana bitmapa ma co najmniej rozmiar docelowy w px
     * (targetWidthPt × renderScale, z limitem maxDecodePx), ale
     * nie wielokrotnie większy — duże zdjęcie z MMS nie wyczerpie
     * pamięci, a jakość w PDF (144 dpi przy skali 2) zostaje dobra.
     */
    public static int decodeSampleSize(int imageWidth, int imageHeight,
                                       float targetWidthPt,
                                       float renderScale,
                                       int maxDecodePx) {
        if (imageWidth <= 0 || imageHeight <= 0) return 1;
        int target = Math.round(Math.max(1f, targetWidthPt)
                * Math.max(1f, renderScale));
        if (maxDecodePx > 0) target = Math.min(target, maxDecodePx);
        target = Math.max(1, target);
        int sample = 1;
        // Dzielimy, dopóki po podzieleniu szerokość nadal wystarcza.
        while (imageWidth / (sample * 2) >= target) sample *= 2;
        // Twardy limit pikseli bitmapy (np. panorama 20000×500):
        // dłuższy bok po dekodowaniu nie przekracza ~2× limitu.
        int longestCap = Math.max(target, maxDecodePx > 0
                ? maxDecodePx * 2 : target);
        while (Math.max(imageWidth, imageHeight) / sample > longestCap
                && sample < 1024) {
            sample *= 2;
        }
        return sample;
    }

    /**
     * Treść wiadomości do PDF: jak bodyText, ale opisy zdjęć, które
     * zostaną osadzone jako obraz, znikają (zastępuje je samo
     * zdjęcie z podpisem). Opisy wideo/nagrań/plików i zdjęć
     * nieczytelnych (broken) zostają. Pusty wynik = brak bloku tekstu.
     */
    public static String pdfBodyText(Entry e, int embeddedImages) {
        StringBuilder sb = new StringBuilder();
        String text = e.text == null ? "" : e.text.trim();
        if ("(wiadomość MMS)".equals(text)) text = "";
        if (!text.isEmpty()) sb.append(text);
        int skipPhotos = Math.max(0, embeddedImages);
        for (String a : e.attachments) {
            if (skipPhotos > 0 && "zdjęcie".equals(a)) {
                skipPhotos--;
                continue;
            }
            if (sb.length() > 0) sb.append('\n');
            sb.append("[Załącznik: ").append(a).append(']');
        }
        if (sb.length() == 0 && embeddedImages <= 0) {
            sb.append(e.isMms ? "[Wiadomość MMS bez treści]"
                    : "[Pusta wiadomość]");
        }
        return sb.toString();
    }

    /** Ile zdjęć wpisu da się osadzić (nieoznaczone jako broken). */
    public static int embeddableImages(Entry e) {
        int n = 0;
        if (e != null) {
            for (ImageRef img : e.images) if (!img.broken) n++;
        }
        return n;
    }

    /**
     * Plan bloków PDF: nagłówek dokumentu, a dla każdej wiadomości
     * nagłówek (data/kierunek), treść, osadzone zdjęcia z podpisem
     * i odstęp. Wysokości bloków są kompletne (zdjęcie = obraz +
     * podpis + odstęp), więc paginate() nie musi nic doliczać.
     */
    public static List<Block> pdfBlocks(String title, String address,
                                        List<Entry> entries,
                                        long exportedAt,
                                        float contentWidthPt,
                                        float maxImageHeightPt,
                                        float lineHeightPt,
                                        float titleHeightPt,
                                        LineWrapper wrapper) {
        List<Block> blocks = new ArrayList<>();
        String who = title == null || title.trim().isEmpty()
                ? "Rozmówca" : title.trim();
        addWrapped(blocks, "Rozmowa: " + who, BLOCK_TITLE, -1,
                titleHeightPt, wrapper);
        if (address != null && !address.trim().isEmpty()) {
            addWrapped(blocks, "Numer: " + address.trim(), BLOCK_TEXT, -1,
                    lineHeightPt, wrapper);
        }
        addWrapped(blocks, "Wyeksportowano: " + formatDate(exportedAt)
                + " z aplikacji Wiadomości", BLOCK_TEXT, -1,
                lineHeightPt, wrapper);
        addWrapped(blocks, "Wiadomości: "
                + (entries == null ? 0 : entries.size()), BLOCK_TEXT, -1,
                lineHeightPt, wrapper);
        blocks.add(new Block(BLOCK_BLANK, "", -1, -1, 0, lineHeightPt,
                false));
        if (entries == null || entries.isEmpty()) {
            addWrapped(blocks, "Brak wiadomości w tej rozmowie.",
                    BLOCK_TEXT, -1, lineHeightPt, wrapper);
            return blocks;
        }
        for (int i = 0; i < entries.size(); i++) {
            Entry e = entries.get(i);
            List<String> header = wrapSafe(wrapper, headerLine(e, title),
                    BLOCK_HEADER);
            for (int j = 0; j < header.size(); j++) {
                blocks.add(new Block(BLOCK_HEADER, header.get(j), i, -1, 0,
                        lineHeightPt, j == header.size() - 1));
            }
            int embedded = embeddableImages(e);
            String body = pdfBodyText(e, embedded);
            if (!body.isEmpty()) {
                for (String part : body.split("\n", -1)) {
                    addWrapped(blocks, part, BLOCK_TEXT, i,
                            lineHeightPt, wrapper);
                }
            }
            for (int j = 0; j < e.images.size(); j++) {
                ImageRef img = e.images.get(j);
                if (img.broken) continue;
                float[] size = imageSizePt(img.width, img.height,
                        contentWidthPt, maxImageHeightPt);
                blocks.add(new Block(BLOCK_IMAGE, IMAGE_CAPTION, i, j,
                        size[0], size[1] + lineHeightPt + IMAGE_SPACING_PT,
                        false));
            }
            blocks.add(new Block(BLOCK_BLANK, "", i, -1, 0, lineHeightPt,
                    false));
        }
        return blocks;
    }

    private static void addWrapped(List<Block> blocks, String text, int kind,
                                   int entryIndex, float heightPt,
                                   LineWrapper wrapper) {
        for (String line : wrapSafe(wrapper, text, kind)) {
            blocks.add(new Block(kind, line, entryIndex, -1, 0, heightPt,
                    false));
        }
    }

    private static List<String> wrapSafe(LineWrapper wrapper, String text,
                                         int kind) {
        if (wrapper != null) {
            List<String> lines = wrapper.wrap(text, kind);
            if (lines != null && !lines.isEmpty()) return lines;
        }
        List<String> one = new ArrayList<>();
        one.add(text == null ? "" : text);
        return one;
    }

    /**
     * Paginacja bloków na strony o wysokości treści contentHeightPt.
     * Zasady: blok nie jest dzielony; pusty odstęp na górze strony
     * jest pomijany; nagłówek wiadomości (keepWithNext) przechodzi
     * na następną stronę razem z kolejnym blokiem, chyba że razem
     * nie mieszczą się nawet na pustej stronie (wtedy nagłówek
     * zostaje, a duży blok — np. zdjęcie — idzie na kolejną).
     * Zawsze zwraca co najmniej jedną stronę.
     */
    public static List<List<PlacedBlock>> paginate(List<Block> blocks,
                                                   float contentHeightPt) {
        List<List<PlacedBlock>> pages = new ArrayList<>();
        List<PlacedBlock> page = new ArrayList<>();
        pages.add(page);
        float limit = Math.max(1f, contentHeightPt);
        float y = 0f;
        if (blocks == null) return pages;
        for (int i = 0; i < blocks.size(); i++) {
            Block b = blocks.get(i);
            if (b.kind == BLOCK_BLANK && y == 0f) continue;
            float needed = b.heightPt;
            if (b.keepWithNext && i + 1 < blocks.size()) {
                float together = needed + blocks.get(i + 1).heightPt;
                if (together <= limit) needed = together;
            }
            if (y > 0f && y + needed > limit) {
                page = new ArrayList<>();
                pages.add(page);
                y = 0f;
                if (b.kind == BLOCK_BLANK) continue;
            }
            page.add(new PlacedBlock(b, y));
            y += b.heightPt;
        }
        // Ostatnia strona może zostać pusta tylko przy pustym planie;
        // paginate zawsze zwraca >= 1 stronę, a pusta ostatnia po
        // odstępie na końcu nie jest potrzebna.
        while (pages.size() > 1 && pages.get(pages.size() - 1).isEmpty()) {
            pages.remove(pages.size() - 1);
        }
        return pages;
    }

    /**
     * Zawija tekst do linii o maks. maxChars znakach, łamiąc na
     * spacjach; bardzo długie słowa (linki) są dzielone twardo.
     * Zachowuje istniejące znaki nowej linii.
     */
    public static List<String> wrap(String text, int maxChars) {
        List<String> out = new ArrayList<>();
        int limit = Math.max(8, maxChars);
        String safe = text == null ? "" : text;
        for (String paragraph : safe.split("\n", -1)) {
            if (paragraph.isEmpty()) {
                out.add("");
                continue;
            }
            String rest = paragraph;
            while (rest.length() > limit) {
                int cut = rest.lastIndexOf(' ', limit);
                if (cut <= 0) cut = limit; // długie słowo/link: twarde cięcie
                out.add(rest.substring(0, cut).trim());
                rest = rest.substring(cut).trim();
            }
            if (!rest.isEmpty() || out.isEmpty()) out.add(rest);
        }
        return out;
    }

    /**
     * Bezpieczna nazwa pliku eksportu, np.
     * „Rozmowa-Anna-Kowalska-2026-12-29.txt”. Polskie znaki zostają,
     * znaki niedozwolone w nazwach plików są usuwane.
     */
    public static String fileName(String title, String extension, long when) {
        String base = title == null ? "" : title.trim();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < base.length(); i++) {
            char c = base.charAt(i);
            if (Character.isLetterOrDigit(c) || c == '-' || c == '_') {
                sb.append(c);
            } else if (Character.isWhitespace(c)) {
                if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '-') {
                    sb.append('-');
                }
            }
            // Pozostałe znaki (/, :, +, …) pomijamy.
        }
        String name = sb.toString();
        while (name.endsWith("-")) name = name.substring(0, name.length() - 1);
        if (name.isEmpty()) name = "rozmowca";
        if (name.length() > 40) name = name.substring(0, 40);
        String day = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT)
                .format(new Date(when));
        String ext = extension == null ? "txt"
                : extension.replace(".", "").toLowerCase(Locale.ROOT);
        return "Rozmowa-" + name + "-" + day + "." + ext;
    }
}
