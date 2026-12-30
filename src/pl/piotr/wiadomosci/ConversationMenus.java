package pl.piotr.wiadomosci;

import android.content.Intent;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import android.widget.HorizontalScrollView;

/**
 * Menu rozmowy i akcje z niego: szybkie szablony, kolor i tło rozmowy,
 * powiadomienie tej rozmowy, eksport
 * TXT/PDF oraz planowanie wysyłki. Trzyma pasek szablonów, kolor
 * rozmowy i flagę oczekującego eksportu.
 *
 * Wydzielone z ConversationActivity (refaktoryzacja bez zmiany
 * zachowania): metody przeniesione w całości, hostem jest ekran
 * rozmowy przekazany w konstruktorze jako {@code a}.
 */
final class ConversationMenus {

    private final ConversationActivity a;

    ConversationMenus(ConversationActivity activity) {
        this.a = activity;
    }

    HorizontalScrollView templatesScroll;
    LinearLayout templatesBar;
    int convColor = ThreadAppearanceLogic.COLOR_DEFAULT;
    boolean openExportPending = false;

    void showConversationMenu() {
        int scheduled = ScheduledMessages.count(a);
        int reminders = Reminders.count(a);
        String title = a.titleView == null ? "Rozmowa"
                : a.titleView.getText().toString();
        boolean showMarkRead = !Prefs.getBool(a, Prefs.MARK_READ, true)
                && a.unreadIncomingCount > 0;
        String[] baseItems = {
                "🕐 Zaplanuj wiadomość…",
                "Zaplanowane wiadomości" + (scheduled > 0 ? " (" + scheduled + ")" : ""),
                "🔔 Przypomnij o tej rozmowie…",
                "Przypomnienia" + (reminders > 0 ? " (" + reminders + ")" : ""),
                "🎨 Kolor rozmowy…",
                "🖼️ Tło rozmowy…",
                "👥 MMS grupowy…",
                "📄 Eksportuj rozmowę (TXT/PDF)…",
                "🔍 Szukaj w rozmowie",
                "🔔 Powiadomienie tej rozmowy…",
        };
        String[] items;
        if (showMarkRead) {
            items = new String[baseItems.length + 1];
            items[0] = "✓ Oznacz jako przeczytane (" + a.unreadIncomingCount + ")";
            System.arraycopy(baseItems, 0, items, 1, baseItems.length);
        } else {
            items = baseItems;
        }
        Ui.dialog(a)
                .setTitle(title)
                .setItems(items, (d, which) -> {
                    if (showMarkRead && which == 0) {
                        a.markReadManually();
                        return;
                    }
                    switch (showMarkRead ? which - 1 : which) {
                        case 0: scheduleCurrentMessage(); break;
                        case 1:
                            a.startActivity(new Intent(a, ScheduledActivity.class));
                            break;
                        case 2:
                            Reminders.showPicker(a, a.threadId, a.address, title, null);
                            break;
                        case 3:
                            a.startActivity(new Intent(a, ScheduledActivity.class));
                            break;
                        case 4:
                            ThreadAppearanceUi.showColorPicker(a, a.address, title,
                                    () -> applyConversationAppearance(true));
                            break;
                        case 5:
                            ThreadAppearanceUi.showBackgroundPicker(a, a.address, title,
                                    () -> applyConversationAppearance(false));
                            break;
                        case 6: a.showGroupMmsDialog(); break;
                        case 7: showExportMenu(); break;
                        case 8: a.search.openSearch(); break;
                        case 9: showPerThreadNotifPicker(); break;
                        default: break;
                    }
                })
                .show();
    }

    // ------------------------------------------------------------------
    // Szybkie szablony, wygląd rozmowy i eksport (v0.13.0)
    // ------------------------------------------------------------------

