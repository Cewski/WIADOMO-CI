package pl.piotr.wiadomosci;

import android.app.Activity;
import android.app.Application;
import android.app.KeyguardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.hardware.biometrics.BiometricPrompt;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Blokada aplikacji odciskiem palca / PIN-em systemowym (BiometricPrompt
 * z frameworka).
 *
 * Timeout (S1): po odblokowaniu sesja trwa, dopóki aplikacja jest na
 * pierwszym planie; po wyjściu do tła dłużej niż ustawiony timeout
 * (od razu / 1 / 5 / 15 min, domyślnie 5) powrót wymaga ponownego
 * odblokowania. Działa bez zmian w aktywnościach: istniejące wywołania
 * gate(...) w onCreate respektują timeout, a powrót do już istniejącej
 * aktywności (onResume bez onCreate) obsługują ActivityLifecycleCallbacks
 * rejestrowane leniwie przy pierwszym gate — pokazują ekran blokady jako
 * nakładkę na treść i zdejmują ją po odblokowaniu.
 *
 * FLAG_SECURE (S2): przy włączonej blokadzie i ustawieniu „Ukrywaj
 * treść w niedawnych aplikacjach” okna aktywności dostają FLAG_SECURE
 * (brak miniatury treści w przełączniku aplikacji i na zrzutach ekranu),
 * ustawiane z tych samych callbacków.
 */
public final class AppLock {
    private AppLock() {}

    private static boolean unlocked = false;
    private static long unlockedAtElapsed = 0;
    private static long lastActivityElapsed = 0;
    /** Kiedy aplikacja zeszła do tła (elapsedRealtime); 0 = pierwszy plan. */
    private static long backgroundedAtElapsed = 0;
    private static final Set<Activity> startedActivities =
            Collections.newSetFromMap(new WeakHashMap<>());
    private static boolean callbacksRegistered = false;
    /** Aktywności z widocznym ekranem blokady (nakładką). */
    private static final Set<Activity> lockShowing =
            Collections.newSetFromMap(new WeakHashMap<>());
    private static Runnable pendingUnlock;

    /** Po włączeniu blokady w ustawieniach nie pytamy od razu o odblokowanie. */
    public static void markUnlocked() {
        unlocked = true;
        unlockedAtElapsed = SystemClock.elapsedRealtime();
        lastActivityElapsed = unlockedAtElapsed;
        backgroundedAtElapsed = 0;
    }

    /** Natychmiastowe zablokowanie sesji. */
    public static void lockNow() {
        unlocked = false;
        backgroundedAtElapsed = SystemClock.elapsedRealtime();
    }

    public static boolean enabled(Context c) {
        return Prefs.getBool(c, Prefs.APP_LOCK, false);
    }

    /**
     * Czy sesja jest odblokowana z uwzględnieniem timeoutu po wyjściu
     * do tła. Przy wyłączonej blokadzie zawsze true.
     */
    public static boolean isUnlocked(Context c) {
        if (!enabled(c)) return true;
        if (!unlocked) return false;
        if (backgroundedAtElapsed > 0) {
            long timeoutMs = Prefs.appLockTimeoutMinutes(c) * 60_000L;
            long inBackground = SystemClock.elapsedRealtime()
                    - backgroundedAtElapsed;
            if (timeoutMs == 0 || inBackground > timeoutMs) {
                unlocked = false;
                return false;
            }
        }
        return true;
    }

