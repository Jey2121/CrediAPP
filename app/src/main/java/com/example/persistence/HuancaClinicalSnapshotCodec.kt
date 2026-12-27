package com.example.persistence

import com.example.model.CredEdiUiState
import com.example.model.EdiBirthMaturityCondition
import com.example.model.HuancaAgeColumn
import com.example.model.HuancaBinaryAnswer
import com.example.model.HuancaCapturedClinicalContext
import com.example.model.HuancaCaregiverReportReliability
import com.example.model.HuancaEvaluationIdGenerator
import com.example.model.HuancaEvaluationSessionState
import com.example.model.HuancaGlobalProgressSummary
import com.example.model.HuancaInformationSource
import com.example.model.HuancaInitialCaregiverQuestions
import com.example.model.HuancaMilestone
import com.example.model.HuancaMilestoneEvaluationRecord
import com.example.model.HuancaMilestoneRating
import com.example.model.HuancaNoAchievementOrigin
import com.example.model.HuancaOfficialCatalog
import com.example.model.HuancaPautaSelectionResult
import com.example.model.HuancaPautaStateCategory
import com.example.model.HuancaPersistedClinicalInterpretationSnapshot
import com.example.model.HuancaProfessionalClinicalDecision
import com.example.model.PatientIdentificationData
import com.example.model.SexoBiologico
import com.example.ui.screens.HuancaNeuroArea
import org.json.JSONArray
import org.json.JSONObject

/**
 * Encabezado clínico descifrado de una evaluación de Huanca Test para poblar el historial
 * clínico del paciente sin deserializar todo el mapa de hitos.
 */
data class DecodedHuancaPatientHeader(
    val huancaEvaluationUuid: String,
    val linkedCredEvaluationUuid: String,
    val patientIdentification: PatientIdentificationData,
    val sexo: SexoBiologico,
    val fechaNacimiento: String,
    val fechaEvaluacion: String,
    val esPrematuro: Boolean,
    val egSemanas: Int,
    val egDias: Int,
    val ediEgRegistrada: Boolean,
    val ediBirthMaturityCondition: EdiBirthMaturityCondition,
    val chronologicalAgeLabel: String,
    val correctedAgeLabel: String,
    val effectiveAgeLabel: String,
    val pautaAgeColumnCode: String,
    val pautaDisplayLabel: String,
    val pautaStatusCategoryName: String,
    val pautaStatusTitle: String,
    val evaluatedMilestonesCount: Int,
    val applicableMilestonesCount: Int,
    val achievedMilestonesCount: Int,
    val notAchievedMilestonesCount: Int,
    val pendingMilestonesCount: Int,
    val hasInitialQuestionsAlert: Boolean
)

/**
 * HUANCA-03B:
 * Serializador clínico determinista y versionado (`CURRENT_SCHEMA_VERSION = 1`)
 * para evaluaciones de Huanca Test (`HuancaEvaluationSessionState` + contexto demográfico/pauta).
 *
 * Garantías clínicas críticas:
 * 1. Valida que `huancaEvaluationUuid` sea un UUID único válido (`HUANCA_<UUID>`) y nunca
 *    permita `HUANCA_DEFAULT_SESSION`.
 * 2. Preserva íntegramente fechas (`fechaNacimiento`, `fechaEvaluacion`), edades cronológica
 *    y corregida, condición de prematuridad y edad gestacional, pauta oficial calculada,
 *    copia histórica del catálogo de hitos vigente al momento del control (`historicalMilestonesSnapshot`),
 *    las 3 preguntas iniciales al cuidador, las respuestas de hitos (`SI`, `NO`, `SIN_EVALUAR`),
 *    sus fuentes obligatorias (`OBSERVACION_DIRECTA`, `REPORTE_CUIDADOR`), confiabilidad del
 *    reporte (`CONFIABLE`, `NO_CONFIABLE`), origen de no logro y todas las observaciones clínicas.
 */
object HuancaClinicalSnapshotCodec {
    const val CURRENT_SCHEMA_VERSION = 1

