package com.distbit.faceverify.internal

import com.distbit.faceverify.FaceVerifyStatus
import com.distbit.faceverify.LivenessCheck
import com.distbit.faceverify.MatchCheck
import org.json.JSONException
import org.json.JSONObject

/**
 * Interpreta las respuestas con el formato de face_id:
 * - prueba de vida con varios cuadros (`/v1/liveness-batch`):
 *   `200 {"live": true, "frames": 3, "valid": 3, "votes": {"live": 3, "spoof": 0}, "min_sim": 0.8}`
 *   o `200 {"live": false, "reason": "spoof" | "mismatch" | "no_face" | "unclear", ...}`
 * - prueba de vida con un cuadro (`/v1/spoofing`): `200 {"is_spoof": false, "detail": "LIVE ..."}`
 * - 1:1: `200 {"match": true, "similarity": 0.92, "is_spoof": false, "spoof_detail": "..."}`
 * - errores `{"error": "...", "reason": "spoof"?}` con 401/403, 404 (sin registro) o 422 (sin rostro o suplantación).
 */
internal object ResultMapper {

    private const val RAW_LIMIT = 4_000

    /** Motivos de la prueba de vida que cuentan como suplantación. */
    private val SPOOF_REASONS = setOf("spoof", "mismatch")

    fun liveness(o: HttpOutcome): LivenessCheck {
        val json = o.json()
        val isSpoof = json?.boolOrNull("is_spoof")
        val live = json?.boolOrNull("live") ?: isSpoof?.not()
        val reason = json?.stringOrNull("reason") ?: if (isSpoof == true) "spoof" else null
        val votes = json?.optJSONObject("votes")
        return LivenessCheck(
            live = live,
            reason = reason,
            framesSent = o.frames,
            liveVotes = votes?.intOrNull("live"),
            spoofVotes = votes?.intOrNull("spoof"),
            detail = json?.stringOrNull("detail") ?: json?.stringOrNull("error") ?: o.error,
            httpStatus = o.httpStatus,
            attempts = o.attempts,
            durationMs = o.durationMs,
            rawJson = o.body?.take(RAW_LIMIT),
            error = o.error,
        )
    }

    fun match(o: HttpOutcome): MatchCheck {
        val json = o.json()
        return MatchCheck(
            match = json?.boolOrNull("match"),
            similarity = json?.doubleOrNull("similarity"),
            isSpoof = json?.boolOrNull("is_spoof"),
            detail = json?.stringOrNull("spoof_detail") ?: json?.stringOrNull("error"),
            httpStatus = o.httpStatus,
            attempts = o.attempts,
            durationMs = o.durationMs,
            rawJson = o.body?.take(RAW_LIMIT),
            error = o.error,
        )
    }

    /** Para el modo secuencial: solo se llama a 1:1 si la prueba de vida pasó. */
    fun livenessPassed(o: HttpOutcome): Boolean = o.isSuccess && liveness(o).live == true

    fun status(liveness: HttpOutcome, match: HttpOutcome?): FaceVerifyStatus {
        val all = listOfNotNull(liveness, match)
        val live = liveness(liveness)

        // La suplantación manda sobre cualquier otra cosa.
        if (liveness.isSuccess && live.live == false && live.reason in SPOOF_REASONS) {
            return FaceVerifyStatus.REJECTED_SPOOF
        }
        if (all.any { isSpoofRejection(it) }) return FaceVerifyStatus.REJECTED_SPOOF
        if (match != null && match.isSuccess && match(match).isSpoof == true) return FaceVerifyStatus.REJECTED_SPOOF

        if (all.any { it.httpStatus == 401 || it.httpStatus == 403 }) return FaceVerifyStatus.AUTH_ERROR
        if (all.any { it.httpStatus == null }) return FaceVerifyStatus.NETWORK_ERROR
        // 404 con JSON es "rostro no registrado"; un 404 sin JSON es una URL mal configurada.
        if (match != null && match.httpStatus == 404 && match.json()?.has("error") == true) {
            return FaceVerifyStatus.NOT_ENROLLED
        }
        if (all.any { it.httpStatus == 422 }) return FaceVerifyStatus.NO_FACE
        if (all.any { !it.isSuccess }) return FaceVerifyStatus.SERVER_ERROR

        when (live.live) {
            null -> return FaceVerifyStatus.SERVER_ERROR
            false -> return if (live.reason == "no_face") FaceVerifyStatus.NO_FACE else FaceVerifyStatus.INCONCLUSIVE
            true -> Unit
        }
        if (match == null) return FaceVerifyStatus.SERVER_ERROR
        return when (match(match).match) {
            true -> FaceVerifyStatus.APPROVED
            false -> FaceVerifyStatus.REJECTED_MISMATCH
            null -> FaceVerifyStatus.SERVER_ERROR
        }
    }

    /** Explicación técnica corta para la bitácora cuando no se aprobó. */
    fun message(status: FaceVerifyStatus, liveness: HttpOutcome, match: HttpOutcome?): String? {
        if (status == FaceVerifyStatus.APPROVED) return null
        fun describe(name: String, o: HttpOutcome?): String? = when {
            o == null -> null
            o.httpStatus == null -> "$name: sin respuesta (${o.error})"
            o.isSuccess -> null
            else -> "$name: HTTP ${o.httpStatus} ${o.error ?: o.json()?.stringOrNull("error") ?: o.body?.take(200).orEmpty()}".trim()
        }
        val live = liveness(liveness)
        val livenessVerdict = if (liveness.isSuccess && live.live == false) {
            "prueba de vida: ${live.reason ?: "no pasó"}" +
                (if (live.liveVotes != null) " (votos real=${live.liveVotes} suplantación=${live.spoofVotes})" else "")
        } else {
            null
        }
        return listOfNotNull(livenessVerdict, describe("prueba de vida", liveness), describe("1:1", match))
            .joinToString("; ")
            .ifEmpty { null }
    }

    private fun isSpoofRejection(o: HttpOutcome): Boolean {
        if (o.httpStatus != 422) return false
        val json = o.json()
        if (json?.stringOrNull("reason") == "spoof") return true
        return (json?.stringOrNull("error") ?: o.body.orEmpty()).contains("spoof", ignoreCase = true)
    }

    private fun HttpOutcome.json(): JSONObject? {
        val text = body?.trim() ?: return null
        if (!text.startsWith("{")) return null
        return try {
            JSONObject(text)
        } catch (e: JSONException) {
            null
        }
    }

    private fun JSONObject.boolOrNull(key: String): Boolean? =
        if (has(key) && !isNull(key)) (opt(key) as? Boolean) else null

    private fun JSONObject.intOrNull(key: String): Int? =
        if (has(key) && !isNull(key)) (opt(key) as? Number)?.toInt() else null

    private fun JSONObject.doubleOrNull(key: String): Double? =
        if (has(key) && !isNull(key)) (opt(key) as? Number)?.toDouble() else null

    private fun JSONObject.stringOrNull(key: String): String? =
        if (has(key) && !isNull(key)) optString(key) else null
}
