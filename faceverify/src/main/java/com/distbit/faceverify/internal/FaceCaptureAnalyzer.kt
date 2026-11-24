package com.distbit.faceverify.internal

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.distbit.faceverify.QualityThresholds

/**
 * Revisa cada cuadro de la cámara frontal (sin mostrarla) y entrega una foto cuando
 * [QualityThresholds.stableFrames] cuadros seguidos pasan el control de calidad.
 * De esos cuadros entrega el más nítido.
 */
internal class FaceCaptureAnalyzer(
    private val thresholds: QualityThresholds,
    private val listener: Listener,
) : ImageAnalysis.Analyzer {

    interface Listener {
        /** Cuadro rechazado. Se llama desde el hilo de análisis. */
        fun onIssue(issue: QualityIssue)

        /** Foto lista; el receptor es dueño del bitmap. Se llama desde el hilo de análisis. */
        fun onCaptured(frame: Bitmap)

        /** Error al procesar un cuadro. */
        fun onAnalyzerError(error: Throwable)
    }

    private var startedAt = -1L
    private var okStreak = 0
    private var best: Bitmap? = null
    private var bestSharpness = -1f
    private var done = false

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
            val face = NativeFaceDetector.detect(frame, DETECTION_THRESHOLD)
                .maxByOrNull { it.width * it.height }
            var issue = QualityGate.checkGeometry(face, frame.width, frame.height, thresholds)
            var stats: ImageStats? = null
            if (issue == null && face != null) {
                stats = faceStats(frame, face)
                issue = QualityGate.checkImage(stats, thresholds)
            }

            if (issue != null || stats == null) {
                resetStreak()
                frame.recycle()
                listener.onIssue(issue ?: QualityIssue.NO_FACE)
                return
            }

            okStreak++
            if (stats.sharpness > bestSharpness) {
                best?.recycle()
                best = frame
                bestSharpness = stats.sharpness
            } else {
                frame.recycle()
            }

            if (okStreak >= thresholds.stableFrames) {
                val captured = best ?: return
                best = null
                done = true
                listener.onCaptured(captured)
            }
        } catch (e: Throwable) {
            frame.recycle()
            listener.onAnalyzerError(e)
        }
    }

    /** Deja de analizar y libera lo que tenga guardado. */
    @Synchronized
    fun stop() {
        done = true
        resetStreak()
    }

    private fun resetStreak() {
        okStreak = 0
        best?.recycle()
        best = null
        bestSharpness = -1f
    }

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
        /** Umbral del detector; la confianza mínima real la decide [QualityThresholds]. */
        const val DETECTION_THRESHOLD = 0.5f
        const val STATS_SIZE = 112
    }
}
