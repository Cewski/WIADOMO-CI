package pl.piotr.wiadomosci;

import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.provider.Telephony;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * Gest przesunięcia rozmowy w bok: tło akcji, ikony i wykonywanie akcji gestu.
 *
 * Wydzielone z MainActivity bez zmiany zachowania: stan i cykl życia
 * trzyma aktywność (host), ta klasa tylko buduje/obsługuje swoją część.
 */
final class MainSwipe {

    private final MainActivity host;

    MainSwipe(MainActivity host) {
        this.host = host;
    }

    int swipeLeftAction() {
        return SwipeLogic.safeAction(Prefs.getInt(
                host, Prefs.SWIPE_LEFT, SwipeLogic.DEFAULT_LEFT));
    }

    int swipeRightAction() {
        return SwipeLogic.safeAction(Prefs.getInt(
                host, Prefs.SWIPE_RIGHT, SwipeLogic.DEFAULT_RIGHT));
    }

    /**
     * Obsługa dotyku listy: gest poziomy przejmujemy dopiero, gdy wyraźnie
     * dominuje nad pionowym — przewijanie i długie przytrzymanie działają
     * jak dotąd. Zwracamy true tylko dla przejętego gestu.
     */
    boolean onThreadListTouch(View view, MotionEvent event) {
        int leftAction = swipeLeftAction();
        int rightAction = swipeRightAction();
        if (leftAction == SwipeLogic.NONE && rightAction == SwipeLogic.NONE) {
            return false;
        }
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                host.swipeDownX = event.getX();
                host.swipeDownY = event.getY();
                host.swiping = false;
                View row = host.threadList.findChildViewUnder(
                        event.getX(), event.getY());
                host.swipePosition = row == null ? -1
                        : host.threadList.getChildAdapterPosition(row);
                host.swipeCard = null;
                host.swipeBackground = null;
                if (host.swipePosition >= 0 && row != null) {
                    host.swipeCard = row.findViewWithTag("swipe_card");
                    host.swipeBackground = row.findViewWithTag("swipe_bg");
                }
                return false;
            }
            case MotionEvent.ACTION_MOVE: {
                if (host.swipePosition < 0 || host.swipeCard == null) return false;
                float dx = event.getX() - host.swipeDownX;
                float dy = event.getY() - host.swipeDownY;
                if (!host.swiping) {
                    int slop = ViewConfiguration.get(host).getScaledTouchSlop();
                    int action = SwipeLogic.actionFor(dx, leftAction, rightAction);
                    if (action == SwipeLogic.NONE
                            || !SwipeLogic.isHorizontal(dx, dy, slop)) {
                        return false;
                    }
                    host.swiping = true;
                    // Anuluj długie przytrzymanie i kliknięcie listy
                    // (onTouchEvent omija OnTouchListener, jak w ListView).
                    MotionEvent cancel = MotionEvent.obtain(event);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    host.threadList.onTouchEvent(cancel);
                    cancel.recycle();
                    host.threadList.requestDisallowInterceptTouchEvent(true);
                }
                float width = host.swipeCard.getWidth();
                float clamped = Math.max(-width * 0.75f,
                        Math.min(width * 0.75f, dx));
                // Gest w stronę wyłączonej akcji nie przesuwa karty.
                if (SwipeLogic.actionFor(clamped, leftAction, rightAction)
                        == SwipeLogic.NONE) {
                    clamped = 0;
                }
                host.swipeCard.setTranslationX(clamped);
                updateSwipeBackground(clamped, leftAction, rightAction);
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (!host.swiping) return false;
                host.swiping = false;
                float dx = host.swipeCard == null ? 0 : host.swipeCard.getTranslationX();
                int action = SwipeLogic.actionFor(dx, leftAction, rightAction);
                boolean trigger = event.getActionMasked() == MotionEvent.ACTION_UP
                        && action != SwipeLogic.NONE
                        && host.swipeCard != null
                        && SwipeLogic.shouldTrigger(dx, host.swipeCard.getWidth());
                final View card = host.swipeCard;
                final View bg = host.swipeBackground;
                final int position = host.swipePosition;
                host.swipeCard = null;
                host.swipeBackground = null;
                host.swipePosition = -1;
                if (card == null) return true;
                if (trigger && position >= 0 && position < host.shownThreads.size()) {
                    MainActivity.ThreadItem t = host.shownThreads.get(position);
                    if (action == SwipeLogic.DELETE) {
                        // Usuwanie przez kosz jak z menu (z potwierdzeniem
                        // wg ustawień) — karta wraca na miejsce.
                        animateCardBack(card, bg);
                        host.mainActions.confirmDeleteThread(t);
                    } else if (action == SwipeLogic.READ
                            && t.read && t.unreadCount == 0) {
                        animateCardBack(card, bg);
                        Toast.makeText(host,
                                "Rozmowa jest już przeczytana.",
                                Toast.LENGTH_SHORT).show();
                    } else {
                        float target = dx > 0 ? card.getWidth() : -card.getWidth();
                        card.animate().translationX(target).setDuration(180)
                                .withEndAction(() -> {
                                    card.setTranslationX(0);
                                    if (bg != null) bg.setVisibility(View.INVISIBLE);
                                    performSwipeAction(t, action);
                                }).start();
                    }
                } else {
                    animateCardBack(card, bg);
                }
                return true;
            }
            default:
                return host.swiping;
        }
    }

    void animateCardBack(View card, View bg) {
        card.animate().translationX(0).setDuration(180)
                .withEndAction(() -> {
                    if (bg != null) bg.setVisibility(View.INVISIBLE);
                }).start();
    }

    /** Tło z ikoną i etykietą akcji odsłaniane podczas gestu. */
    void updateSwipeBackground(float dx, int leftAction, int rightAction) {
        if (host.swipeBackground == null || host.swipePosition < 0
                || host.swipePosition >= host.shownThreads.size()) return;
        if (!SwipeLogic.shouldShowBackground(dx)) {
            host.swipeBackground.setVisibility(View.INVISIBLE);
            return;
        }
        MainActivity.ThreadItem t = host.shownThreads.get(host.swipePosition);
        int action = SwipeLogic.actionFor(dx, leftAction, rightAction);
        boolean archived = ThreadStateLogic.has(t.stateMask, ThreadStateLogic.ARCHIVED);
        boolean muted = ThreadStateLogic.has(t.stateMask, ThreadStateLogic.MUTED);
        boolean unread = !t.read || t.unreadCount > 0;
        host.swipeBackground.setBackground(Ui.rounded(host,
                swipeActionColor(action), 20));
        host.swipeBackground.setVisibility(View.VISIBLE);
        View leftBox = host.swipeBackground.findViewWithTag("swipe_left");
        View rightBox = host.swipeBackground.findViewWithTag("swipe_right");
        // Przesunięcie w prawo odsłania lewą stronę tła i odwrotnie.
        if (leftBox != null) {
            leftBox.setVisibility(dx > 0 ? View.VISIBLE : View.INVISIBLE);
            TextView label = (TextView) leftBox.findViewWithTag("swipe_label");
            if (label != null) {
                label.setText(SwipeLogic.labelFor(action, archived, muted, unread));
            }
        }
        if (rightBox != null) {
            rightBox.setVisibility(dx < 0 ? View.VISIBLE : View.INVISIBLE);
            TextView label = (TextView) rightBox.findViewWithTag("swipe_label");
            if (label != null) {
                label.setText(SwipeLogic.labelFor(action, archived, muted, unread));
            }
        }
        // Ikony obu stron budujemy od nowa tylko przy zmianie akcji.
        refreshSwipeIcons(host.swipeBackground, dx > 0 ? rightAction : leftAction);
    }

    void refreshSwipeIcons(View bg, int action) {
        for (String side : new String[]{"swipe_left", "swipe_right"}) {
            View box = bg.findViewWithTag(side);
            if (box instanceof LinearLayout) {
                LinearLayout layout = (LinearLayout) box;
                // Bieżąca akcja ikony zapisana w opisie (tag strony musi zostać).
                View current = layout.getChildCount() > 0
                        ? layout.getChildAt(0) : null;
                CharSequence shown = current == null
                        ? null : current.getContentDescription();
                if (shown != null && shown.toString().equals("akcja:" + action)) {
                    continue;
                }
                // Pierwszy element to ikona, drugi etykieta.
                if (layout.getChildCount() > 0) layout.removeViewAt(0);
                View icon = Ui.icon(host, swipeIconKind(action), Color.WHITE, 24);
                icon.setContentDescription("akcja:" + action);
                icon.setLayoutParams(new LinearLayout.LayoutParams(
                        Util.dp(host, 24), Util.dp(host, 24)));
                layout.addView(icon, 0);
            }
        }
    }

    int swipeIconKind(int action) {
        switch (action) {
            case SwipeLogic.ARCHIVE: return Ui.ICON_ARCHIVE;
            case SwipeLogic.MUTE: return Ui.ICON_MUTE;
            case SwipeLogic.DELETE: return Ui.ICON_TRASH;
            case SwipeLogic.READ: return Ui.ICON_READ;
            default: return Ui.ICON_OPEN;
        }
    }

    int swipeActionColor(int action) {
        boolean dark = Util.isDark(host);
        switch (action) {
            case SwipeLogic.DELETE:
                return dark ? Color.rgb(147, 0, 10) : Color.rgb(186, 26, 26);
            case SwipeLogic.MUTE:
                return dark ? Color.rgb(70, 80, 90) : Color.rgb(90, 104, 116);
            case SwipeLogic.READ:
                return dark ? Color.rgb(27, 94, 32) : Color.rgb(46, 125, 50);
            case SwipeLogic.ARCHIVE:
            default:
                return Ui.accent(host);
        }
    }

    /** Wykonuje akcję gestu; archiwum/wyciszenie/przeczytane mają „Cofnij”. */
    void performSwipeAction(MainActivity.ThreadItem t, int action) {
        switch (action) {
            case SwipeLogic.ARCHIVE: {
                boolean archived = ThreadStateLogic.has(
                        t.stateMask, ThreadStateLogic.ARCHIVED);
                t.stateMask = ThreadStates.setFlag(
                        host, t.address, ThreadStateLogic.ARCHIVED, !archived);
                host.loadThreads();
                Ui.showUndoBar(host, host.rootFrame,
                        archived ? "Przywrócono z archiwum" : "Zarchiwizowano rozmowę",
                        () -> {
                            ThreadStates.setFlag(host, t.address,
                                    ThreadStateLogic.ARCHIVED, archived);
                            host.loadThreads();
                        });
                break;
            }
            case SwipeLogic.MUTE: {
                boolean muted = ThreadStateLogic.has(
                        t.stateMask, ThreadStateLogic.MUTED);
                t.stateMask = ThreadStates.setFlag(
                        host, t.address, ThreadStateLogic.MUTED, !muted);
                host.loadThreads();
                Ui.showUndoBar(host, host.rootFrame,
                        muted ? "Włączono powiadomienia" : "Wyciszono rozmowę",
                        () -> {
                            ThreadStates.setFlag(host, t.address,
                                    ThreadStateLogic.MUTED, muted);
                            host.loadThreads();
                        });
                break;
            }
            case SwipeLogic.READ:
                swipeMarkRead(t);
                break;
            default:
                break;
        }
    }

    /** Oznacza przeczytane gestem; Cofnij przywraca dokładnie te wiadomości. */
    void swipeMarkRead(MainActivity.ThreadItem t) {
        if (!Util.isDefaultSmsApp(host)) {
            Toast.makeText(host,
                    "Ta funkcja działa, gdy aplikacja jest domyślną aplikacją SMS.",
                    Toast.LENGTH_LONG).show();
            host.loadThreads();
            return;
        }
        new Thread(() -> {
            List<Long> smsIds = unreadIds(Telephony.Sms.CONTENT_URI, t.id);
            List<Long> mmsIds = unreadIds(Telephony.Mms.CONTENT_URI, t.id);
            Util.markThreadRead(host, t.id, t.address);
            host.runOnUiThread(() -> {
                host.loadThreads();
                Ui.showUndoBar(host, host.rootFrame, "Oznaczono jako przeczytane",
                        () -> new Thread(() -> {
                            setReadByIds(Telephony.Sms.CONTENT_URI, smsIds, false);
                            setReadByIds(Telephony.Mms.CONTENT_URI, mmsIds, false);
                            host.runOnUiThread(host::loadThreads);
                        }).start());
            });
        }).start();
    }

    List<Long> unreadIds(Uri uri, long threadId) {
        List<Long> ids = new ArrayList<>();
        String inbox = Telephony.Mms.CONTENT_URI.equals(uri)
                ? Telephony.Mms.MESSAGE_BOX + "="
                        + Telephony.Mms.MESSAGE_BOX_INBOX
                : Telephony.Sms.TYPE + "="
                        + Telephony.Sms.MESSAGE_TYPE_INBOX;
        try {
            Cursor c = host.getContentResolver().query(uri, new String[]{"_id"},
                    Telephony.Sms.THREAD_ID + "=? AND read=0 AND " + inbox,
                    new String[]{String.valueOf(threadId)}, null);
            if (c != null) {
                try {
                    while (c.moveToNext()) ids.add(c.getLong(0));
                } finally { c.close(); }
            }
        } catch (Exception ignored) {}
        return ids;
    }

    void setReadByIds(Uri uri, List<Long> ids, boolean read) {
        for (Long id : ids) {
            try {
                android.content.ContentValues v = new android.content.ContentValues();
                v.put("read", read ? 1 : 0);
                v.put("seen", read ? 1 : 0);
                host.getContentResolver().update(uri, v, "_id=?",
                        new String[]{String.valueOf(id)});
            } catch (Exception ignored) {}
        }
    }
}
