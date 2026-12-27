package com.example.model

import com.example.ui.screens.HuancaNeuroArea

/**
 * HUANCA-03C:
 * Estado clínico normativo calculado exclusivamente por [HuancaClinicalInterpretationEngine]
 * conforme al Anexo N.º 10 de la NTS N.º 238-MINSA/DGIESP-2025.
 *
 * REGLAS DE FIDELIDAD NORMATIVA:
 * - No asigna puntajes ponderados ni semáforos EDI (verde/amarillo/rojo) a Huanca Test.
 * - No incluye hitos fuera de la pauta oficial aplicada.
 * - Mantiene estrictamente separadas las alertas del cuidador del conteo de hitos.
 */
enum class HuancaClinicalInterpretationStatus(
    val officialBadgeText: String,
    val isDefinitiveClinicalConclusion: Boolean,
    val isPendingNormativeValidation: Boolean
) {
    BLOQUEADA_MODO_CONSULTA_MANUAL(
        officialBadgeText = "MODO CONSULTA MANUAL ACTIVO",
        isDefinitiveClinicalConclusion = false,
        isPendingNormativeValidation = false
    ),
    BLOQUEADA_SIN_PAUTA_OFICIAL(
        officialBadgeText = "PAUTA OFICIAL NO DETERMINADA",
        isDefinitiveClinicalConclusion = false,
        isPendingNormativeValidation = false
    ),
    EVALUACION_INCOMPLETA(
        officialBadgeText = "EVALUACIÓN INCOMPLETA",
        isDefinitiveClinicalConclusion = false,
        isPendingNormativeValidation = false
    ),
    CERO_HITOS_NO_LOGRADOS(
        officialBadgeText = "EVALUACIÓN COMPLETA · 0 HITOS NO LOGRADOS",
        isDefinitiveClinicalConclusion = true,
        isPendingNormativeValidation = false
    ),
    UN_HITO_NO_LOGRADO(
        officialBadgeText = "EVALUACIÓN COMPLETA · 1 HITO NO LOGRADO",
        isDefinitiveClinicalConclusion = true,
        isPendingNormativeValidation = false
    ),
    DOS_O_MAS_EN_MISMA_AREA(
        officialBadgeText = "EVALUACIÓN COMPLETA · 2 O MÁS HITOS NO LOGRADOS EN UN ÁREA",
        isDefinitiveClinicalConclusion = true,
        isPendingNormativeValidation = false
    ),
    DOS_O_MAS_MULTIAREA_PENDIENTE_VALIDACION(
        officialBadgeText = "CRITERIO NORMATIVO PENDIENTE DE VALIDACIÓN CLÍNICA",
        isDefinitiveClinicalConclusion = false,
        isPendingNormativeValidation = true
    )
}

/**
 * Detalle trazable de un hito aplicable calificado como «No logrado» (NO) dentro de la pauta aplicada.
 */
data class HuancaNotAchievedMilestoneDetail(
    val hitoId: String,
    val area: HuancaNeuroArea,
    val edadColumna: HuancaAgeColumn,
    val nombreCorto: String,
    val source: HuancaInformationSource,
    val caregiverReliability: HuancaCaregiverReportReliability,
    val noAchievementOrigin: HuancaNoAchievementOrigin,
    val clinicalObservation: String
) {
    val isFromUnreliableCaregiverReport: Boolean
        get() = noAchievementOrigin == HuancaNoAchievementOrigin.REPORTE_CUIDADOR_NO_CONFIABLE_ASIGNADO_NO_LOGRADO

    val formattedSourceSummary: String
        get() = when (noAchievementOrigin) {
            HuancaNoAchievementOrigin.OBSERVACION_DIRECTA_NO_LOGRADO ->
                "Observación directa"
            HuancaNoAchievementOrigin.REPORTE_CUIDADOR_CONFIABLE_NO_LOGRADO ->
                "Reporte del cuidador (confiable)"
            HuancaNoAchievementOrigin.REPORTE_CUIDADOR_NO_CONFIABLE_ASIGNADO_NO_LOGRADO ->
                "Reporte del cuidador no confiable → No logrado (Anexo 10, pág. 105)"
            HuancaNoAchievementOrigin.NO_APLICA ->
                source.displayLabel
        }
}

/**
 * Detalle de un hito aplicable todavía pendiente de evaluación clínica válida.
 */
data class HuancaPendingMilestoneDetail(
    val hitoId: String,
    val area: HuancaNeuroArea,
    val edadColumna: HuancaAgeColumn,
    val nombreCorto: String,
    val pendingReason: String
)

/**
 * Desglose por área del neurodesarrollo calculado exclusivamente sobre los hitos aplicables
 * de la pauta oficial seleccionada.
 */
data class HuancaAreaInterpretationDetail(
    val area: HuancaNeuroArea,
    val applicableCount: Int,
    val evaluatedCount: Int,
    val achievedCount: Int,
    val notAchievedCount: Int,
    val pendingCount: Int,
    val notAchievedByUnreliableCaregiverCount: Int,
    val notAchievedMilestones: List<HuancaNotAchievedMilestoneDetail>,
    val pendingMilestones: List<HuancaPendingMilestoneDetail>
) {
    val hasTwoOrMoreNotAchieved: Boolean
        get() = notAchievedCount >= 2

    val isComplete: Boolean
        get() = applicableCount > 0 && pendingCount == 0 && evaluatedCount == applicableCount
}

/**
 * Alerta individual generada de manera independiente a partir de las 3 preguntas iniciales
 * al padre, madre o cuidador (Anexo N.º 10, pág. 102).
 */
data class HuancaCaregiverAlertItem(
    val questionNumber: Int,
    val title: String,
    val message: String,
    val isHighPriorityRegression: Boolean
)

/**
 * Consolidado independiente de alertas reportadas por el cuidador.
 * Nunca altera el conteo de hitos logrados o no logrados ni emite diagnósticos automáticos.
 */
