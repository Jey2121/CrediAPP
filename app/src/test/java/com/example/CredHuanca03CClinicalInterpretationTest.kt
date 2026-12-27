package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.model.AppTab
import com.example.model.AutosaveUiIndicatorState
import com.example.model.CredEdiUiState
import com.example.model.EdiItemResponse
import com.example.model.FinalizeHuancaEvaluationResult
import com.example.model.HuancaAgeColumn
import com.example.model.HuancaBinaryAnswer
import com.example.model.HuancaCaregiverReportReliability
import com.example.model.HuancaClinicalInterpretationEngine
import com.example.model.HuancaClinicalInterpretationStatus
import com.example.model.HuancaInformationSource
import com.example.model.HuancaMilestoneRating
import com.example.model.HuancaNoAchievementOrigin
import com.example.model.HuancaOfficialCatalog
import com.example.model.HuancaPersistenceStatus
import com.example.model.NewEvaluationCreationResult
import com.example.model.SexoBiologico
import com.example.persistence.CredEdiCipherProvider
import com.example.persistence.CredEdiCryptoManager
import com.example.persistence.CredEdiDatabase
import com.example.persistence.CredEdiPersistenceRepository
import com.example.persistence.JvmAesGcmCipherProvider
import com.example.persistence.LoadHuancaEvaluationResult
import com.example.persistence.SaveHuancaEvaluationResult
import com.example.ui.screens.HuancaNeuroArea
import com.example.ui.screens.HuancaTestScreen
import com.example.viewmodel.CredEdiViewModel
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * CRED — LOTE HUANCA-03C:
 * Suite integral de verificación clínica, normativa, persistencia Room v3, identidad estable,
 * inmutabilidad histórica, navegación segura a Prueba EDI e interfaz Compose del
 * Motor de Interpretación Clínica y Finalización del Huanca Test (Anexo N.º 10, NTS N.º 238-MINSA/DGIESP-2025).
 *
 * Cubre los 15 escenarios obligatorios (a–o) de la autorización HUANCA-03C.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CredHuanca03CClinicalInterpretationTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var database: CredEdiDatabase
    private lateinit var cipherProvider: JvmAesGcmCipherProvider
    private lateinit var repository: CredEdiPersistenceRepository
    private val tempFiles = mutableListOf<File>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        cipherProvider = JvmAesGcmCipherProvider(
            aesSecretKey = CredEdiCryptoManager.generateRandom256BitAesKey(),
            hmacSecretKey = CredEdiCryptoManager.generateRandom256BitHmacKey()
        )
        database = Room.inMemoryDatabaseBuilder(context, CredEdiDatabase::class.java)
            .addCallback(CredEdiDatabase.identityLinksIntegrityCallback)
            .allowMainThreadQueries()
            .build()
        repository = CredEdiPersistenceRepository(
            evaluationDao = database.evaluationDao(),
            cipherProvider = cipherProvider,
            huancaEvaluationDao = database.huancaEvaluationDao(),
            patientIdentityLinkDao = database.patientIdentityLinkDao()
        )
    }

    @After
    fun tearDown() {
        database.close()
        tempFiles.forEach { file ->
            File(file.absolutePath + "-wal").delete()
            File(file.absolutePath + "-shm").delete()
            file.delete()
        }
    }

    private fun createViewModel(
        repo: CredEdiPersistenceRepository = repository,
        autoRestoreOnInit: Boolean = false
    ): CredEdiViewModel = CredEdiViewModel(
        persistenceRepository = repo,
        autoRestoreOnInit = autoRestoreOnInit,
        autosaveDebounceMs = 0L,
        ioDispatcher = Dispatchers.Unconfined
    )

    /**
     * Configura un paciente a término con pauta oficial exacta [HuancaAgeColumn.MESES_3] (10 hitos aplicables:
     * 2 por cada una de las 5 áreas: RN + 3m).
     */
    private suspend fun setupTermPatientAt3Months(
        vm: CredEdiViewModel,
        fullName: String = "Valeria Mendoza Torres",
        dni: String = "74561238"
    ): String {
        val created = vm.createNewPatientEvaluationWithIdentificationSuspend(
            fullName = fullName,
            dni = dni,
            allowPendingIdentification = false
        )
        assertTrue("La creación del paciente debe tener éxito", created is NewEvaluationCreationResult.Success)
        vm.updateFechaNacimiento("01/01/2026")
        vm.togglePrematurez(false)
        vm.updateFechaEvaluacion("01/04/2026")
        val pauta = HuancaOfficialCatalog.selectPautaForState(vm.uiState.value)
        assertEquals(HuancaAgeColumn.MESES_3, pauta.pautaOficial)
        val subjectUuid = vm.uiState.value.patientIdentification.patientSubjectUuid
        assertNotNull("Debe existir patientSubjectUuid estable", subjectUuid)
        return subjectUuid!!
    }

    /**
     * Marca todos los hitos aplicables a la pauta oficial actual como logrados (`SI`) por observación directa,
     * permitiendo excluir algunos IDs o sobreescribir resultados específicos.
     */
    private fun evaluateAllApplicableMilestonesAsAchieved(
        vm: CredEdiViewModel,
        pauta: HuancaAgeColumn,
        excludedIds: Set<String> = emptySet(),
        notAchievedIds: Set<String> = emptySet()
    ) {
        val applicable = HuancaOfficialCatalog.allMilestones.filter {
            it.edadColumna.ordenColumna <= pauta.ordenColumna
        }
        applicable.forEach { milestone ->
            if (milestone.idInterno in excludedIds) return@forEach
            vm.selectHuancaMilestoneSource(milestone.idInterno, HuancaInformationSource.OBSERVACION_DIRECTA)
            val rating = if (milestone.idInterno in notAchievedIds) {
                HuancaMilestoneRating.NO
            } else {
                HuancaMilestoneRating.SI
            }
            vm.selectHuancaMilestoneRating(milestone.idInterno, rating)
        }
    }

    // =========================================================================================
    // (a) EVALUACIÓN INCOMPLETA
    // =========================================================================================

    @Test
    fun scenarioA_incompleteEvaluation_blocksDefinitiveConclusionAndFinalizationInEngineViewModelAndUi(): Unit = runBlocking {
        val vm = createViewModel()
        setupTermPatientAt3Months(vm)

        // Dejar 2 hitos pendientes (Motor grueso 3m y Habla 3m) de los 10 aplicables a 3 meses
        evaluateAllApplicableMilestonesAsAchieved(
            vm = vm,
            pauta = HuancaAgeColumn.MESES_3,
            excludedIds = setOf("HUANCA_MG_3M", "HUANCA_HA_3M")
        )

        val result = vm.evaluateCurrentHuancaClinicalInterpretation()
        assertEquals(HuancaClinicalInterpretationStatus.EVALUACION_INCOMPLETA, result.status)
        assertEquals("EVALUACIÓN INCOMPLETA", result.statusBadgeText)
        assertFalse(result.isEvaluationComplete)
        assertTrue(result.isBlockedFromDefinitiveConclusion)
        assertEquals(10, result.totalApplicableCount)
        assertEquals(8, result.evaluatedCount)
        assertEquals(8, result.achievedCount)
        assertEquals(0, result.notAchievedCount)
        assertEquals(2, result.pendingCount)
        assertEquals(2, result.pendingMilestones.size)
        assertTrue(result.pendingAreas.contains(HuancaNeuroArea.MOTOR_GRUESO))
        assertTrue(result.pendingAreas.contains(HuancaNeuroArea.HABLA_LENGUAJE))
        assertFalse(result.canFinalizeEvaluation)
        assertNotNull(result.finalizationBlockedReason)
        assertTrue(result.normativeInterventions.isEmpty())
        assertFalse(result.shouldEnableGoToEdiButton)

        // El ViewModel también debe bloquear la finalización y conservar DRAFT
        val finalizeRes = vm.finalizeCurrentHuancaEvaluationSuspend()
        assertTrue("No debe finalizar una evaluación incompleta", finalizeRes is FinalizeHuancaEvaluationResult.Blocked)
        assertEquals(HuancaPersistenceStatus.DRAFT, vm.uiState.value.huancaSessionState.persistenceStatus)

        // Verificar interfaz Compose en Resultados de Vigilancia
        composeTestRule.setContent {
            HuancaTestScreen(
                state = vm.uiState.value,
                onFinalizeHuancaEvaluation = { isManual -> vm.finalizeCurrentHuancaEvaluation(isManual) }
            )
        }
        composeTestRule.onNodeWithTag("huanca_btn_open_resultados").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("huanca_resultados_interpretation_status_badge")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("EVALUACIÓN INCOMPLETA")
        composeTestRule.onNodeWithTag("huanca_resultados_pending_milestones_box")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("huanca_btn_finalizar_evaluacion_huanca")
            .performScrollTo()
            .assertIsNotEnabled()
    }

    // =========================================================================================
    // (b) AUSENCIA DE PAUTA OFICIAL
    // =========================================================================================

    @Test
    fun scenarioB_missingOrOutOfRangeOfficialPauta_blocksInterpretationAndFinalization(): Unit = runBlocking {
        // Caso B1: Sin fecha de nacimiento
        val vmMissingDob = createViewModel()
        vmMissingDob.updateFechaNacimiento("")
        val resMissing = vmMissingDob.evaluateCurrentHuancaClinicalInterpretation()
        assertEquals(HuancaClinicalInterpretationStatus.BLOQUEADA_SIN_PAUTA_OFICIAL, resMissing.status)
        assertNull(resMissing.appliedOfficialPauta)
        assertFalse(resMissing.canFinalizeEvaluation)
        assertTrue(resMissing.isBlockedFromDefinitiveConclusion)
        assertTrue(vmMissingDob.finalizeCurrentHuancaEvaluationSuspend() is FinalizeHuancaEvaluationResult.Blocked)

        // Caso B2: Edad mayor a 36 meses (fuera de alcance oficial Huanca Test)
        val vmOver36 = createViewModel()
        vmOver36.updateFechaNacimiento("01/01/2021")
        vmOver36.togglePrematurez(false)
        vmOver36.updateFechaEvaluacion("01/04/2026")
        val resOver36 = vmOver36.evaluateCurrentHuancaClinicalInterpretation()
        assertEquals(HuancaClinicalInterpretationStatus.BLOQUEADA_SIN_PAUTA_OFICIAL, resOver36.status)
        assertNull(resOver36.appliedOfficialPauta)
        assertFalse(resOver36.canFinalizeEvaluation)
        assertTrue(vmOver36.finalizeCurrentHuancaEvaluationSuspend() is FinalizeHuancaEvaluationResult.Blocked)
    }

    // =========================================================================================
    // (c) MODO CONSULTA MANUAL
    // =========================================================================================

    @Test
    fun scenarioC_manualConsultativeMode_blocksDefinitiveConclusionAndFinalization(): Unit = runBlocking {
        val vm = createViewModel()
        setupTermPatientAt3Months(vm)
        evaluateAllApplicableMilestonesAsAchieved(vm, HuancaAgeColumn.MESES_3)

        // Con modo consulta manual activo se bloquea conclusión definitiva y finalización
        val manualResult = vm.evaluateCurrentHuancaClinicalInterpretation(isManualConsultativeModeActive = true)
        assertEquals(HuancaClinicalInterpretationStatus.BLOQUEADA_MODO_CONSULTA_MANUAL, manualResult.status)
        assertTrue(manualResult.isManualConsultativeModeActive)
        assertTrue(manualResult.isBlockedFromDefinitiveConclusion)
        assertFalse(manualResult.canFinalizeEvaluation)
        assertFalse(manualResult.shouldEnableGoToEdiButton)

        val blockedFinalize = vm.finalizeCurrentHuancaEvaluationSuspend(isManualConsultativeModeActive = true)
        assertTrue(blockedFinalize is FinalizeHuancaEvaluationResult.Blocked)
        assertEquals(HuancaPersistenceStatus.DRAFT, vm.uiState.value.huancaSessionState.persistenceStatus)

        // Al desactivar modo consulta manual (Restablecer), la interpretación oficial vuelve a estar habilitada
        val officialResult = vm.evaluateCurrentHuancaClinicalInterpretation(isManualConsultativeModeActive = false)
        assertEquals(HuancaClinicalInterpretationStatus.CERO_HITOS_NO_LOGRADOS, officialResult.status)
        assertTrue(officialResult.canFinalizeEvaluation)
    }

    // =========================================================================================
    // (d) CERO HITOS NO LOGRADOS (Y EXCLUSIÓN DE HITOS FUERA DE PAUTA)
    // =========================================================================================

    @Test
    fun scenarioD_zeroNotAchieved_displaysExactNormativeTextExcludesOutOfPautaAndAvoidsEdiSemaphore(): Unit = runBlocking {
        val vm = createViewModel()
        setupTermPatientAt3Months(vm)

        // Registrar todos los 10 hitos de la pauta 3m como SI
        evaluateAllApplicableMilestonesAsAchieved(vm, HuancaAgeColumn.MESES_3)

        // Además registrar hitos FUERA de la pauta actual (6m y 9m) como NO logrados
        // (por ejemplo tras una reducción de pauta): jamás deben alterar el conteo ni el resultado de 3m
        vm.selectHuancaMilestoneSource("HUANCA_MG_6M", HuancaInformationSource.OBSERVACION_DIRECTA)
        vm.selectHuancaMilestoneRating("HUANCA_MG_6M", HuancaMilestoneRating.NO)
        vm.selectHuancaMilestoneSource("HUANCA_MG_9M", HuancaInformationSource.OBSERVACION_DIRECTA)
        vm.selectHuancaMilestoneRating("HUANCA_MG_9M", HuancaMilestoneRating.NO)

        val result = vm.evaluateCurrentHuancaClinicalInterpretation()
        assertEquals(HuancaClinicalInterpretationStatus.CERO_HITOS_NO_LOGRADOS, result.status)
        assertEquals(HuancaAgeColumn.MESES_3, result.appliedOfficialPauta)
        assertEquals(
            "Cumple los hitos evaluados correspondientes a la pauta de edad aplicada",
            result.primaryHeadline
        )
        assertEquals(10, result.totalApplicableCount)
        assertEquals(10, result.evaluatedCount)
        assertEquals(10, result.achievedCount)
        assertEquals(0, result.notAchievedCount)
        assertEquals(0, result.pendingCount)
        assertTrue(result.notAchievedMilestones.isEmpty())
        assertTrue(result.normativeInterventions.isEmpty())
        assertFalse(result.shouldEnableGoToEdiButton)
        assertTrue(result.canFinalizeEvaluation)

        // Verificar que no afirma normalidad diagnóstica ni usa semáforos EDI (verde/amarillo/rojo)
        val combinedText = "${result.statusBadgeText} ${result.primaryHeadline} ${result.descriptiveSummary}".lowercase()
        assertFalse("No debe usar semáforo EDI verde", combinedText.contains("semáforo") || combinedText.contains("verde"))
        assertFalse("No debe usar semáforo EDI amarillo", combinedText.contains("amarillo"))
        assertFalse("No debe usar semáforo EDI rojo", combinedText.contains("rojo"))
        assertFalse("No debe emitir diagnóstico de normalidad", combinedText.contains("desarrollo normal"))
    }

    // =========================================================================================
    // (e) EXACTAMENTE UN HITO NO LOGRADO
    // =========================================================================================

    @Test
    fun scenarioE_exactlyOneNotAchieved_showsAllFourAnexo10InterventionsPreservingAlMes(): Unit = runBlocking {
        val vm = createViewModel()
        setupTermPatientAt3Months(vm)
        evaluateAllApplicableMilestonesAsAchieved(
            vm = vm,
            pauta = HuancaAgeColumn.MESES_3,
            notAchievedIds = setOf("HUANCA_SO_3M")
        )

        val result = vm.evaluateCurrentHuancaClinicalInterpretation()
        assertEquals(HuancaClinicalInterpretationStatus.UN_HITO_NO_LOGRADO, result.status)
        assertEquals(10, result.totalApplicableCount)
        assertEquals(9, result.achievedCount)
        assertEquals(1, result.notAchievedCount)
        assertEquals(1, result.notAchievedMilestones.size)
        assertEquals("HUANCA_SO_3M", result.notAchievedMilestones.first().hitoId)
        assertEquals(HuancaNeuroArea.SOCIAL, result.notAchievedMilestones.first().area)
        assertFalse(result.shouldEnableGoToEdiButton)
        assertTrue(result.canFinalizeEvaluation)

        // Verificar exactamente las 4 intervenciones normativas del Anexo 10, pág. 105
        assertEquals(4, result.normativeInterventions.size)
        assertEquals(
            HuancaClinicalInterpretationEngine.ONE_UNACHIEVED_INTERVENTION_COUNSELING,
            result.normativeInterventions[0]
        )
        assertEquals(
            HuancaClinicalInterpretationEngine.ONE_UNACHIEVED_INTERVENTION_WEEKLY_SESSIONS,
            result.normativeInterventions[1]
        )
        assertEquals(
            HuancaClinicalInterpretationEngine.ONE_UNACHIEVED_INTERVENTION_REEVALUATE_MONTH,
            result.normativeInterventions[2]
        )
        assertEquals(
            HuancaClinicalInterpretationEngine.ONE_UNACHIEVED_INTERVENTION_IF_PERSISTS_EDI,
            result.normativeInterventions[3]
        )

        val joinedInterventions = result.normativeInterventions.joinToString(" ").lowercase()
        assertTrue("Debe conservar la expresión oficial «al mes»", joinedInterventions.contains("al mes"))
        assertFalse("No debe sustituir «al mes» por «30 días»", joinedInterventions.contains("30 días"))
    }

    // =========================================================================================
    // (f) DOS O MÁS HITOS NO LOGRADOS EN UNA MISMA ÁREA
    // =========================================================================================

    @Test
    fun scenarioF_twoOrMoreNotAchievedInSameArea_indicatesWeeklySessionsAndEdiAndEnablesGoToEdiButton(): Unit = runBlocking {
        val vm = createViewModel()
        setupTermPatientAt3Months(vm)
        // Dos hitos no logrados en Motor grueso (RN y 3m)
        evaluateAllApplicableMilestonesAsAchieved(
            vm = vm,
            pauta = HuancaAgeColumn.MESES_3,
            notAchievedIds = setOf("HUANCA_MG_RN", "HUANCA_MG_3M")
        )

        val result = vm.evaluateCurrentHuancaClinicalInterpretation()
        assertEquals(HuancaClinicalInterpretationStatus.DOS_O_MAS_EN_MISMA_AREA, result.status)
        assertEquals(2, result.notAchievedCount)
        assertEquals(1, result.areasWithTwoOrMoreNotAchieved.size)
        assertEquals(HuancaNeuroArea.MOTOR_GRUESO, result.areasWithTwoOrMoreNotAchieved.first().area)
        assertEquals(2, result.areasWithTwoOrMoreNotAchieved.first().notAchievedCount)
        assertEquals(2, result.normativeInterventions.size)
        assertTrue(result.normativeInterventions[0].contains("Sesiones semanales de atención temprana"))
        assertTrue(result.normativeInterventions[1].contains("Prueba EDI"))
        assertTrue(result.shouldEnableGoToEdiButton)
        assertTrue(result.canFinalizeEvaluation)

        // Verificar en UI que se muestre el botón «Ir a Prueba EDI» habilitado
        var ediNavigated = false
        composeTestRule.setContent {
            HuancaTestScreen(
                state = vm.uiState.value,
                onNavigateToEdi = { ediNavigated = true }
            )
        }
        composeTestRule.onNodeWithTag("huanca_btn_open_resultados").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("huanca_btn_ir_a_prueba_edi")
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()
            .performClick()
        assertTrue("El botón «Ir a Prueba EDI» debe disparar navegación hacia Prueba EDI", ediNavigated)
    }

    // =========================================================================================
    // (g) DOS O MÁS HITOS NO LOGRADOS DISTRIBUIDOS ENTRE DIFERENTES ÁREAS
    // =========================================================================================

    @Test
    fun scenarioG_twoOrMoreDistributedAcrossDifferentAreas_requiresDocumentedProfessionalDecisionWithoutMinsaAttribution(): Unit = runBlocking {
        val vm = createViewModel()
        setupTermPatientAt3Months(vm)
        // 1 hito no logrado en Motor grueso + 1 hito no logrado en Lenguaje (ningún área tiene >= 2)
        evaluateAllApplicableMilestonesAsAchieved(
            vm = vm,
            pauta = HuancaAgeColumn.MESES_3,
            notAchievedIds = setOf("HUANCA_MG_3M", "HUANCA_HA_3M")
        )

        val beforeDecision = vm.evaluateCurrentHuancaClinicalInterpretation()
        assertEquals(HuancaClinicalInterpretationStatus.DOS_O_MAS_MULTIAREA_PENDIENTE_VALIDACION, beforeDecision.status)
        assertEquals(
            "CRITERIO NORMATIVO PENDIENTE DE VALIDACIÓN CLÍNICA",
            beforeDecision.statusBadgeText
        )
        assertEquals(
            "CRITERIO NORMATIVO PENDIENTE DE VALIDACIÓN CLÍNICA",
            beforeDecision.primaryHeadline
        )
        assertEquals(2, beforeDecision.notAchievedCount)
        assertTrue(beforeDecision.areasWithTwoOrMoreNotAchieved.isEmpty())
        assertTrue(
            "No debe atribuir intervenciones automáticas oficiales del MINSA en distribución multiárea pendiente",
            beforeDecision.normativeInterventions.isEmpty()
        )
        assertTrue(beforeDecision.requiresProfessionalDecisionBeforeFinalization)
        assertFalse(beforeDecision.isProfessionalDecisionDocumented)
        assertFalse("Debe bloquear finalización sin decisión clínica documentada", beforeDecision.canFinalizeEvaluation)
        assertTrue("Debe permitir acceso seguro a Prueba EDI si el profesional decide aplicarla", beforeDecision.shouldEnableGoToEdiButton)

        // Intentar finalizar sin documentar decisión profesional debe bloquearse
        val blocked = vm.finalizeCurrentHuancaEvaluationSuspend()
        assertTrue(blocked is FinalizeHuancaEvaluationResult.Blocked)

        // Registrar solo resumen sin fundamento tampoco basta
        vm.updateHuancaProfessionalClinicalDecision("Iniciar sesiones y vigilar", "")
        assertFalse(vm.evaluateCurrentHuancaClinicalInterpretation().canFinalizeEvaluation)

        // Documentar decisión explícita y fundamento clínico
        vm.updateHuancaProfessionalClinicalDecision(
            decisionSummary = "Aplicar tamizaje complementario con Prueba EDI y seguimiento CRED en 4 semanas",
            clinicalRationale = "Compromiso simultáneo en dos dominios distintos (motor grueso y habla) que amerita valoración integral por criterio profesional."
        )
        val afterDecision = vm.evaluateCurrentHuancaClinicalInterpretation()
        assertTrue(afterDecision.isProfessionalDecisionDocumented)
        assertTrue(afterDecision.canFinalizeEvaluation)
        assertTrue(
            HuancaClinicalInterpretationEngine.PROFESSIONAL_DECISION_NON_OFFICIAL_DISCLAIMER
                .contains("No constituye un dictamen automático oficial del MINSA")
        )

        // Verificar que la finalización ahora persiste exitosamente y conserva la decisión documentada
        val finalized = vm.finalizeCurrentHuancaEvaluationSuspend()
        assertTrue(finalized is FinalizeHuancaEvaluationResult.Success)
        val persisted = repository.loadHuancaEvaluationByUuid(vm.uiState.value.huancaSessionState.huancaEvaluationUuid)
        assertTrue(persisted is LoadHuancaEvaluationResult.Success)
        val restoredSession = (persisted as LoadHuancaEvaluationResult.Success).record.restoredSessionState
        assertTrue(restoredSession.professionalClinicalDecision.isDocumented)
        assertEquals(
            "Aplicar tamizaje complementario con Prueba EDI y seguimiento CRED en 4 semanas",
            restoredSession.professionalClinicalDecision.decisionSummary
        )
        assertEquals(
            HuancaClinicalInterpretationStatus.DOS_O_MAS_MULTIAREA_PENDIENTE_VALIDACION,
            restoredSession.finalizedClinicalInterpretation?.parsedStatus
        )
    }

    // =========================================================================================
    // (h) REPORTE DEL CUIDADOR NO CONFIABLE
    // =========================================================================================

    @Test
    fun scenarioH_unreliableCaregiverReport_countsAsNotAchievedWithTraceabilityAndFeedsInterpretation(): Unit = runBlocking {
        val vm = createViewModel()
        setupTermPatientAt3Months(vm)
        evaluateAllApplicableMilestonesAsAchieved(
            vm = vm,
            pauta = HuancaAgeColumn.MESES_3,
            excludedIds = setOf("HUANCA_CO_3M")
        )

        // Marcar HUANCA_CO_3M con Reporte del cuidador -> No confiable
        vm.selectHuancaMilestoneSource("HUANCA_CO_3M", HuancaInformationSource.REPORTE_CUIDADOR)
        vm.selectHuancaCaregiverReliability("HUANCA_CO_3M", HuancaCaregiverReportReliability.NO_CONFIABLE)

        val record = vm.uiState.value.huancaSessionState.recordForMilestone("HUANCA_CO_3M")
        assertEquals(HuancaMilestoneRating.NO, record.rating)
        assertEquals(
            HuancaNoAchievementOrigin.REPORTE_CUIDADOR_NO_CONFIABLE_ASIGNADO_NO_LOGRADO,
            record.noAchievementOrigin
        )

        val result = vm.evaluateCurrentHuancaClinicalInterpretation()
        assertEquals(HuancaClinicalInterpretationStatus.UN_HITO_NO_LOGRADO, result.status)
        assertEquals(1, result.notAchievedCount)
        assertEquals(1, result.notAchievedByUnreliableCaregiverCount)
        assertEquals(0, result.notAchievedByDirectObservationCount)
        assertEquals(0, result.notAchievedByReliableCaregiverCount)
        assertTrue(result.notAchievedMilestones.first().isFromUnreliableCaregiverReport)
        assertTrue(result.descriptiveSummary.contains("no confiable"))

        // Si un segundo hito de la misma área (HUANCA_CO_RN) también es no logrado por observación directa -> 2 en misma área
        vm.selectHuancaMilestoneSource("HUANCA_CO_RN", HuancaInformationSource.OBSERVACION_DIRECTA)
        vm.selectHuancaMilestoneRating("HUANCA_CO_RN", HuancaMilestoneRating.NO)
        val resultTwoSameArea = vm.evaluateCurrentHuancaClinicalInterpretation()
        assertEquals(HuancaClinicalInterpretationStatus.DOS_O_MAS_EN_MISMA_AREA, resultTwoSameArea.status)
        assertEquals(2, resultTwoSameArea.notAchievedCount)
        assertEquals(1, resultTwoSameArea.notAchievedByUnreliableCaregiverCount)
        assertEquals(1, resultTwoSameArea.notAchievedByDirectObservationCount)
        assertEquals(HuancaNeuroArea.COGNITIVA, resultTwoSameArea.areasWithTwoOrMoreNotAchieved.first().area)
    }

    // =========================================================================================
    // (i) ALERTAS DE PREOCUPACIÓN Y REGRESIÓN DEL DESARROLLO
    // =========================================================================================

    @Test
    fun scenarioI_caregiverConcernAndRegressionAlerts_areDisplayedIndependentlyWithoutAlteringMilestoneCounts(): Unit = runBlocking {
        val vm = createViewModel()
        setupTermPatientAt3Months(vm)
        evaluateAllApplicableMilestonesAsAchieved(vm, HuancaAgeColumn.MESES_3)

        // Responder SI en las 3 preguntas iniciales del cuidador
        vm.updateHuancaInitialQuestionPreocupacion(HuancaBinaryAnswer.SI)
        vm.updateHuancaInitialQuestionProblemas(HuancaBinaryAnswer.SI)
        vm.updateHuancaInitialQuestionPerdidaHabilidades(HuancaBinaryAnswer.SI)
        vm.updateHuancaInitialQuestionsObservation("La madre refiere que dejó de sonreír y fijar la mirada hace 2 semanas.")

        val result = vm.evaluateCurrentHuancaClinicalInterpretation()

        // El conteo de hitos permanece intacto en 10/10 logrados y 0 no logrados
        assertEquals(HuancaClinicalInterpretationStatus.CERO_HITOS_NO_LOGRADOS, result.status)
        assertEquals(10, result.achievedCount)
        assertEquals(0, result.notAchievedCount)

        // Las alertas se muestran de forma independiente y priorizando la regresión (pregunta 3)
        val alerts = result.caregiverAlertSummary
        assertTrue(alerts.hasAnyAlert)
        assertTrue(alerts.hasRegressionAlert)
        assertTrue(alerts.hasDevelopmentConcernAlert)
        assertTrue(alerts.hasBehaviorLearningAlert)
        assertEquals(3, alerts.alerts.size)
        assertTrue("La alerta de regresión (Q3) debe tener prioridad", alerts.alerts.first().isHighPriorityRegression)
        assertEquals(3, alerts.alerts.first().questionNumber)
        assertTrue(alerts.clinicalIndependenceDisclaimer.contains("independientes del conteo de hitos"))
        assertTrue(alerts.clinicalIndependenceDisclaimer.contains("no constituyen un diagnóstico automático"))

        // Comprobar renderizado independiente en Compose UI
        composeTestRule.setContent {
            HuancaTestScreen(state = vm.uiState.value)
        }
        composeTestRule.onNodeWithTag("huanca_btn_open_resultados").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("huanca_resultados_caregiver_alerts_card")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("huanca_caregiver_alert_q3")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("huanca_caregiver_alert_q1")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("huanca_caregiver_alert_q2")
            .performScrollTo()
            .assertIsDisplayed()
    }

    // =========================================================================================
    // (j) FINALIZACIÓN CLÍNICA Y RECUPERACIÓN TRAS REINICIAR (INCLUYENDO FALLO DE PERSISTENCIA)
    // =========================================================================================

    @Test
    fun scenarioJ_finalizationPersistsInRoomV3SurvivesRestartAndNeverConfirmsOnPersistenceFailure(): Unit = runBlocking {
        // 1. Base de datos real en archivo para simular reinicio completo del proceso
        val dbFile = File(context.cacheDir, "huanca_03c_restart_${System.currentTimeMillis()}.db")
        tempFiles.add(dbFile)
        val db1 = Room.databaseBuilder(context, CredEdiDatabase::class.java, dbFile.absolutePath)
            .addCallback(CredEdiDatabase.identityLinksIntegrityCallback)
            .allowMainThreadQueries()
            .build()
        val repo1 = CredEdiPersistenceRepository(
            evaluationDao = db1.evaluationDao(),
            cipherProvider = cipherProvider,
            huancaEvaluationDao = db1.huancaEvaluationDao(),
            patientIdentityLinkDao = db1.patientIdentityLinkDao()
        )
        val vm1 = createViewModel(repo = repo1)
        val subjectUuid = setupTermPatientAt3Months(vm1, fullName = "Mateo Salazar Ríos", dni = "76543210")
        evaluateAllApplicableMilestonesAsAchieved(
            vm = vm1,
            pauta = HuancaAgeColumn.MESES_3,
            notAchievedIds = setOf("HUANCA_MF_3M")
        )
        vm1.updateHuancaGeneralObservation("Consejería entregada a la madre y cita al mes.")

        val huancaUuid = vm1.uiState.value.huancaSessionState.huancaEvaluationUuid
        val finRes = vm1.finalizeCurrentHuancaEvaluationSuspend()
        assertTrue("Finalización en Room v3 debe tener éxito", finRes is FinalizeHuancaEvaluationResult.Success)
        val success = finRes as FinalizeHuancaEvaluationResult.Success
        assertEquals(HuancaClinicalInterpretationStatus.UN_HITO_NO_LOGRADO, success.interpretationStatus)
        assertEquals(subjectUuid, success.patientSubjectUuid)
        assertEquals(HuancaPersistenceStatus.COMPLETED_READ_ONLY, vm1.uiState.value.huancaSessionState.persistenceStatus)
        assertTrue(vm1.uiState.value.huancaSessionState.isReadOnlyConsultationMode)
        assertNotNull(vm1.uiState.value.huancaSessionState.finalizedAtEpochMillis)
        assertNotNull(vm1.uiState.value.huancaSessionState.finalizedClinicalInterpretation)
        db1.close()

        // 2. Reabrir DB y ViewModel nuevo tras reinicio completo
        val db2 = Room.databaseBuilder(context, CredEdiDatabase::class.java, dbFile.absolutePath)
            .addCallback(CredEdiDatabase.identityLinksIntegrityCallback)
            .allowMainThreadQueries()
            .build()
        try {
            val repo2 = CredEdiPersistenceRepository(
                evaluationDao = db2.evaluationDao(),
                cipherProvider = cipherProvider,
                huancaEvaluationDao = db2.huancaEvaluationDao(),
                patientIdentityLinkDao = db2.patientIdentityLinkDao()
            )
            val loaded = repo2.loadHuancaEvaluationByUuid(huancaUuid)
            assertTrue("El registro finalizado debe recuperarse íntegro tras reinicio", loaded is LoadHuancaEvaluationResult.Success)
            val rec = (loaded as LoadHuancaEvaluationResult.Success).record
            assertEquals(HuancaPersistenceStatus.COMPLETED_READ_ONLY, rec.restoredSessionState.persistenceStatus)
            assertTrue(rec.restoredSessionState.isReadOnlyConsultationMode)
            assertEquals(
                HuancaClinicalInterpretationStatus.UN_HITO_NO_LOGRADO,
                rec.restoredSessionState.finalizedClinicalInterpretation?.parsedStatus
            )
            assertEquals(1, rec.restoredSessionState.finalizedClinicalInterpretation?.notAchievedCount)
            assertEquals(4, rec.restoredSessionState.finalizedClinicalInterpretation?.normativeInterventions?.size)
            assertEquals("Consejería entregada a la madre y cita al mes.", rec.restoredSessionState.generalClinicalObservation)
        } finally {
            db2.close()
        }

        // 3. Simular fallo criptográfico/persistencia durante la finalización: jamás confirmar si Room falla
        var shouldFailEncrypt = false
        val failingCipher = object : CredEdiCipherProvider {
            override fun encrypt(plaintext: ByteArray, associatedData: ByteArray?): String {
                if (shouldFailEncrypt) {
                    throw IllegalStateException("Simulated disk/crypto failure during finalization")
                }
                return cipherProvider.encrypt(plaintext, associatedData)
            }

            override fun decrypt(ciphertextPayload: String, associatedData: ByteArray?): ByteArray =
                cipherProvider.decrypt(ciphertextPayload, associatedData)

            override fun computePatientIdentityHmac(canonicalPatientIdentity: String): String =
                cipherProvider.computePatientIdentityHmac(canonicalPatientIdentity)
        }
        val failingRepo = CredEdiPersistenceRepository(
            evaluationDao = database.evaluationDao(),
            cipherProvider = failingCipher,
            huancaEvaluationDao = database.huancaEvaluationDao(),
            patientIdentityLinkDao = database.patientIdentityLinkDao()
        )
        val vmFail = createViewModel(repo = failingRepo)
        setupTermPatientAt3Months(vmFail, fullName = "Paciente Fallo Persistencia", dni = "79998888")
        evaluateAllApplicableMilestonesAsAchieved(vmFail, HuancaAgeColumn.MESES_3)
        shouldFailEncrypt = true

        val failRes = vmFail.finalizeCurrentHuancaEvaluationSuspend()
        assertTrue("Debe reportar Failure cuando falla la escritura en Room", failRes is FinalizeHuancaEvaluationResult.Failure)
        assertEquals(
            "Nunca debe pasar a COMPLETED_READ_ONLY si Room no confirmó persistencia",
            HuancaPersistenceStatus.DRAFT,
            vmFail.uiState.value.huancaSessionState.persistenceStatus
        )
        assertFalse(vmFail.uiState.value.huancaSessionState.isReadOnlyConsultationMode)
        assertEquals(AutosaveUiIndicatorState.ERROR, vmFail.uiState.value.huancaSessionState.persistenceIndicatorState)
    }

    // =========================================================================================
    // (k) INMUTABILIDAD DE EVALUACIONES FINALIZADAS
    // =========================================================================================

    @Test
    fun scenarioK_finalizedEvaluation_isStrictlyImmutableInViewModelRepositoryAndDao(): Unit = runBlocking {
        val vm = createViewModel()
        setupTermPatientAt3Months(vm)
        evaluateAllApplicableMilestonesAsAchieved(vm, HuancaAgeColumn.MESES_3)
        vm.updateHuancaGeneralObservation("Observación original sellada")

        val finRes = vm.finalizeCurrentHuancaEvaluationSuspend()
        assertTrue(finRes is FinalizeHuancaEvaluationResult.Success)
        val finalizedUuid = vm.uiState.value.huancaSessionState.huancaEvaluationUuid
        val beforeRecord = vm.uiState.value.huancaSessionState.recordForMilestone("HUANCA_MG_3M")
        assertEquals(HuancaMilestoneRating.SI, beforeRecord.rating)

        // 1. ViewModel rechaza toda mutación posterior (hitos, preguntas, observación, decisión profesional)
        vm.selectHuancaMilestoneRating("HUANCA_MG_3M", HuancaMilestoneRating.NO)
        vm.selectHuancaMilestoneSource("HUANCA_MG_3M", HuancaInformationSource.REPORTE_CUIDADOR)
        vm.updateHuancaInitialQuestionPerdidaHabilidades(HuancaBinaryAnswer.SI)
        vm.updateHuancaGeneralObservation("Intento de alteración posterior")
        vm.updateHuancaProfessionalClinicalDecision("Decisión alterada", "Fundamento alterado")

        val afterSession = vm.uiState.value.huancaSessionState
        assertEquals(HuancaMilestoneRating.SI, afterSession.recordForMilestone("HUANCA_MG_3M").rating)
        assertEquals(HuancaInformationSource.OBSERVACION_DIRECTA, afterSession.recordForMilestone("HUANCA_MG_3M").source)
        assertEquals(HuancaBinaryAnswer.SIN_RESPONDER, afterSession.initialCaregiverQuestions.perdidaHabilidadesPrevias)
        assertEquals("Observación original sellada", afterSession.generalClinicalObservation)
        assertFalse(afterSession.professionalClinicalDecision.hasAnyContent)

        // 2. Repository rechaza sobrescritura tanto como DRAFT como COMPLETED_READ_ONLY
        val tamperedState = vm.uiState.value.copy(
            huancaSessionState = afterSession.copy(
                generalClinicalObservation = "Alteración directa por repositorio"
            )
        )
        val draftOverwrite = repository.saveHuancaEvaluation(
            state = tamperedState,
            requestedStatus = HuancaPersistenceStatus.DRAFT,
            markAsActiveDraft = true,
            explicitRevision = 999L
        )
        assertTrue("Repository debe rechazar degradar COMPLETED_READ_ONLY a DRAFT", draftOverwrite is SaveHuancaEvaluationResult.Failure)

        val completedOverwrite = repository.saveHuancaEvaluation(
            state = tamperedState,
            requestedStatus = HuancaPersistenceStatus.COMPLETED_READ_ONLY,
            markAsActiveDraft = false,
            explicitRevision = 1000L
        )
        assertTrue("Repository debe rechazar sobrescribir un COMPLETED_READ_ONLY existente", completedOverwrite is SaveHuancaEvaluationResult.Failure)

        // 3. DAO también protege directamente la entidad finalizada contra cualquier sobrescritura
        val rawEntity = database.huancaEvaluationDao().getByUuid(finalizedUuid)!!
        val daoUpsertAttempt = database.huancaEvaluationDao().upsertAtomicallyWithRevisionGuard(
            entity = rawEntity.copy(
                monotonicRevision = rawEntity.monotonicRevision + 10L,
                notAchievedMilestonesCount = 5
            )
        )
        assertFalse("DAO debe bloquear sobrescritura de entidad COMPLETED_READ_ONLY", daoUpsertAttempt)
        assertEquals(0, database.huancaEvaluationDao().getByUuid(finalizedUuid)!!.notAchievedMilestonesCount)
    }

    // =========================================================================================
    // (l) ASOCIACIÓN CORRECTA CON patientSubjectUuid
    // =========================================================================================

    @Test
    fun scenarioL_finalizedHuancaEvaluation_preservesStablePatientSubjectUuidAndMultiPatientIsolation(): Unit = runBlocking {
        val vm = createViewModel()

        // Paciente A SIN DNI con patientSubjectUuid estable
        val createdA = vm.createNewPatientEvaluationWithIdentificationSuspend(
            fullName = "Camila Quispe Sin DNI",
            dni = "",
            allowPendingIdentification = true
        )
        assertTrue(createdA is NewEvaluationCreationResult.Success)
        val subjectA = vm.uiState.value.patientIdentification.patientSubjectUuid!!
        vm.updateFechaNacimiento("01/01/2026")
        vm.togglePrematurez(false)
        vm.updateFechaEvaluacion("01/04/2026")
        evaluateAllApplicableMilestonesAsAchieved(vm, HuancaAgeColumn.MESES_3)
        val huancaA = vm.uiState.value.huancaSessionState.huancaEvaluationUuid
        val finA = vm.finalizeCurrentHuancaEvaluationSuspend()
        assertTrue(finA is FinalizeHuancaEvaluationResult.Success)
        assertEquals(subjectA, (finA as FinalizeHuancaEvaluationResult.Success).patientSubjectUuid)

        // Verificar que la entidad Room v3 y los vínculos de identidad preservan subjectA
        val loadedA = repository.loadHuancaEvaluationByUuid(huancaA) as LoadHuancaEvaluationResult.Success
        assertEquals(subjectA, loadedA.record.restoredSessionState.capturedContext?.patientSubjectUuid)
        val subjectAHmac = cipherProvider.computePatientIdentityHmac("SUBJECT:$subjectA")
        val linksForA = database.patientIdentityLinkDao().listActiveLinksForSubject(subjectAHmac)
        assertTrue("Debe existir vínculo activo para patientSubjectUuid A", linksForA.isNotEmpty())

        // Paciente B distinto con mismo nombre (homónimo) SIN DNI -> distinto patientSubjectUuid, historial aislado
        val createdB = vm.createNewPatientEvaluationWithIdentificationSuspend(
            fullName = "Camila Quispe Sin DNI",
            dni = "",
            allowPendingIdentification = true,
            forceDiscardHuancaIfNeeded = true
        )
        assertTrue(createdB is NewEvaluationCreationResult.Success)
        val subjectB = vm.uiState.value.patientIdentification.patientSubjectUuid!!
        assertNotEquals("Pacientes distintos deben tener patientSubjectUuid diferentes", subjectA, subjectB)
        vm.refreshHuancaEvaluationHistorySuspend()
        assertTrue(
            "El historial de Paciente B jamás debe mezclar evaluaciones finalizadas de Paciente A",
            vm.uiState.value.huancaSessionState.savedPatientHuancaHistory.none { it.huancaEvaluationUuid == huancaA }
        )
    }

    // =========================================================================================
    // (m) CONSULTA HISTÓRICA CON LA EDAD Y PAUTA ORIGINALES
    // =========================================================================================

    @Test
    fun scenarioM_openingFinalizedHistoricalControl_displaysOriginalAgePautaCountsAndInterpretationDespiteNewerActiveAge(): Unit = runBlocking {
        val vm = createViewModel()
        setupTermPatientAt3Months(vm, fullName = "Diego Huanca Histórico", dni = "73456789")

        // Finalizar control a los 3 meses con 1 hito no logrado (10 hitos aplicables)
        evaluateAllApplicableMilestonesAsAchieved(
            vm = vm,
            pauta = HuancaAgeColumn.MESES_3,
            notAchievedIds = setOf("HUANCA_MG_3M")
        )
        val huanca3mUuid = vm.uiState.value.huancaSessionState.huancaEvaluationUuid
        assertTrue(vm.finalizeCurrentHuancaEvaluationSuspend() is FinalizeHuancaEvaluationResult.Success)

        // Ahora el paciente acude 6 meses después (edad actual = 9 meses -> pauta 9m con 20 hitos aplicables)
        vm.updateFechaEvaluacion("01/10/2026")
        assertEquals(HuancaAgeColumn.MESES_9, HuancaOfficialCatalog.selectPautaForState(vm.uiState.value).pautaOficial)

        // Abrir el control histórico finalizado de 3 meses en modo de solo lectura
        val restored = vm.restoreHuancaEvaluationFromHistorySuspend(huanca3mUuid)
        assertTrue("Debe abrir el control histórico finalizado", restored)
        assertTrue(vm.uiState.value.huancaSessionState.isReadOnlyConsultationMode)

        // La interpretación clínica del control histórico debe usar EXCLUSIVAMENTE la edad y pauta originales (3m, 10 hitos)
        val historicalInterpretation = vm.evaluateCurrentHuancaClinicalInterpretation()
        assertTrue(historicalInterpretation.isHistoricalReadOnlySnapshot)
        assertEquals(HuancaAgeColumn.MESES_3, historicalInterpretation.appliedOfficialPauta)
        assertEquals(10, historicalInterpretation.totalApplicableCount)
        assertEquals(9, historicalInterpretation.achievedCount)
        assertEquals(1, historicalInterpretation.notAchievedCount)
        assertEquals(HuancaClinicalInterpretationStatus.UN_HITO_NO_LOGRADO, historicalInterpretation.status)
        assertFalse("Un control histórico ya finalizado no puede re-finalizarse", historicalInterpretation.canFinalizeEvaluation)

        // Comprobar en UI que muestra la pauta original (3 meses) y el dictamen original (1 hito no logrado)
        composeTestRule.setContent {
            HuancaTestScreen(state = vm.uiState.value)
        }
        composeTestRule.onNodeWithTag("huanca_btn_open_resultados").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("huanca_resultados_dictamen_title")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("3 meses", substring = true)
        composeTestRule.onNodeWithTag("huanca_finalized_immutable_badge")
            .performScrollTo()
            .assertIsDisplayed()
    }

    // =========================================================================================
    // (n) NAVEGACIÓN SEGURA HACIA PRUEBA EDI
    // =========================================================================================

    @Test
    fun scenarioN_navigateFromHuancaToEdi_preservesSubjectUuidPatientDataAndActiveEdiSessionUntouched(): Unit = runBlocking {
        val vm = createViewModel()
        val subjectUuid = setupTermPatientAt3Months(vm, fullName = "Elena Rojas Paredes", dni = "75678901")

        // Registrar una respuesta real previa en Prueba EDI y capturar su estado exacto
        val ediGroup = vm.uiState.value.ediActiveGroupSpec
        val firstEdiItem = ediGroup.areaItems.values.flatten().first()
        vm.recordEdiCurrentItemResponse(firstEdiItem.uniqueId, EdiItemResponse.YES)

        val ediEvalUuidBefore = vm.uiState.value.evaluationUuid
        val ediResponsesBefore = vm.uiState.value.ediEngineState.activeSession.currentGroupResponses
        val ediSemaphoreBefore = vm.uiState.value.ediGlobalEvaluation
        val ediCountInRoomBefore = database.evaluationDao().countAll()

        // Completar Huanca Test con 2 hitos no logrados en la misma área (habilita «Ir a Prueba EDI»)
        vm.selectTab(AppTab.HUANCA_TEST)
        evaluateAllApplicableMilestonesAsAchieved(
            vm = vm,
            pauta = HuancaAgeColumn.MESES_3,
            notAchievedIds = setOf("HUANCA_HA_RN", "HUANCA_HA_3M")
        )
        val interp = vm.evaluateCurrentHuancaClinicalInterpretation()
        assertEquals(HuancaClinicalInterpretationStatus.DOS_O_MAS_EN_MISMA_AREA, interp.status)
        assertTrue(interp.shouldEnableGoToEdiButton)

        // Ejecutar navegación segura hacia Prueba EDI
        vm.navigateFromHuancaToEdi()

        val afterState = vm.uiState.value
        assertEquals(AppTab.EDI, afterState.currentTab)
        assertEquals(subjectUuid, afterState.patientIdentification.patientSubjectUuid)
        assertEquals("Elena Rojas Paredes", afterState.patientIdentification.patientIdentifierOrAlias)
        assertEquals("75678901", afterState.patientIdentification.clinicalRecordCode)
        assertEquals(ediEvalUuidBefore, afterState.evaluationUuid)
        assertEquals(ediResponsesBefore, afterState.ediEngineState.activeSession.currentGroupResponses)
        assertEquals(ediSemaphoreBefore, afterState.ediGlobalEvaluation)
        assertEquals(
            "Navegar a Prueba EDI no debe guardar registros EDI ficticios ni modificar Room",
            ediCountInRoomBefore,
            database.evaluationDao().countAll()
        )
    }

    // =========================================================================================
    // (o) AUSENCIA DE INTERFERENCIAS CON CALCULADORA, CURVAS OMS, DIAGNÓSTICO NUTRICIONAL Y EDI
    // =========================================================================================

    @Test
    fun scenarioO_huancaInterpretationAndFinalization_zeroInterferenceWithCalculatorWhoCurvesNutritionalDiagnosisAndEdi(): Unit = runBlocking {
        val vm = createViewModel()
        setupTermPatientAt3Months(vm, fullName = "Sebastián Paredes Cruz", dni = "72345678")

        // Configurar antropometría completa (Calculadora + Curvas OMS + Diagnóstico Nutricional)
        vm.selectSexo(SexoBiologico.NINO)
        vm.updatePesoInput("6.4")
        vm.updateLongitudInput("61.5")
        vm.updatePerimetroCefalicoInput("40.5")

        val ageCronBefore = vm.uiState.value.edadCronologicaAMD
        val ageEffBefore = vm.uiState.value.edadEfectivaAMD
        val zPeBefore = vm.uiState.value.zScorePE
        val zTeBefore = vm.uiState.value.zScoreTE
        val zPtBefore = vm.uiState.value.zScorePT
        val zPcBefore = vm.uiState.value.zScorePC
        val globalDiagnosisBefore = vm.uiState.value.globalDiagnosis
        val ediEngineBefore = vm.uiState.value.ediEngineState
        val ediSemaphoreBefore = vm.uiState.value.ediGlobalEvaluation

        assertTrue("Debe existir Z-score P/E OMS válido", zPeBefore.isFinite())
        assertTrue("Debe existir Z-score T/E OMS válido", zTeBefore.isFinite())
        assertTrue("Debe existir Z-score P/T OMS válido", zPtBefore.isFinite())
        assertTrue("Debe existir Z-score PC/E OMS válido", zPcBefore.isFinite())
        assertEquals(34, HuancaOfficialCatalog.allMilestones.size)

        // Evaluar todos los hitos Huanca, interpretar y finalizar en Room v3
        evaluateAllApplicableMilestonesAsAchieved(
            vm = vm,
            pauta = HuancaAgeColumn.MESES_3,
            notAchievedIds = setOf("HUANCA_SO_3M")
        )
        val interp = vm.evaluateCurrentHuancaClinicalInterpretation()
        assertEquals(HuancaClinicalInterpretationStatus.UN_HITO_NO_LOGRADO, interp.status)
        val finRes = vm.finalizeCurrentHuancaEvaluationSuspend()
        assertTrue(finRes is FinalizeHuancaEvaluationResult.Success)

        // Confirmar que Calculadora, Curvas OMS, Diagnóstico Nutricional y Prueba EDI permanecen 100% intactos
        assertEquals(ageCronBefore, vm.uiState.value.edadCronologicaAMD)
        assertEquals(ageEffBefore, vm.uiState.value.edadEfectivaAMD)
        assertEquals(zPeBefore, vm.uiState.value.zScorePE, 1e-6)
        assertEquals(zTeBefore, vm.uiState.value.zScoreTE, 1e-6)
        assertEquals(zPtBefore, vm.uiState.value.zScorePT, 1e-6)
        assertEquals(zPcBefore, vm.uiState.value.zScorePC, 1e-6)
        assertEquals(globalDiagnosisBefore, vm.uiState.value.globalDiagnosis)
        assertEquals(ediEngineBefore, vm.uiState.value.ediEngineState)
        assertEquals(ediSemaphoreBefore, vm.uiState.value.ediGlobalEvaluation)
        assertEquals(34, HuancaOfficialCatalog.allMilestones.size)
    }
}
