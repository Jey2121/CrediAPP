package com.example.persistence

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Proveedor dedicado de índice ciego criptográfico (`HMAC-SHA256`) separado del proveedor de
 * cifrado autenticado (`AES-256-GCM`) para impedir reutilización indebida de claves.
 */
interface CredEdiPatientIdentityHmacProvider {
    /**
     * HUANCA-03B & Room v3:
     * Calcula un índice criptográficamente protegido (`HMAC-SHA256`) para vincular evaluaciones
     * y asociaciones de identidad sin almacenar el DNI en claro ni utilizar jamás `SHA-256` directo.
     */
    @Throws(GeneralSecurityException::class)
    fun computePatientIdentityHmac(canonicalPatientIdentity: String): String
}

/**
 * MEDIO-06 — LOTE 1 & HUANCA-03B & Room v3:
 * Proveedor de cifrado autenticado AEAD (`AES-256-GCM`) e índice ciego autenticado (`HMAC-SHA256`)
 * con claves independientes para proteger datos clínicos personales, respuestas EDI, evaluaciones
 * Huanca Test y asociaciones de identidad en reposo dentro de Room.
 */
interface CredEdiCipherProvider : CredEdiPatientIdentityHmacProvider {
    @Throws(GeneralSecurityException::class)
    fun encrypt(plaintext: ByteArray, associatedData: ByteArray? = null): String

    @Throws(GeneralSecurityException::class)
    fun decrypt(ciphertextPayload: String, associatedData: ByteArray? = null): ByteArray

    @Throws(GeneralSecurityException::class)
    override fun computePatientIdentityHmac(canonicalPatientIdentity: String): String {
        val domainSeparated = "${CredEdiCryptoManager.PATIENT_INDEX_HMAC_DOMAIN}|${canonicalPatientIdentity.trim()}"
        return CredEdiCryptoManager.computeHmacSha256Hex(
            keyBytes = CredEdiCryptoManager.DEFAULT_FALLBACK_HMAC_KEY_BYTES,
            message = domainSeparated
        )
    }
}

/**
 * Gestor criptográfico canónico para `CRED & EDI Antropometría 1.0`.
 *
 * - Algoritmo: `AES/GCM/NoPadding` (256 bits) con etiqueta de autenticación de 128 bits (`GCM_TAG_LENGTH_BITS = 128`)
 *   y vector de inicialización aleatorio de 96 bits (`GCM_IV_LENGTH_BYTES = 12`).
 * - Formato de carga cifrada codificada: `v1:<Base64(IV_12B || CIPHERTEXT_AND_TAG)>`.
 * - Integridad adicional: resumen criptográfico `SHA-256` del JSON canónico en claro para verificar post-descifrado.
 * - Índice de paciente (HUANCA-03B): `HMAC-SHA256` con clave secreta de 256 bits y separación de dominio
 *   [PATIENT_INDEX_HMAC_DOMAIN] (prohibido el uso de `SHA-256` directo sobre el DNI).
 */
object CredEdiCryptoManager {
    const val PAYLOAD_PREFIX = "v1:"
    const val PATIENT_HMAC_PREFIX = "hmac_v1:"
    const val AES_TRANSFORMATION = "AES/GCM/NoPadding"
    const val HMAC_ALGORITHM = "HmacSHA256"
    const val GCM_IV_LENGTH_BYTES = 12
    const val GCM_TAG_LENGTH_BITS = 128
    const val DEFAULT_KEYSTORE_ALIAS = "cred_edi_clinical_master_key_v1"
    const val DEFAULT_PATIENT_INDEX_HMAC_KEYSTORE_ALIAS = "cred_edi_huanca_patient_index_hmac_key_v1"
    const val PATIENT_INDEX_HMAC_DOMAIN = "HUANCA_PATIENT_INDEX_V1"

    internal val DEFAULT_FALLBACK_HMAC_KEY_BYTES: ByteArray by lazy {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        bytes
    }

