package com.example.persistence

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException

/**
 * Room v4 — Lote 1:
 * Estado de ciclo de vida del registro maestro de paciente en `persisted_patients`.
 *
 * Un paciente marcado como [INACTIVE_ARCHIVED] jamás puede quedar activo (`is_active_patient = 1`),
 * restricción garantizada a nivel de motor SQLite mediante triggers `BEFORE INSERT` y `BEFORE UPDATE`.
 */
enum class PersistedPatientRecordStatus {
    ACTIVE,
    INACTIVE_ARCHIVED
}

/**
 * Room v4 — Lote 1:
 * Estructura nominal del paciente almacenado en la ficha maestra cifrada.
 *
 * - [STRUCTURED_SEPARATE]: el profesional registró o confirmó explícitamente `firstNames` y `lastNames`.
 * - [LEGACY_COMBINED_UNCONFIRMED]: cadena heredada combinada conservada intacta sin separación automática.
 */
enum class PatientNameStructureMode {
    STRUCTURED_SEPARATE,
    LEGACY_COMBINED_UNCONFIRMED
}

/**
 * Room v4 — Lote 1:
 * Origen auditable de creación del registro maestro en `persisted_patients`.
 */
enum class PatientSourceOrigin {
    USER_CREATED,
    BACKFILLED_FROM_ROOM_V3
}

/**
 * Room v4 — Lote 1:
 * Entidad Room de la tabla cifrada independiente `persisted_patients`.
 *
 * Garantías de privacidad e integridad estructural:
 * - Ninguna columna en claro ni índice almacena nombres, apellidos, DNI ni fecha de nacimiento.
 * - [patientSubjectHmac] usa `HMAC-SHA256` con clave independiente en Android Keystore
 *   (preservando los alias actuales de [CredEdiCryptoManager]).
 * - [activePatientExclusivityKey] con índice `UNIQUE` y triggers SQLite `BEFORE INSERT`/`BEFORE UPDATE`
 *   garantiza a nivel de base de datos que jamás existan dos pacientes activos simultáneamente
 *   (`'CURRENT_ACTIVE_PATIENT'` solo para el único paciente activo; `NULL` para todos los demás).
 * - [encryptedPatientProfile] se cifra con `AES-256-GCM` autenticando AAD específico de tabla/fila/columna
 *   y se verifica post-descifrado mediante [plaintextSha256].
 */
@Entity(
    tableName = PersistedPatientEntity.TABLE_NAME,
    indices = [
        Index(
            name = PersistedPatientEntity.INDEX_SUBJECT_HMAC,
            value = ["patient_subject_hmac"],
            unique = true
        ),
        Index(
            name = PersistedPatientEntity.INDEX_ACTIVE_EXCLUSIVITY,
            value = ["active_patient_exclusivity_key"],
            unique = true
        ),
        Index(
            name = PersistedPatientEntity.INDEX_RECORD_STATUS,
            value = ["record_status"]
        ),
        Index(
            name = PersistedPatientEntity.INDEX_UPDATED_AT,
            value = ["updated_at_epoch_millis"]
        )
    ]
)
data class PersistedPatientEntity(
    @PrimaryKey
    @ColumnInfo(name = "patient_subject_uuid")
    val patientSubjectUuid: String,

    @ColumnInfo(name = "patient_subject_hmac")
    val patientSubjectHmac: String,

    @ColumnInfo(name = "schema_version")
    val schemaVersion: Int,

    @ColumnInfo(name = "record_status")
    val recordStatus: String,

    @ColumnInfo(name = "is_active_patient")
    val isActivePatient: Boolean,

    @ColumnInfo(name = "active_patient_exclusivity_key")
    val activePatientExclusivityKey: String?,

    @ColumnInfo(name = "name_structure_mode")
    val nameStructureMode: String,

    @ColumnInfo(name = "source_origin")
    val sourceOrigin: String,

    @ColumnInfo(name = "created_at_epoch_millis")
    val createdAtEpochMillis: Long,

    @ColumnInfo(name = "updated_at_epoch_millis")
    val updatedAtEpochMillis: Long,

    @ColumnInfo(name = "monotonic_revision")
    val monotonicRevision: Long,

    @ColumnInfo(name = "encrypted_patient_profile")
    val encryptedPatientProfile: String,

    @ColumnInfo(name = "plaintext_sha256")
    val plaintextSha256: String
) {
    companion object {
        const val TABLE_NAME = "persisted_patients"
        const val SCHEMA_VERSION = 1
        const val ACTIVE_PATIENT_EXCLUSIVITY_TOKEN = "CURRENT_ACTIVE_PATIENT"
        const val PROFILE_COLUMN_NAME = "encrypted_patient_profile"

        const val INDEX_SUBJECT_HMAC = "index_persisted_patients_subject_hmac"
        const val INDEX_ACTIVE_EXCLUSIVITY = "index_persisted_patients_active_exclusivity"
        const val INDEX_RECORD_STATUS = "index_persisted_patients_record_status"
        const val INDEX_UPDATED_AT = "index_persisted_patients_updated_at"

        const val TRIGGER_VALIDATE_INSERT = "trigger_persisted_patients_validate_insert"
        const val TRIGGER_VALIDATE_UPDATE = "trigger_persisted_patients_validate_update"

        fun expectedExclusivityKeyFor(
            isActivePatient: Boolean,
            recordStatus: PersistedPatientRecordStatus
        ): String? = if (isActivePatient && recordStatus == PersistedPatientRecordStatus.ACTIVE) {
            ACTIVE_PATIENT_EXCLUSIVITY_TOKEN
        } else {
            null
        }
    }
}

