// Projekt jednomodułowy: moduł aplikacji to katalog główny repozytorium.
// Źródła zostają w dotychczasowej strukturze (src/, res/, tests/,
// AndroidManifest.xml w korzeniu) — build.gradle.kts wskazuje je przez
// sourceSets, więc migracja na Gradle nie wymagała przenoszenia plików.
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "Wiadomosci"
