package com.distbit.faceverify

import com.distbit.faceverify.internal.FaceVerifyApi
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

class FaceVerifyApiTest {

    private lateinit var server: MockWebServer
    private val requests = CopyOnWriteArrayList<Pair<RecordedRequest, String>>()
    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3)

    @Before fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After fun tearDown() = server.shutdown()

    private fun serve(handler: (RecordedRequest) -> MockResponse) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request to request.body.readUtf8()
                return handler(request)
            }
        }
    }

    private fun config(parallel: Boolean = true) =
        FaceVerifyConfig.forFaceId(server.url("/").toString(), "tok-123")
            .copy(parallelRequests = parallel, extraFields = mapOf("canal" to "app"))

    private fun request(config: FaceVerifyConfig) =
        FaceVerifyRequest("cliente_42", config, operationId = "op-1", operationType = "transferencia")

    private fun json(code: Int, body: String) =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    @Test fun `manda las dos llamadas con imagen, id, campos y token`() = runBlocking {
        serve {
            when (it.path) {
                "/v1/spoofing" -> json(200, """{"is_spoof":false,"detail":"LIVE"}""")
                "/v1/faces/verify" -> json(200, """{"match":true,"similarity":0.9,"is_spoof":false}""")
                else -> MockResponse().setResponseCode(404)
            }
        }
        val cfg = config()
        val outcome = FaceVerifyApi(cfg, retryBaseDelayMs = 1).run(jpeg, request(cfg))

        assertEquals(200, outcome.liveness.httpStatus)
        assertEquals(200, outcome.match!!.httpStatus)
        assertEquals(2, requests.size)

        val spoof = requests.single { it.first.path == "/v1/spoofing" }
        val verify = requests.single { it.first.path == "/v1/faces/verify" }
        for ((req, body) in listOf(spoof, verify)) {
            assertEquals("Bearer tok-123", req.getHeader("Authorization"))
            assertTrue(req.getHeader("Content-Type")!!.startsWith("multipart/form-data"))
            assertTrue(body.contains("""name="image"; filename="face.jpg""""))
            assertTrue(body.contains("""name="operation_id"""") && body.contains("op-1"))
            assertTrue(body.contains("""name="operation_type"""") && body.contains("transferencia"))
            assertTrue(body.contains("""name="canal""""))
        }
        // Solo la llamada 1:1 lleva el id del cliente.
        assertTrue(verify.second.contains("""name="id"""") && verify.second.contains("cliente_42"))
        assertTrue(!spoof.second.contains("""name="id""""))
    }

    @Test fun `reintenta 5xx y luego responde`() = runBlocking {
        val calls = AtomicInteger()
        serve {
            if (it.path == "/v1/spoofing" && calls.incrementAndGet() < 3) json(503, """{"error":"busy"}""")
            else if (it.path == "/v1/spoofing") json(200, """{"is_spoof":false}""")
            else json(200, """{"match":true,"similarity":0.8,"is_spoof":false}""")
        }
        val cfg = config()
        val outcome = FaceVerifyApi(cfg, retryBaseDelayMs = 1).run(jpeg, request(cfg))
        assertEquals(200, outcome.liveness.httpStatus)
        assertEquals(3, outcome.liveness.attempts)
    }

    @Test fun `no reintenta 4xx`() = runBlocking {
        serve { json(404, """{"error":"face not found"}""") }
        val cfg = config()
        val outcome = FaceVerifyApi(cfg, retryBaseDelayMs = 1).run(jpeg, request(cfg))
        assertEquals(404, outcome.match!!.httpStatus)
        assertEquals(1, outcome.match!!.attempts)
    }

    @Test fun `modo secuencial no llama 1-1 si hay suplantacion`() = runBlocking {
        serve { json(200, """{"is_spoof":true,"detail":"SPOOF"}""") }
        val cfg = config(parallel = false)
        val outcome = FaceVerifyApi(cfg, retryBaseDelayMs = 1).run(jpeg, request(cfg))
        assertNull(outcome.match)
        assertEquals(listOf("/v1/spoofing"), requests.map { it.first.path })
    }

    @Test fun `sin servidor es error de red tras los reintentos`() = runBlocking {
        val cfg = FaceVerifyConfig.forFaceId("http://127.0.0.1:1", "t").copy(connectTimeoutMs = 300)
        val outcome = FaceVerifyApi(cfg, retryBaseDelayMs = 1).run(jpeg, request(cfg))
        assertNull(outcome.liveness.httpStatus)
        assertEquals(cfg.maxRetries + 1, outcome.liveness.attempts)
    }

    @Test fun `toString no expone el token`() {
        val text = config().toString()
        assertTrue(text, !text.contains("tok-123"))
    }
}
