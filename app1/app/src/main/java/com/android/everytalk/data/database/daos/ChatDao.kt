package com.android.everytalk.data.database.daos

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import com.android.everytalk.BuildConfig
import com.android.everytalk.data.DataClass.MessageContentPart
import com.android.everytalk.data.database.entities.ChatSessionEntity
import com.android.everytalk.data.database.entities.MessageEntity
import com.android.everytalk.data.database.entities.MessageStorageState
import com.android.everytalk.data.database.entities.LightweightMessageRow
import com.android.everytalk.data.database.entities.ConversationHistoryRow
import com.android.everytalk.data.database.entities.SyncMessageRow
import com.android.everytalk.data.database.entities.toSyncEntity
import com.android.everytalk.data.database.entities.PendingMessageEntity
import com.android.everytalk.data.database.entities.RawMessageRow
import com.android.everytalk.data.database.entities.toEntity
import com.android.everytalk.data.database.entities.toMessage
import com.android.everytalk.models.SelectedMediaItem
import com.android.everytalk.data.database.entities.MessageDraftEntity
import com.android.everytalk.data.database.entities.SyncStatus
import com.android.everytalk.data.database.entities.isSyncableTextSession
import kotlinx.coroutines.flow.Flow

/**
 * 旧安装的 messages 由多次 ADD COLUMN 追加而成，物理列序与 message_drafts 不同；
 * UNION 按位置拼接，SELECT * 会把草稿的值错位塞进别的列（NOT NULL 列读到 null 即崩溃）。
 * 两边必须按列名显式列出。
 */
/** 单次按主键取整行的条数；大行仍可能超出一个 CursorWindow，但无排序，重查只是主键定位。 */
private const val MESSAGE_FETCH_CHUNK = 16

data class MessageOrderRow(val id: String, val draft: Boolean)

/** 旧版本的系统提示词；没有有效 System 消息时为 null，区别于明确保存的空字符串。 */
data class LegacySessionPrompt(val id: String, val prompt: String?)

const val MESSAGE_COLUMNS = "id, sessionId, text, contentParts, sender, reasoning, contentStarted, isError, name, timestamp, isPlaceholderName, webSearchResults, currentWebSearchStage, imageUrls, attachments, outputType, parts, executionStatus, executionSteps, executionTrace, executionFinishedAt, enabledToolIds, computerIdSnapshot, workspaceIdSnapshot, modelName, providerName, tokenUsage, contextUsageSnapshot, contextCompressionState, storageFingerprint, uuid, updated_at, deleted, sync_status, ever_synced, is_incomplete"

/** 待发和回执共用同一份白名单，一次查询带回父会话 UUID，避免每条消息重读完整会话。 */
private const val SYNC_MESSAGE_COLUMNS = """
    m.id, m.sessionId, s.uuid AS sessionUuid, m.text, m.contentParts AS contentPartsJson, m.sender,
    m.reasoning, m.contentStarted, m.isError, m.name, m.timestamp, m.outputType,
    m.executionTrace AS executionTraceJson, m.executionFinishedAt, m.enabledToolIds AS enabledToolIdsJson,
    m.modelName, m.providerName, m.tokenUsage AS tokenUsageJson, m.contextUsageSnapshot AS contextUsageSnapshotJson,
    m.uuid, m.updated_at, m.deleted, m.sync_status, m.ever_synced, m.is_incomplete
"""

@Dao
interface ChatDao {
    /** 记忆第一阶段的候选：闲置足够久、在时间窗内、有正式正文的文字会话，按最近活动排序。 */
    @Query("""
        SELECT s.id AS conversationId, COALESCE(s.title, '') AS title, MAX(m.timestamp) AS lastMessageAt, COUNT(*) AS messageCount
        FROM chat_sessions s INNER JOIN messages m ON m.sessionId = s.id
        WHERE s.deleted = 0 AND s.isImageGeneration = 0 AND m.deleted = 0 AND m.isError = 0 AND m.isPlaceholderName = 0
          AND m.sender IN ('User', 'AI') AND length(trim(m.text)) > 0
          AND s.id NOT IN ('last_open_chat_v1', 'last_open_image_generation_v1') AND s.id != :excludeConversationId
        GROUP BY s.id
        HAVING lastMessageAt < :idleBefore AND lastMessageAt >= :since
        ORDER BY lastMessageAt DESC
    """)
    suspend fun memoryConversationCandidates(excludeConversationId: String, idleBefore: Long, since: Long): List<MemoryConversationCandidate>

    @Query("""
        SELECT sender, text, timestamp FROM messages
        WHERE sessionId = :conversationId AND deleted = 0 AND isError = 0 AND isPlaceholderName = 0
          AND sender IN ('User', 'AI') AND length(trim(text)) > 0
        ORDER BY timestamp ASC, uuid ASC
    """)
    suspend fun memoryConversationTranscript(conversationId: String): List<MemoryTranscriptLine>

    @Query("SELECT id FROM chat_sessions WHERE deleted = 1")
    suspend fun deletedConversationIds(): List<String>

