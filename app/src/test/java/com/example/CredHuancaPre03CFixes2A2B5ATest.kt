package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.model.CredEdiUiState
import com.example.model.EdiBirthMaturityCondition
import com.example.model.HuancaAgeColumn
import com.example.model.HuancaCapturedClinicalContext
import com.example.model.HuancaEvaluationSessionState
import com.example.model.HuancaInformationSource
import com.example.model.HuancaMilestoneRating
import com.example.model.HuancaOfficialCatalog
import com.example.model.HuancaPersistenceStatus
import com.example.model.PatientIdentificationData
import com.example.persistence.BackupRestoreOutcome
import com.example.persistence.CredEdiCipherProvider
import com.example.persistence.CredEdiDatabase
import com.example.persistence.CredEdiDatabaseMigrationAndBackupManager
import com.example.persistence.CredEdiPersistenceRepository
import com.example.persistence.JvmAesGcmCipherProvider
import com.example.persistence.LoadHuancaEvaluationResult
import com.example.persistence.SaveEvaluationResult
import com.example.persistence.SaveHuancaEvaluationResult
import com.example.ui.screens.HuancaNeuroArea
import com.example.ui.screens.HuancaTestScreen
import com.example.viewmodel.CredEdiViewModel
import java.io.File
import java.io.RandomAccessFile
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Pruebas unitarias y de interfaz (Robolectric + Compose UI) para verificar las correcciones
 * previas a HUANCA-03C autorizadas en el lote parcial:
 * - Hallazgo 2A: Visualización histórica inmutable (con snapshot histórico, copia histórica del
 *   catálogo y advertencia explícita cuando faltan datos históricos indispensables).
 * - Hallazgo 2B: Conservación y separación de observaciones dentro y fuera de la pauta actual
 *   cuando disminuye la pauta, sin alterar los conteos activos.
 * - Hallazgo 5A: Protección de respaldos Room (rechazo de restauración `v1` sobre base `v2` sana
 *   y bloqueo de restauración automática `v1` sobre base `v2` dañada con datos posteriores).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CredHuancaPre03CFixes2A2B5ATest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var database: CredEdiDatabase
    private lateinit var cipherProvider: CredEdiCipherProvider
    private lateinit var repository: CredEdiPersistenceRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        cipherProvider = JvmAesGcmCipherProvider()
        database = Room.inMemoryDatabaseBuilder(context, CredEdiDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = CredEdiPersistenceRepository(
            evaluationDao = database.evaluationDao(),
            cipherProvider = cipherProvider,
            huancaEvaluationDao = database.huancaEvaluationDao()
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    // =========================================================================================
    // 1. HALLAZGO 2A — Consulta histórica de evaluación de 3 meses cuando el paciente activo
    //    tiene 6 meses (y uso de copia histórica del catálogo en capturedContext)
    // =========================================================================================

    @Test
    fun hallazgo2A_historical3MonthEvaluationOpenedWhileActivePatientIs6Months_displaysStrictlyHistoricalSnapshotAndHistoricalCatalog(): Unit = runBlocking {
        val vm = CredEdiViewModel(
            persistenceRepository = repository,
            autoRestoreOnInit = false,
            autosaveDebounceMs = 0L,
            ioDispatcher = Dispatchers.Unconfined
        )

        // Configurar paciente en su control de 3 meses (Nac.: 01/01/2026, Eval.: 01/04/2026)
        vm.updatePatientFullName("Lucía Quispe Histórica 3M")
        vm.updatePatientDni("71234567")
        vm.updateFechaNacimiento("01/01/2026")
        vm.togglePrematurez(false)
        vm.updateFechaEvaluacion("01/04/2026")

        // Personalizar una copia histórica del catálogo en el snapshot para comprobar que se usa
        // en lugar del catálogo vigente al abrir la evaluación en modo histórico de solo lectura.
        val customHistoricalCatalog = HuancaOfficialCatalog.allMilestones.map { milestone ->
            if (milestone.idInterno == "HUANCA_MG_3M") {
                milestone.copy(
                    nombreCorto = "Control cefálico histórico (Catálogo Snapshot v1)"
                )
            } else {
                milestone
            }
        }

        vm.selectHuancaMilestoneSource("HUANCA_MG_RN", HuancaInformationSource.OBSERVACION_DIRECTA)
        vm.selectHuancaMilestoneRating("HUANCA_MG_RN", HuancaMilestoneRating.SI)
        vm.selectHuancaMilestoneSource("HUANCA_MG_3M", HuancaInformationSource.OBSERVACION_DIRECTA)
        vm.selectHuancaMilestoneRating("HUANCA_MG_3M", HuancaMilestoneRating.SI)
        vm.updateHuancaMilestoneObservation("HUANCA_MG_3M", "Sostén cefálico firme a los 3 meses.")
        vm.updateHuancaGeneralObservation("Control histórico cerrado a los 3 meses.")

        assertTrue(vm.saveCurrentHuancaEvaluationManuallySuspend() is SaveHuancaEvaluationResult.Success)
        val huanca3mUuid = vm.uiState.value.huancaSessionState.huancaEvaluationUuid
        val stateAt3mWithCustomCatalog = vm.uiState.value.copy(
            huancaSessionState = vm.uiState.value.huancaSessionState.copy(
                capturedContext = HuancaCapturedClinicalContext(
                    linkedCredEvaluationUuid = vm.uiState.value.evaluationUuid,
                    patientIdentifierOrAlias = "Lucía Quispe Histórica 3M",
                    clinicalRecordCode = "71234567",
                    fechaNacimiento = "01/01/2026",
                    fechaEvaluacion = "01/04/2026",
                    chronologicalAgeLabel = vm.uiState.value.edadCronologicaAMD,
                    correctedAgeLabel = "No aplica",
                    effectiveAgeLabel = vm.uiState.value.edadEfectivaAMD,
                    pautaAgeColumnCode = HuancaAgeColumn.MESES_3.name,
                    pautaDisplayLabel = "Pauta: 3 meses",
                    historicalMilestonesSnapshot = customHistoricalCatalog
                )
            )
        )
        val historicalChronoAgeAt3m = stateAt3mWithCustomCatalog.edadCronologicaAMD

        // Ahora el paciente activo avanza a su control de 6 meses (Eval.: 01/07/2026 -> Pauta 6 meses)
        assertTrue(vm.startNewHuancaEvaluationForCurrentPatientSuspend())
        vm.updateFechaEvaluacion("01/07/2026")
        val liveChronoAgeAt6m = vm.uiState.value.edadCronologicaAMD
        assertEquals(
            HuancaAgeColumn.MESES_6,
            HuancaOfficialCatalog.selectPautaForState(vm.uiState.value).pautaOficial
        )

        // Persistir la evaluación de 3 meses como evaluación finalizada de solo lectura (COMPLETED_READ_ONLY)
        // con su copia histórica del catálogo en capturedContext
        val saveFinalized3m = repository.saveHuancaEvaluation(
            state = stateAt3mWithCustomCatalog,
            requestedStatus = HuancaPersistenceStatus.COMPLETED_READ_ONLY,
            markAsActiveDraft = false
        )
        assertTrue(saveFinalized3m is SaveHuancaEvaluationResult.Success)

        // Abrir la evaluación histórica de 3 meses en modo consulta de solo lectura mientras
        // el estado CRED activo del paciente sigue en 6 meses (01/07/2026)
        assertTrue(vm.restoreHuancaEvaluationFromHistorySuspend(huanca3mUuid))
        val activeStateWithHistoricalReadOnlyHuanca = vm.uiState.value
        assertTrue(activeStateWithHistoricalReadOnlyHuanca.huancaSessionState.isReadOnlyConsultationMode)
        assertEquals("01/07/2026", activeStateWithHistoricalReadOnlyHuanca.fechaEvaluacion)

        // Renderizar HuancaTestScreen y verificar que muestra EXCLUSIVAMENTE el snapshot histórico de 3 meses
        composeTestRule.setContent {
            HuancaTestScreen(
                state = activeStateWithHistoricalReadOnlyHuanca,
                onOpenMenu = {}
            )
        }

        // 1. Verificar identificación histórica, edades históricas y fechas históricas en Vista Principal
        composeTestRule.onNodeWithTag("huanca_readonly_consultation_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("huanca_patient_name_value")
            .assertTextContains("Lucía Quispe Histórica 3M")
        composeTestRule.onNodeWithTag("huanca_patient_dni_value")
            .assertTextContains("71234567")
        composeTestRule.onNodeWithTag("huanca_patient_crono_age_value")
            .assertTextContains(historicalChronoAgeAt3m)
        composeTestRule.onNodeWithTag("huanca_patient_corrected_age_value")
            .assertTextContains("No aplica")
        composeTestRule.onNodeWithTag("huanca_historical_birth_date_value")
            .assertTextContains("01/01/2026")
        composeTestRule.onNodeWithTag("huanca_historical_eval_date_value")
            .assertTextContains("01/04/2026")

        // 2. Verificar que la pauta mostrada es Pauta: 3 meses (10 hitos aplicables, 2 evaluados) y NO 6 meses (15 hitos)
        composeTestRule.onNodeWithTag("huanca_vigilancia_age_badge")
            .assertTextContains("Pauta: 3 meses", substring = true)
        composeTestRule.onNodeWithTag("huanca_progress_evaluated_count")
            .assertTextContains("2 hitos evaluados", substring = true)
        composeTestRule.onNodeWithTag("huanca_progress_applicable_summary")
            .assertTextContains("2 de 10 hitos aplicables evaluados", substring = true)

        // 3. Abrir Área Motor Grueso -> verificar que solo aparecen los 2 hitos de la pauta de 3 meses
        //    y que se utiliza la copia histórica del catálogo ("Control cefálico histórico (Catálogo Snapshot v1)")
        composeTestRule.onNodeWithTag("huanca_area_card_motor_grueso")
            .performScrollTo()
            .performClick()

        composeTestRule.onNodeWithTag("huanca_milestone_selector_header")
            .assertTextContains("HITOS APLICABLES (2) · PAUTA 3 MESES")
        composeTestRule.onNodeWithTag("huanca_milestone_chip_3m")
            .assertTextContains("Control cefálico histórico (Catálogo Snapshot v1)", substring = true)
        composeTestRule.onNodeWithTag("huanca_registro_patient_meta")
            .assertTextContains(historicalChronoAgeAt3m, substring = true)
        composeTestRule.onNodeWithTag("huanca_registro_patient_meta")
            .assertTextContains("Eval.: 01/04/2026", substring = true)
        // Asegurar que la edad activa de 6 meses jamás aparece en la vista histórica
        assertFalse(liveChronoAgeAt6m == historicalChronoAgeAt3m)

        // 4. Regresar a Principal y abrir Resultados de Vigilancia -> verificar contadores y observaciones históricas
        composeTestRule.onNodeWithTag("huanca_btn_volver_areas")
            .performScrollTo()
            .performClick()
        composeTestRule.onNodeWithTag("huanca_btn_open_resultados")
            .performScrollTo()
            .performClick()

        composeTestRule.onNodeWithTag("huanca_resultados_age_text")
            .assertTextContains(historicalChronoAgeAt3m, substring = true)
        composeTestRule.onNodeWithTag("huanca_resultados_age_text")
            .assertTextContains("Pauta: 3 meses", substring = true)
        composeTestRule.onNodeWithTag("huanca_balance_evaluados")
            .performScrollTo()
            .assertTextContains("2 de 10", substring = true)
        composeTestRule.onNodeWithTag("huanca_balance_alcanzados")
            .performScrollTo()
            .assertTextContains("2 logrados")
        composeTestRule.onNodeWithTag("huanca_resultados_observaciones_list")
            .performScrollTo()
            .assertTextContains("Control cefálico histórico (Catálogo Snapshot v1) (3 meses): Sostén cefálico firme a los 3 meses.", substring = true)
    }

    // =========================================================================================
    // 2. HALLAZGO 2A — Advertencia explícita cuando faltan datos históricos indispensables
    //    en modo de solo lectura (prohibido sustituir con datos actuales del paciente)
    // =========================================================================================

    @Test
    fun hallazgo2A_missingIndispensableHistoricalSnapshotDataInReadOnlyMode_showsExplicitWarningAndNeverSubstitutesLivePatientData() {
        // El paciente activo en memoria tiene 6 meses (Pauta 6 meses), pero se abre una sesión
        // en modo de solo lectura cuyo snapshot histórico carece de datos indispensables (capturedContext = null).
        val live6MonthState = CredEdiUiState(
            patientIdentification = PatientIdentificationData(
                patientIdentifierOrAlias = "Paciente Activo 6 Meses",
                clinicalRecordCode = "88889999"
            ),
            fechaNacimiento = "01/01/2026",
            fechaEvaluacion = "01/07/2026",
            esPrematuro = false,
            ediBirthMaturityCondition = EdiBirthMaturityCondition.CONFIRMED_TERM,
            huancaSessionState = HuancaEvaluationSessionState(
                isReadOnlyConsultationMode = true,
                persistenceStatus = HuancaPersistenceStatus.COMPLETED_READ_ONLY,
                capturedContext = null
            )
        )

        composeTestRule.setContent {
            HuancaTestScreen(
                state = live6MonthState,
                onOpenMenu = {}
            )
        }

        // Debe mostrarse el banner de advertencia explícita de integridad histórica
        composeTestRule.onNodeWithTag("huanca_historical_missing_data_warning").assertIsDisplayed()

        // No debe sustituir con los datos del paciente activo de 6 meses
        composeTestRule.onNodeWithTag("huanca_patient_name_value")
            .assertTextContains("Dato histórico no disponible")
        composeTestRule.onNodeWithTag("huanca_patient_dni_value")
            .assertTextContains("Dato histórico no disponible")
        composeTestRule.onNodeWithTag("huanca_patient_crono_age_value")
            .assertTextContains("Dato histórico no disponible")
        composeTestRule.onNodeWithTag("huanca_vigilancia_age_badge")
            .assertTextContains("Dato histórico indispensable no disponible")
    }

    // =========================================================================================
    // 3. HALLAZGO 2B — Conservación y separación de observaciones al reducir la pauta,
    //    sin eliminar datos ni alterar los conteos activos
    // =========================================================================================

    @Test
    fun hallazgo2B_reducingPautaFrom6MonthsTo3Months_preservesResponsesAndSeparatesOutOfPautaObservationsWithoutAlteringCounts() {
        val vm = CredEdiViewModel(autoRestoreOnInit = false)
        vm.updatePatientFullName("Mateo Vargas")
        vm.updatePatientDni("60504030")
        vm.updateFechaNacimiento("01/01/2026")
        vm.togglePrematurez(false)
        vm.updateFechaEvaluacion("01/07/2026") // 6 meses -> Pauta 6 meses (15 hitos aplicables)

        assertEquals(
            HuancaAgeColumn.MESES_6,
            HuancaOfficialCatalog.selectPautaForState(vm.uiState.value).pautaOficial
        )

        // Registrar un hito de 3 meses y un hito de 6 meses, ambos con observaciones clínicas
        vm.selectHuancaMilestoneSource("HUANCA_MG_3M", HuancaInformationSource.OBSERVACION_DIRECTA)
        vm.selectHuancaMilestoneRating("HUANCA_MG_3M", HuancaMilestoneRating.SI)
        vm.updateHuancaMilestoneObservation("HUANCA_MG_3M", "Observación clínica vigente en hito de 3 meses.")

        vm.selectHuancaMilestoneSource("HUANCA_MG_6M", HuancaInformationSource.OBSERVACION_DIRECTA)
        vm.selectHuancaMilestoneRating("HUANCA_MG_6M", HuancaMilestoneRating.NO)
        vm.updateHuancaMilestoneObservation("HUANCA_MG_6M", "Observación clínica registrada previamente en hito de 6 meses.")

        // Corregir la fecha de evaluación a 3 meses (01/04/2026) -> la pauta disminuye a 3 meses
        vm.updateFechaEvaluacion("01/04/2026")
        val updatedState = vm.uiState.value
        val activePauta = HuancaOfficialCatalog.selectPautaForState(updatedState).pautaOficial
        assertEquals(HuancaAgeColumn.MESES_3, activePauta)

        val session = updatedState.huancaSessionState
        // 1. Verificar que NO se eliminó la respuesta ni la observación del hito de 6 meses
        val preserved6mRecord = session.recordForMilestone("HUANCA_MG_6M")
        assertTrue(preserved6mRecord.isNotAchieved)
        assertEquals(
            "Observación clínica registrada previamente en hito de 6 meses.",
            preserved6mRecord.clinicalObservation
        )

        // 2. Verificar que el hito de 6 meses (fuera de la pauta actual de 3 meses) NO altera los conteos activos
        val summary3m = session.computeProgressSummary(activePauta)
        assertEquals(10, summary3m.totalApplicableCount)
        assertEquals(1, summary3m.evaluatedCount)
        assertEquals(1, summary3m.achievedCount)
        assertEquals(0, summary3m.notAchievedCount)
        assertEquals(9, summary3m.pendingCount)

        // 3. Verificar la separación estricta entre observaciones de la pauta actual y observaciones fuera de pauta
        val inPautaObs = session.buildConsolidatedObservationsList(activePauta)
        val outOfPautaObs = session.buildOutOfPautaObservationsList(activePauta)

        assertEquals(1, inPautaObs.size)
        assertTrue(inPautaObs.first().contains("Observación clínica vigente en hito de 3 meses."))
        assertFalse(inPautaObs.any { it.contains("hito de 6 meses") })

        assertEquals(1, outOfPautaObs.size)
        assertTrue(outOfPautaObs.first().contains("Pauta previa 6 meses — fuera de la pauta actual 3 meses"))
        assertTrue(outOfPautaObs.first().contains("Observación clínica registrada previamente en hito de 6 meses."))

        // 4. Verificar en UI (Resultados de Vigilancia) que ambas listas se muestran separadas
        composeTestRule.setContent {
            HuancaTestScreen(
                state = updatedState,
                onOpenMenu = {}
            )
        }
        composeTestRule.onNodeWithTag("huanca_btn_open_resultados")
            .performScrollTo()
            .performClick()

        composeTestRule.onNodeWithTag("huanca_resultados_observaciones_list")
            .performScrollTo()
            .assertTextContains("Observación clínica vigente en hito de 3 meses.", substring = true)
        composeTestRule.onNodeWithTag("huanca_resultados_out_of_pauta_observaciones_list")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("Observación clínica registrada previamente en hito de 6 meses.", substring = true)
    }

    // =========================================================================================
    // 4. HALLAZGO 5A — Rechazo de restauración de respaldo v1 sobre base v2 sana
    // =========================================================================================

    @Test
    fun hallazgo5A_restoreFromVerifiedBackupIfPresent_rejectsOverwritingHealthyV2Database(): Unit = runBlocking {
        val dbName = "test_hallazgo5a_healthy_v2_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()

        try {
            // 1. Crear una base SQLite v1 con 1 evaluación EDI inicial
            createSampleV1DatabaseOnDisk(dbFile, ediUuid = "CRED_V1_INITIAL_001")

            // 2. Generar respaldo v1 verificado antes de migrar
            val backupReport = CredEdiDatabaseMigrationAndBackupManager.prepareVerifiedV1BackupIfNeeded(
                context = context,
                databaseName = dbName
            )
            assertNotNull(backupReport)
            assertTrue(backupReport!!.isVerified)
            val backupFile = File(backupReport.backupDatabasePath)
            assertTrue(backupFile.exists())

            // 3. Migrar a Room vigente (v1 -> v2 -> v3 -> v4) y registrar una nueva evaluación Huanca y una nueva evaluación EDI
            val migratedDb = Room.databaseBuilder(context, CredEdiDatabase::class.java, dbName)
                .addMigrations(
                    CredEdiDatabaseMigrationAndBackupManager.MIGRATION_1_2,
                    CredEdiDatabaseMigrationAndBackupManager.MIGRATION_2_3,
                    CredEdiDatabaseMigrationAndBackupManager.MIGRATION_3_4
                )
                .allowMainThreadQueries()
                .build()
            val migratedRepo = CredEdiPersistenceRepository(
                evaluationDao = migratedDb.evaluationDao(),
                cipherProvider = cipherProvider,
                huancaEvaluationDao = migratedDb.huancaEvaluationDao(),
                patientIdentityLinkDao = migratedDb.patientIdentityLinkDao()
            )

            val v2State = CredEdiUiState(
                patientIdentification = PatientIdentificationData(
                    patientIdentifierOrAlias = "Paciente Creado en V2",
                    clinicalRecordCode = "44556677"
                ),
                fechaNacimiento = "01/01/2026",
                fechaEvaluacion = "01/04/2026",
                esPrematuro = false,
                ediBirthMaturityCondition = EdiBirthMaturityCondition.CONFIRMED_TERM
            )
            assertTrue(migratedRepo.saveEvaluation(v2State) is SaveEvaluationResult.Success)
            val huancaSave = migratedRepo.saveHuancaEvaluation(v2State)
            assertTrue(huancaSave is SaveHuancaEvaluationResult.Success)
            val huancaV2Uuid = v2State.huancaSessionState.huancaEvaluationUuid
            migratedDb.close()

            // 4. Intentar restaurar el respaldo v1 sobre la base migrada sana -> DEBE SER RECHAZADO
            val restored = CredEdiDatabaseMigrationAndBackupManager.restoreFromVerifiedBackupIfPresent(
                targetDbFile = dbFile,
                backupFile = backupFile
            )
            assertFalse("Jamás debe sobrescribirse una base v2/v3/v4 sana con un respaldo v1", restored)

            val attemptReport = CredEdiDatabaseMigrationAndBackupManager.lastRestoreAttemptReport
            assertNotNull(attemptReport)
            assertEquals(BackupRestoreOutcome.REJECTED_HEALTHY_V4_DATABASE, attemptReport!!.outcome)
            assertEquals(4, attemptReport.detectedTargetSchemaVersion)
            assertTrue(attemptReport.targetFilesPreservedOnDisk)

            // 5. Reabrir la base migrada y comprobar que la evaluación Huanca creada permanece intacta
            val reopenedDb = Room.databaseBuilder(context, CredEdiDatabase::class.java, dbName)
                .addMigrations(
                    CredEdiDatabaseMigrationAndBackupManager.MIGRATION_1_2,
                    CredEdiDatabaseMigrationAndBackupManager.MIGRATION_2_3,
                    CredEdiDatabaseMigrationAndBackupManager.MIGRATION_3_4
                )
                .allowMainThreadQueries()
                .build()
            val reopenedRepo = CredEdiPersistenceRepository(
                evaluationDao = reopenedDb.evaluationDao(),
                cipherProvider = cipherProvider,
                huancaEvaluationDao = reopenedDb.huancaEvaluationDao()
            )
            val loadedHuanca = reopenedRepo.loadHuancaEvaluationByUuid(huancaV2Uuid)
            assertTrue(
                "La evaluación Huanca registrada en v2 debe conservarse intacta tras rechazar el respaldo v1",
                loadedHuanca is LoadHuancaEvaluationResult.Success
            )
            reopenedDb.close()
        } finally {
            dbFile.delete()
            File(dbFile.parentFile, "${dbFile.name}-wal").delete()
            File(dbFile.parentFile, "${dbFile.name}-shm").delete()
            File(dbFile.parentFile, "${dbFile.name}${CredEdiDatabaseMigrationAndBackupManager.BACKUP_SUFFIX}").delete()
        }
    }

    // =========================================================================================
    // 5. HALLAZGO 5A — Ausencia de restauración automática v1 sobre base v2 dañada con datos
    //    posteriores (preservando archivos en disco y exigiendo recuperación explícita)
    // =========================================================================================

    @Test
    fun hallazgo5A_restoreFromVerifiedBackupIfPresent_blocksAutomaticRestoreOnDamagedV2DatabaseAndPreservesFiles(): Unit = runBlocking {
        val dbName = "test_hallazgo5a_damaged_v2_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()

        try {
            // 1. Crear base v1 y su respaldo verificado
            createSampleV1DatabaseOnDisk(dbFile, ediUuid = "CRED_V1_BASE_001")
            val backupReport = CredEdiDatabaseMigrationAndBackupManager.prepareVerifiedV1BackupIfNeeded(
                context = context,
                databaseName = dbName
            )
            assertNotNull(backupReport)
            val backupFile = File(backupReport!!.backupDatabasePath)

            // 2. Migrar a Room vigente (v1 -> v2 -> v3 -> v4), insertar datos posteriores y hacer checkpoint para volcarlos a dbFile
            val migratedDb = Room.databaseBuilder(context, CredEdiDatabase::class.java, dbName)
                .addMigrations(
                    CredEdiDatabaseMigrationAndBackupManager.MIGRATION_1_2,
                    CredEdiDatabaseMigrationAndBackupManager.MIGRATION_2_3,
                    CredEdiDatabaseMigrationAndBackupManager.MIGRATION_3_4
                )
                .allowMainThreadQueries()
                .build()
            val migratedRepo = CredEdiPersistenceRepository(
                evaluationDao = migratedDb.evaluationDao(),
                cipherProvider = cipherProvider,
                huancaEvaluationDao = migratedDb.huancaEvaluationDao(),
                patientIdentityLinkDao = migratedDb.patientIdentityLinkDao()
            )
            val v2State = CredEdiUiState(
                patientIdentification = PatientIdentificationData(
                    patientIdentifierOrAlias = "Paciente Posterior V2",
                    clinicalRecordCode = "10203040"
                ),
                fechaNacimiento = "01/01/2026",
                fechaEvaluacion = "01/04/2026"
            )
            assertTrue(migratedRepo.saveHuancaEvaluation(v2State) is SaveHuancaEvaluationResult.Success)
            migratedDb.close()

            // 3. Simular daño estructural real en la cabecera B-tree de página 1 (offset 100, preservando bytes 0..99 con user_version=4)
            RandomAccessFile(dbFile, "rw").use { raf ->
                val len = raf.length()
                assertTrue(len > 256L)
                raf.seek(100L)
                raf.write(ByteArray(64) { 0x7F.toByte() })
                raf.fd.sync()
            }
            val damagedV2BytesSnapshot = dbFile.readBytes()

            // 4. Invocar restoreFromVerifiedBackupIfPresent -> DEBE BLOQUEAR la restauración automática
            val autoRestored = CredEdiDatabaseMigrationAndBackupManager.restoreFromVerifiedBackupIfPresent(
                targetDbFile = dbFile,
                backupFile = backupFile
            )
            assertFalse(
                "PROHIBIDO restaurar automáticamente un respaldo v1 sobre una base v2/v3/v4 dañada con evaluaciones posteriores",
                autoRestored
            )

            val attemptReport = CredEdiDatabaseMigrationAndBackupManager.lastRestoreAttemptReport
            assertNotNull(attemptReport)
            assertEquals(
                BackupRestoreOutcome.BLOCKED_DAMAGED_V4_REQUIRES_EXPLICIT_RECOVERY,
                attemptReport!!.outcome
            )
            assertTrue(attemptReport.targetFilesPreservedOnDisk)

            // 5. Comprobar que el archivo v2 dañado NO fue modificado ni sobrescrito en disco
            assertTrue(
                "Los bytes del archivo v2 dañado deben preservarse intactos en disco sin sobrescritura automática",
                damagedV2BytesSnapshot.contentEquals(dbFile.readBytes())
            )

            // 6. Verificar que el procedimiento explícito de recuperación preserva primero la copia forense
            val explicitReport =
                CredEdiDatabaseMigrationAndBackupManager.executeExplicitVerifiedV1RecoveryAfterForensicPreservation(
                    targetDbFile = dbFile,
                    backupFile = backupFile,
                    explicitConfirmationToken =
                        CredEdiDatabaseMigrationAndBackupManager.EXPLICIT_V1_RECOVERY_CONFIRMATION_TOKEN
                )
            assertTrue(explicitReport.restored)
            assertEquals(
                BackupRestoreOutcome.RESTORED_V1_AFTER_EXPLICIT_FORENSIC_PRESERVATION,
                explicitReport.outcome
            )
            assertNotNull(explicitReport.forensicPreservedDatabasePath)
            val forensicFile = File(explicitReport.forensicPreservedDatabasePath!!)
            assertTrue(forensicFile.exists())
            assertTrue(
                "La copia forense debe conservar exactamente los bytes de la base v2 dañada",
                damagedV2BytesSnapshot.contentEquals(forensicFile.readBytes())
            )
            forensicFile.delete()
        } finally {
            dbFile.delete()
            File(dbFile.parentFile, "${dbFile.name}-wal").delete()
            File(dbFile.parentFile, "${dbFile.name}-shm").delete()
            File(dbFile.parentFile, "${dbFile.name}${CredEdiDatabaseMigrationAndBackupManager.BACKUP_SUFFIX}").delete()
            File(dbFile.parentFile, "${dbFile.name}${CredEdiDatabaseMigrationAndBackupManager.FORENSIC_V2_PRESERVED_SUFFIX}").delete()
        }
    }

    private fun createSampleV1DatabaseOnDisk(dbFile: File, ediUuid: String) {
        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { sqliteDb ->
            sqliteDb.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `persisted_evaluations` (
                    `evaluation_uuid` TEXT NOT NULL,
                    `schema_version` INTEGER NOT NULL,
                    `status` TEXT NOT NULL,
                    `is_active_draft` INTEGER NOT NULL,
                    `active_group_number` INTEGER NOT NULL,
                    `semaphore_code` TEXT NOT NULL,
                    `is_definitive_semaphore` INTEGER NOT NULL,
                    `answered_mandatory_count` INTEGER NOT NULL,
                    `total_mandatory_count` INTEGER NOT NULL,
                    `has_priority_critical_warning` INTEGER NOT NULL,
                    `created_at_epoch_millis` INTEGER NOT NULL,
                    `updated_at_epoch_millis` INTEGER NOT NULL,
                    `monotonic_revision` INTEGER NOT NULL,
                    `encrypted_patient_header` TEXT NOT NULL,
                    `encrypted_clinical_payload` TEXT NOT NULL,
                    `plaintext_sha256` TEXT NOT NULL,
                    PRIMARY KEY(`evaluation_uuid`)
                )
                """.trimIndent()
            )
            sqliteDb.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_persisted_evaluations_is_active_draft` ON `persisted_evaluations` (`is_active_draft`)"
            )
            sqliteDb.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_persisted_evaluations_status` ON `persisted_evaluations` (`status`)"
            )
            sqliteDb.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_persisted_evaluations_updated_at_epoch_millis` ON `persisted_evaluations` (`updated_at_epoch_millis`)"
            )
            sqliteDb.execSQL(
                """
                INSERT INTO `persisted_evaluations` (
                    `evaluation_uuid`, `schema_version`, `status`, `is_active_draft`,
                    `active_group_number`, `semaphore_code`, `is_definitive_semaphore`,
                    `answered_mandatory_count`, `total_mandatory_count`, `has_priority_critical_warning`,
                    `created_at_epoch_millis`, `updated_at_epoch_millis`, `monotonic_revision`,
                    `encrypted_patient_header`, `encrypted_clinical_payload`, `plaintext_sha256`
                ) VALUES (
                    '$ediUuid', 1, 'INCOMPLETE', 1,
                    1, 'VERDE', 0,
                    0, 10, 0,
                    1700000000000, 1700000005000, 1,
                    'enc_header_v1', 'enc_payload_v1', 'sha256_v1_sample'
                )
                """.trimIndent()
            )
            sqliteDb.version = 1
        }
    }
}
