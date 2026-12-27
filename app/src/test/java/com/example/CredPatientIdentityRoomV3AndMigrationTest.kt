package com.example

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.model.CredEdiUiState
import com.example.model.EdiBirthMaturityCondition
import com.example.model.EvaluationPersistenceStatus
import com.example.model.HuancaCaregiverReportReliability
import com.example.model.HuancaInformationSource
import com.example.model.HuancaMilestoneRating
import com.example.model.HuancaOfficialCatalog
import com.example.model.HuancaPersistenceStatus
import com.example.model.NewEvaluationCreationResult
import com.example.model.PatientIdentificationData
import com.example.model.PatientSubjectIdGenerator
import com.example.persistence.BackupRestoreOutcome
import com.example.persistence.CredEdiClinicalSnapshotCodec
import com.example.persistence.CredEdiCryptoManager
import com.example.persistence.CredEdiDatabase
import com.example.persistence.CredEdiDatabaseMigrationAndBackupManager
import com.example.persistence.CredEdiPersistenceRepository
import com.example.persistence.HuancaClinicalSnapshotCodec
import com.example.persistence.JvmAesGcmCipherProvider
import com.example.persistence.LoadEvaluationResult
import com.example.persistence.LoadHuancaEvaluationResult
import com.example.persistence.PatientIdentityLinkOperationResult
import com.example.persistence.PatientIdentityLinkReason
import com.example.persistence.PatientIdentityLinkStatus
import com.example.persistence.PatientIdentityLinkType
import com.example.persistence.PersistedPatientIdentityLinkEntity
import com.example.persistence.SaveEvaluationResult
import com.example.persistence.SaveHuancaEvaluationResult
import com.example.viewmodel.CredEdiViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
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
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException

/**
 * LOTE IDENTIDAD ESTABLE — ROOM v3 (Hallazgos 1A y 1B — Opción B):
 * Suite integral de verificación estructural SQL, concurrencia, criptografía, aislamiento
 * multipaciente, flujos clínicos de identidad, inmutabilidad de evaluaciones finalizadas y
 * migración real en disco Room v2 -> v3 con respaldo verificable y protección forense.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CredPatientIdentityRoomV3AndMigrationTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    private fun createSeparatedCipherProvider(): JvmAesGcmCipherProvider =
        JvmAesGcmCipherProvider(
            aesSecretKey = CredEdiCryptoManager.generateRandom256BitAesKey(),
            hmacSecretKey = CredEdiCryptoManager.generateRandom256BitHmacKey()
        )

    private fun createInMemoryV3Database(): CredEdiDatabase =
        Room.inMemoryDatabaseBuilder(context, CredEdiDatabase::class.java)
            .addCallback(CredEdiDatabase.identityLinksIntegrityCallback)
            .allowMainThreadQueries()
            .build()

    // =========================================================================
    // 1. NO AUTO-GENERACIÓN DE patientSubjectUuid EN CONSTRUCTOR NI EN LEGADOS
    // =========================================================================

    @Test
    fun patientIdentificationConstructorAndLegacyJsonDeserialization_neverAutoGeneratePatientSubjectUuid(): Unit = runBlocking {
        // 1. Constructor por defecto debe mantener patientSubjectUuid == null
        val defaultId = PatientIdentificationData()
        assertNull("El constructor por defecto jamás debe generar un patientSubjectUuid", defaultId.patientSubjectUuid)
        assertFalse(defaultId.hasStableSubjectUuid)
        assertTrue(defaultId.isLegacyUnverifiedSubject)
        assertEquals("LEGADO", defaultId.shortSubjectCode)

        val customIdWithoutSubject = PatientIdentificationData(
            patientIdentifierOrAlias = "Sofía Vargas",
            clinicalRecordCode = "12345678"
        )
        assertNull(customIdWithoutSubject.patientSubjectUuid)

        // 2. Deserialización de snapshot CRED/EDI legado (sin campo patientSubjectUuid) conserva null
        val legacyEdiState = CredEdiUiState(
            evaluationUuid = "EVAL_LEGACY_V2_001",
            patientIdentification = customIdWithoutSubject,
            fechaNacimiento = "10/01/2026",
            fechaEvaluacion = "10/03/2026"
        )
        val encodedEdiJson = CredEdiClinicalSnapshotCodec.encodeStateToJson(legacyEdiState, 1700000000000L)
        assertFalse(
            "Un estado legado sin patientSubjectUuid no debe serializar UUID inventado",
            encodedEdiJson.contains("PATIENT_")
        )
        val decodedEdiState = CredEdiClinicalSnapshotCodec.decodeStateFromJson(
            jsonString = encodedEdiJson,
            expectedEvaluationUuid = "EVAL_LEGACY_V2_001"
        )
        assertNull(
            "Al deserializar un snapshot CRED/EDI legado sin patientSubjectUuid debe quedar null",
            decodedEdiState.patientIdentification.patientSubjectUuid
        )

        // 3. Deserialización de snapshot Huanca legado (sin patientSubjectUuid) conserva null
        val pauta = HuancaOfficialCatalog.selectPautaForState(legacyEdiState)
        val encodedHuancaJson = HuancaClinicalSnapshotCodec.encodeHuancaSessionToJson(
            state = legacyEdiState,
            pautaResult = pauta,
            savedAtEpochMillis = 1700000000000L
        )
        assertFalse(encodedHuancaJson.contains("PATIENT_"))
        val (_, decodedContext) = HuancaClinicalSnapshotCodec.decodeHuancaSessionFromJson(
            jsonString = encodedHuancaJson,
            expectedHuancaUuid = legacyEdiState.huancaSessionState.huancaEvaluationUuid
        )
        assertNotNull(decodedContext)
        assertNull(
            "Al deserializar un snapshot Huanca legado sin patientSubjectUuid debe quedar null",
            decodedContext!!.patientSubjectUuid
        )

        // 4. Al restaurar un borrador legado desde Room, CredEdiViewModel NO debe inventar UUID
        val db = createInMemoryV3Database()
        try {
            val cipher = createSeparatedCipherProvider()
            val repo = CredEdiPersistenceRepository(
                evaluationDao = db.evaluationDao(),
                cipherProvider = cipher,
                huancaEvaluationDao = db.huancaEvaluationDao(),
                patientIdentityLinkDao = db.patientIdentityLinkDao()
            )
            assertTrue(repo.saveEvaluation(legacyEdiState, markAsActiveDraft = true) is SaveEvaluationResult.Success)
            val vm = CredEdiViewModel(
                persistenceRepository = repo,
                autoRestoreOnInit = true,
                autosaveDebounceMs = 0L,
                ioDispatcher = Dispatchers.Unconfined
            )
            assertEquals("EVAL_LEGACY_V2_001", vm.uiState.value.evaluationUuid)
            assertNull(
                "El ViewModel no debe inventar silenciosamente un patientSubjectUuid al restaurar un registro legado",
                vm.uiState.value.patientIdentification.patientSubjectUuid
            )
        } finally {
            db.close()
        }
    }

    // =========================================================================
    // 2. PARIDAD DE ÍNDICES UNIQUE Y TRIGGERS ENTRE BD NUEVA v3 Y MIGRADA v2->v3
    // =========================================================================

    @Test
    fun sqlConstraintsAndTriggersParity_freshV3AndMigratedV2ToV3EnforceIdenticalIndexesTriggersAndExclusivity(): Unit = runBlocking {
        val freshDbName = "test_fresh_v3_parity_${System.nanoTime()}.db"
        val migratedDbName = "test_migrated_v2_to_v3_parity_${System.nanoTime()}.db"
        val freshFile = context.getDatabasePath(freshDbName)
        val migratedFile = context.getDatabasePath(migratedDbName)
        val cipher = createSeparatedCipherProvider()

        try {
            // A. Crear base v3 desde cero
            val freshDb = CredEdiDatabase.openFileBackedWithVerifiedMigration(context, freshDbName)

            // B. Crear base v2 auténtica en disco y migrarla a v3 mediante MIGRATION_2_3
            createSampleV2DatabaseOnDisk(migratedFile, cipher = cipher)
            val migratedDb = CredEdiDatabase.openFileBackedWithVerifiedMigration(context, migratedDbName)

            // 1. Verificar paridad exacta de índices y triggers en sqlite_master
            val freshIndexes = readSqliteMasterObjects(freshDb, "index", PersistedPatientIdentityLinkEntity.TABLE_NAME)
            val migratedIndexes = readSqliteMasterObjects(migratedDb, "index", PersistedPatientIdentityLinkEntity.TABLE_NAME)
            assertEquals(
                "Los índices de persisted_patient_identity_links deben ser idénticos en base nueva v3 y migrada v2->v3",
                freshIndexes.keys,
                migratedIndexes.keys
            )
            assertTrue("index_patient_identity_links_active_target_exclusivity" in freshIndexes)
            assertTrue("index_patient_identity_links_active_cred_eval_exclusivity" in freshIndexes)

            val freshTriggers = readSqliteMasterObjects(freshDb, "trigger", PersistedPatientIdentityLinkEntity.TABLE_NAME)
            val migratedTriggers = readSqliteMasterObjects(migratedDb, "trigger", PersistedPatientIdentityLinkEntity.TABLE_NAME)
            assertEquals(
                "Los triggers SQLite de validación deben ser idénticos en base nueva v3 y migrada v2->v3",
                setOf(
                    "trigger_patient_identity_links_validate_insert",
                    "trigger_patient_identity_links_validate_update"
                ),
                freshTriggers.keys
            )
            assertEquals(freshTriggers.keys, migratedTriggers.keys)

            // 2. Probar TODAS las restricciones reales SQL en AMBAS bases (nueva v3 y migrada v2->v3)
            for ((label, db) in listOf("FRESH_V3" to freshDb, "MIGRATED_V2_TO_V3" to migratedDb)) {
                val repo = CredEdiPersistenceRepository(
                    evaluationDao = db.evaluationDao(),
                    cipherProvider = cipher,
                    huancaEvaluationDao = db.huancaEvaluationDao(),
                    patientIdentityLinkDao = db.patientIdentityLinkDao()
                )
                val dao = db.patientIdentityLinkDao()
                val subject1 = repo.generateNewPatientSubjectUuid()
                val subject2 = repo.generateNewPatientSubjectUuid(setOf(subject1))

                // 2a. Coexistencia legítima: SUBJECT_SELF + DOCUMENT_DNI + 3 CRED_CONTROL_UUID para el mismo paciente
                for (i in 1..3) {
                    val res = repo.registerInitialOrSubsequentControlIdentityLinks(
                        patientSubjectUuid = subject1,
                        linkedCredEvaluationUuid = "EVAL_${label}_S1_$i",
                        dniTrimmed = "11223344",
                        patientAliasSnapshot = "Paciente Uno $label"
                    )
                    assertTrue("$label: control #$i debe vincularse sin conflictos: $res", res is PatientIdentityLinkOperationResult.Success)
                }
                val subject1Links = dao.listActiveLinksForSubject(repo.computePatientSubjectHmac(subject1))
                assertEquals("$label: debe existir 1 SUBJECT_SELF + 1 DOCUMENT_DNI + 3 CRED_CONTROL_UUID = 5 filas activas", 5, subject1Links.size)
                assertTrue(
                    subject1Links
                        .filter { it.linkedIdentityType != PatientIdentityLinkType.CRED_CONTROL_UUID.name }
                        .all { it.linkedCredEvaluationUuid == "" && it.activeCredEvalExclusivityKey == null }
                )
                assertTrue(
                    subject1Links
                        .filter { it.linkedIdentityType == PatientIdentityLinkType.CRED_CONTROL_UUID.name }
                        .all { it.linkedCredEvaluationUuid.isNotEmpty() && it.activeCredEvalExclusivityKey == it.linkedCredEvaluationUuid }
                )

                // 2b. Inserción directa de DOCUMENT_DNI duplicado para otro sujeto -> SQLiteConstraintException
                val dniHmac = repo.computeDniIdentityHmac("11223344")
                val duplicateDniRow = buildRawLinkEntity(
                    subjectHmac = repo.computePatientSubjectHmac(subject2),
                    type = PatientIdentityLinkType.DOCUMENT_DNI,
                    targetKeyHmac = dniHmac,
                    linkedCredUuid = "",
                    status = PatientIdentityLinkStatus.ACTIVE,
                    activeTargetKey = "DOCUMENT_DNI|$dniHmac",
                    activeCredKey = null
                )
                assertThrowsConstraint("$label: DNI activo duplicado en otro paciente") {
                    dao.insertStrict(duplicateDniRow)
                }

                // 2c. Inserción directa de CRED_CONTROL_UUID duplicado para otro sujeto -> SQLiteConstraintException
                val credHmac = repo.computeCredEvaluationIdentityHmac("EVAL_${label}_S1_1")
                val duplicateCredRow = buildRawLinkEntity(
                    subjectHmac = repo.computePatientSubjectHmac(subject2),
                    type = PatientIdentityLinkType.CRED_CONTROL_UUID,
                    targetKeyHmac = credHmac,
                    linkedCredUuid = "EVAL_${label}_S1_1",
                    status = PatientIdentityLinkStatus.ACTIVE,
                    activeTargetKey = "CRED_CONTROL_UUID|$credHmac",
                    activeCredKey = "EVAL_${label}_S1_1"
                )
                assertThrowsConstraint("$label: Control CRED activo duplicado en otro paciente") {
                    dao.insertStrict(duplicateCredRow)
                }

                // 2d. Triggers BEFORE INSERT rechazan filas malformadas
                val invalidDniWithCredUuid = buildRawLinkEntity(
                    subjectHmac = repo.computePatientSubjectHmac(subject2),
                    type = PatientIdentityLinkType.DOCUMENT_DNI,
                    targetKeyHmac = repo.computeDniIdentityHmac("55667788"),
                    linkedCredUuid = "EVAL_FORBIDDEN",
                    status = PatientIdentityLinkStatus.ACTIVE,
                    activeTargetKey = "DOCUMENT_DNI|${repo.computeDniIdentityHmac("55667788")}",
                    activeCredKey = null
                )
                assertThrowsConstraint("$label: DOCUMENT_DNI con linked_cred_evaluation_uuid no vacío") {
                    dao.insertStrict(invalidDniWithCredUuid)
                }

                val invalidCredWithoutUuid = buildRawLinkEntity(
                    subjectHmac = repo.computePatientSubjectHmac(subject2),
                    type = PatientIdentityLinkType.CRED_CONTROL_UUID,
                    targetKeyHmac = repo.computeCredEvaluationIdentityHmac("EVAL_X"),
                    linkedCredUuid = "",
                    status = PatientIdentityLinkStatus.ACTIVE,
                    activeTargetKey = "CRED_CONTROL_UUID|${repo.computeCredEvaluationIdentityHmac("EVAL_X")}",
                    activeCredKey = null
                )
                assertThrowsConstraint("$label: CRED_CONTROL_UUID con linked_cred_evaluation_uuid vacío") {
                    dao.insertStrict(invalidCredWithoutUuid)
                }

                val invalidRevokedWithNonNullExclusivity = buildRawLinkEntity(
                    subjectHmac = repo.computePatientSubjectHmac(subject2),
                    type = PatientIdentityLinkType.DOCUMENT_DNI,
                    targetKeyHmac = repo.computeDniIdentityHmac("55667788"),
                    linkedCredUuid = "",
                    status = PatientIdentityLinkStatus.REVOKED_BY_CORRECTION,
                    activeTargetKey = "DOCUMENT_DNI|${repo.computeDniIdentityHmac("55667788")}",
                    activeCredKey = null
                )
                assertThrowsConstraint("$label: REVOKED_BY_CORRECTION con active_target_exclusivity_key no nulo") {
                    dao.insertStrict(invalidRevokedWithNonNullExclusivity)
                }

                // 2e. Trigger BEFORE UPDATE rechaza corromper fila válida existente
                val existingActiveDni = subject1Links.first { it.linkedIdentityType == PatientIdentityLinkType.DOCUMENT_DNI.name }
                assertThrowsConstraint("$label: BEFORE UPDATE debe rechazar REVOKED_BY_CORRECTION sin liberar clave activa") {
                    dao.updateStrict(
                        existingActiveDni.copy(
                            linkStatus = PatientIdentityLinkStatus.REVOKED_BY_CORRECTION.name
                            // activeTargetExclusivityKey dejado no nulo deliberadamente
                        )
                    )
                }
            }

            freshDb.close()
            migratedDb.close()
        } finally {
            deleteDatabaseArtifacts(freshFile)
            deleteDatabaseArtifacts(migratedFile)
        }
    }

    // =========================================================================
    // 3. CONCURRENCIA: REGISTROS PARALELOS SOBRE MISMO DNI Y MISMO CONTROL CRED
    // =========================================================================

    @Test
    fun concurrentIdentityRegistration_sameDniAndSameCredControlAcrossSubjects_allowsExactlyOneWinnerAndZeroDuplicates(): Unit = runBlocking {
        val db = createInMemoryV3Database()
        try {
            val cipher = createSeparatedCipherProvider()
            val repo = CredEdiPersistenceRepository(
                evaluationDao = db.evaluationDao(),
                cipherProvider = cipher,
                huancaEvaluationDao = db.huancaEvaluationDao(),
                patientIdentityLinkDao = db.patientIdentityLinkDao()
            )

            // 1. 10 corrutinas en paralelo intentando reclamar el mismo DNI para 10 sujetos distintos
            val subjectsForDni = List(10) { repo.generateNewPatientSubjectUuid() }
            val dniResults = coroutineScope {
                subjectsForDni.mapIndexed { idx, subj ->
                    async(Dispatchers.Default) {
                        repo.registerInitialOrSubsequentControlIdentityLinks(
                            patientSubjectUuid = subj,
                            linkedCredEvaluationUuid = "EVAL_CONCURRENT_DNI_$idx",
                            dniTrimmed = "77889900",
                            patientAliasSnapshot = "Paciente Concurrente $idx"
                        )
                    }
                }.awaitAll()
            }
            assertEquals("Exactamente 1 sujeto debe ganar el DNI concurrente", 1, dniResults.count { it is PatientIdentityLinkOperationResult.Success })
            assertEquals("Los 9 restantes deben recibir conflicto explícito", 9, dniResults.count { it is PatientIdentityLinkOperationResult.ConflictAlreadyAssignedToAnotherPatient })

            // 2. 10 corrutinas en paralelo intentando reclamar el mismo CRED_CONTROL_UUID
            val subjectsForCred = List(10) { repo.generateNewPatientSubjectUuid() }
            val sharedCredUuid = "EVAL_CONCURRENT_SHARED_CONTROL"
            val credResults = coroutineScope {
                subjectsForCred.mapIndexed { idx, subj ->
                    async(Dispatchers.Default) {
                        repo.registerInitialOrSubsequentControlIdentityLinks(
                            patientSubjectUuid = subj,
                            linkedCredEvaluationUuid = sharedCredUuid,
                            dniTrimmed = "",
                            patientAliasSnapshot = "Paciente Control Concurrente $idx"
                        )
                    }
                }.awaitAll()
            }
            assertEquals("Exactamente 1 sujeto debe ganar el control CRED concurrente", 1, credResults.count { it is PatientIdentityLinkOperationResult.Success })
            assertEquals("Los 9 restantes deben recibir conflicto explícito", 9, credResults.count { it is PatientIdentityLinkOperationResult.ConflictAlreadyAssignedToAnotherPatient })
        } finally {
            db.close()
        }
    }

    // =========================================================================
    // 4. PACIENTE SIN DNI CON 3 CONTROLES SUCESIVOS + DNI POSTERIOR + CORRECCIÓN
    //    TIPOGRÁFICA CON ROLLBACK ATÓMICO + INMUTABILIDAD + REAPERTURA
    // =========================================================================

    @Test
    fun patientWithoutDni_threeSuccessiveControls_posteriorDni_typoCorrectionAndAtomicRollback_persistsAcrossReopen(): Unit = runBlocking {
        val dbName = "test_multicontrol_lifecycle_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        val cipher = createSeparatedCipherProvider()

        try {
            val db = CredEdiDatabase.openFileBackedWithVerifiedMigration(context, dbName)
            val repo = CredEdiPersistenceRepository(
                evaluationDao = db.evaluationDao(),
                cipherProvider = cipher,
                huancaEvaluationDao = db.huancaEvaluationDao(),
                patientIdentityLinkDao = db.patientIdentityLinkDao()
            )
            val vm = CredEdiViewModel(
                persistenceRepository = repo,
                autoRestoreOnInit = false,
                autosaveDebounceMs = 0L,
                ioDispatcher = Dispatchers.Unconfined
            )

            // 1. Crear paciente A SIN DNI (identificación pendiente)
            val createA = vm.createNewPatientEvaluationWithIdentificationSuspend(
                fullName = "Mateo Quispe",
                dni = "",
                allowPendingIdentification = true
            )
            assertTrue(createA is NewEvaluationCreationResult.Success)
            val subjectMateo = vm.uiState.value.patientIdentification.patientSubjectUuid
            val eval1Uuid = vm.uiState.value.evaluationUuid
            val huanca1Uuid = vm.uiState.value.huancaSessionState.huancaEvaluationUuid
            assertNotNull("Nuevo paciente confirmado debe recibir patientSubjectUuid", subjectMateo)
            assertTrue(PatientSubjectIdGenerator.isValidPatientSubjectUuid(subjectMateo))
            assertNotEquals(subjectMateo, eval1Uuid)
            assertNotEquals(subjectMateo, huanca1Uuid)
            assertNotEquals(eval1Uuid, huanca1Uuid)

            vm.updateFechaNacimiento("01/01/2026")
            vm.updateFechaEvaluacion("01/03/2026")
            vm.selectHuancaMilestoneSource("H01", HuancaInformationSource.OBSERVACION_DIRECTA)
            vm.selectHuancaMilestoneRating("H01", HuancaMilestoneRating.SI)
            assertTrue(vm.saveCurrentEvaluationManuallySuspend() is SaveEvaluationResult.Success)
            // Guardar Huanca 1 como FINALIZADA (COMPLETED_READ_ONLY) para probar inmutabilidad bit-a-bit
            val finalizedHuanca1Res = repo.saveHuancaEvaluation(
                state = vm.uiState.value,
                requestedStatus = HuancaPersistenceStatus.COMPLETED_READ_ONLY,
                markAsActiveDraft = false
            )
            assertTrue(finalizedHuanca1Res is SaveHuancaEvaluationResult.Success)
            val finalizedHuanca1RowBefore = db.huancaEvaluationDao().getByUuid(huanca1Uuid)!!
            // Sincronizar el ViewModel al estado final de solo lectura recién guardado antes de iniciar Control 2
            assertTrue(vm.viewFinalizedHuancaEvaluationReadOnlySuspend(huanca1Uuid))
            assertTrue(vm.uiState.value.huancaSessionState.isReadOnlyConsultationMode)

            // 2. Control 2 del MISMO paciente (sin DNI todavía)
            val ctrl2Res = vm.startNewCredControlForSamePatientSuspend(fechaEvaluacion = "01/05/2026")
            assertTrue("Control 2 debe iniciar correctamente: $ctrl2Res", ctrl2Res is NewEvaluationCreationResult.Success)
            assertEquals("Control 2 debe conservar el mismo patientSubjectUuid", subjectMateo, vm.uiState.value.patientIdentification.patientSubjectUuid)
            val eval2Uuid = vm.uiState.value.evaluationUuid
            val huanca2Uuid = vm.uiState.value.huancaSessionState.huancaEvaluationUuid
            assertNotEquals(eval1Uuid, eval2Uuid)
            assertNotEquals(huanca1Uuid, huanca2Uuid)
            vm.selectHuancaMilestoneSource("H06", HuancaInformationSource.OBSERVACION_DIRECTA)
            vm.selectHuancaMilestoneRating("H06", HuancaMilestoneRating.SI)
            assertTrue(vm.saveCurrentHuancaEvaluationManuallySuspend() is SaveHuancaEvaluationResult.Success)
            assertEquals(2, vm.uiState.value.huancaSessionState.savedPatientHuancaHistory.size)

            // 3. Control 3 del MISMO paciente (sin DNI todavía)
            val ctrl3Res = vm.startNewCredControlForSamePatientSuspend(fechaEvaluacion = "01/07/2026")
            assertTrue(ctrl3Res is NewEvaluationCreationResult.Success)
            assertEquals("Control 3 debe conservar el mismo patientSubjectUuid", subjectMateo, vm.uiState.value.patientIdentification.patientSubjectUuid)
            val eval3Uuid = vm.uiState.value.evaluationUuid
            val huanca3Uuid = vm.uiState.value.huancaSessionState.huancaEvaluationUuid
            assertEquals(3, setOf(eval1Uuid, eval2Uuid, eval3Uuid).size)
            vm.selectHuancaMilestoneSource("H10", HuancaInformationSource.REPORTE_CUIDADOR)
            vm.selectHuancaCaregiverReliability("H10", HuancaCaregiverReportReliability.CONFIABLE)
            vm.selectHuancaMilestoneRating("H10", HuancaMilestoneRating.SI)
            assertTrue(vm.saveCurrentHuancaEvaluationManuallySuspend() is SaveHuancaEvaluationResult.Success)
            assertEquals(
                "Los 3 controles sin DNI deben aparecer unificados en el historial del paciente",
                setOf(huanca1Uuid, huanca2Uuid, huanca3Uuid),
                vm.uiState.value.huancaSessionState.savedPatientHuancaHistory.map { it.huancaEvaluationUuid }.toSet()
            )
            // También puede abrir en solo lectura la evaluación finalizada del Control 1 desde Control 3
            assertTrue(vm.viewFinalizedHuancaEvaluationReadOnlySuspend(huanca1Uuid))
            assertTrue(vm.uiState.value.huancaSessionState.isReadOnlyConsultationMode)
            assertTrue(vm.restoreHuancaEvaluationFromHistorySuspend(huanca3Uuid))

            // 4. Registro posterior de DNI "00451234" (conservando ceros iniciales)
            val posteriorDniRes = vm.confirmPosteriorDniRegistrationForSamePatientSuspend(
                newDniRaw = "00451234",
                professionalIdentifierOrRole = "LIC. ENF. ANA TORRES"
            )
            assertTrue("Registro posterior de DNI debe triunfar: $posteriorDniRes", posteriorDniRes is PatientIdentityLinkOperationResult.Success)
            assertEquals(subjectMateo, vm.uiState.value.patientIdentification.patientSubjectUuid)
            assertEquals("00451234", vm.uiState.value.patientIdentification.dniTrimmed)
            assertEquals(3, vm.uiState.value.huancaSessionState.savedPatientHuancaHistory.size)

            // 5. Registrar un segundo paciente (Paciente B con DNI "99887766") para probar colisión y rollback atómico
            val subjectB = repo.generateNewPatientSubjectUuid(setOf(subjectMateo!!))
            val linkB = repo.registerInitialOrSubsequentControlIdentityLinks(
                patientSubjectUuid = subjectB,
                linkedCredEvaluationUuid = "EVAL_PACIENTE_B_001",
                dniTrimmed = "99887766",
                patientAliasSnapshot = "Paciente B"
            )
            assertTrue(linkB is PatientIdentityLinkOperationResult.Success)

            // 6. Intentar corregir el DNI de Mateo a "99887766" (de Paciente B) -> DEBE FALLAR Y HACER ROLLBACK ATÓMICO
            val collisionTypoRes = vm.confirmDniTypoCorrectionForSamePatientSuspend(
                correctedDniRaw = "99887766",
                correctionNote = "Intento colisionante con Paciente B"
            )
            assertTrue(
                "Corregir a un DNI que ya pertenece a otro paciente debe retornar conflicto explícito",
                collisionTypoRes is PatientIdentityLinkOperationResult.ConflictAlreadyAssignedToAnotherPatient
            )
            assertEquals(
                "Ante colisión, el DNI en memoria debe conservarse intacto ('00451234')",
                "00451234",
                vm.uiState.value.patientIdentification.dniTrimmed
            )
            val activeDniAfterFailedSwap = repo.findActiveDniLinkRecord("00451234")
            assertNotNull("Tras rollback por colisión, el vínculo DNI previo '00451234' debe permanecer ACTIVO", activeDniAfterFailedSwap)
            assertEquals(subjectMateo, activeDniAfterFailedSwap!!.metadata.patientSubjectUuid)

            // 7. Corrección tipográfica válida del mismo paciente: "00451234" -> "00451235"
            val validTypoRes = vm.confirmDniTypoCorrectionForSamePatientSuspend(
                correctedDniRaw = "00451235",
                correctionNote = "Error de digitación en último dígito verificado en DNI físico"
            )
            assertTrue("Corrección tipográfica válida debe triunfar: $validTypoRes", validTypoRes is PatientIdentityLinkOperationResult.Success)
            assertEquals("00451235", vm.uiState.value.patientIdentification.dniTrimmed)
            assertEquals(subjectMateo, vm.uiState.value.patientIdentification.patientSubjectUuid)
            assertEquals(
                "Tras corregir el DNI, los 3 controles Huanca del paciente siguen intactos en su historial",
                setOf(huanca1Uuid, huanca2Uuid, huanca3Uuid),
                vm.uiState.value.huancaSessionState.savedPatientHuancaHistory.map { it.huancaEvaluationUuid }.toSet()
            )

            // Verificar auditoría de revocación del vínculo anterior
            val allMateoLinks = repo.listIdentityLinksForSubject(subjectMateo, includeRevoked = true)
            val revokedOldDni = allMateoLinks.firstOrNull {
                it.linkedIdentityType == PatientIdentityLinkType.DOCUMENT_DNI &&
                    it.linkStatus == PatientIdentityLinkStatus.REVOKED_BY_CORRECTION
            }
            val activeNewDni = allMateoLinks.firstOrNull {
                it.linkedIdentityType == PatientIdentityLinkType.DOCUMENT_DNI &&
                    it.linkStatus == PatientIdentityLinkStatus.ACTIVE
            }
            assertNotNull("El vínculo DNI anterior debe conservarse como REVOKED_BY_CORRECTION", revokedOldDni)
            assertNotNull("El nuevo vínculo DNI debe quedar ACTIVE", activeNewDni)
            assertEquals(activeNewDni!!.linkUuid, revokedOldDni!!.supersededByLinkUuid)
            assertNull("El DNI antiguo '00451234' ya no debe bloquear futuras altas legítimas", repo.findActiveDniLinkRecord("00451234"))

            // 8. Verificar INMUTABILIDAD BIT-A-BIT de la evaluación Huanca finalizada del Control 1
            val finalizedHuanca1RowAfter = db.huancaEvaluationDao().getByUuid(huanca1Uuid)!!
            assertEquals(finalizedHuanca1RowBefore.plaintextSha256, finalizedHuanca1RowAfter.plaintextSha256)
            assertEquals(finalizedHuanca1RowBefore.encryptedClinicalPayload, finalizedHuanca1RowAfter.encryptedClinicalPayload)
            assertEquals(finalizedHuanca1RowBefore.encryptedPatientHeader, finalizedHuanca1RowAfter.encryptedPatientHeader)
            assertEquals(finalizedHuanca1RowBefore.monotonicRevision, finalizedHuanca1RowAfter.monotonicRevision)

            // 9. Cerrar y reabrir base de datos + nuevo ViewModel: identidad estable e historial persisten
            db.close()
            val reopenedDb = CredEdiDatabase.openFileBackedWithVerifiedMigration(context, dbName)
            try {
                val reopenedRepo = CredEdiPersistenceRepository(
                    evaluationDao = reopenedDb.evaluationDao(),
                    cipherProvider = cipher,
                    huancaEvaluationDao = reopenedDb.huancaEvaluationDao(),
                    patientIdentityLinkDao = reopenedDb.patientIdentityLinkDao()
                )
                val reopenedVm = CredEdiViewModel(
                    persistenceRepository = reopenedRepo,
                    autoRestoreOnInit = true,
                    autosaveDebounceMs = 0L,
                    ioDispatcher = Dispatchers.Unconfined
                )
                assertEquals(subjectMateo, reopenedVm.uiState.value.patientIdentification.patientSubjectUuid)
                assertEquals("00451235", reopenedVm.uiState.value.patientIdentification.dniTrimmed)
                assertEquals(
                    setOf(huanca1Uuid, huanca2Uuid, huanca3Uuid),
                    reopenedVm.uiState.value.huancaSessionState.savedPatientHuancaHistory.map { it.huancaEvaluationUuid }.toSet()
                )
            } finally {
                reopenedDb.close()
            }
        } finally {
            deleteDatabaseArtifacts(dbFile)
        }
    }

    // =========================================================================
    // 5. DOS PACIENTES CON NOMBRES SIMILARES SIN DNI: AISLAMIENTO ESTRICTO
    // =========================================================================

    @Test
    fun twoPatientsWithSimilarNamesWithoutDni_remainStrictlyIsolated_zeroAutomaticMerging(): Unit = runBlocking {
        val db = createInMemoryV3Database()
        try {
            val cipher = createSeparatedCipherProvider()
            val repo = CredEdiPersistenceRepository(
                evaluationDao = db.evaluationDao(),
                cipherProvider = cipher,
                huancaEvaluationDao = db.huancaEvaluationDao(),
                patientIdentityLinkDao = db.patientIdentityLinkDao()
            )
            val vm = CredEdiViewModel(
                persistenceRepository = repo,
                autoRestoreOnInit = false,
                autosaveDebounceMs = 0L,
                ioDispatcher = Dispatchers.Unconfined
            )

            // Paciente 1 sin DNI
            assertTrue(
                vm.createNewPatientEvaluationWithIdentificationSuspend(
                    fullName = "Lucía Pérez Flores",
                    dni = "",
                    allowPendingIdentification = true
                ) is NewEvaluationCreationResult.Success
            )
            val subject1 = vm.uiState.value.patientIdentification.patientSubjectUuid!!
            vm.updateFechaNacimiento("01/02/2026")
            vm.updateFechaEvaluacion("01/04/2026")
            vm.selectHuancaMilestoneSource("H01", HuancaInformationSource.OBSERVACION_DIRECTA)
            vm.selectHuancaMilestoneRating("H01", HuancaMilestoneRating.SI)
            assertTrue(vm.saveCurrentHuancaEvaluationManuallySuspend() is SaveHuancaEvaluationResult.Success)
            val huancaP1Uuid = vm.uiState.value.huancaSessionState.huancaEvaluationUuid

            // Paciente 2 con nombre casi idéntico, misma fecha de nacimiento y sin DNI
            assertTrue(
                vm.createNewPatientEvaluationWithIdentificationSuspend(
                    fullName = "Lucia Perez Flores",
                    dni = "",
                    allowPendingIdentification = true,
                    forceDiscardHuancaIfNeeded = true
                ) is NewEvaluationCreationResult.Success
            )
            val subject2 = vm.uiState.value.patientIdentification.patientSubjectUuid!!
            assertNotEquals("Cada paciente nuevo debe recibir un patientSubjectUuid diferente", subject1, subject2)
            vm.updateFechaNacimiento("01/02/2026")
            vm.updateFechaEvaluacion("01/04/2026")
            vm.selectHuancaMilestoneSource("H01", HuancaInformationSource.OBSERVACION_DIRECTA)
            vm.selectHuancaMilestoneRating("H01", HuancaMilestoneRating.NO)
            assertTrue(vm.saveCurrentHuancaEvaluationManuallySuspend() is SaveHuancaEvaluationResult.Success)
            val huancaP2Uuid = vm.uiState.value.huancaSessionState.huancaEvaluationUuid

            // Verificar aislamiento absoluto: Paciente 2 solo ve su propia evaluación
            val historyP2 = vm.uiState.value.huancaSessionState.savedPatientHuancaHistory
            assertEquals(listOf(huancaP2Uuid), historyP2.map { it.huancaEvaluationUuid })
            assertFalse("Jamás debe mezclarse el historial por similitud de nombres", historyP2.any { it.huancaEvaluationUuid == huancaP1Uuid })

            // Intentar abrir la evaluación de Paciente 1 desde el expediente de Paciente 2 -> RECHAZADO
            val crossPatientOpen = vm.restoreHuancaEvaluationFromHistorySuspend(huancaP1Uuid)
            assertFalse("Debe bloquearse la apertura de evaluaciones de otro paciente", crossPatientOpen)
        } finally {
            db.close()
        }
    }

    // =========================================================================
    // 6. VINCULACIÓN EXPLÍCITA HISTÓRICA, AAD POR COLUMNA ANTI-INTERCAMBIO Y
    //    REVOCACIÓN DOCUMENTADA POR CORRECCIÓN
    // =========================================================================

    @Test
    fun explicitHistoricalControlLinking_fieldScopedAadAntiTamper_andDocumentedRevocationWithReassignment(): Unit = runBlocking {
        val db = createInMemoryV3Database()
        try {
            val cipher = createSeparatedCipherProvider()
            val repo = CredEdiPersistenceRepository(
                evaluationDao = db.evaluationDao(),
                cipherProvider = cipher,
                huancaEvaluationDao = db.huancaEvaluationDao(),
                patientIdentityLinkDao = db.patientIdentityLinkDao()
            )

            // 1. Insertar un control histórico legado sin DNI y sin patientSubjectUuid (con Huanca finalizada)
            val legacyCredUuid = "EVAL_LEGACY_SIN_DNI_100"
            val legacyState = CredEdiUiState(
                evaluationUuid = legacyCredUuid,
                patientIdentification = PatientIdentificationData(
                    patientIdentifierOrAlias = "Camila Rojas (Registro antiguo)",
                    clinicalRecordCode = "",
                    patientSubjectUuid = null
                ),
                fechaNacimiento = "15/01/2026",
                fechaEvaluacion = "15/03/2026"
            )
            assertTrue(repo.saveEvaluation(legacyState, requestedStatus = EvaluationPersistenceStatus.INCOMPLETE, markAsActiveDraft = false) is SaveEvaluationResult.Success)
            val legacyHuancaRes = repo.saveHuancaEvaluation(
                state = legacyState,
                requestedStatus = HuancaPersistenceStatus.COMPLETED_READ_ONLY,
                markAsActiveDraft = false
            )
            assertTrue(legacyHuancaRes is SaveHuancaEvaluationResult.Success)
            val legacyHuancaUuid = legacyState.huancaSessionState.huancaEvaluationUuid
            val legacyHuancaEntityBefore = db.huancaEvaluationDao().getByUuid(legacyHuancaUuid)!!

            // 2. Crear Paciente A en ViewModel: el control histórico legado permanece AISLADO antes de confirmación
            val vm = CredEdiViewModel(
                persistenceRepository = repo,
                autoRestoreOnInit = false,
                autosaveDebounceMs = 0L,
                ioDispatcher = Dispatchers.Unconfined
            )
            assertTrue(
                vm.createNewPatientEvaluationWithIdentificationSuspend(
                    fullName = "Camila Rojas",
                    dni = "33445566",
                    allowPendingIdentification = false
                ) is NewEvaluationCreationResult.Success
            )
            val subjectA = vm.uiState.value.patientIdentification.patientSubjectUuid!!
            assertTrue(
                "Un control legado sin DNI no debe unirse automáticamente al paciente activo",
                vm.uiState.value.huancaSessionState.savedPatientHuancaHistory.none { it.huancaEvaluationUuid == legacyHuancaUuid }
            )

            // 3. Vinculación explícita confirmada por profesional
            val explicitLinkRes = vm.linkHistoricalControlWithoutDniExplicitlySuspend(
                targetCredEvaluationUuid = legacyCredUuid,
                professionalIdentifierOrRole = "LIC. ENF. MARIA RIOS",
                confirmationDescription = "Verificado con carné CRED físico en consultorio"
            )
            assertTrue(explicitLinkRes is PatientIdentityLinkOperationResult.Success)
            val createdLinkUuid = (explicitLinkRes as PatientIdentityLinkOperationResult.Success).linkUuid

            // Ahora sí aparece en el historial de Paciente A y puede consultarse en solo lectura
            assertTrue(vm.uiState.value.huancaSessionState.savedPatientHuancaHistory.any { it.huancaEvaluationUuid == legacyHuancaUuid })
            assertTrue(vm.viewFinalizedHuancaEvaluationReadOnlySuspend(legacyHuancaUuid))

            // Verificar auditoría cifrada e INMUTABILIDAD del registro clínico finalizado
            val linkEntity = db.patientIdentityLinkDao().getByLinkUuid(createdLinkUuid)!!
            val decodedLink = repo.decryptAndVerifyIdentityLink(linkEntity)
            assertEquals("LIC. ENF. MARIA RIOS", decodedLink.audit.professionalIdentifierOrRole)
            assertEquals(PatientIdentityLinkReason.EXPLICIT_HISTORICAL_CONTROL_LINK_CONFIRMED, decodedLink.audit.linkReasonCode)
            assertTrue(decodedLink.audit.confirmedAtEpochMillis > 0L)

            val legacyHuancaEntityAfter = db.huancaEvaluationDao().getByUuid(legacyHuancaUuid)!!
            assertEquals(legacyHuancaEntityBefore.plaintextSha256, legacyHuancaEntityAfter.plaintextSha256)
            assertEquals(legacyHuancaEntityBefore.encryptedClinicalPayload, legacyHuancaEntityAfter.encryptedClinicalPayload)
            assertEquals(legacyHuancaEntityBefore.encryptedPatientHeader, legacyHuancaEntityAfter.encryptedPatientHeader)

            // 4. Prueba de AAD diferenciado por columna: intercambiar encrypted_link_metadata y encrypted_confirmation_audit DEBE FALLAR
            val swappedColumnsEntity = linkEntity.copy(
                encryptedLinkMetadata = linkEntity.encryptedConfirmationAudit,
                encryptedConfirmationAudit = linkEntity.encryptedLinkMetadata
            )
            var tamperRejected = false
            try {
                repo.decryptAndVerifyIdentityLink(swappedColumnsEntity)
            } catch (_: GeneralSecurityException) {
                tamperRejected = true
            }
            assertTrue(
                "El AAD diferenciado por tabla/fila/columna debe rechazar el intercambio de ciphertexts entre columnas de la misma fila",
                tamperRejected
            )

            // 5. Bloqueo de asignación concurrente/posterior del mismo control a Paciente B mientras siga ACTIVO en A
            val subjectB = repo.generateNewPatientSubjectUuid(setOf(subjectA))
            val conflictOnB = repo.linkHistoricalCredControlExplicitlyToPatient(
                patientSubjectUuid = subjectB,
                targetCredEvaluationUuid = legacyCredUuid
            )
            assertTrue(conflictOnB is PatientIdentityLinkOperationResult.ConflictAlreadyAssignedToAnotherPatient)

            // 6. Revocación explícita por corrección -> libera exclusividad y conserva fila de auditoría
            val revokeRes = vm.revokeIdentityLinkByCorrectionSuspend(
                linkUuid = createdLinkUuid,
                revocationNote = "Error de vinculación: correspondía a otro menor homónimo",
                professionalIdentifierOrRole = "LIC. ENF. MARIA RIOS"
            )
            assertTrue(revokeRes is PatientIdentityLinkOperationResult.Success)
            val revokedRow = db.patientIdentityLinkDao().getByLinkUuid(createdLinkUuid)!!
            assertEquals(PatientIdentityLinkStatus.REVOKED_BY_CORRECTION.name, revokedRow.linkStatus)
            assertNull("La revocación debe liberar active_target_exclusivity_key (NULL)", revokedRow.activeTargetExclusivityKey)
            assertNull("La revocación debe liberar active_cred_eval_exclusivity_key (NULL)", revokedRow.activeCredEvalExclusivityKey)
            val decodedRevoked = repo.decryptAndVerifyIdentityLink(revokedRow)
            assertEquals("Error de vinculación: correspondía a otro menor homónimo", decodedRevoked.audit.revocationNote)

            // El control histórico ya no aparece en Paciente A, pero sigue existiendo en persisted_huanca_evaluations
            assertTrue(vm.uiState.value.huancaSessionState.savedPatientHuancaHistory.none { it.huancaEvaluationUuid == legacyHuancaUuid })
            assertNotNull(db.huancaEvaluationDao().getByUuid(legacyHuancaUuid))

            // Y ahora sí puede reasociarse válidamente a Paciente B
            val reassignToB = repo.linkHistoricalCredControlExplicitlyToPatient(
                patientSubjectUuid = subjectB,
                targetCredEvaluationUuid = legacyCredUuid,
                professionalIdentifierOrRole = "LIC. ENF. MARIA RIOS"
            )
            assertTrue("Tras revocar el vínculo erróneo, la reasignación válida a Paciente B debe triunfar", reassignToB is PatientIdentityLinkOperationResult.Success)
        } finally {
            db.close()
        }
    }

    // =========================================================================
    // 7. MIGRACIÓN REAL EN DISCO Room v2 -> v3 + RESPALDO VERIFICADO + PROTECCIÓN
    //    CONTRA SOBRESCRITURAS Y RECUPERACIÓN FORENSE EXPLÍCITA
    // =========================================================================

    @Test
    fun realRoomV2ToV3MigrationOnDisk_verifiesV2Backup_preservesAllEdiAndHuancaRecords_andProtectsAgainstDangerousRestores(): Unit = runBlocking {
        val dbName = "test_real_v2_to_v3_migration_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        val cipher = createSeparatedCipherProvider()

        try {
            // 1. Construir una base SQLite Room v2 real en disco con evaluaciones EDI y Huanca (con DNI y sin DNI)
            val seeded = createSampleV2DatabaseOnDisk(dbFile, cipher = cipher)

            // Verificar también explícitamente protección de base v2 sana contra respaldo v1
            val v1DummyBackup = File(dbFile.parentFile, "${dbFile.name}${CredEdiDatabaseMigrationAndBackupManager.BACKUP_SUFFIX}")
            createMinimalHealthyV1File(v1DummyBackup)
            val rejectedV1OverV2 = CredEdiDatabaseMigrationAndBackupManager.restoreFromVerifiedBackupIfPresent(
                targetDbFile = dbFile,
                backupFile = v1DummyBackup
            )
            assertFalse(rejectedV1OverV2)
            assertEquals(
                BackupRestoreOutcome.REJECTED_HEALTHY_V2_DATABASE,
                CredEdiDatabaseMigrationAndBackupManager.lastRestoreAttemptReport?.outcome
            )
            v1DummyBackup.delete()

            // 2. Ejecutar apertura real con respaldo verificable v2 (.v2_verified_backup) + MIGRATION_2_3
            val migratedDb = CredEdiDatabase.openFileBackedWithVerifiedMigration(context, dbName)

            val backupReport = CredEdiDatabaseMigrationAndBackupManager.lastV2BackupVerificationReport
            assertNotNull("Debe generarse informe de respaldo verificado previo a MIGRATION_2_3", backupReport)
            assertTrue("El respaldo v2 previo debe quedar verificado", backupReport!!.isVerified)
            assertEquals(2, backupReport.sourceSchemaVersion)
            assertEquals(2, backupReport.backupSchemaVersion)
            assertEquals("ok", backupReport.integrityCheckResult.lowercase())
            assertEquals(2, backupReport.sourceEdiEvaluationCount)
            assertEquals(2, backupReport.backupEdiEvaluationCount)
            assertEquals(2, backupReport.sourceHuancaEvaluationCount)
            assertEquals(2, backupReport.backupHuancaEvaluationCount)
            assertEquals(seeded.ediShaMap.mapValues { "${it.value}@1" }, backupReport.verifiedEvaluationSha256Map)
            assertEquals(seeded.huancaShaMap.mapValues { "${it.value}@1" }, backupReport.verifiedHuancaSha256Map)

            val v2BackupFile = File(backupReport.backupDatabasePath)
            assertTrue(v2BackupFile.exists())

            // 3. Verificar recuperación íntegra de todos los registros EDI y Huanca (con DNI y sin DNI) en v3
            val repo = CredEdiPersistenceRepository(
                evaluationDao = migratedDb.evaluationDao(),
                cipherProvider = cipher,
                huancaEvaluationDao = migratedDb.huancaEvaluationDao(),
                patientIdentityLinkDao = migratedDb.patientIdentityLinkDao()
            )
            val loadedEdiDni = repo.loadEvaluationByUuid(seeded.ediDniUuid)
            assertTrue(loadedEdiDni is LoadEvaluationResult.Success)
            assertNull(
                "Registro migrado desde v2 no debe recibir patientSubjectUuid inventado",
                (loadedEdiDni as LoadEvaluationResult.Success).record.restoredUiState.patientIdentification.patientSubjectUuid
            )
            val loadedEdiNoDni = repo.loadEvaluationByUuid(seeded.ediNoDniUuid)
            assertTrue(loadedEdiNoDni is LoadEvaluationResult.Success)

            val loadedHuancaDni = repo.loadHuancaEvaluationByUuid(seeded.huancaDniUuid)
            assertTrue(loadedHuancaDni is LoadHuancaEvaluationResult.Success)
            assertEquals(
                seeded.huancaShaMap[seeded.huancaDniUuid],
                (loadedHuancaDni as LoadHuancaEvaluationResult.Success).record.plaintextSha256
            )
            val loadedHuancaNoDni = repo.loadHuancaEvaluationByUuid(seeded.huancaNoDniUuid)
            assertTrue(loadedHuancaNoDni is LoadHuancaEvaluationResult.Success)

            // Las consultas por paciente en v3 recuperan los registros v2 usando los HMAC compatibles
            val summariesByDni = repo.listSavedHuancaSummariesForPatient(
                linkedCredEvaluationUuid = "EVAL_NUEVO_CONTROL_DNI",
                dniTrimmed = "12345678",
                patientSubjectUuid = null
            )
            assertEquals(listOf(seeded.huancaDniUuid), summariesByDni.map { it.huancaEvaluationUuid })

            val summariesNoDni = repo.listSavedHuancaSummariesForPatient(
                linkedCredEvaluationUuid = seeded.ediNoDniUuid,
                dniTrimmed = "",
                patientSubjectUuid = null
            )
            assertEquals(listOf(seeded.huancaNoDniUuid), summariesNoDni.map { it.huancaEvaluationUuid })

            migratedDb.close()

            // 4. Intentar sobrescribir la base migrada SANA (v4) con el respaldo v2 -> DEBE SER RECHAZADO
            val rejectedV2OverHealthyV4 = CredEdiDatabaseMigrationAndBackupManager.restoreFromVerifiedV2BackupIfPresent(
                targetDbFile = dbFile,
                backupFile = v2BackupFile
            )
            assertFalse("Jamás debe sobrescribirse una base v3/v4 sana con un respaldo v2", rejectedV2OverHealthyV4)
            assertEquals(
                BackupRestoreOutcome.REJECTED_HEALTHY_V4_DATABASE,
                CredEdiDatabaseMigrationAndBackupManager.lastRestoreAttemptReport?.outcome
            )

            // 5. Simular daño estructural real en la cabecera B-tree de la página 1 (offset 100, preservando bytes 0..99 con user_version=4)
            RandomAccessFile(dbFile, "rw").use { raf ->
                assertTrue(raf.length() > 256L)
                raf.seek(100L)
                raf.write(ByteArray(64) { 0x6A.toByte() })
                raf.fd.sync()
            }
            val damagedV3Snapshot = dbFile.readBytes()

            val blockedAutoRestore = CredEdiDatabaseMigrationAndBackupManager.restoreFromVerifiedV2BackupIfPresent(
                targetDbFile = dbFile,
                backupFile = v2BackupFile
            )
            assertFalse("Prohibido restaurar automáticamente respaldo v2 sobre base v3/v4 dañada", blockedAutoRestore)
            assertEquals(
                BackupRestoreOutcome.BLOCKED_DAMAGED_V4_REQUIRES_EXPLICIT_RECOVERY,
                CredEdiDatabaseMigrationAndBackupManager.lastRestoreAttemptReport?.outcome
            )
            assertTrue(
                "Los bytes de la base v3 dañada deben permanecer intactos en disco",
                damagedV3Snapshot.contentEquals(dbFile.readBytes())
            )

            // Token inválido -> rechazado
            val badTokenReport = CredEdiDatabaseMigrationAndBackupManager.executeExplicitVerifiedV2RecoveryAfterForensicPreservation(
                targetDbFile = dbFile,
                backupFile = v2BackupFile,
                explicitConfirmationToken = "INVALID_TOKEN"
            )
            assertFalse(badTokenReport.restored)
            assertTrue(damagedV3Snapshot.contentEquals(dbFile.readBytes()))

            // Token válido -> preserva .v3_forensic_preserved y restaura respaldo v2 íntegro
            val explicitV2Recovery = CredEdiDatabaseMigrationAndBackupManager.executeExplicitVerifiedV2RecoveryAfterForensicPreservation(
                targetDbFile = dbFile,
                backupFile = v2BackupFile,
                explicitConfirmationToken = CredEdiDatabaseMigrationAndBackupManager.EXPLICIT_V2_RECOVERY_CONFIRMATION_TOKEN
            )
            assertTrue(explicitV2Recovery.restored)
            assertEquals(BackupRestoreOutcome.RESTORED_V2_AFTER_EXPLICIT_FORENSIC_PRESERVATION, explicitV2Recovery.outcome)
            val forensicV3File = File(explicitV2Recovery.forensicPreservedDatabasePath!!)
            assertTrue(forensicV3File.exists())
            assertTrue(damagedV3Snapshot.contentEquals(forensicV3File.readBytes()))
        } finally {
            deleteDatabaseArtifacts(dbFile)
        }
    }

    // =========================================================================
    // 8. COMPATIBILIDAD CRIPTOGRÁFICA, CLAVES SEPARADAS Y COMPORTAMIENTO LEGADO JVM
    // =========================================================================

    @Test
    fun cryptographicKeySeparationAndLegacyV2JvmBehavior_documentedAndVerified() {
        // 1. Verificar aliases de producción AndroidKeyStore y constantes de formato HMAC v2 intactas
        assertEquals("cred_edi_clinical_master_key_v1", CredEdiCryptoManager.DEFAULT_KEYSTORE_ALIAS)
        assertEquals("cred_edi_huanca_patient_index_hmac_key_v1", CredEdiCryptoManager.DEFAULT_PATIENT_INDEX_HMAC_KEYSTORE_ALIAS)
        assertEquals("HUANCA_PATIENT_INDEX_V1", CredEdiCryptoManager.PATIENT_INDEX_HMAC_DOMAIN)
        assertEquals("hmac_v1:", CredEdiCryptoManager.PATIENT_HMAC_PREFIX)

        val sharedAesKey = CredEdiCryptoManager.generateRandom256BitAesKey()
        val independentHmacKey = CredEdiCryptoManager.generateRandom256BitHmacKey()
        assertFalse(
            "La clave AES-256-GCM y la clave HMAC-SHA256 deben ser material criptográfico independiente",
            sharedAesKey.encoded.contentEquals(independentHmacKey.encoded)
        )

        val separatedProvider = JvmAesGcmCipherProvider(
            aesSecretKey = sharedAesKey,
            hmacSecretKey = independentHmacKey
        )
        val legacySharedProvider = JvmAesGcmCipherProvider.createLegacyV2SharedKeyForTesting(sharedAesKey)

        // 2. El cifrado AES-256-GCM con la misma clave AES es totalmente interoperable
        val aad = CredEdiCryptoManager.buildFieldScopedAad(
            PersistedPatientIdentityLinkEntity.TABLE_NAME,
            "LINK_TEST_1",
            PersistedPatientIdentityLinkEntity.COL_ENCRYPTED_LINK_METADATA
        )
        val ciphertext = legacySharedProvider.encrypt("carga_clinica".toByteArray(StandardCharsets.UTF_8), aad)
        assertEquals("carga_clinica", String(separatedProvider.decrypt(ciphertext, aad), StandardCharsets.UTF_8))

        // 3. Jamás es SHA-256 directo del DNI y cumple formato hmac_v1:
        val dniHmacSeparated = separatedProvider.computePatientIdentityHmac("DNI:00451234")
        val dniHmacLegacyShared = legacySharedProvider.computePatientIdentityHmac("DNI:00451234")
        val rawSha256 = CredEdiCryptoManager.sha256Hex("00451234")
        assertTrue(dniHmacSeparated.startsWith("hmac_v1:"))
        assertFalse(dniHmacSeparated.contains(rawSha256))
        assertFalse(dniHmacSeparated.contains("00451234"))

        // 4. Documentación comprobable del comportamiento legado JVM:
        //    En pruebas JVM v2 donde se reutilizaba la clave AES para HMAC, cambiar a una clave HMAC
        //    independiente produce un índice distinto (en producción AndroidKeyStore el alias HMAC
        //    cred_edi_huanca_patient_index_hmac_key_v1 YA era independiente en v2 y persiste sin cambios).
        assertNotEquals(
            "Una clave HMAC independiente debe derivar un tag diferente al de reutilizar la clave AES",
            dniHmacLegacyShared,
            dniHmacSeparated
        )
    }

    // =========================================================================
    // HELPERS DE CONSTRUCCIÓN Y VERIFICACIÓN
    // =========================================================================

    private data class SeededV2DatabaseInfo(
        val ediDniUuid: String,
        val ediNoDniUuid: String,
        val huancaDniUuid: String,
        val huancaNoDniUuid: String,
        val ediShaMap: Map<String, String>,
        val huancaShaMap: Map<String, String>
    )

    private fun createSampleV2DatabaseOnDisk(
        dbFile: File,
        cipher: JvmAesGcmCipherProvider
    ): SeededV2DatabaseInfo {
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()

        val ediDniUuid = "EVAL_V2_WITH_DNI_001"
        val ediNoDniUuid = "EVAL_V2_NO_DNI_002"
        val stateWithDni = CredEdiUiState(
            evaluationUuid = ediDniUuid,
            patientIdentification = PatientIdentificationData(
                patientIdentifierOrAlias = "Paciente V2 Con DNI",
                clinicalRecordCode = "12345678",
                patientSubjectUuid = null
            ),
            fechaNacimiento = "01/01/2026",
            fechaEvaluacion = "01/04/2026",
            esPrematuro = false,
            ediBirthMaturityCondition = EdiBirthMaturityCondition.CONFIRMED_TERM
        )
        val stateWithoutDni = CredEdiUiState(
            evaluationUuid = ediNoDniUuid,
            patientIdentification = PatientIdentificationData(
                patientIdentifierOrAlias = "Paciente V2 Sin DNI",
                clinicalRecordCode = "",
                patientSubjectUuid = null
            ),
            fechaNacimiento = "10/01/2026",
            fechaEvaluacion = "10/04/2026",
            esPrematuro = false,
            ediBirthMaturityCondition = EdiBirthMaturityCondition.CONFIRMED_TERM
        )

        val ediShaMap = linkedMapOf<String, String>()
        val huancaShaMap = linkedMapOf<String, String>()

        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { sqliteDb ->
            // Esquema exacto Room v1 + MIGRATION_1_2 -> user_version = 2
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
            sqliteDb.execSQL("CREATE INDEX IF NOT EXISTS `index_persisted_evaluations_is_active_draft` ON `persisted_evaluations` (`is_active_draft`)")
            sqliteDb.execSQL("CREATE INDEX IF NOT EXISTS `index_persisted_evaluations_status` ON `persisted_evaluations` (`status`)")
            sqliteDb.execSQL("CREATE INDEX IF NOT EXISTS `index_persisted_evaluations_updated_at_epoch_millis` ON `persisted_evaluations` (`updated_at_epoch_millis`)")

            sqliteDb.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `persisted_huanca_evaluations` (
                    `huanca_evaluation_uuid` TEXT NOT NULL,
                    `linked_cred_evaluation_uuid` TEXT NOT NULL,
                    `patient_identity_hmac` TEXT NOT NULL,
                    `schema_version` INTEGER NOT NULL,
                    `status` TEXT NOT NULL,
                    `is_active_draft` INTEGER NOT NULL,
                    `pauta_age_column_code` TEXT NOT NULL,
                    `pauta_status_category` TEXT NOT NULL,
                    `evaluated_milestones_count` INTEGER NOT NULL,
                    `applicable_milestones_count` INTEGER NOT NULL,
                    `achieved_milestones_count` INTEGER NOT NULL,
                    `not_achieved_milestones_count` INTEGER NOT NULL,
                    `has_initial_questions_alert` INTEGER NOT NULL,
                    `created_at_epoch_millis` INTEGER NOT NULL,
                    `updated_at_epoch_millis` INTEGER NOT NULL,
                    `monotonic_revision` INTEGER NOT NULL,
                    `encrypted_patient_header` TEXT NOT NULL,
                    `encrypted_clinical_payload` TEXT NOT NULL,
                    `plaintext_sha256` TEXT NOT NULL,
                    PRIMARY KEY(`huanca_evaluation_uuid`)
                )
                """.trimIndent()
            )
            sqliteDb.execSQL("CREATE INDEX IF NOT EXISTS `index_persisted_huanca_evaluations_patient_identity_hmac` ON `persisted_huanca_evaluations` (`patient_identity_hmac`)")
            sqliteDb.execSQL("CREATE INDEX IF NOT EXISTS `index_persisted_huanca_evaluations_linked_cred_evaluation_uuid` ON `persisted_huanca_evaluations` (`linked_cred_evaluation_uuid`)")
            sqliteDb.execSQL("CREATE INDEX IF NOT EXISTS `index_persisted_huanca_evaluations_is_active_draft` ON `persisted_huanca_evaluations` (`is_active_draft`)")
            sqliteDb.execSQL("CREATE INDEX IF NOT EXISTS `index_persisted_huanca_evaluations_status` ON `persisted_huanca_evaluations` (`status`)")
            sqliteDb.execSQL("CREATE INDEX IF NOT EXISTS `index_persisted_huanca_evaluations_updated_at_epoch_millis` ON `persisted_huanca_evaluations` (`updated_at_epoch_millis`)")

            for ((idx, st) in listOf(stateWithDni, stateWithoutDni).withIndex()) {
                val now = 1700001000000L + idx * 1000L
                val ediHeaderJson = CredEdiClinicalSnapshotCodec.encodePatientHeaderToJson(st)
                val ediPayloadJson = CredEdiClinicalSnapshotCodec.encodeStateToJson(st, now)
                val ediSha = CredEdiCryptoManager.sha256Hex(ediPayloadJson)
                val ediAad = st.evaluationUuid.toByteArray(StandardCharsets.UTF_8)
                ediShaMap[st.evaluationUuid] = ediSha

                sqliteDb.execSQL(
                    """
                    INSERT INTO `persisted_evaluations` VALUES (
                        ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?
                    )
                    """.trimIndent(),
                    arrayOf<Any>(
                        st.evaluationUuid,
                        CredEdiClinicalSnapshotCodec.CURRENT_SCHEMA_VERSION,
                        EvaluationPersistenceStatus.INCOMPLETE.name,
                        if (idx == 0) 1 else 0,
                        1,
                        "VERDE",
                        0,
                        0,
                        10,
                        0,
                        now,
                        now,
                        1L,
                        cipher.encrypt(ediHeaderJson.toByteArray(StandardCharsets.UTF_8), ediAad),
                        cipher.encrypt(ediPayloadJson.toByteArray(StandardCharsets.UTF_8), ediAad),
                        ediSha
                    )
                )

                val pauta = HuancaOfficialCatalog.selectPautaForState(st)
                val progress = st.huancaSessionState.computeProgressSummary(pauta.pautaOficial)
                val huancaUuid = st.huancaSessionState.huancaEvaluationUuid
                val huancaHeaderJson = HuancaClinicalSnapshotCodec.encodeHuancaPatientHeaderToJson(st, pauta, progress)
                val huancaPayloadJson = HuancaClinicalSnapshotCodec.encodeHuancaSessionToJson(st, pauta, now)
                val huancaSha = CredEdiCryptoManager.sha256Hex(huancaPayloadJson)
                val huancaAad = huancaUuid.toByteArray(StandardCharsets.UTF_8)
                val canonicalKey = if (st.patientIdentification.dniTrimmed.length == 8) {
                    "DNI:${st.patientIdentification.dniTrimmed}"
                } else {
                    "CRED_UUID:${st.evaluationUuid}"
                }
                val hmac = cipher.computePatientIdentityHmac(canonicalKey)
                huancaShaMap[huancaUuid] = huancaSha

                sqliteDb.execSQL(
                    """
                    INSERT INTO `persisted_huanca_evaluations` VALUES (
                        ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?
                    )
                    """.trimIndent(),
                    arrayOf<Any>(
                        huancaUuid,
                        st.evaluationUuid,
                        hmac,
                        HuancaClinicalSnapshotCodec.CURRENT_SCHEMA_VERSION,
                        HuancaPersistenceStatus.DRAFT.name,
                        if (idx == 0) 1 else 0,
                        pauta.pautaOficial?.name ?: "NONE",
                        pauta.category.name,
                        progress.evaluatedCount,
                        progress.totalApplicableCount,
                        progress.achievedCount,
                        progress.notAchievedCount,
                        0,
                        now,
                        now,
                        1L,
                        cipher.encrypt(huancaHeaderJson.toByteArray(StandardCharsets.UTF_8), huancaAad),
                        cipher.encrypt(huancaPayloadJson.toByteArray(StandardCharsets.UTF_8), huancaAad),
                        huancaSha
                    )
                )
            }
            sqliteDb.version = 2
        }

        return SeededV2DatabaseInfo(
            ediDniUuid = ediDniUuid,
            ediNoDniUuid = ediNoDniUuid,
            huancaDniUuid = stateWithDni.huancaSessionState.huancaEvaluationUuid,
            huancaNoDniUuid = stateWithoutDni.huancaSessionState.huancaEvaluationUuid,
            ediShaMap = ediShaMap,
            huancaShaMap = huancaShaMap
        )
    }

    private fun createMinimalHealthyV1File(file: File) {
        file.parentFile?.mkdirs()
        if (file.exists()) file.delete()
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL("CREATE TABLE IF NOT EXISTS `persisted_evaluations` (`evaluation_uuid` TEXT PRIMARY KEY NOT NULL)")
            db.version = 1
        }
    }

    private fun readSqliteMasterObjects(
        db: CredEdiDatabase,
        type: String,
        tableName: String
    ): Map<String, String> {
        val result = linkedMapOf<String, String>()
        db.openHelper.readableDatabase.query(
            "SELECT name, sql FROM sqlite_master WHERE type = ? AND tbl_name = ? AND sql IS NOT NULL",
            arrayOf(type, tableName)
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result[cursor.getString(0)] = cursor.getString(1)
            }
        }
        return result
    }

    private fun buildRawLinkEntity(
        subjectHmac: String,
        type: PatientIdentityLinkType,
        targetKeyHmac: String,
        linkedCredUuid: String,
        status: PatientIdentityLinkStatus,
        activeTargetKey: String?,
        activeCredKey: String?
    ): PersistedPatientIdentityLinkEntity = PersistedPatientIdentityLinkEntity(
        linkUuid = PersistedPatientIdentityLinkEntity.generateNewLinkUuid(),
        patientSubjectHmac = subjectHmac,
        linkedIdentityType = type.name,
        linkedIdentityKeyHmac = targetKeyHmac,
        linkedCredEvaluationUuid = linkedCredUuid,
        linkStatus = status.name,
        linkReasonCode = PatientIdentityLinkReason.INITIAL_PATIENT_REGISTRATION.name,
        activeTargetExclusivityKey = activeTargetKey,
        activeCredEvalExclusivityKey = activeCredKey,
        supersededByLinkUuid = null,
        createdAtEpochMillis = 1700000000000L,
        updatedAtEpochMillis = 1700000000000L,
        monotonicRevision = 1L,
        encryptedLinkMetadata = "v1:dummy_meta",
        encryptedConfirmationAudit = "v1:dummy_audit",
        plaintextSha256 = "dummy_sha"
    )

    private suspend fun assertThrowsConstraint(label: String, block: suspend () -> Unit) {
        var threw = false
        try {
            block()
        } catch (_: SQLiteConstraintException) {
            threw = true
        }
        assertTrue("Se esperaba SQLiteConstraintException para: $label", threw)
    }

    private fun deleteDatabaseArtifacts(dbFile: File) {
        val parent = dbFile.parentFile ?: return
        val base = dbFile.name
        listOf(
            dbFile,
            File(parent, "$base-wal"),
            File(parent, "$base-shm"),
            File(parent, "$base${CredEdiDatabaseMigrationAndBackupManager.BACKUP_SUFFIX}"),
            File(parent, "$base${CredEdiDatabaseMigrationAndBackupManager.BACKUP_V2_SUFFIX}"),
            File(parent, "$base${CredEdiDatabaseMigrationAndBackupManager.FORENSIC_V2_PRESERVED_SUFFIX}"),
            File(parent, "$base${CredEdiDatabaseMigrationAndBackupManager.FORENSIC_V2_PRESERVED_SUFFIX}-wal"),
            File(parent, "$base${CredEdiDatabaseMigrationAndBackupManager.FORENSIC_V2_PRESERVED_SUFFIX}-shm"),
            File(parent, "$base${CredEdiDatabaseMigrationAndBackupManager.FORENSIC_V3_PRESERVED_SUFFIX}"),
            File(parent, "$base${CredEdiDatabaseMigrationAndBackupManager.FORENSIC_V3_PRESERVED_SUFFIX}-wal"),
            File(parent, "$base${CredEdiDatabaseMigrationAndBackupManager.FORENSIC_V3_PRESERVED_SUFFIX}-shm")
        ).forEach { if (it.exists()) it.delete() }
    }
}
