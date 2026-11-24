package com.distbit.faceverify.internal

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.distbit.faceverify.FaceVerifyConfig

/**
 * Revisa cada cuadro de la cámara frontal (sin mostrarla y sin pedirle nada al cliente).
 *
 * Mientras haya un rostro que cumpla las reglas, toma cuadros en ráfaga (uno cada
 * `minFrameSpacingMs`), los califica y guarda los mejores. Cuando la ráfaga termina entrega
 * los [FaceVerifyConfig.livenessFrames] mejores para la prueba de vida y el mejor para la 1:1.
 * Si pasa `relaxAfterMs` sin cuadros suficientes, las reglas se relajan solas.
 */
internal class FaceCaptureAnalyzer(
    private val config: FaceVerifyConfig,
    private val listener: Listener,
) : ImageAnalysis.Analyzer {

    interface Listener {
        /** Cuadro rechazado (para la bitácora y para subir el brillo si está oscuro). Hilo de análisis. */
        fun onIssue(issue: QualityIssue)

        /** Fotos listas. Hilo de análisis. */
        fun onCaptured(selection: FrameSelection)

        /** Error al procesar un cuadro. Hilo de análisis. */
        fun onAnalyzerError(error: Throwable)
    }

    private val thresholds = config.quality
    private val pool = FramePool()
    private var startedAt = -1L
    private var done = false

    /** Cuántos cuadros entraron a la ráfaga con reglas relajadas (para la bitácora). */
    var relaxedFrames = 0
        private set

    @Synchronized
    override fun analyze(image: ImageProxy) {
        if (done) {
            image.close()
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (startedAt < 0) startedAt = now
        if (now - startedAt < thresholds.warmupMs) {
            image.close()
            return
        }

        val frame = try {
            image.toBitmap()
        } catch (e: Throwable) {
            listener.onAnalyzerError(e)
            return
        } finally {
            image.close()
        }

        try {
            evaluate(frame, now)
        } catch (e: Throwable) {
            listener.onAnalyzerError(e)
        } finally {
            frame.recycle()
        }

        if (!done && pool.isReady(now, wanted(), thresholds.captureWindowMs, thresholds.maxCaptureWindowMs)) {
            done = true
            val selection = pool.select(wanted())
            pool.clear()
            listener.onCaptured(selection)
        }
    }

    private fun evaluate(frame: Bitmap, now: Long) {
        val relaxed = now - startedAt >= thresholds.relaxAfterMs
        val face = NativeFaceDetector.detect(frame, DETECTION_THRESHOLD).maxByOrNull { it.width * it.height }

        var issue = QualityGate.checkGeometry(face, frame.width, frame.height, thresholds, relaxed)
        if (issue != null || face == null) {
            listener.onIssue(issue ?: QualityIssue.NO_FACE)
            return
        }
        // Sin gastar en estadísticas ni compresión si todavía no toca otro cuadro.
        if (!pool.canAccept(now, thresholds.minFrameSpacingMs)) return

        val stats = faceStats(frame, face)
        issue = QualityGate.checkImage(stats, thresholds, relaxed)
        if (issue != null) {
            listener.onIssue(issue)
            return
        }

        val jpeg = JpegEncoder.encode(frame, config.maxImageSide, config.jpegQuality)
        pool.offer(
            FrameCandidate(
                jpeg = jpeg,
                score = QualityGate.score(face, frame.width, frame.height, stats),
                faceRatio = face.width / frame.width,
                atMs = now,
            ),
        )
        if (relaxed) relaxedFrames++
    }

    /** Deja de analizar y suelta lo que tenga guardado. */
    @Synchronized
    fun stop() {
        done = true
        pool.clear()
    }

    private fun wanted(): Int = config.livenessFrames.coerceIn(1, FramePool.MAX_LIVENESS_FRAMES)

    private fun faceStats(frame: Bitmap, face: FaceBox): ImageStats {
        val left = face.left.toInt().coerceIn(0, frame.width - 1)
        val top = face.top.toInt().coerceIn(0, frame.height - 1)
        val width = face.width.toInt().coerceIn(1, frame.width - left)
        val height = face.height.toInt().coerceIn(1, frame.height - top)
        val crop = Bitmap.createBitmap(frame, left, top, width, height)
        val small = Bitmap.createScaledBitmap(crop, STATS_SIZE, STATS_SIZE, true)
        val pixels = IntArray(STATS_SIZE * STATS_SIZE)
        small.getPixels(pixels, 0, STATS_SIZE, 0, 0, STATS_SIZE, STATS_SIZE)
        if (small !== crop) small.recycle()
        if (crop !== frame) crop.recycle()
        return ImageStats.from(pixels, STATS_SIZE, STATS_SIZE)
    }

    private companion object {
        /** Umbral del detector; la confianza mínima real la deciden las reglas. */
        const val DETECTION_THRESHOLD = 0.5f
        const val STATS_SIZE = 112
    }
}
