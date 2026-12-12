package com.android.everytalk.data.sync

import androidx.room.withTransaction
import com.android.everytalk.data.database.AppDatabase
import com.android.everytalk.data.database.entities.ApiConfigEntity
import com.android.everytalk.data.database.entities.ChatSessionEntity
import com.android.everytalk.data.database.entities.ComputerEntity
import com.android.everytalk.data.database.entities.ComputerWorkspaceEntity
import com.android.everytalk.data.database.entities.SkillInstallationEntity
import com.android.everytalk.data.database.entities.SyncStatus
import com.android.everytalk.data.database.entities.SystemSettingEntity
import com.android.everytalk.data.database.entities.UserSettingEntity
import com.android.everytalk.data.database.entities.localSyncUuid
import com.android.everytalk.data.network.ExternalWebSearchProviderConfig
import java.net.URI
import java.net.URLDecoder
import java.util.Base64
import java.util.UUID
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.encodeToJsonElement

/** 把本地配置投影为合同中的逐条 user_settings；机密字段只有解锁后才进入 payload。 */
internal class SyncSettingsProjector(
    private val database: AppDatabase,
    private val secrets: SyncSecretManager? = null,
    private val userId: String? = null,
    private val secretsEpoch: Long = 0L,
    /**
     * 同步流程自己触发的投影。用户保存时已经按当时时间封存过，这里冒出的差异只来自
     * 密钥解锁、版本升级或清空同步记录，不能按"现在"盖过其他设备的修改或删除。
     */
    private val background: Boolean = false,
) {
    private val settings = database.settingsDao()
    private val sessions = database.chatDao()
    private var currentKeyVersion: Long? = null
    private var existingValues: Map<Pair<String, String>, JsonObject> = emptyMap()
    // 只在本次投影的写事务内使用，同一逻辑键第二次写入必须回库读取最新版本。
    private var unreadRows = mutableMapOf<Pair<String, String>, UserSettingEntity>()
    private var rejections: Map<String, String> = emptyMap()
    private var repairOnly = false

    /** 在用户删除时保留逐条墓碑；下次联网才发送，不依赖设备当时是否登录。 */
    suspend fun markDeleted(kind: String, key: String) {
        // 删除沿用保存时的键。旧版 Cloudflare 的凭据和工作区都绑定原 ID，不能在删除时才换成哈希。
        val syncKey = when (kind) {
            "computers", "mcp_servers", "computer_workspaces" -> syncStableSettingKey(kind, key)
            else -> key
        }
        val now = System.currentTimeMillis()
        val old = settings.getUserSetting(kind, syncKey) ?: settings.getUserSetting(kind, key)
        if (old == null) {
            // 服务器已有记录但本机尚未完成投影时，也必须创建墓碑；否则删除后旧记录会再次被拉回。
            settings.upsertUserSettings(listOf(UserSettingEntity(
                kind = kind,
                key = syncKey,
                value = "{}",
                uuid = localSyncUuid("user_settings", "$kind:$syncKey"),
                updatedAt = now,
                deleted = true,
                syncStatus = SyncStatus.PENDING,
            )))
        } else if (!old.deleted) {
            settings.upsertUserSettings(listOf(old.copy(key = syncKey, value = "{}", deleted = true,
                updatedAt = maxOf(now, old.updatedAt + 1), syncStatus = SyncStatus.PENDING)))
            if (old.key != syncKey) settings.deleteUserSetting(kind, old.key)
        }
    }

    /** 只在用户选择或删除服务器的事务中调用，区分明确取消和依赖尚未恢复。 */
    suspend fun captureComputerSelection(conversationId: String, computerId: String?) {
        val session = sessions.getStoredSession(conversationId)?.takeUnless { it.deleted } ?: return
        val old = settings.getUserSetting("conversation_settings", session.uuid)
        val value = old?.value?.let { syncJson.parseToJsonElement(it).jsonObject }.orEmpty()
        settings.upsertUserSettings(listOf(UserSettingEntity(
            kind = "conversation_settings", key = session.uuid,
            value = JsonObject(value + ("computerId" to (computerId?.let(::JsonPrimitive) ?: JsonNull))).toString(),
            uuid = old?.uuid ?: localSyncUuid("user_settings", "conversation_settings:${session.uuid}"),
            updatedAt = maxOf(System.currentTimeMillis(), (old?.updatedAt ?: 0L) + 1),
            syncStatus = SyncStatus.PENDING,
        )))
    }

    suspend fun refresh(onlyRejected: Boolean = false) = database.withTransaction {
        // 只修被拒记录时没有被拒记录就无事可做；否则每轮同步都要在写事务里把全部配置和几百个会话重投影一遍，
        // 占着写锁好几秒，打开会话的读取只能排在后面（骨架屏迟迟不退）。
        if (onlyRejected && settings.getByPrefix("sync_rejected:user_settings:").isEmpty()) return@withTransaction
        repairOnly = onlyRejected
        migrateLegacySettingKeys()
        rejections = settings.getByPrefix("sync_rejected:user_settings:").associate { it.key to it.value }
        unreadRows = settings.getAllUserSettings().associateByTo(mutableMapOf()) { it.kind to it.key }
        existingValues = unreadRows.values.mapNotNull { row ->
            if (row.deleted) return@mapNotNull null
            (runCatching { syncJson.parseToJsonElement(row.value) }.getOrNull() as? JsonObject)?.let { (row.kind to row.key) to it }
        }.toMap()
        currentKeyVersion = unreadRows["crypto_keys" to "default"]?.let {
            runCatching { syncJson.decodeFromString<SyncCryptoKeysValue>(it.value).version }.getOrNull()
        } ?: userId?.let { secrets?.cachedKeyVersion(it, secretsEpoch) }
        database.apiConfigDao().getConfigs(false).forEach { upsert("api_configs", it.id, configValue(it)) }
        database.apiConfigDao().getConfigs(true).forEach { upsert("api_configs", it.id, configValue(it, image = true)) }
        selectedModels(); webSearchConfigs(); memorySwitches()
        // 同一写事务里会话列表不会变化。分组仅识别文字会话的本机 ID，置顶仍包含生图会话。
        val active = sessions.getAllSessions(null).associateBy { it.id }
        memoryDocuments(active)
        conversationSettings(active.values)
        groupMembers(active)
        pinnedItems(active)
        database.voiceConfigDao().getAll().forEach { voice ->
            upsert("voice_configs", voice.id, buildJsonObject {
                put("name", voice.name); put("provider", voice.provider)
                put("sttPlatform", voice.sttPlatform); syncEndpoint("sttEndpoint", voice.sttApiUrl); put("sttModel", voice.sttModel)
                put("chatPlatform", voice.chatPlatform); syncEndpoint("chatEndpoint", voice.chatApiUrl); put("chatModel", voice.chatModel)
                put("ttsPlatform", voice.ttsPlatform); syncEndpoint("ttsEndpoint", voice.ttsApiUrl); put("ttsModel", voice.ttsModel)
                put("voiceName", voice.voiceName); put("realtimeStreaming", voice.useRealtimeStreaming); put("createdAt", voice.createdAt)
                secret("sttApiKey", voice.sttApiKey, "voice_configs", voice.id, "/sttApiKey")
                secret("chatApiKey", voice.chatApiKey, "voice_configs", voice.id, "/chatApiKey")
                secret("ttsApiKey", voice.ttsApiKey, "voice_configs", voice.id, "/ttsApiKey")
            }, voice.updatedAt)
        }
        database.mcpConfigDao().getAllSnapshot().forEach { server ->
            val syncKey = syncStableSettingKey("mcp_servers", server.id)
            upsert("mcp_servers", syncKey, buildJsonObject {
                put("localId", server.id); put("name", server.name); syncEndpoint("endpoint", server.url)
                put("transport", server.transportType); put("enabled", server.enabled)
                parseHeaders(server.headers)?.let { secretJson("headers", it, "mcp_servers", syncKey, "/headers") }
            })
        }
        database.skillDao().getAll().forEach {
            val value = syncSkillValue(it).toMutableMap()
            val previous = existingValues["skills" to it.skillId]
            if (previous?.get("contentHash") == value["contentHash"]) {
                listOf("fileRefs", "fileManifest", "manifestRef").forEach { name -> previous?.get(name)?.let { field -> value[name] = field } }
            }
            upsert("skills", it.skillId, JsonObject(value), it.updatedAt)
        }
        customVoiceModels(); voicePlatforms()
        // upsert 会移除已处理的键。只补齐会话尚未到达的直写配置和技能变量，避免逐条回查并重复加密。
        val direct = unreadRows.values.filter { !it.deleted && (it.kind == "conversation_settings" || it.kind == "skill_variables") }
        for (row in direct) {
            val value = existingValues[row.kind to row.key] ?: syncJson.parseToJsonElement(row.value).jsonObject
            upsert(row.kind, row.key, value, row.updatedAt)
        }
        database.computerDao().getAllSnapshot().forEach {
            // 删除服务器分两步完成：先写同步墓碑，再删除业务行。同步刷新可能正好
            // 发生在两步之间；旧业务行不能把刚写入的墓碑重新投影成活动配置。
            val tombstone = unreadRows["computers" to it.id]
            if (tombstone?.deleted == true && it.updatedAt <= tombstone.updatedAt) return@forEach
            upsert("computers", it.id, computerValue(it), it.updatedAt)
        }
        database.computerDao().getAllWorkspacesSnapshot().forEach { workspace ->
            val session = active[workspace.conversationId] ?: sessions.getStoredSession(workspace.conversationId)
            upsert("computer_workspaces", syncStableSettingKey("computer_workspaces", workspace.id), workspaceValue(workspace, session?.uuid))
        }
    }

    /**
     * 会话记忆（第一阶段摘要）按会话 uuid 同步，其他设备不必重新花 token 整理；清空正文的
     * “已忘记”记录也同步，防止另一台设备再次生成。总览依赖本机会话 ID，每台设备各自整合。
     * 摘要被删除（会话已删除）时写墓碑；会话还没同步到本机的摘要沿用 cloud:<uuid> 的键，不当作删除。
     */
    private suspend fun memoryDocuments(active: Map<String, ChatSessionEntity>) {
        val keys = HashSet<String>()
        database.memoryDao().getDocuments(com.android.everytalk.data.database.entities.MemoryDocumentEntity.KIND_CONVERSATION).forEach { doc ->
            // 活跃列表不含软删除会话；查不到时沿用原来的匹配方式，不能误删等待会话到达的摘要。
            val session = active[doc.id] ?: sessions.getStoredSession(doc.id)
            val uuid = session?.uuid ?: doc.id.removePrefix("cloud:").takeIf { doc.id.startsWith("cloud:") }
                ?: return@forEach
            keys += uuid
            upsert("memory_documents", uuid, buildJsonObject {
                put("title", doc.title); put("content", doc.content)
                put("sourceUpdatedAt", doc.sourceUpdatedAt); put("generatedAt", doc.generatedAt)
            }, doc.generatedAt)
        }
        if (repairOnly) return
        existingValues.keys.filter { (kind, key) -> kind == "memory_documents" && key !in keys }
            .forEach { (_, key) -> if (settings.getUserSetting("memory_documents", key)?.deleted == false) markDeleted("memory_documents", key) }
    }

    private suspend fun selectedModels() {
        listOf("text" to "selected_api_config_id", "image" to "selected_image_gen_config_id", "voice" to "selected_voice_config_id", "web_search" to "selected_external_web_search_provider_id").forEach { (scope, localKey) ->
            val value = settings.getValue(localKey)
            if (value == null && ("selected_models" to scope) !in unreadRows) return@forEach
            upsert("selected_models", scope, buildJsonObject { put(if (scope == "web_search") "providerId" else "configId", value?.let(::JsonPrimitive) ?: JsonNull) })
        }
    }

    private suspend fun webSearchConfigs() {
        val raw = settings.getValue("external_web_search_configs") ?: return
        runCatching { syncJson.decodeFromString<List<ExternalWebSearchProviderConfig>>(raw) }.getOrNull().orEmpty().forEach { config ->
            upsert("web_search_configs", config.providerId, buildJsonObject {
                put("providerId", config.providerId); secret("apiKey", config.apiKey, "web_search_configs", config.providerId, "/apiKey")
            })
        }
    }

    private suspend fun memorySwitches() {
        val enabledRaw = settings.getValue("memory_enabled")
        val autoCaptureRaw = settings.getValue("memory_auto_capture_enabled")
        if (enabledRaw == null && autoCaptureRaw == null) return
        val enabled = enabledRaw?.toBooleanStrictOrNull() ?: false
        // 自动保存与使用记忆共用一个开关；旧字段继续同步，兼容旧客户端。
        upsert("memory_switches", "default", buildJsonObject { put("memoryEnabled", enabled); put("autoCaptureEnabled", enabled) })
    }

    /** 每个文字会话一条记录；本地偏好中的设备状态字段不进入同步。 */
    private suspend fun conversationSettings(active: Collection<ChatSessionEntity>) {
        suspend fun mapping(key: String): JsonObject = settings.getValue(key)?.let {
            runCatching { syncJson.parseToJsonElement(it).jsonObject }.getOrNull()
        } ?: JsonObject(emptyMap())
        val toggles = mapping("conversation_function_toggle_states")
        val models = mapping("conversation_api_config_ids")
        val computerSelections = database.computerDao().getAllSelectionsSnapshot().associate { it.conversationId to it.selectedComputerId }
        // 显式清空也算已迁移。分批限制 SQL 参数个数，避免大量会话触及旧版 SQLite 的上限。
        val prompts = active.filter { existingValues["conversation_settings" to it.uuid]?.containsKey("systemPrompt") != true }
            .map { it.id }.chunked(500).flatMap { sessions.getLegacySystemPrompts(it) }.associate { it.id to it.prompt }
        active.forEach { session ->
            val toggle = toggles[session.id]?.jsonObject
            val identity = "conversation_settings" to session.uuid
            val oldValue = existingValues[identity] ?: unreadRows[identity]?.value?.let {
                runCatching { syncJson.parseToJsonElement(it).jsonObject }.getOrNull()
            }
            val computerId = computerSelections[session.id]
            val legacyPrompt = if (oldValue?.containsKey("systemPrompt") != true) prompts[session.id] else null
            if (toggle == null && models[session.id] == null && computerId == null && oldValue == null && legacyPrompt == null) return@forEach
            upsert("conversation_settings", session.uuid, buildJsonObject {
                oldValue?.forEach { (name, element) -> put(name, element) }
                if ("modelId" in oldValue.orEmpty() || models[session.id] != null) put("modelId", models[session.id] ?: JsonNull)
                // 缺少选择可能只是 Computer 尚未拉到或解密，不能反推用户清空了绑定。
                // 真正的取消/删除由 captureComputerSelection 明确记录 null。
                if (computerId != null) put("computerId", computerId)
                oldValue?.get("systemPrompt")?.let { element -> put("systemPrompt", element) }
                oldValue?.get("promptEnabled")?.let { element -> put("promptEnabled", element) }
                legacyPrompt?.let { put("systemPrompt", it); put("promptEnabled", false) }
                // 旧版本序列化会省略默认 false；本地已有该会话设置时，缺字段表示关闭，不能沿用云端旧 true。
                if (toggle != null) listOf("webSearchEnabled", "codeExecutionEnabled", "mcpEnabled", "agentEnabled").forEach { name ->
                    put(name, toggle[name] ?: JsonPrimitive(false))
                }
            })
        }
    }

    private suspend fun groupMembers(sessionsById: Map<String, ChatSessionEntity>) {
        val legacySettings = unreadRows.values.filter { it.kind == "conversation_groups" && !it.deleted }
        val groups = buildList<Triple<String, List<String>, UserSettingEntity?>> {
            settings.getConversationGroups().forEach { add(Triple(it.groupName, it.conversationIds, null)) }
            legacySettings.filterNot { legacy -> any { it.first == legacy.key } }.forEach { legacy ->
                val ids = runCatching { SyncPayloadMapper.conversationIds(buildJsonObject {
                    put("value", SyncPayloadMapper.settingValue(legacy.value, "conversation_groups"))
                }) }.getOrDefault(emptyList())
                add(Triple(legacy.key, ids, legacy))
            }
        }
        groups.forEach { (groupName, localIds, legacy) -> localIds.forEach { rawId ->
            val session = sessionsById[rawId]?.takeUnless { it.isImageGeneration } ?: sessions.getSessionByUuid(rawId) ?: return@forEach
            val key = Base64.getUrlEncoder().withoutPadding().encodeToString(groupName.toByteArray()) + "." + session.uuid
            val legacySetting = legacy ?: unreadRows["conversation_groups" to groupName]
            upsert(
                "group_members", key,
                buildJsonObject { put("groupName", groupName); put("conversationId", session.uuid) },
                modifiedAt = legacySetting?.updatedAt ?: System.currentTimeMillis(),
                syncStatus = legacySetting?.syncStatus ?: SyncStatus.PENDING,
            )
        } }
        // 旧整表行只能用于一次转换，不能借用成员的 canonical_id，否则唯一索引会吞掉成员行。
        legacySettings.forEach { legacy ->
            settings.deleteUserSetting(legacy.kind, legacy.key)
            settings.deleteSetting("sync_rejected:user_settings:${legacy.uuid}")
        }
    }

    private suspend fun pinnedItems(sessionsById: Map<String, ChatSessionEntity>) {
        (settings.getPinnedIds(false) + settings.getPinnedIds(true)).distinct().forEach { localId -> sessionsById[localId]?.let {
            upsert("pinned_items", it.uuid, buildJsonObject { })
        } }
    }

    private suspend fun customVoiceModels() {
        settings.getByPrefix("custom_models_").forEach { item ->
            val parts = item.key.removePrefix("custom_models_").split('_', limit = 2)
            if (parts.size != 2 || parts[0] !in setOf("stt", "chat", "tts")) return@forEach
            val models = item.value.split(',').map(String::trim).filter(String::isNotBlank).distinct()
            upsert("voice_custom_models", "${parts[0]}:${parts[1]}", buildJsonObject {
                put("platform", parts[1]); put("models", JsonArray(models.map(::JsonPrimitive)))
            })
        }
    }

    private suspend fun voicePlatforms() {
        (database.voiceConfigDao().getAll().flatMap { listOf(it.sttPlatform, it.chatPlatform, it.ttsPlatform) } +
            settings.getByPrefix("voice_llm_platform:").map { it.key.removePrefix("voice_llm_platform:") })
            .filter(String::isNotBlank).distinct().forEach { platform ->
                upsert("voice_llm_platforms", platform, buildJsonObject { put("platform", platform) })
            }
    }

    private fun configValue(config: ApiConfigEntity, image: Boolean = false): JsonObject = buildJsonObject {
        put("name", config.name); syncEndpoint("address", config.address); put("model", config.model); put("provider", config.provider)
        put("channel", config.channel); put("imageConfig", image); put("modality", config.modalityType.name); put("temperature", config.temperature)
        // null 表示用户已清空可选参数；缺字段只用于兼容旧客户端，不能把清空误当成“沿用旧值”。
        put("topP", config.topP?.let(::JsonPrimitive) ?: JsonNull)
        put("outputLimit", config.maxTokens?.let(::JsonPrimitive) ?: JsonNull)
        put("defaultUseWebSearch", config.defaultUseWebSearch?.let(::JsonPrimitive) ?: JsonNull)
        put("imageSize", config.imageSize?.let(::JsonPrimitive) ?: JsonNull)
        put("inferenceSteps", config.numInferenceSteps?.let(::JsonPrimitive) ?: JsonNull)
        put("guidanceScale", config.guidanceScale?.let(::JsonPrimitive) ?: JsonNull)
        put("codeExecutionEnabled", config.enableCodeExecution?.let(::JsonPrimitive) ?: JsonNull)
        // 自定义工具定义同样属于模型配置；可疑内容只能进密文，不能绕过配置扫描。
        if (config.toolsJson == null) put("toolDefinitions", JsonNull)
        else runCatching { syncJson.parseToJsonElement(config.toolsJson) }.getOrNull()?.let { definitions ->
            put("toolDefinitions", definitions)
        }
        put("modelParameters", buildJsonObject {
            put("protocolOverride", config.modelParameters.apiProtocolOverride?.name ?: ""); put("reasoningMode", config.modelParameters.reasoningMode.name)
            put("reasoningEffort", config.modelParameters.reasoningEffort); put("thoughtBudget", config.modelParameters.thinkingBudget)
            put("contextLimit", config.modelParameters.maxContextTokens); put("autoCompressionEnabled", config.modelParameters.autoContextCompressionEnabled)
            put("autoCompressionThreshold", config.modelParameters.autoContextCompressionThresholdPercent)
            put("customReasoningEfforts", JsonArray(config.modelParameters.customReasoningEfforts.map(::JsonPrimitive)))
            // 能力覆盖与目录事实一起同步，两端刷新目录都不能冲掉用户手动选择。
            put("inputModalities", config.modelParameters.inputModalities?.let { JsonArray(it.map(::JsonPrimitive)) } ?: JsonNull)
            put("outputModalities", config.modelParameters.outputModalities?.let { JsonArray(it.map(::JsonPrimitive)) } ?: JsonNull)
            put("supportsReasoning", config.modelParameters.supportsReasoning?.let(::JsonPrimitive) ?: JsonNull)
            put("resolvedCapability", config.modelParameters.resolvedCapability?.let {
                SyncWireFieldNames.capabilityToWire(syncJson.encodeToJsonElement(it).jsonObject)
            } ?: JsonNull)
            put("imageApiFormat", config.modelParameters.imageApiFormat?.let(::JsonPrimitive) ?: JsonNull)
            put("imageAspectRatio", config.modelParameters.imageAspectRatio?.let(::JsonPrimitive) ?: JsonNull)
            put("imageQuality", config.modelParameters.imageQuality?.let(::JsonPrimitive) ?: JsonNull)
            put("imageBatchSize", config.modelParameters.imageBatchSize?.let(::JsonPrimitive) ?: JsonNull)
            // 参数名作为列表项的值保存，不当作 JSON 属性名；敏感参数的值仍必须加密。
            val parameters = config.modelParameters.customParameters
            if (parameters != null) {
                put("customParameters", JsonArray(parameters.mapIndexed { index, parameter ->
                    buildJsonObject {
                        put("name", parameter.name); put("type", parameter.type.name); put("enabled", parameter.enabled)
                        val raw = JsonPrimitive(parameter.value)
                        val nested = if (parameter.type == com.android.everytalk.data.DataClass.CustomParameterType.JSON)
                            runCatching { syncJson.parseToJsonElement(parameter.value) }.getOrNull() else raw
                        if (SyncContractSanitizer.isForbiddenFieldName(parameter.name) ||
                            runCatching { SyncContractSanitizer.validate(nested ?: raw) }.isFailure) {
                            secretJson("value", raw, "api_configs", config.id, "/modelParameters/customParameters/$index/value")
                        } else put("value", raw)
                    }
                }))
            } else put("customParameters", JsonNull)
            val previous = (existingValues["api_configs" to config.id]?.get("modelParameters") as? JsonObject)?.get("customParameters")
            fun containsEnvelope(element: JsonElement): Boolean = when (element) {
                is JsonObject -> SyncContractSanitizer.isValidEnvelope(element) || element.values.any(::containsEnvelope)
                is JsonArray -> element.any(::containsEnvelope)
                else -> false
            }
            if (previous != null && containsEnvelope(previous) &&
                (userId == null || currentKeyVersion == null || secrets?.hasCachedDek(userId, currentKeyVersion!!, secretsEpoch) != true)) {
                // 未解锁时不重排带密文的参数数组，防止 AAD 下标改变或把云端凭据投影成空列表。
                put("customParameters", previous)
            }
        })
        secret("apiKey", config.key, "api_configs", config.id, "/apiKey")
    }

    private fun computerValue(computer: ComputerEntity): JsonObject = buildJsonObject {
        put("displayName", computer.displayName); put("provider", computer.provider); put("host", computer.host); put("port", computer.port)
        put("username", computer.username); put("authKind", computer.authKind); put("runMode", computer.runMode); put("sandboxImage", computer.sandboxImage ?: "")
        put("allowPrivateNetwork", computer.allowPrivateNetwork); put("permissionMode", computer.permissionMode); put("createdAt", computer.createdAt)
    }

    private fun workspaceValue(workspace: ComputerWorkspaceEntity, conversationUuid: String?): JsonObject = buildJsonObject {
        put("localId", workspace.id); put("computerId", workspace.computerId); conversationUuid?.let { put("sessionId", it) }
        put("runMode", workspace.runMode); workspace.containerImage?.let { put("containerImage", it) }; put("createdAt", workspace.createdAt)
    }

    private suspend fun upsert(
        kind: String,
        key: String,
        value: JsonObject,
        modifiedAt: Long? = null,
        syncStatus: String = SyncStatus.PENDING,
    ) {
        val identity = kind to key
        val snapshot = unreadRows.remove(identity)
        val old = snapshot ?: settings.getUserSetting(kind, key)
        val marker = old?.let {
            val markerKey = "sync_rejected:user_settings:${it.uuid}"
            if (snapshot != null) rejections[markerKey] else settings.getValue(markerKey)
        }
        if (repairOnly && marker == null) return
        fun hasLegacyEnvelope(element: JsonElement): Boolean = when (element) {
            is JsonObject -> (syncLooksEncrypted(element) && !SyncContractSanitizer.isValidEnvelope(element)) || element.values.any(::hasLegacyEnvelope)
            is JsonArray -> element.any(::hasLegacyEnvelope)
            else -> false
        }
        // 后台投影不能复活墓碑；只有业务表自带的修改时间晚于删除，才说明用户确实重新创建过。
        if (background && old?.deleted == true && (modifiedAt ?: 0L) <= old.updatedAt) return
        // 损坏密文和超限配置不自动重试。
        if (old?.syncStatus == SyncStatus.LOCAL_ONLY && (marker == "CREDENTIAL_DECRYPTION_FAILED" || marker == "SETTING_PAYLOAD_TOO_LARGE")) return
        // 同一行可能在本次事务内更新过。用刚读到的值解析一次，供解锁、密文保留和等价比较共用。
        val oldMayHaveEnvelope = old != null && ("\"\$enc\"" in old.value || "\"keyVersion\"" in old.value)
        val previous = old?.let {
            val parsed = snapshot?.let { existingValues[identity] } ?: syncJson.parseToJsonElement(it.value)
            if (background && it.syncStatus == SyncStatus.LOCAL_ONLY && marker == null && (!oldMayHaveEnvelope || !hasLegacyEnvelope(parsed))) return
            // 新设备尚未解锁时，旧业务快照不能被当作用户修改反推覆盖云端。
            if (it.syncStatus == SyncStatus.SYNCED && oldMayHaveEnvelope && !syncCanDecodeSettings(parsed, kind, key, secrets, userId, secretsEpoch)) return
            parsed
        }
        val merged = if (oldMayHaveEnvelope) preserveEncryptedLeaves(previous as? JsonObject, value) else value
        // 所有配置共用同一保护出口；未解锁时保留本机记录，不能上传缺字段的“成功版本”。
        val protected = if (userId == null) merged else try {
            syncProtectSettings(merged, previous, kind, key, secrets, userId, secretsEpoch).jsonObject
                .also(SyncContractSanitizer::validate)
        } catch (error: SyncSettingProtectionException) {
            // 这里仍是本机数据；网络出口另做保护。先封存，防止首次 pull 用旧云端值覆盖本机。
            val local = old ?: UserSettingEntity(kind, key, merged.toString(), updatedAt = modifiedAt ?: 0L)
            settings.upsertUserSettings(listOf(local.copy(value = if (error.code == "ACCOUNT_KEY_UNAVAILABLE") merged.toString() else local.value, syncStatus = SyncStatus.LOCAL_ONLY)))
            settings.insertSetting(SystemSettingEntity("sync_rejected:user_settings:${local.uuid}", error.code))
            return
        }
        // 仅修复可重试的旧拒绝时计算指纹；保留原来的小写十六进制，升级后不重复排队。
        val retryable = marker != null && (marker in setOf("CONTAINS_SECRET", "FORBIDDEN_FIELD_NAME", "INVALID_ENVELOPE", "ACCOUNT_KEY_UNAVAILABLE") ||
            (marker == "INVALID_USER_SETTING" && isLegacyCloudflareKey(kind, key)))
        val retry = if (retryable && userId != null) {
            val retryKey = "sync_setting_protection_retry:${old.uuid}"
            val fingerprint = "1:" + java.security.MessageDigest.getInstance("SHA-256").digest(protected.toString().toByteArray()).toHexString()
            if (settings.getValue(retryKey) != fingerprint) SystemSettingEntity(retryKey, fingerprint) else null
        } else null
        fun withToggleDefaults(element: JsonElement): JsonElement =
            if (kind == "conversation_settings" && element is JsonObject) JsonObject(
                mapOf("webSearchEnabled" to JsonPrimitive(false), "codeExecutionEnabled" to JsonPrimitive(false),
                    "mcpEnabled" to JsonPrimitive(false), "agentEnabled" to JsonPrimitive(false)) + element
            ) else element
        // 服务端会排序 JSON 属性，并可能把 0.0 写成 0；这些变化不代表用户修改了配置。
        // 同样，旧云端缺省的 false 和显式 false 等价，不能在拉取后制造“本地修改”。
        if (retry == null && old?.deleted == false && previous != null && syncSettingValuesEqual(withToggleDefaults(previous), withToggleDefaults(protected))) return
        if (retry != null) settings.insertSetting(retry)
        val raw = protected.toString()
        settings.upsertUserSettings(listOf(UserSettingEntity(kind, key, raw, old?.uuid ?: localSyncUuid("user_settings", "$kind:$key"),
            maxOf(modifiedAt ?: if (background) 0L else System.currentTimeMillis(), (old?.updatedAt ?: 0L) + 1), false, if (retry != null || (old != null && raw != old.value)) SyncStatus.PENDING else syncStatus)))
    }

    /** 未解锁时保留已有密文，防止后台投影把已同步凭据清空。 */
    private fun preserveEncryptedLeaves(old: JsonObject?, current: JsonObject): JsonObject {
        if (old == null) return current
        fun preserve(previous: JsonElement?, next: JsonElement): JsonElement = when {
            previous is JsonObject && next is JsonObject -> buildJsonObject {
                next.forEach { (name, child) -> put(name, preserve(previous[name], child)) }
                previous.forEach { (name, child) ->
                    if (name !in next && SyncContractSanitizer.isValidEnvelope(child)) put(name, child)
                }
            }
            // AAD 包含数组下标；只有同位置同名参数才能沿用旧密文，不能挪动密文。
            previous is JsonArray && next is JsonArray -> JsonArray(next.mapIndexed { index, child ->
                val prior = previous.getOrNull(index)
                if (prior is JsonObject && child is JsonObject && prior["name"] == child["name"]) preserve(prior, child) else child
            })
            else -> next
        }
        return preserve(old, current) as JsonObject
    }

    private fun kotlinx.serialization.json.JsonObjectBuilder.secret(name: String, value: String, kind: String, key: String, pointer: String) {
        // 空值也要加密：用户清空 Key 是一次真实修改，不能沿用旧密文使其复活。
        secretJson(name, JsonPrimitive(value), kind, key, pointer)
    }

    private fun kotlinx.serialization.json.JsonObjectBuilder.secretJson(name: String, value: JsonElement, kind: String, key: String, pointer: String) {
        // 构造阶段仅保留本机值；统一出口负责加密、旧信封复用及单项失败隔离。
        if (userId != null) put(name, value)
    }

    private fun parseHeaders(raw: String): JsonElement? = runCatching { syncJson.parseToJsonElement(raw) }.getOrNull()

    /** 含凭据的合法地址完整保留，统一出口加密；不能用删除字段代替同步。 */
    private fun kotlinx.serialization.json.JsonObjectBuilder.syncEndpoint(name: String, raw: String) {
        val uri = runCatching { URI(raw) }.getOrNull() ?: return
        if (uri.scheme?.lowercase() in setOf("https", "http") && !uri.host.isNullOrBlank()) {
            put(name, if (userId == null) syncSafeEndpoint(raw) ?: return else raw)
        } else if (raw.isEmpty()) put(name, raw)
    }

    /**
     * 旧 MCP/工作区的 key 不是 UUID，服务器从未接纳过这些逻辑记录。
     * 在同一事务内替换同步投影并重新入队；业务表 ID、连接和本机凭据完全保留。
     * 不能只清失败提示，否则 markAllLocalDataPending 会再次上传旧的非法 key。
     */
    private suspend fun migrateLegacySettingKeys() = database.withTransaction {
        settings.getUserSettingsByKinds(listOf("mcp_servers", "computer_workspaces")).filter {
            !isCanonicalUuid(it.key)
        }.forEach { legacy ->
            val key = syncStableSettingKey(legacy.kind, legacy.key)
            val current = settings.getUserSetting(legacy.kind, key)
            val oldValue = runCatching { syncJson.parseToJsonElement(legacy.value).jsonObject }.getOrNull()
            val value = buildJsonObject {
                oldValue?.forEach { (name, child) ->
                    // 改 key 会改变加密 AAD，旧信封不可原样重放；凭据仍由业务表保留。
                    if (SyncContractSanitizer.isValidEnvelope(child)) return@forEach
                    if (legacy.kind == "computer_workspaces" && name in setOf("remotePath", "containerName")) return@forEach
                    if (name == "endpoint") {
                        (child as? JsonPrimitive)?.content?.let(::syncSafeEndpoint)?.let { put(name, it) }
                    } else put(name, child)
                }
                put("localId", legacy.key)
            }
            settings.deleteUserSetting(legacy.kind, legacy.key)
            if (current == null) settings.upsertUserSettings(listOf(legacy.copy(
                key = key, value = value.toString(), syncStatus = SyncStatus.PENDING,
            )))
            settings.deleteSetting("sync_rejected:user_settings:${legacy.uuid}")
        }
    }
}

