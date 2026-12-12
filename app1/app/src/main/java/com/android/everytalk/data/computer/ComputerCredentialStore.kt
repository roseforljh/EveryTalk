package com.android.everytalk.data.computer

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.CharBuffer
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

private const val COMPUTER_KEYSTORE_ALIAS = "everytalk_computer_credentials_v1"
private const val ENVELOPE_VERSION = 1
private const val GCM_TAG_BITS = 128
private const val GCM_NONCE_BYTES = 12
private const val DATA_KEY_BYTES = 32
private const val MAX_ENCRYPTED_FIELD_BYTES = 4 * 1024 * 1024
private const val CREDENTIAL_PAYLOAD_VERSION = 1

internal data class ComputerEncryptedEnvelope(
    val ciphertext: ByteArray,
    val nonce: ByteArray,
    val wrappedKey: ByteArray,
    val wrappedKeyNonce: ByteArray,
)

/**
 * 实现本地信封加密。每条记录使用独立数据密钥，Keystore Key 只负责包装数据密钥。
 * context 作为 GCM AAD 绑定资源，复制密文到另一个 Computer 或 Secret 后会认证失败。
 */
internal class ComputerEnvelopeCipher(
    private val masterKey: SecretKey,
    private val secureRandom: SecureRandom = SecureRandom(),
) {
    fun encrypt(context: String, plaintext: ByteArray): ComputerEncryptedEnvelope {
        val dataKeyBytes = ByteArray(DATA_KEY_BYTES).also(secureRandom::nextBytes)
        return try {
            val dataKey = SecretKeySpec(dataKeyBytes, KeyProperties.KEY_ALGORITHM_AES)
            val nonce = ByteArray(GCM_NONCE_BYTES).also(secureRandom::nextBytes)
            val ciphertext = aesGcmEncrypt(dataKey, nonce, "computer-data:$context", plaintext)

            // Android Keystore 主密钥要求系统生成随机 IV。加密时不传 GCMParameterSpec，
            // 再把 Keystore 生成的 IV 写入信封，解密时继续使用该 IV 即可兼容现有格式。
            val wrappingCipher = Cipher.getInstance("AES/GCM/NoPadding")
            wrappingCipher.init(Cipher.ENCRYPT_MODE, masterKey)
            wrappingCipher.updateAAD("computer-key:$context".toByteArray(Charsets.UTF_8))
            val wrappedKey = wrappingCipher.doFinal(dataKeyBytes)
            val wrappedKeyNonce = wrappingCipher.iv.copyOf()
            ComputerEncryptedEnvelope(ciphertext, nonce, wrappedKey, wrappedKeyNonce)
        } finally {
            dataKeyBytes.fill(0)
        }
    }

    fun decrypt(context: String, envelope: ComputerEncryptedEnvelope): ByteArray {
        val dataKeyBytes = try {
            aesGcmDecrypt(
                masterKey,
                envelope.wrappedKeyNonce,
                "computer-key:$context",
                envelope.wrappedKey,
            )
        } catch (error: Exception) {
            throw ComputerException(
                code = ComputerErrorCodes.KEYSTORE_UNAVAILABLE,
                message = "本地凭据无法解密",
                cause = error,
            )
        }
        return try {
            aesGcmDecrypt(
                SecretKeySpec(dataKeyBytes, KeyProperties.KEY_ALGORITHM_AES),
                envelope.nonce,
                "computer-data:$context",
                envelope.ciphertext,
            )
        } catch (error: Exception) {
            throw ComputerException(
                code = ComputerErrorCodes.KEYSTORE_UNAVAILABLE,
                message = "本地凭据认证失败",
                cause = error,
            )
        } finally {
            dataKeyBytes.fill(0)
        }
    }

    private fun aesGcmEncrypt(key: SecretKey, nonce: ByteArray, aad: String, plaintext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, nonce))
        cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
        return cipher.doFinal(plaintext)
    }

    private fun aesGcmDecrypt(key: SecretKey, nonce: ByteArray, aad: String, ciphertext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, nonce))
        cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
        return cipher.doFinal(ciphertext)
    }
}