data class HuancaCaregiverAlertSummary(
    val answeredQuestionsCount: Int,
    val hasRegressionAlert: Boolean,
    val hasDevelopmentConcernAlert: Boolean,
    val hasBehaviorLearningAlert: Boolean,
    val alerts: List<HuancaCaregiverAlertItem>,
    val caregiverObservation: String,
    val clinicalIndependenceDisclaimer: String =
        "Las alertas reportadas por el cuidador son independientes del conteo de hitos logrados o no logrados y no constituyen un diagnóstico automático de trastorno del desarrollo."
) {
    val hasAnyAlert: Boolean
        get() = alerts.isNotEmpty()
}

/**
 * Resultado integral emitido por [HuancaClinicalInterpretationEngine].
 */
data class HuancaClinicalInterpretationResult(
    val status: HuancaClinicalInterpretationStatus,
    val appliedOfficialPauta: HuancaAgeColumn?,
    val isManualConsultativeModeActive: Boolean,
    val isHistoricalReadOnlySnapshot: Boolean,
    val isEvaluationComplete: Boolean,
    val isBlockedFromDefinitiveConclusion: Boolean,
    val statusBadgeText: String,
    val primaryHeadline: String,
    val descriptiveSummary: String,
    val normativeReferenceNote: String,
    val normativeInterventions: List<String>,
    val totalApplicableCount: Int,
    val evaluatedCount: Int,
    val achievedCount: Int,
    val notAchievedCount: Int,
    val pendingCount: Int,
    val notAchievedByDirectObservationCount: Int,
    val notAchievedByReliableCaregiverCount: Int,
    val notAchievedByUnreliableCaregiverCount: Int,
    val areaDetails: List<HuancaAreaInterpretationDetail>,
    val areasWithTwoOrMoreNotAchieved: List<HuancaAreaInterpretationDetail>,
    val pendingAreas: List<HuancaNeuroArea>,
    val pendingMilestones: List<HuancaPendingMilestoneDetail>,
    val notAchievedMilestones: List<HuancaNotAchievedMilestoneDetail>,
    val caregiverAlertSummary: HuancaCaregiverAlertSummary,
    val shouldEnableGoToEdiButton: Boolean,
    val requiresProfessionalDecisionBeforeFinalization: Boolean,
    val isProfessionalDecisionDocumented: Boolean,
    val professionalClinicalDecision: HuancaProfessionalClinicalDecision,
    val canFinalizeEvaluation: Boolean,
    val finalizationBlockedReason: String?
) {
    /**
     * Genera un snapshot compacto e inmutable de la interpretación clínica para persistirlo
     * dentro del paquete JSON cifrado de Room v3 al finalizar el control Huanca.
     */
    fun toPersistedSnapshot(finalizedAtEpochMillis: Long): HuancaPersistedClinicalInterpretationSnapshot {
        return HuancaPersistedClinicalInterpretationSnapshot(
            statusName = status.name,
            statusBadgeText = statusBadgeText,
            primaryHeadline = primaryHeadline,
            descriptiveSummary = descriptiveSummary,
            normativeReferenceNote = normativeReferenceNote,
            normativeInterventions = normativeInterventions,
            appliedOfficialPautaCode = appliedOfficialPauta?.name ?: "NONE",
            totalApplicableCount = totalApplicableCount,
            evaluatedCount = evaluatedCount,
            achievedCount = achievedCount,
            notAchievedCount = notAchievedCount,
            pendingCount = pendingCount,
            notAchievedByUnreliableCaregiverCount = notAchievedByUnreliableCaregiverCount,
            areasWithTwoOrMoreNotAchievedNames = areasWithTwoOrMoreNotAchieved.map { it.area.name },
            notAchievedMilestoneSummaryLines = notAchievedMilestones.map { item ->
                "${item.area.title} · ${item.nombreCorto} (${item.edadColumna.displayLabel}) — ${item.formattedSourceSummary}"
            },
            caregiverAlertMessages = caregiverAlertSummary.alerts.map { it.message },
            hasRegressionAlert = caregiverAlertSummary.hasRegressionAlert,
            isPendingNormativeValidation = status.isPendingNormativeValidation,
            professionalDecisionDocumented = isProfessionalDecisionDocumented,
            finalizedAtEpochMillis = finalizedAtEpochMillis
        )
    }
}

/**
 * HUANCA-03C:
 * Motor determinista de interpretación clínica del Huanca Test según el Anexo N.º 10
 * de la NTS N.º 238-MINSA/DGIESP-2025 (páginas 102–107).
 *
 * Garantías normativas y de seguridad clínica:
 * 1. Utiliza exclusivamente la pauta oficialmente seleccionada, los hitos aplicables acumulados,
 *    las calificaciones válidas Sí/No, la fuente y confiabilidad de cada respuesta y los conteos
 *    globales y por las 5 áreas.
 * 2. Excluye estrictamente cualquier hito fuera de la pauta oficial aplicada.
 * 3. Jamás asigna puntajes ponderados ni semáforos EDI (verde/amarillo/rojo) a Huanca Test.
 * 4. Bloquea toda conclusión definitiva y la finalización cuando falte al menos un hito aplicable,
 *    cuando no exista pauta oficial determinada o cuando esté activo el modo consulta manual.
 * 5. Para 0 hitos no logrados muestra literalmente:
 *    «Cumple los hitos evaluados correspondientes a la pauta de edad aplicada».
 * 6. Para 1 hito no logrado muestra las 4 intervenciones del Anexo 10 (pág. 105) conservando
 *    «al mes» sin sustituirlo por un plazo fijo obligatorio de 30 días.
 * 7. Para 2 o más hitos no logrados en una misma área indica sesiones semanales de atención
 *    temprana del desarrollo, tamizaje con Prueba EDI y habilita «Ir a Prueba EDI».
 * 8. Para 2 o más hitos no logrados distribuidos entre distintas áreas (sin 2 en una misma área)
 *    muestra «CRITERIO NORMATIVO PENDIENTE DE VALIDACIÓN CLÍNICA», no atribuye al MINSA ninguna
 *    clasificación o conducta no confirmada y exige decisión profesional documentada antes de finalizar.
 * 9. Las 3 preguntas iniciales al cuidador generan alertas clínicas independientes (con prioridad
 *    especial ante pérdida de habilidades previas) sin alterar el conteo de hitos ni diagnosticar.
 */
