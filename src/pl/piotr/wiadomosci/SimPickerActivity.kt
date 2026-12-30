package pl.piotr.wiadomosci

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Ekran wyboru karty SIM do SMS/MMS w Jetpack Compose (v0.30.0) —
 * drugi ekran Compose po „O aplikacji”, celowo odizolowany od listy
 * rozmów i ustawień (widoki), żeby nie ryzykować regresji.
 *
 * Uprawnienie READ_PHONE_STATE: prosimy o nie dopiero tutaj, po
 * wyjaśnieniu (rationale na ekranie), nigdy przy starcie aplikacji.
 * Bez zgody ekran pokazuje tylko kartę systemową i wyjaśnienie;
 * wysyłka działa jak dotąd. Wybór zapisuje Prefs (subId albo -1),
 * a wysyłka SMS/MMS używa go przez Util.smsManager /
 * Util.effectiveSubscriptionId (nieaktywna karta = powrót do
 * systemowej, patrz SimLogic).
 *
 * Bez Material3: kolory z Ui/Palette (style Klasyczny i Soft UI,
 * tryb jasny/ciemny, bez fioletu i różu), czcionka wyłącznie
 * systemowa, ostre rogi jak w reszcie aplikacji. Teksty z
 * strings.xml (PL/EN).
 */
class SimPickerActivity : ComponentActivity() {

    private var permissionGranted by mutableStateOf(false)
    private var permissionDenied by mutableStateOf(false)
    private var refreshTick by mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        permissionGranted = hasPhoneStatePermission()
        if (AppLock.gate(this) { showPicker() }) return
        showPicker()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        AppLock.onActivityResult(requestCode, resultCode)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_PHONE_STATE) return
        permissionGranted = grantResults.isNotEmpty() &&
            grantResults[0] == PackageManager.PERMISSION_GRANTED
        permissionDenied = !permissionGranted
        refreshTick++
    }

    private fun hasPhoneStatePermission(): Boolean =
        checkSelfPermission(Manifest.permission.READ_PHONE_STATE) ==
            PackageManager.PERMISSION_GRANTED

    private fun requestPhoneState() {
        // Rationale jest na ekranie (sim_permission_message) — systemowe
        // okno pokazujemy dopiero po dotknięciu przycisku zgody.
        requestPermissions(arrayOf(Manifest.permission.READ_PHONE_STATE), REQ_PHONE_STATE)
    }

    private fun choose(subId: Int, label: String?) {
        Prefs.setSimSubscriptionId(this, subId)
        Toast.makeText(
            this,
            if (label == null) getString(R.string.sim_saved_system)
            else getString(R.string.sim_saved_card, label),
            Toast.LENGTH_SHORT,
        ).show()
        setResult(RESULT_OK)
        finish()
    }

    private fun showPicker() {
        Ui.applySystemBars(this)
        setContent {
            // refreshTick: po wyniku prośby o uprawnienie lista kart
            // i komunikaty przeliczają się od nowa.
            @Suppress("UNUSED_EXPRESSION")
            refreshTick
            val options = if (permissionGranted) {
                Util.availableSubscriptions(this)
            } else {
                emptyList()
            }
            SimPickerScreen(
                bg = Color(Ui.bg(this)),
                topBar = Color(Ui.topBar(this)),
                onTopBar = Color(Ui.onTopBar(this)),
                text = Color(Ui.text(this)),
                muted = Color(Ui.muted(this)),
                surface = Color(Ui.surface(this)),
                border = Color(Ui.outline(this)),
                accent = Color(Ui.accent(this)),
                onAccent = Color(Palette.onAccent(Ui.accent(this))),
                weightNormal = FontWeight(
                    Palette.weightFor(Ui.systemWeightAdjustment(this), false)),
                weightBold = FontWeight(
                    Palette.weightFor(Ui.systemWeightAdjustment(this), true)),
                permissionGranted = permissionGranted,
                permissionDenied = permissionDenied,
                options = options.map { it.subscriptionId to it.label },
                currentSubId = Prefs.simSubscriptionId(this),
                onBack = { finish() },
                onRequestPermission = { requestPhoneState() },
                onChoose = { subId, label -> choose(subId, label) },
            )
        }
    }

    companion object {
        private const val REQ_PHONE_STATE = 7301
    }
}

