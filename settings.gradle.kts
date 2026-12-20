pluginManagement {
  repositories {
    google {
      content {
        includeGroupByRegex("com\\.android.*")
        includeGroupByRegex("com\\.google.*")
        includeGroupByRegex("androidx.*")
      }
    }
    mavenCentral()
    gradlePluginPortal()
  }
}

plugins { id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0" }

dependencyResolutionManagement {
  repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
  repositories {
    google()
    mavenCentral()
    // Google's mirror of Maven Central: Maven Central rate-limits CI runners (HTTP 429)
    // and that once failed a whole build, so the mirror answers when the main one refuses.
    maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }
    maven { url = uri("https://jitpack.io") }
  }
}

rootProject.name = "Aman"

include(":app")
