package com.android.everytalk.data.sync

import android.content.Context
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.json.*

/**
 * 管理账号自动恢复的 DEK 和本机 Keystore 缓存。
 * 服务器鉴权后能恢复并解密同步内容；本机缓存用设备密钥再次包裹。
 * create/unlock 保留对旧密码版数据和合同向量的兼容，当前产品不要求输入同步密码。
 */
internal class SyncSecretManager(private val context: Context) {
    private val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private val json = Json { encodeDefaults = true; explicitNulls = false }

    fun hasCachedDek(userId: String, keyVersion: Long, secretsEpoch: Long): Boolean =
        readCachedDek(userId, keyVersion, secretsEpoch) != null

    /** 新设备通过已鉴权服务器取得账号 DEK，落盘前仍由本机 Keystore 再次包裹。 */
    fun acceptAccountKey(userId: String, value: AccountSyncKey) {
        require(value.version == value.secretsEpoch + 1)
        val bytes = SyncCrypto.decodeCanonicalBase64(value.dek)
        try { require(bytes.size == 32); cacheDek(userId, bytes, value.version, value.secretsEpoch) }
        finally { bytes.fill(0) }
    }

    fun cachedKeyVersion(userId: String, epoch: Long): Long? = preferences.getString(KEY_METADATA, null)
        ?.split('|')?.takeIf { it.size == 3 && it[0] == userId && it[2].toLongOrNull() == epoch }
        ?.get(1)?.toLongOrNull()

    fun create(
        userId: String,
        password: CharArray,
        secretsEpoch: Long,
        params: SyncKdfParams = SyncCrypto.defaultKdfParams,
        rememberOnDevice: Boolean = true,
    ): SyncCryptoKeysValue {
        require(userId.isNotBlank())
        require(password.isNotEmpty()) { "同步密码不能为空" }
        require(secretsEpoch >= 0)
        val salt = SyncCrypto.randomBytes(16)
        val version = secretsEpoch + 1
        val kek = try {
            SyncCrypto.deriveKek(password, salt, params)
        } finally {
            password.fill('\u0000')
        }
        val dek = SyncCrypto.randomBytes(32)
        val wrapped = SyncCrypto.wrapDek(kek, dek, version, SyncCrypto.randomBytes(12))
        kek.fill(0)
        if (rememberOnDevice) cacheDek(userId, dek, version, secretsEpoch)
        dek.fill(0)
        return SyncCryptoKeysValue(
            version = version,
            kdfParams = params,
            salt = java.util.Base64.getEncoder().encodeToString(salt),
            wrappedDek = wrapped,
        )
    }

    /** 用拉取到的 crypto_keys 解锁；错误密码和损坏密文只返回异常给 UI 处理。 */
    fun unlock(
        userId: String,
        password: CharArray,
        value: SyncCryptoKeysValue,
        secretsEpoch: Long,
        rememberOnDevice: Boolean = true,
    ) {
        require(value.version == secretsEpoch + 1)
        val salt = SyncCrypto.decodeCanonicalBase64(value.salt)
        val kek = try {
            SyncCrypto.deriveKek(password, salt, value.kdfParams)
        } finally {
            password.fill('\u0000')
        }
        val dek = try {
            SyncCrypto.unwrapDek(kek, value.wrappedDek)
        } finally {
            kek.fill(0)
        }
        try {
            if (rememberOnDevice) cacheDek(userId, dek, value.version, secretsEpoch)
        } finally {
            dek.fill(0)
        }
    }