object HuancaClinicalInterpretationEngine {

    const val ZERO_UNACHIEVED_OFFICIAL_TEXT =
        "Cumple los hitos evaluados correspondientes a la pauta de edad aplicada"

    const val MULTI_AREA_PENDING_NORMATIVE_STATUS_TEXT =
        "CRITERIO NORMATIVO PENDIENTE DE VALIDACIÓN CLÍNICA"

    const val ONE_UNACHIEVED_INTERVENTION_COUNSELING =
        "Consejería a la madre, padre o cuidador."
    const val ONE_UNACHIEVED_INTERVENTION_WEEKLY_SESSIONS =
        "Sesiones semanales de atención temprana del desarrollo."
    const val ONE_UNACHIEVED_INTERVENTION_REEVALUATE_MONTH =
        "Reevaluación al mes."
    const val ONE_UNACHIEVED_INTERVENTION_IF_PERSISTS_EDI =
        "Si el hito continúa sin lograrse al mes, mantener las sesiones semanales y realizar el tamizaje con Prueba EDI."

    const val TWO_OR_MORE_SAME_AREA_INTERVENTION_WEEKLY_SESSIONS =
        "Sesiones semanales de atención temprana del desarrollo."
    const val TWO_OR_MORE_SAME_AREA_INTERVENTION_EDI_SCREENING =
        "Tamizaje del desarrollo con Prueba EDI."

    const val PROFESSIONAL_DECISION_NON_OFFICIAL_DISCLAIMER =
        "Decisión clínica documentada por el profesional evaluador. No constituye un dictamen automático oficial del MINSA."

    fun evaluateForState(
        state: CredEdiUiState,
        isManualConsultativeModeActive: Boolean = false
    ): HuancaClinicalInterpretationResult {
        val session = state.huancaSessionState
        val isHistoricalReadOnly = session.isReadOnlyConsultationMode
        val historicalCtx = session.capturedContext
        val pautaSelectionResult = when {
            isHistoricalReadOnly && historicalCtx != null && historicalCtx.hasIndispensableHistoricalData ->
                historicalCtx.toHistoricalPautaSelectionResult()
            isHistoricalReadOnly ->
                HuancaPautaSelectionResult(
                    category = HuancaPautaStateCategory.NOT_DETERMINED_MISSING_DATA,
                    pautaOficial = null,
                    badgeText = "Dato histórico indispensable no disponible",
                    governingAgeLabel = "Edad histórica no disponible",
                    governingAgeValueAMD = "Dato histórico no disponible",
                    reasonDescription = "El snapshot histórico carece de datos indispensables de fechas, edad o pauta.",
                    usesCorrectedAgeAsOperationalCriterion = false,
                    operationalCriterionNotice = null
                )
            else -> HuancaOfficialCatalog.selectPautaForState(state)
        }
        val effectiveCatalog = session.resolveEffectiveCatalogMilestones()
        return evaluate(
            pautaSelectionResult = pautaSelectionResult,
            sessionState = session,
            isManualConsultativeModeActive = !isHistoricalReadOnly && isManualConsultativeModeActive,
            catalogMilestones = effectiveCatalog
        )
    }

