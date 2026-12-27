package com.example.persistence

import android.database.sqlite.SQLiteConstraintException
import androidx.room.withTransaction
import com.example.model.EdiBirthMaturityCondition
import com.example.model.PatientSubjectIdGenerator
import com.example.model.SavedHuancaEvaluationSummary
import com.example.model.SexoBiologico
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.withLock
import java.security.GeneralSecurityException

/**
 * Room v4 — Lote 2:
 * Delegado transaccional interno para la gestión de la ficha maestra cifrada de pacientes
 * (`persisted_patients`), su sincronización atómica en una única transacción SQLite con
 * `persisted_patient_identity_links`, el backfill controlado e idempotente desde Room v3
 * y el filtrado estricto de historiales clínicos por identidad estable.
 */
internal class PatientMasterRepositoryDelegate(
    private val repository: CredEdiPersistenceRepository,
    private val evaluationDao: EvaluationDao,
    private val cipherProvider: CredEdiCipherProvider,
    private val clockEpochMillis: () -> Long,
    private val huancaEvaluationDaoProvider: () -> HuancaEvaluationDao?,
    private val identityLinkDaoProvider: () -> PatientIdentityLinkDao?,
    private val patientDaoProvider: () -> PatientDao?,
    private val roomDatabase: CredEdiDatabase?
) {

    private class PatientMasterRollbackException(
        val result: PatientMasterOperationResult
    ) : RuntimeException()

    private fun normalizeNameFields(
        mode: PatientNameStructureMode,
        firstNames: String,
        lastNames: String,
        legacyCombinedFullName: String
    ): Triple<String, String, String> = when (mode) {
        PatientNameStructureMode.STRUCTURED_SEPARATE ->
            Triple(firstNames.trim(), lastNames.trim(), "")
        PatientNameStructureMode.LEGACY_COMBINED_UNCONFIRMED ->
            Triple("", "", legacyCombinedFullName.trim())
    }

    private fun buildAliasSnapshotForLink(
        mode: PatientNameStructureMode,
        firstNames: String,
        lastNames: String,
        legacyCombinedFullName: String
    ): String = when (mode) {
        PatientNameStructureMode.STRUCTURED_SEPARATE ->
            listOf(firstNames.trim(), lastNames.trim()).filter { it.isNotEmpty() }.joinToString(" ")
        PatientNameStructureMode.LEGACY_COMBINED_UNCONFIRMED ->
            legacyCombinedFullName.trim()
    }

    private fun sanitizeErrorMessage(raw: String?, sensitiveDni: String = ""): String {
        val base = raw?.takeIf { it.isNotBlank() } ?: "Error interno de persistencia o cifrado"
        val cleanDni = sensitiveDni.trim()
        return if (cleanDni.isNotEmpty() && base.contains(cleanDni)) {
            base.replace(cleanDni, repository.maskDniForAuditInternal(cleanDni))
        } else {
            base
        }
    }

    private fun tryDecodeConflictingOwnerSubjectUuid(
        entity: PersistedPatientIdentityLinkEntity
    ): String? = try {
        repository.decryptAndVerifyIdentityLink(entity).metadata.patientSubjectUuid
            .trim()
            .takeIf { it.isNotEmpty() }
    } catch (_: Throwable) {
        null
    }

    internal fun decryptAndVerifyPatientEntity(
        entity: PersistedPatientEntity
    ): PatientMasterRecord {
        val payload = PersistedPatientProfileCodec.decryptAndVerifyEntity(
            entity = entity,
            cipherProvider = cipherProvider
        )
        val expectedSubjectHmac = repository.computePatientSubjectHmac(payload.patientSubjectUuid)
        if (!expectedSubjectHmac.equals(entity.patientSubjectHmac, ignoreCase = true)) {
            throw GeneralSecurityException(
                "Integridad comprometida en persisted_patients: patient_subject_hmac no coincide con el sujeto descifrado."
            )
        }
        val parsedStatus = PersistedPatientRecordStatus.entries.firstOrNull {
            it.name == entity.recordStatus
        } ?: throw GeneralSecurityException("record_status inválido en persisted_patients.")
        val parsedOrigin = PatientSourceOrigin.entries.firstOrNull {
            it.name == entity.sourceOrigin
        } ?: throw GeneralSecurityException("source_origin inválido en persisted_patients.")
        val parsedSexo = payload.sexoCode?.trim()?.takeIf { it.isNotEmpty() }?.let { code ->
            SexoBiologico.entries.firstOrNull { it.name == code }
                ?: throw GeneralSecurityException("sexoCode inválido en ficha maestra de paciente.")
        }
        val parsedMaturity = EdiBirthMaturityCondition.entries.firstOrNull {
            it.name == payload.ediBirthMaturityCondition
        } ?: EdiBirthMaturityCondition.UNSPECIFIED

        return PatientMasterRecord(
            patientSubjectUuid = payload.patientSubjectUuid,
            patientSubjectHmac = entity.patientSubjectHmac,
            recordStatus = parsedStatus,
            isActivePatient = entity.isActivePatient,
            nameStructureMode = payload.nameStructureMode,
            sourceOrigin = parsedOrigin,
            firstNames = payload.firstNames,
            lastNames = payload.lastNames,
            legacyCombinedFullName = payload.legacyCombinedFullName,
            dni = payload.dni,
            fechaNacimiento = payload.fechaNacimiento,
            sexo = parsedSexo,
            esPrematuro = payload.esPrematuro,
            egSemanas = payload.egSemanas,
            egDias = payload.egDias,
            ediBirthMaturityCondition = parsedMaturity,
            ediEgRegistrada = payload.ediEgRegistrada,
            createdAtEpochMillis = entity.createdAtEpochMillis,
            updatedAtEpochMillis = entity.updatedAtEpochMillis,
            monotonicRevision = entity.monotonicRevision,
            plaintextSha256 = entity.plaintextSha256
        )
    }

    suspend fun createPatientMaster(
        request: CreatePatientMasterRequest
    ): PatientMasterOperationResult = repository.identityLinkMutexInternal.withLock {
        val patientDao = patientDaoProvider()
        val linkDao = identityLinkDaoProvider()
        val db = roomDatabase
        if (patientDao == null || linkDao == null || db == null) {
            return@withLock PatientMasterOperationResult.Failure(
                reason = "La infraestructura transaccional Room v4 (PatientDao, PatientIdentityLinkDao y CredEdiDatabase) no está inicializada."
            )
        }

        val cleanDni = request.dni.trim()
        if (cleanDni.isNotEmpty() && !repository.isValidPeruvianDniInternal(cleanDni)) {
            return@withLock PatientMasterOperationResult.ValidationError(
                "El DNI del paciente debe tener exactamente 8 dígitos numéricos (conservando ceros a la izquierda) o quedar vacío."
            )
        }

        val subjectUuid = request.explicitSubjectUuid?.trim()?.takeIf { it.isNotEmpty() }
            ?: repository.generateNewPatientSubjectUuid()
        if (!PatientSubjectIdGenerator.isValidPatientSubjectUuid(subjectUuid)) {
            return@withLock PatientMasterOperationResult.ValidationError(
                "Identificador estable patientSubjectUuid inválido."
            )
        }

        val (cleanFirst, cleanLast, cleanLegacyCombined) = normalizeNameFields(
            mode = request.nameStructureMode,
            firstNames = request.firstNames,
            lastNames = request.lastNames,
            legacyCombinedFullName = request.legacyCombinedFullName
        )
        val cleanBirthDate = request.fechaNacimiento.trim()
        val aliasSnapshot = buildAliasSnapshotForLink(
            mode = request.nameStructureMode,
            firstNames = cleanFirst,
            lastNames = cleanLast,
            legacyCombinedFullName = cleanLegacyCombined
        )

        return@withLock try {
            val subjectHmac = repository.computePatientSubjectHmac(subjectUuid)
            val dniHmac = if (cleanDni.isNotEmpty()) repository.computeDniIdentityHmac(cleanDni) else null
            val maskedDni = if (cleanDni.isNotEmpty()) repository.maskDniForAuditInternal(cleanDni) else null

            db.withTransaction {
                if (patientDao.getBySubjectUuid(subjectUuid) != null ||
                    patientDao.getBySubjectHmac(subjectHmac) != null
                ) {
                    throw PatientMasterRollbackException(
                        PatientMasterOperationResult.ValidationError(
                            "Ya existe una ficha maestra registrada para el identificador estable especificado."
                        )
                    )
                }

                if (dniHmac != null) {
                    val conflictingDniLink = linkDao.findActiveLinkByTypeAndTargetKey(
                        linkedIdentityType = PatientIdentityLinkType.DOCUMENT_DNI.name,
                        linkedIdentityKeyHmac = dniHmac
                    )
                    if (conflictingDniLink != null && conflictingDniLink.patientSubjectHmac != subjectHmac) {
                        throw PatientMasterRollbackException(
                            PatientMasterOperationResult.ConflictDniAssignedToAnotherPatient(
                                conflictingOwnerSubjectUuid = tryDecodeConflictingOwnerSubjectUuid(conflictingDniLink),
                                conflictingOwnerSubjectHmac = conflictingDniLink.patientSubjectHmac,
                                conflictingLinkUuid = conflictingDniLink.linkUuid,
                                maskedDni = maskedDni.orEmpty(),
                                message = "El DNI ${maskedDni.orEmpty()} ya pertenece activamente a otro paciente registrado."
                            )
                        )
                    }
                }

                val now = clockEpochMillis()
                val payload = PersistedPatientProfilePayload(
                    patientSubjectUuid = subjectUuid,
                    nameStructureMode = request.nameStructureMode,
                    firstNames = cleanFirst,
                    lastNames = cleanLast,
                    legacyCombinedFullName = cleanLegacyCombined,
                    dni = cleanDni,
                    fechaNacimiento = cleanBirthDate,
                    sexoCode = request.sexo?.name,
                    esPrematuro = request.esPrematuro,
                    egSemanas = request.egSemanas,
                    egDias = request.egDias,
                    ediBirthMaturityCondition = request.ediBirthMaturityCondition.name,
                    ediEgRegistrada = request.ediEgRegistrada
                )
                val patientEntity = PersistedPatientProfileCodec.encryptToEntity(
                    payload = payload,
                    patientSubjectHmac = subjectHmac,
                    cipherProvider = cipherProvider,
                    recordStatus = PersistedPatientRecordStatus.ACTIVE,
                    isActivePatient = request.activateImmediately,
                    sourceOrigin = PatientSourceOrigin.USER_CREATED,
                    createdAtEpochMillis = now,
                    updatedAtEpochMillis = now,
                    monotonicRevision = 1L
                )

                if (request.activateImmediately) {
                    patientDao.clearActivePatientFlags()
                }
                patientDao.insertStrict(patientEntity)

                val createdLinks = mutableListOf<PersistedPatientIdentityLinkEntity>()
                val existingSelf = linkDao.findActiveLinkByTypeAndTargetKey(
                    linkedIdentityType = PatientIdentityLinkType.SUBJECT_SELF.name,
                    linkedIdentityKeyHmac = subjectHmac
                )
                if (existingSelf == null) {
                    val selfEntity = repository.encryptAndBuildIdentityLinkEntityInternal(
                        linkUuid = PersistedPatientIdentityLinkEntity.generateNewLinkUuid(),
                        patientSubjectUuid = subjectUuid,
                        patientSubjectHmac = subjectHmac,
                        linkedIdentityType = PatientIdentityLinkType.SUBJECT_SELF,
                        linkedIdentityKeyHmac = subjectHmac,
                        linkedCredEvaluationUuid = "",
                        linkStatus = PatientIdentityLinkStatus.ACTIVE,
                        linkReasonCode = PatientIdentityLinkReason.INITIAL_PATIENT_REGISTRATION,
                        supersededByLinkUuid = null,
                        createdAtEpochMillis = now,
                        updatedAtEpochMillis = now,
                        monotonicRevision = 1L,
                        maskedDniOrNull = maskedDni,
                        patientAliasSnapshot = aliasSnapshot,
                        birthDateSnapshot = cleanBirthDate,
                        professionalIdentifierOrRole = request.professionalIdentifierOrRole,
                        confirmationActionDescription = "${request.confirmationDescription} (raíz SUBJECT_SELF)",
                        revocationNote = null
                    )
                    linkDao.insertStrict(selfEntity)
                    createdLinks.add(selfEntity)
                }

                if (dniHmac != null) {
                    val existingOwnDni = linkDao.findActiveLinkByTypeAndTargetKey(
                        linkedIdentityType = PatientIdentityLinkType.DOCUMENT_DNI.name,
                        linkedIdentityKeyHmac = dniHmac
                    )
                    if (existingOwnDni == null) {
                        val dniEntity = repository.encryptAndBuildIdentityLinkEntityInternal(
                            linkUuid = PersistedPatientIdentityLinkEntity.generateNewLinkUuid(),
                            patientSubjectUuid = subjectUuid,
                            patientSubjectHmac = subjectHmac,
                            linkedIdentityType = PatientIdentityLinkType.DOCUMENT_DNI,
                            linkedIdentityKeyHmac = dniHmac,
                            linkedCredEvaluationUuid = "",
                            linkStatus = PatientIdentityLinkStatus.ACTIVE,
                            linkReasonCode = PatientIdentityLinkReason.INITIAL_PATIENT_REGISTRATION,
                            supersededByLinkUuid = null,
                            createdAtEpochMillis = now,
                            updatedAtEpochMillis = now,
                            monotonicRevision = 1L,
                            maskedDniOrNull = maskedDni,
                            patientAliasSnapshot = aliasSnapshot,
                            birthDateSnapshot = cleanBirthDate,
                            professionalIdentifierOrRole = request.professionalIdentifierOrRole,
                            confirmationActionDescription = "${request.confirmationDescription} (DNI verificado)",
                            revocationNote = null
                        )
                        linkDao.insertStrict(dniEntity)
                        createdLinks.add(dniEntity)
                    }
                }

                val verifiedPatient = patientDao.getBySubjectUuid(subjectUuid)
                    ?: throw IllegalStateException("Fallo de verificación post-escritura en persisted_patients.")
                if (verifiedPatient.plaintextSha256 != patientEntity.plaintextSha256 ||
                    verifiedPatient.monotonicRevision != patientEntity.monotonicRevision
                ) {
                    throw IllegalStateException("Discrepancia SHA-256 o revisión post-escritura en persisted_patients.")
                }
                if (request.activateImmediately &&
                    (!verifiedPatient.isActivePatient || patientDao.countActivePatients() != 1)
                ) {
                    throw IllegalStateException("Violación de exclusividad de paciente activo tras inserción.")
                }
                for (createdLink in createdLinks) {
                    val verifiedLink = linkDao.getByLinkUuid(createdLink.linkUuid)
                    if (verifiedLink == null || verifiedLink.plaintextSha256 != createdLink.plaintextSha256) {
                        throw IllegalStateException("Fallo de verificación post-escritura en persisted_patient_identity_links.")
                    }
                }

                PatientMasterOperationResult.Success(
                    patient = decryptAndVerifyPatientEntity(verifiedPatient),
                    createdLinkUuids = createdLinks.map { it.linkUuid },
                    message = "Ficha maestra de paciente registrada atómicamente en Room v4."
                )
            }
        } catch (rollback: PatientMasterRollbackException) {
            rollback.result
        } catch (conflict: SQLiteConstraintException) {
            mapDniConstraintConflictOrFailure(
                linkDao = linkDao,
                cleanDni = cleanDni,
                cause = conflict
            )
        } catch (t: Throwable) {
            PatientMasterOperationResult.Failure(
                reason = "Error transaccional al crear ficha maestra de paciente: ${sanitizeErrorMessage(t.message, cleanDni)}",
                cause = t
            )
        }
    }

    suspend fun getPatientMasterBySubjectUuid(
        patientSubjectUuid: String
    ): PatientMasterLoadResult {
        val patientDao = patientDaoProvider() ?: return PatientMasterLoadResult.NotFound
        val cleanSubject = patientSubjectUuid.trim()
        if (cleanSubject.isEmpty()) return PatientMasterLoadResult.NotFound
        val entity = try {
            patientDao.getBySubjectUuid(cleanSubject)
        } catch (t: Throwable) {
            return PatientMasterLoadResult.CorruptedOrUnreadable(
                patientSubjectUuid = cleanSubject,
                reason = "Error de acceso a persisted_patients: ${sanitizeErrorMessage(t.message)}",
                cause = t
            )
        } ?: return PatientMasterLoadResult.NotFound

        return try {
            PatientMasterLoadResult.Found(decryptAndVerifyPatientEntity(entity))
        } catch (t: Throwable) {
            PatientMasterLoadResult.CorruptedOrUnreadable(
                patientSubjectUuid = cleanSubject,
                reason = "La ficha maestra del paciente no superó la verificación criptográfica: ${sanitizeErrorMessage(t.message)}",
                cause = t
            )
        }
    }

    suspend fun getActivePatientMaster(): ActivePatientLookupResult {
        val patientDao = patientDaoProvider() ?: return ActivePatientLookupResult.NoActivePatient
        val entity = try {
            patientDao.getActivePatient()
        } catch (t: Throwable) {
            return ActivePatientLookupResult.CorruptedOrUnavailable(
                patientSubjectUuid = null,
                reason = "Error al consultar el paciente activo en Room v4: ${sanitizeErrorMessage(t.message)}",
                cause = t
            )
        } ?: return ActivePatientLookupResult.NoActivePatient

        return decodeActivePatientEntity(entity)
    }

    fun observeActivePatientMaster(): Flow<ActivePatientLookupResult> {
        val patientDao = patientDaoProvider()
            ?: return flowOf(ActivePatientLookupResult.NoActivePatient)
        return patientDao.observeActivePatient().map { entity ->
            if (entity == null) {
                ActivePatientLookupResult.NoActivePatient
            } else {
                decodeActivePatientEntity(entity)
            }
        }
    }

    private fun decodeActivePatientEntity(
        entity: PersistedPatientEntity
    ): ActivePatientLookupResult = try {
        ActivePatientLookupResult.Active(decryptAndVerifyPatientEntity(entity))
    } catch (t: Throwable) {
        ActivePatientLookupResult.CorruptedOrUnavailable(
            patientSubjectUuid = entity.patientSubjectUuid,
            reason = "La ficha del paciente activo no pudo descifrarse o falló su verificación de integridad: ${sanitizeErrorMessage(t.message)}",
            cause = t
        )
    }

    suspend fun listRegisteredPatientMasters(
        includeArchived: Boolean = false
    ): List<PatientMasterRecord> {
        val patientDao = patientDaoProvider() ?: return emptyList()
        val entities = try {
            if (includeArchived) {
                patientDao.listAllOrderedByUpdatedDesc()
            } else {
                patientDao.listActiveRecordsOrderedByUpdatedDesc()
            }
        } catch (_: Throwable) {
            emptyList()
        }
        return entities.mapNotNull { entity ->
            try {
                decryptAndVerifyPatientEntity(entity)
            } catch (_: Throwable) {
                null
            }
        }
    }

    fun observeRegisteredPatientMasters(): Flow<List<PatientMasterRecord>> {
        val patientDao = patientDaoProvider() ?: return flowOf(emptyList())
        return patientDao.observeActiveRecordsOrderedByUpdatedDesc().map { entities ->
            entities.mapNotNull { entity ->
                try {
                    decryptAndVerifyPatientEntity(entity)
                } catch (_: Throwable) {
                    null
                }
            }
        }
    }

    suspend fun findPatientMasterByExactDni(
        dniTrimmed: String
    ): PatientDniMatchResult {
        val linkDao = identityLinkDaoProvider()
        val patientDao = patientDaoProvider()
        if (linkDao == null) {
            return PatientDniMatchResult.ValidationError(
                "El DAO de asociaciones de identidad estable no está inicializado."
            )
        }
        val cleanDni = dniTrimmed.trim()
        if (!repository.isValidPeruvianDniInternal(cleanDni)) {
            return PatientDniMatchResult.ValidationError(
                "La búsqueda exacta por DNI requiere exactamente 8 dígitos numéricos."
            )
        }
        val dniHmac = repository.computeDniIdentityHmac(cleanDni)
        val linkEntity = try {
            linkDao.findActiveLinkByTypeAndTargetKey(
                linkedIdentityType = PatientIdentityLinkType.DOCUMENT_DNI.name,
                linkedIdentityKeyHmac = dniHmac
            )
        } catch (_: Throwable) {
            null
        } ?: return PatientDniMatchResult.NotFound

        val decryptedLink = try {
            repository.decryptAndVerifyIdentityLink(linkEntity)
        } catch (_: Throwable) {
            return PatientDniMatchResult.ValidationError(
                "El vínculo de DNI ${repository.maskDniForAuditInternal(cleanDni)} no superó la verificación criptográfica."
            )
        }

        if (patientDao == null) {
            return PatientDniMatchResult.MatchedIdentityLinkOnly(decryptedLink)
        }

        val masterEntity = try {
            patientDao.getBySubjectUuid(decryptedLink.metadata.patientSubjectUuid)
                ?: patientDao.getBySubjectHmac(decryptedLink.patientSubjectHmac)
        } catch (_: Throwable) {
            null
        } ?: return PatientDniMatchResult.MatchedIdentityLinkOnly(decryptedLink)

        return try {
            val master = decryptAndVerifyPatientEntity(masterEntity)
            if (!master.patientSubjectHmac.equals(decryptedLink.patientSubjectHmac, ignoreCase = true)) {
                PatientDniMatchResult.ValidationError(
                    "Discrepancia de sujeto entre el vínculo DOCUMENT_DNI y la ficha maestra."
                )
            } else {
                PatientDniMatchResult.Matched(
                    patient = master,
                    dniLinkRecord = decryptedLink
                )
            }
        } catch (_: Throwable) {
            PatientDniMatchResult.ValidationError(
                "La ficha maestra asociada al DNI ${repository.maskDniForAuditInternal(cleanDni)} no superó la verificación criptográfica."
            )
        }
    }

    suspend fun updatePatientMasterGeneralData(
        request: UpdatePatientGeneralDataRequest
    ): PatientMasterOperationResult = repository.identityLinkMutexInternal.withLock {
        val patientDao = patientDaoProvider()
        val db = roomDatabase
        if (patientDao == null || db == null) {
            return@withLock PatientMasterOperationResult.Failure(
                reason = "La infraestructura transaccional Room v4 no está inicializada."
            )
        }
        val cleanSubject = request.patientSubjectUuid.trim()
        if (!PatientSubjectIdGenerator.isValidPatientSubjectUuid(cleanSubject)) {
            return@withLock PatientMasterOperationResult.ValidationError(
                "Identificador estable patientSubjectUuid inválido."
            )
        }

        val (cleanFirst, cleanLast, cleanLegacyCombined) = normalizeNameFields(
            mode = request.nameStructureMode,
            firstNames = request.firstNames,
            lastNames = request.lastNames,
            legacyCombinedFullName = request.legacyCombinedFullName
        )

        return@withLock try {
            db.withTransaction {
                val existingEntity = patientDao.getBySubjectUuid(cleanSubject)
                    ?: throw PatientMasterRollbackException(
                        PatientMasterOperationResult.NotFound(
                            patientSubjectUuid = cleanSubject,
                            reason = "No existe una ficha maestra para el paciente indicado."
                        )
                    )
                if (existingEntity.recordStatus != PersistedPatientRecordStatus.ACTIVE.name) {
                    throw PatientMasterRollbackException(
                        PatientMasterOperationResult.ValidationError(
                            "No se pueden editar datos generales de una ficha maestra archivada."
                        )
                    )
                }
                if (request.expectedRevision != null &&
                    request.expectedRevision != existingEntity.monotonicRevision
                ) {
                    throw PatientMasterRollbackException(
                        PatientMasterOperationResult.ValidationError(
                            "Conflicto de revisión monotónica al actualizar la ficha maestra (${request.expectedRevision} != ${existingEntity.monotonicRevision})."
                        )
                    )
                }

                val existingRecord = decryptAndVerifyPatientEntity(existingEntity)
                val now = maxOf(clockEpochMillis(), existingEntity.updatedAtEpochMillis + 1L)
                val nextRevision = existingEntity.monotonicRevision + 1L

                val updatedPayload = PersistedPatientProfilePayload(
                    patientSubjectUuid = cleanSubject,
                    nameStructureMode = request.nameStructureMode,
                    firstNames = cleanFirst,
                    lastNames = cleanLast,
                    legacyCombinedFullName = cleanLegacyCombined,
                    dni = existingRecord.dni,
                    fechaNacimiento = request.fechaNacimiento.trim(),
                    sexoCode = request.sexo?.name,
                    esPrematuro = request.esPrematuro,
                    egSemanas = request.egSemanas,
                    egDias = request.egDias,
                    ediBirthMaturityCondition = request.ediBirthMaturityCondition.name,
                    ediEgRegistrada = request.ediEgRegistrada
                )

                val updatedEntity = PersistedPatientProfileCodec.encryptToEntity(
                    payload = updatedPayload,
                    patientSubjectHmac = existingEntity.patientSubjectHmac,
                    cipherProvider = cipherProvider,
                    recordStatus = existingRecord.recordStatus,
                    isActivePatient = existingEntity.isActivePatient,
                    sourceOrigin = existingRecord.sourceOrigin,
                    createdAtEpochMillis = existingEntity.createdAtEpochMillis,
                    updatedAtEpochMillis = now,
                    monotonicRevision = nextRevision
                )

                val rowsUpdated = patientDao.updateStrict(updatedEntity)
                if (rowsUpdated != 1) {
                    throw IllegalStateException("No se pudo confirmar la actualización de la ficha maestra en Room.")
                }

                val verified = patientDao.getBySubjectUuid(cleanSubject)
                if (verified == null ||
                    verified.plaintextSha256 != updatedEntity.plaintextSha256 ||
                    verified.monotonicRevision != nextRevision
                ) {
                    throw IllegalStateException("Fallo de verificación post-escritura al actualizar la ficha maestra.")
                }

                PatientMasterOperationResult.Success(
                    patient = decryptAndVerifyPatientEntity(verified),
                    message = "Datos generales de la ficha maestra actualizados con revisión $nextRevision."
                )
            }
        } catch (rollback: PatientMasterRollbackException) {
            rollback.result
        } catch (t: Throwable) {
            PatientMasterOperationResult.Failure(
                reason = "Error al actualizar datos generales de la ficha maestra: ${sanitizeErrorMessage(t.message)}",
                cause = t
            )
        }
    }

    suspend fun registerPosteriorDniOnPatientMaster(
        patientSubjectUuid: String,
        newDniTrimmed: String,
        professionalIdentifierOrRole: String = PatientIdentityLinkAuditPayload.DEFAULT_LOCAL_PROFESSIONAL_ROLE,
        confirmationDescription: String = "Registro posterior confirmado de DNI en ficha maestra"
    ): PatientMasterOperationResult = repository.identityLinkMutexInternal.withLock {
        val patientDao = patientDaoProvider()
        val linkDao = identityLinkDaoProvider()
        val db = roomDatabase
        if (patientDao == null || linkDao == null || db == null) {
            return@withLock PatientMasterOperationResult.Failure(
                reason = "La infraestructura transaccional Room v4 no está inicializada."
            )
        }

        val cleanSubject = patientSubjectUuid.trim()
        val cleanDni = newDniTrimmed.trim()
        if (!PatientSubjectIdGenerator.isValidPatientSubjectUuid(cleanSubject)) {
            return@withLock PatientMasterOperationResult.ValidationError(
                "Identificador estable patientSubjectUuid inválido."
            )
        }
        if (!repository.isValidPeruvianDniInternal(cleanDni)) {
            return@withLock PatientMasterOperationResult.ValidationError(
                "El DNI debe contener exactamente 8 dígitos numéricos (conservando ceros a la izquierda)."
            )
        }

        return@withLock try {
            val subjectHmac = repository.computePatientSubjectHmac(cleanSubject)
            val dniHmac = repository.computeDniIdentityHmac(cleanDni)
            val maskedDni = repository.maskDniForAuditInternal(cleanDni)

            db.withTransaction {
                val existingEntity = patientDao.getBySubjectUuid(cleanSubject)
                    ?: throw PatientMasterRollbackException(
                        PatientMasterOperationResult.NotFound(
                            patientSubjectUuid = cleanSubject,
                            reason = "No existe una ficha maestra para registrar DNI posterior."
                        )
                    )
                if (existingEntity.recordStatus != PersistedPatientRecordStatus.ACTIVE.name) {
                    throw PatientMasterRollbackException(
                        PatientMasterOperationResult.ValidationError(
                            "No se puede registrar DNI en una ficha maestra archivada."
                        )
                    )
                }

                val existingRecord = decryptAndVerifyPatientEntity(existingEntity)
                if (existingRecord.dni.isNotEmpty() && existingRecord.dni != cleanDni) {
                    throw PatientMasterRollbackException(
                        PatientMasterOperationResult.ValidationError(
                            "El paciente ya posee un DNI registrado (${existingRecord.maskedDniForList}); utilice la corrección confirmada de DNI."
                        )
                    )
                }

                val existingActiveDniLinksForSubject = linkDao.listActiveLinksBySubjectAndType(
                    patientSubjectHmac = subjectHmac,
                    linkedIdentityType = PatientIdentityLinkType.DOCUMENT_DNI.name
                )
                if (existingActiveDniLinksForSubject.any { it.linkedIdentityKeyHmac != dniHmac }) {
                    throw PatientMasterRollbackException(
                        PatientMasterOperationResult.ValidationError(
                            "El paciente ya tiene un vínculo DOCUMENT_DNI activo diferente; utilice la corrección atómica de DNI."
                        )
                    )
                }

                val existingDniOwner = linkDao.findActiveLinkByTypeAndTargetKey(
                    linkedIdentityType = PatientIdentityLinkType.DOCUMENT_DNI.name,
                    linkedIdentityKeyHmac = dniHmac
                )
                if (existingDniOwner != null && existingDniOwner.patientSubjectHmac != subjectHmac) {
                    throw PatientMasterRollbackException(
                        PatientMasterOperationResult.ConflictDniAssignedToAnotherPatient(
                            conflictingOwnerSubjectUuid = tryDecodeConflictingOwnerSubjectUuid(existingDniOwner),
                            conflictingOwnerSubjectHmac = existingDniOwner.patientSubjectHmac,
                            conflictingLinkUuid = existingDniOwner.linkUuid,
                            maskedDni = maskedDni,
                            message = "El DNI $maskedDni ya pertenece activamente a otro paciente."
                        )
                    )
                }

                if (existingRecord.dni == cleanDni && existingDniOwner != null) {
                    return@withTransaction PatientMasterOperationResult.Success(
                        patient = existingRecord,
                        message = "El DNI $maskedDni ya se encontraba registrado y vinculado a este paciente."
                    )
                }

                val now = maxOf(clockEpochMillis(), existingEntity.updatedAtEpochMillis + 1L)
                val nextRevision = existingEntity.monotonicRevision + 1L
                val updatedPayload = existingRecord.toProfilePayload().copy(dni = cleanDni)
                val updatedPatientEntity = PersistedPatientProfileCodec.encryptToEntity(
                    payload = updatedPayload,
                    patientSubjectHmac = subjectHmac,
                    cipherProvider = cipherProvider,
                    recordStatus = existingRecord.recordStatus,
                    isActivePatient = existingEntity.isActivePatient,
                    sourceOrigin = existingRecord.sourceOrigin,
                    createdAtEpochMillis = existingEntity.createdAtEpochMillis,
                    updatedAtEpochMillis = now,
                    monotonicRevision = nextRevision
                )

                if (patientDao.updateStrict(updatedPatientEntity) != 1) {
                    throw IllegalStateException("No se pudo actualizar el DNI en persisted_patients.")
                }

                val createdLinks = mutableListOf<PersistedPatientIdentityLinkEntity>()
                val existingSelf = linkDao.findActiveLinkByTypeAndTargetKey(
                    linkedIdentityType = PatientIdentityLinkType.SUBJECT_SELF.name,
                    linkedIdentityKeyHmac = subjectHmac
                )
                if (existingSelf == null) {
                    val selfEntity = repository.encryptAndBuildIdentityLinkEntityInternal(
                        linkUuid = PersistedPatientIdentityLinkEntity.generateNewLinkUuid(),
                        patientSubjectUuid = cleanSubject,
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
                        maskedDniOrNull = maskedDni,
                        patientAliasSnapshot = existingRecord.displayFullName,
                        birthDateSnapshot = existingRecord.fechaNacimiento,
                        professionalIdentifierOrRole = professionalIdentifierOrRole,
                        confirmationActionDescription = "$confirmationDescription (raíz SUBJECT_SELF)",
                        revocationNote = null
                    )
                    linkDao.insertStrict(selfEntity)
                    createdLinks.add(selfEntity)
                }

                if (existingDniOwner == null) {
                    val dniEntity = repository.encryptAndBuildIdentityLinkEntityInternal(
                        linkUuid = PersistedPatientIdentityLinkEntity.generateNewLinkUuid(),
                        patientSubjectUuid = cleanSubject,
                        patientSubjectHmac = subjectHmac,
                        linkedIdentityType = PatientIdentityLinkType.DOCUMENT_DNI,
                        linkedIdentityKeyHmac = dniHmac,
                        linkedCredEvaluationUuid = "",
                        linkStatus = PatientIdentityLinkStatus.ACTIVE,
                        linkReasonCode = PatientIdentityLinkReason.POSTERIOR_DNI_REGISTRATION_CONFIRMED,
                        supersededByLinkUuid = null,
                        createdAtEpochMillis = now,
                        updatedAtEpochMillis = now,
                        monotonicRevision = 1L,
                        maskedDniOrNull = maskedDni,
                        patientAliasSnapshot = existingRecord.displayFullName,
                        birthDateSnapshot = existingRecord.fechaNacimiento,
                        professionalIdentifierOrRole = professionalIdentifierOrRole,
                        confirmationActionDescription = confirmationDescription,
                        revocationNote = null
                    )
                    linkDao.insertStrict(dniEntity)
                    createdLinks.add(dniEntity)
                }

                val verifiedPatient = patientDao.getBySubjectUuid(cleanSubject)
                if (verifiedPatient == null ||
                    verifiedPatient.plaintextSha256 != updatedPatientEntity.plaintextSha256 ||
                    verifiedPatient.monotonicRevision != nextRevision
                ) {
                    throw IllegalStateException("Fallo de verificación post-escritura tras registro posterior de DNI.")
                }
                for (link in createdLinks) {
                    val verifiedLink = linkDao.getByLinkUuid(link.linkUuid)
                    if (verifiedLink == null || verifiedLink.plaintextSha256 != link.plaintextSha256) {
                        throw IllegalStateException("Fallo de verificación post-escritura en vínculo DOCUMENT_DNI.")
                    }
                }

                PatientMasterOperationResult.Success(
                    patient = decryptAndVerifyPatientEntity(verifiedPatient),
                    createdLinkUuids = createdLinks.map { it.linkUuid },
                    message = "DNI $maskedDni registrado y vinculado atómicamente al paciente."
                )
            }
        } catch (rollback: PatientMasterRollbackException) {
            rollback.result
        } catch (conflict: SQLiteConstraintException) {
            mapDniConstraintConflictOrFailure(
                linkDao = linkDao,
                cleanDni = cleanDni,
                cause = conflict
            )
        } catch (t: Throwable) {
            PatientMasterOperationResult.Failure(
                reason = "Error transaccional al registrar DNI posterior: ${sanitizeErrorMessage(t.message, cleanDni)}",
                cause = t
            )
        }
    }

    suspend fun replaceDniOnPatientMasterAtomically(
        patientSubjectUuid: String,
        correctedDniTrimmed: String,
        correctionNote: String,
        professionalIdentifierOrRole: String = PatientIdentityLinkAuditPayload.DEFAULT_LOCAL_PROFESSIONAL_ROLE
    ): PatientMasterOperationResult = repository.identityLinkMutexInternal.withLock {
        val patientDao = patientDaoProvider()
        val linkDao = identityLinkDaoProvider()
        val db = roomDatabase
        if (patientDao == null || linkDao == null || db == null) {
            return@withLock PatientMasterOperationResult.Failure(
                reason = "La infraestructura transaccional Room v4 no está inicializada."
            )
        }

        val cleanSubject = patientSubjectUuid.trim()
        val cleanNewDni = correctedDniTrimmed.trim()
        val cleanNote = correctionNote.trim()
        if (!PatientSubjectIdGenerator.isValidPatientSubjectUuid(cleanSubject)) {
            return@withLock PatientMasterOperationResult.ValidationError(
                "Identificador estable patientSubjectUuid inválido."
            )
        }
        if (!repository.isValidPeruvianDniInternal(cleanNewDni)) {
            return@withLock PatientMasterOperationResult.ValidationError(
                "El DNI corregido debe contener exactamente 8 dígitos numéricos (conservando ceros a la izquierda)."
            )
        }
        if (cleanNote.isEmpty()) {
            return@withLock PatientMasterOperationResult.ValidationError(
                "Toda corrección confirmada de DNI requiere una nota de auditoría no vacía."
            )
        }

        return@withLock try {
            val subjectHmac = repository.computePatientSubjectHmac(cleanSubject)
            val newDniHmac = repository.computeDniIdentityHmac(cleanNewDni)
            val maskedNewDni = repository.maskDniForAuditInternal(cleanNewDni)

            db.withTransaction {
                val existingEntity = patientDao.getBySubjectUuid(cleanSubject)
                    ?: throw PatientMasterRollbackException(
                        PatientMasterOperationResult.NotFound(
                            patientSubjectUuid = cleanSubject,
                            reason = "No existe una ficha maestra para corregir el DNI."
                        )
                    )
                if (existingEntity.recordStatus != PersistedPatientRecordStatus.ACTIVE.name) {
                    throw PatientMasterRollbackException(
                        PatientMasterOperationResult.ValidationError(
                            "No se puede corregir el DNI de una ficha maestra archivada."
                        )
                    )
                }

                val existingRecord = decryptAndVerifyPatientEntity(existingEntity)
                val existingNewDniOwner = linkDao.findActiveLinkByTypeAndTargetKey(
                    linkedIdentityType = PatientIdentityLinkType.DOCUMENT_DNI.name,
                    linkedIdentityKeyHmac = newDniHmac
                )
                if (existingNewDniOwner != null && existingNewDniOwner.patientSubjectHmac != subjectHmac) {
                    throw PatientMasterRollbackException(
                        PatientMasterOperationResult.ConflictDniAssignedToAnotherPatient(
                            conflictingOwnerSubjectUuid = tryDecodeConflictingOwnerSubjectUuid(existingNewDniOwner),
                            conflictingOwnerSubjectHmac = existingNewDniOwner.patientSubjectHmac,
                            conflictingLinkUuid = existingNewDniOwner.linkUuid,
                            maskedDni = maskedNewDni,
                            message = "Corrección rechazada: el DNI $maskedNewDni ya pertenece activamente a otro paciente."
                        )
                    )
                }

                val activeSubjectDniLinks = linkDao.listActiveLinksBySubjectAndType(
                    patientSubjectHmac = subjectHmac,
                    linkedIdentityType = PatientIdentityLinkType.DOCUMENT_DNI.name
                )
                if (existingRecord.dni == cleanNewDni &&
                    activeSubjectDniLinks.size == 1 &&
                    activeSubjectDniLinks.first().linkedIdentityKeyHmac == newDniHmac
                ) {
                    return@withTransaction PatientMasterOperationResult.Success(
                        patient = existingRecord,
                        message = "El DNI $maskedNewDni ya coincide con el registro vigente del paciente."
                    )
                }

                val now = maxOf(clockEpochMillis(), existingEntity.updatedAtEpochMillis + 1L)
                val nextRevision = existingEntity.monotonicRevision + 1L
                val newDniLinkUuid = existingNewDniOwner?.linkUuid
                    ?: PersistedPatientIdentityLinkEntity.generateNewLinkUuid()

                // 1) Actualizar ficha maestra (conservando mismo patientSubjectUuid y estado activo)
                val updatedPayload = existingRecord.toProfilePayload().copy(dni = cleanNewDni)
                val updatedPatientEntity = PersistedPatientProfileCodec.encryptToEntity(
                    payload = updatedPayload,
                    patientSubjectHmac = subjectHmac,
                    cipherProvider = cipherProvider,
                    recordStatus = existingRecord.recordStatus,
                    isActivePatient = existingEntity.isActivePatient,
                    sourceOrigin = existingRecord.sourceOrigin,
                    createdAtEpochMillis = existingEntity.createdAtEpochMillis,
                    updatedAtEpochMillis = now,
                    monotonicRevision = nextRevision
                )
                if (patientDao.updateStrict(updatedPatientEntity) != 1) {
                    throw IllegalStateException("No se pudo actualizar la ficha maestra durante la corrección de DNI.")
                }

                // 2) Asegurar raíz SUBJECT_SELF si no existiera
                val createdLinkUuids = mutableListOf<String>()
                val existingSelf = linkDao.findActiveLinkByTypeAndTargetKey(
                    linkedIdentityType = PatientIdentityLinkType.SUBJECT_SELF.name,
                    linkedIdentityKeyHmac = subjectHmac
                )
                if (existingSelf == null) {
                    val selfEntity = repository.encryptAndBuildIdentityLinkEntityInternal(
                        linkUuid = PersistedPatientIdentityLinkEntity.generateNewLinkUuid(),
                        patientSubjectUuid = cleanSubject,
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
                        maskedDniOrNull = maskedNewDni,
                        patientAliasSnapshot = existingRecord.displayFullName,
                        birthDateSnapshot = existingRecord.fechaNacimiento,
                        professionalIdentifierOrRole = professionalIdentifierOrRole,
                        confirmationActionDescription = "Raíz SUBJECT_SELF asegurada durante corrección de DNI",
                        revocationNote = null
                    )
                    linkDao.insertStrict(selfEntity)
                    createdLinkUuids.add(selfEntity.linkUuid)
                }

                // 3) Revocar vínculo(s) DOCUMENT_DNI previos conservándolos en auditoría
                val revokedLinkUuids = mutableListOf<String>()
                for (previous in activeSubjectDniLinks) {
                    if (previous.linkedIdentityKeyHmac == newDniHmac) continue
                    val decodedPrev = repository.decryptAndVerifyIdentityLink(previous)
                    val revokedEntity = repository.encryptAndBuildIdentityLinkEntityInternal(
                        linkUuid = previous.linkUuid,
                        patientSubjectUuid = decodedPrev.metadata.patientSubjectUuid.ifBlank { cleanSubject },
                        patientSubjectHmac = previous.patientSubjectHmac,
                        linkedIdentityType = PatientIdentityLinkType.DOCUMENT_DNI,
                        linkedIdentityKeyHmac = previous.linkedIdentityKeyHmac,
                        linkedCredEvaluationUuid = "",
                        linkStatus = PatientIdentityLinkStatus.REVOKED_BY_CORRECTION,
                        linkReasonCode = PatientIdentityLinkReason.TYPO_DNI_CORRECTION_CONFIRMED,
                        supersededByLinkUuid = newDniLinkUuid,
                        createdAtEpochMillis = previous.createdAtEpochMillis,
                        updatedAtEpochMillis = maxOf(now, previous.updatedAtEpochMillis + 1L),
                        monotonicRevision = previous.monotonicRevision + 1L,
                        maskedDniOrNull = decodedPrev.metadata.maskedDniOrNull,
                        patientAliasSnapshot = decodedPrev.metadata.patientAliasSnapshot.ifBlank { existingRecord.displayFullName },
                        birthDateSnapshot = decodedPrev.metadata.birthDateSnapshot.ifBlank { existingRecord.fechaNacimiento },
                        professionalIdentifierOrRole = professionalIdentifierOrRole,
                        confirmationActionDescription = "Revocación atómica de DNI previo por corrección confirmada",
                        revocationNote = cleanNote
                    )
                    if (linkDao.updateStrict(revokedEntity) != 1) {
                        throw IllegalStateException("No se pudo revocar el vínculo DNI previo ${previous.linkUuid}.")
                    }
                    revokedLinkUuids.add(previous.linkUuid)
                }

                // 4) Insertar nuevo vínculo DOCUMENT_DNI activo si no existía ya para este sujeto
                var newDniLinkEntity: PersistedPatientIdentityLinkEntity? = null
                if (existingNewDniOwner == null) {
                    val created = repository.encryptAndBuildIdentityLinkEntityInternal(
                        linkUuid = newDniLinkUuid,
                        patientSubjectUuid = cleanSubject,
                        patientSubjectHmac = subjectHmac,
                        linkedIdentityType = PatientIdentityLinkType.DOCUMENT_DNI,
                        linkedIdentityKeyHmac = newDniHmac,
                        linkedCredEvaluationUuid = "",
                        linkStatus = PatientIdentityLinkStatus.ACTIVE,
                        linkReasonCode = PatientIdentityLinkReason.TYPO_DNI_CORRECTION_CONFIRMED,
                        supersededByLinkUuid = null,
                        createdAtEpochMillis = now,
                        updatedAtEpochMillis = now,
                        monotonicRevision = 1L,
                        maskedDniOrNull = maskedNewDni,
                        patientAliasSnapshot = existingRecord.displayFullName,
                        birthDateSnapshot = existingRecord.fechaNacimiento,
                        professionalIdentifierOrRole = professionalIdentifierOrRole,
                        confirmationActionDescription = "Corrección confirmada de DNI del mismo paciente: $cleanNote",
                        revocationNote = null
                    )
                    linkDao.insertStrict(created)
                    newDniLinkEntity = created
                    createdLinkUuids.add(created.linkUuid)
                }

                // 5) Verificación post-escritura dentro de la misma transacción
                val verifiedPatient = patientDao.getBySubjectUuid(cleanSubject)
                if (verifiedPatient == null ||
                    verifiedPatient.plaintextSha256 != updatedPatientEntity.plaintextSha256 ||
                    verifiedPatient.monotonicRevision != nextRevision
                ) {
                    throw IllegalStateException("Fallo de verificación post-escritura en persisted_patients tras corrección de DNI.")
                }
                if (newDniLinkEntity != null) {
                    val verifiedLink = linkDao.getByLinkUuid(newDniLinkEntity.linkUuid)
                    if (verifiedLink == null || verifiedLink.plaintextSha256 != newDniLinkEntity.plaintextSha256) {
                        throw IllegalStateException("Fallo de verificación post-escritura en el nuevo vínculo DOCUMENT_DNI.")
                    }
                }

                PatientMasterOperationResult.Success(
                    patient = decryptAndVerifyPatientEntity(verifiedPatient),
                    createdLinkUuids = createdLinkUuids,
                    revokedLinkUuids = revokedLinkUuids,
                    message = "DNI corregido atómicamente a $maskedNewDni conservando la identidad estable del paciente."
                )
            }
        } catch (rollback: PatientMasterRollbackException) {
            rollback.result
        } catch (conflict: SQLiteConstraintException) {
            mapDniConstraintConflictOrFailure(
                linkDao = linkDao,
                cleanDni = cleanNewDni,
                cause = conflict
            )
        } catch (t: Throwable) {
            PatientMasterOperationResult.Failure(
                reason = "Error transaccional al corregir DNI del paciente: ${sanitizeErrorMessage(t.message, cleanNewDni)}",
                cause = t
            )
        }
    }

    suspend fun switchActivePatientMaster(
        targetSubjectUuid: String
    ): PatientMasterOperationResult = repository.identityLinkMutexInternal.withLock {
        val patientDao = patientDaoProvider()
        val db = roomDatabase
        if (patientDao == null || db == null) {
            return@withLock PatientMasterOperationResult.Failure(
                reason = "La infraestructura transaccional Room v4 no está inicializada."
            )
        }

        val cleanTarget = targetSubjectUuid.trim()
        if (!PatientSubjectIdGenerator.isValidPatientSubjectUuid(cleanTarget)) {
            return@withLock PatientMasterOperationResult.ValidationError(
                "Identificador estable patientSubjectUuid inválido para activar paciente."
            )
        }

        return@withLock try {
            db.withTransaction {
                val targetEntity = patientDao.getBySubjectUuid(cleanTarget)
                    ?: throw PatientMasterRollbackException(
                        PatientMasterOperationResult.NotFound(
                            patientSubjectUuid = cleanTarget,
                            reason = "No existe una ficha maestra registrada para el paciente solicitado."
                        )
                    )
                if (targetEntity.recordStatus != PersistedPatientRecordStatus.ACTIVE.name) {
                    throw PatientMasterRollbackException(
                        PatientMasterOperationResult.ValidationError(
                            "No se puede activar una ficha maestra archivada/inactiva."
                        )
                    )
                }

                // Verificar descifrado e integridad ANTES de desactivar al paciente activo anterior
                try {
                    decryptAndVerifyPatientEntity(targetEntity)
                } catch (cryptoErr: Throwable) {
                    throw PatientMasterRollbackException(
                        PatientMasterOperationResult.Failure(
                            reason = "Cambio de paciente activo cancelado: la ficha destino no superó la verificación criptográfica.",
                            cause = cryptoErr
                        )
                    )
                }

                val now = maxOf(clockEpochMillis(), targetEntity.updatedAtEpochMillis + 1L)
                patientDao.clearActivePatientFlags()
                val updatedRows = patientDao.markSingleActivePatient(
                    targetSubjectUuid = cleanTarget,
                    updatedAtEpochMillis = now
                )
                if (updatedRows != 1) {
                    throw IllegalStateException("No se pudo activar atómicamente al paciente solicitado.")
                }
                if (patientDao.countActivePatients() != 1) {
                    throw IllegalStateException("Inconsistencia de exclusividad tras cambio de paciente activo.")
                }

                val activated = patientDao.getBySubjectUuid(cleanTarget)
                    ?: throw IllegalStateException("No se pudo releer la ficha maestra activada.")

                PatientMasterOperationResult.Success(
                    patient = decryptAndVerifyPatientEntity(activated),
                    message = "Paciente activo cambiado de forma transaccional y exclusiva."
                )
            }
        } catch (rollback: PatientMasterRollbackException) {
            rollback.result
        } catch (t: Throwable) {
            PatientMasterOperationResult.Failure(
                reason = "Error transaccional al cambiar el paciente activo: ${sanitizeErrorMessage(t.message)}",
                cause = t
            )
        }
    }

    suspend fun clearActivePatientSelection(): Boolean = repository.identityLinkMutexInternal.withLock {
        val patientDao = patientDaoProvider() ?: return@withLock false
        val db = roomDatabase ?: return@withLock false
        return@withLock try {
            db.withTransaction {
                patientDao.clearActivePatientFlags()
            }
            true
        } catch (_: Throwable) {
            false
        }
    }

    suspend fun archivePatientMaster(
        targetSubjectUuid: String
    ): PatientMasterOperationResult = repository.identityLinkMutexInternal.withLock {
        val patientDao = patientDaoProvider()
        val db = roomDatabase
        if (patientDao == null || db == null) {
            return@withLock PatientMasterOperationResult.Failure(
                reason = "La infraestructura transaccional Room v4 no está inicializada."
            )
        }
        val cleanTarget = targetSubjectUuid.trim()
        if (!PatientSubjectIdGenerator.isValidPatientSubjectUuid(cleanTarget)) {
            return@withLock PatientMasterOperationResult.ValidationError(
                "Identificador estable patientSubjectUuid inválido."
            )
        }

        return@withLock try {
            db.withTransaction {
                val existing = patientDao.getBySubjectUuid(cleanTarget)
                    ?: throw PatientMasterRollbackException(
                        PatientMasterOperationResult.NotFound(
                            patientSubjectUuid = cleanTarget,
                            reason = "No existe una ficha maestra para archivar."
                        )
                    )
                if (existing.recordStatus == PersistedPatientRecordStatus.INACTIVE_ARCHIVED.name) {
                    return@withTransaction PatientMasterOperationResult.Success(
                        patient = decryptAndVerifyPatientEntity(existing),
                        message = "La ficha maestra ya se encontraba archivada."
                    )
                }
                val now = maxOf(clockEpochMillis(), existing.updatedAtEpochMillis + 1L)
                val updatedRows = patientDao.archivePatientAtomically(
                    targetSubjectUuid = cleanTarget,
                    updatedAtEpochMillis = now
                )
                if (updatedRows != 1) {
                    throw IllegalStateException("No se pudo archivar atómicamente la ficha maestra.")
                }
                val archived = patientDao.getBySubjectUuid(cleanTarget)
                    ?: throw IllegalStateException("No se pudo releer la ficha maestra archivada.")
                PatientMasterOperationResult.Success(
                    patient = decryptAndVerifyPatientEntity(archived),
                    message = "Ficha maestra archivada conservando intactos sus registros clínicos históricos."
                )
            }
        } catch (rollback: PatientMasterRollbackException) {
            rollback.result
        } catch (t: Throwable) {
            PatientMasterOperationResult.Failure(
                reason = "Error al archivar ficha maestra: ${sanitizeErrorMessage(t.message)}",
                cause = t
            )
        }
    }

    // =========================================================================
    // BACKFILL CONTROLADO E IDEMPOTENTE DESDE ROOM v3 -> persisted_patients
    // =========================================================================

    private data class HistoricalControlEvidence(
        val controlUuid: String,
        val updatedAtEpochMillis: Long,
        val createdAtEpochMillis: Long,
        val embeddedSubjectUuid: String?,
        val nameStructureMode: PatientNameStructureMode,
        val firstNames: String,
        val lastNames: String,
        val legacyCombinedFullName: String,
        val displayName: String,
        val rawDniTrimmed: String,
        val fechaNacimiento: String,
        val sexo: SexoBiologico,
        val esPrematuro: Boolean,
        val egSemanas: Int,
        val egDias: Int,
        val ediBirthMaturityCondition: EdiBirthMaturityCondition,
        val ediEgRegistrada: Boolean
    )

    private fun normalizeNameForConflictCheck(name: String): String =
        name.trim().replace(Regex("\\s+"), " ").lowercase()

    suspend fun backfillPatientsFromRoomV3(): RoomV3PatientBackfillReport =
        repository.identityLinkMutexInternal.withLock {
            val patientDao = patientDaoProvider()
            val linkDao = identityLinkDaoProvider()
            val db = roomDatabase
            if (patientDao == null || linkDao == null || db == null) {
                return@withLock RoomV3PatientBackfillReport(
                    scannedActiveSubjectsCount = 0,
                    createdPatientMasterUuids = emptyList(),
                    skippedAlreadyExistingUuids = emptyList(),
                    skippedLegacyWithoutVerifiableIdentityCount = 0,
                    discrepancies = emptyList(),
                    corruptedLinkCount = 0,
                    wasIdempotentNoOp = true
                )
            }

            // 1) Lectura de vínculos Room v3 y descifrado verificable (solo lectura sobre tablas históricas)
            val allLinkEntities = linkDao.listAllOrderedByUpdatedDesc()
            var corruptedLinkCount = 0
            val activeDecryptedLinks = mutableListOf<DecryptedPatientIdentityLinkRecord>()
            for (entity in allLinkEntities) {
                try {
                    val decrypted = repository.decryptAndVerifyIdentityLink(entity)
                    if (decrypted.linkStatus == PatientIdentityLinkStatus.ACTIVE) {
                        activeDecryptedLinks.add(decrypted)
                    }
                } catch (_: Throwable) {
                    corruptedLinkCount++
                }
            }

            val linksBySubjectHmac = activeDecryptedLinks.groupBy { it.patientSubjectHmac }
            val activeDniOwnerByHmac: Map<String, DecryptedPatientIdentityLinkRecord> =
                activeDecryptedLinks
                    .filter { it.linkedIdentityType == PatientIdentityLinkType.DOCUMENT_DNI }
                    .associateBy { it.linkedIdentityKeyHmac }

            val allActivelyLinkedCredUuids = activeDecryptedLinks
                .filter {
                    it.linkedIdentityType == PatientIdentityLinkType.CRED_CONTROL_UUID &&
                        it.linkedCredEvaluationUuid.isNotBlank()
                }
                .map { it.linkedCredEvaluationUuid }
                .toSet()

            // 2) Lectura de controles históricos EDI y Huanca (jamás se escriben ni alteran)
            val ediEntitiesByUuid = evaluationDao.listAllOrderedByUpdatedDesc()
                .associateBy { it.evaluationUuid }
            val huancaEntities = huancaEvaluationDaoProvider()?.listAllOrderedByUpdatedDesc().orEmpty()
            val huancaEntitiesByLinkedCred = huancaEntities.groupBy { it.linkedCredEvaluationUuid }

            val unlinkedLegacyEdiUuids = ediEntitiesByUuid.keys.filter { it !in allActivelyLinkedCredUuids }.toSet()
            val unlinkedLegacyHuancaExtraCount = huancaEntities.count { huanca ->
                huanca.linkedCredEvaluationUuid !in allActivelyLinkedCredUuids &&
                    huanca.linkedCredEvaluationUuid !in unlinkedLegacyEdiUuids
            }
            val skippedLegacyCount = unlinkedLegacyEdiUuids.size + unlinkedLegacyHuancaExtraCount

            // 3) Identificar únicamente sujetos con vínculo activo SUBJECT_SELF verificable y UUID válido
            val verifiableSubjects = mutableListOf<Pair<String, DecryptedPatientIdentityLinkRecord>>()
            for ((subjectHmac, subjectLinks) in linksBySubjectHmac) {
                val activeSelfLinks = subjectLinks.filter {
                    it.linkedIdentityType == PatientIdentityLinkType.SUBJECT_SELF
                }
                val validSelf = activeSelfLinks.firstOrNull { link ->
                    val candidateUuid = link.metadata.patientSubjectUuid.trim()
                    PatientSubjectIdGenerator.isValidPatientSubjectUuid(candidateUuid) &&
                        repository.computePatientSubjectHmac(candidateUuid)
                            .equals(subjectHmac, ignoreCase = true)
                }
                if (validSelf != null) {
                    verifiableSubjects.add(subjectHmac to validSelf)
                }
            }

            val createdUuids = mutableListOf<String>()
            val skippedAlreadyExistingUuids = mutableListOf<String>()
            val discrepancies = mutableListOf<PatientBackfillDiscrepancy>()
            val pendingEntitiesToInsert = mutableListOf<PersistedPatientEntity>()

            for ((subjectHmac, selfLink) in verifiableSubjects) {
                val subjectUuid = selfLink.metadata.patientSubjectUuid.trim()
                if (patientDao.getBySubjectUuid(subjectUuid) != null ||
                    patientDao.getBySubjectHmac(subjectHmac) != null
                ) {
                    skippedAlreadyExistingUuids.add(subjectUuid)
                    continue
                }

                val subjectLinks = linksBySubjectHmac[subjectHmac].orEmpty()
                val activeDniLinks = subjectLinks.filter {
                    it.linkedIdentityType == PatientIdentityLinkType.DOCUMENT_DNI
                }
                val subjectCredUuids = subjectLinks
                    .filter {
                        it.linkedIdentityType == PatientIdentityLinkType.CRED_CONTROL_UUID &&
                            it.linkedCredEvaluationUuid.isNotBlank()
                    }
                    .map { it.linkedCredEvaluationUuid }
                    .distinct()

                if (activeDniLinks.size > 1) {
                    discrepancies.add(
                        PatientBackfillDiscrepancy(
                            patientSubjectUuid = subjectUuid,
                            patientSubjectHmac = subjectHmac,
                            reason = PatientBackfillDiscrepancyReason.MULTIPLE_ACTIVE_DNI_LINKS,
                            involvedControlUuids = subjectCredUuids,
                            diagnosticMessage = "Se detectaron múltiples vínculos DOCUMENT_DNI activos para el mismo sujeto; se detiene la incorporación histórica."
                        )
                    )
                    continue
                }

                // Recolectar evidencia estrictamente desde controles verificados del mismo sujeto
                val evidences = mutableListOf<HistoricalControlEvidence>()
                for (credUuid in subjectCredUuids) {
                    val ediEntity = ediEntitiesByUuid[credUuid]
                    if (ediEntity != null) {
                        val summary = try {
                            repository.decryptSummaryOnlyInternal(ediEntity)
                        } catch (_: Throwable) {
                            null
                        }
                        if (summary != null) {
                            val pid = summary.patientIdentification
                            evidences.add(
                                HistoricalControlEvidence(
                                    controlUuid = summary.evaluationUuid,
                                    updatedAtEpochMillis = summary.updatedAtEpochMillis,
                                    createdAtEpochMillis = summary.createdAtEpochMillis,
                                    embeddedSubjectUuid = pid.patientSubjectUuid?.trim()?.takeIf { it.isNotEmpty() },
                                    nameStructureMode = pid.nameStructureMode,
                                    firstNames = pid.firstNamesTrimmed,
                                    lastNames = pid.lastNamesTrimmed,
                                    legacyCombinedFullName = pid.effectiveLegacyCombinedFullName,
                                    displayName = pid.fullNameTrimmed,
                                    rawDniTrimmed = pid.dniTrimmed,
                                    fechaNacimiento = summary.fechaNacimiento.trim(),
                                    sexo = summary.sexo,
                                    esPrematuro = summary.esPrematuro,
                                    egSemanas = summary.egSemanas,
                                    egDias = summary.egDias,
                                    ediBirthMaturityCondition = summary.ediBirthMaturityCondition,
                                    ediEgRegistrada = summary.ediEgRegistrada
                                )
                            )
                        }
                    }

                    val huancaList = huancaEntitiesByLinkedCred[credUuid].orEmpty()
                    for (huancaEntity in huancaList) {
                        val summary = try {
                            repository.decryptHuancaSummaryOnlyInternal(huancaEntity)
                        } catch (_: Throwable) {
                            null
                        }
                        if (summary != null) {
                            val pid = summary.patientIdentification
                            evidences.add(
                                HistoricalControlEvidence(
                                    controlUuid = summary.huancaEvaluationUuid,
                                    updatedAtEpochMillis = summary.updatedAtEpochMillis,
                                    createdAtEpochMillis = summary.createdAtEpochMillis,
                                    embeddedSubjectUuid = pid.patientSubjectUuid?.trim()?.takeIf { it.isNotEmpty() },
                                    nameStructureMode = pid.nameStructureMode,
                                    firstNames = pid.firstNamesTrimmed,
                                    lastNames = pid.lastNamesTrimmed,
                                    legacyCombinedFullName = pid.effectiveLegacyCombinedFullName,
                                    displayName = pid.fullNameTrimmed,
                                    rawDniTrimmed = pid.dniTrimmed,
                                    fechaNacimiento = summary.fechaNacimiento.trim(),
                                    sexo = summary.sexo,
                                    esPrematuro = summary.esPrematuro,
                                    egSemanas = summary.egSemanas,
                                    egDias = summary.egDias,
                                    ediBirthMaturityCondition = summary.ediBirthMaturityCondition,
                                    ediEgRegistrada = summary.ediEgRegistrada
                                )
                            )
                        }
                    }
                }

                // 4) Auditoría estricta de discrepancias entre controles históricos del sujeto
                val involvedControlUuids = evidences.map { it.controlUuid }.distinct()

                val mismatchedSubjectControls = evidences.filter { ev ->
                    ev.embeddedSubjectUuid != null && ev.embeddedSubjectUuid != subjectUuid
                }
                if (mismatchedSubjectControls.isNotEmpty()) {
                    discrepancies.add(
                        PatientBackfillDiscrepancy(
                            patientSubjectUuid = subjectUuid,
                            patientSubjectHmac = subjectHmac,
                            reason = PatientBackfillDiscrepancyReason.SUBJECT_UUID_MISMATCH_IN_HISTORICAL_CONTROL,
                            involvedControlUuids = mismatchedSubjectControls.map { it.controlUuid },
                            diagnosticMessage = "Un control histórico vinculado contiene un patientSubjectUuid diferente al del vínculo SUBJECT_SELF."
                        )
                    )
                    continue
                }

                // Verificación de DNI contra el vínculo DOCUMENT_DNI activo del sujeto
                val activeDniLink = activeDniLinks.firstOrNull()
                val validDnisInControls = evidences
                    .map { it.rawDniTrimmed }
                    .filter { repository.isValidPeruvianDniInternal(it) }
                    .distinct()

                var dniDiscrepancy: PatientBackfillDiscrepancy? = null
                var recoveredDni = ""
                if (activeDniLink != null) {
                    val activeDniHmac = activeDniLink.linkedIdentityKeyHmac
                    for (candidateDni in validDnisInControls) {
                        val candidateHmac = repository.computeDniIdentityHmac(candidateDni)
                        if (candidateHmac == activeDniHmac) {
                            recoveredDni = candidateDni
                        } else {
                            val otherOwner = activeDniOwnerByHmac[candidateHmac]
                            val reason = if (otherOwner != null && otherOwner.patientSubjectHmac != subjectHmac) {
                                PatientBackfillDiscrepancyReason.DNI_CONFLICT_OWNED_BY_ANOTHER_SUBJECT
                            } else {
                                PatientBackfillDiscrepancyReason.CONFLICTING_UNVERIFIED_DNI_ACROSS_CONTROLS
                            }
                            dniDiscrepancy = PatientBackfillDiscrepancy(
                                patientSubjectUuid = subjectUuid,
                                patientSubjectHmac = subjectHmac,
                                reason = reason,
                                involvedControlUuids = involvedControlUuids,
                                diagnosticMessage = "Discrepancia entre el DNI presente en controles históricos y el vínculo DOCUMENT_DNI activo del sujeto."
                            )
                            break
                        }
                    }
                } else {
                    // Sin vínculo DOCUMENT_DNI activo: jamás incorporar un DNI no verificado, y detener si hay colisión o conflicto
                    val ownedByAnother = validDnisInControls.any { candidateDni ->
                        val owner = activeDniOwnerByHmac[repository.computeDniIdentityHmac(candidateDni)]
                        owner != null && owner.patientSubjectHmac != subjectHmac
                    }
                    if (ownedByAnother) {
                        dniDiscrepancy = PatientBackfillDiscrepancy(
                            patientSubjectUuid = subjectUuid,
                            patientSubjectHmac = subjectHmac,
                            reason = PatientBackfillDiscrepancyReason.DNI_CONFLICT_OWNED_BY_ANOTHER_SUBJECT,
                            involvedControlUuids = involvedControlUuids,
                            diagnosticMessage = "Un control histórico del sujeto contiene un DNI asignado activamente a otro paciente."
                        )
                    } else if (validDnisInControls.size > 1) {
                        dniDiscrepancy = PatientBackfillDiscrepancy(
                            patientSubjectUuid = subjectUuid,
                            patientSubjectHmac = subjectHmac,
                            reason = PatientBackfillDiscrepancyReason.CONFLICTING_UNVERIFIED_DNI_ACROSS_CONTROLS,
                            involvedControlUuids = involvedControlUuids,
                            diagnosticMessage = "Controles históricos del mismo sujeto presentan múltiples DNI distintos sin vínculo DOCUMENT_DNI verificado."
                        )
                    }
                }
                if (dniDiscrepancy != null) {
                    discrepancies.add(dniDiscrepancy)
                    continue
                }

                // Conflicto de fecha de nacimiento
                val birthDates = buildSet {
                    evidences.map { it.fechaNacimiento }.filter { it.isNotEmpty() }.forEach { add(it) }
                    val selfBirth = selfLink.metadata.birthDateSnapshot.trim()
                    if (selfBirth.isNotEmpty()) add(selfBirth)
                }
                if (birthDates.size > 1) {
                    discrepancies.add(
                        PatientBackfillDiscrepancy(
                            patientSubjectUuid = subjectUuid,
                            patientSubjectHmac = subjectHmac,
                            reason = PatientBackfillDiscrepancyReason.CONFLICTING_BIRTH_DATE_ACROSS_CONTROLS,
                            involvedControlUuids = involvedControlUuids,
                            diagnosticMessage = "Se detectaron fechas de nacimiento contradictorias entre controles históricos del mismo sujeto."
                        )
                    )
                    continue
                }

                // Conflicto de sexo biológico
                val distinctSexes = evidences.map { it.sexo }.distinct()
                if (distinctSexes.size > 1) {
                    discrepancies.add(
                        PatientBackfillDiscrepancy(
                            patientSubjectUuid = subjectUuid,
                            patientSubjectHmac = subjectHmac,
                            reason = PatientBackfillDiscrepancyReason.CONFLICTING_SEX_ACROSS_CONTROLS,
                            involvedControlUuids = involvedControlUuids,
                            diagnosticMessage = "Se detectaron valores contradictorios de sexo biológico entre controles históricos del mismo sujeto."
                        )
                    )
                    continue
                }

                // Conflicto de nombre registrado
                val normalizedNames = evidences
                    .map { it.displayName }
                    .filter { it.isNotBlank() }
                    .map { normalizeNameForConflictCheck(it) }
                    .distinct()
                if (normalizedNames.size > 1) {
                    discrepancies.add(
                        PatientBackfillDiscrepancy(
                            patientSubjectUuid = subjectUuid,
                            patientSubjectHmac = subjectHmac,
                            reason = PatientBackfillDiscrepancyReason.CONFLICTING_NAME_ACROSS_CONTROLS,
                            involvedControlUuids = involvedControlUuids,
                            diagnosticMessage = "Se detectaron nombres contradictorios entre controles históricos del mismo sujeto; se detiene para revisión profesional."
                        )
                    )
                    continue
                }

                // 5) Construcción segura y conservadora de la ficha maestra histórica (jamás separa nombres por espacios)
                val latestEvidence = evidences.maxByOrNull { it.updatedAtEpochMillis }
                val latestNamedEvidence = evidences
                    .filter { it.displayName.isNotBlank() }
                    .maxByOrNull { it.updatedAtEpochMillis }

                val useStructuredSeparate = latestNamedEvidence != null &&
                    latestNamedEvidence.nameStructureMode == PatientNameStructureMode.STRUCTURED_SEPARATE &&
                    (latestNamedEvidence.firstNames.isNotEmpty() || latestNamedEvidence.lastNames.isNotEmpty())

                val finalMode: PatientNameStructureMode
                val finalFirstNames: String
                val finalLastNames: String
                val finalLegacyCombined: String
                if (useStructuredSeparate && latestNamedEvidence != null) {
                    finalMode = PatientNameStructureMode.STRUCTURED_SEPARATE
                    finalFirstNames = latestNamedEvidence.firstNames
                    finalLastNames = latestNamedEvidence.lastNames
                    finalLegacyCombined = ""
                } else {
                    finalMode = PatientNameStructureMode.LEGACY_COMBINED_UNCONFIRMED
                    finalFirstNames = ""
                    finalLastNames = ""
                    finalLegacyCombined = latestNamedEvidence?.legacyCombinedFullName
                        ?.ifBlank { latestNamedEvidence.displayName }
                        ?: selfLink.metadata.patientAliasSnapshot.trim()
                }

                val createdAt = (evidences.map { it.createdAtEpochMillis } + selfLink.createdAtEpochMillis)
                    .filter { it > 0L }
                    .minOrNull()
                    ?: clockEpochMillis()
                val updatedAt = (evidences.map { it.updatedAtEpochMillis } + selfLink.updatedAtEpochMillis)
                    .filter { it > 0L }
                    .maxOrNull()
                    ?: createdAt

                val payload = PersistedPatientProfilePayload(
                    patientSubjectUuid = subjectUuid,
                    nameStructureMode = finalMode,
                    firstNames = finalFirstNames,
                    lastNames = finalLastNames,
                    legacyCombinedFullName = finalLegacyCombined,
                    dni = recoveredDni,
                    fechaNacimiento = birthDates.firstOrNull().orEmpty(),
                    sexoCode = latestEvidence?.sexo?.name,
                    esPrematuro = latestEvidence?.esPrematuro ?: false,
                    egSemanas = if (latestEvidence?.esPrematuro == true || latestEvidence?.ediEgRegistrada == true) {
                        latestEvidence.egSemanas
                    } else {
                        null
                    },
                    egDias = latestEvidence?.egDias ?: 0,
                    ediBirthMaturityCondition = latestEvidence?.ediBirthMaturityCondition?.name
                        ?: EdiBirthMaturityCondition.UNSPECIFIED.name,
                    ediEgRegistrada = latestEvidence?.ediEgRegistrada ?: false
                )

                val entity = PersistedPatientProfileCodec.encryptToEntity(
                    payload = payload,
                    patientSubjectHmac = subjectHmac,
                    cipherProvider = cipherProvider,
                    recordStatus = PersistedPatientRecordStatus.ACTIVE,
                    isActivePatient = false,
                    sourceOrigin = PatientSourceOrigin.BACKFILLED_FROM_ROOM_V3,
                    createdAtEpochMillis = createdAt,
                    updatedAtEpochMillis = updatedAt,
                    monotonicRevision = 1L
                )
                pendingEntitiesToInsert.add(entity)
            }

            // 6) Inserción idempotente en transacción única (jamás sobrescribe registros ya existentes)
            if (pendingEntitiesToInsert.isNotEmpty()) {
                db.withTransaction {
                    for (entity in pendingEntitiesToInsert) {
                        val existing = patientDao.getBySubjectUuid(entity.patientSubjectUuid)
                            ?: patientDao.getBySubjectHmac(entity.patientSubjectHmac)
                        if (existing != null) {
                            skippedAlreadyExistingUuids.add(entity.patientSubjectUuid)
                            continue
                        }
                        val rowId = patientDao.insertIgnore(entity)
                        if (rowId != -1L) {
                            createdUuids.add(entity.patientSubjectUuid)
                        } else {
                            skippedAlreadyExistingUuids.add(entity.patientSubjectUuid)
                        }
                    }
                }
            }

            RoomV3PatientBackfillReport(
                scannedActiveSubjectsCount = verifiableSubjects.size,
                createdPatientMasterUuids = createdUuids.toList(),
                skippedAlreadyExistingUuids = skippedAlreadyExistingUuids.distinct(),
                skippedLegacyWithoutVerifiableIdentityCount = skippedLegacyCount,
                discrepancies = discrepancies.toList(),
                corruptedLinkCount = corruptedLinkCount,
                wasIdempotentNoOp = createdUuids.isEmpty()
            )
        }

    // =========================================================================
    // HISTORIAL CLÍNICO FILTRADO ESTRICTAMENTE POR IDENTIDAD ESTABLE DEL PACIENTE
    // =========================================================================

    suspend fun listSavedEvaluationSummariesForPatient(
        patientSubjectUuid: String
    ): List<SavedEvaluationSummary> {
        val cleanSubject = patientSubjectUuid.trim()
        if (!PatientSubjectIdGenerator.isValidPatientSubjectUuid(cleanSubject)) {
            return emptyList()
        }
        val subjectHmac = repository.computePatientSubjectHmac(cleanSubject)
        val linkDao = identityLinkDaoProvider()

        val activeCredUuidsForSubject: Set<String> = if (linkDao != null) {
            try {
                linkDao.listActiveLinksBySubjectAndType(
                    patientSubjectHmac = subjectHmac,
                    linkedIdentityType = PatientIdentityLinkType.CRED_CONTROL_UUID.name
                )
                    .map { it.linkedCredEvaluationUuid.trim() }
                    .filter { it.isNotEmpty() }
                    .toSet()
            } catch (_: Throwable) {
                emptySet()
            }
        } else {
            emptySet()
        }

        val entities = try {
            evaluationDao.listAllOrderedByUpdatedDesc()
        } catch (_: Throwable) {
            emptyList()
        }

        return entities.mapNotNull { entity ->
            val evalUuid = entity.evaluationUuid.trim()
            val summary = try {
                repository.decryptSummaryOnlyInternal(entity)
            } catch (_: Throwable) {
                return@mapNotNull null
            }

            // 1) Coincidencia verificada por vínculo activo CRED_CONTROL_UUID en Room v3
            if (evalUuid in activeCredUuidsForSubject) {
                return@mapNotNull summary
            }

            // 2) Coincidencia directa por patientSubjectUuid estable embebido, solo si NO pertenece activamente a otro sujeto
            val embeddedSubject = summary.patientIdentification.patientSubjectUuid?.trim()
            if (embeddedSubject == cleanSubject) {
                val activeOwner = try {
                    linkDao?.findActiveLinkByCredEvaluationUuid(evalUuid)
                } catch (_: Throwable) {
                    null
                }
                if (activeOwner == null || activeOwner.patientSubjectHmac == subjectHmac) {
                    return@mapNotNull summary
                }
            }

            // Jamás incluir por coincidencia de nombres, apellidos, sexo o fecha de nacimiento
            null
        }
    }

    suspend fun listUnlinkedLegacyEvaluationSummaries(): List<SavedEvaluationSummary> {
        val linkDao = identityLinkDaoProvider()
        val patientDao = patientDaoProvider()

        val activelyLinkedCredUuids: Set<String> = if (linkDao != null) {
            try {
                linkDao.listAllOrderedByUpdatedDesc()
                    .filter {
                        it.linkStatus == PatientIdentityLinkStatus.ACTIVE.name &&
                            it.linkedIdentityType == PatientIdentityLinkType.CRED_CONTROL_UUID.name &&
                            it.linkedCredEvaluationUuid.isNotBlank()
                    }
                    .map { it.linkedCredEvaluationUuid.trim() }
                    .toSet()
            } catch (_: Throwable) {
                emptySet()
            }
        } else {
            emptySet()
        }

        val knownSubjectUuids: Set<String> = if (patientDao != null) {
            try {
                patientDao.listAllOrderedByUpdatedDesc().map { it.patientSubjectUuid }.toSet()
            } catch (_: Throwable) {
                emptySet()
            }
        } else {
            emptySet()
        }

        val entities = try {
            evaluationDao.listAllOrderedByUpdatedDesc()
        } catch (_: Throwable) {
            emptyList()
        }

        return entities.mapNotNull { entity ->
            val evalUuid = entity.evaluationUuid.trim()
            if (evalUuid in activelyLinkedCredUuids) {
                return@mapNotNull null
            }
            val summary = try {
                repository.decryptSummaryOnlyInternal(entity)
            } catch (_: Throwable) {
                return@mapNotNull null
            }
            val embeddedSubject = summary.patientIdentification.patientSubjectUuid?.trim()
            val hasVerifiedKnownSubject = embeddedSubject != null &&
                PatientSubjectIdGenerator.isValidPatientSubjectUuid(embeddedSubject) &&
                embeddedSubject in knownSubjectUuids
            if (hasVerifiedKnownSubject) {
                null
            } else {
                summary
            }
        }
    }

    suspend fun listFilteredEdiHistoryForPatient(
        patientSubjectUuid: String
    ): PatientFilteredEdiHistoryResult {
        val cleanSubject = patientSubjectUuid.trim()
        val patientEvaluations = listSavedEvaluationSummariesForPatient(cleanSubject)
        val unlinkedCount = listUnlinkedLegacyEvaluationSummaries().size
        return PatientFilteredEdiHistoryResult(
            patientSubjectUuid = cleanSubject,
            patientEvaluations = patientEvaluations,
            unlinkedLegacyEvaluationsCount = unlinkedCount
        )
    }

    suspend fun listSavedHuancaSummariesForPatientMaster(
        patientSubjectUuid: String
    ): List<SavedHuancaEvaluationSummary> {
        val cleanSubject = patientSubjectUuid.trim()
        if (!PatientSubjectIdGenerator.isValidPatientSubjectUuid(cleanSubject)) {
            return emptyList()
        }
        val masterDni = when (val loaded = getPatientMasterBySubjectUuid(cleanSubject)) {
            is PatientMasterLoadResult.Found -> loaded.patient.dni
            else -> ""
        }
        return repository.listSavedHuancaSummariesForPatient(
            linkedCredEvaluationUuid = "",
            dniTrimmed = masterDni,
            patientSubjectUuid = cleanSubject
        )
    }

    private suspend fun mapDniConstraintConflictOrFailure(
        linkDao: PatientIdentityLinkDao,
        cleanDni: String,
        cause: SQLiteConstraintException
    ): PatientMasterOperationResult {
        if (repository.isValidPeruvianDniInternal(cleanDni)) {
            val conflicting = try {
                linkDao.findActiveLinkByTypeAndTargetKey(
                    linkedIdentityType = PatientIdentityLinkType.DOCUMENT_DNI.name,
                    linkedIdentityKeyHmac = repository.computeDniIdentityHmac(cleanDni)
                )
            } catch (_: Throwable) {
                null
            }
            if (conflicting != null) {
                val masked = repository.maskDniForAuditInternal(cleanDni)
                return PatientMasterOperationResult.ConflictDniAssignedToAnotherPatient(
                    conflictingOwnerSubjectUuid = tryDecodeConflictingOwnerSubjectUuid(conflicting),
                    conflictingOwnerSubjectHmac = conflicting.patientSubjectHmac,
                    conflictingLinkUuid = conflicting.linkUuid,
                    maskedDni = masked,
                    message = "Restricción SQL de exclusividad: el DNI $masked ya pertenece activamente a otro paciente."
                )
            }
        }
        return PatientMasterOperationResult.Failure(
            reason = "Restricción SQL de integridad rechazada en transacción de paciente maestro: ${sanitizeErrorMessage(cause.message, cleanDni)}",
            cause = cause
        )
    }
}
