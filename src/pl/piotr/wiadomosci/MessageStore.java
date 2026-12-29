package pl.piotr.wiadomosci;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.Telephony;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Przechwytywanie wiadomości z systemowej bazy SMS/MMS do modelu kopii
 * (BackupFormat) i przywracanie ich z powrotem — używane przez kosz,
 * automatyczną kopię zapasową oraz import/eksport.
 * Przywracanie pomija duplikaty (ta sama wiadomość już w telefonie).
 */
public final class MessageStore {
    private MessageStore() {}

    public static final class RestoreResult {
        public int imported;
        public int skipped;
    }

    // ------------------------------------------------------------------
    // Przechwytywanie (provider -> model)
    // ------------------------------------------------------------------

    /**
     * Wszystkie SMS-y i MMS-y z telefonu (do kopii zapasowej/eksportu).
     * W przeciwieństwie do przechwytywania do kosza błąd odczytu
     * (brak uprawnień/roli, błąd providera) jest zgłaszany wyjątkiem,
     * a nie pustą listą — inaczej pusta kopia wypierałaby dobre kopie
     * w rotacji (H6).
     */
    public static BackupFormat.Backup captureAll(Context ctx) {
        BackupFormat.Backup b = new BackupFormat.Backup();
        b.exportedAt = System.currentTimeMillis();
        captureSms(ctx, null, null, b.sms, true);
        captureMms(ctx, null, null, b.mms, true);
        return b;
    }

    /** Cała rozmowa (wątek) do kosza. */
    public static void captureThread(Context ctx, long threadId,
                                     List<BackupFormat.SmsMsg> smsOut,
                                     List<BackupFormat.MmsMsg> mmsOut) {
        String[] args = {String.valueOf(threadId)};
        captureSms(ctx, Telephony.Sms.THREAD_ID + "=?", args, smsOut, false);
        captureMms(ctx, Telephony.Mms.THREAD_ID + "=?", args, mmsOut, false);
    }

    /** Pojedyncza wiadomość do kosza. */
    public static void captureMessage(Context ctx, boolean isMms, long id,
                                      List<BackupFormat.SmsMsg> smsOut,
                                      List<BackupFormat.MmsMsg> mmsOut) {
        String[] args = {String.valueOf(id)};
        if (isMms) {
            captureMms(ctx, Telephony.Mms._ID + "=?", args, mmsOut, false);
        } else {
            captureSms(ctx, Telephony.Sms._ID + "=?", args, smsOut, false);
        }
    }

    private static void captureSms(Context ctx, String where, String[] args,
                                   List<BackupFormat.SmsMsg> out,
                                   boolean strict) {
        try {
            Cursor c = ctx.getContentResolver().query(Telephony.Sms.CONTENT_URI,
                    new String[]{Telephony.Sms.ADDRESS, Telephony.Sms.BODY,
                            Telephony.Sms.DATE, Telephony.Sms.TYPE, Telephony.Sms.READ},
                    where, args, Telephony.Sms.DATE + " ASC");
            if (c == null && strict) {
                throw new IllegalStateException(
                        "nie udało się odczytać SMS-ów (brak uprawnień"
                                + " albo roli domyślnej aplikacji SMS)");
            }
            if (c != null) {
                try {
                    while (c.moveToNext()) {
                        BackupFormat.SmsMsg s = new BackupFormat.SmsMsg();
                        s.address = c.getString(0) == null ? "" : c.getString(0);
                        s.body = c.getString(1) == null ? "" : c.getString(1);
                        s.date = c.getLong(2);
                        s.type = c.getInt(3);
                        s.read = c.getInt(4);
                        out.add(s);
                    }
                } finally { c.close(); }
            }
        } catch (Exception e) {
            if (strict) {
                throw new IllegalStateException(
                        "błąd odczytu wiadomości do kopii: "
                                + e.getMessage(), e);
            }
        }
    }

