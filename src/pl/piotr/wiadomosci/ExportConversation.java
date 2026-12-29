package pl.piotr.wiadomosci;

import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;
import android.media.ExifInterface;
import android.net.Uri;
import android.provider.Telephony;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Eksport jednej rozmowy do TXT i PDF (v0.13.0, zdjęcia w PDF
 * v0.15.0), lokalnie, bez sieci. Miejsce zapisu wybiera
 * użytkownik (Storage Access Framework w ConversationActivity).
 * Format tekstu i plan PDF: ConversationExport (testowalny na
 * JVM). PDF: android.graphics.pdf.PdfDocument, A4, paginacja,
 * zawijanie wg szerokości czcionki, polskie znaki (czcionka
 * systemowa), numery stron. Zdjęcia MMS są osadzane jako obrazy
 * (skalowane do szerokości strony, dekodowane z próbkowaniem —
 * jedno naraz, bez OOM przy dużych zdjęciach); wideo, nagrania
 * i pliki zostają opisane tekstowo, tak jak w TXT.
 */
public final class ExportConversation {
    private ExportConversation() {}

    /** Wczytuje wszystkie wiadomości wątku rosnąco po dacie (wołać w tle). */
    public static List<ConversationExport.Entry> loadEntries(Context ctx,
                                                             long threadId) {
        List<ConversationExport.Entry> out = new ArrayList<>();
        if (threadId <= 0) return out;
        try {
            Cursor c = ctx.getContentResolver().query(Telephony.Sms.CONTENT_URI,
                    new String[]{Telephony.Sms.BODY, Telephony.Sms.DATE,
                            Telephony.Sms.TYPE},
                    Telephony.Sms.THREAD_ID + "=?",
                    new String[]{String.valueOf(threadId)},
                    Telephony.Sms.DATE + " ASC");
            if (c != null) {
                try {
                    while (c.moveToNext()) {
                        int type = c.getInt(2);
                        boolean outgoing = type == Telephony.Sms.MESSAGE_TYPE_SENT
                                || type == Telephony.Sms.MESSAGE_TYPE_OUTBOX
                                || type == Telephony.Sms.MESSAGE_TYPE_QUEUED;
                        out.add(new ConversationExport.Entry(c.getLong(1),
                                outgoing, false,
                                c.getString(0) == null ? "" : c.getString(0)));
                    }
                } finally { c.close(); }
            }
        } catch (Exception ignored) {}
        try {
            Cursor c = ctx.getContentResolver().query(Telephony.Mms.CONTENT_URI,
                    new String[]{Telephony.Mms._ID, Telephony.Mms.DATE,
                            Telephony.Mms.MESSAGE_BOX, Telephony.Mms.SUBJECT},
                    Telephony.Mms.THREAD_ID + "=?",
                    new String[]{String.valueOf(threadId)},
                    Telephony.Mms.DATE + " ASC");
            if (c != null) {
                try {
                    while (c.moveToNext()) {
                        long id = c.getLong(0);
                        int box = c.getInt(2);
                        boolean outgoing = box == Telephony.Mms.MESSAGE_BOX_SENT
                                || box == Telephony.Mms.MESSAGE_BOX_OUTBOX
                                || box == Telephony.Mms.MESSAGE_BOX_FAILED;
                        String subject = c.getString(3);
                        StringBuilder text = new StringBuilder();
                        if (subject != null && !subject.trim().isEmpty()) {
                            text.append(subject.trim());
                        }
                        ConversationExport.Entry e = new ConversationExport.Entry(
                                c.getLong(1) * 1000L, outgoing, true, "");
                        loadMmsParts(ctx, id, e, text);
                        e.text = text.toString();
                        out.add(e);
                    }
                } finally { c.close(); }
            }
        } catch (Exception ignored) {}
        Collections.sort(out, (a, b) -> Long.compare(a.date, b.date));
        return out;
    }

