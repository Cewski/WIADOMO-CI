package pl.piotr.wiadomosci;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;

/**
 * Otwarte karty rozmów (jak karty w przeglądarce) zapisywane
 * w SharedPreferences, razem ze szkicem wiadomości każdej karty.
 * Dzięki temu karty i szkice przetrwają zamknięcie aplikacji.
 */
public final class Tabs {
    private Tabs() {}

    public static final class Tab {
        public long threadId;
        public String address = "";
        public String title = "";

        public Tab(long threadId, String address, String title) {
            this.threadId = threadId;
            this.address = address == null ? "" : address.trim();
            this.title = title == null ? "" : title.trim();
            if (this.title.isEmpty()) this.title = this.address;
        }

        /** Klucz tożsamości karty: wątek, a gdy go brak — numer. */
        public String key() {
            if (threadId > 0) return "t:" + threadId;
            return "a:" + RecipientSearch.numberKey(address);
        }

        public boolean sameAs(Tab other) {
            if (other == null) return false;
            if (threadId > 0 && other.threadId > 0) return threadId == other.threadId;
            if (!address.isEmpty() && !other.address.isEmpty()) {
                return RecipientSearch.numberKey(address)
                        .equals(RecipientSearch.numberKey(other.address));
            }
            return key().equals(other.key());
        }
    }

    private static final String KEY_TABS = "otwarte_karty";
    private static final String KEY_ACTIVE = "aktywna_karta";
    private static final String DRAFT_PREFIX = "szkic_karty_";

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(Prefs.FILE, Context.MODE_PRIVATE);
    }

    private static String enc(String s) {
        try { return URLEncoder.encode(s == null ? "" : s, "UTF-8"); }
        catch (UnsupportedEncodingException e) { return ""; }
    }

    private static String dec(String s) {
        try { return URLDecoder.decode(s == null ? "" : s, "UTF-8"); }
        catch (Exception e) { return ""; }
    }

    public static List<Tab> load(Context c) {
        List<Tab> tabs = new ArrayList<>();
        String raw = sp(c).getString(KEY_TABS, "");
        if (raw == null || raw.isEmpty()) return tabs;
        for (String entry : raw.split("\n")) {
            String[] parts = entry.split("\t", -1);
            if (parts.length < 3) continue;
            try {
                long tid = Long.parseLong(parts[0]);
                Tab t = new Tab(tid, dec(parts[1]), dec(parts[2]));
                if (t.threadId > 0 || !t.address.isEmpty()) tabs.add(t);
            } catch (NumberFormatException ignored) {}
        }
        return tabs;
    }

    public static void save(Context c, List<Tab> tabs, int activeIndex) {
        StringBuilder sb = new StringBuilder();
        for (Tab t : tabs) {
            if (sb.length() > 0) sb.append("\n");
            sb.append(t.threadId).append("\t")
                    .append(enc(t.address)).append("\t")
                    .append(enc(t.title));
        }
        sp(c).edit()
                .putString(KEY_TABS, sb.toString())
                .putInt(KEY_ACTIVE, activeIndex)
                .apply();
    }

    public static int loadActive(Context c, int tabCount) {
        int idx = sp(c).getInt(KEY_ACTIVE, 0);
        if (idx < 0 || idx >= tabCount) return tabCount > 0 ? tabCount - 1 : 0;
        return idx;
    }

    public static String draft(Context c, Tab tab) {
        if (tab == null) return "";
        return sp(c).getString(DRAFT_PREFIX + tab.key(), "");
    }

    public static void saveDraft(Context c, Tab tab, String text) {
        if (tab == null) return;
        SharedPreferences.Editor e = sp(c).edit();
        if (text == null || text.isEmpty()) {
            e.remove(DRAFT_PREFIX + tab.key());
        } else {
            e.putString(DRAFT_PREFIX + tab.key(), text);
        }
        e.apply();
    }

    public static void clearDraft(Context c, Tab tab) {
        saveDraft(c, tab, "");
    }
}
