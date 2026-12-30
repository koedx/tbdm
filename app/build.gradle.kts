import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
    alias(libs.plugins.aboutlibraries.android)
}

// One notes file per release, changelog/X.Y.Z.md, starting "# X.Y.Z - YYYY-MM-DD" (softfog spec 04-changelog.md).
val releaseNotes: List<File> = rootProject.file("changelog").listFiles { f -> f.name.matches(Regex("\\d+\\.\\d+\\.\\d+\\.md")) }.orEmpty()
    .sortedByDescending { f -> f.name.removeSuffix(".md").split(".").map(String::toInt).let { (ma, mi, pa) -> ma * 10000 + mi * 100 + pa } }

// The newest notes file sets APP_VERSION (semantic) and REVISION_DATE (ISO date, UTC). They are
// separate on purpose and are shown together in the HUD, with the CI run (D-078).
val (appVersion, revisionDate) = releaseNotes.first().useLines { it.first() }.let { title ->
    Regex("# (\\d+\\.\\d+\\.\\d+) - (\\d{4}-\\d{2}-\\d{2})").matchEntire(title)?.destructured
        ?: error("${releaseNotes.first()} must start with \"# X.Y.Z - YYYY-MM-DD\", not \"$title\"")
}

// CI's run number and commit: the in-app updater (softfog spec 02-updates.md) orders dev builds by
// the run, and About shows both. 0 and empty for local builds.
val buildRun = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 0
val buildCommit: String = System.getenv("GITHUB_SHA") ?: ""

// versionCode derived from APP_VERSION: major * 10000 + minor * 100 + patch.
val appVersionCode = appVersion.split(".").map(String::toInt).let { (ma, mi, pa) -> ma * 10000 + mi * 100 + pa }

// Release signing comes from environment variables set by CI (never from files in the repo).
val signingStorePath: String? = System.getenv("TBDM_KEYSTORE_PATH")

// Room schema JSON is committed, so later versions can migrate the cache instead of wiping it.
room {
    schemaDirectory("$projectDir/schemas")
}

android {
    namespace = "app.softfog.tbdm"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "app.softfog.tbdm"
        minSdk = 29
        targetSdk = 37
        versionCode = appVersionCode
        versionName = appVersion
        buildConfigField("String", "APP_VERSION", "\"$appVersion\"")
        buildConfigField("String", "REVISION_DATE", "\"$revisionDate\"")
        buildConfigField("int", "BUILD_RUN", "$buildRun")
        buildConfigField("String", "COMMIT", "\"$buildCommit\"")
    }

    signingConfigs {
        if (signingStorePath != null) {
            create("release") {
                // Store type is left to the JDK default (PKCS12).
                storeFile = file(signingStorePath)
                storePassword = System.getenv("SIGNING_STORE_PASSWORD")
                keyAlias = System.getenv("SIGNING_KEY_ALIAS")
                keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // R8 keeps the APK small for the tablet's limited storage.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (signingStorePath != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    lint {
        // CI's lintDebug runs every check on the same sources (release has none of its own), so
        // assembleRelease doesn't lint them a second time.
        checkReleaseBuilds = false
    }
    dependenciesInfo {
        includeInBundle = false
        includeInApk = false
    }
}

// The notes files, joined newest first into the changelog that About shows (softfog spec 04-changelog.md;
// the same text as softfog's tools/release_notes.py join).
abstract class DocAssets : DefaultTask() {
    /** Newest first. */
    @get:InputFiles @get:PathSensitive(PathSensitivity.NAME_ONLY) abstract val notes: ListProperty<File>
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction fun join() {
        val sections = notes.get().map { f ->
            val lines = f.readLines()
            val (version, date) = lines.first().removePrefix("# ").split(" - ")
            "## [$version] - $date\n\n" + lines.drop(1).joinToString("\n").trim()
        }
        outputDir.get().asFile.resolve("changelog/CHANGELOG.md").apply { parentFile.mkdirs() }
            .writeText((listOf("# Changelog") + sections).joinToString("\n\n") + "\n")
    }
}

val docAssets = tasks.register<DocAssets>("docAssets") {
    notes.set(releaseNotes)
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(docAssets, DocAssets::outputDir)
    }
}

dependencies {
    implementation(libs.softfog.core)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)
    // Drag to reorder in lazy lists (queue view, D-054).
    implementation(libs.reorderable)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.kotlinx.serialization.json)
    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)
}
