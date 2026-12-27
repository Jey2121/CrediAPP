package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import com.example.model.AutosaveUiIndicatorState
import com.example.model.CredEdiUiState
import com.example.model.HuancaAgeColumn
import com.example.model.HuancaAreaProgressSummary
import com.example.model.HuancaBinaryAnswer
import com.example.model.HuancaCaregiverReportReliability
import com.example.model.HuancaClinicalInterpretationEngine
import com.example.model.HuancaClinicalInterpretationResult
import com.example.model.HuancaClinicalInterpretationStatus
import com.example.model.HuancaEvaluationSessionState
import com.example.model.HuancaGlobalProgressSummary
import com.example.model.HuancaInformationSource
import com.example.model.HuancaInitialCaregiverQuestions
import com.example.model.HuancaMilestone
import com.example.model.HuancaMilestoneEvaluationRecord
import com.example.model.HuancaMilestoneRating
import com.example.model.HuancaOfficialCatalog
import com.example.model.HuancaPautaSelectionResult
import com.example.model.HuancaPautaStateCategory
import com.example.model.HuancaPendingDiscardConfirmation
import com.example.model.HuancaPersistenceStatus
import com.example.model.SavedHuancaEvaluationSummary
import com.example.ui.components.CredTopMenuButton
import com.example.ui.components.SharedPatientCardDisplaySnapshot
import com.example.ui.components.SharedPatientCardModule
import com.example.ui.components.SharedPatientIdentificationCard

enum class HuancaInternalView {
    PRINCIPAL,
    REGISTRO_HITO,
    RESULTADOS_VIGILANCIA
}

enum class HuancaNeuroArea(
    val title: String,
    val description: String,
    val tagSuffix: String,
    val badgeBg: Color,
    val badgeBorder: Color,
    val iconTint: Color
) {
    MOTOR_GRUESO(
        title = "Motor grueso",
        description = "Control postural y locomoción",
        tagSuffix = "motor_grueso",
        badgeBg = Color(0xFFEEF4FF),
        badgeBorder = Color(0xFFD9E6FF),
        iconTint = Color(0xFF1A6BFF)
    ),
    MOTOR_FINO(
        title = "Motor fino",
        description = "Manipulación y coordinación óculo-manual",
        tagSuffix = "motor_fino",
        badgeBg = Color(0xFFEAFBF3),
        badgeBorder = Color(0xFFCFF4E2),
        iconTint = Color(0xFF009B5A)
    ),
    SOCIAL(
        title = "Social",
        description = "Interacción afectiva y socialización",
        tagSuffix = "social",
        badgeBg = Color(0xFFF3EEFF),
        badgeBorder = Color(0xFFE3D7FF),
        iconTint = Color(0xFF6E35FF)
    ),
    COGNITIVA(
        title = "Cognitiva",
        description = "Procesamiento y resolución de problemas",
        tagSuffix = "cognitiva",
        badgeBg = Color(0xFFFFF8E8),
        badgeBorder = Color(0xFFFDE8B9),
        iconTint = Color(0xFFD97706)
    ),
    HABLA_LENGUAJE(
        title = "Habla / lenguaje",
        description = "Expresión verbal y comprensión auditiva",
        tagSuffix = "habla_lenguaje",
        badgeBg = Color(0xFFFFF0F1),
        badgeBorder = Color(0xFFFFD8DB),
        iconTint = Color(0xFFE11D48)
    )
}

enum class HuancaDemoRating(
    val label: String,
    val tagSuffix: String,
    val clinicalRating: HuancaMilestoneRating
) {
    CUMPLE("Cumple", "cumple", HuancaMilestoneRating.SI),
    NO_CUMPLE("No cumple", "no_cumple", HuancaMilestoneRating.NO),
    NO_EVALUADO("No evaluado", "no_evaluado", HuancaMilestoneRating.SIN_EVALUAR)
}

private val HuancaScreenBg = Color(0xFFF5F8FC)
private val HuancaNavy = Color(0xFF0F172A)
private val HuancaPrimaryBlue = Color(0xFF1A6BFF)
private val HuancaCardBorder = Color(0xFFE5ECF5)
private val HuancaFieldBg = Color(0xFFF7F9FC)
private val HuancaFieldBorder = Color(0xFFEBF0F7)
private val HuancaMutedText = Color(0xFF64748B)
private val HuancaLabelText = Color(0xFF75859B)

