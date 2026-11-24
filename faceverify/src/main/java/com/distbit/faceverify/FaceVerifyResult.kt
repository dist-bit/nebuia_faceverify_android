package com.distbit.faceverify

import android.os.Parcelable
import kotlinx.parcelize.Parcelize
import org.json.JSONObject

/** Resultado de la verificación. La app decide qué hacer en cada caso. */
enum class FaceVerifyStatus {
    /** Persona real y es el titular. La operación puede continuar. */
    APPROVED,

    /**
     * La prueba de vida detectó una suplantación (foto, pantalla, video o máscara), o los
     * cuadros no eran todos de la misma persona.
     */
    REJECTED_SPOOF,

    /** Persona real, pero no coincide con el rostro registrado. */
    REJECTED_MISMATCH,

    /** El cliente no tiene rostro registrado en el servidor (HTTP 404 en 1:1). */
    NOT_ENROLLED,

    /** El servidor no encontró un rostro en las fotos. Conviene reintentar. */
    NO_FACE,

    /** La votación de prueba de vida empató (ni mayoría real ni mayoría suplantación). Conviene reintentar. */
    INCONCLUSIVE,

    /** No se logró una captura con buena calidad en el tiempo límite. Conviene reintentar. */
    CAPTURE_TIMEOUT,

    /** El cliente canceló. */
    CANCELLED,

    /** El cliente no dio permiso de cámara. */
    CAMERA_PERMISSION_DENIED,

    /** No hay cámara frontal o no se pudo abrir. */
    CAMERA_ERROR,

    /** Sin conexión o se agotó el tiempo de espera, después de los reintentos. */
    NETWORK_ERROR,

    /** Token inválido o vencido (HTTP 401/403). */
    AUTH_ERROR,

    /** Respuesta inesperada del servidor (5xx, 400 o un formato que no se reconoce). */
    SERVER_ERROR,
}

/** Respuesta de la URL de prueba de vida. */
@Parcelize
data class LivenessCheck(
    /** `true` persona real, `false` no pasó (ver [reason]), `null` si el servidor no lo dijo. */
    val live: Boolean?,
    /** Motivo cuando no pasó: `spoof`, `mismatch` (cuadros de personas distintas), `no_face` o `unclear`. */
    val reason: String?,
    /** Cuadros enviados. */
    val framesSent: Int,
    /** Votos del servidor (solo con varios cuadros). */
    val liveVotes: Int?,
    val spoofVotes: Int?,
    /** Detalle del servidor (`detail` o `error`). */
    val detail: String?,
    /** Código HTTP; `null` si no hubo respuesta, 0 si la respuesta no se pudo interpretar. */
    val httpStatus: Int?,
    val attempts: Int,
    val durationMs: Long,
    /** Respuesta completa del servidor (máximo 4,000 caracteres). */
    val rawJson: String?,
    /** Error de red, si lo hubo. */
    val error: String?,
) : Parcelable

/** Respuesta de la URL de comparación 1:1. */
@Parcelize
data class MatchCheck(
    val match: Boolean?,
    /** Similitud coseno (0-1). face_id considera coincidencia a partir de 0.4. */
    val similarity: Double?,
    /** face_id también corre antispoofing en esta llamada. */
    val isSpoof: Boolean?,
    val detail: String?,
    val httpStatus: Int?,
    val attempts: Int,
    val durationMs: Long,
    val rawJson: String?,
    val error: String?,
) : Parcelable

/** Tiempos en milisegundos. */
@Parcelize
data class Timings(
    /** Desde que se abrió la pantalla hasta tener las fotos elegidas. */
    val captureMs: Long,
    /** Desde que salieron las fotos hasta tener las respuestas. */
    val networkMs: Long,
    /** De punta a punta. */
    val totalMs: Long,
) : Parcelable

/**
 * Todo lo que pasó en una verificación, listo para la bitácora: fecha, operación, resultado,
 * tiempos, bytes enviados, dispositivo y tipo de red. No incluye imágenes ni el token.
 */
@Parcelize
data class FaceVerifyResult(
    val status: FaceVerifyStatus,
    val customerId: String,
    val operationId: String?,
    val operationType: String?,
    val liveness: LivenessCheck?,
    val match: MatchCheck?,
    val timings: Timings,
    /** Bytes de imagen enviados en total: los cuadros de prueba de vida más la foto de la 1:1. */
    val uploadBytes: Int,
    /** Cuadros de la cámara descartados por motivo (`NO_FACE`, `OFF_CENTER`, `TOO_DARK`...). */
    val rejectedFrames: Map<String, Int>,
    /** Cuadros de la ráfaga que entraron con las reglas relajadas (0 = no hizo falta relajarlas). */
    val relaxedFrames: Int,
    /** Inicio, en milisegundos desde epoch. */
    val startedAt: Long,
    /** Fabricante, modelo y versión de Android. */
    val device: String,
    /** `wifi`, `celular`, `ethernet`, `otra` o `null` si no se pudo saber. */
    val network: String?,
    val sdkVersion: String,
    /** Detalle técnico para la bitácora. No es un texto para el cliente. */
    val message: String?,
) : Parcelable {

    val approved: Boolean get() = status == FaceVerifyStatus.APPROVED

    /** Resumen en JSON para guardarlo en la bitácora (sin las respuestas completas). */
    fun toLogJson(): String = JSONObject().apply {
        put("status", status.name)
        put("customer_id", customerId)
        put("operation_id", operationId ?: JSONObject.NULL)
        put("operation_type", operationType ?: JSONObject.NULL)
        put("started_at", startedAt)
        put("capture_ms", timings.captureMs)
        put("network_ms", timings.networkMs)
        put("total_ms", timings.totalMs)
        put("upload_bytes", uploadBytes)
        put("rejected_frames", JSONObject(rejectedFrames))
        put("relaxed_frames", relaxedFrames)
        put("frames", liveness?.framesSent ?: 0)
        put("live", liveness?.live ?: JSONObject.NULL)
        put("liveness_reason", liveness?.reason ?: JSONObject.NULL)
        put("live_votes", liveness?.liveVotes ?: JSONObject.NULL)
        put("spoof_votes", liveness?.spoofVotes ?: JSONObject.NULL)
        put("liveness_detail", liveness?.detail ?: JSONObject.NULL)
        put("liveness_http", liveness?.httpStatus ?: JSONObject.NULL)
        put("match", match?.match ?: JSONObject.NULL)
        put("similarity", match?.similarity ?: JSONObject.NULL)
        put("match_http", match?.httpStatus ?: JSONObject.NULL)
        put("device", device)
        put("network", network ?: JSONObject.NULL)
        put("sdk_version", sdkVersion)
        put("message", message ?: JSONObject.NULL)
    }.toString()
}
