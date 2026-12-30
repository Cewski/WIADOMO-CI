#!/usr/bin/env bash
# Budowanie APK debug przez Gradle (AndroidX + RecyclerView + Compose).
#
# Wymagania: JDK 17 (tools/jdk-17* albo JAVA_HOME z zewnątrz),
# Android SDK (tools/android-sdk albo ANDROID_HOME/local.properties),
# internet przy pierwszym buildzie (Gradle wrapper + zależności
# z dl.google.com i Maven Central).
#
# Podpis debug: dotychczasowy klucz build/debug.keystore (jeśli
# istnieje), żeby APK instalował się na wierzch wcześniejszych
# wersji debug. To NIE jest podpis do publikacji — release buduje
# build-release.sh kluczem Cewskiego spoza repo (patrz build.gradle.kts).
#
# Wynik: build/Wiadomosci.apk (kopia z
# build-gradle/outputs/apk/debug/). Wersja z AndroidManifest.xml
# (zgodna z build.gradle.kts; nadpisywalna zmienną VERSION tylko
# dla nazwy pliku).
#
# Dawny build bez Gradle: build-legacy.sh (nie obsługuje już
# RecyclerView/Compose — tylko do porównania historycznego).
set -euo pipefail
cd "$(dirname "$0")"
# shellcheck source=signing-common.sh
. ./signing-common.sh

if [ -z "${JAVA_HOME:-}" ] || [ ! -x "$JAVA_HOME/bin/java" ]; then
  JDK_DIR=$(ls -d tools/jdk-17* 2>/dev/null | head -1 || true)
  if [ -n "$JDK_DIR" ]; then
    export JAVA_HOME="$PWD/$JDK_DIR"
  fi
fi
export PATH="${JAVA_HOME:+$JAVA_HOME/bin:}$PATH"
if [ ! -f local.properties ] && [ -d tools/android-sdk ]; then
  printf 'sdk.dir=%s\n' "$PWD/tools/android-sdk" > local.properties
fi
SDK="${ANDROID_HOME:-$PWD/tools/android-sdk}"
BT="$SDK/build-tools/36.0.0"
VERSION="$(wiadomosci_version)"
if [ -z "$VERSION" ]; then
  echo "BŁĄD: nie udało się odczytać versionName z AndroidManifest.xml" >&2
  exit 1
fi

# GRADLE_OPTS zgodne z org.gradle.jvmargs (gradle.properties), żeby
# --no-daemon działał też w środowiskach bez działającego daemona.
export GRADLE_OPTS="-Xms256m -Xmx1536m -XX:MaxMetaspaceSize=512m -XX:+HeapDumpOnOutOfMemoryError -Dfile.encoding=UTF-8"

GRADLE_ARGS=(--no-daemon --console=plain assembleDebug)
# Środowisko bez dostępu TCP z JVM (sandbox Muse): zależności
# z lokalnego repo plikowego tools/local-maven, a Gradle wołany
# bezpośrednio z cache wrappera. Na zwykłej maszynie katalogu
# tools/local-maven nie ma i działa zwykły ./gradlew.
GRADLE_BIN="./gradlew"
if [ -d tools/local-maven ]; then
  INIT_SCRIPT="$(mktemp /tmp/wiadomosci-local-maven.XXXXXX.gradle)"
  trap 'rm -f "$INIT_SCRIPT"' EXIT
  cat > "$INIT_SCRIPT" <<'INIT'
beforeSettings { settings ->
    def localRepo = new File(settings.rootDir, 'tools/local-maven')
    if (localRepo.isDirectory()) {
        settings.pluginManagement.repositories {
            maven { url = localRepo.toURI() }
        }
        settings.dependencyResolutionManagement.repositories {
            maven { url = localRepo.toURI() }
        }
    }
}
// Sandbox: Gradle Worker Daemon (kompilacja Javy) łączy się przez
// TCP loopback, które jest tu zablokowane dla JVM, więc JavaCompile
// wykonujemy w procesie buildu przez javax.tools.JavaCompiler,
// z classpath/źródłami ustawionymi przez AGP.
gradle.projectsEvaluated {
    allprojects {
        tasks.withType(JavaCompile).configureEach { task ->
            task.actions.clear()
            task.doLast {
                def compiler = javax.tools.ToolProvider.systemJavaCompiler
                if (compiler == null) {
                    throw new GradleException('Brak kompilatora Javy (JDK?)')
                }
                def destDir = task.destinationDirectory.get().asFile
                destDir.mkdirs()
                def genDir = task.options.generatedSourceOutputDirectory
                        .getOrElse(null)?.asFile
                if (genDir != null) genDir.mkdirs()
                def sources = task.source.files.findAll {
                    it.name.endsWith('.java')
                }
                if (sources.isEmpty()) return
                def args = []
                args.addAll(['-encoding', 'UTF-8', '-proc:none'])
                args.addAll(['-source', task.sourceCompatibility,
                             '-target', task.targetCompatibility])
                args.addAll(['-classpath', task.classpath.asPath])
                args.addAll(['-d', destDir.absolutePath])
                if (genDir != null) {
                    args.addAll(['-s', genDir.absolutePath])
                }
                args.addAll(task.options.compilerArgs)
                task.options.compilerArgumentProviders.each { provider ->
                    args.addAll(provider.asArguments())
                }
                def fileManager = compiler.getStandardFileManager(
                        null, null, java.nio.charset.StandardCharsets.UTF_8)
                def units = fileManager.getJavaFileObjectsFromFiles(sources)
                def diagnostics = new javax.tools.DiagnosticCollector()
                def ok = compiler.getTask(null, fileManager, diagnostics,
                        args, null, units).call()
                fileManager.close()
                diagnostics.diagnostics.each { d ->
                    println "${d.source?.name}:${d.lineNumber}: ${d.getMessage(null)}"
                }
                if (!ok) {
                    throw new GradleException(
                            "Kompilacja Javy nie powiodła się (${task.name})")
                }
            }
        }
    }
}
INIT
  GRADLE_ARGS=(-I "$INIT_SCRIPT" "${GRADLE_ARGS[@]}")
  for candidate in \
      "$HOME"/.gradle/wrapper/dists/gradle-*/*/gradle-*/bin/gradle \
      /root/.gradle/wrapper/dists/gradle-*/*/gradle-*/bin/gradle; do
    if [ -x "$candidate" ]; then GRADLE_BIN="$candidate"; break; fi
  done
fi

echo "== Gradle assembleDebug ($GRADLE_BIN) =="
"$GRADLE_BIN" "${GRADLE_ARGS[@]}" "$@"

APK_SRC="$(ls build-gradle/outputs/apk/debug/*.apk | head -1)"
mkdir -p build
APK="build/Wiadomosci.apk"
cp "$APK_SRC" "$APK"

echo "!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!"
echo "!! UWAGA: APK podpisany kluczem DEBUG. Nie publikuj go i    !!"
echo "!! nie instaluj jako aktualizacji wersji release. Release:  !!"
echo "!! ./build-release.sh (klucz Cewskiego spoza repo).            !!"
echo "!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!"
echo "== weryfikacja =="
"$BT/apksigner" verify --verbose "$APK"
"$BT/aapt2" dump badging "$APK" | sed -n '1,20p'
"$BT/aapt2" dump permissions "$APK"
ls -lh "$APK"
