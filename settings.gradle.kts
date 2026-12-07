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

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "tbdm"

// softfog core (updater, About, licences, changelog) from the git submodule at softfog/, built with
// the app (D-056). Its AGP and Kotlin versions must equal ours: CI compares the two catalogs.
includeBuild("softfog")
include(":app")
