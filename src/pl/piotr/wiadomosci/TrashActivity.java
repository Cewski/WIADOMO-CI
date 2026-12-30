package pl.piotr.wiadomosci;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/**
 * Ekran Kosza: usunięte rozmowy i wiadomości czekające na przywrócenie.
 * Respektuje blokadę aplikacji i ustawienie podglądu treści.
 */
public class TrashActivity extends Activity {

    private LinearLayout listBox;
    private TextView infoView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (AppLock.gate(this, this::buildUi)) return;
        buildUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (listBox != null) loadEntries();
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.bg(this));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(Ui.topBar(this));
        header.setPadding(Util.dp(this, 6), Util.dp(this, 14),
                Util.dp(this, 14), Util.dp(this, 14));
        TextView back = new TextView(this);
        back.setText("←");
        back.setTextSize(22);
        back.setTextColor(Ui.onTopBar(this));
        back.setGravity(Gravity.CENTER);
        back.setMinWidth(Util.dp(this, 48));
        back.setMinHeight(Util.dp(this, 48));
        back.setContentDescription("Wróć");
        back.setOnClickListener(v -> finish());
        header.addView(back);
        TextView title = new TextView(this);
        title.setText(R.string.title_trash);
        title.setTextSize(20);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(Ui.onTopBar(this));
        header.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView emptyBtn = new TextView(this);
        emptyBtn.setText("Opróżnij");
        emptyBtn.setTextSize(14);
        emptyBtn.setTypeface(Typeface.DEFAULT_BOLD);
        emptyBtn.setTextColor(Ui.onTopBar(this));
        emptyBtn.setGravity(Gravity.CENTER);
        emptyBtn.setMinHeight(Util.dp(this, 48));
        emptyBtn.setPadding(Util.dp(this, 12), 0, Util.dp(this, 4), 0);
        emptyBtn.setContentDescription("Opróżnij kosz");
        emptyBtn.setOnClickListener(v -> confirmEmpty());
        header.addView(emptyBtn);
        root.addView(header);

        infoView = new TextView(this);
        infoView.setTextSize(13);
        infoView.setTextColor(Ui.muted(this));
        infoView.setPadding(Util.dp(this, 16), Util.dp(this, 12),
                Util.dp(this, 16), Util.dp(this, 4));
        root.addView(infoView);

        ScrollView scroll = new ScrollView(this);
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        listBox.setPadding(Util.dp(this, 16), Util.dp(this, 8),
                Util.dp(this, 16), Util.dp(this, 28));
        scroll.addView(listBox);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        Ui.applySystemBars(this);
        Ui.applyWindowInsets(root, header, listBox);
        Ui.applyFont(this, root);
        loadEntries();
    }

    private String retentionText() {
        int days = Prefs.trashDays(this);
        if (days <= 0) {
            return "Usunięte rozmowy i wiadomości czekają tu bezterminowo, "
                    + "aż je przywrócisz albo usuniesz na stałe. Okres zmienisz "
                    + "w Ustawieniach → Dane i kopia zapasowa.";
        }
        return "Usunięte rozmowy i wiadomości czekają tu " + days + " dni, "
                + "potem kasują się same. Okres zmienisz w Ustawieniach "
                + "→ Dane i kopia zapasowa.";
    }

    private void loadEntries() {
        infoView.setText(retentionText());
        listBox.removeAllViews();
        List<BackupFormat.TrashEntry> entries = Trash.list(this);
        if (entries.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("Kosz jest pusty. 🎉");
            empty.setTextSize(16);
            empty.setTextColor(Ui.muted(this));
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, Util.dp(this, 40), 0, 0);
            listBox.addView(empty);
            Ui.applyFont(this, listBox);
            return;
        }
        boolean hidePreview = Prefs.listPreviewHidden(this);
        for (BackupFormat.TrashEntry e : entries) {
            listBox.addView(entryCard(e, hidePreview));
        }
        Ui.applyFont(this, listBox);
    }

    private View entryCard(BackupFormat.TrashEntry e, boolean hidePreview) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.rounded(this, Ui.surface(this), 20));
            card.setElevation(Util.dp(this, 1));
        card.setPadding(Util.dp(this, 14), Util.dp(this, 11),
                Util.dp(this, 14), Util.dp(this, 11));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Util.dp(this, 8);
        card.setLayoutParams(lp);

        TextView title = new TextView(this);
        String who = e.title == null || e.title.isEmpty() ? e.address : e.title;
        title.setText(("rozmowa".equals(e.kind) ? "💬 Rozmowa: " : "✉️ Wiadomość: ")
                + who);
        title.setTextSize(15.5f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(Ui.text(this));
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(title);

        TextView meta = new TextView(this);
        meta.setText(e.total() + (e.total() == 1 ? " wiadomość" : " wiadomości")
                + " · usunięto " + Util.formatDateTime(e.deletedAt));
        meta.setTextSize(12.5f);
        meta.setTextColor(Ui.muted(this));
        meta.setPadding(0, Util.dp(this, 2), 0, 0);
        card.addView(meta);

        TextView preview = new TextView(this);
        preview.setText(hidePreview ? "🔒 Wiadomość ukryta" : e.preview());
        preview.setTextSize(14);
        preview.setTextColor(Ui.muted(this));
        preview.setMaxLines(2);
        preview.setEllipsize(TextUtils.TruncateAt.END);
        preview.setPadding(0, Util.dp(this, 4), 0, 0);
        card.addView(preview);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.END);
        buttons.setPadding(0, Util.dp(this, 6), 0, 0);
        TextView deleteBtn = smallButton("Usuń na stałe", false);
        deleteBtn.setOnClickListener(v -> confirmDeleteForever(e));
        buttons.addView(deleteBtn);
        TextView restoreBtn = smallButton("Przywróć", true);
        restoreBtn.setOnClickListener(v -> restoreEntry(e));
        buttons.addView(restoreBtn);
        card.addView(buttons);
        return card;
    }

    private TextView smallButton(String text, boolean primary) {
        TextView b = new TextView(this);
        b.setText(text);
        b.setTextSize(14);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(Util.dp(this, 48));
        b.setPadding(Util.dp(this, 16), Util.dp(this, 8),
                Util.dp(this, 16), Util.dp(this, 8));
        if (primary) {
            b.setTextColor(Ui.onAccent(this));
            b.setBackground(Ui.ripple(this, Ui.accent(this), 22));
        } else {
            b.setTextColor(Ui.accentText(this));
            b.setBackground(Ui.ripple(this, Ui.surfaceVariant(this), 22));
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Util.dp(this, 8);
        b.setLayoutParams(lp);
        return b;
    }

    private void restoreEntry(BackupFormat.TrashEntry e) {
        if (!Util.isDefaultSmsApp(this)) {
            Toast.makeText(this,
                    "Przywracanie działa, gdy aplikacja jest domyślną aplikacją SMS.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        new Thread(() -> {
            MessageStore.RestoreResult r = Trash.restore(this, e.id);
            runOnUiThread(() -> {
                if (r == null) {
                    Toast.makeText(this, "Nie udało się przywrócić.",
                            Toast.LENGTH_LONG).show();
                } else {
                    Toast.makeText(this,
                            "Przywrócono " + r.imported + " wiadomości"
                                    + (r.skipped > 0
                                            ? ", pominięto " + r.skipped
                                                    + " (już były w telefonie)"
                                            : "") + ".",
                            Toast.LENGTH_LONG).show();
                }
                loadEntries();
            });
        }).start();
    }

    private void confirmDeleteForever(BackupFormat.TrashEntry e) {
        Ui.dialog(this)
                .setTitle("Usunąć na stałe?")
                .setMessage("Tego wpisu z kosza nie będzie już można przywrócić.")
                .setPositiveButton("Usuń na stałe", (d, w) -> {
                    Trash.deleteForever(this, e.id);
                    loadEntries();
                })
                .setNegativeButton("Anuluj", null)
                .show();
    }

    private void confirmEmpty() {
        if (Trash.count(this) == 0) {
            Toast.makeText(this, "Kosz jest już pusty.", Toast.LENGTH_SHORT).show();
            return;
        }
        Ui.dialog(this)
                .setTitle("Opróżnić kosz?")
                .setMessage("Wszystkie wpisy z kosza zostaną usunięte na stałe "
                        + "i nie będzie można ich przywrócić.")
                .setPositiveButton("Opróżnij", (d, w) -> {
                    int n = Trash.empty(this);
                    Toast.makeText(this, "Usunięto z kosza: " + n + ".",
                            Toast.LENGTH_SHORT).show();
                    loadEntries();
                })
                .setNegativeButton("Anuluj", null)
                .show();
    }
}
