package com.android.everytalk.data.sync

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.android.everytalk.data.DataClass.Message
import com.android.everytalk.data.DataClass.ExecutionTraceEvent
import com.android.everytalk.data.database.AppDatabase
import com.android.everytalk.data.database.daos.RestoreIndexEntry
import com.android.everytalk.data.database.entities.*
import com.android.everytalk.data.skill.SkillPackageValidator
import com.android.everytalk.data.skill.SkillFileManifestEntry
import com.android.everytalk.models.SelectedMediaItem
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.*

@kotlinx.serialization.Serializable
internal data class SyncHistoryArchive(val message: Message, val run: AgentRunEntity? = null,
    val entries: List<AgentEntryEntity> = emptyList(), val resultFiles: Map<String, String> = emptyMap(),
    /** 每轮模型返回的来源记录；本机据此判定同源回放，旧归档没有。 */
    val requests: List<com.android.everytalk.data.database.entities.AgentRequestEntity> = emptyList(),
    /** 摘要附件复用已加密、分块、校验的历史容器，但不覆盖可见消息。旧归档默认没有。 */
    val compactions: List<AgentCompactionEntryEntity> = emptyList())

@kotlinx.serialization.Serializable
private data class SyncUploadedFile(val info: SyncFileInfo, val uploadedAt: Long)

/** 已排队不等于云端已引用；版本与预期附件一起落盘，重启不重复生成随机密文。 */
@kotlinx.serialization.Serializable
private data class SyncQueuedResource(val revision: String, val attachments: Map<String, String>, val retired: List<String>)

/**
 * 资源文件与普通记录分开传输。每次只补五条历史消息，进度写入 Room；断网或进程退出后
 * 重复上传由服务器按 SHA-256 去重。旧路径永不恢复，文件下载校验后才原子替换本机内容。
 */