@Composable
fun HuancaTestScreen(
    state: CredEdiUiState = CredEdiUiState(),
    onSelectMilestoneSource: ((String, HuancaInformationSource) -> Unit)? = null,
    onSelectCaregiverReliability: ((String, HuancaCaregiverReportReliability) -> Unit)? = null,
    onSelectMilestoneRating: ((String, HuancaMilestoneRating) -> Unit)? = null,
    onUpdateMilestoneObservation: ((String, String) -> Unit)? = null,
    onUpdateGeneralObservation: ((String) -> Unit)? = null,
    onUpdateInitialQuestionPreocupacion: ((HuancaBinaryAnswer) -> Unit)? = null,
    onUpdateInitialQuestionProblemas: ((HuancaBinaryAnswer) -> Unit)? = null,
    onUpdateInitialQuestionPerdidaHabilidades: ((HuancaBinaryAnswer) -> Unit)? = null,
    onUpdateInitialQuestionsObservation: ((String) -> Unit)? = null,
    onCancelDiscardConfirmation: (() -> Unit)? = null,
    onConfirmDiscardAndContinue: (() -> Unit)? = null,
    onSaveEvaluationManually: (() -> Unit)? = null,
    onToggleHuancaHistory: (() -> Unit)? = null,
    onStartNewHuancaEvaluation: (() -> Unit)? = null,
    onRestoreHuancaEvaluationFromHistory: ((String) -> Unit)? = null,
    onViewFinalizedHuancaEvaluationReadOnly: ((String) -> Unit)? = null,
    onUpdateProfessionalDecision: ((String, String) -> Unit)? = null,
    onFinalizeHuancaEvaluation: ((Boolean) -> Unit)? = null,
    onNavigateToEdi: (() -> Unit)? = null,
    onOpenRegisterPatient: () -> Unit = {},
    onOpenEditPatient: () -> Unit = {},
    onOpenSwitchPatient: () -> Unit = {},
    onDismissSharedPatientError: () -> Unit = {},
    onRetryPatientMasterSave: () -> Unit = {},
    onOpenMenu: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var currentViewName by rememberSaveable { mutableStateOf(HuancaInternalView.PRINCIPAL.name) }
    var selectedAreaName by rememberSaveable { mutableStateOf(HuancaNeuroArea.MOTOR_GRUESO.name) }
    // Selector manual en modo consulta: permite explorar las 8 pautas oficiales sin alterar
    // en ningún momento el estado oficial calculado del paciente.
    var consultativePautaName by rememberSaveable { mutableStateOf<String?>(null) }
    // Hito actualmente visualizado dentro de «Registro de Hito»
    var selectedMilestoneId by rememberSaveable { mutableStateOf<String?>(null) }
    var principalProvisionalNotice by rememberSaveable { mutableStateOf<String?>(null) }
    var registroProvisionalNotice by rememberSaveable { mutableStateOf<String?>(null) }
    var resultadosProvisionalNotice by rememberSaveable { mutableStateOf<String?>(null) }

    // Soporte autónomo cuando HuancaTestScreen se monta aisladamente en pruebas sin ViewModel:
    var standaloneSessionState by remember { mutableStateOf(state.huancaSessionState) }
    LaunchedEffect(state.huancaSessionState) {
        standaloneSessionState = state.huancaSessionState
    }
    val usesExternalCallbacks = onSelectMilestoneSource != null ||
        onSelectCaregiverReliability != null ||
        onSelectMilestoneRating != null ||
        onUpdateMilestoneObservation != null ||
        onUpdateGeneralObservation != null ||
        onUpdateInitialQuestionPreocupacion != null ||
        onUpdateInitialQuestionProblemas != null ||
        onUpdateInitialQuestionPerdidaHabilidades != null ||
        onUpdateInitialQuestionsObservation != null ||
        onSaveEvaluationManually != null ||
        onToggleHuancaHistory != null ||
        onStartNewHuancaEvaluation != null ||
        onRestoreHuancaEvaluationFromHistory != null ||
        onViewFinalizedHuancaEvaluationReadOnly != null ||
        onUpdateProfessionalDecision != null ||
        onFinalizeHuancaEvaluation != null ||
        onNavigateToEdi != null

    val effectiveSessionState: HuancaEvaluationSessionState = if (usesExternalCallbacks) {
        state.huancaSessionState
    } else {
        standaloneSessionState
    }

    val handleSelectSource: (String, HuancaInformationSource) -> Unit = { hitoId, source ->
        if (onSelectMilestoneSource != null) {
            onSelectMilestoneSource(hitoId, source)
        } else {
            val rec = standaloneSessionState.recordForMilestone(hitoId).withSelectedSource(source)
            standaloneSessionState = standaloneSessionState.copy(
                milestoneRecords = standaloneSessionState.milestoneRecords + (hitoId to rec),
                lastSessionStatusMessage = rec.validationNotice
            )
        }
    }

    val handleSelectReliability: (String, HuancaCaregiverReportReliability) -> Unit = { hitoId, rel ->
        if (onSelectCaregiverReliability != null) {
            onSelectCaregiverReliability(hitoId, rel)
        } else {
            val rec = standaloneSessionState.recordForMilestone(hitoId).withCaregiverReliability(rel)
            standaloneSessionState = standaloneSessionState.copy(
                milestoneRecords = standaloneSessionState.milestoneRecords + (hitoId to rec),
                lastSessionStatusMessage = rec.validationNotice
            )
        }
    }

    val handleSelectRating: (String, HuancaMilestoneRating) -> Unit = { hitoId, rating ->
        if (onSelectMilestoneRating != null) {
            onSelectMilestoneRating(hitoId, rating)
        } else {
            val rec = standaloneSessionState.recordForMilestone(hitoId).withSelectedRating(rating)
            standaloneSessionState = standaloneSessionState.copy(
                milestoneRecords = standaloneSessionState.milestoneRecords + (hitoId to rec),
                lastSessionStatusMessage = rec.validationNotice
            )
        }
    }

    val handleUpdateMilestoneObservation: (String, String) -> Unit = { hitoId, obs ->
        if (onUpdateMilestoneObservation != null) {
            onUpdateMilestoneObservation(hitoId, obs)
        } else {
            val rec = standaloneSessionState.recordForMilestone(hitoId).withClinicalObservation(obs)
            standaloneSessionState = standaloneSessionState.copy(
                milestoneRecords = standaloneSessionState.milestoneRecords + (hitoId to rec)
            )
        }
    }

    val handleUpdateGeneralObservation: (String) -> Unit = { obs ->
        if (onUpdateGeneralObservation != null) {
            onUpdateGeneralObservation(obs)
        } else {
            standaloneSessionState = standaloneSessionState.copy(generalClinicalObservation = obs)
        }
    }

    val handleUpdateQ1: (HuancaBinaryAnswer) -> Unit = { ans ->
        if (onUpdateInitialQuestionPreocupacion != null) {
            onUpdateInitialQuestionPreocupacion(ans)
        } else {
            standaloneSessionState = standaloneSessionState.copy(
                initialCaregiverQuestions = standaloneSessionState.initialCaregiverQuestions.copy(
                    preocupacionPorDesarrollo = ans
                )
            )
        }
    }

    val handleUpdateQ2: (HuancaBinaryAnswer) -> Unit = { ans ->
        if (onUpdateInitialQuestionProblemas != null) {
            onUpdateInitialQuestionProblemas(ans)
        } else {
            standaloneSessionState = standaloneSessionState.copy(
                initialCaregiverQuestions = standaloneSessionState.initialCaregiverQuestions.copy(
                    problemasConductaAprendizaje = ans
                )
            )
        }
    }

    val handleUpdateQ3: (HuancaBinaryAnswer) -> Unit = { ans ->
        if (onUpdateInitialQuestionPerdidaHabilidades != null) {
            onUpdateInitialQuestionPerdidaHabilidades(ans)
        } else {
            standaloneSessionState = standaloneSessionState.copy(
                initialCaregiverQuestions = standaloneSessionState.initialCaregiverQuestions.copy(
                    perdidaHabilidadesPrevias = ans
                )
            )
        }
    }

    val handleUpdateInitialQuestionsObs: (String) -> Unit = { obs ->
        if (onUpdateInitialQuestionsObservation != null) {
            onUpdateInitialQuestionsObservation(obs)
        } else {
            standaloneSessionState = standaloneSessionState.copy(
                initialCaregiverQuestions = standaloneSessionState.initialCaregiverQuestions.copy(
                    observacionPreguntasIniciales = obs
                )
            )
        }
    }

    val handleUpdateProfessionalDecision: (String, String) -> Unit = { summary, rationale ->
        if (onUpdateProfessionalDecision != null) {
            onUpdateProfessionalDecision(summary, rationale)
        } else if (!standaloneSessionState.isReadOnlyConsultationMode) {
            standaloneSessionState = standaloneSessionState.copy(
                professionalClinicalDecision = standaloneSessionState.professionalClinicalDecision.copy(
                    decisionSummary = summary,
                    clinicalRationale = rationale
                )
            )
        }
    }

    val currentView = HuancaInternalView.entries.firstOrNull { it.name == currentViewName }
        ?: HuancaInternalView.PRINCIPAL
    val selectedArea = HuancaNeuroArea.entries.firstOrNull { it.name == selectedAreaName }
        ?: HuancaNeuroArea.MOTOR_GRUESO
    val consultativePauta = HuancaAgeColumn.entries.firstOrNull { it.name == consultativePautaName }

    // Hallazgo 2A: En modo consulta histórica de solo lectura, utilizar EXCLUSIVAMENTE los datos
    // almacenados en el snapshot histórico (capturedContext + copia histórica del catálogo).
    // Jamás recalcular controles históricos con la edad o pauta activa del paciente.
    val isHistoricalReadOnly = effectiveSessionState.isReadOnlyConsultationMode
    val historicalContext = effectiveSessionState.capturedContext
    val hasValidHistoricalSnapshot =
        historicalContext != null && historicalContext.hasIndispensableHistoricalData
    val isMissingIndispensableHistoricalData = isHistoricalReadOnly && !hasValidHistoricalSnapshot

    val pautaSelectionResult: HuancaPautaSelectionResult = when {
        isHistoricalReadOnly && hasValidHistoricalSnapshot ->
            historicalContext!!.toHistoricalPautaSelectionResult()
        isHistoricalReadOnly ->
            HuancaPautaSelectionResult(
                category = HuancaPautaStateCategory.NOT_DETERMINED_MISSING_DATA,
                pautaOficial = null,
                badgeText = "Dato histórico indispensable no disponible",
                governingAgeLabel = "Edad histórica no disponible",
                governingAgeValueAMD = "Dato histórico no disponible",
                reasonDescription = "Advertencia: El snapshot histórico de esta evaluación en modo de solo lectura carece de datos indispensables (fechas, edad o pauta). No se sustituye ni recalcula con la edad actual del paciente.",
                usesCorrectedAgeAsOperationalCriterion = false,
                operationalCriterionNotice = null
            )
        else -> HuancaOfficialCatalog.selectPautaForState(state)
    }

    // Pauta activa para explorar los hitos:
    // - En modo consulta histórica de solo lectura, se fija estrictamente en la pauta histórica del snapshot.
    // - En sesión activa, se usa el modo consulta manual (si fue seleccionado) o la pauta oficial calculada.
    val activeExplorationPauta: HuancaAgeColumn? = if (isHistoricalReadOnly) {
        pautaSelectionResult.pautaOficial
    } else {
        consultativePauta ?: pautaSelectionResult.pautaOficial
    }

    // Catálogo efectivo: en modo histórico de solo lectura prioriza la copia histórica del catálogo
    // almacenada en capturedContext (si existe) en lugar del catálogo vigente.
    val effectiveCatalogMilestones: List<HuancaMilestone> =
        effectiveSessionState.resolveEffectiveCatalogMilestones()

    // Resumen dinámico de contadores por área y global usando la pauta y catálogo efectivos
    val progressSummary: HuancaGlobalProgressSummary =
        effectiveSessionState.computeProgressSummary(activeExplorationPauta, effectiveCatalogMilestones)

    // HUANCA-03C: Motor determinista de interpretación clínica según Anexo N.º 10 (NTS N.º 238-MINSA/DGIESP-2025)
    val isManualConsultativeModeActive: Boolean = !isHistoricalReadOnly && consultativePauta != null
    val clinicalInterpretation: HuancaClinicalInterpretationResult =
        HuancaClinicalInterpretationEngine.evaluate(
            pautaSelectionResult = pautaSelectionResult,
            sessionState = effectiveSessionState,
            isManualConsultativeModeActive = isManualConsultativeModeActive,
            catalogMilestones = effectiveCatalogMilestones
        )

    // Hitos aplicables al área seleccionada según la pauta y catálogo efectivos
    val applicableMilestonesForSelectedArea: List<HuancaMilestone> = effectiveCatalogMilestones
        .filter {
            it.area == selectedArea &&
                (activeExplorationPauta == null || it.edadColumna.ordenColumna <= activeExplorationPauta.ordenColumna)
        }
        .sortedBy { it.edadColumna.ordenColumna }

    // Selección inicial del hito en Registro de Hito:
    // Por decisión acordada, selecciona inicialmente el hito de la columna de la pauta activa
    // o el hito aplicable más reciente del área (el último en orden cronológico aplicable).
    val currentMilestone: HuancaMilestone = applicableMilestonesForSelectedArea
        .firstOrNull { it.idInterno == selectedMilestoneId }
        ?: applicableMilestonesForSelectedArea.lastOrNull()
        ?: HuancaOfficialCatalog.getMilestonesByArea(selectedArea).last()

    val currentMilestoneRecord: HuancaMilestoneEvaluationRecord =
        effectiveSessionState.recordForMilestone(currentMilestone.idInterno)

    // Botón físico o gesto Atrás de Android: si está en Registro de Hito o Resultados de Vigilancia,
    // regresa a Huanca Test Principal sin salir del módulo ni perder datos del paciente.
    if (currentView != HuancaInternalView.PRINCIPAL) {
        BackHandler {
            currentViewName = HuancaInternalView.PRINCIPAL.name
        }
    }

    val patientNameDisplay = if (isHistoricalReadOnly) {
        historicalContext?.patientIdentifierOrAlias
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: if (hasValidHistoricalSnapshot) "No registrado" else "Dato histórico no disponible"
    } else {
        (state.activePatientMaster?.displayFullName?.takeIf { it.isNotBlank() }
            ?: state.patientIdentification.patientIdentifierOrAlias.trim())
            .ifEmpty { "No registrado" }
    }

    val patientDniDisplay = if (isHistoricalReadOnly) {
        historicalContext?.clinicalRecordCode
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: if (hasValidHistoricalSnapshot) "No registrado" else "Dato histórico no disponible"
    } else {
        (state.activePatientMaster?.dni ?: state.patientIdentification.clinicalRecordCode)
            .trim()
            .ifEmpty { if (state.activePatientMaster != null) "Sin DNI" else "No registrado" }
    }

    val historicalBirthDateDisplay = if (isHistoricalReadOnly) {
        historicalContext?.fechaNacimiento
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: "Dato histórico no disponible"
    } else {
        state.fechaNacimiento.trim().ifEmpty { "No registrada" }
    }

    val historicalEvalDateDisplay = if (isHistoricalReadOnly) {
        historicalContext?.fechaEvaluacion
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: "Dato histórico no disponible"
    } else {
        state.fechaEvaluacion.trim().ifEmpty { "No registrada" }
    }

    val chronologicalAgeDisplay = if (isHistoricalReadOnly) {
        if (hasValidHistoricalSnapshot) {
            historicalContext!!.chronologicalAgeLabel
        } else {
            "Dato histórico no disponible"
        }
    } else if (state.ediHasFechaNacimientoValida) {
        state.edadCronologicaAMD
    } else {
        "No disponible"
    }

    // Reutilizar el cálculo existente de edad corregida en sesión activa,
    // o exclusivamente el valor del snapshot histórico en modo de solo lectura.
    val correctedAgeDisplay = if (isHistoricalReadOnly) {
        if (hasValidHistoricalSnapshot) {
            historicalContext!!.correctedAgeLabel.ifBlank { "Dato histórico no disponible" }
        } else {
            "Dato histórico no disponible"
        }
    } else {
        when {
            !state.ediHasFechaNacimientoValida -> "No disponible"
            state.ediHasGestationalContradiction -> "No disponible"
            state.isCorrectedAgePending -> "No disponible"
            state.isBirthMaturityConfirmationPendingInUnder24m -> "No disponible"
            state.aplicaEdadCorregida -> state.edadCorregidaNumericaAMD
            else -> "No aplica"
        }
    }

    val ageAvailabilitySummary = if (isHistoricalReadOnly) {
        if (hasValidHistoricalSnapshot) {
            "Snapshot histórico ($chronologicalAgeDisplay · Eval.: $historicalEvalDateDisplay)"
        } else {
            "Dato histórico no disponible"
        }
    } else if (state.ediHasFechaNacimientoValida) {
        "Disponible en CRED ($chronologicalAgeDisplay)"
    } else {
        "No disponible"
    }

    val hasValidBirthDateForUi = if (isHistoricalReadOnly) {
        hasValidHistoricalSnapshot
    } else {
        state.ediHasFechaNacimientoValida
    }

    val huancaSnapshotSubjectUuid = state.patientIdentification.patientSubjectUuid?.takeIf { it.isNotBlank() }
    val huancaComparisonMaster = state.activePatientMaster?.takeIf {
        huancaSnapshotSubjectUuid == null || it.patientSubjectUuid == huancaSnapshotSubjectUuid
    } ?: state.registeredPatientMasters.firstOrNull {
        huancaSnapshotSubjectUuid != null && it.patientSubjectUuid == huancaSnapshotSubjectUuid
    }
    val huancaSnapshotDiffersFromActive = isHistoricalReadOnly &&
        hasValidHistoricalSnapshot &&
        huancaComparisonMaster != null &&
        (
            historicalContext!!.patientIdentifierOrAlias.trim() != huancaComparisonMaster.displayFullName ||
                historicalContext.clinicalRecordCode.trim() != huancaComparisonMaster.dni ||
                (huancaComparisonMaster.fechaNacimiento.isNotBlank() &&
                    historicalContext.fechaNacimiento.trim() != huancaComparisonMaster.fechaNacimiento)
        )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(HuancaScreenBg)
            .testTag("huanca_test_screen"),
        contentAlignment = Alignment.TopCenter
    ) {
        when (currentView) {
            HuancaInternalView.PRINCIPAL -> HuancaPrincipalView(
                state = state,
                patientName = patientNameDisplay,
                patientDni = patientDniDisplay,
                chronologicalAge = chronologicalAgeDisplay,
                correctedAge = correctedAgeDisplay,
                historicalBirthDate = historicalBirthDateDisplay,
                historicalEvalDate = historicalEvalDateDisplay,
                isMissingIndispensableHistoricalData = isMissingIndispensableHistoricalData,
                historicalSnapshotDiffersFromActive = huancaSnapshotDiffersFromActive,
                hasValidBirthDate = hasValidBirthDateForUi,
                pautaSelectionResult = pautaSelectionResult,
                consultativePauta = if (isHistoricalReadOnly) null else consultativePauta,
                activeExplorationPauta = activeExplorationPauta,
                sessionState = effectiveSessionState,
                progressSummary = progressSummary,
                onSelectConsultativePauta = { pauta ->
                    if (!isHistoricalReadOnly) {
                        consultativePautaName = if (consultativePauta == pauta) null else pauta?.name
                        selectedMilestoneId = null
                    }
                },
                onUpdateQ1 = handleUpdateQ1,
                onUpdateQ2 = handleUpdateQ2,
                onUpdateQ3 = handleUpdateQ3,
                onUpdateInitialQuestionsObs = handleUpdateInitialQuestionsObs,
                provisionalNotice = principalProvisionalNotice,
                onOpenArea = { area ->
                    selectedAreaName = area.name
                    val areaMilestones = effectiveCatalogMilestones
                        .filter {
                            it.area == area &&
                                (activeExplorationPauta == null || it.edadColumna.ordenColumna <= activeExplorationPauta.ordenColumna)
                        }
                        .sortedBy { it.edadColumna.ordenColumna }
                    selectedMilestoneId = areaMilestones.lastOrNull()?.idInterno
                    registroProvisionalNotice = null
                    currentViewName = HuancaInternalView.REGISTRO_HITO.name
                },
                onOpenResultados = {
                    resultadosProvisionalNotice = null
                    currentViewName = HuancaInternalView.RESULTADOS_VIGILANCIA.name
                },
                onSaveEvaluationClick = {
                    if (effectiveSessionState.isRoomPersistenceEnabled && onSaveEvaluationManually != null) {
                        onSaveEvaluationManually()
                        principalProvisionalNotice = null
                    } else {
                        principalProvisionalNotice =
                            "Guardado pendiente: el almacenamiento local no está activo en esta instancia."
                    }
                },
                onViewHistoryClick = {
                    if (effectiveSessionState.isRoomPersistenceEnabled && onToggleHuancaHistory != null) {
                        onToggleHuancaHistory()
                        principalProvisionalNotice = null
                    } else {
                        principalProvisionalNotice =
                            "El historial de Huanca Test requiere almacenamiento local activo."
                    }
                },
                onStartNewHuancaEvaluationClick = {
                    if (onStartNewHuancaEvaluation != null) {
                        onStartNewHuancaEvaluation()
                    }
                },
                onRestoreHuancaEvaluationFromHistory = { targetUuid ->
                    if (onRestoreHuancaEvaluationFromHistory != null) {
                        onRestoreHuancaEvaluationFromHistory(targetUuid)
                    }
                },
                onViewFinalizedHuancaEvaluationReadOnly = { targetUuid ->
                    if (onViewFinalizedHuancaEvaluationReadOnly != null) {
                        onViewFinalizedHuancaEvaluationReadOnly(targetUuid)
                    }
                },
                onOpenRegisterPatient = onOpenRegisterPatient,
                onOpenEditPatient = onOpenEditPatient,
                onOpenSwitchPatient = onOpenSwitchPatient,
                onDismissSharedPatientError = onDismissSharedPatientError,
                onRetryPatientMasterSave = onRetryPatientMasterSave,
                onOpenMenu = onOpenMenu
            )

            HuancaInternalView.REGISTRO_HITO -> HuancaRegistroHitoView(
                patientName = patientNameDisplay,
                patientDni = patientDniDisplay,
                chronologicalAge = chronologicalAgeDisplay,
                historicalBirthDate = historicalBirthDateDisplay,
                historicalEvalDate = historicalEvalDateDisplay,
                isMissingIndispensableHistoricalData = isMissingIndispensableHistoricalData,
                selectedArea = selectedArea,
                pautaSelectionResult = pautaSelectionResult,
                consultativePauta = if (isHistoricalReadOnly) null else consultativePauta,
                activeExplorationPauta = activeExplorationPauta,
                applicableMilestones = applicableMilestonesForSelectedArea,
                currentMilestone = currentMilestone,
                currentMilestoneRecord = currentMilestoneRecord,
                sessionState = effectiveSessionState,
                onSelectMilestone = { milestone ->
                    selectedMilestoneId = milestone.idInterno
                    registroProvisionalNotice = null
                },
                onSelectInformationSource = { source ->
                    handleSelectSource(currentMilestone.idInterno, source)
                    registroProvisionalNotice = null
                },
                onSelectCaregiverReliability = { reliability ->
                    handleSelectReliability(currentMilestone.idInterno, reliability)
                    registroProvisionalNotice = null
                },
                onSelectRating = { demoOption ->
                    handleSelectRating(currentMilestone.idInterno, demoOption.clinicalRating)
                    registroProvisionalNotice = null
                },
                onObservacionesChange = { obs ->
                    handleUpdateMilestoneObservation(currentMilestone.idInterno, obs)
                },
                provisionalNotice = registroProvisionalNotice,
                onRegistrarCalificacionClick = {
                    val rec = effectiveSessionState.recordForMilestone(currentMilestone.idInterno)
                    if (
                        effectiveSessionState.isRoomPersistenceEnabled &&
                        onSaveEvaluationManually != null &&
                        !effectiveSessionState.isReadOnlyConsultationMode &&
                        (rec.isClinicallyEvaluated || (rec.hasExplicitRatingSelection && rec.rating == HuancaMilestoneRating.SIN_EVALUAR))
                    ) {
                        onSaveEvaluationManually()
                    }
                    registroProvisionalNotice = when {
                        effectiveSessionState.isReadOnlyConsultationMode ->
                            "Modo consulta (solo lectura): evaluación Huanca finalizada protegida contra modificaciones."
                        rec.isClinicallyEvaluated ->
                            "Hito «${currentMilestone.nombreCorto}» registrado (${rec.rating.clinicalLabel} · ${rec.source.displayLabel})."
                        rec.hasExplicitRatingSelection && rec.rating == HuancaMilestoneRating.SIN_EVALUAR ->
                            "Hito «${currentMilestone.nombreCorto}» marcado explícitamente como «Sin evaluar»."
                        rec.source == HuancaInformationSource.SIN_SELECCIONAR ->
                            "Validación pendiente: seleccione obligatoriamente la fuente de información (Observación directa o Reporte del cuidador) y la calificación del hito."
                        rec.source == HuancaInformationSource.REPORTE_CUIDADOR &&
                            rec.caregiverReliability == HuancaCaregiverReportReliability.SIN_ESPECIFICAR ->
                            "Validación pendiente: indique si el reporte del cuidador es Confiable o No confiable (Anexo 10, pág. 105)."
                        else ->
                            "Validación pendiente: seleccione una calificación (Cumple, No cumple o No evaluado) para confirmar el registro del hito."
                    }
                },
                onBackToPrincipal = {
                    currentViewName = HuancaInternalView.PRINCIPAL.name
                },
                onOpenMenu = onOpenMenu
            )

            HuancaInternalView.RESULTADOS_VIGILANCIA -> HuancaResultadosVigilanciaView(
                patientName = patientNameDisplay,
                patientDni = patientDniDisplay,
                availableAgeLabel = ageAvailabilitySummary,
                historicalBirthDate = historicalBirthDateDisplay,
                historicalEvalDate = historicalEvalDateDisplay,
                isMissingIndispensableHistoricalData = isMissingIndispensableHistoricalData,
                historicalSnapshotDiffersFromActive = huancaSnapshotDiffersFromActive,
                pautaSelectionResult = pautaSelectionResult,
                activeExplorationPauta = activeExplorationPauta,
                isManualConsultativeModeActive = isManualConsultativeModeActive,
                sessionState = effectiveSessionState,
                progressSummary = progressSummary,
                clinicalInterpretation = clinicalInterpretation,
                onGeneralObservationChange = handleUpdateGeneralObservation,
                onProfessionalDecisionChange = handleUpdateProfessionalDecision,
                onFinalizeHuancaEvaluationClick = {
                    if (onFinalizeHuancaEvaluation != null) {
                        onFinalizeHuancaEvaluation(isManualConsultativeModeActive)
                    } else {
                        resultadosProvisionalNotice =
                            "La finalización clínica definitiva requiere persistencia Room v3 activa."
                    }
                },
                onNavigateToEdiClick = {
                    onNavigateToEdi?.invoke()
                },
                provisionalNotice = resultadosProvisionalNotice,
                onFinalizarModuloClick = {
                    currentViewName = HuancaInternalView.PRINCIPAL.name
                },
                onBackToPrincipal = {
                    currentViewName = HuancaInternalView.PRINCIPAL.name
                },
                onOpenMenu = onOpenMenu
            )
        }

        val pendingDiscard = effectiveSessionState.pendingDiscardConfirmation
        if (pendingDiscard != null) {
            HuancaUnsavedDiscardConfirmationDialog(
                confirmation = pendingDiscard,
                onCancel = {
                    if (onCancelDiscardConfirmation != null) {
                        onCancelDiscardConfirmation()
                    } else {
                        standaloneSessionState = standaloneSessionState.copy(
                            pendingDiscardConfirmation = null
                        )
                    }
                },
                onConfirmDiscard = {
                    if (onConfirmDiscardAndContinue != null) {
                        onConfirmDiscardAndContinue()
                    } else {
                        standaloneSessionState = HuancaEvaluationSessionState.createNewSession(
                            excludedUuids = setOf(standaloneSessionState.huancaEvaluationUuid)
                        )
                    }
                }
            )
        }
    }
}

