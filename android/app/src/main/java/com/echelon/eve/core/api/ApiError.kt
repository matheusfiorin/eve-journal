package com.echelon.eve.core.api

/**
 * Why a request failed, in the two kinds the UI must tell apart (ui/pilots.js problemOf): the pilot's sign-in ended,
 * which Reconnect fixes, or EVE / the backend / the network is not answering, which only waiting or Retry fixes.
 */
sealed class ApiError(message: String, cause: Throwable? = null) : Exception(message, cause) {
    /** 401: this session is gone (expired, disconnected elsewhere, or revoked). The token was dropped. */
    class Expired(message: String = "This pilot’s sign-in expired. Connect again.") : ApiError(message)
    /** The backend answered with an error ([status] ≥ 400, not 401); its message is plain copy meant for the pilot. */
    class Http(val status: Int, message: String, val retryAfterSeconds: Long? = null) : ApiError(message)
    /** No answer: offline, DNS, timeout, TLS. */
    class Offline(cause: Throwable) : ApiError("Can’t reach the Echelon backend. Check the connection.", cause)
    /** The answer was not what this app understands (an HTML error page, a changed shape). */
    class Invalid(message: String, cause: Throwable? = null) : ApiError(message, cause)

    /** A 401, or the backend saying the stored EVE login can't be read (worker UNREADABLE): only connecting again helps. */
    val kind: Problem.Kind get() = if (this is Expired || (this is Http && Problem.asksToReconnect(message))) Problem.Kind.Expired else Problem.Kind.Outage
}

/** What the UI shows for a failed pilot or feed: the kind decides the words and the button (Reconnect or Retry). */
data class Problem(val kind: Kind, val message: String) {
    enum class Kind { Expired, Outage }
    companion object {
        /** The Worker's words when only connecting again helps (worker/index.js UNREADABLE; the site matches them too). */
        private const val RECONNECT = "Connect this pilot again"
        fun asksToReconnect(message: String?): Boolean = message?.contains(RECONNECT) == true
        /** A sync that answered but could not reach EVE with the stored login: a problem only when it asks to connect again. */
        fun ofLastError(lastError: String?): Problem? = lastError?.takeIf { asksToReconnect(it) }?.let { Problem(Kind.Expired, it) }
        fun of(error: Throwable): Problem = when (error) {
            is ApiError -> Problem(error.kind, error.message ?: "Something went wrong.")
            else -> Problem(Kind.Outage, error.message ?: "Something went wrong.")
        }
    }
}
