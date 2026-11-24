package com.distbit.faceverify.internal

import android.Manifest
import android.content.Intent
import android.content.res.ColorStateList
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Size
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import com.distbit.faceverify.BuildConfig
import com.distbit.faceverify.FaceVerifyRequest
import com.distbit.faceverify.FaceVerifyResult
import com.distbit.faceverify.FaceVerifyStatus
import com.distbit.faceverify.R
import com.distbit.faceverify.Timings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Pantalla de verificación: un aviso breve, sin vista de cámara ni óvalo.
 * La cámara frontal corre sin mostrarse, toma la foto cuando hay buena calidad
 * y la envía a las dos URLs.
 */
internal class FaceVerifyActivity : ComponentActivity(), FaceCaptureAnalyzer.Listener {

    companion object {
        const val EXTRA_REQUEST = "com.distbit.faceverify.REQUEST"
        const val EXTRA_RESULT = "com.distbit.faceverify.RESULT"
        private const val HINT_INTERVAL_MS = 1_200L
    }

    private lateinit var request: FaceVerifyRequest
    private lateinit var icon: ImageView
    private lateinit var title: TextView
    private lateinit var subtitle: TextView
    private lateinit var progress: ProgressBar
    private lateinit var cancel: TextView

    private val handler = Handler(Looper.getMainLooper())
    private val analysisExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private var cameraProvider: ProcessCameraProvider? = null
    private var analyzer: FaceCaptureAnalyzer? = null
    private var verifyJob: Job? = null

    private val startedAtEpoch = System.currentTimeMillis()
    private val startedClock = SystemClock.elapsedRealtime()
    private var cameraStartedClock = 0L
    private var lastHintClock = 0L
    private var lastIssue: QualityIssue? = null
    private var brightnessBoosted = false
    private var finished = false

    private val captureTimeout = Runnable {
        stopCamera()
        finishWith(FaceVerifyStatus.CAPTURE_TIMEOUT, message = "Último problema de calidad: ${lastIssue ?: "ninguno"}")
    }

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startCamera() else finishWith(FaceVerifyStatus.CAMERA_PERMISSION_DENIED)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val req = IntentCompat.getParcelableExtra(intent, EXTRA_REQUEST, FaceVerifyRequest::class.java)
        if (req == null) {
            setResult(RESULT_CANCELED)
            finish()
            return
        }
        request = req

        setContentView(R.layout.nebuia_fv_activity)
        icon = findViewById(R.id.nebuia_fv_icon)
        title = findViewById(R.id.nebuia_fv_title)
        subtitle = findViewById(R.id.nebuia_fv_subtitle)
        progress = findViewById(R.id.nebuia_fv_progress)
        cancel = findViewById(R.id.nebuia_fv_cancel)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        cancel.setOnClickListener { finishWith(FaceVerifyStatus.CANCELLED) }
        onBackPressedDispatcher.addCallback(this) { finishWith(FaceVerifyStatus.CANCELLED) }

        subtitle.setText(R.string.nebuia_fv_subtitle_capture)