@Composable
private fun SimPickerScreen(
    bg: Color,
    topBar: Color,
    onTopBar: Color,
    text: Color,
    muted: Color,
    surface: Color,
    border: Color,
    accent: Color,
    onAccent: Color,
    weightNormal: FontWeight,
    weightBold: FontWeight,
    permissionGranted: Boolean,
    permissionDenied: Boolean,
    options: List<Pair<Int, String>>,
    currentSubId: Int,
    onBack: () -> Unit,
    onRequestPermission: () -> Unit,
    onChoose: (Int, String?) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(bg),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(topBar)
                .statusBarsPadding()
                .padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val backDesc = stringResource(R.string.action_back)
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clickable { onBack() }
                    .semantics { contentDescription = backDesc },
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    text = "←",
                    style = TextStyle(
                        color = onTopBar,
                        fontSize = 22.sp,
                        fontFamily = FontFamily.Default,
                        textAlign = TextAlign.Center,
                    ),
                )
            }
            BasicText(
                text = stringResource(R.string.sim_title),
                style = TextStyle(
                    color = onTopBar,
                    fontSize = 20.sp,
                    fontWeight = weightBold,
                    fontFamily = FontFamily.Default,
                ),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 16.dp),
        ) {
            SimText(stringResource(R.string.sim_intro), text, weightNormal)
            Spacer(Modifier.height(16.dp))

            // Karta systemowa jest zawsze dostępna, także bez zgody.
            SimOptionRow(
                title = stringResource(R.string.sim_system_default),
                subtitle = stringResource(R.string.sim_system_desc),
                selected = currentSubId < 0,
                surface = surface,
                border = border,
                accent = accent,
                text = text,
                muted = muted,
                weightNormal = weightNormal,
                weightBold = weightBold,
                onClick = { onChoose(-1, null) },
            )
            Spacer(Modifier.height(10.dp))

            if (!permissionGranted) {
                SimText(
                    stringResource(R.string.sim_permission_title),
                    text,
                    weightBold,
                    size = 17,
                )
                Spacer(Modifier.height(6.dp))
                SimText(
                    stringResource(
                        if (permissionDenied) R.string.sim_permission_denied
                        else R.string.sim_permission_message
                    ),
                    muted,
                    weightNormal,
                )
                Spacer(Modifier.height(14.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .background(accent)
                        .clickable { onRequestPermission() }
                        .semantics { role = Role.Button },
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        text = stringResource(R.string.sim_permission_allow),
                        style = TextStyle(
                            color = onAccent,
                            fontSize = 16.sp,
                            fontWeight = weightBold,
                            fontFamily = FontFamily.Default,
                            textAlign = TextAlign.Center,
                        ),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
            } else {
                when {
                    options.isEmpty() -> SimText(
                        stringResource(R.string.sim_none_found),
                        muted,
                        weightNormal,
                    )
                    options.size == 1 -> {
                        SimText(
                            stringResource(R.string.sim_one_found),
                            muted,
                            weightNormal,
                        )
                        Spacer(Modifier.height(10.dp))
                    }
                }
                for ((subId, label) in options) {
                    SimOptionRow(
                        title = label,
                        subtitle = null,
                        selected = subId == currentSubId,
                        surface = surface,
                        border = border,
                        accent = accent,
                        text = text,
                        muted = muted,
                        weightNormal = weightNormal,
                        weightBold = weightBold,
                        onClick = { onChoose(subId, label) },
                    )
                    Spacer(Modifier.height(10.dp))
                }
            }
        }
    }
}

@Composable
private fun SimOptionRow(
    title: String,
    subtitle: String?,
    selected: Boolean,
    surface: Color,
    border: Color,
    accent: Color,
    text: Color,
    muted: Color,
    weightNormal: FontWeight,
    weightBold: FontWeight,
    onClick: () -> Unit,
) {
    val selectedLabel = stringResource(R.string.sim_selected)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(surface)
            .border(2.dp, if (selected) accent else border)
            .clickable { onClick() }
            .semantics {
                role = Role.RadioButton
                this.selected = selected
                contentDescription =
                    if (selected) "$title — $selectedLabel" else title
            }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            SimText(title, text, if (selected) weightBold else weightNormal, size = 16)
            if (subtitle != null) {
                Spacer(Modifier.height(3.dp))
                SimText(subtitle, muted, weightNormal, size = 13)
            }
        }
        if (selected) {
            BasicText(
                text = "✓",
                style = TextStyle(
                    color = accent,
                    fontSize = 22.sp,
                    fontWeight = weightBold,
                    fontFamily = FontFamily.Default,
                ),
            )
        }
    }
}

@Composable
private fun SimText(
    value: String,
    color: Color,
    weight: FontWeight,
    size: Int = 15,
) {
    BasicText(
        text = value,
        style = TextStyle(
            color = color,
            fontSize = size.sp,
            fontWeight = weight,
            fontFamily = FontFamily.Default,
            lineHeight = (size * 1.3f).sp,
        ),
    )
}