    fun buildCapturedContextFromState(
        state: CredEdiUiState,
        pautaResult: HuancaPautaSelectionResult = HuancaOfficialCatalog.selectPautaForState(state)
    ): HuancaCapturedClinicalContext {
        val hasValidDob = state.ediHasFechaNacimientoValida && state.fechaNacimiento.isNotBlank()
        val chronoLabel = if (hasValidDob && state.isChronologicalAgeVerifiable) {
            state.edadCronologicaAMD
        } else {
            "No disponible"
        }
        val correctedLabel = when {
            !hasValidDob || !state.isChronologicalAgeVerifiable -> "No disponible"
            state.isBirthMaturityConfirmationPendingInUnder24m || state.isCorrectedAgePending -> "Pendiente de EG"
            state.aplicaEdadCorregida -> state.edadCorregidaNumericaAMD
            else -> "No aplica"
        }
        val effectiveLabel = if (hasValidDob && state.isChronologicalAgeVerifiable) {
            "${state.edadEfectivaAMD} (${state.edadEfectivaTipoLabel})"
        } else {
            "No disponible"
        }
        val pautaCode = pautaResult.pautaOficial?.name ?: "NONE"
        val pautaDisplay = pautaResult.pautaOficial?.let { "Pauta: ${it.displayLabel}" }
            ?: pautaResult.category.officialStatusTitle
        val catalogSnapshot = state.huancaSessionState.capturedContext
            ?.historicalMilestonesSnapshot
            ?.takeIf { it.isNotEmpty() }
            ?: HuancaOfficialCatalog.allMilestones

        return HuancaCapturedClinicalContext(
            linkedCredEvaluationUuid = state.evaluationUuid,
            patientIdentifierOrAlias = state.patientIdentification.patientIdentifierOrAlias,
            clinicalRecordCode = state.patientIdentification.clinicalRecordCode,
            generalClinicalNote = state.patientIdentification.generalClinicalNote,
            sexo = state.sexo,
            fechaNacimiento = state.fechaNacimiento,
            fechaEvaluacion = state.fechaEvaluacion,
            esPrematuro = state.esPrematuro,
            egSemanas = state.egSemanas,
            egDias = state.egDias,
            ediEgRegistrada = state.ediEgRegistrada,
            ediBirthMaturityCondition = state.ediBirthMaturityCondition,
            chronologicalAgeLabel = chronoLabel,
            correctedAgeLabel = correctedLabel,
            effectiveAgeLabel = effectiveLabel,
            pautaAgeColumnCode = pautaCode,
            pautaDisplayLabel = pautaDisplay,
            pautaStatusCategoryName = pautaResult.category.name,
            pautaStatusTitle = pautaResult.category.officialStatusTitle,
            esDecisionImplementacionEdadCorregida = pautaResult.operationalCriterionNotice != null,
            historicalMilestonesSnapshot = catalogSnapshot,
            patientSubjectUuid = state.patientIdentification.patientSubjectUuid?.trim()?.takeIf { it.isNotEmpty() }
        )
    }

    fun encodeHuancaPatientHeaderToJson(
        state: CredEdiUiState,
        pautaResult: HuancaPautaSelectionResult = HuancaOfficialCatalog.selectPautaForState(state),
        progressSummary: HuancaGlobalProgressSummary =
            state.huancaSessionState.computeProgressSummary(pautaResult.pautaOficial)
    ): String {
        val session = state.huancaSessionState
        val ctx = buildCapturedContextFromState(state, pautaResult)
        return JSONObject().apply {
            put("schemaVersion", CURRENT_SCHEMA_VERSION)
            put("huancaEvaluationUuid", session.huancaEvaluationUuid)
            put("linkedCredEvaluationUuid", ctx.linkedCredEvaluationUuid)
            put("patientIdentifierOrAlias", ctx.patientIdentifierOrAlias)
            put("clinicalRecordCode", ctx.clinicalRecordCode)
            put("generalClinicalNote", ctx.generalClinicalNote)
            if (!ctx.patientSubjectUuid.isNullOrBlank()) {
                put("patientSubjectUuid", ctx.patientSubjectUuid.trim())
            }
            if (state.patientIdentification.nameStructureMode == PatientNameStructureMode.STRUCTURED_SEPARATE ||
                state.patientIdentification.firstNames.isNotEmpty() ||
                state.patientIdentification.lastNames.isNotEmpty() ||
                state.patientIdentification.legacyCombinedFullName.isNotEmpty()
            ) {
                put("firstNames", state.patientIdentification.firstNames)
                put("lastNames", state.patientIdentification.lastNames)
                put("nameStructureMode", state.patientIdentification.nameStructureMode.name)
                put("legacyCombinedFullName", state.patientIdentification.legacyCombinedFullName)
            }
            put("sexo", ctx.sexo.name)
            put("fechaNacimiento", ctx.fechaNacimiento)
            put("fechaEvaluacion", ctx.fechaEvaluacion)
            put("esPrematuro", ctx.esPrematuro)
            put("egSemanas", ctx.egSemanas)
            put("egDias", ctx.egDias)
            put("ediEgRegistrada", ctx.ediEgRegistrada)
            put("ediBirthMaturityCondition", ctx.ediBirthMaturityCondition.name)
            put("chronologicalAgeLabel", ctx.chronologicalAgeLabel)
            put("correctedAgeLabel", ctx.correctedAgeLabel)
            put("effectiveAgeLabel", ctx.effectiveAgeLabel)
            put("pautaAgeColumnCode", ctx.pautaAgeColumnCode)
            put("pautaDisplayLabel", ctx.pautaDisplayLabel)
            put("pautaStatusCategoryName", ctx.pautaStatusCategoryName)
            put("pautaStatusTitle", ctx.pautaStatusTitle)
            put("evaluatedMilestonesCount", progressSummary.evaluatedCount)
            put("applicableMilestonesCount", progressSummary.totalApplicableCount)
            put("achievedMilestonesCount", progressSummary.achievedCount)
            put("notAchievedMilestonesCount", progressSummary.notAchievedCount)
            put("pendingMilestonesCount", progressSummary.pendingCount)
            put("hasInitialQuestionsAlert", session.initialCaregiverQuestions.hasAnyAlert)
        }.toString()
    }