/**
 * Payload confidencial de la ficha maestra de paciente almacenado exclusivamente cifrado
 * (`AES-256-GCM`) en [PersistedPatientEntity.encryptedPatientProfile].
 */
data class PersistedPatientProfilePayload(
    val patientSubjectUuid: String,
    val nameStructureMode: PatientNameStructureMode,
    val firstNames: String = "",
    val lastNames: String = "",
    val legacyCombinedFullName: String = "",
    val dni: String = "",
    val fechaNacimiento: String = "",
    val sexoCode: String? = null,
    val esPrematuro: Boolean = false,
    val egSemanas: Int? = null,
    val egDias: Int = 0,
    val ediBirthMaturityCondition: String = "UNSPECIFIED",
    val ediEgRegistrada: Boolean = false
)

/**
 * Códec criptográfico determinista para [PersistedPatientEntity]:
 * - Usa `AES-256-GCM` a través del [CredEdiCipherProvider] existente (sin alterar los alias
 *   de Android Keystore).
 * - Autentica un AAD específico del registro (`persisted_patients|<patient_subject_uuid>|encrypted_patient_profile`).
 * - Verifica integridad bit a bit mediante `SHA-256` del JSON canónico en claro tras el descifrado.
 */
object PersistedPatientProfileCodec {

    fun buildProfileAad(patientSubjectUuid: String): ByteArray =
        CredEdiCryptoManager.buildFieldScopedAad(
            tableName = PersistedPatientEntity.TABLE_NAME,
            recordPrimaryKey = patientSubjectUuid,
            columnName = PersistedPatientEntity.PROFILE_COLUMN_NAME
        )

    fun encodePayloadToCanonicalJson(payload: PersistedPatientProfilePayload): String {
        val json = JSONObject()
        json.put("schemaVersion", PersistedPatientEntity.SCHEMA_VERSION)
        json.put("patientSubjectUuid", payload.patientSubjectUuid.trim())
        json.put("nameStructureMode", payload.nameStructureMode.name)
        json.put("firstNames", payload.firstNames)
        json.put("lastNames", payload.lastNames)
        json.put("legacyCombinedFullName", payload.legacyCombinedFullName)
        json.put("dni", payload.dni)
        json.put("fechaNacimiento", payload.fechaNacimiento)
        if (payload.sexoCode != null) {
            json.put("sexoCode", payload.sexoCode)
        } else {
            json.put("sexoCode", JSONObject.NULL)
        }
        json.put("esPrematuro", payload.esPrematuro)
        if (payload.egSemanas != null) {
            json.put("egSemanas", payload.egSemanas)
        } else {
            json.put("egSemanas", JSONObject.NULL)
        }
        json.put("egDias", payload.egDias)
        json.put("ediBirthMaturityCondition", payload.ediBirthMaturityCondition)
        json.put("ediEgRegistrada", payload.ediEgRegistrada)
        return json.toString()
    }

