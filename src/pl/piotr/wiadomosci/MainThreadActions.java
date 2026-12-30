package pl.piotr.wiadomosci;

import android.app.AlertDialog;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Typeface;
import android.net.Uri;
import android.provider.Telephony;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * Menu listy rozmów i akcje na rozmowie: stany, blokada, przeczytane, szczegóły, usuwanie do kosza, opróżnianie Spamu.
 *
 * Wydzielone z MainActivity bez zmiany zachowania: stan i cykl życia
 * trzyma aktywność (host), ta klasa tylko buduje/obsługuje swoją część.
 */
final class MainThreadActions {

    private final MainActivity host;

    MainThreadActions(MainActivity host) {
        this.host = host;
    }

    void showThreadMenu(MainActivity.ThreadItem t) {
        boolean unread = !t.read || t.unreadCount > 0;
        boolean pinned = ThreadStateLogic.has(t.stateMask, ThreadStateLogic.PINNED);
        boolean archived = ThreadStateLogic.has(t.stateMask, ThreadStateLogic.ARCHIVED);
        boolean muted = ThreadStateLogic.has(t.stateMask, ThreadStateLogic.MUTED);
        boolean blocked = ThreadStateLogic.has(t.stateMask, ThreadStateLogic.BLOCKED);
        boolean spam = ThreadStateLogic.has(t.stateMask, ThreadStateLogic.SPAM);

        LinearLayout sheet = new LinearLayout(host);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setPadding(Util.dp(host, 16), Util.dp(host, 10),
                Util.dp(host, 16), Util.dp(host, 20));

        // Uchwyt arkusza.
        View handle = new View(host);
        handle.setBackground(Ui.rounded(host, Ui.outline(host), 2));
        LinearLayout.LayoutParams handleLp = new LinearLayout.LayoutParams(
                Util.dp(host, 40), Util.dp(host, 4));
        handleLp.gravity = Gravity.CENTER_HORIZONTAL;
        handleLp.bottomMargin = Util.dp(host, 12);
        sheet.addView(handle, handleLp);

        LinearLayout head = new LinearLayout(host);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(Util.dp(host, 4), 0, Util.dp(host, 4), Util.dp(host, 12));
        head.addView(Avatars.view(host, t.title, t.address, 46));
        LinearLayout titles = new LinearLayout(host);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView name = new TextView(host);
        name.setText(t.title);
        name.setTextSize(17);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setTextColor(Ui.text(host));
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        titles.addView(name);
        if (!t.address.isEmpty() && !t.address.equals(t.title)) {
            TextView addr = new TextView(host);
            addr.setText(t.address);
            addr.setTextSize(13);
            addr.setPadding(0, Util.dp(host, 2), 0, 0);
            addr.setTextColor(Ui.muted(host));
            titles.addView(addr);
        }
        LinearLayout.LayoutParams titlesLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titlesLp.leftMargin = Util.dp(host, 12);
        head.addView(titles, titlesLp);
        sheet.addView(head);

        final AlertDialog[] holder = new AlertDialog[1];
        addMenuItem(sheet, holder, Ui.ICON_OPEN, "Otwórz rozmowę", false, () -> {
            Intent i = new Intent(host, ConversationActivity.class);
            i.putExtra("thread_id", t.id);
            i.putExtra("address", t.address);
            i.putExtra("title", t.title);
            host.startActivity(i);
        Ui.transition(host);
        });
        addMenuItem(sheet, holder, unread ? Ui.ICON_READ : Ui.ICON_UNREAD,
                unread ? "Oznacz jako przeczytane" : "Oznacz jako nieprzeczytane",
                false, () -> setThreadRead(t, unread));
        addMenuItem(sheet, holder, Ui.ICON_PIN,
                pinned ? "Odepnij" : "Przypnij na górze", false,
                () -> toggleState(t, ThreadStateLogic.PINNED,
                        pinned ? "Odpięto rozmowę." : "Przypięto rozmowę na górze listy."));
        addMenuItem(sheet, holder, archived ? Ui.ICON_UNARCHIVE : Ui.ICON_ARCHIVE,
                archived ? "Przywróć z archiwum" : "Archiwizuj", false,
                () -> toggleState(t, ThreadStateLogic.ARCHIVED,
                        archived ? "Przywrócono rozmowę z archiwum."
                                : "Zarchiwizowano rozmowę. Nowa wiadomość przywróci ją na listę."));
        addMenuItem(sheet, holder, muted ? Ui.ICON_BELL : Ui.ICON_MUTE,
                muted ? "Wyłącz wyciszenie" : "Wycisz powiadomienia", false,
                () -> toggleState(t, ThreadStateLogic.MUTED,
                        muted ? "Włączono powiadomienia dla rozmowy."
                                : "Wyciszono rozmowę — bez powiadomień i dźwięku."));
        addMenuItem(sheet, holder, Ui.ICON_BLOCK,
                blocked ? "Odblokuj numer" : "Zablokuj numer", false,
                () -> {
                    if (blocked) {
                        toggleState(t, ThreadStateLogic.BLOCKED,
                                "Odblokowano numer — rozmowa wraca na listę.");
                    } else {
                        confirmBlock(t);
                    }
                });
        addMenuItem(sheet, holder, Ui.ICON_BLOCK,
                spam ? "Nie spam — przywróć na listę" : "Przenieś do Spam",
                false, () -> toggleState(t, ThreadStateLogic.SPAM,
                        spam ? "Przywrócono rozmowę ze Spam na listę."
                                : "Przeniesiono do Spam — bez powiadomień, "
                                        + "rozmowa jest w widoku „Spam”."));
        addMenuItem(sheet, holder, Ui.ICON_BELL, "Przypomnij o tej rozmowie…",
                false, () -> Reminders.showPicker(host, t.id, t.address,
                        t.title, null));
        addMenuItem(sheet, holder, Ui.ICON_INFO, "Kolor rozmowy…", false,
                () -> ThreadAppearanceUi.showColorPicker(host, t.address,
                        t.title, host.mainDetail::renderDetailPanel));
        addMenuItem(sheet, holder, Ui.ICON_INFO, "Tło rozmowy…", false,
                () -> ThreadAppearanceUi.showBackgroundPicker(host, t.address,
                        t.title, host.mainDetail::renderDetailPanel));
        addMenuItem(sheet, holder, Ui.ICON_OPEN, "Eksportuj rozmowę (TXT/PDF)…",
                false, () -> {
                    Intent i = new Intent(host, ConversationActivity.class);
                    i.putExtra("thread_id", t.id);
                    i.putExtra("address", t.address);
                    i.putExtra("title", t.title);
                    i.putExtra("open_export", true);
                    host.startActivity(i);
        Ui.transition(host);
                });
        addMenuItem(sheet, holder, Ui.ICON_INFO, "Szczegóły rozmowy", false,
                () -> showThreadDetails(t));
        addMenuItem(sheet, holder, Ui.ICON_TRASH, "Usuń rozmowę", true,
                () -> confirmDeleteThread(t));

        Ui.applyFont(host, sheet);
        holder[0] = Ui.bottomSheet(host, sheet);
    }