    /**
     * 只检索正式保存的用户/AI 正文，过滤墓碑、草稿、占位消息和内部恢复快照。
     * instr 按字面匹配关键词，% 和 _ 不会变成通配符；片段在数据库内截取，避免加载全部历史。
     * 默认跨会话检索；指定来源会话后可分页读取其上下文，contentOffset 按 Unicode 字符续读长消息。
     * ponytail: 复用 SQLite 扫描正文，暂不新增索引表；历史量导致明显延迟时再迁移到全文索引。
     */
    @Query("""
        SELECT m.sessionId AS conversationId, substr(COALESCE(s.title, ''), 1, 120) AS title,
               m.id AS messageId, m.sender, m.timestamp,
               substr(m.text, COALESCE(:contentOffset, MAX(0, instr(lower(m.text), lower(:query)) - 121)) + 1, :excerptCharacters) AS text,
               COALESCE(:contentOffset, MAX(0, instr(lower(m.text), lower(:query)) - 121)) AS snippetOffset,
               length(m.text) AS totalCharacters
        FROM messages m INNER JOIN chat_sessions s ON s.id = m.sessionId
        WHERE m.deleted = 0 AND s.deleted = 0 AND m.isError = 0 AND m.isPlaceholderName = 0
          AND m.sender IN ('User', 'AI') AND length(trim(m.text)) > 0
          AND s.id NOT IN ('last_open_chat_v1', 'last_open_image_generation_v1')
          AND (:conversationId IS NOT NULL OR m.sessionId != :currentConversationId)
          AND (:conversationId IS NULL OR m.sessionId = :conversationId)
          AND (:messageId IS NULL OR m.id = :messageId)
          AND (:startTime IS NULL OR m.timestamp >= :startTime)
          AND (:endTime IS NULL OR m.timestamp < :endTime)
          AND (:query = '' OR instr(lower(m.text), lower(:query)) > 0 OR instr(lower(COALESCE(s.title, '')), lower(:query)) > 0)
        ORDER BY m.timestamp DESC, m.uuid ASC
        LIMIT :limit OFFSET :offset
    """)
    suspend fun searchConversationHistory(
        currentConversationId: String,
        query: String,
        conversationId: String?,
        messageId: String?,
        startTime: Long?,
        endTime: Long?,
        contentOffset: Int?,
        excerptCharacters: Int,
        limit: Int,
        offset: Int,
    ): List<ConversationHistoryRow>

    /** 分页补传既有消息资源，避免一次加载所有历史正文；文字和图片历史共用附件合同。 */
    @Query("SELECT * FROM messages WHERE deleted=0 AND sessionId IN (SELECT id FROM chat_sessions WHERE deleted=0 AND id NOT IN ('last_open_chat_v1','last_open_image_generation_v1')) ORDER BY timestamp DESC, uuid LIMIT :limit OFFSET :offset")
    suspend fun getResourceSyncMessages(limit: Int, offset: Int): List<MessageEntity>

    /**
     * 只给用户确认上传时已经在本机的云端消息建立重传清单。旧版全局开关无法区分来源，
     * 升级时排除已有云端附件的消息，防止用尚未解密的简版消息替换完整归档。
     */
    @Query("""
        INSERT OR REPLACE INTO system_settings (`key`, value)
        SELECT 'sync_resource_republish:' || uuid, 'true' FROM messages
        WHERE deleted = 0 AND id GLOB 'cloud:*' AND (:legacy = 0 OR (
            NOT EXISTS (SELECT 1 FROM system_settings WHERE `key` = 'sync_message_fields:' || messages.uuid)
            AND uuid NOT IN (SELECT messageId FROM sync_attachments WHERE deleted = 0 AND sync_status = 'SYNCED')
        ))
    """)
    suspend fun snapshotCloudRepublish(legacy: Boolean)

    /**
     * 按回执主键过滤当前账号已确认或已失败的同版本消息，不把整份历史回执读入内存。
     * 云端占位仍须明确重传；失效文件修复绕过两种回执，但不能恢复已删除的消息或会话。
     */
    @Query("""
        SELECT id, storageFingerprint, uuid, updated_at, deleted, sync_status, ever_synced FROM messages
        WHERE deleted = 0 AND sessionId IN (SELECT id FROM chat_sessions WHERE deleted=0 AND id NOT IN ('last_open_chat_v1','last_open_image_generation_v1'))
          AND (uuid IN (:repairing) OR (
              (id NOT GLOB 'cloud:*' OR EXISTS (
                  SELECT 1 FROM system_settings WHERE `key` = 'sync_resource_republish:' || messages.uuid
              )) AND NOT EXISTS (
                  SELECT 1 FROM system_settings WHERE `key` = 'sync_resource_source:' || messages.uuid
                    AND value = :accountId || ':' || messages.storageFingerprint
              ) AND NOT EXISTS (
                  SELECT 1 FROM system_settings WHERE `key` = 'sync_resource_failed:' || messages.uuid
                    AND value = :accountId || ':' || messages.storageFingerprint
              )
          ))
        ORDER BY timestamp DESC, uuid
    """)
    suspend fun getResourceSyncCandidates(accountId: String, repairing: List<String>): List<MessageStorageState>

    /** 资源补传扫描的轻量聚合戳：消息或会话任一增删改均变化，用于空轮跳过全表关联子查询。 */
    @Query("""
        SELECT (SELECT COUNT(*) || ':' || COALESCE(MAX(rowid), 0) || ':' || COALESCE(SUM(rowid), 0) || ':' || COALESCE(MAX(updated_at), 0) || ':' || COALESCE(SUM(updated_at), 0) || ':' || COALESCE(SUM(deleted), 0) FROM messages)
            || '|' || (SELECT COUNT(*) || ':' || COALESCE(SUM(deleted), 0) FROM chat_sessions)
    """)
    suspend fun resourceUploadStamp(): String

    /** 摘要用独立附件同步，挂到压缩时已经存在的正式消息，不能依赖稍后才产生的云端回复。 */
    @Query("SELECT * FROM messages WHERE sessionId = :sessionId AND deleted = 0 AND timestamp <= :createdAt ORDER BY timestamp DESC, uuid LIMIT 1")
    suspend fun getCompactionSyncAnchor(sessionId: String, createdAt: Long): MessageEntity?
    /** 复用消息的会话、时间索引，每个待迁移会话只取最新一条有效的系统提示词。 */
    @Query("""
        SELECT s.id, (SELECT m.text FROM messages m WHERE m.sessionId = s.id AND m.sender = 'System'
            AND m.isPlaceholderName = 0 AND m.deleted = 0 ORDER BY m.timestamp DESC LIMIT 1) AS prompt
        FROM chat_sessions s WHERE s.id IN (:sessionIds) AND s.deleted = 0
    """)
    suspend fun getLegacySystemPrompts(sessionIds: List<String>): List<LegacySessionPrompt>
    @Query("UPDATE chat_sessions SET sync_status = 'LOCAL_ONLY' WHERE isImageGeneration = 0")
    suspend fun keepTextSessionsLocal()

