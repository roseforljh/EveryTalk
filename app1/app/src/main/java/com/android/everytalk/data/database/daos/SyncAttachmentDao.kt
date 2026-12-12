package com.android.everytalk.data.database.daos

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.android.everytalk.data.database.entities.SyncAttachmentEntity
import com.android.everytalk.data.database.entities.SystemSettingEntity

/** 查询结果，不建新表。元数据和附件必须来自同一条查询，避免分开读取到不同版本。 */
data class AttachmentWithMetadata(@Embedded val attachment: SyncAttachmentEntity, val metadata: String)

/** 只保留恢复顺序和版本所需的列，避免每轮把全部历史附件的 JSON 带进内存。 */
data class RestoreIndexEntry(val id: String, val messageId: String, val updatedAt: Long)

@Dao
interface SyncAttachmentDao {
    /** 父消息/会话的墓碑已是云端事实，停止上传其附件；仅更新元数据，不删除本地文件。 */
    @Query("""
        UPDATE sync_attachments SET deleted = 1, sync_status = 'SYNCED'
        WHERE deleted = 0 AND (
            EXISTS (SELECT 1 FROM messages m WHERE m.uuid = sync_attachments.messageId AND m.deleted = 1)
            OR EXISTS (SELECT 1 FROM chat_sessions s WHERE s.uuid = sync_attachments.sessionId AND s.deleted = 1)
            OR EXISTS (SELECT 1 FROM system_settings s WHERE s.`key` = 'sync_message_deleted:' || sync_attachments.messageId)
        )
    """)
    suspend fun retireDeletedParentAttachments(): Int

    @Query("SELECT * FROM sync_attachments WHERE sync_status = 'PENDING' ORDER BY updated_at LIMIT :limit")
    suspend fun getPending(limit: Int): List<SyncAttachmentEntity>

    @Query("SELECT * FROM sync_attachments WHERE id = :id LIMIT 1")
    suspend fun get(id: String): SyncAttachmentEntity?

    /** 仅查当前消息的活跃引用。待上传旧块也需要等新版本确认后再退休。 */
    @Query("""
        SELECT s.* FROM sync_attachments a JOIN system_settings s ON s.`key` = 'sync_resource_meta:' || a.id
        WHERE a.messageId = :messageId AND a.deleted = 0
    """)
    suspend fun getActiveMetadata(messageId: String): List<SystemSettingEntity>

    /** 保持旧版按附件 ID 的顺序，且不把缺元数据、未确认或已删除的块算入版本。 */
    @Query("""
        SELECT a.id, a.messageId, a.updated_at AS updatedAt FROM sync_attachments a
        JOIN system_settings s ON s.`key` = 'sync_resource_meta:' || a.id
        WHERE a.deleted = 0 AND a.sync_status = 'SYNCED' ORDER BY a.id
    """)
    suspend fun getRestoreIndex(): List<RestoreIndexEntry>

    /** 只加载本轮实际处理的分块，调用方分批传 ID，避免超过 SQLite 参数和窗口上限。 */
    @Query("""
        SELECT a.*, s.value AS metadata FROM sync_attachments a JOIN system_settings s ON s.`key` = 'sync_resource_meta:' || a.id
        WHERE a.id IN (:ids) AND a.deleted = 0 AND a.sync_status = 'SYNCED' ORDER BY a.id
    """)
    suspend fun getRestoreBatch(ids: List<String>): List<AttachmentWithMetadata>

    /** 只能从被点击的、未删除的消息查文件，不能拿链接 ID 跨会话查附件。 */
    @Query("""
        SELECT a.* FROM sync_attachments a
        JOIN messages m ON m.uuid = a.messageId
        JOIN chat_sessions s ON s.id = m.sessionId AND s.uuid = a.sessionId
        WHERE s.id = :sessionId AND s.deleted = 0 AND m.deleted = 0
          AND (m.id = :messageId OR 'cloud:' || m.uuid = :messageId)
          AND a.deleted = 0 AND a.sync_status = 'SYNCED' AND a.kind = 'file' AND a.fileId IS NOT NULL
    """)
    suspend fun getMessageFiles(sessionId: String, messageId: String): List<SyncAttachmentEntity>

    /** 恢复快路径的粗粒度戳；权威行/metadata 变化另由 RoomSyncStore 同事务失效，不能单独作内容版本。 */
    @Query("SELECT COUNT(*) || ':' || COALESCE(MAX(updated_at), 0) || ':' || COALESCE(SUM(deleted), 0) || ':' || COALESCE(SUM(sync_status = 'SYNCED'), 0) FROM sync_attachments")
    suspend fun stamp(): String

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(value: SyncAttachmentEntity)

    @Query("UPDATE sync_attachments SET sync_status = 'SYNCED' WHERE id = :id AND updated_at = :version AND sync_status = 'PENDING'")
    suspend fun markSyncedIfVersion(id: String, version: Long): Int

    @Query("UPDATE sync_attachments SET sync_status = 'LOCAL_ONLY' WHERE id = :id AND updated_at = :version")
    suspend fun markRejectedIfVersion(id: String, version: Long): Int

    /** 只恢复同步系统判定为可重试的旧失败附件元数据。 */
    @Query("UPDATE sync_attachments SET sync_status = 'PENDING' WHERE id = :id")
    suspend fun markPendingById(id: String): Int

    @Query("UPDATE sync_attachments SET sync_status = 'PENDING'")
    suspend fun markAllPending()

    @Query("DELETE FROM sync_attachments WHERE sessionId = :sessionId")
    suspend fun deleteForSession(sessionId: String)

    @Query("DELETE FROM sync_attachments WHERE messageId = :messageId")
    suspend fun deleteForMessage(messageId: String)
}
