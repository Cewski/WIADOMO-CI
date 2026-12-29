package pl.piotr.wiadomosci;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Szyfrowanie kopii zapasowej hasłem użytkownika — format v3 (audyt W2,
 * znalezisko 4). Czysta Java/JCE, bez zależności od Androida, testowalna
 * na JVM; te same algorytmy są w frameworku Androida, bez bibliotek.
 *
 * Format pliku: nagłówek JSON + ciphertext base64:
 * {
 *   "aplikacja": "Wiadomości",
 *   "wersja_formatu": 3,
 *   "algorytm": "AES-256-GCM",
 *   "kdf": "PBKDF2-HMAC-SHA256",
 *   "iteracje": 600000,
 *   "sol_base64": "...",   // 16 B, losowa dla każdej kopii
 *   "iv_base64": "...",    // 12 B, losowy dla każdej kopii
 *   "ciphertext_base64": "..."  // AES-256-GCM(klucz z hasła, JSON formatu 2)
 * }
 *
 * Klucz pochodzi wyłącznie z hasła, więc kopię da się odtworzyć na innym
 * telefonie. Hasła nie da się odzyskać: bez niego kopia jest bezużyteczna.
 * Parametry z nagłówka (iteracje, sól, IV) są uwierzytelnione jako AAD,
 * więc ich podmiana kończy się błędem odszyfrowania.
 */
public final class BackupCrypto {
    private BackupCrypto() {}

    public static final int FORMAT_VERSION = 3;
    public static final String ALGORITHM = "AES-256-GCM";
    public static final String KDF = "PBKDF2-HMAC-SHA256";
    public static final int ITERATIONS = 600_000;
    public static final int SALT_BYTES = 16;
    public static final int IV_BYTES = 12;
    private static final int KEY_BITS = 256;
    private static final int GCM_TAG_BITS = 128;
    // Granice parametrów z pliku: chronią przed plikiem, który każe
    // wykonać np. miliard iteracji PBKDF2 (DoS przy imporcie).
    private static final int MIN_ITERATIONS = 10_000;
    private static final int MAX_ITERATIONS = 2_000_000;

    /** Błąd szyfrowania/odszyfrowania kopii z komunikatem dla użytkownika. */
    public static final class CryptoException extends Exception {
        CryptoException(String message) { super(message); }
        CryptoException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /** Czy treść pliku wygląda na zaszyfrowaną kopię formatu v3. */
    public static boolean isEncrypted(String content) {
        if (content == null) return false;
        String head = content.length() > 8192
                ? content.substring(0, 8192) : content;
        return Pattern.compile("\"wersja_formatu\"\\s*:\\s*3\\b")
                        .matcher(head).find()
                && head.contains("\"ciphertext_base64\"")
                && head.contains("\"sol_base64\"")
                && head.contains("\"iv_base64\"");
    }

    /**
     * Szyfruje JSON kopii (format 2) hasłem i zwraca treść pliku v3.
     * Hasła nie czyści — robi to wywołujący po użyciu.
     */
    public static String encrypt(char[] password, String plaintextJson)
            throws CryptoException {
        if (password == null || password.length == 0) {
            throw new CryptoException("Hasło kopii nie może być puste.");
        }
        if (plaintextJson == null) {
            throw new CryptoException("Brak treści kopii do zaszyfrowania.");
        }
        SecureRandom random = new SecureRandom();
        byte[] salt = new byte[SALT_BYTES];
        byte[] iv = new byte[IV_BYTES];
        random.nextBytes(salt);
        random.nextBytes(iv);
        byte[] key = null;
        try {
            key = deriveKey(password, salt, ITERATIONS);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE,
                    new SecretKeySpec(key, "AES"),
                    new GCMParameterSpec(GCM_TAG_BITS, iv));
            cipher.updateAAD(aad(ITERATIONS, salt, iv));
            byte[] ciphertext = cipher.doFinal(
                    plaintextJson.getBytes(StandardCharsets.UTF_8));
            Base64.Encoder b64 = Base64.getEncoder();
            return "{\n"
                    + "  \"aplikacja\": \"Wiadomości\",\n"
                    + "  \"wersja_formatu\": " + FORMAT_VERSION + ",\n"
                    + "  \"algorytm\": \"" + ALGORITHM + "\",\n"
                    + "  \"kdf\": \"" + KDF + "\",\n"
                    + "  \"iteracje\": " + ITERATIONS + ",\n"
                    + "  \"sol_base64\": \"" + b64.encodeToString(salt) + "\",\n"
                    + "  \"iv_base64\": \"" + b64.encodeToString(iv) + "\",\n"
                    + "  \"ciphertext_base64\": \""
                    + b64.encodeToString(ciphertext) + "\"\n"
                    + "}\n";
        } catch (CryptoException e) {
            throw e;
        } catch (Exception e) {
            throw new CryptoException(
                    "Nie udało się zaszyfrować kopii: " + e.getMessage(), e);
        } finally {
            // Klucz zerujemy także po błędzie (v0.14.1); kopia wewnątrz
            // SecretKeySpec znika razem z obiektem szyfru.
            if (key != null) java.util.Arrays.fill(key, (byte) 0);
        }
    }

