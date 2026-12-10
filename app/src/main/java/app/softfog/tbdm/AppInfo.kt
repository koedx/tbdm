package app.softfog.tbdm

import app.softfog.core.AppVersion

/**
 * Version constants, kept separate and shown together in the HUD. Set in app/build.gradle.kts.
 * The HUD text comes from SoftFog Core (`AppVersion.hud`, core D-012), so every SoftFog app shows
 * the same "v0.5.12 (66) · 2026-12-09", "(local)" for a local build (D-072).
 */
object AppInfo {
    const val APP_VERSION: String = BuildConfig.APP_VERSION
    const val REVISION_DATE: String = BuildConfig.REVISION_DATE
    val VERSION = AppVersion(APP_VERSION, REVISION_DATE, run = BuildConfig.BUILD_RUN, commit = BuildConfig.COMMIT)
    val HUD: String get() = VERSION.hud
}
