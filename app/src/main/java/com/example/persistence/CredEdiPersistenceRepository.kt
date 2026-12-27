package com.example.persistence

import android.database.sqlite.SQLiteConstraintException
import com.example.model.CredEdiUiState
import com.example.model.EvaluationPersistenceStatus
import com.example.model.HuancaEvaluationIdGenerator
import com.example.model.HuancaOfficialCatalog
import com.example.model.HuancaPersistenceStatus
import com.example.model.PatientSubjectIdGenerator
import com.example.model.SavedHuancaEvaluationSummary
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.nio.charset.StandardCharsets
import java.util.UUID

/**
 * MEDIO-06 — LOTE 1 & HUANCA-03B:
 * Repositorio transaccional de persistencia clínica con cifrado autenticado `AES-256-GCM`,
 * índice de paciente protegido con `HMAC-SHA256` y verificación criptográfica `SHA-256`.
 *
 * Reglas de seguridad clínica implementadas:
 * 1. Serialización de escrituras concurrentes mediante [writeMutex] (EDI) y [huancaWriteMutex] (Huanca)
 *    y revisión monotónica por evaluación (`monotonicRevision`) para impedir condiciones de carrera.
 * 2. Prohibición absoluta de promover una evaluación incompleta a `COMPLETED` o semáforo definitivo.
 * 3. Confirmación real post-escritura: `saveEvaluation` y `saveHuancaEvaluation` verifican que la
 *    entidad escrita pueda leerse desde el DAO con el mismo `plaintextSha256` y `monotonicRevision`
 *    antes de emitir `Success`.
 * 4. Separación estricta de múltiples pacientes usando el UUID de la evaluación como AAD
 *    (Additional Authenticated Data) en `AES-256-GCM` y un índice de paciente `HMAC-SHA256`
 *    con clave secreta (sin usar jamás `SHA-256` directo del DNI).
 */
