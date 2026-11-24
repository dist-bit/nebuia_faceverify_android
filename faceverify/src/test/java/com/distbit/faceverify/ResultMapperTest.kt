package com.distbit.faceverify

import com.distbit.faceverify.internal.HttpOutcome
import com.distbit.faceverify.internal.ResultMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResultMapperTest {

    private fun ok(body: String, frames: Int = 1) = HttpOutcome(200, body, null, 10, 1, frames)
    private fun http(code: Int, body: String) = HttpOutcome(code, body, null, 10, 1)
    private val noResponse = HttpOutcome(null, null, "timeout", 10, 3)

    // Prueba de vida con varios cuadros (/v1/liveness-batch).
    private val live = ok("""{"frames":3,"valid":3,"votes":{"live":3,"spoof":0},"min_sim":0.81,"live":true}""", 3)
    private val spoof = ok("""{"frames":3,"valid":3,"votes":{"live":1,"spoof":2},"live":false,"reason":"spoof"}""", 3)
    private val swapped = ok("""{"frames":3,"valid":3,"votes":{"live":3,"spoof":0},"min_sim":0.1,"live":false,"reason":"mismatch"}""", 3)
    private val unclear = ok("""{"frames":2,"valid":2,"votes":{"live":1,"spoof":1},"live":false,"reason":"unclear"}""", 2)
    private val noFaceBatch = ok("""{"frames":3,"valid":0,"votes":{"live":0,"spoof":0},"live":false,"reason":"no_face"}""", 3)

    private val match = ok("""{"id":"u1","similarity":0.92,"match":true,"is_spoof":false,"spoof_detail":"LIVE"}""")
    private val mismatch = ok("""{"id":"u1","similarity":0.12,"match":false,"is_spoof":false}""")

    @Test fun `vivo y coincide es aprobado`() {
        assertEquals(FaceVerifyStatus.APPROVED, ResultMapper.status(live, match))
        assertNull(ResultMapper.message(FaceVerifyStatus.APPROVED, live, match))
    }

    @Test fun `vivo y no coincide es rechazo por rostro distinto`() {
        assertEquals(FaceVerifyStatus.REJECTED_MISMATCH, ResultMapper.status(live, mismatch))
    }

    @Test fun `mayoria de suplantacion manda aunque 1-1 coincida`() {
        assertEquals(FaceVerifyStatus.REJECTED_SPOOF, ResultMapper.status(spoof, match))
        val msg = ResultMapper.message(FaceVerifyStatus.REJECTED_SPOOF, spoof, match)!!
        assertTrue(msg, msg.contains("spoof") && msg.contains("suplantación=2"))
    }

    @Test fun `cuadros de personas distintas es suplantacion`() {
        assertEquals(FaceVerifyStatus.REJECTED_SPOOF, ResultMapper.status(swapped, match))
    }

    @Test fun `suplantacion manda aunque 1-1 falle por red`() {
        assertEquals(FaceVerifyStatus.REJECTED_SPOOF, ResultMapper.status(spoof, noResponse))
    }

    @Test fun `empate en la votacion es inconcluso`() {
        assertEquals(FaceVerifyStatus.INCONCLUSIVE, ResultMapper.status(unclear, match))
    }

    @Test fun `ningun cuadro con rostro es sin rostro`() {
        assertEquals(FaceVerifyStatus.NO_FACE, ResultMapper.status(noFaceBatch, match))
    }

    @Test fun `lee votos y cuadros`() {
        val l = ResultMapper.liveness(spoof)
        assertEquals(false, l.live)
        assertEquals("spoof", l.reason)
        assertEquals(1, l.liveVotes)
        assertEquals(2, l.spoofVotes)
        assertEquals(3, l.framesSent)
    }

    @Test fun `tambien entiende la prueba de vida de un cuadro`() {
        val single = ok("""{"is_spoof":false,"detail":"LIVE  spoof=0.021"}""")
        val l = ResultMapper.liveness(single)
        assertEquals(true, l.live)
        assertNull(l.reason)
        assertEquals("LIVE  spoof=0.021", l.detail)
        assertEquals(FaceVerifyStatus.APPROVED, ResultMapper.status(single, match))
        val singleSpoof = ok("""{"is_spoof":true,"detail":"SPOOF"}""")
        assertEquals("spoof", ResultMapper.liveness(singleSpoof).reason)
        assertEquals(FaceVerifyStatus.REJECTED_SPOOF, ResultMapper.status(singleSpoof, match))
    }

    @Test fun `422 de suplantacion en 1-1 es rechazo por suplantacion`() {
        val verify = http(422, """{"error":"spoofing detected: SPOOF  spoof=0.982"}""")
        assertEquals(FaceVerifyStatus.REJECTED_SPOOF, ResultMapper.status(live, verify))
    }

    @Test fun `422 sin rostro en 1-1`() {
        val verify = http(422, """{"error":"no face detected in image"}""")
        assertEquals(FaceVerifyStatus.NO_FACE, ResultMapper.status(live, verify))
    }

    @Test fun `404 con JSON es cliente sin registro`() {
        val verify = http(404, """{"error":"face not found: u1"}""")
        assertEquals(FaceVerifyStatus.NOT_ENROLLED, ResultMapper.status(live, verify))
    }

    @Test fun `404 sin JSON es URL mal configurada`() {
        val verify = http(404, "404 page not found")
        assertEquals(FaceVerifyStatus.SERVER_ERROR, ResultMapper.status(live, verify))
    }

    @Test fun `401 es error de autenticacion, tambien con nonce invalido`() {
        val nonce = HttpOutcome(401, """{"error":"invalid, expired, or already-used nonce"}""", null, 10, 1, 3)
        assertEquals(FaceVerifyStatus.AUTH_ERROR, ResultMapper.status(nonce, match))
    }

    @Test fun `nonce sin campo es error del servidor`() {
        val badNonce = HttpOutcome(0, "{}", "nonce: la respuesta no trae el campo nonce", 10, 1, 3)
        assertEquals(FaceVerifyStatus.SERVER_ERROR, ResultMapper.status(badNonce, match))
        val msg = ResultMapper.message(FaceVerifyStatus.SERVER_ERROR, badNonce, match)!!
        assertTrue(msg, msg.contains("nonce"))
    }

    @Test fun `sin respuesta es error de red`() {
        assertEquals(FaceVerifyStatus.NETWORK_ERROR, ResultMapper.status(live, noResponse))
        val msg = ResultMapper.message(FaceVerifyStatus.NETWORK_ERROR, live, noResponse)!!
        assertTrue(msg, msg.contains("1:1: sin respuesta (timeout)"))
    }

    @Test fun `500 es error del servidor`() {
        assertEquals(FaceVerifyStatus.SERVER_ERROR, ResultMapper.status(http(500, "boom"), match))
    }

    @Test fun `respuesta sin veredicto es error del servidor`() {
        assertEquals(FaceVerifyStatus.SERVER_ERROR, ResultMapper.status(ok("""{"ok":true}"""), match))
    }

    @Test fun `modo secuencial sin llamada 1-1`() {
        assertEquals(FaceVerifyStatus.REJECTED_SPOOF, ResultMapper.status(spoof, null))
        assertEquals(FaceVerifyStatus.SERVER_ERROR, ResultMapper.status(live, null))
        assertTrue(ResultMapper.livenessPassed(live))
        assertTrue(!ResultMapper.livenessPassed(unclear))
    }
}
