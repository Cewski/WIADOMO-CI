package pl.piotr.wiadomosci;

import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Chipy widoków listy (Rozmowy/Zarchiwizowane/Zablokowane/Spam)
 * oraz powiązane akcje (notatka do siebie, pusty stan).
 *
 * Wydzielone z MainActivity bez zmiany zachowania: stan i cykl życia
 * trzyma aktywność (host), ta klasa tylko buduje/obsługuje swoją część.
 */
final class MainListFilters {

    private final MainActivity host;

    MainListFilters(MainActivity host) {
        this.host = host;
    }

    int countInView(int view) {
        int n = 0;
        for (MainActivity.ThreadItem t : host.allThreads) {
            if (ThreadStateLogic.visibleIn(t.stateMask, view)) n++;
        }
        return n;
    }

    /** Notatka do siebie: rozmowa z własnym numerem jako schowek. */
    void openNoteToSelf() {
        String own = Prefs.getString(host, Prefs.OWN_NUMBER, "").trim();
        if (!own.isEmpty()) {
            long tid = -1;
            try {
                tid = android.provider.Telephony.Threads
                        .getOrCreateThreadId(host, own);
            } catch (Exception ignored) {}
            host.mainDetail.openThread(tid, own, "Notatka do siebie", -1, false, "");
            return;
        }
        EditText input = new EditText(host);
        input.setHint("Twój numer telefonu");
        input.setInputType(android.text.InputType.TYPE_CLASS_PHONE);
        input.setTextSize(16);
        input.setMinHeight(Util.dp(host, 52));
        input.setTextColor(Ui.text(host));
        input.setHintTextColor(Ui.muted(host));
        input.setBackground(Ui.fieldBg(host));
        input.setPadding(Util.dp(host, 16), Util.dp(host, 12),
                Util.dp(host, 16), Util.dp(host, 12));
        LinearLayout inputBox = new LinearLayout(host);
        inputBox.setOrientation(LinearLayout.VERTICAL);
        inputBox.setPadding(Util.dp(host, 20), Util.dp(host, 8),
                Util.dp(host, 20), 0);
        inputBox.addView(input);
        Ui.dialog(host)
                .setTitle("Notatka do siebie")
                .setMessage("Podaj swój numer — otworzymy rozmowę z samym "
                        + "sobą jako schowek na notatki, linki i kody. "
                        + "Wiadomości wysłane do siebie wrócą jako SMS "
                        + "(mogą kosztować wg taryfy operatora).")
                .setView(inputBox)
                .setPositiveButton("Zapisz i otwórz", (d, w) -> {
                    String number = input.getText().toString().trim();
                    if (!FeaturesLogic.isPlainNumber(number)) {
                        Toast.makeText(host, "Podaj poprawny numer telefonu.",
                                Toast.LENGTH_LONG).show();
                        return;
                    }
                    Prefs.putString(host, Prefs.OWN_NUMBER, number);
                    openNoteToSelf();
                })
                .setNegativeButton("Anuluj", null)
                .show();
    }

