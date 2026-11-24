package com.distbit.faceverify

import com.distbit.faceverify.internal.FrameCandidate
import com.distbit.faceverify.internal.FramePool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FramePoolTest {

    private fun candidate(id: Int, score: Float, faceRatio: Float, at: Long) =
        FrameCandidate(byteArrayOf(id.toByte()), score, faceRatio, at)

    private fun FramePool.ids(list: List<ByteArray>) = list.map { it[0].toInt() }

    @Test fun `respeta la separacion minima entre cuadros`() {
        val pool = FramePool()
        assertTrue(pool.canAccept(1_000, 150))
        pool.offer(candidate(1, 1f, 0.4f, 1_000))
        assertFalse(pool.canAccept(1_100, 150))
        assertTrue(pool.canAccept(1_150, 150))
    }

    @Test fun `esta lista con suficientes cuadros despues de la ventana`() {
        val pool = FramePool()
        pool.offer(candidate(1, 1f, 0.4f, 1_000))
        pool.offer(candidate(2, 1f, 0.4f, 1_200))
        pool.offer(candidate(3, 1f, 0.4f, 1_400))
        assertFalse("ventana sin cumplir", pool.isReady(1_400, wanted = 3, windowMs = 1_200, maxWindowMs = 5_000))
        assertTrue(pool.isReady(2_200, wanted = 3, windowMs = 1_200, maxWindowMs = 5_000))
    }

    @Test fun `con pocos cuadros espera hasta la ventana maxima y envia lo que hay`() {
        val pool = FramePool()
        assertFalse(pool.isReady(99_000, wanted = 3, windowMs = 1_200, maxWindowMs = 5_000))
        pool.offer(candidate(1, 1f, 0.4f, 1_000))
        assertFalse(pool.isReady(3_000, wanted = 3, windowMs = 1_200, maxWindowMs = 5_000))
        assertTrue(pool.isReady(6_000, wanted = 3, windowMs = 1_200, maxWindowMs = 5_000))
        val sel = pool.select(3)
        assertEquals(1, sel.livenessFrames.size)
        assertEquals(1, sel.verifyFrame[0].toInt())
    }

    @Test fun `elige los mejores, el mas cercano al final y el mejor para 1-1`() {
        val pool = FramePool()
        pool.offer(candidate(1, 0.5f, 0.30f, 0))
        pool.offer(candidate(2, 0.9f, 0.45f, 200))
        pool.offer(candidate(3, 0.1f, 0.60f, 400))
        pool.offer(candidate(4, 0.7f, 0.35f, 600))
        pool.offer(candidate(5, 0.8f, 0.50f, 800))
        val sel = pool.select(3)
        // Mejores por calificación: 2 (0.9), 5 (0.8), 4 (0.7); ordenados por tamaño del rostro.
        assertEquals(listOf(4, 2, 5), pool.ids(sel.livenessFrames))
        assertEquals(2, sel.verifyFrame[0].toInt())
        assertEquals(4, sel.uploadBytes)
    }

    @Test fun `con capacidad llena descarta el peor`() {
        val pool = FramePool(capacity = 2)
        pool.offer(candidate(1, 0.2f, 0.4f, 0))
        pool.offer(candidate(2, 0.9f, 0.4f, 200))
        pool.offer(candidate(3, 0.5f, 0.4f, 400))
        assertEquals(2, pool.size)
        assertEquals(listOf(2, 3), pool.ids(pool.select(2).livenessFrames).sorted())
        assertEquals(2, pool.select(1).verifyFrame[0].toInt())
    }
}