    @Throws(ClinicalSnapshotSerializationException::class)
    fun decodeHuancaPatientHeaderFromJson(jsonString: String): DecodedHuancaPatientHeader {
        try {
            val root = JSONObject(jsonString)
            val huancaUuid = root.optString("huancaEvaluationUuid", "").trim()
            if (!HuancaEvaluationIdGenerator.isValidEvaluationUuid(huancaUuid)) {
                throw ClinicalSnapshotSerializationException(
                    "El encabezado Huanca no contiene un huancaEvaluationUuid válido: '$huancaUuid'."
                )
            }
            val linkedCredUuid = root.optString("linkedCredEvaluationUuid", "").trim()
            if (linkedCredUuid.isEmpty()) {
                throw ClinicalSnapshotSerializationException(
                    "El encabezado Huanca no contiene un linkedCredEvaluationUuid válido."
                )
            }
            return DecodedHuancaPatientHeader(
                huancaEvaluationUuid = huancaUuid,
                linkedCredEvaluationUuid = linkedCredUuid,
                patientIdentification = PatientIdentificationData(
                    patientIdentifierOrAlias = root.optString("patientIdentifierOrAlias", ""),
                    clinicalRecordCode = root.optString("clinicalRecordCode", ""),
                    generalClinicalNote = root.optString("generalClinicalNote", ""),
                    patientSubjectUuid = if (root.isNull("patientSubjectUuid")) {
                        null
                    } else {
                        root.optString("patientSubjectUuid", "").trim().takeIf { it.isNotEmpty() }
                    },
                    firstNames = root.optString("firstNames", ""),
                    lastNames = root.optString("lastNames", ""),
                    nameStructureMode = PatientNameStructureMode.entries.firstOrNull {
                        it.name == root.optString("nameStructureMode", "")
                    } ?: PatientNameStructureMode.LEGACY_COMBINED_UNCONFIRMED,
                    legacyCombinedFullName = root.optString("legacyCombinedFullName", "")
                ),
                sexo = parseEnumOrThrow(root.optString("sexo", SexoBiologico.NINO.name), "sexo"),
                fechaNacimiento = root.optString("fechaNacimiento", ""),
                fechaEvaluacion = root.optString("fechaEvaluacion", ""),
                esPrematuro = root.optBoolean("esPrematuro", false),
                egSemanas = root.optInt("egSemanas", 32),
                egDias = root.optInt("egDias", 0),
                ediEgRegistrada = root.optBoolean("ediEgRegistrada", false),
                ediBirthMaturityCondition = parseEnumOrThrow(
                    root.optString("ediBirthMaturityCondition", EdiBirthMaturityCondition.UNSPECIFIED.name),
                    "ediBirthMaturityCondition"
                ),
                chronologicalAgeLabel = root.optString("chronologicalAgeLabel", "No disponible"),
                correctedAgeLabel = root.optString("correctedAgeLabel", "No disponible"),
                effectiveAgeLabel = root.optString("effectiveAgeLabel", "No disponible"),
                pautaAgeColumnCode = root.optString("pautaAgeColumnCode", "NONE"),
                pautaDisplayLabel = root.optString("pautaDisplayLabel", "Por determinar"),
                pautaStatusCategoryName = root.optString(
                    "pautaStatusCategoryName",
                    HuancaPautaStateCategory.NOT_DETERMINED_MISSING_DATA.name
                ),
                pautaStatusTitle = root.optString(
                    "pautaStatusTitle",
                    HuancaPautaStateCategory.NOT_DETERMINED_MISSING_DATA.officialStatusTitle
                ),
                evaluatedMilestonesCount = root.optInt("evaluatedMilestonesCount", 0),
                applicableMilestonesCount = root.optInt("applicableMilestonesCount", 0),
                achievedMilestonesCount = root.optInt("achievedMilestonesCount", 0),
                notAchievedMilestonesCount = root.optInt("notAchievedMilestonesCount", 0),
                pendingMilestonesCount = root.optInt("pendingMilestonesCount", 0),
                hasInitialQuestionsAlert = root.optBoolean("hasInitialQuestionsAlert", false)
            )
        } catch (e: ClinicalSnapshotSerializationException) {
            throw e
        } catch (e: Exception) {
            throw ClinicalSnapshotSerializationException(
                "Error al decodificar el encabezado clínico de Huanca Test.",
                e
            )
        }
    }

