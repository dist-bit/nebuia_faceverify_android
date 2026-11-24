package com.distbit.faceverify

import com.distbit.faceverify.internal.FaceVerifyApi
import com.distbit.faceverify.internal.FrameSelection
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
    private val nonces = AtomicInteger()

    private fun jpeg(tag: Int) = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), tag.toByte())
    private val selection = FrameSelection(listOf(jpeg(1), jpeg(2), jpeg(3)), jpeg(2))

    @Before fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After fun tearDown() = server.shutdown()

    private fun serve(handler: (RecordedRequest) -> MockResponse) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request to request.body.readUtf8()
                if (request.path == "/v1/liveness/nonce") {
                    return json(200, """{"nonce":"n${nonces.incrementAndGet()}","expires_in":120}""")
                }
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

    private val liveOk = """{"frames":3,"valid":3,"votes":{"live":3,"spoof":0},"live":true}"""
    private val matchOk = """{"match":true,"similarity":0.9,"is_spoof":false}"""

    private fun count(body: String, needle: String) = body.windowed(needle.length).count { it == needle }

    @Test fun `pide nonce, manda los cuadros a prueba de vida y la mejor foto a 1-1`() = runBlocking {
        serve {
            when (it.path) {
                "/v1/liveness-batch" -> json(200, liveOk)
                "/v1/faces/verify" -> json(200, matchOk)
                else -> MockResponse().setResponseCode(404)
            }
        }
        val cfg = config()
        val outcome = FaceVerifyApi(cfg, retryBaseDelayMs = 1).run(selection, request(cfg))

        assertEquals(200, outcome.liveness.httpStatus)
        assertEquals(3, outcome.liveness.frames)
        assertEquals(200, outcome.match!!.httpStatus)

        val nonceReq = requests.single { it.first.path == "/v1/liveness/nonce" }
        val batch = requests.single { it.first.path == "/v1/liveness-batch" }
        val verify = requests.single { it.first.path == "/v1/faces/verify" }
        for ((req, _) in listOf(nonceReq, batch, verify)) {
            assertEquals("Bearer tok-123", req.getHeader("Authorization"))
        }
        // Tres cuadros en el campo "images", con el nonce que dio el servidor.
        assertEquals(3, count(batch.second, """name="images""""))
        assertTrue(batch.second.contains("""name="nonce"""") && batch.second.contains("n1"))
        assertTrue(!batch.second.contains("""name="id""""))
        // La 1:1 lleva una sola foto en "image" y el id del cliente.
        assertEquals(1, count(verify.second, """name="image"; filename="face.jpg""""))
        assertTrue(verify.second.contains("""name="id"""") && verify.second.contains("cliente_42"))
        for ((_, body) in listOf(batch, verify)) {
            assertTrue(body.contains("""name="operation_id"""") && body.contains("op-1"))
            assertTrue(body.contains("""name="canal""""))
        }
    }

    @Test fun `al reintentar la prueba de vida pide un nonce nuevo`() = runBlocking {
        val calls = AtomicInteger()
        serve {
            when {
                it.path == "/v1/liveness-batch" && calls.incrementAndGet() < 3 -> json(503, """{"error":"busy"}""")
                it.path == "/v1/liveness-batch" -> json(200, liveOk)
                else -> json(200, matchOk)
            }
        }
        val cfg = config()
        val outcome = FaceVerifyApi(cfg, retryBaseDelayMs = 1).run(selection, request(cfg))
        assertEquals(200, outcome.liveness.httpStatus)
        assertEquals(3, outcome.liveness.attempts)
        val usedNonces = requests.filter { it.first.path == "/v1/liveness-batch" }
            .map { Regex("n\\d+").find(it.second.substringAfter("""name="nonce""""))!!.value }
        assertEquals(listOf("n1", "n2", "n3"), usedNonces)
    }

    @Test fun `si falla el nonce no se envian los cuadros`() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request to request.body.readUtf8()
                return if (request.path == "/v1/liveness/nonce") json(401, """{"error":"unauthorized"}""")
                else json(200, matchOk)
            }
        }
        val cfg = config()
        val outcome = FaceVerifyApi(cfg, retryBaseDelayMs = 1).run(selection, request(cfg))
        assertEquals(401, outcome.liveness.httpStatus)
        assertTrue(outcome.liveness.error!!.startsWith("nonce"))
        assertTrue(requests.none { it.first.path == "/v1/liveness-batch" })
    }

    @Test fun `sin nonceUrl no pide nonce`() = runBlocking {
        serve { if (it.path == "/v1/liveness-batch") json(200, liveOk) else json(200, matchOk) }
        val cfg = config().copy(nonceUrl = null)
        FaceVerifyApi(cfg, retryBaseDelayMs = 1).run(selection, request(cfg))
        assertTrue(requests.none { it.first.path == "/v1/liveness/nonce" })
        assertTrue(!requests.single { it.first.path == "/v1/liveness-batch" }.second.contains("""name="nonce""""))
    }

    @Test fun `no reintenta 4xx`() = runBlocking {
        serve { if (it.path == "/v1/liveness-batch") json(200, liveOk) else json(404, """{"error":"face not found"}""") }
        val cfg = config()
        val outcome = FaceVerifyApi(cfg, retryBaseDelayMs = 1).run(selection, request(cfg))
        assertEquals(404, outcome.match!!.httpStatus)
        assertEquals(1, outcome.match!!.attempts)
    }

    @Test fun `modo secuencial no llama 1-1 si hay suplantacion`() = runBlocking {
        serve { json(200, """{"frames":3,"valid":3,"votes":{"live":0,"spoof":3},"live":false,"reason":"spoof"}""") }
        val cfg = config(parallel = false)
        val outcome = FaceVerifyApi(cfg, retryBaseDelayMs = 1).run(selection, request(cfg))
        assertNull(outcome.match)
        assertEquals(listOf("/v1/liveness/nonce", "/v1/liveness-batch"), requests.map { it.first.path })
    }

    @Test fun `sin servidor es error de red tras los reintentos`() = runBlocking {
        val cfg = FaceVerifyConfig.forFaceId("http://127.0.0.1:1", "t").copy(connectTimeoutMs = 300)
        val outcome = FaceVerifyApi(cfg, retryBaseDelayMs = 1).run(selection, request(cfg))
        assertNull(outcome.liveness.httpStatus)
        assertEquals(cfg.maxRetries + 1, outcome.liveness.attempts)
        assertNull(outcome.match!!.httpStatus)
    }

    @Test fun `toString no expone el token`() {
        val text = config().toString()
        assertTrue(text, !text.contains("tok-123"))
    }
}
