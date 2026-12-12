package gr.fletouris.nemesis.core

open class NemesisException(message: String, val status: Int = 0, val code: String? = null,
                            val requestId: String? = null) : RuntimeException(message)

/** The session can no longer be refreshed: the device has to be paired again. */
class SessionDeadException(message: String, code: String? = null) : NemesisException(message, 401, code)

class RateLimitedException(val retryAfterSec: Int, requestId: String? = null) :
    NemesisException("Too many requests, retry in ${retryAfterSec}s", 429, "too_many_requests", requestId)

/** The pairing code is unknown, expired or was already used. */
class PairingEndedException(message: String, status: Int) : NemesisException(message, status, "pairing_ended")

/** No base URL answered. */
class ServerUnreachableException(message: String) : NemesisException(message)
