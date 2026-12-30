import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputFile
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

// Version constants. APP_VERSION is semantic; REVISION_DATE is the ISO date of the
// revision. They are separate on purpose and are shown together in the HUD, with the CI run (D-078).
val appVersion = "0.7.45"
val revisionDate = "2026-12-30"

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

// CHANGELOG.md from the repository root, bundled into assets for About's What's new and full
// changelog (softfog spec 04-changelog.md).
abstract class DocAssets : DefaultTask() {
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val changelog: RegularFileProperty
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction fun copy() {
        changelog.get().asFile.copyTo(outputDir.get().asFile.resolve("changelog/CHANGELOG.md").apply { parentFile.mkdirs() }, overwrite = true)
    }
}

val docAssets = tasks.register<DocAssets>("docAssets") {
    changelog.set(rootProject.layout.projectDirectory.file("CHANGELOG.md"))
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
