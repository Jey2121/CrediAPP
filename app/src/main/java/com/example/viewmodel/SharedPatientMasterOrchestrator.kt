package com.example.viewmodel

import com.example.model.AutosaveUiIndicatorState
import com.example.model.ClinicalAgeCalculator
import com.example.model.CredEdiUiState
import com.example.model.DemographicChangeField
import com.example.model.DemographicChangeImpactReport
import com.example.model.DemographicChangeProposal
import com.example.model.EdiBirthMaturityCondition
import com.example.model.EdiPhase1SessionManager
import com.example.model.FrbItem
import com.example.model.HuancaEvaluationSessionState
import com.example.model.HuancaOfficialCatalog
import com.example.model.PatientIdentificationData
import com.example.model.PatientSwitchUnsavedWorkSummary
import com.example.model.SavedHuancaEvaluationSummary
import com.example.model.SexoBiologico
import com.example.model.SharedActivePatientStatus
import com.example.model.SharedPatientValidationContext
import com.example.persistence.CreatePatientMasterRequest
import com.example.persistence.PatientMasterRecord
import com.example.persistence.PatientNameStructureMode
import com.example.persistence.SavedEvaluationSummary
import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs

/**
 * Room v4 — Lote 3:
 * Orquestador interno puro de validación, saneamiento de errores (sin exponer PII/DNI),
 * detección de trabajo clínico abierto/pendiente, análisis de impacto demográfico centralizado
 * y construcción de estado de espacio de trabajo aislado por ficha maestra de paciente.
 */
internal object SharedPatientMasterOrchestrator {

    private val EIGHT_DIGIT_REGEX = Regex("""\b\d{8}\b""")

    fun isValidPeruvianDni(raw: String): Boolean {
        val clean = raw.trim()
        return clean.length == 8 && clean.all { it in '0'..'9' }
    }

    fun maskDni(raw: String): String {
        val clean = raw.trim()
        return when {
            clean.isEmpty() -> ""
            clean.length <= 4 -> "••••"
            else -> "•".repeat(clean.length - 4) + clean.takeLast(4)
        }
    }

    /**
     * Sanea cualquier mensaje de error o conflicto para impedir que un DNI de 8 dígitos
     * en claro aparezca en mensajes de UI, estados o registros de diagnóstico.
     */
    fun sanitizeDiagnosticMessage(raw: String?, sensitiveDni: String = ""): String {
        var sanitized = raw?.trim().orEmpty()
        if (sanitized.isEmpty()) {
            return "Operación de identidad rechazada por validación o persistencia."
        }
        val cleanDni = sensitiveDni.trim()
        if (cleanDni.isNotEmpty() && sanitized.contains(cleanDni)) {
            sanitized = sanitized.replace(cleanDni, maskDni(cleanDni))
        }
        sanitized = EIGHT_DIGIT_REGEX.replace(sanitized) { match ->
            maskDni(match.value)
        }
        return sanitized
    }

    fun normalizeStrictCalendarDate(raw: String): String? {
        val trimmed = raw.trim().take(10)
        if (trimmed.isEmpty()) return ""
        val normalized = if (trimmed.length == 8 && trimmed.all { it.isDigit() }) {
            "${trimmed.substring(0, 2)}/${trimmed.substring(2, 4)}/${trimmed.substring(4, 8)}"
        } else {
            trimmed
        }
        val parts = normalized.split("/", "-", ".")
        if (parts.size != 3) return null
        val p0 = parts[0].trim().toIntOrNull() ?: return null
        val p1 = parts[1].trim().toIntOrNull() ?: return null
        val p2 = parts[2].trim().toIntOrNull() ?: return null

        val parsed = when {
            parts[0].trim().length == 4 &&
                p0 in 1900..2100 &&
                p1 in 1..12 &&
                p2 in 1..ClinicalAgeCalculator.daysInMonth(p0, p1) ->
                Triple(p2, p1, p0)
            parts[2].trim().length == 4 &&
                p2 in 1900..2100 &&
                p1 in 1..12 &&
                p0 in 1..ClinicalAgeCalculator.daysInMonth(p2, p1) ->
                Triple(p0, p1, p2)
            else -> return null
        }
        return String.format(Locale.US, "%02d/%02d/%04d", parsed.first, parsed.second, parsed.third)
    }

