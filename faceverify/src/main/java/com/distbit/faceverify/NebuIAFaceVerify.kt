package com.distbit.faceverify

import android.content.Context
import androidx.annotation.WorkerThread
import com.distbit.faceverify.internal.NativeFaceDetector

/** Utilidades generales de la librería. La verificación se abre con [FaceVerifyContract]. */
object NebuIAFaceVerify {

    /** Versión de la librería. */
    @JvmStatic
    val version: String = BuildConfig.SDK_VERSION

    /**
     * Carga el detector de rostro antes de la primera verificación (opcional).
     * Ahorra unos milisegundos al abrir la pantalla. Llamar fuera del hilo principal.
     */
    @JvmStatic
    @WorkerThread
    fun preload(context: Context): Boolean = NativeFaceDetector.ensureLoaded(context)
}
