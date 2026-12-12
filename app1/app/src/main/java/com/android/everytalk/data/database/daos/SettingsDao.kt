package com.android.everytalk.data.database.daos

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.android.everytalk.data.database.entities.ConversationGroupEntity
import com.android.everytalk.data.database.entities.ExpandedGroupEntity
import com.android.everytalk.data.database.entities.PinnedItemEntity
import com.android.everytalk.data.database.entities.SystemSettingEntity
import com.android.everytalk.data.database.entities.UserSettingEntity

/** SQLite 默认按 UTF-8 字节排序。末位码点加一得到开区间上界，例如「sync:」的上界是「sync;」。 */
private fun prefixEnd(prefix: String): String? {
    var end = prefix.length
    while (end > 0) {
        val point = prefix.codePointBefore(end)
        end -= Character.charCount(point)
        if (point == Character.MAX_CODE_POINT) continue
        // 跳过 UTF-16 代理区，避免生成无效字符串。
        val next = if (point == 0xD7FF) 0xE000 else point + 1
        return prefix.substring(0, end) + String(Character.toChars(next))
    }
    return null
}

@Dao
interface SettingsDao {
    /** 页面只需要三个状态键和失败提示，不能加载数千条附件缓存及内部同步清单。 */
    @Query("SELECT * FROM system_settings WHERE `key` IN ('sync_epoch_decision_required', 'sync_last_success_at', 'sync_paused_after_cloud_reset') OR `key` GLOB 'sync_rejected:*'")
    fun observeSyncControl(): kotlinx.coroutines.flow.Flow<List<SystemSettingEntity>>

    @Query("SELECT COUNT(*) FROM system_settings WHERE `key` GLOB 'sync_rejected:*'")
    suspend fun syncRejectedCount(): Int

    @Query("DELETE FROM system_settings WHERE `key` GLOB 'sync_rejected:*'")
    suspend fun clearSyncRejections()

    @Query("SELECT * FROM user_settings")
    suspend fun getAllUserSettings(): List<UserSettingEntity>

    /** 按联合主键的第一列筛选。保留墓碑，用于撤销置顶、分组和已删除的私密变量。 */
    @Query("SELECT * FROM user_settings WHERE kind IN (:kinds) ORDER BY rowid")
    suspend fun getUserSettingsByKinds(kinds: List<String>): List<UserSettingEntity>

    @Query("UPDATE user_settings SET sync_status = 'LOCAL_ONLY'")
    suspend fun keepAllUserSettingsLocal()

    @Query("DELETE FROM user_settings")
    suspend fun clearUserSettingsForSync()

    /** 保留只属于生图的分组；混合分组仅去掉文字引用。 */
    @Transaction
    suspend fun clearTextGroupsForSync() {
        val images = getImageSessionIds().toSet()
        val groups = getConversationGroups().mapNotNull { group ->
            val ids = group.conversationIds.filter(images::contains)
            if (ids.isEmpty()) null else group.copy(conversationIds = ids)
        }
        replaceConversationGroups(groups)
    }

    @Query("SELECT id FROM chat_sessions WHERE isImageGeneration = 1 AND deleted = 0")
    suspend fun getImageSessionIds(): List<String>
    @Query("SELECT * FROM user_settings WHERE deleted = 0")
    suspend fun getSyncableUserSettings(): List<UserSettingEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertUserSettings(settings: List<UserSettingEntity>)

    @Query("SELECT * FROM user_settings WHERE sync_status = 'PENDING' AND kind != 'conversation_groups' AND NOT (kind = 'pinned_items' AND `key` = 'text') LIMIT :limit")
    suspend fun getPendingUserSettings(limit: Int = Int.MAX_VALUE): List<UserSettingEntity>

    @Query("UPDATE user_settings SET sync_status = 'SYNCED' WHERE uuid IN (:uuids) AND deleted = 0")
    suspend fun markUserSettingsSynced(uuids: List<String>)

    @Query("SELECT * FROM user_settings WHERE kind = :kind AND `key` = :key LIMIT 1")
    suspend fun getUserSetting(kind: String, key: String): UserSettingEntity?

    @Query("SELECT * FROM user_settings WHERE uuid = :uuid LIMIT 1")
    suspend fun getUserSettingByUuid(uuid: String): UserSettingEntity?

    @Query("DELETE FROM user_settings WHERE kind = :kind AND `key` = :key")
    suspend fun deleteUserSetting(kind: String, key: String)

    @Query("UPDATE user_settings SET sync_status = 'SYNCED' WHERE uuid = :uuid AND updated_at = :version AND sync_status = 'PENDING'")
    suspend fun markUserSettingSyncedIfVersion(uuid: String, version: Long): Int

    @Query("UPDATE user_settings SET sync_status = 'LOCAL_ONLY' WHERE uuid = :uuid AND updated_at = :version")
    suspend fun markUserSettingRejectedIfVersion(uuid: String, version: Long): Int

    /** 只恢复同步系统判定为可重试的旧失败设置。 */
    @Query("UPDATE user_settings SET sync_status = 'PENDING' WHERE uuid = :uuid")
    suspend fun markUserSettingPendingByUuid(uuid: String): Int

    @Query("UPDATE user_settings SET sync_status = 'PENDING'")
    suspend fun markAllUserSettingsPending()

    /** 后台去重键不进入页面状态。 */
    @Query("SELECT * FROM system_settings WHERE `key` IN ('memory_enabled', 'memory_auto_capture_enabled', 'memory_task_version')")
    fun observeMemorySettings(): kotlinx.coroutines.flow.Flow<List<SystemSettingEntity>>