    fun validateCreatePatientRequest(
        request: CreatePatientMasterRequest,
        context: SharedPatientValidationContext,
        referenceEvaluationDate: String
    ): String? {
        val cleanDni = request.dni.trim()
        if (cleanDni.isNotEmpty() && !isValidPeruvianDni(cleanDni)) {
            return "El DNI debe contener exactamente 8 dígitos numéricos (conservando ceros a la izquierda) o quedar vacío."
        }

        val hasAnyName = when (request.nameStructureMode) {
            PatientNameStructureMode.STRUCTURED_SEPARATE ->
                request.firstNames.trim().isNotEmpty() || request.lastNames.trim().isNotEmpty()
            PatientNameStructureMode.LEGACY_COMBINED_UNCONFIRMED ->
                request.legacyCombinedFullName.trim().isNotEmpty()
        }

        val cleanBirthRaw = request.fechaNacimiento.trim()
        val normalizedBirth = normalizeStrictCalendarDate(cleanBirthRaw)
        if (cleanBirthRaw.isNotEmpty() && normalizedBirth == null) {
            return "La fecha de nacimiento ingresada no es una fecha calendario válida (DD/MM/AAAA)."
        }

        if (!normalizedBirth.isNullOrEmpty()) {
            val parsedBirth = ClinicalAgeCalculator.parseDate(normalizedBirth)
            val parsedEval = ClinicalAgeCalculator.parseDate(referenceEvaluationDate)
            if (parsedBirth != null && parsedEval != null) {
                val birthLocal = LocalDate.of(parsedBirth.year, parsedBirth.month, parsedBirth.day)
                val evalLocal = LocalDate.of(parsedEval.year, parsedEval.month, parsedEval.day)
                if (birthLocal.isAfter(evalLocal)) {
                    return "La fecha de nacimiento no puede ser posterior a la fecha de evaluación."
                }
            }
        }

        if (request.ediEgRegistrada) {
            val weeks = request.egSemanas
            if (weeks == null || weeks !in 20..44) {
                return "La edad gestacional registrada debe encontrarse entre 20 y 44 semanas."
            }
            if (request.egDias !in 0..6) {
                return "Los días adicionales de edad gestacional deben encontrarse entre 0 y 6."
            }
        }

        return when (context) {
            SharedPatientValidationContext.GENERAL_SHARED_IDENTIFICATION -> {
                if (!hasAnyName && normalizedBirth.isNullOrEmpty()) {
                    "Debe registrar al menos nombres/apellidos o la fecha de nacimiento para crear la ficha del paciente."
                } else {
                    null
                }
            }

            SharedPatientValidationContext.ANTHROPOMETRY_CALCULADORA -> {
                when {
                    normalizedBirth.isNullOrEmpty() ->
                        "La Calculadora Antropométrica requiere una fecha de nacimiento válida."
                    request.sexo == null ->
                        "La Calculadora Antropométrica requiere seleccionar el sexo biológico."
                    else -> null
                }
            }

            SharedPatientValidationContext.EDI_EVALUATION -> {
                when {
                    !hasAnyName ->
                        "La Prueba EDI requiere registrar los nombres o apellidos del paciente."
                    normalizedBirth.isNullOrEmpty() ->
                        "La Prueba EDI requiere una fecha de nacimiento válida."
                    else -> null
                }
            }

            SharedPatientValidationContext.HUANCA_EVALUATION -> {
                if (normalizedBirth.isNullOrEmpty()) {
                    "Huanca Test requiere una fecha de nacimiento válida."
                } else {
                    null
                }
            }
        }
    }

