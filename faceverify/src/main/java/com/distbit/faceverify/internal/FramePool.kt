package com.distbit.faceverify.internal

/** Un cuadro de la ráfaga, ya comprimido. */
internal class FrameCandidate(
    val jpeg: ByteArray,
    /** Calificación de [QualityGate.score]. */
    val score: Float,
    /** Ancho del rostro entre ancho de la imagen: más grande es más cerca de la cámara. */
    val faceRatio: Float,
    val atMs: Long,
)

/** Lo que se envía: varios cuadros para la prueba de vida y la mejor foto para la 1:1. */
internal class FrameSelection(
    /** Ordenados del rostro más chico al más grande: el último es el más cercano (cuadro de control). */
    val livenessFrames: List<ByteArray>,
    /** El cuadro con mejor calificación. */
    val verifyFrame: ByteArray,
) {
    val uploadBytes: Int get() = livenessFrames.sumOf { it.size } + verifyFrame.size
}

/**
 * Guarda los mejores cuadros de la ráfaga (como JPEG, así ocupa poca memoria) y decide
 * cuándo ya hay suficientes. No depende de Android para poder probarlo en la JVM.
 */
internal class FramePool(
    private val capacity: Int = 8,
) {
    private val items = mutableListOf<FrameCandidate>()

    /** Momento del primer cuadro aceptado, o -1. */
    var firstAtMs = -1L
        private set

    /** Momento del último cuadro aceptado, o -1. */
    var lastAtMs = -1L
        private set

    val size: Int get() = items.size

    /** ¿Ya pasó la separación mínima para aceptar otro cuadro? */
    fun canAccept(nowMs: Long, minSpacingMs: Long): Boolean =
        lastAtMs < 0 || nowMs - lastAtMs >= minSpacingMs

    fun offer(candidate: FrameCandidate) {
        if (firstAtMs < 0) firstAtMs = candidate.atMs
        lastAtMs = candidate.atMs
        items += candidate
        if (items.size > capacity) items.remove(items.minBy { it.score })
    }

    /**
     * ¿Ya se puede enviar? Sí cuando hay [wanted] cuadros y la ráfaga duró [windowMs], o
     * cuando pasó [maxWindowMs] desde el primer cuadro y hay al menos uno.
     */
    fun isReady(nowMs: Long, wanted: Int, windowMs: Long, maxWindowMs: Long): Boolean {
        if (firstAtMs < 0 || items.isEmpty()) return false
        val elapsed = nowMs - firstAtMs
        return (items.size >= wanted && elapsed >= windowMs) || elapsed >= maxWindowMs
    }

    /** Los [wanted] mejores para la prueba de vida (el más cercano al final) y el mejor para la 1:1. */
    fun select(wanted: Int): FrameSelection {
        check(items.isNotEmpty()) { "La ráfaga está vacía" }
        val best = items.sortedByDescending { it.score }
        val chosen = best.take(wanted.coerceIn(1, MAX_LIVENESS_FRAMES))
        return FrameSelection(
            livenessFrames = chosen.sortedBy { it.faceRatio }.map { it.jpeg },
            verifyFrame = best.first().jpeg,
        )
    }

    fun clear() {
        items.clear()
        firstAtMs = -1L
        lastAtMs = -1L
    }

    companion object {
        /** Límite de face_id por envío. */
        const val MAX_LIVENESS_FRAMES = 8
    }
}
