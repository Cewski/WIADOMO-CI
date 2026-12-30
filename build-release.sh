#!/usr/bin/env bash
# Budowanie APK release przez Gradle (minifikacja R8, reguły
# z proguard-rules.pro + reguły bibliotek AndroidX/Compose).
#
# Podpis release WYŁĄCZNIE kluczem Cewskiego spoza repozytorium —
# ta sama konfiguracja co w signing-common.sh:
#   zmienne RELEASE_KEYSTORE / RELEASE_KEY_ALIAS /
#   RELEASE_KS_PASS / RELEASE_KEY_PASS albo plik
#   ~/.config/wiadomosci/release.properties (keystore + keyAlias;
#   hasła tylko ze środowiska, nigdy z pliku ani repo).
# Schematy v2+v3, bez v1/v4. Bez konfiguracji klucza powstaje
# NIEPODPISANY APK release (nie do publikacji), a błędna
# konfiguracja kończy build błędem. Szczegóły: build.gradle.kts.
#
# Wynik: build/Wiadomosci-release.apk albo
# ...-release-unsigned.apk bez klucza. Do Google Play docelowo
# potrzebny jest AAB: ./gradlew bundleRelease (patrz GOOGLE_PLAY.md).
#
# Dawny build release bez Gradle: build-release-legacy.sh
# (nie obsługuje RecyclerView/Compose).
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
# Konfigurację podpisu sprawdzamy od razu (fail fast), jak w legacy.
resolve_release_signing
if [ "$SIGN_MODE" = "release" ]; then
  ensure_release_passwords
fi

export GRADLE_OPTS="-Xms256m -Xmx1536m -XX:MaxMetaspaceSize=512m -XX:+HeapDumpOnOutOfMemoryError -Dfile.encoding=UTF-8"
GRADLE_ARGS=(--no-daemon --console=plain assembleRelease)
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

echo "== Gradle assembleRelease ($GRADLE_BIN) =="
"$GRADLE_BIN" "${GRADLE_ARGS[@]}" "$@"

mkdir -p build
if [ "$SIGN_MODE" = "release" ]; then
  APK_SRC="build-gradle/outputs/apk/release/Wiadomosci-release.apk"
  [ -f "$APK_SRC" ] || APK_SRC="$(ls build-gradle/outputs/apk/release/*.apk | head -1)"
  APK="build/Wiadomosci-release.apk"
  cp "$APK_SRC" "$APK"
  echo "Podpis RELEASE kluczem: $RELEASE_KEYSTORE (alias: $RELEASE_KEY_ALIAS), schematy v2+v3."
  "$BT/apksigner" verify --verbose "$APK"
  ls -lh "$APK"
else
  APK_SRC="$(ls build-gradle/outputs/apk/release/*-unsigned.apk | head -1)"
  APK="build/Wiadomosci-release-unsigned.apk"
  cp "$APK_SRC" "$APK"
  echo "!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!"
  echo "!! UWAGA: brak konfiguracji klucza release — powstał tylko   !!"
  echo "!! NIEPODPISANY APK z minifikacją (nie do publikacji).       !!"
  echo "!! Aby podpisać kluczem Cewskiego, ustaw RELEASE_KEYSTORE /     !!"
  echo "!! RELEASE_KEY_ALIAS (+ hasła RELEASE_KS_PASS /              !!"
  echo "!! RELEASE_KEY_PASS) albo utwórz poza repo                   !!"
  echo "!! ~/.config/wiadomosci/release.properties.                  !!"
  echo "!! Szczegóły: signing-common.sh i build.gradle.kts           !!"
  echo "!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!"
  ls -lh "$APK"
fi