internal object ComputerEnvelopeCodec {
    private const val MAGIC = 0x45544356 // ETCV

    fun encode(envelope: ComputerEncryptedEnvelope): ByteArray = ByteArrayOutputStream().use { bytes ->
        DataOutputStream(bytes).use { output ->
            output.writeInt(MAGIC)
            output.writeInt(ENVELOPE_VERSION)
            output.writeBoundedBytes(envelope.nonce)
            output.writeBoundedBytes(envelope.wrappedKeyNonce)
            output.writeBoundedBytes(envelope.wrappedKey)
            output.writeBoundedBytes(envelope.ciphertext)
        }
        bytes.toByteArray()
    }

    fun decode(encoded: ByteArray): ComputerEncryptedEnvelope = DataInputStream(ByteArrayInputStream(encoded)).use { input ->
        require(input.readInt() == MAGIC) { "凭据文件标识无效" }
        require(input.readInt() == ENVELOPE_VERSION) { "凭据文件版本不受支持" }
        val nonce = input.readBoundedBytes()
        val wrappedKeyNonce = input.readBoundedBytes()
        val wrappedKey = input.readBoundedBytes()
        val ciphertext = input.readBoundedBytes()
        require(input.available() == 0) { "凭据文件包含多余数据" }
        ComputerEncryptedEnvelope(ciphertext, nonce, wrappedKey, wrappedKeyNonce)
    }

    private fun DataOutputStream.writeBoundedBytes(value: ByteArray) {
        require(value.size <= MAX_ENCRYPTED_FIELD_BYTES)
        writeInt(value.size)
        write(value)
    }

    private fun DataInputStream.readBoundedBytes(): ByteArray {
        val size = readInt()
        require(size in 0..MAX_ENCRYPTED_FIELD_BYTES) { "凭据文件字段大小无效" }
        return ByteArray(size).also(::readFully)
    }
}

internal object ComputerCredentialCodec {
    fun encode(credential: ComputerCredential): ByteArray = ByteArrayOutputStream().use { bytes ->
        DataOutputStream(bytes).use { output ->
            output.writeInt(CREDENTIAL_PAYLOAD_VERSION)
            when (credential) {
                is ComputerCredential.Password -> {
                    output.writeByte(1)
                    output.writeSecretChars(credential.password)
                }
                is ComputerCredential.PrivateKey -> {
                    output.writeByte(2)
                    output.writeSecretChars(credential.privateKey)
                    output.writeNullableSecretChars(credential.passphrase)
                }
            }
        }
        bytes.toByteArray()
    }

    fun decode(encoded: ByteArray): ComputerCredential = DataInputStream(ByteArrayInputStream(encoded)).use { input ->
        require(input.readInt() == CREDENTIAL_PAYLOAD_VERSION) { "凭据版本不受支持" }
        val credential = when (input.readUnsignedByte()) {
            1 -> ComputerCredential.Password(input.readSecretChars())
            2 -> ComputerCredential.PrivateKey(input.readSecretChars(), input.readNullableSecretChars())
            else -> error("凭据类型无效")
        }
        require(input.available() == 0) { "凭据包含多余数据" }
        credential
    }

    private fun DataOutputStream.writeSecretChars(value: CharArray) {
        val encoded = Charsets.UTF_8.newEncoder().encode(CharBuffer.wrap(value))
        val bytes = ByteArray(encoded.remaining()).also(encoded::get)
        try {
            require(bytes.size <= MAX_ENCRYPTED_FIELD_BYTES)
            writeInt(bytes.size)
            write(bytes)
        } finally {
            bytes.fill(0)
        }
    }

    private fun DataOutputStream.writeNullableSecretChars(value: CharArray?) {
        if (value == null) {
            writeInt(-1)
            return
        }
        writeSecretChars(value)
    }