    fun validateDemographicProposal(
        proposal: DemographicChangeProposal,
        referenceEvaluationDate: String
    ): String? {
        val hasAnyName = when (proposal.nameStructureMode) {
            PatientNameStructureMode.STRUCTURED_SEPARATE ->
                proposal.firstNames.trim().isNotEmpty() || proposal.lastNames.trim().isNotEmpty()
            PatientNameStructureMode.LEGACY_COMBINED_UNCONFIRMED ->
                proposal.legacyCombinedFullName.trim().isNotEmpty()
        }
        val cleanBirthRaw = proposal.fechaNacimiento.trim()
        val normalizedBirth = normalizeStrictCalendarDate(cleanBirthRaw)
        if (cleanBirthRaw.isNotEmpty() && normalizedBirth == null) {
            return "La fecha de nacimiento propuesta no corresponde a una fecha calendario válida (DD/MM/AAAA)."
        }
        if (!hasAnyName && normalizedBirth.isNullOrEmpty()) {
            return "La ficha maestra del paciente requiere al menos nombres/apellidos o una fecha de nacimiento válida."
        }
        if (!normalizedBirth.isNullOrEmpty()) {
            val parsedBirth = ClinicalAgeCalculator.parseDate(normalizedBirth)
            val parsedEval = ClinicalAgeCalculator.parseDate(referenceEvaluationDate)
            if (parsedBirth != null && parsedEval != null) {
                val birthLocal = LocalDate.of(parsedBirth.year, parsedBirth.month, parsedBirth.day)
                val evalLocal = LocalDate.of(parsedEval.year, parsedEval.month, parsedEval.day)
                if (birthLocal.isAfter(evalLocal)) {
                    return "La fecha de nacimiento no puede ser posterior a la fecha de evaluación ($referenceEvaluationDate)."
                }
            }
        }
        if (proposal.ediEgRegistrada) {
            if (proposal.egSemanas !in 20..44) {
                return "La edad gestacional en semanas debe estar entre 20 y 44."
            }
            if (proposal.egDias !in 0..6) {
                return "Los días adicionales de edad gestacional deben estar entre 0 y 6."
            }
        }
        return null
    }

    /**
     * Detecta de forma determinista cualquier trabajo clínico abierto o pendiente de persistir
     * perteneciente al paciente actual antes de permitir cambiar a otro paciente.
     */
    fun detectUnsavedClinicalWork(
        state: CredEdiUiState,
        clinicalMutationRevision: Long,
        huancaMutationRevision: Long
    ): PatientSwitchUnsavedWorkSummary {
        val activeSession = state.ediEngineState.activeSession
        val ediAnsweredCount = activeSession.answeredCurrentCount +
            activeSession.answeredFallbackCount +
            activeSession.answeredFrbCount +
            activeSession.answeredEnCount
        val hasPendingEdiPersistence =
            clinicalMutationRevision > state.lastPersistedRevision ||
                state.persistenceIndicatorState == AutosaveUiIndicatorState.PENDING_CHANGES ||
                state.persistenceIndicatorState == AutosaveUiIndicatorState.ERROR

        val hasOpenEdiDraft = !state.isReadOnlyConsultationMode && (
            state.ediEngineState.hasAnyDataInCurrentEpisode ||
                (hasPendingEdiPersistence && state.lastSavedAtEpochMillis != null)
            )

        val huancaSession = state.huancaSessionState
        val huancaEvaluatedCount = huancaSession.milestoneRecords.size +
            huancaSession.initialCaregiverQuestions.answeredCount

        val hasPendingHuancaPersistence =
            huancaMutationRevision > huancaSession.lastPersistedRevision ||
                huancaSession.persistenceIndicatorState == AutosaveUiIndicatorState.PENDING_CHANGES ||
                huancaSession.persistenceIndicatorState == AutosaveUiIndicatorState.ERROR

        val hasOpenHuancaDraft = !huancaSession.isReadOnlyConsultationMode && (
            huancaSession.hasAnyRecordedData || hasPendingHuancaPersistence
            )

        val hasAnyAnthropometryMeasurement =
            state.hasPesoIngresado || state.hasLongitudIngresada || state.hasPerimetroCefalicoIngresado
        val hasUnsavedAnthropometry = !state.isReadOnlyConsultationMode &&
            hasAnyAnthropometryMeasurement &&
            (state.lastSavedAtEpochMillis == null || hasPendingEdiPersistence)

        val lines = buildList {
            if (hasOpenEdiDraft) {
                val detail = if (ediAnsweredCount > 0) {
                    "Evaluación EDI abierta ($ediAnsweredCount ítems registrados)"
                } else {
                    "Evaluación EDI en curso con cambios pendientes"
                }
                add(detail)
            }
            if (hasOpenHuancaDraft) {
                val detail = if (huancaEvaluatedCount > 0) {
                    "Evaluación Huanca Test en borrador ($huancaEvaluatedCount registros)"
                } else {
                    "Evaluación Huanca Test con cambios pendientes"
                }
                add(detail)
            }
            if (hasUnsavedAnthropometry) {
                add("Mediciones antropométricas ingresadas pendientes de guardar")
            }
        }

        return PatientSwitchUnsavedWorkSummary(
            hasOpenEdiDraft = hasOpenEdiDraft,
            hasOpenHuancaDraft = hasOpenHuancaDraft,
            hasUnsavedAnthropometry = hasUnsavedAnthropometry,
            ediAnsweredCount = ediAnsweredCount,
            huancaEvaluatedCount = huancaEvaluatedCount,
            summaryLines = lines
        )
    }

