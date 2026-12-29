import pl.piotr.wiadomosci.BackupCrypto;
import pl.piotr.wiadomosci.BackupFormat;

/** Testy szyfrowania kopii hasłem (format v3): round-trip, złe hasło, uszkodzenia. */
public class BackupCryptoTest {
    static int passed = 0, failed = 0;

    static void check(String name, boolean ok) {
        if (ok) { passed++; }
        else { failed++; System.out.println("FAIL: " + name); }
    }

    static boolean throwsCrypto(RunnableEx r) {
        try {
            r.run();
            return false;
        } catch (BackupCrypto.CryptoException e) {
            return true;
        } catch (Exception e) {
            System.out.println("  inny wyjątek: " + e);
            return false;
        }
    }

    interface RunnableEx { void run() throws Exception; }

    public static void main(String[] args) throws Exception {
        BackupFormat.Backup b = new BackupFormat.Backup();
        b.exportedAt = 1767000000000L;
        BackupFormat.SmsMsg s = new BackupFormat.SmsMsg();
        s.address = "+48600100200";
        s.body = "Tajna wiadomość ąęść 😀 kod 123456";
        s.date = 1767000001000L; s.type = 1; s.read = 1;
        b.sms.add(s);
        String plain = BackupFormat.writeBackup(b);
        char[] password = "bardzo-dlugie-haslo-123".toCharArray();

        String encrypted = BackupCrypto.encrypt(password, plain);
        check("format v3 wykrywany", BackupCrypto.isEncrypted(encrypted));
        check("nagłówek: wersja 3", encrypted.contains("\"wersja_formatu\": 3"));
        check("nagłówek: algorytm", encrypted.contains("AES-256-GCM"));
        check("nagłówek: kdf", encrypted.contains("PBKDF2-HMAC-SHA256"));
        check("nagłówek: iteracje 600000", encrypted.contains("\"iteracje\": 600000"));
        check("nagłówek: sól i iv", encrypted.contains("sol_base64")
                && encrypted.contains("iv_base64"));
        check("treść nie występuje jawnie",
                !encrypted.contains("Tajna wiadomość")
                && !encrypted.contains("48600100200"));

        String decrypted = BackupCrypto.decrypt(password, encrypted);
        check("round-trip: identyczny JSON", decrypted.equals(plain));
        BackupFormat.Backup restored = BackupFormat.readBackup(decrypted);
        check("round-trip: wiadomość odtworzona",
                restored.sms.size() == 1
                && restored.sms.get(0).body.equals(s.body));

        // Losowa sól/IV: dwie kopie tego samego JSON-a różnią się.
        String encrypted2 = BackupCrypto.encrypt(password, plain);
        check("losowa sól/IV: pliki różne", !encrypted.equals(encrypted2));
        check("drugi plik też się odszyfrowuje",
                BackupCrypto.decrypt(password, encrypted2).equals(plain));

        check("złe hasło odrzucone", throwsCrypto(() ->
                BackupCrypto.decrypt("zle-haslo-123456".toCharArray(), encrypted)));
        check("puste hasło odrzucone przy szyfrowaniu", throwsCrypto(() ->
                BackupCrypto.encrypt(new char[0], plain)));
        check("puste hasło odrzucone przy odszyfrowaniu", throwsCrypto(() ->
                BackupCrypto.decrypt(new char[0], encrypted)));

        // Uszkodzony ciphertext (podmiana znaku base64 w środku).
        int ctStart = encrypted.indexOf("\"ciphertext_base64\": \"") + 22;
        char orig = encrypted.charAt(ctStart + 10);
        char flipped = orig == 'A' ? 'B' : 'A';
        String tampered = encrypted.substring(0, ctStart + 10) + flipped
                + encrypted.substring(ctStart + 11);
        check("uszkodzony ciphertext odrzucony", throwsCrypto(() ->
                BackupCrypto.decrypt(password, tampered)));

        // Podmiana parametrów nagłówka (AAD) też jest wykrywana.
        String tamperedIter = encrypted.replace(
                "\"iteracje\": 600000", "\"iteracje\": 600001");
        check("podmienione iteracje odrzucone", throwsCrypto(() ->
                BackupCrypto.decrypt(password, tamperedIter)));

        // Absurdalne iteracje z pliku: odrzucane przed PBKDF2 (DoS).
        String dosIter = encrypted.replace(
                "\"iteracje\": 600000", "\"iteracje\": 999999999");
        check("absurdalne iteracje odrzucone", throwsCrypto(() ->
                BackupCrypto.decrypt(password, dosIter)));

        // Stary jawny format nie jest szyfrowany i nie da się go „odszyfrować”.
        check("jawna kopia v2 nie jest wykrywana jako v3",
                !BackupCrypto.isEncrypted(plain));
        check("odszyfrowanie jawnej kopii odrzucone", throwsCrypto(() ->
                BackupCrypto.decrypt(password, plain)));
        check("readBackup odrzuca v3 bez odszyfrowania", throwsCrypto2(() ->
                BackupFormat.readBackup(encrypted)));

        System.out.println("BackupCryptoTest: " + passed + "/"
                + (passed + failed));
        if (failed > 0) System.exit(1);
    }

    static boolean throwsCrypto2(RunnableEx r) {
        try {
            r.run();
            return false;
        } catch (IllegalArgumentException e) {
            return e.getMessage() != null
                    && e.getMessage().contains("zaszyfrowana");
        } catch (Exception e) {
            return false;
        }
    }
}
