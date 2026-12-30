package pl.piotr.wiadomosci;

import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ClickableSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.UnderlineSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * Treść dymków wiadomości: dodatki (kod OTP, reakcja, ostrzeżenie
 * o linku), klikalne linki, podgląd linku oraz menu długiego
 * przytrzymania wiadomości (kopiowanie, usuwanie/cofanie).
 *
 * Wydzielone z ConversationActivity (refaktoryzacja bez zmiany
 * zachowania): metody przeniesione w całości, hostem jest ekran
 * rozmowy przekazany w konstruktorze jako {@code a}.
 */
final class ConversationBubbles {

    private final ConversationActivity a;

    ConversationBubbles(ConversationActivity activity) {
        this.a = activity;
    }

    /** Klikalne linki, e-maile i numery telefonu w treści dymka. */
    /** Czy nadawca tej rozmowy jest nieznany (brak w kontaktach). */
    private boolean unknownSender() {
        if (a.address == null || a.address.isEmpty()) return false;
        String title = a.titleView == null ? "" : a.titleView.getText().toString();
        return title.equals(a.address)
                && FeaturesLogic.isPlainNumber(a.address);
    }

    /**
     * Dodatki dymka (v0.22.0): karta kodu OTP „Kopiuj kod”,
     * reakcja iOS jako emoji, ostrzeżenie o linku od nieznanego
     * nadawcy.
     */
    void addBubbleExtras(LinearLayout bubble, ConversationActivity.Msg m) {
        if (!m.outgoing) {
            String otp = FeaturesLogic.extractOtp(m.text);
            if (otp != null) {
                TextView copy = new TextView(a);
                copy.setText("🔑 Kopiuj kod: " + otp);
                copy.setTextSize(15);
                copy.setTypeface(Typeface.DEFAULT_BOLD);
                copy.setTextColor(Ui.onPrimaryContainer(a));
                copy.setGravity(Gravity.CENTER);
                copy.setMinHeight(Util.dp(a, 48));
                copy.setPadding(Util.dp(a, 12), Util.dp(a, 6),
                        Util.dp(a, 12), Util.dp(a, 6));
                copy.setBackground(Ui.ripple(a,
                        Ui.primaryContainer(a), 20));
                copy.setContentDescription("Kopiuj kod " + otp);
                final String code = otp;
                copy.setOnClickListener(v -> copyToClipboard("Kod", code));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.topMargin = Util.dp(a, 6);
                bubble.addView(copy, lp);
            }
            FeaturesLogic.Reaction reaction =
                    FeaturesLogic.parseIosReaction(m.text);
            if (reaction != null) {
                TextView r = new TextView(a);
                r.setText(reaction.emoji + "  reakcja na: „"
                        + reaction.quoted + "”");
                r.setTextSize(13.5f);
                r.setTextColor(Ui.muted(a));
                r.setPadding(0, Util.dp(a, 4), 0, 0);
                bubble.addView(r);
            }
            if (Prefs.getBool(a, Prefs.LINK_WARNING, true)
                    && FeaturesLogic.hasLink(m.text) && unknownSender()) {
                TextView warn = new TextView(a);
                String domain = FeaturesLogic.firstLinkDomain(m.text);
                warn.setText("⚠️ Nieznany nadawca — uważaj na link"
                        + (domain.isEmpty() ? "" : " (" + domain + ")")
                        + ". Nie podawaj haseł ani kodów.");
                warn.setTextSize(13);
                warn.setTextColor(android.graphics.Color.rgb(150, 60, 10));
                warn.setPadding(0, Util.dp(a, 6), 0, 0);
                bubble.addView(warn);
            }
        }
    }

    /**
     * Ruch dotyku w dymku: kliknięcie linku działa mimo zaznaczalnego
     * tekstu. Sam LinkMovementMethod jest nadpisywany przez
     * setTextIsSelectable(true), przez co link wklejony w treść SMS-a
     * nie reagował na dotyk. Długie przytrzymanie i zaznaczanie
     * zostają bez zmian (obsługuje je edytor TextView).
     */
    static final class BubbleMovementMethod
            extends android.text.method.LinkMovementMethod {
        private long downAt;
        private float downX, downY;

        @Override
        public boolean onTouchEvent(TextView widget,
                android.text.Spannable buffer, android.view.MotionEvent event) {
            int action = event.getActionMasked();
            if (action == android.view.MotionEvent.ACTION_DOWN) {
                downAt = event.getEventTime();
                downX = event.getX();
                downY = event.getY();
            }
            if (action == android.view.MotionEvent.ACTION_UP
                    && event.getEventTime() - downAt
                            < android.view.ViewConfiguration.getLongPressTimeout()
                    && Math.abs(event.getX() - downX) < 24
                    && Math.abs(event.getY() - downY) < 24
                    && widget.getSelectionStart() == widget.getSelectionEnd()) {
                int x = (int) event.getX() - widget.getTotalPaddingLeft()
                        + widget.getScrollX();
                int y = (int) event.getY() - widget.getTotalPaddingTop()
                        + widget.getScrollY();
                android.text.Layout layout = widget.getLayout();
                if (layout != null) {
                    int line = layout.getLineForVertical(y);
                    int off = layout.getOffsetForHorizontal(line, x);
                    ClickableSpan[] links = buffer.getSpans(off, off,
                            ClickableSpan.class);
                    if (links.length > 0) {
                        links[0].onClick(widget);
                        return true;
                    }
                }
            }
            return super.onTouchEvent(widget, buffer, event);
        }
    }