    private static void captureMms(Context ctx, String where, String[] args,
                                   List<BackupFormat.MmsMsg> out,
                                   boolean strict) {
        try {
            Cursor c = ctx.getContentResolver().query(Telephony.Mms.CONTENT_URI,
                    new String[]{Telephony.Mms._ID, Telephony.Mms.DATE,
                            Telephony.Mms.MESSAGE_BOX, Telephony.Mms.SUBJECT,
                            Telephony.Mms.READ},
                    where, args, Telephony.Mms.DATE + " ASC");
            if (c == null && strict) {
                throw new IllegalStateException(
                        "nie udało się odczytać MMS-ów (brak uprawnień"
                                + " albo roli domyślnej aplikacji SMS)");
            }
            if (c != null) {
                try {
                    while (c.moveToNext()) {
                        long id = c.getLong(0);
                        BackupFormat.MmsMsg m = new BackupFormat.MmsMsg();
                        m.date = c.getLong(1) * 1000L; // MMS: sekundy -> ms
                        m.box = c.getInt(2);
                        m.subject = c.getString(3) == null ? "" : c.getString(3);
                        m.read = c.getInt(4);
                        m.address = mmsOtherParty(ctx, id, m.outgoing(), strict);
                        captureMmsParts(ctx, id, m, strict);
                        out.add(m);
                    }
                } finally { c.close(); }
            }
        } catch (Exception e) {
            if (strict) {
                throw new IllegalStateException(
                        "błąd odczytu wiadomości do kopii: "
                                + e.getMessage(), e);
            }
        }
    }

