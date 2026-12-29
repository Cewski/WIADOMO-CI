package pl.piotr.wiadomosci;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Dialogi wyboru koloru i tła pojedynczej rozmowy (menu długiego
 * przytrzymania na liście i menu w rozmowie). Zapis per numer:
 * ThreadAppearance; logika kodów: ThreadAppearanceLogic.
 */
public final class ThreadAppearanceUi {
    private ThreadAppearanceUi() {}

    /** Wybór koloru rozmowy: Domyślny + paleta + gotowe motywy. */
    public static void showColorPicker(final Activity activity,
                                       final String address,
                                       final String title,
                                       final Runnable afterChange) {
        if (address == null || address.trim().isEmpty()) {
            Toast.makeText(activity, "Brak numeru rozmówcy.",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        int current = ThreadAppearance.forAddress(activity, address).color;
        LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(Util.dp(activity, 12), Util.dp(activity, 8),
                Util.dp(activity, 12), Util.dp(activity, 12));
        AlertDialog[] holder = new AlertDialog[1];
        // Domyślny + 9 kolorów palety + 6 gotowych motywów.
        int[] codes = new int[1 + Palette.COLOR_NAMES.length
                + Palette.THEME_NAMES.length];
        codes[0] = ThreadAppearanceLogic.COLOR_DEFAULT;
        for (int i = 0; i < Palette.COLOR_NAMES.length; i++) codes[1 + i] = i;
        for (int i = 0; i < Palette.THEME_NAMES.length; i++) {
            codes[1 + Palette.COLOR_NAMES.length + i] =
                    ThreadAppearanceLogic.THEME_OFFSET + i;
        }
        for (int code : codes) {
            final int c = code;
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(Util.dp(activity, 52));
            row.setPadding(Util.dp(activity, 10), Util.dp(activity, 6),
                    Util.dp(activity, 10), Util.dp(activity, 6));
            row.setBackground(Ui.ripple(activity,
                    c == current ? Ui.primaryContainer(activity)
                            : Ui.surface(activity), 16));
            TextView swatch = new TextView(activity);
            swatch.setText(c == current ? "✓" : "");
            swatch.setTextColor(Palette.onAccent(Ui.swatchFor(activity, c)));
            swatch.setTypeface(Typeface.DEFAULT_BOLD);
            swatch.setGravity(Gravity.CENTER);
            swatch.setBackground(Ui.oval(Ui.swatchFor(activity, c)));
            row.addView(swatch, new LinearLayout.LayoutParams(
                    Util.dp(activity, 40), Util.dp(activity, 40)));
            TextView name = new TextView(activity);
            name.setText(ThreadAppearanceLogic.colorName(c)
                    + (c == ThreadAppearanceLogic.COLOR_DEFAULT
                            ? " (jak cała aplikacja)" : ""));
            name.setTextSize(15.5f);
            name.setTextColor(Ui.text(activity));
            LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            nameLp.leftMargin = Util.dp(activity, 14);
            row.addView(name, nameLp);
            row.setContentDescription("Kolor rozmowy: "
                    + ThreadAppearanceLogic.colorName(c)
                    + (c == current ? ", wybrany" : ""));
            row.setClickable(true);
            row.setFocusable(true);
            row.setOnClickListener(v -> {
                ThreadAppearance.setColor(activity, address, c);
                if (holder[0] != null) holder[0].dismiss();
                Toast.makeText(activity, c == ThreadAppearanceLogic.COLOR_DEFAULT
                                ? "Kolor rozmowy: domyślny."
                                : "Kolor rozmowy: "
                                        + ThreadAppearanceLogic.colorName(c) + ".",
                        Toast.LENGTH_SHORT).show();
                if (afterChange != null) afterChange.run();
            });
            list.addView(row);
        }
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(list);
        String who = title == null || title.isEmpty() ? address : title;
        holder[0] = Ui.dialog(activity)
                .setTitle("Kolor rozmowy: " + who)
                .setView(scroll)
                .setNegativeButton("Anuluj", null)
                .show();
        Ui.applyFont(activity, list);
    }

    /**
     * Kod żądania wyboru zdjęcia tła rozmowy (SAF). Wolny w
     * MainActivity i ConversationActivity (601-606 zajęte tam,
     * 501-504 w SettingsActivity). Ekran wołający musi przekazać
     * wynik do onActivityResult poniżej — MainActivity już to robi,
     * ConversationActivity: jedna linijka w jej onActivityResult.
     */
    public static final int REQ_THREAD_BG_PHOTO = 607;

    // Oczekujący wybór zdjęcia (jeden naraz; dialog jest modalny).
    // Po śmierci procesu w trakcie wyboru wynik przepada i zdjęcie
    // trzeba wybrać jeszcze raz — bez crasha i bez zmiany tła.
    private static String pendingAddress;
    private static Runnable pendingAfterChange;

    /**
     * Wybór tła rozmowy: Domyślne (globalne) + wzory + brak +
     * własne zdjęcie tylko tej rozmowy (i jego usunięcie, gdy
     * zapisane). Zdjęcie jest kopiowane do pamięci aplikacji
     * (ChatBackground), bez uprawnień do galerii.
     */
    public static void showBackgroundPicker(final Activity activity,
                                            final String address,
                                            final String title,
                                            final Runnable afterChange) {
        if (address == null || address.trim().isEmpty()) {
            Toast.makeText(activity, "Brak numeru rozmówcy.",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        ThreadAppearanceLogic.Appearance current =
                ThreadAppearance.forAddress(activity, address);
        boolean threadPhotoFile = ChatBackground.hasThreadPhoto(activity,
                address);
        java.util.List<String> names = new java.util.ArrayList<>();
        names.add(ThreadAppearanceLogic.backgroundName(
                ThreadAppearanceLogic.BG_DEFAULT)
                + (ChatBackground.hasPhoto(activity)
                        ? " — własne zdjęcie globalne" : ""));
        for (String name : ThreadAppearanceLogic.BG_NAMES) names.add(name);
        final int ownPhotoIndex = names.size();
        names.add(current.ownPhoto && threadPhotoFile
                ? "Własne zdjęcie tylko tej rozmowy (ustawione — wybierz inne)"
                : threadPhotoFile
                        ? "Własne zdjęcie tylko tej rozmowy (zapisane)"
                        : "Własne zdjęcie tylko tej rozmowy…");
        final int removePhotoIndex = threadPhotoFile ? names.size() : -1;
        if (threadPhotoFile) {
            names.add("Usuń zdjęcie tła tej rozmowy");
        }
        int checked;
        if (current.ownPhoto && threadPhotoFile) {
            checked = ownPhotoIndex;
        } else if (current.background == ThreadAppearanceLogic.BG_DEFAULT) {
            checked = 0;
        } else {
            checked = current.background + 1;
        }
        String who = title == null || title.isEmpty() ? address : title;
        Ui.dialog(activity)
                .setTitle("Tło rozmowy: " + who)
                .setSingleChoiceItems(
                        names.toArray(new String[0]), checked, (d, which) -> {
                    d.dismiss();
                    if (which == ownPhotoIndex) {
                        // Zapisane zdjęcie można włączyć od razu;
                        // długie przytrzymanie nie jest potrzebne —
                        // ponowny wybór innego zdjęcia: najpierw
                        // usuń albo wybierz po wyłączeniu. Żeby nie
                        // blokować wymiany zdjęcia, gdy jest już
                        // włączone, otwieramy wybór pliku.
                        if (threadPhotoFile && !current.ownPhoto) {
                            ThreadAppearance.setOwnPhoto(activity, address,
                                    true);
                            Toast.makeText(activity,
                                    "Tło rozmowy: własne zdjęcie tej rozmowy.",
                                    Toast.LENGTH_SHORT).show();
                            if (afterChange != null) afterChange.run();
                        } else {
                            pickThreadPhoto(activity, address, afterChange);
                        }
                        return;
                    }
                    if (which == removePhotoIndex) {
                        ThreadAppearance.clearOwnPhoto(activity, address);
                        Toast.makeText(activity,
                                "Usunięto zdjęcie tła tej rozmowy.",
                                Toast.LENGTH_SHORT).show();
                        if (afterChange != null) afterChange.run();
                        return;
                    }
                    int bg = which == 0
                            ? ThreadAppearanceLogic.BG_DEFAULT : which - 1;
                    ThreadAppearance.setBackground(activity, address, bg);
                    Toast.makeText(activity, "Tło rozmowy: "
                                    + ThreadAppearanceLogic.backgroundName(bg) + ".",
                            Toast.LENGTH_SHORT).show();
                    if (afterChange != null) afterChange.run();
                })
                .setNegativeButton("Anuluj", null)
                .show();
    }

    /** Otwiera systemowy wybór zdjęcia (SAF, bez uprawnienia do galerii). */
    private static void pickThreadPhoto(Activity activity, String address,
                                        Runnable afterChange) {
        pendingAddress = address;
        pendingAfterChange = afterChange;
        android.content.Intent i =
                new android.content.Intent(
                        android.content.Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(android.content.Intent.CATEGORY_OPENABLE);
        i.setType("image/*");
        try {
            activity.startActivityForResult(i, REQ_THREAD_BG_PHOTO);
        } catch (Exception e) {
            pendingAddress = null;
            pendingAfterChange = null;
            Toast.makeText(activity,
                    "Nie udało się otworzyć wyboru zdjęcia.",
                    Toast.LENGTH_LONG).show();
        }
    }

    /**
     * Obsługa wyniku wyboru zdjęcia tła rozmowy. Ekran wołający
     * (MainActivity / ConversationActivity) przekazuje tu swój
     * onActivityResult; zwraca true, gdy wynik dotyczył tła.
     * Zapis zdjęcia odbywa się w tle, potem afterChange z dialogu.
     */
    public static boolean onActivityResult(final Activity activity,
                                           int requestCode, int resultCode,
                                           android.content.Intent data) {
        if (requestCode != REQ_THREAD_BG_PHOTO) return false;
        final String address = pendingAddress;
        final Runnable afterChange = pendingAfterChange;
        pendingAddress = null;
        pendingAfterChange = null;
        if (address == null || resultCode != Activity.RESULT_OK
                || data == null || data.getData() == null) {
            return true; // anulowano albo proces odtworzono — bez zmian
        }
        final android.net.Uri uri = data.getData();
        final android.content.Context app = activity.getApplicationContext();
        Toast.makeText(activity, "Zapisywanie zdjęcia tła rozmowy…",
                Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            final boolean ok = ThreadAppearance.saveOwnPhoto(app, address,
                    uri);
            activity.runOnUiThread(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                Toast.makeText(activity, ok
                                ? "Tło rozmowy: własne zdjęcie tej rozmowy."
                                : "Nie udało się zapisać zdjęcia tła.",
                        Toast.LENGTH_LONG).show();
                if (ok && afterChange != null) afterChange.run();
            });
        }).start();
        return true;
    }
}