    /** Chipy widoków listy (Material): Rozmowy / Zarchiwizowane / Zablokowane. */
    void renderViewChips() {
        if (host.viewChips == null) return;
        host.viewChips.removeAllViews();
        int archived = countInView(ThreadStateLogic.VIEW_ARCHIVED);
        int blocked = countInView(ThreadStateLogic.VIEW_BLOCKED);
        int spam = countInView(ThreadStateLogic.VIEW_SPAM);
        addViewChip("Rozmowy", ThreadStateLogic.VIEW_MAIN);
        if (archived > 0 || host.viewMode == ThreadStateLogic.VIEW_ARCHIVED) {
            addViewChip("Zarchiwizowane (" + archived + ")",
                    ThreadStateLogic.VIEW_ARCHIVED);
        }
        if (blocked > 0 || host.viewMode == ThreadStateLogic.VIEW_BLOCKED) {
            addViewChip("Zablokowane (" + blocked + ")",
                    ThreadStateLogic.VIEW_BLOCKED);
        }
        if (spam > 0 || host.viewMode == ThreadStateLogic.VIEW_SPAM) {
            addViewChip("Spam (" + spam + ")", ThreadStateLogic.VIEW_SPAM);
        }
        if (host.viewMode == ThreadStateLogic.VIEW_SPAM && spam > 0) {
            TextView emptySpam = new TextView(host);
            emptySpam.setText("Opróżnij Spam");
            emptySpam.setTextSize(14);
            emptySpam.setTypeface(Typeface.DEFAULT_BOLD);
            emptySpam.setTextColor(Ui.dangerText(host));
            emptySpam.setGravity(Gravity.CENTER);
            emptySpam.setMinHeight(Util.dp(host, 48));
            emptySpam.setPadding(Util.dp(host, 14), Util.dp(host, 8),
                    Util.dp(host, 14), Util.dp(host, 8));
            emptySpam.setFocusable(true);
            emptySpam.setBackground(Ui.cardRipple(host, Ui.surfaceVariant(host), 24));
            emptySpam.setContentDescription("Opróżnij Spam: usuń wszystkie "
                    + "rozmowy ze Spam do kosza");
            emptySpam.setOnClickListener(v -> host.mainActions.confirmEmptySpam());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = Util.dp(host, 8);
            host.viewChips.addView(emptySpam, lp);
        }
        if (host.titleView != null) {
            host.titleView.setText(host.viewMode == ThreadStateLogic.VIEW_ARCHIVED
                    ? "Zarchiwizowane"
                    : host.viewMode == ThreadStateLogic.VIEW_BLOCKED
                            ? "Zablokowane"
                            : host.viewMode == ThreadStateLogic.VIEW_SPAM
                                    ? "Spam" : "Wiadomości");
        }
        Ui.applyFont(host, host.viewChips);
    }

    void addViewChip(String label, final int view) {
        boolean active = host.viewMode == view;
        TextView chip = new TextView(host);
        chip.setText(label);
        chip.setTextSize(14);
        chip.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        chip.setTextColor(active ? Ui.onPrimaryContainer(host) : Ui.muted(host));
        chip.setGravity(Gravity.CENTER);
        chip.setMinHeight(Util.dp(host, 48));
        chip.setFocusable(true);
        chip.setPadding(Util.dp(host, 14), Util.dp(host, 8),
                Util.dp(host, 14), Util.dp(host, 8));
        chip.setBackground(Ui.cardRipple(host,
                active ? Ui.primaryContainer(host) : Ui.surfaceVariant(host), 24));
        chip.setContentDescription(label + (active ? ", wybrany widok" : ""));
        chip.setOnClickListener(v -> {
            host.viewMode = view;
            host.mainSearch.applyFilter();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = Util.dp(host, 8);
        host.viewChips.addView(chip, lp);
    }

    void updateEmptyView() {
        if (host.emptyView == null) return;
        if (!host.shownThreads.isEmpty() || !host.query.isEmpty()) {
            host.emptyView.setVisibility(View.GONE);
            if (host.threadList != null && host.queryRaw.isEmpty()) {
                host.threadList.setVisibility(View.VISIBLE);
            }
            return;
        }
        host.emptyView.setText(host.viewMode == ThreadStateLogic.VIEW_ARCHIVED
                ? "Brak zarchiwizowanych rozmów.\nArchiwizujesz długim przytrzymaniem rozmowy."
                : host.viewMode == ThreadStateLogic.VIEW_BLOCKED
                        ? "Brak zablokowanych rozmów.\nBlokujesz długim przytrzymaniem rozmowy."
                        : host.viewMode == ThreadStateLogic.VIEW_SPAM
                                ? "Brak rozmów w Spam.\nFiltr spamu włączysz "
                                        + "w Ustawieniach → Prywatność."
                                : "Brak rozmów.\nNową wiadomość napiszesz "
                                        + "przyciskiem ✎ w prawym dolnym rogu.");
        host.emptyView.setVisibility(View.VISIBLE);
        if (host.threadList != null) {
            host.threadList.setVisibility(View.GONE);
        }
    }

    /** Margines boczny listy na dużych ekranach (maks. szerokość treści). */
    int listSidePadding() {
        int widthDp = host.getResources().getConfiguration().screenWidthDp;
        return Util.dp(host, ScalingLogic.contentSidePaddingDp(widthDp, 6));
    }
}
