package pl.piotr.wiadomosci;

import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import android.view.inputmethod.InputMethodManager;

/**
 * Wyszukiwarka w rozmowie: pasek szukania, trafienia, nawigacja
 * poprzedni/następny i skok do trafienia w paginowanej liście.
 * Trzyma widoki paska i stan zapytania/trafień.
 *
 * Wydzielone z ConversationActivity (refaktoryzacja bez zmiany
 * zachowania): metody przeniesione w całości, hostem jest ekran
 * rozmowy przekazany w konstruktorze jako {@code a}.
 */
final class ConversationSearch {

    private final ConversationActivity a;

    ConversationSearch(ConversationActivity activity) {
        this.a = activity;
    }

    // Wyszukiwarka w rozmowie
    LinearLayout searchBar;
    EditText searchInput;
    TextView searchCounter;
    TextView searchPrev;
    TextView searchNext;
    boolean searchOpen = false;
    String searchQuery = "";
    List<ThreadSearch.Hit> searchHits = new ArrayList<>();
    int activeHit = -1;
    // Kotwica widoku sprzed wyszukiwania: {pozycja wiersza, offset}.
    private int[] anchorBeforeSearch = null;
    boolean searchJumpPending = false;
    // Cache trafień: render() przelicza je przy każdym odświeżeniu,
    // a przy tej samej liście i zapytaniu wynik jest ten sam.
    private List<ConversationActivity.Msg> cachedMsgs;
    private String cachedQuery;
    final Handler searchHandler = new Handler(Looper.getMainLooper());
    final Runnable searchRunnable = this::applySearchQuery;

    TextView searchBarButton(String label, String desc,
                                     View.OnClickListener click) {
        TextView b = new TextView(a);
        b.setText(label);
        b.setTextSize(18);
        b.setTextColor(Ui.accentText(a));
        b.setGravity(Gravity.CENTER);
        b.setMinWidth(Util.dp(a, 48));
        b.setMinHeight(Util.dp(a, 48));
        b.setContentDescription(desc);
        b.setOnClickListener(click);
        return b;
    }

    void openSearch() {
        if (searchBar == null) return;
        if (!searchOpen) {
            searchOpen = true;
            a.focusHighlight = false;
            anchorBeforeSearch = a.captureAnchor();
            a.windowBeforeSearch = new int[]{a.windowStart, a.windowEnd};
            searchBar.setVisibility(View.VISIBLE);
        }
        searchInput.requestFocus();
        searchInput.setSelection(searchInput.getText().length());
        InputMethodManager imm = (InputMethodManager)
                a.getSystemService(a.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.showSoftInput(searchInput, InputMethodManager.SHOW_IMPLICIT);
        }
        updateSearchCounter();
    }

    /**
     * Zamyka wyszukiwarkę. restorePosition=true wraca do pozycji sprzed
     * wyszukiwania; false (przełączenie karty) tylko czyści stan.
     */
    void closeSearch(boolean restorePosition) {
        searchHandler.removeCallbacks(searchRunnable);
        boolean wasOpen = searchOpen;
        searchOpen = false;
        searchQuery = "";
        searchHits = new ArrayList<>();
        activeHit = -1;
        searchJumpPending = false;
        if (searchBar != null) searchBar.setVisibility(View.GONE);
        if (searchInput != null && searchInput.getText().length() > 0) {
            // Bez wywoływania wyszukiwania przy czyszczeniu pola.
            searchInput.setText("");
        }
        if (!wasOpen) return;
        InputMethodManager imm = (InputMethodManager)
                a.getSystemService(a.INPUT_METHOD_SERVICE);
        if (imm != null && searchInput != null) {
            imm.hideSoftInputFromWindow(searchInput.getWindowToken(), 0);
        }
        if (restorePosition) {
            if (a.windowBeforeSearch != null) {
                a.windowStart = a.windowBeforeSearch[0];
                a.windowEnd = a.windowBeforeSearch[1];
                a.windowBeforeSearch = null;
            }
            a.render(a.currentMsgs, a.threadId);
            a.scroll.post(() -> {
                if (anchorBeforeSearch != null) {
                    a.restoreAnchor(anchorBeforeSearch[0],
                            anchorBeforeSearch[1]);
                }
                a.stickToBottom = a.isExactlyAtBottom();
                a.updateScrollDownButton();
                a.updateNewMessagesButton();
            });
        }
    }

