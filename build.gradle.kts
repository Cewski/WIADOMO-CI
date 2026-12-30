// Build aplikacji „Wiadomości” (Gradle + Android Gradle Plugin).
//
// Struktura: projekt jednomodułowy w korzeniu repozytorium, źródła
// w dotychczasowych katalogach (src/, res/, tests/, AndroidManifest.xml)
// wskazanych przez sourceSets — bez przenoszenia plików do app/src/main.
// Wyjście Gradle trafia do build-gradle/ (katalog build/ należy do
// dawnego buildu bez Gradle: trzyma m.in. debug.keystore i stare APK,
// więc Gradle nie może go czyścić).
//
// Podpis:
//  - debug: dotychczasowy klucz build/debug.keystore (jeśli istnieje),
//    żeby APK instalował się na wierzch wcześniejszych wersji debug;
//    bez niego Gradle użyje domyślnego klucza debug z ~/.android.
//  - release: WYŁĄCZNIE klucz Cewskiego spoza repozytorium — ta sama
//    konfiguracja co w signing-common.sh (build-legacy.sh):
//      * zmienne środowiskowe RELEASE_KEYSTORE, RELEASE_KEY_ALIAS,
//        RELEASE_KS_PASS, RELEASE_KEY_PASS, albo
//      * plik ~/.config/wiadomosci/release.properties (ścieżkę można
//        nadpisać zmienną WIADOMOSCI_RELEASE_PROPERTIES) z kluczami
//        keystore=... i keyAlias=... (wpisy z hasłami są ignorowane
//        z ostrzeżeniem; hasła tylko ze środowiska, nigdy z pliku/repo).
//    Bez konfiguracji klucza release powstaje NIEPODPISANY APK release
//    (jak w dawnym build-release.sh) — nie da się go opublikować.
//    Błędna konfiguracja (np. brakujący keystore, brak haseł przy
//    zadaniu release) kończy build błędem, bez cichego fallbacku.
//  Schematy podpisu jak dotąd: v2+v3, bez v1 i bez v4 (.idsig).
import java.io.File
import org.gradle.api.tasks.compile.JavaCompile

plugins {
    id("com.android.application") version "8.11.1"
    id("org.jetbrains.kotlin.android") version "2.1.20"
    id("org.jetbrains.kotlin.plugin.compose") version "2.1.20"
}

layout.buildDirectory.set(layout.projectDirectory.dir("build-gradle"))

// --- Konfiguracja podpisu release (poza repo, jak signing-common.sh) ---
fun releaseSigningConfig(): Map<String, String> {
    val propsPath = System.getenv("WIADOMOSCI_RELEASE_PROPERTIES")
        ?: File(System.getProperty("user.home"),
                ".config/wiadomosci/release.properties").path
    var fileKeystore = ""
    var fileAlias = ""
    val props = File(propsPath)
    if (props.isFile) {
        props.forEachLine { raw ->
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) {
                return@forEachLine
            }
            val eq = line.indexOf('=')
            if (eq < 0) return@forEachLine
            val key = line.substring(0, eq).trim()
            val value = line.substring(eq + 1).trim()
            when (key) {
                "keystore", "storeFile" -> fileKeystore = value
                "keyAlias", "alias" -> fileAlias = value
                else -> {
                    if (key.contains("pass", ignoreCase = true)) {
                        logger.warn("OSTRZEŻENIE: $propsPath zawiera wpis " +
                            "'$key' — hasła w pliku konfiguracyjnym są " +
                            "ignorowane. Podaj hasła przez zmienne " +
                            "środowiskowe RELEASE_KS_PASS / " +
                            "RELEASE_KEY_PASS. Usuń hasło z pliku.")
                    } else {
                        logger.warn("OSTRZEŻENIE: nieznany klucz '$key' " +
                            "w $propsPath (dozwolone: keystore, keyAlias) " +
                            "— ignoruję.")
                    }
                }
            }
        }
    }
    // Zmienne środowiskowe mają pierwszeństwo przed plikiem.
    var keystore = System.getenv("RELEASE_KEYSTORE")?.takeIf { it.isNotEmpty() }
        ?: fileKeystore
    val alias = System.getenv("RELEASE_KEY_ALIAS")?.takeIf { it.isNotEmpty() }
        ?: fileAlias
    if (keystore.startsWith("~/")) {
        keystore = File(System.getProperty("user.home"),
                keystore.removePrefix("~/")).path
    }
    return mapOf("keystore" to keystore, "alias" to alias)
}

