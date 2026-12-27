package com.example.persistence

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/**
 * HUANCA-03B:
 * DAO Room con garantías transaccionales para persistencia de evaluaciones de Huanca Test
 * en la tabla independiente `persisted_huanca_evaluations`.
 */
@Dao
interface HuancaEvaluationDao {

    @Query("SELECT * FROM persisted_huanca_evaluations WHERE huanca_evaluation_uuid = :huancaEvaluationUuid LIMIT 1")
    suspend fun getByUuid(huancaEvaluationUuid: String): PersistedHuancaEvaluationEntity?

    @Query("SELECT * FROM persisted_huanca_evaluations WHERE is_active_draft = 1 ORDER BY updated_at_epoch_millis DESC, monotonic_revision DESC LIMIT 1")
    suspend fun getActiveDraft(): PersistedHuancaEvaluationEntity?

    @Query(
        """
        SELECT * FROM persisted_huanca_evaluations
        WHERE status = 'DRAFT'
          AND (linked_cred_evaluation_uuid = :linkedCredEvaluationUuid OR patient_identity_hmac = :patientIdentityHmac)
        ORDER BY is_active_draft DESC, updated_at_epoch_millis DESC, monotonic_revision DESC
        LIMIT 1
        """
    )
    suspend fun getLatestDraftForPatient(
        linkedCredEvaluationUuid: String,
        patientIdentityHmac: String
    ): PersistedHuancaEvaluationEntity?

    @Query(
        """
        SELECT * FROM persisted_huanca_evaluations
        WHERE linked_cred_evaluation_uuid = :linkedCredEvaluationUuid
           OR patient_identity_hmac = :patientIdentityHmac
        ORDER BY updated_at_epoch_millis DESC, monotonic_revision DESC
        """
    )
    suspend fun listByPatientOrderedByUpdatedDesc(
        linkedCredEvaluationUuid: String,
        patientIdentityHmac: String
    ): List<PersistedHuancaEvaluationEntity>

    @Query(
        """
        SELECT * FROM persisted_huanca_evaluations
        WHERE linked_cred_evaluation_uuid = :linkedCredEvaluationUuid
           OR patient_identity_hmac = :patientIdentityHmac
        ORDER BY updated_at_epoch_millis DESC, monotonic_revision DESC
        """
    )
    fun observeByPatientOrderedByUpdatedDesc(
        linkedCredEvaluationUuid: String,
        patientIdentityHmac: String
    ): Flow<List<PersistedHuancaEvaluationEntity>>

    /**
     * Room v3 (Hallazgos 1A y 1B):
     * Consulta unificada del historial de evaluaciones de Huanca Test para un paciente usando
     * el conjunto verificado de `linked_cred_evaluation_uuid` y `patient_identity_hmac` resuelto
     * desde `persisted_patient_identity_links` + claves directas compatibles con Room v2.
     */
    @Query(
        """
        SELECT * FROM persisted_huanca_evaluations
        WHERE linked_cred_evaluation_uuid IN (:linkedCredEvaluationUuids)
           OR patient_identity_hmac IN (:patientIdentityHmacs)
        ORDER BY updated_at_epoch_millis DESC, monotonic_revision DESC
        """
    )
    suspend fun listByVerifiedIdentityGraphOrderedByUpdatedDesc(
        linkedCredEvaluationUuids: List<String>,
        patientIdentityHmacs: List<String>
    ): List<PersistedHuancaEvaluationEntity>

    @Query("SELECT * FROM persisted_huanca_evaluations ORDER BY updated_at_epoch_millis DESC, monotonic_revision DESC")
    suspend fun listAllOrderedByUpdatedDesc(): List<PersistedHuancaEvaluationEntity>

    @Query("SELECT COUNT(*) FROM persisted_huanca_evaluations")
    suspend fun countAll(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrReplaceInternal(entity: PersistedHuancaEvaluationEntity): Long

    @Query("UPDATE persisted_huanca_evaluations SET is_active_draft = 0 WHERE is_active_draft = 1 AND huanca_evaluation_uuid != :exceptUuid")
    suspend fun clearActiveDraftExcept(exceptUuid: String)

    @Query("UPDATE persisted_huanca_evaluations SET is_active_draft = 0 WHERE is_active_draft = 1")
    suspend fun clearAllActiveDraftFlags()

    @Query("UPDATE persisted_huanca_evaluations SET is_active_draft = 1 WHERE huanca_evaluation_uuid = :huancaEvaluationUuid")
    suspend fun markSingleActiveDraftInternal(huancaEvaluationUuid: String): Int

    @Query("DELETE FROM persisted_huanca_evaluations WHERE huanca_evaluation_uuid = :huancaEvaluationUuid")
    suspend fun deleteByUuid(huancaEvaluationUuid: String): Int

    @Query("DELETE FROM persisted_huanca_evaluations")
    suspend fun deleteAll(): Int

    /**
     * Guarda una evaluación de Huanca Test de forma atómica verificando la revisión monotónica:
     * - Si ya existe una fila para [entity.huancaEvaluationUuid] con `monotonicRevision > entity.monotonicRevision`,
     *   rechaza la escritura obsoleta y devuelve `false`.
     * - Si la evaluación ya fue finalizada (`status == 'COMPLETED_READ_ONLY'`) y se intenta sobrescribir
     *   con un borrador (`status == 'DRAFT'`), rechaza la degradación para proteger el registro histórico.
     * - Si [entity.isActiveDraft] es `true`, desactiva atómicamente `is_active_draft` de cualquier
     *   otra evaluación Huanca en la misma transacción SQLite.
     */
    @Transaction
    suspend fun upsertAtomicallyWithRevisionGuard(entity: PersistedHuancaEvaluationEntity): Boolean {
        val existing = getByUuid(entity.huancaEvaluationUuid)
        if (existing != null && existing.monotonicRevision > entity.monotonicRevision) {
            return false
        }
        if (existing != null && existing.status == "COMPLETED_READ_ONLY") {
            return false
        }
        if (entity.isActiveDraft) {
            clearActiveDraftExcept(entity.huancaEvaluationUuid)
        }
        val rowId = insertOrReplaceInternal(entity)
        return rowId != -1L
    }

    /**
     * Selecciona una evaluación Huanca existente como el borrador activo sin alterar su revisión
     * monotónica ni su marca de tiempo de último guardado clínico.
     */
    @Transaction
    suspend fun selectExclusiveActiveDraftPreservingMetadata(huancaEvaluationUuid: String): Boolean {
        val existing = getByUuid(huancaEvaluationUuid) ?: return false
        clearActiveDraftExcept(huancaEvaluationUuid)
        return if (existing.status == "DRAFT") {
            markSingleActiveDraftInternal(huancaEvaluationUuid) > 0
        } else {
            true
        }
    }
}