    void addMenuItem(LinearLayout sheet, AlertDialog[] holder, int iconKind,
                             String label, boolean danger, Runnable action) {
        LinearLayout row = new LinearLayout(host);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(Util.dp(host, 56));
        row.setPadding(Util.dp(host, 12), Util.dp(host, 8),
                Util.dp(host, 12), Util.dp(host, 8));
        row.setBackground(Ui.ripple(host, Ui.surface(host), 16));
        row.setContentDescription(label);
        row.setClickable(true);
        row.setFocusable(true);
        int color = danger ? Ui.dangerText(host) : Ui.accentText(host);
        row.addView(Ui.icon(host, iconKind, color, 24));
        TextView text = new TextView(host);
        text.setText(label);
        text.setTextSize(16);
        text.setTextColor(danger ? color : Ui.text(host));
        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textLp.leftMargin = Util.dp(host, 16);
        row.addView(text, textLp);
        row.setOnClickListener(v -> {
            if (holder[0] != null) holder[0].dismiss();
            action.run();
        });
        sheet.addView(row);
    }

    /** Przełącza flagę stanu rozmowy (przypięcie/archiwum/wyciszenie/blokada). */
    void toggleState(MainActivity.ThreadItem t, int flag, String toast) {
        boolean on = !ThreadStateLogic.has(t.stateMask, flag);
        t.stateMask = ThreadStates.setFlag(host, t.address, flag, on);
        Toast.makeText(host, toast, Toast.LENGTH_SHORT).show();
        host.loadThreads();
    }