@Composable
fun HuancaUnsavedDiscardConfirmationDialog(
    confirmation: HuancaPendingDiscardConfirmation,
    onCancel: () -> Unit,
    onConfirmDiscard: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0x880F172A))
            .clickable(enabled = true, onClick = {})
            .padding(20.dp)
            .testTag("huanca_discard_confirmation_dialog"),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp),
            shape = RoundedCornerShape(22.dp),
            color = Color.White,
            border = BorderStroke(1.5.dp, Color(0xFFFDE68A)),
            shadowElevation = 8.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        modifier = Modifier.size(36.dp),
                        shape = CircleShape,
                        color = Color(0xFFFFFBEB),
                        border = BorderStroke(1.dp, Color(0xFFFDE68A))
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "!",
                                color = Color(0xFFB45309),
                                fontSize = 18.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "CONFIRMACIÓN REQUERIDA",
                            color = Color(0xFFB45309),
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.4.sp
                        )
                        Text(
                            text = confirmation.pendingAction.actionDescription,
                            color = HuancaNavy,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFFFFFBEB),
                    border = BorderStroke(1.dp, Color(0xFFFDE68A))
                ) {
                    Text(
                        text = confirmation.warningMessage,
                        color = Color(0xFF78350F),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 18.sp,
                        modifier = Modifier
                            .padding(14.dp)
                            .testTag("huanca_discard_dialog_warning_text")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onCancel,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("huanca_discard_dialog_btn_cancel"),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = Color.White,
                            contentColor = HuancaNavy
                        )
                    ) {
                        Text(
                            text = confirmation.cancelOptionLabel,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            textAlign = TextAlign.Center
                        )
                    }

                    Button(
                        onClick = onConfirmDiscard,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("huanca_discard_dialog_btn_confirm"),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFFDC2626),
                            contentColor = Color.White
                        )
                    ) {
                        Text(
                            text = confirmation.confirmDiscardOptionLabel,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HuancaEvaluationStatusBanner(
    sessionState: HuancaEvaluationSessionState,
    modifier: Modifier = Modifier
) {
    val isFinalized = sessionState.persistenceStatus == HuancaPersistenceStatus.COMPLETED_READ_ONLY
    val isReadOnlyConsultation = sessionState.isReadOnlyConsultationMode
    val isRoomEnabled = sessionState.isRoomPersistenceEnabled
    val indicator = sessionState.persistenceIndicatorState
    val isConfirmedSaved = sessionState.isPersistedUpToDateInRoom

    val statusLabel = when {
        isFinalized -> "Evaluación finalizada"
        isReadOnlyConsultation -> "Solo lectura"
        isRoomEnabled && indicator == AutosaveUiIndicatorState.ERROR -> "Error al guardar"
        isConfirmedSaved -> "Guardado confirmado"
        indicator == AutosaveUiIndicatorState.PENDING_CHANGES ||
            indicator == AutosaveUiIndicatorState.SAVING ||
            (!isRoomEnabled && sessionState.hasAnyRecordedData) -> "Guardado pendiente"
        else -> "Borrador en curso"
    }

    val containerBg = when {
        isFinalized || isReadOnlyConsultation -> Color(0xFFEEF4FF)
        isRoomEnabled && indicator == AutosaveUiIndicatorState.ERROR -> Color(0xFFFFF1F2)
        isConfirmedSaved -> Color(0xFFEAFBF3)
        else -> Color(0xFFF8FAFC)
    }
    val containerBorder = when {
        isFinalized || isReadOnlyConsultation -> Color(0xFFBFDBFE)
        isRoomEnabled && indicator == AutosaveUiIndicatorState.ERROR -> Color(0xFFFDA4AF)
        isConfirmedSaved -> Color(0xFFA7F3D0)
        else -> Color(0xFFE2E8F0)
    }
    val badgeBg = when {
        isFinalized || isReadOnlyConsultation -> Color(0xFFDBEAFE)
        isRoomEnabled && indicator == AutosaveUiIndicatorState.ERROR -> Color(0xFFFFE4E6)
        isConfirmedSaved -> Color(0xFFD1FAE5)
        statusLabel == "Guardado pendiente" -> Color(0xFFFEF3C7)
        else -> Color(0xFFE2E8F0)
    }
    val badgeTextColor = when {
        isFinalized || isReadOnlyConsultation -> Color(0xFF1E3A8A)
        isRoomEnabled && indicator == AutosaveUiIndicatorState.ERROR -> Color(0xFF9F1239)
        isConfirmedSaved -> Color(0xFF065F46)
        statusLabel == "Guardado pendiente" -> Color(0xFF92400E)
        else -> Color(0xFF334155)
    }
    val dotColor = when {
        isFinalized || isReadOnlyConsultation -> Color(0xFF1D4ED8)
        isRoomEnabled && indicator == AutosaveUiIndicatorState.ERROR -> Color(0xFFDC2626)
        isConfirmedSaved -> Color(0xFF059669)
        statusLabel == "Guardado pendiente" -> Color(0xFFD97706)
        else -> Color(0xFF64748B)
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("huanca_evaluation_status_banner"),
        shape = RoundedCornerShape(14.dp),
        color = containerBg,
        border = BorderStroke(1.dp, containerBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                    Text(
                        text = "Estado de la evaluación",
                        color = Color(0xFF334155),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                Surface(
                    shape = RoundedCornerShape(50),
                    color = badgeBg
                ) {
                    Text(
                        text = statusLabel,
                        color = badgeTextColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                            .testTag("huanca_evaluation_status_badge")
                    )
                }
            }

            if (isRoomEnabled && indicator == AutosaveUiIndicatorState.ERROR && !sessionState.persistenceStatusMessage.isNullOrBlank()) {
                Text(
                    text = sessionState.persistenceStatusMessage,
                    color = Color(0xFF9F1239),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 15.sp,
                    modifier = Modifier.testTag("huanca_evaluation_status_error_detail")
                )
            }
        }
    }
}

@Composable
private fun HuancaHistoricalMissingDataWarningBanner(
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("huanca_historical_missing_data_warning"),
        shape = RoundedCornerShape(16.dp),
        color = Color(0xFFFFF1F2),
        border = BorderStroke(1.5.dp, Color(0xFFFDA4AF))
    ) {
        Text(
            text = "ADVERTENCIA DE INTEGRIDAD HISTÓRICA · Faltan datos históricos indispensables en el snapshot de esta evaluación de solo lectura (fechas, edad o pauta). Por seguridad clínica no se inventan datos ni se sustituyen con la edad o pauta actual del paciente.",
            color = Color(0xFF9F1239),
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = 16.sp,
            modifier = Modifier.padding(12.dp)
        )
    }
}

@Composable
private fun HuancaPrincipalView(
    state: CredEdiUiState,
    patientName: String,
    patientDni: String,
    chronologicalAge: String,
    correctedAge: String,
    historicalBirthDate: String = "No registrada",
    historicalEvalDate: String = "No registrada",
    isMissingIndispensableHistoricalData: Boolean = false,
    historicalSnapshotDiffersFromActive: Boolean = false,
    hasValidBirthDate: Boolean,
    pautaSelectionResult: HuancaPautaSelectionResult,
    consultativePauta: HuancaAgeColumn?,
    activeExplorationPauta: HuancaAgeColumn?,
    sessionState: HuancaEvaluationSessionState,
    progressSummary: HuancaGlobalProgressSummary,
    onSelectConsultativePauta: (HuancaAgeColumn?) -> Unit,
    onUpdateQ1: (HuancaBinaryAnswer) -> Unit,
    onUpdateQ2: (HuancaBinaryAnswer) -> Unit,
    onUpdateQ3: (HuancaBinaryAnswer) -> Unit,
    onUpdateInitialQuestionsObs: (String) -> Unit,
    provisionalNotice: String?,
    onOpenArea: (HuancaNeuroArea) -> Unit,
    onOpenResultados: () -> Unit,
    onSaveEvaluationClick: () -> Unit,
    onViewHistoryClick: () -> Unit,
    onStartNewHuancaEvaluationClick: () -> Unit = {},
    onRestoreHuancaEvaluationFromHistory: (String) -> Unit = {},
    onViewFinalizedHuancaEvaluationReadOnly: (String) -> Unit = {},
    onOpenRegisterPatient: () -> Unit = {},
    onOpenEditPatient: () -> Unit = {},
    onOpenSwitchPatient: () -> Unit = {},
    onDismissSharedPatientError: () -> Unit = {},
    onRetryPatientMasterSave: () -> Unit = {},
    onOpenMenu: () -> Unit
) {
    val totalApplicableMilestonesCount = progressSummary.totalApplicableCount

    Column(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 600.dp)
            .testTag("huanca_view_principal")
    ) {
        // Encabezado superior: ícono izquierdo, título centrado «Huanca Test» + subtítulo «VIGILANCIA DEL NEURODESARROLLO», botón menú ☰ a la derecha
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = Color.White,
            shadowElevation = 0.5.dp
        ) {
            Column {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Surface(
                        modifier = Modifier
                            .size(42.dp)
                            .align(Alignment.CenterStart)
                            .testTag("huanca_header_icon_badge"),
                        shape = CircleShape,
                        color = Color(0xFFEEF4FF),
                        border = BorderStroke(1.dp, Color(0xFFD9E6FF))
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            HuancaBrainHeaderIcon(
                                tint = HuancaPrimaryBlue,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 52.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "Huanca Test",
                            color = HuancaNavy,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("huanca_test_screen_title")
                        )
                        Text(
                            text = "VIGILANCIA DEL NEURODESARROLLO",
                            color = Color(0xFF64748B),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.9.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("huanca_test_screen_subtitle")
                        )
                    }

                    Box(modifier = Modifier.align(Alignment.CenterEnd)) {
                        CredTopMenuButton(onClick = onOpenMenu)
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = Color(0xFFEFF3F8))
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (sessionState.isReadOnlyConsultationMode) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("huanca_readonly_consultation_banner"),
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xFFEEF4FF),
                    border = BorderStroke(1.dp, Color(0xFF93C5FD))
                ) {
                    Text(
                        text = "MODO CONSULTA (SOLO LECTURA) · Evaluación Huanca finalizada protegida contra modificaciones. Para iniciar una nueva evaluación pulse «Nueva evaluación Huanca» en el historial.",
                        color = Color(0xFF1E3A8A),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 16.sp,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            if (isMissingIndispensableHistoricalData) {
                HuancaHistoricalMissingDataWarningBanner()
            }

            // 1. Tarjeta COMPARTIDA IDENTIFICACIÓN DEL PACIENTE (ROOM v4 — LOTE 4)
            SharedPatientIdentificationCard(
                module = SharedPatientCardModule.HUANCA,
                state = state,
                displaySnapshot = SharedPatientCardDisplaySnapshot(
                    displayName = if (patientName == "No registrado") "" else patientName,
                    displayDni = if (patientDni == "No registrado" || patientDni == "Sin DNI") "" else patientDni,
                    chronologicalAgeText = chronologicalAge,
                    correctedAgeText = correctedAge,
                    isHistoricalSnapshotMode = sessionState.isReadOnlyConsultationMode,
                    historicalBirthDate = if (sessionState.isReadOnlyConsultationMode) historicalBirthDate else null,
                    historicalEvaluationDate = if (sessionState.isReadOnlyConsultationMode) historicalEvalDate else null,
                    differsFromCurrentActiveProfile = historicalSnapshotDiffersFromActive
                ),
                onOpenRegisterPatient = onOpenRegisterPatient,
                onOpenEditPatient = onOpenEditPatient,
                onOpenSwitchPatient = onOpenSwitchPatient,
                onDismissErrorMessage = onDismissSharedPatientError,
                onRetryPatientMasterSave = onRetryPatientMasterSave
            )

            // 2. Tarjeta oscura VIGILANCIA DEL NEURODESARROLLO (con pauta calculada y modo consulta)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("huanca_vigilancia_card"),
                shape = RoundedCornerShape(22.dp),
                color = Color(0xFF0A1224),
                shadowElevation = 2.dp
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(Color(0xFF0A1120), Color(0xFF0F1D36))
                            )
                        )
                        .padding(18.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "VIGILANCIA DEL NEURODESARROLLO",
                                    color = Color(0xFF60A5FA),
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.7.sp
                                )
                                Text(
                                    text = "Huanca Test — Hitos del desarrollo",
                                    color = Color.White,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    lineHeight = 22.sp
                                )
                            }

                            Spacer(modifier = Modifier.width(10.dp))

                            Surface(
                                modifier = Modifier.size(44.dp),
                                shape = RoundedCornerShape(14.dp),
                                color = Color(0xFF14233C),
                                border = BorderStroke(1.dp, Color(0xFF23385A))
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    HuancaPulseIcon(
                                        tint = Color(0xFF60A5FA),
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Edad de vigilancia:",
                                color = Color(0xFFCBD5E1),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = Color(0xFF162338),
                                border = BorderStroke(1.dp, Color(0xFF283A57))
                            ) {
                                Text(
                                    text = pautaSelectionResult.badgeText,
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .padding(horizontal = 14.dp, vertical = 5.dp)
                                        .testTag("huanca_vigilancia_age_badge")
                                )
                            }
                        }

                        // Estado normativo oficial y explicación de qué edad gobierna la selección
                        Text(
                            text = "${pautaSelectionResult.category.officialStatusTitle} · ${pautaSelectionResult.reasonDescription}",
                            color = Color(0xFF94A3B8),
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp,
                            modifier = Modifier.testTag("huanca_pauta_selection_reason_text")
                        )

                        // Nota transparente cuando se emplea edad corregida como criterio operativo (< 24m prematuro)
                        if (pautaSelectionResult.operationalCriterionNotice != null) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Color(0xFF14233C),
                                border = BorderStroke(1.dp, Color(0xFF28426B)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = pautaSelectionResult.operationalCriterionNotice,
                                    color = Color(0xFF93C5FD),
                                    fontSize = 11.sp,
                                    lineHeight = 15.sp,
                                    modifier = Modifier
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                        .testTag("huanca_operational_corrected_age_notice")
                                )
                            }
                        }

                        // Selector manual en modo consulta: permite explorar las 8 pautas oficiales
                        // sin alterar el estado oficial del paciente.
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = if (consultativePauta != null) {
                                        "Modo consulta manual activo: Pauta ${consultativePauta.displayLabel} (no altera estado oficial)"
                                    } else {
                                        "Explorar pauta en modo consulta (sin alterar estado clínico):"
                                    },
                                    color = if (consultativePauta != null) Color(0xFF60A5FA) else Color(0xFF94A3B8),
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.testTag("huanca_consultative_mode_label")
                                )

                                if (consultativePauta != null) {
                                    Text(
                                        text = "Restablecer",
                                        color = Color(0xFF93C5FD),
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .clickable(role = Role.Button) { onSelectConsultativePauta(null) }
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                            .testTag("huanca_btn_reset_consultative_pauta")
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                HuancaAgeColumn.entries.forEach { col ->
                                    val isSelected = consultativePauta == col ||
                                        (consultativePauta == null && pautaSelectionResult.pautaOficial == col)
                                    Surface(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .clickable(role = Role.Button) { onSelectConsultativePauta(col) }
                                            .testTag("huanca_consultative_pauta_chip_${col.tagSuffix}"),
                                        shape = RoundedCornerShape(50),
                                        color = if (isSelected) Color(0xFF1D4ED8) else Color(0xFF162338),
                                        border = BorderStroke(
                                            1.dp,
                                            if (isSelected) Color(0xFF60A5FA) else Color(0xFF283A57)
                                        )
                                    ) {
                                        Text(
                                            text = col.shortChipLabel,
                                            color = Color.White,
                                            fontSize = 11.sp,
                                            fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.Medium,
                                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                            }
                        }

                        HorizontalDivider(thickness = 1.dp, color = Color(0xFF1E2D45))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (pautaSelectionResult.pautaOficial != null) {
                                                Color(0xFF10B981)
                                            } else {
                                                Color(0xFFF59E0B)
                                            }
                                        )
                                )
                                Text(
                                    text = buildAnnotatedString {
                                        append("Edad para evaluación: ")
                                        withStyle(
                                            SpanStyle(
                                                color = Color.White,
                                                fontWeight = FontWeight.Bold
                                            )
                                        ) {
                                            append(
                                                if (hasValidBirthDate) {
                                                    "Disponible en CRED"
                                                } else {
                                                    "No disponible"
                                                }
                                            )
                                        }
                                    },
                                    color = Color(0xFFCBD5E1),
                                    fontSize = 11.5.sp,
                                    lineHeight = 16.sp,
                                    modifier = Modifier.testTag("huanca_age_availability_text")
                                )
                            }

                            Spacer(modifier = Modifier.width(10.dp))

                            Surface(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable(role = Role.Button, onClick = onOpenResultados)
                                    .testTag("huanca_btn_open_resultados"),
                                shape = RoundedCornerShape(14.dp),
                                color = Color(0xFF162338),
                                border = BorderStroke(1.dp, Color(0xFF283A57))
                            ) {
                                Text(
                                    text = if (activeExplorationPauta != null) {
                                        "$totalApplicableMilestonesCount hitos aplicables\nen pauta"
                                    } else {
                                        "Pendiente seleccionar\nhito"
                                    },
                                    color = Color(0xFFE2E8F0),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    lineHeight = 14.sp,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (pautaSelectionResult.category == HuancaPautaStateCategory.OUT_OF_RANGE_OVER_36M) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics(mergeDescendants = true) {}
                        .testTag("huanca_out_of_range_banner"),
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xFFFFFBEB),
                    border = BorderStroke(1.dp, Color(0xFFFCD34D))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "Huanca Test aplica hasta los 36 meses",
                            color = Color(0xFF92400E),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = "La edad actual excede el alcance de Huanca Test (> 36 meses). Puede revisar evaluaciones históricas o continuar con la valoración nutricional en Calculadora y Curvas OMS (hasta 19 años 0 meses).",
                            color = Color(0xFF78350F),
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            // 2B. Tarjeta de las 3 PREGUNTAS INICIALES AL CUIDADOR (Anexo 10, pág. 102)
            HuancaInitialCaregiverQuestionsCard(
                questions = sessionState.initialCaregiverQuestions,
                onUpdateQ1 = onUpdateQ1,
                onUpdateQ2 = onUpdateQ2,
                onUpdateQ3 = onUpdateQ3,
                onUpdateObservation = onUpdateInitialQuestionsObs
            )

            // 3. Tarjeta de avance: «Avance de la vigilancia», contadores dinámicos y barra de progreso
            val progressStatusBg = when (progressSummary.progressStatusBadgeText) {
                "COMPLETADO" -> Color(0xFFEAFBF3)
                "EN PROGRESO" -> Color(0xFFEEF4FF)
                else -> Color(0xFFFFF7E0)
            }
            val progressStatusBorder = when (progressSummary.progressStatusBadgeText) {
                "COMPLETADO" -> Color(0xFFA7F3D0)
                "EN PROGRESO" -> Color(0xFFBFDBFE)
                else -> Color(0xFFFDE68A)
            }
            val progressStatusTextTint = when (progressSummary.progressStatusBadgeText) {
                "COMPLETADO" -> Color(0xFF047857)
                "EN PROGRESO" -> Color(0xFF1D4ED8)
                else -> Color(0xFFB45309)
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("huanca_progress_card"),
                shape = RoundedCornerShape(20.dp),
                color = Color.White,
                border = BorderStroke(1.dp, HuancaCardBorder),
                shadowElevation = 0.5.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            HuancaHourglassIcon(
                                tint = HuancaPrimaryBlue,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Avance de la vigilancia",
                                color = HuancaNavy,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = progressSummary.evaluatedCountLabel,
                                color = HuancaMutedText,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.testTag("huanca_progress_evaluated_count")
                            )

                            Surface(
                                shape = RoundedCornerShape(50),
                                color = progressStatusBg,
                                border = BorderStroke(1.dp, progressStatusBorder)
                            ) {
                                Text(
                                    text = progressSummary.progressStatusBadgeText,
                                    color = progressStatusTextTint,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 0.4.sp,
                                    modifier = Modifier
                                        .padding(horizontal = 10.dp, vertical = 4.dp)
                                        .testTag("huanca_progress_status_badge")
                                )
                            }
                        }
                    }

                    // Barra de progreso dinámica
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color(0xFFEEF2F7))
                            .testTag("huanca_progress_bar_zero")
                    ) {
                        if (progressSummary.evaluatedCount == 0) {
                            Box(
                                modifier = Modifier
                                    .width(18.dp)
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(HuancaPrimaryBlue)
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(
                                        fraction = progressSummary.progressFraction.coerceIn(0.08f, 1f)
                                    )
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(HuancaPrimaryBlue)
                            )
                        }
                    }

                    // Detalle del total de hitos aplicables y desglose dinámico (evaluados, logrados, no logrados, pendientes)
                    Text(
                        text = if (activeExplorationPauta != null) {
                            "${progressSummary.evaluatedCount} de $totalApplicableMilestonesCount hitos aplicables evaluados (${progressSummary.achievedCount} logrados · ${progressSummary.notAchievedCount} no logrados · ${progressSummary.pendingCount} pendientes) · Pauta ${activeExplorationPauta.displayLabel} — línea de edad y columnas a la izquierda"
                        } else {
                            "Catálogo oficial disponible: 34 hitos en 5 áreas (${progressSummary.evaluatedCount} evaluados · ${progressSummary.achievedCount} logrados · ${progressSummary.notAchievedCount} no logrados · ${progressSummary.pendingCount} pendientes)"
                        },
                        color = HuancaMutedText,
                        fontSize = 11.5.sp,
                        lineHeight = 15.sp,
                        modifier = Modifier.testTag("huanca_progress_applicable_summary")
                    )
                }
            }

            // 4. Sección ÁREAS DEL NEURODESARROLLO (5 tarjetas)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HuancaHierarchyIcon(
                        tint = HuancaPrimaryBlue,
                        modifier = Modifier.size(17.dp)
                    )
                    Text(
                        text = "ÁREAS DEL NEURODESARROLLO",
                        color = HuancaNavy,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.5.sp,
                        modifier = Modifier.testTag("huanca_areas_section_header")
                    )
                }

                Text(
                    text = "Resultados ›",
                    color = HuancaPrimaryBlue,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(role = Role.Button, onClick = onOpenResultados)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                        .testTag("huanca_link_open_resultados")
                )
            }

            HuancaNeuroArea.entries.forEach { area ->
                val areaSummary = progressSummary.areaSummaries[area]
                val areaApplicableCount = areaSummary?.applicableCount ?: if (activeExplorationPauta != null) {
                    HuancaOfficialCatalog.getApplicableMilestonesForAreaAndPauta(area, activeExplorationPauta).size
                } else {
                    HuancaOfficialCatalog.getMilestonesByArea(area).size
                }
                HuancaAreaCard(
                    area = area,
                    applicableMilestoneCount = areaApplicableCount,
                    areaProgressSummary = areaSummary,
                    hasActivePauta = activeExplorationPauta != null,
                    onClick = { onOpenArea(area) }
                )
            }

            if (provisionalNotice != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xFFEEF4FF),
                    border = BorderStroke(1.dp, Color(0xFFBFDBFE))
                ) {
                    Text(
                        text = provisionalNotice,
                        color = Color(0xFF1E3A8A),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        lineHeight = 17.sp,
                        modifier = Modifier
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .testTag("huanca_provisional_action_notice")
                    )
                }
            }

            if (sessionState.isRoomPersistenceEnabled && !sessionState.persistenceStatusMessage.isNullOrBlank()) {
                val isError = sessionState.persistenceIndicatorState == AutosaveUiIndicatorState.ERROR
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = if (isError) Color(0xFFFFF1F2) else Color(0xFFEAFBF3),
                    border = BorderStroke(1.dp, if (isError) Color(0xFFFDA4AF) else Color(0xFFA7F3D0))
                ) {
                    Text(
                        text = sessionState.persistenceStatusMessage,
                        color = if (isError) Color(0xFF9F1239) else Color(0xFF065F46),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 17.sp,
                        modifier = Modifier
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .testTag("huanca_persistence_status_message")
                    )
                }
            }

            // 5. Botones inferiores: «Guardar evaluación» y «Ver historial»
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = onSaveEvaluationClick,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 50.dp)
                        .testTag("huanca_btn_save_evaluation"),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = HuancaPrimaryBlue,
                        contentColor = Color.White
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    HuancaSaveFloppyIcon(
                        tint = Color.White,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Guardar evaluación",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = onViewHistoryClick,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 50.dp)
                        .testTag("huanca_btn_view_history"),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, Color(0xFFDCE4F0)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = Color.White,
                        contentColor = HuancaNavy
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    HuancaHistoryClockIcon(
                        tint = Color(0xFF475569),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (sessionState.isRoomPersistenceEnabled && sessionState.savedPatientHuancaHistory.isNotEmpty()) {
                            "Ver historial (${sessionState.savedPatientHuancaHistory.size})"
                        } else {
                            "Ver historial"
                        },
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // 5B. Sección desplegable HISTORIAL CLÍNICO DE HUANCA TEST DEL PACIENTE ACTIVO (HUANCA-03B)
            if (sessionState.isRoomPersistenceEnabled && sessionState.isHuancaHistoryExpanded) {
                HuancaClinicalHistorySectionCard(
                    activeHuancaUuid = sessionState.huancaEvaluationUuid,
                    savedHistory = sessionState.savedPatientHuancaHistory,
                    onStartNewEvaluation = onStartNewHuancaEvaluationClick,
                    onRestoreDraft = onRestoreHuancaEvaluationFromHistory,
                    onViewReadOnly = onViewFinalizedHuancaEvaluationReadOnly
                )
            }
        }
    }
}