    /** Po zmianie zapytania (debounce): trafienia, aktywne i skok do niego. */
    private void applySearchQuery() {
        if (!searchOpen || searchInput == null) return;
        searchQuery = searchInput.getText().toString();
        recomputeHits(true);
        updateSearchCounter();
        if (activeHit >= 0 && activeHit < searchHits.size()) {
            // Trafienie może być w niezaładowanej partii historii —
            // okno przesuwa się tak, aby je objąć.
            int[] window = Pagination.ensureVisible(a.windowStart, a.windowEnd,
                    a.currentMsgs.size(), searchHits.get(activeHit).msgIndex);
            a.windowStart = window[0];
            a.windowEnd = window[1];
            searchJumpPending = true;
        }
        a.render(a.currentMsgs, a.threadId);
    }

    /**
     * Przelicza trafienia dla bieżącego zapytania. pickNearest=true wybiera
     * trafienie najbliższe bieżącej pozycji widoku; inaczej zachowuje
     * aktywny indeks w granicach listy (odświeżenie rozmowy).
     */
    void recomputeHits(boolean pickNearest) {
        if (cachedMsgs != a.currentMsgs
                || !searchQuery.equals(cachedQuery)) {
            List<String> texts = new ArrayList<>(a.currentMsgs.size());
            for (ConversationActivity.Msg m : a.currentMsgs) texts.add(m.text);
            searchHits = ThreadSearch.findAll(texts, searchQuery);
            cachedMsgs = a.currentMsgs;
            cachedQuery = searchQuery;
        }
        if (searchHits.isEmpty()) {
            activeHit = -1;
            return;
        }
        if (pickNearest) {
            // Pierwsze trafienie przy lub pod pierwszą widoczną
            // wiadomością; gdy wszystkie nad widokiem — pierwsze.
            int firstVisible = a.firstVisibleMsgIndex();
            int chosen = 0;
            for (int i = 0; i < searchHits.size(); i++) {
                if (searchHits.get(i).msgIndex >= firstVisible) {
                    chosen = i;
                    break;
                }
            }
            activeHit = chosen;
        } else if (activeHit >= searchHits.size()) {
            activeHit = searchHits.size() - 1;
        } else if (activeHit < 0) {
            activeHit = 0;
        }
    }

    private void updateSearchCounter() {
        if (searchCounter == null) return;
        boolean hasQuery = !searchQuery.trim().isEmpty();
        searchCounter.setText(ThreadSearch.counterLabel(
                activeHit, searchHits.size(), hasQuery));
        searchCounter.setContentDescription(hasQuery
                ? (searchHits.isEmpty() ? "Brak wyników wyszukiwania"
                        : "Wynik " + (activeHit + 1) + " z " + searchHits.size())
                : "");
        float alpha = searchHits.isEmpty() ? 0.35f : 1f;
        if (searchPrev != null) searchPrev.setAlpha(alpha);
        if (searchNext != null) searchNext.setAlpha(alpha);
    }

    /** Poprzedni/następny wynik, cyklicznie, ze skokiem do trafienia. */
    void moveHit(int direction) {
        if (!searchOpen) return;
        // Zapytanie mogło zmienić się przed upływem debounce.
        String q = searchInput == null ? "" : searchInput.getText().toString();
        if (!q.equals(searchQuery)) {
            searchHandler.removeCallbacks(searchRunnable);
            searchQuery = q;
            recomputeHits(true);
        }
        if (searchHits.isEmpty()) {
            updateSearchCounter();
            return;
        }
        activeHit = direction >= 0
                ? ThreadSearch.nextIndex(activeHit, searchHits.size())
                : ThreadSearch.prevIndex(activeHit, searchHits.size());
        updateSearchCounter();
        if (activeHit >= 0 && activeHit < searchHits.size()) {
            int[] window = Pagination.ensureVisible(a.windowStart, a.windowEnd,
                    a.currentMsgs.size(), searchHits.get(activeHit).msgIndex);
            a.windowStart = window[0];
            a.windowEnd = window[1];
        }
        searchJumpPending = true;
        a.render(a.currentMsgs, a.threadId);
    }
}
