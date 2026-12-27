package com.example.model

import com.example.persistence.PatientMasterRecord
import com.example.persistence.PatientNameStructureMode

/**
 * Room v4 — Lote 3:
 * Estado explícito del paciente maestro activo compartido entre Calculadora Antropométrica,
 * Prueba EDI y Huanca Test.
 */
enum class SharedActivePatientStatus {
    /** No existe ficha maestra activa seleccionada; no se inventa `patientSubjectUuid`. */
    NO_ACTIVE_PATIENT,
    /** Existe exactamente una ficha maestra cifrada activa y verificada en Room v4. */
    ACTIVE,
    /** La ficha maestra marcada como activa falló verificación criptográfica o resultó ilegible. */
    CORRUPTED_OR_UNAVAILABLE
}

/**
 * Contexto funcional para validar campos obligatorios en registro o edición de ficha maestra.
 */
enum class SharedPatientValidationContext {
    GENERAL_SHARED_IDENTIFICATION,
    ANTHROPOMETRY_CALCULADORA,
    EDI_EVALUATION,
    HUANCA_EVALUATION
}

/**
 * Resumen determinista de trabajo clínico abierto o pendiente de persistir del paciente actual
 * detectado antes de cambiar al paciente B.
 */
data class PatientSwitchUnsavedWorkSummary(
    val hasOpenEdiDraft: Boolean,
    val hasOpenHuancaDraft: Boolean,
    val hasUnsavedAnthropometry: Boolean,
    val ediAnsweredCount: Int,
    val huancaEvaluatedCount: Int,
    val summaryLines: List<String>
) {
    val hasAnyUnsavedWork: Boolean
        get() = hasOpenEdiDraft || hasOpenHuancaDraft || hasUnsavedAnthropometry
}

/**
 * Decisiones explícitas permitidas por el profesional ante un cambio de paciente A -> B
 * con trabajo clínico abierto o cambios pendientes.
 */
enum class PatientSwitchResolutionDecision {
    /** Guardar borradores pendientes del paciente A de forma confirmada y luego activar al paciente B. */
    SAVE_DRAFT_AND_SWITCH,
    /** Descartar cambios no guardados del paciente A y luego activar al paciente B. */
    DISCARD_UNSAVED_AND_SWITCH,
    /** Cancelar el cambio y mantener activo al paciente A con todos sus datos intactos. */
    CANCEL
}

/**
 * Estado pendiente de confirmación explícita para cambiar de paciente A -> B.
 * Mientras este estado esté presente, el paciente B NO está activo.
 */
data class PendingPatientSwitchConfirmation(
    val currentPatientSubjectUuid: String?,
    val currentPatientDisplayLabel: String,
    val targetPatientSubjectUuid: String,
    val targetPatientDisplayLabel: String,
    val unsavedWork: PatientSwitchUnsavedWorkSummary,
    val requestedAtEpochMillis: Long
)

/**
 * Campos demográficos clínicos sometidos a compuerta centralizada de impacto antes de aplicarse.
 */
enum class DemographicChangeField {
    FECHA_NACIMIENTO,
    SEXO_BIOLOGICO,
    PREMATUREZ,
    EDAD_GESTACIONAL
}

/**
 * Propuesta normalizada de datos generales/demográficos para la ficha maestra del paciente activo.
 */
data class DemographicChangeProposal(
    val firstNames: String,
    val lastNames: String,
    val nameStructureMode: PatientNameStructureMode = PatientNameStructureMode.STRUCTURED_SEPARATE,
    val legacyCombinedFullName: String = "",
    val fechaNacimiento: String,
    val sexo: SexoBiologico,
    val esPrematuro: Boolean,
    val egSemanas: Int,
    val egDias: Int,
    val ediBirthMaturityCondition: EdiBirthMaturityCondition,
    val ediEgRegistrada: Boolean
)

/**
 * Informe auditable de impacto clínico calculado antes de aplicar un cambio demográfico
 * (fecha de nacimiento, sexo biológico, prematurez o edad gestacional).
 */