internal class SyncResourceSynchronizer(
    context: Context, private val db: AppDatabase, private val api: SyncApi,
    private val user: String,
) : AutoCloseable {
    private val context = context.applicationContext
    private val root = File(context.filesDir, "sync-resources/${UUID.nameUUIDFromBytes(user.toByteArray())}").apply { mkdirs() }
    private val settings = db.settingsDao()
    private val chat = db.chatDao()
    private val state = SyncStateStore(db)
    var moreWork = false
        private set
    // 仅后台附件恢复限制每轮下载次数，用户点击打开文件和技能安装不共用该额度。
    private var remainingDownloads = Int.MAX_VALUE
    // 仅用于诊断日志：区分网络等待与本地解密、校验、写库的耗时。
    private var downloadNanos = 0L
    private class RestoreBatchFull : Exception()
    private var historyDek: ByteArray? = null
    private var chunkBytes = 0L
    private val queuedAttachments = linkedMapOf<String, String>() // attachmentId -> sha256，ACK 可重新分配 fileId。
    private val retiringAttachments = linkedSetOf<String>()
    private val repairingMessages = linkedSetOf<String>()
    private val repairingSkills = linkedSetOf<String>()
    override fun close() { historyDek?.fill(0); historyDek = null }

    /** 服务协商失败不属于某一条坏附件，必须穿过逐条隔离逻辑，由 Worker 统一退避或提示升级。 */
    private class HistoryServiceFailure(val failure: Exception) : Exception(failure)

    private suspend fun ensureUnlocked(forUpload: Boolean = false) {
        try {
            if (historyDek == null) unlock()
            // 旧服务器不返回上限。仅在首次实际上传前查额度，下载、解密不需要这次往返。
            if (forUpload && chunkBytes == 0L) chunkBytes = api.fileChunkBytes().coerceAtMost(CHUNK_BYTES).also { require(it > 0) }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) { throw HistoryServiceFailure(error) }
    }

    private suspend fun key(): ByteArray { ensureUnlocked(); return requireNotNull(historyDek) }

    suspend fun synchronize() {
        try { synchronizeResources() } catch (error: HistoryServiceFailure) { throw error.failure }
    }

    private suspend fun synchronizeResources() {
        moreWork = false
        if (settings.getValue("sync_rejected:services:resources") != null) ensureUnlocked(forUpload = true)
        state.migrateLegacyRepublish()
        finalizeQueuedResources()
        repairRejectedResources()
        remainingDownloads = RESTORE_DOWNLOADS_PER_RUN
        try { syncTimed("restoreAttachments") { restoreAttachments() } }
        finally { remainingDownloads = Int.MAX_VALUE }
        uploadCompactions()
        restoreSkills()
        uploadSkills()
        var transferred = 0
        // 每次同步都会走到这里。先用轻量列和已完成标记筛掉传过的消息，只有真要补传的才读整行；
        // 原先逐页读全部历史，几千条消息要十几秒，期间整把同步锁被占着，新的本地修改只能等。
        val queued = settings.getByPrefix("sync_resource_queued:").associate { it.key to it.value }
        val republishing = settings.getByPrefix("sync_resource_republish:")
        val uploadStampKey = "sync_resource_upload_stamp:$user"
        val uploadStamp = chat.resourceUploadStamp()
        if (repairingMessages.isEmpty() && queued.isEmpty() && republishing.isEmpty() &&
            settings.getValue(uploadStampKey) == uploadStamp) {
            return
        }
        var queuedAny = false
        for (candidate in chat.getResourceSyncCandidates(user, repairingMessages.toList())) {
            val repairing = candidate.uuid in repairingMessages
            val failureMarker = "sync_resource_failed:${candidate.uuid}"
            val candidateRevision = "$user:${candidate.storageFingerprint}"
            // 排队回执含分块清单，仍由原序列化器读取，兼容没有 JSON 扩展的 SQLite。
            if (!repairing && queued["sync_resource_queued:${candidate.uuid}"]?.let {
                    syncJson.decodeFromString<SyncQueuedResource>(it).revision
                } == candidateRevision) continue
            val message = chat.getMessageByUuid(candidate.uuid)?.takeUnless { it.deleted } ?: continue
            val revision = "$user:${message.storageFingerprint}"
            val needsTransfer = needsArchive(message) || mediaItems(message).isNotEmpty()
            // 纯文字云端消息无需封存空回执；文字本身由普通同步负责。
            if (!needsTransfer && candidate.id.startsWith("cloud:") && !repairing) continue
            if (needsTransfer && transferred >= 5) { moreWork = true; return }
            val session = chat.getStoredSession(message.sessionId)?.takeUnless { it.deleted } ?: continue
            queuedAttachments.clear()
            retiringAttachments.clear()
            try { uploadMessage(message, session) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: SyncHttpException) {
                if (error.statusCode in setOf(401, 408, 409, 429) || error.statusCode >= 500) throw error
                settings.insertSetting(SystemSettingEntity("sync_rejected:messages:${message.uuid}", error.serverCode?.takeIf { it.matches(Regex("[A-Z_]{1,64}")) } ?: "RESOURCE_UPLOAD_FAILED"))
                settings.insertSetting(SystemSettingEntity(failureMarker, revision)); queuedAny = true; continue
            }
            catch (_: IllegalArgumentException) {
                settings.insertSetting(SystemSettingEntity("sync_rejected:messages:${message.uuid}", "RESOURCE_VALIDATION_FAILED"))
                settings.insertSetting(SystemSettingEntity(failureMarker, revision)); queuedAny = true; continue
            }
            // 只记录“已排队”。引用确认前保留密文，进程退出后仍可修复过期 fileId。
            if (chat.getMessageByUuid(message.uuid)?.storageFingerprint == message.storageFingerprint) {
                settings.insertSetting(SystemSettingEntity("sync_resource_queued:${message.uuid}", syncJson.encodeToString(
                    SyncQueuedResource.serializer(), SyncQueuedResource(revision, queuedAttachments.toMap(), retiringAttachments.toList()))))
                queuedAny = true
                moreWork = true
            }
            if (needsTransfer) transferred++
        }
        if (republishing.isNotEmpty()) settings.deleteByPrefix("sync_resource_republish:")
        if (!moreWork && !queuedAny && queued.isEmpty() && repairingMessages.isEmpty() && chat.resourceUploadStamp() == uploadStamp) {
            settings.insertSetting(SystemSettingEntity(uploadStampKey, uploadStamp))
        }
    }

    private suspend fun unlock() {
        val recovered = api.recoverHistoryKey()
        require(recovered.version == 1L && recovered.secretsEpoch == 0L)
        historyDek?.fill(0)
        historyDek = SyncCrypto.decodeCanonicalBase64(recovered.dek).also { require(it.size == 32) }
        // 已拿到历史密钥就清理旧配置缺失提示；后面的暂时限流不能继续显示“未配置主密钥”。
        settings.deleteSetting("sync_rejected:services:resources")
        chunkBytes = recovered.fileLimitBytes?.takeIf { it > 0 }?.coerceAtMost(CHUNK_BYTES) ?: 0L
    }

    /**
     * 云端任务提交前定向封存这些消息的原始资源（媒体原文件、超长正文与执行轨迹归档），不等整账号同步积压。
     * [required] 是本轮问题：每次都重新确认文件就绪，失败直接抛出；其它待上传消息失败只跳过，留给常规同步。
     * 附件行和 queued 标记照常落盘，任务提交后常规同步只会得到 unchanged 并收尾。返回已就绪的消息 UUID 与附件 ID。
     */
    suspend fun prepareSubmission(uuids: List<String>, required: String): Pair<Set<String>, List<String>> {
        val ready = linkedSetOf<String>()
        val attachments = mutableListOf<String>()
        for (uuid in uuids) {
            val message = chat.getMessageByUuid(uuid)?.takeUnless { it.deleted } ?: continue
            val session = chat.getStoredSession(message.sessionId)?.takeUnless { it.deleted } ?: continue
            val revision = "$user:${message.storageFingerprint}"
            val confirmed = settings.getValue("sync_resource_source:$uuid") == revision
            val queued = settings.getValue("sync_resource_queued:$uuid")?.let { syncJson.decodeFromString<SyncQueuedResource>(it).revision } == revision
            // 已确认的不重传；仅排队未确认的本轮问题要重新确认文件仍就绪（排队可能跨过服务端未引用文件的回收期）。
            if (!(needsArchive(message) || mediaItems(message).isNotEmpty()) || confirmed || queued && uuid != required) { ready += uuid; continue }
            try {
                ensureUnlocked()
                queuedAttachments.clear(); retiringAttachments.clear()
                uploadMessage(message, session)
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (error: Exception) {
                if (uuid == required) throw IllegalStateException("问题附件未能上传到云端，请检查网络后重发", error)
                continue
            }
            if (chat.getMessageByUuid(uuid)?.storageFingerprint != message.storageFingerprint) {
                check(uuid != required) { "问题在提交过程中被修改，请重发" }
                continue
            }
            settings.insertSetting(SystemSettingEntity("sync_resource_queued:$uuid", syncJson.encodeToString(
                SyncQueuedResource.serializer(), SyncQueuedResource(revision, queuedAttachments.toMap(), retiringAttachments.toList()))))
            ready += uuid
            attachments += queuedAttachments.keys
        }
        return ready to attachments
    }

    /** 只有本版本的全部引用已获确认才收尾；排队完成不能当成同步完成。 */
    private suspend fun finalizeQueuedResources() {
        // 摘要不随锚点消息正文变化失效；全部块确认后再退休旧版本，并回收它自己的密文。
        for (entry in settings.getByPrefix("sync_compaction_queued:$user:")) {
            val queued = syncJson.decodeFromString<SyncQueuedResource>(entry.value)
            if (!queued.attachments.all { (id, hash) ->
                db.syncAttachmentDao().get(id)?.let { !it.deleted && it.syncStatus == SyncStatus.SYNCED && it.sha256 == hash } == true
            }) continue
            db.withTransaction {
                for (id in queued.retired) db.syncAttachmentDao().get(id)?.takeUnless { it.deleted }?.let {
                    db.syncAttachmentDao().upsert(it.copy(deleted = true, updatedAt = maxOf(System.currentTimeMillis(), it.updatedAt + 1), syncStatus = SyncStatus.PENDING))
                }
                settings.insertSetting(SystemSettingEntity("sync_compaction_uploaded:$user:${queued.revision}", "confirmed"))
                settings.deleteSetting(entry.key)
            }
            root.listFiles()?.filter { it.name.startsWith("compaction-${hashBytes(queued.revision.toByteArray())}-") }?.forEach { it.delete() }
            deleteConfirmedAttachmentFiles(queued.attachments.keys + queued.retired)
        }
        for (entry in settings.getByPrefix("sync_resource_queued:")) {
            val messageId = entry.key.substringAfter(':')
            val queued = syncJson.decodeFromString<SyncQueuedResource>(entry.value)
            val message = chat.getMessageByUuid(messageId)
            if (message == null || message.deleted) {
                settings.deleteSetting(entry.key)
                continue
            }
            if (queued.revision != "$user:${message.storageFingerprint}") continue
            // 确认内容而非预约身份；ignored 后的权威记录可能使用同内容的另一个 fileId。
            val confirmed = queued.attachments.all { (id, hash) ->
                db.syncAttachmentDao().get(id)?.let { !it.deleted && it.syncStatus == SyncStatus.SYNCED && it.sha256 == hash } == true
            }
            if (!confirmed) continue
            db.withTransaction {
                for (id in queued.retired) db.syncAttachmentDao().get(id)?.takeUnless { it.deleted }?.let {
                    db.syncAttachmentDao().upsert(it.copy(deleted = true, updatedAt = maxOf(System.currentTimeMillis(), it.updatedAt + 1), syncStatus = SyncStatus.PENDING))
                }
                settings.insertSetting(SystemSettingEntity("sync_resource_source:$messageId", queued.revision))
                settings.deleteSetting(entry.key)
            }
            root.listFiles()?.filter { it.name.startsWith("out-$messageId-") || it.name.startsWith("tool-$messageId-") }?.forEach { it.delete() }
            deleteConfirmedAttachmentFiles(queued.attachments.keys + queued.retired)
        }
    }

    /**
     * 引用已获服务端确认后，清理上传阶段缓存在 sync-resources 下的加密分块文件。
     * 若单块媒体附件直接以该缓存文件作为本机展示路径，则保留。
     */
    private suspend fun deleteConfirmedAttachmentFiles(attachmentIds: Collection<String>) {
        if (settings.getByPrefix("sync_rejected:").any { it.value == "FILE_NOT_READY" }) return
        for (id in attachmentIds) {
            val row = db.syncAttachmentDao().get(id) ?: continue
            val fileId = row.fileId ?: continue
            val cached = File(root, "$fileId-${row.sha256}")
            if (!cached.isFile) continue
            val meta = settings.getValue("sync_resource_meta:$id")?.let {
                runCatching { syncJson.parseToJsonElement(it).jsonObject }.getOrNull()
            }
            val role = meta?.get("role")?.jsonPrimitive?.contentOrNull
            if (!row.deleted && role in setOf(null, "media") && meta?.get("chunkCount") == null) {
                val message = chat.getMessageByUuid(row.messageId)
                val referenced = message?.attachments.orEmpty().any { item ->
                    when (item) {
                        is SelectedMediaItem.ImageFromUri -> item.filePath == cached.absolutePath
                        is SelectedMediaItem.GenericFile -> item.filePath == cached.absolutePath
                        is SelectedMediaItem.Audio -> item.filePath == cached.absolutePath
                        else -> false
                    }
                }
                if (referenced) continue
            }
            cached.delete()
        }
    }

    /** 旧版本的拒绝也按具体资源修复；不重排旧 fileId，不恢复用户主动保留本地的数据。 */
    private suspend fun repairRejectedResources() {
        for (failure in settings.getByPrefix("sync_rejected:").filter { it.value == "FILE_NOT_READY" }) {
            val id = failure.key.substringAfterLast(':')
            if (failure.key.startsWith("sync_rejected:attachments:")) {
                val row = db.syncAttachmentDao().get(id)?.takeUnless { it.deleted } ?: continue
                val message = chat.getMessageByUuid(row.messageId)?.takeUnless { it.deleted } ?: continue
                val session = chat.getStoredSession(message.sessionId)?.takeUnless { it.deleted } ?: continue
                val retryKey = "sync_resource_retry:$id"
                if ((settings.getValue(retryKey)?.toLongOrNull() ?: 0) > System.currentTimeMillis()) continue
                // 只废弃仍指向失效身份的回执；上次重传成功但引用尚未提交时保留进度。
                val receiptKey = "sync_file_uploaded:$user:${row.sha256}"
                settings.getValue(receiptKey)?.let { raw ->
                    if (syncJson.decodeFromString<SyncUploadedFile>(raw).info.fileId == row.fileId) settings.deleteSetting(receiptKey)
                }
                val info = SyncFileInfo(requireNotNull(row.fileId), row.size, row.sha256, row.mime)
                val cached = File(root, "${info.fileId}-${info.sha256}").takeIf { it.isFile && it.length() == info.size && syncFileHash(it) == info.sha256 }
                // 暂态错误交给 Worker 退避；请求完成前不能记冷却，否则 429 后重启会跳过续传。
                val next = if (cached != null) uploadFile(cached, row.mime) else api.reserveReadyFile(info)
                if (next != null) {
                    settings.insertSetting(SystemSettingEntity(retryKey, (System.currentTimeMillis() + 60_000).toString()))
                    moreWork = true
                    db.withTransaction {
                        if (db.syncAttachmentDao().get(id) != row || chat.getMessageByUuid(message.uuid)?.deleted != false || chat.getStoredSession(session.id)?.deleted != false) return@withTransaction
                        val updated = row.copy(fileId = next.fileId, updatedAt = maxOf(System.currentTimeMillis(), row.updatedAt + 1), syncStatus = SyncStatus.PENDING)
                        db.syncAttachmentDao().upsert(updated)
                        settings.getValue("sync_resource_meta:$id")?.let { raw ->
                            val metadata = syncJson.parseToJsonElement(raw).jsonObject
                            settings.insertSetting(SystemSettingEntity("sync_resource_meta:$id", JsonObject(metadata + mapOf("fileId" to JsonPrimitive(next.fileId), "clientModifiedAt" to JsonPrimitive(updated.updatedAt))).toString()))
                        }
                    }
                } else {
                    val metadata = settings.getValue("sync_resource_meta:$id")?.let { syncJson.parseToJsonElement(it).jsonObject }
                    if (metadata?.get("role")?.jsonPrimitive?.contentOrNull == "context_compaction") {
                        val checkpointId = metadata["compactionId"]?.jsonPrimitive?.contentOrNull
                        if (db.agentDao().getCompactions(session.id).any { it.id == checkpointId }) {
                            settings.deleteSetting("sync_compaction_uploaded:$user:$checkpointId")
                            moreWork = true
                        }
                        continue
                    }
                    val canRebuild = when (metadata?.get("role")?.jsonPrimitive?.contentOrNull) {
                        "message_archive" -> needsArchive(message) && (!message.id.startsWith("cloud:") || settings.getValue("sync_resource_restored:${message.uuid}") != null)
                        "tool_result" -> metadata["resultPath"]?.jsonPrimitive?.contentOrNull?.let { safeResultFile(it).isFile } == true
                        else -> mediaItems(message).any { it.id == metadata?.get("mediaId")?.jsonPrimitive?.contentOrNull && materialize(it) != null }
                    }
                    if (!canRebuild) {
                        settings.insertSetting(SystemSettingEntity(retryKey, (System.currentTimeMillis() + 60_000).toString()))
                        continue
                    }
                    // 有完整原件才能重建；cloud: 仅表示来源，不应挡住定向修复。
                    repairingMessages += message.uuid
                    settings.deleteSetting("sync_resource_source:${message.uuid}")
                    settings.deleteSetting("sync_resource_queued:${message.uuid}")
                    settings.deleteSetting("sync_resource_failed:${message.uuid}")
                    settings.deleteSetting("sync_resource_receive_failed:${message.uuid}")
                    settings.deleteSetting("sync_resource_received:${message.uuid}")
                }
            } else if (failure.key.startsWith("sync_rejected:user_settings:")) {
                val row = settings.getUserSettingByUuid(id)?.takeIf { it.kind == "skills" && !it.deleted } ?: continue
                val skill = db.skillDao().getInstallation(row.key) ?: continue
                val version = db.skillDao().getVersion(skill.skillId, skill.currentHash) ?: continue
                if (!File(version.rootPath, "SKILL.md").isFile) continue
                val retryKey = "sync_resource_retry:$id"
                if ((settings.getValue(retryKey)?.toLongOrNull() ?: 0) > System.currentTimeMillis()) continue
                val value = syncJson.parseToJsonElement(row.value).jsonObject
                val refs = (value["fileRefs"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty().toSet()
                val invalidated = "invalidated:${row.updatedAt}"
                if (settings.getValue(retryKey) != invalidated) {
                    for (receipt in settings.getByPrefix("sync_file_uploaded:$user:")) {
                        if (syncJson.decodeFromString<SyncUploadedFile>(receipt.value).info.fileId in refs) settings.deleteSetting(receipt.key)
                    }
                    // 同一失败版本只清一次旧回执；否则技能超过限流配额时永远重传不到后面的块。
                    settings.insertSetting(SystemSettingEntity(retryKey, invalidated))
                }
                repairingSkills += row.key
                settings.deleteSetting("sync_resource_failed:user_settings:$id")
            }
        }
    }

    private suspend fun uploadMessage(message: MessageEntity, session: ChatSessionEntity) {
        if (needsArchive(message)) uploadArchive(message, session)
        val mediaItems = mediaItems(message)
        for ((index, media) in mediaItems.withIndex()) {
            val local = materialize(media) ?: throw IllegalArgumentException("LOCAL_FILE_MISSING")
            val name = (media as? SelectedMediaItem.GenericFile)?.displayName ?: "${media.id}.${media.mimeType.substringAfter('/').substringBefore('+')}"
            val kind = when (media) { is SelectedMediaItem.ImageFromUri, is SelectedMediaItem.ImageFromBitmap -> "image"; is SelectedMediaItem.Audio -> "audio"; else -> "file" }
            val chunks = uploadChunks(local, media.mimeType)
            val digest = syncFileHash(local)
            val version = "$digest:$chunkBytes"
            for ((part, info) in chunks.withIndex()) queueAttachment(message, session, info, name, kind, index, "media:${media.id}:$version:$part", buildJsonObject {
                put("role", "media"); put("mediaId", media.id); put("chunkIndex", part); put("chunkCount", chunks.size)
                put("resourceVersion", version)
                put("originalSize", local.length()); put("originalDigest", digest)
            })
            retireResources(message.uuid, "media", version, "mediaId", media.id)
        }
        if (needsArchive(message) || mediaItems.isNotEmpty()) chat.markMessagePendingByUuid(message.uuid)
        settings.deleteSetting("sync_rejected:messages:${message.uuid}")
    }

    private fun needsArchive(message: MessageEntity): Boolean = message.executionSteps.isNotEmpty() ||
        message.executionTrace.any { it is ExecutionTraceEvent.Tool || it is ExecutionTraceEvent.UserMessageBoundary } || !message.webSearchResults.isNullOrEmpty() ||
        message.contextCompressionState != null || SyncPayloadMapper.message(message, "00000000-0000-4000-8000-000000000000").payload.toString().toByteArray().size > 64 * 1024

    /** 只认同一工具对象明确声明的未截断结果；同一路径有歧义时仍保存完整文件。 */
    private fun toolResultAvailability(entries: List<AgentEntryEntity>): Map<String, Boolean> {
        val inline = linkedMapOf<String, Boolean>()
        fun collect(element: JsonElement) {
            when (element) {
                is JsonObject -> {
                    val path = (element["fullResultPath"] as? JsonPrimitive)?.contentOrNull
                    if (path != null) inline[path] = inline[path] != false && (element["truncated"] as? JsonPrimitive)?.booleanOrNull == false
                    element.values.forEach(::collect)
                }
                is JsonArray -> element.forEach(::collect)
                else -> Unit
            }
        }
        for (entry in entries) if ("fullResultPath" in entry.payloadJson) {
            runCatching { syncJson.parseToJsonElement(entry.payloadJson) }.getOrNull()?.let(::collect)
        }
        return inline
    }

    private suspend fun uploadArchive(message: MessageEntity, session: ChatSessionEntity) {
        // encryptResult 不是挂起函数，归档和工具输出加密前先取得历史密钥。
        ensureUnlocked()
        // 完整历史归档保留用户可见文字、思考、搜索结果和工具轨迹。附件单独传，不能把设备路径复制到云端。
        val archived = message.toMessage().copy(id = message.uuid, conversationId = session.uuid, attachments = emptyList(),
            imageUrls = null, parts = emptyList(),
            executionTrace = message.executionTrace.map { event -> if (event is ExecutionTraceEvent.UserMessageBoundary)
                event.copy(messageId = chat.resolveMessageSyncUuid(event.messageId)) else event },
            contextUsageSnapshot = message.contextUsageSnapshot?.copy(messageId = message.uuid))
        val run = db.agentDao().getRunByVisibleMessage(message.id)
        val entries = run?.let { db.agentDao().getEntries(it.id) }.orEmpty()
        // 工具完整输出单独流式加密和分块，不能因输出超过几 MB 就悄悄丢掉，也不把整个文件读入内存。
        for ((path, inline) in toolResultAvailability(entries)) {
            if (inline) continue
            val local = safeResultFile(path)
            if (!local.isFile || local.length() == 0L) continue
            // AAD 绑定消息身份，临时密文文件名也必须带消息 UUID，不能被另一条消息误用。
            val encrypted = File(root, "tool-${message.uuid}-${hashBytes(path.toByteArray())}-${syncFileHash(local)}.enc")
            if (!encrypted.isFile) encryptResult(local, encrypted, session.uuid, message.uuid, path)
            val parts = uploadChunks(encrypted, "application/octet-stream")
            val digest = syncFileHash(encrypted)
            val version = "$digest:$chunkBytes"
            for ((index, info) in parts.withIndex()) queueAttachment(message, session, info, "tool-result.et", "file", index,
                "tool:${hashBytes(path.toByteArray())}:$version:$index", buildJsonObject {
                    put("role", "tool_result"); put("resultPath", path); put("chunkIndex", index); put("chunkCount", parts.size)
                    put("resourceVersion", version)
                    put("originalSize", encrypted.length()); put("originalDigest", digest)
                })
            retireResources(message.uuid, "tool_result", version, "resultPath", path)
        }
        // 回放通过 entry.requestId 查找来源模型和停止原因。仅携带请求记录，不同步请求快照；
        // 含凭据或经清洗会改变来源的地址留空，不能把清洗后的另一地址误判为同源。
        val requests = run?.let { db.agentDao().getRequests(it.id) }.orEmpty().map { request ->
            val endpoint = request.endpoint?.takeIf { '?' !in it && syncSafeEndpoint(it) == it }
            request.copy(endpoint = endpoint)
        }
        val history = SyncHistoryArchive(archived, run?.copy(sessionId = session.uuid, visibleAssistantMessageId = message.uuid,
            userMessageId = chat.resolveMessageSyncUuid(run.userMessageId),
            requestSnapshotJson = null), entries, requests = requests)
        queueHistoryArchive(message, session, history, "message_archive")
    }

    /** 摘要不是某条回复的正文，单独补传；云端归档先到或本机清数据后仍能恢复同一活动窗口。 */
    private suspend fun uploadCompactions() {
        var uploaded = 0
        for (checkpoint in db.agentDao().getPendingCompactions(user)) {
            val marker = "sync_compaction_uploaded:$user:${checkpoint.id}"
            if (uploaded >= 5) { moreWork = true; break }
            val session = chat.getStoredSession(checkpoint.sessionId)?.takeUnless { it.deleted } ?: continue
            val anchor = chat.getCompactionSyncAnchor(session.id, checkpoint.createdAt) ?: continue
            // 只转换真正的可见消息 ID；assistant:/tool:/queued: 等 Agent 内部身份跨设备保持不变。
            val identities = chat.getMessageStorageStates(session.id).associate { it.id to it.uuid }
            fun reference(id: String) = identities[id]?.let { "cloud:$it" } ?: id
            val metadata = (syncJson.parseToJsonElement(checkpoint.retainedTailJson) as? JsonObject) ?: JsonObject(emptyMap())
            val mappedMetadata = JsonObject(metadata.mapValues { (key, value) ->
                if (key in setOf("source_prefix_ids", "retained_ids")) JsonArray(value.jsonArray.map { JsonPrimitive(reference(it.jsonPrimitive.content)) }) else value
            })
            val mapped = checkpoint.copy(sessionId = session.uuid, summarizedThroughItemId = reference(checkpoint.summarizedThroughItemId),
                prefixFingerprint = "", retainedTailJson = mappedMetadata.toString())
            val history = SyncHistoryArchive(Message(id = anchor.uuid, text = "", sender = anchor.sender,
                timestamp = checkpoint.createdAt, conversationId = session.uuid), compactions = listOf(mapped))
            queuedAttachments.clear()
            retiringAttachments.clear()
            queueHistoryArchive(anchor, session, history, "context_compaction", checkpoint.id)
            // 排队状态和预期引用一起落盘；重启后仍逐块等 ACK，不把上传完成当成备份完成。
            if (queuedAttachments.isEmpty()) continue
            db.withTransaction {
                settings.insertSetting(SystemSettingEntity("sync_compaction_queued:$user:${checkpoint.id}", syncJson.encodeToString(
                    SyncQueuedResource.serializer(), SyncQueuedResource(checkpoint.id, queuedAttachments.toMap(), retiringAttachments.toList()))))
                settings.insertSetting(SystemSettingEntity(marker, "queued"))
            }
            moreWork = true
            uploaded++
        }
    }

    /** 普通历史和摘要共享传输容器；role 分组隔离，摘要永远不会退休或覆盖正文归档。 */
    private suspend fun queueHistoryArchive(message: MessageEntity, session: ChatSessionEntity, history: SyncHistoryArchive,
        role: String, compactionId: String? = null) {
        ensureUnlocked(forUpload = true)
        val json = syncJson.encodeToString(SyncHistoryArchive.serializer(), history)
        val digest = hashBytes(json.toByteArray())
        val archivePrefix = compactionId?.let { "compaction-${hashBytes(it.toByteArray())}" } ?: "out-${message.uuid}"
        val archive = File(root, "$archivePrefix-$digest-${state.readSecretsEpoch()}")
        if (!archive.isFile) {
            val compressed = java.io.ByteArrayOutputStream().also { output -> GZIPOutputStream(output).use { it.write(json.toByteArray()) } }.toByteArray()
            archive.writeBytes(crypt(compressed, session.uuid, message.uuid, true))
        }
        val chunks = ((archive.length() + chunkBytes - 1) / chunkBytes).toInt()
        // 同一正文重试可能重新生成 nonce，分块上限也可能改变；不能和前一批混用 ID。
        val version = "${syncFileHash(archive)}:$chunkBytes"
        archive.inputStream().use { input ->
            for (index in 0 until chunks) {
                val chunk = File(root, "chunk-${message.uuid}-$digest-$index")
                chunk.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024); var remaining = chunkBytes
                    while (remaining > 0) { val count = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt()); if (count < 0) break; output.write(buffer, 0, count); remaining -= count }
                }
                val info = try { uploadFile(chunk, "application/octet-stream") } finally { chunk.delete() }
                val extra = buildJsonObject { put("role", role); put("resourceDigest", digest)
                    compactionId?.let { put("compactionId", it) }
                    put("resourceVersion", version)
                    put("chunkIndex", index); put("chunkCount", chunks); put("keyVersion", 1) }
                val scope = if (compactionId == null) "archive" else role
                queueAttachment(message, session, info, "history.et", "file", index, "$scope:$version:$index", extra)
            }
        }
        // 新归档变小时为旧尾块发墓碑，否则接收端会误以为归档永远缺块。
        retireResources(message.uuid, role, version, if (compactionId == null) null else "compactionId", compactionId)
    }

    private suspend fun retireResources(message: String, role: String, version: String, groupField: String? = null, groupValue: String? = null) {
        for (row in db.syncAttachmentDao().getActiveMetadata(message)) {
            val metadata = syncJson.parseToJsonElement(row.value).jsonObject
            val previous = metadata["resourceVersion"]?.jsonPrimitive?.contentOrNull
            if (metadata["messageId"]?.jsonPrimitive?.contentOrNull == message && metadata["role"]?.jsonPrimitive?.contentOrNull == role &&
                (groupField == null || metadata[groupField]?.jsonPrimitive?.contentOrNull == groupValue) && previous != version) {
                // 此处只登记旧 ID；新版本获确认后仍会在事务内复查，避免提前删除共享引用。
                retiringAttachments += row.key.substringAfter(':')
            }
        }
    }

    /**
     * 已存在的本地图片 URL 也转为附件，设备路径不会作为云端图片地址复制。
     * 从 SSH 服务器下载的文件只留在本机，不上传云端：只有 ComputerAttachmentBridge 会写 savedDownloadPath。
     */
    private fun mediaItems(message: MessageEntity): List<SelectedMediaItem> = message.attachments.filterNot {
        it is SelectedMediaItem.GenericFile && it.savedDownloadPath != null
    } + message.imageUrls.orEmpty().mapNotNull { raw ->
        val uri = Uri.parse(raw)
        val local = when (uri.scheme) { "file" -> uri.path?.let(::File); null -> File(raw); else -> null }
        if (local?.isFile != true || message.attachments.any { (it as? SelectedMediaItem.ImageFromUri)?.filePath == local.absolutePath }) null
        else SelectedMediaItem.ImageFromUri(Uri.fromFile(local), UUID.nameUUIDFromBytes(raw.toByteArray()).toString(), "image/" + local.extension.lowercase().let { if (it == "jpg") "jpeg" else it.ifBlank { "png" } }, local.absolutePath)
    }

    /** 大文件按服务器的实际限制分块，预约幂等键基于内容；重启只补缺块。 */
    private suspend fun uploadFile(file: File, mime: String): SyncFileInfo {
        val hash = syncFileHash(file)
        val marker = "sync_file_uploaded:$user:$hash"
        val receipt = settings.getValue(marker)?.let { runCatching { syncJson.decodeFromString<SyncUploadedFile>(it) }.getOrNull() }
        val age = receipt?.let { System.currentTimeMillis() - it.uploadedAt }
        // 已完成块不再预约，避免 429 后反复预约前十块、永远到不了后面的块。
        // 六小时短于服务端未引用文件的 24 小时回收期；进程退出也能继续用已落盘的回执。
        if (receipt != null && age != null && age in 0 until TimeUnit.HOURS.toMillis(6) &&
            receipt.info.size == file.length() && receipt.info.sha256 == hash) return receipt.info
        val info = api.uploadFile(file, mime)
        require(info.size == file.length() && info.sha256 == hash)
        // 与接收缓存共用路径，引用被拒或排队跨 TTL 时仍有原字节可补传。
        val cached = File(root, "${info.fileId}-${info.sha256}")
        if (file.canonicalFile != cached.canonicalFile) file.copyTo(cached, overwrite = true)
        settings.insertSetting(SystemSettingEntity(marker, syncJson.encodeToString(SyncUploadedFile.serializer(), SyncUploadedFile(info, System.currentTimeMillis()))))
        return info
    }

    private suspend fun uploadChunks(local: File, mime: String): List<SyncFileInfo> {
        ensureUnlocked(forUpload = true)
        if (local.length() == 0L) return emptyList()
        if (local.length() <= chunkBytes) return listOf(uploadFile(local, mime))
        val result = mutableListOf<SyncFileInfo>()
        local.inputStream().use { input ->
            while (true) {
                val temporary = File.createTempFile("transfer-", ".part", root)
                try {
                    temporary.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024); var remaining = chunkBytes
                        while (remaining > 0) { val count = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt()); if (count < 0) break; output.write(buffer, 0, count); remaining -= count }
                    }
                    if (temporary.length() == 0L) break
                    result += uploadFile(temporary, mime)
                    require(result.size <= 1024) { "文件分块数超过合同限制" }
                } finally { temporary.delete() }
            }
        }
        return result
    }

    private suspend fun queueAttachment(message: MessageEntity, session: ChatSessionEntity, info: SyncFileInfo,
        rawName: String, kind: String, position: Int, scope: String, extra: JsonObject) = db.withTransaction {
        val current = chat.getMessageByUuid(message.uuid) ?: return@withTransaction
        if (current.deleted || chat.getStoredSession(session.id)?.deleted != false) return@withTransaction
        val baseId = UUID.nameUUIDFromBytes("${message.uuid}:$scope".toByteArray()).toString()
        val identity = "sync_resource_identity:$baseId"
        var id = settings.getValue(identity) ?: baseId
        // 附件墓碑不允许复活；旧内容再次出现时分配新标识，重试仍沿用这一标识。
        if (db.syncAttachmentDao().get(id)?.deleted == true) {
            id = UUID.randomUUID().toString()
            settings.insertSetting(SystemSettingEntity(identity, id))
        }
        val old = db.syncAttachmentDao().get(id)
        val payload = SyncPayloadMapper.attachment(SyncAttachmentEntity(id, session.uuid, message.uuid,
            rawName.substringAfterLast('/').substringAfterLast('\\').filter { !it.isISOControl() }.take(200).ifBlank { "file" },
            info.mime, info.size, info.sha256, info.fileId, kind, position, updatedAt = maxOf(System.currentTimeMillis(), (old?.updatedAt ?: 0) + 1))).payload
        settings.insertSetting(SystemSettingEntity("sync_resource_meta:$id", JsonObject(payload + extra).toString()))
        db.syncAttachmentDao().upsert(SyncAttachmentEntity(id, session.uuid, message.uuid,
            payload.getValue("name").jsonPrimitive.content, info.mime, info.size, info.sha256, info.fileId, kind, position,
            updatedAt = payload.getValue("clientModifiedAt").jsonPrimitive.long))
        queuedAttachments[id] = info.sha256
    }

    private fun materialize(item: SelectedMediaItem): File? {
        val path = when (item) { is SelectedMediaItem.ImageFromUri -> item.filePath; is SelectedMediaItem.ImageFromBitmap -> item.filePath
            is SelectedMediaItem.GenericFile -> item.filePath; is SelectedMediaItem.Audio -> item.filePath }
        path?.let(::File)?.takeIf { it.isFile && it.length() > 0 }?.let { return it }
        val target = File(root, "media-${UUID.nameUUIDFromBytes(item.id.toByteArray())}")
        return try {
            when (item) {
                is SelectedMediaItem.ImageFromBitmap -> target.writeBytes(android.util.Base64.decode(item.bitmapData, android.util.Base64.DEFAULT))
                is SelectedMediaItem.Audio -> { if (item.data.isBlank()) return null; target.writeBytes(android.util.Base64.decode(item.data, android.util.Base64.DEFAULT)) }
                else -> {
                    val uri = when (item) { is SelectedMediaItem.ImageFromUri -> item.uri; is SelectedMediaItem.GenericFile -> item.uri; else -> return null }
                    val input = context.contentResolver.openInputStream(uri) ?: return null
                    input.use { source -> target.outputStream().use { source.copyTo(it) } }
                }
            }
            target.takeIf { it.length() > 0 }
        } catch (_: java.io.IOException) { null } catch (_: SecurityException) { null }
    }

    /**
     * 本机完整原件不允许被普通归档覆盖，确认后也无需再下载刚清掉的加密块。
     * 指纹和全部分块的本账号上传回执必须同时匹配；云任务归档及其他设备的占位仍走解密交接。
     */
    private suspend fun isConfirmedLocalArchive(
        message: MessageEntity,
        parts: List<Pair<SyncAttachmentEntity, JsonObject>>,
    ): Boolean {
        if (message.id.startsWith("cloud:") || parts.any { "origin" in it.second }) return false
        if (settings.getValue("sync_resource_source:${message.uuid}") != "$user:${message.storageFingerprint}") return false
        return parts.all { (row, _) ->
            val raw = settings.getValue("sync_file_uploaded:$user:${row.sha256}") ?: return@all false
            val info = runCatching { syncJson.decodeFromString<SyncUploadedFile>(raw).info }.getOrNull()
            info != null && info.sha256 == row.sha256 && info.size == row.size && info.fileId == row.fileId
        }
    }

    private suspend fun restoreAttachments() {
        // 归档重建会给旧附件发墓碑，旧 ID 的失败提示随之失效。
        // 统一清理也覆盖升级前留下的记录；仍存活的失败附件必须保留，不能假报成功。
        var cleared = 0
        for (failure in settings.getByPrefix("sync_rejected:attachments:")) {
            val attachment = db.syncAttachmentDao().get(failure.key.removePrefix("sync_rejected:attachments:"))
            if (attachment == null || attachment.deleted) {
                settings.deleteSetting(failure.key)
                cleared++
            }
        }
        if (cleared > 0) syncDiagnostic("resource stale failures cleared=$cleared")
        // 上一轮已全部落地且附件表没有任何变化：不必再把几千条元数据逐条查表、解析一遍。
        val stampKey = "sync_resource_restore_stamp:$user"
        val stamp = "$RESOURCE_RESTORE_VERSION:" + db.syncAttachmentDao().stamp()
        if (cleared == 0) {
            val previous = settings.getValue(stampKey)
            if (previous == stamp) return
            // 附件可能先于消息到达。只查上次缺失的父消息，不扫描所有归档，也不写已接收标记。
            if (previous != null && previous.startsWith("$stamp|") &&
                previous.substringAfter('|').split(',').none { chat.getMessageIdByUuid(it) != null }) return
        }
        val missingParents = mutableListOf<String>()
        var allSettled = true
        var localArchives = 0
        val scanStarted = System.nanoTime()
        // 先用轻量列按旧顺序归组。每轮下载额度有限，已完成或本轮排不到的组不必解析整份 JSON。
        val indexByMessage = db.syncAttachmentDao().getRestoreIndex().groupBy { it.messageId }
        // 一轮只访问每个消息组一次。按前缀分批读取标记，避免每条消息单独进出 Room 三次。
        val failed = settings.getByPrefix("sync_resource_receive_failed:").associate { it.key to it.value }
        val received = settings.getByPrefix("sync_resource_received:").associate { it.key to it.value }
        val restoredVersions = settings.getByPrefix("sync_resource_restored:").associate { it.key to it.value }
        var scanNanos = System.nanoTime() - scanStarted
        // 全部已落地时不发变更通知：否则每轮同步都让界面重读当前会话。
        var touched = cleared > 0
        // 先按版本跳过已接收或已永久失败的消息，不能为它们预取。旧版归档仍需重新核对。
        val pending = indexByMessage.mapNotNull { (messageId, entries) ->
            val version = "$RESOURCE_RESTORE_VERSION:" + entries.joinToString { "${it.id}:${it.updatedAt}" }
            if (failed["sync_resource_receive_failed:$messageId"] == version) return@mapNotNull null
            if (received["sync_resource_received:$messageId"] == "$user:$version" &&
                restoredVersions["sync_resource_restored:$messageId"]?.startsWith("4:") != false) return@mapNotNull null
            messageId to version
        }
        var records = emptyMap<String, List<Pair<SyncAttachmentEntity, JsonObject>>>()
        var errors = emptyMap<String, Exception>()
        for ((index, group) in pending.withIndex()) {
            val (messageId, version) = group
            if (index % RESTORE_DOWNLOADS_PER_RUN == 0) {
                val window = pending.subList(index, minOf(index + RESTORE_DOWNLOADS_PER_RUN, pending.size))
                val started = System.nanoTime()
                val expected = window.flatMap { indexByMessage.getValue(it.first) }
                val malformed = mutableMapOf<String, Exception>()
                val loaded = loadRestoreWindow(expected, malformed)
                if (loaded == null) {
                    moreWork = true
                    allSettled = false
                    break
                }
                records = loaded
                scanNanos += System.nanoTime() - started
                errors = malformed + prefetchSingles(window.map { it.first }.filterNot { it in malformed }, records, restoredVersions)
            }
            val message = chat.getMessageByUuid(messageId)
            if (message == null) {
                // 只为少量迟到消息保存等待清单。超出一页或标识不合法时仍走完整核对。
                if (missingParents.size < RESTORE_PAGE_SIZE && isCanonicalUuid(messageId)) missingParents += messageId
                else allSettled = false
                continue
            }
            if (message.deleted) { allSettled = false; continue }
            touched = true
            try {
                // 预取失败只归到对应文件；成功仍走正常的缓存校验、解密和事务写入。
                errors[messageId]?.let { throw it }
                val entries = records.getValue(messageId)
                // 分阶段恢复，避免一个巨型挂起函数生成超长 DEX 跳转。某一步未就绪仍要补其余资源。
                val summariesReady = restoreCompactions(messageId, entries)
                val archive = restoreMessageArchive(message, entries)
                if (archive == ArchiveState.ORIGINAL) localArchives++
                val mediaReady = restoreMessageFiles(message, entries)
                settings.deleteSetting("sync_rejected:attachments:${entries.first().first.id}")
                if (summariesReady && archive != ArchiveState.PENDING && mediaReady) {
                    settings.insertSetting(SystemSettingEntity("sync_resource_received:$messageId", "$user:$version"))
                } else allSettled = false
            } catch (_: RestoreBatchFull) {
                // 正常分轮，当前组没有写入完成或失败标记，下一轮从校验通过的分块继续。
                moreWork = true
                allSettled = false
                break
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                val code = permanentRestoreError(error)
                settings.insertSetting(SystemSettingEntity("sync_rejected:attachments:${indexByMessage.getValue(messageId).first().id}", code))
                settings.insertSetting(SystemSettingEntity("sync_resource_receive_failed:$messageId", version))
            }
        }
        syncDiagnostic("resources groups=${indexByMessage.size} originals=$localArchives downloads=${RESTORE_DOWNLOADS_PER_RUN - remainingDownloads} downloadMs=${downloadNanos / 1_000_000} scanMs=${scanNanos / 1_000_000} waitingParents=${missingParents.size} settled=${allSettled && missingParents.isEmpty()} more=$moreWork")
        downloadNanos = 0
        if (allSettled && !moreWork && "$RESOURCE_RESTORE_VERSION:" + db.syncAttachmentDao().stamp() == stamp) {
            val snapshot = if (missingParents.isEmpty()) stamp else "$stamp|${missingParents.joinToString(",")}"
            settings.insertSetting(SystemSettingEntity(stampKey, snapshot))
        }
        if (touched) SyncLocalChanges.notifyChanged()
    }

    /**
     * 每次只持有一页原始 JSON，仍按索引顺序拼回跨页消息。读取期间若行被撤销或改版，
     * 返回 null 让下一轮重读；单条损坏记录只隔离所属消息，不能用剩余块伪造完整回执。
     */
    private suspend fun loadRestoreWindow(
        expected: List<RestoreIndexEntry>, malformed: MutableMap<String, Exception>,
    ): Map<String, List<Pair<SyncAttachmentEntity, JsonObject>>>? {
        val groups = linkedMapOf<String, MutableList<Pair<SyncAttachmentEntity, JsonObject>>>()
        for (batch in expected.chunked(RESTORE_PAGE_SIZE)) {
            val rows = db.syncAttachmentDao().getRestoreBatch(batch.map { it.id }).associateBy { it.attachment.id }
            for (item in batch) {
                val (row, raw) = rows[item.id] ?: return null
                if (row.messageId != item.messageId || row.updatedAt != item.updatedAt) return null
                try {
                    val payload = syncJson.parseToJsonElement(raw).jsonObject
                    groups.getOrPut(item.messageId) { mutableListOf() }.add(row to payload)
                } catch (error: IllegalArgumentException) { malformed[item.messageId] = error }
            }
        }
        return groups
    }

    /**
     * 只提前下载独立、完整、尚未落盘的单块。一次轻量查询排除本机原件和缺失的父消息；
     * 多块、工具文件、摘要和旧格式仍由原流程判定。这里只写缓存，不并发占用解密内存或改数据库。
     */
    private suspend fun prefetchSingles(
        ids: List<String>,
        records: Map<String, List<Pair<SyncAttachmentEntity, JsonObject>>>,
        restored: Map<String, String>,
    ): Map<String, Exception> {
        if (ids.size < 2 || remainingDownloads < 2) return emptyMap()
        val candidates = linkedMapOf<String, SyncFileInfo>()
        for (id in ids) {
            // 多数归档还带工具附件。只预取其中唯一的单块归档，工具结果仍等账本落库后判定是否需要下载。
            val group = records.getValue(id)
            val (row, meta) = group.singleOrNull()
                ?: group.singleOrNull { it.second["role"] == JsonPrimitive("message_archive") } ?: continue
            if (row.fileId == null || !isCanonicalUuid(row.fileId) || row.size <= 0 || !row.sha256.matches(FILE_HASH)) continue
            if (meta["chunkCount"] != JsonPrimitive(1) || meta["chunkIndex"] != JsonPrimitive(0)) continue
            when (meta["role"]) {
                JsonPrimitive("message_archive") -> {
                    val digest = (meta["resourceDigest"] as? JsonPrimitive)?.contentOrNull ?: continue
                    if (meta["keyVersion"] != JsonPrimitive(1) || !digest.matches(FILE_HASH) ||
                        restored["sync_resource_restored:$id"] == "4:$digest") continue
                }
                JsonPrimitive("media") -> {
                    if (meta["originalDigest"] != JsonPrimitive(row.sha256) || meta["originalSize"] != JsonPrimitive(row.size)) continue
                    val directory = if (row.kind in setOf("image", "thumbnail", "audio")) root else File(context.filesDir, "sync-media/${root.name}")
                    if (File(directory, "assembled-${row.sha256}").exists()) continue
                }
                else -> continue
            }
            if (!File(root, "${row.fileId}-${row.sha256}").exists()) candidates[id] = row.fileInfo()
        }
        if (candidates.size < 2) return emptyMap()
        val active = chat.getCloudRestoreUuids(candidates.keys.toList()).toSet()
        val files = candidates.filterKeys { it in active }.mapValues { (_, info) -> File(root, "${info.fileId}-${info.sha256}") }
        // 相同文件只写一次。仅将实际发起的请求计入本轮预算，留给后续组的缓存不会占额度。
        val missing = linkedMapOf<File, SyncFileInfo>()
        for ((id, file) in files) {
            missing.putIfAbsent(file, candidates.getValue(id))
            if (missing.size == remainingDownloads) break
        }
        if (missing.size < 2) return emptyMap()
        val failures = downloadMissing(missing, isolate = true)
        return files.mapNotNull { (id, file) -> failures[file]?.let { id to it } }.toMap()
    }

    /** 只隔离当前版本无法恢复的坏附件。暂态错误原样抛出，交给同步调度重试。 */
    private fun permanentRestoreError(error: Exception): String = when (error) {
        is SyncHttpException -> {
            if (error.statusCode in setOf(401, 408, 409, 429) || error.statusCode >= 500) throw error
            // 只记录受限字符的错误码与状态，绝不输出文件地址、内容或认证信息。
            val code = error.serverCode?.takeIf { it.matches(Regex("[A-Z_]{1,64}")) } ?: "RESOURCE_DOWNLOAD_FAILED"
            syncDiagnostic("resource download http=${error.statusCode} code=$code")
            code
        }
        is java.security.GeneralSecurityException, is java.io.EOFException -> "RESOURCE_DECRYPTION_FAILED"
        is IllegalArgumentException, is java.util.zip.ZipException -> "RESOURCE_VALIDATION_FAILED"
        // CipherInputStream 会把 GCM 标签错误包在 IOException 中。
        is java.io.IOException -> if (generateSequence<Throwable>(error) { it.cause }.any { it is java.security.GeneralSecurityException }) {
            "RESOURCE_DECRYPTION_FAILED"
        } else throw error
        else -> throw error
    }

    /** 摘要只在事务写入成功后清理分块，未就绪时留到下一轮。 */
    private suspend fun restoreCompactions(messageId: String, entries: List<Pair<SyncAttachmentEntity, JsonObject>>): Boolean {
        var settled = true
        val compactionArchives = entries.filter { it.second["role"]?.jsonPrimitive?.contentOrNull == "context_compaction" &&
            it.second["keyVersion"]?.jsonPrimitive?.longOrNull == 1L }
            .groupBy { it.second["resourceVersion"] }.values
        for (parts in compactionArchives) {
            val metadata = parts.first().second
            val count = metadata["chunkCount"]?.jsonPrimitive?.intOrNull ?: continue
            if (parts.size != count || parts.map { it.second["chunkIndex"]?.jsonPrimitive?.intOrNull }.sortedBy { it ?: -1 } != parts.indices.toList()) continue
            val digest = metadata.getValue("resourceDigest").jsonPrimitive.content
            val marker = "sync_compaction_restored:$user:$digest"
            if (settings.getValue(marker) != null) continue
            require(parts.all { it.second["resourceDigest"] == metadata["resourceDigest"] && it.second["compactionId"] == metadata["compactionId"] })
            val history = readArchive(parts, messageId, digest)
            require(history.message.id == messageId && history.message.conversationId == entries.first().first.sessionId)
            db.withTransaction {
                val current = chat.getMessageByUuid(messageId)?.takeUnless { it.deleted } ?: return@withTransaction
                val session = chat.getStoredSession(current.sessionId)?.takeUnless { it.deleted } ?: return@withTransaction
                require(history.compactions.size == 1)
                val checkpoint = history.compactions.single()
                require(checkpoint.id == metadata["compactionId"]?.jsonPrimitive?.content && checkpoint.sessionId == session.uuid &&
                    checkpoint.status == "COMPLETED" && checkpoint.summary.isNotBlank())
                suspend fun reference(id: String): String = if (id.startsWith("cloud:")) chat.resolveLocalMessageReference(id) else id
                val saved = syncJson.parseToJsonElement(checkpoint.retainedTailJson).jsonObject
                val mapped = saved.toMutableMap()
                for (key in listOf("source_prefix_ids", "retained_ids")) (saved[key] as? JsonArray)?.let { ids ->
                    mapped[key] = JsonArray(ids.map { JsonPrimitive(reference(it.jsonPrimitive.content)) })
                }
                db.agentDao().insertSyncedCompaction(checkpoint.copy(sessionId = session.id,
                    summarizedThroughItemId = reference(checkpoint.summarizedThroughItemId), prefixFingerprint = "",
                    retainedTailJson = JsonObject(mapped).toString()))
                val uploadMarker = "sync_compaction_uploaded:$user:${checkpoint.id}"
                if (settings.getValue(uploadMarker) == null) settings.insertSetting(SystemSettingEntity(uploadMarker, "received"))
                settings.insertSetting(SystemSettingEntity(marker, "true"))
            }
            if (settings.getValue(marker) == null) settled = false
            else deleteConfirmedAttachmentFiles(parts.map { it.first.id })
        }
        return settled
    }

    private enum class ArchiveState { READY, ORIGINAL, PENDING }

    /** 仅恢复最新完整版本；本机原件和云端执行交接仍分别核对。 */
    private suspend fun restoreMessageArchive(message: MessageEntity, entries: List<Pair<SyncAttachmentEntity, JsonObject>>): ArchiveState {
        val messageId = message.uuid
        val versions = entries.filter { it.second["role"]?.jsonPrimitive?.contentOrNull == "message_archive" &&
            it.second["keyVersion"]?.jsonPrimitive?.longOrNull == 1L }
            .groupBy { it.second["resourceVersion"] ?: it.second["resourceDigest"] }.values
        if (versions.isEmpty()) return ArchiveState.READY
        val archives = versions.map { group ->
            // 旧版可能给同一块分配多个附件 ID。只有元数据、身份和内容都一致才合并，冲突块不能任取其一。
            if (group.size == 1) group else group.sortedByDescending { it.first.updatedAt }.distinctBy { (row, meta) ->
                Triple(row.fileId, row.sha256 to row.size, meta - "clientModifiedAt")
            }
        }.filter { group -> group.all { it.second["chunkCount"]?.jsonPrimitive?.intOrNull == group.size } &&
            group.map { it.second["chunkIndex"]?.jsonPrimitive?.intOrNull }.sortedBy { it ?: -1 } == group.indices.toList() }
            .maxByOrNull { group -> group.maxOf { it.first.updatedAt } } ?: return ArchiveState.PENDING
        if (archives.map { it.second["resourceDigest"] }.distinct().size == 1) {
            val digest = archives.first().second.getValue("resourceDigest").jsonPrimitive.content
            val marker = "sync_resource_restored:$messageId"
            // 第 4 版允许真实 CLOUD Run 交接，并保留其账号、游标和 generation。
            val restoredRevision = "4:$digest"
            val original = isConfirmedLocalArchive(message, archives)
            if (!original && settings.getValue(marker) != restoredRevision) {
                val history = readArchive(archives, messageId, digest)
                val restored = com.android.everytalk.data.agent.AgentRunStore(db.agentDao())
                    .repairArchivedExecution(history.message, history.entries)
                require(restored.id == messageId && restored.conversationId == entries.first().first.sessionId)
                history.resultFiles.forEach { (path, encoded) ->
                    val target = safeResultFile(path)
                    val bytes = SyncCrypto.decodeCanonicalBase64(encoded)
                    require(bytes.size <= 8 * 1024 * 1024)
                    target.parentFile?.mkdirs()
                    val temporary = File(target.parentFile, target.name + ".sync-part")
                    temporary.writeBytes(bytes)
                    java.nio.file.Files.move(temporary.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                }
                db.withTransaction {
                    val current = chat.getMessageByUuid(messageId)?.takeUnless { it.deleted } ?: return@withTransaction
                    // 手机生成的本机原件不被覆盖；云端执行的权威归档可恢复原设备占位，但绝不覆盖本机活跃 Run。
                    val localRun = db.agentDao().getRunByVisibleMessage(current.id)
                    val cloudOrigin = archives.all { it.second["origin"]?.jsonPrimitive?.contentOrNull == "cloud_agent" }
                    val cloudOwned = cloudOrigin && when {
                        localRun == null -> true
                        localRun.executionOwner == "CLOUD" -> localRun.cloudAccountId == user &&
                            localRun.cloudRunId == history.run?.id && localRun.id == history.run?.id
                        else -> localRun.terminalReason == "SYNC_HISTORY_ONLY"
                    }
                    // cloud: 只是本机占位命名，不能绕过云任务的账号/run 校验或覆盖真实本机 Run。
                    val canRestore = cloudOwned || !cloudOrigin && current.id.startsWith("cloud:") &&
                        (localRun == null || localRun.terminalReason == "SYNC_HISTORY_ONLY")
                    if (canRestore) {
                        val next = restored.copy(id = current.id, conversationId = current.sessionId, attachments = current.attachments,
                            contextUsageSnapshot = restored.contextUsageSnapshot?.copy(messageId = current.id),
                            executionTrace = restored.executionTrace.map { event -> if (event is ExecutionTraceEvent.UserMessageBoundary)
                                event.copy(messageId = chat.resolveLocalMessageReference(event.messageId)) else event })
                        val entity = next.toEntity(current.sessionId).copy(uuid = current.uuid, updatedAt = current.updatedAt,
                            everSynced = true, syncStatus = SyncStatus.SYNCED)
                        chat.writeMessages(listOf(entity))
                        if (cloudOwned) settings.insertSetting(SystemSettingEntity("sync_resource_source:$messageId", "$user:${entity.storageFingerprint}"))
                        history.run?.let { archivedRun ->
                            if (cloudOrigin) require(archivedRun.status in setOf("COMPLETED", "FAILED", "CANCELLED"))
                            val mapped = archivedRun.copy(sessionId = current.sessionId, visibleAssistantMessageId = current.id,
                                userMessageId = chat.resolveLocalMessageReference(archivedRun.userMessageId),
                                requestSnapshotJson = null, status = if (archivedRun.status in setOf("COMPLETED", "FAILED", "CANCELLED")) archivedRun.status else "CANCELLED",
                                terminalReason = "SYNC_HISTORY_ONLY", loopState = "COMPLETED")
                            val run = if (cloudOwned && localRun?.executionOwner == "CLOUD") localRun.copy(
                                status = mapped.status, updatedAt = mapped.updatedAt, userMessageId = mapped.userMessageId,
                                terminalReason = "SYNC_HISTORY_ONLY", loopState = mapped.status,
                            ) else mapped
                            db.agentDao().upsertRun(run)
                            history.requests.forEach { request -> require(request.runId == run.id); db.agentDao().upsertRequest(request) }
                            history.entries.forEach { entry -> require(entry.runId == run.id); db.agentDao().upsertEntry(entry) }
                            if (run.executionOwner == "CLOUD") db.agentDao().deleteRunSnapshotChunks(run.id)
                        }
                        for (checkpoint in history.compactions) {
                            require(checkpoint.sessionId == history.message.conversationId && checkpoint.status == "COMPLETED" && checkpoint.summary.isNotBlank())
                            suspend fun reference(id: String) = if (id.startsWith("cloud:")) chat.resolveLocalMessageReference(id) else id
                            val saved = syncJson.parseToJsonElement(checkpoint.retainedTailJson).jsonObject
                            val mapped = saved.toMutableMap()
                            for (key in listOf("source_prefix_ids", "retained_ids")) (saved[key] as? JsonArray)?.let { ids ->
                                mapped[key] = JsonArray(ids.map { JsonPrimitive(reference(it.jsonPrimitive.content)) })
                            }
                            db.agentDao().insertSyncedCompaction(checkpoint.copy(sessionId = current.sessionId,
                                summarizedThroughItemId = reference(checkpoint.summarizedThroughItemId), prefixFingerprint = "", retainedTailJson = JsonObject(mapped).toString()))
                            val uploadMarker = "sync_compaction_uploaded:$user:${checkpoint.id}"
                            if (settings.getValue(uploadMarker) == null) settings.insertSetting(SystemSettingEntity(uploadMarker, "received"))
                        }
                        chat.deleteDrafts(current.sessionId, listOf(current.id))
                        settings.insertSetting(SystemSettingEntity(marker, restoredRevision))
                    }
                }
            }
            // 先提交完整历史再清密文。重启可重复清理，绝不在仅收到 terminal/简版消息时回收。
            val archived = db.agentDao().getRunByVisibleMessage(message.id)
            if (archived?.executionOwner == "CLOUD" && archived.cloudAccountId == user &&
                archived.terminalReason == "SYNC_HISTORY_ONLY" && settings.getValue(marker) == restoredRevision) {
                com.android.everytalk.data.computer.ComputerCredentialStore(context).deleteCloudAgentInput(user, archived.id)
            }
            // 原件只算本组归档已就绪，不能伪造云端恢复标记，也不能跳过同消息的工具文件和媒体。
            if (!original && settings.getValue(marker) != restoredRevision) return ArchiveState.PENDING
            deleteConfirmedAttachmentFiles(archives.map { it.first.id })
            if (original) return ArchiveState.ORIGINAL
        } else return ArchiveState.PENDING
        return ArchiveState.READY
    }

    /** 工具文件依赖刚恢复的运行记录，媒体按原始顺序写入；缺块时不能把整组标为已完成。 */
    private suspend fun restoreMessageFiles(message: MessageEntity, entries: List<Pair<SyncAttachmentEntity, JsonObject>>): Boolean {
        val messageId = message.uuid
        var settled = true
        val toolFiles = entries.filter { it.second["role"]?.jsonPrimitive?.contentOrNull == "tool_result" }
            .groupBy { it.second.getValue("resultPath").jsonPrimitive.content }
        val existingEntries = if (toolFiles.isNotEmpty()) {
            db.agentDao().getRunByVisibleMessage(message.id)?.let { db.agentDao().getEntries(it.id) }.orEmpty()
        } else emptyList()
        if (toolFiles.isNotEmpty()) {
            settled = restoreToolFiles(toolFiles, toolResultAvailability(existingEntries), entries.first().first.sessionId, messageId)
        }
        val media = entries.filter { it.second["role"]?.jsonPrimitive?.contentOrNull in setOf(null, "media") && it.first.fileId != null }
            .groupBy { it.second["mediaId"]?.jsonPrimitive?.contentOrNull ?: it.first.id }
        // 只有原机已持有全部可读原件时才跳过下载；缺一项仍走主线的补齐与缓存迁移。
        if (media.isNotEmpty() && !hasReadableMedia(message, media.keys)) {
            val groups = media.values
            val items = groups.sortedBy { it.first().first.position }.mapNotNull { parts ->
                val restored = restoreMedia(parts) ?: return@mapNotNull null
                if (parts.any { it.second["chunkCount"] != null }) deleteConfirmedAttachmentFiles(parts.map { it.first.id })
                restored
            }
            if (items.size != groups.size) settled = false
            else db.withTransaction {
                val current = chat.getMessageByUuid(messageId)?.takeUnless { it.deleted } ?: return@withTransaction
                // 保留原机路径和保存回执；补齐缺失项，替换已失效或旧版不可共享的缓存路径。
                val next = if (current.id.startsWith("cloud:")) items else {
                    val readable = readableAttachments(current)
                    readable + items.filter { item -> readable.none { it.id == item.id } }
                }
                if (current.attachments != next) {
                    val restored = current.toMessage().copy(attachments = next).toEntity(current.sessionId).copy(
                        uuid = current.uuid, updatedAt = current.updatedAt, syncStatus = current.syncStatus, everSynced = current.everSynced)
                    chat.writeMessages(listOf(restored))
                    // 这里只换成本机可读路径，不代表内容改变；已确认版本跟随新指纹，避免无意义回传。
                    val sourceKey = "sync_resource_source:$messageId"
                    if (settings.getValue(sourceKey) == "$user:${current.storageFingerprint}") {
                        settings.insertSetting(SystemSettingEntity(sourceKey, "$user:${restored.storageFingerprint}"))
                    }
                }
            }
        }
        chat.getMessageByUuid(messageId)?.let { current ->
            if (current.id.startsWith("cloud:")) settings.insertSetting(SystemSettingEntity("sync_resource_source:$messageId", "$user:${current.storageFingerprint}"))
        }
        return settled
    }

    /** 旧消息可能只有 imageUrls；只有每个云端附件 ID 都有本机原件才无需恢复。 */
    private fun hasReadableMedia(message: MessageEntity, mediaIds: Set<String>): Boolean {
        if (message.id.startsWith("cloud:")) return false
        val local = if (message.attachments.isEmpty()) mediaItems(message) else readableAttachments(message)
        return local.map { it.id }.containsAll(mediaIds)
    }

    private fun readableAttachments(message: MessageEntity): List<SelectedMediaItem> = message.attachments.filter { item ->
        // 旧版普通文件在不能对外分享的目录，仍需走迁移。
        val oldSyncFile = item is SelectedMediaItem.GenericFile && item.filePath?.startsWith(root.path + File.separator) == true
        !oldSyncFile && materialize(item) != null
    }

    /** 只查选中消息的普通附件，不依赖执行轨迹、历史解密或整账号资源恢复。 */
    suspend fun downloadMessageFile(sessionId: String, messageId: String, mediaId: String): SelectedMediaItem.GenericFile? {
        val parts = db.syncAttachmentDao().getMessageFiles(sessionId, messageId).mapNotNull { row ->
            val metadata = settings.getValue("sync_resource_meta:${row.id}")?.let { syncJson.parseToJsonElement(it).jsonObject }
                ?: return@mapNotNull null
            val role = metadata["role"]?.jsonPrimitive?.contentOrNull
            val id = metadata["mediaId"]?.jsonPrimitive?.contentOrNull ?: row.id
            if (role in setOf(null, "media") && id == mediaId) row to metadata else null
        }
        if (parts.isEmpty()) return null
        // 与后台同步使用不同的临时文件；只在完整校验通过后原子发布到同一 FileProvider 目录。
        val staging = java.nio.file.Files.createTempDirectory(root.toPath(), "open-").toFile()
        return try {
            val restored = restoreMedia(parts, staging) as? SelectedMediaItem.GenericFile ?: return null
            restored.takeIf { db.syncAttachmentDao().getMessageFiles(sessionId, messageId).containsAll(parts.map { it.first }) }
        } finally { staging.deleteRecursively() }
    }

    private suspend fun restoreMedia(parts: List<Pair<SyncAttachmentEntity, JsonObject>>, staging: File = root): SelectedMediaItem? {
        val (attachment, metadata) = parts.maxBy { it.first.updatedAt }
        val fileAttachment = attachment.kind !in setOf("image", "thumbnail", "audio")
        val directory = if (fileAttachment) File(context.filesDir, "sync-media/${root.name}") else root
        val local = if (metadata["chunkCount"] != null) {
            val count = metadata.getValue("chunkCount").jsonPrimitive.int
            require(count in 1..1024)
            val matching = parts.filter { it.second["originalDigest"] == metadata["originalDigest"] && it.second["resourceVersion"] == metadata["resourceVersion"] }
            // 老客户端可能回传同一产物，每个索引只取一份；不混用不同版本的分片。
            val byIndex = matching.groupBy { it.second.getValue("chunkIndex").jsonPrimitive.int }
            require(byIndex.keys.all { it in 0 until count })
            if (byIndex.size != count) return null
            val infos = (0 until count).map { index ->
                val chunk = byIndex.getValue(index).maxBy { it.first.updatedAt }.first
                SyncFileInfo(requireNotNull(chunk.fileId), chunk.size, chunk.sha256, chunk.mime)
            }
            assemble(infos, metadata.getValue("originalSize").jsonPrimitive.long, metadata.getValue("originalDigest").jsonPrimitive.content, directory, staging)
        } else if (fileAttachment) {
            assemble(listOf(SyncFileInfo(requireNotNull(attachment.fileId), attachment.size, attachment.sha256, attachment.mime)),
                attachment.size, attachment.sha256, directory, staging)
        } else cachedParts(listOf(attachment.fileInfo()), staging).single()
        val mediaId = metadata["mediaId"]?.jsonPrimitive?.contentOrNull ?: attachment.id
        return when (attachment.kind) {
            "image", "thumbnail" -> SelectedMediaItem.ImageFromUri(Uri.fromFile(local), mediaId, attachment.mime, local.absolutePath)
            "audio" -> SelectedMediaItem.Audio(mediaId, attachment.mime, filePath = local.absolutePath)
            else -> SelectedMediaItem.GenericFile(Uri.fromFile(local), mediaId, attachment.name, attachment.mime, local.absolutePath)
        }
    }

    /** 同消息的短工具输出按批下载，逐份按原路径认证解密。大文件仍走完整的分块拼接校验。 */
    private suspend fun restoreToolFiles(
        groups: Map<String, List<Pair<SyncAttachmentEntity, JsonObject>>>,
        inline: Map<String, Boolean>, sessionId: String, messageId: String,
    ): Boolean {
        var complete = true
        // decryptResult 不是挂起函数，进入工具文件恢复时先确保已取得历史密钥。
        ensureUnlocked()
        val pending = mutableListOf<Pair<String, SyncAttachmentEntity>>()
        suspend fun flush() {
            if (pending.isEmpty()) return
            val files = cachedParts(pending.map { it.second.fileInfo() })
            pending.forEachIndexed { index, (path, _) ->
                decryptResult(files[index], safeResultFile(path), sessionId, messageId, path)
            }
            deleteConfirmedAttachmentFiles(pending.map { it.second.id })
            pending.clear()
        }
        for ((path, parts) in groups) {
            val metadata = parts.maxBy { it.first.updatedAt }.second
            // 旧客户端可能用多个附件 ID 发送同一块。按索引合并完全相同的块，不能用重复块抵消缺块。
            val count = metadata.getValue("chunkCount").jsonPrimitive.int
            require(count in 1..1024)
            val matching = parts.filter { it.second["originalDigest"] == metadata["originalDigest"] && it.second["resourceVersion"] == metadata["resourceVersion"] }
            val byIndex = matching.groupBy { it.second.getValue("chunkIndex").jsonPrimitive.int }
            require(byIndex.keys.all { it in 0 until count })
            if (byIndex.size != count) {
                complete = false
                continue
            }
            val chosen = (0 until count).map { index ->
                val copies = byIndex.getValue(index)
                val first = copies.first()
                require(copies.all { it.first.fileInfo() == first.first.fileInfo() &&
                    it.second["chunkCount"] == metadata["chunkCount"] && it.second["originalSize"] == metadata["originalSize"] })
                first
            }
            val target = safeResultFile(path)
            val digest = metadata.getValue("originalDigest").jsonPrimitive.content
            require(digest.matches(FILE_HASH))
            if (inline[path] != true && (!target.isFile || target.length() == 0L)) {
                val size = metadata.getValue("originalSize").jsonPrimitive.long
                // 单块密文就是完整文件，验证两份描述一致后直接解密，省去拼接副本。
                if (chosen.size == 1) {
                    val row = chosen.single().first
                    require(row.sha256 == digest && row.size == size)
                    pending += path to row
                    // 队列按一轮额度收集，实际并发由 cachedParts 控制，空出的下载位不等待同批慢请求。
                    if (pending.size == RESTORE_DOWNLOADS_PER_RUN) flush()
                    continue
                }
                flush()
                val encrypted = assemble(chosen.map { it.first.fileInfo() }, size, digest)
                decryptResult(encrypted, target, sessionId, messageId, path)
            }
            File(root, "assembled-$digest").delete()
            deleteConfirmedAttachmentFiles(chosen.map { it.first.id })
        }
        flush()
        return complete
    }

    private fun SyncAttachmentEntity.fileInfo() = SyncFileInfo(requireNotNull(fileId), size, sha256, mime)

    /** 分块解密写临时压缩文件，GCM 验证完成才解析；解压流计数防止压缩炸弹耗尽内存。 */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    private suspend fun readArchive(entries: List<Pair<SyncAttachmentEntity, JsonObject>>, messageId: String, digest: String): SyncHistoryArchive {
        val encrypted = File(root, "receive-$messageId.enc")
        val compressed = File(root, "receive-$messageId.gz")
        try {
            val parts = entries.sortedBy { it.second.getValue("chunkIndex").jsonPrimitive.int }.map { it.first.fileInfo() }
            val files = cachedParts(parts)
            encrypted.outputStream().use { output ->
                files.forEach { file -> file.inputStream().use { it.copyTo(output) } }
            }
            val epoch = 0L
            val dek = key().copyOf()
            try {
                encrypted.inputStream().use { input ->
                    val nonce = ByteArray(12); java.io.DataInputStream(input).readFully(nonce)
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(dek, "AES"), GCMParameterSpec(128, nonce))
                    cipher.updateAAD(historyAad(entries.first().first.sessionId, messageId, epoch))
                    javax.crypto.CipherInputStream(input, cipher).use { source -> compressed.outputStream().use { source.copyTo(it) } }
                }
            } finally { dek.fill(0) }
            val hash = java.security.MessageDigest.getInstance("SHA-256")
            val memoryBudget = (Runtime.getRuntime().maxMemory() / 4).coerceIn(4L * 1024 * 1024, 128L * 1024 * 1024)
            var readBytes = 0L
            val history = GZIPInputStream(compressed.inputStream()).use { gzip ->
                val bounded = object : java.io.FilterInputStream(gzip) {
                    private fun count(size: Int): Int { if (size > 0) { readBytes += size; require(readBytes <= memoryBudget) { "RESOURCE_TOO_LARGE_FOR_DEVICE" } }; return size }
                    override fun read(): Int = super.read().also { if (it >= 0) count(1) }
                    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = count(`in`.read(buffer, offset, length))
                }
                java.security.DigestInputStream(bounded, hash).use { input ->
                    syncJson.decodeFromStream(SyncHistoryArchive.serializer(), input)
                }
            }
            require(hash.digest().toHexString() == digest) { "历史归档校验失败" }
            return history
        } finally { encrypted.delete(); compressed.delete() }
    }
    /**
     * 同一文件的重复分块共享缓存路径，必须只启动一次下载，否则会并发写同一个 .part。
     * 先校验本地块，再逐批扣额度。网络层按大小和哈希验证后原子落盘，返回顺序只看原始清单。
     */
    private suspend fun cachedParts(parts: List<SyncFileInfo>, staging: File = root): List<File> {
        val unique = linkedMapOf<File, SyncFileInfo>()
        val files = parts.map { info ->
            require(isCanonicalUuid(info.fileId) && info.size > 0 && info.sha256.matches(FILE_HASH))
            val target = File(staging, "${info.fileId}-${info.sha256}")
            val previous = unique.putIfAbsent(target, info)
            require(previous == null || previous.size == info.size)
            target
        }
        val missing = unique.entries.filter { (target, info) ->
            !target.isFile || target.length() != info.size || syncFileHash(target) != info.sha256
        }
        val selected = missing.take(remainingDownloads)
        if (selected.isNotEmpty()) downloadMissing(selected.associate { it.toPair() })
        if (selected.size < missing.size) throw RestoreBatchFull()
        return files
    }

    /** 同一份预算和并发限制。跨消息时只隔离永久错误；断网、限流和取消立即停止整批。 */
    private suspend fun downloadMissing(missing: Map<File, SyncFileInfo>, isolate: Boolean = false): Map<File, Exception> {
        remainingDownloads -= missing.size
        val started = System.nanoTime()
        try {
            if (missing.size == 1) {
                val (target, info) = missing.entries.single()
                api.downloadFile(info, target)
                return emptyMap()
            }
            return coroutineScope {
                val permits = Semaphore(DOWNLOAD_PARALLELISM)
                missing.map { (target, info) -> async {
                    permits.withPermit {
                        try { api.downloadFile(info, target); null }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (error: Exception) {
                            if (!isolate) throw error
                            permanentRestoreError(error) // 暂态错误在这里重新抛出，取消其余请求。
                            target to error
                        }
                    }
                } }.awaitAll().filterNotNull().toMap()
            }
        } finally { downloadNanos += System.nanoTime() - started }
    }

    /** 工具输出使用独立 AAD 绑定路径，认证成功后才覆盖文件；失败保留原文件。 */
    private fun encryptResult(source: File, target: File, session: String, message: String, path: String) {
        val nonce = SyncCrypto.randomBytes(12)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(requireNotNull(historyDek), "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD(resultAad(session, message, path))
        val temporary = File(target.path + ".part")
        try {
            temporary.outputStream().use { output -> output.write(nonce); javax.crypto.CipherOutputStream(output, cipher).use { encrypted -> source.inputStream().use { it.copyTo(encrypted) } } }
            java.nio.file.Files.move(temporary.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        } finally { temporary.delete() }
    }

    private fun decryptResult(source: File, target: File, session: String, message: String, path: String) {
        val temporary = File(target.path + ".sync-part")
        target.parentFile?.mkdirs()
        try {
            source.inputStream().use { input ->
                val nonce = ByteArray(12); java.io.DataInputStream(input).readFully(nonce)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(requireNotNull(historyDek), "AES"), GCMParameterSpec(128, nonce))
                cipher.updateAAD(resultAad(session, message, path))
                javax.crypto.CipherInputStream(input, cipher).use { plain -> temporary.outputStream().use { plain.copyTo(it) } }
            }
            java.nio.file.Files.move(temporary.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        } finally { temporary.delete() }
    }

    private fun resultAad(session: String, message: String, path: String): ByteArray =
        JsonArray(listOf("everytalk-tool-result", user, session, message, path, "0").map(::JsonPrimitive)).toString().toByteArray(Charsets.UTF_8)

    /** 所有分块完成且整体哈希一致后才发布原文件，不能把半个文件交给图片或 Skill 加载器。 */
    private suspend fun assemble(parts: List<SyncFileInfo>, size: Long, hash: String, destination: File = root, staging: File = root): File {
        require(parts.size <= 1024 && size >= 0 && hash.matches(FILE_HASH))
        require(size == 0L || parts.isNotEmpty())
        val target = File(destination, "assembled-$hash")
        if (target.isFile && target.length() == size && syncFileHash(target) == hash) return target
        destination.mkdirs()
        val temporary = File(staging, "assembled-$hash.part")
        try {
            // 并发发起前就校验整份清单，避免错误长度触发多余请求或累加溢出。
            var remaining = size
            for (part in parts) { require(part.size in 1..remaining); remaining -= part.size }
            require(remaining == 0L)
            val files = cachedParts(parts, staging)
            temporary.outputStream().use { output ->
                files.forEach { file -> file.inputStream().use { it.copyTo(output) } }
            }
            require(syncFileHash(temporary) == hash)
            java.nio.file.Files.move(temporary.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            return target
        } finally { temporary.delete() }
    }

    private suspend fun uploadSkills() {
        for (skill in db.skillDao().getAll()) {
            val row = settings.getUserSetting("skills", skill.skillId)?.takeUnless { it.deleted } ?: continue
            val value = syncJson.parseToJsonElement(row.value).jsonObject
            if (skill.skillId !in repairingSkills && (value["fileManifest"] != null || value["manifestRef"] != null)) continue
            val version = db.skillDao().getVersion(skill.skillId, skill.currentHash) ?: continue
            val directory = File(version.rootPath)
            if (!directory.isDirectory) continue
            isolatedResource("user_settings", row.uuid, "upload:${skill.currentHash}") {
            val validated = SkillPackageValidator.validate(directory)
            require(validated.contentHash == skill.currentHash)
            val fileRefs = mutableListOf<String>()
            val manifest = validated.manifest.map { entry ->
                val local = File(directory, entry.path)
                val parts = uploadChunks(local, "application/octet-stream")
                fileRefs += parts.map { it.fileId }
                buildJsonObject { put("path", entry.path); put("size", local.length()); put("sha256", syncFileHash(local))
                    put("chunks", syncJson.encodeToJsonElement(ListSerializer(SyncFileInfo.serializer()), parts)); put("text", entry.text) }
            }
            val manifestFile = File(root, "manifest-${UUID.nameUUIDFromBytes(skill.skillId.toByteArray())}.json")
            manifestFile.writeText(JsonArray(manifest).toString())
            val manifestInfo = try { uploadFile(manifestFile, "application/octet-stream") } finally { manifestFile.delete() }
            val refs = (fileRefs + manifestInfo.fileId).distinct().map(::JsonPrimitive)
            require(refs.size <= 1024) { "Skill 文件数超过服务器合同限制" }
            db.withTransaction {
                val current = settings.getUserSetting("skills", row.key)?.takeUnless { it.deleted } ?: return@withTransaction
                if (db.skillDao().getInstallation(skill.skillId)?.currentHash != skill.currentHash) return@withTransaction
                val latest = syncJson.parseToJsonElement(current.value).jsonObject
                val next = JsonObject((latest - "fileManifest") + mapOf("manifestRef" to syncJson.encodeToJsonElement(SyncFileInfo.serializer(), manifestInfo),
                    "fileRefs" to JsonArray(refs)))
                settings.upsertUserSettings(listOf(current.copy(value = next.toString(), updatedAt = maxOf(System.currentTimeMillis(), current.updatedAt + 1), syncStatus = SyncStatus.PENDING)))
            }
            }
        }
    }

    private suspend fun restoreSkills() {
        val fileNotReady = settings.getByPrefix("sync_rejected:user_settings:")
            .filter { it.value == "FILE_NOT_READY" }.mapTo(hashSetOf()) { it.key }
        val store by lazy { RoomSyncStore(db, SyncSecretManager(context), user) }
        for (row in settings.getUserSettingsByKinds(listOf("skills")).filter { !it.deleted &&
                "sync_rejected:user_settings:${it.uuid}" !in fileNotReady }) {
            val skill = db.skillDao().getInstallation(row.key) ?: continue
            isolatedResource("user_settings", row.uuid, "receive:${row.updatedAt}") {
            // 先核对本机目标版本文件是否完整就绪，避免已安装的 Skill 每轮解码配置并重读哈希清单文件。
            val old = db.skillDao().getVersion(skill.skillId, skill.currentHash)
            if (old != null && File(old.rootPath).resolve("SKILL.md").isFile) return@isolatedResource
            val value = store.decodedSetting(row) ?: return@isolatedResource
            val manifest = value["fileManifest"] as? JsonArray ?: value["manifestRef"]?.let {
                val info = syncJson.decodeFromJsonElement(SyncFileInfo.serializer(), it)
                require(info.size <= 1024 * 1024) { "Skill 文件清单过大" }
                syncJson.parseToJsonElement(cachedParts(listOf(info)).single().readText()).jsonArray
            } ?: return@isolatedResource
            val directory = File(root, "skill-${UUID.nameUUIDFromBytes(skill.skillId.toByteArray())}-${skill.currentHash}").apply { mkdirs() }
            for (item in manifest) {
                val entry = item.jsonObject
                val path = requireNotNull(entry["path"]?.jsonPrimitive?.contentOrNull)
                require(path.isNotEmpty() && !path.contains('\\') && !path.contains(':') && !path.startsWith('/') && path.split('/').none { it == ".." || it.isEmpty() })
                val target = File(directory, path)
                require(target.canonicalPath.startsWith(directory.canonicalPath + File.separator))
                val size = entry.getValue("size").jsonPrimitive.long
                val hash = entry.getValue("sha256").jsonPrimitive.content
                val parts = entry["chunks"]?.let { syncJson.decodeFromJsonElement(ListSerializer(SyncFileInfo.serializer()), it) }
                    ?: listOf(SyncFileInfo(entry.getValue("fileId").jsonPrimitive.content, size, hash, "application/octet-stream"))
                target.parentFile?.mkdirs()
                val assembledExisted = File(root, "assembled-$hash").isFile
                val assembled = assemble(parts, size, hash)
                assembled.copyTo(target, overwrite = true)
                if (!assembledExisted) assembled.delete()
                parts.forEach { part -> File(root, "${part.fileId}-${part.sha256}").delete() }
            }
            val validated = SkillPackageValidator.validate(directory)
            require(validated.contentHash == skill.currentHash) { "Skill 文件版本校验失败" }
            db.withTransaction {
                if (db.skillDao().getInstallation(row.key)?.currentHash != skill.currentHash) return@withTransaction
                db.skillDao().upsertVersion(SkillVersionEntity(skill.skillId, skill.currentHash, null, directory.absolutePath,
                    syncJson.encodeToString(ListSerializer(SkillFileManifestEntry.serializer()), validated.manifest),
                    buildJsonObject { validated.frontmatter.forEach { (key, value) -> put(key, value) } }.toString(), skill.createdAt))
            }
            }
        }
    }

    /** 一份坏资源不能挡住其他会话；网络故障仍向上重试，永久错误按版本停止重试并显示。 */
    private suspend fun isolatedResource(entity: String, id: String, revision: String, block: suspend () -> Unit) {
        val marker = "sync_resource_failed:$entity:$id"
        if (settings.getValue(marker) == revision) return
        try {
            block()
            if (settings.getValue("sync_rejected:$entity:$id") != "FILE_NOT_READY") settings.deleteSetting("sync_rejected:$entity:$id")
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (error: SyncHttpException) {
            if (error.statusCode in setOf(401, 408, 409, 429) || error.statusCode >= 500) throw error
            settings.insertSetting(SystemSettingEntity("sync_rejected:$entity:$id", "RESOURCE_TRANSFER_FAILED"))
            settings.insertSetting(SystemSettingEntity(marker, revision))
        } catch (_: IllegalArgumentException) {
            settings.insertSetting(SystemSettingEntity("sync_rejected:$entity:$id", "RESOURCE_VALIDATION_FAILED"))
            settings.insertSetting(SystemSettingEntity(marker, revision))
        } catch (_: NoSuchElementException) {
            settings.insertSetting(SystemSettingEntity("sync_rejected:$entity:$id", "RESOURCE_VALIDATION_FAILED"))
            settings.insertSetting(SystemSettingEntity(marker, revision))
        }
    }

    private suspend fun crypt(bytes: ByteArray, session: String, message: String, encrypt: Boolean): ByteArray {
        val epoch = 0L
        val dek = key().copyOf()
        try {
            val nonce = if (encrypt) SyncCrypto.randomBytes(12) else bytes.copyOfRange(0, 12)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(if (encrypt) Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE, SecretKeySpec(dek, "AES"), GCMParameterSpec(128, nonce))
            cipher.updateAAD(historyAad(session, message, epoch))
            return if (encrypt) nonce + cipher.doFinal(bytes) else cipher.doFinal(bytes, 12, bytes.size - 12)
        } finally { dek.fill(0) }
    }

    private fun hashBytes(bytes: ByteArray): String = java.security.MessageDigest.getInstance("SHA-256").digest(bytes).toHexString()
    private fun historyAad(session: String, message: String, epoch: Long): ByteArray =
        JsonArray(listOf("everytalk-history", user, session, message, epoch.toString()).map(::JsonPrimitive)).toString().toByteArray()
    /** 工具结果只允许进入应用的结果归档目录，不能由云端路径写到配置或可执行目录。 */
    private fun safeResultFile(path: String): File {
        require(path.startsWith("agent_tool_results/") && !path.contains('\\') && !path.contains(':') && path.split('/').none { it == ".." || it.isBlank() })
        val target = File(context.filesDir, path)
        require(target.canonicalPath.startsWith(File(context.filesDir, "agent_tool_results").canonicalPath + File.separator))
        return target
    }
    private companion object {
        const val CHUNK_BYTES = 4L * 1024 * 1024
        val FILE_HASH = Regex("[0-9a-f]{64}")
        const val DOWNLOAD_PARALLELISM = 8
        const val RESTORE_PAGE_SIZE = 128
        const val RESTORE_DOWNLOADS_PER_RUN = 40
        const val RESOURCE_RESTORE_VERSION = 3 // 重试旧版被重复分块挡住的附件。
    }
}
