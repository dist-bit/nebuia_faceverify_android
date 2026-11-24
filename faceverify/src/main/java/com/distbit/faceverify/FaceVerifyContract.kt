package com.distbit.faceverify

import android.content.Context
import android.content.Intent
import androidx.activity.result.contract.ActivityResultContract
import androidx.core.content.IntentCompat
import com.distbit.faceverify.internal.DeviceInfo
import com.distbit.faceverify.internal.FaceVerifyActivity

/**
 * Abre la verificación y regresa el [FaceVerifyResult].
 *
 * ```
 * private val verify = registerForActivityResult(FaceVerifyContract()) { result ->
 *     if (result.approved) continuarTransferencia() else manejar(result.status)
 * }
 * verify.launch(FaceVerifyRequest(customerId, config, operationId = folio))
 * ```
 */
class FaceVerifyContract : ActivityResultContract<FaceVerifyRequest, FaceVerifyResult>() {

    override fun createIntent(context: Context, input: FaceVerifyRequest): Intent =
        Intent(context, FaceVerifyActivity::class.java)
            .putExtra(FaceVerifyActivity.EXTRA_REQUEST, input)

    override fun parseResult(resultCode: Int, intent: Intent?): FaceVerifyResult =
        intent?.let {
            IntentCompat.getParcelableExtra(it, FaceVerifyActivity.EXTRA_RESULT, FaceVerifyResult::class.java)
        } ?: cancelledResult()

    private fun cancelledResult() = FaceVerifyResult(
        status = FaceVerifyStatus.CANCELLED,
        customerId = "",
        operationId = null,
        operationType = null,
        liveness = null,
        match = null,
        timings = Timings(0, 0, 0),
        uploadBytes = 0,
        rejectedFrames = emptyMap(),
        relaxedFrames = 0,
        startedAt = System.currentTimeMillis(),
        device = DeviceInfo.describe(),
        network = null,
        sdkVersion = BuildConfig.SDK_VERSION,
        message = "Sin resultado de la pantalla de verificación",
    )
}