    @Query("UPDATE messages SET sync_status = 'LOCAL_ONLY', ever_synced = 0 WHERE sessionId IN (SELECT id FROM chat_sessions WHERE isImageGeneration = 0)")
    suspend fun keepTextMessagesLocal()

    @Transaction
    suspend fun keepAllTextLocal() { keepTextSessionsLocal(); keepTextMessagesLocal() }

    @Query("DELETE FROM chat_sessions WHERE isImageGeneration = 0")
    suspend fun clearTextSyncData()

    /** 请求一旦可能抵达服务器，删除必须留下墓碑；先持久化，防止杀进程丢失删除义务。 */
    @Query("UPDATE messages SET ever_synced = 1 WHERE uuid IN (:uuids)")
    suspend fun reserveUploadingMessages(uuids: List<String>)
    @Upsert
    suspend fun writeSession(session: ChatSessionEntity)

    @Upsert
    suspend fun writeMessages(messages: List<MessageEntity>)

    @Query("SELECT id, storageFingerprint, uuid, updated_at, deleted, sync_status, ever_synced FROM messages WHERE sessionId = :sessionId")
    suspend fun getMessageStorageStates(sessionId: String): List<MessageStorageState>

    /** 内部读取包含删除记录，防止 Upsert 把旧快照复活。页面只能使用过滤查询。 */
    @Query("SELECT * FROM chat_sessions WHERE id = :sessionId")
    suspend fun getStoredSession(sessionId: String): ChatSessionEntity?

    /** 同步按服务器 UUID 查找，不把远端 UUID 当成 UI 的本地会话 ID 使用。 */
    @Query("SELECT * FROM chat_sessions WHERE uuid = :uuid LIMIT 1")
    suspend fun getSessionByUuid(uuid: String): ChatSessionEntity?

    @Query("SELECT * FROM messages WHERE id = :id OR uuid = :uuid LIMIT 1")
    suspend fun getStoredMessage(id: String, uuid: String): MessageEntity?

    @Query("SELECT * FROM messages WHERE uuid = :uuid LIMIT 1")
    suspend fun getMessageByUuid(uuid: String): MessageEntity?

    // 只解析引用时不要整行读：大回复的执行轨迹每行近 1MB，循环里逐条整行解码会堆出上百 MB 垃圾。
    @Query("SELECT uuid FROM messages WHERE id = :id OR uuid = :uuid LIMIT 1")
    suspend fun getStoredMessageUuid(id: String, uuid: String): String?

    @Query("SELECT id FROM messages WHERE uuid = :uuid LIMIT 1")
    suspend fun getMessageIdByUuid(uuid: String): String?

    /** 只给活跃的云端占位预取附件；本机原件仍逐条核对回执。每批最多 40 个 UUID，不读取正文。 */
    @Query("""
        SELECT m.uuid FROM messages m JOIN chat_sessions s ON s.id = m.sessionId
        WHERE m.uuid IN (:uuids) AND m.deleted = 0 AND s.deleted = 0 AND m.id = 'cloud:' || m.uuid
    """)
    suspend fun getCloudRestoreUuids(uuids: List<String>): List<String>

    /** 跨设备引用只认同步 UUID；兼容旧归档里的原设备 ID，不重复散列已经是 UUID 的引用。 */
    suspend fun resolveMessageSyncUuid(reference: String): String =
        getStoredMessageUuid(reference, reference)
            ?: reference.removePrefix("cloud:").takeIf { runCatching { java.util.UUID.fromString(it).toString() == it }.getOrDefault(false) }
            ?: com.android.everytalk.data.database.entities.localSyncUuid("messages", reference)

    /** 会话引用同理：按同步 UUID 换成这台设备上的会话 ID，还没到就留 cloud:UUID。 */
    suspend fun resolveLocalSessionReference(reference: String): String {
        val uuid = reference.removePrefix("cloud:")
        return getSessionByUuid(uuid)?.id ?: "cloud:$uuid"
    }

    /** 引用先到、消息后到时仍返回最终的本机 ID；真正到达后无需重排或创建替身消息。 */
    suspend fun resolveLocalMessageReference(reference: String): String {
        val uuid = resolveMessageSyncUuid(reference)
        return getMessageIdByUuid(uuid) ?: "cloud:$uuid"
    }

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRemoteSession(session: ChatSessionEntity): Long

    @Update
    suspend fun updateRemoteSession(session: ChatSessionEntity): Int

    /** messages 是 append-only；UUID 冲突时由 SQLite 直接忽略，绝不覆盖本地正文。 */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRemoteMessage(message: MessageEntity): Long

    @Query("UPDATE messages SET uuid = :uuid WHERE id = :id AND uuid = :rehashedUuid AND ever_synced = 0 AND NOT EXISTS (SELECT 1 FROM messages WHERE uuid = :uuid)")
    suspend fun restoreRemoteMessageUuid(id: String, rehashedUuid: String, uuid: String)

    @Query("UPDATE messages SET deleted = 1, sync_status = 'SYNCED', ever_synced = 1 WHERE uuid = :uuid")
    suspend fun markRemoteMessageDeleted(uuid: String): Int

    /** 远端会话墓碑到达时清理该会话的本地消息；会话本身由同步层单独保留墓碑。 */
    @Query("DELETE FROM messages WHERE sessionId = :sessionId")
    suspend fun deleteMessagesForRemoteDeletedSession(sessionId: String)

    @Upsert
    suspend fun writeDrafts(drafts: List<MessageDraftEntity>)

    @Query("SELECT * FROM message_drafts WHERE sessionId = :sessionId")
    suspend fun getDrafts(sessionId: String): List<MessageDraftEntity>

    @Query("SELECT * FROM message_drafts WHERE sessionId = :sessionId AND id = :messageId LIMIT 1")
    suspend fun getDraft(sessionId: String, messageId: String): MessageDraftEntity?

    /** 云端正式消息可能先于 SSE 终态到达，同步必须按 UUID 沿用草稿的本机 ID。 */
    @Query("SELECT * FROM message_drafts WHERE uuid = :uuid LIMIT 1")
    suspend fun getDraftByUuid(uuid: String): MessageDraftEntity?