    CharSequence linkify(String text, int msgIndex) {
        SpannableString span = new SpannableString(text);
        // Podświetlenie trafień wyszukiwarki (aktywne mocniej).
        if ((a.search.searchOpen || a.focusHighlight) && !a.search.searchQuery.trim().isEmpty()) {
            for (int i = 0; i < a.search.searchHits.size(); i++) {
                ThreadSearch.Hit h = a.search.searchHits.get(i);
                if (h.msgIndex != msgIndex) continue;
                int start = Math.max(0, Math.min(h.start, text.length()));
                int end = Math.max(start, Math.min(h.end, text.length()));
                if (end <= start) continue;
                boolean active = i == a.search.activeHit;
                span.setSpan(new BackgroundColorSpan(active
                                ? Color.rgb(255, 170, 60) : Color.rgb(255, 235, 150)),
                        start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                span.setSpan(new ForegroundColorSpan(Color.rgb(27, 42, 36)),
                        start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        for (LinkMeta.Found f : LinkMeta.findLinks(text)) {
            final String href = f.href;
            ClickableSpan click = new ClickableSpan() {
                @Override
                public void onClick(View widget) {
                    openHref(href);
                }
                @Override
                public void updateDrawState(android.text.TextPaint ds) {
                    ds.setColor(Ui.linkColor(a));
                    ds.setUnderlineText(true);
                }
            };
            span.setSpan(click, f.start, f.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            span.setSpan(new UnderlineSpan(), f.start, f.end,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return span;
    }

    private void openHref(String href) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(href));
            a.startActivity(i);
        } catch (Exception e) {
            Toast.makeText(a, "Nie udało się otworzyć linku.", Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * Karta automatycznego podglądu pierwszego linku WWW w wiadomości.
     * Pobierana asynchronicznie z cache; brak metadanych = brak karty.
     */
    void addLinkPreview(LinearLayout bubble, ConversationActivity.Msg m) {
        if (!Prefs.linkPreviewEnabled(a)) return;
        final String url = LinkMeta.firstWebUrl(m.text);
        if (url == null) return;
        final boolean small = Prefs.linkPreviewSize(a)
                == Prefs.LINK_PREVIEW_SMALL;
        final LinearLayout card = new LinearLayout(a);
        card.setOrientation(small ? LinearLayout.HORIZONTAL
                : LinearLayout.VERTICAL);
        card.setGravity(small ? Gravity.CENTER_VERTICAL : Gravity.NO_GRAVITY);
        card.setBackground(Ui.rounded(a, Ui.surfaceVariant(a), 16));
        card.setPadding(Util.dp(a, 8), Util.dp(a, 6),
                Util.dp(a, 8), Util.dp(a, 6));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Util.dp(a, 4);
        // Rezerwujemy miejsce od razu (stała wysokość), żeby pojawienie
        // się podglądu nie zmieniało wysokości rozmowy. Mała karta
        // (v0.18.0, domyślna) zajmuje ok. 56 dp zamiast 120 dp.
        card.setVisibility(View.INVISIBLE);
        lp.height = Util.dp(a, small ? 56 : 120);
        card.setContentDescription("Podgląd linku " + LinkMeta.domainOf(url)
                + ". Kliknij, aby otworzyć.");
        card.setOnClickListener(v -> openHref(url));
        card.setOnLongClickListener(v -> {
            showMessageMenu(m);
            return true;
        });
        bubble.addView(card, lp);
        LinkPreview.load(a, url, (meta, image) -> {
            // Bez sprawdzania isAttachedToWindow: w RecyclerView
            // dymek może chwilowo nie być przyczepiony (recykling),
            // a karta ma się wypełnić, zanim wróci na ekran.
            // Wypełnienie odłączonego widoku jest nieszkodliwe.
            if (meta == null) { card.setVisibility(View.GONE); return; }
            card.removeAllViews();
            if (small) {
                // Zwarta karta: miniaturka po lewej, tytuł w jednej
                // linii i domena — bez opisu, nie dominuje rozmowy.
                if (image != null) {
                    ImageView iv = new ImageView(a);
                    iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    iv.setImageBitmap(image);
                    int thumb = Util.dp(a, 44);
                    LinearLayout.LayoutParams ilp =
                            new LinearLayout.LayoutParams(thumb, thumb);
                    ilp.rightMargin = Util.dp(a, 8);
                    card.addView(iv, ilp);
                }
                LinearLayout texts = new LinearLayout(a);
                texts.setOrientation(LinearLayout.VERTICAL);
                TextView t = new TextView(a);
                t.setText(!meta.title.isEmpty() ? meta.title : meta.domain);
                t.setTextSize(14);
                t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                t.setTextColor(Ui.text(a));
                t.setMaxLines(1);
                t.setEllipsize(android.text.TextUtils.TruncateAt.END);
                texts.addView(t);
                TextView domain = new TextView(a);
                domain.setText("🔗 " + meta.domain);
                domain.setTextSize(12);
                domain.setTextColor(Ui.accentText(a));
                domain.setMaxLines(1);
                domain.setEllipsize(android.text.TextUtils.TruncateAt.END);
                texts.addView(domain);
                card.addView(texts, new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            } else {
                if (image != null) {
                    ImageView iv = new ImageView(a);
                    iv.setAdjustViewBounds(true);
                    iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    iv.setMaxHeight(Util.dp(a, 160));
                    iv.setImageBitmap(image);
                    card.addView(iv);
                }
                if (!meta.title.isEmpty()) {
                    TextView t = new TextView(a);
                    t.setText(meta.title);
                    t.setTextSize(Prefs.messageTextSize(a) - 1);
                    t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                    t.setTextColor(Ui.text(a));
                    t.setMaxLines(2);
                    t.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    t.setPadding(0, Util.dp(a, 4), 0, 0);
                    card.addView(t);
                }
                if (!meta.description.isEmpty()) {
                    TextView d = new TextView(a);
                    d.setText(meta.description);
                    d.setTextSize(Prefs.messageTextSize(a) - 2.5f);
                    d.setTextColor(Ui.muted(a));
                    d.setMaxLines(2);
                    d.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    card.addView(d);
                }
                TextView domain = new TextView(a);
                domain.setText("🔗 " + meta.domain);
                domain.setTextSize(12);
                domain.setTextColor(Ui.accentText(a));
                domain.setPadding(0, Util.dp(a, 3), 0, 0);
                card.addView(domain);
            }
            Ui.applyFont(a, card);
            card.setVisibility(View.VISIBLE);
            // Bez dosuwania: miejsce było zarezerwowane, wysokość stała.
        });
    }

    /** Menu długiego przytrzymania: kopiowanie linku/wiadomości i usuwanie. */
    void showMessageMenu(ConversationActivity.Msg m) {
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        // Ponowienie nieudanej wysyłki SMS (v0.30.0): tylko przy
        // potwierdzonym błędzie raportu, nie przy „wysyłanie”
        // (mogłoby jeszcze dojść) ani dla MMS (ma własną ścieżkę
        // ponawiania pobrania/jakości).
        if (m.outgoing && !m.isMms && m.id > 0
                && SmsSendLogic.isRetryableState(
                        DeliveryReceiver.getEffectiveState(a, m.id, m.date))) {
            labels.add(a.getString(R.string.action_resend));
            actions.add(() -> resendFailedSms(m));
        }
        for (LinkMeta.Found f : LinkMeta.findLinks(m.text)) {
            if (f.href.startsWith("http")) {
                final String href = f.href;
                labels.add("Kopiuj link (" + LinkMeta.domainOf(href) + ")");
                actions.add(() -> copyToClipboard("Link", href));
            }
        }
        if (!m.text.isEmpty()) {
            labels.add(a.getString(R.string.conv_copy_message));
            actions.add(() -> copyToClipboard("Wiadomość", m.text));
            labels.add(a.getString(R.string.conv_quote_reply));
            actions.add(() -> {
                String cur = a.input.getText().toString();
                a.input.setText(FeaturesLogic.quoteText(m.text) + cur);
                a.input.setSelection(a.input.getText().length());
                a.focusComposer();
            });
            labels.add(a.getString(R.string.conv_read_aloud));
            actions.add(() -> a.media.speakMessage(m.text));
        }
        labels.add(a.getString(R.string.conv_delete_message));
        actions.add(() -> confirmDeleteMessage(m));
        Ui.dialog(a)
                .setItems(labels.toArray(new String[0]),
                        (d, which) -> actions.get(which).run())
                .show();
    }

    /**
     * Wysyła ponownie nieudany SMS: nowa wysyłka tą samą treścią
     * (podpis zdjęty, bo sendSms dokleja go sam), a po przyjęciu
     * do wysyłki stary, nieudany wpis znika z rozmowy razem ze
     * swoim rekordem raportu — w historii zostaje jeden dymek
     * z uczciwym statusem nowej próby. Gdy sama wysyłka rzuci
     * wyjątek, stary wpis zostaje i można spróbować jeszcze raz.
     */
    private void resendFailedSms(ConversationActivity.Msg m) {
        String body = SmsSendLogic.stripSignature(m.text,
                Prefs.getString(a, Prefs.SIGNATURE, ""));
        try {
            Util.sendSms(a, a.address, body);
        } catch (Exception e) {
            Toast.makeText(a, a.getString(R.string.conv_resend_failed,
                    String.valueOf(e.getMessage())), Toast.LENGTH_LONG).show();
            return;
        }
        final long oldId = m.id;
        new Thread(() -> {
            try {
                a.getContentResolver().delete(
                        android.net.Uri.parse("content://sms/" + oldId),
                        null, null);
            } catch (Exception ignored) {}
            DeliveryReceiver.forget(a, oldId);
            a.runOnUiThread(a::loadMessages);
        }).start();
        Toast.makeText(a, R.string.conv_resending, Toast.LENGTH_SHORT).show();
    }

    private void copyToClipboard(String label, String text) {
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager)
                    a.getSystemService(a.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText(label, text));
            Toast.makeText(a, R.string.conv_copied, Toast.LENGTH_SHORT).show();
        } catch (Exception ignored) {}
    }

    private void confirmDeleteMessage(ConversationActivity.Msg m) {
        if (!Util.isDefaultSmsApp(a)) {
            Toast.makeText(a,
                    "Usuwanie wiadomości działa, gdy aplikacja jest domyślną aplikacją SMS.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        Runnable delete = () -> new Thread(() -> {
            // Najpierw pełna kopia do kosza — bez niej nie usuwamy.
            BackupFormat.TrashEntry entry = new BackupFormat.TrashEntry();
            entry.kind = "wiadomosc";
            entry.title = a.titleView != null ? a.titleView.getText().toString() : a.address;
            entry.address = a.address;
            MessageStore.captureMessage(a, m.isMms, m.id, entry.sms, entry.mms);
            String trashId = entry.total() > 0 ? Trash.save(a, entry) : null;
            if (entry.total() > 0 && trashId == null) {
                a.runOnUiThread(() -> Toast.makeText(a,
                        "Nie udało się zapisać kopii do kosza — wiadomość nie została usunięta.",
                        Toast.LENGTH_LONG).show());
                return;
            }
            try {
                Uri uri = m.isMms
                        ? Uri.parse("content://mms/" + m.id)
                        : Uri.parse("content://sms/" + m.id);
                a.getContentResolver().delete(uri, null, null);
            } catch (Exception ignored) {}
            a.runOnUiThread(() -> {
                a.loadMessages();
                if (trashId != null) {
                    Ui.showUndoBar(a, a.scrollFrame, "Usunięto wiadomość",
                            () -> undoTrash(trashId));
                } else {
                    Toast.makeText(a, "Wiadomość usunięta.", Toast.LENGTH_SHORT).show();
                }
            });
        }).start();
        if (Prefs.getBool(a, Prefs.CONFIRM_DELETE, true)) {
            int days = Prefs.trashDays(a);
            Ui.dialog(a)
                    .setTitle("Usunąć wiadomość?")
                    .setMessage("Wiadomość trafi do kosza"
                            + (days > 0 ? " na " + days + " dni" : "")
                            + ". Będziesz mógł cofnąć usunięcie od razu albo "
                            + "przywrócić ją później z kosza.")
                    .setPositiveButton("Usuń", (d, w) -> delete.run())
                    .setNegativeButton("Anuluj", null)
                    .show();
        } else {
            delete.run();
        }
    }


    /** Cofnięcie usunięcia z paska „Usunięto · Cofnij”. */
    private void undoTrash(String trashId) {
        new Thread(() -> {
            MessageStore.RestoreResult r = Trash.restore(a, trashId);
            a.runOnUiThread(() -> {
                Toast.makeText(a, r == null
                                ? "Nie udało się cofnąć usunięcia."
                                : "Przywrócono wiadomość.",
                        Toast.LENGTH_SHORT).show();
                a.loadMessages();
            });
        }).start();
    }
}
