package pl.piotr.wiadomosci;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

/**
 * Spokojna zielona paleta i kształty rysowane programowo.
 * Układ inspirowany komunikatorami, bez kopiowania cudzych znaków.
 */
public final class Ui {
    private Ui() {}

    // Paleta jasna
    static final int L_HEADER = Color.rgb(47, 93, 80);      // głęboka szałwia / petrol
    static final int L_ACCENT = Color.rgb(46, 125, 91);     // spokojna zieleń
    static final int L_BG = Color.rgb(244, 247, 242);
    static final int L_SEARCH = Color.rgb(230, 237, 228);
    static final int L_TEXT = Color.rgb(27, 42, 36);
    static final int L_MUTED = Color.rgb(71, 99, 85);
    static final int L_DIVIDER = Color.rgb(222, 231, 220);
    static final int L_CHAT_BG = Color.rgb(233, 239, 230);  // kremowo-zielonkawy
    static final int L_BUBBLE_IN = Color.WHITE;
    static final int L_BUBBLE_OUT = Color.rgb(205, 232, 210);
    static final int L_PILL = Color.WHITE;

    // Paleta ciemna
    static final int D_HEADER = Color.rgb(30, 51, 44);
    static final int D_ACCENT = Color.rgb(62, 156, 107);
    static final int D_BG = Color.rgb(16, 23, 20);
    static final int D_SEARCH = Color.rgb(34, 48, 42);
    static final int D_TEXT = Color.rgb(230, 239, 233);
    static final int D_MUTED = Color.rgb(183, 201, 190);
    static final int D_DIVIDER = Color.rgb(38, 54, 47);
    static final int D_CHAT_BG = Color.rgb(19, 27, 23);     // grafitowo-zielony
    static final int D_BUBBLE_IN = Color.rgb(34, 48, 42);
    static final int D_BUBBLE_OUT = Color.rgb(36, 92, 70);
    static final int D_PILL = Color.rgb(34, 48, 42);

    // Wybór koloru: dane i logika kontrastu w Palette (testowalne na JVM).
    public static final String[] COLOR_NAMES = Palette.COLOR_NAMES;
    private static final int[] HEADER_LIGHT = Palette.HEADER_LIGHT;
    private static final int[] HEADER_DARK = Palette.HEADER_DARK;
    private static final int[] ACCENT_LIGHT = Palette.ACCENT_LIGHT;
    private static final int[] ACCENT_DARK = Palette.ACCENT_DARK;
    private static final int[] BUBBLE_OUT_LIGHT = Palette.BUBBLE_OUT_LIGHT;
    private static final int[] BUBBLE_OUT_DARK = Palette.BUBBLE_OUT_DARK;
    private static final int[] ACCENT_TEXT_LIGHT = Palette.ACCENT_TEXT_LIGHT;
    private static final int[] ACCENT_TEXT_DARK = Palette.ACCENT_TEXT_DARK;

    private static int shade(Context c) { return Prefs.colorIndex(c); }

    // ---- Style wyglądu ----
    // 0 klasyczny (dopracowany v0.31.0: hierarchia typografii,
    // separatory, delikatne zaokrąglenia tylko dymków),
    // 2 Soft UI / neumorfizm (beżowo-szara powierzchnia, miękkie
    // wypukłe elementy; ciemny wariant grafitowy),
    // Dawne style 1 i 3 usunięte; zapisane wartości migrują
    // odpowiednio do Klasycznego i Soft UI. Czcionka systemowa.

    public static int style(Context c) {
        return Prefs.uiStyle(c);
    }

    public static boolean soft(Context c) {
        return style(c) == Prefs.STYLE_SOFT;
    }


    /** Miękki styl Soft UI: okrągłe kształty. */
    public static boolean softShapes(Context c) {
        return soft(c);
    }

    /** Tryb AMOLED: czysta czerń (v0.31.0). */
    public static boolean amoled(Context c) {
        return Prefs.amoled(c);
    }

    /** Rozmiar nagłówka ekranu wg stylu (miękkie = nieco większy). */
    public static float titleSize(Context c, float base) {
        return softShapes(c) ? base + 3f : base;
    }

    // ---- Gęstość interfejsu (v0.31.0) ----

    /** Odstęp w px wg gęstości (zwarty/wygodny); cele dotykowe bez zmian. */
    public static int pad(Context c, int dp) {
        return Util.dp(c, AppearanceLogic.scaledDp(dp, Prefs.density(c)));
    }

    // ---- Animacje (v0.31.0) ----

    /**
     * Delikatne pojawienie się widoku (fade + lekki ruch w górę).
     * Szanuje systemowe wyłączenie animacji (skala animacji 0).
     */
    public static void animateIn(View v) {
        if (v == null || !animationsEnabled(v.getContext())) return;
        v.setAlpha(0f);
        v.setTranslationY(Util.dp(v.getContext(), 10));
        v.animate().alpha(1f).translationY(0f).setDuration(220)
                .setInterpolator(new android.view.animation.DecelerateInterpolator())
                .start();
    }