    fun sha256Hex(input: String): String =
        sha256Hex(input.toByteArray(StandardCharsets.UTF_8))

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            sb.append(String.format("%02x", b))
        }
        return sb.toString()
    }

    @Throws(GeneralSecurityException::class)
    fun computeHmacSha256Hex(keyBytes: ByteArray, message: String): String {
        if (keyBytes.isEmpty()) {
            throw GeneralSecurityException("Clave HMAC vacía o inválida.")
        }
        val mac = Mac.getInstance(HMAC_ALGORITHM)
        mac.init(SecretKeySpec(keyBytes, HMAC_ALGORITHM))
        val tag = mac.doFinal(message.toByteArray(StandardCharsets.UTF_8))
        val sb = StringBuilder(PATIENT_HMAC_PREFIX.length + tag.size * 2)
        sb.append(PATIENT_HMAC_PREFIX)
        for (b in tag) {
            sb.append(String.format("%02x", b))
        }
        return sb.toString()
    }

    fun generateRandom256BitAesKey(): SecretKey {
        val keyGen = KeyGenerator.getInstance("AES")
        keyGen.init(256, SecureRandom())
        return keyGen.generateKey()
    }

    /**
     * Genera una clave secreta independiente de 256 bits dedicada exclusivamente a `HmacSHA256`,
     * separada de la clave `AES-256-GCM`.
     */
    fun generateRandom256BitHmacKey(): SecretKey {
        val keyGen = KeyGenerator.getInstance(HMAC_ALGORITHM)
        keyGen.init(256, SecureRandom())
        return keyGen.generateKey()
    }

    /**
     * Construye un Additional Authenticated Data (AAD) diferenciado por tabla, clave primaria
     * y columna para impedir intercambios de ciphertexts entre columnas o filas.
     */
    fun buildFieldScopedAad(
        tableName: String,
        recordPrimaryKey: String,
        columnName: String
    ): ByteArray = "$tableName|${recordPrimaryKey.trim()}|$columnName".toByteArray(StandardCharsets.UTF_8)

    fun encodePayload(iv: ByteArray, ciphertextWithTag: ByteArray): String {
        require(iv.size == GCM_IV_LENGTH_BYTES) {
            "IV GCM inválido: se esperaban $GCM_IV_LENGTH_BYTES bytes y se recibieron ${iv.size}."
        }
        val combined = ByteBuffer.allocate(iv.size + ciphertextWithTag.size)
            .put(iv)
            .put(ciphertextWithTag)
            .array()
        return PAYLOAD_PREFIX + Base64.getEncoder().withoutPadding().encodeToString(combined)
    }

    @Throws(GeneralSecurityException::class)
    fun decodePayload(encoded: String): Pair<ByteArray, ByteArray> {
        if (!encoded.startsWith(PAYLOAD_PREFIX)) {
            throw GeneralSecurityException("Prefijo de versión de cifrado no reconocido o corrupto.")
        }
        val base64Part = encoded.removePrefix(PAYLOAD_PREFIX)
        val combined = try {
            Base64.getDecoder().decode(base64Part)
        } catch (e: IllegalArgumentException) {
            throw GeneralSecurityException("Carga cifrada Base64 malformada.", e)
        }
        val canonicalWithoutPadding = Base64.getEncoder().withoutPadding().encodeToString(combined)
        val canonicalWithPadding = Base64.getEncoder().encodeToString(combined)
        if (base64Part != canonicalWithoutPadding && base64Part != canonicalWithPadding) {
            throw GeneralSecurityException("Carga cifrada Base64 no canónica o adulterada.")
        }
        if (combined.size <= GCM_IV_LENGTH_BYTES + (GCM_TAG_LENGTH_BITS / 8)) {
            throw GeneralSecurityException("Carga cifrada truncada o menor que el tamaño mínimo GCM.")
        }
        val iv = combined.copyOfRange(0, GCM_IV_LENGTH_BYTES)
        val ciphertextWithTag = combined.copyOfRange(GCM_IV_LENGTH_BYTES, combined.size)
        return iv to ciphertextWithTag
    }
}

/**
 * Proveedor AES-256-GCM y HMAC-SHA256 con claves criptográficas estrictamente separadas en JVM.
 * - [aesSecretKey]: utilizada EXCLUSIVAMENTE para cifrado autenticado `AES/GCM/NoPadding`.
 * - [hmacSecretKey]: utilizada EXCLUSIVAMENTE para índices ciegos `HmacSHA256`.
 * Se utiliza en pruebas unitarias/Robolectric y jamás reutiliza por defecto la clave AES como HMAC.
 */