val releaseCfg = releaseSigningConfig()
val releaseConfigured =
    releaseCfg.getValue("keystore").isNotEmpty() ||
        releaseCfg.getValue("alias").isNotEmpty()
if (releaseConfigured) {
    require(releaseCfg.getValue("keystore").isNotEmpty() &&
            releaseCfg.getValue("alias").isNotEmpty()) {
        "BŁĄD: niepełna konfiguracja podpisu release — potrzebne są " +
            "i keystore, i alias (RELEASE_KEYSTORE + RELEASE_KEY_ALIAS " +
            "albo keystore + keyAlias w pliku poza repo)."
    }
    require(File(releaseCfg.getValue("keystore")).isFile) {
        "BŁĄD: keystore release nie istnieje: " +
            releaseCfg.getValue("keystore")
    }
}
val releaseKsPass = System.getenv("RELEASE_KS_PASS") ?: ""
val releaseKeyPass = System.getenv("RELEASE_KEY_PASS") ?: ""
val releasePasswordsPresent =
    releaseKsPass.isNotEmpty() && releaseKeyPass.isNotEmpty()
// Czy bieżące wywołanie buduje wariant release (assemble buduje oba)?
val buildingRelease = gradle.startParameter.taskNames.any { name ->
    val n = name.lowercase()
    n.contains("release") || n.contains("bundle") ||
        n.endsWith("assemble") || n.endsWith("build")
}
if (releaseConfigured && !releasePasswordsPresent && buildingRelease) {
    throw GradleException(
        "BŁĄD: brak haseł podpisu release. Ustaw RELEASE_KS_PASS i " +
            "RELEASE_KEY_PASS w środowisku. Haseł nie zapisujemy " +
            "w repo ani w pliku konfiguracyjnym.")
}
val signRelease = releaseConfigured && releasePasswordsPresent
if (!releaseConfigured && buildingRelease) {
    logger.warn("!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!")
    logger.warn("!! UWAGA: brak konfiguracji klucza release — APK      !!")
    logger.warn("!! release powstanie NIEPODPISANY (nie do publikacji). !!")
    logger.warn("!! Ustaw RELEASE_KEYSTORE / RELEASE_KEY_ALIAS         !!")
    logger.warn("!! (+ RELEASE_KS_PASS / RELEASE_KEY_PASS) albo utwórz !!")
    logger.warn("!! ~/.config/wiadomosci/release.properties.           !!")
    logger.warn("!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!")
}

val debugKeystore = layout.projectDirectory.file("build/debug.keystore").asFile

android {
    namespace = "pl.piotr.wiadomosci"
    compileSdk = 36
    // Jawnie 36.0.0 (jest w tools/android-sdk); bez tego AGP
    // szuka domyślnych Build Tools 35.0.0 i próbuje je pobrać.
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "pl.piotr.wiadomosci"
        minSdk = 26
        targetSdk = 36
        // Wersja: tu i w AndroidManifest.xml (legacy build czyta
        // manifest) — przy podbiciu zmieniać w obu miejscach.
        versionCode = 39
        versionName = "0.32.0"
        // Aplikacja ma teksty PL (domyślne) i EN; bez tego AndroidX
        // dokłada tłumaczenia swoich zasobów na kilkadziesiąt języków.
        resourceConfigurations += listOf("pl", "en")
    }

    signingConfigs {
        if (debugKeystore.isFile) {
            getByName("debug") {
                storeFile = debugKeystore
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
                enableV1Signing = false
                enableV2Signing = true
                enableV3Signing = true
                enableV4Signing = false
            }
        }
        if (signRelease) {
            create("release") {
                storeFile = File(releaseCfg.getValue("keystore"))
                storePassword = releaseKsPass
                keyAlias = releaseCfg.getValue("alias")
                keyPassword = releaseKeyPass
                enableV1Signing = false
                enableV2Signing = true
                enableV3Signing = true
                enableV4Signing = false
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            // Minifikacja R8 jak w dawnym build-release.sh; reguły
            // z proguard-rules.pro (komponenty manifestu) + reguły
            // bibliotek AndroidX/Compose (consumer rules).
            isMinifyEnabled = true
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro")
            if (signRelease) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
    lint {
        // Lint nie blokuje buildu (raport w build-gradle/reports/lint*),
        // ale błędy warto przeglądać przed publikacją.
        abortOnError = false
        checkReleaseBuilds = false
    }
    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/LICENSE*",
                "/META-INF/NOTICE*")
        }
    }

    sourceSets {
        getByName("main") {
            manifest.srcFile("AndroidManifest.xml")
            java.setSrcDirs(listOf("src"))
            kotlin.setSrcDirs(listOf("src"))
            res.setSrcDirs(listOf("res"))
            assets.setSrcDirs(emptyList<String>())
            jniLibs.setSrcDirs(emptyList<String>())
            aidl.setSrcDirs(emptyList<String>())
            renderscript.setSrcDirs(emptyList<String>())
            shaders.setSrcDirs(emptyList<String>())
            resources.setSrcDirs(emptyList<String>())
        }
        // Testy JVM czystej logiki: klasy z metodą main() (bez JUnit),
        // uruchamiane zadaniem jvmTests (patrz niżej).
        getByName("test") {
            java.setSrcDirs(listOf("tests"))
            kotlin.setSrcDirs(emptyList<String>())
            resources.setSrcDirs(emptyList<String>())
        }
        getByName("androidTest") {
            java.setSrcDirs(emptyList<String>())
            kotlin.setSrcDirs(emptyList<String>())
            res.setSrcDirs(emptyList<String>())
            assets.setSrcDirs(emptyList<String>())
            resources.setSrcDirs(emptyList<String>())
        }
    }
}