/** 仅兼容历史版本实际生成的格式，不把任意带前缀的字符串当成可同步的服务器 ID。 */
private fun isLegacyCloudflareKey(kind: String, key: String): Boolean =
    kind == "computers" && key.startsWith("cloudflare_") && isCanonicalUuid(key.removePrefix("cloudflare_"))

internal fun syncStableSettingKey(kind: String, localId: String): String = when {
    isCanonicalUuid(localId) -> localId.lowercase()
    isLegacyCloudflareKey(kind, localId) -> localId
    else -> localSyncUuid(kind, localId)
}

/** 远端目录实际保存 owner/repo，兼容安全 URL；不能把本机路径或带凭据的地址当来源。 */
internal fun syncSafeSkillRepository(raw: String): String? =
    if (Regex("[A-Za-z0-9_-]+/[A-Za-z0-9_.-]+").matches(raw) && raw.substringAfter('/') !in setOf(".", "..")) raw
    else syncSafeEndpoint(raw)

internal fun isCanonicalUuid(value: String): Boolean =
    runCatching { UUID.fromString(value).toString() == value.lowercase() }.getOrDefault(false)

/** 合同要求 URL 不带 userinfo，也不能带疑似密钥参数名。 */
internal fun syncSafeEndpoint(raw: String): String? {
    if (raw.isBlank()) return null
    val uri = runCatching { URI(raw) }.getOrNull() ?: return null
    if (uri.scheme?.lowercase() !in setOf("https", "http") || uri.host.isNullOrBlank() || uri.rawUserInfo != null) return null
    if (runCatching { SyncContractSanitizer.validate(JsonPrimitive(raw)) }.isFailure) return null
    // 少数 MCP 服务把凭据放在路径中；已知的密钥前缀同样留在本机。
    if (Regex("(?i)(?:^|/)(?:fc|sk|tvly)-[A-Za-z0-9_-]{16,}(?:/|$)").containsMatchIn(uri.path.orEmpty())) return null
    // fragment 从不发给目标 HTTP 服务，也不需要上传到账号。
    if (uri.rawFragment != null) return syncSafeEndpoint(raw.substringBefore('#'))
    val sensitiveParts = listOf("token", "key", "secret", "signature", "password", "authorization", "cookie", "headers", "privatekey")
    val query = uri.rawQuery ?: return raw
    val hasSensitiveName = query.split('&').any { pair ->
        val name = pair.substringBefore('=').let { encoded ->
            runCatching { URLDecoder.decode(encoded, Charsets.UTF_8.name()) }.getOrDefault(encoded)
        }
        val normalized = name.filter(Char::isLetterOrDigit).lowercase()
        sensitiveParts.any(normalized::contains)
    }
    return raw.takeUnless { hasSensitiveName }
}