    private fun DataInputStream.readSecretChars(size: Int = readInt()): CharArray {
        require(size in 0..MAX_ENCRYPTED_FIELD_BYTES) { "凭据字段大小无效" }
        val bytes = ByteArray(size).also(::readFully)
        return try {
            val decoded = Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes))
            CharArray(decoded.remaining()).also(decoded::get)
        } finally {
            bytes.fill(0)
        }
    }

    private fun DataInputStream.readNullableSecretChars(): CharArray? {
        val size = readInt()
        return if (size == -1) null else readSecretChars(size)
    }
}

class ComputerCredentialStore private constructor(private val context: Context, private val recordSyncChanges: Boolean, masterKey: SecretKey?) {
    constructor(context: Context, recordSyncChanges: Boolean = true) : this(context, recordSyncChanges, null)
    /** 存储测试只替换设备主密钥；信封、AAD 和原子文件均执行生产逻辑。 */
    internal constructor(context: Context, masterKey: SecretKey) : this(context, false, masterKey)

    /** 写入服务器已经写进账号同步的同一份内容（例如服务器续期后的令牌）：只更新本机，不再标记推送，免得旧值反写。 */
    fun withoutSyncRecording(): ComputerCredentialStore = if (!recordSyncChanges) this else ComputerCredentialStore(context, false)

    private val rootDirectory = File(context.noBackupFilesDir, "computer_credentials")
    private val envelopeCipher by lazy { ComputerEnvelopeCipher(masterKey ?: getOrCreateMasterKey()) }

    suspend fun saveComputerCredential(computerId: String, credential: ComputerCredential) =
        saveCredential("credential:$computerId", credential)

    suspend fun loadComputerCredential(computerId: String): ComputerCredential = withContext(Dispatchers.IO) {
        val scope = "credential:$computerId"
        val file = fileForScope(scope)
        if (!file.isFile) {
            throw ComputerException(
                code = ComputerErrorCodes.CREDENTIAL_MISSING,
                message = "本地服务器凭据不存在",
                action = "UPDATE_CREDENTIAL",
            )
        }
        val plaintext = envelopeCipher.decrypt(scope, readEnvelope(file))
        try {
            ComputerCredentialCodec.decode(plaintext)
        } finally {
            plaintext.fill(0)
        }
    }

    suspend fun deleteComputerCredential(computerId: String) = withContext(Dispatchers.IO) {
        cryptoShred(fileForScope("credential:$computerId"))
        recordMutation("credential:$computerId")
    }

    /**
     * 专用 SSH Key 安装后，连接凭据会被替换；这里单独保留用户最初填写的登录信息，
     * 用于详情页编辑、重新配置，以及服务器更换 Host Key 后专用 Key 失效时的登录回退。
     * 凭据仍由 Android Keystore 加密，不会写入 Room。
     */
    suspend fun saveOriginalComputerCredential(computerId: String, credential: ComputerCredential) =
        saveCredential("original-credential:$computerId", credential)

    suspend fun loadOriginalComputerCredential(computerId: String): ComputerCredential? =
        loadOptionalCredential("original-credential:$computerId")

    suspend fun deleteOriginalComputerCredential(computerId: String) = withContext(Dispatchers.IO) {
        cryptoShred(fileForScope("original-credential:$computerId"))
        recordMutation("original-credential:$computerId")
    }

    /** sudo 密码与 SSH 凭据分开加密，root 或免密 sudo 时传 null 会清除旧值。 */
    suspend fun saveComputerSudoPassword(computerId: String, password: CharArray?) {
        if (password == null || password.isEmpty()) {
            password?.fill('\u0000')
            deleteComputerSudoPassword(computerId)
            return
        }
        saveCredential("sudo-password:$computerId", ComputerCredential.Password(password))
    }