    @Query("SELECT * FROM message_drafts")
    suspend fun getAllDrafts(): List<MessageDraftEntity>

    @Query("DELETE FROM message_drafts WHERE sessionId = :sessionId AND id IN (:messageIds)")
    suspend fun deleteDrafts(sessionId: String, messageIds: List<String>)

    /** 未上传过的消息没有服务器删除义务，直接清理；曾上传的消息留下不可逆删除标记。 */
    @Query("DELETE FROM messages WHERE sessionId = :sessionId AND id IN (:messageIds) AND ever_synced = 0 AND sync_status != 'SYNCED'")
    suspend fun deleteNeverSyncedMessages(sessionId: String, messageIds: List<String>)

    @Query("UPDATE messages SET deleted = 1, updated_at = :now, ever_synced = 1, sync_status = 'PENDING' WHERE sessionId = :sessionId AND id IN (:messageIds) AND deleted = 0 AND (ever_synced = 1 OR sync_status = 'SYNCED')")
    suspend fun markSyncedMessagesDeleted(sessionId: String, messageIds: List<String>, now: Long)

    @Transaction
    suspend fun deleteMessagesByIds(sessionId: String, messageIds: List<String>) {
        deleteNeverSyncedMessages(sessionId, messageIds)
        markSyncedMessagesDeleted(sessionId, messageIds, System.currentTimeMillis())
        deleteDrafts(sessionId, messageIds)
    }

    /** 更新会话时保留 UUID 与删除状态。消息身份变化不应重建会话。 */
    @Transaction
    suspend fun insertSession(session: ChatSessionEntity) {
        val stored = getStoredSession(session.id)
        if (stored?.deleted == true) return
        val changed = stored == null || stored.title != session.title || stored.lastModifiedTimestamp != session.lastModifiedTimestamp
        if (changed) writeSession(session.copy(
            uuid = stored?.uuid ?: session.uuid,
            updatedAt = maxOf(System.currentTimeMillis(), (stored?.updatedAt ?: 0L) + 1),
            syncStatus = if (isSyncableTextSession(session.id, session.isImageGeneration)) SyncStatus.PENDING else SyncStatus.LOCAL_ONLY,
        ))
    }

    /**
     * 普通保存、后台附件补写和草稿定稿共用一个正式消息边界。
     * 变化记录才读取完整旧行，保留原 UUID、同步状态和“曾上传”信息；未同步字段可以更新。
     */
    @Transaction
    suspend fun upsertMessages(messages: List<MessageEntity>, debug: Boolean = BuildConfig.DEBUG) {
        messages.forEach { page ->
            val session = getStoredSession(page.sessionId) ?: error("消息缺少所属会话")
            if (session.deleted) return@forEach
            val stored = getStoredMessage(page.id, page.uuid)
            val incoming = stored?.let(page::keepingStoredPadding) ?: page
            if (stored != null) {
                // last-open 是设备恢复快照而非正式历史，允许更新但仍不可复活删除记录。
                val isSnapshot = session.id == "last_open_chat_v1" || session.id == "last_open_image_generation_v1"
                if (!isSnapshot && !acceptFormalMessageUpdate(stored, incoming, debug)) return@forEach
                if (isSnapshot && stored.deleted) return@forEach
                if (stored.storageFingerprint != incoming.storageFingerprint) writeMessages(listOf(incoming.copy(
                    id = stored.id, uuid = stored.uuid, syncStatus = stored.syncStatus, updatedAt = stored.updatedAt,
                    everSynced = stored.everSynced || stored.syncStatus == SyncStatus.SYNCED,
                )))
            } else {
                val draft = getDraft(incoming.sessionId, incoming.id)?.message
                writeMessages(listOf(incoming.copy(
                    uuid = draft?.uuid ?: incoming.uuid,
                    updatedAt = System.currentTimeMillis(),
                    syncStatus = if (isSyncableTextSession(session.id, session.isImageGeneration)) SyncStatus.PENDING else SyncStatus.LOCAL_ONLY,
                )))
            }
            deleteDrafts(incoming.sessionId, listOf(incoming.id))
        }
    }

    @Transaction
    suspend fun saveSessionWithMessages(
        session: ChatSessionEntity,
        messages: List<MessageEntity>,
        sessionChanged: Boolean = true,
        draftIds: Set<String> = emptySet(),
        debug: Boolean = BuildConfig.DEBUG,
        removeMissingMessages: Boolean = true,
        // 非空时，缺席消息只有在这个集合里（页面确实见过）才删除；同步后到达的消息不受旧快照影响。
        removableMessageIds: Set<String>? = null,
    ) {
        // 先读取 ID 和摘要，只写新增或真实变化的消息。长会话追加一条消息时不会重写全部历史。
        if (getStoredSession(session.id)?.deleted == true) return
        val storedStates = getMessageStorageStates(session.id).associateBy { it.id }
        val incomingIds = messages.mapTo(hashSetOf()) { it.id }
        // 草稿只写草稿表。云端可能已把同 ID 回复定稿；迟到的页面草稿不是正式消息更新，
        // 必须保留库内终稿，不能把空占位/半截输出拿去覆盖并触发正式消息保护。
        val changedMessages = messages.filter {
            it.id !in draftIds && storedStates[it.id]?.storageFingerprint != it.storageFingerprint
        }
        // 批量 UI 快照可能早于同步拉取，不凭缺席推断删除；编辑与重答等完整保存仍清理替换消息。
        val removedIds = if (removeMissingMessages) storedStates.values.filter {
            !it.deleted && it.id !in incomingIds && (removableMessageIds == null || it.id in removableMessageIds)
        }.map { it.id } else emptyList()

        // @Transaction 保证会话、变化消息和删除结果一起提交，任何一步失败都会保留旧数据。
        if (sessionChanged || getStoredSession(session.id) == null) insertSession(session)
        if (changedMessages.isNotEmpty()) upsertMessages(changedMessages, debug)
        if (removedIds.isNotEmpty()) deleteMessagesByIds(session.id, removedIds)
        val existingDrafts = getDrafts(session.id).associateBy { it.message.id }
        val drafts = messages.filter { it.id in draftIds && storedStates[it.id] == null }.map { message ->
            MessageDraftEntity(message.copy(uuid = existingDrafts[message.id]?.message?.uuid ?: message.uuid, syncStatus = SyncStatus.LOCAL_ONLY))
        }
        if (drafts.isNotEmpty()) writeDrafts(drafts)
        if (removeMissingMessages) {
            val removedDrafts = existingDrafts.keys.filter {
                it !in incomingIds && (removableMessageIds == null || it in removableMessageIds)
            }
            if (removedDrafts.isNotEmpty()) deleteDrafts(session.id, removedDrafts)
        }
    }
    