        lifecycleScope.launch {
            val ready = withContext(Dispatchers.Default) { NativeFaceDetector.ensureLoaded(applicationContext) }
            if (!ready) {
                finishWith(FaceVerifyStatus.CAMERA_ERROR, message = "No se pudo cargar el detector de rostro")
                return@launch
            }
            val granted = ContextCompat.checkSelfPermission(this@FaceVerifyActivity, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
            if (granted) startCamera() else permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    // ── Cámara ──────────────────────────────────────────────────────────────

    private fun startCamera() {
        if (finished) return
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            if (finished) return@addListener
            try {
                val provider = future.get()
                cameraProvider = provider
                if (!provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) {
                    finishWith(FaceVerifyStatus.CAMERA_ERROR, message = "El dispositivo no tiene cámara frontal")
                    return@addListener
                }
                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(
                        ResolutionSelector.Builder()
                            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                            .setResolutionStrategy(
                                ResolutionStrategy(
                                    Size(1280, 720),
                                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER,
                                ),
                            )
                            .build(),
                    )
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .setOutputImageRotationEnabled(true)
                    .build()
                val frameAnalyzer = FaceCaptureAnalyzer(request.config.quality, this)
                analysis.setAnalyzer(analysisExecutor, frameAnalyzer)
                analyzer = frameAnalyzer

                provider.unbindAll()
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, analysis)
                cameraStartedClock = SystemClock.elapsedRealtime()
                handler.postDelayed(captureTimeout, request.config.captureTimeoutMs)
            } catch (e: Exception) {
                finishWith(FaceVerifyStatus.CAMERA_ERROR, message = e.message ?: e.javaClass.simpleName)
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun stopCamera() {
        analyzer?.stop()
        analyzer = null
        try {
            cameraProvider?.unbindAll()
        } catch (_: Exception) {
        }
    }

    // ── FaceCaptureAnalyzer.Listener (hilo de análisis) ──────────────────────

    override fun onIssue(issue: QualityIssue) {
        runOnUiThread { handleIssue(issue) }
    }

    override fun onCaptured(frame: Bitmap) {
        runOnUiThread { handleCaptured(frame) }
    }

    override fun onAnalyzerError(error: Throwable) {
        runOnUiThread {
            stopCamera()
            finishWith(FaceVerifyStatus.CAMERA_ERROR, message = error.message ?: error.javaClass.simpleName)
        }
    }

    private fun handleIssue(issue: QualityIssue) {
        if (finished) return
        lastIssue = issue
        // Sin vista de cámara, la pantalla sirve de luz: se sube el brillo si el rostro está oscuro.
        if (issue == QualityIssue.TOO_DARK && !brightnessBoosted) {
            brightnessBoosted = true
            window.attributes = window.attributes.apply { screenBrightness = 1f }
        }
        val now = SystemClock.elapsedRealtime()
        val showHints = now - cameraStartedClock >= request.config.quality.hintAfterMs
        if (showHints && now - lastHintClock >= HINT_INTERVAL_MS) {
            lastHintClock = now
            subtitle.setText(hintFor(issue))
        }
    }

    private fun handleCaptured(frame: Bitmap) {
        if (finished) {
            frame.recycle()
            return
        }
        handler.removeCallbacks(captureTimeout)
        val captureMs = SystemClock.elapsedRealtime() - startedClock
        stopCamera()
        subtitle.setText(R.string.nebuia_fv_subtitle_verifying)

        verifyJob = lifecycleScope.launch {
            val config = request.config
            val jpeg = withContext(Dispatchers.Default) {
                try {
                    JpegEncoder.encode(frame, config.maxImageSide, config.jpegQuality)
                } finally {
                    frame.recycle()
                }
            }
            val networkStart = SystemClock.elapsedRealtime()
            val outcome = FaceVerifyApi(config).run(jpeg, request)
            val networkMs = SystemClock.elapsedRealtime() - networkStart

            val status = ResultMapper.status(outcome.liveness, outcome.match)
            val result = buildResult(
                status = status,
                outcome = outcome,
                captureMs = captureMs,
                networkMs = networkMs,
                imageBytes = jpeg.size,
                message = ResultMapper.message(status, outcome.liveness, outcome.match),
            )
            if (status == FaceVerifyStatus.APPROVED && config.successDisplayMs > 0) {
                showSuccess()
                delay(config.successDisplayMs)
            }
            deliver(result)
        }
    }

    // ── UI ──────────────────────────────────────────────────────────────────

    private fun hintFor(issue: QualityIssue): Int = when (issue) {
        QualityIssue.NO_FACE -> R.string.nebuia_fv_hint_no_face
        QualityIssue.TOO_FAR -> R.string.nebuia_fv_hint_too_far
        QualityIssue.TOO_CLOSE -> R.string.nebuia_fv_hint_too_close
        QualityIssue.OFF_CENTER -> R.string.nebuia_fv_hint_off_center
        QualityIssue.TOO_DARK -> R.string.nebuia_fv_hint_too_dark
        QualityIssue.TOO_BRIGHT -> R.string.nebuia_fv_hint_too_bright
        QualityIssue.BLURRY -> R.string.nebuia_fv_hint_blurry
    }

    private fun showSuccess() {
        icon.setImageResource(R.drawable.nebuia_fv_ic_success)
        icon.imageTintList = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.nebuia_fv_success))
        title.setText(R.string.nebuia_fv_success)
        subtitle.visibility = View.INVISIBLE
        progress.visibility = View.INVISIBLE
        cancel.visibility = View.INVISIBLE
    }

    // ── Resultado ───────────────────────────────────────────────────────────

    private fun buildResult(
        status: FaceVerifyStatus,
        outcome: FaceVerifyApi.Outcome? = null,
        captureMs: Long = 0,
        networkMs: Long = 0,
        imageBytes: Int = 0,
        message: String? = null,
    ) = FaceVerifyResult(
        status = status,
        customerId = request.customerId,
        operationId = request.operationId,
        operationType = request.operationType,
        liveness = outcome?.liveness?.let(ResultMapper::liveness),
        match = outcome?.match?.let(ResultMapper::match),
        timings = Timings(captureMs, networkMs, SystemClock.elapsedRealtime() - startedClock),
        imageBytes = imageBytes,
        startedAt = startedAtEpoch,
        device = DeviceInfo.describe(),
        network = DeviceInfo.network(this),
        sdkVersion = BuildConfig.SDK_VERSION,
        message = message,
    )

    private fun finishWith(status: FaceVerifyStatus, message: String? = null) {
        if (finished) return
        verifyJob?.cancel()
        deliver(buildResult(status = status, message = message))
    }

    private fun deliver(result: FaceVerifyResult) {
        if (finished) return
        finished = true
        handler.removeCallbacks(captureTimeout)
        stopCamera()
        setResult(RESULT_OK, Intent().putExtra(EXTRA_RESULT, result))
        finish()
    }

    override fun onDestroy() {
        handler.removeCallbacks(captureTimeout)
        analyzer?.stop()
        analysisExecutor.shutdown()
        super.onDestroy()
    }
}