    /** Druga strona MMS-a z tabeli addr (137=From, 151=To, bez własnego tokenu). */
    private static String mmsOtherParty(Context ctx, long mmsId,
                                        boolean outgoing, boolean strict) {
        List<String> from = new ArrayList<>();
        List<String> to = new ArrayList<>();
        try {
            Cursor c = ctx.getContentResolver().query(
                    Uri.parse("content://mms/" + mmsId + "/addr"),
                    new String[]{"address", "type"}, null, null, null);
            if (c != null) {
                try {
                    while (c.moveToNext()) {
                        String addr = c.getString(0);
                        int type = c.getInt(1);
                        if (addr == null || addr.trim().isEmpty()
                                || addr.contains("insert-address-token")) continue;
                        if (type == 137) from.add(addr.trim());
                        else if (type == 151) to.add(addr.trim());
                    }
                } finally { c.close(); }
            }
        } catch (Exception e) {
            if (strict) {
                throw new IllegalStateException(
                        "błąd odczytu wiadomości do kopii: "
                                + e.getMessage(), e);
            }
        }
        List<String> pick = outgoing ? (to.isEmpty() ? from : to)
                : (from.isEmpty() ? to : from);
        StringBuilder sb = new StringBuilder();
        for (String a : pick) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(a);
        }
        return sb.toString();
    }

    private static void captureMmsParts(Context ctx, long mmsId,
                                        BackupFormat.MmsMsg m, boolean strict) {
        try {
            Cursor c = ctx.getContentResolver().query(Uri.parse("content://mms/part"),
                    new String[]{"_id", "ct", "name", "text"},
                    "mid=?", new String[]{String.valueOf(mmsId)}, "seq ASC");
            if (c != null) {
                try {
                    while (c.moveToNext()) {
                        long partId = c.getLong(0);
                        String ct = c.getString(1) == null ? "" : c.getString(1);
                        if ("application/smil".equals(ct)) continue; // układ, nie treść
                        BackupFormat.Part p = new BackupFormat.Part();
                        p.contentType = ct.isEmpty() ? "application/octet-stream" : ct;
                        p.name = c.getString(2) == null ? "" : c.getString(2);
                        String text = c.getString(3);
                        if (ct.startsWith("text/") && text != null) {
                            p.text = text;
                        } else {
                            p.data = readPartBytes(ctx,
                                    Uri.parse("content://mms/part/" + partId));
                            if (p.data == null) {
                                if (strict) {
                                    throw new IllegalStateException(
                                            "nie udało się odczytać"
                                                    + " załącznika MMS");
                                }
                                p.data = new byte[0];
                            }
                            // Operator czasem gubi typ części (octet-stream):
                            // rozpoznajemy go po sygnaturze, żeby kopia/kosz
                            // zachowały np. video/mp4, a nie nieznany załącznik.
                            if ("application/octet-stream".equals(p.contentType)
                                    && p.data != null && p.data.length > 0) {
                                String sniffed = MmsPdu.sniffMediaType(p.data, p.name);
                                if (sniffed != null) p.contentType = sniffed;
                            }
                            // Część tekstowa zapisana jako plik (bez kolumny text).
                            if (ct.startsWith("text/") && p.data.length > 0) {
                                p.text = new String(p.data,
                                        java.nio.charset.StandardCharsets.UTF_8);
                                p.data = null;
                            }
                        }
                        m.parts.add(p);
                    }
                } finally { c.close(); }
            }
        } catch (Exception e) {
            if (strict) {
                throw new IllegalStateException(
                        "błąd odczytu wiadomości do kopii: "
                                + e.getMessage(), e);
            }
        }
    }

    private static byte[] readPartBytes(Context ctx, Uri uri) {
        try (InputStream in = ctx.getContentResolver().openInputStream(uri)) {
            if (in == null) return null;
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------------
    // Przywracanie (model -> provider), bez duplikatów
    // ------------------------------------------------------------------

    /** Przywraca listy SMS/MMS; zwraca, ile wstawiono, a ile pominięto. */
    public static RestoreResult restore(Context ctx, List<BackupFormat.SmsMsg> sms,
                                        List<BackupFormat.MmsMsg> mms) {
        RestoreResult r = new RestoreResult();
        for (BackupFormat.SmsMsg s : sms) {
            if (restoreSms(ctx, s)) r.imported++; else r.skipped++;
        }
        for (BackupFormat.MmsMsg m : mms) {
            if (restoreMms(ctx, m)) r.imported++; else r.skipped++;
        }
        return r;
    }

    private static boolean restoreSms(Context ctx, BackupFormat.SmsMsg s) {
        try {
            if (s.address == null || s.address.trim().isEmpty()
                    || s.body == null || s.body.isEmpty()) return false;
            // Obrona w głąb przy imporcie (S4/S5): BackupFormat już
            // waliduje, ale restore woła też kosz.
            if (s.type < 1 || s.type > 6) return false;
            long date = s.date > 0 && s.date <= 4102444800000L
                    ? s.date : System.currentTimeMillis();
            if (existsSms(ctx, s.address, s.body, date)) return false;
            long threadId = threadIdFor(ctx, s.address);
            ContentValues v = new ContentValues();
            v.put(Telephony.Sms.ADDRESS, s.address);
            v.put(Telephony.Sms.BODY, s.body);
            v.put(Telephony.Sms.DATE, date);
            v.put(Telephony.Sms.READ, s.read == 0 ? 0 : 1);
            v.put(Telephony.Sms.SEEN, 1);
            v.put(Telephony.Sms.THREAD_ID, threadId);
            Uri box = s.outgoing()
                    ? Telephony.Sms.Sent.CONTENT_URI
                    : Telephony.Sms.Inbox.CONTENT_URI;
            return ctx.getContentResolver().insert(box, v) != null;
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean existsSms(Context ctx, String address, String body, long date) {
        try {
            Cursor c = ctx.getContentResolver().query(Telephony.Sms.CONTENT_URI,
                    new String[]{"_id"},
                    Telephony.Sms.ADDRESS + "=? AND " + Telephony.Sms.DATE + "=? AND "
                            + Telephony.Sms.BODY + "=?",
                    new String[]{address, String.valueOf(date), body}, null);
            if (c != null) {
                boolean exists = c.moveToFirst();
                c.close();
                return exists;
            }
        } catch (Exception ignored) {}
        return false;
    }

    private static boolean restoreMms(Context ctx, BackupFormat.MmsMsg m) {
        long mmsId = -1;
        try {
            if (m.address == null || m.address.trim().isEmpty()) return false;
            if (m.box < 1 || m.box > 5) return false;
            long dateMs = m.date > 0 && m.date <= 4102444800000L
                    ? m.date : System.currentTimeMillis();
            long dateSec = dateMs / 1000L;
            long threadId = threadIdFor(ctx, m.address);
            if (existsMms(ctx, threadId, dateSec, m)) return false;
            int box = m.outgoing()
                    ? Telephony.Mms.MESSAGE_BOX_SENT
                    : Telephony.Mms.MESSAGE_BOX_INBOX;
            ContentValues v = new ContentValues();
            v.put(Telephony.Mms.THREAD_ID, threadId);
            v.put(Telephony.Mms.DATE, dateSec);
            v.put(Telephony.Mms.MESSAGE_BOX, box);
            v.put(Telephony.Mms.READ, m.read == 0 ? 0 : 1);
            v.put(Telephony.Mms.SEEN, 1);
            v.put(Telephony.Mms.MESSAGE_TYPE,
                    m.outgoing() ? MmsPdu.TYPE_SEND_REQ : MmsPdu.TYPE_RETRIEVE_CONF);
            v.put(Telephony.Mms.MMS_VERSION, 0x12);
            v.put(Telephony.Mms.CONTENT_TYPE, "application/vnd.wap.multipart.related");
            if (m.subject != null && !m.subject.isEmpty()) {
                v.put(Telephony.Mms.SUBJECT, m.subject);
            }
            Uri inserted = ctx.getContentResolver().insert(Telephony.Mms.CONTENT_URI, v);
            if (inserted == null) return false;
            mmsId = Long.parseLong(inserted.getLastPathSegment());
            if (m.outgoing()) {
                MmsManager.insertAddress(ctx, mmsId, "insert-address-token", 137);
                for (String a : splitAddresses(m.address)) {
                    MmsManager.insertAddress(ctx, mmsId, a, 151);
                }
            } else {
                for (String a : splitAddresses(m.address)) {
                    MmsManager.insertAddress(ctx, mmsId, a, 137);
                }
                MmsManager.insertAddress(ctx, mmsId, "insert-address-token", 151);
            }
            int seq = 0;
            for (BackupFormat.Part p : m.parts) {
                if (seq >= BackupFormat.MAX_PARTS_PER_MMS) break;
                // Allowlista MIME i sanityzacja nazwy także tutaj (S5),
                // niezależnie od tego, skąd pochodzi model.
                String ct;
                if (p.isText()) {
                    ct = "text/plain";
                } else {
                    if (p.data != null
                            && p.data.length > BackupFormat.MAX_PART_BYTES) {
                        continue;
                    }
                    ct = BackupFormat.sanitizeMime(p.contentType, p.data);
                    if (ct == null) continue; // typ spoza allowlisty
                }
                String name = BackupFormat.sanitizePartName(p.name);
                if (name.isEmpty()) name = "czesc" + seq;
                MmsManager.insertPart(ctx, mmsId, ct, name,
                        p.isText() ? p.text : null,
                        p.isText() ? null : p.data, seq++);
            }
            if (seq == 0) {
                // Żadna część nie przeszła walidacji — nie zostawiamy
                // pustego MMS po imporcie.
                MmsManager.deleteMmsRow(ctx, mmsId);
                return false;
            }
            return true;
        } catch (Exception e) {
            // Integralność importu (v0.14.1): błąd adresu/części usuwa
            // niekompletny rekord zamiast zostawiać pusty MMS.
            MmsManager.deleteMmsRow(ctx, mmsId);
            return false;
        }
    }

    /** Duplikat MMS: ten sam wątek i sekunda oraz ta sama treść/części. */
    private static boolean existsMms(Context ctx, long threadId, long dateSec,
                                     BackupFormat.MmsMsg m) {
        try {
            Cursor c = ctx.getContentResolver().query(Telephony.Mms.CONTENT_URI,
                    new String[]{Telephony.Mms._ID, Telephony.Mms.SUBJECT},
                    Telephony.Mms.THREAD_ID + "=? AND " + Telephony.Mms.DATE + "=?",
                    new String[]{String.valueOf(threadId), String.valueOf(dateSec)}, null);
            if (c != null) {
                try {
                    while (c.moveToNext()) {
                        long id = c.getLong(0);
                        String subject = c.getString(1) == null ? "" : c.getString(1);
                        if (!subject.equals(m.subject == null ? "" : m.subject)) continue;
                        BackupFormat.MmsMsg existing = new BackupFormat.MmsMsg();
                        captureMmsParts(ctx, id, existing, false);
                        if (sameParts(existing.parts, m.parts)) return true;
                    }
                } finally { c.close(); }
            }
        } catch (Exception ignored) {}
        return false;
    }

    private static boolean sameParts(List<BackupFormat.Part> a,
                                     List<BackupFormat.Part> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            BackupFormat.Part x = a.get(i);
            BackupFormat.Part y = b.get(i);
            String xt = x.isText() ? x.text : null;
            String yt = y.isText() ? y.text : null;
            if (xt != null || yt != null) {
                if (xt == null || !xt.equals(yt)) return false;
            } else {
                int xl = x.data == null ? 0 : x.data.length;
                int yl = y.data == null ? 0 : y.data.length;
                if (xl != yl) return false;
                if (xl > 0 && !java.util.Arrays.equals(x.data, y.data)) return false;
            }
        }
        return true;
    }

    private static List<String> splitAddresses(String address) {
        List<String> out = new ArrayList<>();
        for (String a : address.split(",")) {
            if (!a.trim().isEmpty()) out.add(a.trim());
        }
        if (out.isEmpty()) out.add(address.trim());
        return out;
    }

    private static long threadIdFor(Context ctx, String address) {
        List<String> list = splitAddresses(address);
        if (list.size() == 1) {
            return Telephony.Threads.getOrCreateThreadId(ctx, list.get(0));
        }
        Set<String> set = new HashSet<>(list);
        return Telephony.Threads.getOrCreateThreadId(ctx, set);
    }
}
