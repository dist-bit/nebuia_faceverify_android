package com.distbit.faceverify.internal

import com.distbit.faceverify.QualityThresholds
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max

/** Por qué un cuadro no entra a la ráfaga. Solo se usa internamente (nunca se le muestra al cliente). */
internal enum class QualityIssue { NO_FACE, TOO_FAR, TOO_CLOSE, OFF_CENTER, TOO_DARK, TOO_BRIGHT, BLURRY }

/** Brillo y nitidez de un recorte del rostro. */
internal data class ImageStats(
    /** Luminancia promedio, 0-255. */
    val brightness: Float,
    /** Varianza del laplaciano: más alto es más nítido. */
    val sharpness: Float,
) {
    companion object {
        /** [argb]: pixeles como los da `Bitmap.getPixels`, de una imagen de [width] x [height]. */
        fun from(argb: IntArray, width: Int, height: Int): ImageStats {
            require(width >= 3 && height >= 3 && argb.size >= width * height)
            val n = width * height
            val luma = FloatArray(n)
            var sum = 0.0
            for (i in 0 until n) {
                val p = argb[i]
                val y = 0.299f * ((p shr 16) and 0xFF) + 0.587f * ((p shr 8) and 0xFF) + 0.114f * (p and 0xFF)
                luma[i] = y
                sum += y
            }
            var lapSum = 0.0
            var lapSq = 0.0
            var count = 0
            for (row in 1 until height - 1) {
                for (col in 1 until width - 1) {
                    val i = row * width + col
                    val lap = luma[i - 1] + luma[i + 1] + luma[i - width] + luma[i + width] - 4f * luma[i]
                    lapSum += lap
                    lapSq += lap * lap
                    count++
                }
            }
            val mean = lapSum / count
            return ImageStats((sum / n).toFloat(), (lapSq / count - mean * mean).toFloat())
        }
    }
}

/**
 * Reglas para que un cuadro entre a la ráfaga, y su calificación.
 * En modo relajado se aceptan rostros más chicos, menos centrados, con menos luz o nitidez.
 */
internal object QualityGate {

    private const val RELAXED_CONFIDENCE = 0.7f
    private const val RELAXED_SIZE_FACTOR = 0.6f
    private const val RELAXED_CENTER_OFFSET = 0.40f
    private const val RELAXED_BRIGHTNESS_MARGIN = 20f
    private const val RELAXED_SHARPNESS_FACTOR = 0.5f

    /** Margen (fracción del lado) para considerar que el rostro toca el borde y quedó cortado. */
    private const val EDGE_MARGIN = 0.01f

    fun checkGeometry(
        face: FaceBox?,
        frameWidth: Int,
        frameHeight: Int,
        t: QualityThresholds,
        relaxed: Boolean = false,
    ): QualityIssue? {
        val minConfidence = if (relaxed) minOf(t.minFaceConfidence, RELAXED_CONFIDENCE) else t.minFaceConfidence
        if (face == null || face.score < minConfidence) return QualityIssue.NO_FACE

        val ratio = face.width / frameWidth
        val minRatio = if (relaxed) t.minFaceWidthRatio * RELAXED_SIZE_FACTOR else t.minFaceWidthRatio
        if (ratio < minRatio) return QualityIssue.TOO_FAR
        if (ratio > t.maxFaceWidthRatio) return QualityIssue.TOO_CLOSE

        // Un rostro cortado por el borde no sirve aunque el centro esté bien.
        val mx = frameWidth * EDGE_MARGIN
        val my = frameHeight * EDGE_MARGIN
        if (face.left < mx || face.top < my || face.right > frameWidth - mx || face.bottom > frameHeight - my) {
            return QualityIssue.OFF_CENTER
        }

        val maxOffset = if (relaxed) max(t.maxCenterOffset, RELAXED_CENTER_OFFSET) else t.maxCenterOffset
        val dx = abs(face.centerX - frameWidth / 2f) / frameWidth
        val dy = abs(face.centerY - frameHeight / 2f) / frameHeight
        if (dx > maxOffset || dy > maxOffset) return QualityIssue.OFF_CENTER
        return null
    }

    fun checkImage(stats: ImageStats, t: QualityThresholds, relaxed: Boolean = false): QualityIssue? {
        val margin = if (relaxed) RELAXED_BRIGHTNESS_MARGIN else 0f
        val minSharpness = if (relaxed) t.minSharpness * RELAXED_SHARPNESS_FACTOR else t.minSharpness
        return when {
            stats.brightness < t.minBrightness - margin -> QualityIssue.TOO_DARK
            stats.brightness > t.maxBrightness + margin -> QualityIssue.TOO_BRIGHT
            stats.sharpness < minSharpness -> QualityIssue.BLURRY
            else -> null
        }
    }

    /**
     * Calificación para elegir los mejores cuadros de la ráfaga: nitidez (con rendimientos
     * decrecientes) ponderada por qué tan centrado está el rostro, qué tan cerca está de un
     * tamaño cómodo y la confianza del detector. Solo sirve para comparar cuadros entre sí.
     */
    fun score(face: FaceBox, frameWidth: Int, frameHeight: Int, stats: ImageStats): Float {
        val dx = abs(face.centerX - frameWidth / 2f) / frameWidth
        val dy = abs(face.centerY - frameHeight / 2f) / frameHeight
        val centered = (1f - max(dx, dy) / 0.5f).coerceIn(0.1f, 1f)
        val ratio = face.width / frameWidth
        val size = (1f - abs(ratio - IDEAL_FACE_RATIO) / IDEAL_FACE_RATIO).coerceIn(0.2f, 1f)
        val sharp = ln(1f + stats.sharpness.coerceAtLeast(0f))
        return sharp * centered * size * face.score
    }

    private const val IDEAL_FACE_RATIO = 0.42f
}
