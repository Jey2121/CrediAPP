package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.example.model.CredEdiUiState
import com.example.model.EdiBirthMaturityCondition
import com.example.model.EdiItemResponse
import com.example.model.EdiOfficialCatalog
import com.example.model.EdiPhase1SessionManager
import com.example.model.EvaluationPersistenceStatus
import com.example.model.HuancaInformationSource
import com.example.model.HuancaMilestoneEvaluationRecord
import com.example.model.HuancaMilestoneRating
import com.example.model.HuancaOfficialCatalog
import com.example.model.HuancaPersistenceStatus
import com.example.model.PatientIdentificationData
import com.example.model.PatientSubjectIdGenerator
import com.example.model.SexoBiologico
import com.example.persistence.ActivePatientLookupResult
import com.example.persistence.CreatePatientMasterRequest
import com.example.persistence.CredEdiCipherProvider
import com.example.persistence.CredEdiClinicalSnapshotCodec
import com.example.persistence.CredEdiCryptoManager
import com.example.persistence.CredEdiDatabase
import com.example.persistence.CredEdiPersistenceRepository
import com.example.persistence.HuancaClinicalSnapshotCodec
import com.example.persistence.JvmAesGcmCipherProvider
import com.example.persistence.PatientBackfillDiscrepancyReason
import com.example.persistence.PatientDniMatchResult
import com.example.persistence.PatientIdentityLinkReason
import com.example.persistence.PatientIdentityLinkStatus
import com.example.persistence.PatientIdentityLinkType
import com.example.persistence.PatientMasterLoadResult
import com.example.persistence.PatientMasterOperationResult
import com.example.persistence.PatientNameStructureMode
import com.example.persistence.PatientSourceOrigin
import com.example.persistence.PersistedPatientEntity
import com.example.persistence.PersistedPatientRecordStatus
import com.example.persistence.SaveEvaluationResult
import com.example.persistence.SaveHuancaEvaluationResult
import com.example.persistence.UpdatePatientGeneralDataRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * ROOM v4 — LOTE 2:
 * Suite obligatoria de verificación transaccional del repositorio maestro de pacientes
 * (`persisted_patients`), atomicidad en una única transacción SQLite con
 * `persisted_patient_identity_links`, preservación de ceros a la izquierda en DNI,
 * backfill controlado e idempotente desde Room v3, preservación literal de nombres compuestos
 * heredados, filtrado estricto de historiales CRED/EDI y Huanca por identidad estable,
 * inmutabilidad bit a bit de evaluaciones finalizadas y ausencia total de PII en claro.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CredPatientMasterRepositoryAtomicityTest {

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

    private fun createMonotonicClock(startEpochMillis: Long = 1_770_000_000_000L): () -> Long {
        val counter = AtomicLong(startEpochMillis)
        return { counter.addAndGet(100L) }
    }

    private fun buildEdiState(
        evaluationUuid: String,
        patientIdentification: PatientIdentificationData,
        fechaNacimiento: String = "15/01/2025",
        fechaEvaluacion: String = "15/01/2026",
        sexo: SexoBiologico = SexoBiologico.NINO,
        esPrematuro: Boolean = false,
        egSemanas: Int = 39,
        egDias: Int = 0
    ): CredEdiUiState = CredEdiUiState(
        evaluationUuid = evaluationUuid,
        patientIdentification = patientIdentification,
        sexo = sexo,
        fechaNacimiento = fechaNacimiento,
        fechaEvaluacion = fechaEvaluacion,
        esPrematuro = esPrematuro,
        egSemanas = egSemanas,
        egDias = egDias,
        ediEgRegistrada = esPrematuro,
        ediBirthMaturityCondition = if (esPrematuro) {
            EdiBirthMaturityCondition.CONFIRMED_PRETERM
        } else {
            EdiBirthMaturityCondition.CONFIRMED_TERM
        }
    )

    private fun buildDefinitiveCompletedEdiState(
        evaluationUuid: String,
        patientIdentification: PatientIdentificationData,
        fechaNacimiento: String = "15/04/2025",
        fechaEvaluacion: String = "15/06/2026",
        sexo: SexoBiologico = SexoBiologico.NINO
    ): CredEdiUiState {
        val groupNumber = 8
        val spec = EdiOfficialCatalog.getGroup(groupNumber)
        var engine = EdiPhase1SessionManager.createInitialState(groupNumber)
        EdiOfficialCatalog.frbItems.forEach { item ->
            engine = EdiPhase1SessionManager.recordCurrentGroupItemResponse(engine, item.uniqueId, EdiItemResponse.NO)
        }
        spec.aleItems.forEach { item ->
            engine = EdiPhase1SessionManager.recordCurrentGroupItemResponse(engine, item.uniqueId, EdiItemResponse.NO)
        }
        spec.areaItems.values.flatten().forEach { item ->
            engine = EdiPhase1SessionManager.recordCurrentGroupItemResponse(engine, item.uniqueId, EdiItemResponse.YES)
        }
        EdiOfficialCatalog.getApplicableEnItems(groupNumber).forEach { item ->
            engine = EdiPhase1SessionManager.recordCurrentGroupItemResponse(engine, item.uniqueId, EdiItemResponse.NO)
        }
        spec.alaItems.forEach { item ->
            engine = EdiPhase1SessionManager.recordCurrentGroupItemResponse(engine, item.uniqueId, EdiItemResponse.NO)
        }
        val completed = buildEdiState(
            evaluationUuid = evaluationUuid,
            patientIdentification = patientIdentification,
            fechaNacimiento = fechaNacimiento,
            fechaEvaluacion = fechaEvaluacion,
            sexo = sexo
        ).copy(
            ediEgRegistrada = true,
            ediBirthMaturityCondition = EdiBirthMaturityCondition.CONFIRMED_TERM,
            ediEngineState = engine
        )
        assertTrue(
            "El estado EDI construido para prueba de inmutabilidad debe ser definitivo.",
            completed.ediGlobalEvaluation.isDefinitive
        )
        return completed
    }

    private fun attachHuancaSession(
        baseState: CredEdiUiState,
        huancaUuid: String
    ): CredEdiUiState {
        val pauta = HuancaOfficialCatalog.selectPautaForState(baseState).pautaOficial
        val sampleMilestone = pauta?.let { target ->
            HuancaOfficialCatalog.allMilestones.firstOrNull { m ->
                m.edadColumna == target
            }
        } ?: HuancaOfficialCatalog.allMilestones.first()
        val updatedSession = baseState.huancaSessionState.copy(
            huancaEvaluationUuid = huancaUuid,
            milestoneRecords = mapOf(
                sampleMilestone.idInterno to HuancaMilestoneEvaluationRecord(
                    hitoId = sampleMilestone.idInterno,
                    rating = HuancaMilestoneRating.SI,
                    hasExplicitRatingSelection = true,
                    source = HuancaInformationSource.OBSERVACION_DIRECTA,
                    clinicalObservation = "Logro verificado en consultorio CRED."
                )
            )
        )
        return baseState.copy(huancaSessionState = updatedSession)
    }

    private fun deleteDatabaseAndBackups(dbName: String) {
        val dbFile = context.getDatabasePath(dbName)
        listOf(
            dbFile,
            java.io.File("${dbFile.absolutePath}-wal"),
            java.io.File("${dbFile.absolutePath}-shm"),
            java.io.File("${dbFile.absolutePath}-journal")
        ).forEach { if (it.exists()) it.delete() }
    }

    // -------------------------------------------------------------------------
    // 1. Creación de paciente maestro sin evaluación clínica
    // -------------------------------------------------------------------------
    @Test
    fun test01_createPatientMasterWithoutClinicalEvaluation() = runBlocking {
        val db = CredEdiDatabase.createInMemoryForTesting(context)
        try {
            val cipher = createSeparatedCipherProvider()
            val repo = CredEdiPersistenceRepository.fromDatabase(db, cipher, createMonotonicClock())

            assertTrue(repo.hasPatientMasterSupport)
            assertEquals(ActivePatientLookupResult.NoActivePatient, repo.getActivePatientMaster())

            val result = repo.createPatientMaster(
                CreatePatientMasterRequest(
                    firstNames = "Mateo Alonso",
                    lastNames = "Quispe Huamán",
                    nameStructureMode = PatientNameStructureMode.STRUCTURED_SEPARATE,
                    dni = "00451234",
                    fechaNacimiento = "10/03/2025",
                    sexo = SexoBiologico.NINO,
                    esPrematuro = true,
                    egSemanas = 34,
                    egDias = 3,
                    ediBirthMaturityCondition = EdiBirthMaturityCondition.CONFIRMED_PRETERM,
                    ediEgRegistrada = true,
                    activateImmediately = true
                )
            )

            assertTrue("Se esperaba Success, obtenido: $result", result is PatientMasterOperationResult.Success)
            val created = (result as PatientMasterOperationResult.Success).patient
            assertTrue(PatientSubjectIdGenerator.isValidPatientSubjectUuid(created.patientSubjectUuid))
            assertEquals("Mateo Alonso", created.firstNames)
            assertEquals("Quispe Huamán", created.lastNames)
            assertEquals(PatientNameStructureMode.STRUCTURED_SEPARATE, created.nameStructureMode)
            assertEquals("Mateo Alonso Quispe Huamán", created.displayFullName)
            assertEquals("00451234", created.dni)
            assertEquals("••••1234", created.maskedDniForList)
            assertEquals("10/03/2025", created.fechaNacimiento)
            assertEquals(SexoBiologico.NINO, created.sexo)
            assertTrue(created.esPrematuro)
            assertEquals(34, created.egSemanas)
            assertEquals(3, created.egDias)
            assertTrue(created.isActivePatient)
            assertEquals(1L, created.monotonicRevision)
            assertEquals(PatientSourceOrigin.USER_CREATED, created.sourceOrigin)
            assertEquals(2, result.createdLinkUuids.size) // SUBJECT_SELF + DOCUMENT_DNI

            // Ninguna evaluación clínica creada
            assertEquals(0, db.evaluationDao().countAll())
            assertEquals(0, db.huancaEvaluationDao().countAll())
            assertEquals(1, db.patientDao().countAllPatients())
            assertEquals(1, db.patientDao().countActivePatients())

            val active = repo.getActivePatientMaster()
            assertTrue(active is ActivePatientLookupResult.Active)
            assertEquals(created.patientSubjectUuid, (active as ActivePatientLookupResult.Active).patient.patientSubjectUuid)
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // 2. Recuperación completa tras reinicio de proceso (reapertura DB en disco)
    // -------------------------------------------------------------------------
    @Test
    fun test02_recoveryAfterProcessRestartWithFileBackedDatabase() = runBlocking {
        val dbName = "cred_lote2_restart_${System.nanoTime()}.db"
        deleteDatabaseAndBackups(dbName)
        val cipher = createSeparatedCipherProvider()
        val clock = createMonotonicClock()
        var createdUuid = ""

        val db1 = CredEdiDatabase.openFileBackedWithVerifiedMigration(context, dbName, allowMainThreadQueries = true)
        try {
            val repo1 = CredEdiPersistenceRepository.fromDatabase(db1, cipher, clock)
            val res = repo1.createPatientMaster(
                CreatePatientMasterRequest(
                    firstNames = "Camila Sofi",
                    lastNames = "Paredes Rojas",
                    dni = "00789123",
                    fechaNacimiento = "22/08/2024",
                    sexo = SexoBiologico.NINA,
                    activateImmediately = true
                )
            )
            assertTrue(res is PatientMasterOperationResult.Success)
            createdUuid = (res as PatientMasterOperationResult.Success).patient.patientSubjectUuid
        } finally {
            db1.close()
        }

        // Simular reinicio de proceso: nueva instancia de Room + nueva instancia de repositorio
        val db2 = CredEdiDatabase.openFileBackedWithVerifiedMigration(context, dbName, allowMainThreadQueries = true)
        try {
            val repo2 = CredEdiPersistenceRepository.fromDatabase(db2, cipher, clock)
            val active = repo2.getActivePatientMaster()
            assertTrue(active is ActivePatientLookupResult.Active)
            val restored = (active as ActivePatientLookupResult.Active).patient
            assertEquals(createdUuid, restored.patientSubjectUuid)
            assertEquals("Camila Sofi", restored.firstNames)
            assertEquals("Paredes Rojas", restored.lastNames)
            assertEquals("00789123", restored.dni)
            assertEquals("22/08/2024", restored.fechaNacimiento)
            assertEquals(SexoBiologico.NINA, restored.sexo)

            val byUuid = repo2.getPatientMasterBySubjectUuid(createdUuid)
            assertTrue(byUuid is PatientMasterLoadResult.Found)
            assertEquals(restored, (byUuid as PatientMasterLoadResult.Found).patient)

            val byDni = repo2.findPatientMasterByExactDni("00789123")
            assertTrue(byDni is PatientDniMatchResult.Matched)
            assertEquals(createdUuid, (byDni as PatientDniMatchResult.Matched).patient.patientSubjectUuid)

            assertEquals(1, repo2.listRegisteredPatientMasters().size)
        } finally {
            db2.close()
            deleteDatabaseAndBackups(dbName)
        }
    }

    // -------------------------------------------------------------------------
    // 3. Preservación de ceros a la izquierda en DNI, búsqueda exacta HMAC y enmascarado
    // -------------------------------------------------------------------------
    @Test
    fun test03_dniPreservesLeadingZerosExactHmacMatchAndMaskedDisplay() = runBlocking {
        val db = CredEdiDatabase.createInMemoryForTesting(context)
        try {
            val repo = CredEdiPersistenceRepository.fromDatabase(
                db,
                createSeparatedCipherProvider(),
                createMonotonicClock()
            )
            val res = repo.createPatientMaster(
                CreatePatientMasterRequest(
                    firstNames = "Thiago",
                    lastNames = "Mendoza Silva",
                    dni = "00012345",
                    fechaNacimiento = "01/02/2025",
                    sexo = SexoBiologico.NINO
                )
            )
            assertTrue(res is PatientMasterOperationResult.Success)
            val patient = (res as PatientMasterOperationResult.Success).patient
            assertEquals("00012345", patient.dni)
            assertEquals("••••2345", patient.maskedDniForList)

            val idData = patient.toPatientIdentificationData()
            assertEquals("00012345", idData.dniTrimmed)
            assertEquals("••••2345", idData.maskedDniForList)
            assertEquals(PatientNameStructureMode.STRUCTURED_SEPARATE, idData.nameStructureMode)

            val exactMatch = repo.findPatientMasterByExactDni("00012345")
            assertTrue(exactMatch is PatientDniMatchResult.Matched)
            assertEquals(patient.patientSubjectUuid, (exactMatch as PatientDniMatchResult.Matched).patient.patientSubjectUuid)

            // Sin ceros a la izquierda: inválido (no coincide ni normaliza truncando)
            val stripped = repo.findPatientMasterByExactDni("12345")
            assertTrue(stripped is PatientDniMatchResult.ValidationError)

            // Otro DNI de 8 dígitos: no encontrado
            val other = repo.findPatientMasterByExactDni("00012346")
            assertEquals(PatientDniMatchResult.NotFound, other)
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // 4. Atomicidad en una única transacción entre persisted_patients y persisted_patient_identity_links
    // -------------------------------------------------------------------------
    @Test
    fun test04_singleTransactionAtomicity_rollsBackBothTablesOnMidTransactionEncryptionFailure() = runBlocking {
        val db = CredEdiDatabase.createInMemoryForTesting(context)
        try {
            val baseCipher = createSeparatedCipherProvider()
            val failOnEncryptCall = AtomicInteger(-1)
            val encryptCounter = AtomicInteger(0)

            val faultInjectingCipher = object : CredEdiCipherProvider {
                override fun encrypt(plaintext: ByteArray, associatedData: ByteArray?): String {
                    val callNum = encryptCounter.incrementAndGet()
                    if (failOnEncryptCall.get() == callNum) {
                        throw GeneralSecurityException("Fallo simulado de cifrado AES-GCM a mitad de transacción")
                    }
                    return baseCipher.encrypt(plaintext, associatedData)
                }

                override fun decrypt(ciphertextPayload: String, associatedData: ByteArray?): ByteArray =
                    baseCipher.decrypt(ciphertextPayload, associatedData)

                override fun computePatientIdentityHmac(canonicalPatientIdentity: String): String =
                    baseCipher.computePatientIdentityHmac(canonicalPatientIdentity)
            }

            val repo = CredEdiPersistenceRepository.fromDatabase(db, faultInjectingCipher, createMonotonicClock())

            // Crear paciente A sano y activo
            val resA = repo.createPatientMaster(
                CreatePatientMasterRequest(
                    firstNames = "Lucía",
                    lastNames = "Torres Vargas",
                    dni = "00102030",
                    fechaNacimiento = "05/04/2025",
                    sexo = SexoBiologico.NINA,
                    activateImmediately = true
                )
            )
            assertTrue(resA is PatientMasterOperationResult.Success)
            val patientA = (resA as PatientMasterOperationResult.Success).patient
            val linksBeforeFailure = db.patientIdentityLinkDao().countAll()

            // Inyectar fallo en la 2da llamada de encrypt del intento B (DESPUÉS de haber escrito
            // persisted_patients y limpiado active_patient_exclusivity_key dentro de la transacción)
            val nextCall = encryptCounter.get() + 2
            failOnEncryptCall.set(nextCall)

            val resB = repo.createPatientMaster(
                CreatePatientMasterRequest(
                    firstNames = "Sebastián",
                    lastNames = "Ramos Díaz",
                    dni = "00405060",
                    fechaNacimiento = "12/06/2025",
                    sexo = SexoBiologico.NINO,
                    activateImmediately = true
                )
            )
            assertTrue("Debe fallar al fallar el cifrado del vínculo: $resB", resB is PatientMasterOperationResult.Failure)

            // Verificar ROLLBACK TOTAL en ambas tablas:
            // - Solo existe paciente A en persisted_patients
            // - Cero vínculos huérfanos nuevos en persisted_patient_identity_links
            // - Paciente A sigue siendo el único paciente activo
            assertEquals(1, db.patientDao().countAllPatients())
            assertEquals(1, db.patientDao().countActivePatients())
            assertEquals(linksBeforeFailure, db.patientIdentityLinkDao().countAll())

            val activeAfter = repo.getActivePatientMaster()
            assertTrue(activeAfter is ActivePatientLookupResult.Active)
            assertEquals(patientA.patientSubjectUuid, (activeAfter as ActivePatientLookupResult.Active).patient.patientSubjectUuid)
            assertEquals(PatientDniMatchResult.NotFound, repo.findPatientMasterByExactDni("00405060"))
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // 5. Rollback completo ante conflicto de DNI preservando paciente activo previo y sin vínculos parciales
    // -------------------------------------------------------------------------
    @Test
    fun test05_fullRollbackOnDniConflict_preservesPreviousActivePatientAndZeroPartialLinks() = runBlocking {
        val db = CredEdiDatabase.createInMemoryForTesting(context)
        try {
            val repo = CredEdiPersistenceRepository.fromDatabase(
                db,
                createSeparatedCipherProvider(),
                createMonotonicClock()
            )
            val resA = repo.createPatientMaster(
                CreatePatientMasterRequest(
                    firstNames = "Diego",
                    lastNames = "Cárdenas León",
                    dni = "00112233",
                    fechaNacimiento = "11/11/2024",
                    sexo = SexoBiologico.NINO,
                    activateImmediately = true
                )
            )
            assertTrue(resA is PatientMasterOperationResult.Success)
            val patientA = (resA as PatientMasterOperationResult.Success).patient
            val linkCountBefore = db.patientIdentityLinkDao().countAll()

            val conflictRes = repo.createPatientMaster(
                CreatePatientMasterRequest(
                    firstNames = "Otro",
                    lastNames = "Paciente",
                    dni = "00112233",
                    fechaNacimiento = "20/02/2025",
                    sexo = SexoBiologico.NINA,
                    activateImmediately = true
                )
            )

            assertTrue(
                "Se esperaba ConflictDniAssignedToAnotherPatient, obtenido: $conflictRes",
                conflictRes is PatientMasterOperationResult.ConflictDniAssignedToAnotherPatient
            )
            val conflict = conflictRes as PatientMasterOperationResult.ConflictDniAssignedToAnotherPatient
            assertEquals(patientA.patientSubjectUuid, conflict.conflictingOwnerSubjectUuid)
            assertEquals("••••2233", conflict.maskedDni)
            assertFalse("Jamás debe exponer el DNI en claro en mensajes.", conflict.message.contains("00112233"))

            // Estado completamente preservado
            assertEquals(1, db.patientDao().countAllPatients())
            assertEquals(1, db.patientDao().countActivePatients())
            assertEquals(linkCountBefore, db.patientIdentityLinkDao().countAll())
            val active = repo.getActivePatientMaster() as ActivePatientLookupResult.Active
            assertEquals(patientA.patientSubjectUuid, active.patient.patientSubjectUuid)
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // 6. Registro posterior de DNI y corrección atómica de DNI sin crear otro paciente
    // -------------------------------------------------------------------------
    @Test
    fun test06_posteriorDniRegistrationAndAtomicDniCorrection_samePatientAndRollbackOnConflictOrError() = runBlocking {
        val db = CredEdiDatabase.createInMemoryForTesting(context)
        try {
            val baseCipher = createSeparatedCipherProvider()
            val failOnEncryptCall = AtomicInteger(-1)
            val encryptCounter = AtomicInteger(0)
            val cipher = object : CredEdiCipherProvider {
                override fun encrypt(plaintext: ByteArray, associatedData: ByteArray?): String {
                    val callNum = encryptCounter.incrementAndGet()
                    if (failOnEncryptCall.get() == callNum) {
                        throw GeneralSecurityException("Fallo simulado durante corrección de DNI")
                    }
                    return baseCipher.encrypt(plaintext, associatedData)
                }

                override fun decrypt(ciphertextPayload: String, associatedData: ByteArray?): ByteArray =
                    baseCipher.decrypt(ciphertextPayload, associatedData)

                override fun computePatientIdentityHmac(canonicalPatientIdentity: String): String =
                    baseCipher.computePatientIdentityHmac(canonicalPatientIdentity)
            }
            val repo = CredEdiPersistenceRepository.fromDatabase(db, cipher, createMonotonicClock())

            // 6A. Crear paciente sin DNI inicial
            val createdRes = repo.createPatientMaster(
                CreatePatientMasterRequest(
                    firstNames = "Sofía",
                    lastNames = "Chávez Ortiz",
                    dni = "",
                    fechaNacimiento = "02/05/2025",
                    sexo = SexoBiologico.NINA,
                    activateImmediately = true
                )
            )
            assertTrue(createdRes is PatientMasterOperationResult.Success)
            val patientA = (createdRes as PatientMasterOperationResult.Success).patient
            assertEquals("", patientA.dni)

            // 6B. Registro posterior de DNI con ceros a la izquierda
            val posteriorRes = repo.registerPosteriorDniOnPatientMaster(
                patientSubjectUuid = patientA.patientSubjectUuid,
                newDniTrimmed = "00998877"
            )
            assertTrue("Registro posterior debe triunfar: $posteriorRes", posteriorRes is PatientMasterOperationResult.Success)
            val withDni = (posteriorRes as PatientMasterOperationResult.Success).patient
            assertEquals(patientA.patientSubjectUuid, withDni.patientSubjectUuid)
            assertEquals("00998877", withDni.dni)
            assertEquals(2L, withDni.monotonicRevision)
            assertEquals(1, db.patientDao().countAllPatients())

            // 6C. Corrección atómica de error de digitación de DNI (mismo paciente, sin duplicar ficha)
            val replaceRes = repo.replaceDniOnPatientMasterAtomically(
                patientSubjectUuid = patientA.patientSubjectUuid,
                correctedDniTrimmed = "00998878",
                correctionNote = "Corrección de último dígito verificada contra DNI físico."
            )
            assertTrue("Corrección atómica debe triunfar: $replaceRes", replaceRes is PatientMasterOperationResult.Success)
            val corrected = (replaceRes as PatientMasterOperationResult.Success)
            assertEquals(patientA.patientSubjectUuid, corrected.patient.patientSubjectUuid)
            assertEquals("00998878", corrected.patient.dni)
            assertEquals(3L, corrected.patient.monotonicRevision)
            assertEquals(1, db.patientDao().countAllPatients()) // Jamás creó un segundo paciente
            assertEquals(1, corrected.revokedLinkUuids.size)

            // El DNI anterior queda revocado en auditoría y ya no resuelve como activo
            assertEquals(PatientDniMatchResult.NotFound, repo.findPatientMasterByExactDni("00998877"))
            val foundNew = repo.findPatientMasterByExactDni("00998878")
            assertTrue(foundNew is PatientDniMatchResult.Matched)
            assertEquals(patientA.patientSubjectUuid, (foundNew as PatientDniMatchResult.Matched).patient.patientSubjectUuid)

            val allLinksA = repo.listIdentityLinksForSubject(patientA.patientSubjectUuid, includeRevoked = true)
            val revokedOldLink = allLinksA.firstOrNull { it.linkStatus == PatientIdentityLinkStatus.REVOKED_BY_CORRECTION }
            assertNotNull("El vínculo DNI anterior debe conservarse revocado para auditoría.", revokedOldLink)
            assertEquals(PatientIdentityLinkReason.TYPO_DNI_CORRECTION_CONFIRMED, revokedOldLink!!.linkReasonCode)
            assertNotNull(revokedOldLink.supersededByLinkUuid)

            // 6D. Conflicto al corregir DNI hacia un DNI perteneciente a otro paciente B -> rollback total
            val resB = repo.createPatientMaster(
                CreatePatientMasterRequest(
                    firstNames = "Gabriel",
                    lastNames = "Salazar Cruz",
                    dni = "00554433",
                    fechaNacimiento = "18/09/2024",
                    sexo = SexoBiologico.NINO,
                    activateImmediately = false
                )
            )
            assertTrue(resB is PatientMasterOperationResult.Success)

            val conflictReplace = repo.replaceDniOnPatientMasterAtomically(
                patientSubjectUuid = patientA.patientSubjectUuid,
                correctedDniTrimmed = "00554433",
                correctionNote = "Intento de corrección hacia DNI de otro paciente"
            )
            assertTrue(conflictReplace is PatientMasterOperationResult.ConflictDniAssignedToAnotherPatient)
            val reloadedA = (repo.getPatientMasterBySubjectUuid(patientA.patientSubjectUuid) as PatientMasterLoadResult.Found).patient
            assertEquals("00998878", reloadedA.dni)
            assertEquals(3L, reloadedA.monotonicRevision)
            assertTrue(repo.findPatientMasterByExactDni("00998878") is PatientDniMatchResult.Matched)

            // 6E. Fallo de cifrado a mitad de corrección -> rollback total conservando DNI 00998878
            failOnEncryptCall.set(encryptCounter.get() + 2)
            val failedReplace = repo.replaceDniOnPatientMasterAtomically(
                patientSubjectUuid = patientA.patientSubjectUuid,
                correctedDniTrimmed = "00998879",
                correctionNote = "Corrección que fallará al cifrar vínculo"
            )
            assertTrue(failedReplace is PatientMasterOperationResult.Failure)
            val afterFailedA = (repo.getPatientMasterBySubjectUuid(patientA.patientSubjectUuid) as PatientMasterLoadResult.Found).patient
            assertEquals("00998878", afterFailedA.dni)
            assertEquals(3L, afterFailedA.monotonicRevision)
            assertTrue(repo.findPatientMasterByExactDni("00998878") is PatientDniMatchResult.Matched)
            assertEquals(PatientDniMatchResult.NotFound, repo.findPatientMasterByExactDni("00998879"))
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // 7. Cambio de paciente activo, NO_ACTIVE_PATIENT y corrupción sin selección arbitraria
    // -------------------------------------------------------------------------
    @Test
    fun test07_activePatientSwitching_noActiveState_andCorruptedActiveNeverFallsBackArbitrarily() = runBlocking {
        val db = CredEdiDatabase.createInMemoryForTesting(context)
        try {
            val repo = CredEdiPersistenceRepository.fromDatabase(
                db,
                createSeparatedCipherProvider(),
                createMonotonicClock()
            )
            assertEquals(ActivePatientLookupResult.NoActivePatient, repo.getActivePatientMaster())

            val pA = (repo.createPatientMaster(
                CreatePatientMasterRequest(firstNames = "Ana", lastNames = "Uno", activateImmediately = true)
            ) as PatientMasterOperationResult.Success).patient
            val pB = (repo.createPatientMaster(
                CreatePatientMasterRequest(firstNames = "Beto", lastNames = "Dos", activateImmediately = false)
            ) as PatientMasterOperationResult.Success).patient
            val pC = (repo.createPatientMaster(
                CreatePatientMasterRequest(firstNames = "Carla", lastNames = "Tres", activateImmediately = false)
            ) as PatientMasterOperationResult.Success).patient

            // Cambio válido A -> B
            val switchToB = repo.switchActivePatientMaster(pB.patientSubjectUuid)
            assertTrue(switchToB is PatientMasterOperationResult.Success)
            assertEquals(1, db.patientDao().countActivePatients())
            assertEquals(pB.patientSubjectUuid, (repo.getActivePatientMaster() as ActivePatientLookupResult.Active).patient.patientSubjectUuid)

            // Cambio hacia UUID inexistente -> NotFound, B sigue activo
            val fakeUuid = PatientSubjectIdGenerator.generateUniqueSubjectUuid()
            val switchMissing = repo.switchActivePatientMaster(fakeUuid)
            assertTrue(switchMissing is PatientMasterOperationResult.NotFound)
            assertEquals(pB.patientSubjectUuid, (repo.getActivePatientMaster() as ActivePatientLookupResult.Active).patient.patientSubjectUuid)

            // Archivar A e intentar activarlo -> ValidationError, B sigue activo
            val archiveA = repo.archivePatientMaster(pA.patientSubjectUuid)
            assertTrue(archiveA is PatientMasterOperationResult.Success)
            assertEquals(PersistedPatientRecordStatus.INACTIVE_ARCHIVED, (archiveA as PatientMasterOperationResult.Success).patient.recordStatus)
            val switchArchived = repo.switchActivePatientMaster(pA.patientSubjectUuid)
            assertTrue(switchArchived is PatientMasterOperationResult.ValidationError)
            assertEquals(pB.patientSubjectUuid, (repo.getActivePatientMaster() as ActivePatientLookupResult.Active).patient.patientSubjectUuid)

            // Limpiar selección activa -> NO_ACTIVE_PATIENT
            assertTrue(repo.clearActivePatientSelection())
            assertEquals(0, db.patientDao().countActivePatients())
            assertEquals(ActivePatientLookupResult.NoActivePatient, repo.getActivePatientMaster())

            // Activar B y corromper su perfil cifrado -> debe reportar CorruptedOrUnavailable sin elegir a C
            assertTrue(repo.switchActivePatientMaster(pB.patientSubjectUuid) is PatientMasterOperationResult.Success)
            db.openHelper.writableDatabase.execSQL(
                "UPDATE persisted_patients SET encrypted_patient_profile = 'CORRUPTED_CIPHERTEXT' WHERE patient_subject_uuid = ?",
                arrayOf(pB.patientSubjectUuid)
            )
            val corruptedActive = repo.getActivePatientMaster()
            assertTrue(
                "No debe seleccionar arbitrariamente a otro paciente cuando el activo está corrupto: $corruptedActive",
                corruptedActive is ActivePatientLookupResult.CorruptedOrUnavailable
            )
            assertEquals(pB.patientSubjectUuid, (corruptedActive as ActivePatientLookupResult.CorruptedOrUnavailable).patientSubjectUuid)

            // Activar C y luego intentar cambiar hacia el corrupto B -> debe fallar preservando a C activo
            assertTrue(repo.switchActivePatientMaster(pC.patientSubjectUuid) is PatientMasterOperationResult.Success)
            val switchToCorrupt = repo.switchActivePatientMaster(pB.patientSubjectUuid)
            assertTrue(switchToCorrupt is PatientMasterOperationResult.Failure)
            assertEquals(pC.patientSubjectUuid, (repo.getActivePatientMaster() as ActivePatientLookupResult.Active).patient.patientSubjectUuid)
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // 8. Concurrencia en operaciones de identidad y paciente activo
    // -------------------------------------------------------------------------
    @Test
    fun test08_concurrency_parallelDniClaimsAndActiveSwitchesPreserveGlobalExclusivity() = runBlocking {
        val db = CredEdiDatabase.createInMemoryForTesting(context)
        try {
            val repo = CredEdiPersistenceRepository.fromDatabase(
                db,
                createSeparatedCipherProvider(),
                createMonotonicClock()
            )

            // 8A. 8 corrutinas intentan registrar el mismo DNI "00776655" simultáneamente
            val contestedDni = "00776655"
            val creationResults = coroutineScope {
                (1..8).map { idx ->
                    async(Dispatchers.Default) {
                        repo.createPatientMaster(
                            CreatePatientMasterRequest(
                                firstNames = "Paciente$idx",
                                lastNames = "Concurrente",
                                dni = contestedDni,
                                fechaNacimiento = "0$idx/01/2025",
                                sexo = SexoBiologico.NINO,
                                activateImmediately = true
                            )
                        )
                    }
                }.awaitAll()
            }

            val successes = creationResults.filterIsInstance<PatientMasterOperationResult.Success>()
            val conflicts = creationResults.filterIsInstance<PatientMasterOperationResult.ConflictDniAssignedToAnotherPatient>()
            assertEquals("Exactamente un paciente debe obtener el DNI disputado.", 1, successes.size)
            assertEquals("Todos los demás intentos deben recibir ConflictDniAssignedToAnotherPatient.", 7, conflicts.size)
            assertEquals(1, db.patientDao().countAllPatients())
            assertEquals(1, db.patientDao().countActivePatients())

            // 8B. Crear 3 pacientes adicionales y lanzar 16 cambios de paciente activo en paralelo
            val extraPatients = (1..3).map { idx ->
                (repo.createPatientMaster(
                    CreatePatientMasterRequest(
                        firstNames = "Extra$idx",
                        lastNames = "Paralelo",
                        activateImmediately = false
                    )
                ) as PatientMasterOperationResult.Success).patient
            }
            val allUuids = listOf(successes.first().patient.patientSubjectUuid) + extraPatients.map { it.patientSubjectUuid }

            val switchResults = coroutineScope {
                (0 until 16).map { idx ->
                    val target = allUuids[idx % allUuids.size]
                    async(Dispatchers.Default) {
                        repo.switchActivePatientMaster(target)
                    }
                }.awaitAll()
            }
            assertTrue(switchResults.all { it is PatientMasterOperationResult.Success })
            assertEquals(1, db.patientDao().countActivePatients())
            val finalActive = repo.getActivePatientMaster()
            assertTrue(finalActive is ActivePatientLookupResult.Active)
            assertTrue((finalActive as ActivePatientLookupResult.Active).patient.patientSubjectUuid in allUuids)
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // 9. Backfill controlado Room v3: idempotencia, concurrencia, no sobrescritura y discrepancias
    // -------------------------------------------------------------------------
    @Test
    fun test09_controlledRoomV3Backfill_idempotentConcurrentNeverOverwritesProfessionalAndHaltsOnDiscrepancy() = runBlocking {
        val db = CredEdiDatabase.createInMemoryForTesting(context)
        try {
            val repo = CredEdiPersistenceRepository.fromDatabase(
                db,
                createSeparatedCipherProvider(),
                createMonotonicClock()
            )

            // Sujeto 1 (limpio en Room v3 con DNI verificado "00334455")
            val subject1 = repo.generateNewPatientSubjectUuid()
            val eval1 = repo.generateNewEvaluationUuid()
            val state1 = buildEdiState(
                evaluationUuid = eval1,
                patientIdentification = PatientIdentificationData(
                    patientIdentifierOrAlias = "Luis Alberto Ramos Soto",
                    clinicalRecordCode = "00334455",
                    patientSubjectUuid = subject1
                ),
                fechaNacimiento = "14/03/2025",
                sexo = SexoBiologico.NINO
            )
            assertTrue(repo.saveEvaluation(state1) is SaveEvaluationResult.Success)
            repo.registerInitialOrSubsequentControlIdentityLinks(
                patientSubjectUuid = subject1,
                linkedCredEvaluationUuid = eval1,
                dniTrimmed = "00334455",
                patientAliasSnapshot = "Luis Alberto Ramos Soto",
                birthDateSnapshot = "14/03/2025"
            )

            // Sujeto 2 (ya tiene ficha maestra editada por el profesional: JAMÁS debe sobrescribirse)
            val subject2 = repo.generateNewPatientSubjectUuid()
            val eval2 = repo.generateNewEvaluationUuid()
            val create2 = repo.createPatientMaster(
                CreatePatientMasterRequest(
                    explicitSubjectUuid = subject2,
                    firstNames = "Elena María",
                    lastNames = "Gutiérrez Campos",
                    nameStructureMode = PatientNameStructureMode.STRUCTURED_SEPARATE,
                    dni = "00221100",
                    fechaNacimiento = "01/06/2024",
                    sexo = SexoBiologico.NINA,
                    activateImmediately = true
                )
            )
            assertTrue(create2 is PatientMasterOperationResult.Success)
            val edit2 = repo.updatePatientMasterGeneralData(
                UpdatePatientGeneralDataRequest(
                    patientSubjectUuid = subject2,
                    firstNames = "Elena María Confirmada",
                    lastNames = "Gutiérrez Campos",
                    nameStructureMode = PatientNameStructureMode.STRUCTURED_SEPARATE,
                    fechaNacimiento = "01/06/2024",
                    sexo = SexoBiologico.NINA,
                    expectedRevision = 1L
                )
            )
            assertTrue(edit2 is PatientMasterOperationResult.Success)
            val state2Legacy = buildEdiState(
                evaluationUuid = eval2,
                patientIdentification = PatientIdentificationData(
                    patientIdentifierOrAlias = "Nombre Histórico Viejo",
                    clinicalRecordCode = "00221100",
                    patientSubjectUuid = subject2
                ),
                fechaNacimiento = "01/06/2024",
                sexo = SexoBiologico.NINA
            )
            assertTrue(repo.saveEvaluation(state2Legacy) is SaveEvaluationResult.Success)
            repo.registerInitialOrSubsequentControlIdentityLinks(
                patientSubjectUuid = subject2,
                linkedCredEvaluationUuid = eval2,
                dniTrimmed = "00221100",
                patientAliasSnapshot = "Nombre Histórico Viejo",
                birthDateSnapshot = "01/06/2024"
            )

            // Sujeto 3 (discrepancia de fecha de nacimiento entre controles históricos del mismo sujeto)
            val subject3 = repo.generateNewPatientSubjectUuid()
            val eval3a = repo.generateNewEvaluationUuid()
            val eval3b = repo.generateNewEvaluationUuid()
            assertTrue(
                repo.saveEvaluation(
                    buildEdiState(
                        evaluationUuid = eval3a,
                        patientIdentification = PatientIdentificationData(
                            patientIdentifierOrAlias = "Pedro Conflictivo",
                            patientSubjectUuid = subject3
                        ),
                        fechaNacimiento = "10/01/2025",
                        sexo = SexoBiologico.NINO
                    )
                ) is SaveEvaluationResult.Success
            )
            assertTrue(
                repo.saveEvaluation(
                    buildEdiState(
                        evaluationUuid = eval3b,
                        patientIdentification = PatientIdentificationData(
                            patientIdentifierOrAlias = "Pedro Conflictivo",
                            patientSubjectUuid = subject3
                        ),
                        fechaNacimiento = "25/08/2025",
                        sexo = SexoBiologico.NINO
                    )
                ) is SaveEvaluationResult.Success
            )
            repo.registerInitialOrSubsequentControlIdentityLinks(subject3, eval3a, "", "Pedro Conflictivo", "10/01/2025")
            repo.registerInitialOrSubsequentControlIdentityLinks(subject3, eval3b, "", "Pedro Conflictivo", "25/08/2025")

            // Sujeto 4 (discrepancia de nombre entre controles históricos)
            val subject4 = repo.generateNewPatientSubjectUuid()
            val eval4a = repo.generateNewEvaluationUuid()
            val eval4b = repo.generateNewEvaluationUuid()
            assertTrue(
                repo.saveEvaluation(
                    buildEdiState(
                        evaluationUuid = eval4a,
                        patientIdentification = PatientIdentificationData(
                            patientIdentifierOrAlias = "Rosa Primera",
                            patientSubjectUuid = subject4
                        ),
                        fechaNacimiento = "03/03/2025",
                        sexo = SexoBiologico.NINA
                    )
                ) is SaveEvaluationResult.Success
            )
            assertTrue(
                repo.saveEvaluation(
                    buildEdiState(
                        evaluationUuid = eval4b,
                        patientIdentification = PatientIdentificationData(
                            patientIdentifierOrAlias = "Juana Distinta",
                            patientSubjectUuid = subject4
                        ),
                        fechaNacimiento = "03/03/2025",
                        sexo = SexoBiologico.NINA
                    )
                ) is SaveEvaluationResult.Success
            )
            repo.registerInitialOrSubsequentControlIdentityLinks(subject4, eval4a, "", "Rosa Primera", "03/03/2025")
            repo.registerInitialOrSubsequentControlIdentityLinks(subject4, eval4b, "", "Juana Distinta", "03/03/2025")

            // Sujeto 5 (control histórico trae DNI que pertenece activamente a Sujeto 1 -> discrepancia de DNI)
            val subject5 = repo.generateNewPatientSubjectUuid()
            val eval5 = repo.generateNewEvaluationUuid()
            assertTrue(
                repo.saveEvaluation(
                    buildEdiState(
                        evaluationUuid = eval5,
                        patientIdentification = PatientIdentificationData(
                            patientIdentifierOrAlias = "Carlos Con Dni Ajeno",
                            clinicalRecordCode = "00334455",
                            patientSubjectUuid = subject5
                        ),
                        fechaNacimiento = "09/09/2024",
                        sexo = SexoBiologico.NINO
                    )
                ) is SaveEvaluationResult.Success
            )
            repo.registerInitialOrSubsequentControlIdentityLinks(subject5, eval5, "", "Carlos Con Dni Ajeno", "09/09/2024")

            // Ejecutar backfill en paralelo (3 llamadas concurrentes)
            val concurrentReports = coroutineScope {
                (1..3).map {
                    async(Dispatchers.Default) {
                        repo.backfillPatientsFromRoomV3()
                    }
                }.awaitAll()
            }

            // Exactamente 1 ejecución creó a subject1; las otras fueron idempotentes
            val totalCreatedAcrossCalls = concurrentReports.flatMap { it.createdPatientMasterUuids }
            assertEquals(listOf(subject1), totalCreatedAcrossCalls)

            // Verificar Sujeto 1 incorporado correctamente
            val loaded1 = (repo.getPatientMasterBySubjectUuid(subject1) as PatientMasterLoadResult.Found).patient
            assertEquals(PatientSourceOrigin.BACKFILLED_FROM_ROOM_V3, loaded1.sourceOrigin)
            assertEquals(PatientNameStructureMode.LEGACY_COMBINED_UNCONFIRMED, loaded1.nameStructureMode)
            assertEquals("Luis Alberto Ramos Soto", loaded1.legacyCombinedFullName)
            assertEquals("", loaded1.firstNames)
            assertEquals("", loaded1.lastNames)
            assertEquals("00334455", loaded1.dni)
            assertEquals("14/03/2025", loaded1.fechaNacimiento)
            assertFalse("Backfill jamás debe activar pacientes automáticamente.", loaded1.isActivePatient)

            // Verificar Sujeto 2 NO sobrescrito
            val loaded2 = (repo.getPatientMasterBySubjectUuid(subject2) as PatientMasterLoadResult.Found).patient
            assertEquals(PatientSourceOrigin.USER_CREATED, loaded2.sourceOrigin)
            assertEquals("Elena María Confirmada", loaded2.firstNames)
            assertEquals("Gutiérrez Campos", loaded2.lastNames)
            assertEquals(2L, loaded2.monotonicRevision)
            assertTrue(loaded2.isActivePatient)

            // Verificar Sujetos 3, 4 y 5 detenidos y reportados como discrepancias sin crear ficha
            assertEquals(PatientMasterLoadResult.NotFound, repo.getPatientMasterBySubjectUuid(subject3))
            assertEquals(PatientMasterLoadResult.NotFound, repo.getPatientMasterBySubjectUuid(subject4))
            assertEquals(PatientMasterLoadResult.NotFound, repo.getPatientMasterBySubjectUuid(subject5))

            // Segunda ejecución explícita: estrictamente idempotente (no-op) y reporta las 3 discrepancias
            val secondReport = repo.backfillPatientsFromRoomV3()
            assertTrue(secondReport.wasIdempotentNoOp)
            assertTrue(secondReport.createdPatientMasterUuids.isEmpty())
            assertTrue(subject1 in secondReport.skippedAlreadyExistingUuids)
            assertTrue(subject2 in secondReport.skippedAlreadyExistingUuids)
            assertEquals(3, secondReport.discrepancies.size)
            val reasonsBySubject = secondReport.discrepancies.associate { it.patientSubjectUuid to it.reason }
            assertEquals(PatientBackfillDiscrepancyReason.CONFLICTING_BIRTH_DATE_ACROSS_CONTROLS, reasonsBySubject[subject3])
            assertEquals(PatientBackfillDiscrepancyReason.CONFLICTING_NAME_ACROSS_CONTROLS, reasonsBySubject[subject4])
            assertEquals(PatientBackfillDiscrepancyReason.DNI_CONFLICT_OWNED_BY_ANOTHER_SUBJECT, reasonsBySubject[subject5])
            // Cero DNI en claro en diagnósticos
            assertTrue(secondReport.discrepancies.none { it.diagnosticMessage.contains("00334455") })
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // 10. Preservación literal de nombres compuestos históricos sin separación por espacios
    // -------------------------------------------------------------------------
    @Test
    fun test10_compoundHistoricalNamesPreservedVerbatimUnderLegacyCombinedUnconfirmed() = runBlocking {
        val db = CredEdiDatabase.createInMemoryForTesting(context)
        try {
            val repo = CredEdiPersistenceRepository.fromDatabase(
                db,
                createSeparatedCipherProvider(),
                createMonotonicClock()
            )
            val compoundName = "María del Carmen De la Cruz Quispe"
            val subjectUuid = repo.generateNewPatientSubjectUuid()
            val evalUuid = repo.generateNewEvaluationUuid()

            val state = buildEdiState(
                evaluationUuid = evalUuid,
                patientIdentification = PatientIdentificationData.fromLegacyCombinedName(
                    combinedFullName = compoundName,
                    clinicalRecordCode = "",
                    patientSubjectUuid = subjectUuid
                ),
                fechaNacimiento = "08/07/2025",
                sexo = SexoBiologico.NINA
            )
            assertTrue(repo.saveEvaluation(state) is SaveEvaluationResult.Success)
            repo.registerInitialOrSubsequentControlIdentityLinks(
                patientSubjectUuid = subjectUuid,
                linkedCredEvaluationUuid = evalUuid,
                dniTrimmed = "",
                patientAliasSnapshot = compoundName,
                birthDateSnapshot = "08/07/2025"
            )

            // Verificar round-trip de códec EDI y Huanca sin separar por espacios
            val ediJson = CredEdiClinicalSnapshotCodec.encodeStateToJson(state)
            val decodedEdi = CredEdiClinicalSnapshotCodec.decodeStateFromJson(ediJson, evalUuid)
            assertEquals(PatientNameStructureMode.LEGACY_COMBINED_UNCONFIRMED, decodedEdi.patientIdentification.nameStructureMode)
            assertEquals(compoundName, decodedEdi.patientIdentification.legacyCombinedFullName)
            assertEquals("", decodedEdi.patientIdentification.firstNames)
            assertEquals("", decodedEdi.patientIdentification.lastNames)

            val huancaState = attachHuancaSession(state, repo.generateNewHuancaEvaluationUuid())
            val huancaHeaderJson = HuancaClinicalSnapshotCodec.encodeHuancaPatientHeaderToJson(huancaState)
            val decodedHuancaHeader = HuancaClinicalSnapshotCodec.decodeHuancaPatientHeaderFromJson(huancaHeaderJson)
            assertEquals(PatientNameStructureMode.LEGACY_COMBINED_UNCONFIRMED, decodedHuancaHeader.patientIdentification.nameStructureMode)
            assertEquals(compoundName, decodedHuancaHeader.patientIdentification.legacyCombinedFullName)
            assertEquals("", decodedHuancaHeader.patientIdentification.firstNames)
            assertEquals("", decodedHuancaHeader.patientIdentification.lastNames)

            // Backfill conserva literalmente el nombre compuesto bajo LEGACY_COMBINED_UNCONFIRMED
            val report = repo.backfillPatientsFromRoomV3()
            assertEquals(listOf(subjectUuid), report.createdPatientMasterUuids)
            val master = (repo.getPatientMasterBySubjectUuid(subjectUuid) as PatientMasterLoadResult.Found).patient
            assertEquals(PatientNameStructureMode.LEGACY_COMBINED_UNCONFIRMED, master.nameStructureMode)
            assertEquals(compoundName, master.legacyCombinedFullName)
            assertEquals(compoundName, master.displayFullName)
            assertEquals("", master.firstNames)
            assertEquals("", master.lastNames)
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // 11. Cero invención de UUID para evaluaciones legadas sin identidad verificable
    // -------------------------------------------------------------------------
    @Test
    fun test11_legacyEvaluationsWithoutVerifiableIdentityNeverGetInventedUuids() = runBlocking {
        val db = CredEdiDatabase.createInMemoryForTesting(context)
        try {
            val repo = CredEdiPersistenceRepository.fromDatabase(
                db,
                createSeparatedCipherProvider(),
                createMonotonicClock()
            )
            val legacyEval1 = repo.generateNewEvaluationUuid()
            val legacyEval2 = repo.generateNewEvaluationUuid()
            assertTrue(
                repo.saveEvaluation(
                    buildEdiState(
                        evaluationUuid = legacyEval1,
                        patientIdentification = PatientIdentificationData(
                            patientIdentifierOrAlias = "Legado Sin Identidad Uno",
                            clinicalRecordCode = "",
                            patientSubjectUuid = null
                        )
                    )
                ) is SaveEvaluationResult.Success
            )
            assertTrue(
                repo.saveEvaluation(
                    buildEdiState(
                        evaluationUuid = legacyEval2,
                        patientIdentification = PatientIdentificationData(
                            patientIdentifierOrAlias = "Legado Sin Identidad Dos",
                            clinicalRecordCode = "12345678",
                            patientSubjectUuid = null
                        )
                    )
                ) is SaveEvaluationResult.Success
            )

            val report = repo.backfillPatientsFromRoomV3()
            assertTrue(report.createdPatientMasterUuids.isEmpty())
            assertEquals(0, report.scannedActiveSubjectsCount)
            assertEquals(2, report.skippedLegacyWithoutVerifiableIdentityCount)
            assertTrue(report.wasIdempotentNoOp)

            // Jamás se inventaron filas en persisted_patients ni vínculos
            assertEquals(0, db.patientDao().countAllPatients())
            assertEquals(0, db.patientIdentityLinkDao().countAll())

            // Permanecen accesibles como expedientes históricos pendientes sin UUID inventado
            val unlinked = repo.listUnlinkedLegacyEvaluationSummaries()
            assertEquals(2, unlinked.size)
            assertTrue(unlinked.all { it.patientIdentification.patientSubjectUuid == null })
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // 12. Historial CRED/EDI filtrado estrictamente por identidad estable (homónimos aislados)
    // -------------------------------------------------------------------------
    @Test
    fun test12_credEdiHistoryFilteredStrictlyByStableIdentity_neverMixesHomonymsOrLegacy() = runBlocking {
        val db = CredEdiDatabase.createInMemoryForTesting(context)
        try {
            val repo = CredEdiPersistenceRepository.fromDatabase(
                db,
                createSeparatedCipherProvider(),
                createMonotonicClock()
            )

            // Dos pacientes distintos con EXACTAMENTE el mismo nombre, apellido, fecha de nacimiento y sexo
            val pA = (repo.createPatientMaster(
                CreatePatientMasterRequest(
                    firstNames = "José Luis",
                    lastNames = "Quispe Mamani",
                    fechaNacimiento = "15/01/2025",
                    sexo = SexoBiologico.NINO,
                    dni = "00100001",
                    activateImmediately = true
                )
            ) as PatientMasterOperationResult.Success).patient

            val pB = (repo.createPatientMaster(
                CreatePatientMasterRequest(
                    firstNames = "José Luis",
                    lastNames = "Quispe Mamani",
                    fechaNacimiento = "15/01/2025",
                    sexo = SexoBiologico.NINO,
                    dni = "00100002",
                    activateImmediately = false
                )
            ) as PatientMasterOperationResult.Success).patient

            val evalA = repo.generateNewEvaluationUuid()
            val evalB = repo.generateNewEvaluationUuid()
            val evalLegacy = repo.generateNewEvaluationUuid()

            assertTrue(
                repo.saveEvaluation(
                    buildEdiState(evalA, pA.toPatientIdentificationData(), "15/01/2025", "15/01/2026", SexoBiologico.NINO)
                ) is SaveEvaluationResult.Success
            )
            repo.registerInitialOrSubsequentControlIdentityLinks(pA.patientSubjectUuid, evalA, pA.dni, pA.displayFullName, pA.fechaNacimiento)

            assertTrue(
                repo.saveEvaluation(
                    buildEdiState(evalB, pB.toPatientIdentificationData(), "15/01/2025", "15/01/2026", SexoBiologico.NINO)
                ) is SaveEvaluationResult.Success
            )
            repo.registerInitialOrSubsequentControlIdentityLinks(pB.patientSubjectUuid, evalB, pB.dni, pB.displayFullName, pB.fechaNacimiento)

            // Evaluación legada homónima sin identidad estable
            assertTrue(
                repo.saveEvaluation(
                    buildEdiState(
                        evalLegacy,
                        PatientIdentificationData(
                            patientIdentifierOrAlias = "José Luis Quispe Mamani",
                            clinicalRecordCode = "",
                            patientSubjectUuid = null
                        ),
                        "15/01/2025",
                        "15/01/2026",
                        SexoBiologico.NINO
                    )
                ) is SaveEvaluationResult.Success
            )

            val historyA = repo.listFilteredEdiHistoryForPatient(pA.patientSubjectUuid)
            val historyB = repo.listFilteredEdiHistoryForPatient(pB.patientSubjectUuid)
            val unlinkedLegacy = repo.listUnlinkedLegacyEvaluationSummaries()

            assertEquals(listOf(evalA), historyA.patientEvaluations.map { it.evaluationUuid })
            assertEquals(1, historyA.unlinkedLegacyEvaluationsCount)

            assertEquals(listOf(evalB), historyB.patientEvaluations.map { it.evaluationUuid })
            assertEquals(1, historyB.unlinkedLegacyEvaluationsCount)

            assertEquals(listOf(evalLegacy), unlinkedLegacy.map { it.evaluationUuid })
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // 13. Historial Huanca sin mezcla entre pacientes
    // -------------------------------------------------------------------------
    @Test
    fun test13_huancaHistoryIsolatedPerPatientMasterWithoutMixing() = runBlocking {
        val db = CredEdiDatabase.createInMemoryForTesting(context)
        try {
            val repo = CredEdiPersistenceRepository.fromDatabase(
                db,
                createSeparatedCipherProvider(),
                createMonotonicClock()
            )
            val pA = (repo.createPatientMaster(
                CreatePatientMasterRequest(
                    firstNames = "Mía",
                    lastNames = "Flores León",
                    fechaNacimiento = "15/01/2025",
                    sexo = SexoBiologico.NINA,
                    dni = "00121212",
                    activateImmediately = true
                )
            ) as PatientMasterOperationResult.Success).patient

            val pB = (repo.createPatientMaster(
                CreatePatientMasterRequest(
                    firstNames = "Mía",
                    lastNames = "Flores León",
                    fechaNacimiento = "15/01/2025",
                    sexo = SexoBiologico.NINA,
                    dni = "00343434",
                    activateImmediately = false
                )
            ) as PatientMasterOperationResult.Success).patient

            val credA1 = repo.generateNewEvaluationUuid()
            val credA2 = repo.generateNewEvaluationUuid()
            val credB1 = repo.generateNewEvaluationUuid()

            val huancaA1 = repo.generateNewHuancaEvaluationUuid()
            val huancaA2 = repo.generateNewHuancaEvaluationUuid(setOf(huancaA1))
            val huancaB1 = repo.generateNewHuancaEvaluationUuid(setOf(huancaA1, huancaA2))

            repo.registerInitialOrSubsequentControlIdentityLinks(pA.patientSubjectUuid, credA1, pA.dni, pA.displayFullName, pA.fechaNacimiento)
            repo.registerInitialOrSubsequentControlIdentityLinks(pA.patientSubjectUuid, credA2, pA.dni, pA.displayFullName, pA.fechaNacimiento)
            repo.registerInitialOrSubsequentControlIdentityLinks(pB.patientSubjectUuid, credB1, pB.dni, pB.displayFullName, pB.fechaNacimiento)

            val stateA1 = attachHuancaSession(buildEdiState(credA1, pA.toPatientIdentificationData()), huancaA1)
            val stateA2 = attachHuancaSession(buildEdiState(credA2, pA.toPatientIdentificationData()), huancaA2)
            val stateB1 = attachHuancaSession(buildEdiState(credB1, pB.toPatientIdentificationData()), huancaB1)

            assertTrue(repo.saveHuancaEvaluation(stateA1, HuancaPersistenceStatus.COMPLETED_READ_ONLY, false) is SaveHuancaEvaluationResult.Success)
            assertTrue(repo.saveHuancaEvaluation(stateA2, HuancaPersistenceStatus.DRAFT, true) is SaveHuancaEvaluationResult.Success)
            assertTrue(repo.saveHuancaEvaluation(stateB1, HuancaPersistenceStatus.COMPLETED_READ_ONLY, false) is SaveHuancaEvaluationResult.Success)

            val huancaListA = repo.listSavedHuancaSummariesForPatientMaster(pA.patientSubjectUuid)
            val huancaListB = repo.listSavedHuancaSummariesForPatientMaster(pB.patientSubjectUuid)

            assertEquals(setOf(huancaA1, huancaA2), huancaListA.map { it.huancaEvaluationUuid }.toSet())
            assertEquals(setOf(huancaB1), huancaListB.map { it.huancaEvaluationUuid }.toSet())
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // 14. Inmutabilidad bit a bit de evaluaciones EDI y Huanca finalizadas
    // -------------------------------------------------------------------------
    @Test
    fun test14_finalizedEdiAndHuancaEvaluationsRemainByteForByteImmutable() = runBlocking {
        val db = CredEdiDatabase.createInMemoryForTesting(context)
        try {
            val repo = CredEdiPersistenceRepository.fromDatabase(
                db,
                createSeparatedCipherProvider(),
                createMonotonicClock()
            )
            val subjectUuid = repo.generateNewPatientSubjectUuid()
            val credUuid = repo.generateNewEvaluationUuid()
            val huancaUuid = repo.generateNewHuancaEvaluationUuid()

            val initialId = PatientIdentificationData.fromLegacyCombinedName(
                combinedFullName = "Andrés Felipe Gómez Pérez",
                clinicalRecordCode = "00665544",
                patientSubjectUuid = subjectUuid
            )
            val completedEdi = attachHuancaSession(
                buildDefinitiveCompletedEdiState(credUuid, initialId),
                huancaUuid
            )

            val ediSave = repo.saveEvaluation(
                state = completedEdi,
                requestedStatus = EvaluationPersistenceStatus.COMPLETED,
                markAsActiveDraft = false
            )
            assertTrue(ediSave is SaveEvaluationResult.Success)
            assertEquals(EvaluationPersistenceStatus.COMPLETED, (ediSave as SaveEvaluationResult.Success).persistedStatus)

            val huancaSave = repo.saveHuancaEvaluation(
                state = completedEdi,
                requestedStatus = HuancaPersistenceStatus.COMPLETED_READ_ONLY,
                markAsActiveDraft = false
            )
            assertTrue(huancaSave is SaveHuancaEvaluationResult.Success)
            repo.registerInitialOrSubsequentControlIdentityLinks(
                patientSubjectUuid = subjectUuid,
                linkedCredEvaluationUuid = credUuid,
                dniTrimmed = "00665544",
                patientAliasSnapshot = "Andrés Felipe Gómez Pérez",
                birthDateSnapshot = completedEdi.fechaNacimiento
            )

            // Capturar snapshot crudo exacto antes de todas las operaciones Room v4
            val ediRowBefore = db.evaluationDao().getByUuid(credUuid)!!
            val huancaRowBefore = db.huancaEvaluationDao().getByUuid(huancaUuid)!!

            // Ejecutar backfill, activación, edición general, corrección de DNI y archivado
            val backfillReport = repo.backfillPatientsFromRoomV3()
            assertEquals(listOf(subjectUuid), backfillReport.createdPatientMasterUuids)
            assertTrue(repo.switchActivePatientMaster(subjectUuid) is PatientMasterOperationResult.Success)
            assertTrue(
                repo.updatePatientMasterGeneralData(
                    UpdatePatientGeneralDataRequest(
                        patientSubjectUuid = subjectUuid,
                        firstNames = "Andrés Felipe",
                        lastNames = "Gómez Pérez",
                        nameStructureMode = PatientNameStructureMode.STRUCTURED_SEPARATE,
                        fechaNacimiento = completedEdi.fechaNacimiento,
                        sexo = SexoBiologico.NINO
                    )
                ) is PatientMasterOperationResult.Success
            )
            assertTrue(
                repo.replaceDniOnPatientMasterAtomically(
                    patientSubjectUuid = subjectUuid,
                    correctedDniTrimmed = "00665545",
                    correctionNote = "Corrección de dígito en ficha maestra"
                ) is PatientMasterOperationResult.Success
            )
            assertTrue(repo.archivePatientMaster(subjectUuid) is PatientMasterOperationResult.Success)

            // Releer filas crudas y verificar igualdad bit a bit absoluta
            val ediRowAfter = db.evaluationDao().getByUuid(credUuid)!!
            val huancaRowAfter = db.huancaEvaluationDao().getByUuid(huancaUuid)!!

            assertEquals(ediRowBefore, ediRowAfter)
            assertEquals(ediRowBefore.encryptedPatientHeader, ediRowAfter.encryptedPatientHeader)
            assertEquals(ediRowBefore.encryptedClinicalPayload, ediRowAfter.encryptedClinicalPayload)
            assertEquals(ediRowBefore.plaintextSha256, ediRowAfter.plaintextSha256)
            assertEquals(ediRowBefore.monotonicRevision, ediRowAfter.monotonicRevision)

            assertEquals(huancaRowBefore, huancaRowAfter)
            assertEquals(huancaRowBefore.encryptedPatientHeader, huancaRowAfter.encryptedPatientHeader)
            assertEquals(huancaRowBefore.encryptedClinicalPayload, huancaRowAfter.encryptedClinicalPayload)
            assertEquals(huancaRowBefore.plaintextSha256, huancaRowAfter.plaintextSha256)
            assertEquals(huancaRowBefore.monotonicRevision, huancaRowAfter.monotonicRevision)
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // 15. Ausencia total de PII sin cifrar en SQLite y detección de manipulación (AAD / SHA-256)
    // -------------------------------------------------------------------------
    @Test
    fun test15_zeroUnencryptedPiiInSqliteRawBytesAndColumns_plusTamperDetection() = runBlocking {
        val dbName = "cred_lote2_pii_audit_${System.nanoTime()}.db"
        deleteDatabaseAndBackups(dbName)
        val cipher = createSeparatedCipherProvider()
        val sensitiveTokens = listOf(
            "Valentina",
            "Esperanza",
            "Huamán",
            "Ccahuana",
            "00876543",
            "19/07/2025"
        )
        var createdUuid = ""

        val db1 = CredEdiDatabase.openFileBackedWithVerifiedMigration(context, dbName, allowMainThreadQueries = true)
        try {
            val repo1 = CredEdiPersistenceRepository.fromDatabase(db1, cipher, createMonotonicClock())
            val res = repo1.createPatientMaster(
                CreatePatientMasterRequest(
                    firstNames = "Valentina Esperanza",
                    lastNames = "Huamán Ccahuana",
                    dni = "00876543",
                    fechaNacimiento = "19/07/2025",
                    sexo = SexoBiologico.NINA,
                    activateImmediately = true
                )
            )
            assertTrue(res is PatientMasterOperationResult.Success)
            createdUuid = (res as PatientMasterOperationResult.Success).patient.patientSubjectUuid
        } finally {
            db1.close()
        }

        // Inspeccionar archivo binario completo en disco (SQLite + WAL/SHM si existieran)
        val dbFile = context.getDatabasePath(dbName)
        val rawUtf8 = String(dbFile.readBytes(), StandardCharsets.ISO_8859_1)
        for (token in sensitiveTokens) {
            assertFalse(
                "El dato personal '$token' jamás debe aparecer en claro dentro del archivo SQLite.",
                rawUtf8.contains(token, ignoreCase = true)
            )
        }

        // Inspeccionar todas las columnas SQL de persisted_patients y persisted_patient_identity_links
        val rawSqlite = SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        try {
            listOf(PersistedPatientEntity.TABLE_NAME, "persisted_patient_identity_links").forEach { table ->
                rawSqlite.rawQuery("SELECT * FROM $table", null).use { cursor ->
                    assertTrue("La tabla $table debe tener filas.", cursor.moveToFirst())
                    do {
                        for (col in 0 until cursor.columnCount) {
                            val value = cursor.getString(col) ?: ""
                            for (token in sensitiveTokens) {
                                assertFalse(
                                    "Columna ${cursor.getColumnName(col)} de $table filtró '$token'.",
                                    value.contains(token, ignoreCase = true)
                                )
                            }
                        }
                    } while (cursor.moveToNext())
                }
            }
        } finally {
            rawSqlite.close()
        }

        // Reabrir y verificar detección de manipulación SHA-256
        val db2 = CredEdiDatabase.openFileBackedWithVerifiedMigration(context, dbName, allowMainThreadQueries = true)
        try {
            val repo2 = CredEdiPersistenceRepository.fromDatabase(db2, cipher, createMonotonicClock())
            db2.openHelper.writableDatabase.execSQL(
                "UPDATE persisted_patients SET plaintext_sha256 = ? WHERE patient_subject_uuid = ?",
                arrayOf("0".repeat(64), createdUuid)
            )
            val byUuid = repo2.getPatientMasterBySubjectUuid(createdUuid)
            assertTrue("Debe detectar alteración de SHA-256.", byUuid is PatientMasterLoadResult.CorruptedOrUnreadable)
            val active = repo2.getActivePatientMaster()
            assertTrue("El paciente activo alterado debe reportar CorruptedOrUnavailable.", active is ActivePatientLookupResult.CorruptedOrUnavailable)
        } finally {
            db2.close()
            deleteDatabaseAndBackups(dbName)
        }
    }
}
