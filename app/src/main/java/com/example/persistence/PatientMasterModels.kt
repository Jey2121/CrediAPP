package com.example.persistence

import com.example.model.EdiBirthMaturityCondition
import com.example.model.PatientIdentificationData
import com.example.model.SexoBiologico

/**
 * Room v4 — Lote 2:
 * Representación descifrada y criptográficamente verificada (`AES-256-GCM` + AAD + `SHA-256`)
 * de una ficha maestra de paciente almacenada en `persisted_patients`.
 */
data class PatientMasterRecord(
    val patientSubjectUuid: String,
    val patientSubjectHmac: String,
    val recordStatus: PersistedPatientRecordStatus,
    val isActivePatient: Boolean,
    val nameStructureMode: PatientNameStructureMode,
    val sourceOrigin: PatientSourceOrigin,
    val firstNames: String,
    val lastNames: String,
    val legacyCombinedFullName: String,
    val dni: String,
    val fechaNacimiento: String,
    val sexo: SexoBiologico?,
    val esPrematuro: Boolean,
    val egSemanas: Int?,
    val egDias: Int,
    val ediBirthMaturityCondition: EdiBirthMaturityCondition,
    val ediEgRegistrada: Boolean,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val monotonicRevision: Long,
    val plaintextSha256: String
) {
    val displayFullName: String
        get() = when (nameStructureMode) {
            PatientNameStructureMode.STRUCTURED_SEPARATE ->
                listOf(firstNames.trim(), lastNames.trim())
                    .filter { it.isNotEmpty() }
                    .joinToString(" ")
            PatientNameStructureMode.LEGACY_COMBINED_UNCONFIRMED ->
                legacyCombinedFullName.trim()
        }

    val maskedDniForList: String
        get() {
            val clean = dni.trim()
            return when {
                clean.isEmpty() -> ""
                clean.length <= 4 -> "••••"
                else -> "•".repeat(clean.length - 4) + clean.takeLast(4)
            }
        }

    fun toPatientIdentificationData(generalClinicalNote: String = ""): PatientIdentificationData {
        return when (nameStructureMode) {
            PatientNameStructureMode.STRUCTURED_SEPARATE ->
                PatientIdentificationData.fromStructuredNames(
                    firstNames = firstNames,
                    lastNames = lastNames,
                    clinicalRecordCode = dni,
                    generalClinicalNote = generalClinicalNote,
                    patientSubjectUuid = patientSubjectUuid
                )
            PatientNameStructureMode.LEGACY_COMBINED_UNCONFIRMED ->
                PatientIdentificationData.fromLegacyCombinedName(
                    combinedFullName = legacyCombinedFullName,
                    clinicalRecordCode = dni,
                    generalClinicalNote = generalClinicalNote,
                    patientSubjectUuid = patientSubjectUuid
                )
        }
    }

    fun toProfilePayload(): PersistedPatientProfilePayload =
        PersistedPatientProfilePayload(
            patientSubjectUuid = patientSubjectUuid,
            nameStructureMode = nameStructureMode,
            firstNames = firstNames,
            lastNames = lastNames,
            legacyCombinedFullName = legacyCombinedFullName,
            dni = dni,
            fechaNacimiento = fechaNacimiento,
            sexoCode = sexo?.name,
            esPrematuro = esPrematuro,
            egSemanas = egSemanas,
            egDias = egDias,
            ediBirthMaturityCondition = ediBirthMaturityCondition.name,
            ediEgRegistrada = ediEgRegistrada
        )
}

/**
 * Solicitud estructurada para crear una nueva ficha maestra de paciente cifrada en `persisted_patients`
 * junto con sus vínculos iniciales de identidad estable (`SUBJECT_SELF` y opcionalmente `DOCUMENT_DNI`)
 * en una única transacción SQLite.
 */
data class CreatePatientMasterRequest(
    val firstNames: String = "",
    val lastNames: String = "",
    val nameStructureMode: PatientNameStructureMode = PatientNameStructureMode.STRUCTURED_SEPARATE,
    val legacyCombinedFullName: String = "",
    val dni: String = "",
    val fechaNacimiento: String = "",
    val sexo: SexoBiologico? = null,
    val esPrematuro: Boolean = false,
    val egSemanas: Int? = null,
    val egDias: Int = 0,
    val ediBirthMaturityCondition: EdiBirthMaturityCondition = EdiBirthMaturityCondition.UNSPECIFIED,
    val ediEgRegistrada: Boolean = false,
    val activateImmediately: Boolean = true,
    val explicitSubjectUuid: String? = null,
    val professionalIdentifierOrRole: String = PatientIdentityLinkAuditPayload.DEFAULT_LOCAL_PROFESSIONAL_ROLE,
    val confirmationDescription: String = "Registro de ficha maestra de paciente en Room v4"
)

/**
 * Solicitud para actualizar los datos generales de una ficha maestra existente con incremento
 * de revisión monotónica. El DNI se gestiona exclusivamente mediante las operaciones atómicas
 * de registro posterior o corrección confirmada de DNI.
 */
