package com.example.persistence

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * MEDIO-06 — LOTE 1, HUANCA-03B, Room v3 (Identidad Estable) & Room v4 (Lote 1 — Pacientes Maestros):
 * Base de datos local Room privada para `CRED & EDI Antropometría 1.0`.
 *
 * - Ubicación: almacenamiento interno privado de la aplicación (`context.getDatabasePath(DATABASE_NAME)`).
 * - Versión 2 (HUANCA-03B): añade la tabla independiente `persisted_huanca_evaluations` mediante
 *   [CredEdiDatabaseMigrationAndBackupManager.MIGRATION_1_2].
 * - Versión 3 (Identidad Estable — Hallazgos 1A y 1B): añade la tabla auxiliar independiente
 *   `persisted_patient_identity_links` mediante [CredEdiDatabaseMigrationAndBackupManager.MIGRATION_2_3]
 *   e instala de manera idempotente sus triggers SQLite de integridad tanto en bases creadas desde cero
 *   (`onCreate`/`onOpen`) como en bases migradas desde Room v2.
 * - Versión 4 (Lote 1 — Pacientes Maestros): añade de manera estrictamente aditiva la tabla cifrada
 *   independiente `persisted_patients` mediante [CredEdiDatabaseMigrationAndBackupManager.MIGRATION_3_4]
 *   con respaldo previo verificado `.v3_verified_backup` y triggers SQLite `BEFORE INSERT`/`BEFORE UPDATE`
 *   para exclusividad del paciente activo.
 * - Política de migración: sin destrucción silenciosa de datos (`fallbackToDestructiveMigration` NO activado).
 */
@Database(
    entities = [
        PersistedEvaluationEntity::class,
        PersistedHuancaEvaluationEntity::class,
        PersistedPatientIdentityLinkEntity::class,
        PersistedPatientEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class CredEdiDatabase : RoomDatabase() {

    abstract fun evaluationDao(): EvaluationDao

    abstract fun huancaEvaluationDao(): HuancaEvaluationDao

    abstract fun patientIdentityLinkDao(): PatientIdentityLinkDao

    abstract fun patientDao(): PatientDao

    companion object {
        const val DATABASE_NAME = "cred_edi_clinical_evaluations_v1.db"

        @Volatile
        private var INSTANCE: CredEdiDatabase? = null

        /**
         * Callback compartido que instala de forma idempotente los triggers `BEFORE INSERT` y
         * `BEFORE UPDATE` sobre `persisted_patient_identity_links` y `persisted_patients` tanto
         * en bases Room v4 nuevas como en aperturas posteriores, asegurando paridad total con
         * [CredEdiDatabaseMigrationAndBackupManager.MIGRATION_2_3] y
         * [CredEdiDatabaseMigrationAndBackupManager.MIGRATION_3_4].
         */
        val identityLinksIntegrityCallback: Callback = object : Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) {
                super.onCreate(db)
                CredEdiDatabaseMigrationAndBackupManager.installPatientIdentityLinkIntegrityTriggers(db)
                CredEdiDatabaseMigrationAndBackupManager.installPersistedPatientsIntegrityTriggers(db)
            }

            override fun onOpen(db: SupportSQLiteDatabase) {
                super.onOpen(db)
                CredEdiDatabaseMigrationAndBackupManager.installPatientIdentityLinkIntegrityTriggers(db)
                CredEdiDatabaseMigrationAndBackupManager.installPersistedPatientsIntegrityTriggers(db)
            }
        }

        fun getInstance(context: Context): CredEdiDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: run {
                    CredEdiDatabaseMigrationAndBackupManager.prepareVerifiedV1BackupIfNeeded(
                        context = context.applicationContext,
                        databaseName = DATABASE_NAME
                    )
                    CredEdiDatabaseMigrationAndBackupManager.prepareVerifiedV2BackupIfNeeded(
                        context = context.applicationContext,
                        databaseName = DATABASE_NAME
                    )
                    CredEdiDatabaseMigrationAndBackupManager.prepareVerifiedV3BackupIfNeeded(
                        context = context.applicationContext,
                        databaseName = DATABASE_NAME
                    )
                    Room.databaseBuilder(
                        context.applicationContext,
                        CredEdiDatabase::class.java,
                        DATABASE_NAME
                    )
                        .addMigrations(
                            CredEdiDatabaseMigrationAndBackupManager.MIGRATION_1_2,
                            CredEdiDatabaseMigrationAndBackupManager.MIGRATION_2_3,
                            CredEdiDatabaseMigrationAndBackupManager.MIGRATION_3_4
                        )
                        .addCallback(identityLinksIntegrityCallback)
                        .build()
                        .also { INSTANCE = it }
                }
            }
        }

        /**
         * Abre una instancia respaldada por archivo real en disco verificando respaldos previos
         * `v1`, `v2` y `v3` según corresponda y aplicando explícitamente `MIGRATION_1_2`,
         * `MIGRATION_2_3` y `MIGRATION_3_4`.
         */
        fun openFileBackedWithVerifiedMigration(
            context: Context,
            databaseName: String,
            allowMainThreadQueries: Boolean = false
        ): CredEdiDatabase {
            CredEdiDatabaseMigrationAndBackupManager.prepareVerifiedV1BackupIfNeeded(
                context = context.applicationContext,
                databaseName = databaseName
            )
            CredEdiDatabaseMigrationAndBackupManager.prepareVerifiedV2BackupIfNeeded(
                context = context.applicationContext,
                databaseName = databaseName
            )
            CredEdiDatabaseMigrationAndBackupManager.prepareVerifiedV3BackupIfNeeded(
                context = context.applicationContext,
                databaseName = databaseName
            )
            val builder = Room.databaseBuilder(
                context.applicationContext,
                CredEdiDatabase::class.java,
                databaseName
            )
                .addMigrations(
                    CredEdiDatabaseMigrationAndBackupManager.MIGRATION_1_2,
                    CredEdiDatabaseMigrationAndBackupManager.MIGRATION_2_3,
                    CredEdiDatabaseMigrationAndBackupManager.MIGRATION_3_4
                )
                .addCallback(identityLinksIntegrityCallback)
            if (allowMainThreadQueries) {
                builder.allowMainThreadQueries()
            }
            return builder.build()
        }

        /**
         * Constructor de base de datos en memoria para pruebas unitarias y Robolectric deterministas.
         */
        fun createInMemoryForTesting(context: Context): CredEdiDatabase {
            return Room.inMemoryDatabaseBuilder(
                context.applicationContext,
                CredEdiDatabase::class.java
            )
                .addMigrations(
                    CredEdiDatabaseMigrationAndBackupManager.MIGRATION_1_2,
                    CredEdiDatabaseMigrationAndBackupManager.MIGRATION_2_3,
                    CredEdiDatabaseMigrationAndBackupManager.MIGRATION_3_4
                )
                .addCallback(identityLinksIntegrityCallback)
                .allowMainThreadQueries()
                .build()
        }
    }
}