    @Query("SELECT * FROM chat_sessions WHERE deleted = 0 AND (:isImageGen IS NULL OR isImageGeneration = :isImageGen) ORDER BY lastModifiedTimestamp DESC")
    suspend fun getAllSessions(isImageGen: Boolean?): List<ChatSessionEntity>

    @Query("SELECT * FROM chat_sessions WHERE deleted = 0 AND id = :sessionId LIMIT 1")
    suspend fun getSession(sessionId: String): ChatSessionEntity?

    @Query("UPDATE chat_sessions SET title = :title, updated_at = MAX(:now, updated_at + 1), sync_status = CASE WHEN id NOT IN ('last_open_chat_v1', 'last_open_image_generation_v1') THEN 'PENDING' ELSE 'LOCAL_ONLY' END WHERE id = :sessionId AND deleted = 0")
    suspend fun updateSessionTitle(sessionId: String, title: String, now: Long = System.currentTimeMillis())

    // 旧数据的问题与回复可能共用同一毫秒。相同时间先问题后回复，再按同步 UUID 排序，
    // 不能依赖插入顺序或本机 ID，否则另一台手机会把回复排到问题之前。
    // 先只排序轻量列，再按主键分批取整行：带执行轨迹的行近 1MB，整行参与 UNION+ORDER BY 时，
    // 每装满一个 CursorWindow 就要把整个排序重跑一遍，几百条消息的长会话读取时间按平方增长（骨架屏久久不退）。
    // 不加 @Transaction：Room 的事务走唯一写连接，会排在同步的长写事务后面干等。每批都是独立的一致快照，
    // 两步之间并发新增的消息下次刷新再出现、被删的直接缺席；页面只删自己见过的消息，缺席不会误删。
    suspend fun getMessagesForSession(sessionId: String): List<MessageEntity> {
        val order = getMessageOrderForSession(sessionId)
        val (draftOrder, formalOrder) = order.partition { it.draft }
        val formal = formalOrder.map { it.id }.chunked(MESSAGE_FETCH_CHUNK).flatMap { getMessageRowsByIds(it) }.associateBy { it.id }
        val drafts = draftOrder.map { it.id }.chunked(MESSAGE_FETCH_CHUNK).flatMap { getDraftRowsByIds(it) }.associateBy { it.id }
        return order.mapNotNull { if (it.draft) drafts[it.id] else formal[it.id] }
    }

    @Query("SELECT id, draft FROM (SELECT id, 0 AS draft, sessionId, timestamp, sender, uuid FROM messages WHERE deleted = 0 UNION ALL SELECT id, 1 AS draft, sessionId, timestamp, sender, uuid FROM message_drafts) WHERE sessionId = :sessionId AND sessionId IN (SELECT id FROM chat_sessions WHERE deleted = 0) ORDER BY timestamp ASC, CASE sender WHEN 'System' THEN 0 WHEN 'User' THEN 1 WHEN 'AI' THEN 2 ELSE 3 END, uuid ASC")
    suspend fun getMessageOrderForSession(sessionId: String): List<MessageOrderRow>

    @Query("SELECT $MESSAGE_COLUMNS FROM messages WHERE deleted = 0 AND id IN (:ids)")
    suspend fun getMessageRowsByIds(ids: List<String>): List<MessageEntity>

    @Query("SELECT $MESSAGE_COLUMNS FROM message_drafts WHERE id IN (:ids)")
    suspend fun getDraftRowsByIds(ids: List<String>): List<MessageEntity>

    @Query("SELECT * FROM (SELECT $MESSAGE_COLUMNS FROM messages WHERE deleted = 0 UNION ALL SELECT $MESSAGE_COLUMNS FROM message_drafts) WHERE sessionId = :sessionId AND id = :messageId AND sessionId IN (SELECT id FROM chat_sessions WHERE deleted = 0) LIMIT 1")
    suspend fun getMessage(sessionId: String, messageId: String): MessageEntity?

    /** 后台 Agent 下载完成时，只更新原消息的附件，避免依赖当前打开的会话。 */
    @Transaction
    suspend fun appendDownloadedAttachment(sessionId: String, messageId: String, attachment: SelectedMediaItem.GenericFile): Boolean {
        val message = getMessage(sessionId, messageId) ?: return false
        if (message.attachments.none { it.id == attachment.id }) {
            val updated = message.toMessage().copy(attachments = message.attachments + attachment).toEntity(sessionId)
                .copy(uuid = message.uuid)
            if (getDraft(sessionId, messageId) != null) writeDrafts(listOf(MessageDraftEntity(updated)))
            else upsertMessages(listOf(updated))
        }
        return true
    }

    @Query("SELECT EXISTS(SELECT 1 FROM agent_runs WHERE visibleAssistantMessageId = :messageId AND executionOwner = 'CLOUD')")
    suspend fun hasCloudRunForMessage(messageId: String): Boolean