class JvmAesGcmCipherProvider(
    private val aesSecretKey: SecretKey = CredEdiCryptoManager.generateRandom256BitAesKey(),
    private val hmacSecretKey: SecretKey = CredEdiCryptoManager.generateRandom256BitHmacKey()
) : CredEdiCipherProvider {

    private val secureRandom = SecureRandom()

    override fun encrypt(plaintext: ByteArray, associatedData: ByteArray?): String {
        val iv = ByteArray(CredEdiCryptoManager.GCM_IV_LENGTH_BYTES)
        secureRandom.nextBytes(iv)
        val cipher = Cipher.getInstance(CredEdiCryptoManager.AES_TRANSFORMATION)
        val spec = GCMParameterSpec(CredEdiCryptoManager.GCM_TAG_LENGTH_BITS, iv)
        cipher.init(Cipher.ENCRYPT_MODE, aesSecretKey, spec)
        if (associatedData != null && associatedData.isNotEmpty()) {
            cipher.updateAAD(associatedData)
        }
        val ciphertext = cipher.doFinal(plaintext)
        return CredEdiCryptoManager.encodePayload(iv, ciphertext)
    }

    override fun decrypt(ciphertextPayload: String, associatedData: ByteArray?): ByteArray {
        val (iv, ciphertextWithTag) = CredEdiCryptoManager.decodePayload(ciphertextPayload)
        val cipher = Cipher.getInstance(CredEdiCryptoManager.AES_TRANSFORMATION)
        val spec = GCMParameterSpec(CredEdiCryptoManager.GCM_TAG_LENGTH_BITS, iv)
        cipher.init(Cipher.DECRYPT_MODE, aesSecretKey, spec)
        if (associatedData != null && associatedData.isNotEmpty()) {
            cipher.updateAAD(associatedData)
        }
        return cipher.doFinal(ciphertextWithTag)
    }

    override fun computePatientIdentityHmac(canonicalPatientIdentity: String): String {
        val mac = Mac.getInstance(CredEdiCryptoManager.HMAC_ALGORITHM)
        mac.init(hmacSecretKey)
        val domainSeparated = "${CredEdiCryptoManager.PATIENT_INDEX_HMAC_DOMAIN}|${canonicalPatientIdentity.trim()}"
        val tag = mac.doFinal(domainSeparated.toByteArray(StandardCharsets.UTF_8))
        val sb = StringBuilder(CredEdiCryptoManager.PATIENT_HMAC_PREFIX.length + tag.size * 2)
        sb.append(CredEdiCryptoManager.PATIENT_HMAC_PREFIX)
        for (b in tag) {
            sb.append(String.format("%02x", b))
        }
        return sb.toString()
    }

    companion object {
        /**
         * Constructor de compatibilidad EXCLUSIVO PARA PRUEBAS que reproduce el comportamiento
         * legado de Room v2 en JVM (cuando una sola clave AES se reutilizaba también para HMAC)
         * a fin de documentar y contrastar la diferencia criptográfica frente a claves separadas.
         */
        fun createLegacyV2SharedKeyForTesting(sharedAesKey: SecretKey): JvmAesGcmCipherProvider {
            val encoded = sharedAesKey.encoded
                ?: throw GeneralSecurityException("La clave AES legada no expone material codificado.")
            val legacyHmacKey = SecretKeySpec(encoded, CredEdiCryptoManager.HMAC_ALGORITHM)
            return JvmAesGcmCipherProvider(
                aesSecretKey = sharedAesKey,
                hmacSecretKey = legacyHmacKey
            )
        }
    }
}

/**
 * Proveedor AES-256-GCM y HMAC-SHA256 respaldado exclusivamente por `AndroidKeyStore` en dispositivos Android reales/emulador.
 * Cumple regla crítica de seguridad (MEDIO-06 Lote 2, Sección 6 & HUANCA-03B):
 * - No sustituye la clave por una alternativa insegura si `AndroidKeyStore` falla.
 * - Lanza [GeneralSecurityException] ante cualquier fallo del almacén de claves del sistema.
 */
