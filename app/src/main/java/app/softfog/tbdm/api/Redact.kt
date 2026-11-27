package app.softfog.tbdm.api

/**
 * Removes the API key from anything that may reach a log, error message or crash report.
 * `requestdl` carries the key in its `token` query parameter (spec 02-torbox-api.md, Auth).
 */
object Redact {
    private val tokenParam = Regex("""(?i)([?&]token=)[^&#\s]*""")
    private val bearer = Regex("""(?i)(Bearer\s+)\S+""")

    fun text(value: String): String =
        bearer.replace(tokenParam.replace(value, "$1REDACTED"), "$1REDACTED")
}