    /**
     * Compuerta centralizada de impacto demográfico (Sección 6):
     * Evalúa antes de aplicar si un cambio en fecha de nacimiento, sexo, prematurez o edad gestacional
     * modifica edad cronológica, edad corregida, grupo EDI, pauta Huanca o interpretación OMS.
     */
    fun assessDemographicChangeImpact(
        currentState: CredEdiUiState,
        proposal: DemographicChangeProposal
    ): DemographicChangeImpactReport {
        val normalizedBirth = normalizeStrictCalendarDate(proposal.fechaNacimiento)
            ?: proposal.fechaNacimiento.trim()

        val changedFields = buildSet {
            if (normalizedBirth != currentState.fechaNacimiento.trim()) {
                add(DemographicChangeField.FECHA_NACIMIENTO)
            }
            if (proposal.sexo != currentState.sexo) {
                add(DemographicChangeField.SEXO_BIOLOGICO)
            }
            if (proposal.esPrematuro != currentState.esPrematuro ||
                proposal.ediBirthMaturityCondition != currentState.ediBirthMaturityCondition
            ) {
                add(DemographicChangeField.PREMATUREZ)
            }
            val currentHasEffectiveEg = currentState.ediEgRegistrada || currentState.esPrematuro
            val proposalHasEffectiveEg = proposal.ediEgRegistrada || proposal.esPrematuro
            val currentEffectiveEgWeeks = if (currentHasEffectiveEg) currentState.egSemanas else 39
            val proposalEffectiveEgWeeks = if (proposalHasEffectiveEg) proposal.egSemanas else 39
            val currentEffectiveEgDays = if (currentHasEffectiveEg) currentState.egDias else 0
            val proposalEffectiveEgDays = if (proposalHasEffectiveEg) proposal.egDias else 0
            if (proposalEffectiveEgWeeks != currentEffectiveEgWeeks ||
                proposalEffectiveEgDays != currentEffectiveEgDays ||
                proposal.ediEgRegistrada != currentState.ediEgRegistrada
            ) {
                add(DemographicChangeField.EDAD_GESTACIONAL)
            }
        }

        val candidateState = currentState.copy(
            fechaNacimiento = normalizedBirth,
            sexo = proposal.sexo,
            esPrematuro = proposal.esPrematuro,
            egSemanas = proposal.egSemanas.coerceIn(20, 44),
            egDias = proposal.egDias.coerceIn(0, 6),
            ediBirthMaturityCondition = proposal.ediBirthMaturityCondition,
            ediEgRegistrada = proposal.ediEgRegistrada,
            ediEgSemanasInput = proposal.egSemanas.coerceIn(20, 44).toString(),
            ediManualGroupOverride = false
        )

        val chronoBefore = if (currentState.isChronologicalAgeVerifiable) {
            currentState.edadCronologicaAMD
        } else {
            "No verificable"
        }
        val chronoAfter = if (candidateState.isChronologicalAgeVerifiable) {
            candidateState.edadCronologicaAMD
        } else {
            "No verificable"
        }
        val chronologicalAgeChanged = chronoBefore != chronoAfter ||
            currentState.edadCronologicaTotalDias != candidateState.edadCronologicaTotalDias

        val correctedBefore = if (currentState.usaEdadCorregida) {
            currentState.edadEfectivaAMD
        } else {
            "No aplica (${currentState.edadEfectivaTipoLabel})"
        }
        val correctedAfter = if (candidateState.usaEdadCorregida) {
            candidateState.edadEfectivaAMD
        } else {
            "No aplica (${candidateState.edadEfectivaTipoLabel})"
        }
        val correctedAgeChanged = currentState.usaEdadCorregida != candidateState.usaEdadCorregida ||
            currentState.isCorrectedAgePending != candidateState.isCorrectedAgePending ||
            currentState.edadEfectivaMeses != candidateState.edadEfectivaMeses ||
            currentState.edadEfectivaDias != candidateState.edadEfectivaDias

        val ediComparisonBefore = currentState.ediCorrectedAgeComparison
        val ediComparisonAfter = candidateState.ediCorrectedAgeComparison
        val ediGroupBefore = ediComparisonBefore.automaticallyAssignedGroup?.groupNumber
            ?: ediComparisonBefore.calendarCredMethodResult.assignedGroup?.groupNumber
            ?: currentState.ediEngineState.activeGroupNumber.takeIf { currentState.isChronologicalAgeVerifiable }
        val ediGroupAfter = ediComparisonAfter.automaticallyAssignedGroup?.groupNumber
            ?: ediComparisonAfter.calendarCredMethodResult.assignedGroup?.groupNumber
        val ediGroupChanged = ediGroupBefore != ediGroupAfter ||
            ediComparisonBefore.autoSelectionStatus != ediComparisonAfter.autoSelectionStatus

        val huancaBefore = HuancaOfficialCatalog.selectPautaForState(currentState)
        val huancaAfter = HuancaOfficialCatalog.selectPautaForState(candidateState)
        val huancaPautaBeforeCode = huancaBefore.pautaOficial?.name
            ?: huancaBefore.category.name
        val huancaPautaAfterCode = huancaAfter.pautaOficial?.name
            ?: huancaAfter.category.name
        val huancaPautaChanged = huancaBefore.pautaOficial != huancaAfter.pautaOficial ||
            huancaBefore.category != huancaAfter.category

        val hasRecordedAnthropometryInputs =
            currentState.hasPesoIngresado ||
                currentState.hasLongitudIngresada ||
                currentState.hasPerimetroCefalicoIngresado

        val whoBeforeSummary = buildWhoSummaryLabel(currentState)
        val whoAfterSummary = buildWhoSummaryLabel(candidateState)
        val whoInterpretationChanged = hasRecordedAnthropometryInputs && (
            whoBeforeSummary != whoAfterSummary ||
                hasSignificantZScoreDelta(currentState.zScorePE, candidateState.zScorePE) ||
                hasSignificantZScoreDelta(currentState.zScoreTE, candidateState.zScoreTE) ||
                hasSignificantZScoreDelta(currentState.zScorePT, candidateState.zScorePT) ||
                hasSignificantZScoreDelta(currentState.zScoreImc, candidateState.zScoreImc) ||
                hasSignificantZScoreDelta(currentState.zScorePC, candidateState.zScorePC)
            )

        val hasActiveEdiResponses = !currentState.isReadOnlyConsultationMode &&
            currentState.ediEngineState.hasAnyDataInCurrentEpisode
        val hasActiveHuancaResponses = !currentState.huancaSessionState.isReadOnlyConsultationMode &&
            currentState.huancaSessionState.hasAnyRecordedData

        val impactLines = buildList {
            if (DemographicChangeField.SEXO_BIOLOGICO in changedFields) {
                add("Sexo biológico: ${currentState.sexo.label} → ${proposal.sexo.label}")
            }
            if (chronologicalAgeChanged) {
                add("Edad cronológica: $chronoBefore → $chronoAfter")
            }
            if (correctedAgeChanged) {
                add("Edad efectiva/corregida: $correctedBefore → $correctedAfter")
            }
            if (ediGroupChanged) {
                val b = ediGroupBefore?.let { "Grupo $it" } ?: "Sin grupo asignado"
                val a = ediGroupAfter?.let { "Grupo $it" } ?: "Sin grupo asignado"
                add("Grupo oficial EDI: $b → $a")
            }
            if (huancaPautaChanged) {
                add("Pauta oficial Huanca Test: $huancaPautaBeforeCode → $huancaPautaAfterCode")
            }
            if (whoInterpretationChanged) {
                add("Interpretación antropométrica OMS: $whoBeforeSummary → $whoAfterSummary")
            }
        }

        return DemographicChangeImpactReport(
            changedFields = changedFields,
            chronologicalAgeBeforeLabel = chronoBefore,
            chronologicalAgeAfterLabel = chronoAfter,
            chronologicalAgeChanged = chronologicalAgeChanged,
            correctedAgeBeforeLabel = correctedBefore,
            correctedAgeAfterLabel = correctedAfter,
            correctedAgeChanged = correctedAgeChanged,
            ediGroupBeforeNumber = ediGroupBefore,
            ediGroupAfterNumber = ediGroupAfter,
            ediGroupChanged = ediGroupChanged,
            huancaPautaBeforeCode = huancaPautaBeforeCode,
            huancaPautaAfterCode = huancaPautaAfterCode,
            huancaPautaChanged = huancaPautaChanged,
            whoAnthropometryBeforeSummary = whoBeforeSummary,
            whoAnthropometryAfterSummary = whoAfterSummary,
            whoAnthropometryInterpretationChanged = whoInterpretationChanged,
            hasActiveEdiClinicalResponses = hasActiveEdiResponses,
            hasActiveHuancaClinicalResponses = hasActiveHuancaResponses,
            hasRecordedAnthropometryInputs = hasRecordedAnthropometryInputs,
            impactLines = impactLines
        )
    }