    private static void loadMmsParts(Context ctx, long mmsId,
                                     ConversationExport.Entry e,
                                     StringBuilder text) {
        try {
            Cursor c = ctx.getContentResolver().query(
                    Uri.parse("content://mms/part"),
                    new String[]{"_id", "ct", "text"}, "mid=?",
                    new String[]{String.valueOf(mmsId)}, "seq ASC");
            if (c != null) {
                try {
                    while (c.moveToNext()) {
                        long partId = c.getLong(0);
                        String ct = c.getString(1) == null ? "" : c.getString(1);
                        if (ct.startsWith("image/")) {
                            e.attachments.add("zdjęcie");
                            e.images.add(new ConversationExport.ImageRef(
                                    partId, ct));
                        } else if (ct.startsWith("video/")) {
                            e.attachments.add("wideo");
                        } else if (ct.startsWith("audio/")) {
                            e.attachments.add("nagranie głosowe");
                        } else if ("text/plain".equals(ct)) {
                            String t = c.getString(2);
                            if (t != null && !t.trim().isEmpty()) {
                                if (text.length() > 0) text.append('\n');
                                text.append(t.trim());
                            }
                        } else if (!ct.isEmpty()
                                && !"application/smil".equals(ct)) {
                            e.attachments.add("plik (" + ct + ")");
                        }
                    }
                } finally { c.close(); }
            }
        } catch (Exception ignored) {}
    }