    fun encodeHuancaSessionToJson(
        state: CredEdiUiState,
        pautaResult: HuancaPautaSelectionResult = HuancaOfficialCatalog.selectPautaForState(state),
        savedAtEpochMillis: Long = System.currentTimeMillis()
    ): String {
        val session = state.huancaSessionState
        val ctx = buildCapturedContextFromState(state, pautaResult)
        val root = JSONObject()
        root.put("schemaVersion", CURRENT_SCHEMA_VERSION)
        root.put("savedAtEpochMillis", savedAtEpochMillis)
        root.put("huancaEvaluationUuid", session.huancaEvaluationUuid)
        root.put("linkedCredEvaluationUuid", ctx.linkedCredEvaluationUuid)

        val historicalCatalogArray = JSONArray()
        ctx.historicalMilestonesSnapshot.forEach { milestone ->
            historicalCatalogArray.put(
                JSONObject().apply {
                    put("idInterno", milestone.idInterno)
                    put("area", milestone.area.name)
                    put("edadColumna", milestone.edadColumna.name)
                    put("nombreCorto", milestone.nombreCorto)
                    put("descripcionOficial", milestone.descripcionOficial)
                    put("ordenArea", milestone.ordenArea)
                    put("ordenColumna", milestone.ordenColumna)
                    put("fuenteNormativa", milestone.fuenteNormativa)
                    put("paginaFuente", milestone.paginaFuente)
                }
            )
        }

        root.put(
            "capturedClinicalContext",
            JSONObject().apply {
                put("linkedCredEvaluationUuid", ctx.linkedCredEvaluationUuid)
                put("patientIdentifierOrAlias", ctx.patientIdentifierOrAlias)
                put("clinicalRecordCode", ctx.clinicalRecordCode)
                put("generalClinicalNote", ctx.generalClinicalNote)
                put("sexo", ctx.sexo.name)
                put("fechaNacimiento", ctx.fechaNacimiento)
                put("fechaEvaluacion", ctx.fechaEvaluacion)
                put("esPrematuro", ctx.esPrematuro)
                put("egSemanas", ctx.egSemanas)
                put("egDias", ctx.egDias)
                put("ediEgRegistrada", ctx.ediEgRegistrada)
                put("ediBirthMaturityCondition", ctx.ediBirthMaturityCondition.name)
                put("chronologicalAgeLabel", ctx.chronologicalAgeLabel)
                put("correctedAgeLabel", ctx.correctedAgeLabel)
                put("effectiveAgeLabel", ctx.effectiveAgeLabel)
                put("pautaAgeColumnCode", ctx.pautaAgeColumnCode)
                put("pautaDisplayLabel", ctx.pautaDisplayLabel)
                put("pautaStatusCategoryName", ctx.pautaStatusCategoryName)
                put("pautaStatusTitle", ctx.pautaStatusTitle)
                put("esDecisionImplementacionEdadCorregida", ctx.esDecisionImplementacionEdadCorregida)
                put("historicalMilestonesSnapshot", historicalCatalogArray)
                if (!ctx.patientSubjectUuid.isNullOrBlank()) {
                    put("patientSubjectUuid", ctx.patientSubjectUuid.trim())
                }
            }
        )

        val q = session.initialCaregiverQuestions
        root.put(
            "initialCaregiverQuestions",
            JSONObject().apply {
                put("preocupacionPorDesarrollo", q.preocupacionPorDesarrollo.name)
                put("problemasConductaAprendizaje", q.problemasConductaAprendizaje.name)
                put("perdidaHabilidadesPrevias", q.perdidaHabilidadesPrevias.name)
                put("observacionPreguntasIniciales", q.observacionPreguntasIniciales)
            }
        )

        root.put("generalClinicalObservation", session.generalClinicalObservation)

        val milestonesObj = JSONObject()
        session.milestoneRecords.toSortedMap().forEach { (hitoId, rec) ->
            milestonesObj.put(
                hitoId,
                JSONObject().apply {
                    put("hitoId", rec.hitoId)
                    put("rating", rec.rating.name)
                    put("hasExplicitRatingSelection", rec.hasExplicitRatingSelection)
                    put("source", rec.source.name)
                    put("caregiverReliability", rec.caregiverReliability.name)
                    put("noAchievementOrigin", rec.noAchievementOrigin.name)
                    put("clinicalObservation", rec.clinicalObservation)
                    put("requiresRevalidationAfterSourceChange", rec.requiresRevalidationAfterSourceChange)
                }
            )
        }
        root.put("milestoneRecords", milestonesObj)

        val decision = session.professionalClinicalDecision
        if (decision.hasAnyContent || decision.recordedAtEpochMillis != null) {
            root.put(
                "professionalClinicalDecision",
                JSONObject().apply {
                    put("decisionSummary", decision.decisionSummary)
                    put("clinicalRationale", decision.clinicalRationale)
                    if (decision.recordedAtEpochMillis != null) {
                        put("recordedAtEpochMillis", decision.recordedAtEpochMillis)
                    }
                }
            )
        }

        if (session.finalizedAtEpochMillis != null) {
            root.put("finalizedAtEpochMillis", session.finalizedAtEpochMillis)
        }

        val finalizedInterp = session.finalizedClinicalInterpretation
        if (finalizedInterp != null) {
            root.put(
                "finalizedClinicalInterpretation",
                JSONObject().apply {
                    put("statusName", finalizedInterp.statusName)
                    put("statusBadgeText", finalizedInterp.statusBadgeText)
                    put("primaryHeadline", finalizedInterp.primaryHeadline)
                    put("descriptiveSummary", finalizedInterp.descriptiveSummary)
                    put("normativeReferenceNote", finalizedInterp.normativeReferenceNote)
                    put("normativeInterventions", JSONArray(finalizedInterp.normativeInterventions))
                    put("appliedOfficialPautaCode", finalizedInterp.appliedOfficialPautaCode)
                    put("totalApplicableCount", finalizedInterp.totalApplicableCount)
                    put("evaluatedCount", finalizedInterp.evaluatedCount)
                    put("achievedCount", finalizedInterp.achievedCount)
                    put("notAchievedCount", finalizedInterp.notAchievedCount)
                    put("pendingCount", finalizedInterp.pendingCount)
                    put(
                        "notAchievedByUnreliableCaregiverCount",
                        finalizedInterp.notAchievedByUnreliableCaregiverCount
                    )
                    put(
                        "areasWithTwoOrMoreNotAchievedNames",
                        JSONArray(finalizedInterp.areasWithTwoOrMoreNotAchievedNames)
                    )
                    put(
                        "notAchievedMilestoneSummaryLines",
                        JSONArray(finalizedInterp.notAchievedMilestoneSummaryLines)
                    )
                    put("caregiverAlertMessages", JSONArray(finalizedInterp.caregiverAlertMessages))
                    put("hasRegressionAlert", finalizedInterp.hasRegressionAlert)
                    put("isPendingNormativeValidation", finalizedInterp.isPendingNormativeValidation)
                    put("professionalDecisionDocumented", finalizedInterp.professionalDecisionDocumented)
                    put("finalizedAtEpochMillis", finalizedInterp.finalizedAtEpochMillis)
                }
            )
        }

        return root.toString()
    }