    fun evaluate(
        pautaSelectionResult: HuancaPautaSelectionResult,
        sessionState: HuancaEvaluationSessionState,
        isManualConsultativeModeActive: Boolean = false,
        catalogMilestones: List<HuancaMilestone> = sessionState.resolveEffectiveCatalogMilestones()
    ): HuancaClinicalInterpretationResult {
        val isHistoricalReadOnly = sessionState.isReadOnlyConsultationMode
        val caregiverAlerts = buildCaregiverAlertSummary(sessionState.initialCaregiverQuestions)
        val professionalDecision = sessionState.professionalClinicalDecision
        val officialPauta = pautaSelectionResult.pautaOficial
        val hasDeterminedOfficialPauta =
            officialPauta != null && pautaSelectionResult.category == HuancaPautaStateCategory.DETERMINED_AUTOMATICALLY

        // Bloqueo 1: Modo consulta manual activo en sesión editable
        if (!isHistoricalReadOnly && isManualConsultativeModeActive) {
            val referenceMetrics = computeAreaAndMilestoneDetails(
                pauta = officialPauta,
                sessionState = sessionState,
                catalogMilestones = catalogMilestones
            )
            return HuancaClinicalInterpretationResult(
                status = HuancaClinicalInterpretationStatus.BLOQUEADA_MODO_CONSULTA_MANUAL,
                appliedOfficialPauta = officialPauta,
                isManualConsultativeModeActive = true,
                isHistoricalReadOnlySnapshot = false,
                isEvaluationComplete = false,
                isBlockedFromDefinitiveConclusion = true,
                statusBadgeText = HuancaClinicalInterpretationStatus.BLOQUEADA_MODO_CONSULTA_MANUAL.officialBadgeText,
                primaryHeadline = "Interpretación bloqueada: modo consulta manual activo",
                descriptiveSummary = "El selector de exploración manual de pautas está activo. Restablezca la pauta oficial calculada del paciente para emitir la interpretación clínica y habilitar la finalización.",
                normativeReferenceNote = "Anexo N.º 10 (NTS N.º 238-MINSA/DGIESP-2025): la vigilancia clínica definitiva debe corresponder exclusivamente a la pauta oficial del paciente.",
                normativeInterventions = emptyList(),
                totalApplicableCount = referenceMetrics.totalApplicableCount,
                evaluatedCount = referenceMetrics.evaluatedCount,
                achievedCount = referenceMetrics.achievedCount,
                notAchievedCount = referenceMetrics.notAchievedCount,
                pendingCount = referenceMetrics.pendingCount,
                notAchievedByDirectObservationCount = referenceMetrics.notAchievedDirectCount,
                notAchievedByReliableCaregiverCount = referenceMetrics.notAchievedReliableCount,
                notAchievedByUnreliableCaregiverCount = referenceMetrics.notAchievedUnreliableCount,
                areaDetails = referenceMetrics.areaDetails,
                areasWithTwoOrMoreNotAchieved = emptyList(),
                pendingAreas = referenceMetrics.pendingAreas,
                pendingMilestones = referenceMetrics.pendingMilestones,
                notAchievedMilestones = referenceMetrics.notAchievedMilestones,
                caregiverAlertSummary = caregiverAlerts,
                shouldEnableGoToEdiButton = false,
                requiresProfessionalDecisionBeforeFinalization = false,
                isProfessionalDecisionDocumented = professionalDecision.isDocumented,
                professionalClinicalDecision = professionalDecision,
                canFinalizeEvaluation = false,
                finalizationBlockedReason = "Desactive el modo consulta manual («Restablecer») para interpretar y finalizar con la pauta oficial del paciente."
            )
        }

        // Bloqueo 2: Edad o pauta oficial no determinada
        if (!hasDeterminedOfficialPauta || officialPauta == null) {
            val emptyAreaDetails = HuancaNeuroArea.entries.map { area ->
                HuancaAreaInterpretationDetail(
                    area = area,
                    applicableCount = 0,
                    evaluatedCount = 0,
                    achievedCount = 0,
                    notAchievedCount = 0,
                    pendingCount = 0,
                    notAchievedByUnreliableCaregiverCount = 0,
                    notAchievedMilestones = emptyList(),
                    pendingMilestones = emptyList()
                )
            }
            return HuancaClinicalInterpretationResult(
                status = HuancaClinicalInterpretationStatus.BLOQUEADA_SIN_PAUTA_OFICIAL,
                appliedOfficialPauta = null,
                isManualConsultativeModeActive = false,
                isHistoricalReadOnlySnapshot = isHistoricalReadOnly,
                isEvaluationComplete = false,
                isBlockedFromDefinitiveConclusion = true,
                statusBadgeText = HuancaClinicalInterpretationStatus.BLOQUEADA_SIN_PAUTA_OFICIAL.officialBadgeText,
                primaryHeadline = "Interpretación bloqueada: pauta oficial no determinada",
                descriptiveSummary = "${pautaSelectionResult.category.officialStatusTitle}. ${pautaSelectionResult.reasonDescription} No se puede emitir una conclusión clínica ni finalizar la evaluación hasta contar con una pauta oficial determinada.",
                normativeReferenceNote = "Anexo N.º 10 (pág. 104): se requiere una edad válida y una pauta de vigilancia oficialmente determinada dentro del alcance de Huanca Test (hasta 36 meses).",
                normativeInterventions = emptyList(),
                totalApplicableCount = 0,
                evaluatedCount = 0,
                achievedCount = 0,
                notAchievedCount = 0,
                pendingCount = 0,
                notAchievedByDirectObservationCount = 0,
                notAchievedByReliableCaregiverCount = 0,
                notAchievedByUnreliableCaregiverCount = 0,
                areaDetails = emptyAreaDetails,
                areasWithTwoOrMoreNotAchieved = emptyList(),
                pendingAreas = emptyList(),
                pendingMilestones = emptyList(),
                notAchievedMilestones = emptyList(),
                caregiverAlertSummary = caregiverAlerts,
                shouldEnableGoToEdiButton = false,
                requiresProfessionalDecisionBeforeFinalization = false,
                isProfessionalDecisionDocumented = professionalDecision.isDocumented,
                professionalClinicalDecision = professionalDecision,
                canFinalizeEvaluation = false,
                finalizationBlockedReason = "No se puede finalizar: ${pautaSelectionResult.category.officialStatusTitle.lowercase()}."
            )
        }

        // Cálculo estricto sobre hitos aplicables acumulados de la pauta oficial (excluye hitos fuera de pauta)
        val metrics = computeAreaAndMilestoneDetails(
            pauta = officialPauta,
            sessionState = sessionState,
            catalogMilestones = catalogMilestones
        )

        // Bloqueo 3: Evaluación incompleta (al menos 1 hito aplicable sin evaluación clínica válida)
        if (metrics.pendingMilestones.isNotEmpty()) {
            val pendingAreasText = metrics.pendingAreas.joinToString(", ") { it.title }
            val pendingLabel = if (metrics.pendingCount == 1) "1 hito aplicable pendiente" else "${metrics.pendingCount} hitos aplicables pendientes"
            return HuancaClinicalInterpretationResult(
                status = HuancaClinicalInterpretationStatus.EVALUACION_INCOMPLETA,
                appliedOfficialPauta = officialPauta,
                isManualConsultativeModeActive = false,
                isHistoricalReadOnlySnapshot = isHistoricalReadOnly,
                isEvaluationComplete = false,
                isBlockedFromDefinitiveConclusion = true,
                statusBadgeText = HuancaClinicalInterpretationStatus.EVALUACION_INCOMPLETA.officialBadgeText,
                primaryHeadline = "Resultado pendiente de evaluación",
                descriptiveSummary = "EVALUACIÓN INCOMPLETA: faltan $pendingLabel en la pauta ${officialPauta.displayLabel} (áreas pendientes: $pendingAreasText). No se emite conclusión clínica definitiva ni se permite finalizar el control como evaluación completa hasta evaluar válidamente todos los hitos aplicables.",
                normativeReferenceNote = "Anexo N.º 10 (pág. 105): todos los hitos en la línea de edad de la pauta ${officialPauta.displayLabel} y a su izquierda (${metrics.totalApplicableCount} hitos aplicables) deben contar con calificación válida Sí/No y fuente documentada.",
                normativeInterventions = emptyList(),
                totalApplicableCount = metrics.totalApplicableCount,
                evaluatedCount = metrics.evaluatedCount,
                achievedCount = metrics.achievedCount,
                notAchievedCount = metrics.notAchievedCount,
                pendingCount = metrics.pendingCount,
                notAchievedByDirectObservationCount = metrics.notAchievedDirectCount,
                notAchievedByReliableCaregiverCount = metrics.notAchievedReliableCount,
                notAchievedByUnreliableCaregiverCount = metrics.notAchievedUnreliableCount,
                areaDetails = metrics.areaDetails,
                areasWithTwoOrMoreNotAchieved = emptyList(),
                pendingAreas = metrics.pendingAreas,
                pendingMilestones = metrics.pendingMilestones,
                notAchievedMilestones = metrics.notAchievedMilestones,
                caregiverAlertSummary = caregiverAlerts,
                shouldEnableGoToEdiButton = false,
                requiresProfessionalDecisionBeforeFinalization = false,
                isProfessionalDecisionDocumented = professionalDecision.isDocumented,
                professionalClinicalDecision = professionalDecision,
                canFinalizeEvaluation = false,
                finalizationBlockedReason = "EVALUACIÓN INCOMPLETA: complete $pendingLabel ($pendingAreasText) antes de finalizar."
            )
        }

        // Evaluación completa: todos los hitos aplicables cuentan con calificación clínica válida Sí o No.
        val totalNotAchieved = metrics.notAchievedCount
        val areasWithTwoOrMore = metrics.areaDetails.filter { it.hasTwoOrMoreNotAchieved }

        // Escenario 1: Cero hitos no logrados
        if (totalNotAchieved == 0) {
            return HuancaClinicalInterpretationResult(
                status = HuancaClinicalInterpretationStatus.CERO_HITOS_NO_LOGRADOS,
                appliedOfficialPauta = officialPauta,
                isManualConsultativeModeActive = false,
                isHistoricalReadOnlySnapshot = isHistoricalReadOnly,
                isEvaluationComplete = true,
                isBlockedFromDefinitiveConclusion = false,
                statusBadgeText = HuancaClinicalInterpretationStatus.CERO_HITOS_NO_LOGRADOS.officialBadgeText,
                primaryHeadline = ZERO_UNACHIEVED_OFFICIAL_TEXT,
                descriptiveSummary = "Se evaluaron válidamente los ${metrics.totalApplicableCount} hitos aplicables a la pauta ${officialPauta.displayLabel} (línea de edad y columnas a su izquierda), con ${metrics.achievedCount} hitos logrados y 0 hitos no logrados. Esta conclusión describe exclusivamente el cumplimiento de los hitos evaluados en la pauta aplicada y no constituye un diagnóstico ni afirmación de normalidad global del neurodesarrollo.",
                normativeReferenceNote = "Anexo N.º 10 (NTS N.º 238-MINSA/DGIESP-2025, págs. 102–107). Continuar la vigilancia periódica del desarrollo según el esquema CRED vigente y revisar de forma independiente cualquier alerta reportada por el cuidador.",
                normativeInterventions = emptyList(),
                totalApplicableCount = metrics.totalApplicableCount,
                evaluatedCount = metrics.evaluatedCount,
                achievedCount = metrics.achievedCount,
                notAchievedCount = 0,
                pendingCount = 0,
                notAchievedByDirectObservationCount = 0,
                notAchievedByReliableCaregiverCount = 0,
                notAchievedByUnreliableCaregiverCount = 0,
                areaDetails = metrics.areaDetails,
                areasWithTwoOrMoreNotAchieved = emptyList(),
                pendingAreas = emptyList(),
                pendingMilestones = emptyList(),
                notAchievedMilestones = emptyList(),
                caregiverAlertSummary = caregiverAlerts,
                shouldEnableGoToEdiButton = false,
                requiresProfessionalDecisionBeforeFinalization = false,
                isProfessionalDecisionDocumented = professionalDecision.isDocumented,
                professionalClinicalDecision = professionalDecision,
                canFinalizeEvaluation = !isHistoricalReadOnly,
                finalizationBlockedReason = if (isHistoricalReadOnly) {
                    "Evaluación ya finalizada en modo de solo lectura."
                } else {
                    null
                }
            )
        }

        // Escenario 2: Exactamente un hito no logrado
        if (totalNotAchieved == 1) {
            val single = metrics.notAchievedMilestones.first()
            val unreliableSuffix = if (single.isFromUnreliableCaregiverReport) {
                " (calificado como No logrado por reporte del cuidador valorado como no confiable, Anexo 10, pág. 105)"
            } else {
                ""
            }
            return HuancaClinicalInterpretationResult(
                status = HuancaClinicalInterpretationStatus.UN_HITO_NO_LOGRADO,
                appliedOfficialPauta = officialPauta,
                isManualConsultativeModeActive = false,
                isHistoricalReadOnlySnapshot = isHistoricalReadOnly,
                isEvaluationComplete = true,
                isBlockedFromDefinitiveConclusion = false,
                statusBadgeText = HuancaClinicalInterpretationStatus.UN_HITO_NO_LOGRADO.officialBadgeText,
                primaryHeadline = "1 hito no logrado en la pauta ${officialPauta.displayLabel}",
                descriptiveSummary = "Se identificó exactamente 1 hito no logrado en los ${metrics.totalApplicableCount} hitos aplicables de la pauta ${officialPauta.displayLabel}: ${single.nombreCorto} (${single.area.title}, columna ${single.edadColumna.displayLabel})$unreliableSuffix. Aplique las intervenciones normativas del Anexo 10, página 105.",
                normativeReferenceNote = "Anexo N.º 10, página 105 (NTS N.º 238-MINSA/DGIESP-2025): conducta frente a un hito del desarrollo no logrado (reevaluación al mes).",
                normativeInterventions = listOf(
                    ONE_UNACHIEVED_INTERVENTION_COUNSELING,
                    ONE_UNACHIEVED_INTERVENTION_WEEKLY_SESSIONS,
                    ONE_UNACHIEVED_INTERVENTION_REEVALUATE_MONTH,
                    ONE_UNACHIEVED_INTERVENTION_IF_PERSISTS_EDI
                ),
                totalApplicableCount = metrics.totalApplicableCount,
                evaluatedCount = metrics.evaluatedCount,
                achievedCount = metrics.achievedCount,
                notAchievedCount = 1,
                pendingCount = 0,
                notAchievedByDirectObservationCount = metrics.notAchievedDirectCount,
                notAchievedByReliableCaregiverCount = metrics.notAchievedReliableCount,
                notAchievedByUnreliableCaregiverCount = metrics.notAchievedUnreliableCount,
                areaDetails = metrics.areaDetails,
                areasWithTwoOrMoreNotAchieved = emptyList(),
                pendingAreas = emptyList(),
                pendingMilestones = emptyList(),
                notAchievedMilestones = metrics.notAchievedMilestones,
                caregiverAlertSummary = caregiverAlerts,
                shouldEnableGoToEdiButton = false,
                requiresProfessionalDecisionBeforeFinalization = false,
                isProfessionalDecisionDocumented = professionalDecision.isDocumented,
                professionalClinicalDecision = professionalDecision,
                canFinalizeEvaluation = !isHistoricalReadOnly,
                finalizationBlockedReason = if (isHistoricalReadOnly) {
                    "Evaluación ya finalizada en modo de solo lectura."
                } else {
                    null
                }
            )
        }

        // Escenario 3: Dos o más hitos no logrados en una misma área
        if (areasWithTwoOrMore.isNotEmpty()) {
            val affectedSummary = areasWithTwoOrMore.joinToString("; ") { areaDetail ->
                val hitosTxt = areaDetail.notAchievedMilestones.joinToString(", ") {
                    "${it.nombreCorto} (${it.edadColumna.displayLabel})"
                }
                "${areaDetail.area.title} (${areaDetail.notAchievedCount} no logrados: $hitosTxt)"
            }
            return HuancaClinicalInterpretationResult(
                status = HuancaClinicalInterpretationStatus.DOS_O_MAS_EN_MISMA_AREA,
                appliedOfficialPauta = officialPauta,
                isManualConsultativeModeActive = false,
                isHistoricalReadOnlySnapshot = isHistoricalReadOnly,
                isEvaluationComplete = true,
                isBlockedFromDefinitiveConclusion = false,
                statusBadgeText = HuancaClinicalInterpretationStatus.DOS_O_MAS_EN_MISMA_AREA.officialBadgeText,
                primaryHeadline = "2 o más hitos no logrados en una misma área",
                descriptiveSummary = "Se identificaron $totalNotAchieved hitos no logrados en la pauta ${officialPauta.displayLabel}, con concentración de dos o más hitos no logrados en una misma área: $affectedSummary. Corresponde iniciar sesiones semanales de atención temprana del desarrollo y realizar el tamizaje del desarrollo con Prueba EDI.",
                normativeReferenceNote = "Anexo N.º 10, página 105 (NTS N.º 238-MINSA/DGIESP-2025): conducta frente a dos o más hitos no logrados dentro de una misma área del desarrollo.",
                normativeInterventions = listOf(
                    TWO_OR_MORE_SAME_AREA_INTERVENTION_WEEKLY_SESSIONS,
                    TWO_OR_MORE_SAME_AREA_INTERVENTION_EDI_SCREENING
                ),
                totalApplicableCount = metrics.totalApplicableCount,
                evaluatedCount = metrics.evaluatedCount,
                achievedCount = metrics.achievedCount,
                notAchievedCount = totalNotAchieved,
                pendingCount = 0,
                notAchievedByDirectObservationCount = metrics.notAchievedDirectCount,
                notAchievedByReliableCaregiverCount = metrics.notAchievedReliableCount,
                notAchievedByUnreliableCaregiverCount = metrics.notAchievedUnreliableCount,
                areaDetails = metrics.areaDetails,
                areasWithTwoOrMoreNotAchieved = areasWithTwoOrMore,
                pendingAreas = emptyList(),
                pendingMilestones = emptyList(),
                notAchievedMilestones = metrics.notAchievedMilestones,
                caregiverAlertSummary = caregiverAlerts,
                shouldEnableGoToEdiButton = true,
                requiresProfessionalDecisionBeforeFinalization = false,
                isProfessionalDecisionDocumented = professionalDecision.isDocumented,
                professionalClinicalDecision = professionalDecision,
                canFinalizeEvaluation = !isHistoricalReadOnly,
                finalizationBlockedReason = if (isHistoricalReadOnly) {
                    "Evaluación ya finalizada en modo de solo lectura."
                } else {
                    null
                }
            )
        }

        // Escenario 4: Dos o más hitos no logrados distribuidos entre diferentes áreas (ningún área >= 2)
        val distributedAreasSummary = metrics.areaDetails
            .filter { it.notAchievedCount > 0 }
            .joinToString("; ") { areaDetail ->
                val hitoTxt = areaDetail.notAchievedMilestones.joinToString(", ") {
                    "${it.nombreCorto} (${it.edadColumna.displayLabel})"
                }
                "${areaDetail.area.title}: ${areaDetail.notAchievedCount} ($hitoTxt)"
            }
        val canFinalizePendingNormative = !isHistoricalReadOnly && professionalDecision.isDocumented
        val blockedReason = when {
            isHistoricalReadOnly -> "Evaluación ya finalizada en modo de solo lectura."
            !professionalDecision.isDocumented ->
                "Criterio normativo pendiente de validación clínica: registre explícitamente la decisión clínica del profesional y su fundamento antes de finalizar la evaluación."
            else -> null
        }

        return HuancaClinicalInterpretationResult(
            status = HuancaClinicalInterpretationStatus.DOS_O_MAS_MULTIAREA_PENDIENTE_VALIDACION,
            appliedOfficialPauta = officialPauta,
            isManualConsultativeModeActive = false,
            isHistoricalReadOnlySnapshot = isHistoricalReadOnly,
            isEvaluationComplete = true,
            isBlockedFromDefinitiveConclusion = false,
            statusBadgeText = MULTI_AREA_PENDING_NORMATIVE_STATUS_TEXT,
            primaryHeadline = MULTI_AREA_PENDING_NORMATIVE_STATUS_TEXT,
            descriptiveSummary = "Se registraron $totalNotAchieved hitos no logrados globalmente en la pauta ${officialPauta.displayLabel}, distribuidos entre diferentes áreas sin que ninguna de las cinco áreas alcance 2 hitos no logrados ($distributedAreasSummary). La interpretación específica y conducta obligatoria para esta distribución continúan pendientes de confirmación normativa; la aplicación no atribuye al MINSA una clasificación ni conducta no confirmada.",
            normativeReferenceNote = "Distribución multiárea sin 2 hitos no logrados en una misma área: criterio normativo pendiente de confirmación oficial. Documente la decisión clínica del profesional y su fundamento; puede acceder a Prueba EDI sin modificar evaluaciones EDI existentes.",
            normativeInterventions = emptyList(),
            totalApplicableCount = metrics.totalApplicableCount,
            evaluatedCount = metrics.evaluatedCount,
            achievedCount = metrics.achievedCount,
            notAchievedCount = totalNotAchieved,
            pendingCount = 0,
            notAchievedByDirectObservationCount = metrics.notAchievedDirectCount,
            notAchievedByReliableCaregiverCount = metrics.notAchievedReliableCount,
            notAchievedByUnreliableCaregiverCount = metrics.notAchievedUnreliableCount,
            areaDetails = metrics.areaDetails,
            areasWithTwoOrMoreNotAchieved = emptyList(),
            pendingAreas = emptyList(),
            pendingMilestones = emptyList(),
            notAchievedMilestones = metrics.notAchievedMilestones,
            caregiverAlertSummary = caregiverAlerts,
            shouldEnableGoToEdiButton = true,
            requiresProfessionalDecisionBeforeFinalization = true,
            isProfessionalDecisionDocumented = professionalDecision.isDocumented,
            professionalClinicalDecision = professionalDecision,
            canFinalizeEvaluation = canFinalizePendingNormative,
            finalizationBlockedReason = blockedReason
        )
    }

