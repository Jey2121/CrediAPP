package com.example.persistence

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import org.json.JSONObject
import java.util.UUID

/**
 * Tipo canónico de vínculo almacenado en la tabla auxiliar independiente
 * `persisted_patient_identity_links` (Room v3 — Identidad Estable).
 *
 * Reglas de exclusividad (verificadas por índices UNIQUE y triggers SQLite):
 * - [SUBJECT_SELF]: `linked_cred_evaluation_uuid == ""` y `active_cred_eval_exclusivity_key == NULL`.
 * - [DOCUMENT_DNI]: `linked_cred_evaluation_uuid == ""` y `active_cred_eval_exclusivity_key == NULL`.
 * - [CRED_CONTROL_UUID]: `linked_cred_evaluation_uuid` obligatorio no vacío y
 *   `active_cred_eval_exclusivity_key == linked_cred_evaluation_uuid` cuando `ACTIVE`.
 */
enum class PatientIdentityLinkType {
    SUBJECT_SELF,
    CRED_CONTROL_UUID,
    DOCUMENT_DNI
}

/**
 * Estado del vínculo de identidad.
 * - [ACTIVE]: vigente para resolución del historial del paciente; bloquea colisiones mediante claves UNIQUE.
 * - [REVOKED_BY_CORRECTION]: desactivado explícitamente para corregir un error sin borrar registros
 *   clínicos ni perder auditoría; libera ambas claves de exclusividad (`NULL`).
 */
enum class PatientIdentityLinkStatus {
    ACTIVE,
    REVOKED_BY_CORRECTION
}

/**
 * Motivo clínico auditable por el cual se creó o revocó un vínculo de identidad.
 */
enum class PatientIdentityLinkReason {
    INITIAL_PATIENT_REGISTRATION,
    SUBSEQUENT_CRED_CONTROL_SAME_PATIENT,
    POSTERIOR_DNI_REGISTRATION_CONFIRMED,
    TYPO_DNI_CORRECTION_CONFIRMED,
    EXPLICIT_HISTORICAL_CONTROL_LINK_CONFIRMED,
    EXPLICIT_LINK_REVOCATION_CORRECTION
}

/**
 * Metadatos cifrados del vínculo de identidad (cifrados con `AES-256-GCM` usando AAD
 * `"persisted_patient_identity_links|<linkUuid>|encrypted_link_metadata"`).
 */
data class PatientIdentityLinkMetadataPayload(
    val patientSubjectUuid: String,
    val linkedIdentityType: PatientIdentityLinkType,
    val linkedCredEvaluationUuid: String,
    val maskedDniOrNull: String?,
    val patientAliasSnapshot: String,
    val birthDateSnapshot: String
) {
    fun toJsonString(): String = JSONObject().apply {
        put("schemaVersion", 1)
        put("patientSubjectUuid", patientSubjectUuid)
        put("linkedIdentityType", linkedIdentityType.name)
        put("linkedCredEvaluationUuid", linkedCredEvaluationUuid)
        put("maskedDniOrNull", maskedDniOrNull ?: JSONObject.NULL)
        put("patientAliasSnapshot", patientAliasSnapshot)
        put("birthDateSnapshot", birthDateSnapshot)
    }.toString()

    companion object {
        fun fromJsonString(json: String): PatientIdentityLinkMetadataPayload {
            val root = JSONObject(json)
            val typeStr = root.optString("linkedIdentityType", PatientIdentityLinkType.SUBJECT_SELF.name)
            val type = PatientIdentityLinkType.entries.firstOrNull { it.name == typeStr }
                ?: throw ClinicalSnapshotSerializationException("linkedIdentityType inválido en metadatos de vínculo: '$typeStr'.")
            val maskedDni = if (root.isNull("maskedDniOrNull")) {
                null
            } else {
                root.optString("maskedDniOrNull", "").trim().takeIf { it.isNotEmpty() }
            }
            return PatientIdentityLinkMetadataPayload(
                patientSubjectUuid = root.optString("patientSubjectUuid", "").trim(),
                linkedIdentityType = type,
                linkedCredEvaluationUuid = root.optString("linkedCredEvaluationUuid", "").trim(),
                maskedDniOrNull = maskedDni,
                patientAliasSnapshot = root.optString("patientAliasSnapshot", ""),
                birthDateSnapshot = root.optString("birthDateSnapshot", "")
            )
        }
    }
}