    /** Zapisuje TXT (UTF-8). Wołać w tle; strumień zamyka wołający. */
    public static void writeTxt(OutputStream out, String title, String address,
                                List<ConversationExport.Entry> entries,
                                long exportedAt) throws Exception {
        out.write(ConversationExport.formatTxt(title, address, entries, exportedAt)
                .getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    /**
     * Zapisuje PDF A4 z paginacją i osadzonymi zdjęciami MMS.
     * Nagłówki wiadomości pogrubione, treść zawijana do szerokości
     * strony, stopka z numerem strony. Zdjęcia są skalowane do
     * szerokości treści (z limitem wysokości strony) i dekodowane
     * z próbkowaniem jedno naraz; nieczytelne zdjęcie zostaje jako
     * opis tekstowy i nie przerywa eksportu. Wołać w tle; strumień
     * zamyka wołający.
     */
    public static void writePdf(Context ctx, OutputStream out, String title,
                                String address,
                                List<ConversationExport.Entry> entries,
                                long exportedAt) throws Exception {
        final int pageW = 595;  // A4 w punktach
        final int pageH = 842;
        final int margin = 48;
        final float lineH = 15f;
        final float titleH = 22f;
        final float contentW = pageW - 2 * margin;
        final float contentH = pageH - 2 * margin;
        // Zdjęcie z podpisem ma zmieścić się na jednej stronie.
        final float maxImageH = contentH - lineH
                - ConversationExport.IMAGE_SPACING_PT;
        Paint body = new Paint(Paint.ANTI_ALIAS_FLAG);
        body.setColor(Color.rgb(20, 20, 20));
        body.setTextSize(11f);
        body.setTypeface(Typeface.DEFAULT);
        Paint bold = new Paint(body);
        bold.setTypeface(Typeface.DEFAULT_BOLD);
        Paint titlePaint = new Paint(bold);
        titlePaint.setTextSize(16f);
        Paint caption = new Paint(body);
        caption.setTextSize(9f);
        caption.setColor(Color.rgb(110, 110, 110));
        Paint footer = new Paint(caption);
        Paint imagePaint = new Paint(Paint.ANTI_ALIAS_FLAG
                | Paint.FILTER_BITMAP_FLAG);

        // Wymiary zdjęć z nagłówków plików (bez dekodowania pikseli);
        // bez kontekstu albo przy błędzie zdjęcie zostaje opisem.
        if (entries != null) {
            for (ConversationExport.Entry e : entries) {
                for (ConversationExport.ImageRef img : e.images) {
                    if (ctx == null) {
                        img.broken = true;
                    } else {
                        readImageBounds(ctx, img);
                    }
                }
            }
        }

        ConversationExport.LineWrapper wrapper = (text, kind) -> {
            Paint paint = kind == ConversationExport.BLOCK_TITLE
                    ? titlePaint
                    : kind == ConversationExport.BLOCK_HEADER ? bold : body;
            return wrapByWidth(text, paint, contentW);
        };
        List<ConversationExport.Block> blocks = ConversationExport.pdfBlocks(
                title, address, entries, exportedAt, contentW, maxImageH,
                lineH, titleH, wrapper);
        List<List<ConversationExport.PlacedBlock>> pages =
                ConversationExport.paginate(blocks, contentH);

        PdfDocument doc = new PdfDocument();
        try {
            for (int p = 0; p < pages.size(); p++) {
                PdfDocument.Page page = doc.startPage(
                        new PdfDocument.PageInfo.Builder(
                                pageW, pageH, p + 1).create());
                Canvas canvas = page.getCanvas();
                canvas.drawColor(Color.WHITE);
                for (ConversationExport.PlacedBlock placed : pages.get(p)) {
                    ConversationExport.Block b = placed.block;
                    float y = margin + placed.yPt;
                    switch (b.kind) {
                        case ConversationExport.BLOCK_TITLE:
                            canvas.drawText(b.text, margin, y + titleH - 6f,
                                    titlePaint);
                            break;
                        case ConversationExport.BLOCK_HEADER:
                            canvas.drawText(b.text, margin, y + lineH - 4f,
                                    bold);
                            break;
                        case ConversationExport.BLOCK_TEXT:
                            if (!b.text.isEmpty()) {
                                canvas.drawText(b.text, margin,
                                        y + lineH - 4f, body);
                            }
                            break;
                        case ConversationExport.BLOCK_IMAGE:
                            drawImageBlock(ctx, canvas, entries, b, margin,
                                    y, contentW, lineH, caption, imagePaint);
                            break;
                        default:
                            break; // BLOCK_BLANK: sam odstęp
                    }
                }
                drawFooter(canvas, footer, pageW, pageH, margin, p + 1);
                doc.finishPage(page);
            }
            doc.writeTo(out);
            out.flush();
        } finally {
            doc.close();
        }
    }

    /**
     * Zgodność ze starszym wywołaniem bez kontekstu: PDF powstaje,
     * ale zdjęcia MMS zostają opisane tekstowo (nie ma jak otworzyć
     * części MMS). Nowe wywołania powinny używać wersji z Context.
     */
    public static void writePdf(OutputStream out, String title, String address,
                                List<ConversationExport.Entry> entries,
                                long exportedAt) throws Exception {
        writePdf(null, out, title, address, entries, exportedAt);
    }

    /** Rysuje zdjęcie bloku (wyśrodkowane) z podpisem; błąd = ramka z opisem. */
    private static void drawImageBlock(Context ctx, Canvas canvas,
                                       List<ConversationExport.Entry> entries,
                                       ConversationExport.Block b,
                                       float margin, float y,
                                       float contentW, float lineH,
                                       Paint caption, Paint imagePaint) {
        float imageH = b.heightPt - lineH
                - ConversationExport.IMAGE_SPACING_PT;
        float x = margin + (contentW - b.widthPt) / 2f;
        Bitmap bmp = null;
        if (ctx != null && entries != null && b.entryIndex >= 0
                && b.entryIndex < entries.size()) {
            ConversationExport.Entry e = entries.get(b.entryIndex);
            if (b.imageIndex >= 0 && b.imageIndex < e.images.size()) {
                bmp = decodeImage(ctx, e.images.get(b.imageIndex),
                        b.widthPt);
            }
        }
        if (bmp != null) {
            try {
                canvas.drawBitmap(bmp, null,
                        new RectF(x, y, x + b.widthPt, y + imageH),
                        imagePaint);
            } finally {
                bmp.recycle();
            }
            canvas.drawText(b.text, x, y + imageH + lineH - 4f, caption);
        } else {
            // Dekodowanie nie powiodło się mimo poprawnych wymiarów:
            // ramka z opisem zamiast pustej dziury w dokumencie.
            Paint frame = new Paint(caption);
            frame.setStyle(Paint.Style.STROKE);
            canvas.drawRect(x, y, x + b.widthPt, y + imageH, frame);
            String note = "[Załącznik: zdjęcie — nie udało się osadzić]";
            float noteW = caption.measureText(note);
            canvas.drawText(note, x + Math.max(0f, (b.widthPt - noteW) / 2f),
                    y + imageH / 2f, caption);
        }
    }

    /**
     * Wymiary zdjęcia z nagłówka części MMS (+ orientacja EXIF:
     * zdjęcia obrócone o 90/270° mają zamienione boki). Błąd albo
     * brak wymiarów oznacza zdjęcie jako broken (opis w PDF).
     */
    private static void readImageBounds(Context ctx,
                                        ConversationExport.ImageRef img) {
        img.broken = false; // ponowny eksport tej samej listy wpisów
        Uri uri = Uri.parse("content://mms/part/" + img.partId);
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream in = ctx.getContentResolver()
                    .openInputStream(uri)) {
                if (in == null) {
                    img.broken = true;
                    return;
                }
                BitmapFactory.decodeStream(in, null, bounds);
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                img.broken = true;
                return;
            }
            img.width = bounds.outWidth;
            img.height = bounds.outHeight;
            if (swapsSides(readOrientation(ctx, uri))) {
                int tmp = img.width;
                img.width = img.height;
                img.height = tmp;
            }
        } catch (Exception e) {
            img.broken = true;
        }
    }