@Composable
private fun HuancaClinicalHistorySectionCard(
    activeHuancaUuid: String,
    savedHistory: List<SavedHuancaEvaluationSummary>,
    onStartNewEvaluation: () -> Unit,
    onRestoreDraft: (String) -> Unit,
    onViewReadOnly: (String) -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("huanca_history_section_card"),
        shape = RoundedCornerShape(22.dp),
        color = Color.White,
        border = BorderStroke(1.dp, HuancaCardBorder),
        shadowElevation = 0.5.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "HISTORIAL CLÍNICO DE HUANCA TEST (PACIENTE ACTIVO)",
                        color = HuancaNavy,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.4.sp
                    )
                    Text(
                        text = "Registros cifrados AES-256-GCM vinculados exclusivamente al paciente activo",
                        color = HuancaMutedText,
                        fontSize = 11.sp
                    )
                }

                OutlinedButton(
                    onClick = onStartNewEvaluation,
                    modifier = Modifier
                        .heightIn(min = 42.dp)
                        .testTag("huanca_btn_new_evaluation"),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Color(0xFF93C5FD)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = Color(0xFFEEF4FF),
                        contentColor = HuancaPrimaryBlue
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = "+ Nueva evaluación Huanca",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }

            if (savedHistory.isEmpty()) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("huanca_history_empty_state"),
                    shape = RoundedCornerShape(14.dp),
                    color = HuancaFieldBg,
                    border = BorderStroke(1.dp, HuancaFieldBorder)
                ) {
                    Text(
                        text = "No existen evaluaciones Huanca guardadas previamente para este paciente. Pulse «Guardar evaluación» o registre hitos para activar el autoguardado.",
                        color = HuancaMutedText,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            } else {
                savedHistory.forEach { summary ->
                    val isCurrentActive = summary.huancaEvaluationUuid == activeHuancaUuid
                    val isFinalized = summary.status == HuancaPersistenceStatus.COMPLETED_READ_ONLY
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("huanca_history_item_${summary.huancaEvaluationUuid}"),
                        shape = RoundedCornerShape(16.dp),
                        color = if (isCurrentActive) Color(0xFFF0F7FF) else HuancaFieldBg,
                        border = BorderStroke(
                            1.dp,
                            if (isCurrentActive) Color(0xFF93C5FD) else HuancaFieldBorder
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${summary.pautaDisplayLabel} · Fecha eval.: ${summary.fechaEvaluacion.ifBlank { "No registrada" }}",
                                    color = HuancaNavy,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    modifier = Modifier.weight(1f)
                                )

                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = if (isFinalized) Color(0xFFEAFBF3) else Color(0xFFFFF7E0),
                                    border = BorderStroke(
                                        1.dp,
                                        if (isFinalized) Color(0xFFA7F3D0) else Color(0xFFFDE68A)
                                    )
                                ) {
                                    Text(
                                        text = summary.status.displayLabel,
                                        color = if (isFinalized) Color(0xFF047857) else Color(0xFFB45309),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                    )
                                }
                            }

                            Text(
                                text = "Edad cronológica: ${summary.chronologicalAgeLabel} · Edad corregida: ${summary.correctedAgeLabel}",
                                color = HuancaMutedText,
                                fontSize = 11.5.sp
                            )

                            Text(
                                text = "Hitos evaluados: ${summary.evaluatedMilestonesCount}/${summary.applicableMilestonesCount} (${summary.achievedMilestonesCount} logrados · ${summary.notAchievedMilestonesCount} no logrados)",
                                color = Color(0xFF334155),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (!isFinalized) {
                                    Button(
                                        onClick = { onRestoreDraft(summary.huancaEvaluationUuid) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 42.dp)
                                            .testTag("huanca_history_btn_restore_${summary.huancaEvaluationUuid}"),
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = HuancaPrimaryBlue,
                                            contentColor = Color.White
                                        )
                                    ) {
                                        Text(
                                            text = if (isCurrentActive) "Borrador activo" else "Recuperar borrador",
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }

                                OutlinedButton(
                                    onClick = { onViewReadOnly(summary.huancaEvaluationUuid) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 42.dp)
                                        .testTag("huanca_history_btn_view_readonly_${summary.huancaEvaluationUuid}"),
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, Color(0xFFCBD5E1))
                                ) {
                                    Text(
                                        text = "Consultar solo lectura",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HuancaInitialCaregiverQuestionsCard(
    questions: HuancaInitialCaregiverQuestions,
    onUpdateQ1: (HuancaBinaryAnswer) -> Unit,
    onUpdateQ2: (HuancaBinaryAnswer) -> Unit,
    onUpdateQ3: (HuancaBinaryAnswer) -> Unit,
    onUpdateObservation: (String) -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("huanca_initial_questions_card"),
        shape = RoundedCornerShape(20.dp),
        color = Color.White,
        border = BorderStroke(1.dp, HuancaCardBorder),
        shadowElevation = 0.5.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "PREGUNTAS INICIALES AL CUIDADOR (ANEXO 10, PÁG. 102)",
                    color = HuancaNavy,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.3.sp,
                    modifier = Modifier.weight(1f)
                )

                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (questions.hasAnyAlert) Color(0xFFFFF1F2) else Color(0xFFF1F5F9),
                    border = BorderStroke(
                        1.dp,
                        if (questions.hasAnyAlert) Color(0xFFFDA4AF) else Color(0xFFE2E8F0)
                    )
                ) {
                    Text(
                        text = if (questions.hasAnyAlert) {
                            "${questions.activeAlertMessages.size} alerta(s)"
                        } else {
                            "${questions.answeredCount}/3 respondidas"
                        },
                        color = if (questions.hasAnyAlert) Color(0xFFBE123C) else Color(0xFF475569),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                            .testTag("huanca_initial_questions_status_badge")
                    )
                }
            }

            HuancaInitialQuestionItemRow(
                questionNumber = 1,
                questionText = "¿Tiene alguna preocupación sobre cómo su niño(a) habla, se mueve, aprende o se relaciona?",
                currentAnswer = questions.preocupacionPorDesarrollo,
                tagPrefix = "huanca_initial_q1",
                onSelectAnswer = onUpdateQ1
            )

            HuancaInitialQuestionItemRow(
                questionNumber = 2,
                questionText = "¿Ha notado algún problema de conducta, atención o aprendizaje en el niño(a)?",
                currentAnswer = questions.problemasConductaAprendizaje,
                tagPrefix = "huanca_initial_q2",
                onSelectAnswer = onUpdateQ2
            )

            HuancaInitialQuestionItemRow(
                questionNumber = 3,
                questionText = "¿El niño(a) ha dejado de hacer alguna habilidad que antes ya realizaba (regresión)?",
                currentAnswer = questions.perdidaHabilidadesPrevias,
                tagPrefix = "huanca_initial_q3",
                onSelectAnswer = onUpdateQ3
            )

            if (questions.hasAnyAlert) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("huanca_initial_questions_alert_banner"),
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFFFFF1F2),
                    border = BorderStroke(1.dp, Color(0xFFFDA4AF))
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "ALERTA CLÍNICA INDEPENDIENTE DEL CUIDADOR (NO ALTERA CONTEO DE HITOS):",
                            color = Color(0xFF9F1239),
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        questions.activeAlertMessages.forEach { msg ->
                            Text(
                                text = "• $msg",
                                color = Color(0xFF881337),
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HuancaInitialQuestionItemRow(
    questionNumber: Int,
    questionText: String,
    currentAnswer: HuancaBinaryAnswer,
    tagPrefix: String,
    onSelectAnswer: (HuancaBinaryAnswer) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = HuancaFieldBg,
        border = BorderStroke(1.dp, HuancaFieldBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "$questionNumber. $questionText",
                color = HuancaNavy,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 16.sp
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    HuancaBinaryAnswer.SI to "si",
                    HuancaBinaryAnswer.NO to "no",
                    HuancaBinaryAnswer.SIN_RESPONDER to "sin_responder"
                ).forEach { (answerOption, suffix) ->
                    val isSelected = currentAnswer == answerOption
                    val chipBg = when {
                        !isSelected -> Color.White
                        answerOption == HuancaBinaryAnswer.SI -> Color(0xFFFFF1F2)
                        answerOption == HuancaBinaryAnswer.NO -> Color(0xFFEAFBF3)
                        else -> Color(0xFFEEF4FF)
                    }
                    val chipBorder = when {
                        !isSelected -> Color(0xFFDCE4F0)
                        answerOption == HuancaBinaryAnswer.SI -> Color(0xFFFDA4AF)
                        answerOption == HuancaBinaryAnswer.NO -> Color(0xFF6EE7B7)
                        else -> Color(0xFF93C5FD)
                    }
                    val chipText = when {
                        !isSelected -> Color(0xFF475569)
                        answerOption == HuancaBinaryAnswer.SI -> Color(0xFFBE123C)
                        answerOption == HuancaBinaryAnswer.NO -> Color(0xFF047857)
                        else -> Color(0xFF1D4ED8)
                    }

                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(role = Role.RadioButton) { onSelectAnswer(answerOption) }
                            .testTag("${tagPrefix}_$suffix"),
                        shape = RoundedCornerShape(10.dp),
                        color = chipBg,
                        border = BorderStroke(1.dp, chipBorder)
                    ) {
                        Text(
                            text = answerOption.label,
                            color = chipText,
                            fontSize = 11.5.sp,
                            fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HuancaAreaCard(
    area: HuancaNeuroArea,
    applicableMilestoneCount: Int,
    areaProgressSummary: HuancaAreaProgressSummary?,
    hasActivePauta: Boolean,
    onClick: () -> Unit
) {
    val statusBadgeText = areaProgressSummary?.statusBadgeText ?: "Pendiente"
    val evaluatedInArea = areaProgressSummary?.evaluatedCount ?: 0
    val achievedInArea = areaProgressSummary?.achievedCount ?: 0
    val notAchievedInArea = areaProgressSummary?.notAchievedCount ?: 0

    val badgeContainerColor = when {
        areaProgressSummary == null || (evaluatedInArea == 0 && areaProgressSummary.incompleteValidationCount == 0) ->
            Color(0xFFF1F5F9)
        notAchievedInArea > 0 -> Color(0xFFFFF1F2)
        evaluatedInArea >= applicableMilestoneCount && applicableMilestoneCount > 0 -> Color(0xFFEAFBF3)
        else -> Color(0xFFEEF4FF)
    }
    val badgeTextColor = when {
        areaProgressSummary == null || (evaluatedInArea == 0 && areaProgressSummary.incompleteValidationCount == 0) ->
            Color(0xFF475569)
        notAchievedInArea > 0 -> Color(0xFFBE123C)
        evaluatedInArea >= applicableMilestoneCount && applicableMilestoneCount > 0 -> Color(0xFF047857)
        else -> Color(0xFF1D4ED8)
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .testTag("huanca_area_card_${area.tagSuffix}"),
        shape = RoundedCornerShape(20.dp),
        color = Color.White,
        border = BorderStroke(1.dp, HuancaCardBorder),
        shadowElevation = 0.5.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Surface(
                    modifier = Modifier.size(46.dp),
                    shape = RoundedCornerShape(15.dp),
                    color = area.badgeBg,
                    border = BorderStroke(1.dp, area.badgeBorder)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        HuancaAreaSpecificIcon(
                            area = area,
                            tint = area.iconTint,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = area.title,
                        color = HuancaNavy,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = area.description,
                        color = Color(0xFF7B8CA2),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Normal,
                        lineHeight = 16.sp
                    )
                    Text(
                        text = buildString {
                            if (hasActivePauta) {
                                append("$applicableMilestoneCount ${if (applicableMilestoneCount == 1) "hito aplicable" else "hitos aplicables"} en pauta")
                            } else {
                                append("$applicableMilestoneCount hitos en catálogo oficial")
                            }
                            if (evaluatedInArea > 0) {
                                append(" · $achievedInArea Sí / $notAchievedInArea No")
                            }
                        },
                        color = area.iconTint,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.testTag("huanca_area_count_${area.tagSuffix}")
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = badgeContainerColor
                ) {
                    Text(
                        text = statusBadgeText,
                        color = badgeTextColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                            .testTag("huanca_area_status_${area.tagSuffix}")
                    )
                }

                HuancaChevronRightIcon(
                    tint = Color(0xFF94A3B8),
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun HuancaRegistroHitoView(
    patientName: String,
    patientDni: String,
    chronologicalAge: String,
    historicalBirthDate: String = "No registrada",
    historicalEvalDate: String = "No registrada",
    isMissingIndispensableHistoricalData: Boolean = false,
    selectedArea: HuancaNeuroArea,
    pautaSelectionResult: HuancaPautaSelectionResult,
    consultativePauta: HuancaAgeColumn?,
    activeExplorationPauta: HuancaAgeColumn?,
    applicableMilestones: List<HuancaMilestone>,
    currentMilestone: HuancaMilestone,
    currentMilestoneRecord: HuancaMilestoneEvaluationRecord,
    sessionState: HuancaEvaluationSessionState,
    onSelectMilestone: (HuancaMilestone) -> Unit,
    onSelectInformationSource: (HuancaInformationSource) -> Unit,
    onSelectCaregiverReliability: (HuancaCaregiverReportReliability) -> Unit,
    onSelectRating: (HuancaDemoRating) -> Unit,
    onObservacionesChange: (String) -> Unit,
    provisionalNotice: String?,
    onRegistrarCalificacionClick: () -> Unit,
    onBackToPrincipal: () -> Unit,
    onOpenMenu: () -> Unit
) {
    val currentIndex = applicableMilestones.indexOfFirst { it.idInterno == currentMilestone.idInterno }
        .coerceAtLeast(0)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 600.dp)
            .testTag("huanca_view_registro_hito")
    ) {
        // Encabezado superior: flecha izquierda para regresar, título centrado «Registro de Hito», botón menú ☰ a la derecha
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = Color.White,
            shadowElevation = 0.5.dp
        ) {
            Column {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Surface(
                        modifier = Modifier
                            .size(44.dp)
                            .align(Alignment.CenterStart)
                            .clip(CircleShape)
                            .clickable(role = Role.Button, onClick = onBackToPrincipal)
                            .testTag("huanca_registro_btn_back"),
                        shape = CircleShape,
                        color = Color(0xFFF8FAFC),
                        border = BorderStroke(1.dp, Color(0xFFE2E8F0))
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            HuancaArrowLeftIcon(
                                tint = HuancaNavy,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    Text(
                        text = "Registro de Hito",
                        color = HuancaNavy,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 52.dp)
                            .testTag("huanca_registro_title")
                    )

                    Box(modifier = Modifier.align(Alignment.CenterEnd)) {
                        CredTopMenuButton(onClick = onOpenMenu)
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = Color(0xFFEFF3F8))
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            if (isMissingIndispensableHistoricalData) {
                HuancaHistoricalMissingDataWarningBanner()
            }

            // 1. Barra resumida de identificación del paciente + área seleccionada
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("huanca_registro_patient_summary"),
                shape = RoundedCornerShape(20.dp),
                color = Color.White,
                border = BorderStroke(1.dp, HuancaCardBorder),
                shadowElevation = 0.5.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            modifier = Modifier.size(38.dp),
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFFEEF4FF),
                            border = BorderStroke(1.dp, Color(0xFFD9E6FF))
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                HuancaPersonOutlineIcon(
                                    tint = HuancaPrimaryBlue,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = patientName,
                                color = HuancaNavy,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("huanca_registro_patient_name")
                            )
                            Text(
                                text = buildAnnotatedString {
                                    append("DNI: $patientDni · Edad: ")
                                    withStyle(
                                        SpanStyle(
                                            color = HuancaNavy,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    ) {
                                        append(chronologicalAge)
                                    }
                                    if (sessionState.isReadOnlyConsultationMode) {
                                        append(" · Nac.: $historicalBirthDate · Eval.: $historicalEvalDate")
                                    }
                                },
                                color = HuancaMutedText,
                                fontSize = 11.5.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("huanca_registro_patient_meta")
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Surface(
                        shape = RoundedCornerShape(50),
                        color = Color(0xFFEEF4FF),
                        border = BorderStroke(1.dp, Color(0xFFD9E6FF))
                    ) {
                        Text(
                            text = "Área: ${selectedArea.title}",
                            color = HuancaPrimaryBlue,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .padding(horizontal = 11.dp, vertical = 5.dp)
                                .testTag("huanca_registro_selected_area_badge")
                        )
                    }
                }
            }

            // 1B. Selector de hitos aplicables al área seleccionada (en orden cronológico desde Recién nacido)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("huanca_milestone_selector_card"),
                shape = RoundedCornerShape(20.dp),
                color = Color.White,
                border = BorderStroke(1.dp, HuancaCardBorder),
                shadowElevation = 0.5.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (activeExplorationPauta != null) {
                                "HITOS APLICABLES (${applicableMilestones.size}) · PAUTA ${activeExplorationPauta.displayLabel.uppercase()}"
                            } else {
                                "HITOS DEL ÁREA (${applicableMilestones.size}) · CATÁLOGO OFICIAL"
                            },
                            color = HuancaNavy,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.3.sp,
                            modifier = Modifier.testTag("huanca_milestone_selector_header")
                        )

                        Text(
                            text = "Hito ${currentIndex + 1} de ${applicableMilestones.size}",
                            color = HuancaPrimaryBlue,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.testTag("huanca_milestone_position_badge")
                        )
                    }

                    if (consultativePauta != null) {
                        Text(
                            text = "Modo consulta manual activo · Estado del paciente: ${pautaSelectionResult.category.officialStatusTitle}",
                            color = Color(0xFFB45309),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.testTag("huanca_registro_consultative_banner")
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        applicableMilestones.forEach { milestone ->
                            val isSelected = milestone.idInterno == currentMilestone.idInterno
                            val rec = sessionState.recordForMilestone(milestone.idInterno)
                            val statusIndicator = when {
                                rec.isAchieved -> " · Sí"
                                rec.isNotAchieved -> " · No"
                                else -> ""
                            }
                            Surface(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable(role = Role.Tab) { onSelectMilestone(milestone) }
                                    .testTag("huanca_milestone_chip_${milestone.edadColumna.tagSuffix}"),
                                shape = RoundedCornerShape(14.dp),
                                color = if (isSelected) HuancaPrimaryBlue else HuancaFieldBg,
                                border = BorderStroke(
                                    1.dp,
                                    if (isSelected) HuancaPrimaryBlue else HuancaFieldBorder
                                )
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    horizontalAlignment = Alignment.Start,
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = "${milestone.edadColumna.displayLabel}$statusIndicator",
                                        color = if (isSelected) Color(0xFFDBEAFE) else HuancaLabelText,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = milestone.nombreCorto,
                                        color = if (isSelected) Color.White else HuancaNavy,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            }
                        }
                    }

                    if (applicableMilestones.size > 1) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    if (currentIndex > 0) {
                                        onSelectMilestone(applicableMilestones[currentIndex - 1])
                                    }
                                },
                                enabled = currentIndex > 0,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 42.dp)
                                    .testTag("huanca_btn_prev_milestone"),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = "‹ Hito anterior",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            OutlinedButton(
                                onClick = {
                                    if (currentIndex < applicableMilestones.lastIndex) {
                                        onSelectMilestone(applicableMilestones[currentIndex + 1])
                                    }
                                },
                                enabled = currentIndex < applicableMilestones.lastIndex,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 42.dp)
                                    .testTag("huanca_btn_next_milestone"),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = "Hito siguiente ›",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            // Estado clínico/operativo real de la evaluación Huanca Test
            HuancaEvaluationStatusBanner(
                sessionState = sessionState
            )

            // 2. Tarjeta HITO DEL DESARROLLO (datos oficiales de Tabla N.º 2, página 106, Anexo 10)
            // Prohibición estricta: no mostrar idInterno como si fuera un código oficial del MINSA.
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("huanca_hito_detail_card"),
                shape = RoundedCornerShape(22.dp),
                color = Color.White,
                border = BorderStroke(1.dp, HuancaCardBorder),
                shadowElevation = 0.5.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            HuancaVerifiedBadgeIcon(
                                tint = HuancaPrimaryBlue,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "HITO DEL DESARROLLO",
                                color = HuancaNavy,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.4.sp
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0xFFEEF4FF),
                            border = BorderStroke(1.dp, Color(0xFFD9E6FF))
                        ) {
                            Text(
                                text = currentMilestone.nombreCorto,
                                color = HuancaPrimaryBlue,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                modifier = Modifier
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                                    .testTag("huanca_hito_code_badge")
                            )
                        }
                    }

                    // Nombre corto y descripción oficial del hito (Tabla N.º 2, pág. 106)
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = HuancaFieldBg,
                        border = BorderStroke(1.dp, HuancaFieldBorder)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "DESCRIPCIÓN OFICIAL — ${currentMilestone.nombreCorto.uppercase()}",
                                color = HuancaLabelText,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.4.sp,
                                modifier = Modifier.testTag("huanca_hito_short_name_header")
                            )
                            Text(
                                text = currentMilestone.descripcionOficial,
                                color = HuancaNavy,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Medium,
                                lineHeight = 19.sp,
                                modifier = Modifier.testTag("huanca_hito_description_text")
                            )
                        }
                    }

                    // Edad de referencia | Fuente normativa
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(16.dp),
                            color = HuancaFieldBg,
                            border = BorderStroke(1.dp, HuancaFieldBorder)
                        ) {
                            Column(
                                modifier = Modifier.padding(13.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "COLUMNA DE EDAD",
                                    color = HuancaLabelText,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = currentMilestone.edadColumna.displayLabel,
                                    color = HuancaNavy,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.testTag("huanca_hito_reference_age_text")
                                )
                            }
                        }

                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(16.dp),
                            color = HuancaFieldBg,
                            border = BorderStroke(1.dp, HuancaFieldBorder)
                        ) {
                            Column(
                                modifier = Modifier.padding(13.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "FUENTE NORMATIVA",
                                    color = HuancaLabelText,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "${currentMilestone.fuenteNormativa} (Anexo 10, pág. ${currentMilestone.paginaFuente})",
                                    color = HuancaPrimaryBlue,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    lineHeight = 16.sp,
                                    modifier = Modifier.testTag("huanca_hito_validation_text")
                                )
                            }
                        }
                    }

                    // Instrucción general de aplicación (págs. 103–105 del Anexo 10)
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = HuancaFieldBg,
                        border = BorderStroke(1.dp, HuancaFieldBorder)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "INSTRUCCIÓN DE APLICACIÓN (ANEXO 10, PÁGS. 103–105)",
                                color = HuancaLabelText,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = HuancaOfficialCatalog.INSTRUCCION_APLICACION_OFICIAL,
                                color = Color(0xFF334155),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Normal,
                                lineHeight = 18.sp,
                                modifier = Modifier.testTag("huanca_hito_instruction_text")
                            )
                        }
                    }
                }
            }

            // 2B. Tarjeta FUENTE DE INFORMACIÓN OBLIGATORIA Y CONFIABILIDAD DEL REPORTE (HUANCA-03A)
            // Restricción obligatoria: NINGUNA fuente puede venir preseleccionada por defecto.
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("huanca_fuente_informacion_card"),
                shape = RoundedCornerShape(22.dp),
                color = Color.White,
                border = BorderStroke(1.dp, HuancaCardBorder),
                shadowElevation = 0.5.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "FUENTE DE INFORMACIÓN (OBLIGATORIA)",
                            color = HuancaNavy,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.4.sp
                        )

                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (currentMilestoneRecord.source == HuancaInformationSource.SIN_SELECCIONAR) {
                                Color(0xFFFFF7E0)
                            } else {
                                Color(0xFFEEF4FF)
                            },
                            border = BorderStroke(
                                1.dp,
                                if (currentMilestoneRecord.source == HuancaInformationSource.SIN_SELECCIONAR) {
                                    Color(0xFFFDE68A)
                                } else {
                                    Color(0xFFBFDBFE)
                                }
                            )
                        ) {
                            Text(
                                text = currentMilestoneRecord.source.displayLabel,
                                color = if (currentMilestoneRecord.source == HuancaInformationSource.SIN_SELECCIONAR) {
                                    Color(0xFFB45309)
                                } else {
                                    Color(0xFF1D4ED8)
                                },
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                                    .testTag("huanca_selected_source_badge")
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        listOf(
                            HuancaInformationSource.OBSERVACION_DIRECTA to "huanca_source_observacion_directa",
                            HuancaInformationSource.REPORTE_CUIDADOR to "huanca_source_reporte_cuidador"
                        ).forEach { (sourceOption, tag) ->
                            val isSelected = currentMilestoneRecord.source == sourceOption
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 50.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable(role = Role.RadioButton) {
                                        onSelectInformationSource(sourceOption)
                                    }
                                    .testTag(tag),
                                shape = RoundedCornerShape(14.dp),
                                color = if (isSelected) Color(0xFFEEF4FF) else HuancaFieldBg,
                                border = BorderStroke(
                                    if (isSelected) 1.5.dp else 1.dp,
                                    if (isSelected) HuancaPrimaryBlue else HuancaFieldBorder
                                )
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp)
                                ) {
                                    Text(
                                        text = sourceOption.displayLabel,
                                        color = if (isSelected) HuancaPrimaryBlue else HuancaNavy,
                                        fontSize = 12.sp,
                                        fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                    }

                    // Si se selecciona Reporte del cuidador, exigir explícitamente Confiable o No confiable (Anexo 10, pág. 105)
                    if (currentMilestoneRecord.source == HuancaInformationSource.REPORTE_CUIDADOR) {
                        HorizontalDivider(thickness = 1.dp, color = Color(0xFFEFF3F8))

                        Text(
                            text = "CONFIABILIDAD DEL REPORTE DEL CUIDADOR (ANEXO 10, PÁG. 105)",
                            color = HuancaLabelText,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.3.sp
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            listOf(
                                HuancaCaregiverReportReliability.CONFIABLE to "huanca_reliability_confiable",
                                HuancaCaregiverReportReliability.NO_CONFIABLE to "huanca_reliability_no_confiable"
                            ).forEach { (relOption, tag) ->
                                val isSelected = currentMilestoneRecord.caregiverReliability == relOption
                                val relBg = when {
                                    !isSelected -> HuancaFieldBg
                                    relOption == HuancaCaregiverReportReliability.CONFIABLE -> Color(0xFFEAFBF3)
                                    else -> Color(0xFFFFF1F2)
                                }
                                val relBorder = when {
                                    !isSelected -> HuancaFieldBorder
                                    relOption == HuancaCaregiverReportReliability.CONFIABLE -> Color(0xFF6EE7B7)
                                    else -> Color(0xFFFDA4AF)
                                }
                                val relText = when {
                                    !isSelected -> HuancaNavy
                                    relOption == HuancaCaregiverReportReliability.CONFIABLE -> Color(0xFF047857)
                                    else -> Color(0xFFBE123C)
                                }

                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable(role = Role.RadioButton) {
                                            onSelectCaregiverReliability(relOption)
                                        }
                                        .testTag(tag),
                                    shape = RoundedCornerShape(14.dp),
                                    color = relBg,
                                    border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, relBorder)
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
                                    ) {
                                        Text(
                                            text = relOption.displayLabel,
                                            color = relText,
                                            fontSize = 12.sp,
                                            fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. Tarjeta CALIFICACIÓN DEL HITO (3 opciones, NINGUNA preseleccionada por defecto)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("huanca_calificacion_card"),
                shape = RoundedCornerShape(22.dp),
                color = Color.White,
                border = BorderStroke(1.dp, HuancaCardBorder),
                shadowElevation = 0.5.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "CALIFICACIÓN DEL HITO",
                        color = HuancaNavy,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.4.sp
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        HuancaDemoRating.entries.forEach { option ->
                            val isSelected = currentMilestoneRecord.hasExplicitRatingSelection &&
                                currentMilestoneRecord.rating == option.clinicalRating
                            HuancaRatingOptionCard(
                                option = option,
                                isSelected = isSelected,
                                onClick = { onSelectRating(option) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    val ratingCaptionText = when {
                        currentMilestoneRecord.validationNotice != null ->
                            currentMilestoneRecord.validationNotice
                        currentMilestoneRecord.isClinicallyEvaluated ->
                            "Calificación clínica registrada en memoria: «${currentMilestoneRecord.rating.displayLabel}» · Fuente: ${currentMilestoneRecord.source.displayLabel}"
                        currentMilestoneRecord.hasExplicitRatingSelection &&
                            currentMilestoneRecord.rating == HuancaMilestoneRating.SIN_EVALUAR ->
                            "Sin calificación seleccionada · Marcado explícitamente como «No evaluado» (pendiente de evaluación)"
                        else ->
                            "Sin calificación seleccionada · Seleccione fuente de información obligatoria y calificación"
                    }

                    Text(
                        text = ratingCaptionText,
                        color = if (currentMilestoneRecord.isClinicallyEvaluated) {
                            Color(0xFF047857)
                        } else if (currentMilestoneRecord.validationNotice != null) {
                            Color(0xFFB45309)
                        } else {
                            Color(0xFF94A3B8)
                        },
                        fontSize = 11.5.sp,
                        fontStyle = FontStyle.Italic,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("huanca_rating_demo_caption")
                    )
                }
            }

            // 4. Tarjeta OBSERVACIONES CLÍNICAS
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("huanca_observaciones_card"),
                shape = RoundedCornerShape(22.dp),
                color = Color.White,
                border = BorderStroke(1.dp, HuancaCardBorder),
                shadowElevation = 0.5.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HuancaNotesEditIcon(
                            tint = HuancaPrimaryBlue,
                            modifier = Modifier.size(17.dp)
                        )
                        Text(
                            text = "OBSERVACIONES CLÍNICAS",
                            color = HuancaNavy,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.4.sp
                        )
                    }

                    OutlinedTextField(
                        value = currentMilestoneRecord.clinicalObservation,
                        onValueChange = onObservacionesChange,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 96.dp)
                            .testTag("huanca_registro_observaciones_input"),
                        placeholder = {
                            Text(
                                text = "Ingrese anotaciones del examinador, signos relevantes o factores atenuantes...",
                                color = Color(0xFF94A3B8),
                                fontSize = 13.sp,
                                lineHeight = 18.sp
                            )
                        },
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = HuancaFieldBg,
                            unfocusedContainerColor = HuancaFieldBg,
                            focusedBorderColor = Color(0xFF93C5FD),
                            unfocusedBorderColor = HuancaFieldBorder,
                            focusedTextColor = HuancaNavy,
                            unfocusedTextColor = HuancaNavy
                        )
                    )
                }
            }

            if (provisionalNotice != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xFFEEF4FF),
                    border = BorderStroke(1.dp, Color(0xFFBFDBFE))
                ) {
                    Text(
                        text = provisionalNotice,
                        color = Color(0xFF1E3A8A),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        lineHeight = 17.sp,
                        modifier = Modifier
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .testTag("huanca_registro_provisional_notice")
                    )
                }
            }

            // 5. Botones inferiores: «Registrar Calificación del Hito» y «Volver a Áreas del Neurodesarrollo»
            Button(
                onClick = onRegistrarCalificacionClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .testTag("huanca_btn_registrar_calificacion"),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = HuancaPrimaryBlue,
                    contentColor = Color.White
                )
            ) {
                HuancaDoubleCheckIcon(
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Registrar Calificación del Hito",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            OutlinedButton(
                onClick = onBackToPrincipal,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp)
                    .testTag("huanca_btn_volver_areas"),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, Color(0xFFDCE4F0)),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = Color.White,
                    contentColor = Color(0xFF334155)
                )
            ) {
                Text(
                    text = "Volver a Áreas del Neurodesarrollo",
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun HuancaRatingOptionCard(
    option: HuancaDemoRating,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val containerBg = when {
        !isSelected -> Color(0xFFFAFBFD)
        option == HuancaDemoRating.CUMPLE -> Color(0xFFEAFBF3)
        option == HuancaDemoRating.NO_CUMPLE -> Color(0xFFFFF1F2)
        else -> Color(0xFFEEF4FF)
    }
    val borderColor = when {
        !isSelected -> Color(0xFFE2E8F0)
        option == HuancaDemoRating.CUMPLE -> Color(0xFF6EE7B7)
        option == HuancaDemoRating.NO_CUMPLE -> Color(0xFFFDA4AF)
        else -> Color(0xFF93C5FD)
    }
    val contentTint = when {
        !isSelected -> Color(0xFF64748B)
        option == HuancaDemoRating.CUMPLE -> Color(0xFF047857)
        option == HuancaDemoRating.NO_CUMPLE -> Color(0xFFBE123C)
        else -> Color(0xFF1D4ED8)
    }

    Surface(
        modifier = modifier
            .heightIn(min = 86.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(role = Role.RadioButton, onClick = onClick)
            .testTag("huanca_rating_${option.tagSuffix}"),
        shape = RoundedCornerShape(18.dp),
        color = containerBg,
        border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            HuancaRatingOptionIcon(
                option = option,
                tint = contentTint,
                modifier = Modifier.size(26.dp)
            )
            Text(
                text = option.label,
                color = if (isSelected) contentTint else Color(0xFF334155),
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun HuancaResultadosVigilanciaView(
    patientName: String,
    patientDni: String,
    availableAgeLabel: String,
    historicalBirthDate: String = "No registrada",
    historicalEvalDate: String = "No registrada",
    isMissingIndispensableHistoricalData: Boolean = false,
    historicalSnapshotDiffersFromActive: Boolean = false,
    pautaSelectionResult: HuancaPautaSelectionResult,
    activeExplorationPauta: HuancaAgeColumn?,
    isManualConsultativeModeActive: Boolean = false,
    sessionState: HuancaEvaluationSessionState,
    progressSummary: HuancaGlobalProgressSummary,
    clinicalInterpretation: HuancaClinicalInterpretationResult,
    onGeneralObservationChange: (String) -> Unit,
    onProfessionalDecisionChange: (String, String) -> Unit,
    onFinalizeHuancaEvaluationClick: () -> Unit,
    onNavigateToEdiClick: () -> Unit,
    provisionalNotice: String?,
    onFinalizarModuloClick: () -> Unit,
    onBackToPrincipal: () -> Unit,
    onOpenMenu: () -> Unit
) {
    val applicableTotalText = activeExplorationPauta?.let {
        "Pauta ${it.displayLabel}: ${progressSummary.totalApplicableCount} hitos aplicables (${progressSummary.evaluatedCount} evaluados)"
    } ?: "Catálogo: ${progressSummary.totalApplicableCount} hitos (${progressSummary.evaluatedCount} evaluados)"

    val consolidatedObservations = sessionState.buildConsolidatedObservationsList(activeExplorationPauta)
    val outOfPautaObservations = sessionState.buildOutOfPautaObservationsList(activeExplorationPauta)
    val isReadOnlyFinalized = sessionState.isReadOnlyConsultationMode ||
        sessionState.persistenceStatus == HuancaPersistenceStatus.COMPLETED_READ_ONLY
    val canClickFinalizeHuanca = !isReadOnlyFinalized &&
        sessionState.isRoomPersistenceEnabled &&
        clinicalInterpretation.canFinalizeEvaluation &&
        sessionState.persistenceIndicatorState != AutosaveUiIndicatorState.SAVING

    Column(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 600.dp)
            .testTag("huanca_view_resultados_vigilancia")
    ) {
        // Encabezado superior: flecha izquierda, título centrado «Resultados de Vigilancia» + subtítulo «HUANCA TEST · DICTAMEN», botón menú ☰
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = Color.White,
            shadowElevation = 0.5.dp
        ) {
            Column {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Surface(
                        modifier = Modifier
                            .size(44.dp)
                            .align(Alignment.CenterStart)
                            .clip(CircleShape)
                            .clickable(role = Role.Button, onClick = onBackToPrincipal)
                            .testTag("huanca_resultados_btn_back"),
                        shape = CircleShape,
                        color = Color(0xFFF8FAFC),
                        border = BorderStroke(1.dp, Color(0xFFE2E8F0))
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            HuancaArrowLeftIcon(
                                tint = HuancaNavy,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 52.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "Resultados de Vigilancia",
                            color = HuancaNavy,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("huanca_resultados_title")
                        )
                        Text(
                            text = "HUANCA TEST · DICTAMEN",
                            color = Color(0xFF64748B),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.9.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("huanca_resultados_subtitle")
                        )
                    }

                    Box(modifier = Modifier.align(Alignment.CenterEnd)) {
                        CredTopMenuButton(onClick = onOpenMenu)
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = Color(0xFFEFF3F8))
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Estado clínico/operativo real de la evaluación Huanca Test
            HuancaEvaluationStatusBanner(
                sessionState = sessionState
            )

            if (isMissingIndispensableHistoricalData) {
                HuancaHistoricalMissingDataWarningBanner()
            }

            // 1. Tarjeta IDENTIFICACIÓN DEL PACIENTE (vinculada al estado compartido del paciente o snapshot histórico)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("huanca_resultados_patient_card"),
                shape = RoundedCornerShape(22.dp),
                color = Color.White,
                border = BorderStroke(1.dp, HuancaCardBorder),
                shadowElevation = 0.5.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            HuancaIdCardSmallIcon(
                                tint = HuancaPrimaryBlue,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "IDENTIFICACIÓN DEL PACIENTE",
                                color = HuancaNavy,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.4.sp
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (sessionState.isReadOnlyConsultationMode) Color(0xFFEEF4FF) else Color(0xFFEAFBF3),
                            border = BorderStroke(1.dp, if (sessionState.isReadOnlyConsultationMode) Color(0xFF93C5FD) else Color(0xFFA7F3D0))
                        ) {
                            Text(
                                text = if (sessionState.isReadOnlyConsultationMode) "Snapshot Histórico" else "CRED Activo",
                                color = if (sessionState.isReadOnlyConsultationMode) Color(0xFF1D4ED8) else Color(0xFF047857),
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp),
                            color = HuancaFieldBg,
                            border = BorderStroke(1.dp, HuancaFieldBorder)
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "PACIENTE",
                                    color = HuancaLabelText,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = patientName,
                                    color = HuancaNavy,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.testTag("huanca_resultados_patient_name")
                                )
                            }
                        }

                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp),
                            color = HuancaFieldBg,
                            border = BorderStroke(1.dp, HuancaFieldBorder)
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "DNI",
                                    color = HuancaLabelText,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = patientDni,
                                    color = HuancaNavy,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.testTag("huanca_resultados_patient_dni")
                                )
                            }
                        }
                    }

                    if (sessionState.isReadOnlyConsultationMode && historicalSnapshotDiffersFromActive) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("huanca_resultados_historical_divergence_notice"),
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFFFFFBEB),
                            border = BorderStroke(1.dp, Color(0xFFFDE68A))
                        ) {
                            Text(
                                text = "Snapshot histórico inmutable: los datos mostrados corresponden al momento de esta evaluación finalizada y difieren del perfil actual del paciente.",
                                color = Color(0xFFB45309),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                lineHeight = 15.sp,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                            )
                        }
                    }

                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = HuancaFieldBg,
                        border = BorderStroke(1.dp, HuancaFieldBorder)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = if (sessionState.isReadOnlyConsultationMode) "EDAD Y FECHAS DEL SNAPSHOT HISTÓRICO" else "EDAD DISPONIBLE EN CRED",
                                    color = HuancaLabelText,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (sessionState.isReadOnlyConsultationMode) {
                                        "$availableAgeLabel · Nac.: $historicalBirthDate · ${pautaSelectionResult.badgeText}"
                                    } else {
                                        "$availableAgeLabel · ${pautaSelectionResult.badgeText}"
                                    },
                                    color = HuancaPrimaryBlue,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.testTag("huanca_resultados_age_text")
                                )
                            }

                            HuancaVerifiedBadgeIcon(
                                tint = HuancaPrimaryBlue,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            // 2. Tarjeta principal DICTAMEN DE VIGILANCIA (conectada al motor clínico HUANCA-03C)
            val dictamenAccentColor = when (clinicalInterpretation.status) {
                HuancaClinicalInterpretationStatus.CERO_HITOS_NO_LOGRADOS -> Color(0xFF34D399)
                HuancaClinicalInterpretationStatus.UN_HITO_NO_LOGRADO -> Color(0xFFF59E0B)
                HuancaClinicalInterpretationStatus.DOS_O_MAS_EN_MISMA_AREA -> Color(0xFFFB7185)
                HuancaClinicalInterpretationStatus.DOS_O_MAS_MULTIAREA_PENDIENTE_VALIDACION -> Color(0xFFA5B4FC)
                HuancaClinicalInterpretationStatus.EVALUACION_INCOMPLETA,
                HuancaClinicalInterpretationStatus.BLOQUEADA_SIN_PAUTA_OFICIAL,
                HuancaClinicalInterpretationStatus.BLOQUEADA_MODO_CONSULTA_MANUAL -> Color(0xFFF59E0B)
            }
            val dictamenSubtitleText = clinicalInterpretation.descriptiveSummary

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("huanca_resultados_dictamen_card"),
                shape = RoundedCornerShape(22.dp),
                color = Color(0xFF0A1224),
                shadowElevation = 2.dp
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(Color(0xFF0A1120), Color(0xFF131D31))
                            )
                        )
                        .padding(18.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "DICTAMEN DE VIGILANCIA · ANEXO 10",
                                    color = dictamenAccentColor,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 0.6.sp
                                )

                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = dictamenAccentColor.copy(alpha = 0.16f),
                                    border = BorderStroke(1.dp, dictamenAccentColor.copy(alpha = 0.45f))
                                ) {
                                    Text(
                                        text = clinicalInterpretation.statusBadgeText,
                                        color = dictamenAccentColor,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        letterSpacing = 0.4.sp,
                                        modifier = Modifier
                                            .padding(horizontal = 10.dp, vertical = 4.dp)
                                            .testTag("huanca_resultados_interpretation_status_badge")
                                    )
                                }

                                Text(
                                    text = clinicalInterpretation.primaryHeadline,
                                    color = Color.White,
                                    fontSize = 18.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    lineHeight = 23.sp,
                                    modifier = Modifier.testTag("huanca_resultados_dictamen_title")
                                )

                                Text(
                                    text = dictamenSubtitleText,
                                    color = Color(0xFFCBD5E1),
                                    fontSize = 12.5.sp,
                                    lineHeight = 18.sp,
                                    modifier = Modifier.testTag("huanca_resultados_dictamen_subtitle")
                                )
                            }

                            Spacer(modifier = Modifier.width(12.dp))

                            Surface(
                                modifier = Modifier.size(46.dp),
                                shape = RoundedCornerShape(14.dp),
                                color = dictamenAccentColor.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, dictamenAccentColor.copy(alpha = 0.35f))
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    HuancaClipboardAlertIcon(
                                        tint = dictamenAccentColor,
                                        modifier = Modifier.size(21.dp)
                                    )
                                }
                            }
                        }

                        HorizontalDivider(thickness = 1.dp, color = Color(0xFF1E2D45))

                        Text(
                            text = clinicalInterpretation.normativeReferenceNote,
                            color = Color(0xFF94A3B8),
                            fontSize = 11.sp,
                            lineHeight = 15.5.sp,
                            modifier = Modifier.testTag("huanca_resultados_normative_reference")
                        )

                        if (clinicalInterpretation.status == HuancaClinicalInterpretationStatus.EVALUACION_INCOMPLETA &&
                            clinicalInterpretation.pendingMilestones.isNotEmpty()
                        ) {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("huanca_resultados_pending_milestones_box"),
                                shape = RoundedCornerShape(14.dp),
                                color = Color(0xFF172236),
                                border = BorderStroke(1.dp, Color(0xFF524426))
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "ÁREAS E HITOS PENDIENTES (${clinicalInterpretation.pendingCount})",
                                        color = Color(0xFFFBBF24),
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        letterSpacing = 0.4.sp
                                    )
                                    Text(
                                        text = "Áreas con hitos pendientes: ${clinicalInterpretation.pendingAreas.joinToString(", ") { it.title }}",
                                        color = Color(0xFFE2E8F0),
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        lineHeight = 16.sp
                                    )
                                    clinicalInterpretation.pendingMilestones.take(6).forEach { pending ->
                                        Text(
                                            text = "• ${pending.area.title} · ${pending.nombreCorto} (${pending.edadColumna.displayLabel}): ${pending.pendingReason}",
                                            color = Color(0xFFCBD5E1),
                                            fontSize = 11.sp,
                                            lineHeight = 15.sp
                                        )
                                    }
                                    if (clinicalInterpretation.pendingMilestones.size > 6) {
                                        Text(
                                            text = "… y ${clinicalInterpretation.pendingMilestones.size - 6} hitos aplicables pendientes adicionales.",
                                            color = Color(0xFF94A3B8),
                                            fontSize = 11.sp,
                                            fontStyle = FontStyle.Italic
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. Tarjeta BALANCE DE HITOS EVALUADOS (con contadores dinámicos de HUANCA-03A)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("huanca_resultados_balance_card"),
                shape = RoundedCornerShape(22.dp),
                color = Color.White,
                border = BorderStroke(1.dp, HuancaCardBorder),
                shadowElevation = 0.5.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            HuancaChartBoxIcon(
                                tint = HuancaPrimaryBlue,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "BALANCE DE HITOS EVALUADOS",
                                color = HuancaNavy,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.4.sp
                            )
                        }

                        Text(
                            text = applicableTotalText,
                            color = HuancaMutedText,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.testTag("huanca_resultados_applicable_summary")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        HuancaBalanceStatBox(
                            title = "HITOS EVALUADOS",
                            valueText = progressSummary.balanceEvaluadosText,
                            containerColor = Color(0xFFF7F9FC),
                            borderColor = Color(0xFFE6ECF5),
                            titleColor = Color(0xFF64748B),
                            valueColor = HuancaNavy,
                            testTag = "huanca_balance_evaluados",
                            modifier = Modifier.weight(1f)
                        )
                        HuancaBalanceStatBox(
                            title = "HITOS ALCANZADOS",
                            valueText = progressSummary.balanceAlcanzadosText,
                            containerColor = Color(0xFFF0FDF6),
                            borderColor = Color(0xFFD1FAE5),
                            titleColor = Color(0xFF047857),
                            valueColor = Color(0xFF047857),
                            testTag = "huanca_balance_alcanzados",
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        HuancaBalanceStatBox(
                            title = "HITOS NO ALCANZADOS",
                            valueText = progressSummary.balanceNoAlcanzadosText,
                            containerColor = Color(0xFFFFF5F5),
                            borderColor = Color(0xFFFEE2E2),
                            titleColor = Color(0xFFB91C1C),
                            valueColor = Color(0xFFB91C1C),
                            testTag = "huanca_balance_no_alcanzados",
                            modifier = Modifier.weight(1f)
                        )
                        HuancaBalanceStatBox(
                            title = "EVALUACIONES PENDIENTES",
                            valueText = progressSummary.balancePendientesText,
                            containerColor = Color(0xFFFFFBEB),
                            borderColor = Color(0xFFFEF3C7),
                            titleColor = Color(0xFFB45309),
                            valueColor = Color(0xFFB45309),
                            testTag = "huanca_balance_pendientes",
                            modifier = Modifier.weight(1f)
                        )
                    }

                    if (progressSummary.notAchievedCount > 0) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("huanca_resultados_no_achievement_traceability"),
                            shape = RoundedCornerShape(14.dp),
                            color = Color(0xFFFFF1F2),
                            border = BorderStroke(1.dp, Color(0xFFFDA4AF))
                        ) {
                            Text(
                                text = "Trazabilidad de hitos no logrados (${progressSummary.notAchievedCount}): " +
                                    "${progressSummary.notAchievedByDirectObservationCount} por observación directa · " +
                                    "${progressSummary.notAchievedByReliableCaregiverCount} por reporte confiable · " +
                                    "${progressSummary.notAchievedByUnreliableCaregiverCount} por reporte no confiable del cuidador (Anexo 10, pág. 105).",
                                color = Color(0xFF9F1239),
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                }
            }

            // 3B. Desglose por las cinco áreas del neurodesarrollo (HUANCA-03C)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("huanca_resultados_areas_breakdown_card"),
                shape = RoundedCornerShape(22.dp),
                color = Color.White,
                border = BorderStroke(1.dp, HuancaCardBorder),
                shadowElevation = 0.5.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HuancaHierarchyIcon(
                            tint = HuancaPrimaryBlue,
                            modifier = Modifier.size(17.dp)
                        )
                        Text(
                            text = "DESGLOSE POR LAS CINCO ÁREAS",
                            color = HuancaNavy,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.4.sp
                        )
                    }

                    clinicalInterpretation.areaDetails.forEach { detail ->
                        val isAreaAlert = detail.hasTwoOrMoreNotAchieved
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("huanca_resultados_area_row_${detail.area.tagSuffix}"),
                            shape = RoundedCornerShape(14.dp),
                            color = if (isAreaAlert) Color(0xFFFFF1F2) else HuancaFieldBg,
                            border = BorderStroke(
                                1.dp,
                                if (isAreaAlert) Color(0xFFFDA4AF) else HuancaFieldBorder
                            )
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = detail.area.title,
                                        color = if (isAreaAlert) Color(0xFF9F1239) else HuancaNavy,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                    Text(
                                        text = "${detail.evaluatedCount}/${detail.applicableCount} evaluados",
                                        color = HuancaMutedText,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Text(
                                    text = "${detail.achievedCount} logrados · ${detail.notAchievedCount} no logrados · ${detail.pendingCount} pendientes",
                                    color = if (isAreaAlert) Color(0xFF9F1239) else Color(0xFF334155),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                if (detail.notAchievedMilestones.isNotEmpty()) {
                                    detail.notAchievedMilestones.forEach { unachieved ->
                                        Text(
                                            text = "• No logrado: ${unachieved.nombreCorto} (${unachieved.edadColumna.displayLabel}) — ${unachieved.formattedSourceSummary}",
                                            color = Color(0xFFB91C1C),
                                            fontSize = 11.5.sp,
                                            lineHeight = 15.5.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3C. Intervenciones normativas aplicables / criterio pendiente / botón Ir a Prueba EDI (HUANCA-03C)
            if (clinicalInterpretation.isEvaluationComplete) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("huanca_resultados_interventions_card"),
                    shape = RoundedCornerShape(22.dp),
                    color = Color.White,
                    border = BorderStroke(1.dp, HuancaCardBorder),
                    shadowElevation = 0.5.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = when (clinicalInterpretation.status) {
                                HuancaClinicalInterpretationStatus.DOS_O_MAS_MULTIAREA_PENDIENTE_VALIDACION ->
                                    "CONDUCTA CLÍNICA Y CRITERIO NORMATIVO PENDIENTE"
                                HuancaClinicalInterpretationStatus.CERO_HITOS_NO_LOGRADOS ->
                                    "INTERPRETACIÓN DESCRIPTIVA DE LA PAUTA APLICADA"
                                else ->
                                    "INTERVENCIONES NORMATIVAS (ANEXO 10, PÁG. 105)"
                            },
                            color = HuancaNavy,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.4.sp
                        )

                        if (clinicalInterpretation.status == HuancaClinicalInterpretationStatus.CERO_HITOS_NO_LOGRADOS) {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("huanca_resultados_zero_unachieved_note"),
                                shape = RoundedCornerShape(14.dp),
                                color = Color(0xFFF0FDF6),
                                border = BorderStroke(1.dp, Color(0xFFA7F3D0))
                            ) {
                                Text(
                                    text = "${HuancaClinicalInterpretationEngine.ZERO_UNACHIEVED_OFFICIAL_TEXT}. Continuar vigilancia periódica en el control CRED y considerar de manera independiente las alertas reportadas por el cuidador.",
                                    color = Color(0xFF065F46),
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    lineHeight = 18.sp,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }

                        if (clinicalInterpretation.normativeInterventions.isNotEmpty()) {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .semantics(mergeDescendants = true) {}
                                    .testTag("huanca_resultados_interventions_list"),
                                shape = RoundedCornerShape(14.dp),
                                color = if (clinicalInterpretation.status == HuancaClinicalInterpretationStatus.DOS_O_MAS_EN_MISMA_AREA) {
                                    Color(0xFFFFF1F2)
                                } else {
                                    Color(0xFFFFFBEB)
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (clinicalInterpretation.status == HuancaClinicalInterpretationStatus.DOS_O_MAS_EN_MISMA_AREA) {
                                        Color(0xFFFDA4AF)
                                    } else {
                                        Color(0xFFFDE68A)
                                    }
                                )
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    clinicalInterpretation.normativeInterventions.forEachIndexed { idx, intervention ->
                                        Text(
                                            text = "${idx + 1}. $intervention",
                                            color = HuancaNavy,
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            lineHeight = 17.5.sp
                                        )
                                    }
                                }
                            }
                        }

                        if (clinicalInterpretation.status == HuancaClinicalInterpretationStatus.DOS_O_MAS_MULTIAREA_PENDIENTE_VALIDACION) {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("huanca_resultados_multiarea_pending_box"),
                                shape = RoundedCornerShape(14.dp),
                                color = Color(0xFFEEF2FF),
                                border = BorderStroke(1.dp, Color(0xFFC7D2FE))
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = HuancaClinicalInterpretationEngine.MULTI_AREA_PENDING_NORMATIVE_STATUS_TEXT,
                                        color = Color(0xFF312E81),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                    Text(
                                        text = "La distribución de 2 o más hitos no logrados en diferentes áreas (sin alcanzar 2 hitos no logrados en una misma área) continúa pendiente de confirmación normativa oficial. Esta aplicación no atribuye al MINSA ninguna clasificación ni conducta no confirmada.",
                                        color = Color(0xFF3730A3),
                                        fontSize = 12.sp,
                                        lineHeight = 17.sp
                                    )
                                }
                            }
                        }

                        if (clinicalInterpretation.shouldEnableGoToEdiButton) {
                            Button(
                                onClick = onNavigateToEdiClick,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 50.dp)
                                    .testTag("huanca_btn_ir_a_prueba_edi"),
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFF0F172A),
                                    contentColor = Color.White
                                )
                            ) {
                                Text(
                                    text = "Ir a Prueba EDI",
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                    }
                }
            }

            // 3D. Decisión profesional documentada (obligatoria en escenario multiárea pendiente o si ya fue registrada)
            if (clinicalInterpretation.requiresProfessionalDecisionBeforeFinalization ||
                sessionState.professionalClinicalDecision.hasAnyContent
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("huanca_resultados_professional_decision_card"),
                    shape = RoundedCornerShape(22.dp),
                    color = Color.White,
                    border = BorderStroke(1.5.dp, Color(0xFFC7D2FE)),
                    shadowElevation = 0.5.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "DECISIÓN CLÍNICA DOCUMENTADA POR EL PROFESIONAL",
                            color = Color(0xFF312E81),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.4.sp
                        )

                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFFEEF2FF),
                            border = BorderStroke(1.dp, Color(0xFFC7D2FE))
                        ) {
                            Text(
                                text = HuancaClinicalInterpretationEngine.PROFESSIONAL_DECISION_NON_OFFICIAL_DISCLAIMER,
                                color = Color(0xFF3730A3),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                lineHeight = 16.sp,
                                modifier = Modifier
                                    .padding(10.dp)
                                    .testTag("huanca_professional_decision_disclaimer")
                            )
                        }

                        OutlinedTextField(
                            value = sessionState.professionalClinicalDecision.decisionSummary,
                            onValueChange = { newSummary ->
                                onProfessionalDecisionChange(
                                    newSummary,
                                    sessionState.professionalClinicalDecision.clinicalRationale
                                )
                            },
                            readOnly = isReadOnlyFinalized,
                            enabled = !isReadOnlyFinalized,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 60.dp)
                                .testTag("huanca_professional_decision_summary_input"),
                            label = { Text("Decisión clínica del profesional") },
                            placeholder = {
                                Text(
                                    text = "Ej.: Indicar seguimiento estrecho / derivar a tamizaje EDI según criterio profesional",
                                    fontSize = 12.sp
                                )
                            },
                            shape = RoundedCornerShape(14.dp)
                        )

                        OutlinedTextField(
                            value = sessionState.professionalClinicalDecision.clinicalRationale,
                            onValueChange = { newRationale ->
                                onProfessionalDecisionChange(
                                    sessionState.professionalClinicalDecision.decisionSummary,
                                    newRationale
                                )
                            },
                            readOnly = isReadOnlyFinalized,
                            enabled = !isReadOnlyFinalized,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 76.dp)
                                .testTag("huanca_professional_decision_rationale_input"),
                            label = { Text("Fundamento clínico") },
                            placeholder = {
                                Text(
                                    text = "Documente el sustento clínico de la conducta adoptada...",
                                    fontSize = 12.sp
                                )
                            },
                            shape = RoundedCornerShape(14.dp)
                        )
                    }
                }
            }

            // 3E. Alertas independientes reportadas por el cuidador (Anexo 10, pág. 102)
            val caregiverSummary = clinicalInterpretation.caregiverAlertSummary
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("huanca_resultados_caregiver_alerts_card"),
                shape = RoundedCornerShape(22.dp),
                color = Color.White,
                border = BorderStroke(
                    if (caregiverSummary.hasRegressionAlert) 1.5.dp else 1.dp,
                    if (caregiverSummary.hasRegressionAlert) Color(0xFFFDA4AF) else HuancaCardBorder
                ),
                shadowElevation = 0.5.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "ALERTAS DEL CUIDADOR (PREGUNTAS INICIALES · ANEXO 10)",
                        color = if (caregiverSummary.hasRegressionAlert) Color(0xFF9F1239) else HuancaNavy,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.4.sp
                    )

                    if (caregiverSummary.alerts.isEmpty()) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = HuancaFieldBg,
                            border = BorderStroke(1.dp, HuancaFieldBorder)
                        ) {
                            Text(
                                text = "Sin alertas reportadas en las 3 preguntas iniciales al cuidador.",
                                color = HuancaMutedText,
                                fontSize = 12.sp,
                                modifier = Modifier
                                    .padding(12.dp)
                                    .testTag("huanca_caregiver_alerts_empty")
                            )
                        }
                    } else {
                        caregiverSummary.alerts.forEach { alertItem ->
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("huanca_caregiver_alert_q${alertItem.questionNumber}"),
                                shape = RoundedCornerShape(12.dp),
                                color = if (alertItem.isHighPriorityRegression) Color(0xFFFFF1F2) else Color(0xFFFFFBEB),
                                border = BorderStroke(
                                    1.dp,
                                    if (alertItem.isHighPriorityRegression) Color(0xFFFDA4AF) else Color(0xFFFDE68A)
                                )
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = alertItem.title,
                                        color = if (alertItem.isHighPriorityRegression) Color(0xFF9F1239) else Color(0xFF92400E),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                    Text(
                                        text = alertItem.message,
                                        color = if (alertItem.isHighPriorityRegression) Color(0xFF881337) else Color(0xFF78350F),
                                        fontSize = 11.5.sp,
                                        lineHeight = 16.sp
                                    )
                                }
                            }
                        }
                    }

                    Text(
                        text = caregiverSummary.clinicalIndependenceDisclaimer,
                        color = HuancaMutedText,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        modifier = Modifier.testTag("huanca_caregiver_alerts_disclaimer")
                    )
                }
            }

            // 4. Tarjeta OBSERVACIONES CLÍNICAS (observación general + observaciones por hito y alertas iniciales)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("huanca_resultados_observaciones_card"),
                shape = RoundedCornerShape(22.dp),
                color = Color.White,
                border = BorderStroke(1.dp, HuancaCardBorder),
                shadowElevation = 0.5.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HuancaNotesEditIcon(
                            tint = HuancaPrimaryBlue,
                            modifier = Modifier.size(17.dp)
                        )
                        Text(
                            text = "OBSERVACIONES CLÍNICAS",
                            color = HuancaNavy,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.4.sp
                        )
                    }

                    OutlinedTextField(
                        value = sessionState.generalClinicalObservation,
                        onValueChange = onGeneralObservationChange,
                        readOnly = isReadOnlyFinalized,
                        enabled = !isReadOnlyFinalized,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 76.dp)
                            .testTag("huanca_resultados_general_observacion_input"),
                        placeholder = {
                            Text(
                                text = "Observación clínica general de la sesión de vigilancia Huanca Test...",
                                color = Color(0xFF94A3B8),
                                fontSize = 12.5.sp
                            )
                        },
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = HuancaFieldBg,
                            unfocusedContainerColor = HuancaFieldBg,
                            focusedBorderColor = Color(0xFF93C5FD),
                            unfocusedBorderColor = HuancaFieldBorder,
                            focusedTextColor = HuancaNavy,
                            unfocusedTextColor = HuancaNavy
                        )
                    )

                    if (consolidatedObservations.isEmpty()) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = HuancaFieldBg,
                            border = BorderStroke(1.dp, HuancaFieldBorder)
                        ) {
                            Text(
                                text = "Sin observaciones clínicas adicionales registradas en este control.",
                                color = Color(0xFF64748B),
                                fontSize = 13.sp,
                                fontStyle = FontStyle.Italic,
                                lineHeight = 18.sp,
                                modifier = Modifier
                                    .padding(14.dp)
                                    .testTag("huanca_resultados_observaciones_empty")
                            )
                        }
                    } else {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics(mergeDescendants = true) {}
                                .testTag("huanca_resultados_observaciones_list"),
                            shape = RoundedCornerShape(14.dp),
                            color = HuancaFieldBg,
                            border = BorderStroke(1.dp, HuancaFieldBorder)
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                consolidatedObservations.forEach { entry ->
                                    Text(
                                        text = "• $entry",
                                        color = HuancaNavy,
                                        fontSize = 12.5.sp,
                                        lineHeight = 17.sp
                                    )
                                }
                            }
                        }
                    }

                    // Hallazgo 2B: Observaciones conservadas de hitos pertenecientes a una pauta previa superior
                    // que ya no aplica tras un ajuste de fechas, edad gestacional o prematuridad.
                    if (outOfPautaObservations.isNotEmpty()) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics(mergeDescendants = true) {}
                                .testTag("huanca_resultados_out_of_pauta_observaciones_list"),
                            shape = RoundedCornerShape(14.dp),
                            color = Color(0xFFFFFBEB),
                            border = BorderStroke(1.dp, Color(0xFFFDE68A))
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "OBSERVACIONES CONSERVADAS DE PAUTA PREVIA (FUERA DE LA PAUTA ACTUAL)",
                                    color = Color(0xFF92400E),
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 0.3.sp,
                                    modifier = Modifier.testTag("huanca_resultados_out_of_pauta_observaciones_header")
                                )
                                Text(
                                    text = "Estas observaciones se conservan sin pérdida de datos clínicos, pero sus hitos no aplican a la pauta actual ni alteran los conteos activos:",
                                    color = Color(0xFFB45309),
                                    fontSize = 11.sp,
                                    lineHeight = 15.sp
                                )
                                outOfPautaObservations.forEach { entry ->
                                    Text(
                                        text = "• $entry",
                                        color = Color(0xFF78350F),
                                        fontSize = 12.sp,
                                        lineHeight = 16.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (provisionalNotice != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xFFEEF4FF),
                    border = BorderStroke(1.dp, Color(0xFFBFDBFE))
                ) {
                    Text(
                        text = provisionalNotice,
                        color = Color(0xFF1E3A8A),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        lineHeight = 17.sp,
                        modifier = Modifier
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .testTag("huanca_resultados_provisional_notice")
                    )
                }
            }

            // 5. Finalización clínica verificada en Room v3 (HUANCA-03C)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("huanca_resultados_finalization_section"),
                shape = RoundedCornerShape(22.dp),
                color = Color.White,
                border = BorderStroke(
                    1.dp,
                    if (isReadOnlyFinalized) Color(0xFFA7F3D0) else HuancaCardBorder
                ),
                shadowElevation = 0.5.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (isReadOnlyFinalized) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("huanca_finalized_immutable_badge"),
                            shape = RoundedCornerShape(14.dp),
                            color = Color(0xFFEAFBF3),
                            border = BorderStroke(1.dp, Color(0xFFA7F3D0))
                        ) {
                            Text(
                                text = "Evaluación Huanca finalizada · COMPLETED_READ_ONLY. Snapshot histórico inmutable resguardado en Room v3 y protegido contra modificaciones posteriores.",
                                color = Color(0xFF065F46),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                lineHeight = 17.sp,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    } else {
                        Button(
                            onClick = onFinalizeHuancaEvaluationClick,
                            enabled = canClickFinalizeHuanca,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .testTag("huanca_btn_finalizar_evaluacion_huanca"),
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF047857),
                                contentColor = Color.White,
                                disabledContainerColor = Color(0xFFE2E8F0),
                                disabledContentColor = Color(0xFF64748B)
                            )
                        ) {
                            Text(
                                text = if (sessionState.persistenceIndicatorState == AutosaveUiIndicatorState.SAVING) {
                                    "Guardando y finalizando en Room…"
                                } else {
                                    "Finalizar evaluación Huanca"
                                },
                                fontSize = 14.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }

                        if (!canClickFinalizeHuanca) {
                            val blockedMessage = when {
                                !sessionState.isRoomPersistenceEnabled ->
                                    "La finalización definitiva requiere persistencia Room v3 habilitada."
                                else ->
                                    clinicalInterpretation.finalizationBlockedReason
                                        ?: "Complete todos los requisitos clínicos antes de finalizar."
                            }
                            Text(
                                text = blockedMessage,
                                color = Color(0xFFB45309),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                lineHeight = 16.sp,
                                modifier = Modifier.testTag("huanca_finalizar_blocked_reason")
                            )
                        }
                    }

                    if (sessionState.isRoomPersistenceEnabled && !sessionState.persistenceStatusMessage.isNullOrBlank()) {
                        val isError = sessionState.persistenceIndicatorState == AutosaveUiIndicatorState.ERROR
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = if (isError) Color(0xFFFFF1F2) else Color(0xFFEEF4FF),
                            border = BorderStroke(1.dp, if (isError) Color(0xFFFDA4AF) else Color(0xFFBFDBFE))
                        ) {
                            Text(
                                text = sessionState.persistenceStatusMessage,
                                color = if (isError) Color(0xFF9F1239) else Color(0xFF1E3A8A),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                lineHeight = 16.sp,
                                modifier = Modifier
                                    .padding(10.dp)
                                    .testTag("huanca_resultados_persistence_status")
                            )
                        }
                    }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("huanca_resultados_normative_registry_note"),
                        shape = RoundedCornerShape(12.dp),
                        color = HuancaFieldBg,
                        border = BorderStroke(1.dp, HuancaFieldBorder)
                    ) {
                        Text(
                            text = "El profesional de la salud registra la interpretación e intervención en la Historia Clínica y en la Libreta de Cuidado Integral de Salud de la Niña y del Niño, conforme al Anexo N.º 10 de la NTS N.º 238-MINSA/DGIESP-2025, página 105.",
                            color = Color(0xFF475569),
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }

            // 6. Botones inferiores de navegación: «Finalizar Módulo» y «Volver a Huanca Test Principal»
            OutlinedButton(
                onClick = onFinalizarModuloClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
                    .heightIn(min = 50.dp)
                    .testTag("huanca_btn_finalizar_modulo"),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, Color(0xFFDCE4F0)),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = Color.White,
                    contentColor = HuancaNavy
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
            ) {
                HuancaSingleCheckIcon(
                    tint = Color(0xFF475569),
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Finalizar Módulo",
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(role = Role.Button, onClick = onBackToPrincipal)
                    .testTag("huanca_btn_volver_principal"),
                shape = RoundedCornerShape(16.dp),
                color = Color(0xFFEEF2F7)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(vertical = 13.dp, horizontal = 16.dp)
                ) {
                    Text(
                        text = "Volver a Huanca Test Principal",
                        color = Color(0xFF334155),
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

private enum class HuancaInfoFieldIconType {
    PERSON,
    DNI,
    CALENDAR,
    CLOCK
}

@Composable
private fun HuancaPatientInfoFieldBox(
    label: String,
    value: String,
    valueTestTag: String,
    iconType: HuancaInfoFieldIconType,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = HuancaFieldBg,
        border = BorderStroke(1.dp, HuancaFieldBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = label,
                color = HuancaLabelText,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.2.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                when (iconType) {
                    HuancaInfoFieldIconType.PERSON -> HuancaPersonOutlineIcon(
                        tint = Color(0xFF94A3B8),
                        modifier = Modifier.size(14.dp)
                    )
                    HuancaInfoFieldIconType.DNI -> HuancaDniBadgeIcon(
                        tint = Color(0xFF94A3B8),
                        modifier = Modifier.size(14.dp)
                    )
                    HuancaInfoFieldIconType.CALENDAR -> HuancaCakeCalendarIcon(
                        tint = Color(0xFF94A3B8),
                        modifier = Modifier.size(14.dp)
                    )
                    HuancaInfoFieldIconType.CLOCK -> HuancaClockOutlineIcon(
                        tint = Color(0xFF94A3B8),
                        modifier = Modifier.size(14.dp)
                    )
                }

                Text(
                    text = value,
                    color = HuancaNavy,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag(valueTestTag)
                )
            }
        }
    }
}

@Composable
private fun HuancaBalanceStatBox(
    title: String,
    valueText: String,
    containerColor: Color,
    borderColor: Color,
    titleColor: Color,
    valueColor: Color,
    testTag: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.heightIn(min = 84.dp),
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                color = titleColor,
                fontSize = 10.sp,
                fontWeight = FontWeight.ExtraBold,
                lineHeight = 13.sp
            )
            Text(
                text = valueText,
                color = valueColor,
                fontSize = 14.sp,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.testTag(testTag)
            )
        }
    }
}