    /** 只收尾本机残留草稿；云端即使没有本机 Job 仍在服务器执行，必须保留到后端定稿。 */
    @Transaction
    suspend fun recoverInterruptedDrafts() {
        getAllDrafts().forEach { draft ->
            val message = draft.message
            if (hasCloudRunForMessage(message.id)) return@forEach
            val session = getStoredSession(message.sessionId)
            val hasContent = message.text.isNotBlank() || !message.reasoning.isNullOrBlank() ||
                message.attachments.isNotEmpty() || !message.imageUrls.isNullOrEmpty()
            if (session != null && !session.deleted && hasContent && getStoredMessage(message.id, message.uuid) == null) {
                val recovered = message.toMessage().copy(
                    isIncomplete = true, executionStatus = "INTERRUPTED", executionFinishedAt = System.currentTimeMillis(),
                ).toEntity(message.sessionId).copy(uuid = message.uuid)
                upsertMessages(listOf(recovered))
            }
            deleteDrafts(message.sessionId, listOf(message.id))
        }
    }

    /**
     * 仅读取同步白名单列；会话删除只上传会话变更，不能再发送其子消息。
     * 本地搜索、附件和工具字段很大，不能在这里使用 SELECT *。
     */
    @Query("""
        SELECT $SYNC_MESSAGE_COLUMNS FROM messages m JOIN chat_sessions s ON s.id = m.sessionId
        WHERE m.sync_status = 'PENDING' AND m.sender IN ('User', 'AI', 'System', 'Tool') AND m.isPlaceholderName = 0
          AND s.deleted = 0 AND s.id NOT IN ('last_open_chat_v1', 'last_open_image_generation_v1')
        ORDER BY m.timestamp ASC, CASE m.sender WHEN 'System' THEN 0 WHEN 'User' THEN 1 WHEN 'AI' THEN 2 ELSE 3 END,
                 m.uuid ASC LIMIT :limit
    """)
    suspend fun getPendingSyncMessageRows(limit: Int = Int.MAX_VALUE): List<SyncMessageRow>

    /** 云端任务提交清单的候选：本会话尚未上云的原消息加本轮问题，筛选与常规推送一致；cloud: 来自云端，不回传。 */
    @Query("SELECT uuid FROM messages WHERE sessionId = :sessionId AND deleted = 0 AND (sync_status = 'PENDING' OR id = :userMessageId) AND sender IN ('User', 'AI', 'System', 'Tool') AND isPlaceholderName = 0 AND id NOT LIKE 'cloud:%' ORDER BY timestamp ASC, CASE sender WHEN 'System' THEN 0 WHEN 'User' THEN 1 WHEN 'AI' THEN 2 ELSE 3 END, uuid ASC")
    suspend fun getSubmissionMessageUuids(sessionId: String, userMessageId: String): List<String>

    /** 保留旧 DAO 调用方的实体返回类型；真正的 Room 查询仍使用轻量投影。 */
    suspend fun getPendingSyncMessages(limit: Int = Int.MAX_VALUE): List<MessageEntity> =
        getPendingSyncMessageRows(limit).map { it.toSyncEntity() }

    /** 上传 ACK 后只读取同步白名单，避免为版本确认加载无关的大字段。 */
    @Query("SELECT $SYNC_MESSAGE_COLUMNS FROM messages m LEFT JOIN chat_sessions s ON s.id = m.sessionId WHERE m.uuid = :uuid LIMIT 1")
    suspend fun getSyncMessageByUuid(uuid: String): SyncMessageRow?

    @Query("SELECT * FROM chat_sessions WHERE sync_status = 'PENDING' AND id NOT IN ('last_open_chat_v1', 'last_open_image_generation_v1') LIMIT :limit")
    suspend fun getPendingSyncSessions(limit: Int = Int.MAX_VALUE): List<ChatSessionEntity>

    /** session_deleted 已明确拒绝内容：丢弃待上传行，不再反复推送。 */
    @Query("DELETE FROM messages WHERE uuid = :uuid")
    suspend fun discardMessageByUuid(uuid: String)

    /** 服务器确认后持久化历史事实；只有当前未删除内容才可从 PENDING 变为 SYNCED。 */
    @Query("UPDATE messages SET ever_synced = 1, sync_status = CASE WHEN deleted = 0 THEN 'SYNCED' ELSE sync_status END WHERE uuid IN (:uuids)")
    suspend fun markMessagesSynced(uuids: List<String>)

    /** 只有上传前后修改版本一致，才能把待同步变更标记为已同步。 */
    @Query("UPDATE messages SET ever_synced = 1, sync_status = 'SYNCED' WHERE uuid = :uuid AND updated_at = :version AND sync_status = 'PENDING'")
    suspend fun markMessageSyncedIfVersion(uuid: String, version: Long): Int

    @Query("UPDATE messages SET sync_status = 'LOCAL_ONLY' WHERE uuid = :uuid AND updated_at = :version")
    suspend fun markMessageRejectedIfVersion(uuid: String, version: Long): Int

    /** 只恢复同步系统判定为可重试的旧失败消息；用户主动保留本地的数据没有失败记录，不会被碰到。 */
    @Query("UPDATE messages SET sync_status = 'PENDING' WHERE uuid = :uuid")
    suspend fun markMessagePendingByUuid(uuid: String): Int

    @Query("DELETE FROM messages WHERE uuid = :uuid AND ever_synced = 0")
    suspend fun deleteNeverSyncedMessageByUuid(uuid: String): Int

    @Query("UPDATE messages SET sync_status = 'PENDING' WHERE sessionId NOT LIKE 'last_open_%'")
    suspend fun markAllTextMessagesPending()

    @Query("UPDATE chat_sessions SET sync_status = 'PENDING' WHERE id NOT LIKE 'last_open_%'")
    suspend fun markAllTextSessionsPending()

    /** 旧版本把图片历史留在 LOCAL_ONLY；图片同步上线时只迁移图片会话，不能影响文字保留决定。 */
    @Query("UPDATE chat_sessions SET sync_status = 'PENDING' WHERE isImageGeneration = 1 AND id NOT LIKE 'last_open_%'")
    suspend fun markImageSessionsPending()

    @Query("UPDATE messages SET sync_status = 'PENDING' WHERE sessionId IN (SELECT id FROM chat_sessions WHERE isImageGeneration = 1 AND id NOT LIKE 'last_open_%')")
    suspend fun markImageMessagesPending()