/**
 * Registro de auditoría cifrado de quién confirmó o revocó la vinculación y cuándo
 * (cifrado con `AES-256-GCM` usando AAD
 * `"persisted_patient_identity_links|<linkUuid>|encrypted_confirmation_audit"`).
 */
data class PatientIdentityLinkAuditPayload(
    val confirmationUuid: String,
    val confirmedAtEpochMillis: Long,
    val professionalIdentifierOrRole: String,
    val linkReasonCode: PatientIdentityLinkReason,
    val confirmationActionDescription: String,
    val revocationNote: String? = null
) {
    fun toJsonString(): String = JSONObject().apply {
        put("schemaVersion", 1)
        put("confirmationUuid", confirmationUuid)
        put("confirmedAtEpochMillis", confirmedAtEpochMillis)
        put("professionalIdentifierOrRole", professionalIdentifierOrRole)
        put("linkReasonCode", linkReasonCode.name)
        put("confirmationActionDescription", confirmationActionDescription)
        put("revocationNote", revocationNote ?: JSONObject.NULL)
    }.toString()

    companion object {
        const val DEFAULT_LOCAL_PROFESSIONAL_ROLE = "EVALUADOR_CRED_SESION_LOCAL"

        fun fromJsonString(json: String): PatientIdentityLinkAuditPayload {
            val root = JSONObject(json)
            val reasonStr = root.optString(
                "linkReasonCode",
                PatientIdentityLinkReason.INITIAL_PATIENT_REGISTRATION.name
            )
            val reason = PatientIdentityLinkReason.entries.firstOrNull { it.name == reasonStr }
                ?: throw ClinicalSnapshotSerializationException("linkReasonCode inválido en auditoría de vínculo: '$reasonStr'.")
            val revNote = if (root.isNull("revocationNote")) {
                null
            } else {
                root.optString("revocationNote", "").trim().takeIf { it.isNotEmpty() }
            }
            return PatientIdentityLinkAuditPayload(
                confirmationUuid = root.optString("confirmationUuid", "").trim(),
                confirmedAtEpochMillis = root.optLong("confirmedAtEpochMillis", 0L),
                professionalIdentifierOrRole = root.optString(
                    "professionalIdentifierOrRole",
                    DEFAULT_LOCAL_PROFESSIONAL_ROLE
                ),
                linkReasonCode = reason,
                confirmationActionDescription = root.optString("confirmationActionDescription", ""),
                revocationNote = revNote
            )
        }
    }
}

/**
 * Room v3 (Hallazgos 1A y 1B — Opción B):
 * Tabla auxiliar independiente de asociaciones verificadas de identidad de pacientes.
 *
 * Garantías estructurales y criptográficas:
 * 1. Completamente independiente de `persisted_evaluations` y `persisted_huanca_evaluations`;
 *    jamás modifica evaluaciones finalizadas (`COMPLETED` / `COMPLETED_READ_ONLY`).
 * 2. Exclusividad global de claves ACTIVAS mediante los índices únicos
 *    `index_patient_identity_links_active_target_exclusivity` y
 *    `index_patient_identity_links_active_cred_eval_exclusivity`, más triggers SQLite
 *    `BEFORE INSERT` y `BEFORE UPDATE` instalados de forma idéntica en bases nuevas v3
 *    y bases migradas `v2 -> v3`.
 * 3. Cero datos personales en claro en columnas SQL (solo índices ciegos `HMAC-SHA256`
 *    y cargas `AES-256-GCM` con AAD diferenciado por tabla/fila/columna).
 */
