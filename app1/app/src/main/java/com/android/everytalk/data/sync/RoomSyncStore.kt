package com.android.everytalk.data.sync

import com.android.everytalk.data.DataClass.isBuiltinModel
import androidx.room.withTransaction
import com.android.everytalk.data.DataClass.Message
import com.android.everytalk.data.DataClass.MessageContentPart
import com.android.everytalk.data.DataClass.MessageQuoteReference
import com.android.everytalk.data.skill.MessageSkillReference
import com.android.everytalk.data.skill.SkillSourceType
import com.android.everytalk.data.DataClass.ModelParameters
import com.android.everytalk.data.DataClass.ModelParameterProtocol
import com.android.everytalk.data.DataClass.ReasoningMode
import com.android.everytalk.data.DataClass.CustomModelParameter
import com.android.everytalk.data.DataClass.CustomParameterType
import com.android.everytalk.data.DataClass.ExecutionTraceEvent
import com.android.everytalk.data.DataClass.ContextUsageSnapshot
import com.android.everytalk.data.network.TokenUsage
import com.android.everytalk.data.DataClass.ModalityType
import com.android.everytalk.data.DataClass.Sender
import com.android.everytalk.data.database.AppDatabase
import com.android.everytalk.data.database.Converters
import com.android.everytalk.data.database.entities.*
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.*
import java.time.Instant
import java.util.UUID
import com.android.everytalk.data.network.ExternalWebSearchProviderConfig

internal interface SyncStore {
    suspend fun prepareForSync() = Unit
    suspend fun pendingBatch(maxItems: Int = 500): List<PendingChangeSnapshot>
    suspend fun reservePush(snapshots: List<PendingChangeSnapshot>)
    suspend fun applyPush(response: PushResponse, snapshots: List<PendingChangeSnapshot>)
    suspend fun applyPullPage(response: PullResponse)
}

/**
 * 同步在独立事务中应用远端记录，不调用本地 save/upsert 边界，防止拉取制造 PENDING。
 * 页面旧 ID 与远端 UUID 分开；消息提前到达时创建 SYNCED 的占位会话。
 */
