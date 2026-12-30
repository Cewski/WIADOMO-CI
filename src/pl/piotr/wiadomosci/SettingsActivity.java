package pl.piotr.wiadomosci;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/** Rozbudowany ekran Ustawień — wszystkie opcje zapisywane w SharedPreferences i stosowane od razu. */
public class SettingsActivity extends Activity {

    // Moduły wydzielone z aktywności (ten sam pakiet, bez zmiany zachowania).
    final SettingsSections settingsSections = new SettingsSections(this);
    final SettingsAppearance settingsAppearance = new SettingsAppearance(this);
    final SettingsRows settingsRows = new SettingsRows(this);
    final SettingsEditors settingsEditors = new SettingsEditors(this);
    final SettingsBackup settingsBackup = new SettingsBackup(this);
    final SettingsMaintenance settingsMaintenance = new SettingsMaintenance(this);


    LinearLayout content;
    LinearLayout currentCategory;
    final java.util.List<LinearLayout> categoryBodies = new ArrayList<>();
    final java.util.List<TextView> categoryArrows = new ArrayList<>();
    final java.util.List<String> categoryKeys = new ArrayList<>();
    final java.util.List<LinearLayout> categoryHeaders = new ArrayList<>();
    final java.util.List<String> categoryTitles = new ArrayList<>();
    final java.util.List<View> searchableRows = new ArrayList<>();
    final java.util.List<String> searchableTexts = new ArrayList<>();
    final java.util.List<LinearLayout> searchableBodies = new ArrayList<>();
    final java.util.List<View> sectionHeaders = new ArrayList<>();
    TextView noResultsView;
    LinearLayout toolsRow;
    /** Zapytanie wyszukiwarki przeżywa recreate() po zmianie opcji. */
    static String searchQuery = "";
    TextView statsView;
    TextView backupStatusView;
    TextView backupsView;
    TextView folderView;
    TextView trashView;
    TextView defaultStatusView;
    TextView batteryStatusView;

    static final int REQ_EXPORT = 501;
    static final int REQ_IMPORT = 502;
    static final int REQ_FOLDER = 503;
    static final int REQ_BG_PHOTO = 504;
    static final int REQ_SIM = 505;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (AppLock.gate(this, this::buildUi)) return;
        buildUi();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (AppLock.onActivityResult(requestCode, resultCode)) return;
        if (requestCode == REQ_SIM) {
            // Powrót z wyboru karty SIM: odśwież podsumowanie wiersza.
            recreate();
            return;
        }
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        if (requestCode == REQ_BG_PHOTO) {
            final Uri uri = data.getData();
            Toast.makeText(this, "Zapisywanie zdjęcia tła…",
                    Toast.LENGTH_SHORT).show();
            new Thread(() -> {
                boolean ok = ChatBackground.savePhoto(this, uri);
                runOnUiThread(() -> {
                    Toast.makeText(this, ok
                                    ? "Ustawiono własne zdjęcie tła rozmowy."
                                    : "Nie udało się zapisać zdjęcia tła.",
                            Toast.LENGTH_LONG).show();
                    if (ok) recreate();
                });
            }).start();
            return;
        }
        if (requestCode == REQ_EXPORT) settingsMaintenance.exportTo(data.getData());
        if (requestCode == REQ_IMPORT) settingsMaintenance.importFrom(data.getData());
        if (requestCode == REQ_FOLDER) {
            Uri uri = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            } catch (Exception ignored) {}
            Prefs.putString(this, Prefs.BACKUP_FOLDER, uri.toString());
            Backup.schedule(this);
            String blocked = Backup.safPlainBlockedReason(this);
            Toast.makeText(this, blocked != null
                            ? "Folder ustawiony, ale automatyczna kopia do niego "
                                    + "jest wstrzymana: plik byłby jawny "
                                    + "(niezaszyfrowany). Ustaw hasło kopii "
                                    + "albo potwierdź jawne kopie w ustawieniach."
                            : "Folder kopii zapasowej ustawiony.",
                    Toast.LENGTH_LONG).show();
            recreate();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        settingsMaintenance.refreshStatuses();
    }

    void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.bg(this));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(Ui.topBar(this));
        header.setPadding(Util.dp(this, 4), Util.dp(this, 8),
                Util.dp(this, 12), Util.dp(this, 8));
        TextView back = new TextView(this);
        back.setText("←");
        back.setTextSize(22);
        back.setTextColor(Ui.onTopBar(this));
        back.setGravity(Gravity.CENTER);
        back.setMinWidth(Util.dp(this, 48));
        back.setMinHeight(Util.dp(this, 48));
        back.setPadding(Util.dp(this, 8), Util.dp(this, 2), Util.dp(this, 10), Util.dp(this, 2));
        back.setContentDescription(getString(R.string.action_back));
        back.setBackground(Ui.ripple(this, Ui.topBar(this), 24));
        back.setFocusable(true);
        back.setOnClickListener(v -> finish());
        header.addView(back);
        View gear = Ui.gearIcon(this, 24, Ui.onTopBar(this));
        gear.setContentDescription(getString(R.string.title_settings));
        LinearLayout.LayoutParams gearLp = new LinearLayout.LayoutParams(
                Util.dp(this, 24), Util.dp(this, 24));
        gearLp.rightMargin = Util.dp(this, 10);
        header.addView(gear, gearLp);
        TextView title = new TextView(this);
        title.setText(R.string.title_settings);
        title.setTextSize(Ui.titleSize(this, 20));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(Ui.onTopBar(this));
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setLetterSpacing(-0.01f);
        header.addView(title);
        root.addView(header);

        ScrollView scroll = new ScrollView(this);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(Util.dp(this, 16), Util.dp(this, 8),
                Util.dp(this, 16), Util.dp(this, 24));
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        Ui.applySystemBars(this);
        Ui.applyWindowInsets(root, header, content);

        settingsSections.buildSections();
        if (!searchQuery.isEmpty()) settingsRows.applySettingsFilter(searchQuery);
        Backup.schedule(this);
        Ui.applyFont(this, root);
        settingsMaintenance.refreshStatuses();
        settingsMaintenance.loadStats();
    }
}