    private fun hasSignificantZScoreDelta(before: Double, after: Double): Boolean {
        if (!before.isFinite() && !after.isFinite()) return false
        if (before.isFinite() != after.isFinite()) return true
        return abs(before - after) >= 0.05
    }

    private fun buildWhoSummaryLabel(state: CredEdiUiState): String {
        val parts = buildList {
            if (state.hasPesoIngresado) add("P/E:${state.evalPE.shortClassification}")
            if (state.hasLongitudIngresada) add("T/E:${state.evalTE.shortClassification}")
            if (state.hasPesoIngresado && state.hasLongitudIngresada) {
                add("P/T:${state.evalPT.shortClassification}")
                add("IMC/E:${state.evalIMCE.shortClassification}")
            }
            if (state.hasPerimetroCefalicoIngresado) add("PC/E:${state.evalPCE.shortClassification}")
        }
        return if (parts.isEmpty()) "Sin mediciones" else parts.joinToString(" · ")
    }

    fun buildFrbItemsForMaster(
        currentFrb: List<FrbItem>,
        esPrematuro: Boolean,
        egSemanas: Int,
        ediEgRegistrada: Boolean
    ): List<FrbItem> = currentFrb.map { item ->
        if (item.id != 1) {
            item
        } else if (esPrematuro) {
            when {
                ediEgRegistrada && egSemanas < 37 ->
                    item.copy(title = "Prematurez < 37 semanas ($egSemanas sem EG)", checked = true)
                ediEgRegistrada ->
                    item.copy(title = "Contradicción EG ($egSemanas sem EG vs Prematuro)", checked = false)
                else ->
                    item.copy(title = "Prematurez < 37 semanas (EG exacta no registrada)", checked = false)
            }
        } else if (ediEgRegistrada) {
            item.copy(title = "A término ($egSemanas sem EG)", checked = false)
        } else {
            item.copy(title = "Prematurez < 37 semanas (EG pendiente de registro)", checked = false)
        }
    }

