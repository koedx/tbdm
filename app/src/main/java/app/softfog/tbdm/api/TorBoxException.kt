package app.softfog.tbdm.api

/** Every way a TorBox call can fail, each with a message fit to show the user. */
sealed class TorBoxException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    /** HTTP 401/403: the key was rejected. The UI sends the user to Settings. */
    class Unauthorized : TorBoxException("TorBox rejected the API key")

    /** TorBox answered, but with `success: false` (for example ACTIVE_LIMIT). */
    class Api(val code: String?, detail: String?) :
        TorBoxException(detail ?: code ?: "TorBox refused the request")

    /** Any other HTTP status. */
    class Http(val status: Int, detail: String?) :
        TorBoxException("TorBox answered HTTP $status" + (detail?.let { ": $it" } ?: ""))

    /** No connection, timeout, DNS failure. The cause's message is redacted. */
    class Network(cause: Throwable) :
        TorBoxException("Can't reach TorBox (${Redact.text(cause.message ?: cause.javaClass.simpleName)})", cause)

    /** The response wasn't the JSON we expected. */
    class BadResponse(detail: String) : TorBoxException("Unexpected answer from TorBox: $detail")
}
