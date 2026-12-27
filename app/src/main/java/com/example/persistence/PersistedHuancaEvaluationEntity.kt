package com.example.persistence

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.model.HuancaCapturedClinicalContext
import com.example.model.HuancaEvaluationSessionState
import com.example.model.HuancaPersistenceStatus
import com.example.model.SavedHuancaEvaluationSummary

/**
 * HUANCA-03B:
 * Entidad Room que almacena una evaluación clínica individual del Huanca Test
 * en una tabla independiente (`persisted_huanca_evaluations`), completamente
 * separada de `persisted_evaluations` (evaluaciones EDI).
 *
 * Garantías de seguridad clínica:
 * - Identificador primario único [huancaEvaluationUuid] (`HUANCA_<UUID>`), jamás reutilizable.
 * - Vinculación estable al paciente mediante [linkedCredEvaluationUuid] y el índice ciego
 *   criptográfico [patientIdentityHmac] (`HMAC-SHA256` con clave secreta y separación de dominio;
 *   prohibido el uso de `SHA-256` directo sobre el DNI).
 * - Separación estricta entre borradores (`DRAFT`) y evaluaciones finalizadas (`COMPLETED_READ_ONLY`).
 * - Cifrado autenticado `AES-256-GCM` de [encryptedPatientHeader] y [encryptedClinicalPayload]
 *   utilizando [huancaEvaluationUuid] como Additional Authenticated Data (AAD).
 * - Verificación post-descifrado mediante [plaintextSha256] y control de concurrencia mediante
 *   [monotonicRevision].
 */
@Entity(
    tableName = "persisted_huanca_evaluations",
    indices = [
        Index(
            name = "index_persisted_huanca_evaluations_linked_cred_evaluation_uuid",
            value = ["linked_cred_evaluation_uuid"]
        ),
        Index(
            name = "index_persisted_huanca_evaluations_patient_identity_hmac",
            value = ["patient_identity_hmac"]
        ),
        Index(
            name = "index_persisted_huanca_evaluations_is_active_draft",
            value = ["is_active_draft"]
        ),
        Index(
            name = "index_persisted_huanca_evaluations_status",
            value = ["status"]
        ),
        Index(
            name = "index_persisted_huanca_evaluations_updated_at_epoch_millis",
            value = ["updated_at_epoch_millis"]
        )
    ]
)
data class PersistedHuancaEvaluationEntity(
    @PrimaryKey
    @ColumnInfo(name = "huanca_evaluation_uuid")
    val huancaEvaluationUuid: String,

    @ColumnInfo(name = "linked_cred_evaluation_uuid")
    val linkedCredEvaluationUuid: String,

    @ColumnInfo(name = "patient_identity_hmac")
    val patientIdentityHmac: String,

    @ColumnInfo(name = "schema_version")
    val schemaVersion: Int,

    @ColumnInfo(name = "status")
    val status: String,

    @ColumnInfo(name = "is_active_draft")
    val isActiveDraft: Boolean,

    @ColumnInfo(name = "pauta_age_column_code")
    val pautaAgeColumnCode: String,

    @ColumnInfo(name = "pauta_status_category")
    val pautaStatusCategory: String,

    @ColumnInfo(name = "evaluated_milestones_count")
    val evaluatedMilestonesCount: Int,

    @ColumnInfo(name = "applicable_milestones_count")
    val applicableMilestonesCount: Int,

    @ColumnInfo(name = "achieved_milestones_count")
    val achievedMilestonesCount: Int,

    @ColumnInfo(name = "not_achieved_milestones_count")
    val notAchievedMilestonesCount: Int,

    @ColumnInfo(name = "has_initial_questions_alert")
    val hasInitialQuestionsAlert: Boolean,

    @ColumnInfo(name = "created_at_epoch_millis")
    val createdAtEpochMillis: Long,

    @ColumnInfo(name = "updated_at_epoch_millis")
    val updatedAtEpochMillis: Long,

    @ColumnInfo(name = "monotonic_revision")
    val monotonicRevision: Long,

    @ColumnInfo(name = "encrypted_patient_header")
    val encryptedPatientHeader: String,

    @ColumnInfo(name = "encrypted_clinical_payload")
    val encryptedClinicalPayload: String,

    @ColumnInfo(name = "plaintext_sha256")
    val plaintextSha256: String
)

/**
 * Registro completo de una evaluación de Huanca Test restaurada y verificada desde Room.
 */
data class RestoredHuancaEvaluationRecord(
    val summary: SavedHuancaEvaluationSummary,
    val restoredSessionState: HuancaEvaluationSessionState,
    val capturedContext: HuancaCapturedClinicalContext,
    val plaintextSha256: String
)

/**
 * Resultado verificable de una operación de guardado transaccional de Huanca Test.
 * Nunca reporta [Success] si el cifrado, la escritura en Room o la verificación post-escritura fallan.
 */
sealed class SaveHuancaEvaluationResult {
    data class Success(
        val huancaEvaluationUuid: String,
        val linkedCredEvaluationUuid: String,
        val patientIdentityHmac: String,
        val persistedStatus: HuancaPersistenceStatus,
        val isActiveDraft: Boolean,
        val savedAtEpochMillis: Long,
        val monotonicRevision: Long,
        val plaintextSha256: String
    ) : SaveHuancaEvaluationResult()

    data class Failure(
        val huancaEvaluationUuid: String,
        val reason: String,
        val cause: Throwable? = null
    ) : SaveHuancaEvaluationResult()
}

/**
 * Resultado verificable de recuperación/restauración de una evaluación de Huanca Test.
 */
sealed class LoadHuancaEvaluationResult {
    data class Success(val record: RestoredHuancaEvaluationRecord) : LoadHuancaEvaluationResult()
    data object NotFound : LoadHuancaEvaluationResult()
    data class CorruptedOrUnreadable(
        val huancaEvaluationUuid: String?,
        val reason: String,
        val cause: Throwable? = null
    ) : LoadHuancaEvaluationResult()
}
