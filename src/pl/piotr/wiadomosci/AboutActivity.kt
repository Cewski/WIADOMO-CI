package pl.piotr.wiadomosci

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Ekran „O aplikacji” w Jetpack Compose (Kotlin) — pierwszy ekran
 * Compose w aplikacji (v0.24.0). Treść ta sama co w dawnym dialogu
 * z Ustawień (SettingsMaintenance.showAbout): wersja, opis
 * prywatności, twórcy i link do Instagrama.
 *
 * Bez Material3: kolory pochodzą z Ui/Palette (motywy Klasyczny
 * i Soft UI, tryb jasny/ciemny, bez fioletu i różu), czcionka
 * wyłącznie systemowa (FontFamily.Default), rogi ostre jak
 * w reszcie aplikacji. Reszta aplikacji zostaje na widokach.
 */
class AboutActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (AppLock.gate(this) { showAbout() }) return
        showAbout()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        AppLock.onActivityResult(requestCode, resultCode)
    }

    private fun appVersion(): String = try {
        @Suppress("DEPRECATION")
        packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
    } catch (e: Exception) {
        "?"
    }

    private fun showAbout() {
        Ui.applySystemBars(this)
        val version = appVersion()
        setContent {
            AboutScreen(
                version = version,
                bg = Color(Ui.bg(this)),
                topBar = Color(Ui.topBar(this)),
                onTopBar = Color(Ui.onTopBar(this)),
                text = Color(Ui.text(this)),
                link = Color(Ui.linkColor(this)),
                // Grubość czcionki jak w Ui.font: systemowa korekta
                // grubości, nagłówki o 200 grubsze od tekstu.
                weightNormal = FontWeight(
                    Palette.weightFor(Ui.systemWeightAdjustment(this), false)),
                weightBold = FontWeight(
                    Palette.weightFor(Ui.systemWeightAdjustment(this), true)),
                onBack = { finish() },
                onInstagram = { openInstagram() },
            )
        }
    }

    private fun openInstagram() {
        try {
            val intent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://www.instagram.com/cewski_/"),
            )
            intent.addCategory(Intent.CATEGORY_BROWSABLE)
            startActivity(intent)
        } catch (e: Exception) {
            android.widget.Toast.makeText(
                this,
                getString(R.string.about_instagram_failed),
                android.widget.Toast.LENGTH_LONG,
            ).show()
        }
    }
}

@Composable
private fun AboutScreen(
    version: String,
    bg: Color,
    topBar: Color,
    onTopBar: Color,
    text: Color,
    link: Color,
    weightNormal: FontWeight,
    weightBold: FontWeight,
    onBack: () -> Unit,
    onInstagram: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(bg),
    ) {
        // Pasek górny jak w Ustawieniach: tonalny, strzałka wstecz, tytuł.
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
                text = stringResource(R.string.about_title),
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
                .padding(horizontal = 24.dp, vertical = 16.dp),
        ) {
            AboutText(stringResource(R.string.app_name), text, weightBold, size = 20)
            Spacer(Modifier.height(8.dp))
            AboutText(stringResource(R.string.about_version, version), text, weightNormal)
            Spacer(Modifier.height(16.dp))
            AboutText(
                stringResource(R.string.about_description),
                text,
                weightNormal,
            )
            Spacer(Modifier.height(16.dp))
            AboutText(
                stringResource(R.string.about_creators),
                text,
                weightNormal,
            )
            Spacer(Modifier.height(8.dp))
            val instagramDesc = stringResource(R.string.about_instagram_desc)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable { onInstagram() }
                    .semantics {
contentDescription = instagramDesc
                    },
                contentAlignment = Alignment.CenterStart,
            ) {
                BasicText(
                    text = stringResource(R.string.about_instagram),
                    style = TextStyle(
                        color = link,
                        fontSize = 16.sp,
                        fontWeight = weightNormal,
                        fontFamily = FontFamily.Default,
                        textDecoration = TextDecoration.Underline,
                        lineHeight = 23.sp,
                    ),
                )
            }
        }
    }
}

@Composable
private fun AboutText(
    value: String,
    color: Color,
    weight: FontWeight,
    size: Int = 16,
) {
    BasicText(
        text = value,
        style = TextStyle(
            color = color,
            fontSize = size.sp,
            fontWeight = weight,
            fontFamily = FontFamily.Default,
            lineHeight = (size * 1.15f).sp,
        ),
    )
}