    @Query("UPDATE chat_sessions SET sync_status = 'SYNCED' WHERE uuid = :uuid AND updated_at = :version AND sync_status = 'PENDING'")
    suspend fun markSessionSyncedIfVersion(uuid: String, version: Long): Int

    @Query("UPDATE chat_sessions SET sync_status = 'LOCAL_ONLY' WHERE uuid = :uuid AND updated_at = :version")
    suspend fun markSessionRejectedIfVersion(uuid: String, version: Long): Int

    /** 只恢复同步系统判定为可重试的旧失败会话。 */
    @Query("UPDATE chat_sessions SET sync_status = 'PENDING' WHERE uuid = :uuid")
    suspend fun markSessionPendingByUuid(uuid: String): Int

    @Transaction // 全量结果必然分段重查，与 getMessagesForSession 同理需固定事务快照
    @Query(
        """
        SELECT id, sessionId, text, contentParts AS contentPartsJson, sender, reasoning, contentStarted, isError, name, timestamp,
               isPlaceholderName, webSearchResults AS webSearchResultsJson,
               currentWebSearchStage, imageUrls AS imageUrlsJson, attachments AS attachmentsJson,
               outputType, parts AS partsJson, executionStatus,
               executionSteps AS executionStepsJson,
               executionTrace AS executionTraceJson,
               executionFinishedAt,
               enabledToolIds AS enabledToolIdsJson, computerIdSnapshot, workspaceIdSnapshot,
               modelName, providerName,
               tokenUsage AS tokenUsageJson,
               contextUsageSnapshot AS contextUsageSnapshotJson,
               contextCompressionState AS contextCompressionStateJson, is_incomplete
        FROM (SELECT $MESSAGE_COLUMNS FROM messages WHERE deleted = 0 UNION ALL SELECT $MESSAGE_COLUMNS FROM message_drafts)
        WHERE sessionId IN (
            SELECT id FROM chat_sessions WHERE deleted = 0 AND (:isImageGen IS NULL OR isImageGeneration = :isImageGen)
        )
        ORDER BY sessionId ASC, timestamp ASC, CASE sender WHEN 'System' THEN 0 WHEN 'User' THEN 1 WHEN 'AI' THEN 2 ELSE 3 END, uuid ASC
        """
    )
    suspend fun getRawMessagesForMode(isImageGen: Boolean?): List<RawMessageRow>

    @Transaction // 全量结果必然分段重查，与 getMessagesForSession 同理需固定事务快照
    @Query(
        """
        SELECT id, sessionId, text, sender, timestamp, isPlaceholderName
        FROM (
            SELECT id, sessionId, text, sender, timestamp, isPlaceholderName, uuid FROM messages WHERE deleted = 0
            UNION ALL
            SELECT id, sessionId, text, sender, timestamp, isPlaceholderName, uuid FROM message_drafts
        )
        WHERE sessionId IN (
            SELECT id FROM chat_sessions WHERE deleted = 0 AND (:isImageGen IS NULL OR isImageGeneration = :isImageGen)
        )
        ORDER BY sessionId ASC, timestamp ASC, CASE sender WHEN 'System' THEN 0 WHEN 'User' THEN 1 WHEN 'AI' THEN 2 ELSE 3 END, uuid ASC
        """
    )
    suspend fun getLightweightMessagesForMode(isImageGen: Boolean?): List<LightweightMessageRow>

    @Query(
        "SELECT * FROM pending_messages WHERE conversationId = :conversationId " +
            "ORDER BY queuePosition ASC, id ASC",
    )
    fun observePendingMessages(conversationId: String): Flow<List<PendingMessageEntity>>

    @Query(
        "SELECT COALESCE(MAX(queuePosition), -1) + 1 FROM pending_messages " +
            "WHERE conversationId = :conversationId",
    )
    suspend fun nextPendingQueuePosition(conversationId: String): Long

    @Insert
    suspend fun insertPendingMessage(message: PendingMessageEntity)

    /** 同一事务内分配位置并插入，快速连续发送也不会拿到相同顺序。 */
    @Transaction
    suspend fun enqueuePendingMessage(message: PendingMessageEntity) {
        insertPendingMessage(
            message.copy(queuePosition = nextPendingQueuePosition(message.conversationId)),
        )
    }

    @Query(
        """
        UPDATE pending_messages
        SET content = :content,
            composerText = :composerText,
            contentParts = :contentParts,
            attachments = :attachments,
            updatedAt = :updatedAt,
            status = 'PENDING'
        WHERE id = :id AND status = 'EDITING'
        """,
    )
    suspend fun updatePendingMessage(
        id: String,
        content: String,
        composerText: String,
        contentParts: List<MessageContentPart>,
        attachments: List<SelectedMediaItem>,
        updatedAt: Long,
    ): Int

    @Query("UPDATE pending_messages SET status = 'EDITING' WHERE id = :id AND status = 'PENDING'")
    suspend fun detachPendingMessageForEdit(id: String): Int

    @Query("UPDATE pending_messages SET status = 'PENDING' WHERE id = :id AND status = 'EDITING'")
    suspend fun cancelPendingMessageEdit(id: String): Int

    @Query("SELECT COUNT(*) FROM pending_messages WHERE id = :id")
    suspend fun countPendingMessage(id: String): Int

    @Query("DELETE FROM pending_messages WHERE id = :id AND status IN ('PENDING', 'EDITING')")
    suspend fun deletePendingMessage(id: String): Int

    @Query("UPDATE pending_messages SET status = 'DISPATCHING' WHERE id = :id AND status = 'PENDING'")
    suspend fun claimPendingMessage(id: String): Int

    @Query("DELETE FROM pending_messages WHERE id = :id AND status = 'DISPATCHING'")
    suspend fun finishPendingDispatch(id: String): Int

    @Query("UPDATE pending_messages SET status = 'PENDING' WHERE id = :id AND status = 'DISPATCHING'")
    suspend fun restorePendingDispatch(id: String): Int