// ============================================================================
// Íconos vectoriales de alta precisión para Huanca Test (Canvas Compose)
// ============================================================================

@Composable
private fun HuancaArrowLeftIcon(
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.11f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawLine(
            color = tint,
            start = Offset(w * 0.80f, h * 0.50f),
            end = Offset(w * 0.22f, h * 0.50f),
            strokeWidth = w * 0.11f,
            cap = StrokeCap.Round
        )
        val chevron = Path().apply {
            moveTo(w * 0.48f, h * 0.24f)
            lineTo(w * 0.20f, h * 0.50f)
            lineTo(w * 0.48f, h * 0.76f)
        }
        drawPath(path = chevron, color = tint, style = stroke)
    }
}

@Composable
private fun HuancaChevronRightIcon(
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.12f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val path = Path().apply {
            moveTo(w * 0.34f, h * 0.22f)
            lineTo(w * 0.66f, h * 0.50f)
            lineTo(w * 0.34f, h * 0.78f)
        }
        drawPath(path = path, color = tint, style = stroke)
    }
}

@Composable
private fun HuancaBrainHeaderIcon(
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.10f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        // Línea central divisoria de hemisferios
        drawLine(
            color = tint,
            start = Offset(w * 0.50f, h * 0.16f),
            end = Offset(w * 0.50f, h * 0.84f),
            strokeWidth = w * 0.09f,
            cap = StrokeCap.Round
        )
        // Hemisferio izquierdo
        val leftPath = Path().apply {
            moveTo(w * 0.50f, h * 0.20f)
            cubicTo(w * 0.24f, h * 0.16f, w * 0.14f, h * 0.36f, w * 0.22f, h * 0.50f)
            cubicTo(w * 0.12f, h * 0.64f, w * 0.24f, h * 0.84f, w * 0.50f, h * 0.80f)
        }
        drawPath(path = leftPath, color = tint, style = stroke)
        // Hemisferio derecho
        val rightPath = Path().apply {
            moveTo(w * 0.50f, h * 0.20f)
            cubicTo(w * 0.76f, h * 0.16f, w * 0.86f, h * 0.36f, w * 0.78f, h * 0.50f)
            cubicTo(w * 0.88f, h * 0.64f, w * 0.76f, h * 0.84f, w * 0.50f, h * 0.80f)
        }
        drawPath(path = rightPath, color = tint, style = stroke)
    }
}