    /** Animacja nowego dymka: fade + wzrost z dołu (krótka). */
    public static void animateBubble(View v) {
        if (v == null || !animationsEnabled(v.getContext())) return;
        v.setAlpha(0f);
        v.setScaleX(0.96f);
        v.setScaleY(0.96f);
        v.setTranslationY(Util.dp(v.getContext(), 8));
        v.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f)
                .setDuration(200)
                .setInterpolator(new android.view.animation.DecelerateInterpolator())
                .start();
    }

    /** Czy system nie wyłączył animacji (dostępność / oszczędzanie). */
    public static boolean animationsEnabled(Context c) {
        try {
            android.content.ContentResolver resolver = c.getContentResolver();
            float animator = android.provider.Settings.Global.getFloat(
                    resolver,
                    android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
            float transition = android.provider.Settings.Global.getFloat(
                    resolver,
                    android.provider.Settings.Global.TRANSITION_ANIMATION_SCALE, 1f);
            float window = android.provider.Settings.Global.getFloat(
                    resolver,
                    android.provider.Settings.Global.WINDOW_ANIMATION_SCALE, 1f);
            return animator > 0f && transition > 0f && window > 0f;
        } catch (Exception e) {
            return true;
        }
    }

    /** Przejście między ekranami: przesunięcie + fade (v0.31.0). */
    public static void transition(Activity activity) {
        if (activity == null || !animationsEnabled(activity)) return;
        try {
            if (android.os.Build.VERSION.SDK_INT >= 34) {
                activity.overrideActivityTransition(
                        Activity.OVERRIDE_TRANSITION_OPEN,
                        android.R.anim.fade_in, android.R.anim.fade_out);
            } else {
                activity.overridePendingTransition(
                        android.R.anim.fade_in, android.R.anim.fade_out);
            }
        } catch (Exception ignored) {}
    }

    /** Subtelny błękitny akcent Soft UI (v0.18.0, bez fioletu/różu). */
    static final int SOFT_BLUE = Color.rgb(70, 120, 180);

    /** Mieszanie kolorów: ratio 0 = a, 1 = b. */
    static int blend(int a, int b, float ratio) {
        float r = Math.max(0f, Math.min(1f, ratio));
        return Color.rgb(
                Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * r),
                Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * r),
                Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * r));
    }

    // ---- Gotowe motywy (v0.13.0) ----
    // Gdy wybrany jest gotowy motyw (Palette.THEME_NAMES), wszystkie
    // kolory poniżej biorą komplet motywu: akcent, pasek górny, tła,
    // dymki i teksty, w trybie jasnym i ciemnym. Przy „Własnym kolorze”
    // (Prefs.THEME_PRESET = -1) działa dotychczasowy wybór koloru.

    /** Gotowy motyw albo Palette.CUSTOM_THEME dla własnego koloru. */
    public static int themePreset(Context c) { return Prefs.themePreset(c); }

    /** Próbka koloru do palety w ustawieniach. */
    public static int swatch(Context c, int idx) {
        if (idx < 0 || idx >= COLOR_NAMES.length) idx = 0;
        return Util.isDark(c) ? ACCENT_DARK[idx] : ACCENT_LIGHT[idx];
    }

    /** Próbki podglądu motywu: {akcent, pasek górny, dymek własny, tło}. */
    public static int[] themeSwatches(Context c, int theme) {
        boolean dark = Util.isDark(c);
        return new int[]{
                Palette.themeAccent(theme, dark),
                Palette.themePrimaryContainer(theme, dark),
                Palette.themeBubbleOut(theme, dark),
                Palette.themeBg(theme, dark)};
    }

    public static int header(Context c) {
        int t = themePreset(c);
        if (Palette.isTheme(t)) return Palette.themeHeader(t, Util.isDark(c));
        return Util.isDark(c) ? HEADER_DARK[shade(c)] : HEADER_LIGHT[shade(c)];
    }

    // ---- Material Design 3: powierzchnie tonalne ----
    // Pasek górny jest tonalny (primaryContainer), a nie płasko nasycony;
    // tekst i ikony na nim mają kolor onPrimaryContainer (kontrast AA).

    /** Tonalny pasek górny (Material 3 top app bar). */
    public static int topBar(Context c) {
        if (amoled(c)) return Color.BLACK;
        if (softShapes(c)) return bg(c);
        int t = themePreset(c);
        int base = Palette.isTheme(t)
                ? Palette.themePrimaryContainer(t, Util.isDark(c))
                : Palette.primaryContainer(shade(c), Util.isDark(c));
        return base;
    }

    /** Tekst i ikony na tonalnym pasku górnym. */
    public static int onTopBar(Context c) {
        return accentText(c);
    }

    /** Kontener tonalny: chipy widoków, FAB. */
    public static int primaryContainer(Context c) {
        if (amoled(c)) return Color.rgb(18, 18, 18);
        // Soft UI: delikatny błękitny akcent.
        if (soft(c)) return blend(bg(c), SOFT_BLUE, Util.isDark(c) ? 0.28f : 0.20f);
        return topBar(c);
    }

    public static int onPrimaryContainer(Context c) {
        return accentText(c);
    }

    /** Powierzchnia karty (surface). */
    public static int surface(Context c) {
        if (amoled(c)) return Color.rgb(10, 10, 10);
        if (soft(c)) {
            // v0.18.0: karta wyraźnie jaśniejsza od tła + cień —
            // elementy Soft UI nie zlewają się już z powierzchnią.
            return Util.isDark(c) ? Color.rgb(45, 48, 47)
                    : Color.rgb(242, 239, 232);
        }
        int t = themePreset(c);
        return Palette.isTheme(t)
                ? Palette.themeSurface(t, Util.isDark(c))
                : Palette.surface(shade(c), Util.isDark(c));
    }

    /** Powierzchnia wariantowa (surfaceVariant): pola i chipy. */
    public static int surfaceVariant(Context c) {
        if (amoled(c)) return Color.rgb(22, 22, 22);
        if (soft(c)) {
            int base = Util.isDark(c) ? Color.rgb(39, 42, 41)
                    : Color.rgb(224, 221, 213);
            return blend(base, SOFT_BLUE, 0.10f);
        }
        int t = themePreset(c);
        return Palette.isTheme(t)
                ? Palette.themeSurfaceVariant(t, Util.isDark(c))
                : Palette.surfaceVariant(shade(c), Util.isDark(c));
    }

    /** Delikatny obrys (outline) kart i pól. */
    public static int outline(Context c) {
        if (amoled(c)) return Color.rgb(42, 42, 42);
        if (soft(c)) {
            return Util.isDark(c) ? Color.rgb(70, 76, 74)
                    : Color.rgb(203, 199, 189);
        }
        int t = themePreset(c);
        if (Palette.isTheme(t)) return Palette.themeOutline(t, Util.isDark(c));
        return Util.isDark(c) ? Color.rgb(62, 80, 71) : Color.rgb(196, 212, 201);
    }

    public static int accent(Context c) {
        int t = themePreset(c);
        if (Palette.isTheme(t)) return Palette.themeAccent(t, Util.isDark(c));
        return Util.isDark(c) ? ACCENT_DARK[shade(c)] : ACCENT_LIGHT[shade(c)];
    }

    /** Tekst/ikony na tle akcentu (kontrast AA w obu trybach). */
    public static int onAccent(Context c) { return Palette.onAccent(accent(c)); }

    public static int bg(Context c) {
        if (amoled(c)) return Color.BLACK;
        if (soft(c)) {
            return Util.isDark(c) ? Color.rgb(34, 37, 36)
                    : Color.rgb(233, 230, 223);
        }
        int t = themePreset(c);
        return Palette.isTheme(t) ? Palette.themeBg(t, Util.isDark(c))
                : (Util.isDark(c) ? D_BG : L_BG);
    }

    /** Pole wyszukiwania / powierzchnia wariantowa Material. */
    public static int searchBg(Context c) { return surfaceVariant(c); }

    public static int text(Context c) {
        if (soft(c)) {
            return Util.isDark(c) ? Color.rgb(235, 238, 236)
                    : Color.rgb(45, 43, 38);
        }
        int t = themePreset(c);
        if (Palette.isTheme(t)) return Palette.themeText(t, Util.isDark(c));
        return Util.isDark(c) ? D_TEXT : L_TEXT;
    }

    public static int muted(Context c) {
        if (soft(c)) {
            // Neutralna szarość Soft UI (kontrast AA na beżowym tle
            // i grafitowej powierzchni ciemnego wariantu).
            return Util.isDark(c) ? Color.rgb(188, 194, 190)
                    : Color.rgb(92, 88, 78);
        }
        int t = themePreset(c);
        if (Palette.isTheme(t)) return Palette.themeMuted(t, Util.isDark(c));
        return Util.isDark(c) ? D_MUTED : L_MUTED;
    }

    public static int divider(Context c) {
        if (amoled(c)) return Color.rgb(34, 34, 34);
        int t = themePreset(c);
        if (Palette.isTheme(t)) return Palette.themeDivider(t, Util.isDark(c));
        return Util.isDark(c) ? D_DIVIDER : L_DIVIDER;
    }

    public static int chatBg(Context c) {
        if (amoled(c)) return Color.BLACK;
        if (softShapes(c)) return bg(c);
        int t = themePreset(c);
        return Palette.isTheme(t) ? Palette.themeChatBg(t, Util.isDark(c))
                : (Util.isDark(c) ? D_CHAT_BG : L_CHAT_BG);
    }

    public static int bubbleIn(Context c) {
        if (amoled(c)) return Color.rgb(26, 26, 26);
        int t = themePreset(c);
        if (Palette.isTheme(t)) return Palette.themeBubbleIn(t, Util.isDark(c));
        return surface(c);
    }

    public static int bubbleOut(Context c) {
        int t = themePreset(c);
        int base = Palette.isTheme(t) ? Palette.themeBubbleOut(t, Util.isDark(c))
                : (Util.isDark(c) ? BUBBLE_OUT_DARK[shade(c)]
                        : BUBBLE_OUT_LIGHT[shade(c)]);
        if (soft(c)) return blend(base, SOFT_BLUE, Util.isDark(c) ? 0.30f : 0.22f);
        return base;
    }

    /** Karty i paski: powierzchnia aplikacji. */
    public static int pill(Context c) { return surface(c); }

    /** Akcent jako kolor tekstu — ciemniejszy w jasnym, jaśniejszy w ciemnym (kontrast AA). */
    public static int accentText(Context c) {
        if (soft(c)) {
            // Błękit Soft UI przyciemniony/rozjaśniony do kontrastu AA
            // na beżowej/grafitowej powierzchni.
            return Util.isDark(c) ? Color.rgb(150, 190, 235)
                    : Color.rgb(43, 90, 145);
        }
        int t = themePreset(c);
        if (Palette.isTheme(t)) return Palette.themeAccentText(t, Util.isDark(c));
        return Util.isDark(c) ? ACCENT_TEXT_DARK[shade(c)] : ACCENT_TEXT_LIGHT[shade(c)];
    }

    // ---- Kolor osobny dla rozmowy (v0.13.0) ----
    // Kod koloru: ThreadAppearanceLogic (-1 domyślny, 0..8 paleta,
    // 100..105 gotowy motyw). Dymki wychodzące i akcenty rozmowy.

    /** Akcent rozmowy o podanym kodzie koloru. */
    public static int accentFor(Context c, int colorCode) {
        int code = ThreadAppearanceLogic.safeColor(colorCode);
        boolean dark = Util.isDark(c);
        if (code == ThreadAppearanceLogic.COLOR_DEFAULT) return accent(c);
        if (ThreadAppearanceLogic.isThemeColor(code)) {
            return Palette.themeAccent(
                    code - ThreadAppearanceLogic.THEME_OFFSET, dark);
        }
        return dark ? ACCENT_DARK[code] : ACCENT_LIGHT[code];
    }

    /** Kolor dymka wychodzącego rozmowy o podanym kodzie koloru. */
    public static int bubbleOutFor(Context c, int colorCode) {
        int code = ThreadAppearanceLogic.safeColor(colorCode);
        boolean dark = Util.isDark(c);
        if (code == ThreadAppearanceLogic.COLOR_DEFAULT) return bubbleOut(c);
        int base;
        if (ThreadAppearanceLogic.isThemeColor(code)) {
            base = Palette.themeBubbleOut(
                    code - ThreadAppearanceLogic.THEME_OFFSET, dark);
        } else {
            base = dark ? BUBBLE_OUT_DARK[code] : BUBBLE_OUT_LIGHT[code];
        }
        if (soft(c)) return blend(base, SOFT_BLUE, dark ? 0.30f : 0.22f);
        return base;
    }

    /** Tonalny pasek górny rozmowy o podanym kodzie koloru. */
    public static int topBarFor(Context c, int colorCode) {
        int code = ThreadAppearanceLogic.safeColor(colorCode);
        boolean dark = Util.isDark(c);
        if (code == ThreadAppearanceLogic.COLOR_DEFAULT) return topBar(c);
        if (amoled(c)) return Color.BLACK;
        if (softShapes(c)) return bg(c);
        int base;
        if (ThreadAppearanceLogic.isThemeColor(code)) {
            base = Palette.themePrimaryContainer(
                    code - ThreadAppearanceLogic.THEME_OFFSET, dark);
        } else {
            base = Palette.primaryContainer(code, dark);
        }
        return base;
    }

    /** Akcent jako tekst w rozmowie o podanym kodzie koloru (kontrast AA). */
    public static int accentTextFor(Context c, int colorCode) {
        int code = ThreadAppearanceLogic.safeColor(colorCode);
        boolean dark = Util.isDark(c);
        if (code == ThreadAppearanceLogic.COLOR_DEFAULT) return accentText(c);
        if (ThreadAppearanceLogic.isThemeColor(code)) {
            return Palette.themeAccentText(
                    code - ThreadAppearanceLogic.THEME_OFFSET, dark);
        }
        return dark ? ACCENT_TEXT_DARK[code] : ACCENT_TEXT_LIGHT[code];
    }

    /** Próbka koloru rozmowy do wyboru w menu (akcent jasny/ciemny). */
    public static int swatchFor(Context c, int colorCode) {
        return accentFor(c, colorCode);
    }

    /**
     * Dialog zawsze w palecie aplikacji (jasny/ciemny wg ustawienia motywu),
     * a nie wg motywu systemu — koniec z ciemnym tekstem na ciemnym tle.
     */
    public static AlertDialog.Builder dialog(Activity activity) {
        int style = Util.isDark(activity) ? R.style.AppDialogDark : R.style.AppDialogLight;
        return new AlertDialog.Builder(new ContextThemeWrapper(activity, style));
    }

    /**
     * Paski systemowe dopasowane do tonalnego paska górnego (Material 3):
     * w trybie jasnym ciemne ikony na jasnym pasku statusu.
     */
    public static void applySystemBars(Activity activity) {
        try {
            android.view.Window w = activity.getWindow();
            w.setStatusBarColor(topBar(activity));
            w.setNavigationBarColor(bg(activity));
            int flags = w.getDecorView().getSystemUiVisibility();
            if (Util.isDark(activity)) {
                flags &= ~android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                flags &= ~android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            } else {
                flags |= android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                flags |= android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
            w.getDecorView().setSystemUiVisibility(flags);
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.view.WindowInsetsController ctl = w.getInsetsController();
                if (ctl != null) {
                    int mask = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    int appearance = Util.isDark(activity) ? 0
                            : android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                    | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    ctl.setSystemBarsAppearance(appearance, mask);
                }
            }
        } catch (Exception ignored) {}
    }

    /** Czytelna ikona zębatki rysowana programowo (zamiast emoji). */
    public static View gearIcon(Context c, int sizeDp, final int color) {
        View v = new View(c) {
            @Override protected void onDraw(Canvas canvas) {
                super.onDraw(canvas);
                float cx = getWidth() / 2f, cy = getHeight() / 2f;
                float rOut = Math.min(cx, cy) * 0.92f;
                float rBody = rOut * 0.72f;
                Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
                paint.setColor(color);
                // Zęby: 8 trapezów wokół koła.
                for (int i = 0; i < 8; i++) {
                    canvas.save();
                    canvas.rotate(i * 45f, cx, cy);
                    Path tooth = new Path();
                    float w1 = rOut * 0.20f, w2 = rOut * 0.30f;
                    tooth.moveTo(cx - w1, cy - rOut);
                    tooth.lineTo(cx + w1, cy - rOut);
                    tooth.lineTo(cx + w2, cy - rBody * 0.82f);
                    tooth.lineTo(cx - w2, cy - rBody * 0.82f);
                    tooth.close();
                    canvas.drawPath(tooth, paint);
                    canvas.restore();
                }
                // Korpus i otwór kwadratowe (wygląd bez zaokrągleń, v0.14.2).
                canvas.drawRect(cx - rBody, cy - rBody, cx + rBody, cy + rBody, paint);
                paint.setXfermode(new android.graphics.PorterDuffXfermode(
                        android.graphics.PorterDuff.Mode.CLEAR));
                float hole = rBody * 0.42f;
                canvas.drawRect(cx - hole, cy - hole, cx + hole, cy + hole, paint);
            }
        };
        v.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        int size = Util.dp(c, sizeDp);
        v.setLayoutParams(new android.widget.LinearLayout.LayoutParams(size, size));
        return v;
    }

    /**
     * Tło elementu wg stylu: klasyczny = ostre rogi kart
     * (dymki mają osobne, delikatne zaokrąglenie — bubbleBg),
     * Soft UI = min. 14 dp.
     */
    public static GradientDrawable rounded(Context c, int color, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setColor(color);
        int radius = soft(c) ? Math.max(14, radiusDp) : 0;
        d.setCornerRadius(Util.dp(c, radius));
        return d;
    }

    /**
     * Tło dymka wiadomości wg stylu (v0.31.0): klasyczny delikatne
     * zaokrąglenie 10 dp, Soft UI 18 dp.
     */
    public static GradientDrawable bubbleBg(Context c, int color) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setColor(color);
        d.setCornerRadius(Util.dp(c,
                AppearanceLogic.bubbleRadiusDp(style(c))));
        return d;
    }

    /** Tło awatara/FAB/badge: klasyczny kwadrat, Soft UI koło. */
    public static GradientDrawable oval(Context c, int color) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(style(c) == Prefs.STYLE_CLASSIC
                ? GradientDrawable.RECTANGLE : GradientDrawable.OVAL);
        d.setColor(color);
        d.setCornerRadius(0);
        return d;
    }

    /** Zgodność wywołań bez kontekstu: kształt klasyczny. */
    public static GradientDrawable oval(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setColor(color);
        d.setCornerRadius(0);
        return d;
    }

    /**
     * Kolory awatarów z inicjałem (v0.31.0): błękity, zielenie
     * i beże — bez fioletu i różu; wybór stabilny wg nazwy/numeru.
     */
    private static final int[] AVATAR_COLORS = {
            Color.rgb(46, 125, 91), Color.rgb(36, 108, 178),
            Color.rgb(38, 110, 96), Color.rgb(70, 120, 180),
            Color.rgb(92, 138, 72), Color.rgb(28, 130, 140),
            Color.rgb(150, 118, 72), Color.rgb(54, 102, 82),
            Color.rgb(84, 140, 110), Color.rgb(52, 96, 150),
            Color.rgb(120, 128, 64), Color.rgb(66, 122, 92)
    };

    public static TextView avatar(Context c, String title, int sizeDp) {
        TextView v = new TextView(c);
        String initial = AppearanceLogic.avatarInitial(title);
        int color = AVATAR_COLORS[AppearanceLogic.avatarColorIndex(
                title, AVATAR_COLORS.length)];
        v.setText(initial);
        v.setTextColor(Color.WHITE);
        // Tekst w sp rośnie z systemowym fontScale, więc pudełko
        // awatara też rośnie (ScalingLogic), inaczej inicjał byłby
        // ucinany przy dużej czcionce systemowej.
        int boxDp = ScalingLogic.textElementDp(sizeDp, fontScale(c));
        v.setTextSize(sizeDp * 0.42f);
        v.setTypeface(font(c, true));
        v.setGravity(Gravity.CENTER);
        v.setBackground(oval(c, color));
        int size = Util.dp(c, boxDp);
        v.setLayoutParams(new android.widget.LinearLayout.LayoutParams(size, size));
        return v;
    }

    /** Systemowa wielkość czcionki (fontScale z ustawień telefonu). */
    public static float fontScale(Context c) {
        try {
            return ScalingLogic.safeFontScale(
                    c.getResources().getConfiguration().fontScale);
        } catch (Exception e) {
            return 1f;
        }
    }

    // ---- Czcionka: wyłącznie systemowa (v0.14.4) ----
    // Brak wyboru czcionki w aplikacji: zawsze domyślna czcionka
    // ustawiona w systemie telefonu (Typeface.DEFAULT), także gdy
    // użytkownik zmieni ją w ustawieniach telefonu/motywie systemowym.

    /**
     * Systemowa korekta grubości czcionki (np. „Pogrubiony tekst”
     * w ustawieniach telefonu): Configuration.fontWeightAdjustment
     * od API 31, awaryjnie ustawienie globalne. Zwykle 0 albo +300.
     * Zmiana ustawienia systemowego odtwarza aktywności (brak
     * configChanges w manifeście), więc grubość aktualizuje się sama.
     */
    public static int systemWeightAdjustment(Context c) {
        try {
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                int adj = c.getResources().getConfiguration().fontWeightAdjustment;
                if (adj != 0 && adj != android.content.res.Configuration.FONT_WEIGHT_ADJUSTMENT_UNDEFINED) {
                    return Math.max(-300, Math.min(500, adj));
                }
            }
            int adj = android.provider.Settings.Global.getInt(
                    c.getContentResolver(), "font_weight_adjustment", 0);
            return Math.max(-300, Math.min(500, adj));
        } catch (Exception e) {
            return 0;
        }
    }

    /**
     * Czcionka systemowa telefonu; grubość automatyczna z ustawień
     * systemu (400 + korekta systemowa), nagłówki o 200 grubsze
     * od tekstu. Rodzina zawsze domyślna systemowa — bez wyboru.
     */
    public static Typeface font(Context c, boolean bold) {
        int weight = Palette.weightFor(systemWeightAdjustment(c), bold);
        try {
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                Typeface tf = Typeface.create(Typeface.DEFAULT, weight, false);
                if (tf != null) return tf;
            }
        } catch (Exception ignored) {}
        return (bold || weight >= 600) ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT;
    }

    /**
     * Stosuje czcionkę systemową do całego drzewa widoków, zachowując
     * pogrubienie tam, gdzie widok miał je wcześniej.
     */
    public static void applyFont(Context c, View root) {
        if (root == null) return;
        if (root instanceof TextView) {
            TextView tv = (TextView) root;
            Typeface current = tv.getTypeface();
            boolean bold = current != null && current.isBold();
            tv.setTypeface(font(c, bold));
        }
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                applyFont(c, group.getChildAt(i));
            }
        }
    }

    public static int linkColor(Context c) { return accentText(c); }

    /**
     * Edge-to-edge (Android 15 wymusza rysowanie pod paskami systemowymi
     * przy targetSdk 35): nagłówek dostaje dodatkowy padding u góry,
     * a dolny element — u dołu, także przy klawiaturze (IME).
     */
    public static void applyWindowInsets(final View root, final View header,
                                         final View bottom) {
        final int headerTop = header != null ? header.getPaddingTop() : 0;
        final int bottomPad = bottom != null ? bottom.getPaddingBottom() : 0;
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top = insets.getSystemWindowInsetTop();
            int bottomInset = insets.getSystemWindowInsetBottom();
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(
                        android.view.WindowInsets.Type.systemBars()
                                | android.view.WindowInsets.Type.displayCutout());
                android.graphics.Insets ime = insets.getInsets(
                        android.view.WindowInsets.Type.ime());
                top = bars.top;
                bottomInset = Math.max(bars.bottom, ime.bottom);
            }
            if (header != null) {
                header.setPadding(header.getPaddingLeft(), headerTop + top,
                        header.getPaddingRight(), header.getPaddingBottom());
            }
            if (bottom != null) {
                bottom.setPadding(bottom.getPaddingLeft(), bottom.getPaddingTop(),
                        bottom.getPaddingRight(), bottomPad + bottomInset);
            }
            return insets;
        });
        root.requestApplyInsets();
    }

    /**
     * Pasek „Usunięto · Cofnij” na dole ekranu (ok. 10 s), w stylu aplikacji.
     * parent musi być FrameLayout; poprzedni pasek jest zastępowany.
     */
    public static void showUndoBar(Activity activity,
                                   android.widget.FrameLayout parent,
                                   String text, Runnable onUndo) {
        if (parent == null) return;
        dismissUndoBar(parent);
        android.widget.LinearLayout bar = new android.widget.LinearLayout(activity);
        bar.setTag("undo_bar");
        bar.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(rounded(activity, header(activity), 18));
        bar.setPadding(Util.dp(activity, 16), Util.dp(activity, 6),
                Util.dp(activity, 8), Util.dp(activity, 6));
        bar.setElevation(Util.dp(activity, 8));
        TextView label = new TextView(activity);
        label.setText(text);
        label.setTextColor(Color.WHITE);
        label.setTextSize(14.5f);
        label.setLineSpacing(0, 1.2f);
        bar.addView(label, new android.widget.LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView undo = new TextView(activity);
        undo.setText("Cofnij");
        undo.setTextColor(Color.WHITE);
        undo.setTextSize(15);
        undo.setTypeface(Typeface.DEFAULT_BOLD);
        undo.setGravity(Gravity.CENTER);
        undo.setMinWidth(Util.dp(activity, 72));
        undo.setMinHeight(Util.dp(activity, 48));
        undo.setContentDescription("Cofnij ostatnią akcję");
        undo.setBackground(ripple(activity, header(activity), 14));
        undo.setFocusable(true);
        undo.setOnClickListener(v -> {
            dismissUndoBar(parent);
            if (onUndo != null) onUndo.run();
        });
        bar.addView(undo);
        android.widget.FrameLayout.LayoutParams lp =
                new android.widget.FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.BOTTOM);
        lp.setMargins(Util.dp(activity, 16), 0, Util.dp(activity, 16),
                Util.dp(activity, 88));
        parent.addView(bar, lp);
        applyFont(activity, bar);
        bar.postDelayed(() -> dismissUndoBar(parent), 10000);
    }

    public static void dismissUndoBar(android.widget.FrameLayout parent) {
        if (parent == null) return;
        View old = parent.findViewWithTag("undo_bar");
        if (old != null) parent.removeView(old);
    }

    /**
     * Tło z efektem ripple na prostokątnym kształcie z ostrymi rogami.
     * Kolor fali dopasowany do trybu jasnego/ciemnego.
     */
    public static android.graphics.drawable.Drawable ripple(
            Context c, int color, int radiusDp) {
        GradientDrawable shape = rounded(c, color, radiusDp);
        int rippleColor = Util.isDark(c)
                ? Color.argb(84, 255, 255, 255)
                : Color.argb(64, 0, 0, 0);
        return new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(rippleColor),
                shape, rounded(c, Color.WHITE, radiusDp));
    }

    /** Ripple karty z delikatnym obrysem (wiersze list i ustawień). */
    public static android.graphics.drawable.Drawable cardRipple(
            Context c, int color, int radiusDp) {
        GradientDrawable shape = rounded(c, color, radiusDp);
        shape.setStroke(Math.max(1, Util.dp(c, 1)), outline(c));
        int rippleColor = Util.isDark(c)
                ? Color.argb(84, 255, 255, 255)
                : Color.argb(64, 0, 0, 0);
        GradientDrawable mask = rounded(c, Color.WHITE, radiusDp);
        return new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(rippleColor),
                shape, mask);
    }

    /** Tło karty bez ripple (kontenery, podglądy załączników). */
    public static GradientDrawable cardBg(Context c, int color, int radiusDp) {
        GradientDrawable d = rounded(c, color, radiusDp);
        d.setStroke(Math.max(1, Util.dp(c, 1)), outline(c));
        return d;
    }

    /** Pole wyszukiwania: powierzchnia wariantowa z obrysem. */
    public static GradientDrawable fieldBg(Context c) {
        return cardBg(c, surfaceVariant(c), 28);
    }

    /** Pole pisania: powierzchnia karty z obrysem. */
    public static GradientDrawable inputBg(Context c) {
        return cardBg(c, surface(c), 24);
    }

    /** Czerwień akcji niszczących — czytelna też w trybie ciemnym. */
    public static int dangerText(Context c) {
        return Util.isDark(c) ? Color.rgb(255, 180, 171)
                : Color.rgb(186, 26, 26);
    }

    /**
     * Pusty stan listy: wyśrodkowana karta z tekstem pomocniczym
     * (ten sam wygląd na liście rozmów, w wyszukiwarce i ustawieniach).
     */
    public static void styleEmptyLabel(Context c, TextView label) {
        label.setTextSize(15);
        label.setTextColor(muted(c));
        label.setGravity(Gravity.CENTER);
        label.setLineSpacing(0, 1.3f);
        label.setPadding(Util.dp(c, 24), Util.dp(c, 20),
                Util.dp(c, 24), Util.dp(c, 20));
        label.setBackground(cardBg(c, surface(c), 20));
    }

    /** Nagłówek sekcji listy: mały, pogrubiony, z odstępem liter. */
    public static void styleSectionLabel(Context c, TextView label) {
        label.setTextSize(12.5f);
        label.setTypeface(font(c, true));
        label.setTextColor(accentText(c));
        label.setLetterSpacing(0.04f);
        label.setPadding(Util.dp(c, 4), Util.dp(c, 14),
                Util.dp(c, 4), Util.dp(c, 6));
    }

    /**
     * Karta: powierzchnia tonalna i dopracowany cień wg stylu
     * (v0.22.0): delikatny obrys we wszystkich stylach (cień sam
     * w sobie ginął na jasnym tle, a w ciemnym był za ostry),
     * miększa elewacja i przyciemniony kolor cienia ambient/spot
     * zamiast czystej czerni.
     */
    public static void styleCard(Context c, View card) {
        GradientDrawable bg = rounded(c, surface(c), 20);
        bg.setStroke(Math.max(1, Util.dp(c, 1)), outline(c));
        card.setBackground(bg);
        applyShadow(c, card, elevationDp(c));
    }

    /** Cień elementu wg stylu: klasyczny 2, Soft UI 7 dp. */
    public static int elevationDp(Context c) {
        if (amoled(c)) return 0; // czysta czerń: cień nie ma sensu
        return soft(c) ? 7 : 2;
    }

    /** Elewacja karty/wiersza wg stylu (klasyczny 1, Soft 4). */
    public static int cardElevationDp(Context c) {
        if (amoled(c)) return 0;
        return soft(c) ? 4 : 1;
    }

    /** Elewacja + łagodny kolor cienia (API 28+), bez twardej czerni. */
    public static void applyShadow(Context c, View view, int elevationDp) {
        view.setElevation(Util.dp(c, elevationDp));
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            boolean dark = Util.isDark(c);
            int ambient = dark ? Color.argb(90, 0, 0, 0)
                    : Color.argb(38, 30, 50, 42);
            int spot = dark ? Color.argb(120, 0, 0, 0)
                    : Color.argb(56, 30, 50, 42);
            view.setOutlineAmbientShadowColor(ambient);
            view.setOutlineSpotShadowColor(spot);
        }
    }

    /**
     * Pole pisania wiadomości jak AOSP/Google (v0.22.0): wielka
     * litera na początku zdania, autokorekta, brak trybu
     * pełnoekranowego, opcjonalna klawiatura incognito.
     */
    public static void styleMessageInput(Context c,
                                         android.widget.EditText input) {
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE
                | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                | android.text.InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
                | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        int ime = android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
                | android.view.inputmethod.EditorInfo.IME_FLAG_NO_ENTER_ACTION;
        if (Prefs.getBool(c, Prefs.INCOGNITO_KEYBOARD, false)) {
            ime |= android.view.inputmethod.EditorInfo
                    .IME_FLAG_NO_PERSONALIZED_LEARNING;
        }
        input.setImeOptions(ime);
    }

    /** Przełącznik prostokątny (ostre rogi) w kolorach aplikacji. */
    public static void tintSwitch(Context c, android.widget.Switch sw) {
        boolean dark = Util.isDark(c);
        sw.setTrackDrawable(switchTrack(c,
                dark ? Color.rgb(52, 70, 62) : Color.rgb(205, 218, 209),
                primaryContainer(c), outline(c)));
        sw.setThumbDrawable(switchThumb(c,
                dark ? Color.rgb(150, 168, 158) : Color.rgb(250, 252, 250),
                accent(c), outline(c)));
        sw.setSwitchMinWidth(Util.dp(c, 50));
        sw.setSwitchPadding(Util.dp(c, 3));
    }

    private static android.graphics.drawable.StateListDrawable switchTrack(
            Context c, int offColor, int onColor, int strokeColor) {
        android.graphics.drawable.StateListDrawable states =
                new android.graphics.drawable.StateListDrawable();
        states.addState(new int[]{android.R.attr.state_checked},
                switchShape(c, onColor, strokeColor, 50, 30));
        states.addState(new int[]{},
                switchShape(c, offColor, strokeColor, 50, 30));
        return states;
    }

    private static android.graphics.drawable.StateListDrawable switchThumb(
            Context c, int offColor, int onColor, int strokeColor) {
        android.graphics.drawable.StateListDrawable states =
                new android.graphics.drawable.StateListDrawable();
        states.addState(new int[]{android.R.attr.state_checked},
                switchShape(c, onColor, strokeColor, 22, 22));
        states.addState(new int[]{},
                switchShape(c, offColor, strokeColor, 22, 22));
        return states;
    }

    private static GradientDrawable switchShape(Context c, int color,
            int strokeColor, int widthDp, int heightDp) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(style(c) == Prefs.STYLE_CLASSIC
                ? 0 : Util.dp(c, heightDp / 2));
        d.setColor(color);
        d.setStroke(Math.max(1, Util.dp(c, 1)), strokeColor);
        d.setSize(Util.dp(c, widthDp), Util.dp(c, heightDp));
        return d;
    }

    /** Suwak z prostokątną ścieżką i kwadratowym uchwytem. */
    public static void squareSeekBar(Context c, android.widget.SeekBar seek) {
        GradientDrawable background = rounded(c, surfaceVariant(c), 0);
        background.setSize(0, Util.dp(c, 5));
        GradientDrawable progress = rounded(c, accent(c), 0);
        progress.setSize(0, Util.dp(c, 5));
        android.graphics.drawable.ClipDrawable clipped =
                new android.graphics.drawable.ClipDrawable(progress,
                        Gravity.START, android.graphics.drawable.ClipDrawable.HORIZONTAL);
        android.graphics.drawable.LayerDrawable layers =
                new android.graphics.drawable.LayerDrawable(
                        new android.graphics.drawable.Drawable[]{background, clipped});
        layers.setId(0, android.R.id.background);
        layers.setId(1, android.R.id.progress);
        seek.setProgressDrawable(layers);
        GradientDrawable thumb = rounded(c, accent(c), 0);
        thumb.setStroke(Math.max(1, Util.dp(c, 2)), surface(c));
        thumb.setSize(Util.dp(c, 22), Util.dp(c, 22));
        seek.setThumb(thumb);
        seek.setSplitTrack(false);
    }

    /** Poziomy pasek postępu z ostrymi rogami (odtwarzacz głosówek). */
    public static void squareProgressBar(Context c,
            android.widget.ProgressBar bar) {
        GradientDrawable background = rounded(c, surfaceVariant(c), 0);
        background.setSize(0, Util.dp(c, 5));
        GradientDrawable progress = rounded(c, accent(c), 0);
        progress.setSize(0, Util.dp(c, 5));
        android.graphics.drawable.ClipDrawable clipped =
                new android.graphics.drawable.ClipDrawable(progress,
                        Gravity.START, android.graphics.drawable.ClipDrawable.HORIZONTAL);
        android.graphics.drawable.LayerDrawable layers =
                new android.graphics.drawable.LayerDrawable(
                        new android.graphics.drawable.Drawable[]{background, clipped});
        layers.setId(0, android.R.id.background);
        layers.setId(1, android.R.id.progress);
        bar.setProgressDrawable(layers);
    }

    /**
     * Arkusz dolny: treść wysuwa się od dołu, ostre rogi,
     * powierzchnia tonalna.
     */
    public static AlertDialog bottomSheet(Activity activity, View content) {
        AlertDialog dialog = dialog(activity).setView(content).create();
        android.view.Window w = dialog.getWindow();
        if (w != null) {
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.RECTANGLE);
            bg.setColor(surface(activity));
            if (style(activity) == Prefs.STYLE_CLASSIC) {
                bg.setCornerRadius(0);
            } else {
                float r = Util.dp(activity, 24);
                bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
            }
            bg.setStroke(Math.max(1, Util.dp(activity, 1)),
                    outline(activity));
            w.setBackgroundDrawable(bg);
            w.setDimAmount(0.45f);
            w.addFlags(android.view.WindowManager.LayoutParams
                    .FLAG_DIM_BEHIND);
            w.setGravity(Gravity.BOTTOM);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dialog.show();
        // Szerokość na cały ekran ustawiamy po pokazaniu (okno już istnieje).
        if (w != null) {
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        return dialog;
    }

    // Rodzaje rysowanych ikon (zamiast emoji, spójny styl Material).
    public static final int ICON_OPEN = 1;
    public static final int ICON_READ = 2;
    public static final int ICON_UNREAD = 3;
    public static final int ICON_PIN = 4;
    public static final int ICON_ARCHIVE = 5;
    public static final int ICON_MUTE = 6;
    public static final int ICON_BLOCK = 7;
    public static final int ICON_INFO = 8;
    public static final int ICON_TRASH = 9;
    public static final int ICON_BELL = 10;
    public static final int ICON_UNARCHIVE = 11;
    public static final int ICON_NOTE = 12;

    /** Ikona rysowana programowo (kontur 2dp, styl Material Symbols). */
    public static View icon(Context c, final int kind, final int color, int sizeDp) {
        View v = new View(c) {
            @Override protected void onDraw(Canvas canvas) {
                super.onDraw(canvas);
                float w = getWidth(), h = getHeight();
                float u = Math.min(w, h) / 24f; // siatka 24x24 jak Material
                Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
                p.setColor(color);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2f * u);
                p.setStrokeCap(Paint.Cap.SQUARE);
                p.setStrokeJoin(Paint.Join.MITER);
                Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
                fill.setColor(color);
                fill.setStyle(Paint.Style.FILL);
                switch (kind) {
                    case ICON_OPEN: { // dymek rozmowy
                        android.graphics.RectF r = new android.graphics.RectF(
                                3 * u, 4 * u, 21 * u, 17 * u);
                        canvas.drawRect(r, p);
                        Path tail = new Path();
                        tail.moveTo(8 * u, 17 * u);
                        tail.lineTo(8 * u, 21 * u);
                        tail.lineTo(13 * u, 17 * u);
                        canvas.drawPath(tail, p);
                        break;
                    }
                    case ICON_READ:
                    case ICON_UNREAD: { // koperta
                        android.graphics.RectF r = new android.graphics.RectF(
                                3 * u, 6 * u, 21 * u, 18 * u);
                        canvas.drawRect(r, p);
                        Path flap = new Path();
                        flap.moveTo(4 * u, 7.5f * u);
                        flap.lineTo(12 * u, 13 * u);
                        flap.lineTo(20 * u, 7.5f * u);
                        canvas.drawPath(flap, p);
                        if (kind == ICON_UNREAD) {
                            canvas.drawRect(16.4f * u, 2.4f * u, 21.6f * u, 7.6f * u, fill);
                        }
                        break;
                    }
                    case ICON_PIN: { // pinezka
                        Path pin = new Path();
                        pin.moveTo(9 * u, 3 * u);
                        pin.lineTo(15 * u, 3 * u);
                        pin.lineTo(14 * u, 10 * u);
                        pin.lineTo(18 * u, 14 * u);
                        pin.lineTo(6 * u, 14 * u);
                        pin.lineTo(10 * u, 10 * u);
                        pin.close();
                        canvas.drawPath(pin, p);
                        canvas.drawLine(12 * u, 14 * u, 12 * u, 21 * u, p);
                        break;
                    }
                    case ICON_ARCHIVE:
                    case ICON_UNARCHIVE: { // pudełko archiwum
                        canvas.drawRect(new android.graphics.RectF(
                                3 * u, 4 * u, 21 * u, 9 * u), p);
                        Path box = new Path();
                        box.moveTo(5 * u, 9 * u);
                        box.lineTo(5 * u, 19 * u);
                        box.lineTo(19 * u, 19 * u);
                        box.lineTo(19 * u, 9 * u);
                        canvas.drawPath(box, p);
                        if (kind == ICON_ARCHIVE) {
                            canvas.drawLine(9.5f * u, 13.5f * u, 14.5f * u, 13.5f * u, p);
                        } else {
                            Path up = new Path();
                            up.moveTo(12 * u, 17 * u);
                            up.lineTo(12 * u, 12 * u);
                            up.moveTo(9 * u, 14.5f * u);
                            up.lineTo(12 * u, 11.5f * u);
                            up.lineTo(15 * u, 14.5f * u);
                            canvas.drawPath(up, p);
                        }
                        break;
                    }
                    case ICON_MUTE:
                    case ICON_BELL: { // dzwonek (wyciszony: przekreślony)
                        Path bell = new Path();
                        bell.moveTo(6 * u, 16 * u);
                        bell.lineTo(6 * u, 11 * u);
                        bell.cubicTo(6 * u, 7 * u, 8.5f * u, 5 * u, 12 * u, 5 * u);
                        bell.cubicTo(15.5f * u, 5 * u, 18 * u, 7 * u, 18 * u, 11 * u);
                        bell.lineTo(18 * u, 16 * u);
                        bell.lineTo(20 * u, 19 * u);
                        bell.lineTo(4 * u, 19 * u);
                        bell.close();
                        canvas.drawPath(bell, p);
                        canvas.drawRect(10.6f * u, 2.2f * u, 13.4f * u, 5 * u, fill);
                        if (kind == ICON_MUTE) {
                            canvas.drawLine(4 * u, 4 * u, 20 * u, 20 * u, p);
                        }
                        break;
                    }
                    case ICON_BLOCK: { // zakaz (kwadratowa ramka)
                        canvas.drawRect(3.5f * u, 3.5f * u, 20.5f * u, 20.5f * u, p);
                        float d = 6f * u;
                        canvas.drawLine(12 * u - d, 12 * u + d,
                                12 * u + d, 12 * u - d, p);
                        break;
                    }
                    case ICON_INFO: {
                        canvas.drawRect(3.5f * u, 3.5f * u, 20.5f * u, 20.5f * u, p);
                        canvas.drawRect(10.5f * u, 6.5f * u, 13.5f * u, 9.5f * u, fill);
                        canvas.drawLine(12 * u, 11.5f * u, 12 * u, 16.5f * u, p);
                        break;
                    }
                    case ICON_TRASH: { // kosz
                        canvas.drawLine(4 * u, 7 * u, 20 * u, 7 * u, p);
                        Path bin = new Path();
                        bin.moveTo(6 * u, 7 * u);
                        bin.lineTo(7.5f * u, 20 * u);
                        bin.lineTo(16.5f * u, 20 * u);
                        bin.lineTo(18 * u, 7 * u);
                        canvas.drawPath(bin, p);
                        canvas.drawLine(9.5f * u, 7 * u, 9.5f * u, 4 * u, p);
                        canvas.drawLine(14.5f * u, 7 * u, 14.5f * u, 4 * u, p);
                        canvas.drawLine(9.5f * u, 4 * u, 14.5f * u, 4 * u, p);
                        canvas.drawLine(10 * u, 11 * u, 10.5f * u, 16.5f * u, p);
                        canvas.drawLine(14 * u, 11 * u, 13.5f * u, 16.5f * u, p);
                        break;
                    }
                    case ICON_NOTE: { // kartka z liniami tekstu
                        canvas.drawRect(new android.graphics.RectF(
                                5 * u, 3 * u, 19 * u, 21 * u), p);
                        canvas.drawLine(8.5f * u, 8 * u, 15.5f * u, 8 * u, p);
                        canvas.drawLine(8.5f * u, 12 * u, 15.5f * u, 12 * u, p);
                        canvas.drawLine(8.5f * u, 16 * u, 13 * u, 16 * u, p);
                        break;
                    }
                    default:
                        canvas.drawRect(9 * u, 9 * u, 15 * u, 15 * u, fill);
                }
            }
        };
        int size = Util.dp(c, sizeDp);
        v.setLayoutParams(new android.widget.LinearLayout.LayoutParams(size, size));
        return v;
    }

    /** Kwadratowy przycisk z symbolem (FAB / wysyłka / załącznik). */
    public static TextView circleButton(Context c, String symbol, int sizeDp,
                                        int bgColor, int fgColor, float textSp) {
        TextView v = new TextView(c);
        v.setText(symbol);
        v.setTextColor(fgColor);
        v.setTextSize(textSp);
        v.setGravity(Gravity.CENTER);
        v.setBackground(ripple(c, bgColor, Math.max(14, sizeDp / 2)));
        v.setClickable(true);
        v.setFocusable(true);
        int size = Util.dp(c, ScalingLogic.textElementDp(sizeDp, fontScale(c)));
        v.setLayoutParams(new android.widget.LinearLayout.LayoutParams(size, size));
        return v;
    }
}
