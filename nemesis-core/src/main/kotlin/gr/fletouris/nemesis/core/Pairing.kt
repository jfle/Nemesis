package gr.fletouris.nemesis.core

import kotlinx.serialization.json.*

data class PairingChallenge(
    val deviceCode: String, val userCode: String,
    /** Encode this in the QR code. */
    val verificationUriComplete: String, val verificationUri: String,
    val intervalSec: Int, val expiresAtMs: Long,
)

sealed interface PairingPoll {
    data class Pending(val intervalSec: Int) : PairingPoll
    data class Approved(val session: StoredSession) : PairingPoll
}

/** Device pairing (TV/tablet onboarding). No password or Google sign-in happens on the device. */
class Pairing(private val client: NemesisClient, private val store: TokenStore, private val clock: Clock = SystemClock) {

    fun start(deviceName: String, platform: String): PairingChallenge {
        val j = client.call("POST", "/api/auth/device/start", auth = false, body = buildJsonObject {
            put("deviceName", deviceName); put("platform", platform)
        }).json
        val expiresIn = j["expiresIn"]?.jsonPrimitive?.longOrNull ?: 600L
        return PairingChallenge(
            deviceCode = j.str("deviceCode") ?: throw NemesisException("Server returned no device code"),
            userCode = j.str("userCode") ?: "",
            verificationUriComplete = j.str("verificationUriComplete") ?: j.str("verificationUri") ?: "",
            verificationUri = j.str("verificationUri") ?: "",
            intervalSec = (j["interval"]?.jsonPrimitive?.intOrNull ?: 5).coerceAtLeast(1),
            expiresAtMs = clock.nowMs() + expiresIn * 1000,
        )
    }

    /**
     * One poll. Tokens are issued exactly once: a second approved poll answers 409 and ends the pairing.
     * On approval the session is saved under (instanceId, profileId) and made current on the client.
     * A 429 surfaces as [RateLimitedException]; callers must wait Retry-After before polling again.
     */
    fun poll(challenge: PairingChallenge, instanceId: String): PairingPoll {
        if (clock.nowMs() >= challenge.expiresAtMs) throw PairingEndedException("This code has expired.", 410)
        val res = try {
            client.call("POST", "/api/auth/device/token", auth = false,
                body = buildJsonObject { put("deviceCode", challenge.deviceCode) })
        } catch (e: NemesisException) {
            if (e.status in setOf(404, 409, 410)) throw PairingEndedException(
                "This pairing is no longer valid. Start again.", e.status)
            throw e
        }
        if (res.status == 202) {
            return PairingPoll.Pending((res.json["interval"]?.jsonPrimitive?.intOrNull ?: challenge.intervalSec).coerceAtLeast(1))
        }
        val profile = res.json["profile"] as? JsonObject
        val profileId = profile?.str("id") ?: throw NemesisException("Server did not report the profile")
        val key = SessionKey(instanceId, profileId)
        val session = client.sessionFrom(key, res.json, null)
        store.save(session)
        client.key = key
        return PairingPoll.Approved(session)
    }
}
