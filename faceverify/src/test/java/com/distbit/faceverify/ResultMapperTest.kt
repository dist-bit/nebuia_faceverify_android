package com.distbit.faceverify

import com.distbit.faceverify.internal.HttpOutcome
import com.distbit.faceverify.internal.ResultMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResultMapperTest {

    private fun ok(body: String) = HttpOutcome(200, body, null, 10, 1)
    private fun http(code: Int, body: String) = HttpOutcome(code, body, null, 10, 1)
    private val noResponse = HttpOutcome(null, null, "timeout", 10, 3)

    private val live = ok("""{"is_spoof":false,"detail":"LIVE  spoof=0.021"}""")
    private val spoof = ok("""{"is_spoof":true,"detail":"SPOOF  spoof=0.98"}""")
    private val match = ok("""{"id":"u1","similarity":0.92,"match":true,"is_spoof":false,"spoof_detail":"LIVE"}""")
    private val mismatch = ok("""{"id":"u1","similarity":0.12,"match":false,"is_spoof":false}""")

    @Test fun `vivo y coincide es aprobado`() {
        assertEquals(FaceVerifyStatus.APPROVED, ResultMapper.status(live, match))
        assertNull(ResultMapper.message(FaceVerifyStatus.APPROVED, live, match))
    }

    @Test fun `vivo y no coincide es rechazo por rostro distinto`() {
        assertEquals(FaceVerifyStatus.REJECTED_MISMATCH, ResultMapper.status(live, mismatch))
    }

    @Test fun `suplantacion en prueba de vida manda aunque 1-1 coincida`() {
        assertEquals(FaceVerifyStatus.REJECTED_SPOOF, ResultMapper.status(spoof, match))
    }

    @Test fun `suplantacion en prueba de vida manda aunque 1-1 falle por red`() {
        assertEquals(FaceVerifyStatus.REJECTED_SPOOF, ResultMapper.status(spoof, noResponse))
    }

    @Test fun `422 de suplantacion en 1-1 es rechazo por suplantacion`() {
        val verify = http(422, """{"error":"spoofing detected: SPOOF  spoof=0.982"}""")
        assertEquals(FaceVerifyStatus.REJECTED_SPOOF, ResultMapper.status(live, verify))
    }

    @Test fun `422 con reason spoof es suplantacion`() {
        val verify = http(422, """{"error":"rechazado","reason":"spoof"}""")
        assertEquals(FaceVerifyStatus.REJECTED_SPOOF, ResultMapper.status(live, verify))
    }

    @Test fun `422 sin rostro`() {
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

    @Test fun `401 es error de autenticacion`() {
        val l = http(401, """{"error":"unauthorized"}""")
        assertEquals(FaceVerifyStatus.AUTH_ERROR, ResultMapper.status(l, match))
    }

    @Test fun `sin respuesta es error de red`() {
        assertEquals(FaceVerifyStatus.NETWORK_ERROR, ResultMapper.status(live, noResponse))
        val msg = ResultMapper.message(FaceVerifyStatus.NETWORK_ERROR, live, noResponse)!!
        assertTrue(msg, msg.contains("1:1: sin respuesta (timeout)"))
    }

    @Test fun `500 es error del servidor`() {
        assertEquals(FaceVerifyStatus.SERVER_ERROR, ResultMapper.status(http(500, "boom"), match))
    }

    @Test fun `respuesta sin is_spoof es error del servidor`() {
        assertEquals(FaceVerifyStatus.SERVER_ERROR, ResultMapper.status(ok("""{"ok":true}"""), match))
    }

    @Test fun `modo secuencial sin llamada 1-1`() {
        assertEquals(FaceVerifyStatus.REJECTED_SPOOF, ResultMapper.status(spoof, null))
        assertEquals(FaceVerifyStatus.SERVER_ERROR, ResultMapper.status(live, null))
    }

    @Test fun `lee los campos de face_id`() {
        val l = ResultMapper.liveness(live)
        assertEquals(false, l.isSpoof)
        assertEquals("LIVE  spoof=0.021", l.detail)
        val m = ResultMapper.match(match)
        assertEquals(true, m.match)
        assertEquals(0.92, m.similarity!!, 1e-9)
        assertEquals("LIVE", m.detail)
    }
}