    void confirmBlock(MainActivity.ThreadItem t) {
        Ui.dialog(host)
                .setTitle("Zablokować numer?")
                .setMessage("Rozmowa z „" + t.title + "” zniknie z głównej listy "
                        + "i trafi do widoku „Zablokowane”, a nowe wiadomości "
                        + "nie pokażą powiadomienia. Wiadomości nie są kasowane — "
                        + "możesz je czytać w widoku „Zablokowane” i odblokować "
                        + "numer w każdej chwili (długie przytrzymanie).")
                .setPositiveButton("Zablokuj", (d, w) -> toggleState(t,
                        ThreadStateLogic.BLOCKED,
                        "Zablokowano numer. Rozmowa jest w widoku „Zablokowane”."))
                .setNegativeButton("Anuluj", null)
                .show();
    }

    /** Oznacza rozmowę jako przeczytaną albo ostatnią wiadomość jako nieprzeczytaną. */
    void setThreadRead(MainActivity.ThreadItem t, boolean markRead) {
        if (!Util.isDefaultSmsApp(host)) {
            Toast.makeText(host,
                    "Ta funkcja działa, gdy aplikacja jest domyślną aplikacją SMS.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        new Thread(() -> {
            try {
                if (markRead) {
                    // Wspólna funkcja: INBOX, read+seen, kasowanie
                    // powiadomienia i odświeżenie badge'a.
                    Util.markThreadRead(host, t.id, t.address);
                } else {
                    markLastIncomingUnread(t.id);
                }
            } catch (Exception ignored) {}
            UnreadBadge.refreshAsync(host);
            host.runOnUiThread(() -> {
                Toast.makeText(host, markRead
                                ? "Oznaczono jako przeczytane."
                                : "Oznaczono jako nieprzeczytane.",
                        Toast.LENGTH_SHORT).show();
                host.loadThreads();
            });
        }).start();
    }

    /** Ostatnia przychodząca wiadomość wątku wraca do nieprzeczytanych. */
    void markLastIncomingUnread(long threadId) {
        long smsId = -1, smsDate = -1, mmsId = -1, mmsDate = -1;
        try {
            Cursor c = host.getContentResolver().query(Telephony.Sms.CONTENT_URI,
                    new String[]{Telephony.Sms._ID, Telephony.Sms.DATE},
                    Telephony.Sms.THREAD_ID + "=? AND " + Telephony.Sms.TYPE + "="
                            + Telephony.Sms.MESSAGE_TYPE_INBOX,
                    new String[]{String.valueOf(threadId)},
                    Telephony.Sms.DATE + " DESC LIMIT 1");
            if (c != null) {
                try {
                    if (c.moveToFirst()) { smsId = c.getLong(0); smsDate = c.getLong(1); }
                } finally { c.close(); }
            }
        } catch (Exception ignored) {}
        try {
            Cursor c = host.getContentResolver().query(Telephony.Mms.CONTENT_URI,
                    new String[]{Telephony.Mms._ID, Telephony.Mms.DATE},
                    Telephony.Mms.THREAD_ID + "=? AND " + Telephony.Mms.MESSAGE_BOX + "="
                            + Telephony.Mms.MESSAGE_BOX_INBOX,
                    new String[]{String.valueOf(threadId)},
                    Telephony.Mms.DATE + " DESC LIMIT 1");
            if (c != null) {
                try {
                    if (c.moveToFirst()) { mmsId = c.getLong(0); mmsDate = c.getLong(1) * 1000L; }
                } finally { c.close(); }
            }
        } catch (Exception ignored) {}
        android.content.ContentValues v = new android.content.ContentValues();
        if (smsId > 0 && smsDate >= mmsDate) {
            v.put(Telephony.Sms.READ, 0);
            v.put(Telephony.Sms.SEEN, 0);
            host.getContentResolver().update(Telephony.Sms.CONTENT_URI, v,
                    Telephony.Sms._ID + "=?", new String[]{String.valueOf(smsId)});
        } else if (mmsId > 0) {
            v.put(Telephony.Mms.READ, 0);
            v.put(Telephony.Mms.SEEN, 0);
            host.getContentResolver().update(Telephony.Mms.CONTENT_URI, v,
                    Telephony.Mms._ID + "=?", new String[]{String.valueOf(mmsId)});
        }
    }