    /** 记忆整理的模型调用统计，只在本机累计，不进入同步。 */
    @Query("SELECT * FROM system_settings WHERE `key` IN ('memory_stats_calls', 'memory_stats_tokens')")
    fun observeMemoryStats(): kotlinx.coroutines.flow.Flow<List<SystemSettingEntity>>

    /** 仅在同一 Room 写事务内比较前后值。SQLite 按连接累计实际写入行数，不受其他连接影响。 */
    @Query("SELECT total_changes()")
    suspend fun connectionChanges(): Long

    /** 凭据密文校验快路径戳：user_settings 任意增删改或同长 REPLACE 均改变 rowid/长度/时间聚合值。 */
    @Query("SELECT COUNT(*) || ':' || COALESCE(MAX(rowid), 0) || ':' || COALESCE(SUM(rowid), 0) || ':' || COALESCE(MAX(updated_at), 0) || ':' || COALESCE(SUM(deleted), 0) || ':' || COALESCE(SUM(length(value)), 0) || ':' || COALESCE(SUM(sync_status = 'SYNCED'), 0) FROM user_settings")
    suspend fun userSettingsStamp(): String

    /** 解锁重放快路径戳：配置、活跃会话或服务器删除状态任一变化即触发重放。 */
    @Query("""
        SELECT (SELECT COUNT(*) || ':' || COALESCE(MAX(rowid), 0) || ':' || COALESCE(SUM(rowid), 0) || ':' || COALESCE(MAX(updated_at), 0) || ':' || COALESCE(SUM(deleted), 0) || ':' || COALESCE(SUM(length(value)), 0) || ':' || COALESCE(SUM(sync_status = 'SYNCED'), 0) FROM user_settings)
            || '|' || (SELECT COUNT(*) || ':' || COALESCE(SUM(deleted), 0) FROM chat_sessions)
            || '|' || (SELECT COUNT(*) || ':' || COALESCE(SUM(status = 'DELETED'), 0) FROM computers)
    """)
    suspend fun unlockedRestoreStamp(): String

    // System Settings (key-value)
    @Query("SELECT value FROM system_settings WHERE `key` = :key")
    suspend fun getValue(key: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSetting(setting: SystemSettingEntity)

    @Query("DELETE FROM system_settings WHERE `key` = :key")
    suspend fun deleteSetting(key: String)

    /** 从上一页末键直接定位，排除末键本身。没有上界时用排在所有 TEXT 之后的 BLOB。 */
    @Query("""SELECT * FROM system_settings WHERE `key` >= COALESCE(:afterKey, :prefix)
        AND `key` < COALESCE(:endExclusive, X'FF') AND `key` IS NOT :afterKey ORDER BY `key` LIMIT 128""")
    suspend fun getPrefixPage(prefix: String, endExclusive: String?, afterKey: String?): List<SystemSettingEntity>

    @Query("DELETE FROM system_settings WHERE `key` >= :prefix AND `key` < :endExclusive")
    suspend fun deleteRange(prefix: String, endExclusive: String)

    /** 只允许清理有明确边界的内部命名空间，禁止空前缀误删整表。 */
    suspend fun deleteByPrefix(prefix: String) = deleteRange(prefix, requireNotNull(prefixEnd(prefix)))

    /** 前缀按字面匹配，下划线和百分号不能被当成 SQL 通配符。 */
    suspend fun getByPrefix(prefix: String): List<SystemSettingEntity> {
        val rows = mutableListOf<SystemSettingEntity>()
        val endExclusive = prefixEnd(prefix)
        var afterKey: String? = null
        do {
            val page = getPrefixPage(prefix, endExclusive, afterKey)
            rows.addAll(page)
            afterKey = page.lastOrNull()?.key
        } while (page.size == 128)
        return rows
    }

    // Pinned Items
    @Query("SELECT id FROM pinned_items WHERE isImageGeneration = :isImageGen")
    suspend fun getPinnedIds(isImageGen: Boolean): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPinnedItems(items: List<PinnedItemEntity>)

    @Query("DELETE FROM pinned_items WHERE isImageGeneration = :isImageGen")
    suspend fun clearPinnedItems(isImageGen: Boolean)

    @Transaction
    suspend fun replacePinnedItems(isImageGen: Boolean, items: List<PinnedItemEntity>) {
        clearPinnedItems(isImageGen)
        if (items.isNotEmpty()) insertPinnedItems(items)
    }

    // Conversation Groups
    @Query("SELECT * FROM conversation_groups")
    suspend fun getConversationGroups(): List<ConversationGroupEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertConversationGroups(groups: List<ConversationGroupEntity>)

    @Query("DELETE FROM conversation_groups")
    suspend fun clearConversationGroups()

    @Transaction
    suspend fun replaceConversationGroups(groups: List<ConversationGroupEntity>) {
        clearConversationGroups()
        if (groups.isNotEmpty()) insertConversationGroups(groups)
    }

    @Query("DELETE FROM conversation_groups WHERE groupName = :groupName")
    suspend fun deleteConversationGroup(groupName: String)

    // Expanded Groups
    @Query("SELECT groupKey FROM expanded_groups")
    suspend fun getExpandedGroupKeys(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertExpandedGroups(groups: List<ExpandedGroupEntity>)

    @Query("DELETE FROM expanded_groups")
    suspend fun clearExpandedGroups()

    @Transaction
    suspend fun replaceExpandedGroups(groups: List<ExpandedGroupEntity>) {
        clearExpandedGroups()
        if (groups.isNotEmpty()) insertExpandedGroups(groups)
    }

}
