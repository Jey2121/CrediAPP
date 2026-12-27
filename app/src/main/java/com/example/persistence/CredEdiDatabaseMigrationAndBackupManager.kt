package com.example.persistence

import android.content.Context
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * Informe verificable del respaldo consistente generado antes de ejecutar una migración Room
 * (`v1 -> v2`, `v2 -> v3` o `v3 -> v4`).
 */
data class PreMigrationBackupVerificationReport(
    val isVerified: Boolean,
    val sourceDatabasePath: String,
    val backupDatabasePath: String,
    val sourceSchemaVersion: Int,
    val backupSchemaVersion: Int,
    val integrityCheckResult: String,
    val sourceEdiEvaluationCount: Int,
    val backupEdiEvaluationCount: Int,
    val verifiedEvaluationSha256Map: Map<String, String>,
    val failureReason: String? = null,
    val sourceHuancaEvaluationCount: Int = 0,
    val backupHuancaEvaluationCount: Int = 0,
    val verifiedHuancaSha256Map: Map<String, String> = emptyMap(),
    val sourceIdentityLinkCount: Int = 0,
    val backupIdentityLinkCount: Int = 0,
    val verifiedIdentityLinkDigestMap: Map<String, String> = emptyMap(),
    val verifiedEdiCipherDigestMap: Map<String, String> = emptyMap(),
    val verifiedHuancaCipherDigestMap: Map<String, String> = emptyMap(),
    val walCheckpointVerified: Boolean = true
)

/**
 * Resultado tipado y auditable de un intento de restauración desde un respaldo `v1`, `v2` o `v3`
 * (Hallazgo 5A, protección jerárquica Room v3 y Room v4).
 */
enum class BackupRestoreOutcome {
    /** Se rechazó la restauración porque la base activa está en versión `v2` íntegra. */
    REJECTED_HEALTHY_V2_DATABASE,

    /** Se rechazó la restauración porque la base activa está en versión `v3` íntegra. */
    REJECTED_HEALTHY_V3_DATABASE,

    /** Se rechazó la restauración porque la base activa está en versión `v4` íntegra. */
    REJECTED_HEALTHY_V4_DATABASE,

    /**
     * Se bloqueó la restauración automática porque la base `v2` está dañada y podría contener
     * evaluaciones posteriores a la migración `v1 -> v2`. Los archivos existentes se preservan
     * intactos en disco y se exige un procedimiento explícito y verificable de recuperación.
     */
    BLOCKED_DAMAGED_V2_REQUIRES_EXPLICIT_RECOVERY,

    /**
     * Se bloqueó la restauración automática porque la base `v3` está dañada y podría contener
     * evaluaciones o vínculos de identidad posteriores a la migración `v2 -> v3`.
     */
    BLOCKED_DAMAGED_V3_REQUIRES_EXPLICIT_RECOVERY,

    /**
     * Se bloqueó la restauración automática porque la base `v4` está dañada y podría contener
     * fichas maestras de pacientes, evaluaciones o vínculos posteriores a la migración `v3 -> v4`.
     */
    BLOCKED_DAMAGED_V4_REQUIRES_EXPLICIT_RECOVERY,

    /** Se restauró el respaldo `v1` únicamente ante una migración `v1 -> v2` abortada sin datos `v2`. */
    RESTORED_FOR_ABORTED_V1_MIGRATION,

    /** Se restauró el respaldo `v2` únicamente ante una migración `v2 -> v3` abortada sin datos `v3`. */
    RESTORED_FOR_ABORTED_V2_MIGRATION,

    /** Se restauró el respaldo `v3` únicamente ante una migración `v3 -> v4` abortada sin datos `v4`. */
    RESTORED_FOR_ABORTED_V3_MIGRATION,

    /**
     * Se ejecutó la recuperación explícita y controlada hacia `v1` tras preservar en disco una
     * copia forense verificada de los archivos `v2` dañados (`.db`, `-wal`, `-shm`).
     */
    RESTORED_V1_AFTER_EXPLICIT_FORENSIC_PRESERVATION,

    /**
     * Se ejecutó la recuperación explícita y controlada hacia `v2` tras preservar en disco una
     * copia forense verificada de los archivos `v3` dañados (`.db`, `-wal`, `-shm`).
     */
    RESTORED_V2_AFTER_EXPLICIT_FORENSIC_PRESERVATION,

    /**
     * Se ejecutó la recuperación explícita y controlada hacia `v3` tras preservar en disco una
     * copia forense verificada de los archivos `v4` dañados (`.db`, `-wal`, `-shm`).
     */
    RESTORED_V3_AFTER_EXPLICIT_FORENSIC_PRESERVATION,

    /** El archivo de respaldo no existe, está vacío o no superó `PRAGMA integrity_check`. */
    FAILED_BACKUP_MISSING_OR_UNHEALTHY
}

/**
 * Informe auditable del último intento de restauración de respaldo `v1`, `v2` o `v3`.
 */
data class BackupRestoreAttemptReport(
    val restored: Boolean,
    val outcome: BackupRestoreOutcome,
    val targetDatabasePath: String,
    val backupDatabasePath: String,
    val detectedTargetSchemaVersion: Int,
    val targetFilesPreservedOnDisk: Boolean,
    val forensicPreservedDatabasePath: String? = null,
    val diagnosticMessage: String
)

/**
 * Excepción emitida cuando el respaldo previo a la migración no supera la verificación de
 * consistencia o cuando la migración detecta una condición insegura.
 * Garantiza que la base de datos clínica original no sea modificada ni sobrescrita.
 */
class PreMigrationBackupVerificationException(
    message: String,
    cause: Throwable? = null
) : IllegalStateException(message, cause)

/**
 * HUANCA-03B (Secciones 2 y 3), Hallazgo 5A, Room v3 (Identidad Estable) y Room v4 (Pacientes Maestros):
 * Gestor de respaldo consistente, protección jerárquica contra sobrescritura regresiva (`v1`/`v2`/`v3`/`v4`)
 * y migraciones exclusivamente aditivas y no destructivas (`MIGRATION_1_2`, `MIGRATION_2_3` y `MIGRATION_3_4`).
 */
object CredEdiDatabaseMigrationAndBackupManager {

    const val BACKUP_SUFFIX = ".v1_verified_backup"
    const val BACKUP_V2_SUFFIX = ".v2_verified_backup"
    const val BACKUP_V3_SUFFIX = ".v3_verified_backup"
    const val FORENSIC_V2_PRESERVED_SUFFIX = ".v2_forensic_preserved"
    const val FORENSIC_V3_PRESERVED_SUFFIX = ".v3_forensic_preserved"
    const val FORENSIC_V4_PRESERVED_SUFFIX = ".v4_forensic_preserved"
    const val EXPLICIT_V1_RECOVERY_CONFIRMATION_TOKEN =
        "CONFIRM_EXPLICIT_V1_RECOVERY_PRESERVING_V2_FORENSIC_FILES"
    const val EXPLICIT_V2_RECOVERY_CONFIRMATION_TOKEN =
        "CONFIRM_EXPLICIT_V2_RECOVERY_PRESERVING_V3_FORENSIC_FILES"
    const val EXPLICIT_V3_RECOVERY_CONFIRMATION_TOKEN =
        "CONFIRM_EXPLICIT_V3_RECOVERY_PRESERVING_V4_FORENSIC_FILES"

    private val migrationLock = Any()

    @Volatile
    var lastBackupVerificationReport: PreMigrationBackupVerificationReport? = null
        private set

    @Volatile
    var lastV2BackupVerificationReport: PreMigrationBackupVerificationReport? = null
        private set

    @Volatile
    var lastV3BackupVerificationReport: PreMigrationBackupVerificationReport? = null
        private set

    @Volatile
    var lastRestoreAttemptReport: BackupRestoreAttemptReport? = null
        private set

    /**
     * Manejador no destructivo de errores SQLite: reemplaza a `DefaultDatabaseErrorHandler`
     * para garantizar que Android jamás elimine silenciosamente una base de datos corrupta
     * durante las inspecciones o verificaciones previas a la migración.
     */
    private val NON_DESTRUCTIVE_SQLITE_ERROR_HANDLER = DatabaseErrorHandler {
        // Preservación forense obligatoria: no eliminar ni sobrescribir archivos en disco.
    }

    /**
     * Migración explícita, aditiva y no destructiva de Room `v1` a `v2`.
     * - Conserva 100% intacta la tabla `persisted_evaluations` y todos sus índices/registros EDI.
     * - Crea únicamente la tabla independiente `persisted_huanca_evaluations` y sus 5 índices.
     * - Nunca ejecuta `DROP TABLE` ni modifica manualmente `PRAGMA user_version`.
     */
    val MIGRATION_1_2: Migration = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.query(
                "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = 'persisted_evaluations'"
            ).use { cursor ->
                val tableExists = cursor.moveToFirst() && cursor.getInt(0) > 0
                if (!tableExists) {
                    throw PreMigrationBackupVerificationException(
                        "Migración v1 -> v2 abortada: no se encontró la tabla 'persisted_evaluations' en la base de datos v1."
                    )
                }
            }