    @Query("DELETE FROM pending_messages WHERE status = 'DISPATCHING' AND id IN (SELECT id FROM messages)")
    suspend fun deletePersistedPendingDispatches()

    // 进程恢复时只能回滚未完成的派发。EDITING 是 Composer 的持久状态，必须保留，
    // 这样控制器才能恢复原 ID、原位置和输入内容，避免编辑项重新进入可发送队列。
    @Query("UPDATE pending_messages SET status = 'PENDING' WHERE status = 'DISPATCHING'")
    suspend fun restoreInterruptedPendingDispatches()

    /** 正式消息已落库的记录直接清掉，其余中断记录恢复为待发送。 */
    @Transaction
    suspend fun recoverPendingDispatches() {
        deletePersistedPendingDispatches()
        restoreInterruptedPendingDispatches()
    }

    @Query("UPDATE pending_messages SET conversationId = :newId WHERE conversationId = :oldId")
    suspend fun migratePendingConversationId(oldId: String, newId: String)

    @Query("DELETE FROM pending_messages WHERE conversationId = :conversationId")
    suspend fun deletePendingMessagesForConversation(conversationId: String)

    @Query("DELETE FROM pending_messages")
    suspend fun deleteAllPendingMessages()

    @Query("DELETE FROM computer_executions WHERE runId IN (SELECT id FROM agent_runs WHERE sessionId = :sessionId)")
    suspend fun deleteComputerExecutionsForSession(sessionId: String)

    @Query("DELETE FROM agent_runs WHERE sessionId = :sessionId")
    suspend fun deleteAgentRunsForSession(sessionId: String)

    @Query("DELETE FROM agent_compactions WHERE sessionId = :sessionId")
    suspend fun deleteCompactionsForSession(sessionId: String)

    @Query("DELETE FROM provider_continuation_states WHERE sessionId = :sessionId")
    suspend fun deleteContinuationStatesForSession(sessionId: String)

    /** 清理已软删除会话关联的本地 Agent 上下文、工具轨迹与执行记录，防止软删除会话残留孤儿数据。 */
    @Transaction
    suspend fun deleteAgentDataForSession(sessionId: String) {
        deleteComputerExecutionsForSession(sessionId)
        deleteAgentRunsForSession(sessionId)
        deleteCompactionsForSession(sessionId)
        deleteContinuationStatesForSession(sessionId)
    }

    @Query("DELETE FROM computer_executions WHERE runId IN (SELECT id FROM agent_runs WHERE sessionId IN (SELECT id FROM chat_sessions WHERE isImageGeneration = :isImageGen))")
    suspend fun clearComputerExecutionsForMode(isImageGen: Boolean)

    @Query("DELETE FROM agent_runs WHERE sessionId IN (SELECT id FROM chat_sessions WHERE isImageGeneration = :isImageGen)")
    suspend fun clearAgentRunsForMode(isImageGen: Boolean)

    @Query("DELETE FROM agent_compactions WHERE sessionId IN (SELECT id FROM chat_sessions WHERE isImageGeneration = :isImageGen)")
    suspend fun clearCompactionsForMode(isImageGen: Boolean)

    @Query("DELETE FROM provider_continuation_states WHERE sessionId IN (SELECT id FROM chat_sessions WHERE isImageGeneration = :isImageGen)")
    suspend fun clearContinuationStatesForMode(isImageGen: Boolean)

    @Query("UPDATE chat_sessions SET deleted = 1, updated_at = :now, sync_status = CASE WHEN id NOT IN ('last_open_chat_v1', 'last_open_image_generation_v1') THEN 'PENDING' ELSE 'LOCAL_ONLY' END WHERE isImageGeneration = :isImageGen AND deleted = 0")
    suspend fun clearAllSessionRows(isImageGen: Boolean, now: Long = System.currentTimeMillis())

    @Query("DELETE FROM message_drafts WHERE sessionId IN (SELECT id FROM chat_sessions WHERE isImageGeneration = :isImageGen)")
    suspend fun clearDraftsForMode(isImageGen: Boolean)

    /** 已删除会话不再需要未上传的消息；曾同步的消息不逐条打删除标记。 */
    @Query("DELETE FROM messages WHERE sessionId IN (SELECT id FROM chat_sessions WHERE isImageGeneration = :isImageGen) AND ever_synced = 0 AND sync_status != 'SYNCED'")
    suspend fun clearNeverSyncedMessagesForMode(isImageGen: Boolean)

    @Transaction
    suspend fun clearAllSessions(isImageGen: Boolean) {
        if (!isImageGen) deleteAllPendingMessages()
        clearDraftsForMode(isImageGen)
        clearNeverSyncedMessagesForMode(isImageGen)
        clearComputerExecutionsForMode(isImageGen)
        clearAgentRunsForMode(isImageGen)
        clearCompactionsForMode(isImageGen)
        clearContinuationStatesForMode(isImageGen)
        clearAllSessionRows(isImageGen)
    }

    @Query("UPDATE chat_sessions SET deleted = 1, updated_at = :now, sync_status = CASE WHEN id NOT IN ('last_open_chat_v1', 'last_open_image_generation_v1') THEN 'PENDING' ELSE 'LOCAL_ONLY' END WHERE id = :sessionId AND deleted = 0")
    suspend fun deleteSessionRow(sessionId: String, now: Long = System.currentTimeMillis())

    @Transaction
    suspend fun deleteSession(sessionId: String) {
        deletePendingMessagesForConversation(sessionId)
        deleteDrafts(sessionId, getDrafts(sessionId).map { it.message.id })
        deleteNeverSyncedMessages(sessionId, getMessageStorageStates(sessionId).map { it.id })
        deleteAgentDataForSession(sessionId)
        deleteSessionRow(sessionId)
    }

    /** last-open 是设备缓存，清理时不能留下同固定 ID 的墓碑，否则下一次无法保存快照。 */
    @Query("DELETE FROM chat_sessions WHERE id = :sessionId AND id IN ('last_open_chat_v1', 'last_open_image_generation_v1')")
    suspend fun clearLastOpenSnapshot(sessionId: String)
}
