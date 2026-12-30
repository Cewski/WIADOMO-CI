package pl.piotr.wiadomosci;

import android.database.Cursor;
import android.net.Uri;
import android.provider.Telephony;
import android.view.View;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Filtrowanie listy rozmów i wyszukiwarka globalna po treściach wiadomości.
 *
 * Wydzielone z MainActivity bez zmiany zachowania: stan i cykl życia
 * trzyma aktywność (host), ta klasa tylko buduje/obsługuje swoją część.
 */
final class MainSearch {

    private final MainActivity host;

    MainSearch(MainActivity host) {
        this.host = host;
    }

    void applyFilter() {
        host.mainFilters.renderViewChips();
        boolean searching = !host.queryRaw.isEmpty();
        if (host.searchList != null) {
            host.searchList.setVisibility(searching ? View.VISIBLE : View.GONE);
            host.threadList.setVisibility(searching ? View.GONE : View.VISIBLE);
            host.searchInfo.setVisibility(searching ? View.VISIBLE : View.GONE);
            if (host.viewChips != null) {
                host.viewChips.setVisibility(searching ? View.GONE : View.VISIBLE);
            }
            if (searching) {
                if (host.unknownButton != null) host.unknownButton.setVisibility(View.GONE);
                if (host.emptyView != null) host.emptyView.setVisibility(View.GONE);
                host.searchInfo.setText(R.string.main_searching);
                // Debounce: wyszukiwanie w tle dopiero po chwili pisania.
                host.searchHandler.removeCallbacks(host.searchRunnable);
                host.searchHandler.postDelayed(host.searchRunnable, 250);
                host.mainDetail.refreshDetailFromThreads();
                return;
            }
            host.searchHandler.removeCallbacks(host.searchRunnable);
            host.searchGeneration++;
            host.updatePendingMmsButton();
        }
        boolean spamFilter = Prefs.getBool(host, Prefs.SPAM_FILTER, false)
                && host.viewMode == ThreadStateLogic.VIEW_MAIN;
        int unknownCount = 0;
        if (spamFilter) {
            for (MainActivity.ThreadItem t : host.allThreads) {
                if (ThreadStateLogic.visibleIn(t.stateMask, host.viewMode)
                        && host.mainActions.isUnknownNumber(t)) unknownCount++;
            }
        }
        if (host.unknownButton != null) {
            if (spamFilter && unknownCount > 0) {
                host.unknownButton.setVisibility(View.VISIBLE);
                host.unknownButton.setText(host.showUnknown
                        ? host.getString(R.string.main_show_all)
                        : host.getString(R.string.main_unknown_numbers, unknownCount));
            } else {
                host.unknownButton.setVisibility(View.GONE);
                host.showUnknown = false;
            }
        }
        host.shownThreads.clear();
        for (MainActivity.ThreadItem t : host.allThreads) {
            if (!ThreadStateLogic.visibleIn(t.stateMask, host.viewMode)) continue;
            if (!spamFilter || host.showUnknown == host.mainActions.isUnknownNumber(t)) {
                host.shownThreads.add(t);
            }
        }
        host.adapter.notifyDataSetChanged();
        host.mainFilters.updateEmptyView();
        host.mainDetail.refreshDetailFromThreads();
    }