    /**
     * Odszyfrowuje kopię v3 hasłem i zwraca JSON formatu 2.
     * Błędne hasło albo uszkodzony/podmieniony plik kończy się
     * CryptoException — nigdy częściowym wynikiem.
     */
    public static String decrypt(char[] password, String content)
            throws CryptoException {
        if (password == null || password.length == 0) {
            throw new CryptoException("Podaj hasło kopii zapasowej.");
        }
        if (!isEncrypted(content)) {
            throw new CryptoException(
                    "To nie jest zaszyfrowana kopia (format 3).");
        }
        String algorithm = stringField(content, "algorytm");
        String kdf = stringField(content, "kdf");
        if (!ALGORITHM.equals(algorithm) || !KDF.equals(kdf)) {
            throw new CryptoException(
                    "Nieobsługiwane szyfrowanie kopii: " + algorithm
                            + " / " + kdf + ".");
        }
        long iterations = longField(content, "iteracje");
        if (iterations < MIN_ITERATIONS || iterations > MAX_ITERATIONS) {
            throw new CryptoException(
                    "Nieprawidłowe parametry szyfrowania kopii"
                            + " (liczba iteracji).");
        }
        byte[] salt = base64Field(content, "sol_base64");
        byte[] iv = base64Field(content, "iv_base64");
        if (salt.length < 16 || salt.length > 32 || iv.length != IV_BYTES) {
            throw new CryptoException(
                    "Nieprawidłowe parametry szyfrowania kopii (sól/IV).");
        }
        byte[] ciphertext = base64Field(content, "ciphertext_base64");
        byte[] key = null;
        try {
            key = deriveKey(password, salt, (int) iterations);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE,
                    new SecretKeySpec(key, "AES"),
                    new GCMParameterSpec(GCM_TAG_BITS, iv));
            cipher.updateAAD(aad((int) iterations, salt, iv));
            byte[] plain = cipher.doFinal(ciphertext);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (AEADBadTagException e) {
            throw new CryptoException(
                    "Błędne hasło albo uszkodzony plik kopii."
                            + " Nic nie zostało zaimportowane.", e);
        } catch (CryptoException e) {
            throw e;
        } catch (Exception e) {
            throw new CryptoException(
                    "Nie udało się odszyfrować kopii: " + e.getMessage(), e);
        } finally {
            if (key != null) java.util.Arrays.fill(key, (byte) 0);
        }
    }

    /** Klucz AES-256 z hasła: PBKDF2-HMAC-SHA256. */
    private static byte[] deriveKey(char[] password, byte[] salt,
                                    int iterations) throws CryptoException {
        PBEKeySpec spec = new PBEKeySpec(password, salt, iterations, KEY_BITS);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(spec).getEncoded();
        } catch (Exception e) {
            throw new CryptoException(
                    "Nie udało się wyprowadzić klucza z hasła: "
                            + e.getMessage(), e);
        } finally {
            spec.clearPassword();
        }
    }

    /** Dane uwierzytelniane razem z ciphertextem (parametry nagłówka). */
    private static byte[] aad(int iterations, byte[] salt, byte[] iv) {
        String head = "wiadomosci-kopia-v3|" + ALGORITHM + "|" + KDF
                + "|" + iterations + "|"
                + Base64.getEncoder().encodeToString(salt) + "|"
                + Base64.getEncoder().encodeToString(iv);
        return head.getBytes(StandardCharsets.UTF_8);
    }

    // Nagłówek parsujemy celowo bez pełnego parsera JSON: ciphertext
    // base64 bywa wielomegabajtowy i nie ma sensu budować z niego drzewa.

    private static String stringField(String content, String key)
            throws CryptoException {
        Matcher m = Pattern.compile(
                "\"" + Pattern.quote(key) + "\"\\s*:\\s*\"([^\"]*)\"")
                .matcher(content);
        if (!m.find()) {
            throw new CryptoException(
                    "Uszkodzony nagłówek zaszyfrowanej kopii (brak pola "
                            + key + ").");
        }
        return m.group(1);
    }

    private static long longField(String content, String key)
            throws CryptoException {
        Matcher m = Pattern.compile(
                "\"" + Pattern.quote(key) + "\"\\s*:\\s*(-?\\d+)")
                .matcher(content);
        if (!m.find()) {
            throw new CryptoException(
                    "Uszkodzony nagłówek zaszyfrowanej kopii (brak pola "
                            + key + ").");
        }
        try {
            return Long.parseLong(m.group(1));
        } catch (NumberFormatException e) {
            throw new CryptoException(
                    "Uszkodzony nagłówek zaszyfrowanej kopii (pole "
                            + key + ").", e);
        }
    }

    private static byte[] base64Field(String content, String key)
            throws CryptoException {
        String value = stringField(content, key);
        try {
            return Base64.getDecoder().decode(value);
        } catch (IllegalArgumentException e) {
            throw new CryptoException(
                    "Uszkodzony plik kopii (błędne base64 w polu "
                            + key + ").", e);
        }
    }
}