    /** Buduje pasek chipów szybkich szablonów nad polem pisania. */
    void buildTemplatesBar() {
        if (templatesBar == null || templatesScroll == null) return;
        templatesBar.removeAllViews();
        boolean show = Prefs.getBool(a, Prefs.QUICK_TEMPLATES_SHOW, true);
        java.util.List<String> templates = Prefs.quickTemplates(a);
        templatesScroll.setVisibility(show && !templates.isEmpty()
                ? View.VISIBLE : View.GONE);
        if (!show) return;
        // Chip zawija długi tekst na kilka linii (v0.15.0), zamiast
        // rozciągać się w jedną linię poza ekran: maksymalna szerokość
        // to 3/4 ekranu (min. 140 dp, maks. 260 dp), bez ucinania.
        int screenWidth = a.getResources().getDisplayMetrics().widthPixels;
        int chipMaxWidth = Math.max(Util.dp(a, 140),
                Math.min(Util.dp(a, 260), screenWidth * 3 / 4));
        for (String template : templates) {
            final String tpl = template;
            TextView chip = new TextView(a);
            chip.setText(tpl);
            chip.setTextSize(14.5f);
            chip.setTextColor(Ui.accentTextFor(a, convColor));
            chip.setGravity(Gravity.CENTER);
            chip.setSingleLine(false);
            chip.setMaxLines(Integer.MAX_VALUE);
            chip.setEllipsize(null);
            chip.setMaxWidth(chipMaxWidth);
            chip.setMinWidth(Util.dp(a, 48));
            chip.setMinHeight(Util.dp(a, 48));
            chip.setPadding(Util.dp(a, 12), Util.dp(a, 6),
                    Util.dp(a, 12), Util.dp(a, 6));
            chip.setBackground(Ui.ripple(a, Ui.surfaceVariant(a), 24));
            chip.setContentDescription("Wstaw szablon: " + tpl);
            chip.setClickable(true);
            chip.setFocusable(true);
            chip.setOnClickListener(v -> insertTemplate(tpl));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = Util.dp(a, 6);
            templatesBar.addView(chip, lp);
        }
        Ui.applyFont(a, templatesBar);
    }

    /** Wstawia szablon w miejscu kursora pola pisania. */
    private void insertTemplate(String template) {
        if (a.input == null) return;
        String existing = a.input.getText().toString();
        int cursor = a.input.getSelectionStart();
        if (cursor < 0) cursor = existing.length();
        Object[] result = QuickTemplates.insertAt(existing, template, cursor);
        a.input.setText((String) result[0]);
        int newCursor = Math.min((Integer) result[1], a.input.getText().length());
        a.input.setSelection(newCursor);
        a.input.requestFocus();
    }

