package pl.piotr.wiadomosci;

/**
 * Czysta logika gestów przesunięcia rozmowy w bok na liście.
 * Bez zależności od Androida — testowalna na JVM
 * (tests/SwipeLogicTest.java). Sam gest (dotyk, tło, animacja)
 * obsługuje MainActivity.
 *
 * Akcja jest wybierana osobno dla przesunięcia w lewo i w prawo
 * (Ustawienia → Rozmowy). Domyślnie: w prawo archiwizuj,
 * w lewo oznacz jako przeczytane — obie odwracalne paskiem „Cofnij”.
 */
public final class SwipeLogic {
    private SwipeLogic() {}

    public static final int NONE = 0;
    public static final int ARCHIVE = 1;
    public static final int MUTE = 2;
    public static final int DELETE = 3;
    public static final int READ = 4;

    /** Etykiety do ustawień (indeks = akcja). */
    public static final String[] ACTION_NAMES = {
            "Brak (gest wyłączony)",
            "Archiwizuj / przywróć z archiwum",
            "Wycisz / włącz powiadomienia",
            "Usuń rozmowę (przez kosz)",
            "Oznacz jako przeczytane",
    };

    /** Krótkie etykiety na tle podczas gestu. */
    public static final String[] ACTION_SHORT = {
            "", "Archiwizuj", "Wycisz", "Usuń", "Przeczytane",
    };

    public static final int DEFAULT_RIGHT = ARCHIVE;
    public static final int DEFAULT_LEFT = READ;

    /** Ułamek szerokości wiersza, po którym gest „załapuje” akcję. */
    public static final float TRIGGER_FRACTION = 0.35f;
    /** Minimalne przesunięcie (px), zanim w ogóle pokażemy tło akcji. */
    public static final float MIN_SHOW_PX = 24f;

    public static int safeAction(int action) {
        return (action < NONE || action > READ) ? NONE : action;
    }

    /** Akcja dla przesunięcia dx (dodatnie = w prawo, ujemne = w lewo). */
    public static int actionFor(float dx, int leftAction, int rightAction) {
        if (dx > 0) return safeAction(rightAction);
        if (dx < 0) return safeAction(leftAction);
        return NONE;
    }

    /** Czy przesunięcie przekroczyło próg wykonania akcji po puszczeniu. */
    public static boolean shouldTrigger(float dx, float width) {
        if (width <= 0) return false;
        return Math.abs(dx) >= width * TRIGGER_FRACTION;
    }

    /** Czy pokazać tło z ikoną (gest już wyraźnie poziomy). */
    public static boolean shouldShowBackground(float dx) {
        return Math.abs(dx) >= MIN_SHOW_PX;
    }

    /**
     * Czy gest jest wyraźnie poziomy, a nie początkiem przewijania listy:
     * poziomy ruch musi dominować nad pionowym.
     */
    public static boolean isHorizontal(float dx, float dy, float touchSlop) {
        return Math.abs(dx) > touchSlop
                && Math.abs(dx) > Math.abs(dy) * 1.5f;
    }

    /** Akcje odwracalne paskiem „Cofnij” (usuwanie cofa się przez kosz). */
    public static boolean isUndoable(int action) {
        return action == ARCHIVE || action == MUTE || action == READ;
    }

    public static boolean isDestructive(int action) {
        return action == DELETE;
    }

    /** Etykieta tła zależna od bieżącego stanu rozmowy. */
    public static String labelFor(int action, boolean archived,
                                  boolean muted, boolean unread) {
        switch (safeAction(action)) {
            case ARCHIVE: return archived ? "Przywróć" : "Archiwizuj";
            case MUTE: return muted ? "Włącz dźwięk" : "Wycisz";
            case DELETE: return "Usuń";
            case READ: return unread ? "Przeczytane" : "Już przeczytane";
            default: return "";
        }
    }
}
