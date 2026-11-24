package com.distbit.faceverify.internal

import com.distbit.faceverify.QualityThresholds
import kotlin.math.abs

/** Por qué un cuadro no sirve todavía. Cada uno tiene su indicación para el cliente. */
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

/** Reglas del control de calidad. Regresa `null` cuando el cuadro sirve. */
internal object QualityGate {

    fun checkGeometry(face: FaceBox?, frameWidth: Int, frameHeight: Int, t: QualityThresholds): QualityIssue? {
        if (face == null || face.score < t.minFaceConfidence) return QualityIssue.NO_FACE
        val ratio = face.width / frameWidth
        if (ratio < t.minFaceWidthRatio) return QualityIssue.TOO_FAR
        if (ratio > t.maxFaceWidthRatio) return QualityIssue.TOO_CLOSE
        val dx = abs(face.centerX - frameWidth / 2f) / frameWidth
        val dy = abs(face.centerY - frameHeight / 2f) / frameHeight
        if (dx > t.maxCenterOffset || dy > t.maxCenterOffset) return QualityIssue.OFF_CENTER
        return null
    }

    fun checkImage(stats: ImageStats, t: QualityThresholds): QualityIssue? = when {
        stats.brightness < t.minBrightness -> QualityIssue.TOO_DARK
        stats.brightness > t.maxBrightness -> QualityIssue.TOO_BRIGHT
        stats.sharpness < t.minSharpness -> QualityIssue.BLURRY
        else -> null
    }
}