            db.execSQL(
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

            db.execSQL(
                """
                CREATE INDEX IF NOT EXISTS `index_persisted_huanca_evaluations_linked_cred_evaluation_uuid`
                ON `persisted_huanca_evaluations` (`linked_cred_evaluation_uuid`)
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE INDEX IF NOT EXISTS `index_persisted_huanca_evaluations_patient_identity_hmac`
                ON `persisted_huanca_evaluations` (`patient_identity_hmac`)
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE INDEX IF NOT EXISTS `index_persisted_huanca_evaluations_is_active_draft`
                ON `persisted_huanca_evaluations` (`is_active_draft`)
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE INDEX IF NOT EXISTS `index_persisted_huanca_evaluations_status`
                ON `persisted_huanca_evaluations` (`status`)
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE INDEX IF NOT EXISTS `index_persisted_huanca_evaluations_updated_at_epoch_millis`
                ON `persisted_huanca_evaluations` (`updated_at_epoch_millis`)
                """.trimIndent()
            )
        }
    }

    /**
     * Migración explícita, aditiva y no destructiva de Room `v2` a `v3` (Identidad Estable).
     * - Verifica que existan las tablas `persisted_evaluations` (EDI) y `persisted_huanca_evaluations` (Huanca).
     * - Crea únicamente la tabla auxiliar independiente `persisted_patient_identity_links`, sus 2 índices
     *   únicos de exclusividad activa, sus 3 índices de consulta y sus triggers `BEFORE INSERT`/`BEFORE UPDATE`.
     * - Comprueba que los conteos de filas de EDI y Huanca permanecen 100% intactos tras la migración.
     * - Nunca ejecuta `DROP TABLE`, `ALTER TABLE` destructivo ni modifica `PRAGMA user_version`.
     */
    val MIGRATION_2_3: Migration = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            val hasEdiTable = tableExists(db, "persisted_evaluations")
            val hasHuancaTable = tableExists(db, "persisted_huanca_evaluations")
            if (!hasEdiTable || !hasHuancaTable) {
                throw PreMigrationBackupVerificationException(
                    "Migración v2 -> v3 abortada: faltan tablas obligatorias de Room v2 (EDI=$hasEdiTable, Huanca=$hasHuancaTable)."
                )
            }

            val ediCountBefore = countRows(db, "persisted_evaluations")
            val huancaCountBefore = countRows(db, "persisted_huanca_evaluations")

            db.execSQL(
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

            db.execSQL(
                """
                CREATE UNIQUE INDEX IF NOT EXISTS `index_patient_identity_links_active_target_exclusivity`
                ON `persisted_patient_identity_links` (`active_target_exclusivity_key`)
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE UNIQUE INDEX IF NOT EXISTS `index_patient_identity_links_active_cred_eval_exclusivity`
                ON `persisted_patient_identity_links` (`active_cred_eval_exclusivity_key`)
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE INDEX IF NOT EXISTS `index_patient_identity_links_subject_status`
                ON `persisted_patient_identity_links` (`patient_subject_hmac`, `link_status`)
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE INDEX IF NOT EXISTS `index_patient_identity_links_target_key_status`
                ON `persisted_patient_identity_links` (`linked_identity_key_hmac`, `link_status`)
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE INDEX IF NOT EXISTS `index_patient_identity_links_linked_cred_evaluation_uuid`
                ON `persisted_patient_identity_links` (`linked_cred_evaluation_uuid`)
                """.trimIndent()
            )

            installPatientIdentityLinkIntegrityTriggers(db)

            val ediCountAfter = countRows(db, "persisted_evaluations")
            val huancaCountAfter = countRows(db, "persisted_huanca_evaluations")
            if (ediCountAfter != ediCountBefore || huancaCountAfter != huancaCountBefore) {
                throw PreMigrationBackupVerificationException(
                    "Migración v2 -> v3 abortada por discrepancia de conteos (EDI: $ediCountBefore->$ediCountAfter, Huanca: $huancaCountBefore->$huancaCountAfter)."
                )
            }
        }
    }

    /**
     * Instala de manera idempotente (`CREATE TRIGGER IF NOT EXISTS`) los triggers SQLite
     * `BEFORE INSERT` y `BEFORE UPDATE` sobre `persisted_patient_identity_links`.
     *
     * Se invoca tanto desde [MIGRATION_2_3] como desde `RoomDatabase.Callback.onCreate` / `onOpen`
     * para garantizar paridad exacta de restricciones entre bases Room v3 creadas desde cero y bases
     * migradas desde Room v2.
     */
    fun installPatientIdentityLinkIntegrityTriggers(db: SupportSQLiteDatabase) {
        if (!tableExists(db, PersistedPatientIdentityLinkEntity.TABLE_NAME)) {
            return
        }
        db.execSQL(
            """
            CREATE TRIGGER IF NOT EXISTS `trigger_patient_identity_links_validate_insert`
            BEFORE INSERT ON `persisted_patient_identity_links`
            BEGIN
                SELECT CASE
                    WHEN NEW.`link_status` NOT IN ('ACTIVE', 'REVOKED_BY_CORRECTION')
                        THEN RAISE(ABORT, 'Violación de integridad: link_status inválido')
                    WHEN NEW.`linked_identity_type` NOT IN ('SUBJECT_SELF', 'CRED_CONTROL_UUID', 'DOCUMENT_DNI')
                        THEN RAISE(ABORT, 'Violación de integridad: linked_identity_type inválido')
                    WHEN NEW.`linked_identity_type` = 'CRED_CONTROL_UUID' AND LENGTH(TRIM(NEW.`linked_cred_evaluation_uuid`)) = 0
                        THEN RAISE(ABORT, 'Violación de integridad: CRED_CONTROL_UUID requiere linked_cred_evaluation_uuid no vacío')
                    WHEN NEW.`linked_identity_type` IN ('SUBJECT_SELF', 'DOCUMENT_DNI') AND NEW.`linked_cred_evaluation_uuid` != ''
                        THEN RAISE(ABORT, 'Violación de integridad: SUBJECT_SELF y DOCUMENT_DNI deben usar linked_cred_evaluation_uuid vacío')
                    WHEN NEW.`link_status` = 'ACTIVE' AND (
                        NEW.`active_target_exclusivity_key` IS NULL OR
                        NEW.`active_target_exclusivity_key` != (NEW.`linked_identity_type` || '|' || NEW.`linked_identity_key_hmac`)
                    )
                        THEN RAISE(ABORT, 'Violación de integridad: active_target_exclusivity_key inválido para vínculo ACTIVE')
                    WHEN NEW.`link_status` = 'ACTIVE' AND NEW.`linked_identity_type` = 'CRED_CONTROL_UUID' AND (
                        NEW.`active_cred_eval_exclusivity_key` IS NULL OR
                        NEW.`active_cred_eval_exclusivity_key` != NEW.`linked_cred_evaluation_uuid`
                    )
                        THEN RAISE(ABORT, 'Violación de integridad: active_cred_eval_exclusivity_key inválido para CRED_CONTROL_UUID ACTIVE')
                    WHEN NEW.`link_status` = 'ACTIVE' AND NEW.`linked_identity_type` IN ('SUBJECT_SELF', 'DOCUMENT_DNI') AND
                        NEW.`active_cred_eval_exclusivity_key` IS NOT NULL
                        THEN RAISE(ABORT, 'Violación de integridad: SUBJECT_SELF y DOCUMENT_DNI deben tener active_cred_eval_exclusivity_key NULL')
                    WHEN NEW.`link_status` = 'REVOKED_BY_CORRECTION' AND (
                        NEW.`active_target_exclusivity_key` IS NOT NULL OR
                        NEW.`active_cred_eval_exclusivity_key` IS NOT NULL
                    )
                        THEN RAISE(ABORT, 'Violación de integridad: REVOKED_BY_CORRECTION debe liberar ambas claves de exclusividad (NULL)')
                END;
            END;
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TRIGGER IF NOT EXISTS `trigger_patient_identity_links_validate_update`
            BEFORE UPDATE ON `persisted_patient_identity_links`
            BEGIN
                SELECT CASE
                    WHEN NEW.`link_status` NOT IN ('ACTIVE', 'REVOKED_BY_CORRECTION')
                        THEN RAISE(ABORT, 'Violación de integridad: link_status inválido en UPDATE')
                    WHEN NEW.`linked_identity_type` NOT IN ('SUBJECT_SELF', 'CRED_CONTROL_UUID', 'DOCUMENT_DNI')
                        THEN RAISE(ABORT, 'Violación de integridad: linked_identity_type inválido en UPDATE')
                    WHEN NEW.`linked_identity_type` = 'CRED_CONTROL_UUID' AND LENGTH(TRIM(NEW.`linked_cred_evaluation_uuid`)) = 0
                        THEN RAISE(ABORT, 'Violación de integridad: CRED_CONTROL_UUID requiere linked_cred_evaluation_uuid no vacío en UPDATE')
                    WHEN NEW.`linked_identity_type` IN ('SUBJECT_SELF', 'DOCUMENT_DNI') AND NEW.`linked_cred_evaluation_uuid` != ''
                        THEN RAISE(ABORT, 'Violación de integridad: SUBJECT_SELF y DOCUMENT_DNI deben usar linked_cred_evaluation_uuid vacío en UPDATE')
                    WHEN NEW.`link_status` = 'ACTIVE' AND (
                        NEW.`active_target_exclusivity_key` IS NULL OR
                        NEW.`active_target_exclusivity_key` != (NEW.`linked_identity_type` || '|' || NEW.`linked_identity_key_hmac`)
                    )
                        THEN RAISE(ABORT, 'Violación de integridad: active_target_exclusivity_key inválido para vínculo ACTIVE en UPDATE')
                    WHEN NEW.`link_status` = 'ACTIVE' AND NEW.`linked_identity_type` = 'CRED_CONTROL_UUID' AND (
                        NEW.`active_cred_eval_exclusivity_key` IS NULL OR
                        NEW.`active_cred_eval_exclusivity_key` != NEW.`linked_cred_evaluation_uuid`
                    )
                        THEN RAISE(ABORT, 'Violación de integridad: active_cred_eval_exclusivity_key inválido para CRED_CONTROL_UUID ACTIVE en UPDATE')
                    WHEN NEW.`link_status` = 'ACTIVE' AND NEW.`linked_identity_type` IN ('SUBJECT_SELF', 'DOCUMENT_DNI') AND
                        NEW.`active_cred_eval_exclusivity_key` IS NOT NULL
                        THEN RAISE(ABORT, 'Violación de integridad: SUBJECT_SELF y DOCUMENT_DNI deben tener active_cred_eval_exclusivity_key NULL en UPDATE')
                    WHEN NEW.`link_status` = 'REVOKED_BY_CORRECTION' AND (
                        NEW.`active_target_exclusivity_key` IS NOT NULL OR
                        NEW.`active_cred_eval_exclusivity_key` IS NOT NULL
                    )
                        THEN RAISE(ABORT, 'Violación de integridad: REVOKED_BY_CORRECTION debe liberar ambas claves de exclusividad (NULL) en UPDATE')
                END;
            END;
            """.trimIndent()
        )
    }

    /**
     * Migración explícita, estrictamente aditiva y no destructiva de Room `v3` a `v4` (Lote 1).
     * - Verifica que existan las 3 tablas de Room v3 (`persisted_evaluations`,
     *   `persisted_huanca_evaluations` y `persisted_patient_identity_links`).
     * - Crea únicamente la tabla independiente `persisted_patients`, sus 4 índices (2 UNIQUE + 2 consulta)
     *   y sus triggers SQLite `BEFORE INSERT` y `BEFORE UPDATE` de exclusividad de paciente activo.
     * - Comprueba que los conteos de filas de las 3 tablas v3 permanecen 100% intactos tras migrar.
     * - Prohibido modificar, reconstruir o eliminar tablas, índices, triggers o registros de Room v3.
     */
    val MIGRATION_3_4: Migration = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            val hasEdiTable = tableExists(db, "persisted_evaluations")
            val hasHuancaTable = tableExists(db, "persisted_huanca_evaluations")
            val hasIdentityLinksTable = tableExists(db, PersistedPatientIdentityLinkEntity.TABLE_NAME)
            if (!hasEdiTable || !hasHuancaTable || !hasIdentityLinksTable) {
                throw PreMigrationBackupVerificationException(
                    "Migración v3 -> v4 abortada: faltan tablas obligatorias de Room v3 " +
                        "(EDI=$hasEdiTable, Huanca=$hasHuancaTable, IdentityLinks=$hasIdentityLinksTable)."
                )
            }

            val ediCountBefore = countRows(db, "persisted_evaluations")
            val huancaCountBefore = countRows(db, "persisted_huanca_evaluations")
            val linksCountBefore = countRows(db, PersistedPatientIdentityLinkEntity.TABLE_NAME)

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `persisted_patients` (
                    `patient_subject_uuid` TEXT NOT NULL,
                    `patient_subject_hmac` TEXT NOT NULL,
                    `schema_version` INTEGER NOT NULL,
                    `record_status` TEXT NOT NULL,
                    `is_active_patient` INTEGER NOT NULL,
                    `active_patient_exclusivity_key` TEXT,
                    `name_structure_mode` TEXT NOT NULL,
                    `source_origin` TEXT NOT NULL,
                    `created_at_epoch_millis` INTEGER NOT NULL,
                    `updated_at_epoch_millis` INTEGER NOT NULL,
                    `monotonic_revision` INTEGER NOT NULL,
                    `encrypted_patient_profile` TEXT NOT NULL,
                    `plaintext_sha256` TEXT NOT NULL,
                    PRIMARY KEY(`patient_subject_uuid`)
                )
                """.trimIndent()
            )

            db.execSQL(
                """
                CREATE UNIQUE INDEX IF NOT EXISTS `index_persisted_patients_subject_hmac`
                ON `persisted_patients` (`patient_subject_hmac`)
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE UNIQUE INDEX IF NOT EXISTS `index_persisted_patients_active_exclusivity`
                ON `persisted_patients` (`active_patient_exclusivity_key`)
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE INDEX IF NOT EXISTS `index_persisted_patients_record_status`
                ON `persisted_patients` (`record_status`)
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE INDEX IF NOT EXISTS `index_persisted_patients_updated_at`
                ON `persisted_patients` (`updated_at_epoch_millis`)
                """.trimIndent()
            )

            installPersistedPatientsIntegrityTriggers(db)

            val ediCountAfter = countRows(db, "persisted_evaluations")
            val huancaCountAfter = countRows(db, "persisted_huanca_evaluations")
            val linksCountAfter = countRows(db, PersistedPatientIdentityLinkEntity.TABLE_NAME)
            if (ediCountAfter != ediCountBefore ||
                huancaCountAfter != huancaCountBefore ||
                linksCountAfter != linksCountBefore
            ) {
                throw PreMigrationBackupVerificationException(
                    "Migración v3 -> v4 abortada por discrepancia de conteos " +
                        "(EDI: $ediCountBefore->$ediCountAfter, Huanca: $huancaCountBefore->$huancaCountAfter, " +
                        "IdentityLinks: $linksCountBefore->$linksCountAfter)."
                )
            }
        }
    }

    /**
     * Instala de manera idempotente (`CREATE TRIGGER IF NOT EXISTS`) los triggers SQLite
     * `BEFORE INSERT` y `BEFORE UPDATE` sobre `persisted_patients`.
     *
     * Garantiza a nivel de motor SQLite (en conjunto con el índice `UNIQUE` sobre
     * `active_patient_exclusivity_key`):
     * - Que solo pueda existir un paciente activo (`'CURRENT_ACTIVE_PATIENT'`) a la vez.
     * - Que todo paciente no activo tenga `active_patient_exclusivity_key IS NULL`.
     * - Que ningún paciente `INACTIVE_ARCHIVED` pueda quedar activo (`is_active_patient = 1`).
     * - Que se rechacen estados inválidos de `record_status`, `is_active_patient`,
     *   `name_structure_mode`, `source_origin` o identificadores vacíos.
     */
    fun installPersistedPatientsIntegrityTriggers(db: SupportSQLiteDatabase) {
        if (!tableExists(db, PersistedPatientEntity.TABLE_NAME)) {
            return
        }
        db.execSQL(
            """
            CREATE TRIGGER IF NOT EXISTS `trigger_persisted_patients_validate_insert`
            BEFORE INSERT ON `persisted_patients`
            FOR EACH ROW
            BEGIN
                SELECT CASE
                    WHEN LENGTH(TRIM(NEW.`patient_subject_uuid`)) = 0
                        THEN RAISE(ABORT, 'Violación de integridad: patient_subject_uuid vacío en persisted_patients')
                    WHEN LENGTH(TRIM(NEW.`patient_subject_hmac`)) = 0
                        THEN RAISE(ABORT, 'Violación de integridad: patient_subject_hmac vacío en persisted_patients')
                    WHEN NEW.`record_status` NOT IN ('ACTIVE', 'INACTIVE_ARCHIVED')
                        THEN RAISE(ABORT, 'Violación de integridad: record_status inválido en persisted_patients')
                    WHEN NEW.`is_active_patient` NOT IN (0, 1)
                        THEN RAISE(ABORT, 'Violación de integridad: is_active_patient debe ser 0 o 1 en persisted_patients')
                    WHEN NEW.`name_structure_mode` NOT IN ('STRUCTURED_SEPARATE', 'LEGACY_COMBINED_UNCONFIRMED')
                        THEN RAISE(ABORT, 'Violación de integridad: name_structure_mode inválido en persisted_patients')
                    WHEN NEW.`source_origin` NOT IN ('USER_CREATED', 'BACKFILLED_FROM_ROOM_V3')
                        THEN RAISE(ABORT, 'Violación de integridad: source_origin inválido en persisted_patients')
                    WHEN NEW.`is_active_patient` = 1 AND NEW.`record_status` != 'ACTIVE'
                        THEN RAISE(ABORT, 'Violación de integridad: un paciente INACTIVE_ARCHIVED no puede quedar activo')
                    WHEN NEW.`is_active_patient` = 1 AND (
                        NEW.`active_patient_exclusivity_key` IS NULL OR
                        NEW.`active_patient_exclusivity_key` != 'CURRENT_ACTIVE_PATIENT'
                    )
                        THEN RAISE(ABORT, 'Violación de integridad: paciente activo requiere active_patient_exclusivity_key = CURRENT_ACTIVE_PATIENT')
                    WHEN NEW.`is_active_patient` = 0 AND NEW.`active_patient_exclusivity_key` IS NOT NULL
                        THEN RAISE(ABORT, 'Violación de integridad: paciente no activo debe tener active_patient_exclusivity_key NULL')
                END;
            END;
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TRIGGER IF NOT EXISTS `trigger_persisted_patients_validate_update`
            BEFORE UPDATE ON `persisted_patients`
            FOR EACH ROW
            BEGIN
                SELECT CASE
                    WHEN LENGTH(TRIM(NEW.`patient_subject_uuid`)) = 0
                        THEN RAISE(ABORT, 'Violación de integridad: patient_subject_uuid vacío en persisted_patients en UPDATE')
                    WHEN LENGTH(TRIM(NEW.`patient_subject_hmac`)) = 0
                        THEN RAISE(ABORT, 'Violación de integridad: patient_subject_hmac vacío en persisted_patients en UPDATE')
                    WHEN NEW.`record_status` NOT IN ('ACTIVE', 'INACTIVE_ARCHIVED')
                        THEN RAISE(ABORT, 'Violación de integridad: record_status inválido en persisted_patients en UPDATE')
                    WHEN NEW.`is_active_patient` NOT IN (0, 1)
                        THEN RAISE(ABORT, 'Violación de integridad: is_active_patient debe ser 0 o 1 en persisted_patients en UPDATE')
                    WHEN NEW.`name_structure_mode` NOT IN ('STRUCTURED_SEPARATE', 'LEGACY_COMBINED_UNCONFIRMED')
                        THEN RAISE(ABORT, 'Violación de integridad: name_structure_mode inválido en persisted_patients en UPDATE')
                    WHEN NEW.`source_origin` NOT IN ('USER_CREATED', 'BACKFILLED_FROM_ROOM_V3')
                        THEN RAISE(ABORT, 'Violación de integridad: source_origin inválido en persisted_patients en UPDATE')
                    WHEN NEW.`is_active_patient` = 1 AND NEW.`record_status` != 'ACTIVE'
                        THEN RAISE(ABORT, 'Violación de integridad: un paciente INACTIVE_ARCHIVED no puede quedar activo en UPDATE')
                    WHEN NEW.`is_active_patient` = 1 AND (
                        NEW.`active_patient_exclusivity_key` IS NULL OR
                        NEW.`active_patient_exclusivity_key` != 'CURRENT_ACTIVE_PATIENT'
                    )
                        THEN RAISE(ABORT, 'Violación de integridad: paciente activo requiere active_patient_exclusivity_key = CURRENT_ACTIVE_PATIENT en UPDATE')
                    WHEN NEW.`is_active_patient` = 0 AND NEW.`active_patient_exclusivity_key` IS NOT NULL
                        THEN RAISE(ABORT, 'Violación de integridad: paciente no activo debe tener active_patient_exclusivity_key NULL en UPDATE')
                END;
            END;
            """.trimIndent()
        )
    }

    /**
     * Si existe en disco una base de datos SQLite en versión 1 (`user_version == 1`),
     * genera una instantánea consistente (con checkpoint completo de WAL) y verifica su integridad
     * ANTES de permitir la migración a `v2`.
     */
    @Throws(PreMigrationBackupVerificationException::class)
    fun prepareVerifiedV1BackupIfNeeded(
        context: Context,
        databaseName: String = CredEdiDatabase.DATABASE_NAME
    ): PreMigrationBackupVerificationReport? = synchronized(migrationLock) {
        val dbFile = context.applicationContext.getDatabasePath(databaseName)
        if (!dbFile.exists() || dbFile.length() == 0L) {
            return null
        }
        val currentVersion = readSqliteUserVersion(dbFile)
        if (currentVersion != 1) {
            return null
        }
        val backupFile = File(dbFile.parentFile, "${dbFile.name}$BACKUP_SUFFIX")
        val report = createAndVerifyConsistentBackup(
            sourceDbFile = dbFile,
            targetBackupFile = backupFile,
            expectedSchemaVersion = 1
        )
        lastBackupVerificationReport = report
        if (!report.isVerified) {
            throw PreMigrationBackupVerificationException(
                "El respaldo previo a la migración v1 -> v2 falló la verificación de integridad: ${report.failureReason}"
            )
        }
        return report
    }

    /**
     * Room v3:
     * Si existe en disco una base de datos SQLite en versión 2 (`user_version == 2`),
     * verifica la presencia de `persisted_evaluations` y `persisted_huanca_evaluations`,
     * ejecuta `PRAGMA wal_checkpoint(TRUNCATE)`, crea una instantánea consistente `.v2_verified_backup`
     * y verifica 1:1 la integridad, versión, UUIDs y hashes `SHA-256` tanto de EDI como de Huanca Test
     * ANTES de permitir la migración `v2 -> v3`.
     */
    @Throws(PreMigrationBackupVerificationException::class)
    fun prepareVerifiedV2BackupIfNeeded(
        context: Context,
        databaseName: String = CredEdiDatabase.DATABASE_NAME
    ): PreMigrationBackupVerificationReport? = synchronized(migrationLock) {
        val dbFile = context.applicationContext.getDatabasePath(databaseName)
        if (!dbFile.exists() || dbFile.length() == 0L) {
            return null
        }
        val currentVersion = readSqliteUserVersion(dbFile)
        if (currentVersion != 2) {
            return null
        }
        val backupFile = File(dbFile.parentFile, "${dbFile.name}$BACKUP_V2_SUFFIX")
        val report = createAndVerifyConsistentBackup(
            sourceDbFile = dbFile,
            targetBackupFile = backupFile,
            expectedSchemaVersion = 2
        )
        lastV2BackupVerificationReport = report
        lastBackupVerificationReport = report
        if (!report.isVerified) {
            throw PreMigrationBackupVerificationException(
                "El respaldo previo a la migración v2 -> v3 falló la verificación de integridad: ${report.failureReason}"
            )
        }
        return report
    }

    /**
     * Room v4 — Lote 1:
     * Si existe en disco una base de datos SQLite en versión 3 (`user_version == 3`),
     * verifica `PRAGMA integrity_check`, presencia de las 3 tablas v3 (`persisted_evaluations`,
     * `persisted_huanca_evaluations` y `persisted_patient_identity_links`), consistencia WAL
     * mediante `PRAGMA wal_checkpoint(TRUNCATE)`, crea una instantánea consistente `.v3_verified_backup`
     * y verifica 1:1 la integridad, versión, UUIDs, hashes históricos y digesto criptográfico de los
     * vínculos cifrados de identidad ANTES de permitir la migración `v3 -> v4`.
     */
    @Throws(PreMigrationBackupVerificationException::class)
    fun prepareVerifiedV3BackupIfNeeded(
        context: Context,
        databaseName: String = CredEdiDatabase.DATABASE_NAME
    ): PreMigrationBackupVerificationReport? = synchronized(migrationLock) {
        val dbFile = context.applicationContext.getDatabasePath(databaseName)
        if (!dbFile.exists() || dbFile.length() == 0L) {
            return null
        }
        val currentVersion = readSqliteUserVersion(dbFile)
        val headerVersion = readSqliteHeaderUserVersionBytes(dbFile)
        if (currentVersion != 3 && headerVersion != 3) {
            return null
        }
        val backupFile = File(dbFile.parentFile, "${dbFile.name}$BACKUP_V3_SUFFIX")
        val report = createAndVerifyConsistentBackup(
            sourceDbFile = dbFile,
            targetBackupFile = backupFile,
            expectedSchemaVersion = 3
        )
        lastV3BackupVerificationReport = report
        lastBackupVerificationReport = report
        if (!report.isVerified) {
            throw PreMigrationBackupVerificationException(
                "El respaldo previo a la migración v3 -> v4 falló la verificación de integridad: ${report.failureReason}"
            )
        }
        return report
    }

    /**
     * Crea una instantánea consistente de [sourceDbFile] en [targetBackupFile] realizando primero
     * un checkpoint completo de WAL (`PRAGMA wal_checkpoint(TRUNCATE)`) en una conexión exclusiva,
     * cerrando la conexión y verificando la copia resultante (EDI, Huanca Test en `v2+`, y vínculos
     * cifrados de identidad + integridad de cargas cifradas en `v3+`).
     */
    fun createAndVerifyConsistentBackup(
        sourceDbFile: File,
        targetBackupFile: File,
        expectedSchemaVersion: Int = 1
    ): PreMigrationBackupVerificationReport = synchronized(migrationLock) {
        if (!sourceDbFile.exists()) {
            return PreMigrationBackupVerificationReport(
                isVerified = false,
                sourceDatabasePath = sourceDbFile.absolutePath,
                backupDatabasePath = targetBackupFile.absolutePath,
                sourceSchemaVersion = -1,
                backupSchemaVersion = -1,
                integrityCheckResult = "missing_source",
                sourceEdiEvaluationCount = 0,
                backupEdiEvaluationCount = 0,
                verifiedEvaluationSha256Map = emptyMap(),
                failureReason = "El archivo de base de datos origen no existe: ${sourceDbFile.absolutePath}",
                walCheckpointVerified = false
            )
        }

        val tempBackupFile = File(targetBackupFile.parentFile, "${targetBackupFile.name}.tmp")
        return try {
            targetBackupFile.parentFile?.mkdirs()
            if (tempBackupFile.exists()) {
                tempBackupFile.delete()
            }

            val sourceVersion: Int
            val sourceSha256Map: Map<String, String>
            val sourceHuancaSha256Map: Map<String, String>
            val sourceIdentityLinkDigestMap: Map<String, String>
            val sourceEdiCipherDigestMap: Map<String, String>
            val sourceHuancaCipherDigestMap: Map<String, String>
            var walCheckpointOk = true

            SQLiteDatabase.openDatabase(
                sourceDbFile.absolutePath,
                null,
                SQLiteDatabase.OPEN_READWRITE,
                NON_DESTRUCTIVE_SQLITE_ERROR_HANDLER
            ).use { sourceDb ->
                sourceDb.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { cursor ->
                    if (cursor.moveToFirst()) {
                        val busy = cursor.getInt(0)
                        val logFrames = if (cursor.columnCount > 1) cursor.getInt(1) else 0
                        val checkpointedFrames = if (cursor.columnCount > 2) cursor.getInt(2) else 0
                        if (busy != 0 || (logFrames > 0 && checkpointedFrames < logFrames)) {
                            walCheckpointOk = false
                            return PreMigrationBackupVerificationReport(
                                isVerified = false,
                                sourceDatabasePath = sourceDbFile.absolutePath,
                                backupDatabasePath = targetBackupFile.absolutePath,
                                sourceSchemaVersion = sourceDb.version,
                                backupSchemaVersion = -1,
                                integrityCheckResult = "wal_checkpoint_busy",
                                sourceEdiEvaluationCount = 0,
                                backupEdiEvaluationCount = 0,
                                verifiedEvaluationSha256Map = emptyMap(),
                                failureReason = "No se pudo obtener una instantánea consistente WAL (busy=$busy, log=$logFrames, checkpointed=$checkpointedFrames).",
                                walCheckpointVerified = false
                            )
                        }
                    }
                }
                sourceVersion = sourceDb.version
                if (expectedSchemaVersion >= 3) {
                    val sourceIntegrity = sourceDb.rawQuery("PRAGMA integrity_check", null).use { c ->
                        if (c.moveToFirst()) c.getString(0) ?: "empty" else "empty"
                    }
                    if (!sourceIntegrity.equals("ok", ignoreCase = true)) {
                        return PreMigrationBackupVerificationReport(
                            isVerified = false,
                            sourceDatabasePath = sourceDbFile.absolutePath,
                            backupDatabasePath = targetBackupFile.absolutePath,
                            sourceSchemaVersion = sourceVersion,
                            backupSchemaVersion = -1,
                            integrityCheckResult = sourceIntegrity,
                            sourceEdiEvaluationCount = 0,
                            backupEdiEvaluationCount = 0,
                            verifiedEvaluationSha256Map = emptyMap(),
                            failureReason = "La base de datos origen v3 no superó PRAGMA integrity_check ('$sourceIntegrity'). Migración detenida sin modificar la base original.",
                            walCheckpointVerified = walCheckpointOk
                        )
                    }
                }
                if (expectedSchemaVersion >= 2) {
                    val hasEdi = sqliteTableExists(sourceDb, "persisted_evaluations")
                    val hasHuanca = sqliteTableExists(sourceDb, "persisted_huanca_evaluations")
                    if (!hasEdi || !hasHuanca) {
                        return PreMigrationBackupVerificationReport(
                            isVerified = false,
                            sourceDatabasePath = sourceDbFile.absolutePath,
                            backupDatabasePath = targetBackupFile.absolutePath,
                            sourceSchemaVersion = sourceVersion,
                            backupSchemaVersion = -1,
                            integrityCheckResult = "missing_v2_tables",
                            sourceEdiEvaluationCount = 0,
                            backupEdiEvaluationCount = 0,
                            verifiedEvaluationSha256Map = emptyMap(),
                            failureReason = "La base de datos no contiene las tablas requeridas de v2 (persisted_evaluations=$hasEdi, persisted_huanca_evaluations=$hasHuanca).",
                            walCheckpointVerified = walCheckpointOk
                        )
                    }
                }
                if (expectedSchemaVersion >= 3) {
                    val hasIdentityLinks = sqliteTableExists(sourceDb, PersistedPatientIdentityLinkEntity.TABLE_NAME)
                    if (!hasIdentityLinks) {
                        return PreMigrationBackupVerificationReport(
                            isVerified = false,
                            sourceDatabasePath = sourceDbFile.absolutePath,
                            backupDatabasePath = targetBackupFile.absolutePath,
                            sourceSchemaVersion = sourceVersion,
                            backupSchemaVersion = -1,
                            integrityCheckResult = "missing_v3_tables",
                            sourceEdiEvaluationCount = 0,
                            backupEdiEvaluationCount = 0,
                            verifiedEvaluationSha256Map = emptyMap(),
                            failureReason = "La base de datos v3 no contiene la tabla requerida '${PersistedPatientIdentityLinkEntity.TABLE_NAME}'.",
                            walCheckpointVerified = walCheckpointOk
                        )
                    }
                }
                sourceSha256Map = readEvaluationDigestsFromSqlite(sourceDb)
                sourceHuancaSha256Map = readHuancaEvaluationDigestsFromSqlite(sourceDb)
                sourceIdentityLinkDigestMap = if (expectedSchemaVersion >= 3) {
                    readIdentityLinkDigestsFromSqlite(sourceDb)
                } else {
                    emptyMap()
                }
                sourceEdiCipherDigestMap = if (expectedSchemaVersion >= 3) {
                    readEvaluationCiphertextDigestsFromSqlite(sourceDb)
                } else {
                    emptyMap()
                }
                sourceHuancaCipherDigestMap = if (expectedSchemaVersion >= 3) {
                    readHuancaCiphertextDigestsFromSqlite(sourceDb)
                } else {
                    emptyMap()
                }
            }

            if (expectedSchemaVersion > 0 && sourceVersion != expectedSchemaVersion) {
                return PreMigrationBackupVerificationReport(
                    isVerified = false,
                    sourceDatabasePath = sourceDbFile.absolutePath,
                    backupDatabasePath = targetBackupFile.absolutePath,
                    sourceSchemaVersion = sourceVersion,
                    backupSchemaVersion = -1,
                    integrityCheckResult = "unexpected_version",
                    sourceEdiEvaluationCount = sourceSha256Map.size,
                    backupEdiEvaluationCount = 0,
                    verifiedEvaluationSha256Map = emptyMap(),
                    failureReason = "Se esperaba user_version=$expectedSchemaVersion pero la base de datos tiene user_version=$sourceVersion.",
                    sourceHuancaEvaluationCount = sourceHuancaSha256Map.size,
                    sourceIdentityLinkCount = sourceIdentityLinkDigestMap.size,
                    walCheckpointVerified = walCheckpointOk
                )
            }

            // Verificar que tras cerrar la conexión con TRUNCATE no quede un archivo -wal pendiente con datos sin consolidar
            val sourceWalFile = File(sourceDbFile.parentFile, "${sourceDbFile.name}-wal")
            if (expectedSchemaVersion >= 3 && sourceWalFile.exists() && sourceWalFile.length() > 0L) {
                return PreMigrationBackupVerificationReport(
                    isVerified = false,
                    sourceDatabasePath = sourceDbFile.absolutePath,
                    backupDatabasePath = targetBackupFile.absolutePath,
                    sourceSchemaVersion = sourceVersion,
                    backupSchemaVersion = -1,
                    integrityCheckResult = "unconsolidated_wal_remaining",
                    sourceEdiEvaluationCount = sourceSha256Map.size,
                    backupEdiEvaluationCount = 0,
                    verifiedEvaluationSha256Map = emptyMap(),
                    failureReason = "El archivo WAL origen mantiene ${sourceWalFile.length()} bytes sin consolidar tras TRUNCATE.",
                    sourceHuancaEvaluationCount = sourceHuancaSha256Map.size,
                    sourceIdentityLinkCount = sourceIdentityLinkDigestMap.size,
                    walCheckpointVerified = false
                )
            }

            FileInputStream(sourceDbFile).use { input ->
                FileOutputStream(tempBackupFile).use { output ->
                    input.channel.transferTo(0L, input.channel.size(), output.channel)
                    output.fd.sync()
                }
            }

            if (targetBackupFile.exists()) {
                targetBackupFile.delete()
            }
            if (!tempBackupFile.renameTo(targetBackupFile)) {
                tempBackupFile.copyTo(targetBackupFile, overwrite = true)
                tempBackupFile.delete()
            }

            verifyBackupFileAgainstExpected(
                sourceDbFile = sourceDbFile,
                backupFile = targetBackupFile,
                expectedVersion = sourceVersion,
                expectedSha256Map = sourceSha256Map,
                expectedHuancaSha256Map = sourceHuancaSha256Map,
                expectedIdentityLinkDigestMap = sourceIdentityLinkDigestMap,
                expectedEdiCipherDigestMap = sourceEdiCipherDigestMap,
                expectedHuancaCipherDigestMap = sourceHuancaCipherDigestMap,
                walCheckpointVerified = walCheckpointOk
            )
        } catch (t: Throwable) {
            if (tempBackupFile.exists()) {
                tempBackupFile.delete()
            }
            PreMigrationBackupVerificationReport(
                isVerified = false,
                sourceDatabasePath = sourceDbFile.absolutePath,
                backupDatabasePath = targetBackupFile.absolutePath,
                sourceSchemaVersion = -1,
                backupSchemaVersion = -1,
                integrityCheckResult = "exception",
                sourceEdiEvaluationCount = 0,
                backupEdiEvaluationCount = 0,
                verifiedEvaluationSha256Map = emptyMap(),
                failureReason = "Error al crear o verificar el respaldo SQLite: ${t.message ?: t::class.simpleName}",
                walCheckpointVerified = false
            )
        }
    }

    /**
     * Verifica en modo de solo lectura que un archivo de respaldo sea íntegro y contenga
     * exactamente los mismos registros EDI, Huanca Test (`v2+`), cargas cifradas y vínculos de
     * identidad cifrados (`v3+`) con sus hashes SHA-256 que la base origen.
     */
    fun verifyBackupFileAgainstExpected(
        sourceDbFile: File,
        backupFile: File,
        expectedVersion: Int,
        expectedSha256Map: Map<String, String>,
        expectedHuancaSha256Map: Map<String, String> = emptyMap(),
        expectedIdentityLinkDigestMap: Map<String, String> = emptyMap(),
        expectedEdiCipherDigestMap: Map<String, String> = emptyMap(),
        expectedHuancaCipherDigestMap: Map<String, String> = emptyMap(),
        walCheckpointVerified: Boolean = true
    ): PreMigrationBackupVerificationReport {
        if (!backupFile.exists() || backupFile.length() == 0L) {
            return PreMigrationBackupVerificationReport(
                isVerified = false,
                sourceDatabasePath = sourceDbFile.absolutePath,
                backupDatabasePath = backupFile.absolutePath,
                sourceSchemaVersion = expectedVersion,
                backupSchemaVersion = -1,
                integrityCheckResult = "backup_missing_or_empty",
                sourceEdiEvaluationCount = expectedSha256Map.size,
                backupEdiEvaluationCount = 0,
                verifiedEvaluationSha256Map = emptyMap(),
                failureReason = "El archivo de respaldo no existe o está vacío.",
                sourceHuancaEvaluationCount = expectedHuancaSha256Map.size,
                sourceIdentityLinkCount = expectedIdentityLinkDigestMap.size,
                walCheckpointVerified = walCheckpointVerified
            )
        }

        return SQLiteDatabase.openDatabase(
            backupFile.absolutePath,
            null,
            SQLiteDatabase.OPEN_READONLY,
            NON_DESTRUCTIVE_SQLITE_ERROR_HANDLER
        ).use { backupDb ->
            val integrity = backupDb.rawQuery("PRAGMA integrity_check", null).use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) ?: "unknown" else "empty"
            }
            val backupVersion = backupDb.version
            val backupSha256Map = readEvaluationDigestsFromSqlite(backupDb)
            val backupHuancaSha256Map = readHuancaEvaluationDigestsFromSqlite(backupDb)
            val backupIdentityLinkDigestMap = if (expectedVersion >= 3) {
                readIdentityLinkDigestsFromSqlite(backupDb)
            } else {
                emptyMap()
            }
            val backupEdiCipherDigestMap = if (expectedVersion >= 3) {
                readEvaluationCiphertextDigestsFromSqlite(backupDb)
            } else {
                emptyMap()
            }
            val backupHuancaCipherDigestMap = if (expectedVersion >= 3) {
                readHuancaCiphertextDigestsFromSqlite(backupDb)
            } else {
                emptyMap()
            }

            val integrityOk = integrity.equals("ok", ignoreCase = true)
            val versionOk = backupVersion == expectedVersion
            val ediRecordsMatch = backupSha256Map == expectedSha256Map
            val huancaRecordsMatch = expectedVersion < 2 || backupHuancaSha256Map == expectedHuancaSha256Map
            val identityLinksTableOk = expectedVersion < 3 ||
                sqliteTableExists(backupDb, PersistedPatientIdentityLinkEntity.TABLE_NAME)
            val identityLinksMatch = expectedVersion < 3 ||
                backupIdentityLinkDigestMap == expectedIdentityLinkDigestMap
            val ediCipherMatch = expectedVersion < 3 ||
                expectedEdiCipherDigestMap.isEmpty() && backupEdiCipherDigestMap.isEmpty() ||
                backupEdiCipherDigestMap == expectedEdiCipherDigestMap
            val huancaCipherMatch = expectedVersion < 3 ||
                expectedHuancaCipherDigestMap.isEmpty() && backupHuancaCipherDigestMap.isEmpty() ||
                backupHuancaCipherDigestMap == expectedHuancaCipherDigestMap

            val failureReason = when {
                !integrityOk -> "PRAGMA integrity_check devolvió '$integrity'."
                !versionOk -> "Versión de esquema del respaldo ($backupVersion) no coincide con la esperada ($expectedVersion)."
                !ediRecordsMatch -> "Los registros EDI o hashes SHA-256 del respaldo (${backupSha256Map.size}) no coinciden con la base original (${expectedSha256Map.size})."
                !huancaRecordsMatch -> "Los registros Huanca Test o hashes SHA-256 del respaldo (${backupHuancaSha256Map.size}) no coinciden con la base original (${expectedHuancaSha256Map.size})."
                !identityLinksTableOk -> "El respaldo v3 no contiene la tabla '${PersistedPatientIdentityLinkEntity.TABLE_NAME}'."
                !identityLinksMatch -> "Los vínculos de identidad cifrados del respaldo (${backupIdentityLinkDigestMap.size}) no coinciden en integridad con la base original (${expectedIdentityLinkDigestMap.size})."
                !ediCipherMatch -> "Las cargas cifradas EDI del respaldo no coinciden bit a bit con la base original."
                !huancaCipherMatch -> "Las cargas cifradas Huanca Test del respaldo no coinciden bit a bit con la base original."
                else -> null
            }

            PreMigrationBackupVerificationReport(
                isVerified = integrityOk &&
                    versionOk &&
                    ediRecordsMatch &&
                    huancaRecordsMatch &&
                    identityLinksTableOk &&
                    identityLinksMatch &&
                    ediCipherMatch &&
                    huancaCipherMatch &&
                    walCheckpointVerified,
                sourceDatabasePath = sourceDbFile.absolutePath,
                backupDatabasePath = backupFile.absolutePath,
                sourceSchemaVersion = expectedVersion,
                backupSchemaVersion = backupVersion,
                integrityCheckResult = integrity,
                sourceEdiEvaluationCount = expectedSha256Map.size,
                backupEdiEvaluationCount = backupSha256Map.size,
                verifiedEvaluationSha256Map = backupSha256Map,
                failureReason = failureReason,
                sourceHuancaEvaluationCount = expectedHuancaSha256Map.size,
                backupHuancaEvaluationCount = backupHuancaSha256Map.size,
                verifiedHuancaSha256Map = backupHuancaSha256Map,
                sourceIdentityLinkCount = expectedIdentityLinkDigestMap.size,
                backupIdentityLinkCount = backupIdentityLinkDigestMap.size,
                verifiedIdentityLinkDigestMap = backupIdentityLinkDigestMap,
                verifiedEdiCipherDigestMap = backupEdiCipherDigestMap,
                verifiedHuancaCipherDigestMap = backupHuancaCipherDigestMap,
                walCheckpointVerified = walCheckpointVerified
            )
        }
    }

    private sealed class TargetDatabaseInspection {
        data object MissingOrEmpty : TargetDatabaseInspection()
        data class HealthyVersion(val version: Int) : TargetDatabaseInspection()
        data class DamagedDatabase(val detectedVersion: Int, val reason: String) : TargetDatabaseInspection()
    }

    /**
     * Inspecciona sin modificar [targetDbFile] (y sus archivos `-wal` / `-shm`) para determinar
     * si corresponde a una base `v1`, `v2`, `v3` o `v4` íntegra o dañada.
     */
    private fun inspectTargetDatabaseState(targetDbFile: File): TargetDatabaseInspection {
        if (!targetDbFile.exists() || targetDbFile.length() == 0L) {
            return TargetDatabaseInspection.MissingOrEmpty
        }

        val rawContainsV4Artifacts = doesFileOrWalContainSignature(
            targetDbFile,
            PersistedPatientEntity.TABLE_NAME
        )
        val rawContainsV3Artifacts = doesFileOrWalContainSignature(
            targetDbFile,
            PersistedPatientIdentityLinkEntity.TABLE_NAME
        )
        val rawContainsV2Artifacts = doesFileOrWalContainSignature(
            targetDbFile,
            "persisted_huanca_evaluations"
        )
        val headerUserVersion = readSqliteHeaderUserVersionBytes(targetDbFile)

        return try {
            SQLiteDatabase.openDatabase(
                targetDbFile.absolutePath,
                null,
                SQLiteDatabase.OPEN_READONLY,
                NON_DESTRUCTIVE_SQLITE_ERROR_HANDLER
            ).use { db ->
                val version = db.version
                val hasPatientsTable = sqliteTableExists(db, PersistedPatientEntity.TABLE_NAME)
                val hasIdentityLinksTable = sqliteTableExists(db, PersistedPatientIdentityLinkEntity.TABLE_NAME)
                val hasHuancaTable = sqliteTableExists(db, "persisted_huanca_evaluations")
                val integrity = db.rawQuery("PRAGMA integrity_check", null).use { c ->
                    if (c.moveToFirst()) c.getString(0) ?: "" else ""
                }
                val isHealthy = integrity.equals("ok", ignoreCase = true)
                val effectiveVersion = when {
                    version >= 4 || hasPatientsTable || rawContainsV4Artifacts || headerUserVersion >= 4 ->
                        maxOf(version, headerUserVersion, 4)
                    version >= 3 || hasIdentityLinksTable || rawContainsV3Artifacts || headerUserVersion >= 3 ->
                        maxOf(version, headerUserVersion, 3)
                    version >= 2 || hasHuancaTable || rawContainsV2Artifacts || headerUserVersion >= 2 ->
                        maxOf(version, headerUserVersion, 2)
                    else -> version.coerceAtLeast(1)
                }

                if (isHealthy) {
                    TargetDatabaseInspection.HealthyVersion(effectiveVersion)
                } else {
                    TargetDatabaseInspection.DamagedDatabase(
                        detectedVersion = effectiveVersion,
                        reason = "PRAGMA integrity_check devolvió '$integrity' sobre base de datos v$effectiveVersion."
                    )
                }
            }
        } catch (t: Throwable) {
            val detectedVer = when {
                headerUserVersion >= 4 || rawContainsV4Artifacts -> maxOf(headerUserVersion, 4)
                headerUserVersion >= 3 || rawContainsV3Artifacts -> maxOf(headerUserVersion, 3)
                headerUserVersion >= 2 || rawContainsV2Artifacts -> maxOf(headerUserVersion, 2)
                else -> headerUserVersion.coerceAtLeast(1)
            }
            TargetDatabaseInspection.DamagedDatabase(
                detectedVersion = detectedVer,
                reason = "No fue posible abrir o verificar la base de datos activa (${t.message ?: t::class.simpleName}). Se preserva el archivo en disco sin sobrescritura automática."
            )
        }
    }

    /**
     * Hallazgo 5A, Room v3 y Room v4:
     * Restaura un respaldo `v1` verificado ÚNICAMENTE si no existe una base `v2`, `v3` ni `v4`
     * (ni sana ni dañada). Jamás sobrescribe bases `v2`, `v3` o `v4` con un respaldo `v1`.
     */
    fun restoreFromVerifiedBackupIfPresent(
        targetDbFile: File,
        backupFile: File = File(targetDbFile.parentFile, "${targetDbFile.name}$BACKUP_SUFFIX")
    ): Boolean = synchronized(migrationLock) {
        if (!backupFile.exists() || backupFile.length() == 0L) {
            lastRestoreAttemptReport = BackupRestoreAttemptReport(
                restored = false,
                outcome = BackupRestoreOutcome.FAILED_BACKUP_MISSING_OR_UNHEALTHY,
                targetDatabasePath = targetDbFile.absolutePath,
                backupDatabasePath = backupFile.absolutePath,
                detectedTargetSchemaVersion = -1,
                targetFilesPreservedOnDisk = targetDbFile.exists(),
                diagnosticMessage = "No se encontró un archivo de respaldo v1 válido en ${backupFile.absolutePath}."
            )
            return false
        }

        when (val inspection = inspectTargetDatabaseState(targetDbFile)) {
            is TargetDatabaseInspection.HealthyVersion -> {
                if (inspection.version >= 4) {
                    lastRestoreAttemptReport = BackupRestoreAttemptReport(
                        restored = false,
                        outcome = BackupRestoreOutcome.REJECTED_HEALTHY_V4_DATABASE,
                        targetDatabasePath = targetDbFile.absolutePath,
                        backupDatabasePath = backupFile.absolutePath,
                        detectedTargetSchemaVersion = inspection.version,
                        targetFilesPreservedOnDisk = true,
                        diagnosticMessage = "RECHAZADO (Protección v4): La base activa está en versión v${inspection.version} íntegra. Se prohíbe sobrescribirla con un respaldo v1."
                    )
                    return false
                }
                if (inspection.version >= 3) {
                    lastRestoreAttemptReport = BackupRestoreAttemptReport(
                        restored = false,
                        outcome = BackupRestoreOutcome.REJECTED_HEALTHY_V3_DATABASE,
                        targetDatabasePath = targetDbFile.absolutePath,
                        backupDatabasePath = backupFile.absolutePath,
                        detectedTargetSchemaVersion = inspection.version,
                        targetFilesPreservedOnDisk = true,
                        diagnosticMessage = "RECHAZADO (Protección v3): La base activa está en versión v${inspection.version} íntegra. Se prohíbe sobrescribirla con un respaldo v1."
                    )
                    return false
                }
                if (inspection.version >= 2) {
                    lastRestoreAttemptReport = BackupRestoreAttemptReport(
                        restored = false,
                        outcome = BackupRestoreOutcome.REJECTED_HEALTHY_V2_DATABASE,
                        targetDatabasePath = targetDbFile.absolutePath,
                        backupDatabasePath = backupFile.absolutePath,
                        detectedTargetSchemaVersion = inspection.version,
                        targetFilesPreservedOnDisk = true,
                        diagnosticMessage = "RECHAZADO (Hallazgo 5A): La base de datos activa está en versión v${inspection.version} íntegra. Se prohíbe sobrescribir una base v2 válida con un respaldo v1 para evitar la pérdida de evaluaciones posteriores."
                    )
                    return false
                }
            }

            is TargetDatabaseInspection.DamagedDatabase -> {
                val outcome = when {
                    inspection.detectedVersion >= 4 -> BackupRestoreOutcome.BLOCKED_DAMAGED_V4_REQUIRES_EXPLICIT_RECOVERY
                    inspection.detectedVersion >= 3 -> BackupRestoreOutcome.BLOCKED_DAMAGED_V3_REQUIRES_EXPLICIT_RECOVERY
                    else -> BackupRestoreOutcome.BLOCKED_DAMAGED_V2_REQUIRES_EXPLICIT_RECOVERY
                }
                lastRestoreAttemptReport = BackupRestoreAttemptReport(
                    restored = false,
                    outcome = outcome,
                    targetDatabasePath = targetDbFile.absolutePath,
                    backupDatabasePath = backupFile.absolutePath,
                    detectedTargetSchemaVersion = inspection.detectedVersion,
                    targetFilesPreservedOnDisk = true,
                    diagnosticMessage = "BLOQUEADO (Hallazgo 5A): Se detectó daño en la base de datos v${inspection.detectedVersion} (${inspection.reason}). No se restaura automáticamente el respaldo v1 porque omitiría evaluaciones posteriores. Los archivos existentes (.db, -wal, -shm) se preservan intactos en disco."
                )
                return false
            }

            TargetDatabaseInspection.MissingOrEmpty -> Unit
        }

        return try {
            if (!isSqliteFileHealthy(backupFile)) {
                lastRestoreAttemptReport = BackupRestoreAttemptReport(
                    restored = false,
                    outcome = BackupRestoreOutcome.FAILED_BACKUP_MISSING_OR_UNHEALTHY,
                    targetDatabasePath = targetDbFile.absolutePath,
                    backupDatabasePath = backupFile.absolutePath,
                    detectedTargetSchemaVersion = readSqliteUserVersion(targetDbFile),
                    targetFilesPreservedOnDisk = targetDbFile.exists(),
                    diagnosticMessage = "El archivo de respaldo v1 no superó PRAGMA integrity_check."
                )
                return false
            }

            copyBackupAtomicallyToTarget(backupFile = backupFile, targetDbFile = targetDbFile)
            lastRestoreAttemptReport = BackupRestoreAttemptReport(
                restored = true,
                outcome = BackupRestoreOutcome.RESTORED_FOR_ABORTED_V1_MIGRATION,
                targetDatabasePath = targetDbFile.absolutePath,
                backupDatabasePath = backupFile.absolutePath,
                detectedTargetSchemaVersion = 1,
                targetFilesPreservedOnDisk = true,
                diagnosticMessage = "Respaldo v1 verificado restaurado tras migración v1 -> v2 abortada sin datos v2 posteriores."
            )
            true
        } catch (t: Throwable) {
            lastRestoreAttemptReport = BackupRestoreAttemptReport(
                restored = false,
                outcome = BackupRestoreOutcome.FAILED_BACKUP_MISSING_OR_UNHEALTHY,
                targetDatabasePath = targetDbFile.absolutePath,
                backupDatabasePath = backupFile.absolutePath,
                detectedTargetSchemaVersion = -1,
                targetFilesPreservedOnDisk = targetDbFile.exists(),
                diagnosticMessage = "Error al restaurar respaldo v1: ${t.message ?: t::class.simpleName}"
            )
            false
        }
    }

    /**
     * Room v3 y Room v4:
     * Restaura un respaldo `v2` verificado ÚNICAMENTE cuando no existe una base `v3` ni `v4` (ni sana ni dañada).
     * Jamás sobrescribe una base `v3`/`v4` íntegra ni ejecuta restauración automática sobre una base `v3`/`v4` dañada.
     */
    fun restoreFromVerifiedV2BackupIfPresent(
        targetDbFile: File,
        backupFile: File = File(targetDbFile.parentFile, "${targetDbFile.name}$BACKUP_V2_SUFFIX")
    ): Boolean = synchronized(migrationLock) {
        if (!backupFile.exists() || backupFile.length() == 0L) {
            lastRestoreAttemptReport = BackupRestoreAttemptReport(
                restored = false,
                outcome = BackupRestoreOutcome.FAILED_BACKUP_MISSING_OR_UNHEALTHY,
                targetDatabasePath = targetDbFile.absolutePath,
                backupDatabasePath = backupFile.absolutePath,
                detectedTargetSchemaVersion = -1,
                targetFilesPreservedOnDisk = targetDbFile.exists(),
                diagnosticMessage = "No se encontró un archivo de respaldo v2 válido en ${backupFile.absolutePath}."
            )
            return false
        }

        when (val inspection = inspectTargetDatabaseState(targetDbFile)) {
            is TargetDatabaseInspection.HealthyVersion -> {
                if (inspection.version >= 4) {
                    lastRestoreAttemptReport = BackupRestoreAttemptReport(
                        restored = false,
                        outcome = BackupRestoreOutcome.REJECTED_HEALTHY_V4_DATABASE,
                        targetDatabasePath = targetDbFile.absolutePath,
                        backupDatabasePath = backupFile.absolutePath,
                        detectedTargetSchemaVersion = inspection.version,
                        targetFilesPreservedOnDisk = true,
                        diagnosticMessage = "RECHAZADO (Protección v4): La base de datos activa está en versión v${inspection.version} íntegra. Se prohíbe sobrescribir una base v4 válida con un respaldo v2."
                    )
                    return false
                }
                if (inspection.version >= 3) {
                    lastRestoreAttemptReport = BackupRestoreAttemptReport(
                        restored = false,
                        outcome = BackupRestoreOutcome.REJECTED_HEALTHY_V3_DATABASE,
                        targetDatabasePath = targetDbFile.absolutePath,
                        backupDatabasePath = backupFile.absolutePath,
                        detectedTargetSchemaVersion = inspection.version,
                        targetFilesPreservedOnDisk = true,
                        diagnosticMessage = "RECHAZADO (Protección v3): La base de datos activa está en versión v${inspection.version} íntegra. Se prohíbe sobrescribir una base v3 válida con un respaldo v2."
                    )
                    return false
                }
            }

            is TargetDatabaseInspection.DamagedDatabase -> {
                if (inspection.detectedVersion >= 4) {
                    lastRestoreAttemptReport = BackupRestoreAttemptReport(
                        restored = false,
                        outcome = BackupRestoreOutcome.BLOCKED_DAMAGED_V4_REQUIRES_EXPLICIT_RECOVERY,
                        targetDatabasePath = targetDbFile.absolutePath,
                        backupDatabasePath = backupFile.absolutePath,
                        detectedTargetSchemaVersion = inspection.detectedVersion,
                        targetFilesPreservedOnDisk = true,
                        diagnosticMessage = "BLOQUEADO (Protección v4): Se detectó daño en la base de datos v4 (${inspection.reason}). No se restaura automáticamente el respaldo v2. Los archivos existentes (.db, -wal, -shm) se preservan intactos en disco."
                    )
                    return false
                }
                if (inspection.detectedVersion >= 3) {
                    lastRestoreAttemptReport = BackupRestoreAttemptReport(
                        restored = false,
                        outcome = BackupRestoreOutcome.BLOCKED_DAMAGED_V3_REQUIRES_EXPLICIT_RECOVERY,
                        targetDatabasePath = targetDbFile.absolutePath,
                        backupDatabasePath = backupFile.absolutePath,
                        detectedTargetSchemaVersion = inspection.detectedVersion,
                        targetFilesPreservedOnDisk = true,
                        diagnosticMessage = "BLOQUEADO (Protección v3): Se detectó daño en la base de datos v3 (${inspection.reason}). No se restaura automáticamente el respaldo v2 porque omitiría evaluaciones y vínculos de identidad posteriores. Los archivos existentes (.db, -wal, -shm) se preservan intactos en disco."
                    )
                    return false
                }
            }

            TargetDatabaseInspection.MissingOrEmpty -> Unit
        }

        return try {
            if (!isSqliteFileHealthy(backupFile)) {
                lastRestoreAttemptReport = BackupRestoreAttemptReport(
                    restored = false,
                    outcome = BackupRestoreOutcome.FAILED_BACKUP_MISSING_OR_UNHEALTHY,
                    targetDatabasePath = targetDbFile.absolutePath,
                    backupDatabasePath = backupFile.absolutePath,
                    detectedTargetSchemaVersion = readSqliteUserVersion(targetDbFile),
                    targetFilesPreservedOnDisk = targetDbFile.exists(),
                    diagnosticMessage = "El archivo de respaldo v2 no superó PRAGMA integrity_check."
                )
                return false
            }

            copyBackupAtomicallyToTarget(backupFile = backupFile, targetDbFile = targetDbFile)
            lastRestoreAttemptReport = BackupRestoreAttemptReport(
                restored = true,
                outcome = BackupRestoreOutcome.RESTORED_FOR_ABORTED_V2_MIGRATION,
                targetDatabasePath = targetDbFile.absolutePath,
                backupDatabasePath = backupFile.absolutePath,
                detectedTargetSchemaVersion = 2,
                targetFilesPreservedOnDisk = true,
                diagnosticMessage = "Respaldo v2 verificado restaurado tras migración v2 -> v3 abortada sin datos v3 posteriores."
            )
            true
        } catch (t: Throwable) {
            lastRestoreAttemptReport = BackupRestoreAttemptReport(
                restored = false,
                outcome = BackupRestoreOutcome.FAILED_BACKUP_MISSING_OR_UNHEALTHY,
                targetDatabasePath = targetDbFile.absolutePath,
                backupDatabasePath = backupFile.absolutePath,
                detectedTargetSchemaVersion = -1,
                targetFilesPreservedOnDisk = targetDbFile.exists(),
                diagnosticMessage = "Error al restaurar respaldo v2: ${t.message ?: t::class.simpleName}"
            )
            false
        }
    }

    /**
     * Room v4 — Lote 1:
     * Restaura un respaldo `v3` verificado ÚNICAMENTE cuando no existe una base `v4` (ni sana ni dañada).
     * Jamás sobrescribe una base `v4` íntegra ni ejecuta restauración automática sobre una base `v4` dañada.
     */
    fun restoreFromVerifiedV3BackupIfPresent(
        targetDbFile: File,
        backupFile: File = File(targetDbFile.parentFile, "${targetDbFile.name}$BACKUP_V3_SUFFIX")
    ): Boolean = synchronized(migrationLock) {
        if (!backupFile.exists() || backupFile.length() == 0L) {
            lastRestoreAttemptReport = BackupRestoreAttemptReport(
                restored = false,
                outcome = BackupRestoreOutcome.FAILED_BACKUP_MISSING_OR_UNHEALTHY,
                targetDatabasePath = targetDbFile.absolutePath,
                backupDatabasePath = backupFile.absolutePath,
                detectedTargetSchemaVersion = -1,
                targetFilesPreservedOnDisk = targetDbFile.exists(),
                diagnosticMessage = "No se encontró un archivo de respaldo v3 válido en ${backupFile.absolutePath}."
            )
            return false
        }

        when (val inspection = inspectTargetDatabaseState(targetDbFile)) {
            is TargetDatabaseInspection.HealthyVersion -> {
                if (inspection.version >= 4) {
                    lastRestoreAttemptReport = BackupRestoreAttemptReport(
                        restored = false,
                        outcome = BackupRestoreOutcome.REJECTED_HEALTHY_V4_DATABASE,
                        targetDatabasePath = targetDbFile.absolutePath,
                        backupDatabasePath = backupFile.absolutePath,
                        detectedTargetSchemaVersion = inspection.version,
                        targetFilesPreservedOnDisk = true,
                        diagnosticMessage = "RECHAZADO (Protección v4): La base de datos activa está en versión v${inspection.version} íntegra. Se prohíbe sobrescribir una base v4 válida con un respaldo v3."
                    )
                    return false
                }
            }

            is TargetDatabaseInspection.DamagedDatabase -> {
                if (inspection.detectedVersion >= 4) {
                    lastRestoreAttemptReport = BackupRestoreAttemptReport(
                        restored = false,
                        outcome = BackupRestoreOutcome.BLOCKED_DAMAGED_V4_REQUIRES_EXPLICIT_RECOVERY,
                        targetDatabasePath = targetDbFile.absolutePath,
                        backupDatabasePath = backupFile.absolutePath,
                        detectedTargetSchemaVersion = inspection.detectedVersion,
                        targetFilesPreservedOnDisk = true,
                        diagnosticMessage = "BLOQUEADO (Protección v4): Se detectó daño en la base de datos v4 (${inspection.reason}). No se restaura automáticamente el respaldo v3 porque omitiría fichas maestras y datos posteriores. Los archivos existentes (.db, -wal, -shm) se preservan intactos en disco."
                    )
                    return false
                }
            }

            TargetDatabaseInspection.MissingOrEmpty -> Unit
        }

        return try {
            if (!isSqliteFileHealthy(backupFile)) {
                lastRestoreAttemptReport = BackupRestoreAttemptReport(
                    restored = false,
                    outcome = BackupRestoreOutcome.FAILED_BACKUP_MISSING_OR_UNHEALTHY,
                    targetDatabasePath = targetDbFile.absolutePath,
                    backupDatabasePath = backupFile.absolutePath,
                    detectedTargetSchemaVersion = readSqliteUserVersion(targetDbFile),
                    targetFilesPreservedOnDisk = targetDbFile.exists(),
                    diagnosticMessage = "El archivo de respaldo v3 no superó PRAGMA integrity_check."
                )
                return false
            }

            copyBackupAtomicallyToTarget(backupFile = backupFile, targetDbFile = targetDbFile)
            lastRestoreAttemptReport = BackupRestoreAttemptReport(
                restored = true,
                outcome = BackupRestoreOutcome.RESTORED_FOR_ABORTED_V3_MIGRATION,
                targetDatabasePath = targetDbFile.absolutePath,
                backupDatabasePath = backupFile.absolutePath,
                detectedTargetSchemaVersion = 3,
                targetFilesPreservedOnDisk = true,
                diagnosticMessage = "Respaldo v3 verificado restaurado tras migración v3 -> v4 abortada sin datos v4 posteriores."
            )
            true
        } catch (t: Throwable) {
            lastRestoreAttemptReport = BackupRestoreAttemptReport(
                restored = false,
                outcome = BackupRestoreOutcome.FAILED_BACKUP_MISSING_OR_UNHEALTHY,
                targetDatabasePath = targetDbFile.absolutePath,
                backupDatabasePath = backupFile.absolutePath,
                detectedTargetSchemaVersion = -1,
                targetFilesPreservedOnDisk = targetDbFile.exists(),
                diagnosticMessage = "Error al restaurar respaldo v3: ${t.message ?: t::class.simpleName}"
            )
            false
        }
    }

    /**
     * Hallazgo 5A:
     * Procedimiento explícito, controlado y verificable de recuperación hacia `v1` ante una base dañada,
     * preservando primero una copia forense verificada en disco. Jamás sobrescribe una base `v2`, `v3` o `v4` sana.
     */
    fun executeExplicitVerifiedV1RecoveryAfterForensicPreservation(
        targetDbFile: File,
        backupFile: File = File(targetDbFile.parentFile, "${targetDbFile.name}$BACKUP_SUFFIX"),
        explicitConfirmationToken: String
    ): BackupRestoreAttemptReport = synchronized(migrationLock) {
        if (explicitConfirmationToken != EXPLICIT_V1_RECOVERY_CONFIRMATION_TOKEN) {
            val report = BackupRestoreAttemptReport(
                restored = false,
                outcome = BackupRestoreOutcome.BLOCKED_DAMAGED_V2_REQUIRES_EXPLICIT_RECOVERY,
                targetDatabasePath = targetDbFile.absolutePath,
                backupDatabasePath = backupFile.absolutePath,
                detectedTargetSchemaVersion = readSqliteHeaderUserVersionBytes(targetDbFile),
                targetFilesPreservedOnDisk = targetDbFile.exists(),
                diagnosticMessage = "Recuperación explícita rechazada: token de confirmación inválido. Los archivos existentes se mantienen intactos."
            )
            lastRestoreAttemptReport = report
            return report
        }

        val inspection = inspectTargetDatabaseState(targetDbFile)
        if (inspection is TargetDatabaseInspection.HealthyVersion && inspection.version >= 2) {
            val outcome = when {
                inspection.version >= 4 -> BackupRestoreOutcome.REJECTED_HEALTHY_V4_DATABASE
                inspection.version >= 3 -> BackupRestoreOutcome.REJECTED_HEALTHY_V3_DATABASE
                else -> BackupRestoreOutcome.REJECTED_HEALTHY_V2_DATABASE
            }
            val report = BackupRestoreAttemptReport(
                restored = false,
                outcome = outcome,
                targetDatabasePath = targetDbFile.absolutePath,
                backupDatabasePath = backupFile.absolutePath,
                detectedTargetSchemaVersion = inspection.version,
                targetFilesPreservedOnDisk = true,
                diagnosticMessage = "RECHAZADO: La base de datos v${inspection.version} está íntegra; no se permite reemplazarla por un respaldo v1."
            )
            lastRestoreAttemptReport = report
            return report
        }

        if (!backupFile.exists() || backupFile.length() == 0L || !isSqliteFileHealthy(backupFile)) {
            val report = BackupRestoreAttemptReport(
                restored = false,
                outcome = BackupRestoreOutcome.FAILED_BACKUP_MISSING_OR_UNHEALTHY,
                targetDatabasePath = targetDbFile.absolutePath,
                backupDatabasePath = backupFile.absolutePath,
                detectedTargetSchemaVersion = readSqliteHeaderUserVersionBytes(targetDbFile),
                targetFilesPreservedOnDisk = targetDbFile.exists(),
                diagnosticMessage = "El respaldo v1 no existe o no superó PRAGMA integrity_check. Los archivos existentes se mantienen intactos."
            )
            lastRestoreAttemptReport = report
            return report
        }

        val forensicDbFile = File(targetDbFile.parentFile, "${targetDbFile.name}$FORENSIC_V2_PRESERVED_SUFFIX")
        return try {
            preserveForensicFiles(targetDbFile, FORENSIC_V2_PRESERVED_SUFFIX)
            copyBackupAtomicallyToTarget(backupFile = backupFile, targetDbFile = targetDbFile)

            val report = BackupRestoreAttemptReport(
                restored = true,
                outcome = BackupRestoreOutcome.RESTORED_V1_AFTER_EXPLICIT_FORENSIC_PRESERVATION,
                targetDatabasePath = targetDbFile.absolutePath,
                backupDatabasePath = backupFile.absolutePath,
                detectedTargetSchemaVersion = 1,
                targetFilesPreservedOnDisk = true,
                forensicPreservedDatabasePath = forensicDbFile.absolutePath,
                diagnosticMessage = "Recuperación explícita completada: la base dañada fue preservada forensemente en ${forensicDbFile.name} antes de restaurar el respaldo v1 verificado."
            )
            lastRestoreAttemptReport = report
            report
        } catch (t: Throwable) {
            val report = BackupRestoreAttemptReport(
                restored = false,
                outcome = BackupRestoreOutcome.BLOCKED_DAMAGED_V2_REQUIRES_EXPLICIT_RECOVERY,
                targetDatabasePath = targetDbFile.absolutePath,
                backupDatabasePath = backupFile.absolutePath,
                detectedTargetSchemaVersion = readSqliteHeaderUserVersionBytes(targetDbFile),
                targetFilesPreservedOnDisk = targetDbFile.exists(),
                diagnosticMessage = "Fallo durante la preservación forense previa a la recuperación explícita: ${t.message ?: t::class.simpleName}."
            )
            lastRestoreAttemptReport = report
            report
        }
    }

    /**
     * Room v3:
     * Procedimiento explícito, controlado y verificable de recuperación hacia `v2` ante una base dañada:
     * preserva primero una copia forense verificada `.v3_forensic_preserved` antes de restaurar `.v2_verified_backup`.
     * Jamás permite sobrescribir una base `v3` o `v4` íntegra.
     */
    fun executeExplicitVerifiedV2RecoveryAfterForensicPreservation(
        targetDbFile: File,
        backupFile: File = File(targetDbFile.parentFile, "${targetDbFile.name}$BACKUP_V2_SUFFIX"),
        explicitConfirmationToken: String
    ): BackupRestoreAttemptReport = synchronized(migrationLock) {
        if (explicitConfirmationToken != EXPLICIT_V2_RECOVERY_CONFIRMATION_TOKEN) {
            val report = BackupRestoreAttemptReport(
                restored = false,
                outcome = BackupRestoreOutcome.BLOCKED_DAMAGED_V3_REQUIRES_EXPLICIT_RECOVERY,
                targetDatabasePath = targetDbFile.absolutePath,
                backupDatabasePath = backupFile.absolutePath,
                detectedTargetSchemaVersion = readSqliteHeaderUserVersionBytes(targetDbFile),
                targetFilesPreservedOnDisk = targetDbFile.exists(),
                diagnosticMessage = "Recuperación explícita v2 rechazada: token de confirmación inválido. Los archivos existentes se mantienen intactos."
            )
            lastRestoreAttemptReport = report
            return report
        }

        val inspection = inspectTargetDatabaseState(targetDbFile)
        if (inspection is TargetDatabaseInspection.HealthyVersion && inspection.version >= 3) {
            val outcome = if (inspection.version >= 4) {
                BackupRestoreOutcome.REJECTED_HEALTHY_V4_DATABASE
            } else {
                BackupRestoreOutcome.REJECTED_HEALTHY_V3_DATABASE
            }
            val report = BackupRestoreAttemptReport(
                restored = false,
                outcome = outcome,
                targetDatabasePath = targetDbFile.absolutePath,
                backupDatabasePath = backupFile.absolutePath,
                detectedTargetSchemaVersion = inspection.version,
                targetFilesPreservedOnDisk = true,
                diagnosticMessage = "RECHAZADO: La base de datos v${inspection.version} está íntegra; no se permite reemplazarla por un respaldo v2."
            )
            lastRestoreAttemptReport = report
            return report
        }

        if (!backupFile.exists() || backupFile.length() == 0L || !isSqliteFileHealthy(backupFile)) {
            val report = BackupRestoreAttemptReport(
                restored = false,
                outcome = BackupRestoreOutcome.FAILED_BACKUP_MISSING_OR_UNHEALTHY,
                targetDatabasePath = targetDbFile.absolutePath,
                backupDatabasePath = backupFile.absolutePath,
                detectedTargetSchemaVersion = readSqliteHeaderUserVersionBytes(targetDbFile),
                targetFilesPreservedOnDisk = targetDbFile.exists(),
                diagnosticMessage = "El respaldo v2 no existe o no superó PRAGMA integrity_check. Los archivos existentes se mantienen intactos."
            )
            lastRestoreAttemptReport = report
            return report
        }

        val forensicDbFile = File(targetDbFile.parentFile, "${targetDbFile.name}$FORENSIC_V3_PRESERVED_SUFFIX")
        return try {
            preserveForensicFiles(targetDbFile, FORENSIC_V3_PRESERVED_SUFFIX)
            copyBackupAtomicallyToTarget(backupFile = backupFile, targetDbFile = targetDbFile)

            val report = BackupRestoreAttemptReport(
                restored = true,
                outcome = BackupRestoreOutcome.RESTORED_V2_AFTER_EXPLICIT_FORENSIC_PRESERVATION,
                targetDatabasePath = targetDbFile.absolutePath,
                backupDatabasePath = backupFile.absolutePath,
                detectedTargetSchemaVersion = 2,
                targetFilesPreservedOnDisk = true,
                forensicPreservedDatabasePath = forensicDbFile.absolutePath,
                diagnosticMessage = "Recuperación explícita v2 completada: la base dañada fue preservada forensemente en ${forensicDbFile.name} antes de restaurar el respaldo v2 verificado."
            )
            lastRestoreAttemptReport = report
            report
        } catch (t: Throwable) {
            val report = BackupRestoreAttemptReport(
                restored = false,
                outcome = BackupRestoreOutcome.BLOCKED_DAMAGED_V3_REQUIRES_EXPLICIT_RECOVERY,
                targetDatabasePath = targetDbFile.absolutePath,
                backupDatabasePath = backupFile.absolutePath,
                detectedTargetSchemaVersion = readSqliteHeaderUserVersionBytes(targetDbFile),
                targetFilesPreservedOnDisk = targetDbFile.exists(),
                diagnosticMessage = "Fallo durante la preservación forense v3 previa a la recuperación explícita v2: ${t.message ?: t::class.simpleName}."
            )
            lastRestoreAttemptReport = report
            report
        }
    }

    /**
     * Room v4 — Lote 1:
     * Procedimiento explícito, controlado y verificable de recuperación hacia `v3` ante una base `v4` dañada:
     * preserva primero una copia forense verificada `.v4_forensic_preserved` antes de restaurar `.v3_verified_backup`.
     * Jamás permite sobrescribir una base `v4` íntegra.
     */
    fun executeExplicitVerifiedV3RecoveryAfterForensicPreservation(
        targetDbFile: File,
        backupFile: File = File(targetDbFile.parentFile, "${targetDbFile.name}$BACKUP_V3_SUFFIX"),
        explicitConfirmationToken: String
    ): BackupRestoreAttemptReport = synchronized(migrationLock) {
        if (explicitConfirmationToken != EXPLICIT_V3_RECOVERY_CONFIRMATION_TOKEN) {
            val report = BackupRestoreAttemptReport(
                restored = false,
                outcome = BackupRestoreOutcome.BLOCKED_DAMAGED_V4_REQUIRES_EXPLICIT_RECOVERY,
                targetDatabasePath = targetDbFile.absolutePath,
                backupDatabasePath = backupFile.absolutePath,
                detectedTargetSchemaVersion = readSqliteHeaderUserVersionBytes(targetDbFile),
                targetFilesPreservedOnDisk = targetDbFile.exists(),
                diagnosticMessage = "Recuperación explícita v3 rechazada: token de confirmación inválido. Los archivos v4 existentes se mantienen intactos."
            )
            lastRestoreAttemptReport = report
            return report
        }

        val inspection = inspectTargetDatabaseState(targetDbFile)
        if (inspection is TargetDatabaseInspection.HealthyVersion && inspection.version >= 4) {
            val report = BackupRestoreAttemptReport(
                restored = false,
                outcome = BackupRestoreOutcome.REJECTED_HEALTHY_V4_DATABASE,
                targetDatabasePath = targetDbFile.absolutePath,
                backupDatabasePath = backupFile.absolutePath,
                detectedTargetSchemaVersion = inspection.version,
                targetFilesPreservedOnDisk = true,
                diagnosticMessage = "RECHAZADO: La base de datos v${inspection.version} está íntegra; no se permite reemplazarla por un respaldo v3."
            )
            lastRestoreAttemptReport = report
            return report
        }

        if (!backupFile.exists() || backupFile.length() == 0L || !isSqliteFileHealthy(backupFile)) {
            val report = BackupRestoreAttemptReport(
                restored = false,
                outcome = BackupRestoreOutcome.FAILED_BACKUP_MISSING_OR_UNHEALTHY,
                targetDatabasePath = targetDbFile.absolutePath,
                backupDatabasePath = backupFile.absolutePath,
                detectedTargetSchemaVersion = readSqliteHeaderUserVersionBytes(targetDbFile),
                targetFilesPreservedOnDisk = targetDbFile.exists(),
                diagnosticMessage = "El respaldo v3 no existe o no superó PRAGMA integrity_check. Los archivos existentes se mantienen intactos."
            )
            lastRestoreAttemptReport = report
            return report
        }

        val forensicDbFile = File(targetDbFile.parentFile, "${targetDbFile.name}$FORENSIC_V4_PRESERVED_SUFFIX")
        return try {
            preserveForensicFiles(targetDbFile, FORENSIC_V4_PRESERVED_SUFFIX)
            copyBackupAtomicallyToTarget(backupFile = backupFile, targetDbFile = targetDbFile)

            val report = BackupRestoreAttemptReport(
                restored = true,
                outcome = BackupRestoreOutcome.RESTORED_V3_AFTER_EXPLICIT_FORENSIC_PRESERVATION,
                targetDatabasePath = targetDbFile.absolutePath,
                backupDatabasePath = backupFile.absolutePath,
                detectedTargetSchemaVersion = 3,
                targetFilesPreservedOnDisk = true,
                forensicPreservedDatabasePath = forensicDbFile.absolutePath,
                diagnosticMessage = "Recuperación explícita v3 completada: la base v4 dañada fue preservada forensemente en ${forensicDbFile.name} antes de restaurar el respaldo v3 verificado."
            )
            lastRestoreAttemptReport = report
            report
        } catch (t: Throwable) {
            val report = BackupRestoreAttemptReport(
                restored = false,
                outcome = BackupRestoreOutcome.BLOCKED_DAMAGED_V4_REQUIRES_EXPLICIT_RECOVERY,
                targetDatabasePath = targetDbFile.absolutePath,
                backupDatabasePath = backupFile.absolutePath,
                detectedTargetSchemaVersion = readSqliteHeaderUserVersionBytes(targetDbFile),
                targetFilesPreservedOnDisk = targetDbFile.exists(),
                diagnosticMessage = "Fallo durante la preservación forense v4 previa a la recuperación explícita v3: ${t.message ?: t::class.simpleName}."
            )
            lastRestoreAttemptReport = report
            report
        }
    }

    private fun preserveForensicFiles(targetDbFile: File, suffix: String) {
        if (targetDbFile.exists()) {
            val forensicDbFile = File(targetDbFile.parentFile, "${targetDbFile.name}$suffix")
            copyFileWithSyncAndVerifySize(targetDbFile, forensicDbFile)
        }
        val walFile = File(targetDbFile.parentFile, "${targetDbFile.name}-wal")
        if (walFile.exists()) {
            val forensicWalFile = File(targetDbFile.parentFile, "${walFile.name}$suffix")
            copyFileWithSyncAndVerifySize(walFile, forensicWalFile)
        }
        val shmFile = File(targetDbFile.parentFile, "${targetDbFile.name}-shm")
        if (shmFile.exists()) {
            val forensicShmFile = File(targetDbFile.parentFile, "${shmFile.name}$suffix")
            copyFileWithSyncAndVerifySize(shmFile, forensicShmFile)
        }
    }

    private fun tableExists(db: SupportSQLiteDatabase, tableName: String): Boolean {
        return db.query(
            "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = ?",
            arrayOf(tableName)
        ).use { cursor ->
            cursor.moveToFirst() && cursor.getInt(0) > 0
        }
    }

    private fun sqliteTableExists(db: SQLiteDatabase, tableName: String): Boolean {
        return db.rawQuery(
            "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = ?",
            arrayOf(tableName)
        ).use { cursor ->
            cursor.moveToFirst() && cursor.getInt(0) > 0
        }
    }

    private fun countRows(db: SupportSQLiteDatabase, tableName: String): Int {
        return db.query("SELECT COUNT(*) FROM `$tableName`").use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
    }

    private fun readSqliteHeaderUserVersionBytes(dbFile: File): Int {
        return try {
            if (!dbFile.exists() || dbFile.length() < 64L) return -1
            FileInputStream(dbFile).use { fis ->
                val header = ByteArray(64)
                val read = fis.read(header)
                if (read < 64) return -1
                val b0 = (header[60].toInt() and 0xFF) shl 24
                val b1 = (header[61].toInt() and 0xFF) shl 16
                val b2 = (header[62].toInt() and 0xFF) shl 8
                val b3 = (header[63].toInt() and 0xFF)
                b0 or b1 or b2 or b3
            }
        } catch (_: Throwable) {
            -1
        }
    }

    private fun doesFileOrWalContainSignature(targetDbFile: File, signatureText: String): Boolean {
        val signature = signatureText.toByteArray(Charsets.UTF_8)
        val walFile = File(targetDbFile.parentFile, "${targetDbFile.name}-wal")
        return fileContainsBytes(targetDbFile, signature) || fileContainsBytes(walFile, signature)
    }

    private fun fileContainsBytes(file: File, needle: ByteArray): Boolean {
        return try {
            if (!file.exists() || file.length() < needle.size) return false
            val bytes = file.readBytes()
            outer@ for (i in 0..(bytes.size - needle.size)) {
                for (j in needle.indices) {
                    if (bytes[i + j] != needle[j]) continue@outer
                }
                return true
            }
            false
        } catch (_: Throwable) {
            false
        }
    }

    private fun isSqliteFileHealthy(sqliteFile: File): Boolean {
        return try {
            SQLiteDatabase.openDatabase(
                sqliteFile.absolutePath,
                null,
                SQLiteDatabase.OPEN_READONLY,
                NON_DESTRUCTIVE_SQLITE_ERROR_HANDLER
            ).use { db ->
                val integrity = db.rawQuery("PRAGMA integrity_check", null).use { c ->
                    if (c.moveToFirst()) c.getString(0) ?: "" else ""
                }
                integrity.equals("ok", ignoreCase = true)
            }
        } catch (_: Throwable) {
            false
        }
    }

    private fun copyFileWithSyncAndVerifySize(source: File, destination: File) {
        val expectedBytes = source.length()
        FileInputStream(source).use { input ->
            FileOutputStream(destination).use { output ->
                input.channel.transferTo(0L, expectedBytes, output.channel)
                output.fd.sync()
            }
        }
        if (!destination.exists() || destination.length() != expectedBytes) {
            throw IllegalStateException(
                "La copia forense en ${destination.absolutePath} no coincide en tamaño con el archivo original ($expectedBytes bytes)."
            )
        }
    }

    private fun copyBackupAtomicallyToTarget(backupFile: File, targetDbFile: File) {
        val walFile = File(targetDbFile.parentFile, "${targetDbFile.name}-wal")
        val shmFile = File(targetDbFile.parentFile, "${targetDbFile.name}-shm")
        if (walFile.exists()) walFile.delete()
        if (shmFile.exists()) shmFile.delete()

        val tempRestore = File(targetDbFile.parentFile, "${targetDbFile.name}.restore_tmp")
        FileInputStream(backupFile).use { input ->
            FileOutputStream(tempRestore).use { output ->
                input.channel.transferTo(0L, input.channel.size(), output.channel)
                output.fd.sync()
            }
        }
        if (targetDbFile.exists()) {
            targetDbFile.delete()
        }
        if (!tempRestore.renameTo(targetDbFile)) {
            tempRestore.copyTo(targetDbFile, overwrite = true)
            tempRestore.delete()
        }
    }

    private fun readSqliteUserVersion(dbFile: File): Int {
        return try {
            SQLiteDatabase.openDatabase(
                dbFile.absolutePath,
                null,
                SQLiteDatabase.OPEN_READONLY,
                NON_DESTRUCTIVE_SQLITE_ERROR_HANDLER
            ).use { db ->
                db.version
            }
        } catch (_: Throwable) {
            -1
        }
    }

    private fun readEvaluationDigestsFromSqlite(db: SQLiteDatabase): Map<String, String> {
        val map = linkedMapOf<String, String>()
        if (!sqliteTableExists(db, "persisted_evaluations")) {
            return map
        }
        db.rawQuery(
            "SELECT evaluation_uuid, plaintext_sha256, monotonic_revision FROM persisted_evaluations ORDER BY evaluation_uuid ASC",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val uuid = cursor.getString(0) ?: ""
                val sha = cursor.getString(1) ?: ""
                val rev = cursor.getLong(2)
                map[uuid] = "$sha@$rev"
            }
        }
        return map
    }

    private fun readHuancaEvaluationDigestsFromSqlite(db: SQLiteDatabase): Map<String, String> {
        val map = linkedMapOf<String, String>()
        if (!sqliteTableExists(db, "persisted_huanca_evaluations")) {
            return map
        }
        db.rawQuery(
            "SELECT huanca_evaluation_uuid, plaintext_sha256, monotonic_revision FROM persisted_huanca_evaluations ORDER BY huanca_evaluation_uuid ASC",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val uuid = cursor.getString(0) ?: ""
                val sha = cursor.getString(1) ?: ""
                val rev = cursor.getLong(2)
                map[uuid] = "$sha@$rev"
            }
        }
        return map
    }

    /**
     * Calcula un digesto criptográfico verificable por cada fila de `persisted_evaluations`
     * incluyendo sus cargas cifradas (`encrypted_patient_header` y `encrypted_clinical_payload`).
     */
    private fun readEvaluationCiphertextDigestsFromSqlite(db: SQLiteDatabase): Map<String, String> {
        val map = linkedMapOf<String, String>()
        if (!sqliteTableExists(db, "persisted_evaluations")) {
            return map
        }
        db.rawQuery(
            """
            SELECT evaluation_uuid, encrypted_patient_header, encrypted_clinical_payload, plaintext_sha256, monotonic_revision
            FROM persisted_evaluations
            ORDER BY evaluation_uuid ASC
            """.trimIndent(),
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val uuid = cursor.getString(0) ?: ""
                val header = cursor.getString(1) ?: ""
                val payload = cursor.getString(2) ?: ""
                val sha = cursor.getString(3) ?: ""
                val rev = cursor.getLong(4)
                map[uuid] = CredEdiCryptoManager.sha256Hex("$uuid|$header|$payload|$sha|$rev")
            }
        }
        return map
    }

    /**
     * Calcula un digesto criptográfico verificable por cada fila de `persisted_huanca_evaluations`
     * incluyendo encabezados cifrados, payload cifrado, HMAC de identidad y enlace CRED.
     */
    private fun readHuancaCiphertextDigestsFromSqlite(db: SQLiteDatabase): Map<String, String> {
        val map = linkedMapOf<String, String>()
        if (!sqliteTableExists(db, "persisted_huanca_evaluations")) {
            return map
        }
        db.rawQuery(
            """
            SELECT huanca_evaluation_uuid, linked_cred_evaluation_uuid, patient_identity_hmac,
                   encrypted_patient_header, encrypted_clinical_payload, plaintext_sha256, monotonic_revision
            FROM persisted_huanca_evaluations
            ORDER BY huanca_evaluation_uuid ASC
            """.trimIndent(),
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val uuid = cursor.getString(0) ?: ""
                val linkedCred = cursor.getString(1) ?: ""
                val hmac = cursor.getString(2) ?: ""
                val header = cursor.getString(3) ?: ""
                val payload = cursor.getString(4) ?: ""
                val sha = cursor.getString(5) ?: ""
                val rev = cursor.getLong(6)
                map[uuid] = CredEdiCryptoManager.sha256Hex("$uuid|$linkedCred|$hmac|$header|$payload|$sha|$rev")
            }
        }
        return map
    }

    /**
     * Verifica la integridad criptográfica fila por fila de `persisted_patient_identity_links`
     * (no solo conteo de filas): incluye metadatos estructurales, claves de exclusividad,
     * `plaintext_sha256`, `monotonic_revision` y las cargas cifradas `encrypted_link_metadata`
     * y `encrypted_confirmation_audit`.
     */
    private fun readIdentityLinkDigestsFromSqlite(db: SQLiteDatabase): Map<String, String> {
        val map = linkedMapOf<String, String>()
        if (!sqliteTableExists(db, PersistedPatientIdentityLinkEntity.TABLE_NAME)) {
            return map
        }
        db.rawQuery(
            """
            SELECT link_uuid, patient_subject_hmac, linked_identity_type, linked_identity_key_hmac,
                   linked_cred_evaluation_uuid, link_status, link_reason_code,
                   active_target_exclusivity_key, active_cred_eval_exclusivity_key,
                   superseded_by_link_uuid, monotonic_revision,
                   encrypted_link_metadata, encrypted_confirmation_audit, plaintext_sha256
            FROM persisted_patient_identity_links
            ORDER BY link_uuid ASC
            """.trimIndent(),
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val linkUuid = cursor.getString(0) ?: ""
                val subjectHmac = cursor.getString(1) ?: ""
                val type = cursor.getString(2) ?: ""
                val targetKeyHmac = cursor.getString(3) ?: ""
                val linkedCred = cursor.getString(4) ?: ""
                val status = cursor.getString(5) ?: ""
                val reason = cursor.getString(6) ?: ""
                val activeTargetKey = if (cursor.isNull(7)) "<NULL>" else cursor.getString(7)
                val activeCredKey = if (cursor.isNull(8)) "<NULL>" else cursor.getString(8)
                val supersededBy = if (cursor.isNull(9)) "<NULL>" else cursor.getString(9)
                val rev = cursor.getLong(10)
                val encMeta = cursor.getString(11) ?: ""
                val encAudit = cursor.getString(12) ?: ""
                val sha = cursor.getString(13) ?: ""
                map[linkUuid] = CredEdiCryptoManager.sha256Hex(
                    "$linkUuid|$subjectHmac|$type|$targetKeyHmac|$linkedCred|$status|$reason|" +
                        "$activeTargetKey|$activeCredKey|$supersededBy|$rev|$encMeta|$encAudit|$sha"
                )
            }
        }
        return map
    }
}