@Composable
private fun HuancaIdCardSmallIcon(
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.10f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.10f, h * 0.22f),
            size = Size(w * 0.80f, h * 0.64f),
            cornerRadius = CornerRadius(w * 0.12f, w * 0.12f),
            style = stroke
        )
        drawCircle(
            color = tint,
            radius = w * 0.10f,
            center = Offset(w * 0.34f, h * 0.48f),
            style = stroke
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.56f, h * 0.46f),
            end = Offset(w * 0.76f, h * 0.46f),
            strokeWidth = w * 0.09f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.56f, h * 0.64f),
            end = Offset(w * 0.72f, h * 0.64f),
            strokeWidth = w * 0.09f,
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun HuancaPersonOutlineIcon(
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.11f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawCircle(
            color = tint,
            radius = w * 0.18f,
            center = Offset(w * 0.50f, h * 0.32f),
            style = stroke
        )
        val arcPath = Path().apply {
            moveTo(w * 0.20f, h * 0.82f)
            cubicTo(w * 0.22f, h * 0.60f, w * 0.78f, h * 0.60f, w * 0.80f, h * 0.82f)
        }
        drawPath(path = arcPath, color = tint, style = stroke)
    }
}

@Composable
private fun HuancaDniBadgeIcon(
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.10f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.10f, h * 0.22f),
            size = Size(w * 0.80f, h * 0.56f),
            cornerRadius = CornerRadius(w * 0.12f, w * 0.12f),
            style = stroke
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.28f, h * 0.50f),
            end = Offset(w * 0.72f, h * 0.50f),
            strokeWidth = w * 0.09f,
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun HuancaCakeCalendarIcon(
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.10f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.16f, h * 0.44f),
            size = Size(w * 0.68f, h * 0.40f),
            cornerRadius = CornerRadius(w * 0.10f, w * 0.10f),
            style = stroke
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.50f, h * 0.20f),
            end = Offset(w * 0.50f, h * 0.42f),
            strokeWidth = w * 0.10f,
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun HuancaClockOutlineIcon(
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.10f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawCircle(
            color = tint,
            radius = w * 0.38f,
            center = Offset(w * 0.50f, h * 0.50f),
            style = stroke
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.50f, h * 0.32f),
            end = Offset(w * 0.50f, h * 0.50f),
            strokeWidth = w * 0.10f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.50f, h * 0.50f),
            end = Offset(w * 0.64f, h * 0.58f),
            strokeWidth = w * 0.10f,
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun HuancaPulseIcon(
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.10f, h * 0.52f)
            lineTo(w * 0.30f, h * 0.52f)
            lineTo(w * 0.42f, h * 0.22f)
            lineTo(w * 0.56f, h * 0.80f)
            lineTo(w * 0.68f, h * 0.42f)
            lineTo(w * 0.76f, h * 0.52f)
            lineTo(w * 0.90f, h * 0.52f)
        }
        drawPath(
            path = path,
            color = tint,
            style = Stroke(width = w * 0.10f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
private fun HuancaHourglassIcon(
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.11f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawLine(
            color = tint,
            start = Offset(w * 0.22f, h * 0.16f),
            end = Offset(w * 0.78f, h * 0.16f),
            strokeWidth = w * 0.11f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.22f, h * 0.84f),
            end = Offset(w * 0.78f, h * 0.84f),
            strokeWidth = w * 0.11f,
            cap = StrokeCap.Round
        )
        val path = Path().apply {
            moveTo(w * 0.28f, h * 0.16f)
            lineTo(w * 0.72f, h * 0.84f)
            moveTo(w * 0.72f, h * 0.16f)
            lineTo(w * 0.28f, h * 0.84f)
        }
        drawPath(path = path, color = tint, style = stroke)
    }
}

