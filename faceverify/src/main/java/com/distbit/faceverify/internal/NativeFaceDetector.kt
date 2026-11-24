package com.distbit.faceverify.internal

import android.content.Context
import android.content.res.AssetManager
import android.graphics.Bitmap

/** Rostro detectado, en pixeles del cuadro. */
internal data class FaceBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val score: Float,
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
}

/** Puente con el detector de rostro en C++ (ncnn). Se carga una vez por proceso. */
internal object NativeFaceDetector {

    init {
        System.loadLibrary("nebuia_faceverify")
    }

    @Volatile
    private var loaded = false

    @Synchronized
    fun ensureLoaded(context: Context): Boolean {
        if (!loaded) loaded = nativeInit(context.applicationContext.assets)
        return loaded
    }

    /** Rostros con confianza de al menos [threshold]. El bitmap debe ser ARGB_8888. */
    fun detect(bitmap: Bitmap, threshold: Float): List<FaceBox> {
        if (!loaded) return emptyList()
        val flat = nativeDetect(bitmap, threshold) ?: return emptyList()
        return (0 until flat.size / 5).map { i ->
            FaceBox(flat[i * 5], flat[i * 5 + 1], flat[i * 5 + 2], flat[i * 5 + 3], flat[i * 5 + 4])
        }
    }

    private external fun nativeInit(assets: AssetManager): Boolean
    private external fun nativeDetect(bitmap: Bitmap, threshold: Float): FloatArray?
    private external fun nativeRelease()
}
