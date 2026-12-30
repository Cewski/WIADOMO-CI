import pl.piotr.wiadomosci.SettingsSearchLogic;
public class SettingsSearchLogicTest {
    static int passed=0, failed=0;
    static void check(String name, boolean cond){ if(cond){passed++; System.out.println("OK  "+name);} else {failed++; System.out.println("FAIL "+name);} }
    public static void main(String[] a){
        check("puste zapytanie pasuje", SettingsSearchLogic.matches("", "Baner na górze ekranu"));
        check("null zapytanie pasuje", SettingsSearchLogic.matches(null, "Cokolwiek"));
        check("wielkosc liter", SettingsSearchLogic.matches("BANER", "Baner na górze ekranu"));
        check("bez polskich znakow", SettingsSearchLogic.matches("powiadomienia", "Powiadomienia o nowych wiadomościach"));
        check("l zamiast ł", SettingsSearchLogic.matches("lacznosc", "Łączność i roaming"));
        check("dwa slowa", SettingsSearchLogic.matches("podglad linkow", "Automatyczny podgląd linków"));
        check("brak dopasowania", !SettingsSearchLogic.matches("spam", "Baner na górze ekranu"));
        check("jedno slowo nie pasuje", !SettingsSearchLogic.matches("podglad spamu", "Automatyczny podgląd linków"));
        check("normalize", SettingsSearchLogic.normalize("  ŻŹĆĄŚĘŁÓŃ ").equals("zzcaselon"));
        System.out.println(passed+" passed, "+failed+" failed");
        if (failed>0) System.exit(1);
    }
}