    /**
     * Construye un espacio de trabajo completamente limpio y aislado para la ficha maestra activada,
     * sin inventar evaluaciones EDI ni Huanca, sin copiar respuestas de otro paciente y conservando
     * la pestaña actual y el historial filtrado estrictamente al paciente maestro activo.
     */
    fun buildCleanWorkspaceForMaster(
        previousState: CredEdiUiState,
        master: PatientMasterRecord,
        freshEvaluationUuid: String,
        freshHuancaUuid: String,
        filteredEdiHistory: List<SavedEvaluationSummary>,
        unlinkedLegacyCount: Int,
        filteredHuancaHistory: List<SavedHuancaEvaluationSummary>,
        registeredMasters: List<PatientMasterRecord>,
        hasHuancaPersistence: Boolean
    ): CredEdiUiState {
        val effectiveEgWeeks = (master.egSemanas ?: 32).coerceIn(20, 44)
        val effectiveEgDays = master.egDias.coerceIn(0, 6)
        val effectiveSexo = master.sexo ?: SexoBiologico.NINO
        val today = ClinicalAgeCalculator.todayFormatted()
        val baseClean = CredEdiUiState(
            evaluationUuid = freshEvaluationUuid,
            patientIdentification = master.toPatientIdentificationData(),
            persistenceIndicatorState = AutosaveUiIndicatorState.IDLE,
            persistenceStatusMessage = null,
            lastSavedAtEpochMillis = null,
            lastPersistedRevision = 0L,
            wasRestoredFromPersistence = false,
            persistenceRecoveryErrorMessage = null,
            savedEvaluationHistory = filteredEdiHistory,
            isEvaluationHistoryExpanded = previousState.isEvaluationHistoryExpanded,
            isReadOnlyConsultationMode = false,
            readOnlyEditableUnlockTrail = null,
            pendingDeleteEvaluationSummary = null,
            pendingDniChangePrompt = null,
            identityOperationStatusMessage = null,
            currentTab = previousState.currentTab,
            sexo = effectiveSexo,
            fechaNacimiento = master.fechaNacimiento,
            fechaEvaluacion = today,
            esPrematuro = master.esPrematuro,
            egSemanas = effectiveEgWeeks,
            egDias = effectiveEgDays,
            ediEgRegistrada = master.ediEgRegistrada,
            ediBirthMaturityCondition = master.ediBirthMaturityCondition,
            ediFechaEval = today,
            ediEgSemanasInput = effectiveEgWeeks.toString(),
            ediEngineState = EdiPhase1SessionManager.createInitialState(1),
            huancaSessionState = HuancaEvaluationSessionState(
                huancaEvaluationUuid = freshHuancaUuid,
                isRoomPersistenceEnabled = hasHuancaPersistence,
                savedPatientHuancaHistory = filteredHuancaHistory
            ),
            sharedActivePatientStatus = SharedActivePatientStatus.ACTIVE,
            activePatientMaster = master,
            registeredPatientMasters = registeredMasters,
            filteredPatientEdiHistory = filteredEdiHistory,
            unlinkedLegacyEdiEvaluationsCount = unlinkedLegacyCount,
            pendingPatientSwitchConfirmation = null,
            pendingSharedDemographicChangeConfirmation = null,
            sharedPatientLastErrorOrConflictMessage = null
        )
        return baseClean.copy(
            frbItems = buildFrbItemsForMaster(
                currentFrb = baseClean.frbItems,
                esPrematuro = master.esPrematuro,
                egSemanas = effectiveEgWeeks,
                ediEgRegistrada = master.ediEgRegistrada
            )
        )
    }

