package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.model.AppTab
import com.example.model.AutosaveUiIndicatorState
import com.example.model.EvaluationPersistenceStatus
import com.example.model.HuancaBinaryAnswer
import com.example.model.HuancaCaregiverReportReliability
import com.example.model.HuancaInformationSource
import com.example.model.HuancaMilestoneRating
import com.example.model.HuancaPersistenceStatus
import com.example.model.NewEvaluationCreationResult
import com.example.model.SexoBiologico
import com.example.persistence.CredEdiCipherProvider
import com.example.persistence.CredEdiCryptoManager
import com.example.persistence.CredEdiDatabase
import com.example.persistence.CredEdiDatabaseMigrationAndBackupManager
import com.example.persistence.CredEdiPersistenceRepository
import com.example.persistence.JvmAesGcmCipherProvider
import com.example.persistence.LoadEvaluationResult
import com.example.persistence.LoadHuancaEvaluationResult
import com.example.persistence.SaveEvaluationResult
import com.example.persistence.SaveHuancaEvaluationResult
import com.example.viewmodel.CredEdiViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * CRED — LOTE HUANCA-03B
 * Suite integral de pruebas de verificación técnica previa, migración real Room v1 -> v2,
 * respaldo consistente con checkpoint WAL, cifrado AES-256-GCM + índice HMAC-SHA256 con clave,
 * autoguardado con debounce, guardado manual idempotente, recuperación tras reinicio,
 * aislamiento multipaciente, fallos simulados de almacenamiento e integridad histórica.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CredHuanca03BPersistenceAndHistoryTest {

    private lateinit var context: Context
    private lateinit var database: CredEdiDatabase
    private lateinit var cipherProvider: JvmAesGcmCipherProvider
    private lateinit var repository: CredEdiPersistenceRepository
    private val tempDbFiles = mutableListOf<File>()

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
        tempDbFiles.forEach { file ->
            File(file.absolutePath + "-wal").delete()
            File(file.absolutePath + "-shm").delete()
            File(file.absolutePath + CredEdiDatabaseMigrationAndBackupManager.BACKUP_SUFFIX).delete()
            File(file.absolutePath + "${CredEdiDatabaseMigrationAndBackupManager.BACKUP_SUFFIX}.tmp").delete()
            file.delete()
        }
    }

    // =========================================================================================
    // 1. VERIFICACIÓN TÉCNICA PREVIA OBLIGATORIA (Sección 1)
    // =========================================================================================

    @Test
    fun preVerification_changingGestationalAgePrematurityOrEvalDate_neverLosesHuancaResponses() = runBlocking {
        val vm = CredEdiViewModel(
            persistenceRepository = repository,
            autoRestoreOnInit = false,
            autosaveDebounceMs = 0L,
            ioDispatcher = Dispatchers.Unconfined
        )

        vm.updatePatientFullName("Mateo Quispe Huamán")
        vm.updatePatientDni("00451234")
        vm.updateFechaNacimiento("01/10/2025")
        vm.updateFechaEvaluacion("01/04/2026")

        val initialHuancaUuid = vm.uiState.value.huancaSessionState.huancaEvaluationUuid
        vm.selectHuancaMilestoneSource("MG_6M_SE_SIENTA_CON_APOYO", HuancaInformationSource.OBSERVACION_DIRECTA)
        vm.selectHuancaMilestoneRating("MG_6M_SE_SIENTA_CON_APOYO", HuancaMilestoneRating.SI)
        vm.updateHuancaMilestoneObservation("MG_6M_SE_SIENTA_CON_APOYO", "Se mantiene sentado con apoyo firme.")

        vm.selectHuancaMilestoneSource("MF_6M_PRENSION_ GLOBAL_A_MANO_LLENA", HuancaInformationSource.REPORTE_CUIDADOR)
        vm.selectHuancaCaregiverReliability("MF_6M_PRENSION_ GLOBAL_A_MANO_LLENA", HuancaCaregiverReportReliability.CONFIABLE)
        vm.selectHuancaMilestoneRating("MF_6M_PRENSION_ GLOBAL_A_MANO_LLENA", HuancaMilestoneRating.NO)

        vm.updateHuancaInitialQuestionPreocupacion(HuancaBinaryAnswer.SI)
        vm.updateHuancaGeneralObservation("Observación general previa al cambio de EG y prematuridad.")
        vm.awaitPendingHuancaAutosave()

        // 1. Cambiar condición de prematuridad y edad gestacional (semanas y días)
        vm.togglePrematurez(true)
        vm.updateEgSemanas(33)
        vm.updateEgDias(4)
        vm.awaitPendingHuancaAutosave()

        // 2. Cambiar fecha de evaluación
        vm.updateFechaEvaluacion("15/04/2026")
        vm.awaitPendingHuancaAutosave()

        // 3. Corregir fecha de nacimiento del mismo paciente con motivo obligatorio
        vm.correctSamePatientFechaNacimiento("03/10/2025", "Ajuste verificado en carné CRED")
        vm.awaitPendingHuancaAutosave()

        val afterSession = vm.uiState.value.huancaSessionState
        assertEquals(initialHuancaUuid, afterSession.huancaEvaluationUuid)
        assertTrue(afterSession.recordForMilestone("MG_6M_SE_SIENTA_CON_APOYO").isAchieved)
        assertEquals(
            "Se mantiene sentado con apoyo firme.",
            afterSession.recordForMilestone("MG_6M_SE_SIENTA_CON_APOYO").clinicalObservation
        )
        assertTrue(afterSession.recordForMilestone("MF_6M_PRENSION_ GLOBAL_A_MANO_LLENA").isNotAchieved)
        assertEquals(
            HuancaBinaryAnswer.SI,
            afterSession.initialCaregiverQuestions.preocupacionPorDesarrollo
        )
        assertEquals(
            "Observación general previa al cambio de EG y prematuridad.",
            afterSession.generalClinicalObservation
        )

        // Comprobar también que el registro persistido en Room conserva intactas todas las respuestas
        val loaded = repository.loadHuancaEvaluationByUuid(initialHuancaUuid)
        assertTrue(loaded is LoadHuancaEvaluationResult.Success)
        val restored = (loaded as LoadHuancaEvaluationResult.Success).record.restoredSessionState
        assertTrue(restored.recordForMilestone("MG_6M_SE_SIENTA_CON_APOYO").isAchieved)
        assertTrue(restored.recordForMilestone("MF_6M_PRENSION_ GLOBAL_A_MANO_LLENA").isNotAchieved)
        assertEquals(
            "Observación general previa al cambio de EG y prematuridad.",
            restored.generalClinicalObservation
        )
    }

    @Test
    fun preVerification_demographicChangesKeepPatientIdentityLinkedToHuancaHistory() = runBlocking {
        val vm = CredEdiViewModel(
            persistenceRepository = repository,
            autoRestoreOnInit = false,
            autosaveDebounceMs = 0L,
            ioDispatcher = Dispatchers.Unconfined
        )

        vm.updatePatientFullName("Lucía Condori")
        vm.updatePatientDni("71829304")
        vm.updateFechaNacimiento("10/06/2025")
        vm.updateFechaEvaluacion("10/03/2026")

        vm.selectHuancaMilestoneSource("MG_9M_SE_SIENTA_SOLO_SIN_APOYO", HuancaInformationSource.OBSERVACION_DIRECTA)
        vm.selectHuancaMilestoneRating("MG_9M_SE_SIENTA_SOLO_SIN_APOYO", HuancaMilestoneRating.SI)
        val saveRes = vm.saveCurrentHuancaEvaluationManuallySuspend()
        assertTrue(saveRes is SaveHuancaEvaluationResult.Success)

        // Modificar datos demográficos del mismo paciente (nombre completo, fecha de evaluación, EG)
        vm.updatePatientFullName("Lucía Condori Mamani")
        vm.updateFechaEvaluacion("12/03/2026")
        vm.togglePrematurez(true)
        vm.updateEgSemanas(35)
        vm.awaitPendingHuancaAutosave()

        vm.refreshHuancaEvaluationHistorySuspend()
        val history = vm.uiState.value.huancaSessionState.savedPatientHuancaHistory
        assertEquals(1, history.size)
        assertEquals(
            vm.uiState.value.huancaSessionState.huancaEvaluationUuid,
            history.first().huancaEvaluationUuid
        )
        assertEquals("Lucía Condori Mamani", history.first().patientIdentification.patientIdentifierOrAlias)
        assertEquals("71829304", history.first().patientIdentification.clinicalRecordCode)
    }

    // =========================================================================================
    // 2. MIGRACIÓN REAL ROOM v1 -> v2 Y RESPALDO VERIFICADO (Secciones 2 y 3)
    // =========================================================================================

    private fun createRealV1SqliteDatabaseWithEdiEvaluations(
        dbFile: File,
        evaluationsCount: Int = 2
    ): List<String> {
        dbFile.parentFile?.mkdirs()
        val savedUuids = mutableListOf<String>()
        val sqliteDb = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        try {
            // Crear exactamente el esquema de Room v1 para persisted_evaluations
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

            // Generar registros EDI reales cifrados con AES-256-GCM usando un repositorio temporal en memoria
            val helperMemDb = Room.inMemoryDatabaseBuilder(context, CredEdiDatabase::class.java)
                .allowMainThreadQueries()
                .build()
            val helperRepo = CredEdiPersistenceRepository(
                evaluationDao = helperMemDb.evaluationDao(),
                cipherProvider = cipherProvider
            )
            runBlocking {
                for (i in 1..evaluationsCount) {
                    val uuid = "EVAL_V1_EXISTING_$i"
                    savedUuids.add(uuid)
                    val state = com.example.model.CredEdiUiState(
                        evaluationUuid = uuid,
                        patientIdentification = com.example.model.PatientIdentificationData(
                            patientIdentifierOrAlias = "Paciente EDI Preexistente $i",
                            clinicalRecordCode = String.format("0012345%d", i),
                            generalClinicalNote = "Nota EDI preservada durante migración v1->v2 #$i"
                        ),
                        sexo = if (i % 2 == 0) SexoBiologico.NINA else SexoBiologico.NINO,
                        fechaNacimiento = "15/05/2025",
                        fechaEvaluacion = "15/11/2025",
                        pesoKg = 7.8 + i * 0.2,
                        longitudCm = 67.5 + i,
                        perimetroCefalicoCm = 43.2,
                        pesoInput = "${7.8 + i * 0.2}",
                        longitudInput = "${67.5 + i}",
                        perimetroCefalicoInput = "43.2"
                    )
                    val saveRes = helperRepo.saveEvaluation(
                        state = state,
                        requestedStatus = if (i == 1) EvaluationPersistenceStatus.INCOMPLETE else EvaluationPersistenceStatus.ARCHIVED,
                        markAsActiveDraft = (i == 1),
                        explicitRevision = i.toLong()
                    )
                    assertTrue(saveRes is SaveEvaluationResult.Success)
                    val entity = helperMemDb.evaluationDao().getByUuid(uuid)!!
                    val stmt = sqliteDb.compileStatement(
                        """
                        INSERT INTO `persisted_evaluations` (
                            `evaluation_uuid`, `schema_version`, `status`, `is_active_draft`,
                            `active_group_number`, `semaphore_code`, `is_definitive_semaphore`,
                            `answered_mandatory_count`, `total_mandatory_count`, `has_priority_critical_warning`,
                            `created_at_epoch_millis`, `updated_at_epoch_millis`, `monotonic_revision`,
                            `encrypted_patient_header`, `encrypted_clinical_payload`, `plaintext_sha256`
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """.trimIndent()
                    )
                    stmt.bindString(1, entity.evaluationUuid)
                    stmt.bindLong(2, entity.schemaVersion.toLong())
                    stmt.bindString(3, entity.status)
                    stmt.bindLong(4, if (entity.isActiveDraft) 1L else 0L)
                    stmt.bindLong(5, entity.activeGroupNumber.toLong())
                    stmt.bindString(6, entity.semaphoreCode)
                    stmt.bindLong(7, if (entity.isDefinitiveSemaphore) 1L else 0L)
                    stmt.bindLong(8, entity.answeredMandatoryCount.toLong())
                    stmt.bindLong(9, entity.totalMandatoryCount.toLong())
                    stmt.bindLong(10, if (entity.hasPriorityCriticalWarning) 1L else 0L)
                    stmt.bindLong(11, entity.createdAtEpochMillis)
                    stmt.bindLong(12, entity.updatedAtEpochMillis)
                    stmt.bindLong(13, entity.monotonicRevision)
                    stmt.bindString(14, entity.encryptedPatientHeader)
                    stmt.bindString(15, entity.encryptedClinicalPayload)
                    stmt.bindString(16, entity.plaintextSha256)
                    stmt.executeInsert()
                    stmt.close()
                }
            }
            helperMemDb.close()
            sqliteDb.version = 1
        } finally {
            sqliteDb.close()
        }
        return savedUuids
    }

    @Test
    fun migration1To2_createsVerifiedBackupAndPreservesAllExistingEdiEvaluationsIntact() = runBlocking {
        val dbName = "cred_edi_migration_v1_to_v2_test_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        tempDbFiles.add(dbFile)
        val existingUuids = createRealV1SqliteDatabaseWithEdiEvaluations(dbFile, evaluationsCount = 2)

        // Abrir con Room v2 ejecutando respaldo consistente WAL + verificación + MIGRATION_1_2
        val migratedDb = CredEdiDatabase.openFileBackedWithVerifiedMigration(
            context = context,
            databaseName = dbName,
            allowMainThreadQueries = true
        )
        try {
            val verifiedBackup = CredEdiDatabaseMigrationAndBackupManager.lastBackupVerificationReport
            assertNotNull(
                "El respaldo previo a la migración v1->v2 debe crearse y verificarse con éxito",
                verifiedBackup
            )
            assertTrue(verifiedBackup!!.isVerified)
            assertEquals(2, verifiedBackup.backupEdiEvaluationCount)
            assertEquals("ok", verifiedBackup.integrityCheckResult.lowercase())
            assertTrue(File(verifiedBackup.backupDatabasePath).exists())

            val migratedRepo = CredEdiPersistenceRepository(
                evaluationDao = migratedDb.evaluationDao(),
                cipherProvider = cipherProvider,
                huancaEvaluationDao = migratedDb.huancaEvaluationDao()
            )

            // 1. Verificar que los 2 registros EDI preexistentes se descifran íntegramente sin pérdida
            for ((index, uuid) in existingUuids.withIndex()) {
                val i = index + 1
                val loadedEdi = migratedRepo.loadEvaluationByUuid(uuid)
                assertTrue(loadedEdi is LoadEvaluationResult.Success)
                val restoredState = (loadedEdi as LoadEvaluationResult.Success).record.restoredUiState
                assertEquals("Paciente EDI Preexistente $i", restoredState.patientIdentification.patientIdentifierOrAlias)
                assertEquals(String.format("0012345%d", i), restoredState.patientIdentification.clinicalRecordCode)
                assertEquals(
                    "Nota EDI preservada durante migración v1->v2 #$i",
                    restoredState.patientIdentification.generalClinicalNote
                )
            }

            // 2. Verificar que la nueva tabla persisted_huanca_evaluations funciona sobre la BD migrada a v2
            val vm = CredEdiViewModel(
                persistenceRepository = migratedRepo,
                autoRestoreOnInit = true,
                autosaveDebounceMs = 0L,
                ioDispatcher = Dispatchers.Unconfined
            )
            assertEquals("EVAL_V1_EXISTING_1", vm.uiState.value.evaluationUuid)
            vm.selectHuancaMilestoneSource("MG_6M_SE_SIENTA_CON_APOYO", HuancaInformationSource.OBSERVACION_DIRECTA)
            vm.selectHuancaMilestoneRating("MG_6M_SE_SIENTA_CON_APOYO", HuancaMilestoneRating.SI)
            val huancaSave = vm.saveCurrentHuancaEvaluationManuallySuspend()
            assertTrue(huancaSave is SaveHuancaEvaluationResult.Success)
            assertEquals(1, migratedDb.huancaEvaluationDao().countAll())
        } finally {
            migratedDb.close()
        }
    }

    // =========================================================================================
    // 3. CIFRADO AES-256-GCM, INTEGRIDAD SHA-256 E ÍNDICE HMAC-SHA256 CON CLAVE (Sección 2)
    // =========================================================================================

    @Test
    fun encryptionAndPatientHmac_usesKeyedHmacNeverPlainSha256AndDetectsTampering() = runBlocking {
        val dni = "00451234"
        val credUuid = "EVAL_CRYPTO_TEST_1"

        // Verificar que patient_identity_hmac usa HMAC-SHA256 con clave y NUNCA coincide con SHA-256 directo del DNI
        val computedHmac = repository.computeCanonicalPatientIdentityHmac(
            linkedCredEvaluationUuid = credUuid,
            dniTrimmed = dni
        )
        val rawDniSha256 = CredEdiCryptoManager.sha256Hex(dni.toByteArray(Charsets.UTF_8))
        val canonicalPlainSha256 = CredEdiCryptoManager.sha256Hex("DNI:$dni".toByteArray(Charsets.UTF_8))
        assertNotEquals(
            "PROHIBIDO: el índice del paciente nunca debe ser un SHA-256 directo del DNI",
            rawDniSha256,
            computedHmac
        )
        assertNotEquals(
            "PROHIBIDO: el índice del paciente nunca debe ser un SHA-256 sin clave secreta",
            canonicalPlainSha256,
            computedHmac
        )
        assertTrue(computedHmac.startsWith(CredEdiCryptoManager.PATIENT_HMAC_PREFIX))
        assertEquals(CredEdiCryptoManager.PATIENT_HMAC_PREFIX.length + 64, computedHmac.length)

        // Guardar evaluación Huanca y verificar que el payload en Room está cifrado (sin texto plano expuesto)
        val vm = CredEdiViewModel(
            persistenceRepository = repository,
            autoRestoreOnInit = false,
            autosaveDebounceMs = 0L,
            ioDispatcher = Dispatchers.Unconfined
        )
        vm.updatePatientFullName("Sofía Huamán")
        vm.updatePatientDni(dni)
        vm.updateFechaNacimiento("01/09/2025")
        vm.updateFechaEvaluacion("01/03/2026")
        vm.selectHuancaMilestoneSource("MG_6M_SE_SIENTA_CON_APOYO", HuancaInformationSource.OBSERVACION_DIRECTA)
        vm.selectHuancaMilestoneRating("MG_6M_SE_SIENTA_CON_APOYO", HuancaMilestoneRating.SI)
        vm.updateHuancaMilestoneObservation("MG_6M_SE_SIENTA_CON_APOYO", "Observación clínica confidencial cifrada")

        val saveRes = vm.saveCurrentHuancaEvaluationManuallySuspend()
        assertTrue(saveRes is SaveHuancaEvaluationResult.Success)
        val huancaUuid = vm.uiState.value.huancaSessionState.huancaEvaluationUuid

        val rawEntity = database.huancaEvaluationDao().getByUuid(huancaUuid)
        assertNotNull(rawEntity)
        val rawCiphertextAsString = rawEntity!!.encryptedClinicalPayload
        val rawHeaderAsString = rawEntity.encryptedPatientHeader
        assertFalse(rawCiphertextAsString.contains("Sofía Huamán"))
        assertFalse(rawCiphertextAsString.contains(dni))
        assertFalse(rawCiphertextAsString.contains("Observación clínica confidencial cifrada"))
        assertFalse(rawHeaderAsString.contains("Sofía Huamán"))
        assertFalse(rawHeaderAsString.contains(dni))

        // Simular adulteración del ciphertext -> AES-256-GCM debe rechazar la autenticación
        val lastChar = rawEntity.encryptedClinicalPayload.last()
        val flippedChar = if (lastChar == 'A') 'B' else 'A'
        val tamperedPayload = rawEntity.encryptedClinicalPayload.dropLast(1) + flippedChar
        database.huancaEvaluationDao().insertOrReplaceInternal(
            rawEntity.copy(encryptedClinicalPayload = tamperedPayload)
        )

        val tamperedLoad = repository.loadHuancaEvaluationByUuid(huancaUuid)
        assertTrue(
            "La adulteración de datos cifrados debe ser detectada por AES-256-GCM / SHA-256",
            tamperedLoad is LoadHuancaEvaluationResult.CorruptedOrUnreadable
        )
    }

    // =========================================================================================
    // 4. GUARDADO, AUTOGUARDADO Y RECUPERACIÓN TRAS REINICIO DE LA APLICACIÓN (Sección 4)
    // =========================================================================================

    @Test
    fun autosaveAndAppRestart_recoversFullHuancaSessionAfterRecreatingViewModel() = runBlocking {
        val vmBeforeRestart = CredEdiViewModel(
            persistenceRepository = repository,
            autoRestoreOnInit = false,
            autosaveDebounceMs = 0L,
            ioDispatcher = Dispatchers.Unconfined
        )

        vmBeforeRestart.updatePatientFullName("Sebastián Flores")
        vmBeforeRestart.updatePatientDni("45678901")
        vmBeforeRestart.updateFechaNacimiento("10/03/2025")
        vmBeforeRestart.updateFechaEvaluacion("10/03/2026")
        vmBeforeRestart.awaitPendingAutosave()

        val originalHuancaUuid = vmBeforeRestart.uiState.value.huancaSessionState.huancaEvaluationUuid
        assertTrue(originalHuancaUuid.startsWith("HUANCA_"))

        vmBeforeRestart.selectHuancaMilestoneSource("MG_12M_CAMINA_CON_APOYO", HuancaInformationSource.OBSERVACION_DIRECTA)
        vmBeforeRestart.selectHuancaMilestoneRating("MG_12M_CAMINA_CON_APOYO", HuancaMilestoneRating.SI)
        vmBeforeRestart.updateHuancaMilestoneObservation("MG_12M_CAMINA_CON_APOYO", "Camina tomándose de las manos.")

        vmBeforeRestart.selectHuancaMilestoneSource("HL_12M_DICE_MAMA_O_PAPA", HuancaInformationSource.REPORTE_CUIDADOR)
        vmBeforeRestart.selectHuancaCaregiverReliability("HL_12M_DICE_MAMA_O_PAPA", HuancaCaregiverReportReliability.CONFIABLE)
        vmBeforeRestart.selectHuancaMilestoneRating("HL_12M_DICE_MAMA_O_PAPA", HuancaMilestoneRating.NO)

        vmBeforeRestart.updateHuancaInitialQuestionPerdidaHabilidades(HuancaBinaryAnswer.NO)
        vmBeforeRestart.updateHuancaInitialQuestionsObservation("Madre niega pérdida de habilidades.")
        vmBeforeRestart.updateHuancaGeneralObservation("Observación general persistida antes de cerrar la app.")
        vmBeforeRestart.awaitPendingHuancaAutosave()

        assertEquals(
            AutosaveUiIndicatorState.SAVED,
            vmBeforeRestart.uiState.value.huancaSessionState.persistenceIndicatorState
        )

        // Simular cierre y reapertura de la aplicación creando un nuevo CredEdiViewModel con autoRestoreOnInit = true
        val vmAfterRestart = CredEdiViewModel(
            persistenceRepository = repository,
            autoRestoreOnInit = true,
            autosaveDebounceMs = 0L,
            ioDispatcher = Dispatchers.Unconfined
        )

        val restoredState = vmAfterRestart.uiState.value
        val restoredHuanca = restoredState.huancaSessionState
        assertEquals("Sebastián Flores", restoredState.patientIdentification.patientIdentifierOrAlias)
        assertEquals("45678901", restoredState.patientIdentification.clinicalRecordCode)
        assertEquals(originalHuancaUuid, restoredHuanca.huancaEvaluationUuid)
        assertTrue(restoredHuanca.wasRestoredFromPersistence)
        assertEquals(AutosaveUiIndicatorState.SAVED, restoredHuanca.persistenceIndicatorState)

        val mgRec = restoredHuanca.recordForMilestone("MG_12M_CAMINA_CON_APOYO")
        assertTrue(mgRec.isAchieved)
        assertEquals(HuancaInformationSource.OBSERVACION_DIRECTA, mgRec.source)
        assertEquals("Camina tomándose de las manos.", mgRec.clinicalObservation)

        val hlRec = restoredHuanca.recordForMilestone("HL_12M_DICE_MAMA_O_PAPA")
        assertTrue(hlRec.isNotAchieved)
        assertEquals(HuancaInformationSource.REPORTE_CUIDADOR, hlRec.source)
        assertEquals(HuancaCaregiverReportReliability.CONFIABLE, hlRec.caregiverReliability)

        assertEquals(
            HuancaBinaryAnswer.NO,
            restoredHuanca.initialCaregiverQuestions.perdidaHabilidadesPrevias
        )
        assertEquals(
            "Madre niega pérdida de habilidades.",
            restoredHuanca.initialCaregiverQuestions.observacionPreguntasIniciales
        )
        assertEquals(
            "Observación general persistida antes de cerrar la app.",
            restoredHuanca.generalClinicalObservation
        )
    }

    // =========================================================================================
    // 5. AISLAMIENTO MULTIPACIENTE (Secciones 4 y 5)
    // =========================================================================================

    @Test
    fun multiPatientIsolation_separatesHistoryAndDraftsBetweenPatients() = runBlocking {
        val vm = CredEdiViewModel(
            persistenceRepository = repository,
            autoRestoreOnInit = false,
            autosaveDebounceMs = 0L,
            ioDispatcher = Dispatchers.Unconfined
        )

        // Paciente A
        val resA = vm.createNewPatientEvaluationWithIdentificationSuspend(
            fullName = "Paciente A — Valeria",
            dni = "11112222"
        )
        assertTrue(resA is NewEvaluationCreationResult.Success)
        val credUuidA = (resA as NewEvaluationCreationResult.Success).newEvaluationUuid
        vm.updateFechaNacimiento("01/12/2025")
        vm.updateFechaEvaluacion("01/03/2026")
        vm.selectHuancaMilestoneSource("MG_3M_SOSTIENE_LA_CABEZA", HuancaInformationSource.OBSERVACION_DIRECTA)
        vm.selectHuancaMilestoneRating("MG_3M_SOSTIENE_LA_CABEZA", HuancaMilestoneRating.SI)
        vm.updateHuancaGeneralObservation("Observación exclusiva de Paciente A")
        val saveA = vm.saveCurrentHuancaEvaluationManuallySuspend()
        assertTrue(saveA is SaveHuancaEvaluationResult.Success)
        val huancaUuidA = vm.uiState.value.huancaSessionState.huancaEvaluationUuid

        // Cambiar a Paciente B (confirmando el diálogo preventivo de HUANCA-03A)
        val createAttemptB = vm.createNewPatientEvaluationWithIdentificationSuspend(
            fullName = "Paciente B — Joaquín",
            dni = "33334444"
        )
        assertTrue(createAttemptB is NewEvaluationCreationResult.ValidationError)
        assertNotNull(vm.uiState.value.huancaSessionState.pendingDiscardConfirmation)
        assertTrue(vm.confirmHuancaTemporaryDiscardAndContinueSuspend())

        val credUuidB = vm.uiState.value.evaluationUuid
        assertNotEquals(credUuidA, credUuidB)
        assertEquals("Paciente B — Joaquín", vm.uiState.value.patientIdentification.patientIdentifierOrAlias)
        assertEquals("33334444", vm.uiState.value.patientIdentification.clinicalRecordCode)

        // Paciente B debe iniciar con sesión Huanca limpia y su historial Huanca no debe contener registros de Paciente A
        val huancaB = vm.uiState.value.huancaSessionState
        assertNotEquals(huancaUuidA, huancaB.huancaEvaluationUuid)
        assertFalse(huancaB.hasAnyRecordedData)
        assertTrue(
            "El historial de Huanca del Paciente B no debe contener registros del Paciente A",
            huancaB.savedPatientHuancaHistory.isEmpty()
        )

        // Intentar forzar la restauración de la evaluación Huanca del Paciente A estando activo el Paciente B debe ser bloqueado
        val crossPatientRestore = vm.restoreHuancaEvaluationFromHistorySuspend(huancaUuidA)
        assertFalse(
            "El aislamiento multipaciente debe impedir abrir una evaluación Huanca de otro paciente",
            crossPatientRestore
        )

        // Registrar datos en Paciente B y guardar
        vm.updateFechaNacimiento("01/09/2025")
        vm.updateFechaEvaluacion("01/03/2026")
        vm.selectHuancaMilestoneSource("MG_6M_SE_SIENTA_CON_APOYO", HuancaInformationSource.OBSERVACION_DIRECTA)
        vm.selectHuancaMilestoneRating("MG_6M_SE_SIENTA_CON_APOYO", HuancaMilestoneRating.NO)
        vm.updateHuancaGeneralObservation("Observación exclusiva de Paciente B")
        val saveB = vm.saveCurrentHuancaEvaluationManuallySuspend()
        assertTrue(saveB is SaveHuancaEvaluationResult.Success)
        val huancaUuidB = vm.uiState.value.huancaSessionState.huancaEvaluationUuid

        assertEquals(1, vm.uiState.value.huancaSessionState.savedPatientHuancaHistory.size)
        assertEquals(huancaUuidB, vm.uiState.value.huancaSessionState.savedPatientHuancaHistory.first().huancaEvaluationUuid)

        // Regresar al Paciente A desde el historial EDI y verificar que recupera su propia sesión e historial Huanca
        assertTrue(
            vm.continueEvaluationFromHistorySuspend(
                targetEvaluationUuid = credUuidA,
                forceDiscardHuancaIfNeeded = true
            )
        )
        val restoredHuancaA = vm.uiState.value.huancaSessionState
        assertEquals(huancaUuidA, restoredHuancaA.huancaEvaluationUuid)
        assertEquals("Observación exclusiva de Paciente A", restoredHuancaA.generalClinicalObservation)
        assertTrue(restoredHuancaA.recordForMilestone("MG_3M_SOSTIENE_LA_CABEZA").isAchieved)
        assertEquals(1, restoredHuancaA.savedPatientHuancaHistory.size)
        assertEquals(huancaUuidA, restoredHuancaA.savedPatientHuancaHistory.first().huancaEvaluationUuid)
    }

    // =========================================================================================
    // 6. GUARDADOS CONCURRENTES / REPETIDOS Y FALLOS SIMULADOS DE ALMACENAMIENTO (Sección 7)
    // =========================================================================================

    @Test
    fun concurrentAndRepeatedManualSaves_maintainMonotonicRevisionAndIntegrity() = runBlocking {
        val vm = CredEdiViewModel(
            persistenceRepository = repository,
            autoRestoreOnInit = false,
            autosaveDebounceMs = 25L,
            ioDispatcher = Dispatchers.Default
        )
        vm.updatePatientFullName("Camila Soto")
        vm.updatePatientDni("87654321")
        vm.updateFechaNacimiento("01/01/2025")
        vm.updateFechaEvaluacion("01/04/2026")

        // Ejecutar múltiples mutaciones y guardados manuales concurrentes
        val jobs = (1..8).map { idx ->
            async(Dispatchers.Default) {
                vm.selectHuancaMilestoneSource("MG_15M_CAMINA_SOLO", HuancaInformationSource.OBSERVACION_DIRECTA)
                vm.selectHuancaMilestoneRating(
                    "MG_15M_CAMINA_SOLO",
                    if (idx % 2 == 0) HuancaMilestoneRating.SI else HuancaMilestoneRating.NO
                )
                vm.updateHuancaGeneralObservation("Revisión concurrente #$idx")
                vm.saveCurrentHuancaEvaluationManuallySuspend()
            }
        }
        val results = jobs.awaitAll()
        assertTrue(results.all { it is SaveHuancaEvaluationResult.Success })

        val finalSave = vm.saveCurrentHuancaEvaluationManuallySuspend()
        assertTrue(finalSave is SaveHuancaEvaluationResult.Success)
        assertEquals(
            "Evaluación Huanca guardada correctamente",
            vm.uiState.value.huancaSessionState.persistenceStatusMessage
        )
        assertEquals(
            AutosaveUiIndicatorState.SAVED,
            vm.uiState.value.huancaSessionState.persistenceIndicatorState
        )

        val uuid = vm.uiState.value.huancaSessionState.huancaEvaluationUuid
        val loaded = repository.loadHuancaEvaluationByUuid(uuid)
        assertTrue(loaded is LoadHuancaEvaluationResult.Success)
        assertTrue((loaded as LoadHuancaEvaluationResult.Success).record.summary.monotonicRevision >= 8L)
    }

    @Test
    fun simulatedStorageFailure_neverShowsSavedCorrectlyAndBlocksSilentLossOnNewEvaluation() = runBlocking {
        var shouldFailEncryption = false
        val failingCipher = object : CredEdiCipherProvider {
            override fun encrypt(plaintext: ByteArray, associatedData: ByteArray?): String {
                if (shouldFailEncryption) {
                    throw java.security.GeneralSecurityException("Fallo simulado de almacenamiento/cifrado AES-256-GCM")
                }
                return cipherProvider.encrypt(plaintext, associatedData)
            }

            override fun decrypt(
                ciphertextPayload: String,
                associatedData: ByteArray?
            ): ByteArray = cipherProvider.decrypt(ciphertextPayload, associatedData)

            override fun computePatientIdentityHmac(canonicalPatientIdentity: String): String =
                cipherProvider.computePatientIdentityHmac(canonicalPatientIdentity)
        }

        val failingRepo = CredEdiPersistenceRepository(
            evaluationDao = database.evaluationDao(),
            cipherProvider = failingCipher,
            huancaEvaluationDao = database.huancaEvaluationDao()
        )
        val vm = CredEdiViewModel(
            persistenceRepository = failingRepo,
            autoRestoreOnInit = false,
            autosaveDebounceMs = 0L,
            ioDispatcher = Dispatchers.Unconfined
        )

        vm.updatePatientFullName("Diego Paredes")
        vm.updatePatientDni("55667788")
        vm.updateFechaNacimiento("01/08/2025")
        vm.updateFechaEvaluacion("01/02/2026")

        // Activar fallo simulado antes de registrar y guardar en Huanca
        shouldFailEncryption = true
        vm.selectHuancaMilestoneSource("MG_6M_SE_SIENTA_CON_APOYO", HuancaInformationSource.OBSERVACION_DIRECTA)
        vm.selectHuancaMilestoneRating("MG_6M_SE_SIENTA_CON_APOYO", HuancaMilestoneRating.SI)

        val manualSaveRes = vm.saveCurrentHuancaEvaluationManuallySuspend()
        assertTrue(manualSaveRes is SaveHuancaEvaluationResult.Failure)

        val huancaAfterError = vm.uiState.value.huancaSessionState
        assertEquals(AutosaveUiIndicatorState.ERROR, huancaAfterError.persistenceIndicatorState)
        assertNotNull(huancaAfterError.persistenceStatusMessage)
        assertFalse(
            "PROHIBIDO mostrar «Guardado correctamente» cuando falla la escritura en Room",
            huancaAfterError.persistenceStatusMessage!!.contains("guardada correctamente", ignoreCase = true)
        )

        // Intentar iniciar una nueva evaluación Huanca mientras el borrador actual falla al guardarse debe abortar para no perder datos
        val activeUuidBefore = huancaAfterError.huancaEvaluationUuid
        val startedNew = vm.startNewHuancaEvaluationForCurrentPatientSuspend()
        assertFalse(startedNew)
        assertEquals(activeUuidBefore, vm.uiState.value.huancaSessionState.huancaEvaluationUuid)
        assertTrue(vm.uiState.value.huancaSessionState.recordForMilestone("MG_6M_SE_SIENTA_CON_APOYO").isAchieved)
    }

    // =========================================================================================
    // 7. INTEGRIDAD DE REGISTROS HISTÓRICOS Y MODO SOLO LECTURA (Sección 5)
    // =========================================================================================

    @Test
    fun historicalRecords_supportsMultipleEvaluationsWithoutOverwritingAndEnforcesReadOnlyOnCompleted() = runBlocking {
        val vm = CredEdiViewModel(
            persistenceRepository = repository,
            autoRestoreOnInit = false,
            autosaveDebounceMs = 0L,
            ioDispatcher = Dispatchers.Unconfined
        )

        vm.updatePatientFullName("Valentina Mendoza")
        vm.updatePatientDni("99887766")
        vm.updateFechaNacimiento("01/01/2026")
        vm.togglePrematurez(false)
        vm.updateFechaEvaluacion("01/04/2026") // 3 meses -> Pauta 3 meses

        // Evaluación Huanca #1 ( a los 3 meses )
        val huancaUuid1 = vm.uiState.value.huancaSessionState.huancaEvaluationUuid
        vm.selectHuancaMilestoneSource("HUANCA_MG_3M", HuancaInformationSource.OBSERVACION_DIRECTA)
        vm.selectHuancaMilestoneRating("HUANCA_MG_3M", HuancaMilestoneRating.SI)
        vm.updateHuancaGeneralObservation("Primera evaluación Huanca a los 3 meses.")
        assertTrue(vm.saveCurrentHuancaEvaluationManuallySuspend() is SaveHuancaEvaluationResult.Success)

        // Crear una segunda evaluación Huanca para el mismo paciente a los 6 meses sin sobrescribir la primera
        assertTrue(vm.startNewHuancaEvaluationForCurrentPatientSuspend())
        val huancaUuid2 = vm.uiState.value.huancaSessionState.huancaEvaluationUuid
        assertNotEquals(huancaUuid1, huancaUuid2)

        vm.updateFechaEvaluacion("01/07/2026") // 6 meses -> Pauta 6 meses
        vm.selectHuancaMilestoneSource("HUANCA_MG_6M", HuancaInformationSource.OBSERVACION_DIRECTA)
        vm.selectHuancaMilestoneRating("HUANCA_MG_6M", HuancaMilestoneRating.NO)
        vm.updateHuancaGeneralObservation("Segunda evaluación Huanca a los 6 meses.")
        assertTrue(vm.saveCurrentHuancaEvaluationManuallySuspend() is SaveHuancaEvaluationResult.Success)

        val history = vm.uiState.value.huancaSessionState.savedPatientHuancaHistory
        assertEquals(2, history.size)

        // Verificar que la primera evaluación conserva intactas su fecha, edad, pauta y respuestas históricas
        val summary1 = history.first { it.huancaEvaluationUuid == huancaUuid1 }
        assertEquals("01/04/2026", summary1.fechaEvaluacion)
        assertTrue(summary1.pautaDisplayLabel.contains("3 meses"))
        assertEquals(1, summary1.achievedMilestonesCount)

        val summary2 = history.first { it.huancaEvaluationUuid == huancaUuid2 }
        assertEquals("01/07/2026", summary2.fechaEvaluacion)
        assertTrue(summary2.pautaDisplayLabel.contains("6 meses"))
        assertEquals(1, summary2.notAchievedMilestonesCount)

        // Marcar la evaluación #1 como COMPLETED_READ_ONLY en el repositorio para verificar la protección de solo lectura
        val loaded1 = (repository.loadHuancaEvaluationByUuid(huancaUuid1) as LoadHuancaEvaluationResult.Success).record
        val finalizeRes = repository.saveHuancaEvaluation(
            state = vm.uiState.value.copy(
                fechaEvaluacion = "01/04/2026",
                huancaSessionState = loaded1.restoredSessionState
            ),
            requestedStatus = HuancaPersistenceStatus.COMPLETED_READ_ONLY,
            markAsActiveDraft = false
        )
        assertTrue(finalizeRes is SaveHuancaEvaluationResult.Success)

        // Abrir la evaluación #1 desde el historial -> debe abrirse en modo estricto de solo lectura
        assertTrue(vm.restoreHuancaEvaluationFromHistorySuspend(huancaUuid1))
        val readOnlySession = vm.uiState.value.huancaSessionState
        assertEquals(huancaUuid1, readOnlySession.huancaEvaluationUuid)
        assertTrue(readOnlySession.isReadOnlyConsultationMode)
        assertEquals(HuancaPersistenceStatus.COMPLETED_READ_ONLY, readOnlySession.persistenceStatus)

        // Intentar modificar una respuesta o la observación general en modo solo lectura debe ser rechazado
        vm.selectHuancaMilestoneRating("HUANCA_MG_3M", HuancaMilestoneRating.NO)
        vm.updateHuancaGeneralObservation("Intento de sobrescritura no autorizado")
        assertTrue(
            "La calificación de una evaluación Huanca en solo lectura no debe modificarse",
            vm.uiState.value.huancaSessionState.recordForMilestone("HUANCA_MG_3M").isAchieved
        )
        assertEquals(
            "Primera evaluación Huanca a los 3 meses.",
            vm.uiState.value.huancaSessionState.generalClinicalObservation
        )

        // Recuperar el borrador #2 desde el historial -> debe abrirse en modo edición normal (DRAFT)
        assertTrue(vm.restoreHuancaEvaluationFromHistorySuspend(huancaUuid2))
        val restoredDraft2 = vm.uiState.value.huancaSessionState
        assertEquals(huancaUuid2, restoredDraft2.huancaEvaluationUuid)
        assertFalse(restoredDraft2.isReadOnlyConsultationMode)
        assertEquals("Segunda evaluación Huanca a los 6 meses.", restoredDraft2.generalClinicalObservation)
    }
}