dependencies {
    // RecyclerView: lista rozmów, wyniki wyszukiwarki, historia rozmowy.
    implementation("androidx.recyclerview:recyclerview:1.4.0")
    // Compose (Kotlin): ekran „O aplikacji”. Bez Material3 — kolory
    // i czcionka systemowa jak w reszcie aplikacji (Ui/Palette).
    implementation(platform("androidx.compose:compose-bom:2025.06.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.activity:activity-compose:1.10.1")
}

// Testy JVM z tests/: każda klasa *Test ma main() i sama raportuje
// wynik (kod wyjścia != 0 przy porażce). Zadanie kompiluje testy
// (source set test) i uruchamia wszystkie klasy po kolei.
val jvmTests by tasks.registering {
    group = "verification"
    description = "Uruchamia testy JVM czystej logiki z katalogu tests/."
    dependsOn("compileDebugUnitTestJavaWithJavac", "compileDebugKotlin")
    doLast {
        val compileTest = tasks.named<JavaCompile>(
            "compileDebugUnitTestJavaWithJavac").get()
        val compileMain = tasks.named<JavaCompile>(
            "compileDebugJavaWithJavac").get()
        val compileKotlin = tasks.named("compileDebugKotlin").get()
        val sdkDir = android.sdkDirectory
        val androidJar = File(sdkDir, "platforms/android-36/android.jar")
        val cp = (listOf(
            compileTest.destinationDirectory.get().asFile,
            compileMain.destinationDirectory.get().asFile) +
            compileKotlin.outputs.files.files +
            listOf(androidJar))
            .joinToString(File.pathSeparator) { it.path }
        val javaBin = File(System.getProperty("java.home"), "bin/java").path
        // Część testów jest w pakiecie pl.piotr.wiadomosci, część
        // w pakiecie domyślnym — nazwę klasy bierzemy z deklaracji
        // package w pliku źródłowym.
        val testNames = fileTree("tests") { include("*Test.java") }
            .files.sortedBy { it.name }.map { file ->
                val pkg = file.readLines().firstOrNull {
                    it.trimStart().startsWith("package ")
                }?.trim()?.removePrefix("package ")?.removeSuffix(";")
                    ?.trim()
                if (pkg.isNullOrEmpty()) file.nameWithoutExtension
                else "$pkg.${file.nameWithoutExtension}"
            }
        var failures = 0
        for (name in testNames) {
            val proc = ProcessBuilder(
                javaBin, "-cp", cp, name)
                .redirectErrorStream(true)
                .start()
            val out = proc.inputStream.bufferedReader().readText()
            val code = proc.waitFor()
            print(out)
            if (code != 0) {
                failures++
                println("FAIL (kod $code): $name")
            }
        }
        println("Testy JVM: ${testNames.size} klas, porażek: $failures")
        if (failures > 0) {
            throw GradleException("Testy JVM nie przeszły: $failures klas.")
        }
    }
}
tasks.named("check") { dependsOn(jvmTests) }