    /**
     * Dekoduje jedno zdjęcie MMS z próbkowaniem do rozmiaru w PDF
     * (ok. 144 dpi, maks. 1200 px szerokości) i stosuje orientację
     * EXIF. Zwraca null przy błędzie/OOM — eksport idzie dalej.
     * Wołający zwalnia bitmapę (recycle) po narysowaniu.
     */
    private static Bitmap decodeImage(Context ctx,
                                      ConversationExport.ImageRef img,
                                      float targetWidthPt) {
        Uri uri = Uri.parse("content://mms/part/" + img.partId);
        Bitmap bmp = null;
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = ConversationExport.decodeSampleSize(
                    img.width, img.height, targetWidthPt, 2f, 1200);
            try (InputStream in = ctx.getContentResolver()
                    .openInputStream(uri)) {
                if (in == null) return null;
                bmp = BitmapFactory.decodeStream(in, null, opts);
            }
            if (bmp == null) return null;
            int orientation = readOrientation(ctx, uri);
            Bitmap rotated = applyOrientation(bmp, orientation);
            if (rotated != bmp) bmp.recycle();
            return rotated;
        } catch (Exception e) {
            if (bmp != null) bmp.recycle();
            return null;
        } catch (OutOfMemoryError e) {
            if (bmp != null) bmp.recycle();
            return null;
        }
    }

    private static int readOrientation(Context ctx, Uri uri) {
        try (InputStream in = ctx.getContentResolver().openInputStream(uri)) {
            if (in == null) return ExifInterface.ORIENTATION_NORMAL;
            return new ExifInterface(in).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL);
        } catch (Exception e) {
            return ExifInterface.ORIENTATION_NORMAL;
        }
    }

    private static boolean swapsSides(int orientation) {
        return orientation == ExifInterface.ORIENTATION_ROTATE_90
                || orientation == ExifInterface.ORIENTATION_ROTATE_270
                || orientation == ExifInterface.ORIENTATION_TRANSPOSE
                || orientation == ExifInterface.ORIENTATION_TRANSVERSE;
    }

    private static Bitmap applyOrientation(Bitmap bmp, int orientation) {
        Matrix m = new Matrix();
        switch (orientation) {
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
                m.setScale(-1, 1);
                break;
            case ExifInterface.ORIENTATION_ROTATE_180:
                m.setRotate(180);
                break;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL:
                m.setScale(1, -1);
                break;
            case ExifInterface.ORIENTATION_TRANSPOSE:
                m.setRotate(90);
                m.postScale(-1, 1);
                break;
            case ExifInterface.ORIENTATION_ROTATE_90:
                m.setRotate(90);
                break;
            case ExifInterface.ORIENTATION_TRANSVERSE:
                m.setRotate(270);
                m.postScale(-1, 1);
                break;
            case ExifInterface.ORIENTATION_ROTATE_270:
                m.setRotate(270);
                break;
            default:
                return bmp;
        }
        try {
            Bitmap out = Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(),
                    bmp.getHeight(), m, true);
            return out == null ? bmp : out;
        } catch (Exception e) {
            return bmp;
        } catch (OutOfMemoryError e) {
            return bmp;
        }
    }

    private static void drawFooter(Canvas canvas, Paint footer, int pageW,
                                   int pageH, int margin, int pageNo) {
        String text = "Wiadomości — eksport rozmowy · strona " + pageNo;
        float w = footer.measureText(text);
        canvas.drawText(text, (pageW - w) / 2f, pageH - margin / 2f, footer);
    }

    /** Zawija linię wg rzeczywistej szerokości czcionki (polskie znaki). */
    private static List<String> wrapByWidth(String text, Paint paint,
                                            float maxWidth) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            out.add("");
            return out;
        }
        String rest = text;
        while (!rest.isEmpty()) {
            int count = paint.breakText(rest, true, maxWidth, null);
            if (count >= rest.length()) {
                out.add(rest);
                break;
            }
            if (count <= 0) count = 1;
            int cut = rest.lastIndexOf(' ', count);
            if (cut <= 0) {
                out.add(rest.substring(0, count));
                rest = rest.substring(count).trim();
            } else {
                out.add(rest.substring(0, cut));
                rest = rest.substring(cut + 1).trim();
            }
        }
        if (out.isEmpty()) out.add("");
        return out;
    }
}
