import pl.piotr.wiadomosci.MmsPdu;
import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Random;

/** Testy parsera PDU MMS na JVM: notification-ind i retrieve-conf ze zdjęciem JPEG. */
public class MmsPduTest {
    static void check(boolean cond, String name) {
        if (!cond) throw new AssertionError("FAIL: " + name);
        System.out.println("OK: " + name);
    }
    static void text(ByteArrayOutputStream o, String s) {
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        o.write(b, 0, b.length); o.write(0);
    }
    static byte[] hex(String s) {
        String[] parts = s.trim().split("\\s+");
        byte[] out = new byte[parts.length];
        for (int i = 0; i < parts.length; i++) {
            out[i] = (byte) Integer.parseInt(parts[i], 16);
        }
        return out;
    }
    static String toHex(byte[] data) {
        StringBuilder sb = new StringBuilder();
        for (byte b : data) sb.append(String.format("%02X ", b & 0xFF));
        return sb.toString().trim();
    }
    static void valueLength(ByteArrayOutputStream o, int len) {
        if (len < 31) {
            o.write(len);
        } else {
            o.write(31);
            // uintvar
            int groups = 1;
            int v = len;
            while (v >= 0x80) { v >>= 7; groups++; }
            for (int i = groups - 1; i >= 0; i--) {
                int b = (len >> (7 * i)) & 0x7F;
                if (i > 0) b |= 0x80;
                o.write(b);
            }
        }
    }
    static void uintvar(ByteArrayOutputStream o, int value) {
        int groups = 1;
        int v = value;
        while (v >= 0x80) { v >>= 7; groups++; }
        for (int i = groups - 1; i >= 0; i--) {
            int b = (value >> (7 * i)) & 0x7F;
            if (i > 0) b |= 0x80;
            o.write(b);
        }
    }
    /** Integer-value WSP: short-integer dla <128, inaczej long-integer. */
    static void integerValue(ByteArrayOutputStream o, int value) {
        if (value < 128) {
            o.write(0x80 | value);
        } else {
            int bytes = value > 0xFFFF ? 3 : 2;
            o.write(bytes);
            for (int i = bytes - 1; i >= 0; i--) o.write((value >> (8 * i)) & 0xFF);
        }
    }
    /** PDU notification-ind z tematem jako encoded-string o danym MIBenum. */
    static byte[] subjectPdu(int mib, byte[] subjectBytes, int nulBytes) {
        ByteArrayOutputStream value = new ByteArrayOutputStream();
        integerValue(value, mib);
        value.write(subjectBytes, 0, subjectBytes.length);
        for (int i = 0; i < nulBytes; i++) value.write(0);
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(0x8C); o.write(130);
        o.write(0x98); text(o, "TXC");
        o.write(0x8D); o.write(0x92);
        o.write(0x96); // subject
        valueLength(o, value.size());
        o.write(value.toByteArray(), 0, value.size());
        return o.toByteArray();
    }
    /**
     * Retrieve-conf z jedną częścią tekstową. charsetMode:
     * 0 = parametr charset jako MIBenum, 1 = parametr charset jako nazwa,
     * 2 = typ jako tekst "text/plain; charset=<nazwa>".
     */
    static byte[] textPartPdu(int charsetMode, int mib, String charsetName,
                              byte[] textBytes) {
        ByteArrayOutputStream headers = new ByteArrayOutputStream();
        if (charsetMode == 2) {
            text(headers, "text/plain; charset=" + charsetName);
        } else {
            ByteArrayOutputStream ct = new ByteArrayOutputStream();
            ct.write(0x80 | 0x03); // text/plain
            ct.write(0x80 | 0x01); // parametr Charset
            if (charsetMode == 1) text(ct, charsetName);
            else integerValue(ct, mib);
            valueLength(headers, ct.size());
            headers.write(ct.toByteArray(), 0, ct.size());
        }
        headers.write(0x8E); text(headers, "tekst.txt");
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(0x8C); o.write(132);
        o.write(0x98); text(o, "TXT");
        o.write(0x8D); o.write(0x92);
        o.write(0x84); o.write(0x80 | 0x33); // multipart.related
        o.write(1); // jedna część
        // Długości nagłówków/danych części to uintvar (nie value-length).
        uintvar(o, headers.size());
        uintvar(o, textBytes.length);
        o.write(headers.toByteArray(), 0, headers.size());
        o.write(textBytes, 0, textBytes.length);
        return o.toByteArray();
    }
    public static void main(String[] args) throws Exception {
        // m-notification-ind z nieznanym polem przed content-location
        ByteArrayOutputStream n = new ByteArrayOutputStream();
        n.write(0x8C); n.write(130);                       // message-type
        n.write(0x98); text(n, "TX1");                     // transaction-id
        n.write(0x8D); n.write(0x92);                      // version
        n.write(0x89);                                     // from
        ByteArrayOutputStream from = new ByteArrayOutputStream();
        from.write(128); text(from, "+48600100200/TYPE=PLMN");
        n.write(from.size()); n.write(from.toByteArray());
        n.write(0xA0); n.write(0x81);                      // nieznane pole 0x20, short-int
        n.write(0x8E); n.write(2); n.write(0x01); n.write(0x00); // message-size 256
        n.write(0x83); text(n, "http://mms.orange.pl/abc"); // content-location
        MmsPdu.Parsed pn = MmsPdu.parse(n.toByteArray());
        check(pn.messageType == 130, "notification type");
        check("+48600100200".equals(pn.from), "notification from: " + pn.from);
        check("http://mms.orange.pl/abc".equals(pn.contentLocation), "content-location");
        check(pn.messageSize == 256, "message-size");

        // m-retrieve-conf: SMIL + tekst + JPEG oznaczony kodem WSP 0x1E
        byte[] jpeg = new byte[]{(byte)0xFF,(byte)0xD8,(byte)0xFF,(byte)0xE0,1,2,3,(byte)0xFF,(byte)0xD9};
        ByteArrayOutputStream r = new ByteArrayOutputStream();
        r.write(0x8C); r.write(132);
        r.write(0x98); text(r, "TX2");
        r.write(0x8D); r.write(0x92);
        r.write(0x89); r.write(from.size()); r.write(from.toByteArray());
        r.write(0x96); text(r, "Zdjecie");                 // subject
        r.write(0x84); r.write(0x80 | 0x33);               // content-type multipart.related
        r.write(3);                                        // 3 części
        // SMIL
        byte[] smil = "<smil/>".getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream h1 = new ByteArrayOutputStream();
        text(h1, "application/smil"); h1.write(0x8E); text(h1, "smil.xml");
        r.write(h1.size()); r.write(smil.length); r.write(h1.toByteArray()); r.write(smil);
        // tekst
        byte[] txt = "Czesc!".getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream h2 = new ByteArrayOutputStream();
        h2.write(3); h2.write(0x80|0x03); h2.write(0x80|0x01); h2.write(0x80|106);
        h2.write(0x8E); text(h2, "tekst.txt");
        r.write(h2.size()); r.write(txt.length); r.write(h2.toByteArray()); r.write(txt);
        // JPEG
        ByteArrayOutputStream h3 = new ByteArrayOutputStream();
        h3.write(0x80 | 0x1E); h3.write(0x8E); text(h3, "zdjecie.jpg");
        r.write(h3.size()); r.write(jpeg.length); r.write(h3.toByteArray()); r.write(jpeg);

        MmsPdu.Parsed pr = MmsPdu.parse(r.toByteArray());
        check(pr.messageType == 132, "retrieve type");
        check(pr.parts.size() == 3, "parts count " + pr.parts.size());
        check("Czesc!".equals(pr.textBody()), "text body");
        boolean img = false;
        for (MmsPdu.Part p : pr.parts) if ("image/jpeg".equals(p.contentType)) img = true;
        check(img, "jpeg part recognized");

        // JPEG oznaczony jako octet-stream rozpoznawany po sygnaturze
        byte[] pdu = r.toByteArray();
        for (int i = 0; i < pdu.length; i++) if ((pdu[i] & 0xFF) == (0x80|0x1E)) pdu[i] = (byte)(0x80|0x3F);
        MmsPdu.Parsed ps = MmsPdu.parse(pdu);
        boolean sniffed = false;
        for (MmsPdu.Part p : ps.parts) if ("image/jpeg".equals(p.contentType)) sniffed = true;
        check(sniffed, "jpeg sniffed from octet-stream");

        // Wysyłka wiadomości głosowej: buildSendReqMedia z audio/amr,
        // potem parsowanie własnego PDU (typ zapisany jako text-string).
        byte[] amr = new byte[]{'#','!','A','M','R','\n',1,2,3,4,5};
        byte[] send = MmsPdu.buildSendReqMedia("TX3", "+48600100200", "",
                "Posluchaj", amr, "audio/amr", "wiadomosc-glosowa.amr",
                "<glos>", false);
        MmsPdu.Parsed pv = MmsPdu.parse(send);
        boolean audio = false;
        for (MmsPdu.Part part : pv.parts) {
            if ("audio/amr".equals(part.contentType)
                    && part.data != null && part.data.length == amr.length) {
                audio = true;
            }
        }
        check(audio, "audio/amr part in send-req");
        check("Posluchaj".equals(pv.textBody()), "voice caption text");

        // Retrieve-conf z audio oznaczonym jako octet-stream: sygnatura AMR.
        ByteArrayOutputStream v = new ByteArrayOutputStream();
        v.write(0x8C); v.write(132);
        v.write(0x98); text(v, "TX4");
        v.write(0x8D); v.write(0x92);
        v.write(0x89); v.write(from.size()); v.write(from.toByteArray());
        v.write(0x84); v.write(0x80 | 0x33);
        v.write(1);
        ByteArrayOutputStream h4 = new ByteArrayOutputStream();
        h4.write(0x80 | 0x3F); h4.write(0x8E); text(h4, "glos.amr");
        v.write(h4.size()); v.write(amr.length); v.write(h4.toByteArray()); v.write(amr);
        MmsPdu.Parsed pr2 = MmsPdu.parse(v.toByteArray());
        check(pr2.parts.size() == 1
                && "audio/amr".equals(pr2.parts.get(0).contentType),
                "amr sniffed from octet-stream");
        // Wysyłka wideo: buildSendReqMedia z video/mp4, potem parsowanie
        // własnego PDU (typ jako text-string, SMIL z <video>).
        byte[] mp4 = new byte[]{0,0,0,24,'f','t','y','p','i','s','o','m',
                0,0,2,0,'i','s','o','m','a','v','c','1',1,2,3,4};
        byte[] sendVideo = MmsPdu.buildSendReqMedia("TX5", "+48600100200", "",
                "Zobacz wideo", mp4, "video/mp4", "wideo.mp4",
                "<wideo>", false);
        MmsPdu.Parsed pvid = MmsPdu.parse(sendVideo);
        boolean video = false;
        boolean smilVideo = false;
        for (MmsPdu.Part part : pvid.parts) {
            if ("video/mp4".equals(part.contentType) && part.isVideo()
                    && part.data != null && part.data.length == mp4.length) {
                video = true;
            }
            if ("application/smil".equals(part.contentType) && part.data != null
                    && new String(part.data, StandardCharsets.UTF_8)
                            .contains("<video")) {
                smilVideo = true;
            }
        }
        check(video, "video/mp4 part in send-req");
        check(smilVideo, "SMIL contains <video>");
        check("Zobacz wideo".equals(pvid.textBody()), "video caption text");

        // Retrieve-conf z wideo oznaczonym jako octet-stream: sygnatura
        // ftyp/isom rozpoznawana jako video/mp4 (nie audio/mp4!).
        ByteArrayOutputStream w = new ByteArrayOutputStream();
        w.write(0x8C); w.write(132);
        w.write(0x98); text(w, "TX6");
        w.write(0x8D); w.write(0x92);
        w.write(0x89); w.write(from.size()); w.write(from.toByteArray());
        w.write(0x84); w.write(0x80 | 0x33);
        w.write(1);
        ByteArrayOutputStream h5 = new ByteArrayOutputStream();
        h5.write(0x80 | 0x3F); h5.write(0x8E); text(h5, "film.mp4");
        w.write(h5.size()); w.write(mp4.length); w.write(h5.toByteArray()); w.write(mp4);
        MmsPdu.Parsed pr3 = MmsPdu.parse(w.toByteArray());
        check(pr3.parts.size() == 1
                && "video/mp4".equals(pr3.parts.get(0).contentType),
                "mp4 sniffed from octet-stream as video, not audio");

        // 3GP (brand 3gp4) i M4A (brand M4A ) rozróżniane po sygnaturze.
        byte[] gp = mp4.clone(); gp[8]='3'; gp[9]='g'; gp[10]='p'; gp[11]='4';
        byte[] send3gp = MmsPdu.buildSendReqMedia("TX7", "+48600100200", "",
                "", gp, "application/octet-stream", "film.3gp", "<wideo>", false);
        MmsPdu.Parsed p3gp = MmsPdu.parse(send3gp);
        boolean is3gp = false;
        for (MmsPdu.Part part : p3gp.parts) {
            if ("video/3gpp".equals(part.contentType)) is3gp = true;
        }
        check(is3gp, "3gp sniffed as video/3gpp");
        byte[] m4a = mp4.clone(); m4a[8]='M'; m4a[9]='4'; m4a[10]='A'; m4a[11]=' ';
        byte[] sendM4a = MmsPdu.buildSendReqMedia("TX8", "+48600100200", "",
                "", m4a, "application/octet-stream", "glos.m4a", "<glos>", false);
        MmsPdu.Parsed pm4a = MmsPdu.parse(sendM4a);
        boolean isM4aAudio = false;
        for (MmsPdu.Part part : pm4a.parts) {
            if ("audio/mp4".equals(part.contentType)) isM4aAudio = true;
            check(!part.isVideo(), "m4a is not video");
        }
        check(isM4aAudio, "m4a sniffed as audio/mp4");

        // --------------------------------------------------------------
        // A1: spreparowane nagłówki (audyt 0.13.1) — parse nie może
        // rzucać wyjątku ani cofać pozycji poniżej zera.
        // --------------------------------------------------------------
        MmsPdu.Parsed craftedFrom = MmsPdu.parse(
                hex("8C 82 89 1F 8F FF FF FF 70 80 2B 34 38 00"));
        check(craftedFrom != null && craftedFrom.messageType == 130,
                "crafted From huge length: no crash");
        check(craftedFrom.from != null && craftedFrom.from.contains("48"),
                "crafted From huge length: address clamped, from="
                        + craftedFrom.from);
        // Analogicznie Subject (0x96) i Content-Type (0x84).
        MmsPdu.Parsed craftedSubject = MmsPdu.parse(
                hex("8C 82 96 1F 8F FF FF FF 70 E9 48 65 6A 00"));
        check(craftedSubject != null && "Hej".equals(craftedSubject.subject),
                "crafted Subject huge length: subject=" + craftedSubject.subject);
        MmsPdu.Parsed craftedCt = MmsPdu.parse(
                hex("8C 84 84 1F 8F FF FF FF 70 B3 01 02 03"));
        check(craftedCt != null && craftedCt.messageType == 132,
                "crafted Content-Type huge length: no crash");
        // Maksymalny uintvar w długości From / Expiry / nieznanym polu.
        check(MmsPdu.parse(hex("8C 82 89 1F FF FF FF FF 7F 80 2B 34 38 00")) != null,
                "crafted From max uintvar: no crash");
        check(MmsPdu.parse(hex("8C 82 88 1F FF FF FF FF 7F 80 83 68 74 74 70 00")) != null,
                "crafted Expiry huge length: no crash");
        check(MmsPdu.parse(hex("8C 82 A0 1F FF FF FF FF 7F 01 02 03")) != null,
                "crafted unknown field huge length: no crash");
        // Część multipart o spreparowanych długościach nagłówków/danych.
        check(MmsPdu.parse(hex("8C 84 84 B3 01 FF FF FF FF 7F FF FF FF FF 7F 83 41 42")) != null,
                "crafted part lengths: no crash");
        check(MmsPdu.parse(hex("8C 84 84 B3 FF FF FF FF 7F 01 02 03")) != null,
                "crafted part count: no crash");
        // Puste/null/jednobajtowe PDU.
        check(MmsPdu.parse(null) != null, "parse null");
        check(MmsPdu.parse(new byte[0]) != null, "parse empty");
        for (int i = 0; i < 256; i++) {
            if (MmsPdu.parse(new byte[]{(byte) i}) == null) {
                throw new AssertionError("FAIL: parse single byte " + i);
            }
        }
        System.out.println("OK: parse all single bytes");
        // Każdy prefiks poprawnego retrieve-conf (ucięcia w każdym miejscu).
        byte[] validRetrieve = r.toByteArray();
        for (int len = 0; len <= validRetrieve.length; len++) {
            byte[] prefix = new byte[len];
            System.arraycopy(validRetrieve, 0, prefix, 0, len);
            if (MmsPdu.parse(prefix) == null) {
                throw new AssertionError("FAIL: parse prefix len=" + len);
            }
        }
        System.out.println("OK: parse all prefixes of valid PDU");

        // --------------------------------------------------------------
        // A4: charsety — temat (encoded-string) i tekst części
        // (parametr content-type) w ISO-8859-2, windows-1250, UTF-16.
        // Kody IANA: ISO-8859-2=5, windows-1250=2250, UTF-16BE=1013,
        // UTF-16LE=1014, UTF-16=1015; aliasy z audytu: 111, 2252,
        // 1017/1018 też muszą dekodować polskie znaki.
        // --------------------------------------------------------------
        String polish = "Zażółć gęślą jaźń";
        Charset iso2 = Charset.forName("ISO-8859-2");
        Charset win1250 = Charset.forName("windows-1250");
        check(polish.equals(MmsPdu.parse(subjectPdu(5,
                polish.getBytes(iso2), 1)).subject),
                "subject ISO-8859-2 (MIB 5)");
        check(polish.equals(MmsPdu.parse(subjectPdu(111,
                polish.getBytes(iso2), 1)).subject),
                "subject ISO-8859-2 alias (MIB 111)");
        check(polish.equals(MmsPdu.parse(subjectPdu(2250,
                polish.getBytes(win1250), 1)).subject),
                "subject windows-1250 (MIB 2250)");
        check(polish.equals(MmsPdu.parse(subjectPdu(2252,
                polish.getBytes(win1250), 1)).subject),
                "subject windows-1250 alias (MIB 2252)");
        check(polish.equals(MmsPdu.parse(subjectPdu(1013,
                polish.getBytes(StandardCharsets.UTF_16BE), 2)).subject),
                "subject UTF-16BE (MIB 1013)");
        check(polish.equals(MmsPdu.parse(subjectPdu(1014,
                polish.getBytes(StandardCharsets.UTF_16LE), 2)).subject),
                "subject UTF-16LE (MIB 1014)");
        check(polish.equals(MmsPdu.parse(subjectPdu(1015,
                polish.getBytes(StandardCharsets.UTF_16), 2)).subject),
                "subject UTF-16 with BOM (MIB 1015)");
        check(polish.equals(MmsPdu.parse(subjectPdu(1017,
                polish.getBytes(StandardCharsets.UTF_16BE), 2)).subject),
                "subject UTF-16 alias (MIB 1017)");
        check(polish.equals(MmsPdu.parse(subjectPdu(1018,
                polish.getBytes(StandardCharsets.UTF_16BE), 2)).subject),
                "subject UTF-16 alias (MIB 1018)");
        check(polish.equals(MmsPdu.parse(subjectPdu(106,
                polish.getBytes(StandardCharsets.UTF_8), 1)).subject),
                "subject UTF-8 (MIB 106)");
        check("Café".equals(MmsPdu.parse(subjectPdu(4,
                "Café".getBytes(Charset.forName("ISO-8859-1")), 1)).subject),
                "subject ISO-8859-1 (MIB 4)");
        // Nieznany charset: fallback UTF-8, bez crasha.
        check(polish.equals(MmsPdu.parse(subjectPdu(9999,
                polish.getBytes(StandardCharsets.UTF_8), 1)).subject),
                "subject unknown charset fallback UTF-8");
        // Tekst części wg parametru charset content-type.
        check(polish.equals(MmsPdu.parse(textPartPdu(0, 5, null,
                polish.getBytes(iso2))).textBody()),
                "text part ISO-8859-2 (MIB 5)");
        check(polish.equals(MmsPdu.parse(textPartPdu(0, 111, null,
                polish.getBytes(iso2))).textBody()),
                "text part ISO-8859-2 alias (MIB 111)");
        check(polish.equals(MmsPdu.parse(textPartPdu(0, 2250, null,
                polish.getBytes(win1250))).textBody()),
                "text part windows-1250 (MIB 2250)");
        check(polish.equals(MmsPdu.parse(textPartPdu(0, 2252, null,
                polish.getBytes(win1250))).textBody()),
                "text part windows-1250 alias (MIB 2252)");
        check(polish.equals(MmsPdu.parse(textPartPdu(0, 1013, null,
                polish.getBytes(StandardCharsets.UTF_16BE))).textBody()),
                "text part UTF-16BE (MIB 1013)");
        check(polish.equals(MmsPdu.parse(textPartPdu(0, 1014, null,
                polish.getBytes(StandardCharsets.UTF_16LE))).textBody()),
                "text part UTF-16LE (MIB 1014)");
        check(polish.equals(MmsPdu.parse(textPartPdu(1, -1, "iso-8859-2",
                polish.getBytes(iso2))).textBody()),
                "text part charset name iso-8859-2");
        check(polish.equals(MmsPdu.parse(textPartPdu(2, -1, "windows-1250",
                polish.getBytes(win1250))).textBody()),
                "text part text/plain; charset=windows-1250");
        check(polish.equals(MmsPdu.parse(textPartPdu(0, 9999, null,
                polish.getBytes(StandardCharsets.UTF_8))).textBody()),
                "text part unknown charset fallback UTF-8");

        // --------------------------------------------------------------
        // v0.14.1: typy MMS osobno — raporty doręczenia/odczytu nie są
        // nowym MMS do pobrania; status/expiry parsowane; notifyresp
        // i acknowledge budowane poprawnie; walidacja kompletności.
        // --------------------------------------------------------------
        // m-delivery-ind: typ, message-id, odbiorca (To), data, status.
        ByteArrayOutputStream d = new ByteArrayOutputStream();
        d.write(0x8C); d.write(134);                       // m-delivery-ind
        d.write(0x8D); d.write(0x92);                      // version
        d.write(0x8B); text(d, "MSGID-1");                 // message-id
        d.write(0x97); text(d, "+48600100200/TYPE=PLMN");  // to (odbiorca)
        d.write(0x85); d.write(4);                         // date (long-int)
        d.write(0x67); d.write(0x00); d.write(0x00); d.write(0x00);
        d.write(0x95); d.write(129);                       // status: Retrieved
        MmsPdu.Parsed pd = MmsPdu.parse(d.toByteArray());
        check(pd.messageType == MmsPdu.TYPE_DELIVERY_IND, "delivery-ind type");
        check(MmsPdu.isReportType(pd.messageType), "delivery-ind is report");
        check("MSGID-1".equals(pd.messageId), "delivery-ind message-id");
        check("+48600100200".equals(pd.to), "delivery-ind to: " + pd.to);
        check(pd.status == MmsPdu.STATUS_RETRIEVED, "delivery-ind status retrieved");
        check(pd.contentLocation.isEmpty(), "delivery-ind no content-location");

        // m-read-orig-ind: read-status Read.
        ByteArrayOutputStream ro = new ByteArrayOutputStream();
        ro.write(0x8C); ro.write(135);                     // m-read-orig-ind
        ro.write(0x8D); ro.write(0x92);
        ro.write(0x8B); text(ro, "MSGID-1");
        ro.write(0x97); text(ro, "+48600100200/TYPE=PLMN");
        ro.write(0x9B); ro.write(128);                     // read-status: Read
        MmsPdu.Parsed pro = MmsPdu.parse(ro.toByteArray());
        check(pro.messageType == MmsPdu.TYPE_READ_ORIG_IND, "read-orig type");
        check(MmsPdu.isReportType(pro.messageType), "read-orig is report");
        check(pro.readStatus == MmsPdu.READ_STATUS_READ, "read-orig status read");
        check(!MmsPdu.isReportType(MmsPdu.TYPE_NOTIFICATION_IND),
                "notification is not report");
        check(!MmsPdu.isReportType(MmsPdu.TYPE_RETRIEVE_CONF),
                "retrieve-conf is not report");

        // Notification z expiry względnym (129 + long-int sekund)
        // i bezwzględnym (128 + data epoki).
        ByteArrayOutputStream ne = new ByteArrayOutputStream();
        ne.write(0x8C); ne.write(130);
        ne.write(0x98); text(ne, "TXE");
        ne.write(0x8D); ne.write(0x92);
        ne.write(0x88);                                    // expiry
        ByteArrayOutputStream expRel = new ByteArrayOutputStream();
        expRel.write(129); expRel.write(2);
        expRel.write(0x0E); expRel.write(0x10);            // 3600 s
        ne.write(expRel.size()); ne.write(expRel.toByteArray());
        ne.write(0x83); text(ne, "http://mms.example.pl/x");
        MmsPdu.Parsed pne = MmsPdu.parse(ne.toByteArray());
        check(pne.expiryRelativeSec == 3600, "expiry relative 3600: "
                + pne.expiryRelativeSec);
        check(pne.expiryEpochMs(1_000_000L) == 1_000_000L + 3600_000L,
                "expiry epoch from relative");
        ByteArrayOutputStream na = new ByteArrayOutputStream();
        na.write(0x8C); na.write(130);
        na.write(0x98); text(na, "TXA");
        na.write(0x8D); na.write(0x92);
        na.write(0x88);
        ByteArrayOutputStream expAbs = new ByteArrayOutputStream();
        expAbs.write(128); expAbs.write(4);
        expAbs.write(0x67); expAbs.write(0x00); expAbs.write(0x00); expAbs.write(0x00);
        na.write(expAbs.size()); na.write(expAbs.toByteArray());
        na.write(0x83); text(na, "http://mms.example.pl/y");
        MmsPdu.Parsed pna = MmsPdu.parse(na.toByteArray());
        check(pna.expiryAbsoluteSec == 0x67000000L, "expiry absolute");
        check(pna.expiryEpochMs(123L) == 0x67000000L * 1000L,
                "expiry epoch from absolute");

        // Cc/Bcc nie rozjeżdżają parsera (content-location po nich czytelne).
        ByteArrayOutputStream cc = new ByteArrayOutputStream();
        cc.write(0x8C); cc.write(130);
        cc.write(0x98); text(cc, "TXCC");
        cc.write(0x8D); cc.write(0x92);
        cc.write(0x82); text(cc, "+48111222333/TYPE=PLMN"); // Cc
        cc.write(0x81); text(cc, "+48444555666/TYPE=PLMN"); // Bcc
        cc.write(0x83); text(cc, "http://mms.example.pl/cc");
        check("http://mms.example.pl/cc".equals(
                MmsPdu.parse(cc.toByteArray()).contentLocation),
                "cc/bcc skipped, location intact");

        // m-notifyresp-ind / m-acknowledge-ind: budowa i parsowanie zwrotne.
        MmsPdu.Parsed pnr = MmsPdu.parse(MmsPdu.buildNotifyRespInd(
                "TXE", MmsPdu.STATUS_DEFERRED, false));
        check(pnr.messageType == MmsPdu.TYPE_NOTIFYRESP_IND, "notifyresp type");
        check("TXE".equals(pnr.transactionId), "notifyresp transaction-id");
        check(pnr.status == MmsPdu.STATUS_DEFERRED, "notifyresp deferred");
        check(pnr.reportAllowed == 129, "notifyresp report not allowed");
        MmsPdu.Parsed pak = MmsPdu.parse(MmsPdu.buildAcknowledgeInd("TXE", false));
        check(pak.messageType == MmsPdu.TYPE_ACKNOWLEDGE_IND, "ack type");
        check("TXE".equals(pak.transactionId), "ack transaction-id");
        check(pak.reportAllowed == 129, "ack report not allowed");

        // Walidacja kompletności/typu przed zapisem (integralność).
        byte[] validTextRetrieve = textPartPdu(0, 106, null,
                "Czesc".getBytes(StandardCharsets.UTF_8));
        check(MmsPdu.validateRetrieveConf(MmsPdu.parse(validTextRetrieve),
                validTextRetrieve.length) == null, "validate ok retrieve-conf");
        check(MmsPdu.validateRetrieveConf(pd, d.size()) != null,
                "validate rejects delivery-ind as content");
        check(MmsPdu.validateRetrieveConf(MmsPdu.parse(new byte[0]), 0) != null,
                "validate rejects empty pdu");
        // Ucięta część: deklarowana długość danych większa niż PDU.
        ByteArrayOutputStream tr = new ByteArrayOutputStream();
        tr.write(0x8C); tr.write(132);
        tr.write(0x98); text(tr, "TXT");
        tr.write(0x8D); tr.write(0x92);
        tr.write(0x84); tr.write(0x80 | 0x33);
        tr.write(1);
        ByteArrayOutputStream th = new ByteArrayOutputStream();
        th.write(0x80 | 0x1E); th.write(0x8E); text(th, "zdjecie.jpg");
        uintvar(tr, th.size());
        uintvar(tr, 100000);                               // deklarowane 100 KB
        tr.write(th.toByteArray());
        tr.write(jpeg);                                    // a jest 9 bajtów
        MmsPdu.Parsed ptr = MmsPdu.parse(tr.toByteArray());
        check(ptr.truncated, "truncated part detected");
        check(MmsPdu.validateRetrieveConf(ptr, tr.size()) != null,
                "validate rejects truncated retrieve-conf");
        // Brak części (count=0) i strona błędu HTML zamiast MMS.
        ByteArrayOutputStream empty = new ByteArrayOutputStream();
        empty.write(0x8C); empty.write(132);
        empty.write(0x98); text(empty, "TX0");
        empty.write(0x8D); empty.write(0x92);
        empty.write(0x84); empty.write(0x80 | 0x33);
        empty.write(0);
        check(MmsPdu.validateRetrieveConf(MmsPdu.parse(empty.toByteArray()),
                empty.size()) != null, "validate rejects zero parts");
        ByteArrayOutputStream html = new ByteArrayOutputStream();
        html.write(0x8C); html.write(132);
        html.write(0x98); text(html, "TXH");
        html.write(0x8D); html.write(0x92);
        html.write(0x84); text(html, "text/html");
        byte[] htmlBody = "<html>blad</html>".getBytes(StandardCharsets.UTF_8);
        html.write(htmlBody);
        check(MmsPdu.validateRetrieveConf(MmsPdu.parse(html.toByteArray()),
                html.size()) != null, "validate rejects text/html error page");
        // Jednokzęściowy retrieve-conf (sam text/plain bez multipart).
        ByteArrayOutputStream single = new ByteArrayOutputStream();
        single.write(0x8C); single.write(132);
        single.write(0x98); text(single, "TXS");
        single.write(0x8D); single.write(0x92);
        single.write(0x84); single.write(0x80 | 0x03);     // text/plain
        single.write("Sam tekst".getBytes(StandardCharsets.UTF_8));
        MmsPdu.Parsed psingle = MmsPdu.parse(single.toByteArray());
        check("Sam tekst".equals(psingle.textBody()),
                "single-part text retrieve-conf: " + psingle.textBody());
        check(MmsPdu.validateRetrieveConf(psingle, single.size()) == null,
                "validate ok single-part");

        // --------------------------------------------------------------
        // A1: fuzz deterministyczny — 200 tys. losowych PDU (czysty
        // los, mutacje poprawnego PDU i bajty z puli kodów nagłówków).
        // parse nie może rzucić niekontrolowanego wyjątku, a części
        // nie mogą przekraczać rozmiaru wejścia.
        // --------------------------------------------------------------
        Random fuzz = new Random(20261229L);
        byte[] pool = new byte[]{
                (byte) 0x8C, (byte) 0x82, (byte) 0x84, (byte) 0x89,
                (byte) 0x96, (byte) 0x98, (byte) 0x8D, (byte) 0x83,
                (byte) 0x8E, (byte) 0x97, (byte) 0x88, (byte) 0xA0,
                (byte) 0xB3, (byte) 0xC0, (byte) 0xE9, (byte) 0xFF,
                (byte) 0x80, 0x1F, 0x00, 0x01, 0x02, 0x03, 0x2B,
                0x34, 0x38, 0x41, 0x7F, (byte) 0x92};
        int fuzzTotal = 200000;
        for (int i = 0; i < fuzzTotal; i++) {
            byte[] fuzzPdu;
            int mode = i % 3;
            if (mode == 0) {
                fuzzPdu = new byte[fuzz.nextInt(65)];
                fuzz.nextBytes(fuzzPdu);
            } else if (mode == 1) {
                fuzzPdu = validRetrieve.clone();
                int mutations = 1 + fuzz.nextInt(8);
                for (int m = 0; m < mutations && fuzzPdu.length > 0; m++) {
                    fuzzPdu[fuzz.nextInt(fuzzPdu.length)] = (byte) fuzz.nextInt(256);
                }
                if (fuzz.nextBoolean() && fuzzPdu.length > 0) {
                    byte[] truncated = new byte[fuzz.nextInt(fuzzPdu.length + 1)];
                    System.arraycopy(fuzzPdu, 0, truncated, 0, truncated.length);
                    fuzzPdu = truncated;
                }
            } else {
                fuzzPdu = new byte[fuzz.nextInt(49)];
                for (int j = 0; j < fuzzPdu.length; j++) {
                    fuzzPdu[j] = pool[fuzz.nextInt(pool.length)];
                }
            }
            MmsPdu.Parsed parsed;
            try {
                parsed = MmsPdu.parse(fuzzPdu);
            } catch (Throwable t) {
                throw new AssertionError("FAIL: fuzz i=" + i + " pdu="
                        + toHex(fuzzPdu), t);
            }
            if (parsed == null || parsed.parts.size() > 64) {
                throw new AssertionError("FAIL: fuzz result i=" + i
                        + " pdu=" + toHex(fuzzPdu));
            }
            for (MmsPdu.Part part : parsed.parts) {
                if (part.data != null && part.data.length > fuzzPdu.length) {
                    throw new AssertionError("FAIL: fuzz part size i=" + i
                            + " pdu=" + toHex(fuzzPdu));
                }
            }
            parsed.textBody(); // też nie może rzucać
        }
        System.out.println("OK: fuzz " + fuzzTotal + " random PDU, no exceptions");


        // --- MMS grupowy: wielu adresatów To/Cc, wiele załączników ---
        java.util.List<String> groupTo = new java.util.ArrayList<>();
        groupTo.add("+48111222333");
        groupTo.add(" +48444555666 ");
        groupTo.add("+48111222333"); // duplikat do usunięcia
        java.util.List<String> groupCc = new java.util.ArrayList<>();
        groupCc.add("+48777888999");
        groupCc.add("+48111222333"); // duplikat względem To
        byte[] pdfBytes = "%PDF-1.4 fake".getBytes(StandardCharsets.US_ASCII);
        byte[] vcardBytes = "BEGIN:VCARD\r\nFN:Jan Kowalski\r\nEND:VCARD"
                .getBytes(StandardCharsets.UTF_8);
        java.util.List<MmsPdu.OutgoingPart> groupParts =
                new java.util.ArrayList<>();
        groupParts.add(new MmsPdu.OutgoingPart("image/jpeg", "zdjecie.jpg",
                new byte[]{(byte) 0xFF, (byte) 0xD8, 1, 2, 3}));
        groupParts.add(new MmsPdu.OutgoingPart("application/pdf",
                "../raport.pdf", pdfBytes));
        groupParts.add(new MmsPdu.OutgoingPart("text/vcard", "kontakt.vcf",
                vcardBytes));
        byte[] groupPdu = MmsPdu.buildSendReqGroup("TXG", groupTo, groupCc,
                "", "Cześć wszystkim", groupParts, true);
        MmsPdu.Parsed pg = MmsPdu.parse(groupPdu);
        check(pg.messageType == MmsPdu.TYPE_SEND_REQ, "group send-req type");
        check(pg.toList.size() == 2
                && "+48111222333".equals(pg.toList.get(0))
                && "+48444555666".equals(pg.toList.get(1)),
                "group to list: " + pg.toList);
        check("+48111222333".equals(pg.to), "group to first compat");
        check(pg.ccList.size() == 1
                && "+48777888999".equals(pg.ccList.get(0)),
                "group cc list: " + pg.ccList);
        check(pg.allRecipients().size() == 3,
                "group all recipients: " + pg.allRecipients());
        check("Cześć wszystkim".equals(pg.textBody()), "group text body");
        boolean groupPdf = false, groupVcard = false, groupJpeg = false;
        for (MmsPdu.Part part : pg.parts) {
            if ("application/pdf".equals(part.contentType)
                    && "raport.pdf".equals(part.name)
                    && part.isGeneric()) groupPdf = true;
            if ("text/x-vcard".equals(part.contentType)
                    && part.isVCard()) groupVcard = true;
            if (part.isImage()) groupJpeg = true;
        }
        check(groupJpeg && groupPdf && groupVcard,
                "group parts jpeg+pdf+vcard recognized");

        // Brak adresatów / za dużo adresatów = wyjątek, nie cicha wysyłka
        boolean groupNoTo = false;
        try {
            MmsPdu.buildSendReqGroup("TX0", new java.util.ArrayList<String>(),
                    "", "x", groupParts, false);
        } catch (IllegalArgumentException e) {
            groupNoTo = true;
        }
        check(groupNoTo, "group without recipients rejected");
        java.util.List<String> manyTo = new java.util.ArrayList<>();
        for (int i = 0; i <= MmsPdu.MAX_GROUP_RECIPIENTS; i++) {
            manyTo.add("+48000000" + (100 + i));
        }
        boolean groupTooMany = false;
        try {
            MmsPdu.buildSendReqGroup("TXM", manyTo, "", "x", groupParts, false);
        } catch (IllegalArgumentException e) {
            groupTooMany = true;
        }
        check(groupTooMany, "group too many recipients rejected");

        // cleanRecipients
        java.util.List<String> messy = new java.util.ArrayList<>();
        messy.add(null);
        messy.add("  ");
        messy.add("+48123/TYPE=PLMN");
        messy.add("+48123");
        messy.add("insert-address-token");
        check(MmsPdu.cleanRecipients(messy).size() == 1,
                "cleanRecipients dedupe/strip: "
                        + MmsPdu.cleanRecipients(messy));

        // Odbiór grupowy: retrieve-conf z To/Cc i załącznikiem PDF
        // oznaczonym jako octet-stream (rozpoznanie po sygnaturze).
        ByteArrayOutputStream rg = new ByteArrayOutputStream();
        rg.write(0x8C); rg.write(132);                    // retrieve-conf
        rg.write(0x98); text(rg, "TXR");                  // transaction-id
        rg.write(0x8D); rg.write(0x92);                   // version
        rg.write(0x89);                                   // from
        ByteArrayOutputStream fromVal = new ByteArrayOutputStream();
        fromVal.write(128);
        text(fromVal, "+48111222333/TYPE=PLMN");
        valueLength(rg, fromVal.size());
        rg.write(fromVal.toByteArray(), 0, fromVal.size());
        rg.write(0x97); text(rg, "+48444555666/TYPE=PLMN"); // to 1
        rg.write(0x97); text(rg, "+48777888999/TYPE=PLMN"); // to 2
        rg.write(0x82); text(rg, "+48000111222/TYPE=PLMN"); // cc
        rg.write(0x84); rg.write(0x80 | 0x33);            // multipart.related
        rg.write(2);                                      // dwie części
        ByteArrayOutputStream pdfHeaders = new ByteArrayOutputStream();
        text(pdfHeaders, "application/octet-stream");
        pdfHeaders.write(0x8E); text(pdfHeaders, "dokument.pdf");
        uintvar(rg, pdfHeaders.size());
        uintvar(rg, pdfBytes.length);
        rg.write(pdfHeaders.toByteArray(), 0, pdfHeaders.size());
        rg.write(pdfBytes, 0, pdfBytes.length);
        ByteArrayOutputStream vcfHeaders = new ByteArrayOutputStream();
        text(vcfHeaders, "text/x-vcard");
        vcfHeaders.write(0x8E); text(vcfHeaders, "kontakt.vcf");
        uintvar(rg, vcfHeaders.size());
        uintvar(rg, vcardBytes.length);
        rg.write(vcfHeaders.toByteArray(), 0, vcfHeaders.size());
        rg.write(vcardBytes, 0, vcardBytes.length);
        MmsPdu.Parsed prg = MmsPdu.parse(rg.toByteArray());
        check(prg.toList.size() == 2 && prg.ccList.size() == 1,
                "retrieve group recipients: " + prg.toList + " " + prg.ccList);
        check(prg.allRecipients().size() == 3
                && !prg.allRecipients().contains("+48111222333"),
                "retrieve allRecipients excludes sender");
        boolean recvPdf = false, recvVcard = false;
        for (MmsPdu.Part part : prg.parts) {
            if ("application/pdf".equals(part.contentType)) recvPdf = true;
            if (part.isVCard()) recvVcard = true;
        }
        check(recvPdf, "retrieve pdf sniffed from octet-stream");
        check(recvVcard, "retrieve vcard recognized");
        check(MmsPdu.validateRetrieveConf(prg, rg.size()) == null,
                "retrieve group+generic validates");

        System.out.println("ALL MMS PDU TESTS PASSED");
    }
}