    fun readCachedDek(userId: String, keyVersion: Long, secretsEpoch: Long): ByteArray? {
        val metadata = preferences.getString(KEY_METADATA, null)?.split('|') ?: return null
        if (metadata.size != 3 || metadata[0] != userId || metadata[1].toLongOrNull() != keyVersion ||
            metadata[2].toLongOrNull() != secretsEpoch) return null
        val storedNonce = preferences.getString(KEY_NONCE, null) ?: return null
        val storedCiphertext = preferences.getString(KEY_CIPHERTEXT, null) ?: return null
        val identity = "${metadata.joinToString("|")}|$storedNonce|$storedCiphertext"
        // 调用方用完会把返回的数组清零，所以每次都给副本；进程内共用密文标识匹配的缓存，避免重复进 Keystore。
        cachedDekFor(identity)?.let { return it }
        return runCatching {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, deviceKey(), GCMParameterSpec(128, decodeUrlBase64(storedNonce)))
                updateAAD(metadata.joinToString("|").toByteArray(Charsets.UTF_8))
            }.doFinal(decodeUrlBase64(storedCiphertext))
        }.getOrNull()?.also { require(it.size == 32); storeDekCache(identity, it) }
    }

    /** secrets_epoch 变化时必须丢掉旧 DEK，避免旧密文再次入队。 */
    fun clearCachedDek() {
        preferences.edit().remove(KEY_METADATA).remove(KEY_NONCE).remove(KEY_CIPHERTEXT).apply()
        clearProcessDekCache()
    }

    /** 用于构造 user_settings.value 中的密文字段。调用者负责及时清零返回的 DEK。 */
    fun encryptField(
        userId: String,
        kind: String,
        key: String,
        jsonPointer: String,
        keyVersion: Long,
        secretsEpoch: Long,
        value: kotlinx.serialization.json.JsonElement,
    ): kotlinx.serialization.json.JsonObject? = readCachedDek(userId, keyVersion, secretsEpoch)?.useBytes { dek ->
        SyncCrypto.encryptJson(dek, value, SyncCrypto.aad(userId, kind, key, jsonPointer, keyVersion, secretsEpoch), keyVersion)
    }

    /** 解密已拉取的单字段；密码错误、旧代次或损坏密文都返回 null 给上层显示提示。 */
    fun decryptField(
        userId: String,
        kind: String,
        key: String,
        jsonPointer: String,
        secretsEpoch: Long,
        value: kotlinx.serialization.json.JsonElement,
    ): kotlinx.serialization.json.JsonElement? = runCatching {
        val envelope = syncJson.decodeFromJsonElement(SyncEncryptedEnvelope.serializer(), value)
        readCachedDek(userId, envelope.keyVersion, secretsEpoch)?.useBytes { dek ->
            SyncCrypto.decryptJson(dek, envelope, SyncCrypto.aad(userId, kind, key, jsonPointer, envelope.keyVersion, secretsEpoch))
        }
    }.getOrNull()

    private fun cacheDek(userId: String, dek: ByteArray, keyVersion: Long, secretsEpoch: Long) {
        val metadata = "$userId|$keyVersion|$secretsEpoch"
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            // Keystore 随机加密要求由系统生成 IV，不能给初始化传外部 IV。
            init(Cipher.ENCRYPT_MODE, deviceKey())
            updateAAD(metadata.toByteArray(Charsets.UTF_8))
        }
        val ciphertext = cipher.doFinal(dek)
        val nonce = cipher.iv
        preferences.edit()
            .putString(KEY_METADATA, metadata)
            .putString(KEY_NONCE, encodeUrlBase64(nonce))
            .putString(KEY_CIPHERTEXT, encodeUrlBase64(ciphertext))
            .apply()
    }

    private fun deviceKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEYSTORE_ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance("AES", "AndroidKeyStore").apply {
            init(android.security.keystore.KeyGenParameterSpec.Builder(
                KEYSTORE_ALIAS,
                android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or android.security.keystore.KeyProperties.PURPOSE_DECRYPT,
            ).setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
                .setUserAuthenticationRequired(false)
                .build())
        }.generateKey()
    }

    private fun decodeUrlBase64(value: String): ByteArray = Base64.decode(value, Base64.NO_WRAP)
    private fun encodeUrlBase64(value: ByteArray): String = Base64.encodeToString(value, Base64.NO_WRAP)

    private inline fun <T> ByteArray.useBytes(block: (ByteArray) -> T): T = try { block(this) } finally { fill(0) }

    private companion object {
        const val PREFERENCES = "everytalk_sync_secrets"
        const val KEYSTORE_ALIAS = "everytalk_sync_dek_cache"
        const val KEY_METADATA = "metadata"
        const val KEY_NONCE = "nonce"
        const val KEY_CIPHERTEXT = "ciphertext"
        // 进程内按完整密文标识共享已解开的 DEK；换号、换代或清除时立即清零失效。
        private val dekLock = Any()
        private var unwrappedDek: Pair<String, ByteArray>? = null

        private fun cachedDekFor(identity: String): ByteArray? = synchronized(dekLock) {
            unwrappedDek?.takeIf { it.first == identity }?.second?.copyOf()
        }

        private fun storeDekCache(identity: String, dek: ByteArray) = synchronized(dekLock) {
            unwrappedDek?.second?.fill(0)
            unwrappedDek = identity to dek.copyOf()
        }

        private fun clearProcessDekCache() = synchronized(dekLock) {
            unwrappedDek?.second?.fill(0)
            unwrappedDek = null
        }
    }
}

