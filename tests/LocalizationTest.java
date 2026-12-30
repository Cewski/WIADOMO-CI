import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Testy lokalizacji (JVM, v0.30.0): te same klucze strings.xml
 * w wersji polskiej (domyślnej) i angielskiej, brak pustych
 * tłumaczeń oraz brak słowa „Piotr” w widocznych tekstach
 * (rename na Cewskiego; pakiet pl.piotr.wiadomosci celowo zostaje
 * jako identyfikator techniczny — patrz README).
 */
public class LocalizationTest {
    static int checks = 0;

    static void check(boolean cond, String name) {
        checks++;
        if (!cond) throw new AssertionError("FAIL: " + name);
        System.out.println("OK: " + name);
    }

    private static File findProjectFile(String rel) {
        File dir = new File(System.getProperty("user.dir"));
        for (int i = 0; i < 6 && dir != null; i++) {
            File f = new File(dir, rel);
            if (f.isFile()) return f;
            dir = dir.getParentFile();
        }
        return new File(rel);
    }

    private static String read(String rel) throws Exception {
        File f = findProjectFile(rel);
        if (!f.isFile()) throw new AssertionError("brak pliku: " + rel);
        return new String(Files.readAllBytes(f.toPath()),
                StandardCharsets.UTF_8);
    }

    private static Set<String> keys(String xml) {
        Set<String> out = new TreeSet<>();
        Matcher m = Pattern.compile("<string name=\"([^\"]+)\"").matcher(xml);
        while (m.find()) out.add(m.group(1));
        return out;
    }

    public static void main(String[] args) throws Exception {
        String pl = read("res/values/strings.xml");
        String en = read("res/values-en/strings.xml");
        Set<String> plKeys = keys(pl);
        Set<String> enKeys = keys(en);
        check(plKeys.size() >= 120, "PL keys >= 120: " + plKeys.size());
        check(plKeys.equals(enKeys),
                "PL/EN key parity (pl=" + plKeys.size()
                        + ", en=" + enKeys.size() + ")");
        // Klucze krytyczne dla głównych ekranów i wyboru SIM.
        String[] required = {
                "app_name", "sim_title", "sim_permission_message",
                "sim_permission_allow", "about_title", "about_creators",
                "status_failed", "status_delivered", "action_resend",
                "main_searching", "conv_unread_mark_read",
                "title_settings", "title_new_message", "hint_message_sms",
        };
        for (String k : required) {
            check(plKeys.contains(k), "key present: " + k);
        }
        // Brak pustych wartości.
        check(!Pattern.compile("<string name=\"[^\"]+\">\\s*</string>")
                .matcher(pl).find(), "no empty PL strings");
        check(!Pattern.compile("<string name=\"[^\"]+\">\\s*</string>")
                .matcher(en).find(), "no empty EN strings");
        // Format strings: te same placeholdery %n$s/%n$d w PL i EN.
        for (String k : plKeys) {
            String plVal = value(pl, k);
            String enVal = value(en, k);
            check(placeholders(plVal).equals(placeholders(enVal)),
                    "placeholders match: " + k);
        }
        // Rename: widoczne teksty bez „Piotr”, z Cewskim w O aplikacji.
        check(!pl.contains("Piotr") && !en.contains("Piotr"),
                "no Piotr in strings");
        check(value(pl, "about_creators").contains("Cewski"),
                "about creators PL: Cewski");
        check(value(en, "about_creators").contains("Cewski"),
                "about creators EN: Cewski");
        check(value(pl, "app_name").equals("Wiadomości"),
                "app name PL: Wiadomości");
        check(value(en, "app_name").equals("Messages"),
                "app name EN: Messages");

        System.out.println("ALL LOCALIZATION TESTS PASSED (" + checks + ")");
    }

    private static String value(String xml, String key) {
        Matcher m = Pattern.compile(
                "<string name=\"" + Pattern.quote(key) + "\">(.*?)</string>",
                Pattern.DOTALL).matcher(xml);
        return m.find() ? m.group(1) : "";
    }

    private static Set<String> placeholders(String v) {
        Set<String> out = new TreeSet<>();
        Matcher m = Pattern.compile("%\\d+\\$[sd]").matcher(v);
        while (m.find()) out.add(m.group());
        return out;
    }
}
