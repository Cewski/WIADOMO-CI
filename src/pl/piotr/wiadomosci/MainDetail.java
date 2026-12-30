package pl.piotr.wiadomosci;

import android.content.Intent;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Panel szczegółów wybranej rozmowy w układzie dwukolumnowym oraz otwieranie/wybór rozmowy.
 *
 * Wydzielone z MainActivity bez zmiany zachowania: stan i cykl życia
 * trzyma aktywność (host), ta klasa tylko buduje/obsługuje swoją część.
 */
final class MainDetail {

    private final MainActivity host;

    MainDetail(MainActivity host) {
        this.host = host;
    }

    /** Otwiera pełną rozmowę (osobny ekran) — jak na wąskim ekranie. */
    void openThread(long threadId, String address, String title,
                            long focusMsgId, boolean focusIsMms,
                            String focusQuery) {
        // Otwarcie rozmowy z listy kasuje jej powiadomienie od razu
        // (nie dopiero po dotknięciu samego powiadomienia).
        Util.cancelNotification(host, threadId, address);
        Intent i = new Intent(host, ConversationActivity.class);
        i.putExtra("thread_id", threadId);
        i.putExtra("address", address);
        i.putExtra("title", title);
        if (focusMsgId > 0) {
            i.putExtra("focus_msg_id", focusMsgId);
            i.putExtra("focus_is_mms", focusIsMms);
            i.putExtra("focus_query", focusQuery == null ? "" : focusQuery);
        }
        host.startActivity(i);
        Ui.transition(host);
    }

    void selectThread(MainActivity.ThreadItem t, long focusMsgId,
                              boolean focusIsMms, String focusQuery) {
        selectThreadSnapshot(t.id, t.address, t.title, t.snippet, t.date,
                Math.max(t.unreadCount, t.read ? 0 : 1), t.messageCount,
                t.stateMask, t.hasAttachment,
                focusMsgId, focusIsMms, focusQuery);
    }

    void selectThreadSnapshot(long threadId, String address,
                                      String title, String snippet,
                                      long date, int unread, int messageCount,
                                      int stateMask, boolean hasAttachment,
                                      long focusMsgId, boolean focusIsMms,
                                      String focusQuery) {
        host.selectedThreadId = threadId;
        host.selectedAddress = address == null ? "" : address;
        host.selectedTitle = title == null ? "" : title;
        host.selectedSnippet = snippet == null ? "" : snippet;
        host.selectedDate = date;
        host.selectedUnread = unread;
        host.selectedMessageCount = messageCount;
        host.selectedStateMask = stateMask;
        host.selectedHasAttachment = hasAttachment;
        host.selectedFocusMsgId = focusMsgId;
        host.selectedFocusIsMms = focusIsMms;
        host.selectedFocusQuery = focusQuery == null ? "" : focusQuery;
        if (host.adapter != null) host.adapter.notifyDataSetChanged();
        renderDetailPanel();
    }

    /**
     * Po przeładowaniu listy odświeża panel z aktualnych danych
     * wybranej rozmowy (np. po powrocie z rozmowy: przeczytane,
     * nowy snippet) albo odtwarza wybór sprzed obrotu ekranu.
     * Wybrana rozmowa, która zniknęła z listy (usunięta), czyści panel.
     */
    void refreshDetailFromThreads() {
        if (!host.twoPane || host.detailBox == null) return;
        long wanted = host.selectedThreadId > 0 ? host.selectedThreadId
                : host.restoredSelectedThreadId;
        if (wanted <= 0) return;
        for (MainActivity.ThreadItem t : host.allThreads) {
            if (t.id == wanted) {
                if (host.selectedThreadId == wanted
                        && host.selectedSnippet.equals(t.snippet)
                        && host.selectedDate == t.date
                        && host.selectedUnread == Math.max(t.unreadCount,
                                t.read ? 0 : 1)
                        && host.selectedMessageCount == t.messageCount
                        && host.selectedStateMask == t.stateMask
                        && host.selectedTitle.equals(t.title)
                        && host.selectedAddress.equals(t.address)) {
                    return; // panel już pokazuje aktualne dane
                }
                boolean sameFocus = host.selectedThreadId == wanted;
                selectThread(t, sameFocus ? host.selectedFocusMsgId : -1,
                        sameFocus && host.selectedFocusIsMms,
                        sameFocus ? host.selectedFocusQuery : "");
                host.restoredSelectedThreadId = -1;
                return;
            }
        }
        if (host.selectedThreadId > 0 && !host.allThreads.isEmpty()) {
            host.selectedThreadId = -1;
            host.selectedFocusMsgId = -1;
            if (host.adapter != null) host.adapter.notifyDataSetChanged();
            renderDetailPanel();
        }
    }