/** 配置树的原始路径同时用于两端 AAD；绝不移动数组中的旧密文。 */
internal fun syncDecodeSettings(
    value: kotlinx.serialization.json.JsonElement,
    kind: String,
    key: String,
    secrets: SyncSecretManager?,
    user: String?,
    epoch: Long,
    pointer: String = "",
): kotlinx.serialization.json.JsonElement? {
    return when (value) {
    is kotlinx.serialization.json.JsonObject -> {
        if (syncLooksEncrypted(value)) {
            if (secrets != null && user != null) secrets.decryptField(user, kind, key, pointer, epoch, value) else null
        } else {
            val decoded = linkedMapOf<String, kotlinx.serialization.json.JsonElement>()
            for ((name, child) in value) {
                decoded[name] = syncDecodeSettings(child, kind, key, secrets, user, epoch, "$pointer/${syncPointerPart(name)}") ?: return null
            }
            kotlinx.serialization.json.JsonObject(decoded)
        }
    }
    is kotlinx.serialization.json.JsonArray -> {
        val decoded = mutableListOf<kotlinx.serialization.json.JsonElement>()
        for ((index, child) in value.withIndex()) {
            decoded += syncDecodeSettings(child, kind, key, secrets, user, epoch, "$pointer/$index") ?: return null
        }
        kotlinx.serialization.json.JsonArray(decoded)
    }
    else -> value
    }
}

/** 仅验证所有已有密文信封可正常解密，不复制整棵 JSON 树，避免大批量配置投影产生多余对象。 */
internal fun syncCanDecodeSettings(
    value: kotlinx.serialization.json.JsonElement,
    kind: String,
    key: String,
    secrets: SyncSecretManager?,
    user: String?,
    epoch: Long,
    pointer: String = "",
): Boolean = when (value) {
    is kotlinx.serialization.json.JsonObject -> {
        if (syncLooksEncrypted(value)) {
            secrets != null && user != null && secrets.decryptField(user, kind, key, pointer, epoch, value) != null
        } else {
            value.all { (name, child) ->
                syncCanDecodeSettings(child, kind, key, secrets, user, epoch, "$pointer/${syncPointerPart(name)}")
            }
        }
    }
    is kotlinx.serialization.json.JsonArray -> value.withIndex().all { (index, child) ->
        syncCanDecodeSettings(child, kind, key, secrets, user, epoch, "$pointer/$index")
    }
    else -> true
}

internal fun syncPointerPart(name: String) = name.replace("~", "~0").replace("/", "~1")

/** 兼容旧版漏写标记的信封，但普通 JSON 对象不能冒充损坏凭据。 */
internal fun syncLooksEncrypted(value: kotlinx.serialization.json.JsonElement): Boolean =
    value is kotlinx.serialization.json.JsonObject && ("\$enc" in value || ("nonce" in value && "ct" in value && "keyVersion" in value))

internal class SyncSettingProtectionException(val code: String) : IllegalStateException(code)