    fun buildCaregiverAlertSummary(
        questions: HuancaInitialCaregiverQuestions
    ): HuancaCaregiverAlertSummary {
        val alerts = mutableListOf<HuancaCaregiverAlertItem>()
        if (questions.perdidaHabilidadesPrevias == HuancaBinaryAnswer.SI) {
            alerts.add(
                HuancaCaregiverAlertItem(
                    questionNumber = 3,
                    title = "Alerta prioritaria: pérdida de habilidades previas",
                    message = "Pregunta inicial 3 (Anexo 10, pág. 102): El cuidador reporta que la niña o niño ha perdido habilidades que ya había adquirido. Requiere valoración clínica prioritaria; no modifica el conteo de hitos ni equivale a un diagnóstico automático.",
                    isHighPriorityRegression = true
                )
            )
        }
        if (questions.preocupacionPorDesarrollo == HuancaBinaryAnswer.SI) {
            alerts.add(
                HuancaCaregiverAlertItem(
                    questionNumber = 1,
                    title = "Alerta de vigilancia: preocupación del cuidador por el desarrollo",
                    message = "Pregunta inicial 1 (Anexo 10, pág. 102): El cuidador refiere preocupación sobre cómo la niña o niño se desarrolla, habla o aprende. Alerta independiente del conteo de hitos.",
                    isHighPriorityRegression = false
                )
            )
        }
        if (questions.problemasConductaAprendizaje == HuancaBinaryAnswer.SI) {
            alerts.add(
                HuancaCaregiverAlertItem(
                    questionNumber = 2,
                    title = "Alerta de vigilancia: percepción de problemas de conducta o desarrollo",
                    message = "Pregunta inicial 2 (Anexo 10, pág. 102): El cuidador percibe problemas de desarrollo o comportamiento frente a otros niños de su edad. Alerta independiente del conteo de hitos.",
                    isHighPriorityRegression = false
                )
            )
        }
        return HuancaCaregiverAlertSummary(
            answeredQuestionsCount = questions.answeredCount,
            hasRegressionAlert = questions.perdidaHabilidadesPrevias == HuancaBinaryAnswer.SI,
            hasDevelopmentConcernAlert = questions.preocupacionPorDesarrollo == HuancaBinaryAnswer.SI,
            hasBehaviorLearningAlert = questions.problemasConductaAprendizaje == HuancaBinaryAnswer.SI,
            alerts = alerts,
            caregiverObservation = questions.observacionPreguntasIniciales.trim()
        )
    }

