package com.distbit.faceverify

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

/** Una verificación: a quién se verifica, en qué operación y contra qué servidor. */
@Parcelize
data class FaceVerifyRequest(
    /** Id con el que se registró el rostro del cliente (campo `id` en face_id). */
    val customerId: String,
    val config: FaceVerifyConfig,
    /** Id de la operación en la app (folio de la transferencia, etc.). Va en el campo `operation_id`. */
    val operationId: String? = null,
    /** Tipo de operación, por ejemplo `transferencia`. Va en el campo `operation_type`. */
    val operationType: String? = null,
) : Parcelable
