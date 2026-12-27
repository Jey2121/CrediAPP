package com.example.persistence

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/**
 * Room v4 — Lote 1:
 * DAO transaccional para la tabla cifrada `persisted_patients`.
 *
 * Todas las operaciones de activación y cambio de paciente activo ejecutan transiciones
 * atómicas respaldadas por el índice `UNIQUE` (`active_patient_exclusivity_key`) y los
 * triggers SQLite `BEFORE INSERT`/`BEFORE UPDATE`.
 */
@Dao
interface PatientDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertStrict(entity: PersistedPatientEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(entity: PersistedPatientEntity): Long

    @Update
    suspend fun updateStrict(entity: PersistedPatientEntity): Int

    @Query(
        """
        SELECT * FROM persisted_patients
        WHERE patient_subject_uuid = :subjectUuid
        LIMIT 1
        """
    )
    suspend fun getBySubjectUuid(subjectUuid: String): PersistedPatientEntity?

    @Query(
        """
        SELECT * FROM persisted_patients
        WHERE patient_subject_hmac = :subjectHmac
        LIMIT 1
        """
    )
    suspend fun getBySubjectHmac(subjectHmac: String): PersistedPatientEntity?

    @Query(
        """
        SELECT * FROM persisted_patients
        WHERE active_patient_exclusivity_key = 'CURRENT_ACTIVE_PATIENT'
          AND is_active_patient = 1
          AND record_status = 'ACTIVE'
        LIMIT 1
        """
    )
    suspend fun getActivePatient(): PersistedPatientEntity?

    @Query(
        """
        SELECT * FROM persisted_patients
        WHERE active_patient_exclusivity_key = 'CURRENT_ACTIVE_PATIENT'
          AND is_active_patient = 1
          AND record_status = 'ACTIVE'
        LIMIT 1
        """
    )
    fun observeActivePatient(): Flow<PersistedPatientEntity?>

    @Query(
        """
        SELECT * FROM persisted_patients
        WHERE record_status = 'ACTIVE'
        ORDER BY updated_at_epoch_millis DESC, created_at_epoch_millis DESC
        """
    )
    suspend fun listActiveRecordsOrderedByUpdatedDesc(): List<PersistedPatientEntity>

    @Query(
        """
        SELECT * FROM persisted_patients
        WHERE record_status = 'ACTIVE'
        ORDER BY updated_at_epoch_millis DESC, created_at_epoch_millis DESC
        """
    )
    fun observeActiveRecordsOrderedByUpdatedDesc(): Flow<List<PersistedPatientEntity>>

    @Query(
        """
        SELECT * FROM persisted_patients
        ORDER BY updated_at_epoch_millis DESC, created_at_epoch_millis DESC
        """
    )
    suspend fun listAllOrderedByUpdatedDesc(): List<PersistedPatientEntity>

    @Query("SELECT COUNT(*) FROM persisted_patients WHERE is_active_patient = 1")
    suspend fun countActivePatients(): Int

    @Query("SELECT COUNT(*) FROM persisted_patients")
    suspend fun countAllPatients(): Int

    @Query(
        """
        UPDATE persisted_patients
        SET is_active_patient = 0,
            active_patient_exclusivity_key = NULL
        WHERE is_active_patient = 1
           OR active_patient_exclusivity_key IS NOT NULL
        """
    )
    suspend fun clearActivePatientFlags(): Int

    @Query(
        """
        UPDATE persisted_patients
        SET is_active_patient = 1,
            active_patient_exclusivity_key = 'CURRENT_ACTIVE_PATIENT',
            updated_at_epoch_millis = :updatedAtEpochMillis,
            monotonic_revision = monotonic_revision + 1
        WHERE patient_subject_uuid = :targetSubjectUuid
          AND record_status = 'ACTIVE'
        """
    )
    suspend fun markSingleActivePatient(
        targetSubjectUuid: String,
        updatedAtEpochMillis: Long
    ): Int

    @Query(
        """
        UPDATE persisted_patients
        SET record_status = 'INACTIVE_ARCHIVED',
            is_active_patient = 0,
            active_patient_exclusivity_key = NULL,
            updated_at_epoch_millis = :updatedAtEpochMillis,
            monotonic_revision = monotonic_revision + 1
        WHERE patient_subject_uuid = :targetSubjectUuid
          AND record_status = 'ACTIVE'
        """
    )
    suspend fun archivePatientAtomically(
        targetSubjectUuid: String,
        updatedAtEpochMillis: Long
    ): Int

    /**
     * Cambia atómicamente el paciente activo hacia [targetSubjectUuid].
     *
     * Si el paciente destino no existe o se encuentra en estado `INACTIVE_ARCHIVED`,
     * lanza [IllegalStateException] dentro de la transacción SQLite para ejecutar `ROLLBACK`
     * completo y conservar intacto al paciente activo anterior.
     */
    @Transaction
    suspend fun switchActivePatientAtomically(
        targetSubjectUuid: String,
        updatedAtEpochMillis: Long
    ) {
        val cleanTarget = targetSubjectUuid.trim()
        require(cleanTarget.isNotEmpty()) {
            "No se puede activar un paciente con patient_subject_uuid vacío."
        }
        clearActivePatientFlags()
        val updatedRows = markSingleActivePatient(
            targetSubjectUuid = cleanTarget,
            updatedAtEpochMillis = updatedAtEpochMillis
        )
        if (updatedRows != 1) {
            throw IllegalStateException(
                "Cambio de paciente activo revertido: no existe un registro ACTIVE para '$cleanTarget'."
            )
        }
    }

    /**
     * Inserta un nuevo paciente maestro y lo marca como único paciente activo de forma atómica.
     * Si la inserción falla por restricción UNIQUE o trigger SQLite, toda la transacción
     * hace `ROLLBACK` y el paciente activo previo se mantiene intacto.
     */
    @Transaction
    suspend fun insertAsExclusiveActivePatientAtomically(entity: PersistedPatientEntity) {
        require(
            entity.isActivePatient &&
                entity.recordStatus == PersistedPatientRecordStatus.ACTIVE.name &&
                entity.activePatientExclusivityKey == PersistedPatientEntity.ACTIVE_PATIENT_EXCLUSIVITY_TOKEN
        ) {
            "La entidad debe estar configurada como paciente ACTIVE con clave exclusiva válida."
        }
        clearActivePatientFlags()
        insertStrict(entity)
    }
}