    private data class ComputedMilestoneMetrics(
        val totalApplicableCount: Int,
        val evaluatedCount: Int,
        val achievedCount: Int,
        val notAchievedCount: Int,
        val pendingCount: Int,
        val notAchievedDirectCount: Int,
        val notAchievedReliableCount: Int,
        val notAchievedUnreliableCount: Int,
        val areaDetails: List<HuancaAreaInterpretationDetail>,
        val pendingAreas: List<HuancaNeuroArea>,
        val pendingMilestones: List<HuancaPendingMilestoneDetail>,
        val notAchievedMilestones: List<HuancaNotAchievedMilestoneDetail>
    )

    private fun computeAreaAndMilestoneDetails(
        pauta: HuancaAgeColumn?,
        sessionState: HuancaEvaluationSessionState,
        catalogMilestones: List<HuancaMilestone>
    ): ComputedMilestoneMetrics {
        if (pauta == null) {
            val emptyAreas = HuancaNeuroArea.entries.map { area ->
                HuancaAreaInterpretationDetail(
                    area = area,
                    applicableCount = 0,
                    evaluatedCount = 0,
                    achievedCount = 0,
                    notAchievedCount = 0,
                    pendingCount = 0,
                    notAchievedByUnreliableCaregiverCount = 0,
                    notAchievedMilestones = emptyList(),
                    pendingMilestones = emptyList()
                )
            }
            return ComputedMilestoneMetrics(
                totalApplicableCount = 0,
                evaluatedCount = 0,
                achievedCount = 0,
                notAchievedCount = 0,
                pendingCount = 0,
                notAchievedDirectCount = 0,
                notAchievedReliableCount = 0,
                notAchievedUnreliableCount = 0,
                areaDetails = emptyAreas,
                pendingAreas = emptyList(),
                pendingMilestones = emptyList(),
                notAchievedMilestones = emptyList()
            )
        }

        val areaDetails = mutableListOf<HuancaAreaInterpretationDetail>()
        val allPending = mutableListOf<HuancaPendingMilestoneDetail>()
        val allNotAchieved = mutableListOf<HuancaNotAchievedMilestoneDetail>()
        val pendingAreas = mutableListOf<HuancaNeuroArea>()

        var totalApplicable = 0
        var totalEvaluated = 0
        var totalAchieved = 0
        var totalNotAchieved = 0
        var totalNotAchievedDirect = 0
        var totalNotAchievedReliable = 0
        var totalNotAchievedUnreliable = 0

        HuancaNeuroArea.entries.forEach { area ->
            // Exclusivamente hitos aplicables acumulados (ordenColumna <= pauta.ordenColumna)
            val areaApplicableMilestones = catalogMilestones
                .filter { it.area == area && it.edadColumna.ordenColumna <= pauta.ordenColumna }
                .sortedBy { it.edadColumna.ordenColumna }

            val areaNotAchievedList = mutableListOf<HuancaNotAchievedMilestoneDetail>()
            val areaPendingList = mutableListOf<HuancaPendingMilestoneDetail>()
            var areaEvaluated = 0
            var areaAchieved = 0
            var areaUnreliableNotAchieved = 0

            areaApplicableMilestones.forEach { milestone ->
                val rec = sessionState.milestoneRecords[milestone.idInterno]
                    ?: HuancaMilestoneEvaluationRecord(hitoId = milestone.idInterno)
                if (rec.isClinicallyEvaluated) {
                    areaEvaluated += 1
                    if (rec.isAchieved) {
                        areaAchieved += 1
                    } else if (rec.isNotAchieved) {
                        when (rec.noAchievementOrigin) {
                            HuancaNoAchievementOrigin.OBSERVACION_DIRECTA_NO_LOGRADO ->
                                totalNotAchievedDirect += 1
                            HuancaNoAchievementOrigin.REPORTE_CUIDADOR_CONFIABLE_NO_LOGRADO ->
                                totalNotAchievedReliable += 1
                            HuancaNoAchievementOrigin.REPORTE_CUIDADOR_NO_CONFIABLE_ASIGNADO_NO_LOGRADO -> {
                                totalNotAchievedUnreliable += 1
                                areaUnreliableNotAchieved += 1
                            }
                            HuancaNoAchievementOrigin.NO_APLICA -> Unit
                        }
                        val detail = HuancaNotAchievedMilestoneDetail(
                            hitoId = milestone.idInterno,
                            area = area,
                            edadColumna = milestone.edadColumna,
                            nombreCorto = milestone.nombreCorto,
                            source = rec.source,
                            caregiverReliability = rec.caregiverReliability,
                            noAchievementOrigin = rec.noAchievementOrigin,
                            clinicalObservation = rec.clinicalObservation.trim()
                        )
                        areaNotAchievedList.add(detail)
                        allNotAchieved.add(detail)
                    }
                } else {
                    val reason = when {
                        rec.requiresRevalidationAfterSourceChange ->
                            "Requiere revalidar calificación tras cambio de fuente/confiabilidad"
                        rec.source == HuancaInformationSource.SIN_SELECCIONAR ->
                            "Sin fuente de información ni calificación válida"
                        rec.source == HuancaInformationSource.REPORTE_CUIDADOR &&
                            rec.caregiverReliability == HuancaCaregiverReportReliability.SIN_ESPECIFICAR ->
                            "Falta especificar confiabilidad del reporte del cuidador"
                        else ->
                            "Sin calificación clínica Sí/No registrada"
                    }
                    val pendingItem = HuancaPendingMilestoneDetail(
                        hitoId = milestone.idInterno,
                        area = area,
                        edadColumna = milestone.edadColumna,
                        nombreCorto = milestone.nombreCorto,
                        pendingReason = reason
                    )
                    areaPendingList.add(pendingItem)
                    allPending.add(pendingItem)
                }
            }

            if (areaPendingList.isNotEmpty()) {
                pendingAreas.add(area)
            }

            val areaDetail = HuancaAreaInterpretationDetail(
                area = area,
                applicableCount = areaApplicableMilestones.size,
                evaluatedCount = areaEvaluated,
                achievedCount = areaAchieved,
                notAchievedCount = areaNotAchievedList.size,
                pendingCount = areaPendingList.size,
                notAchievedByUnreliableCaregiverCount = areaUnreliableNotAchieved,
                notAchievedMilestones = areaNotAchievedList,
                pendingMilestones = areaPendingList
            )
            areaDetails.add(areaDetail)

            totalApplicable += areaApplicableMilestones.size
            totalEvaluated += areaEvaluated
            totalAchieved += areaAchieved
            totalNotAchieved += areaNotAchievedList.size
        }

        return ComputedMilestoneMetrics(
            totalApplicableCount = totalApplicable,
            evaluatedCount = totalEvaluated,
            achievedCount = totalAchieved,
            notAchievedCount = totalNotAchieved,
            pendingCount = allPending.size,
            notAchievedDirectCount = totalNotAchievedDirect,
            notAchievedReliableCount = totalNotAchievedReliable,
            notAchievedUnreliableCount = totalNotAchievedUnreliable,
            areaDetails = areaDetails,
            pendingAreas = pendingAreas,
            pendingMilestones = allPending,
            notAchievedMilestones = allNotAchieved
        )
    }
}