    void showThreadDetails(MainActivity.ThreadItem t) {
        new Thread(() -> {
            int sms = countThreadRows(Telephony.Sms.CONTENT_URI, t.id);
            int mms = countThreadRows(Telephony.Mms.CONTENT_URI, t.id);
            long first = Long.MAX_VALUE, last = 0;
            long[] smsRange = threadDateRange(Telephony.Sms.CONTENT_URI,
                    Telephony.Sms.DATE, t.id, 1);
            long[] mmsRange = threadDateRange(Telephony.Mms.CONTENT_URI,
                    Telephony.Mms.DATE, t.id, 1000);
            first = Math.min(smsRange[0], mmsRange[0]);
            last = Math.max(smsRange[1], mmsRange[1]);
            StringBuilder sb = new StringBuilder();
            sb.append("Numer: ").append(t.address.isEmpty() ? "brak" : t.address);
            sb.append("\nWiadomości: ").append(sms + mms)
                    .append(" (SMS: ").append(sms).append(", MMS: ").append(mms).append(")");
            if (first != Long.MAX_VALUE) {
                sb.append("\nPierwsza: ").append(Util.formatDateTime(first));
            }
            if (last > 0) sb.append("\nOstatnia: ").append(Util.formatDateTime(last));
            if (t.unreadCount > 0) sb.append("\nNieprzeczytanych: ").append(t.unreadCount);
            String states = stateSummary(t.stateMask);
            if (!states.isEmpty()) sb.append("\nStan: ").append(states);
            final String text = sb.toString();
            host.runOnUiThread(() -> Ui.dialog(host)
                    .setTitle(t.title)
                    .setMessage(text)
                    .setPositiveButton("Zamknij", null)
                    .show());
        }).start();
    }

    String stateSummary(int mask) {
        StringBuilder sb = new StringBuilder();
        if (ThreadStateLogic.has(mask, ThreadStateLogic.PINNED)) sb.append("przypięta");
        if (ThreadStateLogic.has(mask, ThreadStateLogic.ARCHIVED)) {
            if (sb.length() > 0) sb.append(", ");
            sb.append("zarchiwizowana");
        }
        if (ThreadStateLogic.has(mask, ThreadStateLogic.MUTED)) {
            if (sb.length() > 0) sb.append(", ");
            sb.append("wyciszona");
        }
        if (ThreadStateLogic.has(mask, ThreadStateLogic.BLOCKED)) {
            if (sb.length() > 0) sb.append(", ");
            sb.append("zablokowana");
        }
        return sb.toString();
    }

    int countThreadRows(Uri uri, long threadId) {
        try {
            Cursor c = host.getContentResolver().query(uri, new String[]{"_id"},
                    Telephony.Sms.THREAD_ID + "=?",
                    new String[]{String.valueOf(threadId)}, null);
            if (c != null) {
                int n = c.getCount();
                c.close();
                return n;
            }
        } catch (Exception ignored) {}
        return 0;
    }

    /** [najstarsza, najnowsza] data wątku w ms (multiplier dla MMS w sekundach). */
    long[] threadDateRange(Uri uri, String dateCol, long threadId, long multiplier) {
        long first = Long.MAX_VALUE, last = 0;
        try {
            Cursor c = host.getContentResolver().query(uri, new String[]{dateCol},
                    Telephony.Sms.THREAD_ID + "=?",
                    new String[]{String.valueOf(threadId)}, dateCol + " ASC");
            if (c != null) {
                try {
                    if (c.moveToFirst()) first = c.getLong(0) * multiplier;
                    if (c.moveToLast()) last = c.getLong(0) * multiplier;
                } finally { c.close(); }
            }
        } catch (Exception ignored) {}
        return new long[]{first, last};
    }

    /** Opróżnia widok Spam: wszystkie rozmowy do kosza (z kopią). */
    void confirmEmptySpam() {
        java.util.List<MainActivity.ThreadItem> spamThreads = new ArrayList<>();
        for (MainActivity.ThreadItem t : host.allThreads) {
            if (ThreadStateLogic.visibleIn(t.stateMask,
                    ThreadStateLogic.VIEW_SPAM)) spamThreads.add(t);
        }
        if (spamThreads.isEmpty()) return;
        Ui.dialog(host)
                .setTitle("Opróżnić Spam?")
                .setMessage("Usunąć " + spamThreads.size()
                        + " rozmów ze Spam? Trafią do kosza, skąd możesz "
                        + "je przywrócić.")
                .setPositiveButton("Opróżnij", (d, w) -> new Thread(() -> {
                    for (MainActivity.ThreadItem t : spamThreads) {
                        BackupFormat.TrashEntry entry =
                                new BackupFormat.TrashEntry();
                        entry.kind = "rozmowa";
                        entry.title = t.title;
                        entry.address = t.address;
                        MessageStore.captureThread(host, t.id,
                                entry.sms, entry.mms);
                        if (entry.total() > 0
                                && Trash.save(host, entry) == null) continue;
                        try {
                            host.getContentResolver().delete(
                                    Telephony.Sms.CONTENT_URI,
                                    Telephony.Sms.THREAD_ID + "=?",
                                    new String[]{String.valueOf(t.id)});
                        } catch (Exception ignored) {}
                        try {
                            host.getContentResolver().delete(
                                    Telephony.Mms.CONTENT_URI,
                                    Telephony.Mms.THREAD_ID + "=?",
                                    new String[]{String.valueOf(t.id)});
                        } catch (Exception ignored) {}
                        ThreadStates.setFlag(host, t.address,
                                ThreadStateLogic.SPAM, false);
                    }
                    host.runOnUiThread(() -> {
                        host.viewMode = ThreadStateLogic.VIEW_MAIN;
                        host.loadThreads();
                        Toast.makeText(host, "Opróżniono Spam.",
                                Toast.LENGTH_SHORT).show();
                    });
                }).start())
                .setNegativeButton("Anuluj", null)
                .show();
    }

