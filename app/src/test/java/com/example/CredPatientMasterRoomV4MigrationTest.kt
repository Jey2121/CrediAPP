package com.example

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.example.model.CredEdiUiState
import com.example.model.EdiBirthMaturityCondition
import com.example.model.EvaluationPersistenceStatus
import com.example.model.HuancaInformationSource
import com.example.model.HuancaMilestoneRating
import com.example.model.HuancaOfficialCatalog
import com.example.model.HuancaPersistenceStatus
import com.example.model.PatientIdentificationData
import com.example.model.PatientSubjectIdGenerator
import com.example.model.SexoBiologico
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
import com.example.persistence.PatientIdentityLinkStatus
import com.example.persistence.PatientIdentityLinkType
import com.example.persistence.PatientNameStructureMode
import com.example.persistence.PatientSourceOrigin
import com.example.persistence.PersistedPatientEntity
import com.example.persistence.PersistedPatientIdentityLinkEntity
import com.example.persistence.PersistedPatientProfileCodec
import com.example.persistence.PersistedPatientProfilePayload
import com.example.persistence.PersistedPatientRecordStatus
import com.example.persistence.PreMigrationBackupVerificationException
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
import java.io.File
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException

/**
 * ROOM v4 — LOTE 1:
 * Suite obligatoria de verificación de esquema `persisted_patients`, garantías SQL de exclusividad
 * del paciente activo, cifrado AES-256-GCM/AAD/SHA-256, migración estrictamente aditiva `v3 -> v4`,
 * respaldo verificado `.v3_verified_backup` (incluyendo WAL e integridad criptográfica de vínculos),
 * recuperación transaccional ante fallos, protección jerárquica `v4` y cadena completa `v1 -> v2 -> v3 -> v4`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CredPatientMasterRoomV4MigrationTest {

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

    private fun buildEncryptedPatientEntity(
        cipher: JvmAesGcmCipherProvider,
        subjectUuid: String,
        firstNames: String = "Mateo",
        lastNames: String = "De la Cruz Quispe",
        legacyCombinedFullName: String = "",
        nameStructureMode: PatientNameStructureMode = PatientNameStructureMode.STRUCTURED_SEPARATE,
        dni: String = "00451234",
        fechaNacimiento: String = "15/01/2026",
        sexoCode: String? = SexoBiologico.NINO.name,
        esPrematuro: Boolean = false,
        egSemanas: Int? = null,
        recordStatus: PersistedPatientRecordStatus = PersistedPatientRecordStatus.ACTIVE,
        isActivePatient: Boolean = false,
        sourceOrigin: PatientSourceOrigin = PatientSourceOrigin.USER_CREATED,
        nowMillis: Long = 1710000000000L,
        revision: Long = 1L
    ): PersistedPatientEntity {
        val payload = PersistedPatientProfilePayload(
            patientSubjectUuid = subjectUuid,
            nameStructureMode = nameStructureMode,
            firstNames = firstNames,
            lastNames = lastNames,
            legacyCombinedFullName = legacyCombinedFullName,
            dni = dni,
            fechaNacimiento = fechaNacimiento,
            sexoCode = sexoCode,
            esPrematuro = esPrematuro,
            egSemanas = egSemanas,
            egDias = 0,
            ediBirthMaturityCondition = if (esPrematuro) {
                EdiBirthMaturityCondition.CONFIRMED_PRETERM.name
            } else {
                EdiBirthMaturityCondition.CONFIRMED_TERM.name
            },
            ediEgRegistrada = egSemanas != null
        )
        return PersistedPatientProfileCodec.encryptToEntity(
            payload = payload,
            patientSubjectHmac = cipher.computePatientIdentityHmac("SUBJECT|$subjectUuid"),
            cipherProvider = cipher,
            recordStatus = recordStatus,
            isActivePatient = isActivePatient,
            sourceOrigin = sourceOrigin,
            createdAtEpochMillis = nowMillis,
            updatedAtEpochMillis = nowMillis,
            monotonicRevision = revision
        )
    }

    // =========================================================================
    // 1. CREACIÓN CORRECTA DE BASE ROOM v4 NUEVA + PRIVACIDAD + CIFRADO AEAD
    // =========================================================================

    @Test
    fun freshRoomV4Database_createsExactPersistedPatientsSchema_noPlaintextPiiColumns_andEnforcesAeadSha256(): Unit = runBlocking {
        val dbName = "test_room_v4_fresh_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        val cipher = createSeparatedCipherProvider()

        try {
            val db = CredEdiDatabase.openFileBackedWithVerifiedMigration(
                context = context,
                databaseName = dbName,
                allowMainThreadQueries = true
            )
            try {
                // Aliases criptográficos de Android Keystore permanecen 100% intactos
                assertEquals("cred_edi_clinical_master_key_v1", CredEdiCryptoManager.DEFAULT_KEYSTORE_ALIAS)
                assertEquals("cred_edi_huanca_patient_index_hmac_key_v1", CredEdiCryptoManager.DEFAULT_PATIENT_INDEX_HMAC_KEYSTORE_ALIAS)

                // Verificar user_version = 4 y las 4 tablas
                val version = db.openHelper.readableDatabase.version
                assertEquals(4, version)

                val columns = readTableColumnNames(db, PersistedPatientEntity.TABLE_NAME)
                assertEquals(
                    listOf(
                        "patient_subject_uuid",
                        "patient_subject_hmac",
                        "schema_version",
                        "record_status",
                        "is_active_patient",
                        "active_patient_exclusivity_key",
                        "name_structure_mode",
                        "source_origin",
                        "created_at_epoch_millis",
                        "updated_at_epoch_millis",
                        "monotonic_revision",
                        "encrypted_patient_profile",
                        "plaintext_sha256"
                    ),
                    columns
                )

                // Ninguna columna en claro almacena nombres, apellidos, DNI ni fecha de nacimiento
                val forbiddenPlaintextColumns = setOf(
                    "first_names", "last_names", "nombres", "apellidos", "full_name",
                    "dni", "clinical_record_code", "fecha_nacimiento", "birth_date"
                )
                assertTrue(columns.none { it.lowercase() in forbiddenPlaintextColumns })

                // Insertar ficha maestra cifrada y comprobar confidencialidad en SQLite + integridad AEAD/SHA-256
                val subjectUuid = PatientSubjectIdGenerator.generateUniqueSubjectUuid()
                val entity = buildEncryptedPatientEntity(
                    cipher = cipher,
                    subjectUuid = subjectUuid,
                    firstNames = "María del Carmen",
                    lastNames = "De la Cruz Vargas",
                    dni = "00789123",
                    fechaNacimiento = "22/03/2026",
                    isActivePatient = true
                )
                db.patientDao().insertAsExclusiveActivePatientAtomically(entity)

                val stored = db.patientDao().getActivePatient()
                assertNotNull(stored)
                assertEquals(subjectUuid, stored!!.patientSubjectUuid)
                assertEquals(PersistedPatientEntity.ACTIVE_PATIENT_EXCLUSIVITY_TOKEN, stored.activePatientExclusivityKey)

                // Comprobar que el archivo SQLite y la fila no contienen DNI, nombres ni fecha en texto plano
                val rawRowDump = buildString {
                    append(stored.patientSubjectUuid)
                    append(stored.patientSubjectHmac)
                    append(stored.encryptedPatientProfile)
                    append(stored.plaintextSha256)
                }
                assertFalse(rawRowDump.contains("00789123"))
                assertFalse(rawRowDump.contains("María del Carmen"))
                assertFalse(rawRowDump.contains("De la Cruz Vargas"))
                assertFalse(rawRowDump.contains("22/03/2026"))

                // Descifrado verificado
                val decoded = PersistedPatientProfileCodec.decryptAndVerifyEntity(stored, cipher)
                assertEquals("María del Carmen", decoded.firstNames)
                assertEquals("De la Cruz Vargas", decoded.lastNames)
                assertEquals("00789123", decoded.dni)
                assertEquals("22/03/2026", decoded.fechaNacimiento)

                // Manipulación de AAD (intercambiar ciphertext a otro patient_subject_uuid) DEBE FALLAR
                val swappedUuidEntity = stored.copy(patientSubjectUuid = PatientSubjectIdGenerator.generateUniqueSubjectUuid(setOf(subjectUuid)))
                assertThrowsSecurityException("AAD debe rechazar ciphertext trasladado a otro patient_subject_uuid") {
                    PersistedPatientProfileCodec.decryptAndVerifyEntity(swappedUuidEntity, cipher)
                }

                // Manipulación de SHA-256 almacenado DEBE FALLAR
                val tamperedShaEntity = stored.copy(plaintextSha256 = "0".repeat(64))
                assertThrowsSecurityException("SHA-256 alterado debe ser rechazado post-descifrado") {
                    PersistedPatientProfileCodec.decryptAndVerifyEntity(tamperedShaEntity, cipher)
                }
            } finally {
                db.close()
            }
        } finally {
            deleteDatabaseArtifacts(dbFile)
        }
    }

    // =========================================================================
    // 2, 3, 4 y 5. MIGRACIÓN REAL v3 -> v4 + RESPALDO VERIFICADO (WAL Y VÍNCULOS)
    //              + CONSERVACIÓN BYTE A BYTE + PARIDAD DE ÍNDICES Y TRIGGERS
    // =========================================================================

    @Test
    fun realMigrationV3ToV4_createsVerifiedV3BackupWithWalAndLinkDigests_preservesAllHistoricalBytes_andMatchesFreshParity(): Unit = runBlocking {
        val freshDbName = "test_v4_fresh_parity_${System.nanoTime()}.db"
        val migratedDbName = "test_v3_to_v4_migrated_${System.nanoTime()}.db"
        val freshFile = context.getDatabasePath(freshDbName)
        val migratedFile = context.getDatabasePath(migratedDbName)
        val cipher = createSeparatedCipherProvider()

        try {
            // 1. Sembrar una base SQLite Room v3 real en disco CON WAL activo + EDI + Huanca + Vínculos v3
            val seeded = createPopulatedV3DatabaseOnDiskWithWal(migratedFile, cipher)

            // Capturar snapshot byte-a-byte de las 3 tablas v3 ANTES de migrar
            val preMigrationEdiRows = readRawTableRowsFromSqliteFile(migratedFile, "persisted_evaluations", "evaluation_uuid")
            val preMigrationHuancaRows = readRawTableRowsFromSqliteFile(migratedFile, "persisted_huanca_evaluations", "huanca_evaluation_uuid")
            val preMigrationLinkRows = readRawTableRowsFromSqliteFile(migratedFile, PersistedPatientIdentityLinkEntity.TABLE_NAME, "link_uuid")
            val preMigrationV3Indexes = readSqliteMasterObjectsFromFile(migratedFile, "index", PersistedPatientIdentityLinkEntity.TABLE_NAME)
            val preMigrationV3Triggers = readSqliteMasterObjectsFromFile(migratedFile, "trigger", PersistedPatientIdentityLinkEntity.TABLE_NAME)

            assertEquals(2, preMigrationEdiRows.size)
            assertEquals(2, preMigrationHuancaRows.size)
            assertEquals(4, preMigrationLinkRows.size)

            // 2. Abrir base nueva v4 y migrar la base v3 -> v4 mediante openFileBackedWithVerifiedMigration
            val freshDb = CredEdiDatabase.openFileBackedWithVerifiedMigration(context, freshDbName, allowMainThreadQueries = true)
            val migratedDb = CredEdiDatabase.openFileBackedWithVerifiedMigration(context, migratedDbName, allowMainThreadQueries = true)

            try {
                // 3. Auditar el reporte de respaldo verificado .v3_verified_backup
                val v3BackupReport = CredEdiDatabaseMigrationAndBackupManager.lastV3BackupVerificationReport
                assertNotNull("Debe generarse el informe de respaldo previo v3", v3BackupReport)
                assertTrue("El respaldo v3 debe estar verificado: ${v3BackupReport!!.failureReason}", v3BackupReport.isVerified)
                assertEquals(3, v3BackupReport.sourceSchemaVersion)
                assertEquals(3, v3BackupReport.backupSchemaVersion)
                assertEquals("ok", v3BackupReport.integrityCheckResult.lowercase())
                assertTrue("El checkpoint WAL debe quedar verificado", v3BackupReport.walCheckpointVerified)
                assertEquals(2, v3BackupReport.sourceEdiEvaluationCount)
                assertEquals(2, v3BackupReport.backupEdiEvaluationCount)
                assertEquals(2, v3BackupReport.sourceHuancaEvaluationCount)
                assertEquals(2, v3BackupReport.backupHuancaEvaluationCount)
                assertEquals(4, v3BackupReport.sourceIdentityLinkCount)
                assertEquals(4, v3BackupReport.backupIdentityLinkCount)
                assertEquals(4, v3BackupReport.verifiedIdentityLinkDigestMap.size)
                assertEquals(2, v3BackupReport.verifiedEdiCipherDigestMap.size)
                assertEquals(2, v3BackupReport.verifiedHuancaCipherDigestMap.size)
                assertEquals(seeded.ediShaMap.mapValues { "${it.value}@1" }, v3BackupReport.verifiedEvaluationSha256Map)
                assertEquals(seeded.huancaShaMap.mapValues { "${it.value}@1" }, v3BackupReport.verifiedHuancaSha256Map)

                val v3BackupFile = File(v3BackupReport.backupDatabasePath)
                assertTrue("El archivo .v3_verified_backup debe existir en disco", v3BackupFile.exists())
                assertTrue(v3BackupFile.name.endsWith(CredEdiDatabaseMigrationAndBackupManager.BACKUP_V3_SUFFIX))

                // En Lote 1 NO debe realizarse incorporación automática en persisted_patients
                assertEquals(
                    "Lote 1 no debe poblar automáticamente persisted_patients durante la migración",
                    0,
                    migratedDb.patientDao().countAllPatients()
                )

                // 4. Verificar conservación BYTE A BYTE de las 3 tablas históricas v3 tras MIGRATION_3_4
                val postMigrationEdiRows = readRawTableRowsFromRoomDb(migratedDb, "persisted_evaluations", "evaluation_uuid")
                val postMigrationHuancaRows = readRawTableRowsFromRoomDb(migratedDb, "persisted_huanca_evaluations", "huanca_evaluation_uuid")
                val postMigrationLinkRows = readRawTableRowsFromRoomDb(migratedDb, PersistedPatientIdentityLinkEntity.TABLE_NAME, "link_uuid")

                assertEquals("persisted_evaluations debe conservarse byte a byte tras v3->v4", preMigrationEdiRows, postMigrationEdiRows)
                assertEquals("persisted_huanca_evaluations debe conservarse byte a byte tras v3->v4", preMigrationHuancaRows, postMigrationHuancaRows)
                assertEquals("persisted_patient_identity_links debe conservarse byte a byte tras v3->v4", preMigrationLinkRows, postMigrationLinkRows)

                // Verificar descifrado íntegro vía repositorio sin pérdida
                val repo = CredEdiPersistenceRepository(
                    evaluationDao = migratedDb.evaluationDao(),
                    cipherProvider = cipher,
                    huancaEvaluationDao = migratedDb.huancaEvaluationDao(),
                    patientIdentityLinkDao = migratedDb.patientIdentityLinkDao()
                )
                assertTrue(repo.loadEvaluationByUuid(seeded.ediDniUuid) is LoadEvaluationResult.Success)
                assertTrue(repo.loadEvaluationByUuid(seeded.ediNoDniUuid) is LoadEvaluationResult.Success)
                assertTrue(repo.loadHuancaEvaluationByUuid(seeded.huancaDniUuid) is LoadHuancaEvaluationResult.Success)
                assertTrue(repo.loadHuancaEvaluationByUuid(seeded.huancaNoDniUuid) is LoadHuancaEvaluationResult.Success)
                assertNotNull(repo.findActiveDniLinkRecord("00451234"))

                // 5. Verificar paridad exacta de índices y triggers entre base nueva v4 y migrada v3->v4
                val freshPatientIndexes = readSqliteMasterObjects(freshDb, "index", PersistedPatientEntity.TABLE_NAME)
                val migratedPatientIndexes = readSqliteMasterObjects(migratedDb, "index", PersistedPatientEntity.TABLE_NAME)
                assertEquals(
                    setOf(
                        PersistedPatientEntity.INDEX_SUBJECT_HMAC,
                        PersistedPatientEntity.INDEX_ACTIVE_EXCLUSIVITY,
                        PersistedPatientEntity.INDEX_RECORD_STATUS,
                        PersistedPatientEntity.INDEX_UPDATED_AT
                    ),
                    freshPatientIndexes.keys
                )
                assertEquals(freshPatientIndexes.keys, migratedPatientIndexes.keys)

                val freshPatientTriggers = readSqliteMasterObjects(freshDb, "trigger", PersistedPatientEntity.TABLE_NAME)
                val migratedPatientTriggers = readSqliteMasterObjects(migratedDb, "trigger", PersistedPatientEntity.TABLE_NAME)
                assertEquals(
                    setOf(
                        PersistedPatientEntity.TRIGGER_VALIDATE_INSERT,
                        PersistedPatientEntity.TRIGGER_VALIDATE_UPDATE
                    ),
                    freshPatientTriggers.keys
                )
                assertEquals(freshPatientTriggers.keys, migratedPatientTriggers.keys)

                // Los índices y triggers de Room v3 deben permanecer 100% intactos
                val postV3Indexes = readSqliteMasterObjects(migratedDb, "index", PersistedPatientIdentityLinkEntity.TABLE_NAME)
                val postV3Triggers = readSqliteMasterObjects(migratedDb, "trigger", PersistedPatientIdentityLinkEntity.TABLE_NAME)
                assertEquals(preMigrationV3Indexes.keys, postV3Indexes.keys)
                assertEquals(preMigrationV3Triggers.keys, postV3Triggers.keys)
            } finally {
                freshDb.close()
                migratedDb.close()
            }
        } finally {
            deleteDatabaseArtifacts(freshFile)
            deleteDatabaseArtifacts(migratedFile)
        }
    }

    @Test
    fun verifiedV3Backup_detectsTamperedIdentityLinkCiphertextAndAbortsMigrationWithoutTouchingOriginalV3(): Unit = runBlocking {
        val dbName = "test_v3_backup_tamper_abort_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        val cipher = createSeparatedCipherProvider()

        try {
            createPopulatedV3DatabaseOnDiskWithWal(dbFile, cipher)

            // 1. Verificar que verifyBackupFileAgainstExpected detecta manipulación de un vínculo cifrado aunque el conteo de filas sea igual
            val backupCopy = File(dbFile.parentFile, "${dbFile.name}.tampered_copy")
            val validReport = CredEdiDatabaseMigrationAndBackupManager.createAndVerifyConsistentBackup(
                sourceDbFile = dbFile,
                targetBackupFile = backupCopy,
                expectedSchemaVersion = 3
            )
            assertTrue(validReport.isVerified)

            // Alterar encrypted_link_metadata de un vínculo en la copia manteniendo idéntico el conteo de filas (4)
            SQLiteDatabase.openDatabase(backupCopy.absolutePath, null, SQLiteDatabase.OPEN_READWRITE).use { tamperedDb ->
                tamperedDb.execSQL(
                    "UPDATE persisted_patient_identity_links SET encrypted_link_metadata = 'v1:TAMPERED_DATA' WHERE rowid = (SELECT MIN(rowid) FROM persisted_patient_identity_links)"
                )
            }
            val tamperedVerifyReport = CredEdiDatabaseMigrationAndBackupManager.verifyBackupFileAgainstExpected(
                sourceDbFile = dbFile,
                backupFile = backupCopy,
                expectedVersion = 3,
                expectedSha256Map = validReport.verifiedEvaluationSha256Map,
                expectedHuancaSha256Map = validReport.verifiedHuancaSha256Map,
                expectedIdentityLinkDigestMap = validReport.verifiedIdentityLinkDigestMap,
                expectedEdiCipherDigestMap = validReport.verifiedEdiCipherDigestMap,
                expectedHuancaCipherDigestMap = validReport.verifiedHuancaCipherDigestMap
            )
            assertFalse(
                "Un vínculo cifrado alterado con mismo conteo de filas debe fallar la verificación del respaldo v3",
                tamperedVerifyReport.isVerified
            )
            assertEquals(4, tamperedVerifyReport.backupIdentityLinkCount)
            assertTrue(tamperedVerifyReport.failureReason!!.contains("vínculos de identidad cifrados"))
            backupCopy.delete()

            // 2. Simular corrupción en base v3 origen -> prepareVerifiedV3BackupIfNeeded debe lanzar excepción SIN modificar el archivo original
            RandomAccessFile(dbFile, "rw").use { raf ->
                assertTrue(raf.length() > 256L)
                raf.seek(100L)
                raf.write(ByteArray(64) { 0x5E.toByte() })
                raf.fd.sync()
            }
            val originalCorruptedBytes = dbFile.readBytes()

            var migrationStopped = false
            try {
                CredEdiDatabase.openFileBackedWithVerifiedMigration(context, dbName, allowMainThreadQueries = true)
            } catch (_: PreMigrationBackupVerificationException) {
                migrationStopped = true
            }
            assertTrue("Si falla la verificación previa v3, la migración debe detenerse con PreMigrationBackupVerificationException", migrationStopped)
            assertTrue(
                "La base v3 original no debe ser sobrescrita si falla el respaldo previo",
                originalCorruptedBytes.contentEquals(dbFile.readBytes())
            )
        } finally {
            deleteDatabaseArtifacts(dbFile)
        }
    }

    // =========================================================================
    // 6 y 7. GARANTÍAS SQL: RECHAZO DE DOS PACIENTES ACTIVOS, ARCHIVADOS ACTIVOS
    //        Y ESTADOS INVÁLIDOS EN BASE NUEVA v4 Y MIGRADA v3 -> v4
    // =========================================================================

    @Test
    fun sqlExclusivityAndTriggers_rejectTwoActivePatients_archivedActive_andInvalidStates_onBothFreshAndMigratedV4(): Unit = runBlocking {
        val freshDbName = "test_v4_sql_fresh_${System.nanoTime()}.db"
        val migratedDbName = "test_v4_sql_migrated_${System.nanoTime()}.db"
        val freshFile = context.getDatabasePath(freshDbName)
        val migratedFile = context.getDatabasePath(migratedDbName)
        val cipher = createSeparatedCipherProvider()

        try {
            createPopulatedV3DatabaseOnDiskWithWal(migratedFile, cipher)
            val freshDb = CredEdiDatabase.openFileBackedWithVerifiedMigration(context, freshDbName, allowMainThreadQueries = true)
            val migratedDb = CredEdiDatabase.openFileBackedWithVerifiedMigration(context, migratedDbName, allowMainThreadQueries = true)

            try {
                for ((label, db) in listOf("FRESH_V4" to freshDb, "MIGRATED_V3_TO_V4" to migratedDb)) {
                    val dao = db.patientDao()
                    val subjA = PatientSubjectIdGenerator.generateUniqueSubjectUuid()
                    val subjB = PatientSubjectIdGenerator.generateUniqueSubjectUuid(setOf(subjA))
                    val subjC = PatientSubjectIdGenerator.generateUniqueSubjectUuid(setOf(subjA, subjB))

                    val patientA = buildEncryptedPatientEntity(cipher, subjA, firstNames = "Ana", isActivePatient = true)
                    val patientBInactive = buildEncryptedPatientEntity(cipher, subjB, firstNames = "Bruno", isActivePatient = false)
                    dao.insertStrict(patientA)
                    dao.insertStrict(patientBInactive)
                    assertEquals(1, dao.countActivePatients())

                    // 6a. Rechazo SQL de un segundo paciente activo mediante INSERT
                    val secondActiveC = buildEncryptedPatientEntity(cipher, subjC, firstNames = "Carlos", isActivePatient = true)
                    assertThrowsConstraint("$label: SQLite debe rechazar un segundo paciente activo en INSERT") {
                        dao.insertStrict(secondActiveC)
                    }

                    // 6b. Rechazo SQL de un segundo paciente activo mediante UPDATE
                    assertThrowsConstraint("$label: SQLite debe rechazar un segundo paciente activo en UPDATE") {
                        dao.updateStrict(
                            patientBInactive.copy(
                                isActivePatient = true,
                                activePatientExclusivityKey = PersistedPatientEntity.ACTIVE_PATIENT_EXCLUSIVITY_TOKEN
                            )
                        )
                    }

                    // 6c. Rechazo de paciente activo con clave distinta a CURRENT_ACTIVE_PATIENT o NULL
                    val badActiveNullKey = buildEncryptedPatientEntity(cipher, subjC, isActivePatient = false).copy(
                        isActivePatient = true,
                        activePatientExclusivityKey = null
                    )
                    assertThrowsConstraint("$label: paciente activo con active_patient_exclusivity_key NULL debe ser rechazado") {
                        dao.insertStrict(badActiveNullKey)
                    }

                    val badActiveWrongKey = buildEncryptedPatientEntity(cipher, subjC, isActivePatient = false).copy(
                        isActivePatient = true,
                        activePatientExclusivityKey = "OTRA_CLAVE"
                    )
                    assertThrowsConstraint("$label: paciente activo con clave distinta a CURRENT_ACTIVE_PATIENT debe ser rechazado") {
                        dao.insertStrict(badActiveWrongKey)
                    }

                    // 6d. Rechazo de paciente NO activo con active_patient_exclusivity_key NO NULL
                    val badInactiveWithKey = buildEncryptedPatientEntity(cipher, subjC, isActivePatient = false).copy(
                        isActivePatient = false,
                        activePatientExclusivityKey = "CLAVE_RESIDUAL"
                    )
                    assertThrowsConstraint("$label: paciente inactivo con clave no nula debe ser rechazado") {
                        dao.insertStrict(badInactiveWithKey)
                    }

                    // 7a. Rechazo de activación de paciente INACTIVE_ARCHIVED en INSERT
                    val archivedActiveInsert = buildEncryptedPatientEntity(
                        cipher = cipher,
                        subjectUuid = subjC,
                        recordStatus = PersistedPatientRecordStatus.INACTIVE_ARCHIVED,
                        isActivePatient = false
                    ).copy(
                        isActivePatient = true,
                        activePatientExclusivityKey = PersistedPatientEntity.ACTIVE_PATIENT_EXCLUSIVITY_TOKEN
                    )
                    assertThrowsConstraint("$label: paciente INACTIVE_ARCHIVED activo en INSERT debe ser rechazado") {
                        dao.insertStrict(archivedActiveInsert)
                    }

                    // 7b. Rechazo de activación de paciente INACTIVE_ARCHIVED en UPDATE
                    val archivedRows = dao.archivePatientAtomically(subjB, updatedAtEpochMillis = 1710000100000L)
                    assertEquals(1, archivedRows)
                    val archivedB = dao.getBySubjectUuid(subjB)!!
                    assertEquals(PersistedPatientRecordStatus.INACTIVE_ARCHIVED.name, archivedB.recordStatus)
                    assertFalse(archivedB.isActivePatient)
                    assertNull(archivedB.activePatientExclusivityKey)

                    assertThrowsConstraint("$label: UPDATE no puede activar paciente INACTIVE_ARCHIVED") {
                        dao.updateStrict(
                            archivedB.copy(
                                isActivePatient = true,
                                activePatientExclusivityKey = PersistedPatientEntity.ACTIVE_PATIENT_EXCLUSIVITY_TOKEN
                            )
                        )
                    }

                    // 7c. Rechazo de estados inválidos (record_status, name_structure_mode, source_origin)
                    assertThrowsConstraint("$label: record_status inválido debe ser rechazado") {
                        dao.insertStrict(buildEncryptedPatientEntity(cipher, subjC, isActivePatient = false).copy(recordStatus = "DELETED_INVALID"))
                    }
                    assertThrowsConstraint("$label: name_structure_mode inválido debe ser rechazado") {
                        dao.insertStrict(buildEncryptedPatientEntity(cipher, subjC, isActivePatient = false).copy(nameStructureMode = "AUTO_SPLIT"))
                    }
                    assertThrowsConstraint("$label: source_origin inválido debe ser rechazado") {
                        dao.insertStrict(buildEncryptedPatientEntity(cipher, subjC, isActivePatient = false).copy(sourceOrigin = "UNKNOWN"))
                    }

                    // Baja lógica del paciente activo A -> deja 0 activos sin promover automáticamente a nadie
                    assertEquals(1, dao.archivePatientAtomically(subjA, updatedAtEpochMillis = 1710000200000L))
                    assertEquals(0, dao.countActivePatients())
                    assertNull(dao.getActivePatient())
                }
            } finally {
                freshDb.close()
                migratedDb.close()
            }
        } finally {
            deleteDatabaseArtifacts(freshFile)
            deleteDatabaseArtifacts(migratedFile)
        }
    }

    // =========================================================================
    // 8. RECUPERACIÓN TRANSACCIONAL ANTE FALLOS Y CONCURRENCIA
    // =========================================================================

    @Test
    fun transactionalActivePatientSwitching_rollsBackOnFailure_andRemainsExclusiveUnderConcurrency(): Unit = runBlocking {
        val db = CredEdiDatabase.createInMemoryForTesting(context)
        val cipher = createSeparatedCipherProvider()

        try {
            val dao = db.patientDao()
            val subjA = PatientSubjectIdGenerator.generateUniqueSubjectUuid()
            val subjB = PatientSubjectIdGenerator.generateUniqueSubjectUuid(setOf(subjA))
            val subjArchived = PatientSubjectIdGenerator.generateUniqueSubjectUuid(setOf(subjA, subjB))

            val entityA = buildEncryptedPatientEntity(cipher, subjA, firstNames = "Paciente A", isActivePatient = true)
            val entityB = buildEncryptedPatientEntity(cipher, subjB, firstNames = "Paciente B", isActivePatient = false)
            val entityArchived = buildEncryptedPatientEntity(
                cipher = cipher,
                subjectUuid = subjArchived,
                firstNames = "Paciente Archivado",
                recordStatus = PersistedPatientRecordStatus.INACTIVE_ARCHIVED,
                isActivePatient = false
            )

            dao.insertAsExclusiveActivePatientAtomically(entityA)
            dao.insertStrict(entityB)
            dao.insertStrict(entityArchived)

            // 1. Cambio fallido hacia paciente inexistente -> ROLLBACK íntegro: A sigue activo
            var nonexistentFailed = false
            try {
                dao.switchActivePatientAtomically("PATIENT_INEXISTENTE", updatedAtEpochMillis = 1710001000000L)
            } catch (_: IllegalStateException) {
                nonexistentFailed = true
            }
            assertTrue(nonexistentFailed)
            assertEquals(subjA, dao.getActivePatient()?.patientSubjectUuid)
            assertEquals(1, dao.countActivePatients())

            // 2. Cambio fallido hacia paciente INACTIVE_ARCHIVED -> ROLLBACK íntegro: A sigue activo
            var archivedSwitchFailed = false
            try {
                dao.switchActivePatientAtomically(subjArchived, updatedAtEpochMillis = 1710001005000L)
            } catch (_: IllegalStateException) {
                archivedSwitchFailed = true
            }
            assertTrue(archivedSwitchFailed)
            assertEquals(subjA, dao.getActivePatient()?.patientSubjectUuid)
            assertEquals(1, dao.countActivePatients())

            // 3. insertAsExclusiveActivePatientAtomically fallido por HMAC duplicado -> ROLLBACK: A sigue activo
            val duplicateHmacEntity = buildEncryptedPatientEntity(
                cipher = cipher,
                subjectUuid = PatientSubjectIdGenerator.generateUniqueSubjectUuid(setOf(subjA, subjB, subjArchived)),
                isActivePatient = true
            ).copy(patientSubjectHmac = entityA.patientSubjectHmac)
            assertThrowsConstraint("Inserción exclusiva con patient_subject_hmac duplicado debe hacer rollback") {
                dao.insertAsExclusiveActivePatientAtomically(duplicateHmacEntity)
            }
            assertEquals("Tras rollback, A debe seguir siendo el único paciente activo", subjA, dao.getActivePatient()?.patientSubjectUuid)
            assertEquals(1, dao.countActivePatients())

            // 4. Cambio válido A -> B
            dao.switchActivePatientAtomically(subjB, updatedAtEpochMillis = 1710001010000L)
            assertEquals(subjB, dao.getActivePatient()?.patientSubjectUuid)
            assertEquals(1, dao.countActivePatients())
            val reloadedA = dao.getBySubjectUuid(subjA)!!
            assertFalse(reloadedA.isActivePatient)
            assertNull(reloadedA.activePatientExclusivityKey)

            // 5. Cambios concurrentes alternando A <-> B -> jamás existen 2 activos
            val targets = List(12) { idx -> if (idx % 2 == 0) subjA else subjB }
            coroutineScope {
                targets.mapIndexed { idx, target ->
                    async(Dispatchers.Default) {
                        dao.switchActivePatientAtomically(target, updatedAtEpochMillis = 1710002000000L + idx)
                    }
                }.awaitAll()
            }
            assertEquals("Tras cambios concurrentes debe existir exactamente 1 paciente activo", 1, dao.countActivePatients())
            val finalActive = dao.getActivePatient()
            assertNotNull(finalActive)
            assertTrue(finalActive!!.patientSubjectUuid == subjA || finalActive.patientSubjectUuid == subjB)
        } finally {
            db.close()
        }
    }

    // =========================================================================
    // 9. PROTECCIÓN JERÁRQUICA DE BASES ROOM v4 EXISTENTES
    // =========================================================================

    @Test
    fun roomV4HierarchicalBackupProtection_rejectsRegressiveRestoresOnHealthyV4_andBlocksAutoRestoreOnDamagedV4(): Unit = runBlocking {
        val dbName = "test_v4_hierarchical_protection_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        val cipher = createSeparatedCipherProvider()

        try {
            // 1. Crear base v3 y migrarla a v4 generando .v3_verified_backup
            createPopulatedV3DatabaseOnDiskWithWal(dbFile, cipher)
            val migratedDb = CredEdiDatabase.openFileBackedWithVerifiedMigration(context, dbName, allowMainThreadQueries = true)
            val v3BackupFile = File(CredEdiDatabaseMigrationAndBackupManager.lastV3BackupVerificationReport!!.backupDatabasePath)
            assertTrue(v3BackupFile.exists())

            // Insertar un paciente maestro en v4 para verificar su preservación
            val subjectV4 = PatientSubjectIdGenerator.generateUniqueSubjectUuid()
            migratedDb.patientDao().insertAsExclusiveActivePatientAtomically(
                buildEncryptedPatientEntity(cipher, subjectV4, firstNames = "Sofía V4", isActivePatient = true)
            )
            migratedDb.close()

            // 2. Intentar sobrescribir base v4 SANA con respaldo v3 -> RECHAZADO
            val rejectedV3OverHealthyV4 = CredEdiDatabaseMigrationAndBackupManager.restoreFromVerifiedV3BackupIfPresent(
                targetDbFile = dbFile,
                backupFile = v3BackupFile
            )
            assertFalse("Jamás debe sobrescribirse una base v4 sana con un respaldo v3", rejectedV3OverHealthyV4)
            assertEquals(
                BackupRestoreOutcome.REJECTED_HEALTHY_V4_DATABASE,
                CredEdiDatabaseMigrationAndBackupManager.lastRestoreAttemptReport?.outcome
            )
            assertEquals(4, CredEdiDatabaseMigrationAndBackupManager.lastRestoreAttemptReport?.detectedTargetSchemaVersion)

            // 3. Intentar recuperación explícita v3 sobre v4 SANA incluso con token válido -> RECHAZADO
            val rejectedExplicitOnHealthyV4 = CredEdiDatabaseMigrationAndBackupManager.executeExplicitVerifiedV3RecoveryAfterForensicPreservation(
                targetDbFile = dbFile,
                backupFile = v3BackupFile,
                explicitConfirmationToken = CredEdiDatabaseMigrationAndBackupManager.EXPLICIT_V3_RECOVERY_CONFIRMATION_TOKEN
            )
            assertFalse(rejectedExplicitOnHealthyV4.restored)
            assertEquals(BackupRestoreOutcome.REJECTED_HEALTHY_V4_DATABASE, rejectedExplicitOnHealthyV4.outcome)

            // 4. Simular daño estructural en base v4 (offset 100 preservando cabecera user_version = 4)
            RandomAccessFile(dbFile, "rw").use { raf ->
                assertTrue(raf.length() > 256L)
                raf.seek(100L)
                raf.write(ByteArray(64) { 0x6D.toByte() })
                raf.fd.sync()
            }
            val damagedV4Bytes = dbFile.readBytes()

            // Restauración automática v3 sobre v4 dañada -> BLOQUEADA sin tocar bytes en disco
            val blockedAutoRestore = CredEdiDatabaseMigrationAndBackupManager.restoreFromVerifiedV3BackupIfPresent(
                targetDbFile = dbFile,
                backupFile = v3BackupFile
            )
            assertFalse(blockedAutoRestore)
            assertEquals(
                BackupRestoreOutcome.BLOCKED_DAMAGED_V4_REQUIRES_EXPLICIT_RECOVERY,
                CredEdiDatabaseMigrationAndBackupManager.lastRestoreAttemptReport?.outcome
            )
            assertTrue(damagedV4Bytes.contentEquals(dbFile.readBytes()))

            // Token inválido -> RECHAZADO sin tocar bytes
            val invalidTokenReport = CredEdiDatabaseMigrationAndBackupManager.executeExplicitVerifiedV3RecoveryAfterForensicPreservation(
                targetDbFile = dbFile,
                backupFile = v3BackupFile,
                explicitConfirmationToken = "TOKEN_INVALIDO"
            )
            assertFalse(invalidTokenReport.restored)
            assertTrue(damagedV4Bytes.contentEquals(dbFile.readBytes()))

            // Token válido -> preserva .v4_forensic_preserved y restaura .v3_verified_backup íntegro
            val explicitV3Recovery = CredEdiDatabaseMigrationAndBackupManager.executeExplicitVerifiedV3RecoveryAfterForensicPreservation(
                targetDbFile = dbFile,
                backupFile = v3BackupFile,
                explicitConfirmationToken = CredEdiDatabaseMigrationAndBackupManager.EXPLICIT_V3_RECOVERY_CONFIRMATION_TOKEN
            )
            assertTrue(explicitV3Recovery.restored)
            assertEquals(BackupRestoreOutcome.RESTORED_V3_AFTER_EXPLICIT_FORENSIC_PRESERVATION, explicitV3Recovery.outcome)
            val forensicFile = File(explicitV3Recovery.forensicPreservedDatabasePath!!)
            assertTrue(forensicFile.exists())
            assertTrue(forensicFile.name.endsWith(CredEdiDatabaseMigrationAndBackupManager.FORENSIC_V4_PRESERVED_SUFFIX))
            assertTrue("La copia forense debe ser idéntica byte a byte a la base v4 dañada", damagedV4Bytes.contentEquals(forensicFile.readBytes()))

            // La base restaurada debe quedar en v3 íntegra
            SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { restoredV3 ->
                assertEquals(3, restoredV3.version)
                val integrity = restoredV3.rawQuery("PRAGMA integrity_check", null).use { c ->
                    if (c.moveToFirst()) c.getString(0) else ""
                }
                assertEquals("ok", integrity.lowercase())
            }
        } finally {
            deleteDatabaseArtifacts(dbFile)
        }
    }

    // =========================================================================
    // 10. CADENA COMPLETA SIN REGRESIONES: Room v1 -> v2 -> v3 -> v4
    // =========================================================================

    @Test
    fun fullMigrationChainV1ToV2ToV3ToV4_preservesV1EdiData_andActivatesAllFourTablesAndTriggers(): Unit = runBlocking {
        val dbName = "test_full_chain_v1_to_v4_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        val cipher = createSeparatedCipherProvider()

        try {
            // 1. Crear base real Room v1 con evaluación EDI cifrada
            val ediV1Uuid = "EVAL_CHAIN_V1_001"
            val ediV1State = CredEdiUiState(
                evaluationUuid = ediV1Uuid,
                patientIdentification = PatientIdentificationData(
                    patientIdentifierOrAlias = "Lucía Cadena V1",
                    clinicalRecordCode = "00998877",
                    generalClinicalNote = "Evaluación creada en Room v1",
                    patientSubjectUuid = null
                ),
                fechaNacimiento = "01/01/2026",
                fechaEvaluacion = "01/04/2026"
            )
            val v1Sha = createRealV1DatabaseOnDisk(dbFile, ediV1State, cipher)

            // 2. Migrar directamente v1 -> v2 -> v3 -> v4 mediante openFileBackedWithVerifiedMigration
            val migratedDb = CredEdiDatabase.openFileBackedWithVerifiedMigration(
                context = context,
                databaseName = dbName,
                allowMainThreadQueries = true
            )
            try {
                assertEquals(4, migratedDb.openHelper.readableDatabase.version)

                // Verificar respaldo v1 generado antes de la cadena de migración
                val v1BackupFile = File(dbFile.parentFile, "${dbFile.name}${CredEdiDatabaseMigrationAndBackupManager.BACKUP_SUFFIX}")
                assertTrue("Debe haberse generado respaldo verificado v1", v1BackupFile.exists())

                // Verificar preservación exacta del registro EDI creado en v1
                val repo = CredEdiPersistenceRepository(
                    evaluationDao = migratedDb.evaluationDao(),
                    cipherProvider = cipher,
                    huancaEvaluationDao = migratedDb.huancaEvaluationDao(),
                    patientIdentityLinkDao = migratedDb.patientIdentityLinkDao()
                )
                val loadedV1Edi = repo.loadEvaluationByUuid(ediV1Uuid)
                assertTrue(loadedV1Edi is LoadEvaluationResult.Success)
                val record = (loadedV1Edi as LoadEvaluationResult.Success).record
                assertEquals(v1Sha, record.plaintextSha256)
                assertEquals("Lucía Cadena V1", record.restoredUiState.patientIdentification.patientIdentifierOrAlias)
                assertEquals("00998877", record.restoredUiState.patientIdentification.clinicalRecordCode)
                assertNull("Registro v1 no debe recibir patientSubjectUuid inventado", record.restoredUiState.patientIdentification.patientSubjectUuid)

                // Verificar presencia de las 4 tablas y triggers de v3 y v4
                val sqliteDb = migratedDb.openHelper.readableDatabase
                for (table in listOf(
                    "persisted_evaluations",
                    "persisted_huanca_evaluations",
                    PersistedPatientIdentityLinkEntity.TABLE_NAME,
                    PersistedPatientEntity.TABLE_NAME
                )) {
                    sqliteDb.query("SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name=?", arrayOf(table)).use { c ->
                        assertTrue("Debe existir tabla $table tras cadena v1->v4", c.moveToFirst() && c.getInt(0) == 1)
                    }
                }
                assertEquals(
                    setOf(
                        PersistedPatientEntity.TRIGGER_VALIDATE_INSERT,
                        PersistedPatientEntity.TRIGGER_VALIDATE_UPDATE
                    ),
                    readSqliteMasterObjects(migratedDb, "trigger", PersistedPatientEntity.TABLE_NAME).keys
                )
                assertEquals(
                    setOf(
                        "trigger_patient_identity_links_validate_insert",
                        "trigger_patient_identity_links_validate_update"
                    ),
                    readSqliteMasterObjects(migratedDb, "trigger", PersistedPatientIdentityLinkEntity.TABLE_NAME).keys
                )

                // Verificar operatividad real de persisted_patients sobre la base migrada v1->v4
                val newSubj = PatientSubjectIdGenerator.generateUniqueSubjectUuid()
                migratedDb.patientDao().insertAsExclusiveActivePatientAtomically(
                    buildEncryptedPatientEntity(cipher, newSubj, firstNames = "Nuevo V4", isActivePatient = true)
                )
                assertEquals(newSubj, migratedDb.patientDao().getActivePatient()?.patientSubjectUuid)
            } finally {
                migratedDb.close()
            }
        } finally {
            deleteDatabaseArtifacts(dbFile)
        }
    }

    // =========================================================================
    // HELPERS DETERMINISTAS DE SEMBRADO v1 / v3 Y AUDITORÍA SQLITE
    // =========================================================================

    private data class SeededV3Data(
        val subjectDniUuid: String,
        val ediDniUuid: String,
        val ediNoDniUuid: String,
        val huancaDniUuid: String,
        val huancaNoDniUuid: String,
        val ediShaMap: Map<String, String>,
        val huancaShaMap: Map<String, String>
    )

    private fun createRealV1DatabaseOnDisk(
        dbFile: File,
        state: CredEdiUiState,
        cipher: JvmAesGcmCipherProvider
    ): String {
        dbFile.parentFile?.mkdirs()
        deleteDatabaseArtifacts(dbFile)

        val now = 1700000000000L
        val payloadJson = CredEdiClinicalSnapshotCodec.encodeStateToJson(state, now)
        val payloadBytes = payloadJson.toByteArray(StandardCharsets.UTF_8)
        val sha = CredEdiCryptoManager.sha256Hex(payloadBytes)
        val aad = state.evaluationUuid.toByteArray(StandardCharsets.UTF_8)
        val encPayload = cipher.encrypt(payloadBytes, aad)
        val encHeader = cipher.encrypt(
            CredEdiClinicalSnapshotCodec.encodePatientHeaderToJson(state).toByteArray(StandardCharsets.UTF_8),
            aad
        )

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
            sqliteDb.execSQL("CREATE INDEX IF NOT EXISTS `index_persisted_evaluations_is_active_draft` ON `persisted_evaluations` (`is_active_draft`)")
            sqliteDb.execSQL("CREATE INDEX IF NOT EXISTS `index_persisted_evaluations_status` ON `persisted_evaluations` (`status`)")
            sqliteDb.execSQL("CREATE INDEX IF NOT EXISTS `index_persisted_evaluations_updated_at_epoch_millis` ON `persisted_evaluations` (`updated_at_epoch_millis`)")
            sqliteDb.execSQL(
                """
                INSERT INTO `persisted_evaluations` (
                    `evaluation_uuid`, `schema_version`, `status`, `is_active_draft`,
                    `active_group_number`, `semaphore_code`, `is_definitive_semaphore`,
                    `answered_mandatory_count`, `total_mandatory_count`, `has_priority_critical_warning`,
                    `created_at_epoch_millis`, `updated_at_epoch_millis`, `monotonic_revision`,
                    `encrypted_patient_header`, `encrypted_clinical_payload`, `plaintext_sha256`
                ) VALUES (?, 1, ?, 1, 1, 'VERDE', 0, 0, 10, 0, ?, ?, 1, ?, ?, ?)
                """.trimIndent(),
                arrayOf<Any>(state.evaluationUuid, EvaluationPersistenceStatus.INCOMPLETE.name, now, now, encHeader, encPayload, sha)
            )
            sqliteDb.version = 1
        }
        return sha
    }

    private fun createPopulatedV3DatabaseOnDiskWithWal(
        dbFile: File,
        cipher: JvmAesGcmCipherProvider
    ): SeededV3Data {
        dbFile.parentFile?.mkdirs()
        deleteDatabaseArtifacts(dbFile)

        val subjectDni = PatientSubjectIdGenerator.generateUniqueSubjectUuid()
        val subjectNoDni = PatientSubjectIdGenerator.generateUniqueSubjectUuid(setOf(subjectDni))
        val ediDniUuid = "EVAL_V3_DNI_001"
        val ediNoDniUuid = "EVAL_V3_NODNI_002"
        val now = 1705000000000L

        val stateDni = CredEdiUiState(
            evaluationUuid = ediDniUuid,
            patientIdentification = PatientIdentificationData(
                patientIdentifierOrAlias = "Mateo De la Cruz Quispe",
                clinicalRecordCode = "00451234",
                patientSubjectUuid = subjectDni
            ),
            fechaNacimiento = "01/01/2026",
            fechaEvaluacion = "01/04/2026"
        )
        val stateNoDni = CredEdiUiState(
            evaluationUuid = ediNoDniUuid,
            patientIdentification = PatientIdentificationData(
                patientIdentifierOrAlias = "Valentina Sin DNI",
                clinicalRecordCode = "",
                patientSubjectUuid = subjectNoDni
            ),
            fechaNacimiento = "10/01/2026",
            fechaEvaluacion = "10/04/2026"
        )

        val ediShaMap = linkedMapOf<String, String>()
        val huancaShaMap = linkedMapOf<String, String>()

        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { sqliteDb ->
            // Habilitar WAL real para verificar consistencia WAL en el respaldo previo v3
            sqliteDb.enableWriteAheadLogging()

            // 1. Tabla v1: persisted_evaluations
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

            // 2. Tabla v2: persisted_huanca_evaluations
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
            sqliteDb.execSQL("CREATE INDEX IF NOT EXISTS `index_persisted_huanca_evaluations_linked_cred_evaluation_uuid` ON `persisted_huanca_evaluations` (`linked_cred_evaluation_uuid`)")
            sqliteDb.execSQL("CREATE INDEX IF NOT EXISTS `index_persisted_huanca_evaluations_patient_identity_hmac` ON `persisted_huanca_evaluations` (`patient_identity_hmac`)")
            sqliteDb.execSQL("CREATE INDEX IF NOT EXISTS `index_persisted_huanca_evaluations_is_active_draft` ON `persisted_huanca_evaluations` (`is_active_draft`)")
            sqliteDb.execSQL("CREATE INDEX IF NOT EXISTS `index_persisted_huanca_evaluations_status` ON `persisted_huanca_evaluations` (`status`)")
            sqliteDb.execSQL("CREATE INDEX IF NOT EXISTS `index_persisted_huanca_evaluations_updated_at_epoch_millis` ON `persisted_huanca_evaluations` (`updated_at_epoch_millis`)")

            // 3. Tabla v3: persisted_patient_identity_links + sus 5 índices + 2 triggers
            sqliteDb.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `persisted_patient_identity_links` (
                    `link_uuid` TEXT NOT NULL,
                    `patient_subject_hmac` TEXT NOT NULL,
                    `linked_identity_type` TEXT NOT NULL,
                    `linked_identity_key_hmac` TEXT NOT NULL,
                    `linked_cred_evaluation_uuid` TEXT NOT NULL,
                    `link_status` TEXT NOT NULL,
                    `link_reason_code` TEXT NOT NULL,
                    `active_target_exclusivity_key` TEXT,
                    `active_cred_eval_exclusivity_key` TEXT,
                    `superseded_by_link_uuid` TEXT,
                    `created_at_epoch_millis` INTEGER NOT NULL,
                    `updated_at_epoch_millis` INTEGER NOT NULL,
                    `monotonic_revision` INTEGER NOT NULL,
                    `encrypted_link_metadata` TEXT NOT NULL,
                    `encrypted_confirmation_audit` TEXT NOT NULL,
                    `plaintext_sha256` TEXT NOT NULL,
                    PRIMARY KEY(`link_uuid`)
                )
                """.trimIndent()
            )
            sqliteDb.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_patient_identity_links_active_target_exclusivity` ON `persisted_patient_identity_links` (`active_target_exclusivity_key`)")
            sqliteDb.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_patient_identity_links_active_cred_eval_exclusivity` ON `persisted_patient_identity_links` (`active_cred_eval_exclusivity_key`)")
            sqliteDb.execSQL("CREATE INDEX IF NOT EXISTS `index_patient_identity_links_subject_status` ON `persisted_patient_identity_links` (`patient_subject_hmac`, `link_status`)")
            sqliteDb.execSQL("CREATE INDEX IF NOT EXISTS `index_patient_identity_links_target_key_status` ON `persisted_patient_identity_links` (`linked_identity_key_hmac`, `link_status`)")
            sqliteDb.execSQL("CREATE INDEX IF NOT EXISTS `index_patient_identity_links_linked_cred_evaluation_uuid` ON `persisted_patient_identity_links` (`linked_cred_evaluation_uuid`)")

            // Triggers Room v3 idénticos a MIGRATION_2_3
            sqliteDb.execSQL(
                """
                CREATE TRIGGER IF NOT EXISTS `trigger_patient_identity_links_validate_insert`
                BEFORE INSERT ON `persisted_patient_identity_links`
                BEGIN
                    SELECT CASE
                        WHEN NEW.`link_status` NOT IN ('ACTIVE', 'REVOKED_BY_CORRECTION')
                            THEN RAISE(ABORT, 'Violación de integridad: link_status inválido')
                    END;
                END;
                """.trimIndent()
            )
            sqliteDb.execSQL(
                """
                CREATE TRIGGER IF NOT EXISTS `trigger_patient_identity_links_validate_update`
                BEFORE UPDATE ON `persisted_patient_identity_links`
                BEGIN
                    SELECT CASE
                        WHEN NEW.`link_status` NOT IN ('ACTIVE', 'REVOKED_BY_CORRECTION')
                            THEN RAISE(ABORT, 'Violación de integridad: link_status inválido en UPDATE')
                    END;
                END;
                """.trimIndent()
            )

            // Sembrar 2 evaluaciones EDI y 2 evaluaciones Huanca
            for ((idx, st) in listOf(stateDni, stateNoDni).withIndex()) {
                val payloadJson = CredEdiClinicalSnapshotCodec.encodeStateToJson(st, now + idx)
                val payloadBytes = payloadJson.toByteArray(StandardCharsets.UTF_8)
                val sha = CredEdiCryptoManager.sha256Hex(payloadBytes)
                val aad = st.evaluationUuid.toByteArray(StandardCharsets.UTF_8)
                val encPayload = cipher.encrypt(payloadBytes, aad)
                val encHeader = cipher.encrypt(
                    CredEdiClinicalSnapshotCodec.encodePatientHeaderToJson(st).toByteArray(StandardCharsets.UTF_8),
                    aad
                )
                ediShaMap[st.evaluationUuid] = sha
                sqliteDb.execSQL(
                    """
                    INSERT INTO `persisted_evaluations` (
                        `evaluation_uuid`, `schema_version`, `status`, `is_active_draft`,
                        `active_group_number`, `semaphore_code`, `is_definitive_semaphore`,
                        `answered_mandatory_count`, `total_mandatory_count`, `has_priority_critical_warning`,
                        `created_at_epoch_millis`, `updated_at_epoch_millis`, `monotonic_revision`,
                        `encrypted_patient_header`, `encrypted_clinical_payload`, `plaintext_sha256`
                    ) VALUES (?, 1, ?, ?, 1, 'VERDE', 0, 0, 10, 0, ?, ?, 1, ?, ?, ?)
                    """.trimIndent(),
                    arrayOf<Any>(
                        st.evaluationUuid,
                        EvaluationPersistenceStatus.INCOMPLETE.name,
                        if (idx == 0) 1 else 0,
                        now + idx,
                        now + idx,
                        encHeader,
                        encPayload,
                        sha
                    )
                )

                val pauta = HuancaOfficialCatalog.selectPautaForState(st)
                val huancaUuid = st.huancaSessionState.huancaEvaluationUuid
                val huancaJson = HuancaClinicalSnapshotCodec.encodeHuancaSessionToJson(st, pauta, now + idx)
                val huancaBytes = huancaJson.toByteArray(StandardCharsets.UTF_8)
                val huancaSha = CredEdiCryptoManager.sha256Hex(huancaBytes)
                val huancaAad = huancaUuid.toByteArray(StandardCharsets.UTF_8)
                val encHuancaPayload = cipher.encrypt(huancaBytes, huancaAad)
                val encHuancaHeader = cipher.encrypt(
                    HuancaClinicalSnapshotCodec.encodeHuancaPatientHeaderToJson(st, pauta).toByteArray(StandardCharsets.UTF_8),
                    huancaAad
                )
                val canonicalIdentity = if (st.patientIdentification.hasDni) {
                    "DNI:${st.patientIdentification.dniTrimmed}"
                } else {
                    "SUBJECT:${st.patientIdentification.patientSubjectUuid}"
                }
                val huancaHmac = cipher.computePatientIdentityHmac(canonicalIdentity)
                huancaShaMap[huancaUuid] = huancaSha
                sqliteDb.execSQL(
                    """
                    INSERT INTO `persisted_huanca_evaluations` (
                        `huanca_evaluation_uuid`, `linked_cred_evaluation_uuid`, `patient_identity_hmac`,
                        `schema_version`, `status`, `is_active_draft`,
                        `pauta_age_column_code`, `pauta_status_category`,
                        `evaluated_milestones_count`, `applicable_milestones_count`,
                        `achieved_milestones_count`, `not_achieved_milestones_count`,
                        `has_initial_questions_alert`, `created_at_epoch_millis`, `updated_at_epoch_millis`,
                        `monotonic_revision`, `encrypted_patient_header`, `encrypted_clinical_payload`, `plaintext_sha256`
                    ) VALUES (?, ?, ?, 1, ?, 0, ?, 'DENTRO_DE_RANGO', 0, 10, 0, 0, 0, ?, ?, 1, ?, ?, ?)
                    """.trimIndent(),
                    arrayOf<Any>(
                        huancaUuid,
                        st.evaluationUuid,
                        huancaHmac,
                        HuancaPersistenceStatus.COMPLETED_READ_ONLY.name,
                        pauta.pautaOficial?.name ?: "MESES_3",
                        now + idx,
                        now + idx,
                        encHuancaHeader,
                        encHuancaPayload,
                        huancaSha
                    )
                )
            }

            // Sembrar 4 vínculos Room v3 reales (SUBJECT_SELF + DOCUMENT_DNI + CRED_CONTROL_UUID para sujeto 1, y SUBJECT_SELF para sujeto 2)
            fun insertV3Link(
                linkUuid: String,
                subjectUuid: String,
                type: PatientIdentityLinkType,
                targetCanonical: String,
                linkedCredUuid: String,
                maskedDni: String?
            ) {
                val subjectHmac = cipher.computePatientIdentityHmac("SUBJECT:$subjectUuid")
                val targetKeyHmac = cipher.computePatientIdentityHmac(targetCanonical)
                val metaJson = """{"patientSubjectUuid":"$subjectUuid","linkedIdentityType":"${type.name}","linkedCredEvaluationUuid":"$linkedCredUuid","maskedDniOrNull":${if (maskedDni == null) "null" else "\"$maskedDni\""}}"""
                val auditJson = """{"linkReasonCode":"INITIAL_PATIENT_REGISTRATION","confirmedAtEpochMillis":$now,"confirmationDescription":"Seeded v3 link"}"""
                val encMeta = cipher.encrypt(
                    metaJson.toByteArray(StandardCharsets.UTF_8),
                    CredEdiCryptoManager.buildFieldScopedAad(PersistedPatientIdentityLinkEntity.TABLE_NAME, linkUuid, "encrypted_link_metadata")
                )
                val encAudit = cipher.encrypt(
                    auditJson.toByteArray(StandardCharsets.UTF_8),
                    CredEdiCryptoManager.buildFieldScopedAad(PersistedPatientIdentityLinkEntity.TABLE_NAME, linkUuid, "encrypted_confirmation_audit")
                )
                val sha = CredEdiCryptoManager.sha256Hex("$metaJson|$auditJson")
                val activeTargetKey = "${type.name}|$targetKeyHmac"
                val activeCredKey = if (type == PatientIdentityLinkType.CRED_CONTROL_UUID) linkedCredUuid else null
                sqliteDb.execSQL(
                    """
                    INSERT INTO `persisted_patient_identity_links` (
                        `link_uuid`, `patient_subject_hmac`, `linked_identity_type`, `linked_identity_key_hmac`,
                        `linked_cred_evaluation_uuid`, `link_status`, `link_reason_code`,
                        `active_target_exclusivity_key`, `active_cred_eval_exclusivity_key`,
                        `superseded_by_link_uuid`, `created_at_epoch_millis`, `updated_at_epoch_millis`,
                        `monotonic_revision`, `encrypted_link_metadata`, `encrypted_confirmation_audit`, `plaintext_sha256`
                    ) VALUES (?, ?, ?, ?, ?, ?, 'INITIAL_PATIENT_REGISTRATION', ?, ?, NULL, ?, ?, 1, ?, ?, ?)
                    """.trimIndent(),
                    arrayOf<Any?>(
                        linkUuid,
                        subjectHmac,
                        type.name,
                        targetKeyHmac,
                        linkedCredUuid,
                        PatientIdentityLinkStatus.ACTIVE.name,
                        activeTargetKey,
                        activeCredKey,
                        now,
                        now,
                        encMeta,
                        encAudit,
                        sha
                    )
                )
            }

            insertV3Link("LINK_V3_S1_SELF", subjectDni, PatientIdentityLinkType.SUBJECT_SELF, "SUBJECT:$subjectDni", "", null)
            insertV3Link("LINK_V3_S1_DNI", subjectDni, PatientIdentityLinkType.DOCUMENT_DNI, "DNI:00451234", "", "••••1234")
            insertV3Link("LINK_V3_S1_CRED", subjectDni, PatientIdentityLinkType.CRED_CONTROL_UUID, "CRED_EVAL:$ediDniUuid", ediDniUuid, null)
            insertV3Link("LINK_V3_S2_SELF", subjectNoDni, PatientIdentityLinkType.SUBJECT_SELF, "SUBJECT:$subjectNoDni", "", null)

            sqliteDb.version = 3
        }

        return SeededV3Data(
            subjectDniUuid = subjectDni,
            ediDniUuid = ediDniUuid,
            ediNoDniUuid = ediNoDniUuid,
            huancaDniUuid = stateDni.huancaSessionState.huancaEvaluationUuid,
            huancaNoDniUuid = stateNoDni.huancaSessionState.huancaEvaluationUuid,
            ediShaMap = ediShaMap,
            huancaShaMap = huancaShaMap
        )
    }

    private fun readTableColumnNames(db: CredEdiDatabase, tableName: String): List<String> {
        val cols = mutableListOf<String>()
        db.openHelper.readableDatabase.query("PRAGMA table_info(`$tableName`)").use { c ->
            while (c.moveToNext()) {
                cols.add(c.getString(1))
            }
        }
        return cols
    }

    private fun readSqliteMasterObjects(db: CredEdiDatabase, type: String, tableName: String): Map<String, String> {
        val map = linkedMapOf<String, String>()
        db.openHelper.readableDatabase.query(
            "SELECT name, sql FROM sqlite_master WHERE type = ? AND tbl_name = ? AND sql IS NOT NULL ORDER BY name ASC",
            arrayOf(type, tableName)
        ).use { cursor ->
            while (cursor.moveToNext()) {
                map[cursor.getString(0)] = cursor.getString(1)
            }
        }
        return map
    }

    private fun readSqliteMasterObjectsFromFile(dbFile: File, type: String, tableName: String): Map<String, String> {
        val map = linkedMapOf<String, String>()
        SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery(
                "SELECT name, sql FROM sqlite_master WHERE type = ? AND tbl_name = ? AND sql IS NOT NULL ORDER BY name ASC",
                arrayOf(type, tableName)
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    map[cursor.getString(0)] = cursor.getString(1)
                }
            }
        }
        return map
    }

    private fun readRawTableRowsFromSqliteFile(dbFile: File, tableName: String, orderByCol: String): List<String> {
        val rows = mutableListOf<String>()
        SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery("SELECT * FROM `$tableName` ORDER BY `$orderByCol` ASC", null).use { c ->
                while (c.moveToNext()) {
                    val rowStr = (0 until c.columnCount).joinToString("|") { colIdx ->
                        if (c.isNull(colIdx)) "<NULL>" else c.getString(colIdx)
                    }
                    rows.add(rowStr)
                }
            }
        }
        return rows
    }

    private fun readRawTableRowsFromRoomDb(db: CredEdiDatabase, tableName: String, orderByCol: String): List<String> {
        val rows = mutableListOf<String>()
        db.openHelper.readableDatabase.query("SELECT * FROM `$tableName` ORDER BY `$orderByCol` ASC").use { c ->
            while (c.moveToNext()) {
                val rowStr = (0 until c.columnCount).joinToString("|") { colIdx ->
                    if (c.isNull(colIdx)) "<NULL>" else c.getString(colIdx)
                }
                rows.add(rowStr)
            }
        }
        return rows
    }

    private inline fun assertThrowsConstraint(message: String, block: () -> Unit) {
        try {
            block()
            fail("Se esperaba SQLiteConstraintException: $message")
        } catch (_: SQLiteConstraintException) {
            // Esperado
        }
    }

    private inline fun assertThrowsSecurityException(message: String, block: () -> Unit) {
        try {
            block()
            fail("Se esperaba GeneralSecurityException: $message")
        } catch (_: GeneralSecurityException) {
            // Esperado
        }
    }

    private fun deleteDatabaseArtifacts(dbFile: File) {
        val parent = dbFile.parentFile ?: return
        val base = dbFile.name
        listOf(
            base,
            "$base-wal",
            "$base-shm",
            "$base-journal",
            "$base${CredEdiDatabaseMigrationAndBackupManager.BACKUP_SUFFIX}",
            "$base${CredEdiDatabaseMigrationAndBackupManager.BACKUP_V2_SUFFIX}",
            "$base${CredEdiDatabaseMigrationAndBackupManager.BACKUP_V3_SUFFIX}",
            "$base${CredEdiDatabaseMigrationAndBackupManager.FORENSIC_V2_PRESERVED_SUFFIX}",
            "$base${CredEdiDatabaseMigrationAndBackupManager.FORENSIC_V3_PRESERVED_SUFFIX}",
            "$base${CredEdiDatabaseMigrationAndBackupManager.FORENSIC_V4_PRESERVED_SUFFIX}"
        ).forEach { name ->
            File(parent, name).delete()
        }
    }
}