    /**
     * Wyszukiwarka globalna: treść SMS i tekstów MMS we wszystkich
     * rozmowach (też zarchiwizowanych i zablokowanych) oraz nazwy
     * rozmówców, bez rozróżniania wielkości liter i polskich znaków.
     * Wyniki od najnowszych, maks. GlobalSearch.MAX_RESULTS.
     * Cała praca w tle; starsze wyniki odrzuca licznik generacji.
     */
    void runGlobalSearch() {
        final String q = host.queryRaw;
        if (q.isEmpty()) return;
        final int generation = ++host.searchGeneration;
        final List<MainActivity.ThreadItem> threadsSnapshot = new ArrayList<>(host.allThreads);
        final boolean hideBody = Prefs.listPreviewHidden(host);
        new Thread(() -> {
            Map<Long, MainActivity.ThreadItem> byThread = new HashMap<>();
            for (MainActivity.ThreadItem t : threadsSnapshot) byThread.put(t.id, t);
            List<GlobalSearch.Result> results = new ArrayList<>();
            Set<Long> threadsWithHits = new HashSet<>();
            int smsLimit = GlobalSearch.MAX_RESULTS * 3;
            int mmsLimit = GlobalSearch.MAX_RESULTS * 2;
            int smsStart = results.size();

            // SMS-y od najnowszych; kończymy po zebraniu zapasu wyników.
            try {
                Cursor c = host.getContentResolver().query(Telephony.Sms.CONTENT_URI,
                        new String[]{Telephony.Sms._ID, Telephony.Sms.THREAD_ID,
                                Telephony.Sms.BODY, Telephony.Sms.DATE,
                                Telephony.Sms.TYPE, Telephony.Sms.ADDRESS},
                        null, null, Telephony.Sms.DATE + " DESC");
                if (c != null) {
                    try {
                        while (c.moveToNext() && results.size() - smsStart < smsLimit) {
                            if (generation != host.searchGeneration) return;
                            long tid = c.getLong(1);
                            MainActivity.ThreadItem t = byThread.get(tid);
                            String title = t != null ? t.title
                                    : Util.contactName(host, c.getString(5));
                            String address = t != null ? t.address
                                    : (c.getString(5) == null ? "" : c.getString(5));
                            int type = c.getInt(4);
                            boolean outgoing =
                                    type == Telephony.Sms.MESSAGE_TYPE_SENT
                                            || type == Telephony.Sms.MESSAGE_TYPE_OUTBOX
                                            || type == Telephony.Sms.MESSAGE_TYPE_QUEUED;
                            String body = c.getString(2);
                            GlobalSearch.Result r = GlobalSearch.resultFor(
                                    tid, c.getLong(0), false, outgoing,
                                    c.getLong(3), title, address,
                                    body, q);
                            if (r != null) {
                                results.add(r);
                                threadsWithHits.add(tid);
                            }
                        }
                    } finally { c.close(); }
                }
            } catch (Exception ignored) {}

            // Teksty MMS: najpierw hurtem z tabeli części, awaryjnie temat.
            Map<Long, String> mmsTexts = new HashMap<>();
            boolean mmsBulkOk = false;
            try {
                Cursor c = host.getContentResolver().query(
                        Uri.parse("content://mms/part"),
                        new String[]{"mid", "text"}, "ct=?",
                        new String[]{"text/plain"}, null);
                if (c != null) {
                    mmsBulkOk = true;
                    try {
                        while (c.moveToNext()) {
                            if (generation != host.searchGeneration) return;
                            String text = c.getString(1);
                            if (text == null || text.trim().isEmpty()) continue;
                            long mid = c.getLong(0);
                            String prev = mmsTexts.get(mid);
                            mmsTexts.put(mid, prev == null
                                    ? text.trim() : prev + "\n" + text.trim());
                        }
                    } finally { c.close(); }
                }
            } catch (Exception ignored) {}
            try {
                Cursor c = host.getContentResolver().query(Telephony.Mms.CONTENT_URI,
                        new String[]{Telephony.Mms._ID, Telephony.Mms.THREAD_ID,
                                Telephony.Mms.DATE, Telephony.Mms.MESSAGE_BOX,
                                Telephony.Mms.SUBJECT},
                        null, null, Telephony.Mms.DATE + " DESC");
                if (c != null) {
                    try {
                        int mmsStart = results.size();
                        while (c.moveToNext() && results.size() - mmsStart < mmsLimit) {
                            if (generation != host.searchGeneration) return;
                            long mid = c.getLong(0);
                            long tid = c.getLong(1);
                            MainActivity.ThreadItem t = byThread.get(tid);
                            String subject = c.getString(4);
                            String text = mmsTexts.get(mid);
                            if (text == null && !mmsBulkOk) {
                                // Producent ogranicza zapytanie hurtem —
                                // teksty pobieramy per wiadomość MMS.
                                text = mmsTextParts(mid);
                            }
                            String full = (subject == null || subject.trim().isEmpty()
                                    ? "" : subject.trim())
                                    + (text == null ? ""
                                            : ((subject == null
                                                    || subject.trim().isEmpty())
                                                    ? "" : "\n") + text);
                            if (full.isEmpty()) continue;
                            int box = c.getInt(3);
                            boolean outgoing =
                                    box == Telephony.Mms.MESSAGE_BOX_SENT
                                            || box == Telephony.Mms.MESSAGE_BOX_OUTBOX
                                            || box == Telephony.Mms.MESSAGE_BOX_FAILED;
                            GlobalSearch.Result r = GlobalSearch.resultFor(
                                    tid, mid, true, outgoing,
                                    c.getLong(2) * 1000L,
                                    t != null ? t.title : host.getString(R.string.main_mms_conversation),
                                    t != null ? t.address : "", full, q);
                            if (r != null) {
                                results.add(r);
                                threadsWithHits.add(tid);
                            }
                        }
                    } finally { c.close(); }
                }
            } catch (Exception ignored) {}

            // Dopasowanie nazwy/numeru rozmówcy (gdy treść nie trafiła).
            for (MainActivity.ThreadItem t : threadsSnapshot) {
                if (threadsWithHits.contains(t.id)) continue;
                if (GlobalSearch.matches(t.title, q)
                        || GlobalSearch.matches(t.address, q)) {
                    GlobalSearch.Result r = new GlobalSearch.Result();
                    r.threadId = t.id;
                    r.msgId = -1;
                    r.date = t.date;
                    r.title = t.title;
                    r.address = t.address;
                    r.text = t.snippet;
                    int[] hit = GlobalSearch.firstHit(t.snippet, q);
                    if (hit != null) {
                        GlobalSearch.Snippet sn =
                                GlobalSearch.snippet(t.snippet, hit[0], hit[1]);
                        r.snippet = sn.text;
                        r.hlStart = sn.start;
                        r.hlEnd = sn.end;
                    } else {
                        r.snippet = t.snippet;
                    }
                    results.add(r);
                }
            }

            final List<GlobalSearch.Result> limited =
                    GlobalSearch.sortAndLimit(results);
            if (hideBody) {
                for (GlobalSearch.Result r : limited) {
                    r.snippet = host.getString(R.string.main_hidden_message);
                    r.hlStart = -1;
                    r.hlEnd = -1;
                }
            }
            host.runOnUiThread(() -> {
                if (generation != host.searchGeneration || !q.equals(host.queryRaw)) return;
                host.searchResults.clear();
                host.searchResults.addAll(limited);
                host.searchAdapter.notifyDataSetChanged();
                if (limited.isEmpty()) {
                    host.searchInfo.setVisibility(View.GONE);
                    host.searchList.setVisibility(View.GONE);
                    if (host.emptyView != null) {
host.emptyView.setText(host.getString(R.string.main_no_results, q));
                        host.emptyView.setVisibility(View.VISIBLE);
                    }
                } else {
                    if (host.emptyView != null) {
                        host.emptyView.setVisibility(View.GONE);
                    }
                    host.searchList.setVisibility(View.VISIBLE);
                    host.searchInfo.setVisibility(View.VISIBLE);
host.searchInfo.setText(host.getString(R.string.main_results, limited.size()));
                }
            });
        }).start();
    }

    /** Tekstowe części jednej wiadomości MMS (awaryjnie w wyszukiwarce). */
    String mmsTextParts(long mmsId) {
        StringBuilder sb = new StringBuilder();
        try {
            Cursor c = host.getContentResolver().query(Uri.parse("content://mms/part"),
                    new String[]{"ct", "text"}, "mid=?",
                    new String[]{String.valueOf(mmsId)}, null);
            if (c != null) {
                try {
                    while (c.moveToNext()) {
                        if ("text/plain".equals(c.getString(0))) {
                            String t = c.getString(1);
                            if (t != null && !t.trim().isEmpty()) {
                                if (sb.length() > 0) sb.append("\n");
                                sb.append(t.trim());
                            }
                        }
                    }
                } finally { c.close(); }
            }
        } catch (Exception ignored) {}
        return sb.length() == 0 ? null : sb.toString();
    }
}
