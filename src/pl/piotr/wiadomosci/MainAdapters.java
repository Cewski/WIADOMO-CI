package pl.piotr.wiadomosci;

import android.graphics.Color;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;

import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;

/**
 * Adaptery RecyclerView listy rozmów i wyników wyszukiwarki globalnej.
 *
 * Wiersze budowane są programowo tak jak przed migracją z ListView
 * (v0.24.0); ViewHolder trzyma kontener, do którego przy wiązaniu
 * wstawiany jest świeżo zbudowany wiersz. Kliknięcie i długie
 * przytrzymanie obsługuje kontener (jak dawny OnItemClickListener
 * listy), pozycję pobieramy przy zdarzeniu, nie przy wiązaniu.
 *
 * Wydzielone z MainActivity bez zmiany zachowania: stan i cykl życia
 * trzyma aktywność (host), ta klasa tylko buduje/obsługuje swoją część.
 */
final class MainAdapters {

    private MainAdapters() {}

    // Adaptery listy rozmów i wyników wyszukiwarki; stan trzyma
    // MainActivity, adaptery tylko budują wiersze.

    static class Holder extends RecyclerView.ViewHolder {
        final FrameLayout box;

        Holder(MainActivity host) {
            super(new FrameLayout(host));
            box = (FrameLayout) itemView;
            box.setLayoutParams(new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        void show(View row) {
            box.removeAllViews();
            box.addView(row, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        }
    }

    static class ThreadAdapter extends RecyclerView.Adapter<Holder> {
        private final MainActivity host;

        ThreadAdapter(MainActivity host) {
            this.host = host;
            setHasStableIds(true);
        }

        @Override public int getItemCount() { return host.shownThreads.size(); }

        @Override public long getItemId(int pos) {
            return host.shownThreads.get(pos).id;
        }

        @Override public Holder onCreateViewHolder(ViewGroup parent, int viewType) {
            return new Holder(host);
        }

        @Override public void onBindViewHolder(Holder holder, int pos) {
            holder.show(buildRow(pos));
            holder.box.setOnClickListener(v -> {
                int p = holder.getBindingAdapterPosition();
                if (p != RecyclerView.NO_POSITION) host.mainUi.onThreadClick(p);
            });
            holder.box.setOnLongClickListener(v -> {
                int p = holder.getBindingAdapterPosition();
                return p != RecyclerView.NO_POSITION
                        && host.mainUi.onThreadLongClick(p);
            });
        }

        private View buildRow(int pos) {
            MainActivity.ThreadItem t = host.shownThreads.get(pos);
            boolean unread = !t.read || t.unreadCount > 0;
            boolean pinned = ThreadStateLogic.has(t.stateMask, ThreadStateLogic.PINNED);
            boolean muted = ThreadStateLogic.has(t.stateMask, ThreadStateLogic.MUTED);
            boolean blocked = ThreadStateLogic.has(t.stateMask, ThreadStateLogic.BLOCKED);

            // Karta: powierzchnia tonalna z ostrymi rogami.
            LinearLayout card = new LinearLayout(host);
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setPadding(Util.dp(host, 14), Ui.pad(host, 12),
                    Util.dp(host, 14), Ui.pad(host, 12));
            boolean selected = host.twoPane && t.id == host.selectedThreadId;
            card.setBackground(Ui.cardRipple(host,
                    selected || pinned
                            ? Ui.primaryContainer(host)
                            : Ui.surface(host), 20));
            Ui.applyShadow(host, card, Ui.cardElevationDp(host));
            StringBuilder desc = new StringBuilder("Rozmowa: ").append(t.title);
            if (selected) desc.append(", wybrana");
            if (pinned) desc.append(", przypięta");
            if (muted) desc.append(", wyciszona");
            if (blocked) desc.append(", zablokowana");
            if (unread) desc.append(", ").append(Math.max(1, t.unreadCount))
                    .append(" nieprzeczytanych");
            desc.append(". Długie przytrzymanie otwiera menu rozmowy.");
            int swipeRight = host.mainSwipe.swipeRightAction();
            int swipeLeft = host.mainSwipe.swipeLeftAction();
            if (swipeRight != SwipeLogic.NONE) {
                desc.append(" Przesunięcie w prawo: ")
                        .append(SwipeLogic.ACTION_NAMES[swipeRight]).append(".");
            }
            if (swipeLeft != SwipeLogic.NONE) {
                desc.append(" Przesunięcie w lewo: ")
                        .append(SwipeLogic.ACTION_NAMES[swipeLeft]).append(".");
            }
            card.setContentDescription(desc.toString());
            card.setTag("swipe_card");
            card.setTranslationX(0);

            if (Prefs.avatars(host)) {
                card.addView(Avatars.view(host, t.title, t.address, 50));
            }

            LinearLayout middle = new LinearLayout(host);
            middle.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams midLp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            midLp.leftMargin = Util.dp(host, 12);
            midLp.rightMargin = Util.dp(host, 8);

            LinearLayout nameRow = new LinearLayout(host);
            nameRow.setOrientation(LinearLayout.HORIZONTAL);
            nameRow.setGravity(Gravity.CENTER_VERTICAL);
            TextView name = new TextView(host);
            name.setText(t.title);
            // Klasyczny dopracowany (v0.31.0): wyraźniejsza hierarchia.
            name.setTextSize(Ui.style(host) == Prefs.STYLE_CLASSIC ? 16.5f : 16);
            name.setLetterSpacing(0.01f);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setTextColor(Ui.text(host));
            name.setTypeface(unread ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            nameRow.addView(name, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (pinned) nameRow.addView(stateIcon(Ui.ICON_PIN, "Przypięta"));
            if (muted) nameRow.addView(stateIcon(Ui.ICON_MUTE, "Wyciszona"));
            if (blocked) nameRow.addView(stateIcon(Ui.ICON_BLOCK, "Zablokowana"));
            middle.addView(nameRow);

            TextView snippet = new TextView(host);
            String snip = t.snippet;
            if (Prefs.listPreviewHidden(host)) {
                snip = "Wiadomość ukryta";
            } else if (snip.isEmpty() && t.hasAttachment) {
                snip = "Załącznik MMS";
            }
            snippet.setText(snip);
            snippet.setTextSize(Prefs.messageTextSize(host) - 2f);
            snippet.setMaxLines(2);
            snippet.setEllipsize(TextUtils.TruncateAt.END);
            snippet.setLineSpacing(0, 1.15f);
            snippet.setPadding(0, Util.dp(host, 2), 0, 0);
            snippet.setTextColor(unread ? Ui.text(host) : Ui.muted(host));
            if (unread) snippet.setTypeface(Typeface.DEFAULT_BOLD);
            middle.addView(snippet);
            card.addView(middle, midLp);

            LinearLayout right = new LinearLayout(host);
            right.setOrientation(LinearLayout.VERTICAL);
            right.setGravity(Gravity.END);

            TextView date = new TextView(host);
            date.setText(Util.formatDate(t.date));
            date.setTextSize(12);
            date.setTextColor(unread ? Ui.accentText(host) : Ui.muted(host));
            if (unread) date.setTypeface(Typeface.DEFAULT_BOLD);
            right.addView(date);

            if (unread) {
                TextView badge = new TextView(host);
                badge.setText(t.unreadCount > 0 ? String.valueOf(t.unreadCount) : "•");
                badge.setTextSize(11);
                badge.setTypeface(Typeface.DEFAULT_BOLD);
                badge.setTextColor(Ui.onAccent(host));
                badge.setGravity(Gravity.CENTER);
                badge.setBackground(Ui.rounded(host, Ui.accent(host), 10));
                badge.setMinWidth(Util.dp(host,
                        ScalingLogic.textElementDp(20, Ui.fontScale(host))));
                badge.setMinHeight(Util.dp(host,
                        ScalingLogic.textElementDp(20, Ui.fontScale(host))));
                badge.setPadding(Util.dp(host, 6), Util.dp(host, 2),
                        Util.dp(host, 6), Util.dp(host, 2));
                LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                badgeLp.topMargin = Util.dp(host, 6);
                badgeLp.gravity = Gravity.END;
                right.addView(badge, badgeLp);
            }
            card.addView(right);

            // Tło gestu (ikona + etykieta po obu stronach) pod kartą.
            FrameLayout wrapper = new FrameLayout(host);
            wrapper.setPadding(Util.dp(host, 10), Ui.pad(host, 4),
                    Util.dp(host, 10), Ui.pad(host, 4));
            FrameLayout bg = new FrameLayout(host);
            bg.setTag("swipe_bg");
            bg.setVisibility(View.INVISIBLE);
            bg.addView(swipeSideBox("swipe_left", Gravity.START),
                    new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START));
            bg.addView(swipeSideBox("swipe_right", Gravity.END),
                    new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END));
            wrapper.addView(bg, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
            wrapper.addView(card, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            Ui.applyFont(host, wrapper);
            return wrapper;
        }

        /** Strona tła gestu: ikona nad etykietą, wyśrodkowane w pionie. */
        private LinearLayout swipeSideBox(String tag, int gravity) {
            LinearLayout box = new LinearLayout(host);
            box.setTag(tag);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setGravity(Gravity.CENTER);
            box.setPadding(Util.dp(host, 18), Util.dp(host, 6),
                    Util.dp(host, 18), Util.dp(host, 6));
            box.setVisibility(View.INVISIBLE);
            View icon = Ui.icon(host, Ui.ICON_ARCHIVE, Color.WHITE, 24);
            icon.setLayoutParams(new LinearLayout.LayoutParams(
                    Util.dp(host, 24), Util.dp(host, 24)));
            box.addView(icon);
            TextView label = new TextView(host);
            label.setTag("swipe_label");
            label.setTextSize(13);
            label.setTypeface(Typeface.DEFAULT_BOLD);
            label.setTextColor(Color.WHITE);
            label.setGravity(Gravity.CENTER);
            box.addView(label);
            return box;
        }

        private View stateIcon(int kind, String description) {
            View icon = Ui.icon(host, kind,
                    Ui.accentText(host), 18);
            icon.setContentDescription(description);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    Util.dp(host, 18), Util.dp(host, 18));
            lp.leftMargin = Util.dp(host, 6);
            icon.setLayoutParams(lp);
            return icon;
        }
    }

    /** Wyniki wyszukiwarki globalnej: nazwa, data, fragment z podświetleniem. */
    static class SearchAdapter extends RecyclerView.Adapter<Holder> {
        private final MainActivity host;

        SearchAdapter(MainActivity host) {
            this.host = host;
            setHasStableIds(true);
        }

        @Override public int getItemCount() { return host.searchResults.size(); }

        @Override public long getItemId(int pos) {
            GlobalSearch.Result r = host.searchResults.get(pos);
            return r.isMms ? -r.msgId : r.msgId;
        }

        @Override public Holder onCreateViewHolder(ViewGroup parent, int viewType) {
            return new Holder(host);
        }

        @Override public void onBindViewHolder(Holder holder, int pos) {
            holder.show(buildRow(pos));
            holder.box.setOnClickListener(v -> {
                int p = holder.getBindingAdapterPosition();
                if (p != RecyclerView.NO_POSITION) host.mainUi.onSearchClick(p);
            });
            holder.box.setOnLongClickListener(v -> {
                int p = holder.getBindingAdapterPosition();
                return p != RecyclerView.NO_POSITION
                        && host.mainUi.onSearchLongClick(p);
            });
        }

        private View buildRow(int pos) {
            GlobalSearch.Result r = host.searchResults.get(pos);
            LinearLayout card = new LinearLayout(host);
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setPadding(Util.dp(host, 14), Ui.pad(host, 12),
                    Util.dp(host, 14), Ui.pad(host, 12));
            card.setBackground(Ui.cardRipple(host,
                    Ui.surface(host), 20));
            Ui.applyShadow(host, card, Ui.cardElevationDp(host));
            card.setContentDescription("Wynik wyszukiwania: " + r.title
                    + ", " + Util.formatDate(r.date) + ". " + r.snippet
                    + ". Dotknij, aby otworzyć rozmowę przy tej wiadomości.");
            if (Prefs.avatars(host)) {
                card.addView(Avatars.view(host, r.title, r.address, 50));
            }
            LinearLayout middle = new LinearLayout(host);
            middle.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams midLp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            midLp.leftMargin = Util.dp(host, 12);
            midLp.rightMargin = Util.dp(host, 8);

            LinearLayout nameRow = new LinearLayout(host);
            nameRow.setOrientation(LinearLayout.HORIZONTAL);
            nameRow.setGravity(Gravity.CENTER_VERTICAL);
            TextView name = new TextView(host);
            name.setText(r.title);
            name.setTextSize(16);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setTextColor(Ui.text(host));
            nameRow.addView(name, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView date = new TextView(host);
            date.setText(Util.formatDate(r.date));
            date.setTextSize(12);
            date.setTextColor(Ui.muted(host));
            date.setPadding(Util.dp(host, 8), 0, 0, 0);
            nameRow.addView(date);
            middle.addView(nameRow);

            TextView snippet = new TextView(host);
            String prefix = r.msgId <= 0 ? "Rozmowa · "
                    : (r.outgoing ? "Ty: " : "") + (r.isMms ? "MMS · " : "");
            String shown = prefix + r.snippet;
            SpannableString span = new SpannableString(shown);
            if (r.hlStart >= 0 && r.hlEnd > r.hlStart) {
                int start = Math.min(prefix.length() + r.hlStart, shown.length());
                int end = Math.min(prefix.length() + r.hlEnd, shown.length());
                if (end > start) {
                    span.setSpan(new BackgroundColorSpan(
                                    Ui.primaryContainer(host)),
                            start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    span.setSpan(new ForegroundColorSpan(
                                    Ui.onPrimaryContainer(host)),
                            start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            }
            snippet.setText(span);
            snippet.setTextSize(Prefs.messageTextSize(host) - 2f);
            snippet.setMaxLines(2);
            snippet.setEllipsize(TextUtils.TruncateAt.END);
            snippet.setLineSpacing(0, 1.15f);
            snippet.setPadding(0, Util.dp(host, 2), 0, 0);
            snippet.setTextColor(Ui.muted(host));
            middle.addView(snippet);
            card.addView(middle, midLp);

            LinearLayout wrapper = new LinearLayout(host);
            wrapper.setOrientation(LinearLayout.VERTICAL);
            wrapper.setPadding(Util.dp(host, 10), Ui.pad(host, 4),
                    Util.dp(host, 10), Ui.pad(host, 4));
            wrapper.addView(card, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            Ui.applyFont(host, wrapper);
            return wrapper;
        }
    }
}