@Composable
private fun HuancaHierarchyIcon(
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.10f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.12f, h * 0.14f),
            size = Size(w * 0.28f, h * 0.28f),
            cornerRadius = CornerRadius(w * 0.06f, w * 0.06f),
            style = stroke
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.60f, h * 0.14f),
            size = Size(w * 0.28f, h * 0.28f),
            cornerRadius = CornerRadius(w * 0.06f, w * 0.06f),
            style = stroke
        )
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.36f, h * 0.58f),
            size = Size(w * 0.28f, h * 0.28f),
            cornerRadius = CornerRadius(w * 0.06f, w * 0.06f),
            style = stroke
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.50f, h * 0.28f),
            end = Offset(w * 0.50f, h * 0.58f),
            strokeWidth = w * 0.09f,
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun HuancaAreaSpecificIcon(
    area: HuancaNeuroArea,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.10f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (area) {
            HuancaNeuroArea.MOTOR_GRUESO -> {
                // Figura humana en movimiento
                drawCircle(
                    color = tint,
                    radius = w * 0.11f,
                    center = Offset(w * 0.50f, h * 0.20f)
                )
                drawLine(
                    color = tint,
                    start = Offset(w * 0.50f, h * 0.34f),
                    end = Offset(w * 0.50f, h * 0.60f),
                    strokeWidth = w * 0.10f,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = tint,
                    start = Offset(w * 0.28f, h * 0.44f),
                    end = Offset(w * 0.72f, h * 0.40f),
                    strokeWidth = w * 0.10f,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = tint,
                    start = Offset(w * 0.50f, h * 0.60f),
                    end = Offset(w * 0.34f, h * 0.84f),
                    strokeWidth = w * 0.10f,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = tint,
                    start = Offset(w * 0.50f, h * 0.60f),
                    end = Offset(w * 0.66f, h * 0.84f),
                    strokeWidth = w * 0.10f,
                    cap = StrokeCap.Round
                )
            }
            HuancaNeuroArea.MOTOR_FINO -> {
                // Pinza / precisión manual
                val path = Path().apply {
                    moveTo(w * 0.26f, h * 0.80f)
                    lineTo(w * 0.58f, h * 0.80f)
                    moveTo(w * 0.42f, h * 0.80f)
                    lineTo(w * 0.34f, h * 0.46f)
                    lineTo(w * 0.58f, h * 0.26f)
                    moveTo(w * 0.58f, h * 0.26f)
                    lineTo(w * 0.76f, h * 0.22f)
                    moveTo(w * 0.58f, h * 0.26f)
                    lineTo(w * 0.74f, h * 0.38f)
                }
                drawPath(path = path, color = tint, style = stroke)
            }
            HuancaNeuroArea.SOCIAL -> {
                // Grupo social (personas)
                drawCircle(
                    color = tint,
                    radius = w * 0.11f,
                    center = Offset(w * 0.50f, h * 0.34f),
                    style = stroke
                )
                drawCircle(
                    color = tint,
                    radius = w * 0.09f,
                    center = Offset(w * 0.24f, h * 0.40f),
                    style = stroke
                )
                drawCircle(
                    color = tint,
                    radius = w * 0.09f,
                    center = Offset(w * 0.76f, h * 0.40f),
                    style = stroke
                )
                val arc = Path().apply {
                    moveTo(w * 0.28f, h * 0.76f)
                    cubicTo(w * 0.30f, h * 0.56f, w * 0.70f, h * 0.56f, w * 0.72f, h * 0.76f)
                }
                drawPath(path = arc, color = tint, style = stroke)
            }
            HuancaNeuroArea.COGNITIVA -> {
                // Perfil cognitivo
                drawCircle(
                    color = tint,
                    radius = w * 0.30f,
                    center = Offset(w * 0.50f, h * 0.46f),
                    style = stroke
                )
                drawCircle(
                    color = tint,
                    radius = w * 0.05f,
                    center = Offset(w * 0.50f, h * 0.58f)
                )
                drawLine(
                    color = tint,
                    start = Offset(w * 0.50f, h * 0.34f),
                    end = Offset(w * 0.50f, h * 0.46f),
                    strokeWidth = w * 0.10f,
                    cap = StrokeCap.Round
                )
            }
            HuancaNeuroArea.HABLA_LENGUAJE -> {
                // Voz / ondas de lenguaje
                drawCircle(
                    color = tint,
                    radius = w * 0.14f,
                    center = Offset(w * 0.34f, h * 0.36f),
                    style = stroke
                )
                val body = Path().apply {
                    moveTo(w * 0.16f, h * 0.78f)
                    cubicTo(w * 0.18f, h * 0.58f, w * 0.50f, h * 0.58f, w * 0.52f, h * 0.78f)
                }
                drawPath(path = body, color = tint, style = stroke)
                val wave1 = Path().apply {
                    moveTo(w * 0.64f, h * 0.34f)
                    cubicTo(w * 0.72f, h * 0.42f, w * 0.72f, h * 0.54f, w * 0.64f, h * 0.62f)
                }
                val wave2 = Path().apply {
                    moveTo(w * 0.76f, h * 0.24f)
                    cubicTo(w * 0.88f, h * 0.38f, w * 0.88f, h * 0.58f, w * 0.76f, h * 0.72f)
                }
                drawPath(path = wave1, color = tint, style = stroke)
                drawPath(path = wave2, color = tint, style = stroke)
            }
        }
    }
}