/** 上传出口统一保护任意字段；同值复用原信封，避免每轮随机 nonce 制造修改。 */
internal fun syncProtectSettings(
    value: kotlinx.serialization.json.JsonElement,
    previous: kotlinx.serialization.json.JsonElement?,
    kind: String,
    key: String,
    secrets: SyncSecretManager?,
    user: String?,
    epoch: Long,
    pointer: String = "",
    force: Boolean = false,
): kotlinx.serialization.json.JsonElement {
    if (pointer.isEmpty()) {
        // 敏感容器可能整体加密，先认证所有已有信封，不能把坏信封包在里面伪装有效。
        if (!syncCanDecodeSettings(value, kind, key, secrets, user, epoch)) throw SyncSettingProtectionException(
            if (user == null || secrets?.hasCachedDek(user, epoch + 1, epoch) != true) "ACCOUNT_KEY_UNAVAILABLE" else "CREDENTIAL_DECRYPTION_FAILED")
    }
    fun decrypt(element: kotlinx.serialization.json.JsonElement) =
        if (user != null && secrets != null) secrets.decryptField(user, kind, key, pointer, epoch, element) else null
    val wasEncrypted = syncLooksEncrypted(value)
    val plain = if (wasEncrypted) {
        val decoded = decrypt(value) ?: throw SyncSettingProtectionException(
            if (user == null || secrets?.hasCachedDek(user, epoch + 1, epoch) != true) "ACCOUNT_KEY_UNAVAILABLE" else "CREDENTIAL_DECRYPTION_FAILED")
        if (SyncContractSanitizer.isValidEnvelope(value)) return value
        decoded
    } else value
    val sensitiveEndpoint = (plain as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content?.let { raw ->
        // 摘要、提示词往往不是合法 URI，不让普通文本走异常路径。其他敏感值仍由下方合同扫描处理。
        if (!raw.startsWith("https:", ignoreCase = true) && !raw.startsWith("http:", ignoreCase = true)) return@let false
        val uri = runCatching { java.net.URI(raw) }.getOrNull()
        !uri?.host.isNullOrBlank() && syncSafeEndpoint(raw) == null
    } == true
    if (force || wasEncrypted || sensitiveEndpoint || SyncContractSanitizer.containsSecret(plain)) {
        if (previous != null && syncLooksEncrypted(previous)) {
            val oldPlain = decrypt(previous) ?: throw SyncSettingProtectionException("CREDENTIAL_DECRYPTION_FAILED")
            if (SyncContractSanitizer.isValidEnvelope(previous) && syncSettingValuesEqual(oldPlain, plain)) return previous
        }
        return if (secrets != null && user != null) {
            try {
                secrets.encryptField(user, kind, key, pointer, epoch + 1, epoch, plain)
                    ?: throw SyncSettingProtectionException("ACCOUNT_KEY_UNAVAILABLE")
            } catch (error: IllegalArgumentException) {
                throw SyncSettingProtectionException("SETTING_PAYLOAD_TOO_LARGE")
            }
        } else throw SyncSettingProtectionException("ACCOUNT_KEY_UNAVAILABLE")
    }
    // 旧版可能加密整个对象；内容相同保持信封，避免升级后无故变成明文或反复推送。
    if (previous != null && syncLooksEncrypted(previous)) {
        val decoded = decrypt(previous) ?: throw SyncSettingProtectionException("CREDENTIAL_DECRYPTION_FAILED")
        if (SyncContractSanitizer.isValidEnvelope(previous) && syncSettingValuesEqual(decoded, plain)) return previous
    }
    return when (plain) {
        is kotlinx.serialization.json.JsonObject -> kotlinx.serialization.json.JsonObject(plain.mapValues { (name, child) ->
            syncProtectSettings(child, (previous as? kotlinx.serialization.json.JsonObject)?.get(name), kind, key,
                secrets, user, epoch, "$pointer/${syncPointerPart(name)}", SyncContractSanitizer.isForbiddenFieldName(name) ||
                    (name == "value" && ((plain["name"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.let(SyncContractSanitizer::isForbiddenFieldName) == true ||
                        ((child as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content?.let { raw ->
                            runCatching { syncJson.parseToJsonElement(raw) }.getOrNull()?.let { runCatching { SyncContractSanitizer.validate(it) }.isFailure }
                        } == true))))
        })
        is kotlinx.serialization.json.JsonArray -> kotlinx.serialization.json.JsonArray(plain.mapIndexed { index, child ->
            syncProtectSettings(child, (previous as? kotlinx.serialization.json.JsonArray)?.getOrNull(index), kind, key,
                secrets, user, epoch, "$pointer/$index")
        })
        else -> plain
    }
}