    void confirmDeleteThread(MainActivity.ThreadItem t) {
        if (!Util.isDefaultSmsApp(host)) {
            Toast.makeText(host,
                    "Usuwanie rozmów działa, gdy aplikacja jest domyślną aplikacją SMS.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        Runnable delete = () -> new Thread(() -> {
            // Najpierw pełna kopia do kosza — bez niej nie usuwamy.
            BackupFormat.TrashEntry entry = new BackupFormat.TrashEntry();
            entry.kind = "rozmowa";
            entry.title = t.title;
            entry.address = t.address;
            MessageStore.captureThread(host, t.id, entry.sms, entry.mms);
            String trashId = entry.total() > 0 ? Trash.save(host, entry) : null;
            if (entry.total() > 0 && trashId == null) {
                host.runOnUiThread(() -> Toast.makeText(host,
                        "Nie udało się zapisać kopii do kosza — rozmowa nie została usunięta.",
                        Toast.LENGTH_LONG).show());
                return;
            }
            int removed = 0;
            try {
                removed += host.getContentResolver().delete(Telephony.Sms.CONTENT_URI,
                        Telephony.Sms.THREAD_ID + "=?",
                        new String[]{String.valueOf(t.id)});
            } catch (Exception ignored) {}
            try {
                removed += host.getContentResolver().delete(Telephony.Mms.CONTENT_URI,
                        Telephony.Mms.THREAD_ID + "=?",
                        new String[]{String.valueOf(t.id)});
            } catch (Exception ignored) {}
            final int n = removed;
            host.runOnUiThread(() -> {
                host.loadThreads();
                if (trashId != null) {
                    Ui.showUndoBar(host, host.rootFrame,
                            "Usunięto rozmowę (" + n + " wiadomości)",
                            () -> undoTrash(trashId));
                } else {
                    Toast.makeText(host, "Usunięto rozmowę (" + n + " wiadomości).",
                            Toast.LENGTH_SHORT).show();
                }
            });
        }).start();
        if (Prefs.getBool(host, Prefs.CONFIRM_DELETE, true)) {
            int days = Prefs.trashDays(host);
            Ui.dialog(host)
                    .setTitle("Usunąć rozmowę?")
                    .setMessage("Rozmowa z „" + t.title + "” trafi do kosza"
                            + (days > 0 ? " na " + days + " dni" : "")
                            + ". Będziesz mógł ją cofnąć od razu albo przywrócić "
                            + "później z kosza (🗑️ na górze listy).")
                    .setPositiveButton("Usuń", (d, w) -> delete.run())
                    .setNegativeButton("Anuluj", null)
                    .show();
        } else {
            delete.run();
        }
    }

    /** Cofnięcie usunięcia z paska „Usunięto · Cofnij”. */
    void undoTrash(String trashId) {
        new Thread(() -> {
            MessageStore.RestoreResult r = Trash.restore(host, trashId);
            host.runOnUiThread(() -> {
                Toast.makeText(host, r == null
                                ? "Nie udało się cofnąć usunięcia."
                                : "Przywrócono " + r.imported + " wiadomości.",
                        Toast.LENGTH_SHORT).show();
                host.loadThreads();
            });
        }).start();
    }

    /** Czy rozmowa jest od nieznanego numeru (brak w kontaktach, adres numeryczny). */
    boolean isUnknownNumber(MainActivity.ThreadItem t) {
        if (t.address == null || t.address.isEmpty()) return false;
        if (!t.title.equals(t.address)) return false; // ma nazwę z kontaktów
        String a = t.address.replaceAll("[\\s\\-()]", "");
        return a.matches("\\+?\\d{6,}");
    }
}
