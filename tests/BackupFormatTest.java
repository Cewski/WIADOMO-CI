import pl.piotr.wiadomosci.BackupFormat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Testy formatu kopii/kosza: roundtrip SMS+MMS, stary format, wygasanie, rotacja. */
public class BackupFormatTest {
    static int passed = 0, failed = 0;

    static void check(String name, boolean ok) {
        if (ok) { passed++; }
        else { failed++; System.out.println("FAIL: " + name); }
    }

    static boolean throwsIae(Runnable r) {
        try {
            r.run();
            return false;
        } catch (IllegalArgumentException e) {
            return true;
        } catch (Throwable e) {
            System.out.println("  inny błąd: " + e);
            return false;
        }
    }

    public static void main(String[] args) throws Exception {
        // --- Roundtrip kopii SMS+MMS ---
        BackupFormat.Backup b = new BackupFormat.Backup();
        b.exportedAt = 1767000000000L;
        BackupFormat.SmsMsg s1 = new BackupFormat.SmsMsg();
        s1.address = "+48600100200";
        s1.body = "Cześć! Żółć, gęślą jaźń \"cytat\" \\ ukośnik\nnowa linia 😀";
        s1.date = 1767000001000L; s1.type = 1; s1.read = 1;
        b.sms.add(s1);
        BackupFormat.SmsMsg s2 = new BackupFormat.SmsMsg();
        s2.address = "+48600100200"; s2.body = "Odpowiedź";
        s2.date = 1767000002000L; s2.type = 2; s2.read = 1;
        b.sms.add(s2);

        BackupFormat.MmsMsg m1 = new BackupFormat.MmsMsg();
        m1.address = "+48600100200";
        m1.date = 1767000003000L; m1.box = 1; m1.read = 0;
        m1.subject = "Zdjęcie łąki";
        BackupFormat.Part text = new BackupFormat.Part();
        text.contentType = "text/plain"; text.name = "text.txt";
        text.text = "Zobacz to zdjęcie! ąę";
        m1.parts.add(text);
        BackupFormat.Part img = new BackupFormat.Part();
        img.contentType = "image/jpeg"; img.name = "zdjecie.jpg";
        img.data = new byte[]{(byte) 0xFF, (byte) 0xD8, 1, 2, 3, (byte) 0xFF, (byte) 0xD9};
        m1.parts.add(img);
        BackupFormat.Part audio = new BackupFormat.Part();
        audio.contentType = "audio/amr"; audio.name = "glos.amr";
        audio.data = new byte[]{0x23, 0x21, 0x41, 0x4D, 0x52, 0x0A, 9, 8, 7};
        m1.parts.add(audio);
        b.mms.add(m1);

        String json = BackupFormat.writeBackup(b);
        BackupFormat.Backup r = BackupFormat.readBackup(json);
        check("roundtrip: liczba SMS", r.sms.size() == 2);
        check("roundtrip: liczba MMS", r.mms.size() == 1);
        check("roundtrip: treść SMS z polskimi znakami i emoji",
                r.sms.get(0).body.equals(s1.body));
        check("roundtrip: kierunek SMS", !r.sms.get(0).outgoing()
                && r.sms.get(1).outgoing());
        check("roundtrip: data i przeczytane SMS",
                r.sms.get(0).date == s1.date && r.sms.get(0).read == 1);
        BackupFormat.MmsMsg rm = r.mms.get(0);
        check("roundtrip: MMS adres/data/box/przeczytane",
                rm.address.equals(m1.address) && rm.date == m1.date
                        && rm.box == 1 && rm.read == 0 && !rm.outgoing());
        check("roundtrip: MMS temat", rm.subject.equals("Zdjęcie łąki"));
        check("roundtrip: MMS części", rm.parts.size() == 3);
        check("roundtrip: MMS tekst", rm.textBody().equals("Zobacz to zdjęcie! ąę"));
        check("roundtrip: MMS zdjęcie base64",
                Arrays.equals(rm.parts.get(1).data, img.data)
                        && rm.parts.get(1).contentType.equals("image/jpeg"));
        check("roundtrip: MMS audio base64",
                Arrays.equals(rm.parts.get(2).data, audio.data));

        // --- Stary format 1 (same SMS-y, jak przywrocenie-rozmowy-KOCHANIE.json) ---
        String old = "{\"aplikacja\":\"Wiadomości Piotra\",\"wersja_formatu\":1,"
                + "\"wyeksportowano\":1767000000000,\"sms\":["
                + "{\"address\":\"+48600100200\",\"body\":\"Hej \\u017c\\u00f3\\u0142\\u0107\","
                + "\"date\":1766990000000,\"type\":1,\"read\":1},"
                + "{\"address\":\"+48600100200\",\"body\":\"Wychodz\\u0105ca\","
                + "\"date\":1766990060000,\"type\":2,\"read\":true}]}";
        BackupFormat.Backup ro = BackupFormat.readBackup(old);
        check("stary format: 2 SMS, 0 MMS", ro.sms.size() == 2 && ro.mms.isEmpty());
        check("stary format: escape unicode", ro.sms.get(0).body.equals("Hej żółć"));
        check("stary format: read jako liczba i boolean",
                ro.sms.get(0).read == 1 && ro.sms.get(1).read == 1);
        check("stary format: kierunki", !ro.sms.get(0).outgoing()
                && ro.sms.get(1).outgoing());

        // --- Wpis kosza: roundtrip rozmowy ---
        BackupFormat.TrashEntry e = new BackupFormat.TrashEntry();
        e.id = "1767000000000-abc";
        e.deletedAt = 1767000100000L;
        e.kind = "rozmowa";
        e.title = "KOCHANIE";
        e.address = "+48600100200";
        e.sms.addAll(b.sms);
        e.mms.addAll(b.mms);
        BackupFormat.TrashEntry re =
                BackupFormat.readTrashEntry(BackupFormat.writeTrashEntry(e));
        check("kosz: roundtrip metadanych", re.id.equals(e.id)
                && re.deletedAt == e.deletedAt && re.kind.equals("rozmowa")
                && re.title.equals("KOCHANIE") && re.total() == 3);
        check("kosz: podgląd pierwszej wiadomości z tekstem",
                re.preview().contains("Cześć!"));
        BackupFormat.TrashEntry single = new BackupFormat.TrashEntry();
        single.kind = "wiadomosc";
        BackupFormat.MmsMsg photoOnly = new BackupFormat.MmsMsg();
        photoOnly.address = "+48111"; photoOnly.date = 1000; photoOnly.box = 1;
        BackupFormat.Part p = new BackupFormat.Part();
        p.contentType = "image/jpeg"; p.data = new byte[]{1};
        photoOnly.parts.add(p);
        single.mms.add(photoOnly);
        check("kosz: podgląd samego zdjęcia", single.preview().equals("📷 Zdjęcie MMS"));

        // --- Wideo w kopii i koszu (v0.13.0): roundtrip jak zdjęcie/audio ---
        BackupFormat.Backup bv = new BackupFormat.Backup();
        bv.exportedAt = 1767000000000L;
        BackupFormat.MmsMsg mv = new BackupFormat.MmsMsg();
        mv.address = "+48600100200"; mv.date = 1767000004000L; mv.box = 2; mv.read = 1;
        BackupFormat.Part vid = new BackupFormat.Part();
        vid.contentType = "video/mp4"; vid.name = "wideo.mp4";
        vid.data = new byte[]{0,0,0,24,'f','t','y','p','i','s','o','m',1,2,3};
        mv.parts.add(vid);
        bv.mms.add(mv);
        BackupFormat.Backup rv = BackupFormat.readBackup(BackupFormat.writeBackup(bv));
        check("kopia: wideo roundtrip typ i bajty",
                rv.mms.size() == 1 && rv.mms.get(0).parts.size() == 1
                        && rv.mms.get(0).parts.get(0).isVideo()
                        && rv.mms.get(0).parts.get(0).contentType.equals("video/mp4")
                        && Arrays.equals(rv.mms.get(0).parts.get(0).data, vid.data));
        BackupFormat.TrashEntry videoOnly = new BackupFormat.TrashEntry();
        videoOnly.kind = "wiadomosc";
        videoOnly.mms.add(mv);
        BackupFormat.TrashEntry rVideo = BackupFormat.readTrashEntry(
                BackupFormat.writeTrashEntry(videoOnly));
        check("kosz: wideo roundtrip", rVideo.mms.size() == 1
                && rVideo.mms.get(0).parts.get(0).isVideo()
                && Arrays.equals(rVideo.mms.get(0).parts.get(0).data, vid.data));
        check("kosz: podgląd samego wideo", videoOnly.preview().equals("🎬 Wideo MMS"));

        // --- Wygasanie kosza ---
        long day = 24L * 60 * 60 * 1000;
        long now = 1767000000000L;
        check("wygasanie: świeży wpis zostaje",
                !BackupFormat.isExpired(now - day, now, 30));
        check("wygasanie: tuż przed 30 dniami zostaje",
                !BackupFormat.isExpired(now - 30 * day + 1000, now, 30));
        check("wygasanie: dokładnie po 30 dniach kasuje",
                BackupFormat.isExpired(now - 30 * day, now, 30));
        check("wygasanie: 31 dni kasuje",
                BackupFormat.isExpired(now - 31 * day, now, 30));
        check("wygasanie: 7 dni kasuje po 8",
                BackupFormat.isExpired(now - 8 * day, now, 7));
        check("wygasanie: 90 dni trzyma 60",
                !BackupFormat.isExpired(now - 60 * day, now, 90));
        check("wygasanie: nigdy (0) nie kasuje",
                !BackupFormat.isExpired(now - 3650 * day, now, 0));
        check("opcje kosza 7/30/90/nigdy",
                Arrays.equals(BackupFormat.TRASH_DAYS_OPTIONS,
                        new int[]{7, 30, 90, 0}));

        // --- Rotacja kopii ---
        List<String> files = new ArrayList<>(Arrays.asList(
                "wiadomosci-piotra-kopia-20261220-100000.json",
                "wiadomosci-piotra-kopia-20261221-100000.json",
                "wiadomosci-piotra-kopia-20261222-100000.json",
                "wiadomosci-piotra-kopia-20261223-100000.json"));
        check("rotacja: zachowaj 2 kasuje 2 najstarsze",
                BackupFormat.filesToRotate(files, 2).equals(files.subList(0, 2)));
        check("rotacja: zachowaj 7 nic nie kasuje",
                BackupFormat.filesToRotate(files, 7).isEmpty());
        check("rotacja: pusta lista",
                BackupFormat.filesToRotate(new ArrayList<>(), 7).isEmpty());

        // --- Termin kopii ---
        check("termin: brak kopii = wykonać",
                BackupFormat.backupDue(0, now, day));
        check("termin: kopia godzinę temu, codziennie = nie",
                !BackupFormat.backupDue(now - 3600000, now, day));
        check("termin: kopia 2 dni temu, codziennie = tak",
                BackupFormat.backupDue(now - 2 * day, now, day));
        check("termin: kopia 2 dni temu, co tydzień = nie",
                !BackupFormat.backupDue(now - 2 * day, now, 7 * day));

        // --- Uszkodzony JSON ---
        boolean threw = false;
        try { BackupFormat.readBackup("{nie json"); }
        catch (Exception ex) { threw = true; }
        check("uszkodzony JSON rzuca wyjątek", threw);
        check("JSON bez sms/mms daje pustą kopię (import zgłasza błąd)",
                BackupFormat.readBackup("{\"foo\":1}").total() == 0);


        // --- Limity i walidacja importu (S4/S5) ---
        check("limit: głębokie zagnieżdżenie JSON odrzucone bez StackOverflow",
                throwsIae(() -> BackupFormat.readBackup(
                        "{\"sms\":" + "[".repeat(100000))));
        check("limit: zagnieżdżenie 40 odrzucone",
                throwsIae(() -> BackupFormat.readBackup(
                        "[".repeat(40) + "]".repeat(40))));
        check("limit: za dużo rekordów odrzucone",
                throwsIae(() -> BackupFormat.readBackup(
                        "{\"wersja_formatu\":2,\"sms\":["
                                + "{},".repeat(200001) + "{}]}")));
        check("limit: za dużo części MMS odrzucone",
                throwsIae(() -> BackupFormat.readBackup(
                        "{\"wersja_formatu\":2,\"mms\":[{\"address\":\"+48111\","
                                + "\"date\":1000,\"box\":1,\"parts\":["
                                + "{\"ct\":\"text/plain\",\"text\":\"x\"},".repeat(21)
                                + "{}]}]}")));
        check("limit: część base64 ponad 10 MB odrzucona",
                throwsIae(() -> BackupFormat.readBackup(
                        "{\"wersja_formatu\":2,\"mms\":[{\"address\":\"+48111\","
                                + "\"date\":1000,\"box\":1,\"parts\":[{"
                                + "\"ct\":\"image/jpeg\",\"data_base64\":\""
                                + "A".repeat(14_000_000) + "\"}]}]}")));
        check("limit: za długi adres odrzucony",
                throwsIae(() -> BackupFormat.readBackup(
                        "{\"wersja_formatu\":2,\"sms\":[{\"address\":\""
                                + "1".repeat(2000)
                                + "\",\"body\":\"x\",\"date\":1000,\"type\":1}]}")));
        check("walidacja: typ SMS 99 odrzucony",
                throwsIae(() -> BackupFormat.readBackup(
                        "{\"wersja_formatu\":2,\"sms\":[{\"address\":\"+48111\","
                                + "\"body\":\"x\",\"date\":1000,\"type\":99}]}")));
        check("walidacja: skrzynka MMS 99 odrzucona",
                throwsIae(() -> BackupFormat.readBackup(
                        "{\"wersja_formatu\":2,\"mms\":[{\"address\":\"+48111\","
                                + "\"date\":1000,\"box\":99,\"parts\":[]}]}")));
        check("walidacja: ujemna data odrzucona",
                throwsIae(() -> BackupFormat.readBackup(
                        "{\"wersja_formatu\":2,\"sms\":[{\"address\":\"+48111\","
                                + "\"body\":\"x\",\"date\":-5,\"type\":1}]}")));
        check("walidacja: data z dalekiej przyszłości odrzucona",
                throwsIae(() -> BackupFormat.readBackup(
                        "{\"wersja_formatu\":2,\"sms\":[{\"address\":\"+48111\","
                                + "\"body\":\"x\",\"date\":99999999999999,\"type\":1}]}")));
        check("walidacja: wersja formatu 99 odrzucona",
                throwsIae(() -> BackupFormat.readBackup(
                        "{\"wersja_formatu\":99,\"sms\":[]}")));
        check("walidacja: błędne base64 odrzucone",
                throwsIae(() -> BackupFormat.readBackup(
                        "{\"wersja_formatu\":2,\"mms\":[{\"address\":\"+48111\","
                                + "\"date\":1000,\"box\":1,\"parts\":[{"
                                + "\"ct\":\"image/jpeg\","
                                + "\"data_base64\":\"!!!nie-base64!!!\"}]}]}")));
        BackupFormat.Backup norm = BackupFormat.readBackup(
                "{\"wersja_formatu\":2,\"sms\":[{\"address\":\"+48111\","
                        + "\"body\":\"x\",\"date\":1000,\"type\":5,\"read\":7}]}");
        check("walidacja: read normalizowane do 0/1, typ 5 dozwolony",
                norm.sms.size() == 1 && norm.sms.get(0).read == 1
                        && norm.sms.get(0).type == 5);

        // MIME spoza allowlisty: sygnatura JPEG ratuje część jako image/jpeg,
        // nieznane dane z typem APK są odrzucane, text/html staje się text/plain.
        String jpegB64 = java.util.Base64.getEncoder().encodeToString(
                new byte[]{(byte) 0xFF, (byte) 0xD8, 1, 2, 3});
        String junkB64 = java.util.Base64.getEncoder().encodeToString(
                new byte[]{1, 2, 3, 4, 5, 6, 7, 8});
        BackupFormat.Backup mime = BackupFormat.readBackup(
                "{\"wersja_formatu\":2,\"mms\":[{\"address\":\"+48111\","
                        + "\"date\":1000,\"box\":1,\"parts\":["
                        + "{\"ct\":\"application/vnd.android.package-archive\","
                        + "\"name\":\"../../zlo.apk\",\"data_base64\":\""
                        + jpegB64 + "\"},"
                        + "{\"ct\":\"application/vnd.android.package-archive\","
                        + "\"name\":\"zlo2.apk\",\"data_base64\":\""
                        + junkB64 + "\"},"
                        + "{\"ct\":\"text/html\",\"name\":\"x.html\","
                        + "\"text\":\"<b>hej</b>\"},"
                        + "{\"ct\":\"application/octet-stream\","
                        + "\"name\":\"foto\",\"data_base64\":\""
                        + jpegB64 + "\"}]}]}");
        check("MIME: APK z sygnaturą JPEG -> image/jpeg, nazwa sanityzowana",
                mime.mms.get(0).parts.size() == 3
                        && mime.mms.get(0).parts.get(0).contentType
                                .equals("image/jpeg")
                        && mime.mms.get(0).parts.get(0).name.equals("zlo.apk"));
        check("MIME: text/html -> text/plain",
                mime.mms.get(0).parts.get(1).contentType.equals("text/plain"));
        check("MIME: octet-stream rozpoznany po sygnaturze",
                mime.mms.get(0).parts.get(2).contentType.equals("image/jpeg"));
        check("nazwa części: ścieżka odcinana",
                BackupFormat.sanitizePartName("a/b\\c.txt").equals("c.txt")
                        && BackupFormat.sanitizePartName("..").isEmpty());

        System.out.println("BackupFormatTest: " + passed + "/" + (passed + failed));
        if (failed > 0) System.exit(1);
    }
}
