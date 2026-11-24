package com.distbit.faceverify.demo

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Color
import android.os.Bundle
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.distbit.faceverify.FaceVerifyConfig
import com.distbit.faceverify.FaceVerifyContract
import com.distbit.faceverify.FaceVerifyRequest
import com.distbit.faceverify.FaceVerifyResult
import com.distbit.faceverify.FaceVerifyStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Simula una transferencia: al tocar "Transferir" se verifica el rostro del cliente y,
 * con el resultado, la operación se autoriza o no. Guarda una bitácora de cada intento
 * para el informe de pruebas de campo.
 */
class MainActivity : ComponentActivity() {

    private val prefs by lazy { getSharedPreferences("demo", MODE_PRIVATE) }

    private lateinit var serverUrl: EditText
    private lateinit var apiKey: EditText
    private lateinit var customerId: EditText
    private lateinit var parallel: CheckBox
    private lateinit var transfer: Button
    private lateinit var resultTitle: TextView
    private lateinit var resultDetail: TextView
    private lateinit var stats: TextView

    private val verify = registerForActivityResult(FaceVerifyContract()) { onVerified(it) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        serverUrl = findViewById(R.id.server_url)
        apiKey = findViewById(R.id.api_key)
        customerId = findViewById(R.id.customer_id)
        parallel = findViewById(R.id.parallel)
        transfer = findViewById(R.id.transfer)
        resultTitle = findViewById(R.id.result_title)
        resultDetail = findViewById(R.id.result_detail)
        stats = findViewById(R.id.stats)

        serverUrl.setText(prefs.getString(KEY_URL, ""))
        apiKey.setText(prefs.getString(KEY_API_KEY, ""))
        customerId.setText(prefs.getString(KEY_CUSTOMER, ""))
        parallel.isChecked = prefs.getBoolean(KEY_PARALLEL, true)

        transfer.setOnClickListener { startTransfer() }
        findViewById<Button>(R.id.copy_log).setOnClickListener { copyLog() }
        findViewById<Button>(R.id.clear_log).setOnClickListener {
            prefs.edit().remove(KEY_LOG).apply()
            renderStats()
        }
        renderStats()
    }

    private fun startTransfer() {
        val url = serverUrl.text.toString().trim()
        val key = apiKey.text.toString().trim()
        val customer = customerId.text.toString().trim()
        prefs.edit()
            .putString(KEY_URL, url)
            .putString(KEY_API_KEY, key)
            .putString(KEY_CUSTOMER, customer)
            .putBoolean(KEY_PARALLEL, parallel.isChecked)
            .apply()
        if (url.isEmpty() || key.isEmpty() || customer.isEmpty()) {
            Toast.makeText(this, "Completa los datos del servidor", Toast.LENGTH_SHORT).show()
            return
        }

        transfer.isEnabled = false
        showResult("Preparando…", Color.DKGRAY, "")
        lifecycleScope.launch {
            // Esto lo haría el backend del banco.
            val session = withContext(Dispatchers.IO) { runCatching { createSession(url, key) } }
            transfer.isEnabled = true
            val token = session.getOrElse {
                showResult("No se pudo crear la sesión", Color.RED, it.message.orEmpty())
                return@launch
            }
            val config = FaceVerifyConfig.forFaceId(url, token).copy(parallelRequests = parallel.isChecked)
            val folio = "TRF-" + SimpleDateFormat("yyMMdd-HHmmss", Locale.US).format(Date())
            showResult("", Color.DKGRAY, "")
            verify.launch(FaceVerifyRequest(customer, config, operationId = folio, operationType = "transferencia"))
        }
    }