    suspend fun loadComputerSudoPassword(computerId: String): CharArray? {
        val credential = loadOptionalCredential("sudo-password:$computerId") ?: return null
        return when (credential) {
            is ComputerCredential.Password -> credential.password
            is ComputerCredential.PrivateKey -> {
                credential.clear()
                throw ComputerException(ComputerErrorCodes.CREDENTIAL_MISSING, "本地 sudo 密码格式无效")
            }
        }
    }

    suspend fun deleteComputerSudoPassword(computerId: String) = withContext(Dispatchers.IO) {
        cryptoShred(fileForScope("sudo-password:$computerId"))
        recordMutation("sudo-password:$computerId")
    }

    suspend fun saveWorkspaceSecret(secretId: String, value: CharArray) = withContext(Dispatchers.IO) {
        val scope = "workspace-secret:$secretId"
        val credential = ComputerCredential.Password(value)
        val plaintext = ComputerCredentialCodec.encode(credential)
        try {
            writeEnvelope(fileForScope(scope), envelopeCipher.encrypt(scope, plaintext))
            recordMutation(scope)
        } finally {
            plaintext.fill(0)
            credential.clear()
        }
    }

    suspend fun loadWorkspaceSecret(secretId: String): CharArray = withContext(Dispatchers.IO) {
        val scope = "workspace-secret:$secretId"
        val file = fileForScope(scope)
        if (!file.isFile) {
            throw ComputerException(
                code = ComputerErrorCodes.CREDENTIAL_MISSING,
                message = "Workspace Secret 不存在",
            )
        }
        val plaintext = envelopeCipher.decrypt(scope, readEnvelope(file))
        try {
            val decoded = ComputerCredentialCodec.decode(plaintext)
            when (decoded) {
                is ComputerCredential.Password -> decoded.password
                is ComputerCredential.PrivateKey -> {
                    decoded.clear()
                    error("Workspace Secret 类型无效")
                }
            }
        } finally {
            plaintext.fill(0)
        }
    }

    suspend fun deleteWorkspaceSecret(secretId: String) = withContext(Dispatchers.IO) {
        cryptoShred(fileForScope("workspace-secret:$secretId"))
        recordMutation("workspace-secret:$secretId")
    }

    /** OAuth PKCE verifier 只进入 Keystore 封装的文件，Room 仅保存 opaque reference。 */
    suspend fun saveOAuthVerifier(reference: String, verifier: CharArray) =
        saveCredential("oauth-verifier:$reference", ComputerCredential.Password(verifier))

    suspend fun loadOAuthVerifier(reference: String): CharArray? {
        val credential = loadOptionalCredential("oauth-verifier:$reference") ?: return null
        return when (credential) {
            is ComputerCredential.Password -> credential.password
            else -> {
                credential.clear()
                null
            }
        }
    }

    suspend fun deleteOAuthVerifier(reference: String) = withContext(Dispatchers.IO) {
        cryptoShred(fileForScope("oauth-verifier:$reference"))
    }

    /**
     * Agent 执行期长期授权材料。reference 由 Broker 生成并只作为 StoredAuthorization 引用保存。
     * Secret 正文仍只进入 Keystore 封装文件，不进入 Room、Tool Call 或模型上下文。
     */
    suspend fun saveAgentAuthorization(reference: String, value: CharArray) {
        requireAgentAuthorizationReference(reference)
        saveCredential("agent-authorization:$reference", ComputerCredential.Password(value))
    }

    suspend fun loadAgentAuthorization(reference: String): CharArray? {
        requireAgentAuthorizationReference(reference)
        val credential = loadOptionalCredential("agent-authorization:$reference") ?: return null
        return when (credential) {
            is ComputerCredential.Password -> credential.password
            else -> {
                credential.clear()
                null
            }
        }
    }

    suspend fun deleteAgentAuthorization(reference: String) = withContext(Dispatchers.IO) {
        requireAgentAuthorizationReference(reference)
        cryptoShred(fileForScope("agent-authorization:$reference"))
        recordMutation("agent-authorization:$reference")
    }