    fun decodePayloadFromJson(
        jsonString: String,
        expectedSubjectUuid: String
    ): PersistedPatientProfilePayload {
        val json = JSONObject(jsonString)
        val embeddedSubjectUuid = json.optString("patientSubjectUuid", "").trim()
        if (embeddedSubjectUuid != expectedSubjectUuid.trim()) {
            throw GeneralSecurityException(
                "Inconsistencia de identidad al descifrar ficha maestra de paciente: el UUID interno no coincide con la clave primaria."
            )
        }
        val modeRaw = json.optString("nameStructureMode", PatientNameStructureMode.LEGACY_COMBINED_UNCONFIRMED.name)
        val mode = try {
            PatientNameStructureMode.valueOf(modeRaw)
        } catch (_: IllegalArgumentException) {
            throw GeneralSecurityException("Modo de estructura nominal no reconocido en ficha maestra: $modeRaw")
        }
        val sexoCode = if (json.isNull("sexoCode")) null else json.optString("sexoCode").ifBlank { null }
        val egSemanas = if (json.isNull("egSemanas")) null else json.optInt("egSemanas")
        return PersistedPatientProfilePayload(
            patientSubjectUuid = embeddedSubjectUuid,
            nameStructureMode = mode,
            firstNames = json.optString("firstNames", ""),
            lastNames = json.optString("lastNames", ""),
            legacyCombinedFullName = json.optString("legacyCombinedFullName", ""),
            dni = json.optString("dni", ""),
            fechaNacimiento = json.optString("fechaNacimiento", ""),
            sexoCode = sexoCode,
            esPrematuro = json.optBoolean("esPrematuro", false),
            egSemanas = egSemanas,
            egDias = json.optInt("egDias", 0),
            ediBirthMaturityCondition = json.optString("ediBirthMaturityCondition", "UNSPECIFIED"),
            ediEgRegistrada = json.optBoolean("ediEgRegistrada", false)
        )
    }

    @Throws(GeneralSecurityException::class)
    fun encryptToEntity(
        payload: PersistedPatientProfilePayload,
        patientSubjectHmac: String,
        cipherProvider: CredEdiCipherProvider,
        recordStatus: PersistedPatientRecordStatus = PersistedPatientRecordStatus.ACTIVE,
        isActivePatient: Boolean = false,
        sourceOrigin: PatientSourceOrigin = PatientSourceOrigin.USER_CREATED,
        createdAtEpochMillis: Long,
        updatedAtEpochMillis: Long,
        monotonicRevision: Long
    ): PersistedPatientEntity {
        val cleanSubjectUuid = payload.patientSubjectUuid.trim()
        if (cleanSubjectUuid.isEmpty()) {
            throw GeneralSecurityException("No se puede cifrar una ficha maestra sin patientSubjectUuid.")
        }
        if (isActivePatient && recordStatus != PersistedPatientRecordStatus.ACTIVE) {
            throw GeneralSecurityException("Un paciente archivado/inactivo no puede cifrarse como paciente activo.")
        }
        val canonicalJson = encodePayloadToCanonicalJson(payload.copy(patientSubjectUuid = cleanSubjectUuid))
        val plaintextBytes = canonicalJson.toByteArray(StandardCharsets.UTF_8)
        val sha256 = CredEdiCryptoManager.sha256Hex(plaintextBytes)
        val aad = buildProfileAad(cleanSubjectUuid)
        val encryptedProfile = cipherProvider.encrypt(plaintextBytes, associatedData = aad)
        return PersistedPatientEntity(
            patientSubjectUuid = cleanSubjectUuid,
            patientSubjectHmac = patientSubjectHmac.trim(),
            schemaVersion = PersistedPatientEntity.SCHEMA_VERSION,
            recordStatus = recordStatus.name,
            isActivePatient = isActivePatient,
            activePatientExclusivityKey = PersistedPatientEntity.expectedExclusivityKeyFor(
                isActivePatient = isActivePatient,
                recordStatus = recordStatus
            ),
            nameStructureMode = payload.nameStructureMode.name,
            sourceOrigin = sourceOrigin.name,
            createdAtEpochMillis = createdAtEpochMillis,
            updatedAtEpochMillis = updatedAtEpochMillis,
            monotonicRevision = monotonicRevision,
            encryptedPatientProfile = encryptedProfile,
            plaintextSha256 = sha256
        )
    }

    @Throws(GeneralSecurityException::class)
    fun decryptAndVerifyEntity(
        entity: PersistedPatientEntity,
        cipherProvider: CredEdiCipherProvider
    ): PersistedPatientProfilePayload {
        val aad = buildProfileAad(entity.patientSubjectUuid)
        val decryptedBytes = cipherProvider.decrypt(
            ciphertextPayload = entity.encryptedPatientProfile,
            associatedData = aad
        )
        val computedSha256 = CredEdiCryptoManager.sha256Hex(decryptedBytes)
        if (!computedSha256.equals(entity.plaintextSha256, ignoreCase = true)) {
            throw GeneralSecurityException(
                "Integridad comprometida en persisted_patients: el SHA-256 descifrado no coincide con el almacenado."
            )
        }
        val canonicalJson = String(decryptedBytes, StandardCharsets.UTF_8)
        val decoded = decodePayloadFromJson(
            jsonString = canonicalJson,
            expectedSubjectUuid = entity.patientSubjectUuid
        )
        if (decoded.nameStructureMode.name != entity.nameStructureMode) {
            throw GeneralSecurityException(
                "Inconsistencia de integridad: name_structure_mode en columna difiere del payload cifrado."
            )
        }
        return decoded
    }
}