    private fun onVerified(r: FaceVerifyResult) {
        appendLog(r.toLogJson())
        val (title, color) = when (r.status) {
            FaceVerifyStatus.APPROVED -> "Transferencia autorizada" to Color.rgb(46, 139, 87)
            FaceVerifyStatus.REJECTED_SPOOF -> "No autorizada: posible suplantación" to Color.RED
            FaceVerifyStatus.REJECTED_MISMATCH -> "No autorizada: el rostro no coincide" to Color.RED
            FaceVerifyStatus.NOT_ENROLLED -> "El cliente no tiene rostro registrado" to Color.RED
            FaceVerifyStatus.NO_FACE, FaceVerifyStatus.CAPTURE_TIMEOUT, FaceVerifyStatus.INCONCLUSIVE ->
                "No se pudo confirmar, intenta de nuevo" to Color.rgb(200, 120, 0)
            FaceVerifyStatus.CANCELLED -> "Verificación cancelada" to Color.DKGRAY
            FaceVerifyStatus.CAMERA_PERMISSION_DENIED -> "Sin permiso de cámara" to Color.RED
            FaceVerifyStatus.NETWORK_ERROR -> "Sin conexión con el servidor" to Color.RED
            FaceVerifyStatus.AUTH_ERROR -> "Sesión inválida o vencida" to Color.RED
            else -> "Error: ${r.status}" to Color.RED
        }
        val detail = buildString {
            appendLine("estado      ${r.status}")
            appendLine("folio       ${r.operationId}")
            r.match?.let { appendLine("1:1         match=${it.match} similitud=${it.similarity?.let { s -> "%.3f".format(s) }} http=${it.httpStatus} intentos=${it.attempts}") }
            r.liveness?.let {
                appendLine("vida        live=${it.live} motivo=${it.reason ?: "-"} cuadros=${it.framesSent} votos=${it.liveVotes ?: "-"}/${it.spoofVotes ?: "-"} http=${it.httpStatus} intentos=${it.attempts}")
            }
            appendLine("tiempos     captura=${r.timings.captureMs} ms  red=${r.timings.networkMs} ms  total=${r.timings.totalMs} ms")
            appendLine("enviado     ${"%.1f".format(r.uploadBytes / 1024.0)} KB")
            if (r.rejectedFrames.isNotEmpty()) {
                appendLine("descartes   ${r.rejectedFrames.entries.joinToString(" ") { "${it.key}=${it.value}" }}")
            }
            if (r.relaxedFrames > 0) appendLine("relajado    ${r.relaxedFrames} cuadros")
            appendLine("equipo      ${r.device}")
            appendLine("red         ${r.network ?: "-"}")
            r.message?.let { appendLine("detalle     $it") }
        }
        showResult(title, color, detail.trimEnd())
        renderStats()
    }

    private fun showResult(title: String, color: Int, detail: String) {
        resultTitle.text = title
        resultTitle.setTextColor(color)
        resultDetail.text = detail
    }

    // ── Bitácora ────────────────────────────────────────────────────────────

    private fun logLines(): List<String> =
        prefs.getString(KEY_LOG, "").orEmpty().lines().filter { it.isNotBlank() }

    private fun appendLog(line: String) {
        val lines = (logLines() + line).takeLast(MAX_LOG)
        prefs.edit().putString(KEY_LOG, lines.joinToString("\n")).apply()
    }

    private fun renderStats() {
        val entries = logLines().mapNotNull { runCatching { JSONObject(it) }.getOrNull() }
            .filter { it.optString("status") != FaceVerifyStatus.CANCELLED.name }
        if (entries.isEmpty()) {
            stats.text = "Sin intentos todavía."
            return
        }
        val approved = entries.count { it.optString("status") == FaceVerifyStatus.APPROVED.name }
        val sent = entries.filter { it.optLong("network_ms") > 0 }
        val avgTotal = sent.map { it.optLong("total_ms") }.average()
        val avgNetwork = sent.map { it.optLong("network_ms") }.average()
        val avgKb = sent.map { it.optInt("upload_bytes") / 1024.0 }.average()
        stats.text = buildString {
            append("Intentos: ${entries.size} · aprobados: $approved (${approved * 100 / entries.size}%)")
            if (sent.isNotEmpty()) {
                append("\nPromedio: total ${"%.1f".format(avgTotal / 1000)} s · red ${"%.1f".format(avgNetwork / 1000)} s")
                append(" · enviado ${"%.0f".format(avgKb)} KB")
            }
        }
    }

    private fun copyLog() {
        val text = logLines().joinToString("\n")
        val clipboard = getSystemService(ClipboardManager::class.java)
        clipboard.setPrimaryClip(ClipData.newPlainText("bitacora-faceverify", text))
        Toast.makeText(this, "Bitácora copiada (${logLines().size} intentos)", Toast.LENGTH_SHORT).show()
    }

    /** POST /v1/session con la llave de pruebas. En producción lo hace el backend del banco. */
    private fun createSession(baseUrl: String, key: String): String {
        val conn = URL(baseUrl.trimEnd('/') + "/v1/session").openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 10_000
            conn.readTimeout = 10_000
            conn.setRequestProperty("X-API-Key", key)
            conn.doOutput = true
            conn.outputStream.use { }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            check(code in 200..299) { "HTTP $code $body" }
            return JSONObject(body).getString("session_token")
        } finally {
            conn.disconnect()
        }
    }

    private companion object {
        const val KEY_URL = "url"
        const val KEY_API_KEY = "api_key"
        const val KEY_CUSTOMER = "customer"
        const val KEY_PARALLEL = "parallel"
        const val KEY_LOG = "log"
        const val MAX_LOG = 500
    }
}