/** JSON 对象顺序不影响内容，数值的等价表示也不产生新修改；数组顺序和字符串仍严格比较。 */
internal fun syncSettingValuesEqual(left: JsonElement, right: JsonElement): Boolean = when {
    left is JsonObject && right is JsonObject -> left.keys == right.keys && left.all { (key, value) ->
        syncSettingValuesEqual(value, right.getValue(key))
    }
    left is JsonArray && right is JsonArray -> left.size == right.size && left.indices.all {
        syncSettingValuesEqual(left[it], right[it])
    }
    // 相同的开关、空值和数字不必尝试构造 BigDecimal；只对写法不同的数字做等价比较。
    left is JsonPrimitive && left == right -> true
    left is JsonPrimitive && right is JsonPrimitive && !left.isString && !right.isString -> {
        val a = left.content.toBigDecimalOrNull()
        val b = right.content.toBigDecimalOrNull()
        if (a != null && b != null) a.compareTo(b) == 0 else left == right
    }
    else -> left == right
}

/** 技能只同步安装和版本信息，路径、使用次数和文件内容留在本机。 */
internal fun syncSkillValue(skill: SkillInstallationEntity): JsonObject = buildJsonObject {
    put("packageId", skill.packageId); put("packageName", skill.packageName); put("name", skill.name); put("sourceType", skill.sourceType)
    put("contentHash", skill.currentHash); put("enabled", skill.enabled); put("invocationMode", skill.invocationMode); put("installedAt", skill.createdAt)
    put("description", skill.description)
    // 远端仓库中的相对路径属于来源信息；本机绝对路径和 Skill 文件内容不传。
    if (skill.sourceType == "REMOTE") {
        skill.sourceRepository?.let(::syncSafeSkillRepository)?.let { put("sourceRepository", it) }
        skill.sourcePath?.takeIf { !it.startsWith('/') && !it.contains(':') && !it.contains('\\') && it.split('/').none { part -> part == ".." } }
            ?.let { put("repositoryPath", it) }
    }
}

/** 本地保存复用已缓存账号密钥封存修改；无网络请求，游客状态也不启动后台任务。 */
internal suspend fun captureSyncSettings(context: android.content.Context, database: AppDatabase) {
    val user = database.settingsDao().getValue(SyncStateStore.KEY_ACCOUNT)
    val epoch = SyncStateStore(database).readSecretsEpoch().coerceAtLeast(0)
    SyncSettingsProjector(database, SyncSecretManager(context), user, epoch).refresh()
}