@Entity(
    tableName = PersistedPatientIdentityLinkEntity.TABLE_NAME,
    indices = [
        Index(
            name = "index_patient_identity_links_active_target_exclusivity",
            value = ["active_target_exclusivity_key"],
            unique = true
        ),
        Index(
            name = "index_patient_identity_links_active_cred_eval_exclusivity",
            value = ["active_cred_eval_exclusivity_key"],
            unique = true
        ),
        Index(
            name = "index_patient_identity_links_subject_status",
            value = ["patient_subject_hmac", "link_status"]
        ),
        Index(
            name = "index_patient_identity_links_target_key_status",
            value = ["linked_identity_key_hmac", "link_status"]
        ),
        Index(
            name = "index_patient_identity_links_linked_cred_evaluation_uuid",
            value = ["linked_cred_evaluation_uuid"]
        )
    ]
)
data class PersistedPatientIdentityLinkEntity(
    @PrimaryKey
    @ColumnInfo(name = "link_uuid")
    val linkUuid: String,

    @ColumnInfo(name = "patient_subject_hmac")
    val patientSubjectHmac: String,

    @ColumnInfo(name = "linked_identity_type")
    val linkedIdentityType: String,

    @ColumnInfo(name = "linked_identity_key_hmac")
    val linkedIdentityKeyHmac: String,

    @ColumnInfo(name = "linked_cred_evaluation_uuid")
    val linkedCredEvaluationUuid: String,

    @ColumnInfo(name = "link_status")
    val linkStatus: String,

    @ColumnInfo(name = "link_reason_code")
    val linkReasonCode: String,

    @ColumnInfo(name = "active_target_exclusivity_key")
    val activeTargetExclusivityKey: String?,

    @ColumnInfo(name = "active_cred_eval_exclusivity_key")
    val activeCredEvalExclusivityKey: String?,

    @ColumnInfo(name = "superseded_by_link_uuid")
    val supersededByLinkUuid: String?,

    @ColumnInfo(name = "created_at_epoch_millis")
    val createdAtEpochMillis: Long,

    @ColumnInfo(name = "updated_at_epoch_millis")
    val updatedAtEpochMillis: Long,

    @ColumnInfo(name = "monotonic_revision")
    val monotonicRevision: Long,

    @ColumnInfo(name = "encrypted_link_metadata")
    val encryptedLinkMetadata: String,

    @ColumnInfo(name = "encrypted_confirmation_audit")
    val encryptedConfirmationAudit: String,

    @ColumnInfo(name = "plaintext_sha256")
    val plaintextSha256: String
) {
    companion object {
        const val TABLE_NAME = "persisted_patient_identity_links"
        const val COL_ENCRYPTED_LINK_METADATA = "encrypted_link_metadata"
        const val COL_ENCRYPTED_CONFIRMATION_AUDIT = "encrypted_confirmation_audit"

        fun generateNewLinkUuid(): String = "LINK_${UUID.randomUUID()}"

        fun buildActiveTargetExclusivityKey(
            linkedIdentityType: PatientIdentityLinkType,
            linkedIdentityKeyHmac: String
        ): String = "${linkedIdentityType.name}|${linkedIdentityKeyHmac.trim()}"

        fun buildActiveCredEvalExclusivityKey(
            linkedIdentityType: PatientIdentityLinkType,
            linkedCredEvaluationUuid: String
        ): String? = if (linkedIdentityType == PatientIdentityLinkType.CRED_CONTROL_UUID) {
            linkedCredEvaluationUuid.trim().takeIf { it.isNotEmpty() }
        } else {
            null
        }
    }
}

/**
 * Vínculo de identidad descifrado y verificado mediante AAD diferenciado por columna y SHA-256.
 */
data class DecryptedPatientIdentityLinkRecord(
    val linkUuid: String,
    val patientSubjectHmac: String,
    val linkedIdentityType: PatientIdentityLinkType,
    val linkedIdentityKeyHmac: String,
    val linkedCredEvaluationUuid: String,
    val linkStatus: PatientIdentityLinkStatus,
    val linkReasonCode: PatientIdentityLinkReason,
    val supersededByLinkUuid: String?,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val monotonicRevision: Long,
    val metadata: PatientIdentityLinkMetadataPayload,
    val audit: PatientIdentityLinkAuditPayload
)

/**
 * Grafo resuelto de claves de identidad verificadas pertenecientes al paciente activo.
 */
data class ResolvedPatientIdentityGraph(
    val resolvedSubjectHmac: String?,
    val activeCredEvaluationUuids: Set<String>,
    val activeIdentityHmacs: Set<String>,
    val activeLinksCount: Int
)

/**
 * Resultado verificable de cualquier operación transaccional sobre asociaciones de identidad.
 */
sealed class PatientIdentityLinkOperationResult {
    data class Success(
        val linkUuid: String,
        val patientSubjectHmac: String,
        val linkedIdentityType: PatientIdentityLinkType,
        val linkStatus: PatientIdentityLinkStatus,
        val revokedPreviousLinkUuids: List<String> = emptyList(),
        val message: String
    ) : PatientIdentityLinkOperationResult()

    data class ConflictAlreadyAssignedToAnotherPatient(
        val conflictingOwnerSubjectHmac: String,
        val conflictingLinkUuid: String,
        val linkedIdentityType: PatientIdentityLinkType,
        val message: String
    ) : PatientIdentityLinkOperationResult()

    data class ValidationError(val reason: String) : PatientIdentityLinkOperationResult()

    data class Failure(
        val reason: String,
        val cause: Throwable? = null
    ) : PatientIdentityLinkOperationResult()
}