class CredEdiPersistenceRepository(
    private val evaluationDao: EvaluationDao,
    private val cipherProvider: CredEdiCipherProvider = AndroidKeyStoreAesGcmCipherProvider(),
    private val clockEpochMillis: () -> Long = { System.currentTimeMillis() },
    private val huancaEvaluationDao: HuancaEvaluationDao? = null,
    private val patientIdentityLinkDao: PatientIdentityLinkDao? = null,
    private val patientDao: PatientDao? = null,
    private val roomDatabase: CredEdiDatabase? = null
) {
    private val writeMutex = Mutex()
    private val huancaWriteMutex = Mutex()
    private val identityLinkMutex = Mutex()

    private val effectiveHuancaEvaluationDao: HuancaEvaluationDao?
        get() = huancaEvaluationDao ?: roomDatabase?.huancaEvaluationDao()

    private val effectivePatientIdentityLinkDao: PatientIdentityLinkDao?
        get() = patientIdentityLinkDao ?: roomDatabase?.patientIdentityLinkDao()

    private val effectivePatientDao: PatientDao?
        get() = patientDao ?: roomDatabase?.patientDao()

    internal val identityLinkMutexInternal: Mutex
        get() = identityLinkMutex

    private val patientMasterDelegate: PatientMasterRepositoryDelegate =
        PatientMasterRepositoryDelegate(
            repository = this,
            evaluationDao = evaluationDao,
            cipherProvider = cipherProvider,
            clockEpochMillis = clockEpochMillis,
            huancaEvaluationDaoProvider = { effectiveHuancaEvaluationDao },
            identityLinkDaoProvider = { effectivePatientIdentityLinkDao },
            patientDaoProvider = { effectivePatientDao },
            roomDatabase = roomDatabase
        )

    val hasHuancaPersistenceSupport: Boolean
        get() = effectiveHuancaEvaluationDao != null

    val hasPatientIdentityLinkSupport: Boolean
        get() = effectivePatientIdentityLinkDao != null

    val hasPatientMasterSupport: Boolean
        get() = effectivePatientDao != null && roomDatabase != null

    companion object {
        /**
         * Constructor recomendado para Room v4: conecta todos los DAOs y la instancia [CredEdiDatabase]
         * para garantizar atomicidad real en una única transacción SQLite entre `persisted_patients`
         * y `persisted_patient_identity_links`.
         */
        fun fromDatabase(
            database: CredEdiDatabase,
            cipherProvider: CredEdiCipherProvider = AndroidKeyStoreAesGcmCipherProvider(),
            clockEpochMillis: () -> Long = { System.currentTimeMillis() }
        ): CredEdiPersistenceRepository = CredEdiPersistenceRepository(
            evaluationDao = database.evaluationDao(),
            cipherProvider = cipherProvider,
            clockEpochMillis = clockEpochMillis,
            huancaEvaluationDao = database.huancaEvaluationDao(),
            patientIdentityLinkDao = database.patientIdentityLinkDao(),
            patientDao = database.patientDao(),
            roomDatabase = database
        )
    }

    fun generateNewEvaluationUuid(): String = "EVAL_${UUID.randomUUID()}"

    fun generateNewHuancaEvaluationUuid(excludedUuids: Set<String> = emptySet()): String =
        HuancaEvaluationIdGenerator.generateUniqueUuid(excludedUuids)

    fun generateNewPatientSubjectUuid(excludedUuids: Set<String> = emptySet()): String =
        PatientSubjectIdGenerator.generateUniqueSubjectUuid(excludedUuids)

    fun computePatientSubjectHmac(patientSubjectUuid: String): String {
        val clean = patientSubjectUuid.trim()
        require(PatientSubjectIdGenerator.isValidPatientSubjectUuid(clean)) {
            "patientSubjectUuid inválido para cálculo de HMAC: '$patientSubjectUuid'"
        }
        return cipherProvider.computePatientIdentityHmac("SUBJECT:$clean")
    }

    fun computeDniIdentityHmac(dniTrimmed: String): String {
        val cleanDni = dniTrimmed.trim()
        require(isValidPeruvianDni(cleanDni)) {
            "DNI peruano inválido para cálculo de HMAC: debe tener exactamente 8 dígitos numéricos."
        }
        return cipherProvider.computePatientIdentityHmac("DNI:$cleanDni")
    }

    fun computeCredEvaluationIdentityHmac(linkedCredEvaluationUuid: String): String {
        val cleanCred = linkedCredEvaluationUuid.trim()
        require(cleanCred.isNotEmpty()) {
            "linkedCredEvaluationUuid vacío para cálculo de HMAC."
        }
        return cipherProvider.computePatientIdentityHmac("CRED_UUID:$cleanCred")
    }

    /**
     * HUANCA-03B & Room v3:
     * Calcula el índice criptográficamente protegido (`HMAC-SHA256`) del paciente activo.
     * - Si el paciente tiene un DNI peruano válido de 8 dígitos numéricos, calcula `HMAC-SHA256("DNI:<8_digitos>")`.
     * - Si la identificación aún está pendiente, calcula `HMAC-SHA256("CRED_UUID:<linkedCredEvaluationUuid>")`.
     * - Conserva compatibilidad bit-a-bit con los índices creados en Room v2.
     * - Jamás utiliza `SHA-256` directo del DNI.
     */
    fun computeCanonicalPatientIdentityHmac(
        linkedCredEvaluationUuid: String,
        dniTrimmed: String
    ): String {
        val cleanDni = dniTrimmed.trim()
        val canonicalKey = if (isValidPeruvianDni(cleanDni)) {
            "DNI:$cleanDni"
        } else {
            "CRED_UUID:${linkedCredEvaluationUuid.trim()}"
        }
        return cipherProvider.computePatientIdentityHmac(canonicalKey)
    }

    fun computeCanonicalPatientIdentityHmac(state: CredEdiUiState): String =
        computeCanonicalPatientIdentityHmac(
            linkedCredEvaluationUuid = state.evaluationUuid,
            dniTrimmed = state.patientIdentification.dniTrimmed
        )

    private fun isValidPeruvianDni(dni: String): Boolean =
        dni.length == 8 && dni.all { it.isDigit() }

    internal fun isValidPeruvianDniInternal(dni: String): Boolean = isValidPeruvianDni(dni)

    private fun maskDniForAudit(dni: String): String {
        val clean = dni.trim()
        return when {
            clean.isEmpty() -> ""
            clean.length <= 4 -> "••••"
            else -> "•".repeat(clean.length - 4) + clean.takeLast(4)
        }
    }

    internal fun maskDniForAuditInternal(dni: String): String = maskDniForAudit(dni)

    /**
     * Determina el estado canónico de persistencia respetando la completitud clínica real:
     * - Jamás permite `COMPLETED` si `ediGlobalEvaluation.isDefinitive` es `false`.
     */
    fun resolveCanonicalPersistenceStatus(
        state: CredEdiUiState,
        requestedStatus: EvaluationPersistenceStatus? = null
    ): EvaluationPersistenceStatus {
        val globalEval = state.ediGlobalEvaluation
        if (requestedStatus == EvaluationPersistenceStatus.ARCHIVED) {
            return EvaluationPersistenceStatus.ARCHIVED
        }
        return if (globalEval.isDefinitive) {
            when (requestedStatus) {
                EvaluationPersistenceStatus.PENDING -> EvaluationPersistenceStatus.PENDING
                else -> EvaluationPersistenceStatus.COMPLETED
            }
        } else {
            when (requestedStatus) {
                EvaluationPersistenceStatus.PENDING -> EvaluationPersistenceStatus.PENDING
                // Aunque se solicite COMPLETED por error, si no es definitiva se degrada a INCOMPLETE
                EvaluationPersistenceStatus.COMPLETED -> EvaluationPersistenceStatus.INCOMPLETE
                else -> EvaluationPersistenceStatus.INCOMPLETE
            }
        }
    }

    /**
     * Guarda de manera atómica y cifrada el estado completo de una evaluación.
     *
     * @param state Estado completo `CredEdiUiState` a persistir.
     * @param requestedStatus Estado solicitado (`null` para deducir automáticamente según completitud).
     * @param markAsActiveDraft Si es `true`, esta evaluación queda marcada como el único borrador activo
     *   para recuperación automática tras reinicio del proceso.
     * @param explicitRevision Revisión monotónica opcional para pruebas de concurrencia/ordenamiento.
     */
    suspend fun saveEvaluation(
        state: CredEdiUiState,
        requestedStatus: EvaluationPersistenceStatus? = null,
        markAsActiveDraft: Boolean = true,
        explicitRevision: Long? = null
    ): SaveEvaluationResult = writeMutex.withLock {
        val uuid = state.evaluationUuid.trim()
        if (uuid.isEmpty()) {
            return@withLock SaveEvaluationResult.Failure(
                evaluationUuid = "",
                reason = "No se puede guardar una evaluación con evaluationUuid vacío."
            )
        }

        return@withLock try {
            val now = clockEpochMillis()
            val existing = evaluationDao.getByUuid(uuid)
            val targetRevision = explicitRevision ?: ((existing?.monotonicRevision ?: 0L) + 1L)
            if (existing != null && targetRevision < existing.monotonicRevision) {
                return@withLock SaveEvaluationResult.Failure(
                    evaluationUuid = uuid,
                    reason = "Escritura descartada por revisión obsoleta ($targetRevision < ${existing.monotonicRevision})."
                )
            }

            val createdAt = existing?.createdAtEpochMillis ?: now
            val updatedAt = maxOf(now, existing?.updatedAtEpochMillis ?: now)
            val resolvedStatus = resolveCanonicalPersistenceStatus(state, requestedStatus)
            val globalEval = state.ediGlobalEvaluation
            val (answeredMandatory, totalMandatory) = state.ediMandatoryItemsProgress

            val headerJson = CredEdiClinicalSnapshotCodec.encodePatientHeaderToJson(state)
            val payloadJson = CredEdiClinicalSnapshotCodec.encodeStateToJson(
                state = state,
                savedAtEpochMillis = updatedAt
            )
            val plaintextSha256 = CredEdiCryptoManager.sha256Hex(payloadJson)
            val aadBytes = uuid.toByteArray(StandardCharsets.UTF_8)

            val encryptedHeader = cipherProvider.encrypt(
                plaintext = headerJson.toByteArray(StandardCharsets.UTF_8),
                associatedData = aadBytes
            )
            val encryptedPayload = cipherProvider.encrypt(
                plaintext = payloadJson.toByteArray(StandardCharsets.UTF_8),
                associatedData = aadBytes
            )

            val entity = PersistedEvaluationEntity(
                evaluationUuid = uuid,
                schemaVersion = CredEdiClinicalSnapshotCodec.CURRENT_SCHEMA_VERSION,
                status = resolvedStatus.name,
                isActiveDraft = markAsActiveDraft,
                activeGroupNumber = state.ediEngineState.activeGroupNumber,
                semaphoreCode = globalEval.trafficLight.name,
                isDefinitiveSemaphore = globalEval.isDefinitive,
                answeredMandatoryCount = answeredMandatory,
                totalMandatoryCount = totalMandatory,
                hasPriorityCriticalWarning = globalEval.hasPriorityCriticalWarning,
                createdAtEpochMillis = createdAt,
                updatedAtEpochMillis = updatedAt,
                monotonicRevision = targetRevision,
                encryptedPatientHeader = encryptedHeader,
                encryptedClinicalPayload = encryptedPayload,
                plaintextSha256 = plaintextSha256
            )

            val persistedOk = evaluationDao.upsertAtomicallyWithRevisionGuard(entity)
            if (!persistedOk) {
                return@withLock SaveEvaluationResult.Failure(
                    evaluationUuid = uuid,
                    reason = "La transacción SQLite rechazó la escritura (revisión monotónica superada o error de inserción)."
                )
            }

            val verifiedEntity = evaluationDao.getByUuid(uuid)
            if (verifiedEntity == null ||
                verifiedEntity.plaintextSha256 != plaintextSha256 ||
                verifiedEntity.monotonicRevision != targetRevision
            ) {
                return@withLock SaveEvaluationResult.Failure(
                    evaluationUuid = uuid,
                    reason = "Fallo de verificación post-escritura en Room para la evaluación $uuid."
                )
            }

            SaveEvaluationResult.Success(
                evaluationUuid = uuid,
                persistedStatus = resolvedStatus,
                isActiveDraft = markAsActiveDraft,
                savedAtEpochMillis = updatedAt,
                monotonicRevision = targetRevision,
                plaintextSha256 = plaintextSha256
            )
        } catch (t: Throwable) {
            SaveEvaluationResult.Failure(
                evaluationUuid = uuid,
                reason = "Error al cifrar o persistir la evaluación en Room: ${t.message ?: t::class.simpleName}",
                cause = t
            )
        }
    }

    /**
     * Recupera y descifra una evaluación específica por su [evaluationUuid],
     * verificando su etiqueta de autenticación GCM, su AAD y su hash `SHA-256`.
     */
    suspend fun loadEvaluationByUuid(evaluationUuid: String): LoadEvaluationResult {
        val cleanUuid = evaluationUuid.trim()
        if (cleanUuid.isEmpty()) {
            return LoadEvaluationResult.NotFound
        }
        val entity = try {
            evaluationDao.getByUuid(cleanUuid)
        } catch (t: Throwable) {
            return LoadEvaluationResult.CorruptedOrUnreadable(
                evaluationUuid = cleanUuid,
                reason = "Error de acceso a Room al consultar $cleanUuid: ${t.message}",
                cause = t
            )
        } ?: return LoadEvaluationResult.NotFound

        return decryptAndValidateEntity(entity)
    }

    /**
     * Recupera el borrador activo (`is_active_draft = 1`) para restauración tras reinicio del proceso.
     */
    suspend fun loadActiveDraft(): LoadEvaluationResult {
        val entity = try {
            evaluationDao.getActiveDraft()
        } catch (t: Throwable) {
            return LoadEvaluationResult.CorruptedOrUnreadable(
                evaluationUuid = null,
                reason = "Error de acceso a Room al consultar el borrador activo: ${t.message}",
                cause = t
            )
        } ?: return LoadEvaluationResult.NotFound

        return decryptAndValidateEntity(entity)
    }

    /**
     * Lista todos los resúmenes de evaluaciones guardadas ordenados por fecha de actualización descendente.
     * Las filas corruptas o ilegibles se omiten del listado activo sin provocar cierre inesperado (`crash`).
     */
    suspend fun listSavedEvaluationSummaries(): List<SavedEvaluationSummary> {
        val entities = try {
            evaluationDao.listAllOrderedByUpdatedDesc()
        } catch (_: Throwable) {
            emptyList()
        }
        return entities.mapNotNull { entity ->
            try {
                decryptSummaryOnly(entity)
            } catch (_: Throwable) {
                null
            }
        }
    }

    /**
     * Flujo reactivo de resúmenes de evaluaciones guardadas para observar cambios desde la UI.
     */
    fun observeSavedEvaluationSummaries(): Flow<List<SavedEvaluationSummary>> {
        return evaluationDao.observeAllOrderedByUpdatedDesc().map { entities ->
            entities.mapNotNull { entity ->
                try {
                    decryptSummaryOnly(entity)
                } catch (_: Throwable) {
                    null
                }
            }
        }
    }

    /**
     * Elimina una evaluación individual por su [evaluationUuid].
     */
    suspend fun deleteEvaluation(evaluationUuid: String): Boolean = writeMutex.withLock {
        val cleanUuid = evaluationUuid.trim()
        if (cleanUuid.isEmpty()) return@withLock false
        return@withLock try {
            evaluationDao.deleteByUuid(cleanUuid) > 0
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Selecciona de forma atómica qué evaluación almacenada queda marcada como borrador activo
     * sin alterar su contenido clínico ni su marca de tiempo de guardado.
     */
    suspend fun selectActiveDraft(evaluationUuid: String): Boolean = writeMutex.withLock {
        val cleanUuid = evaluationUuid.trim()
        if (cleanUuid.isEmpty()) return@withLock false
        return@withLock try {
            evaluationDao.selectExclusiveActiveDraftPreservingMetadata(cleanUuid)
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Desactiva la marca `is_active_draft` de todas las evaluaciones almacenadas (p. ej. al iniciar
     * una nueva evaluación limpia aún sin cambios o al abrir una evaluación completada en modo solo lectura).
     */
    suspend fun deactivateAllActiveDrafts(): Boolean = writeMutex.withLock {
        return@withLock try {
            evaluationDao.clearAllActiveDraftFlags()
            true
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Limpia de forma segura todo el historial de evaluaciones locales.
     */
    suspend fun clearAllEvaluationsSecurely(): Boolean = writeMutex.withLock {
        return@withLock try {
            evaluationDao.deleteAll()
            evaluationDao.countAll() == 0
        } catch (_: Throwable) {
            false
        }
    }

    // =========================================================================
    // HUANCA-03B: PERSISTENCIA CIFRADA AES-256-GCM E HISTORIAL DE HUANCA TEST
    // =========================================================================

    /**
     * Guarda de manera atómica, idempotente y cifrada (`AES-256-GCM`) la evaluación de Huanca Test
     * en la tabla independiente `persisted_huanca_evaluations`.
     *
     * Garantías:
     * 1. Jamás devuelve [SaveHuancaEvaluationResult.Success] antes de que la escritura en Room y la
     *    verificación post-escritura (`plaintextSha256` y `monotonicRevision`) hayan concluido con éxito.
     * 2. Utiliza `huancaEvaluationUuid` como AAD (`Additional Authenticated Data`) en `AES-256-GCM`.
     * 3. Calcula el índice de paciente mediante `HMAC-SHA256` con clave secreta (jamás `SHA-256` directo del DNI).
     * 4. Impide sobrescribir una evaluación finalizada (`COMPLETED_READ_ONLY`) con un borrador (`DRAFT`).
     */
    suspend fun saveHuancaEvaluation(
        state: CredEdiUiState,
        requestedStatus: HuancaPersistenceStatus = HuancaPersistenceStatus.DRAFT,
        markAsActiveDraft: Boolean = true,
        explicitRevision: Long? = null
    ): SaveHuancaEvaluationResult = huancaWriteMutex.withLock {
        val dao = huancaEvaluationDao
            ?: return@withLock SaveHuancaEvaluationResult.Failure(
                huancaEvaluationUuid = state.huancaSessionState.huancaEvaluationUuid,
                reason = "El DAO de persistencia de Huanca Test no está inicializado."
            )

        val session = state.huancaSessionState
        val huancaUuid = session.huancaEvaluationUuid.trim()
        if (!HuancaEvaluationIdGenerator.isValidEvaluationUuid(huancaUuid)) {
            return@withLock SaveHuancaEvaluationResult.Failure(
                huancaEvaluationUuid = huancaUuid,
                reason = "No se puede guardar una evaluación Huanca con un UUID inválido o estático ('$huancaUuid')."
            )
        }

        val linkedCredUuid = state.evaluationUuid.trim()
        if (linkedCredUuid.isEmpty()) {
            return@withLock SaveHuancaEvaluationResult.Failure(
                huancaEvaluationUuid = huancaUuid,
                reason = "No se puede guardar una evaluación Huanca sin linkedCredEvaluationUuid válido."
            )
        }

        return@withLock try {
            val now = clockEpochMillis()
            val existing = dao.getByUuid(huancaUuid)
            if (existing != null &&
                existing.status == HuancaPersistenceStatus.COMPLETED_READ_ONLY.name
            ) {
                return@withLock SaveHuancaEvaluationResult.Failure(
                    huancaEvaluationUuid = huancaUuid,
                    reason = "Protección de integridad histórica: una evaluación Huanca finalizada en modo solo lectura es inmutable y no puede modificarse ni sobrescribirse."
                )
            }

            val targetRevision = explicitRevision ?: ((existing?.monotonicRevision ?: 0L) + 1L)
            if (existing != null && targetRevision < existing.monotonicRevision) {
                return@withLock SaveHuancaEvaluationResult.Failure(
                    huancaEvaluationUuid = huancaUuid,
                    reason = "Escritura Huanca descartada por revisión obsoleta ($targetRevision < ${existing.monotonicRevision})."
                )
            }

            val createdAt = existing?.createdAtEpochMillis ?: now
            val updatedAt = maxOf(now, existing?.updatedAtEpochMillis ?: now)
            val pautaResult = HuancaOfficialCatalog.selectPautaForState(state)
            val progressSummary = session.computeProgressSummary(pautaResult.pautaOficial)
            val patientIdentityHmac = computeCanonicalPatientIdentityHmac(
                linkedCredEvaluationUuid = linkedCredUuid,
                dniTrimmed = state.patientIdentification.dniTrimmed
            )

            val headerJson = HuancaClinicalSnapshotCodec.encodeHuancaPatientHeaderToJson(
                state = state,
                pautaResult = pautaResult,
                progressSummary = progressSummary
            )
            val payloadJson = HuancaClinicalSnapshotCodec.encodeHuancaSessionToJson(
                state = state,
                pautaResult = pautaResult,
                savedAtEpochMillis = updatedAt
            )
            val plaintextSha256 = CredEdiCryptoManager.sha256Hex(payloadJson)
            val aadBytes = huancaUuid.toByteArray(StandardCharsets.UTF_8)

            val encryptedHeader = cipherProvider.encrypt(
                plaintext = headerJson.toByteArray(StandardCharsets.UTF_8),
                associatedData = aadBytes
            )
            val encryptedPayload = cipherProvider.encrypt(
                plaintext = payloadJson.toByteArray(StandardCharsets.UTF_8),
                associatedData = aadBytes
            )

            val effectiveActiveDraft = markAsActiveDraft &&
                requestedStatus == HuancaPersistenceStatus.DRAFT

            val entity = PersistedHuancaEvaluationEntity(
                huancaEvaluationUuid = huancaUuid,
                linkedCredEvaluationUuid = linkedCredUuid,
                patientIdentityHmac = patientIdentityHmac,
                schemaVersion = HuancaClinicalSnapshotCodec.CURRENT_SCHEMA_VERSION,
                status = requestedStatus.name,
                isActiveDraft = effectiveActiveDraft,
                pautaAgeColumnCode = pautaResult.pautaOficial?.name ?: "NONE",
                pautaStatusCategory = pautaResult.category.name,
                evaluatedMilestonesCount = progressSummary.evaluatedCount,
                applicableMilestonesCount = progressSummary.totalApplicableCount,
                achievedMilestonesCount = progressSummary.achievedCount,
                notAchievedMilestonesCount = progressSummary.notAchievedCount,
                hasInitialQuestionsAlert = session.initialCaregiverQuestions.hasAnyAlert,
                createdAtEpochMillis = createdAt,
                updatedAtEpochMillis = updatedAt,
                monotonicRevision = targetRevision,
                encryptedPatientHeader = encryptedHeader,
                encryptedClinicalPayload = encryptedPayload,
                plaintextSha256 = plaintextSha256
            )

            val persistedOk = dao.upsertAtomicallyWithRevisionGuard(entity)
            if (!persistedOk) {
                return@withLock SaveHuancaEvaluationResult.Failure(
                    huancaEvaluationUuid = huancaUuid,
                    reason = "La transacción SQLite rechazó la escritura de Huanca Test (revisión monotónica superada o registro de solo lectura)."
                )
            }

            val verifiedEntity = dao.getByUuid(huancaUuid)
            if (verifiedEntity == null ||
                verifiedEntity.plaintextSha256 != plaintextSha256 ||
                verifiedEntity.monotonicRevision != targetRevision
            ) {
                return@withLock SaveHuancaEvaluationResult.Failure(
                    huancaEvaluationUuid = huancaUuid,
                    reason = "Fallo de verificación post-escritura en Room para la evaluación Huanca $huancaUuid."
                )
            }

            SaveHuancaEvaluationResult.Success(
                huancaEvaluationUuid = huancaUuid,
                linkedCredEvaluationUuid = linkedCredUuid,
                patientIdentityHmac = patientIdentityHmac,
                persistedStatus = requestedStatus,
                isActiveDraft = effectiveActiveDraft,
                savedAtEpochMillis = updatedAt,
                monotonicRevision = targetRevision,
                plaintextSha256 = plaintextSha256
            )
        } catch (t: Throwable) {
            SaveHuancaEvaluationResult.Failure(
                huancaEvaluationUuid = huancaUuid,
                reason = "Error al cifrar o persistir la evaluación Huanca en Room: ${t.message ?: t::class.simpleName}",
                cause = t
            )
        }
    }

    /**
     * Recupera y descifra una evaluación de Huanca Test por su [huancaEvaluationUuid],
     * verificando su etiqueta de autenticación GCM, su AAD (`huancaEvaluationUuid`) y su hash `SHA-256`.
     */
    suspend fun loadHuancaEvaluationByUuid(huancaEvaluationUuid: String): LoadHuancaEvaluationResult {
        val dao = huancaEvaluationDao ?: return LoadHuancaEvaluationResult.NotFound
        val cleanUuid = huancaEvaluationUuid.trim()
        if (cleanUuid.isEmpty()) {
            return LoadHuancaEvaluationResult.NotFound
        }
        val entity = try {
            dao.getByUuid(cleanUuid)
        } catch (t: Throwable) {
            return LoadHuancaEvaluationResult.CorruptedOrUnreadable(
                huancaEvaluationUuid = cleanUuid,
                reason = "Error de acceso a Room al consultar evaluación Huanca $cleanUuid: ${t.message}",
                cause = t
            )
        } ?: return LoadHuancaEvaluationResult.NotFound

        return decryptAndValidateHuancaEntity(entity)
    }

    /**
     * Recupera el borrador activo global de Huanca Test (`is_active_draft = 1`).
     */
    suspend fun loadActiveHuancaDraft(): LoadHuancaEvaluationResult {
        val dao = huancaEvaluationDao ?: return LoadHuancaEvaluationResult.NotFound
        val entity = try {
            dao.getActiveDraft()
        } catch (t: Throwable) {
            return LoadHuancaEvaluationResult.CorruptedOrUnreadable(
                huancaEvaluationUuid = null,
                reason = "Error de acceso a Room al consultar el borrador activo de Huanca Test: ${t.message}",
                cause = t
            )
        } ?: return LoadHuancaEvaluationResult.NotFound

        return decryptAndValidateHuancaEntity(entity)
    }

    /**
     * Recupera el borrador más reciente de Huanca Test perteneciente exclusivamente al paciente
     * identificado mediante su grafo de identidad verificada (`persisted_patient_identity_links`)
     * y/o sus identificadores directos [patientSubjectUuid], [linkedCredEvaluationUuid], [dniTrimmed].
     * Garantiza aislamiento absoluto entre pacientes verificando la identidad tras el descifrado.
     */
    suspend fun loadLatestHuancaDraftForPatient(
        linkedCredEvaluationUuid: String,
        dniTrimmed: String,
        patientSubjectUuid: String? = null
    ): LoadHuancaEvaluationResult {
        val dao = huancaEvaluationDao ?: return LoadHuancaEvaluationResult.NotFound
        val cleanCredUuid = linkedCredEvaluationUuid.trim()
        val cleanDni = dniTrimmed.trim()
        val cleanSubjectUuid = patientSubjectUuid?.trim()?.takeIf {
            PatientSubjectIdGenerator.isValidPatientSubjectUuid(it)
        }
        if (cleanCredUuid.isEmpty() && cleanDni.isEmpty() && cleanSubjectUuid == null) {
            return LoadHuancaEvaluationResult.NotFound
        }

        val graph = resolveActiveIdentityGraphForPatient(
            patientSubjectUuid = cleanSubjectUuid,
            linkedCredEvaluationUuid = cleanCredUuid,
            dniTrimmed = cleanDni
        )
        val candidates = try {
            queryHuancaEntitiesByResolvedGraph(dao, graph)
                .filter { it.status == HuancaPersistenceStatus.DRAFT.name }
        } catch (t: Throwable) {
            return LoadHuancaEvaluationResult.CorruptedOrUnreadable(
                huancaEvaluationUuid = null,
                reason = "Error al consultar borradores Huanca del paciente: ${t.message}",
                cause = t
            )
        }

        for (candidate in candidates) {
            when (val res = decryptAndValidateHuancaEntity(candidate)) {
                is LoadHuancaEvaluationResult.Success -> {
                    if (matchesResolvedPatientIdentityGraph(res.record.summary, graph, cleanCredUuid, cleanDni)) {
                        return res
                    }
                }
                is LoadHuancaEvaluationResult.CorruptedOrUnreadable -> {
                    if (candidate.linkedCredEvaluationUuid == cleanCredUuid) {
                        return res
                    }
                }
                LoadHuancaEvaluationResult.NotFound -> Unit
            }
        }
        return LoadHuancaEvaluationResult.NotFound
    }

    /**
     * Lista el historial clínico de evaluaciones de Huanca Test perteneciente exclusivamente
     * al paciente identificado mediante su grafo verificado en Room v3 (`persisted_patient_identity_links`)
     * y compatible con evaluaciones históricas de Room v2, ordenado por fecha de actualización descendente.
     */
    suspend fun listSavedHuancaSummariesForPatient(
        linkedCredEvaluationUuid: String,
        dniTrimmed: String,
        patientSubjectUuid: String? = null
    ): List<SavedHuancaEvaluationSummary> {
        val dao = huancaEvaluationDao ?: return emptyList()
        val cleanCredUuid = linkedCredEvaluationUuid.trim()
        val cleanDni = dniTrimmed.trim()
        val cleanSubjectUuid = patientSubjectUuid?.trim()?.takeIf {
            PatientSubjectIdGenerator.isValidPatientSubjectUuid(it)
        }
        if (cleanCredUuid.isEmpty() && cleanDni.isEmpty() && cleanSubjectUuid == null) {
            return emptyList()
        }

        val graph = resolveActiveIdentityGraphForPatient(
            patientSubjectUuid = cleanSubjectUuid,
            linkedCredEvaluationUuid = cleanCredUuid,
            dniTrimmed = cleanDni
        )
        val entities = try {
            queryHuancaEntitiesByResolvedGraph(dao, graph)
        } catch (_: Throwable) {
            emptyList()
        }
        return entities.mapNotNull { entity ->
            try {
                val summary = decryptHuancaSummaryOnly(entity)
                if (matchesResolvedPatientIdentityGraph(summary, graph, cleanCredUuid, cleanDni)) {
                    summary
                } else {
                    null
                }
            } catch (_: Throwable) {
                null
            }
        }
    }

    /**
     * Lista todos los resúmenes de evaluaciones de Huanca Test almacenados en Room.
     */
    suspend fun listAllSavedHuancaSummaries(): List<SavedHuancaEvaluationSummary> {
        val dao = huancaEvaluationDao ?: return emptyList()
        val entities = try {
            dao.listAllOrderedByUpdatedDesc()
        } catch (_: Throwable) {
            emptyList()
        }
        return entities.mapNotNull { entity ->
            try {
                decryptHuancaSummaryOnly(entity)
            } catch (_: Throwable) {
                null
            }
        }
    }

    suspend fun selectActiveHuancaDraft(huancaEvaluationUuid: String): Boolean = huancaWriteMutex.withLock {
        val dao = huancaEvaluationDao ?: return@withLock false
        val cleanUuid = huancaEvaluationUuid.trim()
        if (cleanUuid.isEmpty()) return@withLock false
        return@withLock try {
            dao.selectExclusiveActiveDraftPreservingMetadata(cleanUuid)
        } catch (_: Throwable) {
            false
        }
    }

    suspend fun deactivateAllActiveHuancaDrafts(): Boolean = huancaWriteMutex.withLock {
        val dao = huancaEvaluationDao ?: return@withLock false
        return@withLock try {
            dao.clearAllActiveDraftFlags()
            true
        } catch (_: Throwable) {
            false
        }
    }

    suspend fun deleteHuancaEvaluation(huancaEvaluationUuid: String): Boolean = huancaWriteMutex.withLock {
        val dao = huancaEvaluationDao ?: return@withLock false
        val cleanUuid = huancaEvaluationUuid.trim()
        if (cleanUuid.isEmpty()) return@withLock false
        return@withLock try {
            dao.deleteByUuid(cleanUuid) > 0
        } catch (_: Throwable) {
            false
        }
    }

    // =========================================================================
    // ROOM v3 (HALLAZGOS 1A y 1B — OPCIÓN B):
    // ASOCIACIONES TRANSACCIONALES DE IDENTIDAD ESTABLE DE PACIENTES
    // =========================================================================

    /**
     * Resuelve el grafo activo de controles CRED y claves HMAC verificadas pertenecientes al
     * paciente activo.
     *
     * Reglas de aislamiento:
     * - Jamás vincula pacientes por similitud de nombres, apellidos, sexo o fecha de nacimiento.
     * - Si un registro histórico legado no tiene `patientSubjectUuid` ni vínculos en
     *   `persisted_patient_identity_links`, permanece estrictamente aislado a su propio
     *   `linkedCredEvaluationUuid` (y su DNI verificado de 8 dígitos si lo posee).
     */
    suspend fun resolveActiveIdentityGraphForPatient(
        patientSubjectUuid: String?,
        linkedCredEvaluationUuid: String,
        dniTrimmed: String
    ): ResolvedPatientIdentityGraph {
        val cleanCred = linkedCredEvaluationUuid.trim()
        val cleanDni = dniTrimmed.trim()
        val validSubjectUuid = patientSubjectUuid?.trim()?.takeIf {
            PatientSubjectIdGenerator.isValidPatientSubjectUuid(it)
        }

        val activeCredUuids = linkedSetOf<String>()
        val activeHmacs = linkedSetOf<String>()
        if (cleanCred.isNotEmpty()) {
            activeCredUuids.add(cleanCred)
            activeHmacs.add(computeCredEvaluationIdentityHmac(cleanCred))
        }
        if (isValidPeruvianDni(cleanDni)) {
            activeHmacs.add(computeDniIdentityHmac(cleanDni))
        }

        val linkDao = patientIdentityLinkDao
        if (linkDao == null) {
            val subjectHmac = validSubjectUuid?.let { computePatientSubjectHmac(it) }
            if (subjectHmac != null) {
                activeHmacs.add(subjectHmac)
            }
            return ResolvedPatientIdentityGraph(
                resolvedSubjectHmac = subjectHmac,
                activeCredEvaluationUuids = activeCredUuids,
                activeIdentityHmacs = activeHmacs,
                activeLinksCount = 0
            )
        }

        val resolvedSubjectHmac: String? = try {
            when {
                validSubjectUuid != null -> computePatientSubjectHmac(validSubjectUuid)
                cleanCred.isNotEmpty() -> {
                    linkDao.findActiveLinkByCredEvaluationUuid(cleanCred)?.patientSubjectHmac
                        ?: if (isValidPeruvianDni(cleanDni)) {
                            linkDao.findActiveLinkByTypeAndTargetKey(
                                linkedIdentityType = PatientIdentityLinkType.DOCUMENT_DNI.name,
                                linkedIdentityKeyHmac = computeDniIdentityHmac(cleanDni)
                            )?.patientSubjectHmac
                        } else {
                            null
                        }
                }
                isValidPeruvianDni(cleanDni) -> {
                    linkDao.findActiveLinkByTypeAndTargetKey(
                        linkedIdentityType = PatientIdentityLinkType.DOCUMENT_DNI.name,
                        linkedIdentityKeyHmac = computeDniIdentityHmac(cleanDni)
                    )?.patientSubjectHmac
                }
                else -> null
            }
        } catch (_: Throwable) {
            validSubjectUuid?.let { computePatientSubjectHmac(it) }
        }

        if (resolvedSubjectHmac == null) {
            return ResolvedPatientIdentityGraph(
                resolvedSubjectHmac = null,
                activeCredEvaluationUuids = activeCredUuids,
                activeIdentityHmacs = activeHmacs,
                activeLinksCount = 0
            )
        }

        activeHmacs.add(resolvedSubjectHmac)
        val activeLinks = try {
            linkDao.listActiveLinksForSubject(resolvedSubjectHmac)
        } catch (_: Throwable) {
            emptyList()
        }
        for (link in activeLinks) {
            if (link.linkedIdentityKeyHmac.isNotBlank()) {
                activeHmacs.add(link.linkedIdentityKeyHmac)
            }
            if (link.linkedIdentityType == PatientIdentityLinkType.CRED_CONTROL_UUID.name &&
                link.linkedCredEvaluationUuid.isNotBlank()
            ) {
                activeCredUuids.add(link.linkedCredEvaluationUuid)
                activeHmacs.add(computeCredEvaluationIdentityHmac(link.linkedCredEvaluationUuid))
            }
        }

        return ResolvedPatientIdentityGraph(
            resolvedSubjectHmac = resolvedSubjectHmac,
            activeCredEvaluationUuids = activeCredUuids,
            activeIdentityHmacs = activeHmacs,
            activeLinksCount = activeLinks.size
        )
    }

    /**
     * Registra atómicamente en `persisted_patient_identity_links` las asociaciones iniciales o de un
     * control CRED subsiguiente del mismo paciente (`SUBJECT_SELF`, `CRED_CONTROL_UUID` y opcionalmente
     * `DOCUMENT_DNI`), rechazando cualquier colisión activa con otro paciente.
     */
    suspend fun registerInitialOrSubsequentControlIdentityLinks(
        patientSubjectUuid: String,
        linkedCredEvaluationUuid: String,
        dniTrimmed: String = "",
        patientAliasSnapshot: String = "",
        birthDateSnapshot: String = "",
        reason: PatientIdentityLinkReason = PatientIdentityLinkReason.INITIAL_PATIENT_REGISTRATION,
        professionalIdentifierOrRole: String = PatientIdentityLinkAuditPayload.DEFAULT_LOCAL_PROFESSIONAL_ROLE,
        confirmationDescription: String = "Registro verificado de control CRED para paciente"
    ): PatientIdentityLinkOperationResult = identityLinkMutex.withLock {
        val dao = patientIdentityLinkDao
            ?: return@withLock PatientIdentityLinkOperationResult.Failure(
                reason = "El DAO de asociaciones de identidad estable (Room v3) no está inicializado."
            )

        val cleanSubjectUuid = patientSubjectUuid.trim()
        val cleanCredUuid = linkedCredEvaluationUuid.trim()
        val cleanDni = dniTrimmed.trim()
        if (!PatientSubjectIdGenerator.isValidPatientSubjectUuid(cleanSubjectUuid)) {
            return@withLock PatientIdentityLinkOperationResult.ValidationError(
                "Identificador estable de paciente inválido: '$patientSubjectUuid'."
            )
        }
        if (cleanCredUuid.isEmpty()) {
            return@withLock PatientIdentityLinkOperationResult.ValidationError(
                "El control CRED debe poseer un evaluationUuid no vacío para vincularse."
            )
        }
        if (cleanDni.isNotEmpty() && !isValidPeruvianDni(cleanDni)) {
            return@withLock PatientIdentityLinkOperationResult.ValidationError(
                "El DNI proporcionado debe tener exactamente 8 dígitos numéricos o quedar vacío."
            )
        }

        return@withLock try {
            val subjectHmac = computePatientSubjectHmac(cleanSubjectUuid)
            val credKeyHmac = computeCredEvaluationIdentityHmac(cleanCredUuid)
            val now = clockEpochMillis()

            val existingCredOwner = dao.findActiveLinkByCredEvaluationUuid(cleanCredUuid)
            if (existingCredOwner != null && existingCredOwner.patientSubjectHmac != subjectHmac) {
                return@withLock PatientIdentityLinkOperationResult.ConflictAlreadyAssignedToAnotherPatient(
                    conflictingOwnerSubjectHmac = existingCredOwner.patientSubjectHmac,
                    conflictingLinkUuid = existingCredOwner.linkUuid,
                    linkedIdentityType = PatientIdentityLinkType.CRED_CONTROL_UUID,
                    message = "El control CRED $cleanCredUuid ya pertenece activamente a otro paciente."
                )
            }

            val dniKeyHmac = if (isValidPeruvianDni(cleanDni)) computeDniIdentityHmac(cleanDni) else null
            if (dniKeyHmac != null) {
                val existingDniOwner = dao.findActiveLinkByTypeAndTargetKey(
                    linkedIdentityType = PatientIdentityLinkType.DOCUMENT_DNI.name,
                    linkedIdentityKeyHmac = dniKeyHmac
                )
                if (existingDniOwner != null && existingDniOwner.patientSubjectHmac != subjectHmac) {
                    return@withLock PatientIdentityLinkOperationResult.ConflictAlreadyAssignedToAnotherPatient(
                        conflictingOwnerSubjectHmac = existingDniOwner.patientSubjectHmac,
                        conflictingLinkUuid = existingDniOwner.linkUuid,
                        linkedIdentityType = PatientIdentityLinkType.DOCUMENT_DNI,
                        message = "El DNI ${maskDniForAudit(cleanDni)} ya está vinculado activamente a otro paciente."
                    )
                }
            }

            val toInsert = mutableListOf<PersistedPatientIdentityLinkEntity>()

            val existingSelf = dao.findActiveLinkByTypeAndTargetKey(
                linkedIdentityType = PatientIdentityLinkType.SUBJECT_SELF.name,
                linkedIdentityKeyHmac = subjectHmac
            )
            if (existingSelf == null) {
                toInsert.add(
                    encryptAndBuildIdentityLinkEntity(
                        linkUuid = PersistedPatientIdentityLinkEntity.generateNewLinkUuid(),
                        patientSubjectUuid = cleanSubjectUuid,
                        patientSubjectHmac = subjectHmac,
                        linkedIdentityType = PatientIdentityLinkType.SUBJECT_SELF,
                        linkedIdentityKeyHmac = subjectHmac,
                        linkedCredEvaluationUuid = "",
                        linkStatus = PatientIdentityLinkStatus.ACTIVE,
                        linkReasonCode = reason,
                        supersededByLinkUuid = null,
                        createdAtEpochMillis = now,
                        updatedAtEpochMillis = now,
                        monotonicRevision = 1L,
                        maskedDniOrNull = if (isValidPeruvianDni(cleanDni)) maskDniForAudit(cleanDni) else null,
                        patientAliasSnapshot = patientAliasSnapshot,
                        birthDateSnapshot = birthDateSnapshot,
                        professionalIdentifierOrRole = professionalIdentifierOrRole,
                        confirmationActionDescription = "$confirmationDescription (raíz SUBJECT_SELF)",
                        revocationNote = null
                    )
                )
            }

            var credLinkUuid = existingCredOwner?.linkUuid
            if (existingCredOwner == null) {
                val newCredLinkUuid = PersistedPatientIdentityLinkEntity.generateNewLinkUuid()
                credLinkUuid = newCredLinkUuid
                toInsert.add(
                    encryptAndBuildIdentityLinkEntity(
                        linkUuid = newCredLinkUuid,
                        patientSubjectUuid = cleanSubjectUuid,
                        patientSubjectHmac = subjectHmac,
                        linkedIdentityType = PatientIdentityLinkType.CRED_CONTROL_UUID,
                        linkedIdentityKeyHmac = credKeyHmac,
                        linkedCredEvaluationUuid = cleanCredUuid,
                        linkStatus = PatientIdentityLinkStatus.ACTIVE,
                        linkReasonCode = reason,
                        supersededByLinkUuid = null,
                        createdAtEpochMillis = now,
                        updatedAtEpochMillis = now,
                        monotonicRevision = 1L,
                        maskedDniOrNull = if (isValidPeruvianDni(cleanDni)) maskDniForAudit(cleanDni) else null,
                        patientAliasSnapshot = patientAliasSnapshot,
                        birthDateSnapshot = birthDateSnapshot,
                        professionalIdentifierOrRole = professionalIdentifierOrRole,
                        confirmationActionDescription = confirmationDescription,
                        revocationNote = null
                    )
                )
            }

            if (dniKeyHmac != null) {
                val existingSameDni = dao.findActiveLinkByTypeAndTargetKey(
                    linkedIdentityType = PatientIdentityLinkType.DOCUMENT_DNI.name,
                    linkedIdentityKeyHmac = dniKeyHmac
                )
                if (existingSameDni == null) {
                    toInsert.add(
                        encryptAndBuildIdentityLinkEntity(
                            linkUuid = PersistedPatientIdentityLinkEntity.generateNewLinkUuid(),
                            patientSubjectUuid = cleanSubjectUuid,
                            patientSubjectHmac = subjectHmac,
                            linkedIdentityType = PatientIdentityLinkType.DOCUMENT_DNI,
                            linkedIdentityKeyHmac = dniKeyHmac,
                            linkedCredEvaluationUuid = "",
                            linkStatus = PatientIdentityLinkStatus.ACTIVE,
                            linkReasonCode = reason,
                            supersededByLinkUuid = null,
                            createdAtEpochMillis = now,
                            updatedAtEpochMillis = now,
                            monotonicRevision = 1L,
                            maskedDniOrNull = maskDniForAudit(cleanDni),
                            patientAliasSnapshot = patientAliasSnapshot,
                            birthDateSnapshot = birthDateSnapshot,
                            professionalIdentifierOrRole = professionalIdentifierOrRole,
                            confirmationActionDescription = "$confirmationDescription (vínculo DOCUMENT_DNI)",
                            revocationNote = null
                        )
                    )
                }
            }

            if (toInsert.isNotEmpty()) {
                dao.insertMultipleLinksAtomically(toInsert)
            }

            PatientIdentityLinkOperationResult.Success(
                linkUuid = credLinkUuid ?: toInsert.firstOrNull()?.linkUuid.orEmpty(),
                patientSubjectHmac = subjectHmac,
                linkedIdentityType = PatientIdentityLinkType.CRED_CONTROL_UUID,
                linkStatus = PatientIdentityLinkStatus.ACTIVE,
                message = "Vínculos de identidad estable registrados transaccionalmente para el paciente."
            )
        } catch (conflict: SQLiteConstraintException) {
            mapConstraintExceptionToOperationResult(
                dao = dao,
                linkedIdentityType = if (isValidPeruvianDni(cleanDni)) {
                    PatientIdentityLinkType.DOCUMENT_DNI
                } else {
                    PatientIdentityLinkType.CRED_CONTROL_UUID
                },
                cleanCredUuid = cleanCredUuid,
                cleanDni = cleanDni,
                cause = conflict
            )
        } catch (t: Throwable) {
            PatientIdentityLinkOperationResult.Failure(
                reason = "Error al registrar asociaciones de identidad estable: ${t.message ?: t::class.simpleName}",
                cause = t
            )
        }
    }

    /**
     * Registra por primera vez el DNI de un paciente que inició sus controles sin DNI,
     * conservando intacto su `patientSubjectUuid` y sin modificar evaluaciones finalizadas.
     */
    suspend fun registerPosteriorDniForPatient(
        patientSubjectUuid: String,
        newDniTrimmed: String,
        patientAliasSnapshot: String = "",
        birthDateSnapshot: String = "",
        professionalIdentifierOrRole: String = PatientIdentityLinkAuditPayload.DEFAULT_LOCAL_PROFESSIONAL_ROLE,
        confirmationDescription: String = "Registro posterior de DNI confirmado para el mismo paciente"
    ): PatientIdentityLinkOperationResult = identityLinkMutex.withLock {
        val dao = patientIdentityLinkDao
            ?: return@withLock PatientIdentityLinkOperationResult.Failure(
                reason = "El DAO de asociaciones de identidad estable (Room v3) no está inicializado."
            )

        val cleanSubjectUuid = patientSubjectUuid.trim()
        val cleanDni = newDniTrimmed.trim()
        if (!PatientSubjectIdGenerator.isValidPatientSubjectUuid(cleanSubjectUuid)) {
            return@withLock PatientIdentityLinkOperationResult.ValidationError(
                "Identificador estable de paciente inválido: '$patientSubjectUuid'."
            )
        }
        if (!isValidPeruvianDni(cleanDni)) {
            return@withLock PatientIdentityLinkOperationResult.ValidationError(
                "El DNI a registrar debe contener exactamente 8 dígitos numéricos."
            )
        }

        return@withLock try {
            val subjectHmac = computePatientSubjectHmac(cleanSubjectUuid)
            val dniKeyHmac = computeDniIdentityHmac(cleanDni)
            val now = clockEpochMillis()

            val existingGlobalDniOwner = dao.findActiveLinkByTypeAndTargetKey(
                linkedIdentityType = PatientIdentityLinkType.DOCUMENT_DNI.name,
                linkedIdentityKeyHmac = dniKeyHmac
            )
            if (existingGlobalDniOwner != null) {
                return@withLock if (existingGlobalDniOwner.patientSubjectHmac == subjectHmac) {
                    PatientIdentityLinkOperationResult.Success(
                        linkUuid = existingGlobalDniOwner.linkUuid,
                        patientSubjectHmac = subjectHmac,
                        linkedIdentityType = PatientIdentityLinkType.DOCUMENT_DNI,
                        linkStatus = PatientIdentityLinkStatus.ACTIVE,
                        message = "El DNI ya se encontraba vinculado activamente a este paciente."
                    )
                } else {
                    PatientIdentityLinkOperationResult.ConflictAlreadyAssignedToAnotherPatient(
                        conflictingOwnerSubjectHmac = existingGlobalDniOwner.patientSubjectHmac,
                        conflictingLinkUuid = existingGlobalDniOwner.linkUuid,
                        linkedIdentityType = PatientIdentityLinkType.DOCUMENT_DNI,
                        message = "El DNI ${maskDniForAudit(cleanDni)} ya pertenece activamente a otro paciente."
                    )
                }
            }

            val activeSubjectDniLinks = dao.listActiveLinksBySubjectAndType(
                patientSubjectHmac = subjectHmac,
                linkedIdentityType = PatientIdentityLinkType.DOCUMENT_DNI.name
            )
            if (activeSubjectDniLinks.isNotEmpty()) {
                return@withLock PatientIdentityLinkOperationResult.ValidationError(
                    "El paciente ya cuenta con un DNI activo vinculado; utilice el flujo confirmado de corrección de error tipográfico."
                )
            }

            val toInsert = mutableListOf<PersistedPatientIdentityLinkEntity>()
            val existingSelf = dao.findActiveLinkByTypeAndTargetKey(
                linkedIdentityType = PatientIdentityLinkType.SUBJECT_SELF.name,
                linkedIdentityKeyHmac = subjectHmac
            )
            if (existingSelf == null) {
                toInsert.add(
                    encryptAndBuildIdentityLinkEntity(
                        linkUuid = PersistedPatientIdentityLinkEntity.generateNewLinkUuid(),
                        patientSubjectUuid = cleanSubjectUuid,
                        patientSubjectHmac = subjectHmac,
                        linkedIdentityType = PatientIdentityLinkType.SUBJECT_SELF,
                        linkedIdentityKeyHmac = subjectHmac,
                        linkedCredEvaluationUuid = "",
                        linkStatus = PatientIdentityLinkStatus.ACTIVE,
                        linkReasonCode = PatientIdentityLinkReason.POSTERIOR_DNI_REGISTRATION_CONFIRMED,
                        supersededByLinkUuid = null,
                        createdAtEpochMillis = now,
                        updatedAtEpochMillis = now,
                        monotonicRevision = 1L,
                        maskedDniOrNull = maskDniForAudit(cleanDni),
                        patientAliasSnapshot = patientAliasSnapshot,
                        birthDateSnapshot = birthDateSnapshot,
                        professionalIdentifierOrRole = professionalIdentifierOrRole,
                        confirmationActionDescription = "$confirmationDescription (raíz SUBJECT_SELF)",
                        revocationNote = null
                    )
                )
            }

            val newDniLinkUuid = PersistedPatientIdentityLinkEntity.generateNewLinkUuid()
            toInsert.add(
                encryptAndBuildIdentityLinkEntity(
                    linkUuid = newDniLinkUuid,
                    patientSubjectUuid = cleanSubjectUuid,
                    patientSubjectHmac = subjectHmac,
                    linkedIdentityType = PatientIdentityLinkType.DOCUMENT_DNI,
                    linkedIdentityKeyHmac = dniKeyHmac,
                    linkedCredEvaluationUuid = "",
                    linkStatus = PatientIdentityLinkStatus.ACTIVE,
                    linkReasonCode = PatientIdentityLinkReason.POSTERIOR_DNI_REGISTRATION_CONFIRMED,
                    supersededByLinkUuid = null,
                    createdAtEpochMillis = now,
                    updatedAtEpochMillis = now,
                    monotonicRevision = 1L,
                    maskedDniOrNull = maskDniForAudit(cleanDni),
                    patientAliasSnapshot = patientAliasSnapshot,
                    birthDateSnapshot = birthDateSnapshot,
                    professionalIdentifierOrRole = professionalIdentifierOrRole,
                    confirmationActionDescription = confirmationDescription,
                    revocationNote = null
                )
            )

            dao.insertMultipleLinksAtomically(toInsert)
            PatientIdentityLinkOperationResult.Success(
                linkUuid = newDniLinkUuid,
                patientSubjectHmac = subjectHmac,
                linkedIdentityType = PatientIdentityLinkType.DOCUMENT_DNI,
                linkStatus = PatientIdentityLinkStatus.ACTIVE,
                message = "DNI ${maskDniForAudit(cleanDni)} registrado posteriormente y vinculado al historial completo del paciente."
            )
        } catch (conflict: SQLiteConstraintException) {
            mapConstraintExceptionToOperationResult(
                dao = dao,
                linkedIdentityType = PatientIdentityLinkType.DOCUMENT_DNI,
                cleanCredUuid = "",
                cleanDni = cleanDni,
                cause = conflict
            )
        } catch (t: Throwable) {
            PatientIdentityLinkOperationResult.Failure(
                reason = "Error al registrar DNI posterior del paciente: ${t.message ?: t::class.simpleName}",
                cause = t
            )
        }
    }

    /**
     * Corrige atómicamente el DNI de un mismo paciente (error tipográfico):
     * - En una sola transacción SQLite revoca (`REVOKED_BY_CORRECTION`) el vínculo DNI anterior
     *   (liberando `active_target_exclusivity_key = NULL` y conservando la fila para auditoría)
     *   e inserta el nuevo vínculo `DOCUMENT_DNI` activo.
     * - Si el nuevo DNI ya pertenece activamente a otro paciente, SQLite aborta y revierte
     *   íntegramente la operación, dejando intacto el vínculo previo.
     * - Jamás modifica ni recifra evaluaciones finalizadas (`COMPLETED` / `COMPLETED_READ_ONLY`).
     */
    suspend fun replaceActiveDniForSamePatientAtomically(
        patientSubjectUuid: String,
        correctedDniTrimmed: String,
        patientAliasSnapshot: String = "",
        birthDateSnapshot: String = "",
        professionalIdentifierOrRole: String = PatientIdentityLinkAuditPayload.DEFAULT_LOCAL_PROFESSIONAL_ROLE,
        correctionNote: String = "Corrección de error tipográfico en DNI confirmada para el mismo paciente"
    ): PatientIdentityLinkOperationResult = identityLinkMutex.withLock {
        val dao = patientIdentityLinkDao
            ?: return@withLock PatientIdentityLinkOperationResult.Failure(
                reason = "El DAO de asociaciones de identidad estable (Room v3) no está inicializado."
            )

        val cleanSubjectUuid = patientSubjectUuid.trim()
        val cleanDni = correctedDniTrimmed.trim()
        if (!PatientSubjectIdGenerator.isValidPatientSubjectUuid(cleanSubjectUuid)) {
            return@withLock PatientIdentityLinkOperationResult.ValidationError(
                "Identificador estable de paciente inválido: '$patientSubjectUuid'."
            )
        }
        if (!isValidPeruvianDni(cleanDni)) {
            return@withLock PatientIdentityLinkOperationResult.ValidationError(
                "El DNI corregido debe contener exactamente 8 dígitos numéricos."
            )
        }

        return@withLock try {
            val subjectHmac = computePatientSubjectHmac(cleanSubjectUuid)
            val newDniKeyHmac = computeDniIdentityHmac(cleanDni)
            val now = clockEpochMillis()

            val existingGlobalDniOwner = dao.findActiveLinkByTypeAndTargetKey(
                linkedIdentityType = PatientIdentityLinkType.DOCUMENT_DNI.name,
                linkedIdentityKeyHmac = newDniKeyHmac
            )
            if (existingGlobalDniOwner != null) {
                return@withLock if (existingGlobalDniOwner.patientSubjectHmac == subjectHmac) {
                    PatientIdentityLinkOperationResult.Success(
                        linkUuid = existingGlobalDniOwner.linkUuid,
                        patientSubjectHmac = subjectHmac,
                        linkedIdentityType = PatientIdentityLinkType.DOCUMENT_DNI,
                        linkStatus = PatientIdentityLinkStatus.ACTIVE,
                        message = "El DNI indicado ya coincide con el vínculo activo del paciente."
                    )
                } else {
                    PatientIdentityLinkOperationResult.ConflictAlreadyAssignedToAnotherPatient(
                        conflictingOwnerSubjectHmac = existingGlobalDniOwner.patientSubjectHmac,
                        conflictingLinkUuid = existingGlobalDniOwner.linkUuid,
                        linkedIdentityType = PatientIdentityLinkType.DOCUMENT_DNI,
                        message = "No se puede reasignar el DNI ${maskDniForAudit(cleanDni)} porque ya pertenece activamente a otro paciente."
                    )
                }
            }

            val currentActiveDniLinks = dao.listActiveLinksBySubjectAndType(
                patientSubjectHmac = subjectHmac,
                linkedIdentityType = PatientIdentityLinkType.DOCUMENT_DNI.name
            )
            val newLinkUuid = PersistedPatientIdentityLinkEntity.generateNewLinkUuid()
            val newActiveDniEntity = encryptAndBuildIdentityLinkEntity(
                linkUuid = newLinkUuid,
                patientSubjectUuid = cleanSubjectUuid,
                patientSubjectHmac = subjectHmac,
                linkedIdentityType = PatientIdentityLinkType.DOCUMENT_DNI,
                linkedIdentityKeyHmac = newDniKeyHmac,
                linkedCredEvaluationUuid = "",
                linkStatus = PatientIdentityLinkStatus.ACTIVE,
                linkReasonCode = PatientIdentityLinkReason.TYPO_DNI_CORRECTION_CONFIRMED,
                supersededByLinkUuid = null,
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now,
                monotonicRevision = 1L,
                maskedDniOrNull = maskDniForAudit(cleanDni),
                patientAliasSnapshot = patientAliasSnapshot,
                birthDateSnapshot = birthDateSnapshot,
                professionalIdentifierOrRole = professionalIdentifierOrRole,
                confirmationActionDescription = correctionNote,
                revocationNote = null
            )

            if (currentActiveDniLinks.isEmpty()) {
                val toInsert = mutableListOf<PersistedPatientIdentityLinkEntity>()
                val existingSelf = dao.findActiveLinkByTypeAndTargetKey(
                    linkedIdentityType = PatientIdentityLinkType.SUBJECT_SELF.name,
                    linkedIdentityKeyHmac = subjectHmac
                )
                if (existingSelf == null) {
                    toInsert.add(
                        encryptAndBuildIdentityLinkEntity(
                            linkUuid = PersistedPatientIdentityLinkEntity.generateNewLinkUuid(),
                            patientSubjectUuid = cleanSubjectUuid,
                            patientSubjectHmac = subjectHmac,
                            linkedIdentityType = PatientIdentityLinkType.SUBJECT_SELF,
                            linkedIdentityKeyHmac = subjectHmac,
                            linkedCredEvaluationUuid = "",
                            linkStatus = PatientIdentityLinkStatus.ACTIVE,
                            linkReasonCode = PatientIdentityLinkReason.TYPO_DNI_CORRECTION_CONFIRMED,
                            supersededByLinkUuid = null,
                            createdAtEpochMillis = now,
                            updatedAtEpochMillis = now,
                            monotonicRevision = 1L,
                            maskedDniOrNull = maskDniForAudit(cleanDni),
                            patientAliasSnapshot = patientAliasSnapshot,
                            birthDateSnapshot = birthDateSnapshot,
                            professionalIdentifierOrRole = professionalIdentifierOrRole,
                            confirmationActionDescription = "$correctionNote (raíz SUBJECT_SELF)",
                            revocationNote = null
                        )
                    )
                }
                toInsert.add(newActiveDniEntity)
                dao.insertMultipleLinksAtomically(toInsert)
                return@withLock PatientIdentityLinkOperationResult.Success(
                    linkUuid = newLinkUuid,
                    patientSubjectHmac = subjectHmac,
                    linkedIdentityType = PatientIdentityLinkType.DOCUMENT_DNI,
                    linkStatus = PatientIdentityLinkStatus.ACTIVE,
                    revokedPreviousLinkUuids = emptyList(),
                    message = "DNI ${maskDniForAudit(cleanDni)} vinculado al paciente."
                )
            }

            val revokedPreviousEntities = currentActiveDniLinks.map { prev ->
                val prevDecoded = try {
                    decryptAndVerifyIdentityLink(prev)
                } catch (_: Throwable) {
                    null
                }
                encryptAndBuildIdentityLinkEntity(
                    linkUuid = prev.linkUuid,
                    patientSubjectUuid = cleanSubjectUuid,
                    patientSubjectHmac = prev.patientSubjectHmac,
                    linkedIdentityType = PatientIdentityLinkType.DOCUMENT_DNI,
                    linkedIdentityKeyHmac = prev.linkedIdentityKeyHmac,
                    linkedCredEvaluationUuid = "",
                    linkStatus = PatientIdentityLinkStatus.REVOKED_BY_CORRECTION,
                    linkReasonCode = PatientIdentityLinkReason.TYPO_DNI_CORRECTION_CONFIRMED,
                    supersededByLinkUuid = newLinkUuid,
                    createdAtEpochMillis = prev.createdAtEpochMillis,
                    updatedAtEpochMillis = maxOf(now, prev.updatedAtEpochMillis + 1L),
                    monotonicRevision = prev.monotonicRevision + 1L,
                    maskedDniOrNull = prevDecoded?.metadata?.maskedDniOrNull,
                    patientAliasSnapshot = prevDecoded?.metadata?.patientAliasSnapshot ?: patientAliasSnapshot,
                    birthDateSnapshot = prevDecoded?.metadata?.birthDateSnapshot ?: birthDateSnapshot,
                    professionalIdentifierOrRole = professionalIdentifierOrRole,
                    confirmationActionDescription = "Vínculo DNI sustituido atómicamente por corrección tipográfica ($newLinkUuid)",
                    revocationNote = correctionNote
                )
            }

            dao.replaceActiveDniLinkAtomically(
                revokedPreviousLinks = revokedPreviousEntities,
                newActiveDniLink = newActiveDniEntity
            )

            PatientIdentityLinkOperationResult.Success(
                linkUuid = newLinkUuid,
                patientSubjectHmac = subjectHmac,
                linkedIdentityType = PatientIdentityLinkType.DOCUMENT_DNI,
                linkStatus = PatientIdentityLinkStatus.ACTIVE,
                revokedPreviousLinkUuids = revokedPreviousEntities.map { it.linkUuid },
                message = "DNI corregido atómicamente a ${maskDniForAudit(cleanDni)} conservando trazabilidad de auditoría."
            )
        } catch (conflict: SQLiteConstraintException) {
            mapConstraintExceptionToOperationResult(
                dao = dao,
                linkedIdentityType = PatientIdentityLinkType.DOCUMENT_DNI,
                cleanCredUuid = "",
                cleanDni = cleanDni,
                cause = conflict
            )
        } catch (t: Throwable) {
            PatientIdentityLinkOperationResult.Failure(
                reason = "Error al reemplazar el DNI activo del paciente: ${t.message ?: t::class.simpleName}",
                cause = t
            )
        }
    }

    /**
     * Vincula explícitamente un control CRED histórico legado (sin DNI ni `patientSubjectUuid` previo)
     * al paciente activo tras confirmación explícita del profesional, sin alterar evaluaciones
     * finalizadas ni unir automáticamente registros por nombre.
     */
    suspend fun linkHistoricalCredControlExplicitlyToPatient(
        patientSubjectUuid: String,
        targetCredEvaluationUuid: String,
        patientAliasSnapshot: String = "",
        birthDateSnapshot: String = "",
        professionalIdentifierOrRole: String = PatientIdentityLinkAuditPayload.DEFAULT_LOCAL_PROFESSIONAL_ROLE,
        confirmationDescription: String = "Vinculación explícita de control histórico legado confirmada por el profesional"
    ): PatientIdentityLinkOperationResult = identityLinkMutex.withLock {
        val dao = patientIdentityLinkDao
            ?: return@withLock PatientIdentityLinkOperationResult.Failure(
                reason = "El DAO de asociaciones de identidad estable (Room v3) no está inicializado."
            )

        val cleanSubjectUuid = patientSubjectUuid.trim()
        val cleanTargetCred = targetCredEvaluationUuid.trim()
        if (!PatientSubjectIdGenerator.isValidPatientSubjectUuid(cleanSubjectUuid)) {
            return@withLock PatientIdentityLinkOperationResult.ValidationError(
                "Identificador estable de paciente inválido: '$patientSubjectUuid'."
            )
        }
        if (cleanTargetCred.isEmpty()) {
            return@withLock PatientIdentityLinkOperationResult.ValidationError(
                "Debe especificar el evaluationUuid del control histórico a vincular."
            )
        }

        return@withLock try {
            val subjectHmac = computePatientSubjectHmac(cleanSubjectUuid)
            val targetCredKeyHmac = computeCredEvaluationIdentityHmac(cleanTargetCred)
            val now = clockEpochMillis()

            val existingOwner = dao.findActiveLinkByCredEvaluationUuid(cleanTargetCred)
            if (existingOwner != null) {
                return@withLock if (existingOwner.patientSubjectHmac == subjectHmac) {
                    PatientIdentityLinkOperationResult.Success(
                        linkUuid = existingOwner.linkUuid,
                        patientSubjectHmac = subjectHmac,
                        linkedIdentityType = PatientIdentityLinkType.CRED_CONTROL_UUID,
                        linkStatus = PatientIdentityLinkStatus.ACTIVE,
                        message = "El control histórico $cleanTargetCred ya se encuentra vinculado activamente a este paciente."
                    )
                } else {
                    PatientIdentityLinkOperationResult.ConflictAlreadyAssignedToAnotherPatient(
                        conflictingOwnerSubjectHmac = existingOwner.patientSubjectHmac,
                        conflictingLinkUuid = existingOwner.linkUuid,
                        linkedIdentityType = PatientIdentityLinkType.CRED_CONTROL_UUID,
                        message = "El control histórico $cleanTargetCred ya está asignado activamente a otro paciente."
                    )
                }
            }

            // Salvaguarda adicional: si el control histórico ya tenía un DNI de 8 dígitos perteneciente a otro paciente, bloquear
            val historicalEval = evaluationDao.getByUuid(cleanTargetCred)
            if (historicalEval != null) {
                val histSummary = try {
                    decryptSummaryOnly(historicalEval)
                } catch (_: Throwable) {
                    null
                }
                val histDni = histSummary?.patientIdentification?.dniTrimmed.orEmpty()
                if (isValidPeruvianDni(histDni)) {
                    val histDniHmac = computeDniIdentityHmac(histDni)
                    val dniOwner = dao.findActiveLinkByTypeAndTargetKey(
                        linkedIdentityType = PatientIdentityLinkType.DOCUMENT_DNI.name,
                        linkedIdentityKeyHmac = histDniHmac
                    )
                    if (dniOwner != null && dniOwner.patientSubjectHmac != subjectHmac) {
                        return@withLock PatientIdentityLinkOperationResult.ConflictAlreadyAssignedToAnotherPatient(
                            conflictingOwnerSubjectHmac = dniOwner.patientSubjectHmac,
                            conflictingLinkUuid = dniOwner.linkUuid,
                            linkedIdentityType = PatientIdentityLinkType.DOCUMENT_DNI,
                            message = "El control histórico posee un DNI (${maskDniForAudit(histDni)}) vinculado activamente a otro paciente."
                        )
                    }
                }
            }

            val toInsert = mutableListOf<PersistedPatientIdentityLinkEntity>()
            val existingSelf = dao.findActiveLinkByTypeAndTargetKey(
                linkedIdentityType = PatientIdentityLinkType.SUBJECT_SELF.name,
                linkedIdentityKeyHmac = subjectHmac
            )
            if (existingSelf == null) {
                toInsert.add(
                    encryptAndBuildIdentityLinkEntity(
                        linkUuid = PersistedPatientIdentityLinkEntity.generateNewLinkUuid(),
                        patientSubjectUuid = cleanSubjectUuid,
                        patientSubjectHmac = subjectHmac,
                        linkedIdentityType = PatientIdentityLinkType.SUBJECT_SELF,
                        linkedIdentityKeyHmac = subjectHmac,
                        linkedCredEvaluationUuid = "",
                        linkStatus = PatientIdentityLinkStatus.ACTIVE,
                        linkReasonCode = PatientIdentityLinkReason.EXPLICIT_HISTORICAL_CONTROL_LINK_CONFIRMED,
                        supersededByLinkUuid = null,
                        createdAtEpochMillis = now,
                        updatedAtEpochMillis = now,
                        monotonicRevision = 1L,
                        maskedDniOrNull = null,
                        patientAliasSnapshot = patientAliasSnapshot,
                        birthDateSnapshot = birthDateSnapshot,
                        professionalIdentifierOrRole = professionalIdentifierOrRole,
                        confirmationActionDescription = "$confirmationDescription (raíz SUBJECT_SELF)",
                        revocationNote = null
                    )
                )
            }

            val newLinkUuid = PersistedPatientIdentityLinkEntity.generateNewLinkUuid()
            toInsert.add(
                encryptAndBuildIdentityLinkEntity(
                    linkUuid = newLinkUuid,
                    patientSubjectUuid = cleanSubjectUuid,
                    patientSubjectHmac = subjectHmac,
                    linkedIdentityType = PatientIdentityLinkType.CRED_CONTROL_UUID,
                    linkedIdentityKeyHmac = targetCredKeyHmac,
                    linkedCredEvaluationUuid = cleanTargetCred,
                    linkStatus = PatientIdentityLinkStatus.ACTIVE,
                    linkReasonCode = PatientIdentityLinkReason.EXPLICIT_HISTORICAL_CONTROL_LINK_CONFIRMED,
                    supersededByLinkUuid = null,
                    createdAtEpochMillis = now,
                    updatedAtEpochMillis = now,
                    monotonicRevision = 1L,
                    maskedDniOrNull = null,
                    patientAliasSnapshot = patientAliasSnapshot,
                    birthDateSnapshot = birthDateSnapshot,
                    professionalIdentifierOrRole = professionalIdentifierOrRole,
                    confirmationActionDescription = confirmationDescription,
                    revocationNote = null
                )
            )

            dao.insertMultipleLinksAtomically(toInsert)
            PatientIdentityLinkOperationResult.Success(
                linkUuid = newLinkUuid,
                patientSubjectHmac = subjectHmac,
                linkedIdentityType = PatientIdentityLinkType.CRED_CONTROL_UUID,
                linkStatus = PatientIdentityLinkStatus.ACTIVE,
                message = "Control histórico $cleanTargetCred vinculado explícitamente con registro de auditoría cifrado."
            )
        } catch (conflict: SQLiteConstraintException) {
            mapConstraintExceptionToOperationResult(
                dao = dao,
                linkedIdentityType = PatientIdentityLinkType.CRED_CONTROL_UUID,
                cleanCredUuid = cleanTargetCred,
                cleanDni = "",
                cause = conflict
            )
        } catch (t: Throwable) {
            PatientIdentityLinkOperationResult.Failure(
                reason = "Error al vincular explícitamente el control histórico: ${t.message ?: t::class.simpleName}",
                cause = t
            )
        }
    }

    /**
     * Revoca explícitamente un vínculo de identidad erróneo (`REVOKED_BY_CORRECTION`),
     * liberando sus claves de exclusividad (`NULL`) para permitir una reasociación posterior válida,
     * sin eliminar registros clínicos ni borrar la fila de auditoría.
     */
    suspend fun revokeIdentityLinkByCorrection(
        linkUuid: String,
        revocationNote: String,
        professionalIdentifierOrRole: String = PatientIdentityLinkAuditPayload.DEFAULT_LOCAL_PROFESSIONAL_ROLE
    ): PatientIdentityLinkOperationResult = identityLinkMutex.withLock {
        val dao = patientIdentityLinkDao
            ?: return@withLock PatientIdentityLinkOperationResult.Failure(
                reason = "El DAO de asociaciones de identidad estable (Room v3) no está inicializado."
            )

        val cleanLinkUuid = linkUuid.trim()
        val cleanNote = revocationNote.trim()
        if (cleanLinkUuid.isEmpty()) {
            return@withLock PatientIdentityLinkOperationResult.ValidationError(
                "Debe indicar el linkUuid del vínculo a revocar."
            )
        }
        if (cleanNote.isEmpty()) {
            return@withLock PatientIdentityLinkOperationResult.ValidationError(
                "Toda revocación por corrección requiere un motivo documentado no vacío."
            )
        }

        return@withLock try {
            val existing = dao.getByLinkUuid(cleanLinkUuid)
                ?: return@withLock PatientIdentityLinkOperationResult.ValidationError(
                    "No existe el vínculo de identidad $cleanLinkUuid."
                )
            if (existing.linkedIdentityType == PatientIdentityLinkType.SUBJECT_SELF.name) {
                return@withLock PatientIdentityLinkOperationResult.ValidationError(
                    "No se puede revocar directamente la raíz SUBJECT_SELF del paciente."
                )
            }
            if (existing.linkStatus == PatientIdentityLinkStatus.REVOKED_BY_CORRECTION.name) {
                return@withLock PatientIdentityLinkOperationResult.Success(
                    linkUuid = existing.linkUuid,
                    patientSubjectHmac = existing.patientSubjectHmac,
                    linkedIdentityType = PatientIdentityLinkType.valueOf(existing.linkedIdentityType),
                    linkStatus = PatientIdentityLinkStatus.REVOKED_BY_CORRECTION,
                    revokedPreviousLinkUuids = listOf(existing.linkUuid),
                    message = "El vínculo ya se encontraba revocado por corrección."
                )
            }

            val decoded = decryptAndVerifyIdentityLink(existing)
            val now = clockEpochMillis()
            val revokedEntity = encryptAndBuildIdentityLinkEntity(
                linkUuid = existing.linkUuid,
                patientSubjectUuid = decoded.metadata.patientSubjectUuid,
                patientSubjectHmac = existing.patientSubjectHmac,
                linkedIdentityType = decoded.linkedIdentityType,
                linkedIdentityKeyHmac = existing.linkedIdentityKeyHmac,
                linkedCredEvaluationUuid = existing.linkedCredEvaluationUuid,
                linkStatus = PatientIdentityLinkStatus.REVOKED_BY_CORRECTION,
                linkReasonCode = PatientIdentityLinkReason.EXPLICIT_LINK_REVOCATION_CORRECTION,
                supersededByLinkUuid = existing.supersededByLinkUuid,
                createdAtEpochMillis = existing.createdAtEpochMillis,
                updatedAtEpochMillis = maxOf(now, existing.updatedAtEpochMillis + 1L),
                monotonicRevision = existing.monotonicRevision + 1L,
                maskedDniOrNull = decoded.metadata.maskedDniOrNull,
                patientAliasSnapshot = decoded.metadata.patientAliasSnapshot,
                birthDateSnapshot = decoded.metadata.birthDateSnapshot,
                professionalIdentifierOrRole = professionalIdentifierOrRole,
                confirmationActionDescription = "Revocación explícita de vínculo por corrección clínica",
                revocationNote = cleanNote
            )

            val revokedOk = dao.revokeLinkAtomically(revokedEntity)
            if (!revokedOk) {
                return@withLock PatientIdentityLinkOperationResult.Failure(
                    reason = "No fue posible confirmar la revocación atómica del vínculo $cleanLinkUuid."
                )
            }

            PatientIdentityLinkOperationResult.Success(
                linkUuid = existing.linkUuid,
                patientSubjectHmac = existing.patientSubjectHmac,
                linkedIdentityType = decoded.linkedIdentityType,
                linkStatus = PatientIdentityLinkStatus.REVOKED_BY_CORRECTION,
                revokedPreviousLinkUuids = listOf(existing.linkUuid),
                message = "Vínculo $cleanLinkUuid revocado por corrección y conservado en auditoría."
            )
        } catch (t: Throwable) {
            PatientIdentityLinkOperationResult.Failure(
                reason = "Error al revocar el vínculo de identidad $cleanLinkUuid: ${t.message ?: t::class.simpleName}",
                cause = t
            )
        }
    }

    /**
     * Consulta si un DNI de 8 dígitos pertenece activamente a algún paciente registrado.
     */
    suspend fun findActiveDniLinkRecord(dniTrimmed: String): DecryptedPatientIdentityLinkRecord? {
        val dao = patientIdentityLinkDao ?: return null
        val cleanDni = dniTrimmed.trim()
        if (!isValidPeruvianDni(cleanDni)) return null
        val entity = try {
            dao.findActiveLinkByTypeAndTargetKey(
                linkedIdentityType = PatientIdentityLinkType.DOCUMENT_DNI.name,
                linkedIdentityKeyHmac = computeDniIdentityHmac(cleanDni)
            )
        } catch (_: Throwable) {
            null
        } ?: return null
        return try {
            decryptAndVerifyIdentityLink(entity)
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Consulta el vínculo activo asociado a un `evaluationUuid` de control CRED específico.
     */
    suspend fun findActiveLinkByCredEvaluationUuid(
        credEvaluationUuid: String
    ): DecryptedPatientIdentityLinkRecord? {
        val dao = patientIdentityLinkDao ?: return null
        val cleanCred = credEvaluationUuid.trim()
        if (cleanCred.isEmpty()) return null
        val entity = try {
            dao.findActiveLinkByCredEvaluationUuid(cleanCred)
        } catch (_: Throwable) {
            null
        } ?: return null
        return try {
            decryptAndVerifyIdentityLink(entity)
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Lista todos los vínculos de identidad (activos y opcionalmente revocados) de un paciente,
     * descifrando y verificando el AAD diferenciado por columna y el hash SHA-256 de cada fila.
     */
    suspend fun listIdentityLinksForSubject(
        patientSubjectUuid: String,
        includeRevoked: Boolean = true
    ): List<DecryptedPatientIdentityLinkRecord> {
        val dao = patientIdentityLinkDao ?: return emptyList()
        val cleanSubject = patientSubjectUuid.trim()
        if (!PatientSubjectIdGenerator.isValidPatientSubjectUuid(cleanSubject)) return emptyList()
        val subjectHmac = computePatientSubjectHmac(cleanSubject)
        val rows = try {
            if (includeRevoked) {
                dao.listAllLinksForSubjectIncludingRevoked(subjectHmac)
            } else {
                dao.listActiveLinksForSubject(subjectHmac)
            }
        } catch (_: Throwable) {
            emptyList()
        }
        return rows.mapNotNull { row ->
            try {
                decryptAndVerifyIdentityLink(row)
            } catch (_: Throwable) {
                null
            }
        }
    }

    /**
     * Descifra y verifica criptográficamente una fila de `persisted_patient_identity_links`
     * usando AAD diferenciado por tabla/fila/columna (`encrypted_link_metadata` vs.
     * `encrypted_confirmation_audit`) y resumen `SHA-256`.
     */
    fun decryptAndVerifyIdentityLink(
        entity: PersistedPatientIdentityLinkEntity
    ): DecryptedPatientIdentityLinkRecord {
        val metadataAad = CredEdiCryptoManager.buildFieldScopedAad(
            tableName = PersistedPatientIdentityLinkEntity.TABLE_NAME,
            recordPrimaryKey = entity.linkUuid,
            columnName = PersistedPatientIdentityLinkEntity.COL_ENCRYPTED_LINK_METADATA
        )
        val auditAad = CredEdiCryptoManager.buildFieldScopedAad(
            tableName = PersistedPatientIdentityLinkEntity.TABLE_NAME,
            recordPrimaryKey = entity.linkUuid,
            columnName = PersistedPatientIdentityLinkEntity.COL_ENCRYPTED_CONFIRMATION_AUDIT
        )

        val metadataJson = String(
            cipherProvider.decrypt(entity.encryptedLinkMetadata, metadataAad),
            StandardCharsets.UTF_8
        )
        val auditJson = String(
            cipherProvider.decrypt(entity.encryptedConfirmationAudit, auditAad),
            StandardCharsets.UTF_8
        )
        val actualSha256 = CredEdiCryptoManager.sha256Hex("$metadataJson|$auditJson")
        if (!actualSha256.equals(entity.plaintextSha256, ignoreCase = true)) {
            throw ClinicalSnapshotSerializationException(
                "Discrepancia de integridad SHA-256 en el vínculo de identidad ${entity.linkUuid}."
            )
        }

        val metadata = PatientIdentityLinkMetadataPayload.fromJsonString(metadataJson)
        val audit = PatientIdentityLinkAuditPayload.fromJsonString(auditJson)
        val parsedType = PatientIdentityLinkType.entries.firstOrNull { it.name == entity.linkedIdentityType }
            ?: throw ClinicalSnapshotSerializationException("linked_identity_type inválido: '${entity.linkedIdentityType}'.")
        val parsedStatus = PatientIdentityLinkStatus.entries.firstOrNull { it.name == entity.linkStatus }
            ?: throw ClinicalSnapshotSerializationException("link_status inválido: '${entity.linkStatus}'.")
        val parsedReason = PatientIdentityLinkReason.entries.firstOrNull { it.name == entity.linkReasonCode }
            ?: throw ClinicalSnapshotSerializationException("link_reason_code inválido: '${entity.linkReasonCode}'.")

        val expectedSubjectHmac = computePatientSubjectHmac(metadata.patientSubjectUuid)
        if (expectedSubjectHmac != entity.patientSubjectHmac) {
            throw ClinicalSnapshotSerializationException(
                "Discrepancia de patient_subject_hmac en el vínculo ${entity.linkUuid}."
            )
        }
        if (metadata.linkedIdentityType != parsedType) {
            throw ClinicalSnapshotSerializationException(
                "Discrepancia de linked_identity_type en metadatos cifrados del vínculo ${entity.linkUuid}."
            )
        }
        if (metadata.linkedCredEvaluationUuid != entity.linkedCredEvaluationUuid) {
            throw ClinicalSnapshotSerializationException(
                "Discrepancia de linked_cred_evaluation_uuid en el vínculo ${entity.linkUuid}."
            )
        }

        return DecryptedPatientIdentityLinkRecord(
            linkUuid = entity.linkUuid,
            patientSubjectHmac = entity.patientSubjectHmac,
            linkedIdentityType = parsedType,
            linkedIdentityKeyHmac = entity.linkedIdentityKeyHmac,
            linkedCredEvaluationUuid = entity.linkedCredEvaluationUuid,
            linkStatus = parsedStatus,
            linkReasonCode = parsedReason,
            supersededByLinkUuid = entity.supersededByLinkUuid,
            createdAtEpochMillis = entity.createdAtEpochMillis,
            updatedAtEpochMillis = entity.updatedAtEpochMillis,
            monotonicRevision = entity.monotonicRevision,
            metadata = metadata,
            audit = audit
        )
    }

    internal fun encryptAndBuildIdentityLinkEntityInternal(
        linkUuid: String,
        patientSubjectUuid: String,
        patientSubjectHmac: String,
        linkedIdentityType: PatientIdentityLinkType,
        linkedIdentityKeyHmac: String,
        linkedCredEvaluationUuid: String,
        linkStatus: PatientIdentityLinkStatus,
        linkReasonCode: PatientIdentityLinkReason,
        supersededByLinkUuid: String?,
        createdAtEpochMillis: Long,
        updatedAtEpochMillis: Long,
        monotonicRevision: Long,
        maskedDniOrNull: String?,
        patientAliasSnapshot: String,
        birthDateSnapshot: String,
        professionalIdentifierOrRole: String,
        confirmationActionDescription: String,
        revocationNote: String?
    ): PersistedPatientIdentityLinkEntity = encryptAndBuildIdentityLinkEntity(
        linkUuid = linkUuid,
        patientSubjectUuid = patientSubjectUuid,
        patientSubjectHmac = patientSubjectHmac,
        linkedIdentityType = linkedIdentityType,
        linkedIdentityKeyHmac = linkedIdentityKeyHmac,
        linkedCredEvaluationUuid = linkedCredEvaluationUuid,
        linkStatus = linkStatus,
        linkReasonCode = linkReasonCode,
        supersededByLinkUuid = supersededByLinkUuid,
        createdAtEpochMillis = createdAtEpochMillis,
        updatedAtEpochMillis = updatedAtEpochMillis,
        monotonicRevision = monotonicRevision,
        maskedDniOrNull = maskedDniOrNull,
        patientAliasSnapshot = patientAliasSnapshot,
        birthDateSnapshot = birthDateSnapshot,
        professionalIdentifierOrRole = professionalIdentifierOrRole,
        confirmationActionDescription = confirmationActionDescription,
        revocationNote = revocationNote
    )

    private fun encryptAndBuildIdentityLinkEntity(
        linkUuid: String,
        patientSubjectUuid: String,
        patientSubjectHmac: String,
        linkedIdentityType: PatientIdentityLinkType,
        linkedIdentityKeyHmac: String,
        linkedCredEvaluationUuid: String,
        linkStatus: PatientIdentityLinkStatus,
        linkReasonCode: PatientIdentityLinkReason,
        supersededByLinkUuid: String?,
        createdAtEpochMillis: Long,
        updatedAtEpochMillis: Long,
        monotonicRevision: Long,
        maskedDniOrNull: String?,
        patientAliasSnapshot: String,
        birthDateSnapshot: String,
        professionalIdentifierOrRole: String,
        confirmationActionDescription: String,
        revocationNote: String?
    ): PersistedPatientIdentityLinkEntity {
        val canonicalCredUuid = if (linkedIdentityType == PatientIdentityLinkType.CRED_CONTROL_UUID) {
            linkedCredEvaluationUuid.trim()
        } else {
            ""
        }
        val activeTargetKey = if (linkStatus == PatientIdentityLinkStatus.ACTIVE) {
            PersistedPatientIdentityLinkEntity.buildActiveTargetExclusivityKey(
                linkedIdentityType = linkedIdentityType,
                linkedIdentityKeyHmac = linkedIdentityKeyHmac
            )
        } else {
            null
        }
        val activeCredKey = if (linkStatus == PatientIdentityLinkStatus.ACTIVE) {
            PersistedPatientIdentityLinkEntity.buildActiveCredEvalExclusivityKey(
                linkedIdentityType = linkedIdentityType,
                linkedCredEvaluationUuid = canonicalCredUuid
            )
        } else {
            null
        }

        val metadata = PatientIdentityLinkMetadataPayload(
            patientSubjectUuid = patientSubjectUuid,
            linkedIdentityType = linkedIdentityType,
            linkedCredEvaluationUuid = canonicalCredUuid,
            maskedDniOrNull = maskedDniOrNull,
            patientAliasSnapshot = patientAliasSnapshot,
            birthDateSnapshot = birthDateSnapshot
        )
        val audit = PatientIdentityLinkAuditPayload(
            confirmationUuid = "CONF_${UUID.randomUUID()}",
            confirmedAtEpochMillis = updatedAtEpochMillis,
            professionalIdentifierOrRole = professionalIdentifierOrRole.trim()
                .ifEmpty { PatientIdentityLinkAuditPayload.DEFAULT_LOCAL_PROFESSIONAL_ROLE },
            linkReasonCode = linkReasonCode,
            confirmationActionDescription = confirmationActionDescription,
            revocationNote = revocationNote
        )

        val metadataJson = metadata.toJsonString()
        val auditJson = audit.toJsonString()
        val plaintextSha256 = CredEdiCryptoManager.sha256Hex("$metadataJson|$auditJson")

        val metadataAad = CredEdiCryptoManager.buildFieldScopedAad(
            tableName = PersistedPatientIdentityLinkEntity.TABLE_NAME,
            recordPrimaryKey = linkUuid,
            columnName = PersistedPatientIdentityLinkEntity.COL_ENCRYPTED_LINK_METADATA
        )
        val auditAad = CredEdiCryptoManager.buildFieldScopedAad(
            tableName = PersistedPatientIdentityLinkEntity.TABLE_NAME,
            recordPrimaryKey = linkUuid,
            columnName = PersistedPatientIdentityLinkEntity.COL_ENCRYPTED_CONFIRMATION_AUDIT
        )

        val encryptedMetadata = cipherProvider.encrypt(
            plaintext = metadataJson.toByteArray(StandardCharsets.UTF_8),
            associatedData = metadataAad
        )
        val encryptedAudit = cipherProvider.encrypt(
            plaintext = auditJson.toByteArray(StandardCharsets.UTF_8),
            associatedData = auditAad
        )

        return PersistedPatientIdentityLinkEntity(
            linkUuid = linkUuid,
            patientSubjectHmac = patientSubjectHmac,
            linkedIdentityType = linkedIdentityType.name,
            linkedIdentityKeyHmac = linkedIdentityKeyHmac,
            linkedCredEvaluationUuid = canonicalCredUuid,
            linkStatus = linkStatus.name,
            linkReasonCode = linkReasonCode.name,
            activeTargetExclusivityKey = activeTargetKey,
            activeCredEvalExclusivityKey = activeCredKey,
            supersededByLinkUuid = supersededByLinkUuid,
            createdAtEpochMillis = createdAtEpochMillis,
            updatedAtEpochMillis = updatedAtEpochMillis,
            monotonicRevision = monotonicRevision,
            encryptedLinkMetadata = encryptedMetadata,
            encryptedConfirmationAudit = encryptedAudit,
            plaintextSha256 = plaintextSha256
        )
    }

    private suspend fun mapConstraintExceptionToOperationResult(
        dao: PatientIdentityLinkDao,
        linkedIdentityType: PatientIdentityLinkType,
        cleanCredUuid: String,
        cleanDni: String,
        cause: SQLiteConstraintException
    ): PatientIdentityLinkOperationResult {
        val conflicting = try {
            when {
                isValidPeruvianDni(cleanDni) -> dao.findActiveLinkByTypeAndTargetKey(
                    linkedIdentityType = PatientIdentityLinkType.DOCUMENT_DNI.name,
                    linkedIdentityKeyHmac = computeDniIdentityHmac(cleanDni)
                )
                cleanCredUuid.isNotEmpty() -> dao.findActiveLinkByCredEvaluationUuid(cleanCredUuid)
                else -> null
            }
        } catch (_: Throwable) {
            null
        }
        return if (conflicting != null) {
            PatientIdentityLinkOperationResult.ConflictAlreadyAssignedToAnotherPatient(
                conflictingOwnerSubjectHmac = conflicting.patientSubjectHmac,
                conflictingLinkUuid = conflicting.linkUuid,
                linkedIdentityType = PatientIdentityLinkType.entries.firstOrNull {
                    it.name == conflicting.linkedIdentityType
                } ?: linkedIdentityType,
                message = "Restricción SQL de exclusividad: la clave de identidad ya pertenece activamente a otro paciente."
            )
        } else {
            PatientIdentityLinkOperationResult.Failure(
                reason = "Restricción SQL de integridad de identidad rechazada: ${cause.message ?: "SQLiteConstraintException"}",
                cause = cause
            )
        }
    }

    private suspend fun queryHuancaEntitiesByResolvedGraph(
        dao: HuancaEvaluationDao,
        graph: ResolvedPatientIdentityGraph
    ): List<PersistedHuancaEvaluationEntity> {
        val credList = graph.activeCredEvaluationUuids.toList().ifEmpty { listOf("__NO_CRED_MATCH__") }
        val hmacList = graph.activeIdentityHmacs.toList().ifEmpty { listOf("__NO_HMAC_MATCH__") }
        return dao.listByVerifiedIdentityGraphOrderedByUpdatedDesc(
            linkedCredEvaluationUuids = credList,
            patientIdentityHmacs = hmacList
        )
    }

    private suspend fun matchesResolvedPatientIdentityGraph(
        summary: SavedHuancaEvaluationSummary,
        graph: ResolvedPatientIdentityGraph,
        activeCredEvaluationUuid: String,
        activeDniTrimmed: String
    ): Boolean {
        val summaryCredUuid = summary.linkedCredEvaluationUuid.trim()
        val summaryDni = summary.patientIdentification.dniTrimmed
        val hasActiveValidDni = isValidPeruvianDni(activeDniTrimmed)
        val hasSummaryValidDni = isValidPeruvianDni(summaryDni)

        // Salvaguarda SQL v3: si el control del resumen está asignado activamente a OTRO sujeto, rechazar siempre
        val linkDao = patientIdentityLinkDao
        if (linkDao != null && graph.resolvedSubjectHmac != null && summaryCredUuid.isNotEmpty()) {
            val activeOwnerOfSummaryCred = try {
                linkDao.findActiveLinkByCredEvaluationUuid(summaryCredUuid)
            } catch (_: Throwable) {
                null
            }
            if (activeOwnerOfSummaryCred != null &&
                activeOwnerOfSummaryCred.patientSubjectHmac != graph.resolvedSubjectHmac
            ) {
                return false
            }
        }

        // 1. Coincidencia directa mediante grafo verificado por sujeto estable en Room v3
        if (graph.resolvedSubjectHmac != null &&
            summaryCredUuid.isNotEmpty() &&
            summaryCredUuid in graph.activeCredEvaluationUuids
        ) {
            return true
        }

        // 2. Si ambos tienen DNI válido de 8 dígitos y difieren (sin pertenencia verificada al mismo sujeto), aislar
        if (hasActiveValidDni && hasSummaryValidDni && activeDniTrimmed != summaryDni) {
            return false
        }

        // 3. Coincidencia por mismo episodio CRED/EDI
        if (activeCredEvaluationUuid.isNotEmpty() && summaryCredUuid == activeCredEvaluationUuid) {
            return true
        }

        // 4. Coincidencia por mismo DNI verificado de 8 dígitos (retrocompatibilidad Room v2)
        if (hasActiveValidDni && hasSummaryValidDni && activeDniTrimmed == summaryDni) {
            return true
        }

        // 5. Coincidencia por HMAC activo en el grafo verificado (p. ej. registros v2 con DNI que ahora pertenece al sujeto)
        if (graph.resolvedSubjectHmac != null &&
            summary.patientIdentityHmac in graph.activeIdentityHmacs
        ) {
            return true
        }

        return false
    }

    private fun decryptAndValidateHuancaEntity(
        entity: PersistedHuancaEvaluationEntity
    ): LoadHuancaEvaluationResult {
        val huancaUuid = entity.huancaEvaluationUuid
        val aadBytes = huancaUuid.toByteArray(StandardCharsets.UTF_8)
        return try {
            val summary = decryptHuancaSummaryOnly(entity)
            val decryptedPayloadBytes = cipherProvider.decrypt(
                ciphertextPayload = entity.encryptedClinicalPayload,
                associatedData = aadBytes
            )
            val payloadJson = String(decryptedPayloadBytes, StandardCharsets.UTF_8)
            val actualSha256 = CredEdiCryptoManager.sha256Hex(payloadJson)
            if (!actualSha256.equals(entity.plaintextSha256, ignoreCase = true)) {
                return LoadHuancaEvaluationResult.CorruptedOrUnreadable(
                    huancaEvaluationUuid = huancaUuid,
                    reason = "Discrepancia de integridad SHA-256 en el snapshot de Huanca Test $huancaUuid."
                )
            }
            val (decodedSession, capturedContext) = HuancaClinicalSnapshotCodec.decodeHuancaSessionFromJson(
                jsonString = payloadJson,
                expectedHuancaUuid = huancaUuid
            )
            val restoredSession = decodedSession.copy(
                persistenceStatus = summary.status,
                isReadOnlyConsultationMode = summary.isReadOnlyFinalized,
                isRoomPersistenceEnabled = true,
                lastSavedAtEpochMillis = summary.updatedAtEpochMillis,
                lastPersistedRevision = summary.monotonicRevision,
                wasRestoredFromPersistence = true,
                persistenceRecoveryErrorMessage = null,
                capturedContext = capturedContext
            )
            LoadHuancaEvaluationResult.Success(
                RestoredHuancaEvaluationRecord(
                    summary = summary,
                    restoredSessionState = restoredSession,
                    capturedContext = capturedContext,
                    plaintextSha256 = actualSha256
                )
            )
        } catch (t: Throwable) {
            LoadHuancaEvaluationResult.CorruptedOrUnreadable(
                huancaEvaluationUuid = huancaUuid,
                reason = "No fue posible descifrar o validar la evaluación Huanca $huancaUuid: ${t.message ?: t::class.simpleName}",
                cause = t
            )
        }
    }

    private fun decryptHuancaSummaryOnly(
        entity: PersistedHuancaEvaluationEntity
    ): SavedHuancaEvaluationSummary {
        val huancaUuid = entity.huancaEvaluationUuid
        val aadBytes = huancaUuid.toByteArray(StandardCharsets.UTF_8)
        val decryptedHeaderBytes = cipherProvider.decrypt(
            ciphertextPayload = entity.encryptedPatientHeader,
            associatedData = aadBytes
        )
        val headerJson = String(decryptedHeaderBytes, StandardCharsets.UTF_8)
        val decodedHeader = HuancaClinicalSnapshotCodec.decodeHuancaPatientHeaderFromJson(headerJson)
        if (decodedHeader.huancaEvaluationUuid != huancaUuid) {
            throw ClinicalSnapshotSerializationException(
                "Discrepancia de huancaEvaluationUuid en encabezado descifrado: '${decodedHeader.huancaEvaluationUuid}' != '$huancaUuid'"
            )
        }
        val parsedStatus = HuancaPersistenceStatus.entries.firstOrNull {
            it.name == entity.status
        } ?: HuancaPersistenceStatus.DRAFT

        return SavedHuancaEvaluationSummary(
            huancaEvaluationUuid = huancaUuid,
            linkedCredEvaluationUuid = decodedHeader.linkedCredEvaluationUuid,
            patientIdentityHmac = entity.patientIdentityHmac,
            status = parsedStatus,
            isActiveDraft = entity.isActiveDraft,
            patientIdentification = decodedHeader.patientIdentification,
            sexo = decodedHeader.sexo,
            fechaNacimiento = decodedHeader.fechaNacimiento,
            fechaEvaluacion = decodedHeader.fechaEvaluacion,
            esPrematuro = decodedHeader.esPrematuro,
            egSemanas = decodedHeader.egSemanas,
            egDias = decodedHeader.egDias,
            ediEgRegistrada = decodedHeader.ediEgRegistrada,
            ediBirthMaturityCondition = decodedHeader.ediBirthMaturityCondition,
            chronologicalAgeLabel = decodedHeader.chronologicalAgeLabel,
            correctedAgeLabel = decodedHeader.correctedAgeLabel,
            effectiveAgeLabel = decodedHeader.effectiveAgeLabel,
            pautaAgeColumnCode = decodedHeader.pautaAgeColumnCode,
            pautaDisplayLabel = decodedHeader.pautaDisplayLabel,
            pautaStatusCategoryName = decodedHeader.pautaStatusCategoryName,
            pautaStatusTitle = decodedHeader.pautaStatusTitle,
            evaluatedMilestonesCount = decodedHeader.evaluatedMilestonesCount,
            applicableMilestonesCount = decodedHeader.applicableMilestonesCount,
            achievedMilestonesCount = decodedHeader.achievedMilestonesCount,
            notAchievedMilestonesCount = decodedHeader.notAchievedMilestonesCount,
            pendingMilestonesCount = decodedHeader.pendingMilestonesCount,
            hasInitialQuestionsAlert = decodedHeader.hasInitialQuestionsAlert,
            createdAtEpochMillis = entity.createdAtEpochMillis,
            updatedAtEpochMillis = entity.updatedAtEpochMillis,
            monotonicRevision = entity.monotonicRevision
        )
    }

    private fun decryptAndValidateEntity(entity: PersistedEvaluationEntity): LoadEvaluationResult {
        val uuid = entity.evaluationUuid
        val aadBytes = uuid.toByteArray(StandardCharsets.UTF_8)
        return try {
            val summary = decryptSummaryOnly(entity)
            val decryptedPayloadBytes = cipherProvider.decrypt(
                ciphertextPayload = entity.encryptedClinicalPayload,
                associatedData = aadBytes
            )
            val payloadJson = String(decryptedPayloadBytes, StandardCharsets.UTF_8)
            val actualSha256 = CredEdiCryptoManager.sha256Hex(payloadJson)
            if (!actualSha256.equals(entity.plaintextSha256, ignoreCase = true)) {
                return LoadEvaluationResult.CorruptedOrUnreadable(
                    evaluationUuid = uuid,
                    reason = "Discrepancia de integridad SHA-256 en el snapshot clínico de $uuid."
                )
            }
            val restoredState = CredEdiClinicalSnapshotCodec.decodeStateFromJson(
                jsonString = payloadJson,
                expectedEvaluationUuid = uuid
            )
            LoadEvaluationResult.Success(
                RestoredEvaluationRecord(
                    summary = summary,
                    restoredUiState = restoredState,
                    plaintextSha256 = actualSha256
                )
            )
        } catch (t: Throwable) {
            LoadEvaluationResult.CorruptedOrUnreadable(
                evaluationUuid = uuid,
                reason = "No fue posible descifrar o validar la evaluación $uuid: ${t.message ?: t::class.simpleName}",
                cause = t
            )
        }
    }

    private fun decryptSummaryOnly(entity: PersistedEvaluationEntity): SavedEvaluationSummary {
        val uuid = entity.evaluationUuid
        val aadBytes = uuid.toByteArray(StandardCharsets.UTF_8)
        val decryptedHeaderBytes = cipherProvider.decrypt(
            ciphertextPayload = entity.encryptedPatientHeader,
            associatedData = aadBytes
        )
        val headerJson = String(decryptedHeaderBytes, StandardCharsets.UTF_8)
        val decodedHeader = CredEdiClinicalSnapshotCodec.decodePatientHeaderFromJson(headerJson)
        if (decodedHeader.evaluationUuid != uuid) {
            throw ClinicalSnapshotSerializationException(
                "Discrepancia de evaluationUuid en encabezado descifrado: '${decodedHeader.evaluationUuid}' != '$uuid'"
            )
        }
        val parsedStatus = EvaluationPersistenceStatus.entries.firstOrNull {
            it.name == entity.status
        } ?: EvaluationPersistenceStatus.INCOMPLETE

        return SavedEvaluationSummary(
            evaluationUuid = uuid,
            status = parsedStatus,
            isActiveDraft = entity.isActiveDraft,
            patientIdentification = decodedHeader.patientIdentification,
            sexo = decodedHeader.sexo,
            fechaNacimiento = decodedHeader.fechaNacimiento,
            fechaEvaluacion = decodedHeader.fechaEvaluacion,
            esPrematuro = decodedHeader.esPrematuro,
            egSemanas = decodedHeader.egSemanas,
            egDias = decodedHeader.egDias,
            ediEgRegistrada = decodedHeader.ediEgRegistrada,
            ediBirthMaturityCondition = decodedHeader.ediBirthMaturityCondition,
            effectiveAgeLabel = decodedHeader.effectiveAgeLabel,
            activeGroupNumber = entity.activeGroupNumber,
            activeGroupCode = decodedHeader.activeGroupCode,
            activeGroupTitle = decodedHeader.activeGroupTitle,
            semaphoreCode = entity.semaphoreCode,
            semaphoreLabel = decodedHeader.semaphoreLabel,
            isDefinitiveSemaphore = entity.isDefinitiveSemaphore,
            answeredMandatoryCount = entity.answeredMandatoryCount,
            totalMandatoryCount = entity.totalMandatoryCount,
            hasPriorityCriticalWarning = entity.hasPriorityCriticalWarning,
            anthropometrySummaryLabel = decodedHeader.anthropometrySummaryLabel,
            createdAtEpochMillis = entity.createdAtEpochMillis,
            updatedAtEpochMillis = entity.updatedAtEpochMillis,
            monotonicRevision = entity.monotonicRevision
        )
    }

    internal fun decryptHuancaSummaryOnlyInternal(
        entity: PersistedHuancaEvaluationEntity
    ): SavedHuancaEvaluationSummary = decryptHuancaSummaryOnly(entity)

    internal fun decryptSummaryOnlyInternal(
        entity: PersistedEvaluationEntity
    ): SavedEvaluationSummary = decryptSummaryOnly(entity)

    // =========================================================================
    // ROOM v4 — LOTE 2:
    // REPOSITORIO TRANSACCIONAL DE FICHA MAESTRA DEL PACIENTE (`persisted_patients`),
    // BACKFILL CONTROLADO ROOM v3 E HISTORIAL CLÍNICO FILTRADO POR PACIENTE
    // =========================================================================

    suspend fun createPatientMaster(
        request: CreatePatientMasterRequest
    ): PatientMasterOperationResult = patientMasterDelegate.createPatientMaster(request)

    suspend fun getPatientMasterBySubjectUuid(
        patientSubjectUuid: String
    ): PatientMasterLoadResult = patientMasterDelegate.getPatientMasterBySubjectUuid(patientSubjectUuid)

    suspend fun getActivePatientMaster(): ActivePatientLookupResult =
        patientMasterDelegate.getActivePatientMaster()

    fun observeActivePatientMaster(): Flow<ActivePatientLookupResult> =
        patientMasterDelegate.observeActivePatientMaster()

    suspend fun listRegisteredPatientMasters(
        includeArchived: Boolean = false
    ): List<PatientMasterRecord> = patientMasterDelegate.listRegisteredPatientMasters(includeArchived)

    fun observeRegisteredPatientMasters(): Flow<List<PatientMasterRecord>> =
        patientMasterDelegate.observeRegisteredPatientMasters()

    suspend fun findPatientMasterByExactDni(
        dniTrimmed: String
    ): PatientDniMatchResult = patientMasterDelegate.findPatientMasterByExactDni(dniTrimmed)

    suspend fun updatePatientMasterGeneralData(
        request: UpdatePatientGeneralDataRequest
    ): PatientMasterOperationResult = patientMasterDelegate.updatePatientMasterGeneralData(request)

    suspend fun registerPosteriorDniOnPatientMaster(
        patientSubjectUuid: String,
        newDniTrimmed: String,
        professionalIdentifierOrRole: String = PatientIdentityLinkAuditPayload.DEFAULT_LOCAL_PROFESSIONAL_ROLE,
        confirmationDescription: String = "Registro posterior confirmado de DNI en ficha maestra"
    ): PatientMasterOperationResult = patientMasterDelegate.registerPosteriorDniOnPatientMaster(
        patientSubjectUuid = patientSubjectUuid,
        newDniTrimmed = newDniTrimmed,
        professionalIdentifierOrRole = professionalIdentifierOrRole,
        confirmationDescription = confirmationDescription
    )

    suspend fun replaceDniOnPatientMasterAtomically(
        patientSubjectUuid: String,
        correctedDniTrimmed: String,
        correctionNote: String,
        professionalIdentifierOrRole: String = PatientIdentityLinkAuditPayload.DEFAULT_LOCAL_PROFESSIONAL_ROLE
    ): PatientMasterOperationResult = patientMasterDelegate.replaceDniOnPatientMasterAtomically(
        patientSubjectUuid = patientSubjectUuid,
        correctedDniTrimmed = correctedDniTrimmed,
        correctionNote = correctionNote,
        professionalIdentifierOrRole = professionalIdentifierOrRole
    )

    suspend fun switchActivePatientMaster(
        targetSubjectUuid: String
    ): PatientMasterOperationResult = patientMasterDelegate.switchActivePatientMaster(targetSubjectUuid)

    suspend fun clearActivePatientSelection(): Boolean =
        patientMasterDelegate.clearActivePatientSelection()

    suspend fun archivePatientMaster(
        targetSubjectUuid: String
    ): PatientMasterOperationResult = patientMasterDelegate.archivePatientMaster(targetSubjectUuid)

    suspend fun backfillPatientsFromRoomV3(): RoomV3PatientBackfillReport =
        patientMasterDelegate.backfillPatientsFromRoomV3()

    suspend fun listSavedEvaluationSummariesForPatient(
        patientSubjectUuid: String
    ): List<SavedEvaluationSummary> =
        patientMasterDelegate.listSavedEvaluationSummariesForPatient(patientSubjectUuid)

    suspend fun listUnlinkedLegacyEvaluationSummaries(): List<SavedEvaluationSummary> =
        patientMasterDelegate.listUnlinkedLegacyEvaluationSummaries()

    suspend fun listFilteredEdiHistoryForPatient(
        patientSubjectUuid: String
    ): PatientFilteredEdiHistoryResult =
        patientMasterDelegate.listFilteredEdiHistoryForPatient(patientSubjectUuid)

    suspend fun listSavedHuancaSummariesForPatientMaster(
        patientSubjectUuid: String
    ): List<SavedHuancaEvaluationSummary> =
        patientMasterDelegate.listSavedHuancaSummariesForPatientMaster(patientSubjectUuid)
}
