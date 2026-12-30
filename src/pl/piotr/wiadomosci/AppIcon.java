package pl.piotr.wiadomosci;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;

/** Wybór ikony launchera przez activity-alias (v0.32.0). */
public final class AppIcon {
    private AppIcon() {}
    public static final int BLUE = 0;
    public static final int AMBER = 1;

    private static ComponentName component(Context c, int icon) {
        return new ComponentName(c.getPackageName(),
                c.getPackageName() + (icon == AMBER
                        ? ".LauncherAmber" : ".LauncherBlue"));
    }

    /** Aktualna ikona wg stanu komponentu (źródło prawdy: system). */
    public static int current(Context c) {
        try {
            int state = c.getPackageManager().getComponentEnabledSetting(
                    component(c, AMBER));
            return state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    ? AMBER : BLUE;
        } catch (Exception e) {
            return BLUE;
        }
    }

    /**
     * Przełącza alias: najpierw włącza nowy, potem wyłącza stary,
     * zawsze DONT_KILL_APP — aplikacja nie znika z launchera.
     */
    public static boolean select(Context c, int icon) {
        int target = icon == AMBER ? AMBER : BLUE;
        if (current(c) == target) return true;
        try {
            PackageManager pm = c.getPackageManager();
            pm.setComponentEnabledSetting(component(c, target),
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP);
            pm.setComponentEnabledSetting(component(c, target == AMBER ? BLUE : AMBER),
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP);
            return current(c) == target;
        } catch (Exception e) {
            return false;
        }
    }
}
