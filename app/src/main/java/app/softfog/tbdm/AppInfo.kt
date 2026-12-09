package app.softfog.tbdm

/**
 * Version constants, kept separate and shown together in the HUD. Set in app/build.gradle.kts.
 * The HUD also names the CI run ("v0.5.12 (66) · 2026-12-09"), or "local" for a local build, so
 * the main screens tell two dev builds of one version apart without opening About (D-072).
 */
object AppInfo {
    const val APP_VERSION: String = BuildConfig.APP_VERSION
    const val REVISION_DATE: String = BuildConfig.REVISION_DATE
    const val BUILD_RUN: Int = BuildConfig.BUILD_RUN
    val HUD: String = hud(APP_VERSION, BUILD_RUN, REVISION_DATE)

    /** "v<version> (<run>) · <date>"; run 0 (a local build) reads "local". */
    fun hud(version: String, run: Int, revisionDate: String): String =
        "v$version (${if (run > 0) run.toString() else "local"}) · $revisionDate"
}