    /** Buduje zawartość panelu: placeholder albo szczegóły rozmowy. */
    void renderDetailPanel() {
        if (host.detailBox == null) return;
        host.detailBox.removeAllViews();
        if (host.selectedThreadId <= 0) {
            TextView heading = detailText("Wybierz rozmowę", 20, true,
                    Ui.text(host));
            host.detailBox.addView(heading);
            TextView hint = detailText("Dotknij rozmowę na liście po lewej, "
                    + "aby zobaczyć jej szczegóły. Pełna rozmowa otwiera "
                    + "się na osobnym ekranie przyciskiem „Otwórz rozmowę” "
                    + "albo ponownym dotknięciem rozmowy na liście.",
                    14.5f, false, Ui.muted(host));
            LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            hintLp.topMargin = Util.dp(host, 8);
            host.detailBox.addView(hint, hintLp);
            Ui.applyFont(host, host.detailBox);
            return;
        }

        LinearLayout head = new LinearLayout(host);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        if (Prefs.avatars(host)) {
            head.addView(Avatars.view(host, host.selectedTitle, host.selectedAddress, 52));
        }
        LinearLayout titles = new LinearLayout(host);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView name = detailText(host.selectedTitle, 20, true, Ui.text(host));
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        titles.addView(name);
        if (!host.selectedAddress.isEmpty()
                && !host.selectedAddress.equals(host.selectedTitle)) {
            titles.addView(detailText(host.selectedAddress, 14, false,
                    Ui.muted(host)));
        }
        LinearLayout.LayoutParams titlesLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titlesLp.leftMargin = Util.dp(host, 12);
        head.addView(titles, titlesLp);
        host.detailBox.addView(head);

        // Podgląd ostatniej wiadomości (z poszanowaniem ukrywania treści).
        String snippet = Prefs.listPreviewHidden(host)
                ? "Wiadomość ukryta"
                : host.selectedSnippet.isEmpty() && host.selectedHasAttachment
                        ? "Załącznik MMS" : host.selectedSnippet;
        if (!snippet.isEmpty()) {
            TextView preview = detailText(snippet, 15, false, Ui.text(host));
            preview.setMaxLines(6);
            preview.setEllipsize(TextUtils.TruncateAt.END);
            preview.setBackground(Ui.rounded(host, Ui.surfaceVariant(host), 0));
            preview.setPadding(Util.dp(host, 14), Util.dp(host, 12),
                    Util.dp(host, 14), Util.dp(host, 12));
            preview.setContentDescription("Ostatnia wiadomość: " + snippet);
            LinearLayout.LayoutParams previewLp =
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
            previewLp.topMargin = Util.dp(host, 16);
            host.detailBox.addView(preview, previewLp);
        }

        StringBuilder meta = new StringBuilder();
        if (host.selectedDate > 0) {
            meta.append("Ostatnia wiadomość: ")
                    .append(Util.formatDateTime(host.selectedDate));
        }
        if (host.selectedMessageCount > 0) {
            if (meta.length() > 0) meta.append('\n');
            meta.append("Wiadomości w rozmowie: ")
                    .append(host.selectedMessageCount);
        }
        if (host.selectedUnread > 0) {
            if (meta.length() > 0) meta.append('\n');
            meta.append("Nieprzeczytane: ").append(host.selectedUnread);
        }
        String state = threadStateLabel(host.selectedStateMask);
        if (!state.isEmpty()) {
            if (meta.length() > 0) meta.append('\n');
            meta.append("Stan: ").append(state);
        }
        ThreadAppearanceLogic.Appearance appearance =
                ThreadAppearance.forAddress(host, host.selectedAddress);
        if (meta.length() > 0) meta.append('\n');
        meta.append("Kolor rozmowy: ")
                .append(ThreadAppearanceLogic.colorName(appearance.color));
        meta.append("\nTło rozmowy: ").append(
                ThreadAppearanceLogic.backgroundLabel(appearance,
                        ChatBackground.hasThreadPhoto(host, host.selectedAddress)));
        TextView metaView = detailText(meta.toString(), 14, false,
                Ui.muted(host));
        LinearLayout.LayoutParams metaLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        metaLp.topMargin = Util.dp(host, 14);
        host.detailBox.addView(metaView, metaLp);

        final long threadId = host.selectedThreadId;
        final String address = host.selectedAddress;
        final String title = host.selectedTitle;
        host.detailBox.addView(detailButton("Otwórz rozmowę", true, v ->
                openThread(threadId, address, title, host.selectedFocusMsgId,
                        host.selectedFocusIsMms, host.selectedFocusQuery)));
        host.detailBox.addView(detailButton("Kolor rozmowy…", false, v ->
                ThreadAppearanceUi.showColorPicker(host, address, title,
                        this::renderDetailPanel)));
        host.detailBox.addView(detailButton("Tło rozmowy…", false, v ->
                ThreadAppearanceUi.showBackgroundPicker(host, address,
                        title, this::renderDetailPanel)));

        TextView hint = detailText("Pełna rozmowa otwiera się na osobnym "
                + "ekranie; panel pokazuje tylko podgląd wybranej rozmowy.",
                12.5f, false, Ui.muted(host));
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        hintLp.topMargin = Util.dp(host, 12);
        host.detailBox.addView(hint, hintLp);
        Ui.applyFont(host, host.detailBox);
    }

    TextView detailText(String text, float sizeSp, boolean bold,
                                int color) {
        TextView tv = new TextView(host);
        tv.setText(text);
        tv.setTextSize(sizeSp);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }

    /** Przycisk panelu: ostre rogi, zwarty, cel dotykowy 48 dp. */
    TextView detailButton(String label, boolean primary,
                                  View.OnClickListener listener) {
        TextView button = new TextView(host);
        button.setText(label);
        button.setTextSize(15);
        button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(Util.dp(host, 48));
        button.setPadding(Util.dp(host, 16), Util.dp(host, 10),
                Util.dp(host, 16), Util.dp(host, 10));
        button.setTextColor(primary ? Ui.onAccent(host) : Ui.text(host));
        button.setBackground(Ui.ripple(host,
                primary ? Ui.accent(host) : Ui.surfaceVariant(host), 0));
        button.setContentDescription(label);
        button.setClickable(true);
        button.setFocusable(true);
        button.setOnClickListener(listener);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Util.dp(host, 10);
        button.setLayoutParams(lp);
        return button;
    }

    static String threadStateLabel(int mask) {
        StringBuilder sb = new StringBuilder();
        if (ThreadStateLogic.has(mask, ThreadStateLogic.PINNED)) {
            sb.append("przypięta");
        }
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
}