internal class RoomSyncStore(
    private val database: AppDatabase,
    private val secrets: SyncSecretManager? = null,
    private val userId: String? = null,
) : SyncStore {
    /** 与服务端 messages.payload 的 64 KiB 默认上限一致，不另加客户端正文限制。 */
    private val maxMessagePayloadBytes = 64 * 1024
    private val optionalMessageFieldsForSize = listOf(
        "displaySegments",
        "bodySegments",
        "reasoning",
        "contextUsageSnapshot",
        "tokenUsage",
        "enabledToolIds",
        "executionFinishedAt",
    )
    private val messageSupplementFields = optionalMessageFieldsForSize.toSet()
    // JSON 转换器不持有消息状态，一轮同步复用同一套序列化配置。
    private val converters = Converters()
    private val chat = database.chatDao()
    private val memory = database.memoryDao()
    private val settings = database.settingsDao()
    private val attachments = database.syncAttachmentDao()
    private val state = SyncStateStore(database)
    // 同一轮同步内记录上次全量投影后的写入计数与解锁态；无新写库且解锁态未变时跳过重复投影。
    private var lastProjectedChanges = -1L
    private var lastProjectedEpoch = -1L
    private var lastProjectedUnlocked = false

    /** 仅当主连接写入计数、密钥代次或解锁状态变化时重投影配置并清理已删父消息的附件。 */
    private suspend fun refreshSettingsIfDirty() = database.withTransaction {
        val epoch = state.readSecretsEpoch().coerceAtLeast(0L)
        val unlocked = userId != null && secrets?.hasCachedDek(userId, epoch + 1, epoch) == true
        val before = settings.connectionChanges()
        if (lastProjectedChanges == before && lastProjectedEpoch == epoch && lastProjectedUnlocked == unlocked) {
            return@withTransaction
        }
        retireDeletedParentAttachments()
        SyncSettingsProjector(database, secrets, userId, epoch, background = true).refresh()
        lastProjectedChanges = settings.connectionChanges()
        lastProjectedEpoch = epoch
        lastProjectedUnlocked = unlocked
    }

    /** 先封存本机设置变更再拉取，防止首个远端分页重建列表时抹掉游客的分组和置顶。 */
    override suspend fun prepareForSync() = database.withTransaction {
        state.migrateLegacyRepublish()
        if (settings.getValue("sync_projection_recovery_version") != "5") {
            // 仅重放远端快照，修复旧版漏应用的行。不能在没有服务器对账证据时
            // 把 LOCAL_ONLY 或所有配置强制改成待上传，否则会突破用户的数据保留决定。
            settings.deleteSetting(SyncStateStore.KEY_CURSOR)
            settings.insertSetting(SystemSettingEntity("sync_projection_recovery_version", "5"))
            // 旧版本把图片历史标成 LOCAL_ONLY；升级后只需一次性重新排队，
            // 让已有图片会话和附件进入新的正式同步合同。
            chat.markImageSessionsPending()
            chat.markImageMessagesPending()
        }
        repairTruncatedReplies()
        refreshSettingsIfDirty()
    }

    /**
     * 旧版流式定稿竞态只把回复的开头写进正式消息，完整回复仍在 Agent 账本里。
     * 账本正文/思考以已存正文为前缀且更长时，就地补全并重新整条上传；服务端只接受这种前缀增长。
     */
    private suspend fun repairTruncatedReplies() {
        if (settings.getValue("sync_truncated_reply_repair_version") == "1") return
        val agent = database.agentDao()
        val store = com.android.everytalk.data.agent.AgentRunStore(agent)
        for (run in agent.getCompletedRuns()) {
            val old = chat.getStoredMessage(run.visibleAssistantMessageId, run.visibleAssistantMessageId) ?: continue
            if (old.deleted || old.sender != Sender.AI || old.isIncomplete) continue
            val trace = store.executionTrace(run.id)
            val text = trace.filterIsInstance<ExecutionTraceEvent.Content>().joinToString("") { it.text }
            val reasoning = trace.filterIsInstance<ExecutionTraceEvent.Reasoning>().joinToString("") { it.text }.ifBlank { null }
            val oldReasoning = old.reasoning.orEmpty()
            val grows = text.startsWith(old.text) && (reasoning ?: oldReasoning).startsWith(oldReasoning)
            if (!grows || (text.length == old.text.length && (reasoning?.length ?: 0) <= oldReasoning.length)) continue
            val repaired = old.toMessage().copy(
                text = text, reasoning = reasoning ?: old.reasoning, executionTrace = trace,
                parts = listOf(com.android.everytalk.ui.components.MarkdownPart.Text(id = "text_0", content = text)),
            ).toEntity(old.sessionId)
            chat.writeMessages(listOf(repaired.copy(
                uuid = old.uuid, updatedAt = maxOf(System.currentTimeMillis(), old.updatedAt + 1), everSynced = old.everSynced,
                syncStatus = if (old.syncStatus == SyncStatus.LOCAL_ONLY && settings.getValue("sync_rejected:messages:${old.uuid}") == null) old.syncStatus else SyncStatus.PENDING,
            )))
            // 服务器已有截断版本：清掉“远端已拥有字段”的记录，让下一轮整条发送正文完成修复。
            settings.deleteSetting(remoteMessageFieldsKey(old.uuid))
            settings.deleteSetting("sync_rejected:messages:${old.uuid}")
        }
        settings.insertSetting(SystemSettingEntity("sync_truncated_reply_repair_version", "1"))
    }

    private suspend fun preparePullPage() {
        // 请求期间若发生本地写入，connectionChanges 会推进，此处仍会先封存最新业务表快照再应用远端页。
        refreshSettingsIfDirty()
    }

    /**
     * 同步密码输入成功后重新应用已经拉取的配置。
     * 这里只写入实际配置表，不修改 user_settings 的同步状态，因此不会产生回传。
     */
    suspend fun restoreUnlockedSettings(): Boolean {
        val changed = database.withTransaction {
            // 只比较本事务的写入，既能识别首次解锁，也不会在空轮唤醒历史列表和连接层。
            val before = settings.connectionChanges()
            val epoch = state.readSecretsEpoch().coerceAtLeast(0L)
            val sessions = chat.getAllSessions(null).associateBy { it.uuid }
            val rows = settings.getSyncableUserSettings().filter { it.syncStatus == SyncStatus.SYNCED }
            // 仅解锁重放需要整批比对摘要；正常拉取仍按单条记录处理，避免一条更新读取所有文档。
            val documents = if (rows.any { it.kind == "memory_documents" })
                memory.getDocuments(MemoryDocumentEntity.KIND_CONVERSATION).associateBy { it.id } else emptyMap()
            for (row in rows) {
                if (row.kind == "memory_documents") {
                    val value = decodedSetting(row, epoch) ?: continue
                    restoreMemoryDocument(row.key, value, sessions, documents)
                } else restoreSetting(row, epoch)
            }
            restoreSettingReferences(epoch, sessions)
            settings.connectionChanges() != before
        }
        if (changed) SyncLocalChanges.notifyChanged()
        return changed
    }

    /** 基础配置落库后再解析引用。模型和开关各是一整张 JSON 表，每页只合并一次，保留其他会话和本机字段。 */
    private suspend fun restoreSettingReferences(epoch: Long, sessions: Map<String, ChatSessionEntity>) {
        val models = mutableMapOf<String, JsonElement>()
        val toggles = mutableMapOf<String, JsonElement>()
        val toggleNames = setOf("webSearchEnabled", "codeExecutionEnabled", "mcpEnabled", "agentEnabled")
        val rows = settings.getUserSettingsByKinds(listOf("conversation_settings", "computer_workspaces"))
        // 同一页的置顶、分组、会话设置共用快照。每页重新读取，迟到的会话和服务器仍能补齐。
        projectSettings(sessions, epoch)
        val workspaces = if (rows.any { !it.deleted && it.kind == "computer_workspaces" })
            database.computerDao().getAllWorkspacesSnapshot().associateByTo(mutableMapOf()) { it.computerId to it.conversationId }
        else mutableMapOf()
        val selections = database.computerDao().getAllSelectionsSnapshot().associateBy { it.conversationId }
        val activeIds = database.computerDao().getAllSnapshot().mapTo(hashSetOf()) { it.id }
        for (row in rows) {
            if (row.deleted) continue
            val value = decodedSetting(row, epoch) ?: continue
            if (row.kind == "computer_workspaces") {
                val computer = value["computerId"]?.jsonPrimitive?.contentOrNull ?: continue
                if (computer !in activeIds) continue
                val uuid = value["sessionId"]?.jsonPrimitive?.contentOrNull ?: continue
                val session = sessions[uuid] ?: chat.getSessionByUuid(uuid) ?: continue
                val key = computer to session.id
                // 旧数据的多个工作区键可能指向同一对服务器和会话，后续行必须看到本页刚写入的值。
                workspaces[key] = restoreWorkspace(row, value, computer, session.id, workspaces[key])
                continue
            }
            val session = sessions[row.key] ?: continue
            value["modelId"]?.let { models[session.id] = it }
            val switches = value.filterKeys { it in toggleNames }
            if (switches.isNotEmpty()) toggles[session.id] = JsonObject(switches)
            // 缺字段保留原选择；显式清空或目标服务器尚未到达时停用旧绑定，避免操作旧目标。
            if ("computerId" in value) {
                val old = selections[session.id]
                val id = value["computerId"]?.jsonPrimitive?.contentOrNull
                if (id != null && id in activeIds) {
                    val next = ConversationComputerSelectionEntity(session.id, id, row.updatedAt)
                    if (next != old) database.computerDao().upsertSelection(next)
                } else if (old != null) database.computerDao().clearSelection(session.id)
            }
        }
        mergeConversationMap("conversation_api_config_ids", models)
        mergeConversationMap("conversation_function_toggle_states", toggles)
    }

    private suspend fun mergeConversationMap(key: String, changes: Map<String, JsonElement>) {
        if (changes.isEmpty()) return
        val old = settings.getValue(key)?.let { runCatching { syncJson.parseToJsonElement(it).jsonObject }.getOrNull() }
        val merged = old.orEmpty().toMutableMap()
        for ((id, value) in changes) {
            when (value) {
                JsonNull -> merged.remove(id)
                is JsonObject -> merged[id] = JsonObject((old?.get(id) as? JsonObject).orEmpty() + value)
                else -> merged[id] = value
            }
        }
        if (merged != old) settings.insertSetting(SystemSettingEntity(key, JsonObject(merged).toString()))
    }

    /** 原 wire 保留在同步表；任何字段未解锁时不把半行数据写入业务表。 */
    suspend fun decodedSetting(setting: UserSettingEntity): JsonObject? =
        decodedSetting(setting, state.readSecretsEpoch().coerceAtLeast(0L))

    private fun decodedSetting(setting: UserSettingEntity, epoch: Long): JsonObject? =
        syncDecodeSettings(syncJson.parseToJsonElement(setting.value), setting.kind, setting.key, secrets, userId, epoch) as? JsonObject

    /** 相同值不做 REPLACE，否则会唤醒 Room 观察者，触发新一轮本地待办检查。 */
    private suspend fun restoreValue(key: String, value: String?) {
        if (settings.getValue(key) == value) return
        if (value == null) settings.deleteSetting(key) else settings.insertSetting(SystemSettingEntity(key, value))
    }

    private suspend fun restoreSetting(setting: UserSettingEntity, epoch: Long) {
        // 引用类配置由事务末尾统一恢复，私密变量由凭据同步器处理，不在这里重复解析或解密。
        when (setting.kind) {
            "conversation_settings", "computer_workspaces", "group_members", "pinned_items",
            "conversation_groups", "skill_variables", "crypto_keys" -> return
        }
        val value = decodedSetting(setting, epoch) ?: return
        when (setting.kind) {
            "selected_models" -> {
                val localKey = when (setting.key) {
                    "text" -> "selected_api_config_id"
                    "image" -> "selected_image_gen_config_id"
                    "voice" -> "selected_voice_config_id"
                    "web_search" -> "selected_external_web_search_provider_id"
                    else -> return
                }
                val field = if (setting.key == "web_search") "providerId" else "configId"
                if (field !in value) return
                restoreValue(localKey, value[field]?.jsonPrimitive?.contentOrNull)
            }
            "memory_switches" -> {
                value["memoryEnabled"]?.jsonPrimitive?.contentOrNull?.let { restoreValue("memory_enabled", it) }
                value["autoCaptureEnabled"]?.jsonPrimitive?.contentOrNull?.let { restoreValue("memory_auto_capture_enabled", it) }
            }
            "web_search_configs" -> restoreWebSearch(setting, value)
            "api_configs" -> restoreApiConfig(setting, value)
            "voice_configs" -> restoreVoiceConfig(setting, value)
            "mcp_servers" -> restoreMcp(setting, value)
            "memory_documents" -> restoreMemoryDocument(setting.key, value)
            "skills" -> restoreSkill(setting, value)
            "voice_custom_models" -> {
                val parts = setting.key.split(':', limit = 2)
                if (parts.size == 2 && parts[0] in setOf("stt", "chat", "tts")) {
                    val models = value["models"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
                    restoreValue("custom_models_${parts[0]}_${parts[1]}", models.joinToString(","))
                }
            }
            "voice_llm_platforms" -> {
                val platform = value["platform"]?.jsonPrimitive?.contentOrNull ?: setting.key
                if (platform.isNotBlank()) restoreValue("voice_llm_platform:$platform", "true")
            }
            "computers" -> restoreComputer(setting, value)
        }
    }

    // 主键查询也会返回软删除记录；和 getAllSnapshot 一样排除它们，不能恢复到已删除的连接。
    private suspend fun activeComputer(id: String) = database.computerDao().getComputer(id)
        ?.takeUnless { it.status == com.android.everytalk.data.computer.ComputerStatus.DELETED.name }

    private suspend fun restoreComputer(setting: UserSettingEntity, value: JsonObject) {
        val old = activeComputer(setting.key)
        fun text(name: String, fallback: String = "") = value[name]?.jsonPrimitive?.contentOrNull ?: fallback
        // 同步来的服务器在别的设备上已配置完成：标为待检测，凭据和 Host Key 恢复后由后台自动检测转为 READY。
        val base = old ?: com.android.everytalk.data.computer.Computer(
            id = setting.key, displayName = text("displayName"), host = text("host"), port = 22,
            username = text("username"), authKind = com.android.everytalk.data.computer.ComputerAuthKind.PASSWORD,
            runMode = com.android.everytalk.data.computer.ComputerRunMode.DIRECT,
            status = com.android.everytalk.data.computer.ComputerStatus.DISCONNECTED,
        ).toEntity(syncJson)
        val next = base.copy(
            displayName = text("displayName", base.displayName), provider = text("provider", base.provider),
            host = text("host", base.host), port = value["port"]?.jsonPrimitive?.intOrNull?.takeIf { it in 1..65535 } ?: base.port,
            username = text("username", base.username), authKind = text("authKind", base.authKind),
            runMode = text("runMode", base.runMode), sandboxImage = text("sandboxImage", base.sandboxImage.orEmpty()).ifEmpty { null },
            allowPrivateNetwork = value["allowPrivateNetwork"]?.jsonPrimitive?.booleanOrNull ?: base.allowPrivateNetwork,
            permissionMode = text("permissionMode", base.permissionMode), createdAt = value["createdAt"]?.jsonPrimitive?.longOrNull ?: base.createdAt,
            updatedAt = setting.updatedAt,
        )
        if (next != old) database.computerDao().upsertComputer(next)
    }

    private suspend fun restoreWorkspace(
        setting: UserSettingEntity, value: JsonObject, computerId: String, sessionId: String, old: ComputerWorkspaceEntity?,
    ): ComputerWorkspaceEntity {
        val localId = value["localId"]?.jsonPrimitive?.contentOrNull ?: setting.key
        val next = (old ?: ComputerWorkspaceEntity(localId, computerId, sessionId, "DIRECT", "", null, null, "STOPPED", setting.updatedAt, 0)).copy(
            runMode = value["runMode"]?.jsonPrimitive?.contentOrNull ?: old?.runMode ?: "DIRECT",
            containerImage = value["containerImage"]?.jsonPrimitive?.contentOrNull ?: old?.containerImage,
            createdAt = value["createdAt"]?.jsonPrimitive?.longOrNull ?: old?.createdAt ?: setting.updatedAt,
        )
        // 本机工作目录、容器名称和凭据不来自云端；已有设备的这些字段保持原值。
        if (next != old) database.computerDao().upsertWorkspace(next)
        return next
    }

    private suspend fun restoreApiConfig(setting: UserSettingEntity, value: JsonObject) {
        val old = database.apiConfigDao().getConfig(setting.key, value["imageConfig"]?.jsonPrimitive?.booleanOrNull == true)
        val parameters = value["modelParameters"] as? JsonObject
        val customParameters = when (val entries = parameters?.get("customParameters")) {
            null -> old?.modelParameters?.customParameters
            JsonNull -> null
            else -> (entries as? JsonArray)?.mapIndexedNotNull { index, item ->
                val parameter = item as? JsonObject ?: return@mapIndexedNotNull null
                val name = parameter["name"]?.jsonPrimitive?.contentOrNull ?: return@mapIndexedNotNull null
                val raw = parameter["value"]?.let {
                    decryptedJson(setting, it, "/modelParameters/customParameters/$index/value")?.jsonPrimitive?.contentOrNull
                }
                // 无法解密时只保留本机同名参数，不能把密文或空值当作凭据写进请求。
                if (raw == null) old?.modelParameters?.customParameters?.find { it.name == name }
                else CustomModelParameter(name, raw,
                    parameter["type"]?.jsonPrimitive?.contentOrNull?.let { runCatching { CustomParameterType.valueOf(it) }.getOrNull() } ?: CustomParameterType.STRING,
                    parameter["enabled"]?.jsonPrimitive?.booleanOrNull ?: true)
            }
        }
        val modelParameters = value["modelParameters"]?.jsonObject?.let { params ->
            (old?.modelParameters ?: ModelParameters()).copy(
                apiProtocolOverride = params["protocolOverride"]?.jsonPrimitive?.contentOrNull?.let { name ->
                    ModelParameterProtocol.entries.firstOrNull { it.name == name }
                },
                reasoningMode = params["reasoningMode"]?.jsonPrimitive?.contentOrNull?.let { name ->
                    ReasoningMode.entries.firstOrNull { it.name == name }
                } ?: old?.modelParameters?.reasoningMode ?: ReasoningMode.EFFORT,
                reasoningEffort = params["reasoningEffort"]?.jsonPrimitive?.contentOrNull ?: (old?.modelParameters ?: ModelParameters()).reasoningEffort,
                thinkingBudget = params["thoughtBudget"]?.jsonPrimitive?.intOrNull ?: (old?.modelParameters ?: ModelParameters()).thinkingBudget,
                maxContextTokens = params["contextLimit"]?.jsonPrimitive?.intOrNull ?: (old?.modelParameters ?: ModelParameters()).maxContextTokens,
                autoContextCompressionEnabled = params["autoCompressionEnabled"]?.jsonPrimitive?.booleanOrNull ?: (old?.modelParameters ?: ModelParameters()).autoContextCompressionEnabled,
                autoContextCompressionThresholdPercent = params["autoCompressionThreshold"]?.jsonPrimitive?.intOrNull ?: (old?.modelParameters ?: ModelParameters()).autoContextCompressionThresholdPercent,
                customParameters = customParameters,
                customReasoningEfforts = (params["customReasoningEfforts"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }
                    ?: old?.modelParameters?.customReasoningEfforts.orEmpty(),
                inputModalities = if ("inputModalities" in params) (params["inputModalities"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.toSet() else old?.modelParameters?.inputModalities,
                outputModalities = if ("outputModalities" in params) (params["outputModalities"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.toSet() else old?.modelParameters?.outputModalities,
                supportsReasoning = if ("supportsReasoning" in params) (params["supportsReasoning"] as? JsonPrimitive)?.booleanOrNull else old?.modelParameters?.supportsReasoning,
                resolvedCapability = if ("resolvedCapability" in params) (params["resolvedCapability"] as? JsonObject)?.let {
                    runCatching {
                        syncJson.decodeFromJsonElement<com.android.everytalk.data.DataClass.ResolvedModelCapability>(
                            SyncWireFieldNames.capabilityFromWire(it),
                        )
                    }.getOrNull()
                } else old?.modelParameters?.resolvedCapability,
                imageApiFormat = if ("imageApiFormat" in params) (params["imageApiFormat"] as? JsonPrimitive)?.contentOrNull else old?.modelParameters?.imageApiFormat,
                imageAspectRatio = if ("imageAspectRatio" in params) (params["imageAspectRatio"] as? JsonPrimitive)?.contentOrNull else old?.modelParameters?.imageAspectRatio,
                imageQuality = if ("imageQuality" in params) (params["imageQuality"] as? JsonPrimitive)?.contentOrNull else old?.modelParameters?.imageQuality,
                imageBatchSize = if ("imageBatchSize" in params) (params["imageBatchSize"] as? JsonPrimitive)?.intOrNull else old?.modelParameters?.imageBatchSize,
            )
        } ?: old?.modelParameters ?: ModelParameters()
        val key = decryptedString(setting, value, "apiKey", "/apiKey") ?: old?.key ?: ""
        val toolDefinitions = if (value["toolDefinitions"] == JsonNull) null
            else value["toolDefinitions"]?.let { decryptedJson(setting, it, "/toolDefinitions")?.toString() } ?: old?.toolsJson
        val next = ApiConfigEntity(
            id = setting.key, address = value["address"]?.jsonPrimitive?.contentOrNull ?: old?.address.orEmpty(), key = key,
            model = value["model"]?.jsonPrimitive?.contentOrNull ?: old?.model.orEmpty(), provider = value["provider"]?.jsonPrimitive?.contentOrNull ?: old?.provider.orEmpty(),
            name = value["name"]?.jsonPrimitive?.contentOrNull ?: old?.name.orEmpty(), channel = value["channel"]?.jsonPrimitive?.contentOrNull ?: old?.channel.orEmpty(),
            isValid = old?.isValid ?: false, modalityType = value["modality"]?.jsonPrimitive?.contentOrNull?.let { runCatching { ModalityType.valueOf(it) }.getOrNull() } ?: old?.modalityType ?: ModalityType.TEXT,
            temperature = value["temperature"]?.jsonPrimitive?.floatOrNull ?: old?.temperature ?: 0.7f,
            topP = if ("topP" in value) value["topP"]?.jsonPrimitive?.floatOrNull else old?.topP,
            maxTokens = if ("outputLimit" in value) value["outputLimit"]?.jsonPrimitive?.intOrNull else old?.maxTokens,
            defaultUseWebSearch = if ("defaultUseWebSearch" in value) value["defaultUseWebSearch"]?.jsonPrimitive?.booleanOrNull else old?.defaultUseWebSearch,
            imageSize = if ("imageSize" in value) value["imageSize"]?.jsonPrimitive?.contentOrNull else old?.imageSize,
            numInferenceSteps = if ("inferenceSteps" in value) value["inferenceSteps"]?.jsonPrimitive?.intOrNull else old?.numInferenceSteps,
            guidanceScale = if ("guidanceScale" in value) value["guidanceScale"]?.jsonPrimitive?.floatOrNull else old?.guidanceScale, modelParameters = modelParameters,
            toolsJson = toolDefinitions,
            enableCodeExecution = if ("codeExecutionEnabled" in value) value["codeExecutionEnabled"]?.jsonPrimitive?.booleanOrNull else old?.enableCodeExecution,
            isImageGenConfig = value["imageConfig"]?.jsonPrimitive?.booleanOrNull ?: old?.isImageGenConfig ?: false,
        )
        // 比较合并后的完整行，避免重放相同快照时触发 REPLACE 和页面刷新。
        if (next != old) database.apiConfigDao().insertConfigs(listOf(next))
    }

    private suspend fun restoreWebSearch(setting: UserSettingEntity, value: JsonObject) {
        val rows = settings.getValue("external_web_search_configs")?.let { runCatching { syncJson.decodeFromString<List<ExternalWebSearchProviderConfig>>(it) }.getOrNull() }.orEmpty().toMutableList()
        val old = rows.firstOrNull { it.providerId == setting.key }
        val apiKey = decryptedString(setting, value, "apiKey", "/apiKey") ?: old?.apiKey.orEmpty()
        val next = ExternalWebSearchProviderConfig(setting.key, apiKey)
        // 只有一条同名配置且内容不变时保持原顺序，重复的旧记录仍按原逻辑归并。
        if (old == next && rows.count { it.providerId == setting.key } == 1) return
        rows.removeAll { it.providerId == setting.key }; rows += next
        settings.insertSetting(SystemSettingEntity("external_web_search_configs", syncJson.encodeToString(rows)))
    }

    private suspend fun restoreVoiceConfig(setting: UserSettingEntity, value: JsonObject) {
        val old = database.voiceConfigDao().getConfig(setting.key)
        fun text(name: String, fallback: String = "") = value[name]?.jsonPrimitive?.contentOrNull ?: fallback
        val next = VoiceBackendConfigEntity(
            id = setting.key, name = text("name", old?.name.orEmpty()), provider = text("provider", old?.provider.orEmpty()),
            sttPlatform = text("sttPlatform", old?.sttPlatform.orEmpty()), sttApiKey = decryptedString(setting, value, "sttApiKey", "/sttApiKey") ?: old?.sttApiKey.orEmpty(), sttApiUrl = text("sttEndpoint", old?.sttApiUrl.orEmpty()), sttModel = text("sttModel", old?.sttModel.orEmpty()),
            chatPlatform = text("chatPlatform", old?.chatPlatform.orEmpty()), chatApiKey = decryptedString(setting, value, "chatApiKey", "/chatApiKey") ?: old?.chatApiKey.orEmpty(), chatApiUrl = text("chatEndpoint", old?.chatApiUrl.orEmpty()), chatModel = text("chatModel", old?.chatModel.orEmpty()),
            ttsPlatform = text("ttsPlatform", old?.ttsPlatform.orEmpty()), ttsApiKey = decryptedString(setting, value, "ttsApiKey", "/ttsApiKey") ?: old?.ttsApiKey.orEmpty(), ttsApiUrl = text("ttsEndpoint", old?.ttsApiUrl.orEmpty()), ttsModel = text("ttsModel", old?.ttsModel.orEmpty()),
            voiceName = text("voiceName", old?.voiceName.orEmpty()), useRealtimeStreaming = value["realtimeStreaming"]?.jsonPrimitive?.booleanOrNull ?: old?.useRealtimeStreaming ?: false,
            isValid = old?.isValid ?: false, createdAt = value["createdAt"]?.jsonPrimitive?.longOrNull ?: old?.createdAt ?: setting.updatedAt, updatedAt = setting.updatedAt,
        )
        if (next != old) database.voiceConfigDao().insertAll(listOf(next))
    }

    private suspend fun restoreMcp(setting: UserSettingEntity, value: JsonObject) {
        // 合同要求 mcp_servers 的 key 是 UUID；localId 只用于把配置恢复到本机原有记录。
        val localId = value["localId"]?.jsonPrimitive?.contentOrNull ?: setting.key
        val old = database.mcpConfigDao().getConfigById(localId)
        val headers = value["headers"]?.let { decryptedJson(setting, it, "/headers")?.toString() } ?: old?.headers ?: "[]"
        // 未知传输类型不能写入后让 Room 观察者在 valueOf 处永久退出。
        val transport = value["transport"]?.jsonPrimitive?.contentOrNull?.takeIf { it in setOf("SSE", "HTTP") }
            ?: old?.transportType ?: "SSE"
        val endpoint = value["endpoint"]?.jsonPrimitive?.contentOrNull?.takeIf { raw ->
            raw.isEmpty() || runCatching { java.net.URI(raw).let { it.scheme?.lowercase() in setOf("http", "https") && !it.host.isNullOrBlank() } }.getOrDefault(false)
        } ?: old?.url.orEmpty()
        val next = McpServerConfigEntity(localId, value["name"]?.jsonPrimitive?.contentOrNull ?: old?.name.orEmpty(),
            endpoint, transport, value["enabled"]?.jsonPrimitive?.booleanOrNull ?: old?.enabled ?: true, headers)
        if (next != old) database.mcpConfigDao().insertConfig(next)
    }

    private suspend fun restoreSkill(setting: UserSettingEntity, value: JsonObject) {
        val old = database.skillDao().getInstallation(setting.key)
        val next = SkillInstallationEntity(
            skillId = setting.key, name = value["name"]?.jsonPrimitive?.contentOrNull ?: old?.name.orEmpty(),
            description = value["description"]?.jsonPrimitive?.contentOrNull ?: old?.description.orEmpty(),
            sourceType = value["sourceType"]?.jsonPrimitive?.contentOrNull ?: old?.sourceType.orEmpty(),
            sourceRepository = value["sourceRepository"]?.jsonPrimitive?.contentOrNull?.let(::syncSafeSkillRepository) ?: old?.sourceRepository,
            sourcePath = value["repositoryPath"]?.jsonPrimitive?.contentOrNull?.takeIf {
                !it.startsWith('/') && !it.contains(':') && !it.contains('\\') && it.split('/').none { part -> part == ".." }
            } ?: old?.sourcePath,
            currentHash = value["contentHash"]?.jsonPrimitive?.contentOrNull ?: old?.currentHash.orEmpty(),
            enabled = value["enabled"]?.jsonPrimitive?.booleanOrNull ?: old?.enabled ?: true,
            invocationMode = value["invocationMode"]?.jsonPrimitive?.contentOrNull ?: old?.invocationMode.orEmpty(),
            updateHash = old?.updateHash, createdAt = value["installedAt"]?.jsonPrimitive?.longOrNull ?: old?.createdAt ?: setting.updatedAt,
            updatedAt = setting.updatedAt, lastUsedAt = old?.lastUsedAt, useCount = old?.useCount ?: 0L,
            packageId = value["packageId"]?.jsonPrimitive?.contentOrNull ?: old?.packageId.orEmpty(),
            packageName = value["packageName"]?.jsonPrimitive?.contentOrNull ?: old?.packageName.orEmpty(),
        )
        if (next != old) database.skillDao().upsertInstallation(next)
    }

    private suspend fun decryptedString(setting: UserSettingEntity, value: JsonObject, name: String, pointer: String): String? =
        value[name]?.let { element -> (if (element is JsonPrimitive) element else decryptedJson(setting, element, pointer)) as? JsonPrimitive }?.contentOrNull

    private suspend fun decryptedJson(setting: UserSettingEntity, value: JsonElement, pointer: String): JsonElement? =
        if (value is JsonObject && value.containsKey("\$enc")) {
            // 未解锁仅跳过机密字段，不能把信封当明文解析并阻塞普通数据的拉取。
            if (secrets != null && userId != null) secrets.decryptField(userId, setting.kind, setting.key, pointer, state.readSecretsEpoch().coerceAtLeast(0L), value) else null
        } else value

    override suspend fun pendingBatch(maxItems: Int): List<PendingChangeSnapshot> {
        require(maxItems in 1..500)
        refreshSettingsIfDirty()
        // 若整批都是超限记录，继续取后面的合法条目，不能让坏数据饿死后续历史。
        while (true) {
        val snapshots = ArrayList<PendingChangeSnapshot>(maxItems)
        var advancedPendingQueue = false
        chat.getPendingSyncSessions(maxItems).forEach {
            snapshots += PendingChangeSnapshot(SyncPayloadMapper.session(it), SyncEntity.SESSIONS, it.id, it.updatedAt)
        }
        if (snapshots.size < maxItems) {
            chat.getPendingSyncMessageRows(maxItems - snapshots.size).forEach { row ->
                val message = row.toSyncEntity(converters)
                val change = messageChangeForPush(message, checkNotNull(row.sessionUuid))
                if (change == null) {
                    // 远端已经拥有这条消息的全部可同步补充字段，本地的 PENDING 只是旧版本遗留状态。
                    advancedPendingQueue = chat.markMessageSyncedIfVersion(message.uuid, message.updatedAt) > 0 || advancedPendingQueue
                } else {
                    snapshots += PendingChangeSnapshot(change, SyncEntity.MESSAGES, message.id, message.updatedAt)
                }
            }
        }
        if (snapshots.size < maxItems) memory.getPendingSyncMemories(maxItems - snapshots.size).forEach {
            snapshots += PendingChangeSnapshot(SyncPayloadMapper.memory(it,
                sourceSessionUuid(it.sourceConversationId), sourceMessageUuid(it.sourceMessageId)),
                SyncEntity.MEMORIES, it.id, it.clientModifiedAt)
        }
        if (snapshots.size < maxItems) settings.getPendingUserSettings(maxItems - snapshots.size).forEach { row ->
            if (!row.deleted && row.kind != "crypto_keys") {
                try { SyncContractSanitizer.validate(syncJson.parseToJsonElement(row.value)) }
                catch (_: IllegalArgumentException) {
                    settings.markUserSettingRejectedIfVersion(row.uuid, row.updatedAt)
                    settings.insertSetting(SystemSettingEntity("sync_rejected:user_settings:${row.uuid}", "CONTAINS_SECRET"))
                    advancedPendingQueue = true
                    return@forEach
                }
            }
            snapshots += PendingChangeSnapshot(SyncPayloadMapper.userSetting(row), SyncEntity.USER_SETTINGS, row.uuid, row.updatedAt)
        }
        if (snapshots.size < maxItems) attachments.getPending(maxItems - snapshots.size).forEach {
            snapshots += PendingChangeSnapshot(attachmentChange(it), SyncEntity.ATTACHMENTS, it.id, it.updatedAt)
        }
        // 用序列化后的 UTF-8 字节计数，同时限制总请求和单条消息，不能仅按条数估算。
        val batch = ArrayList<PendingChangeSnapshot>()
        val limit = 1024 * 1024
        val envelopeBytes = """{"changes":[]}""".length // 外壳只有 ASCII，字符数即 UTF-8 字节数。
        var bytes = envelopeBytes
        for (snapshot in snapshots) {
            val size = syncJson.encodeToString(PushChange.serializer(), snapshot.change).toByteArray().size
            // 整条变更已包含 payload，只有整条越界时才需要再次核算正文的精确字节数。
            val oversizedMessage = snapshot.entity == SyncEntity.MESSAGES && size > maxMessagePayloadBytes &&
                snapshot.change.payload.toString().toByteArray().size > maxMessagePayloadBytes
            if (size > limit - envelopeBytes || oversizedMessage) {
                reject(snapshot, "MESSAGE_PAYLOAD_TOO_LARGE")
                advancedPendingQueue = true
                continue
            }
            // 只有相邻记录之间才有逗号；首条刚好装满时必须发出，否则它会永久卡在队首。
            val nextBytes = bytes + size + if (batch.isEmpty()) 0 else 1
            if (nextBytes > limit) break
            batch += snapshot
            bytes = nextBytes
        }
        if (batch.isNotEmpty() || !advancedPendingQueue) return batch
        }
    }

    /**
     * 思考过程和统计字段属于可选补充字段。它们加起来超过服务器上限时，
     * 按顺序从网络 payload 移除，保留本地完整数据和消息正文；后续仍可补传未发送的字段。
     * 若核心正文本身就超限，继续走明确的 MESSAGE_PAYLOAD_TOO_LARGE 拒绝路径。
     */
    private fun fitOversizedMessage(change: PushChange): PushChange {
        var payload = change.payload
        for (field in optionalMessageFieldsForSize) {
            if (!payload.containsKey(field)) continue
            payload = JsonObject(payload.filterKeys { it != field })
            if (payload.toString().toByteArray().size <= maxMessagePayloadBytes) break
        }
        return change.copy(payload = payload)
    }

    /**
     * 构造当前消息真正要发送的变更。
     * 新消息先发送完整核心字段；服务器已有该 UUID 时，只发送远端尚未拥有的补充字段，
     * 这样 reasoning/tokenUsage 等大字段可以单独走 additive merge，不会再次修改正文。
     */
    private suspend fun messageChangeForPush(message: MessageEntity, sessionUuid: String): PushChange? {
        val quoteSources = message.contentParts
            .filterIsInstance<MessageContentPart.QuoteReference>()
            .associate { it.reference.id to (
                sourceSessionUuid(it.reference.sourceConversationId) to sourceMessageUuid(it.reference.sourceMessageId)
                ) }
        val full = SyncPayloadMapper.message(message, sessionUuid) { reference ->
            quoteSources[reference.id] ?: (reference.sourceConversationId to reference.sourceMessageId)
        }
        if (message.deleted) return full
        // 普通短消息不会走归档分支，不必逐条查两次资源标记。
        val oversized = full.payload.toString().toByteArray().size > maxMessagePayloadBytes
        if (oversized && (settings.getValue("sync_resource_source:${message.uuid}") != null ||
                settings.getValue("sync_resource_queued:${message.uuid}") != null)) {
            // 完整内容已通过加密文件持久化。普通消息仅保存稳定索引，绝不截断正文或制造新 UUID。
            return full.copy(payload = JsonObject(full.payload.filterKeys { it in setOf("sessionId", "sender", "timestamp", "name", "outputType", "isError", "modelName", "providerName") }))
        }
        val remoteFields = if (message.everSynced) settings.getValue(remoteMessageFieldsKey(message.uuid))
            ?.split(',')?.filter(String::isNotBlank)?.toSet() else null
        if (remoteFields == null) return if (oversized) fitOversizedMessage(full) else full
        val missing = full.payload.keys.intersect(messageSupplementFields).filterNot(remoteFields::contains).toSet()
        if (missing.isEmpty()) return null
        // 补充字段仍是一条 messages 变更；服务端每次都校验 sessionId，不能省略。
        return full.copy(payload = JsonObject(full.payload.filterKeys { it in missing || it == "sessionId" }))
    }

    private fun remoteMessageFieldsKey(uuid: String): String = "sync_message_fields:$uuid"

    /**
     * 云端任务提交清单：会话、待上云的原消息和刚封存的附件，构造规则与常规推送完全一致（超长消息只发稳定索引，
     * 完整原文在加密归档里）。服务器把它和任务放进同一事务；本机行仍是 PENDING，常规同步随后只会得到 unchanged。
     */
    internal suspend fun submissionChanges(sessionId: String, messageUuids: Collection<String>, attachmentIds: Collection<String>,
        required: String): List<PushChange> {
        val session = checkNotNull(chat.getStoredSession(sessionId)?.takeUnless { it.deleted }) { "会话不存在" }
        val changes = mutableListOf(SyncPayloadMapper.session(session))
        for (uuid in messageUuids) {
            val message = chat.getSyncMessageByUuid(uuid)?.toSyncEntity(converters)?.takeUnless { it.deleted } ?: continue
            val change = messageChangeForPush(message, session.uuid) ?: continue
            // 超限的旧消息交给常规同步报告，不能让它连累本轮提交；本轮问题超限则明确失败。
            if (change.payload.toString().toByteArray().size > maxMessagePayloadBytes) {
                check(uuid != required) { "问题内容超出云端单条上限，请缩短后重发" }
                continue
            }
            changes += change
        }
        for (id in attachmentIds.distinct()) attachments.get(id)?.takeUnless { it.deleted }?.let { changes += attachmentChange(it) }
        return changes
    }

    private suspend fun attachmentChange(value: SyncAttachmentEntity): PushChange {
        val change = SyncPayloadMapper.attachment(value)
        val metadata = settings.getValue("sync_resource_meta:${value.id}")?.let { runCatching { syncJson.parseToJsonElement(it).jsonObject }.getOrNull() }
        val extra = metadata?.filterKeys { it in setOf("role", "resourceDigest", "resourceVersion", "chunkIndex", "chunkCount", "keyVersion", "mediaId", "originalSize", "originalDigest", "resultPath", "compactionId") }.orEmpty()
        return change.copy(payload = JsonObject(change.payload + extra))
    }

    /** 来源记录允许先后乱序到达：cloud: 前缀携带 UUID，不能因为尚未拉到正文丢掉来源。 */
    private suspend fun sourceSessionUuid(id: String?): String? = id?.let {
            chat.getStoredSession(it)?.uuid
            ?: it.takeIf { value -> value.startsWith("cloud:") }?.removePrefix("cloud:")
    }
    private suspend fun sourceMessageUuid(id: String?): String? = id?.let {
        chat.getStoredMessage(it, "")?.uuid ?: it.takeIf { value -> value.startsWith("cloud:") }?.removePrefix("cloud:")
    }

    override suspend fun reservePush(snapshots: List<PendingChangeSnapshot>) {
        chat.reserveUploadingMessages(snapshots.filter { it.entity == SyncEntity.MESSAGES }.map { it.change.id })
    }

    /** 以时间版本和实际白名单内容双重比对；同毫秒写入的新修改也不会被旧响应确认。 */
    private suspend fun stillCurrent(s: PendingChangeSnapshot): Boolean = when (s.entity) {
        SyncEntity.SESSIONS -> chat.getSessionByUuid(s.change.id)?.let {
            it.updatedAt == s.version && SyncPayloadMapper.session(it) == s.change
        } ?: false
        SyncEntity.MESSAGES -> chat.getSyncMessageByUuid(s.change.id)?.let { row ->
            row.updatedAt == s.version && row.sessionUuid != null &&
                messageChangeForPush(row.toSyncEntity(converters), row.sessionUuid) == s.change
        } ?: false
        SyncEntity.MEMORIES -> memory.getByUuid(s.change.id)?.let {
            it.clientModifiedAt == s.version && SyncPayloadMapper.memory(it,
                sourceSessionUuid(it.sourceConversationId), sourceMessageUuid(it.sourceMessageId)) == s.change
        } ?: false
        SyncEntity.USER_SETTINGS -> settings.getUserSettingByUuid(s.change.id)?.let {
            it.updatedAt == s.version && SyncPayloadMapper.userSetting(it) == s.change
        } ?: false
        SyncEntity.ATTACHMENTS -> attachments.get(s.change.id)?.let {
            it.updatedAt == s.version && attachmentChange(it) == s.change
        } ?: false
    }

    override suspend fun applyPush(response: PushResponse, snapshots: List<PendingChangeSnapshot>) = database.withTransaction {
        // 缺结果、重复 index 或陌生 status 属于合同错误：保留待同步，不误标成功。
        require(response.results.size == snapshots.size && response.results.map { it.index }.toSet() == snapshots.indices.toSet())
        response.results.forEach { result ->
            val s = snapshots[result.index]
            require(result.status in setOf("accepted", "ignored", "unchanged", "rejected"))
            if (result.status == "rejected") {
                val code = requireNotNull(result.error).code
                if (code == "session_deleted" && s.entity == SyncEntity.MESSAGES) {
                    chat.discardMessageByUuid(s.change.id)
                    settings.deleteSetting(rejectionKey(s))
                } else if (code == "message_deleted" && s.entity == SyncEntity.ATTACHMENTS) {
                    // 云端父消息已删除，不能把附件当成永久同步失败，也不能重试使它复活。
                    if (stillCurrent(s)) attachments.get(s.change.id)?.let {
                        attachments.upsert(it.copy(deleted = true, syncStatus = SyncStatus.SYNCED))
                        settings.deleteSetting(rejectionKey(s))
                    }
                } else if (code == "FILE_NOT_READY" && (s.entity == SyncEntity.ATTACHMENTS || s.entity == SyncEntity.USER_SETTINGS)) {
                    // 暂停旧引用，交给资源阶段按内容重新协商；直接保留 PENDING 会在本轮反复提交同一个失效 fileId。
                    // 拒绝证据一直保留到新引用真正获 ACK，也覆盖升级前已落为 LOCAL_ONLY 的记录。
                    reject(s, code)
                } else if (code == "SECRETS_EPOCH_MISMATCH") {
                    // 保留 PENDING，下一轮先 pull 最新密钥代次或重新计算可选字段后再试。
                    // 这类错误不能进入永久失败列表，也不能让有效变更被整批阻塞。
                    settings.deleteSetting(rejectionKey(s))
                } else reject(s, code)
                return@forEach
            }
            require(result.id == s.change.id && result.entity == s.change.entity && result.serverSeq != null)
            val unchanged = stillCurrent(s)
            if (s.entity == SyncEntity.USER_SETTINGS && result.canonicalId != null) {
                validateUuid(result.canonicalId)
                settings.getUserSettingByUuid(s.change.id)?.let {
                    // canonical_id 必须采用，即使内容已经有新修改；新内容保持 PENDING。
                    settings.upsertUserSettings(listOf(it.copy(uuid = result.canonicalId)))
                }
            }
            if (unchanged) when (s.entity) {
                SyncEntity.SESSIONS -> chat.markSessionSyncedIfVersion(s.change.id, s.version)
                SyncEntity.MESSAGES -> chat.markMessageSyncedIfVersion(s.change.id, s.version)
                SyncEntity.MEMORIES -> memory.markSyncedIfVersion(s.change.id, s.version)
                SyncEntity.USER_SETTINGS -> settings.markUserSettingSyncedIfVersion(result.canonicalId ?: s.change.id, s.version)
                // ignored 不是引用确认：暂停此旧版本，随后从零回拉权威记录，不能反复提交或提前收尾。
                SyncEntity.ATTACHMENTS -> if (result.status == "ignored") attachments.markRejectedIfVersion(s.change.id, s.version)
                    else attachments.markSyncedIfVersion(s.change.id, s.version)
            }
            if (unchanged && result.status == "ignored" && s.entity != SyncEntity.MESSAGES) {
                // 首次 pull 可能因本地 PENDING 而暂存了更旧的远端版本；服务器判旧写入
                // ignored 后不会分配新序号，必须重放权威结果，否则两台会永远各显示各的。
                settings.deleteSetting(SyncStateStore.KEY_CURSOR)
            }
            // 旧 ACK 或 ignored 不能清除当前版本的引用错误；权威 pull 再对账。
            if (unchanged && result.status != "ignored") settings.deleteSetting(rejectionKey(s))
        }
    }

    private suspend fun reject(snapshot: PendingChangeSnapshot, code: String) = database.withTransaction {
        if (!stillCurrent(snapshot)) return@withTransaction
        when (snapshot.entity) {
            SyncEntity.SESSIONS -> chat.markSessionRejectedIfVersion(snapshot.change.id, snapshot.version)
            SyncEntity.MESSAGES -> chat.markMessageRejectedIfVersion(snapshot.change.id, snapshot.version)
            SyncEntity.MEMORIES -> memory.markRejectedIfVersion(snapshot.change.id, snapshot.version)
            SyncEntity.USER_SETTINGS -> settings.markUserSettingRejectedIfVersion(snapshot.change.id, snapshot.version)
            SyncEntity.ATTACHMENTS -> attachments.markRejectedIfVersion(snapshot.change.id, snapshot.version)
        }
        settings.insertSetting(SystemSettingEntity(rejectionKey(snapshot), code))
    }

    /** 升级时也处理旧失败附件；仍存活的附件错误保留，不能掩盖实际传输失败。 */
    private suspend fun retireDeletedParentAttachments() = database.withTransaction {
        attachments.retireDeletedParentAttachments()
        // 配置已被云端删除（或记录已不存在）后，没有东西可再上传；旧的“未能同步”提示留着只会永远挂在账号页。
        settings.getByPrefix("sync_rejected:user_settings:").forEach { failure ->
            val row = settings.getUserSettingByUuid(failure.key.removePrefix("sync_rejected:user_settings:"))
            if (row == null || (row.deleted && row.syncStatus == SyncStatus.SYNCED)) settings.deleteSetting(failure.key)
        }
        settings.getByPrefix("sync_rejected:attachments:").forEach { failure ->
            if (attachments.get(failure.key.removePrefix("sync_rejected:attachments:"))?.deleted == true) {
                settings.deleteSetting(failure.key)
            }
        }
    }

    /** 一页记录和 next_cursor 原子提交；任何写入失败都不推进游标，不静默丢弃数据。 */
    override suspend fun applyPullPage(response: PullResponse) {
      if (response.changes.isEmpty()) {
          // 空页不写任何业务或配置记录，不会覆盖本地修改；仅在游标或代次变化时原子落盘。
          database.withTransaction {
              if (state.readCursor() != SyncCursorState(response.nextCursor, response.epoch)) {
                  val cleanBeforeCursor = settings.connectionChanges() == lastProjectedChanges
                  state.saveCursor(response.nextCursor, response.epoch)
                  // 仅保存游标/代次不会改变配置源表，保持投影干净标记以免紧随其后的 pendingBatch 重复全量投影。
                  if (cleanBeforeCursor) lastProjectedChanges = settings.connectionChanges()
              }
          }
          return
      }
      // 消息可能先于会话到达并创建占位会话，仍需解析置顶、分组和模型引用；纯附件或记忆中间页不碰配置，末页仍封存本机修改。
      val affectsSettings = response.changes.any { it.entity == "sessions" || it.entity == "messages" || it.entity == "user_settings" }
      if (affectsSettings || !response.hasMore) preparePullPage()
      database.withTransaction {
        response.changes.sortedBy { it.serverSeq }.forEach { record ->
            validateUuid(record.id)
            require(record.serverSeq > 0)
            when (record.entity) {
                "sessions" -> applySession(record)
                "messages" -> applyMessage(record)
                "memories" -> applyMemory(record)
                "user_settings" -> applyUserSetting(record)
                "attachments" -> applyAttachment(record)
                else -> error("未知同步实体")
            }
        }
        if (affectsSettings) {
            restoreSettingReferences(state.readSecretsEpoch().coerceAtLeast(0L), chat.getAllSessions(null).associateBy { it.uuid })
        }
        state.saveCursor(response.nextCursor, response.epoch)
      }
      SyncLocalChanges.notifyChanged()
    }

    /** 服务端裁剪未来时间；本地比较也用服务端 updated_at 作为上限，不能用设备当前时间。 */
    private fun modified(record: SyncRecord): Long {
        val value = SyncPayloadMapper.long(record.payload, "clientModifiedAt")
        require(value in 0..9007199254740991L)
        return record.updatedAt?.let { minOf(value, Instant.parse(it).toEpochMilli()) } ?: value
    }

    private suspend fun applySession(record: SyncRecord) {
        val old = chat.getSessionByUuid(record.id)
        val version = modified(record)
        if (old?.deleted == true && !record.deleted) return
        // 删除会话是不可逆事实，无论本地改标题的时间都必须清理消息。
        if (!record.deleted && old?.syncStatus == SyncStatus.PENDING && old.updatedAt > version) return
        val candidate = ChatSessionEntity(
            id = old?.id ?: "cloud:${record.id}",
            creationTimestamp = SyncPayloadMapper.long(record.payload, "creationTimestamp", old?.creationTimestamp ?: 0),
            lastModifiedTimestamp = SyncPayloadMapper.long(record.payload, "lastModifiedTimestamp", old?.lastModifiedTimestamp ?: version),
            isImageGeneration = SyncPayloadMapper.boolean(record.payload, "isImageGeneration"),
            title = if (record.payload.containsKey("title")) SyncPayloadMapper.string(record.payload, "title") else old?.title,
            uuid = record.id, updatedAt = version, deleted = record.deleted, syncStatus = SyncStatus.SYNCED,
        )
        if (old == null) {
            chat.insertRemoteSession(candidate)
            // IGNORE 不代表成功；旧库主键冲突时必须回滚整页，不能带着缺行推进游标。
            check(chat.getSessionByUuid(record.id) != null) { "SYNC_SESSION_IDENTITY_CONFLICT" }
        } else chat.updateRemoteSession(candidate)
        if (record.deleted) {
            chat.deletePendingMessagesForConversation(candidate.id)
            chat.deleteDrafts(candidate.id, chat.getDrafts(candidate.id).map { it.message.id })
            chat.deleteAgentDataForSession(candidate.id)
            chat.deleteMessagesForRemoteDeletedSession(candidate.id)
        }
    }

    private suspend fun applyMessage(record: SyncRecord) {
        if (record.deleted) {
            chat.markRemoteMessageDeleted(record.id)
            // 没有内容的墓碑也必须保留，避免乱序重放把消息复活。
            settings.insertSetting(SystemSettingEntity("sync_message_deleted:${record.id}", "true"))
            return
        }
        if (settings.getValue("sync_message_deleted:${record.id}") != null) return
        val sessionUuid = requireNotNull(SyncPayloadMapper.string(record.payload, "sessionId"))
        validateUuid(sessionUuid)
        val timestamp = SyncPayloadMapper.long(record.payload, "timestamp")
        val session = chat.getSessionByUuid(sessionUuid) ?: ChatSessionEntity(
            id = "cloud:$sessionUuid", creationTimestamp = timestamp, lastModifiedTimestamp = timestamp,
            isImageGeneration = false, uuid = sessionUuid, updatedAt = 0, syncStatus = SyncStatus.SYNCED,
        ).also {
            chat.insertRemoteSession(it)
            check(chat.getSessionByUuid(sessionUuid) != null) { "SYNC_SESSION_IDENTITY_CONFLICT" }
        }
        if (session.deleted) return
        val sender = Sender.valueOf(requireNotNull(SyncPayloadMapper.string(record.payload, "sender")))
        require(sender in setOf(Sender.User, Sender.AI, Sender.System, Sender.Tool))
        fun <T> optional(name: String, serializer: kotlinx.serialization.KSerializer<T>): T? =
            record.payload[name]?.let { runCatching { syncJson.decodeFromJsonElement(serializer, it) }.getOrNull() }
        val draft = chat.getDraftByUuid(record.id)?.message
        if (draft != null) check(draft.sessionId == session.id && draft.sender == sender) { "SYNC_MESSAGE_IDENTITY_CONFLICT" }
        val localId = draft?.id ?: "cloud:${record.id}"
        // 简版记录里的显示片段：文字按下标引用正文，工具只是占位。
        val displayTrace = record.payload["displaySegments"]?.jsonArray?.mapIndexedNotNull { index, segment ->
                val part = segment.jsonObject
                val type = part["type"]?.jsonPrimitive?.contentOrNull
                if (type == "tool") {
                    // 工具占位：只有名称、状态和时间；完整参数与结果等归档恢复后再替换。
                    val name = part["tool"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val base = com.android.everytalk.data.DataClass.executionToolStep("sync:${record.id}:$index", name.ifBlank { "tool" }, JsonObject(emptyMap()), "")
                    val startedAt = part["startedAt"]?.jsonPrimitive?.longOrNull
                    val finishedAt = part["finishedAt"]?.jsonPrimitive?.longOrNull
                    val step = base.copy(
                        type = part["stepType"]?.jsonPrimitive?.contentOrNull
                            ?.let { runCatching { com.android.everytalk.data.DataClass.ExecutionStepType.valueOf(it) }.getOrNull() } ?: base.type,
                        labels = emptyList(), toolName = name.ifBlank { null },
                        started = part["started"]?.jsonPrimitive?.booleanOrNull ?: true,
                        completed = part["completed"]?.jsonPrimitive?.booleanOrNull ?: (finishedAt != null),
                        isError = part["isError"]?.jsonPrimitive?.booleanOrNull ?: false,
                        durationMs = part["durationMs"]?.jsonPrimitive?.longOrNull
                            ?: if (startedAt != null && finishedAt != null) (finishedAt - startedAt).coerceAtLeast(0) else null,
                    )
                    return@mapIndexedNotNull ExecutionTraceEvent.Tool(step, startedAt, finishedAt)
                }
                val source = SyncPayloadMapper.string(record.payload, if (type == "reasoning") "reasoning" else "text").orEmpty()
                val start = part["startUtf16"]?.jsonPrimitive?.intOrNull
                val length = part["lengthUtf16"]?.jsonPrimitive?.intOrNull
                // 兼容旧版完整 text；引用按 Android 字符串的 UTF-16 下标校验，先减后比避免溢出。
                val text = part["text"]?.jsonPrimitive?.contentOrNull ?: if (start != null && length != null &&
                    start in 0..source.length && length >= 0 && length <= source.length - start) source.substring(start, start + length)
                    else return@mapIndexedNotNull null
                when (type) {
                    "content" -> ExecutionTraceEvent.Content(text)
                    "reasoning" -> ExecutionTraceEvent.Reasoning(text)
                    else -> null
                }
            }.orEmpty()
        val message = Message(
            id = localId, text = SyncPayloadMapper.string(record.payload, "text").orEmpty(), sender = sender,
            reasoning = SyncPayloadMapper.string(record.payload, "reasoning"), contentStarted = true,
            isError = SyncPayloadMapper.boolean(record.payload, "isError"), name = SyncPayloadMapper.string(record.payload, "name"),
            timestamp = timestamp, outputType = SyncPayloadMapper.string(record.payload, "outputType") ?: "general",
            modelName = SyncPayloadMapper.string(record.payload, "modelName"), providerName = SyncPayloadMapper.string(record.payload, "providerName"),
            tokenUsage = optional("tokenUsage", TokenUsage.serializer()),
            contextUsageSnapshot = optional("contextUsageSnapshot", ContextUsageSnapshot.serializer())?.copy(messageId = localId),
            executionFinishedAt = record.payload["executionFinishedAt"]?.jsonPrimitive?.longOrNull,
            enabledToolIds = record.payload["enabledToolIds"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty(),
            contentParts = (record.payload["bodySegments"] as? JsonArray)?.mapNotNull { part ->
                val item = part as? JsonObject ?: return@mapNotNull null
                when (item["type"]?.jsonPrimitive?.contentOrNull) {
                    "text" -> MessageContentPart.Text(item["text"]?.jsonPrimitive?.contentOrNull.orEmpty())
                    "skill" -> {
                        val skillId = item["skillId"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                        MessageContentPart.SkillReference(MessageSkillReference(skillId,
                            item["displayName"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                            item["sourceType"]?.jsonPrimitive?.contentOrNull?.let { runCatching { SkillSourceType.valueOf(it) }.getOrNull() } ?: SkillSourceType.LOCAL_IMPORT,
                            contentHash = item["contentHash"]?.jsonPrimitive?.contentOrNull.orEmpty()))
                    }
                    "quote" -> {
                        val quotedText = item["quotedText"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                        // 来源用同步 UUID 传输；本机先按 UUID 换成真实 ID，还没到就留着 cloud:UUID 等它到达。
                        MessageContentPart.QuoteReference(MessageQuoteReference(
                            id = item["id"]?.jsonPrimitive?.contentOrNull ?: java.util.UUID.randomUUID().toString(),
                            sourceConversationId = item["sourceConversationId"]?.jsonPrimitive?.contentOrNull
                                ?.let { chat.resolveLocalSessionReference(it) }.orEmpty(),
                            sourceMessageId = item["sourceMessageId"]?.jsonPrimitive?.contentOrNull
                                ?.let { chat.resolveLocalMessageReference(it) }.orEmpty(),
                            quotedText = quotedText,
                            sourceQuestion = item["sourceQuestion"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        ))
                    }
                    else -> null
                }
            }.orEmpty(),
            executionTrace = displayTrace, executionSteps = displayTrace.filterIsInstance<ExecutionTraceEvent.Tool>().map { it.step },
            conversationId = session.id,
        ).toEntity(session.id).copy(uuid = record.id, updatedAt = timestamp, syncStatus = SyncStatus.SYNCED, everSynced = true)
        val remoteFieldsBefore = settings.getValue(remoteMessageFieldsKey(record.id))
            ?.split(',')?.filter(String::isNotBlank)?.toSet().orEmpty()
        // 旧版保存时把 cloud:<uuid> 重新哈希出新 UUID 且尚未上传：归还服务器身份，否则这条记录永远插不进来。
        chat.restoreRemoteMessageUuid(localId,
            java.util.UUID.nameUUIDFromBytes("EveryTalk:messages:$localId".toByteArray(Charsets.UTF_8)).toString(), record.id)
        val old = chat.getMessageByUuid(record.id)
        if (old == null) {
            chat.insertRemoteMessage(message)
            check(chat.getSyncMessageByUuid(record.id) != null) { "SYNC_MESSAGE_IDENTITY_CONFLICT" }
            // 正式记录已继承同一身份，草稿不能再被 UNION 当作第二条回复读出。
            if (draft != null) chat.deleteDrafts(session.id, listOf(draft.id))
        } else {
            // 补充合并只填缺失字段。旧版留下的云端空白占位允许用服务器正文补齐，
            // 但不能覆盖本机原件、待上传编辑或已恢复的完整归档。
            // 服务器只允许“截断回复补全”这一种正文变化：远端正文以本机已同步正文为前缀且更长时采用远端。
            val extended = old.syncStatus == SyncStatus.SYNCED && old.text.isNotEmpty() && message.sender == old.sender &&
                message.timestamp == old.timestamp && message.text.length > old.text.length && message.text.startsWith(old.text) &&
                message.reasoning.orEmpty().startsWith(old.reasoning.orEmpty())
            // 先到的简版只有文字片段，后来的简版带了工具占位：完整归档恢复前可以换成带占位的版本，恢复后永远以归档为准。
            val upgradeTrace = old.executionTrace.none { it is ExecutionTraceEvent.Tool } && message.executionTrace.any { it is ExecutionTraceEvent.Tool } &&
                settings.getValue("sync_resource_restored:${old.uuid}") == null
            val base = old.copy(
                text = if (old.id.startsWith("cloud:") && old.syncStatus == SyncStatus.SYNCED && old.text.isEmpty() &&
                    settings.getValue("sync_resource_restored:${old.uuid}") == null) message.text else old.text,
                reasoning = old.reasoning ?: message.reasoning,
                tokenUsage = old.tokenUsage ?: message.tokenUsage,
                contextUsageSnapshot = old.contextUsageSnapshot ?: message.contextUsageSnapshot?.copy(messageId = old.id),
                executionFinishedAt = old.executionFinishedAt ?: message.executionFinishedAt,
                enabledToolIds = old.enabledToolIds.ifEmpty { message.enabledToolIds },
                executionTrace = if (upgradeTrace) message.executionTrace else old.executionTrace.ifEmpty { message.executionTrace },
                executionSteps = if (upgradeTrace) message.executionSteps else old.executionSteps.ifEmpty { message.executionSteps },
                contentParts = if (old.contentParts.any { it is MessageContentPart.SkillReference }) old.contentParts
                    else message.contentParts.ifEmpty { old.contentParts },
            )
            val supplemented = if (extended) base.copy(
                text = message.text, reasoning = message.reasoning ?: old.reasoning,
                executionTrace = message.executionTrace.ifEmpty { old.executionTrace },
                parts = listOf(com.android.everytalk.ui.components.MarkdownPart.Text(id = "text_0", content = message.text)),
            ) else base
            if (supplemented != old) chat.writeMessages(listOf(supplemented.toMessage().toEntity(old.sessionId).copy(
                uuid = old.uuid, updatedAt = old.updatedAt, deleted = old.deleted,
                syncStatus = old.syncStatus, everSynced = old.everSynced,
            )))
            // 旧版已标记同步、实际却没有上传的文字/统计，在重放时按补充合并重新入队。
            // 仅补服务器没有的字段；已有字段不一致时不自动重传，避免触发不可变冲突。
            val outgoing = SyncPayloadMapper.message(supplemented, sessionUuid).payload
            val supplementalFields = messageSupplementFields
            if (!old.deleted && old.syncStatus == SyncStatus.SYNCED &&
                supplementalFields.any { outgoing.containsKey(it) && it !in remoteFieldsBefore && it !in record.payload } &&
                // 已有补充字段不会再发送；旧版完整片段与新版位置引用的表示差异不能阻塞其他缺失字段。
                outgoing.filterKeys { it !in supplementalFields }.all { (name, value) -> !record.payload.containsKey(name) || syncSettingValuesEqual(value, record.payload.getValue(name)) }) {
                chat.markMessagePendingByUuid(record.id)
            }
        }
        val remoteFields = (remoteFieldsBefore + record.payload.keys).toList().sorted()
        settings.insertSetting(SystemSettingEntity(remoteMessageFieldsKey(record.id), remoteFields.joinToString(",")))
    }

    /**
     * 其他设备生成的会话记忆。键是会话 uuid，落到本机对应的会话 ID；会话还没拉到时用
     * 与 applySession 相同的 "cloud:<uuid>" ID，会话到达后自然对上。
     */
    private suspend fun restoreMemoryDocument(
        key: String, value: JsonObject, sessions: Map<String, ChatSessionEntity> = emptyMap(),
        documents: Map<String, MemoryDocumentEntity> = emptyMap(),
    ) {
        validateUuid(key)
        val id = sessions[key]?.id ?: chat.getSessionByUuid(key)?.id ?: "cloud:$key"
        val generatedAt = value["generatedAt"]?.jsonPrimitive?.longOrNull ?: return
        val old = documents[id] ?: memory.getDocument(id)
        // 本机刚生成的更新版本不被较旧的云端快照覆盖。
        if (old != null && old.generatedAt > generatedAt) return
        val next = MemoryDocumentEntity(
            id = id, kind = com.android.everytalk.data.database.entities.MemoryDocumentEntity.KIND_CONVERSATION,
            title = value["title"]?.jsonPrimitive?.contentOrNull.orEmpty().take(120),
            content = com.android.everytalk.data.memory.MemoryPolicy.redact(value["content"]?.jsonPrimitive?.contentOrNull.orEmpty()),
            sourceUpdatedAt = value["sourceUpdatedAt"]?.jsonPrimitive?.longOrNull ?: 0L,
            generatedAt = generatedAt,
        )
        if (next != old) memory.upsertDocument(next)
    }

    private suspend fun applyMemory(record: SyncRecord) {
        val old = memory.getByUuid(record.id)
        val version = modified(record)
        if (old?.deleted == true && !record.deleted) return
        if (!record.deleted && old?.syncStatus == SyncStatus.PENDING && old.clientModifiedAt > version) return
        val candidate = MemoryEntity(
            id = old?.id ?: "cloud:${record.id}",
            category = SyncPayloadMapper.string(record.payload, "category") ?: old?.category.orEmpty(),
            content = SyncPayloadMapper.string(record.payload, "content") ?: old?.content.orEmpty(),
            origin = SyncPayloadMapper.string(record.payload, "origin") ?: old?.origin.orEmpty(),
            sourceConversationId = SyncPayloadMapper.string(record.payload, "sourceConversationId")?.let { validateUuid(it); chat.getSessionByUuid(it)?.id ?: "cloud:$it" },
            sourceMessageId = SyncPayloadMapper.string(record.payload, "sourceMessageId")?.let { validateUuid(it); chat.getMessageByUuid(it)?.id ?: "cloud:$it" },
            createdAt = SyncPayloadMapper.long(record.payload, "createdAt", old?.createdAt ?: version),
            updatedAt = version, enabled = SyncPayloadMapper.boolean(record.payload, "enabled", old?.enabled ?: true),
            uuid = record.id, syncUpdatedAt = version, deleted = record.deleted, syncStatus = SyncStatus.SYNCED,
        )
        if (old == null) memory.insertRemote(candidate) else memory.updateRemote(candidate)
    }

    private suspend fun applyUserSetting(record: SyncRecord) {
        val kind = requireNotNull(SyncPayloadMapper.string(record.payload, "kind"))
        val key = requireNotNull(SyncPayloadMapper.string(record.payload, "key"))
        require(kind in REGISTERED_SETTING_KINDS && key.toByteArray().size in 1..1024)
        val old = settings.getUserSetting(kind, key)
        val version = modified(record)
        // 已同步的本地删除也是事实。旧的非删除快照不能把它复活；只有更晚的
        // 客户端修改版本才允许重新创建同一个配置。
        if (old?.deleted == true && !record.deleted && old.updatedAt >= version) {
            if (kind == "computers") {
                // 兼容墓碑写入后进程在删除业务行前被杀的窗口；旧云端快照到达时
                // 也必须把残留业务行清掉，不能只保护 user_settings 墓碑。
                database.computerDao().deleteComputer(
                    old.value.let { runCatching { syncJson.parseToJsonElement(it).jsonObject["localId"]?.jsonPrimitive?.contentOrNull }.getOrNull() }
                        ?: key,
                )
            }
            settings.upsertUserSettings(listOf(old.copy(uuid = record.id)))
            return
        }
        val localRejection = old?.let { settings.getValue("sync_rejected:user_settings:${it.uuid}") }
        val protectedLocal = !record.deleted && old?.deleted == false && old.syncStatus == SyncStatus.LOCAL_ONLY && (
            localRejection in setOf("CONTAINS_SECRET", "FORBIDDEN_FIELD_NAME", "INVALID_ENVELOPE", "ACCOUNT_KEY_UNAVAILABLE", "CREDENTIAL_DECRYPTION_FAILED") ||
                (localRejection == "FILE_NOT_READY" && old.updatedAt > version))
        val local = old
        if (local != null && (protectedLocal || (local.syncStatus == SyncStatus.PENDING && local.updatedAt > version))) {
            // 等账号钥恢复后先修复本机内容；旧云端记录不能抢先覆盖待救的配置。
            settings.upsertUserSettings(listOf(local.copy(uuid = record.id, updatedAt = if (protectedLocal) maxOf(local.updatedAt, version + 1) else local.updatedAt)))
            if (local.uuid != record.id) localRejection?.let { code ->
                // canonical UUID 归并后拒绝标记必须跟着走，否则待修复保护会丢失。
                settings.insertSetting(SystemSettingEntity("sync_rejected:user_settings:${record.id}", code))
                settings.deleteSetting("sync_rejected:user_settings:${local.uuid}")
            }
            return
        }
        val value = if (record.deleted) "{}" else requireNotNull(record.payload["value"]).toString()
        val setting = UserSettingEntity(
            kind, key, value, record.id, version, record.deleted, SyncStatus.SYNCED,
        )
        settings.upsertUserSettings(listOf(setting))
        // 通过版本保护的权威引用也能确认丢失的 ACK；旧 UUID 归并时同步清理对应失败。
        listOfNotNull(old?.uuid, record.id).distinct().forEach { id ->
            if (settings.getValue("sync_rejected:user_settings:$id") == "FILE_NOT_READY") {
                settings.deleteSetting("sync_rejected:user_settings:$id")
            }
        }
        // 普通配置必须在拉取时生效，不能等待用户进入已取消的同步密码流程。
        if (!record.deleted) restoreSetting(setting, state.readSecretsEpoch().coerceAtLeast(0L)) else {
            when (kind) {
                "api_configs" -> {
                    val builtin = database.apiConfigDao().getConfig(key, true)?.toApiConfig()?.isBuiltinModel() == true
                    if (!builtin) database.apiConfigDao().deleteConfigById(key)
                }
                "voice_configs" -> database.voiceConfigDao().deleteById(key)
                // 下面三类的本机数据存在键值设置里。墓碑到达时不清掉，下一次投影会把残留数据
                // 当成新修改重新上传，删除就会在所有设备上复活。
                "web_search_configs" -> settings.getValue("external_web_search_configs")?.let { raw ->
                    runCatching { syncJson.decodeFromString<List<ExternalWebSearchProviderConfig>>(raw) }.getOrNull()
                }?.let { rows ->
                    settings.insertSetting(SystemSettingEntity("external_web_search_configs",
                        syncJson.encodeToString(rows.filterNot { it.providerId == key })))
                }
                "voice_custom_models" -> key.split(':', limit = 2).takeIf { it.size == 2 }?.let { (kindPart, platform) ->
                    settings.deleteSetting("custom_models_${kindPart}_$platform")
                }
                "voice_llm_platforms" -> settings.deleteSetting("voice_llm_platform:$key")
                "mcp_servers" -> database.mcpConfigDao().deleteConfigById(
                    old?.value?.let { runCatching { syncJson.parseToJsonElement(it).jsonObject["localId"]?.jsonPrimitive?.contentOrNull }.getOrNull() } ?: key)
                "skills" -> database.skillDao().delete(key)
                // 会话记忆按会话 uuid 同步；本机 ID 不同，删除时同样换算。
                "memory_documents" -> if (runCatching { validateUuid(key) }.isSuccess)
                    memory.deleteDocument(chat.getSessionByUuid(key)?.id ?: "cloud:$key")
                // computers 是业务表，不是只读的设置投影。云端墓碑到达后必须删除
                // 本地实体；其外键会继续清理工作区、会话绑定和连接相关索引。
                "computers" -> database.computerDao().deleteComputer(
                    old?.value?.let { runCatching { syncJson.parseToJsonElement(it).jsonObject["localId"]?.jsonPrimitive?.contentOrNull }.getOrNull() }
                        ?: key,
                )
            }
        }
        if (record.deleted && kind == UserSettingKind.CONVERSATION_GROUPS) settings.deleteConversationGroup(key)
    }

    /** 每页完成后重建展示投影，解决设置先于会话到达；不调用本地保存逻辑。 */
    private suspend fun projectSettings(sessions: Map<String, ChatSessionEntity>, epoch: Long) {
        val byId = sessions.values.associateBy { it.id }
        val allSettings = settings.getUserSettingsByKinds(listOf("pinned_items", "group_members", "conversation_groups"))
        val synced = allSettings.filterNot { it.deleted }
        val textPinned = synced.filter { it.kind == "pinned_items" }.mapNotNull {
            sessions[it.key]?.id
        }
        // 墓碑同样是权威记录，不能把 cloud: 开头的旧置顶重新加回来。
        val pinKeys = allSettings.filter { it.kind == "pinned_items" }.mapTo(hashSetOf()) { it.key }
        val previousPins = settings.getPinnedIds(false)
        val localPins = previousPins.filter { id -> byId[id]?.let { it.uuid !in pinKeys } == true }
        val pins = (textPinned + localPins).toSet()
        if (pins != previousPins.toSet()) settings.replacePinnedItems(false, pins.map { PinnedItemEntity(it, false) })
        val memberKeys = allSettings.filter { it.kind == "group_members" }.mapTo(hashSetOf()) { it.key }
        val previousGroups = settings.getConversationGroups()
        val localGroups = previousGroups.map { group ->
            val encoded = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(group.groupName.toByteArray(Charsets.UTF_8))
            // 分组内新建的会话在首条消息前只有临时编号、尚未落库；不能当作失效成员删掉，
            // 否则首次保存迁移编号时找不到归属，会话会掉到普通列表。
            group.copy(conversationIds = group.conversationIds.filter { id ->
                byId[id]?.let { it.isImageGeneration || "$encoded.${it.uuid}" !in memberKeys } ?: (chat.getStoredSession(id) == null)
            })
        }
        val legacyGroups = synced.filter { it.kind == "conversation_groups" }.mapNotNull { setting ->
            val rawIds = runCatching { syncJson.parseToJsonElement(setting.value) }.getOrNull()
            val uuids = when (rawIds) {
                is JsonArray -> rawIds.mapNotNull { it.jsonPrimitive.contentOrNull }
                is JsonObject -> rawIds["conversationIds"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
                else -> emptyList()
            }
            val ids = uuids.mapNotNull { uuid -> sessions[uuid]?.id }
            if (ids.isEmpty() && uuids.isNotEmpty()) null
            else ConversationGroupEntity(setting.key, ids)
        }
        val grouped = synced.filter { it.kind == "group_members" }.mapNotNull { setting ->
            val value = decodedSetting(setting, epoch) ?: return@mapNotNull null
            val conversationUuid = value["conversationId"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val localId = sessions[conversationUuid]?.id ?: return@mapNotNull null
            setting.key.substringBeforeLast('.').let { encoded ->
                runCatching { String(java.util.Base64.getUrlDecoder().decode(encoded)) to localId }.getOrNull()
            }
        }.groupBy({ it.first }, { it.second })
        val nextGroups = (localGroups + legacyGroups + grouped.map { (name, ids) ->
            ConversationGroupEntity(name, ids.distinct())
        }).groupBy { it.groupName }.map { (name, groups) ->
            ConversationGroupEntity(name, groups.flatMap { it.conversationIds }.distinct())
        }
        if (nextGroups != previousGroups) settings.replaceConversationGroups(nextGroups)
    }

    private fun rejectionKey(snapshot: PendingChangeSnapshot) = "sync_rejected:${snapshot.change.entity}:${snapshot.change.id}"
    private fun validateUuid(id: String) { require(UUID.fromString(id).toString() == id.lowercase()) }

    private suspend fun applyAttachment(record: SyncRecord) {
        val old = attachments.get(record.id)
        val oldMetadata = settings.getValue("sync_resource_meta:${record.id}")
        if (record.deleted) {
            if (old?.deleted != true || oldMetadata != null) invalidateResourceRestore(old?.messageId)
            settings.deleteSetting("sync_resource_meta:${record.id}")
            attachments.upsert(
                (old ?: SyncAttachmentEntity(record.id, "", "", "", "application/octet-stream", 1, "0".repeat(64), kind = "file"))
                    .copy(deleted = true, syncStatus = SyncStatus.SYNCED),
            )
            settings.deleteSetting("sync_rejected:attachments:${record.id}")
            return
        }
        if (old?.deleted == true) return
        val payload = record.payload
        // 文件重协商期间晚到的旧快照不能覆盖新 fileId；墓碑仍由上面的分支优先应用。
        if (old?.syncStatus == SyncStatus.PENDING && old.updatedAt > modified(record)) return
        val sessionId = requireNotNull(SyncPayloadMapper.string(payload, "sessionId"))
        val messageId = requireNotNull(SyncPayloadMapper.string(payload, "messageId"))
        validateUuid(sessionId); validateUuid(messageId)
        val size = SyncPayloadMapper.long(payload, "size")
        val sha256 = requireNotNull(SyncPayloadMapper.string(payload, "sha256"))
        require(size >= 1 && sha256.matches(Regex("[0-9a-f]{64}")))
        val incoming = SyncAttachmentEntity(
            id = record.id,
            sessionId = sessionId,
            messageId = messageId,
            name = SyncPayloadMapper.string(payload, "name").orEmpty(),
            mime = SyncPayloadMapper.string(payload, "mime").orEmpty(),
            size = size,
            sha256 = sha256,
            fileId = payload["fileId"]?.jsonPrimitive?.contentOrNull,
            kind = SyncPayloadMapper.string(payload, "kind") ?: "file",
            position = SyncPayloadMapper.long(payload, "position").toInt().coerceAtLeast(0),
            updatedAt = modified(record),
            syncStatus = SyncStatus.SYNCED,
        )
        // 重放时优先比较原始 JSON；只有字段顺序等格式变化才需要解析。元数据和附件仍与游标一起提交。
        val raw = payload.toString()
        val metadataChanged = oldMetadata != raw && (oldMetadata == null ||
            runCatching { syncJson.parseToJsonElement(oldMetadata) != payload }.getOrDefault(true))
        if (metadataChanged) settings.insertSetting(SystemSettingEntity("sync_resource_meta:${record.id}", raw))
        if (incoming != old || metadataChanged) invalidateResourceRestore(old?.messageId, messageId)
        if (incoming != old) attachments.upsert(incoming)
        // 到达这里的权威记录已通过版本保护，且对应云端实际接受的引用；也可确认丢失的 ACK。
        if (settings.getValue("sync_rejected:attachments:${record.id}") == "FILE_NOT_READY") {
            settings.deleteSetting("sync_rejected:attachments:${record.id}")
        }
    }

    /** 权威资源实际变化才使缓存失效；时间相同或非最大行更新也不能漏下新归档。与游标同事务提交。 */
    private suspend fun invalidateResourceRestore(vararg messageIds: String?) {
        messageIds.filterNotNull().filter(String::isNotBlank).distinct().forEach { id ->
            settings.deleteSetting("sync_resource_received:$id")
            settings.deleteSetting("sync_resource_receive_failed:$id")
        }
        if (userId != null) settings.deleteSetting("sync_resource_restore_stamp:$userId")
        else settings.deleteByPrefix("sync_resource_restore_stamp:")
    }

    private companion object {
        val REGISTERED_SETTING_KINDS = setOf(
            "api_configs", "selected_models", "web_search_configs", "voice_configs",
            "voice_llm_platforms", "voice_custom_models", "mcp_servers", "skills",
            "skill_variables", "computers", "computer_workspaces", "conversation_settings",
            "memory_switches", "group_members", "pinned_items", "crypto_keys", "memory_documents",
            "conversation_groups", // 仅兼容未发布的旧本地数据，新的记录使用 group_members。
        )
    }
}