@Composable
private fun HuancaSaveFloppyIcon(
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.11f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.14f, h * 0.14f),
            size = Size(w * 0.72f, h * 0.72f),
            cornerRadius = CornerRadius(w * 0.12f, w * 0.12f),
            style = stroke
        )
        drawCircle(
            color = tint,
            radius = w * 0.12f,
            center = Offset(w * 0.50f, h * 0.58f),
            style = stroke
        )
    }
}

@Composable
private fun HuancaHistoryClockIcon(
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.11f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawCircle(
            color = tint,
            radius = w * 0.36f,
            center = Offset(w * 0.50f, h * 0.50f),
            style = stroke
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.50f, h * 0.32f),
            end = Offset(w * 0.50f, h * 0.50f),
            strokeWidth = w * 0.11f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.50f, h * 0.50f),
            end = Offset(w * 0.64f, h * 0.58f),
            strokeWidth = w * 0.11f,
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun HuancaVerifiedBadgeIcon(
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.11f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawCircle(
            color = tint,
            radius = w * 0.38f,
            center = Offset(w * 0.50f, h * 0.50f),
            style = stroke
        )
        val check = Path().apply {
            moveTo(w * 0.34f, h * 0.52f)
            lineTo(w * 0.46f, h * 0.64f)
            lineTo(w * 0.68f, h * 0.38f)
        }
        drawPath(path = check, color = tint, style = stroke)
    }
}

@Composable
private fun HuancaRatingOptionIcon(
    option: HuancaDemoRating,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.09f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawCircle(
            color = tint,
            radius = w * 0.40f,
            center = Offset(w * 0.50f, h * 0.50f),
            style = stroke
        )
        when (option) {
            HuancaDemoRating.CUMPLE -> {
                val check = Path().apply {
                    moveTo(w * 0.33f, h * 0.52f)
                    lineTo(w * 0.45f, h * 0.64f)
                    lineTo(w * 0.68f, h * 0.38f)
                }
                drawPath(path = check, color = tint, style = stroke)
            }
            HuancaDemoRating.NO_CUMPLE -> {
                drawLine(
                    color = tint,
                    start = Offset(w * 0.36f, h * 0.36f),
                    end = Offset(w * 0.64f, h * 0.64f),
                    strokeWidth = w * 0.09f,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = tint,
                    start = Offset(w * 0.64f, h * 0.36f),
                    end = Offset(w * 0.36f, h * 0.64f),
                    strokeWidth = w * 0.09f,
                    cap = StrokeCap.Round
                )
            }
            HuancaDemoRating.NO_EVALUADO -> {
                val qPath = Path().apply {
                    moveTo(w * 0.40f, h * 0.38f)
                    cubicTo(w * 0.40f, h * 0.28f, w * 0.60f, h * 0.28f, w * 0.60f, h * 0.40f)
                    cubicTo(w * 0.60f, h * 0.48f, w * 0.50f, h * 0.48f, w * 0.50f, h * 0.56f)
                }
                drawPath(path = qPath, color = tint, style = stroke)
                drawCircle(
                    color = tint,
                    radius = w * 0.045f,
                    center = Offset(w * 0.50f, h * 0.69f)
                )
            }
        }
    }
}

@Composable
private fun HuancaNotesEditIcon(
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        drawLine(
            color = tint,
            start = Offset(w * 0.14f, h * 0.26f),
            end = Offset(w * 0.66f, h * 0.26f),
            strokeWidth = w * 0.11f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.14f, h * 0.50f),
            end = Offset(w * 0.56f, h * 0.50f),
            strokeWidth = w * 0.11f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.14f, h * 0.74f),
            end = Offset(w * 0.44f, h * 0.74f),
            strokeWidth = w * 0.11f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.62f, h * 0.74f),
            end = Offset(w * 0.86f, h * 0.50f),
            strokeWidth = w * 0.11f,
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun HuancaDoubleCheckIcon(
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.11f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val p1 = Path().apply {
            moveTo(w * 0.14f, h * 0.54f)
            lineTo(w * 0.32f, h * 0.72f)
            lineTo(w * 0.64f, h * 0.34f)
        }
        val p2 = Path().apply {
            moveTo(w * 0.42f, h * 0.58f)
            lineTo(w * 0.56f, h * 0.72f)
            lineTo(w * 0.88f, h * 0.34f)
        }
        drawPath(path = p1, color = tint, style = stroke)
        drawPath(path = p2, color = tint, style = stroke)
    }
}

@Composable
private fun HuancaSingleCheckIcon(
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.12f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val path = Path().apply {
            moveTo(w * 0.18f, h * 0.54f)
            lineTo(w * 0.42f, h * 0.76f)
            lineTo(w * 0.82f, h * 0.28f)
        }
        drawPath(path = path, color = tint, style = stroke)
    }
}

@Composable
private fun HuancaClipboardAlertIcon(
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.10f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.18f, h * 0.16f),
            size = Size(w * 0.64f, h * 0.72f),
            cornerRadius = CornerRadius(w * 0.10f, w * 0.10f),
            style = stroke
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.50f, h * 0.36f),
            end = Offset(w * 0.50f, h * 0.56f),
            strokeWidth = w * 0.10f,
            cap = StrokeCap.Round
        )
        drawCircle(
            color = tint,
            radius = w * 0.05f,
            center = Offset(w * 0.50f, h * 0.70f)
        )
    }
}

@Composable
private fun HuancaChartBoxIcon(
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.10f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.12f, h * 0.12f),
            size = Size(w * 0.76f, h * 0.76f),
            cornerRadius = CornerRadius(w * 0.12f, w * 0.12f),
            style = stroke
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.32f, h * 0.68f),
            end = Offset(w * 0.32f, h * 0.48f),
            strokeWidth = w * 0.10f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.50f, h * 0.68f),
            end = Offset(w * 0.50f, h * 0.34f),
            strokeWidth = w * 0.10f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.68f, h * 0.68f),
            end = Offset(w * 0.68f, h * 0.42f),
            strokeWidth = w * 0.10f,
            cap = StrokeCap.Round
        )
    }
}