    /**
     * Construye el estado explícito `NO_ACTIVE_PATIENT` cuando no existe paciente maestro activo
     * en Room v4: no fabrica un `patientSubjectUuid` ficticio ni selecciona otro paciente.
     */
    fun buildNoActivePatientWorkspace(
        previousState: CredEdiUiState,
        freshEvaluationUuid: String,
        freshHuancaUuid: String,
        registeredMasters: List<PatientMasterRecord>,
        unlinkedLegacyCount: Int,
        hasHuancaPersistence: Boolean,
        status: SharedActivePatientStatus = SharedActivePatientStatus.NO_ACTIVE_PATIENT,
        statusErrorMessage: String? = null
    ): CredEdiUiState {
        val today = ClinicalAgeCalculator.todayFormatted()
        return CredEdiUiState(
            evaluationUuid = freshEvaluationUuid,
            patientIdentification = PatientIdentificationData(patientSubjectUuid = null),
            persistenceIndicatorState = if (status == SharedActivePatientStatus.CORRUPTED_OR_UNAVAILABLE) {
                AutosaveUiIndicatorState.ERROR
            } else {
                AutosaveUiIndicatorState.IDLE
            },
            persistenceStatusMessage = statusErrorMessage,
            lastSavedAtEpochMillis = null,
            lastPersistedRevision = 0L,
            wasRestoredFromPersistence = false,
            persistenceRecoveryErrorMessage = statusErrorMessage,
            savedEvaluationHistory = emptyList(),
            isEvaluationHistoryExpanded = previousState.isEvaluationHistoryExpanded,
            isReadOnlyConsultationMode = false,
            currentTab = previousState.currentTab,
            fechaNacimiento = "",
            fechaEvaluacion = today,
            ediFechaEval = today,
            ediEngineState = EdiPhase1SessionManager.createInitialState(1),
            huancaSessionState = HuancaEvaluationSessionState(
                huancaEvaluationUuid = freshHuancaUuid,
                isRoomPersistenceEnabled = hasHuancaPersistence,
                savedPatientHuancaHistory = emptyList()
            ),
            sharedActivePatientStatus = status,
            activePatientMaster = null,
            registeredPatientMasters = registeredMasters,
            filteredPatientEdiHistory = emptyList(),
            unlinkedLegacyEdiEvaluationsCount = unlinkedLegacyCount,
            pendingPatientSwitchConfirmation = null,
            pendingSharedDemographicChangeConfirmation = null,
            sharedPatientLastErrorOrConflictMessage = statusErrorMessage
        )
    }
}