data class DemographicChangeImpactReport(
    val changedFields: Set<DemographicChangeField>,
    val chronologicalAgeBeforeLabel: String,
    val chronologicalAgeAfterLabel: String,
    val chronologicalAgeChanged: Boolean,
    val correctedAgeBeforeLabel: String,
    val correctedAgeAfterLabel: String,
    val correctedAgeChanged: Boolean,
    val ediGroupBeforeNumber: Int?,
    val ediGroupAfterNumber: Int?,
    val ediGroupChanged: Boolean,
    val huancaPautaBeforeCode: String?,
    val huancaPautaAfterCode: String?,
    val huancaPautaChanged: Boolean,
    val whoAnthropometryBeforeSummary: String,
    val whoAnthropometryAfterSummary: String,
    val whoAnthropometryInterpretationChanged: Boolean,
    val hasActiveEdiClinicalResponses: Boolean,
    val hasActiveHuancaClinicalResponses: Boolean,
    val hasRecordedAnthropometryInputs: Boolean,
    val impactLines: List<String>
) {
    val hasAnyClinicalDataAtRisk: Boolean
        get() = hasActiveEdiClinicalResponses || hasActiveHuancaClinicalResponses || hasRecordedAnthropometryInputs

    val affectsClinicalInterpretation: Boolean
        get() = ediGroupChanged ||
            huancaPautaChanged ||
            whoAnthropometryInterpretationChanged ||
            (hasActiveEdiClinicalResponses && changedFields.isNotEmpty()) ||
            (hasActiveHuancaClinicalResponses && changedFields.isNotEmpty())

    val requiresExplicitConfirmation: Boolean
        get() = changedFields.isNotEmpty() && hasAnyClinicalDataAtRisk && affectsClinicalInterpretation
}

/**
 * Estado pendiente de confirmación explícita para un cambio demográfico con impacto clínico.
 * Jamás se aplica silenciosamente mientras existan respuestas clínicas y cambie el grupo EDI,
 * la pauta oficial de Huanca o la interpretación antropométrica OMS.
 */
data class PendingSharedDemographicChangeConfirmation(
    val patientSubjectUuid: String,
    val proposal: DemographicChangeProposal,
    val impact: DemographicChangeImpactReport,
    val sourceOrigin: String,
    val confirmationMessage: String
)

/**
 * Decisión explícita del profesional ante un cambio demográfico retenido por impacto clínico.
 */
enum class DemographicChangeConfirmationDecision {
    /** Confirmar y aplicar el cambio demográfico en Room v4 sin trasladar respuestas incompatibles ni alterar registros finalizados. */
    CONFIRM_APPLY_CHANGE,
    /** Cancelar el cambio demográfico y conservar íntegro el estado clínico y la ficha maestra actual. */
    CANCEL
}

/**
 * Resultado verificable de las operaciones de orquestación de ficha maestra compartida en `CredEdiViewModel`.
 * Ningún mensaje de error ni conflicto expone DNI en claro ni PII innecesaria.
 */
sealed class SharedPatientUiOperationResult {
    data class Success(
        val patient: PatientMasterRecord,
        val message: String
    ) : SharedPatientUiOperationResult()

    data class ClearedToNoActivePatient(
        val message: String
    ) : SharedPatientUiOperationResult()

    data class RequiresSwitchConfirmation(
        val confirmation: PendingPatientSwitchConfirmation,
        val message: String
    ) : SharedPatientUiOperationResult()

    data class RequiresDemographicConfirmation(
        val confirmation: PendingSharedDemographicChangeConfirmation,
        val message: String
    ) : SharedPatientUiOperationResult()

    data class ConflictDniAssignedToAnotherPatient(
        val conflictingOwnerSubjectUuid: String?,
        val maskedDni: String,
        val message: String
    ) : SharedPatientUiOperationResult()

    data class ValidationError(
        val reason: String
    ) : SharedPatientUiOperationResult()

    data class RepositoryNotConfigured(
        val reason: String
    ) : SharedPatientUiOperationResult()

    data class Failure(
        val reason: String,
        val cause: Throwable? = null
    ) : SharedPatientUiOperationResult()
}
