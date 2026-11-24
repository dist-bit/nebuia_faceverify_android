package com.distbit.faceverify.internal

import com.distbit.faceverify.BuildConfig
import com.distbit.faceverify.FaceVerifyConfig
import com.distbit.faceverify.FaceVerifyRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/** Lo que respondió una URL, después de los reintentos. */
internal data class HttpOutcome(
    /** `null` si nunca hubo respuesta (sin red, tiempo agotado); 0 si la respuesta no se pudo interpretar. */
    val httpStatus: Int?,
    val body: String?,
    val error: String?,
    val durationMs: Long,
    val attempts: Int,
    /** Cuántas imágenes llevaba la llamada. */
    val frames: Int = 1,
) {
    val isSuccess: Boolean get() = httpStatus != null && httpStatus in 200..299
}

/** Las llamadas al servidor: nonce, prueba de vida con varios cuadros y comparación 1:1. */
internal class FaceVerifyApi(
    private val config: FaceVerifyConfig,
    private val client: OkHttpClient = buildClient(config),
    private val retryBaseDelayMs: Long = 400,
) {

    data class Outcome(val liveness: HttpOutcome, val match: HttpOutcome?)

    suspend fun run(selection: FrameSelection, request: FaceVerifyRequest): Outcome = coroutineScope {
        if (config.parallelRequests) {
            val liveness = async { liveness(selection.livenessFrames, request) }
            val match = async { verify(selection.verifyFrame, request) }
            Outcome(liveness.await(), match.await())
        } else {
            val liveness = liveness(selection.livenessFrames, request)
            val match = if (ResultMapper.livenessPassed(liveness)) verify(selection.verifyFrame, request) else null
            Outcome(liveness, match)
        }
    }

    /** Cada intento pide un nonce nuevo: el servidor lo gasta aunque el intento falle. */
    private suspend fun liveness(frames: List<ByteArray>, request: FaceVerifyRequest): HttpOutcome =
        withRetry(frames.size) {
            val nonce = config.nonceUrl?.let { url ->
                when (val result = fetchNonce(url)) {
                    is NonceResult.Ok -> result.nonce
                    is NonceResult.Failed -> return@withRetry result.outcome
                }
            }
            val body = MultipartBody.Builder().setType(MultipartBody.FORM).apply {
                frames.forEachIndexed { i, jpeg ->
                    addFormDataPart(config.livenessImageField, "frame$i.jpg", jpeg.toRequestBody(JPEG))
                }
                nonce?.let { addFormDataPart("nonce", it) }
                addCommonFields(request)
            }.build()
            execute(config.livenessUrl, body)
        }

    private suspend fun verify(jpeg: ByteArray, request: FaceVerifyRequest): HttpOutcome {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM).apply {
            addFormDataPart(config.imageField, "face.jpg", jpeg.toRequestBody(JPEG))
            addFormDataPart(config.customerIdField, request.customerId)
            addCommonFields(request)
        }.build()
        return withRetry(1) { execute(config.verifyUrl, body) }
    }

    private fun MultipartBody.Builder.addCommonFields(request: FaceVerifyRequest) {
        request.operationId?.let { addFormDataPart("operation_id", it) }
        request.operationType?.let { addFormDataPart("operation_type", it) }
        config.extraFields.forEach { (name, value) -> addFormDataPart(name, value) }
    }

    private sealed class NonceResult {
        class Ok(val nonce: String) : NonceResult()
        class Failed(val outcome: HttpOutcome) : NonceResult()
    }

    private suspend fun fetchNonce(url: String): NonceResult {
        val outcome = execute(url, ByteArray(0).toRequestBody(null))
        if (outcome.httpStatus == null || !outcome.isSuccess) {
            return NonceResult.Failed(outcome.copy(error = "nonce: ${outcome.error ?: "HTTP ${outcome.httpStatus}"}"))
        }
        val nonce = try {
            JSONObject(outcome.body.orEmpty()).optString("nonce").takeIf { it.isNotBlank() }
        } catch (e: JSONException) {
            null
        }
        return if (nonce != null) {
            NonceResult.Ok(nonce)
        } else {
            NonceResult.Failed(outcome.copy(httpStatus = 0, error = "nonce: la respuesta no trae el campo nonce"))
        }
    }

    /** Reintenta fallas de red, 429 y 5xx con espera creciente. Los demás códigos se regresan tal cual. */
    private suspend fun withRetry(frames: Int, attempt: suspend () -> HttpOutcome): HttpOutcome {
        val started = System.nanoTime()
        var tries = 0
        while (true) {
            tries++
            val outcome = attempt()
            val status = outcome.httpStatus
            val retryable = status == null || status == 429 || status >= 500
            if (!retryable || tries > config.maxRetries) {
                return outcome.copy(
                    durationMs = (System.nanoTime() - started) / 1_000_000,
                    attempts = tries,
                    frames = frames,
                )
            }
            delay(retryBaseDelayMs * tries)
        }
    }

    /** Un solo intento. Si se cancela la corrutina, se cancela la llamada. */
    private suspend fun execute(url: String, body: RequestBody): HttpOutcome {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "NebuIAFaceVerify-Android/${BuildConfig.SDK_VERSION}")
            .apply { config.headers.forEach { (name, value) -> header(name, value) } }
            .post(body)
            .build()
        return try {
            val (code, text) = withContext(Dispatchers.IO) {
                val call = client.newCall(request)
                val handle = coroutineContext[Job]?.invokeOnCompletion { cause ->
                    if (cause is CancellationException) call.cancel()
                }
                try {
                    call.execute().use { response -> response.code to response.body?.string() }
                } finally {
                    handle?.dispose()
                }
            }
            HttpOutcome(code, text, null, 0, 1)
        } catch (e: IOException) {
            coroutineContext.ensureActive()
            HttpOutcome(null, null, e.message ?: e.javaClass.simpleName, 0, 1)
        }
    }

    companion object {
        private val JPEG = "image/jpeg".toMediaType()

        fun buildClient(config: FaceVerifyConfig): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(config.connectTimeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(config.readTimeoutMs, TimeUnit.MILLISECONDS)
            .writeTimeout(config.readTimeoutMs, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }
}