class AndroidKeyStoreAesGcmCipherProvider(
    private val keyAlias: String = CredEdiCryptoManager.DEFAULT_KEYSTORE_ALIAS,
    private val hmacKeyAlias: String = CredEdiCryptoManager.DEFAULT_PATIENT_INDEX_HMAC_KEYSTORE_ALIAS
) : CredEdiCipherProvider {

    @Throws(GeneralSecurityException::class)
    private fun obtainOrCreateAndroidKeyStoreKey(): SecretKey {
        try {
            val keyStore = KeyStore.getInstance("AndroidKeyStore")
            keyStore.load(null)
            val existingKey = keyStore.getKey(keyAlias, null) as? SecretKey
            if (existingKey != null) {
                return existingKey
            }
            val keyGenerator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES,
                "AndroidKeyStore"
            )
            val spec = KeyGenParameterSpec.Builder(
                keyAlias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
            keyGenerator.init(spec)
            return keyGenerator.generateKey()
                ?: throw GeneralSecurityException("AndroidKeyStore devolvió una clave nula para el alias $keyAlias.")
        } catch (e: GeneralSecurityException) {
            throw e
        } catch (t: Throwable) {
            throw GeneralSecurityException("Fallo en AndroidKeyStore al obtener o generar la clave maestra AES-256-GCM.", t)
        }
    }

    @Throws(GeneralSecurityException::class)
    private fun obtainOrCreateAndroidKeyStoreHmacKey(): SecretKey {
        try {
            val keyStore = KeyStore.getInstance("AndroidKeyStore")
            keyStore.load(null)
            val existingKey = keyStore.getKey(hmacKeyAlias, null) as? SecretKey
            if (existingKey != null) {
                return existingKey
            }
            val keyGenerator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_HMAC_SHA256,
                "AndroidKeyStore"
            )
            val spec = KeyGenParameterSpec.Builder(
                hmacKeyAlias,
                KeyProperties.PURPOSE_SIGN
            )
                .setKeySize(256)
                .build()
            keyGenerator.init(spec)
            return keyGenerator.generateKey()
                ?: throw GeneralSecurityException("AndroidKeyStore devolvió una clave HMAC nula para el alias $hmacKeyAlias.")
        } catch (e: GeneralSecurityException) {
            throw e
        } catch (t: Throwable) {
            throw GeneralSecurityException("Fallo en AndroidKeyStore al obtener o generar la clave HMAC-SHA256 de índice de paciente.", t)
        }
    }

    override fun encrypt(plaintext: ByteArray, associatedData: ByteArray?): String {
        try {
            val hardwareKey = obtainOrCreateAndroidKeyStoreKey()
            val cipher = Cipher.getInstance(CredEdiCryptoManager.AES_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, hardwareKey)
            if (associatedData != null && associatedData.isNotEmpty()) {
                cipher.updateAAD(associatedData)
            }
            val ciphertext = cipher.doFinal(plaintext)
            val iv = cipher.iv
                ?: throw GeneralSecurityException("AndroidKeyStore no generó un IV válido para AES-GCM.")
            return CredEdiCryptoManager.encodePayload(iv, ciphertext)
        } catch (e: GeneralSecurityException) {
            throw e
        } catch (t: Throwable) {
            throw GeneralSecurityException("Error al cifrar con AndroidKeyStore AES-256-GCM.", t)
        }
    }

    override fun decrypt(ciphertextPayload: String, associatedData: ByteArray?): ByteArray {
        try {
            val hardwareKey = obtainOrCreateAndroidKeyStoreKey()
            val (iv, ciphertextWithTag) = CredEdiCryptoManager.decodePayload(ciphertextPayload)
            val cipher = Cipher.getInstance(CredEdiCryptoManager.AES_TRANSFORMATION)
            val spec = GCMParameterSpec(CredEdiCryptoManager.GCM_TAG_LENGTH_BITS, iv)
            cipher.init(Cipher.DECRYPT_MODE, hardwareKey, spec)
            if (associatedData != null && associatedData.isNotEmpty()) {
                cipher.updateAAD(associatedData)
            }
            return cipher.doFinal(ciphertextWithTag)
        } catch (e: GeneralSecurityException) {
            throw e
        } catch (t: Throwable) {
            throw GeneralSecurityException("Error al descifrar con AndroidKeyStore AES-256-GCM.", t)
        }
    }

    override fun computePatientIdentityHmac(canonicalPatientIdentity: String): String {
        try {
            val hmacKey = obtainOrCreateAndroidKeyStoreHmacKey()
            val mac = Mac.getInstance(CredEdiCryptoManager.HMAC_ALGORITHM)
            mac.init(hmacKey)
            val domainSeparated = "${CredEdiCryptoManager.PATIENT_INDEX_HMAC_DOMAIN}|${canonicalPatientIdentity.trim()}"
            val tag = mac.doFinal(domainSeparated.toByteArray(StandardCharsets.UTF_8))
            val sb = StringBuilder(CredEdiCryptoManager.PATIENT_HMAC_PREFIX.length + tag.size * 2)
            sb.append(CredEdiCryptoManager.PATIENT_HMAC_PREFIX)
            for (b in tag) {
                sb.append(String.format("%02x", b))
            }
            return sb.toString()
        } catch (e: GeneralSecurityException) {
            throw e
        } catch (t: Throwable) {
            throw GeneralSecurityException("Error al calcular HMAC-SHA256 de índice de paciente en AndroidKeyStore.", t)
        }
    }
}
