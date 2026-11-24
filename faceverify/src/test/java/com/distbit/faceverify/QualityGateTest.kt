package com.distbit.faceverify

import com.distbit.faceverify.internal.FaceBox
import com.distbit.faceverify.internal.ImageStats
import com.distbit.faceverify.internal.QualityGate
import com.distbit.faceverify.internal.QualityIssue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QualityGateTest {

    private val t = QualityThresholds()
    private val w = 720
    private val h = 1280

    private fun gray(v: Int) = (0xFF shl 24) or (v shl 16) or (v shl 8) or v

    private fun face(widthRatio: Float, shiftX: Float = 0f, score: Float = 0.95f): FaceBox {
        val fw = w * widthRatio
        val fh = fw * 1.25f
        val cx = w / 2f + w * shiftX
        return FaceBox(cx - fw / 2, h / 2f - fh / 2, cx + fw / 2, h / 2f + fh / 2, score)
    }

    @Test fun `rostro centrado y de buen tamano pasa`() {
        assertNull(QualityGate.checkGeometry(face(0.4f), w, h, t))
    }

    @Test fun `sin rostro o con poca confianza`() {
        assertEquals(QualityIssue.NO_FACE, QualityGate.checkGeometry(null, w, h, t))
        assertEquals(QualityIssue.NO_FACE, QualityGate.checkGeometry(face(0.4f, score = 0.6f), w, h, t))
    }

    @Test fun `muy lejos y muy cerca`() {
        assertEquals(QualityIssue.TOO_FAR, QualityGate.checkGeometry(face(0.1f), w, h, t))
        assertEquals(QualityIssue.TOO_CLOSE, QualityGate.checkGeometry(face(0.95f), w, h, t))
    }

    @Test fun `fuera de centro`() {
        assertEquals(QualityIssue.OFF_CENTER, QualityGate.checkGeometry(face(0.3f, shiftX = 0.3f), w, h, t))
    }

    @Test fun `rostro cortado por el borde no sirve`() {
        assertEquals(QualityIssue.OFF_CENTER, QualityGate.checkGeometry(face(0.6f, shiftX = 0.22f), w, h, t, relaxed = true))
    }

    @Test fun `modo relajado acepta rostro mas chico, menos centrado y menos nitido`() {
        val far = face(0.16f)
        assertEquals(QualityIssue.TOO_FAR, QualityGate.checkGeometry(far, w, h, t))
        assertNull(QualityGate.checkGeometry(far, w, h, t, relaxed = true))

        val aside = face(0.3f, shiftX = 0.3f)
        assertNull(QualityGate.checkGeometry(aside, w, h, t, relaxed = true))

        val soft = ImageStats(120f, 10f)
        assertEquals(QualityIssue.BLURRY, QualityGate.checkImage(soft, t))
        assertNull(QualityGate.checkImage(soft, t, relaxed = true))

        val dim = ImageStats(45f, 500f)
        assertEquals(QualityIssue.TOO_DARK, QualityGate.checkImage(dim, t))
        assertNull(QualityGate.checkImage(dim, t, relaxed = true))
    }

    @Test fun `imagen uniforme tiene nitidez cero y su brillo`() {
        val stats = ImageStats.from(IntArray(16 * 16) { gray(100) }, 16, 16)
        assertEquals(100f, stats.brightness, 0.5f)
        assertEquals(0f, stats.sharpness, 0.001f)
        assertEquals(QualityIssue.BLURRY, QualityGate.checkImage(stats, t))
    }

    @Test fun `tablero de ajedrez es nitido`() {
        val size = 16
        val px = IntArray(size * size) { i -> if ((i % size + i / size) % 2 == 0) gray(60) else gray(190) }
        val stats = ImageStats.from(px, size, size)
        assertTrue(stats.sharpness > 1000f)
        assertNull(QualityGate.checkImage(stats, t))
    }

    @Test fun `oscuro y sobreexpuesto`() {
        assertEquals(QualityIssue.TOO_DARK, QualityGate.checkImage(ImageStats(20f, 500f), t))
        assertEquals(QualityIssue.TOO_BRIGHT, QualityGate.checkImage(ImageStats(240f, 500f), t))
    }

    @Test fun `la calificacion prefiere nitido, centrado y de buen tamano`() {
        val sharp = ImageStats(120f, 400f)
        val soft = ImageStats(120f, 40f)
        val centered = QualityGate.score(face(0.42f), w, h, sharp)
        assertTrue(centered > QualityGate.score(face(0.42f), w, h, soft))
        assertTrue(centered > QualityGate.score(face(0.42f, shiftX = 0.2f), w, h, sharp))
        assertTrue(centered > QualityGate.score(face(0.2f), w, h, sharp))
    }
}
