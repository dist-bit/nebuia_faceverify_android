package com.distbit.faceverify

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

/**
 * Conexión con el servicio de prueba de vida y de comparación 1:1 (API tipo face_id).
 *
 * Las URLs son completas. La app debe pasar en [headers] un token de sesión de corta
 * duración que genera su backend; la llave de API del servidor nunca debe ir en la app.
 */
@Parcelize
data class FaceVerifyConfig(
    /**
     * Prueba de vida con varios cuadros (el servidor vota). En face_id:
     * `https://<servidor>/v1/liveness-batch`.
     */
    val livenessUrl: String,
    /** Comparación 1:1 contra el rostro registrado. En face_id: `https://<servidor>/v1/faces/verify`. */
    val verifyUrl: String,
    /**
     * Nonce de un solo uso que se pide antes de cada envío de prueba de vida (contra reenvío
     * de capturas grabadas). En face_id: `https://<servidor>/v1/liveness/nonce`. `null` = no se usa.
     */
    val nonceUrl: String? = null,
    /** Encabezados que van en todas las llamadas, por ejemplo `Authorization`. */
    val headers: Map<String, String> = emptyMap(),
    /** Campos de formulario adicionales que van en la prueba de vida y en la 1:1. */
    val extraFields: Map<String, String> = emptyMap(),
    /** Campo multipart de los cuadros de prueba de vida (se repite uno por cuadro). */
    val livenessImageField: String = "images",
    /** Cuántos cuadros se envían a la prueba de vida (1-8). */
    val livenessFrames: Int = 3,
    /** Campo multipart de la foto de la comparación 1:1. */
    val imageField: String = "image",
    /** Campo con el id del cliente en la comparación 1:1. */
    val customerIdField: String = "id",
    /**
     * `true`: prueba de vida y 1:1 salen al mismo tiempo (más rápido).
     * `false`: primero la prueba de vida y, solo si pasa, la 1:1.
     */
    val parallelRequests: Boolean = true,
    /** Lado mayor de cada foto que se envía, en pixeles. */
    val maxImageSide: Int = 800,
    /** Calidad JPEG de cada foto (1-100). */
    val jpegQuality: Int = 80,
    val connectTimeoutMs: Long = 10_000,
    val readTimeoutMs: Long = 15_000,
    /** Reintentos ante fallas de red, HTTP 429 o 5xx. Los demás 4xx no se reintentan. */
    val maxRetries: Int = 2,
    /** Tiempo máximo para conseguir al menos una foto. */
    val captureTimeoutMs: Long = 20_000,
    /** Cuánto se muestra "Listo" antes de regresar a la app. 0 = no se muestra. */
    val successDisplayMs: Long = 800,
    /**
     * Muestra el texto `nebuia_fv_privacy` al pie de la pantalla. Por defecto no se muestra: la
     * pantalla no menciona el análisis del rostro (se informa y se consiente en el enrolamiento).
     */
    val showPrivacyNotice: Boolean = false,
    /** Umbrales de la captura en el dispositivo. */
    val quality: QualityThresholds = QualityThresholds(),
) : Parcelable {

    /** No imprime los valores de los encabezados (llevan el token). */
    override fun toString(): String =
        "FaceVerifyConfig(livenessUrl=$livenessUrl, verifyUrl=$verifyUrl, nonceUrl=$nonceUrl, " +
            "headers=${headers.keys.associateWith { "***" }}, livenessFrames=$livenessFrames, " +
            "parallelRequests=$parallelRequests, maxImageSide=$maxImageSide, jpegQuality=$jpegQuality, " +
            "maxRetries=$maxRetries)"

    companion object {
        /**
         * Configuración para un servidor face_id: arma las URLs a partir de la URL base
         * y agrega `Authorization: Bearer <sessionToken>`.
         */
        @JvmStatic
        @JvmOverloads
        fun forFaceId(
            baseUrl: String,
            sessionToken: String,
            livenessPath: String = "/v1/liveness-batch",
            verifyPath: String = "/v1/faces/verify",
            noncePath: String? = "/v1/liveness/nonce",
        ): FaceVerifyConfig {
            val base = baseUrl.trim().trimEnd('/')
            return FaceVerifyConfig(
                livenessUrl = base + livenessPath,
                verifyUrl = base + verifyPath,
                nonceUrl = noncePath?.let { base + it },
                headers = mapOf("Authorization" to "Bearer $sessionToken"),
            )
        }
    }
}

/**
 * Cómo se eligen las fotos en el celular. El cliente no ve indicaciones: mientras haya un
 * rostro se toman cuadros en ráfaga, se califican y se envían los mejores.
 *
 * Un cuadro entra a la ráfaga si cumple las reglas de abajo. Si en [relaxAfterMs] no se han
 * juntado suficientes cuadros, las reglas se relajan (rostro más chico, menos centrado, menos
 * luz o nitidez). Los valores por defecto se calibran con las pruebas de campo.
 */
@Parcelize
data class QualityThresholds(
    /** Confianza mínima del detector de rostro (0-1). */
    val minFaceConfidence: Float = 0.8f,
    /** Ancho del rostro entre ancho de la imagen: mínimo. */
    val minFaceWidthRatio: Float = 0.22f,
    /** Ancho del rostro entre ancho de la imagen: máximo. */
    val maxFaceWidthRatio: Float = 0.85f,
    /** Distancia máxima del centro del rostro al centro de la imagen, como fracción del tamaño. */
    val maxCenterOffset: Float = 0.25f,
    /** Brillo promedio del rostro (0-255). */
    val minBrightness: Float = 55f,
    val maxBrightness: Float = 220f,
    /** Nitidez mínima: varianza del laplaciano del rostro reducido a 112 x 112. */
    val minSharpness: Float = 15f,
    /** Tiempo para que la cámara ajuste la exposición antes de empezar. */
    val warmupMs: Long = 500,
    /** Separación mínima entre cuadros de la ráfaga, para que no sean idénticos. */
    val minFrameSpacingMs: Long = 150,
    /** Duración de la ráfaga, contada desde el primer cuadro bueno. */
    val captureWindowMs: Long = 1_200,
    /**
     * Si la ráfaga no junta [FaceVerifyConfig.livenessFrames] cuadros en este tiempo,
     * se envían los que haya (mínimo uno).
     */
    val maxCaptureWindowMs: Long = 5_000,
    /** A partir de cuándo se relajan las reglas si todavía no hay cuadros suficientes. */
    val relaxAfterMs: Long = 4_000,
) : Parcelable
