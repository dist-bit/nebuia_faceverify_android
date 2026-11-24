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
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/** Lo que respondió una URL, después de los reintentos. */
internal data class HttpOutcome(
    /** `null` si nunca hubo respuesta (sin red, tiempo agotado). */
    val httpStatus: Int?,
    val body: String?,
    val error: String?,
    val durationMs: Long,
    val attempts: Int,
) {
    val isSuccess: Boolean get() = httpStatus != null && httpStatus in 200..299
}

/** Las dos llamadas: prueba de vida y comparación 1:1. */
internal class FaceVerifyApi(
    private val config: FaceVerifyConfig,
    private val client: OkHttpClient = buildClient(config),
    private val retryBaseDelayMs: Long = 400,
) {

    data class Outcome(val liveness: HttpOutcome, val match: HttpOutcome?)

    suspend fun run(jpeg: ByteArray, request: FaceVerifyRequest): Outcome = coroutineScope {
        val livenessBody = body(jpeg, request, withCustomerId = false)
        val matchBody = body(jpeg, request, withCustomerId = true)
        if (config.parallelRequests) {
            val liveness = async { post(config.livenessUrl, livenessBody) }
            val match = async { post(config.verifyUrl, matchBody) }
            Outcome(liveness.await(), match.await())
        } else {
            val liveness = post(config.livenessUrl, livenessBody)
            val match = if (ResultMapper.livenessPassed(liveness)) post(config.verifyUrl, matchBody) else null
            Outcome(liveness, match)
        }
    }

    private fun body(jpeg: ByteArray, request: FaceVerifyRequest, withCustomerId: Boolean): RequestBody {
        val builder = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(config.imageField, "face.jpg", jpeg.toRequestBody(JPEG))
        if (withCustomerId) builder.addFormDataPart(config.customerIdField, request.customerId)
        request.operationId?.let { builder.addFormDataPart("operation_id", it) }
        request.operationType?.let { builder.addFormDataPart("operation_type", it) }
        config.extraFields.forEach { (name, value) -> builder.addFormDataPart(name, value) }
        return builder.build()
    }

    private suspend fun post(url: String, body: RequestBody): HttpOutcome {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "NebuIAFaceVerify-Android/${BuildConfig.SDK_VERSION}")
            .apply { config.headers.forEach { (name, value) -> header(name, value) } }
            .post(body)
            .build()

        val started = System.nanoTime()
        var attempt = 0
        while (true) {
            attempt++
            val outcome = try {
                val (code, text) = execute(request)
                HttpOutcome(code, text, null, 0, attempt)
            } catch (e: IOException) {
                coroutineContext.ensureActive()
                HttpOutcome(null, null, e.message ?: e.javaClass.simpleName, 0, attempt)
            }
            val status = outcome.httpStatus
            val retryable = status == null || status == 429 || status >= 500
            if (!retryable || attempt > config.maxRetries) {
                return outcome.copy(durationMs = (System.nanoTime() - started) / 1_000_000)
            }
            delay(retryBaseDelayMs * attempt)
        }
    }

    /** Llamada bloqueante en IO; si se cancela la corrutina, se cancela la llamada. */
    private suspend fun execute(request: Request): Pair<Int, String?> = withContext(Dispatchers.IO) {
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