    /**
     * Stosuje kolor i tło bieżącej rozmowy: pasek górny, dymki
     * wychodzące (przy rerender), przycisk wysyłki, akcenty i tło
     * (wzór per rozmowa wygrywa z globalnym zdjęciem/wzorem).
     */
    void applyConversationAppearance(boolean rerender) {
        ThreadAppearanceLogic.Appearance appearance =
                ThreadAppearance.forAddress(a, a.address);
        convColor = appearance.color;
        int topBar = Ui.topBarFor(a, convColor);
        int onTopBar = Ui.accentTextFor(a, convColor);
        if (a.headerView != null) a.headerView.setBackgroundColor(topBar);
        if (a.tabsScroll != null) a.tabsScroll.setBackgroundColor(topBar);
        if (a.backView != null) a.backView.setTextColor(onTopBar);
        if (a.searchIconView != null) a.searchIconView.setTextColor(onTopBar);
        if (a.menuIconView != null) a.menuIconView.setTextColor(onTopBar);
        if (a.titleView != null) a.titleView.setTextColor(onTopBar);
        if (a.subView != null) a.subView.setTextColor(onTopBar);
        if (a.sendButton != null) {
            int accent = Ui.accentFor(a, convColor);
            a.sendButton.setBackground(Ui.ripple(a, accent, 25));
            a.sendButton.setTextColor(Palette.onAccent(accent));
        }
        if (a.scrollDownButton != null) {
            a.scrollDownButton.setBackground(Ui.ripple(a, topBar, 24));
            a.scrollDownButton.setTextColor(onTopBar);
        }
        if (a.newMessagesButton != null) {
            a.newMessagesButton.setBackground(Ui.ripple(a, topBar, 24));
            a.newMessagesButton.setTextColor(onTopBar);
        }
        if (a.chatBgView != null) {
            int globalPattern = Prefs.getInt(a, Prefs.CHAT_BG_PATTERN,
                    ThreadAppearanceLogic.BG_NONE);
            ThreadAppearanceLogic.Resolution resolution =
                    ThreadAppearanceLogic.resolve(appearance, globalPattern,
                            ChatBackground.hasPhoto(a),
                            ChatBackground.hasThreadPhoto(a, a.address));
            int pattern = resolution.pattern;
            boolean usePhoto = resolution.source
                    != ThreadAppearanceLogic.SOURCE_PATTERN;
            int dim = Prefs.getInt(a, Prefs.CHAT_BG_DIM, 55);
            if (usePhoto) {
                android.graphics.Bitmap bmp = resolution.source
                        == ThreadAppearanceLogic.SOURCE_THREAD_PHOTO
                        ? ChatBackground.threadPhotoBitmap(a, a.address)
                        : ChatBackground.photoBitmap(a);
                if (bmp != null) {
                    a.chatBgView.configure(pattern, Ui.chatBg(a),
                            Ui.accentFor(a, convColor), bmp, dim);
                } else {
                    // Dekodowanie zdjęcia w tle, potem odświeżenie tła.
                    a.chatBgView.configure(pattern, Ui.chatBg(a),
                            Ui.accentFor(a, convColor), null, dim);
                    final String addr = a.address;
                    new Thread(() -> {
                        if (resolution.source
                                == ThreadAppearanceLogic.SOURCE_THREAD_PHOTO) {
                            ChatBackground.threadPhotoBitmap(a, addr);
                        } else {
                            ChatBackground.photoBitmap(a);
                        }
                        a.runOnUiThread(() -> {
                            if (addr.equals(a.address)) {
                                applyConversationAppearance(false);
                            }
                        });
                    }).start();
                }
            } else {
                a.chatBgView.configure(pattern, Ui.chatBg(a),
                        Ui.accentFor(a, convColor), null, dim);
            }
        }
        buildTemplatesBar();
        if (rerender && !a.currentMsgs.isEmpty()) {
            a.lastRenderSignature = "";
            a.render(a.currentMsgs, a.threadId);
        }
    }

    /** Tryb powiadomienia tylko dla tej rozmowy (kanał per rozmowa). */
    private void showPerThreadNotifPicker() {
        int current = PerThreadNotif.modeFor(a, a.address);
        Ui.dialog(a)
                .setTitle("Powiadomienie tej rozmowy")
                .setSingleChoiceItems(PerThreadNotif.MODE_NAMES, current,
                        (d, which) -> {
                            PerThreadNotif.setMode(a, a.address, which);
                            d.dismiss();
                            Toast.makeText(a, which
                                    == PerThreadNotif.MODE_DEFAULT
                                    ? "Rozmowa wróciła do ustawień ogólnych."
                                    : "Ustawiono powiadomienie tej rozmowy: "
                                            + PerThreadNotif.MODE_NAMES[which],
                                    Toast.LENGTH_LONG).show();
                        })
                .setNegativeButton("Anuluj", null)
                .show();
    }