    /** Czy urządzenie ma ustawioną blokadę ekranu (PIN/wzór/hasło/odcisk). */
    public static boolean deviceSecure(Context c) {
        try {
            KeyguardManager km = (KeyguardManager) c.getSystemService(Context.KEYGUARD_SERVICE);
            return km != null && km.isDeviceSecure();
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Jeśli blokada jest włączona i sesja nie jest odblokowana (także po
     * upływie timeoutu w tle), pokazuje ekran blokady i zwraca true
     * (wywołujący nie buduje swojego UI). Po odblokowaniu wywołuje
     * onUnlocked.
     */
    public static boolean gate(Activity activity, Runnable onUnlocked) {
        ensureCallbacks(activity);
        applyFlagSecure(activity);
        if (!enabled(activity)) return false;
        if (isUnlocked(activity)) {
            // Powrót w ramach timeoutu: sesja trwa dalej.
            backgroundedAtElapsed = 0;
            lastActivityElapsed = SystemClock.elapsedRealtime();
            return false;
        }
        if (!deviceSecure(activity)) {
            // Brak blokady ekranu — nie zamykamy użytkownika na zewnątrz.
            markUnlocked();
            return false;
        }
        showLockScreen(activity, onUnlocked);
        return true;
    }

    /**
     * Ponowna autoryzacja dla wrażliwej akcji (wyłączenie blokady,
     * eksport kopii — S8). Przy wyłączonej blokadzie albo braku blokady
     * ekranu akcja przechodzi od razu; inaczej wymaga odcisku/PIN-u
     * niezależnie od stanu sesji.
     */
    public static void reauthenticate(Activity activity, String title,
                                      Runnable onSuccess) {
        ensureCallbacks(activity);
        if (!enabled(activity) || !deviceSecure(activity)) {
            onSuccess.run();
            return;
        }
        prompt(activity, title, () -> {
            markUnlocked();
            onSuccess.run();
        });
    }

    /** FLAG_SECURE wg ustawień; wołane też po zmianie ustawienia. */
    public static void applyFlagSecure(Activity activity) {
        try {
            if (enabled(activity) && Prefs.hideRecents(activity)) {
                activity.getWindow().addFlags(
                        WindowManager.LayoutParams.FLAG_SECURE);
            } else {
                activity.getWindow().clearFlags(
                        WindowManager.LayoutParams.FLAG_SECURE);
            }
        } catch (Exception ignored) {}
    }

    // ---------- lifecycle: timeout i FLAG_SECURE bez edycji aktywności ----------

    private static synchronized void ensureCallbacks(Activity activity) {
        if (callbacksRegistered) return;
        try {
            Application app = activity.getApplication();
            if (app == null) return;
            app.registerActivityLifecycleCallbacks(
                    new Application.ActivityLifecycleCallbacks() {
                @Override public void onActivityCreated(Activity a, Bundle b) {
                    applyFlagSecure(a);
                }
                @Override public void onActivityStarted(Activity a) {
                    startedActivities.add(a);
                }
                @Override public void onActivityResumed(Activity a) {
                    applyFlagSecure(a);
                    lastActivityElapsed = SystemClock.elapsedRealtime();
                    maybeRelock(a);
                }
                @Override public void onActivityPaused(Activity a) {
                    lastActivityElapsed = SystemClock.elapsedRealtime();
                }
                @Override public void onActivityStopped(Activity a) {
                    startedActivities.remove(a);
                    // Rotacja itp. to nie wyjście do tła.
                    if (a.isChangingConfigurations()) return;
                    if (startedActivities.isEmpty()
                            && backgroundedAtElapsed == 0) {
                        backgroundedAtElapsed = SystemClock.elapsedRealtime();
                    }
                }
                @Override public void onActivitySaveInstanceState(
                        Activity a, Bundle b) {}
                @Override public void onActivityDestroyed(Activity a) {
                    lockShowing.remove(a);
                    startedActivities.remove(a);
                }
            });
            callbacksRegistered = true;
        } catch (Exception ignored) {}
    }

    /**
     * Powrót do istniejącej aktywności po timeoutcie w tle: nakładka
     * blokady na już zbudowane UI; po odblokowaniu nakładka znika,
     * a UI zostaje takie, jakie było.
     */
    private static void maybeRelock(Activity activity) {
        if (!enabled(activity) || lockShowing.contains(activity)) return;
        if (pendingUnlock != null) return; // trwa potwierdzanie Keyguard
        if (isUnlocked(activity)) {
            backgroundedAtElapsed = 0;
            return;
        }
        if (!deviceSecure(activity)) {
            markUnlocked();
            return;
        }
        // Aktywność w trakcie tworzenia obsłuży własny gate w onCreate;
        // nakładkę dokładamy tylko, gdy UI już istnieje.
        View content = activity.findViewById(android.R.id.content);
        if (content == null || ((ViewGroup) content).getChildCount() == 0) {
            return;
        }
        showLockScreen(activity, null);
    }

    // ---------- ekran blokady (nakładka) ----------

    private static void showLockScreen(Activity activity, Runnable onUnlocked) {
        if (lockShowing.contains(activity)) return;
        lockShowing.add(activity);
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(Ui.header(activity));
        root.setPadding(Util.dp(activity, 32), Util.dp(activity, 32),
                Util.dp(activity, 32), Util.dp(activity, 32));
        root.setClickable(true);
        root.setFocusable(true);

        TextView icon = new TextView(activity);
        icon.setText("🔒");
        icon.setTextSize(52);
        icon.setGravity(Gravity.CENTER);
        root.addView(icon);

        TextView title = new TextView(activity);
        title.setText("Wiadomości");
        title.setTextSize(22);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(Color.WHITE);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, Util.dp(activity, 14), 0, Util.dp(activity, 6));
        root.addView(title);

        TextView sub = new TextView(activity);
        sub.setText("Aplikacja jest zablokowana.\nOdblokuj odciskiem palca lub PIN-em.");
        sub.setTextSize(15);
        sub.setTextColor(Color.argb(230, 255, 255, 255));
        sub.setGravity(Gravity.CENTER);
        root.addView(sub);

        Button unlock = new Button(activity);
        unlock.setText("Odblokuj");
        unlock.setTextColor(Ui.header(activity));
        unlock.setBackground(Ui.rounded(activity, Color.WHITE, 24));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                Util.dp(activity, 200), ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Util.dp(activity, 26);
        root.addView(unlock, lp);

        Runnable success = () -> {
            markUnlocked();
            lockShowing.remove(activity);
            try {
                ViewGroup decor = (ViewGroup) activity.getWindow()
                        .getDecorView();
                decor.removeView(root);
            } catch (Exception ignored) {}
            if (onUnlocked != null) onUnlocked.run();
        };
        unlock.setOnClickListener(v -> prompt(activity,
                "Odblokuj Wiadomości", success));

        Ui.applySystemBars(activity);
        try {
            ViewGroup decor = (ViewGroup) activity.getWindow().getDecorView();
            decor.addView(root, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
            root.bringToFront();
        } catch (Exception e) {
            activity.setContentView(root);
        }
        Ui.applyFont(activity, root);
        prompt(activity, "Odblokuj Wiadomości", success);
    }

    private static void prompt(Activity activity, String title,
                               Runnable onSuccess) {
        if (Build.VERSION.SDK_INT < 28) {
            // Starszy Android: potwierdzenie blokady ekranu przez KeyguardManager.
            try {
                KeyguardManager km = (KeyguardManager)
                        activity.getSystemService(Context.KEYGUARD_SERVICE);
                android.content.Intent i = km.createConfirmDeviceCredentialIntent(
                        title, "Potwierdź, że to Ty");
                if (i != null) {
                    pendingUnlock = onSuccess;
                    activity.startActivityForResult(i, 991);
                    return;
                }
            } catch (Exception ignored) {}
            onSuccess.run();
            return;
        }
        try {
            BiometricPrompt.Builder b = new BiometricPrompt.Builder(activity)
                    .setTitle(title)
                    .setSubtitle("Użyj odcisku palca lub PIN-u urządzenia");
            if (Build.VERSION.SDK_INT >= 30) {
                b.setAllowedAuthenticators(
                        android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK
                                | android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL);
            } else {
                b.setDeviceCredentialAllowed(true);
            }
            BiometricPrompt prompt = b.build();
            prompt.authenticate(new CancellationSignal(), activity.getMainExecutor(),
                    new BiometricPrompt.AuthenticationCallback() {
                        @Override
                        public void onAuthenticationSucceeded(
                                BiometricPrompt.AuthenticationResult result) {
                            if (activity.isFinishing()
                                    || activity.isDestroyed()) return;
                            onSuccess.run();
                        }

                        @Override
                        public void onAuthenticationError(int errorCode, CharSequence errString) {
                            if (errorCode != BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED
                                    && errorCode != BiometricPrompt.BIOMETRIC_ERROR_CANCELED) {
                                Toast.makeText(activity,
                                        "Nie udało się odblokować: " + errString,
                                        Toast.LENGTH_LONG).show();
                            }
                        }
                    });
        } catch (Exception e) {
            Toast.makeText(activity, "Blokada niedostępna: " + e.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    /** Obsługa wyniku KeyguardManager na starszym Androidzie. Zwraca true, gdy obsłużono. */
    public static boolean onActivityResult(int requestCode, int resultCode) {
        if (requestCode != 991) return false;
        if (resultCode == Activity.RESULT_OK && pendingUnlock != null) {
            Runnable r = pendingUnlock;
            pendingUnlock = null;
            r.run();
        } else {
            pendingUnlock = null;
        }
        return true;
    }
}
