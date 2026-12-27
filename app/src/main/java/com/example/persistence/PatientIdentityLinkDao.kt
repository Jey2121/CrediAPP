package com.example.persistence

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/**
 * Room v3 (Hallazgos 1A y 1B — Opción B):
 * DAO transaccional para la tabla auxiliar independiente `persisted_patient_identity_links`.
 *
 * Todas las operaciones de escritura utilizan [OnConflictStrategy.ABORT] y `@Transaction` para
 * garantizar atomicidad estricta y respeto absoluto de las restricciones `UNIQUE` y los triggers
 * `BEFORE INSERT` / `BEFORE UPDATE` de SQLite.
 */
@Dao
interface PatientIdentityLinkDao {

    @Query("SELECT * FROM persisted_patient_identity_links WHERE link_uuid = :linkUuid LIMIT 1")
    suspend fun getByLinkUuid(linkUuid: String): PersistedPatientIdentityLinkEntity?

    @Query("SELECT * FROM persisted_patient_identity_links ORDER BY updated_at_epoch_millis DESC, monotonic_revision DESC")
    suspend fun listAllOrderedByUpdatedDesc(): List<PersistedPatientIdentityLinkEntity>

    @Query(
        """
        SELECT * FROM persisted_patient_identity_links
        WHERE patient_subject_hmac = :patientSubjectHmac
          AND link_status = 'ACTIVE'
        ORDER BY updated_at_epoch_millis DESC, monotonic_revision DESC
        """
    )
    suspend fun listActiveLinksForSubject(
        patientSubjectHmac: String
    ): List<PersistedPatientIdentityLinkEntity>

    @Query(
        """
        SELECT * FROM persisted_patient_identity_links
        WHERE patient_subject_hmac = :patientSubjectHmac
          AND link_status = 'ACTIVE'
        ORDER BY updated_at_epoch_millis DESC, monotonic_revision DESC
        """
    )
    fun observeActiveLinksForSubject(
        patientSubjectHmac: String
    ): Flow<List<PersistedPatientIdentityLinkEntity>>

    @Query(
        """
        SELECT * FROM persisted_patient_identity_links
        WHERE patient_subject_hmac = :patientSubjectHmac
        ORDER BY updated_at_epoch_millis DESC, monotonic_revision DESC
        """
    )
    suspend fun listAllLinksForSubjectIncludingRevoked(
        patientSubjectHmac: String
    ): List<PersistedPatientIdentityLinkEntity>

    @Query(
        """
        SELECT * FROM persisted_patient_identity_links
        WHERE patient_subject_hmac = :patientSubjectHmac
          AND linked_identity_type = :linkedIdentityType
          AND link_status = 'ACTIVE'
        ORDER BY updated_at_epoch_millis DESC, monotonic_revision DESC
        """
    )
    suspend fun listActiveLinksBySubjectAndType(
        patientSubjectHmac: String,
        linkedIdentityType: String
    ): List<PersistedPatientIdentityLinkEntity>

    @Query(
        """
        SELECT * FROM persisted_patient_identity_links
        WHERE linked_identity_key_hmac = :linkedIdentityKeyHmac
          AND link_status = 'ACTIVE'
        LIMIT 1
        """
    )
    suspend fun findActiveLinkByTargetKey(
        linkedIdentityKeyHmac: String
    ): PersistedPatientIdentityLinkEntity?

    @Query(
        """
        SELECT * FROM persisted_patient_identity_links
        WHERE linked_identity_type = :linkedIdentityType
          AND linked_identity_key_hmac = :linkedIdentityKeyHmac
          AND link_status = 'ACTIVE'
        LIMIT 1
        """
    )
    suspend fun findActiveLinkByTypeAndTargetKey(
        linkedIdentityType: String,
        linkedIdentityKeyHmac: String
    ): PersistedPatientIdentityLinkEntity?

    @Query(
        """
        SELECT * FROM persisted_patient_identity_links
        WHERE linked_cred_evaluation_uuid = :linkedCredEvaluationUuid
          AND link_status = 'ACTIVE'
        LIMIT 1
        """
    )
    suspend fun findActiveLinkByCredEvaluationUuid(
        linkedCredEvaluationUuid: String
    ): PersistedPatientIdentityLinkEntity?

    @Query("SELECT COUNT(*) FROM persisted_patient_identity_links")
    suspend fun countAll(): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertStrict(entity: PersistedPatientIdentityLinkEntity): Long

    @Update
    suspend fun updateStrict(entity: PersistedPatientIdentityLinkEntity): Int

    @Transaction
    suspend fun insertMultipleLinksAtomically(
        entities: List<PersistedPatientIdentityLinkEntity>
    ): Boolean {
        for (entity in entities) {
            val rowId = insertStrict(entity)
            if (rowId == -1L) {
                throw IllegalStateException("Fallo de inserción atómica para el vínculo ${entity.linkUuid}.")
            }
        }
        return true
    }

    /**
     * Reemplaza atómicamente el/los vínculo(s) `DOCUMENT_DNI` activos de un mismo paciente por el
     * nuevo vínculo `DOCUMENT_DNI` corregido.
     *
     * Si la inserción del nuevo vínculo falla (por ejemplo, si el nuevo DNI ya pertenece activamente
     * a otro paciente y dispara `SQLiteConstraintException`), SQLite revierte automáticamente la
     * revocación del vínculo anterior, evitando cualquier estado parcial o pérdida de vínculo.
     */
    @Transaction
    suspend fun replaceActiveDniLinkAtomically(
        revokedPreviousLinks: List<PersistedPatientIdentityLinkEntity>,
        newActiveDniLink: PersistedPatientIdentityLinkEntity
    ): Boolean {
        for (revoked in revokedPreviousLinks) {
            val updated = updateStrict(revoked)
            if (updated != 1) {
                throw IllegalStateException("No se pudo revocar el vínculo DNI previo ${revoked.linkUuid}.")
            }
        }
        val rowId = insertStrict(newActiveDniLink)
        if (rowId == -1L) {
            throw IllegalStateException("No se pudo insertar el nuevo vínculo DNI ${newActiveDniLink.linkUuid}.")
        }
        return true
    }

    /**
     * Revoca explícitamente un vínculo de identidad erróneo (`REVOKED_BY_CORRECTION`),
     * liberando sus claves de exclusividad activa (`NULL`) y conservando la fila para auditoría.
     */
    @Transaction
    suspend fun revokeLinkAtomically(
        revokedEntity: PersistedPatientIdentityLinkEntity
    ): Boolean {
        val existing = getByLinkUuid(revokedEntity.linkUuid) ?: return false
        if (existing.monotonicRevision >= revokedEntity.monotonicRevision) {
            return false
        }
        return updateStrict(revokedEntity) == 1
    }
}
