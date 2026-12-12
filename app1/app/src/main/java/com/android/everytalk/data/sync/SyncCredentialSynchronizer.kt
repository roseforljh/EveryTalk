package com.android.everytalk.data.sync

import android.content.Context
import androidx.room.withTransaction
import com.android.everytalk.data.computer.*
import com.android.everytalk.data.database.AppDatabase
import com.android.everytalk.data.database.entities.*
import com.android.everytalk.data.mcp.EncryptedMcpOAuthSecrets
import com.android.everytalk.data.mcp.McpOAuthProvider
import com.android.everytalk.data.mcp.McpMailProvider
import com.android.everytalk.data.skill.SkillSecretMetadata
import com.android.everytalk.data.skill.SkillSecretStore
import kotlinx.serialization.json.*
import kotlinx.coroutines.CancellationException

/**
 * 只有 Worker 通过账号绑定检查后才能调用。原设备解密本机 Keystore 内容，使用账号 DEK
 * 重新加密；另一设备解密后存入自己的 Keystore，绝不复制原设备的加密文件。
 */
internal class SyncCredentialSynchronizer(
    context: Context, private val db: AppDatabase, private val api: SyncApi,
    private val secrets: SyncSecretManager, private val user: String,
    private val credentials: ComputerCredentialStore = ComputerCredentialStore(context, recordSyncChanges = false),
    private val oauth: EncryptedMcpOAuthSecrets = EncryptedMcpOAuthSecrets(context, recordSyncChanges = false),
    private val variables: SkillSecretStore = SkillSecretStore(context, recordSyncChanges = false),
) {
    private val context = context.applicationContext
    private val settings = db.settingsDao()
    private val store = RoomSyncStore(db, secrets, user)
    private val mutations = context.getSharedPreferences("sync_credential_mutations", Context.MODE_PRIVATE)
    // 每个 Worker 独立持有。只记读成功的同步行和修改序号，不保存解密结果。
    private val checked = mutableSetOf<UserSettingEntity>()
    private val checkedComputers = mutableMapOf<String, Pair<ComputerEntity, UserSettingEntity>>()
    private var checkedEpoch = -1L
    private var checkedMutations: Map<String, *> = emptyMap<String, Long>()
    private var capturedMutations: Map<String, *> = emptyMap<String, Long>()
    private var storageFailures: MutableSet<String>? = null

    // 比较实际修改序号，不用墙上时钟：同毫秒保存或系统调时也不能被恢复流程覆盖。
    private fun editedSinceCapture(scope: String) = mutations.getLong(scope, 0) != (capturedMutations[scope] ?: 0L)

    /** 只存密钥的 SHA-256 用来比较是否为服务器确认过的同一把，不保存密钥本身。 */
    private fun keyFingerprint(key: ByteArray): String = java.security.MessageDigest.getInstance("SHA-256").digest(key).toHexString()
    private val KEY_RECONFIRM_MILLIS = java.util.concurrent.TimeUnit.HOURS.toMillis(6)

    /** 应用远端记录前封存游客期间的凭据修改，避免被云端覆盖；没有旧密钥时等待账号恢复。 */
    suspend fun captureLocal(settingsPrepared: Boolean = false) {
        val epoch = SyncStateStore(db).readSecretsEpoch()
        if (epoch >= 0 && secrets.hasCachedDek(user, epoch + 1, epoch)) {
            // 仅在 prepareForSync 刚完成时复用配置。网络返回后仍重新投影，防止覆盖用户刚修改的值。
            if (!settingsPrepared) SyncSettingsProjector(db, secrets, user, epoch, background = true).refresh()
            capturePrivateFields(epoch)
        }
    }

    suspend fun recover() {
        val epoch = SyncStateStore(db).readSecretsEpoch().coerceAtLeast(0)
        val cached = secrets.readCachedDek(user, epoch + 1, epoch)
        val dekFingerprint: String
        var dekChanged = false
        try {
            val confirmedKey = "sync_account_key_confirmed:$user"
            val confirmed = settings.getValue(confirmedKey)?.split(':')
            val now = System.currentTimeMillis()
            val cachedFingerprint = cached?.let(::keyFingerprint)
            // 同一账号、同一代次的服务端密钥不可变；本轮拉取已核对代次，变化时会清掉缓存。
            // 只有服务器亲自确认过这把缓存密钥才跳过请求，且 6 小时重新确认一次；
            // 本机自建的旧密码密钥仍必须上送，否则云端任务读不到凭据。
            val skip = cachedFingerprint != null && confirmed?.size == 3 && confirmed[0] == epoch.toString() &&
                confirmed[1] == cachedFingerprint && (now - (confirmed[2].toLongOrNull() ?: 0)) in 0 until KEY_RECONFIRM_MILLIS
            dekFingerprint = if (!skip) {
                val existing = cached?.let { java.util.Base64.getEncoder().encodeToString(it) }
                val recovered = api.recoverAccountKey(epoch, existing)
                require(recovered.secretsEpoch == epoch)
                secrets.acceptAccountKey(user, recovered)
                val accepted = SyncCrypto.decodeCanonicalBase64(recovered.dek)
                try {
                    val acceptedFingerprint = keyFingerprint(accepted)
                    dekChanged = acceptedFingerprint != cachedFingerprint
                    settings.insertSetting(SystemSettingEntity(confirmedKey, "$epoch:$acceptedFingerprint:$now"))
                    acceptedFingerprint
                } finally { accepted.fill(0) }
            } else {
                cachedFingerprint
            }
        } finally { cached?.fill(0) }
        // 先用账号钥封存待救的本机数据，再恢复远端业务投影，不能反过来覆盖它。
        SyncSettingsProjector(db, secrets, user, epoch, background = true).refresh(onlyRejected = true)
        validateEncryptedFields(epoch, dekFingerprint, dekChanged)
        // 封存之后用户仍可能改凭据（凭据写入不经同步锁）；此后发生的本机修改不能被云端旧版本覆盖。
        capturedMutations = mutations.all
        capturePrivateFields(epoch)
        // 已拉到的 API/语音/搜索 Key 和 headers 此刻自动恢复；空轮且密钥与配置戳未变时跳过全表重放。
        val restoreStampKey = "sync_unlocked_restore_stamp:$user"
        val restoreStamp = "$epoch:$dekFingerprint:${settings.unlockedRestoreStamp()}"
        val settingsRestored = if (!dekChanged && settings.getValue(restoreStampKey) == restoreStamp) {
            false
        } else {
            val changed = store.restoreUnlockedSettings()
            val afterStamp = "$epoch:$dekFingerprint:${settings.unlockedRestoreStamp()}"
            settings.insertSetting(SystemSettingEntity(restoreStampKey, afterStamp))
            changed
        }
        // 授权必须先落盘再通知连接层。空轮不再让所有会话、历史与 MCP 重读一遍。
        val privateRestored = restorePrivateFields(epoch)
        if (privateRestored) {
            // 恢复写入不会登记为用户修改，下一次封存仍需检查落盘结果。
            checked.clear()
            checkedComputers.clear()
            SyncLocalChanges.notifyChanged()
        }
        if (privateRestored || settingsRestored || mutations.all != checkedMutations) {
            capturePrivateFields(epoch)
        }
    }

    /** 损坏密文逐项提示，绝不记录值；保留本机 Key，并让其他项目继续恢复。 */
    private suspend fun validateEncryptedFields(epoch: Long, dekFingerprint: String?, dekChanged: Boolean) {
        // 先取上轮解密失败的少量标记，正常记录无需再逐条查询。删除前复查，以免清掉新的失败原因。
        val previousFailures = settings.getByPrefix("sync_rejected:user_settings:")
            .filter { it.value == "CREDENTIAL_DECRYPTION_FAILED" }.mapTo(hashSetOf()) { it.key }
        val stampKey = "sync_settings_validated_stamp:$user"
        val stamp = dekFingerprint?.let { "$epoch:$it:${settings.userSettingsStamp()}" }
        if (!dekChanged && previousFailures.isEmpty() && stamp != null && settings.getValue(stampKey) == stamp) return
        var allValid = true
        for (row in settings.getSyncableUserSettings().filterNot { it.kind == "crypto_keys" }) {
            val marker = "sync_rejected:user_settings:${row.uuid}"
            // 不含密文信封的配置无需解析整份 JSON；仅在存在历史失败标记时清理。
            if ("\"\$enc\"" !in row.value) {
                if (marker in previousFailures && settings.getValue(marker) == "CREDENTIAL_DECRYPTION_FAILED") settings.deleteSetting(marker)
                continue
            }
            fun valid(value: JsonElement, pointer: String): Boolean = when (value) {
                is JsonObject -> if ("\$enc" in value) secrets.decryptField(user, row.kind, row.key, pointer, epoch, value) != null
                    else value.all { (name, child) -> valid(child, "$pointer/${name.replace("~", "~0").replace("/", "~1")}") }
                is JsonArray -> value.withIndex().all { (index, child) -> valid(child, "$pointer/$index") }
                else -> true
            }
            if (!valid(syncJson.parseToJsonElement(row.value), "")) {
                allValid = false
                settings.insertSetting(SystemSettingEntity(marker, "CREDENTIAL_DECRYPTION_FAILED"))
            } else if (marker in previousFailures && settings.getValue(marker) == "CREDENTIAL_DECRYPTION_FAILED") {
                settings.deleteSetting(marker)
            }
        }
        if (allValid && stamp != null && "$epoch:$dekFingerprint:${settings.userSettingsStamp()}" == stamp) {
            settings.insertSetting(SystemSettingEntity(stampKey, stamp))
        }
    }

    private suspend fun capturePrivateFields(epoch: Long) {
        // 拉取前、解锁前后都要封存。仅同一轮内、同一代次、未发生本机修改且同步行完全相同时，
        // 才复用已经成功的读取；失败、删除和待上传记录仍按原流程复查。
        val versions = mutations.all
        if (checkedEpoch != epoch || versions != checkedMutations) {
            checked.clear()
            checkedComputers.clear()
        }
        checkedEpoch = epoch
        checkedMutations = versions
        loadStorageFailures()
        val rows = settings.getUserSettingsByKinds(listOf("computers", "mcp_servers"))
        val computers = rows.filter { it.kind == "computers" && !it.deleted && it.syncStatus == SyncStatus.SYNCED }
            .associateBy { it.key }
        for (computer in db.computerDao().getAllSnapshot()) {
            val key = computer.id
            val row = computers[key]
            if (row != null && checkedComputers[key] == (computer to row)) continue
            isolate("computers", key) {
            val cloudflare = db.computerDao().getCloudflareConfig(key)
            if (cloudflare != null) {
                val auth = db.computerDao().getCloudflareAuthorization(cloudflare.authorizationId)
                val token = auth?.takeUnless { it.revoked }?.let { credentials.loadAgentAuthorization(it.credentialReference) }
                if (auth != null && token != null) try {
                    saveSecret("computers", key, "providerCredential", buildJsonObject {
                        put("config", syncJson.encodeToJsonElement(CloudflareComputerConfigEntity.serializer(), cloudflare))
                        put("authorization", syncJson.encodeToJsonElement(CloudflareAuthorizationEntity.serializer(), auth))
                        put("material", token.concatToString())
                    }, epoch, mutations.getLong("agent-authorization:${auth.credentialReference}", 0))
                } finally { token.fill('\u0000') }
                else if (auth?.revoked == true) saveSecret("computers", key, "providerCredential", JsonNull, epoch, computer.updatedAt)
                else if (auth != null) clearRemoved("computers", key, "providerCredential", "agent-authorization:${auth.credentialReference}", epoch)
                return@isolate
            }
            if (computer.hostKeyBlobBase64 != null) saveSecret("computers", key, "sshTrust", buildJsonObject {
                computer.hostKeyAlgorithm?.let { put("algorithm", it) }; put("blob", computer.hostKeyBlobBase64)
                computer.hostKeyFingerprint?.let { put("fingerprint", it) }
            }, epoch, computer.updatedAt)
            // 主机指纹来自业务表，必须先单独处理；下面三个凭据才由修改序号追踪。
            if (row != null && row in checked && computer.updatedAt <= row.updatedAt) return@isolate
            // 读取失败不能当作用户清空，否则会把仍然有效的云端凭据覆盖成删除。
            val current = try { credentials.loadComputerCredential(key) }
                catch (error: ComputerException) { if (error.code == ComputerErrorCodes.CREDENTIAL_MISSING) null else throw error }
            if (current != null) try {
                val encoded = ComputerCredentialCodec.encode(current)
                try { saveSecret("computers", key, "sshCredential", JsonPrimitive(java.util.Base64.getEncoder().encodeToString(encoded)), epoch, mutations.getLong("credential:$key", 0)) }
                finally { encoded.fill(0) }
            } finally { current.clear() }
            else clearRemoved("computers", key, "sshCredential", "credential:$key", epoch)
            val original = credentials.loadOriginalComputerCredential(key)
            if (original != null) try {
                val encoded = ComputerCredentialCodec.encode(original)
                try { saveSecret("computers", key, "originalCredential", JsonPrimitive(java.util.Base64.getEncoder().encodeToString(encoded)), epoch, mutations.getLong("original-credential:$key", 0)) }
                finally { encoded.fill(0) }
            } finally { original.clear() }
            else clearRemoved("computers", key, "originalCredential", "original-credential:$key", epoch)
            val sudo = credentials.loadComputerSudoPassword(key)
            sudo?.let { chars ->
                try { saveSecret("computers", key, "sudoPassword", JsonPrimitive(chars.concatToString()), epoch, mutations.getLong("sudo-password:$key", 0)) }
                finally { chars.fill('\u0000') }
            }
            if (sudo == null) clearRemoved("computers", key, "sudoPassword", "sudo-password:$key", epoch)
            if (row != null) {
                checked.add(row)
                checkedComputers[key] = computer to row
            }
            }
        }
        // 每轮只读取一次 MCP 配置。优先直读明文 localId，避免只为取索引而解密全部 headers 与 OAuth 授权。
        val servers = mutableMapOf<String, UserSettingEntity>()
        for (row in rows) {
            if (row.kind != "mcp_servers" || row.deleted) continue
            val parsed = runCatching { syncJson.parseToJsonElement(row.value) as? JsonObject }.getOrNull()
            val id = (parsed?.get("localId") as? JsonPrimitive)?.takeIf { it.isString }?.content
                ?: (store.decodedSetting(row)?.get("localId") as? JsonPrimitive)?.contentOrNull
                ?: continue
            servers.putIfAbsent(id, row)
        }
        suspend fun captureMcp(id: String, key: String, field: String) {
            val row = servers[id] ?: return
            if (row in checked) return
            isolate(row.kind, row.key) {
                val scope = "agent-authorization:mcp:$key"
                val version = mutations.getLong(scope, 0)
                val token = oauth.read(key)
                // 读文件期间发生了登录或撤销，不能用新版本号标记旧内容。
                if (mutations.getLong(scope, 0) != version) return@isolate
                if (token != null || version > 0) saveSecret(row.kind, row.key, field, JsonPrimitive(token), epoch, version)
                if (row.syncStatus == SyncStatus.SYNCED && version <= row.updatedAt &&
                    field in syncJson.parseToJsonElement(row.value).jsonObject) checked.add(row)
            }
        }
        for (provider in McpOAuthProvider.entries) captureMcp(provider.serverId, "token:${provider.key}", "oauthCredential")
        for (provider in McpMailProvider.entries) captureMcp(provider.serverId, "mail:${provider.key}", "mailCredential")
        for (skill in db.skillDao().getAll()) for (entry in variables.list(skill.skillId)) {
            val key = variableKey(skill.skillId, entry.name)
            isolate("skill_variables", key) {
            val chars = variables.load(skill.skillId, entry.name) ?: return@isolate
            try {
                saveSecret("skill_variables", key, "value", JsonPrimitive(chars.concatToString()), epoch, entry.updatedAt, entry)
            } finally { chars.fill('\u0000') }
            }
        }
        for (entry in variables.deleted()) {
            val key = variableKey(entry.skillId, entry.name)
            val old = settings.getUserSetting("skill_variables", key) ?: continue
            if (!old.deleted && entry.updatedAt >= old.updatedAt) settings.upsertUserSettings(listOf(old.copy(
                deleted = true, updatedAt = maxOf(entry.updatedAt, old.updatedAt + 1), syncStatus = SyncStatus.PENDING)))
        }
    }

    private suspend fun clearRemoved(kind: String, key: String, field: String, scope: String, epoch: Long) {
        val modified = mutations.getLong(scope, 0)
        if (modified > 0) saveSecret(kind, key, field, JsonNull, epoch, modified)
    }

    private suspend fun saveSecret(
        kind: String, key: String, name: String, plaintext: JsonElement, epoch: Long,
        modifiedAt: Long = 0, variable: SkillSecretMetadata? = null,
    ) = db.withTransaction {
        val old = settings.getUserSetting(kind, key)
        // 变量可能是首次保存，也可能在删除后被重新设置。仅较新的保存能越过墓碑，保留服务端 UUID，
        // 并在加密成功后才写整行，避免密钥暂不可用时先写出缺值的记录。
        val row = when {
            old != null && !old.deleted -> old
            variable == null || (old != null && modifiedAt <= old.updatedAt) -> return@withTransaction
            else -> {
                val identity = buildJsonObject { put("skillId", variable.skillId); put("name", variable.name) }.toString()
                old?.copy(value = identity, deleted = false) ?: UserSettingEntity(kind, key, identity, updatedAt = modifiedAt)
            }
        }
        val value = syncJson.parseToJsonElement(row.value).jsonObject
        val previous = value[name]
        if (row.syncStatus == SyncStatus.SYNCED && previous != null && modifiedAt <= row.updatedAt) return@withTransaction
        if (previous != null && SyncContractSanitizer.isValidEnvelope(previous) &&
            secrets.decryptField(user, kind, key, "/$name", epoch, previous) == plaintext) return@withTransaction
        val encrypted = secrets.encryptField(user, kind, key, "/$name", epoch + 1, epoch, plaintext) ?: return@withTransaction
        val next = syncProtectSettings(JsonObject(value + (name to encrypted)), value, kind, key, secrets, user, epoch).jsonObject
        SyncContractSanitizer.validate(next)
        val modified = maxOf(modifiedAt.takeIf { it > 0 } ?: row.updatedAt, row.updatedAt + 1)
        settings.upsertUserSettings(listOf(row.copy(value = next.toString(), updatedAt = modified,
            syncStatus = SyncStatus.PENDING)))
    }

    private suspend fun restorePrivateFields(epoch: Long): Boolean {
        loadStorageFailures()
        // 回执只存密文指纹，批量读取避免每个服务器和技能变量单独查库。
        val applied = settings.getByPrefix("sync_private_applied:").associate { it.key to it.value }
        var changed = false
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        for (row in settings.getUserSettingsByKinds(listOf("computers", "mcp_servers", "skill_variables"))) {
            if (row.syncStatus != SyncStatus.SYNCED) continue
            // 删除和重新创建同一个变量时，不能复用上次写入的旧指纹，也不能每轮重复删除。
            val fingerprint = if (row.deleted) "deleted:${row.updatedAt}" else digest.digest(row.value.toByteArray()).toHexString()
            val marker = "sync_private_applied:${row.uuid}"
            if (applied[marker] == fingerprint) continue
            val value = store.decodedSetting(row) ?: continue
            fun plain(name: String): String? = (value[name] as? JsonPrimitive)?.contentOrNull
            if (row.deleted) {
                if (row.kind == "skill_variables") {
                    val identity = runCatching {
                        if ('.' in row.key) row.key.split('.', limit = 2).map { String(java.util.Base64.getUrlDecoder().decode(it), Charsets.UTF_8) }
                        else String(java.util.Base64.getUrlDecoder().decode(row.key), Charsets.UTF_8).split('\u0000', limit = 2)
                    }.getOrNull()
                    val skill = value["skillId"]?.jsonPrimitive?.contentOrNull ?: identity?.getOrNull(0)
                    val name = value["name"]?.jsonPrimitive?.contentOrNull ?: identity?.getOrNull(1)
                    if (skill != null && name != null) isolate(row.kind, row.key) {
                        variables.delete(skill, name)
                        settings.insertSetting(SystemSettingEntity(marker, fingerprint))
                        changed = true
                    }
                }
                continue
            }
            isolate(row.kind, row.key) {
            when (row.kind) {
                "computers" -> {
                    value["providerCredential"]?.let { encrypted ->
                        val decoded = encrypted
                        if (decoded == JsonNull) {
                            db.computerDao().getCloudflareConfig(row.key)?.let { config ->
                                db.computerDao().getCloudflareAuthorization(config.authorizationId)?.let { auth ->
                                    credentials.deleteAgentAuthorization(auth.credentialReference)
                                    db.computerDao().revokeCloudflareAuthorization(auth.authorizationId)
                                    db.computerDao().getComputer(row.key)?.let { computer -> db.computerDao().upsertComputer(computer.copy(
                                        credentialState = ComputerCredentialState.MISSING.name, status = ComputerStatus.AUTHORIZATION_REQUIRED.name)) }
                                }
                            }
                        }
                        val bundle = decoded as? JsonObject
                        if (bundle != null) {
                            val config = syncJson.decodeFromJsonElement(CloudflareComputerConfigEntity.serializer(), bundle.getValue("config"))
                            val auth = syncJson.decodeFromJsonElement(CloudflareAuthorizationEntity.serializer(), bundle.getValue("authorization"))
                            require(config.computerId == row.key && config.authorizationId == auth.authorizationId)
                            val material = bundle.getValue("material").jsonPrimitive.content.toCharArray()
                            // 与 SSH 凭据相同：本机已是同一份授权时不重写，否则其他字段的同步或本机上传回显都会把可用服务器打回不可用。
                            val localConfig = db.computerDao().getCloudflareConfig(row.key)
                            val localAuth = localConfig?.let { db.computerDao().getCloudflareAuthorization(it.authorizationId) }
                            val localMaterial = localAuth?.let { credentials.loadAgentAuthorization(it.credentialReference) }
                            val unchanged = localConfig == config && localAuth == auth && localMaterial != null && localMaterial.contentEquals(material)
                            localMaterial?.fill('\u0000')
                            if (unchanged) material.fill('\u0000') else {
                                credentials.saveAgentAuthorization(auth.credentialReference, material)
                                db.withTransaction {
                                    db.computerDao().upsertCloudflareAuthorization(auth)
                                    db.computerDao().upsertCloudflareConfig(config)
                                    // Cloudflare 没有 SSH 探测，授权有效即可用；Token 失效时由调用路径转为 AUTHORIZATION_REQUIRED。
                                    db.computerDao().getComputer(row.key)?.let { computer -> db.computerDao().upsertComputer(computer.copy(
                                        providerConfigRef = config.computerId, credentialState = ComputerCredentialState.ORIGINAL_ENCRYPTED.name,
                                        status = if (auth.revoked) ComputerStatus.AUTHORIZATION_REQUIRED.name else ComputerStatus.READY.name, lastErrorCode = null)) }
                                }
                            }
                        }
                    }
                    for (field in listOf("sshCredential", "originalCredential")) {
                        if (editedSinceCapture(if (field == "sshCredential") "credential:${row.key}" else "original-credential:${row.key}")) continue
                        if (value[field] == JsonNull) {
                            if (field == "sshCredential") credentials.deleteComputerCredential(row.key) else credentials.deleteOriginalComputerCredential(row.key)
                            continue
                        }
                        val raw = plain(field) ?: continue
                        val bytes = SyncCrypto.decodeCanonicalBase64(raw)
                        // 云端凭据与本机一致时不重写，否则会把正常连接打回 DISCONNECTED 并再次触发上传。
                        val local = try {
                            if (field == "sshCredential") credentials.loadComputerCredential(row.key) else credentials.loadOriginalComputerCredential(row.key)
                        } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { null }
                        val localBytes = local?.let { try { ComputerCredentialCodec.encode(it) } finally { it.clear() } }
                        val unchanged = localBytes != null && java.security.MessageDigest.isEqual(bytes, localBytes)
                        localBytes?.fill(0)
                        if (unchanged) { bytes.fill(0); continue }
                        val credential = try { ComputerCredentialCodec.decode(bytes) } finally { bytes.fill(0) }
                        try {
                            if (field == "sshCredential") {
                                credentials.saveComputerCredential(row.key, credential)
                                // authKind 是用户原始登录方式，由普通配置同步负责；专用私钥不能覆盖它。
                                db.computerDao().getComputer(row.key)?.let { computer -> db.computerDao().upsertComputer(computer.copy(
                                    credentialState = ComputerCredentialState.ORIGINAL_ENCRYPTED.name,
                                    status = ComputerStatus.DISCONNECTED.name, lastErrorCode = null)) }
                            }
                            else credentials.saveOriginalComputerCredential(row.key, credential)
                        } finally { credential.clear() }
                    }
                    if (!editedSinceCapture("sudo-password:${row.key}")) {
                    plain("sudoPassword")?.let { credentials.saveComputerSudoPassword(row.key, it.toCharArray()) }
                    if (value["sudoPassword"] == JsonNull)
                        credentials.deleteComputerSudoPassword(row.key)
                    }
                    value["sshTrust"]?.let { encrypted ->
                        val trust = encrypted as? JsonObject
                        if (trust != null) db.computerDao().getComputer(row.key)?.let { computer -> db.computerDao().upsertComputer(computer.copy(
                            hostKeyAlgorithm = trust["algorithm"]?.jsonPrimitive?.contentOrNull,
                            hostKeyBlobBase64 = trust["blob"]?.jsonPrimitive?.contentOrNull,
                            hostKeyFingerprint = trust["fingerprint"]?.jsonPrimitive?.contentOrNull)) }
                    }
                }
                "mcp_servers" -> {
                    val localId = value["localId"]?.jsonPrimitive?.contentOrNull
                    // 用户可能在解锁重放期间重新登录或撤销。保留新值交给末次封存，不写旧值的回执。
                    suspend fun restoreMcp(key: String, field: String): Boolean {
                        if (editedSinceCapture("agent-authorization:mcp:$key")) return false
                        if (value[field] == JsonNull) oauth.remove(key)
                        else plain(field)?.let { oauth.write(key, it) }
                        return true
                    }
                    val provider = McpOAuthProvider.entries.firstOrNull { it.serverId == localId }
                    if (provider != null && !restoreMcp("token:${provider.key}", "oauthCredential")) return@isolate
                    val mail = McpMailProvider.entries.firstOrNull { it.serverId == localId }
                    if (mail != null && !restoreMcp("mail:${mail.key}", "mailCredential")) return@isolate
                }
                "skill_variables" -> {
                    val skillId = value["skillId"]?.jsonPrimitive?.contentOrNull
                    val name = value["name"]?.jsonPrimitive?.contentOrNull
                    if (skillId != null && name != null) plain("value")?.let { variables.save(skillId, name, it.toCharArray(), row.updatedAt) }
                }
            }
            settings.insertSetting(SystemSettingEntity(marker, fingerprint))
            changed = true
            }
        }
        return changed
    }

    private suspend fun loadStorageFailures(): MutableSet<String> = settings.getByPrefix("sync_rejected:user_settings:")
        .filter { it.value == "CREDENTIAL_STORAGE_FAILED" }.mapTo(mutableSetOf()) { it.key }
        .also { storageFailures = it }

    /** 单项本地存储损坏不能挡住整批恢复；只记录种类和逻辑标识，不记录异常正文或凭据。 */
    private suspend fun isolate(kind: String, key: String, block: suspend () -> Unit) {
        try {
            block()
            val failures = storageFailures
            if (failures == null || failures.isNotEmpty()) {
                settings.getUserSetting(kind, key)?.let { row ->
                    val marker = "sync_rejected:user_settings:${row.uuid}"
                    if ((failures == null || marker in failures) && settings.getValue(marker) == "CREDENTIAL_STORAGE_FAILED") {
                        settings.deleteSetting(marker)
                        failures?.remove(marker)
                    }
                }
            }
        }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) {
            settings.getUserSetting(kind, key)?.let { row ->
                val marker = "sync_rejected:user_settings:${row.uuid}"
                settings.insertSetting(SystemSettingEntity(marker, "CREDENTIAL_STORAGE_FAILED"))
                storageFailures?.add(marker)
            }
        }
    }

    /** 按合同分别编码再用点连接，变量名仍可由 key 还原；值只存在于密文信封中。 */
    private fun variableKey(skill: String, name: String): String = listOf(skill, name).joinToString(".") {
        java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(it.toByteArray(Charsets.UTF_8))
    }.also { require(it.toByteArray(Charsets.UTF_8).size <= 512) }
}