    @Throws(ClinicalSnapshotSerializationException::class)
    fun decodeHuancaSessionFromJson(
        jsonString: String,
        expectedHuancaUuid: String? = null
    ): Pair<HuancaEvaluationSessionState, HuancaCapturedClinicalContext> {
        try {
            val root = JSONObject(jsonString)
            val schemaVersion = root.optInt("schemaVersion", -1)
            if (schemaVersion !in 1..CURRENT_SCHEMA_VERSION) {
                throw ClinicalSnapshotSerializationException(
                    "Versión de esquema de Huanca Test no soportada o ausente: $schemaVersion."
                )
            }
            val huancaUuid = root.optString("huancaEvaluationUuid", "").trim()
            if (!HuancaEvaluationIdGenerator.isValidEvaluationUuid(huancaUuid)) {
                throw ClinicalSnapshotSerializationException(
                    "Snapshot de Huanca Test inválido: huancaEvaluationUuid inválido ('$huancaUuid')."
                )
            }
            if (expectedHuancaUuid != null && expectedHuancaUuid != huancaUuid) {
                throw ClinicalSnapshotSerializationException(
                    "Discrepancia de identidad Huanca Test: se esperaba '$expectedHuancaUuid' pero el snapshot contiene '$huancaUuid'."
                )
            }

            val ctxObj = root.optJSONObject("capturedClinicalContext")
                ?: throw ClinicalSnapshotSerializationException(
                    "Snapshot de Huanca Test inválido: falta 'capturedClinicalContext'."
                )

            val linkedCredUuid = ctxObj.optString(
                "linkedCredEvaluationUuid",
                root.optString("linkedCredEvaluationUuid", "")
            ).trim()
            if (linkedCredUuid.isEmpty()) {
                throw ClinicalSnapshotSerializationException(
                    "Snapshot de Huanca Test inválido: linkedCredEvaluationUuid vacío."
                )
            }

            val historicalCatalogList = mutableListOf<HuancaMilestone>()
            val historicalCatalogArray = ctxObj.optJSONArray("historicalMilestonesSnapshot")
            if (historicalCatalogArray != null) {
                for (i in 0 until historicalCatalogArray.length()) {
                    val itemObj = historicalCatalogArray.optJSONObject(i) ?: continue
                    val idInterno = itemObj.optString("idInterno", "").trim()
                    if (idInterno.isEmpty()) continue
                    val area = parseEnumOrThrow<HuancaNeuroArea>(
                        itemObj.optString("area", HuancaNeuroArea.MOTOR_GRUESO.name),
                        "historicalMilestonesSnapshot[$i].area"
                    )
                    val edadColumna = parseEnumOrThrow<HuancaAgeColumn>(
                        itemObj.optString("edadColumna", HuancaAgeColumn.RECIEN_NACIDO.name),
                        "historicalMilestonesSnapshot[$i].edadColumna"
                    )
                    val nombreCorto = itemObj.optString("nombreCorto", idInterno)
                    val descripcionOficial = itemObj.optString("descripcionOficial", "")
                    val ordenArea = itemObj.optInt("ordenArea", area.ordinal + 1)
                    val ordenColumna = itemObj.optInt("ordenColumna", edadColumna.ordenColumna)
                    val fuenteNormativa = itemObj.optString("fuenteNormativa", "NTS N.º 238-MINSA/DGIESP-2025")
                    val paginaFuente = itemObj.optInt("paginaFuente", 106)
                    historicalCatalogList.add(
                        HuancaMilestone(
                            idInterno = idInterno,
                            area = area,
                            edadColumna = edadColumna,
                            nombreCorto = nombreCorto,
                            descripcionOficial = descripcionOficial,
                            ordenArea = ordenArea,
                            ordenColumna = ordenColumna,
                            fuenteNormativa = fuenteNormativa,
                            paginaFuente = paginaFuente
                        )
                    )
                }
            }

            val capturedContext = HuancaCapturedClinicalContext(
                linkedCredEvaluationUuid = linkedCredUuid,
                patientIdentifierOrAlias = ctxObj.optString("patientIdentifierOrAlias", ""),
                clinicalRecordCode = ctxObj.optString("clinicalRecordCode", ""),
                generalClinicalNote = ctxObj.optString("generalClinicalNote", ""),
                sexo = parseEnumOrThrow(
                    ctxObj.optString("sexo", SexoBiologico.NINO.name),
                    "capturedClinicalContext.sexo"
                ),
                fechaNacimiento = ctxObj.optString("fechaNacimiento", ""),
                fechaEvaluacion = ctxObj.optString("fechaEvaluacion", ""),
                esPrematuro = ctxObj.optBoolean("esPrematuro", false),
                egSemanas = ctxObj.optInt("egSemanas", 32),
                egDias = ctxObj.optInt("egDias", 0),
                ediEgRegistrada = ctxObj.optBoolean("ediEgRegistrada", false),
                ediBirthMaturityCondition = parseEnumOrThrow(
                    ctxObj.optString("ediBirthMaturityCondition", EdiBirthMaturityCondition.UNSPECIFIED.name),
                    "capturedClinicalContext.ediBirthMaturityCondition"
                ),
                chronologicalAgeLabel = ctxObj.optString("chronologicalAgeLabel", "No disponible"),
                correctedAgeLabel = ctxObj.optString("correctedAgeLabel", "No disponible"),
                effectiveAgeLabel = ctxObj.optString("effectiveAgeLabel", "No disponible"),
                pautaAgeColumnCode = ctxObj.optString("pautaAgeColumnCode", "NONE"),
                pautaDisplayLabel = ctxObj.optString("pautaDisplayLabel", "Por determinar"),
                pautaStatusCategoryName = ctxObj.optString(
                    "pautaStatusCategoryName",
                    HuancaPautaStateCategory.NOT_DETERMINED_MISSING_DATA.name
                ),
                pautaStatusTitle = ctxObj.optString(
                    "pautaStatusTitle",
                    HuancaPautaStateCategory.NOT_DETERMINED_MISSING_DATA.officialStatusTitle
                ),
                esDecisionImplementacionEdadCorregida = ctxObj.optBoolean(
                    "esDecisionImplementacionEdadCorregida",
                    false
                ),
                historicalMilestonesSnapshot = historicalCatalogList,
                patientSubjectUuid = if (ctxObj.isNull("patientSubjectUuid")) {
                    null
                } else {
                    ctxObj.optString("patientSubjectUuid", "").trim().takeIf { it.isNotEmpty() }
                }
            )

            val qObj = root.optJSONObject("initialCaregiverQuestions") ?: JSONObject()
            val initialQuestions = HuancaInitialCaregiverQuestions(
                preocupacionPorDesarrollo = parseEnumOrThrow(
                    qObj.optString("preocupacionPorDesarrollo", HuancaBinaryAnswer.SIN_RESPONDER.name),
                    "initialCaregiverQuestions.preocupacionPorDesarrollo"
                ),
                problemasConductaAprendizaje = parseEnumOrThrow(
                    qObj.optString("problemasConductaAprendizaje", HuancaBinaryAnswer.SIN_RESPONDER.name),
                    "initialCaregiverQuestions.problemasConductaAprendizaje"
                ),
                perdidaHabilidadesPrevias = parseEnumOrThrow(
                    qObj.optString("perdidaHabilidadesPrevias", HuancaBinaryAnswer.SIN_RESPONDER.name),
                    "initialCaregiverQuestions.perdidaHabilidadesPrevias"
                ),
                observacionPreguntasIniciales = qObj.optString("observacionPreguntasIniciales", "")
            )

            val generalObservation = root.optString("generalClinicalObservation", "")

            val milestoneRecords = linkedMapOf<String, HuancaMilestoneEvaluationRecord>()
            val milestonesObj = root.optJSONObject("milestoneRecords")
            if (milestonesObj != null) {
                val keys = milestonesObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val recObj = milestonesObj.getJSONObject(key)
                    val hitoId = recObj.optString("hitoId", key).trim()
                    if (hitoId.isEmpty()) {
                        throw ClinicalSnapshotSerializationException("hitoId vacío en milestoneRecords.")
                    }
                    milestoneRecords[hitoId] = HuancaMilestoneEvaluationRecord(
                        hitoId = hitoId,
                        rating = parseEnumOrThrow(
                            recObj.optString("rating", HuancaMilestoneRating.SIN_EVALUAR.name),
                            "milestoneRecords[$hitoId].rating"
                        ),
                        hasExplicitRatingSelection = recObj.optBoolean("hasExplicitRatingSelection", false),
                        source = parseEnumOrThrow(
                            recObj.optString("source", HuancaInformationSource.SIN_SELECCIONAR.name),
                            "milestoneRecords[$hitoId].source"
                        ),
                        caregiverReliability = parseEnumOrThrow(
                            recObj.optString("caregiverReliability", HuancaCaregiverReportReliability.NO_APLICA.name),
                            "milestoneRecords[$hitoId].caregiverReliability"
                        ),
                        noAchievementOrigin = parseEnumOrThrow(
                            recObj.optString("noAchievementOrigin", HuancaNoAchievementOrigin.NO_APLICA.name),
                            "milestoneRecords[$hitoId].noAchievementOrigin"
                        ),
                        clinicalObservation = recObj.optString("clinicalObservation", ""),
                        requiresRevalidationAfterSourceChange = recObj.optBoolean(
                            "requiresRevalidationAfterSourceChange",
                            false
                        ),
                        validationNotice = null
                    )
                }
            }

            val decisionObj = root.optJSONObject("professionalClinicalDecision")
            val professionalDecision = if (decisionObj != null) {
                HuancaProfessionalClinicalDecision(
                    decisionSummary = decisionObj.optString("decisionSummary", ""),
                    clinicalRationale = decisionObj.optString("clinicalRationale", ""),
                    recordedAtEpochMillis = if (decisionObj.has("recordedAtEpochMillis") && !decisionObj.isNull("recordedAtEpochMillis")) {
                        decisionObj.optLong("recordedAtEpochMillis")
                    } else {
                        null
                    }
                )
            } else {
                HuancaProfessionalClinicalDecision()
            }

            val finalizedAtEpochMillis = if (root.has("finalizedAtEpochMillis") && !root.isNull("finalizedAtEpochMillis")) {
                root.optLong("finalizedAtEpochMillis")
            } else {
                null
            }

            val interpObj = root.optJSONObject("finalizedClinicalInterpretation")
            val finalizedInterpretation = if (interpObj != null) {
                HuancaPersistedClinicalInterpretationSnapshot(
                    statusName = interpObj.optString("statusName", ""),
                    statusBadgeText = interpObj.optString("statusBadgeText", ""),
                    primaryHeadline = interpObj.optString("primaryHeadline", ""),
                    descriptiveSummary = interpObj.optString("descriptiveSummary", ""),
                    normativeReferenceNote = interpObj.optString("normativeReferenceNote", ""),
                    normativeInterventions = readStringList(interpObj.optJSONArray("normativeInterventions")),
                    appliedOfficialPautaCode = interpObj.optString("appliedOfficialPautaCode", "NONE"),
                    totalApplicableCount = interpObj.optInt("totalApplicableCount", 0),
                    evaluatedCount = interpObj.optInt("evaluatedCount", 0),
                    achievedCount = interpObj.optInt("achievedCount", 0),
                    notAchievedCount = interpObj.optInt("notAchievedCount", 0),
                    pendingCount = interpObj.optInt("pendingCount", 0),
                    notAchievedByUnreliableCaregiverCount = interpObj.optInt("notAchievedByUnreliableCaregiverCount", 0),
                    areasWithTwoOrMoreNotAchievedNames = readStringList(
                        interpObj.optJSONArray("areasWithTwoOrMoreNotAchievedNames")
                    ),
                    notAchievedMilestoneSummaryLines = readStringList(
                        interpObj.optJSONArray("notAchievedMilestoneSummaryLines")
                    ),
                    caregiverAlertMessages = readStringList(interpObj.optJSONArray("caregiverAlertMessages")),
                    hasRegressionAlert = interpObj.optBoolean("hasRegressionAlert", false),
                    isPendingNormativeValidation = interpObj.optBoolean("isPendingNormativeValidation", false),
                    professionalDecisionDocumented = interpObj.optBoolean("professionalDecisionDocumented", false),
                    finalizedAtEpochMillis = interpObj.optLong("finalizedAtEpochMillis", finalizedAtEpochMillis ?: 0L)
                )
            } else {
                null
            }

            val restoredSession = HuancaEvaluationSessionState(
                huancaEvaluationUuid = huancaUuid,
                initialCaregiverQuestions = initialQuestions,
                milestoneRecords = milestoneRecords,
                generalClinicalObservation = generalObservation,
                capturedContext = capturedContext,
                professionalClinicalDecision = professionalDecision,
                finalizedAtEpochMillis = finalizedAtEpochMillis,
                finalizedClinicalInterpretation = finalizedInterpretation
            )

            return restoredSession to capturedContext
        } catch (e: ClinicalSnapshotSerializationException) {
            throw e
        } catch (e: Exception) {
            throw ClinicalSnapshotSerializationException(
                "Error al deserializar el snapshot clínico de Huanca Test.",
                e
            )
        }
    }

    private fun readStringList(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        val result = mutableListOf<String>()
        for (i in 0 until array.length()) {
            val value = array.optString(i, "")
            if (value.isNotBlank()) {
                result.add(value)
            }
        }
        return result
    }

    private inline fun <reified T : Enum<T>> parseEnumOrThrow(raw: String, fieldName: String): T {
        val trimmed = raw.trim()
        return enumValues<T>().firstOrNull { it.name == trimmed }
            ?: throw ClinicalSnapshotSerializationException(
                "Valor inválido '$raw' para el campo '$fieldName'. Valores permitidos: ${enumValues<T>().joinToString { it.name }}"
            )
    }
}