    /** Menu eksportu rozmowy: TXT albo PDF, miejsce wybiera użytkownik. */
    void showExportMenu() {
        if (a.threadId <= 0) {
            Toast.makeText(a,
                    "Ta rozmowa nie ma jeszcze wiadomości do eksportu.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        Ui.dialog(a)
                .setTitle("Eksportuj rozmowę")
                .setMessage("Plik z datami i kierunkami wiadomości "
                        + "(Ja / Rozmówca); w PDF zdjęcia MMS są osadzane, "
                        + "pozostałe załączniki opisane tekstowo. "
                        + "Wybierzesz miejsce zapisu. Plik zawiera "
                        + "treść rozmowy — przechowuj go bezpiecznie.")
                .setItems(new String[]{"Plik tekstowy (TXT)", "Dokument PDF"},
                        (d, which) -> startExport(which == 1))
                .setNegativeButton("Anuluj", null)
                .show();
    }

    private void startExport(boolean pdf) {
        String title = a.titleView == null ? a.address
                : a.titleView.getText().toString();
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(pdf ? "application/pdf" : "text/plain");
        i.putExtra(Intent.EXTRA_TITLE, ConversationExport.fileName(
                title, pdf ? "pdf" : "txt", System.currentTimeMillis()));
        try {
            a.startActivityForResult(i, pdf ? a.REQ_EXPORT_PDF : a.REQ_EXPORT_TXT);
        } catch (Exception e) {
            Toast.makeText(a, "Nie udało się otworzyć wyboru miejsca zapisu.",
                    Toast.LENGTH_LONG).show();
        }
    }

    /** Zapisuje eksport do wybranego pliku w tle. */
    void exportConversationTo(final Uri uri, final boolean pdf) {
        final long tid = a.threadId;
        final String addr = a.address;
        final String title = a.titleView == null ? addr
                : a.titleView.getText().toString();
        Toast.makeText(a, "Eksportowanie rozmowy…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            String message;
            try {
                java.util.List<ConversationExport.Entry> entries =
                        ExportConversation.loadEntries(a, tid);
                try (java.io.OutputStream out =
                             a.getContentResolver().openOutputStream(uri, "wt")) {
                    if (out == null) throw new Exception("brak strumienia zapisu");
                    if (pdf) {
                        ExportConversation.writePdf(a, out, title, addr, entries,
                                System.currentTimeMillis());
                    } else {
                        ExportConversation.writeTxt(out, title, addr, entries,
                                System.currentTimeMillis());
                    }
                }
                message = "Wyeksportowano rozmowę (" + entries.size()
                        + " wiadomości) do pliku " + (pdf ? "PDF." : "TXT.");
            } catch (Exception e) {
                message = "Nie udało się wyeksportować rozmowy: "
                        + e.getMessage();
            }
            final String msg = message;
            a.runOnUiThread(() -> Toast.makeText(a, msg,
                    Toast.LENGTH_LONG).show());
        }).start();
    }

    /** Menu długiego przytrzymania przycisku wysyłki. */
    void showScheduleMenu() {
        String[] items = {
                "Wyślij teraz",
                "🕐 Zaplanuj wysyłkę…",
                "Zaplanowane wiadomości",
        };
        Ui.dialog(a)
                .setTitle("Wysyłka wiadomości")
                .setItems(items, (d, which) -> {
                    if (which == 0) a.sendCurrent();
                    else if (which == 1) scheduleCurrentMessage();
                    else a.startActivity(new Intent(a, ScheduledActivity.class));
                })
                .show();
    }

    /**
     * Planuje bieżącą treść pola pisania jako SMS na wybraną datę i godzinę.
     * MMS z załącznikiem nie jest planowany (komunikat z opcją wysyłki teraz).
     */
    private void scheduleCurrentMessage() {
        final String body = a.input.getText().toString().trim();
        if (a.address.isEmpty()) {
            Toast.makeText(a, "Brak numeru odbiorcy.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (a.attachments.pendingImage != null || a.attachments.pendingVideo != null) {
            Ui.dialog(a)
                    .setTitle("Zaplanować można tylko SMS")
                    .setMessage("Wiadomości MMS ze zdjęciem lub wideo nie da się "
                            + "zaplanować. Możesz wysłać załącznik teraz, albo "
                            + "usunąć go i zaplanować sam tekst jako SMS.")
                    .setPositiveButton("Wyślij teraz", (d, w) -> a.sendCurrent())
                    .setNegativeButton("Anuluj", null)
                    .show();
            return;
        }
        if (body.isEmpty()) {
            Toast.makeText(a,
                    "Wpisz treść wiadomości, a potem zaplanuj jej wysyłkę.",
                    Toast.LENGTH_LONG).show();
            a.input.requestFocus();
            return;
        }
        final String addr = a.address;
        final String title = a.titleView == null ? addr
                : a.titleView.getText().toString();
        ScheduledActivity.pickDateTime(a, 0, when -> {
            String error = ScheduledLogic.validate(
                    addr, body, when, System.currentTimeMillis());
            if (error != null) {
                Toast.makeText(a, error, Toast.LENGTH_LONG).show();
                return;
            }
            ScheduledMessages.add(a, addr, title, body, when);
            a.input.setText("");
            Toast.makeText(a,
                    "Zaplanowano wysyłkę na " + Util.formatDateTime(when)
                            + ". Listę znajdziesz w ⋮ → Zaplanowane wiadomości.",
                    Toast.LENGTH_LONG).show();
        });
    }
}