    /**
     * 云端 POST 结果未知时，重启仍需以完全相同的输入查询/重交同一 Run。
     * 输入含密钥，只以 Keystore 信封保存；分块避免复用凭据格式的 4 MiB 字段上限，清单最后原子写入。
     */
    internal suspend fun saveCloudAgentInput(accountId: String, runId: String, bytes: ByteArray) = withContext(Dispatchers.IO) {
        requireCloudAgentIdentity(accountId, runId)
        require(bytes.isNotEmpty() && bytes.size <= 24 * 1024 * 1024) { "云端请求需在 1 字节到 24 MiB 之间，请减少附件" }
        val scope = "cloud-agent:$accountId:$runId"
        loadCloudAgentInput(accountId, runId)?.let { saved ->
            try { check(saved.contentEquals(bytes)) { "同一个云端任务的冻结输入不能改变" } }
            finally { saved.fill(0) }
            return@withContext
        }
        val count = (bytes.size + 1024 * 1024 - 1) / (1024 * 1024)
        repeat(count) { index ->
            val part = bytes.copyOfRange(index * 1024 * 1024, minOf(bytes.size, (index + 1) * 1024 * 1024))
            try { writeEnvelope(fileForScope("$scope:$index"), envelopeCipher.encrypt("$scope:$index", part)) }
            finally { part.fill(0) }
        }
        writeEnvelope(fileForScope(scope), envelopeCipher.encrypt(scope, count.toString().toByteArray()))
    }

    internal suspend fun loadCloudAgentInput(accountId: String, runId: String): ByteArray? = withContext(Dispatchers.IO) {
        requireCloudAgentIdentity(accountId, runId)
        val scope = "cloud-agent:$accountId:$runId"
        if (!fileForScope(scope).isFile) return@withContext null
        val manifest = envelopeCipher.decrypt(scope, readEnvelope(fileForScope(scope)))
        val count = try { manifest.toString(Charsets.UTF_8).toInt().also { require(it in 1..24) } } finally { manifest.fill(0) }
        ByteArrayOutputStream().use { output ->
            repeat(count) { index ->
                val part = envelopeCipher.decrypt("$scope:$index", readEnvelope(fileForScope("$scope:$index")))
                try { output.write(part) } finally { part.fill(0) }
            }
            output.toByteArray()
        }
    }

    internal suspend fun deleteCloudAgentInput(accountId: String, runId: String): Boolean = withContext(Dispatchers.IO) {
        requireCloudAgentIdentity(accountId, runId)
        val scope = "cloud-agent:$accountId:$runId"
        // 固定最多 24 块，也覆盖进程在写清单前退出留下的密文碎片。
        var complete = true
        fun remove(scope: String) {
            val file = fileForScope(scope)
            cryptoShred(file)
            if (file.exists()) complete = false
        }
        repeat(24) { remove("$scope:$it") }
        remove(scope)
        complete
    }

    private fun requireCloudAgentIdentity(accountId: String, runId: String) {
        listOf(accountId, runId).forEach { require(java.util.UUID.fromString(it).toString() == it) }
    }

    private suspend fun saveCredential(scope: String, credential: ComputerCredential) = withContext(Dispatchers.IO) {
        val plaintext = ComputerCredentialCodec.encode(credential)
        try {
            writeEnvelope(fileForScope(scope), envelopeCipher.encrypt(scope, plaintext))
            recordMutation(scope)
        } finally {
            plaintext.fill(0)
            credential.clear()
        }
    }