data class UpdatePatientGeneralDataRequest(
    val patientSubjectUuid: String,
    val firstNames: String = "",
    val lastNames: String = "",
    val nameStructureMode: PatientNameStructureMode = PatientNameStructureMode.STRUCTURED_SEPARATE,
    val legacyCombinedFullName: String = "",
    val fechaNacimiento: String = "",
    val sexo: SexoBiologico? = null,
    val esPrematuro: Boolean = false,
    val egSemanas: Int? = null,
    val egDias: Int = 0,
    val ediBirthMaturityCondition: EdiBirthMaturityCondition = EdiBirthMaturityCondition.UNSPECIFIED,
    val ediEgRegistrada: Boolean = false,
    val expectedRevision: Long? = null
)

/**
 * Resultado verificable de consulta del paciente activo en SQLite.
 * - [NoActivePatient] corresponde al estado neutro `NO_ACTIVE_PATIENT`.
 * - [CorruptedOrUnavailable] reporta el problema sin seleccionar arbitrariamente a otro paciente.
 */
sealed class ActivePatientLookupResult {
    data class Active(val patient: PatientMasterRecord) : ActivePatientLookupResult()
    data object NoActivePatient : ActivePatientLookupResult()
    data class CorruptedOrUnavailable(
        val patientSubjectUuid: String?,
        val reason: String,
        val cause: Throwable? = null
    ) : ActivePatientLookupResult()
}

/**
 * Resultado verificable de carga de una ficha maestra individual por `patientSubjectUuid`.
 */
sealed class PatientMasterLoadResult {
    data class Found(val patient: PatientMasterRecord) : PatientMasterLoadResult()
    data object NotFound : PatientMasterLoadResult()
    data class CorruptedOrUnreadable(
        val patientSubjectUuid: String,
        val reason: String,
        val cause: Throwable? = null
    ) : PatientMasterLoadResult()
}

/**
 * Resultado verificable de operaciones transaccionales de escritura sobre la ficha maestra
 * y sus vínculos de identidad estable Room v3.
 */
sealed class PatientMasterOperationResult {
    data class Success(
        val patient: PatientMasterRecord,
        val createdLinkUuids: List<String> = emptyList(),
        val revokedLinkUuids: List<String> = emptyList(),
        val message: String
    ) : PatientMasterOperationResult()

    data class ConflictDniAssignedToAnotherPatient(
        val conflictingOwnerSubjectUuid: String?,
        val conflictingOwnerSubjectHmac: String,
        val conflictingLinkUuid: String,
        val maskedDni: String,
        val message: String
    ) : PatientMasterOperationResult()

    data class ValidationError(val reason: String) : PatientMasterOperationResult()

    data class NotFound(
        val patientSubjectUuid: String,
        val reason: String
    ) : PatientMasterOperationResult()

    data class Failure(
        val reason: String,
        val cause: Throwable? = null
    ) : PatientMasterOperationResult()
}

/**
 * Resultado de búsqueda exacta de DNI mediante índice ciego `HMAC-SHA256`.
 */
sealed class PatientDniMatchResult {
    data class Matched(
        val patient: PatientMasterRecord,
        val dniLinkRecord: DecryptedPatientIdentityLinkRecord
    ) : PatientDniMatchResult()

    data class MatchedIdentityLinkOnly(
        val dniLinkRecord: DecryptedPatientIdentityLinkRecord
    ) : PatientDniMatchResult()

    data object NotFound : PatientDniMatchResult()

    data class ValidationError(val reason: String) : PatientDniMatchResult()
}

/**
 * Código estructurado de discrepancia detectada durante el backfill controlado de Room v3.
 */
enum class PatientBackfillDiscrepancyReason {
    MULTIPLE_ACTIVE_DNI_LINKS,
    SUBJECT_UUID_MISMATCH_IN_HISTORICAL_CONTROL,
    DNI_CONFLICT_OWNED_BY_ANOTHER_SUBJECT,
    CONFLICTING_UNVERIFIED_DNI_ACROSS_CONTROLS,
    CONFLICTING_BIRTH_DATE_ACROSS_CONTROLS,
    CONFLICTING_SEX_ACROSS_CONTROLS,
    CONFLICTING_NAME_ACROSS_CONTROLS
}

/**
 * Reporte auditable de conflicto de identidad que detuvo la incorporación histórica de un sujeto
 * sin elegir silenciosamente un registro ni exponer DNI en claro.
 */
data class PatientBackfillDiscrepancy(
    val patientSubjectUuid: String,
    val patientSubjectHmac: String,
    val reason: PatientBackfillDiscrepancyReason,
    val involvedControlUuids: List<String>,
    val diagnosticMessage: String
)

/**
 * Informe verificable de la ejecución del backfill controlado Room v3 -> `persisted_patients`.
 */
data class RoomV3PatientBackfillReport(
    val scannedActiveSubjectsCount: Int,
    val createdPatientMasterUuids: List<String>,
    val skippedAlreadyExistingUuids: List<String>,
    val skippedLegacyWithoutVerifiableIdentityCount: Int,
    val discrepancies: List<PatientBackfillDiscrepancy>,
    val corruptedLinkCount: Int,
    val wasIdempotentNoOp: Boolean
)

/**
 * Resultado estructurado del historial CRED/EDI filtrado estrictamente por identidad estable,
 * junto con el conteo de expedientes históricos heredados pendientes de asociación profesional.
 */
data class PatientFilteredEdiHistoryResult(
    val patientSubjectUuid: String,
    val patientEvaluations: List<SavedEvaluationSummary>,
    val unlinkedLegacyEvaluationsCount: Int
)
