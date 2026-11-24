package com.distbit.faceverify

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

/**
 * Conexión con el servicio de prueba de vida y de comparación 1:1 (API tipo face_id).
 *
 * Las dos URLs son completas. La app debe pasar en [headers] un token de sesión de corta
 * duración que genera su backend; la llave de API del servidor nunca debe ir en la app.
 */
@Parcelize
data class FaceVerifyConfig(
    /** Prueba de vida. En face_id: `https://<servidor>/v1/spoofing`. */
    val livenessUrl: String,
    /** Comparación 1:1 contra el rostro registrado. En face_id: `https://<servidor>/v1/faces/verify`. */
    val verifyUrl: String,
    /** Encabezados que van en las dos llamadas, por ejemplo `Authorization`. */
    val headers: Map<String, String> = emptyMap(),
    /** Campos de formulario adicionales que van en las dos llamadas. */
    val extraFields: Map<String, String> = emptyMap(),
    /** Nombre del campo multipart con la imagen. */
    val imageField: String = "image",
    /** Nombre del campo con el id del cliente en la llamada 1:1. */
    val customerIdField: String = "id",
    /**
     * `true`: las dos llamadas salen al mismo tiempo (más rápido).
     * `false`: primero la prueba de vida y, solo si pasa, la comparación 1:1.
     */
    val parallelRequests: Boolean = true,
    /** Lado mayor de la foto que se envía, en pixeles. */
    val maxImageSide: Int = 800,
    /** Calidad JPEG de la foto que se envía (1-100). */
    val jpegQuality: Int = 80,
    val connectTimeoutMs: Long = 10_000,
    val readTimeoutMs: Long = 15_000,
    /** Reintentos ante fallas de red, HTTP 429 o 5xx. Los demás 4xx no se reintentan. */
    val maxRetries: Int = 2,
    /** Tiempo máximo para conseguir una captura con buena calidad. */
    val captureTimeoutMs: Long = 20_000,
    /** Cuánto se muestra el aviso de éxito antes de regresar a la app. 0 = no se muestra. */
    val successDisplayMs: Long = 800,
    /** Umbrales del control de calidad en el dispositivo. */
    val quality: QualityThresholds = QualityThresholds(),
) : Parcelable {

    /** No imprime los valores de los encabezados (llevan el token). */
    override fun toString(): String =
        "FaceVerifyConfig(livenessUrl=$livenessUrl, verifyUrl=$verifyUrl, " +
            "headers=${headers.keys.associateWith { "***" }}, parallelRequests=$parallelRequests, " +
            "maxImageSide=$maxImageSide, jpegQuality=$jpegQuality, maxRetries=$maxRetries)"

    companion object {
        /**
         * Configuración para un servidor face_id: arma las dos URLs a partir de la URL base
         * y agrega `Authorization: Bearer <sessionToken>`.
         */
        @JvmStatic
        @JvmOverloads
        fun forFaceId(
            baseUrl: String,
            sessionToken: String,
            livenessPath: String = "/v1/spoofing",
            verifyPath: String = "/v1/faces/verify",
        ): FaceVerifyConfig {
            val base = baseUrl.trim().trimEnd('/')
            return FaceVerifyConfig(
                livenessUrl = base + livenessPath,
                verifyUrl = base + verifyPath,
                headers = mapOf("Authorization" to "Bearer $sessionToken"),
            )
        }
    }
}

/**
 * Umbrales del control de calidad que corre en el celular antes de enviar la foto.
 * Los valores por defecto son conservadores; se calibran con las pruebas de campo.
 */
@Parcelize
data class QualityThresholds(
    /** Confianza mínima del detector de rostro (0-1). */
    val minFaceConfidence: Float = 0.8f,
    /** Ancho del rostro entre ancho de la imagen. Menos que esto es "muy lejos". */
    val minFaceWidthRatio: Float = 0.22f,
    /** Más que esto es "muy cerca". */
    val maxFaceWidthRatio: Float = 0.85f,
    /** Distancia máxima del centro del rostro al centro de la imagen, como fracción del tamaño. */
    val maxCenterOffset: Float = 0.25f,
    /** Brillo promedio del rostro (0-255). */
    val minBrightness: Float = 55f,
    val maxBrightness: Float = 220f,
    /** Nitidez mínima: varianza del laplaciano del rostro reducido a 112 x 112. */
    val minSharpness: Float = 15f,
    /** Cuadros seguidos que deben pasar antes de capturar; se envía el más nítido. */
    val stableFrames: Int = 3,
    /** Tiempo para que la cámara ajuste la exposición antes de empezar a evaluar. */
    val warmupMs: Long = 500,
    /** A partir de cuándo se muestran indicaciones si todavía no hay captura. */
    val hintAfterMs: Long = 2_500,
) : Parcelable