    /** 只记录修改时刻；恢复远端凭据时关闭此记录，避免把下载当成新的本地编辑。 */
    private fun recordMutation(scope: String) {
        // PKCE 草稿和失效指纹只属于本机。清理这些标记不能再唤醒一次同步，正式授权和撤销仍登记。
        if (!recordSyncChanges || scope.startsWith("oauth-verifier:") ||
            scope.startsWith("agent-authorization:mcp:pending:") ||
            scope.startsWith("agent-authorization:mcp:rejected-token:")) return
        val mutations = context.getSharedPreferences("sync_credential_mutations", Context.MODE_PRIVATE)
        check(mutations.edit().putLong(scope, maxOf(System.currentTimeMillis(), mutations.getLong(scope, 0) + 1)).commit())
        com.android.everytalk.service.SyncScheduler.request(context)
    }

    private suspend fun loadOptionalCredential(scope: String): ComputerCredential? = withContext(Dispatchers.IO) {
        val file = fileForScope(scope)
        if (!file.isFile) return@withContext null
        val plaintext = envelopeCipher.decrypt(scope, readEnvelope(file))
        try {
            ComputerCredentialCodec.decode(plaintext)
        } finally {
            plaintext.fill(0)
        }
    }

    private fun requireAgentAuthorizationReference(reference: String) {
        require(reference.isNotBlank() && reference.length <= 160 &&
            reference.all { it.isLetterOrDigit() || it in setOf('-', '_', '.', ':') }) {
            "Agent authorization reference 无效"
        }
    }

    private fun getOrCreateMasterKey(): SecretKey {
        try {
            val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (keyStore.getKey(COMPUTER_KEYSTORE_ALIAS, null) as? SecretKey)?.let { existing ->
                // 系统可能永久作废 Keystore 密钥（锁屏/生物识别变更、清除数据后残留别名）。
                // 作废的密钥再也无法加解密，旧密文本就不可恢复；不重建会让登录和服务器凭据保存全部失败。
                try {
                    Cipher.getInstance("AES/GCM/NoPadding").init(Cipher.ENCRYPT_MODE, existing)
                    return existing
                } catch (_: android.security.keystore.KeyPermanentlyInvalidatedException) {
                    keyStore.deleteEntry(COMPUTER_KEYSTORE_ALIAS)
                }
            }
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            generator.init(
                KeyGenParameterSpec.Builder(
                    COMPUTER_KEYSTORE_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .setRandomizedEncryptionRequired(true)
                    .build(),
            )
            return generator.generateKey()
        } catch (error: Exception) {
            throw ComputerException(
                code = ComputerErrorCodes.KEYSTORE_UNAVAILABLE,
                message = "Android Keystore 当前不可用",
                cause = error,
            )
        }
    }

    private fun fileForScope(scope: String): File {
        val name = MessageDigest.getInstance("SHA-256")
            .digest(scope.toByteArray(Charsets.UTF_8))
            .toHexString()
        return File(rootDirectory, "$name.bin")
    }

    private fun writeEnvelope(file: File, envelope: ComputerEncryptedEnvelope) {
        file.parentFile?.mkdirs()
        val atomicFile = AtomicFile(file)
        val encoded = ComputerEnvelopeCodec.encode(envelope)
        val output = atomicFile.startWrite()
        try {
            output.write(encoded)
            output.fd.sync()
            atomicFile.finishWrite(output)
        } catch (error: Exception) {
            atomicFile.failWrite(output)
            throw error
        } finally {
            encoded.fill(0)
        }
    }

    private fun readEnvelope(file: File): ComputerEncryptedEnvelope {
        val bytes = AtomicFile(file).readFully()
        return try {
            ComputerEnvelopeCodec.decode(bytes)
        } finally {
            bytes.fill(0)
        }
    }

    /**
     * Flash 存储无法保证物理覆写。这里先用随机 wrapped key 替换信封，再删除文件，
     * 使遗留 ciphertext 无法通过原 Keystore Key 恢复。
     */
    private fun cryptoShred(file: File) {
        if (!file.isFile) return
        runCatching {
            val existing = readEnvelope(file)
            writeEnvelope(
                file,
                existing.copy(wrappedKey = ByteArray(existing.wrappedKey.size).also(SecureRandom()::nextBytes)),
            )
        }
        file.delete()
    }
}
