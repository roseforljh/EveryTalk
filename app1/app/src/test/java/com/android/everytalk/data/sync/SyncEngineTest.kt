package com.android.everytalk.data.sync

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkInfo
import com.android.everytalk.data.DataClass.Message
import com.android.everytalk.data.DataClass.MessageContentPart
import com.android.everytalk.data.DataClass.MessageQuoteReference
import com.android.everytalk.data.DataClass.Sender
import com.android.everytalk.data.auth.SyncAccountBindingStore
import com.android.everytalk.data.database.AppDatabase
import com.android.everytalk.data.database.entities.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.async
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.test.resetMain
import kotlinx.serialization.json.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.util.UUID

/** 通过真实 Room 事务验证两设备合并、游标持久化、删除和上传中的版本竞争。 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class)
class SyncEngineTest {
    @Test fun `同步页面不读取内部缓存且前缀清单超过窗口大小仍完整返回`() = runBlocking {
        val db = device()
        val dao = db.settingsDao()
        db.withTransaction {
            repeat(4096) { index ->
                dao.insertSetting(SystemSettingEntity("sync_resource_meta:${index.toString().padStart(5, '0')}", "资料".repeat(400)))
            }
            dao.insertSetting(SystemSettingEntity("syncXresourceXmeta:wrong", "不应匹配下划线前缀"))
            dao.insertSetting(SystemSettingEntity(SyncStateStore.KEY_LAST_SYNC_AT, "123"))
            dao.insertSetting(SystemSettingEntity(SyncStateStore.KEY_EPOCH_DECISION, "2"))
            dao.insertSetting(SystemSettingEntity(SyncStateStore.KEY_RESET_PAUSED, "true"))
            dao.insertSetting(SystemSettingEntity("sync_rejected:attachments:test", "INVALID_CHANGE"))
        }
        val rows = dao.getByPrefix("sync_resource_meta:")
        assertEquals(4096, rows.size)
        assertEquals(4096, rows.map { it.key }.toSet().size)
        assertEquals("sync_resource_meta:04095", rows.last().key)
        assertEquals(1, dao.getByPrefix("syncXresourceXmeta:").size)
        val controls = dao.observeSyncControl().first()
        assertEquals(setOf(SyncStateStore.KEY_LAST_SYNC_AT, SyncStateStore.KEY_EPOCH_DECISION,
            SyncStateStore.KEY_RESET_PAUSED, "sync_rejected:attachments:test"), controls.map { it.key }.toSet())
    }

    @Test fun `清单按字面范围翻页与删除且失败标记不误匹配相似键`() = runBlocking {
        val dao = device().settingsDao()
        val prefix = "a_%[*]?😀"
        val keys = listOf(prefix) + (0..255).map { "$prefix${it.toString().padStart(3, '0')}" }
        val keep = listOf("a_%[*]?😁", "syncXrejected:x", "SYNC_REJECTED:y")
        (keys + keep + "sync_rejected:z").forEach { dao.insertSetting(SystemSettingEntity(it, "v")) }
        assertEquals(keys, dao.getByPrefix(prefix).map { it.key })
        assertEquals(1, dao.syncRejectedCount())
        dao.clearSyncRejections()
        dao.deleteByPrefix(prefix)
        assertTrue(runCatching { dao.deleteByPrefix("") }.isFailure)
        assertEquals(keep.sorted(), dao.getByPrefix("").map { it.key })
    }

    @Test fun `相同设置修复拒绝只重排一次且保留旧版指纹格式`() = runBlocking {
        val db = device(); val dao = db.settingsDao()
        dao.insertSetting(SystemSettingEntity("memory_enabled", "true"))
        val projector = SyncSettingsProjector(db, userId = "user", background = true)
        projector.refresh()
        val row = dao.getUserSetting("memory_switches", "default")!!
        val retry = "sync_setting_protection_retry:${row.uuid}"
        assertNull(dao.getValue(retry))
        dao.insertSetting(SystemSettingEntity("sync_rejected:user_settings:${row.uuid}", "INVALID_ENVELOPE"))
        repeat(2) { attempt ->
            dao.upsertUserSettings(listOf(row.copy(syncStatus = SyncStatus.LOCAL_ONLY)))
            projector.refresh(onlyRejected = true)
            assertEquals(if (attempt == 0) SyncStatus.PENDING else SyncStatus.LOCAL_ONLY,
                dao.getUserSettingByUuid(row.uuid)?.syncStatus)
        }
        val hash = java.security.MessageDigest.getInstance("SHA-256").digest(row.value.toByteArray())
        assertEquals("1:" + hash.joinToString("") { "%02x".format(it) }, dao.getValue(retry))
    }

    @Test fun `已删除父消息的附件不再排队且清理旧失败提示保留存活附件`() = runBlocking {
        val db = device(); val session = seed(db)
        val parent = db.chatDao().getMessageByUuid(message("local-0", session).uuid)!!
        db.chatDao().writeMessages(listOf(parent.copy(deleted = true, syncStatus = SyncStatus.SYNCED)))
        val deletedAttachment = SyncAttachmentEntity(UUID.randomUUID().toString(), session.uuid, parent.uuid,
            "文档.zip", "application/zip", 10, "a".repeat(64), kind = "file", syncStatus = SyncStatus.LOCAL_ONLY)
        val liveAttachment = deletedAttachment.copy(id = UUID.randomUUID().toString(), messageId = UUID.randomUUID().toString(), syncStatus = SyncStatus.PENDING)
        db.syncAttachmentDao().upsert(deletedAttachment); db.syncAttachmentDao().upsert(liveAttachment)
        val marker = "sync_rejected:attachments:${deletedAttachment.id}"
        db.settingsDao().insertSetting(SystemSettingEntity(marker, "message_deleted"))
        val store = RoomSyncStore(db)
        val batch = store.pendingBatch()
        assertFalse(batch.any { it.change.id == deletedAttachment.id })
        assertTrue(db.syncAttachmentDao().get(deletedAttachment.id)!!.deleted)
        assertNull(db.settingsDao().getValue(marker))
        val sent = batch.single { it.change.id == liveAttachment.id }
        store.applyPush(PushResponse(listOf(PushResult(0, "attachments", liveAttachment.id, "rejected",
            error = SyncError("message_deleted", "父消息已删除")))), listOf(sent))
        assertTrue(db.syncAttachmentDao().get(liveAttachment.id)!!.deleted)
        assertEquals(SyncStatus.SYNCED, db.syncAttachmentDao().get(liveAttachment.id)!!.syncStatus)
        assertNull(db.settingsDao().getValue("sync_rejected:attachments:${liveAttachment.id}"))
    }

    private class Binding(var accountId: String? = null) : SyncAccountBindingStore {
        override suspend fun readBoundAccountId(): String? = accountId
        override suspend fun bindTo(accountId: String) { this.accountId = accountId }
        override suspend fun clearBinding() { accountId = null }
    }
    private val databases = mutableListOf<AppDatabase>()
    private fun device(): AppDatabase = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java,
    ).build().also(databases::add)
    @After fun close() { databases.forEach { it.close() } }
    private fun session(id: String = "local", version: Long = 100) = ChatSessionEntity(id, 1, version, false, "标题", updatedAt = version)
    private fun message(id: String, session: ChatSessionEntity, text: String = id) =
        Message(id = id, text = text, sender = Sender.User, timestamp = 50, reasoning = "思考").toEntity(session.id)
            .copy(updatedAt = 100, syncStatus = SyncStatus.PENDING)
    private suspend fun seed(db: AppDatabase, id: String = "local", count: Int = 1): ChatSessionEntity {
        val session = session(id)
        db.chatDao().writeSession(session)
        db.chatDao().writeMessages((0 until count).map { message("$id-$it", session) })
        return session
    }
    private suspend fun run(db: AppDatabase, api: SyncApi, allowed: Boolean = true) =
        SyncEngine(api, RoomSyncStore(db), SyncStateStore(db), { allowed }).runOnce()
    private fun page(vararg changes: PushChange, since: Long = 0) = PullResponse(changes.mapIndexed { index, change ->
        SyncRecord(change.entity, change.id, change.payload, updatedAt = "2026-10-14T18:30:01Z", deleted = change.deleted, serverSeq = since + index + 1)
    }, since + changes.size, false, 0)

    @Test fun `同毫秒问题和回复在两台反向写入的设备上始终按问题回复显示`() = runBlocking {
        val a = device(); val b = device(); val api = FakeSyncApi(); val s = seed(a, count = 0)
        val question = Message(id = "user_question", text = "参考这个项目", sender = Sender.User, timestamp = 100)
            .toEntity(s.id).copy(syncStatus = SyncStatus.PENDING)
        val answer = Message(id = "ai_response", text = "完整回复没有丢失", sender = Sender.AI, timestamp = 100)
            .toEntity(s.id).copy(syncStatus = SyncStatus.PENDING)
        a.chatDao().writeMessages(listOf(question, answer))
        val cloudSession = s.copy(id = "cloud:${s.uuid}", syncStatus = SyncStatus.SYNCED)
        b.chatDao().writeSession(cloudSession)
        // 模拟旧手机已经先收到回复、后收到问题；修复不能依靠清库或重新写入消息。
        b.chatDao().writeMessages(listOf(answer, question).map {
            it.copy(id = "cloud:${it.uuid}", sessionId = cloudSession.id, syncStatus = SyncStatus.SYNCED, everSynced = true)
        })
        run(a, api); run(b, api)
        for ((db, localId) in listOf(a to s.id, b to cloudSession.id)) {
            val dao = db.chatDao()
            assertEquals(listOf(Sender.User, Sender.AI), dao.getMessagesForSession(localId).map { it.sender })
            assertEquals(listOf("User", "AI"), dao.getRawMessagesForMode(false).map { it.sender })
            assertEquals(listOf("User", "AI"), dao.getLightweightMessagesForMode(false).map { it.sender })
            val source = com.android.everytalk.data.database.RoomDataSource(ApplicationProvider.getApplicationContext(), db)
            assertEquals("完整回复没有丢失", source.loadHistorySession(localId)!!.last().text)
            assertEquals(2, dao.getMessagesForSession(localId).size)
        }
        assertTrue(RoomSyncStore(b).pendingBatch().isEmpty())
    }

    @Test fun `旧竞态截断的回复从账本补全并同步到其他设备`() = runBlocking {
        val a = device(); val b = device(); val api = FakeSyncApi(); val s = seed(a, count = 0)
        val truncated = Message(id = "ai", text = "开头", sender = Sender.AI, timestamp = 100).toEntity(s.id)
            .copy(syncStatus = SyncStatus.PENDING)
        a.chatDao().writeMessages(listOf(truncated))
        // 两台设备都先同步到旧的截断版本，修复只在下一次同步时发生。
        a.settingsDao().insertSetting(SystemSettingEntity("sync_truncated_reply_repair_version", "1"))
        run(a, api); run(b, api)
        a.settingsDao().deleteSetting("sync_truncated_reply_repair_version")
        a.agentDao().upsertRun(AgentRunEntity(
            id = "run", sessionId = s.id, userMessageId = "user", visibleAssistantMessageId = "ai", configIdSnapshot = "c",
            requestSnapshotJson = "{}", status = com.android.everytalk.data.agent.AgentRunStatus.COMPLETED.name,
            currentRequestOrdinal = 1, terminalReason = null, createdAt = 1, updatedAt = 1,
        ))
        com.android.everytalk.data.agent.AgentRunStore(a.agentDao()).appendAssistant("run", "r1",
            com.android.everytalk.data.agent.AgentAssistantTurn(listOf(com.android.everytalk.data.agent.AgentContentBlock.Text("开头和完整结尾"))))
        assertEquals(SyncRunResult.Completed, run(a, api))
        assertEquals("开头和完整结尾", a.chatDao().getMessageByUuid(truncated.uuid)!!.text)
        run(b, api)
        assertEquals("开头和完整结尾", b.chatDao().getMessageByUuid(truncated.uuid)!!.text)
        assertTrue(RoomSyncStore(a).pendingBatch().isEmpty())
        assertTrue(a.settingsDao().getByPrefix("sync_rejected:").isEmpty())
    }

    @Test fun `补齐旧版云端空白消息但不覆盖本机原件和已定稿正文`() = runBlocking {
        val db = device(); val s = seed(db, count = 0)
        val blank = Message(id = "cloud:${UUID.randomUUID()}", text = "", sender = Sender.AI).toEntity(s.id)
            .copy(syncStatus = SyncStatus.SYNCED, everSynced = true)
        val original = blank.copy(id = "local-original", uuid = UUID.randomUUID().toString())
        db.chatDao().writeMessages(listOf(blank, original))
        val store = RoomSyncStore(db)
        val state = SyncStateStore(db)
        state.saveCursor(99, 0)
        db.settingsDao().insertSetting(SystemSettingEntity("sync_projection_recovery_version", "3"))
        store.prepareForSync()
        assertEquals(0L, state.readCursor().cursor)
        fun change(id: String, text: String) = PushChange("messages", id, deleted = false, payload = buildJsonObject {
            put("sessionId", s.uuid); put("sender", "AI"); put("text", text)
        })
        store.applyPullPage(page(change(blank.uuid, "服务器完整正文"), change(original.uuid, "不得覆盖")))
        assertEquals("服务器完整正文", db.chatDao().getMessageByUuid(blank.uuid)!!.text)
        assertEquals("", db.chatDao().getMessageByUuid(original.uuid)!!.text)
        store.applyPullPage(page(change(blank.uuid, "不同正文"), since = 2))
        assertEquals("服务器完整正文", db.chatDao().getMessageByUuid(blank.uuid)!!.text)
        val cursor = state.readCursor()
        store.prepareForSync()
        assertEquals(cursor, state.readCursor())
        assertTrue(store.pendingBatch().none { it.change.entity == "messages" })
    }

    @Test fun `升级重放补齐游标以前缺行且保留主动本地数据不回传`() = runBlocking {
        val a = device(); val b = device(); val api = FakeSyncApi(); val s = seed(a, count = 12)
        run(a, api); run(b, api)
        val messages = b.chatDao().getMessagesForSession("cloud:${s.uuid}")
        messages.take(9).forEach { b.chatDao().discardMessageByUuid(it.uuid) }
        val local = message("keep-local", s).copy(sessionId = "cloud:${s.uuid}", syncStatus = SyncStatus.LOCAL_ONLY)
        b.chatDao().writeMessages(listOf(local))
        val pushes = api.pushes
        b.settingsDao().insertSetting(SystemSettingEntity("sync_projection_recovery_version", "4"))
        run(b, api)
        assertEquals(messages.map { it.uuid }.toSet() + local.uuid,
            b.chatDao().getMessagesForSession("cloud:${s.uuid}").map { it.uuid }.toSet())
        assertEquals(SyncStatus.LOCAL_ONLY, b.chatDao().getMessageByUuid(local.uuid)!!.syncStatus)
        assertEquals(pushes, api.pushes)
    }

    @Test fun `待上传读取忽略大型本地JSON且保留全部同步字段`() = runBlocking {
        val db = device(); val s = seed(db, count = 0)
        val item = message("large-local", s).copy(everSynced = true,
            executionStatus = "local-only", executionFinishedAt = 1234)
        db.chatDao().writeMessages(listOf(item))
        // 本地非同步字段超过常见 CursorWindow 单行容量，白名单查询不应读取这些列。
        db.openHelper.writableDatabase.execSQL("UPDATE messages SET parts = ?, executionSteps = ? WHERE uuid = ?",
            arrayOf("x".repeat(3 * 1024 * 1024), "y".repeat(3 * 1024 * 1024), item.uuid))
        val projected = db.chatDao().getPendingSyncMessages().single()
        assertEquals(SyncPayloadMapper.message(item, s.uuid), SyncPayloadMapper.message(projected, s.uuid))
        assertTrue(projected.everSynced)
        assertEquals(1234L, projected.executionFinishedAt)
        assertTrue(projected.parts.isEmpty()); assertTrue(projected.executionSteps.isEmpty())
    }

    @Test fun `远端消息插入被主键冲突忽略时整页回滚且不推进游标`() = runBlocking {
        val db = device(); val s = seed(db, count = 0)
        val remoteUuid = UUID.randomUUID().toString()
        val existing = message("cloud:$remoteUuid", s).copy(uuid = UUID.randomUUID().toString())
        db.chatDao().writeMessages(listOf(existing))
        val state = SyncStateStore(db)
        state.saveCursor(100, 0)
        val change = SyncPayloadMapper.message(existing.copy(uuid = remoteUuid), s.uuid)
        val error = runCatching { RoomSyncStore(db).applyPullPage(page(change, since = 100)) }.exceptionOrNull()
        assertTrue(error is IllegalStateException)
        assertEquals("SYNC_MESSAGE_IDENTITY_CONFLICT", error?.message)
        assertEquals(100L, state.readCursor().cursor)
        assertNull(db.chatDao().getSyncMessageByUuid(remoteUuid))
        assertEquals(existing.uuid, db.chatDao().getStoredMessage(existing.id, "")!!.uuid)
    }

    @Test fun `旧版把云端消息重算成本地UUID时拉取归还服务器身份并继续同步`() = runBlocking {
        val db = device(); val s = seed(db, count = 0)
        val remoteUuid = UUID.randomUUID().toString()
        val rehashed = UUID.nameUUIDFromBytes("EveryTalk:messages:cloud:$remoteUuid".toByteArray(Charsets.UTF_8)).toString()
        val existing = message("cloud:$remoteUuid", s).copy(uuid = rehashed)
        db.chatDao().writeMessages(listOf(existing))
        val state = SyncStateStore(db)
        state.saveCursor(100, 0)
        RoomSyncStore(db).applyPullPage(page(SyncPayloadMapper.message(existing.copy(uuid = remoteUuid), s.uuid), since = 100))
        assertEquals(remoteUuid, db.chatDao().getStoredMessage(existing.id, "")!!.uuid)
        assertEquals(remoteUuid, com.android.everytalk.data.database.entities.localSyncUuid("messages", "cloud:$remoteUuid"))
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test fun `两设备修改标签后刷新当前输入框且取消立即生效`() = runBlocking {
        val a = device(); val b = device(); val api = FakeSyncApi(); val s = seed(a)
        val source = com.android.everytalk.data.database.RoomDataSource(ApplicationProvider.getApplicationContext(), a)
        run(a, api); run(b, api)
        val state = com.android.everytalk.statecontroller.ViewModelStateHolder()
        val restoredId = b.chatDao().getSessionByUuid(s.uuid)!!.id
        state.setApiHandler(io.mockk.mockk(relaxed = true))
        val restoredSource = com.android.everytalk.data.database.RoomDataSource(ApplicationProvider.getApplicationContext(), b)
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob())
        kotlinx.coroutines.Dispatchers.setMain(kotlinx.coroutines.test.UnconfinedTestDispatcher())
        try {
            val persistence = io.mockk.spyk(com.android.everytalk.ui.screens.viewmodel.DataPersistenceManager(
                ApplicationProvider.getApplicationContext(), state, scope, io.mockk.mockk(relaxed = true)))
            io.mockk.every { persistence.roomDataSource } returns com.android.everytalk.data.database.RoomDataSource(ApplicationProvider.getApplicationContext(), b)
            for (enabled in listOf(true, false)) {
                source.setSetting("conversation_function_toggle_states", buildJsonObject {
                    put(s.id, buildJsonObject {
                        put("webSearchEnabled", enabled); put("mcpEnabled", enabled)
                        put("agentEnabled", enabled); put("codeExecutionEnabled", enabled)
                    })
                }.toString())
                run(a, api); run(b, api)
                if (enabled) {
                    persistence.refreshSyncedConfigurations { true }
                    assertFalse("文字同步不能把标签套到当前生图页", state._isMcpEnabledForNextRequest.value)
                }
                persistence.refreshSyncedConfigurations { false }
                // 必须经过实际的历史打开入口，不能预先手动填入正确会话 ID 掩盖消息/会话身份混淆。
                state._historicalConversations.value = listOf(restoredSource.loadHistorySession(restoredId)!!)
                com.android.everytalk.statecontroller.SimpleModeManager(state, io.mockk.mockk(relaxed = true), scope,
                    loadHistorySession = restoredSource::loadHistorySession).loadTextHistory(0)
                assertEquals(restoredId, state._currentConversationId.value)
                assertEquals(enabled, state._isMcpEnabledForNextRequest.value)
                assertEquals(enabled, state._isAgentEnabled.value)
                assertEquals(enabled, state._isWebSearchEnabled.value)
                assertEquals(enabled, state._isCodeExecutionEnabled.value)
                assertTrue(RoomSyncStore(b).pendingBatch().isEmpty())
            }
            // 兼容旧版省略默认 false 的存储格式；空对象也必须清掉之前已同步的开启状态。
            source.setSetting("conversation_function_toggle_states", """{"${s.id}":{"mcpEnabled":true}}""")
            run(a, api); run(b, api)
            persistence.refreshSyncedConfigurations { false }
            assertTrue(state._isMcpEnabledForNextRequest.value)
            source.setSetting("conversation_function_toggle_states", """{"${s.id}":{}}""")
            run(a, api); run(b, api)
            persistence.refreshSyncedConfigurations { false }
            assertFalse(state._isMcpEnabledForNextRequest.value)
        } finally {
            scope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
            kotlinx.coroutines.Dispatchers.resetMain()
            io.mockk.unmockkAll()
        }
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test fun `界面读取期间用户改变模型和标签不能被旧快照覆盖`() = runBlocking {
        val state = com.android.everytalk.statecontroller.ViewModelStateHolder()
        state.setCurrentConversationId("active")
        val config = com.android.everytalk.data.DataClass.ApiConfig("https://example.org/v1", "", "old", "custom", name = "旧模型")
        state._apiConfigs.value = listOf(config)
        state._selectedApiConfig.value = config
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob())
        kotlinx.coroutines.Dispatchers.setMain(kotlinx.coroutines.test.UnconfinedTestDispatcher())
        try {
            val persistence = io.mockk.spyk(com.android.everytalk.ui.screens.viewmodel.DataPersistenceManager(
                ApplicationProvider.getApplicationContext(), state, scope, io.mockk.mockk(relaxed = true)))
            val source = io.mockk.mockk<com.android.everytalk.data.database.RoomDataSource>(relaxed = true)
            io.mockk.every { persistence.roomDataSource } returns source
            io.mockk.coEvery { source.loadApiConfigs() } coAnswers {
                // 模拟 IO 读取悬挂期间用户在主线程改了选择；不能再写回 IO 开始前的状态。
                state.conversationApiConfigIds.value = mapOf("active" to "new-model")
                state._selectedApiConfig.value = config.copy(id = "new-model", model = "new")
                state.updateCurrentConversationFunctionToggleState { it.copy(mcpEnabled = true) }
                state.applyCurrentConversationFunctionToggleState()
                listOf(config)
            }
            persistence.refreshSyncedConfigurations { false }
            assertEquals("new-model", state._selectedApiConfig.value!!.id)
            assertEquals("new-model", state.conversationApiConfigIds.value["active"])
            assertTrue(state._isMcpEnabledForNextRequest.value)
            assertTrue(state.getCurrentConversationFunctionToggleState().mcpEnabled)
        } finally {
            scope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
            kotlinx.coroutines.Dispatchers.resetMain()
            io.mockk.unmockkAll()
        }
    }

    @Test fun `Skill启停在操作时记录版本删除和再次安装跨设备不复活旧值`() = runBlocking {
        val a = device(); val b = device(); val api = FakeSyncApi()
        val skill = SkillInstallationEntity("remote:owner/repo#demo", "Demo", "用途说明", "REMOTE", "owner/repo", "skills/demo", "a".repeat(64),
            true, "AUTO", null, 100, 100, null, 0)
        a.skillDao().upsertInstallation(skill)
        run(a, api); run(b, api)
        b.skillDao().setEnabled(skill.skillId, false)
        val snapshot = b.settingsDao().getUserSetting("skills", skill.skillId)!!
        assertEquals(SyncStatus.PENDING, snapshot.syncStatus)
        assertFalse(syncJson.parseToJsonElement(snapshot.value).jsonObject["enabled"]!!.jsonPrimitive.boolean)
        run(b, api); run(a, api)
        assertFalse(a.skillDao().getInstallation(skill.skillId)!!.enabled)
        a.skillDao().deletePackageLocally(skill.packageId)
        assertTrue(a.settingsDao().getUserSetting("skills", skill.skillId)!!.deleted)
        run(a, api); run(b, api)
        assertNull(b.skillDao().getInstallation(skill.skillId))
        val deletedVersion = a.settingsDao().getUserSetting("skills", skill.skillId)!!.updatedAt
        a.skillDao().upsertInstallation(skill.copy(updatedAt = deletedVersion + 1))
        a.skillDao().captureSyncSetting(skill.skillId)
        run(a, api); run(b, api)
        assertTrue(b.skillDao().getInstallation(skill.skillId)!!.enabled)
        assertTrue(RoomSyncStore(a).pendingBatch().isEmpty())
        assertTrue(RoomSyncStore(b).pendingBatch().isEmpty())
    }

    @Test fun `会话记忆按会话UUID跨设备同步，忘记和删除都传播且拉取不回传`() = runBlocking {
        val a = device(); val b = device(); val api = FakeSyncApi()
        val source = seed(a, "chat-a")
        val kind = com.android.everytalk.data.database.entities.MemoryDocumentEntity.KIND_CONVERSATION
        a.memoryDao().upsertDocument(com.android.everytalk.data.database.entities.MemoryDocumentEntity("chat-a", kind, "节点迁移", "- 迁到 sing-box", 50, 200))
        SyncSettingsProjector(a).refresh()
        run(a, api); run(b, api)
        // B 上同一会话的本地 ID 不同，摘要落到对应的本地会话上，B 不必再花 token 整理。
        val remoteId = b.chatDao().getSessionByUuid(source.uuid)!!.id
        assertTrue(remoteId != "chat-a")
        assertEquals("- 迁到 sing-box", b.memoryDao().getDocument(remoteId)!!.content)
        assertEquals(50L, b.memoryDao().getDocument(remoteId)!!.sourceUpdatedAt)
        SyncSettingsProjector(b).refresh()
        assertTrue(RoomSyncStore(b).pendingBatch().isEmpty())

        // B 上忘记：A 也清空，且保留来源时间，A 不会再重新生成。
        com.android.everytalk.data.memory.MemoryRepository(b).forgetConversationSummary(remoteId)
        run(b, api); run(a, api)
        assertEquals("", a.memoryDao().getDocument("chat-a")!!.content)
        assertEquals(50L, a.memoryDao().getDocument("chat-a")!!.sourceUpdatedAt)

        // A 删除会话后摘要随之删除，墓碑传到 B。
        a.memoryDao().upsertDocument(a.memoryDao().getDocument("chat-a")!!.copy(content = "- 新内容", generatedAt = System.currentTimeMillis() + 1_000))
        SyncSettingsProjector(a).refresh(); run(a, api); run(b, api)
        assertEquals("- 新内容", b.memoryDao().getDocument(remoteId)!!.content)
        a.chatDao().deleteSession("chat-a")
        a.memoryDao().deleteDocument("chat-a")
        SyncSettingsProjector(a).refresh(); run(a, api); run(b, api)
        assertNull(b.memoryDao().getDocument(remoteId))
        assertTrue(RoomSyncStore(a).pendingBatch().isEmpty())
        assertTrue(RoomSyncStore(b).pendingBatch().isEmpty())
    }

    @Test fun `MCP两设备改名停用删除后不会保留旧配置或回传`() = runBlocking {
        val a = device(); val b = device(); val api = FakeSyncApi()
        a.mcpConfigDao().insertConfig(McpServerConfigEntity("mcp-demo", "旧名称", "https://mcp.example/mcp", "HTTP"))
        run(a, api); run(b, api)
        val changed = b.mcpConfigDao().getConfigById("mcp-demo")!!.copy(name = "新名称", enabled = false)
        b.mcpConfigDao().updateConfig(changed)
        SyncSettingsProjector(b).refresh()
        run(b, api); run(a, api)
        assertEquals(changed, a.mcpConfigDao().getConfigById("mcp-demo"))
        b.mcpConfigDao().deleteConfigById("mcp-demo")
        SyncSettingsProjector(b).markDeleted("mcp_servers", syncStableSettingKey("mcp_servers", "mcp-demo"))
        run(b, api); run(a, api)
        assertNull(a.mcpConfigDao().getConfigById("mcp-demo"))
        assertTrue(RoomSyncStore(a).pendingBatch().isEmpty())
    }

    @Test fun `界面旧列表保存不能复活已同步删除的配置`() = runBlocking {
        val db = device()
        val source = com.android.everytalk.data.database.RoomDataSource(ApplicationProvider.getApplicationContext(), db)
        val config = com.android.everytalk.data.DataClass.ApiConfig("https://api.example/v1", "key", "model", "我的服务", id = "cfg-1", name = "模型")
        source.saveApiConfigs(listOf(config))
        source.saveApiConfigs(emptyList())
        source.saveApiConfigs(listOf(config))
        assertTrue(source.loadApiConfigs().isEmpty())
        assertTrue(db.settingsDao().getUserSetting("api_configs", "cfg-1")!!.deleted)
        source.saveApiConfigs(listOf(config), reviveDeleted = true)
        assertEquals(listOf("cfg-1"), source.loadApiConfigs().map { it.id })
        // 同步刚加进库、界面还没拿到的配置，不能被旧列表当成删除。
        db.apiConfigDao().insertConfigs(listOf(config.copy(id = "cfg-remote", model = "model-2").toEntity()))
        source.saveApiConfigs(listOf(config))
        assertEquals(setOf("cfg-1", "cfg-remote"), source.loadApiConfigs().map { it.id }.toSet())
        assertFalse(db.settingsDao().getUserSetting("api_configs", "cfg-remote")!!.deleted)
    }

    @Test fun `多设备各自添加的同一模型只保留一条并迁移会话绑定`() = runBlocking {
        val db = device()
        val source = com.android.everytalk.data.database.RoomDataSource(ApplicationProvider.getApplicationContext(), db)
        val config = com.android.everytalk.data.DataClass.ApiConfig("https://api.example/v1", "key", "model", "我的服务", id = "cfg-b", name = "模型")
        source.saveApiConfigs(listOf(config))
        // 另一台设备添加的同一模型经同步写进库，会话绑定的是它。
        db.apiConfigDao().insertConfigs(listOf(config.copy(id = "cfg-a").toEntity()))
        source.saveConversationApiConfigIds(mapOf("c1" to "cfg-b"))
        source.saveSelectedConfigId("cfg-b")

        assertEquals(listOf("cfg-a"), source.loadApiConfigs().map { it.id })
        assertTrue(db.settingsDao().getUserSetting("api_configs", "cfg-b")!!.deleted)
        assertEquals(mapOf("c1" to "cfg-a"), source.loadConversationApiConfigIds())
        assertEquals("cfg-a", source.loadSelectedConfigId())
    }

    @Test fun `界面旧列表保存不能把同步更新过的配置改回旧内容`() = runBlocking {
        val db = device()
        val source = com.android.everytalk.data.database.RoomDataSource(ApplicationProvider.getApplicationContext(), db)
        val a = com.android.everytalk.data.DataClass.ApiConfig("https://api.example/v1", "key", "model", "我的服务", id = "cfg-a", name = "A")
        val b = a.copy(id = "cfg-b", name = "B")
        source.saveApiConfigs(listOf(a, b))
        val shown = source.loadApiConfigs()
        // 另一台设备改了 A 的名称，同步写进库，界面仍拿着旧列表。
        db.apiConfigDao().insertConfigs(listOf(a.copy(name = "A-云端新").toEntity()))
        source.saveApiConfigs(shown.map { if (it.id == "cfg-b") it.copy(name = "B-用户改") else it })
        val saved = source.loadApiConfigs().associate { it.id to it.name }
        assertEquals("A-云端新", saved["cfg-a"])
        assertEquals("B-用户改", saved["cfg-b"])
    }

    @Test fun `同步前的后台投影不复活墓碑也不按当前时间盖过别处修改`() = runBlocking {
        val db = device()
        val config = com.android.everytalk.data.DataClass.ApiConfig("https://api.example/v1", "key", "model", "我的服务", id = "cfg-1", name = "模型")
        db.apiConfigDao().insertConfigs(listOf(config.toEntity()))
        SyncSettingsProjector(db).refresh()
        val captured = db.settingsDao().getUserSetting("api_configs", "cfg-1")!!.updatedAt
        db.apiConfigDao().insertConfigs(listOf(config.copy(name = "后台差异").toEntity()))
        SyncSettingsProjector(db, background = true).refresh()
        assertEquals(captured + 1, db.settingsDao().getUserSetting("api_configs", "cfg-1")!!.updatedAt)
        SyncSettingsProjector(db).markDeleted("api_configs", "cfg-1")
        SyncSettingsProjector(db, background = true).refresh()
        assertTrue(db.settingsDao().getUserSetting("api_configs", "cfg-1")!!.deleted)
    }

    @Test fun `两设备保留各自历史且拉取不产生回传`() = runBlocking {
        val a = device(); val b = device(); val api = FakeSyncApi()
        seed(a, "a"); seed(b, "b")
        assertTrue(SyncStateStore(a).prepareAutomaticAccount("same-account", Binding()))
        assertTrue(SyncStateStore(b).prepareAutomaticAccount("same-account", Binding()))
        assertEquals(SyncRunResult.Completed, run(a, api))
        assertEquals(SyncRunResult.Completed, run(b, api))
        run(a, api)
        assertEquals(2, a.chatDao().getAllSessions(false).size)
        assertEquals(2, b.chatDao().getAllSessions(false).size)
        assertTrue(RoomSyncStore(a).pendingBatch().isEmpty())
        assertTrue(RoomSyncStore(b).pendingBatch().isEmpty())
        val pushes = api.pushes; run(b, api); run(a, api)
        assertEquals(pushes, api.pushes)
        assertEquals(4, api.rows.size)
    }

    @Test fun `跨会话打包500条新消息保留父会话和顺序`() = runBlocking {
        val db = device()
        val parents = listOf(seed(db, "left", 250), seed(db, "right", 250))
        parents.forEach { db.chatDao().markSessionSyncedIfVersion(it.uuid, it.updatedAt) }
        val store = RoomSyncStore(db)
        store.prepareForSync()
        val expected = parents.associate { it.id to it.uuid }
        val times = List(7) {
            val start = System.nanoTime()
            val batch = store.pendingBatch()
            val elapsed = System.nanoTime() - start
            assertEquals(500, batch.size)
            assertEquals(batch.map { it.change.id }.sorted(), batch.map { it.change.id })
            batch.forEach { assertEquals(expected.getValue(it.localId.substringBefore('-')), it.change.payload.getValue("sessionId").jsonPrimitive.content) }
            elapsed
        }
        println("Room 500 messages median ns=${times.sorted()[3]}")
    }

    @Test fun `500条分批断网后新引擎续传不重复正文不跳序号`() = runBlocking {
        val db = device(); seed(db, count = 1001)
        val api = FakeSyncApi().apply { failPushNumber = 2 }
        assertTrue(runCatching { run(db, api) }.isFailure)
        val cursor = SyncStateStore(db).readCursor().cursor
        assertEquals(500L, cursor)
        assertTrue(RoomSyncStore(db).pendingBatch().isNotEmpty())
        api.failPushNumber = null
        assertEquals(SyncRunResult.Completed, run(db, api))
        assertEquals(1002, api.rows.size)
        assertEquals(1002L, SyncStateStore(db).readCursor().cursor)
        assertTrue(RoomSyncStore(db).pendingBatch().isEmpty())
        assertEquals(3, api.pushes)
    }

    @Test fun `上传期间改标题旧ACK与pull都不能覆盖新变更`() = runBlocking {
        val db = device(); val s = seed(db); val store = RoomSyncStore(db)
        val pending = store.pendingBatch(); val api = FakeSyncApi()
        api.beforePushReply = { db.chatDao().writeSession(s.copy(title = "新标题", updatedAt = 101)) }
        store.applyPush(api.push(pending.map { it.change }), pending)
        store.applyPullPage(api.pull(0))
        assertEquals("新标题", db.chatDao().getStoredSession(s.id)!!.title)
        assertEquals(SyncStatus.PENDING, db.chatDao().getStoredSession(s.id)!!.syncStatus)
        assertEquals(1, store.pendingBatch().size)
        run(db, api)
        assertEquals("新标题", api.rows.getValue("sessions" to s.uuid).payload["title"]!!.jsonPrimitive.content)
    }

    @Test fun `同毫秒修改也不被旧确认吞掉且本地标题版本单调`() = runBlocking {
        val db = device(); val s = seed(db); val store = RoomSyncStore(db); val pending = store.pendingBatch()
        val response = FakeSyncApi().push(pending.map { it.change })
        db.chatDao().writeSession(s.copy(title = "相同版本新内容"))
        store.applyPush(response, pending)
        assertEquals(SyncStatus.PENDING, db.chatDao().getStoredSession(s.id)!!.syncStatus)
        db.chatDao().updateSessionTitle(s.id, "再改", now = 100)
        assertEquals(101, db.chatDao().getStoredSession(s.id)!!.updatedAt.toInt())
    }

    @Test fun `引用片段随消息同步并在另一设备解析回原消息`() = runBlocking {
        val db = device(); val s = seed(db); val store = RoomSyncStore(db)
        val source = db.chatDao().getMessagesForSession(s.id).single()
        val quoted = message("quoted", s).copy(contentParts = listOf(
            MessageContentPart.QuoteReference(MessageQuoteReference(
                sourceConversationId = s.id, sourceMessageId = source.id, quotedText = "被引用的回答",
            )),
            MessageContentPart.Text("请解释"),
        ))
        db.chatDao().writeMessages(listOf(quoted))
        val change = store.pendingBatch().map { it.change }.single { it.id == quoted.uuid }
        val segments = change.payload["bodySegments"]!!.jsonArray
        assertEquals("quote", segments[0].jsonObject["type"]!!.jsonPrimitive.content)
        // 上传的是同步 UUID，不是这台设备的本地主键。
        assertEquals(s.uuid, segments[0].jsonObject["sourceConversationId"]!!.jsonPrimitive.content)
        assertEquals(source.uuid, segments[0].jsonObject["sourceMessageId"]!!.jsonPrimitive.content)

        // 另一台设备：原消息和引用一起到达后，来源能解析回本机 ID。
        val other = device()
        val otherStore = RoomSyncStore(other)
        otherStore.applyPullPage(page(SyncPayloadMapper.session(s), SyncPayloadMapper.message(source, s.uuid), change))
        val restored = other.chatDao().getMessageByUuid(quoted.uuid)!!
        val quote = restored.contentParts.filterIsInstance<MessageContentPart.QuoteReference>().single().reference
        // 另一台设备上原消息/会话的本地主键本来就和源设备不同，引用要指向这台设备的 ID。
        assertEquals(other.chatDao().getMessageByUuid(source.uuid)!!.id, quote.sourceMessageId)
        assertEquals(other.chatDao().getSessionByUuid(s.uuid)!!.id, quote.sourceConversationId)
        assertEquals("被引用的回答", quote.quotedText)
    }

    @Test fun `上传中删除消息保留墓碑且旧响应不能复活`() = runBlocking {
        val db = device(); val s = seed(db); val store = RoomSyncStore(db)
        val pending = store.pendingBatch(); store.reservePush(pending)
        db.chatDao().deleteMessagesByIds(s.id, listOf("local-0"))
        store.applyPush(FakeSyncApi().push(pending.map { it.change }), pending)
        val tombstone = store.pendingBatch().single().change
        assertTrue(tombstone.deleted)
        assertTrue(tombstone.payload.isEmpty())
    }

    @Test fun `消息先到设置先到后续会话到达正确投影且同UUID不覆盖`() = runBlocking {
        val db = device(); val s = session(); val store = RoomSyncStore(db)
        val msg = SyncPayloadMapper.message(message("m", s), s.uuid)
        val setting = UserSettingEntity("conversation_groups", "Work", "[\"${s.uuid}\"]", updatedAt = 100)
        store.applyPullPage(page(SyncPayloadMapper.userSetting(setting), msg))
        val local = db.chatDao().getSessionByUuid(s.uuid)!!
        assertEquals(listOf(local.id), db.settingsDao().getConversationGroups().single().conversationIds)
        store.applyPullPage(page(SyncPayloadMapper.session(s), msg.copy(payload = JsonObject(msg.payload + ("text" to JsonPrimitive("不能覆盖")))), since = 2))
        assertEquals("m", db.chatDao().getMessageByUuid(msg.id)!!.text)
        assertEquals("标题", db.chatDao().getSessionByUuid(s.uuid)!!.title)
        assertTrue("不应产生回传：${store.pendingBatch().map { it.change.payload["kind"] to it.change.payload["key"] }}", store.pendingBatch().isEmpty())
    }

    @Test fun `会话墓碑删除子消息及草稿消息墓碑防乱序复活`() = runBlocking {
        val db = device(); val s = seed(db); val store = RoomSyncStore(db)
        db.chatDao().writeDrafts(listOf(MessageDraftEntity(message("draft", s))))
        store.applyPullPage(page(SyncPayloadMapper.session(s.copy(deleted = true))))
        assertTrue(db.chatDao().getMessagesForSession(s.id).isEmpty())
        assertTrue(db.chatDao().getDrafts(s.id).isEmpty())
        assertTrue(store.pendingBatch().isEmpty())
        val other = session("other"); val msg = SyncPayloadMapper.message(message("orphan", other), other.uuid)
        store.applyPullPage(page(msg.copy(deleted = true, payload = JsonObject(emptyMap())), since = 1))
        store.applyPullPage(page(msg, since = 2))
        assertNull(db.chatDao().getMessageByUuid(msg.id))
    }

    @Test fun `rejected和session_deleted不会无限重试`() = runBlocking {
        val db = device(); seed(db); val store = RoomSyncStore(db); val pending = store.pendingBatch()
        store.applyPush(PushResponse(pending.mapIndexed { i, s -> PushResult(i, s.change.entity, s.change.id, "rejected",
            error = SyncError(if (s.entity == SyncEntity.MESSAGES) "session_deleted" else "INVALID_PAYLOAD", "测试")) }), pending)
        assertTrue(store.pendingBatch().isEmpty())
        assertEquals(1, db.settingsDao().syncRejectedCount())
        assertNull(db.chatDao().getStoredMessage("local-0", ""))
    }

    @Test fun `云端同时清空记录和密钥必须先暂停上传`() = runBlocking {
        val db = device(); val api = FakeSyncApi()
        seed(db); run(db, api)
        db.chatDao().updateSessionTitle("local", "本机变更")
        val pushes = api.pushes
        api.clearCloud()
        val reset = object : SyncApi by api {
            override suspend fun pull(since: Long, limit: Int) = api.pull(since, limit).copy(secretsEpoch = 1)
        }
        assertEquals(SyncRunResult.PausedForEpoch(1), run(db, reset))
        assertEquals(pushes, api.pushes)
        assertEquals(1L, SyncStateStore(db).epochDecision())
    }

    @Test fun `首次只读请求可与封存并行但封存失败不得应用任何页`() = runBlocking {
        val db = device(); val state = SyncStateStore(db); val cloud = FakeSyncApi()
        cloud.pageSize = 1
        val first = session("first"); val second = session("second")
        cloud.push(listOf(SyncPayloadMapper.session(first), SyncPayloadMapper.session(second)))
        val responseReady = kotlinx.coroutines.CompletableDeferred<Unit>()
        val api = object : SyncApi by cloud {
            override suspend fun pull(since: Long, limit: Int) = cloud.pull(since, limit).also { responseReady.complete(Unit) }
        }
        val store = RoomSyncStore(db)
        val failure = runCatching {
            SyncEngine(api, store, state, duringFirstPull = {
                // 串行实现会在这里超时；即使网络已返回，落库仍必须等到封存成功。
                kotlinx.coroutines.withTimeout(3000) { responseReady.await() }
                error("capture failed")
            }).runOnce()
        }.exceptionOrNull()
        assertEquals("capture failed", failure?.message)
        assertNull(db.chatDao().getSessionByUuid(first.uuid))
        assertEquals(0L, state.readCursor().cursor)
        var captures = 0
        val retry = SyncEngine(api, store, state, duringFirstPull = { captures++ })
        assertEquals(SyncRunResult.Completed, retry.runOnce())
        assertEquals(1, captures)
        assertNotNull(db.chatDao().getSessionByUuid(second.uuid))
        assertEquals(cloud.seq, state.readCursor().cursor)

        // 网络先失败也不能取消本机封存，仍按原异常类型交给 Worker 退避。
        val offline = object : SyncApi by cloud {
            override suspend fun pull(since: Long, limit: Int): PullResponse = throw java.io.IOException("offline")
        }
        val error = runCatching {
            SyncEngine(offline, store, state, duringFirstPull = { kotlinx.coroutines.yield(); captures++ }).runOnce()
        }.exceptionOrNull()
        assertTrue(error is java.io.IOException)
        assertEquals(2, captures)
        assertEquals(cloud.seq, state.readCursor().cursor)
    }

    @Test fun `空页与附件页不重复读凭据且混合设置页仍封存凭据`() = runBlocking {
        val db = device(); val api = FakeSyncApi(); val state = SyncStateStore(db)
        var pages = 0
        val engine = SyncEngine(api, RoomSyncStore(db), state, beforePullPage = { pages++ })
        repeat(2) { assertEquals(SyncRunResult.Completed, engine.runOnce()) }
        assertEquals(0, pages)
        assertEquals(SyncCursorState(0, 0), state.readCursor())
        assertEquals(0L, state.readSecretsEpoch())
        val attachment = SyncAttachmentEntity(UUID.randomUUID().toString(), session().uuid, UUID.randomUUID().toString(),
            "test", "text/plain", 3, "a".repeat(64), kind = "file", updatedAt = 1)
        api.push(listOf(SyncPayloadMapper.attachment(attachment)))
        assertEquals(SyncRunResult.Completed, engine.runOnce())
        assertEquals(0, pages)
        assertEquals(SyncStatus.SYNCED, db.syncAttachmentDao().get(attachment.id)?.syncStatus)
        seed(db)
        db.settingsDao().insertSetting(SystemSettingEntity("memory_enabled", "true"))
        assertEquals(SyncRunResult.Completed, engine.runOnce())
        assertEquals(1, pages)
        assertEquals(SyncCursorState(api.seq, 0), state.readCursor())
    }

    @Test fun `附件中间页不重建设置且末页仍保护本地修改并保留相同附件回执`() = runBlocking {
        val db = device(); val store = RoomSyncStore(db); val settings = db.settingsDao()
        val row = SyncAttachmentEntity(UUID.randomUUID().toString(), session().uuid, UUID.randomUUID().toString(),
            "test", "text/plain", 3, "a".repeat(64), kind = "file", updatedAt = 1)
        val change = SyncPayloadMapper.attachment(row)
        settings.insertSetting(SystemSettingEntity("memory_enabled", "true"))
        store.applyPullPage(page(change).copy(hasMore = true))
        assertNull(settings.getUserSetting("memory_switches", "default"))
        val marker = "sync_resource_received:${row.messageId}"
        settings.insertSetting(SystemSettingEntity(marker, "ok"))
        store.applyPullPage(page(change, since = 1))
        assertEquals(SyncStatus.PENDING, settings.getUserSetting("memory_switches", "default")?.syncStatus)
        assertEquals("ok", settings.getValue(marker))
        // 基础列不变而归档扩展字段变化，仍必须重新恢复，不能复用旧回执。
        store.applyPullPage(page(change.copy(payload = JsonObject(change.payload + ("resourceVersion" to JsonPrimitive("v2")))), since = 2))
        assertNull(settings.getValue(marker))
        assertEquals(SyncCursorState(3, 0), SyncStateStore(db).readCursor())
    }

    @Test fun `仅密钥变化即使末页为空也从零重拉并保留数据代次`() = runBlocking {
        val db = device(); val api = FakeSyncApi()
        seed(db); run(db, api)
        val cursors = mutableListOf<Long>()
        val reset = object : SyncApi by api {
            override suspend fun pull(since: Long, limit: Int): PullResponse {
                cursors += since
                return api.pull(since, limit).copy(secretsEpoch = 1)
            }
        }
        assertEquals(SyncRunResult.Completed, run(db, reset))
        assertEquals(listOf(api.seq, 0L), cursors)
        assertEquals(SyncCursorState(api.seq, 0), SyncStateStore(db).readCursor())
    }

    @Test fun `epoch变更先暂停绝不push同意才重新上传否则关闭保留本地`() = runBlocking {
        val db = device(); seed(db); val api = FakeSyncApi(); run(db, api)
        api.clearCloud()
        db.chatDao().updateSessionTitle("local", "本地新标题")
        val pushes = api.pushes
        assertEquals(SyncRunResult.PausedForEpoch(1), run(db, api))
        assertEquals(pushes, api.pushes)
        assertFalse(SyncStateStore(db).isEnabled())
        assertEquals(1L, SyncStateStore(db).epochDecision())
        SyncStateStore(db).markAllLocalDataPending()
        run(db, api)
        assertEquals(2, api.rows.size)
        api.clearCloud(); run(db, api)
        SyncStateStore(db).rejectEpochUpload()
        assertEquals(SyncRunResult.Disabled, run(db, api))
        assertEquals(1, db.chatDao().getMessagesForSession("local").size)
    }

    @Test fun `本地模式不请求不确认不清业务数据`() = runBlocking {
        val db = device(); seed(db); val api = FakeSyncApi()
        // AuthState.LocalOnly 由 Worker 通过 canSync=false 传入；数据库不再保存“同步开关”。
        assertEquals(SyncRunResult.Disabled, run(db, api, allowed = false))
        assertEquals(0, api.pulls + api.pushes)
        assertEquals(2, RoomSyncStore(db).pendingBatch().size)
    }

    @Test fun `游客转账号自动接管旧本地历史无需开启开关`() = runBlocking {
        val db = device(); seed(db); val state = SyncStateStore(db); val binding = Binding()
        db.chatDao().keepAllTextLocal()
        assertTrue(RoomSyncStore(db).pendingBatch().isEmpty())
        assertTrue(state.prepareAutomaticAccount("account-a", binding))
        assertEquals("account-a", binding.accountId)
        assertTrue(state.isEnabled())
        assertEquals(2, RoomSyncStore(db).pendingBatch().size)
        val api = FakeSyncApi(); run(db, api)
        assertEquals(2, api.rows.size)
        assertTrue(RoomSyncStore(db).pendingBatch().isEmpty())
    }

    @Test fun `云端账号就绪检查不等待后台附件同步且仍遵守暂停和退出`() = runBlocking {
        val db = device(); seed(db)
        val state = SyncStateStore(db); val binding = Binding()
        assertTrue(state.ensureAutomaticAccount("a", binding))
        val entered = kotlinx.coroutines.CompletableDeferred<Unit>()
        val release = kotlinx.coroutines.CompletableDeferred<Unit>()
        val sync = async {
            SyncEngine(FakeSyncApi(), RoomSyncStore(db), state, beforeComplete = {
                entered.complete(Unit)
                release.await()
            }).runOnce()
        }
        try {
            kotlinx.coroutines.withTimeout(3_000) { entered.await() }
            assertTrue(SyncRuntimeLock.mutex.isLocked)
            // 旧入口会排队等同步结束，证明这里确实覆盖了手机上的同锁阻塞。
            val legacy = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                state.prepareAutomaticAccount("a", binding)
            }
            try {
                assertFalse(legacy.isCompleted)
                kotlinx.coroutines.withTimeout(3_000) {
                    assertTrue(state.ensureAutomaticAccount("a", binding))
                    assertFalse(state.ensureAutomaticAccount("a", binding) { false })
                    state.pauseAfterCloudReset()
                    assertFalse(state.ensureAutomaticAccount("a", binding))
                    state.resumeAfterCloudReset()
                    state.requireEpochDecision(3)
                    assertFalse(state.ensureAutomaticAccount("a", binding))
                }
                assertFalse(release.isCompleted)
            } finally {
                legacy.cancel()
                legacy.join()
            }
        } finally {
            release.complete(Unit)
            sync.await()
        }
    }

    @Test fun `重启和资料刷新保留游标且不重复上传拒绝记录`() = runBlocking {
        val db = device(); val session = seed(db); val binding = Binding()
        val state = SyncStateStore(db)
        state.prepareAutomaticAccount("a", binding)
        val api = FakeSyncApi(); run(db, api)
        val cursor = state.readCursor()
        db.chatDao().markSessionRejectedIfVersion(session.uuid, session.updatedAt)
        db.settingsDao().insertSetting(SystemSettingEntity("sync_rejected:sessions:${session.uuid}", "INVALID_PAYLOAD"))
        assertTrue(SyncStateStore(db).prepareAutomaticAccount("a", binding))
        assertEquals(cursor, state.readCursor())
        assertEquals(1, db.settingsDao().syncRejectedCount())
        assertTrue(RoomSyncStore(db).pendingBatch().isEmpty())
        val pushes = api.pushes; run(db, api)
        assertEquals(pushes, api.pushes)
    }

    @Test fun `退出后游客不发请求重新登录同账号同步游客期间新数据`() = runBlocking {
        val db = device(); seed(db); val state = SyncStateStore(db); val binding = Binding()
        state.prepareAutomaticAccount("a", binding)
        val api = FakeSyncApi(); run(db, api)
        seed(db, "guest-new")
        val requests = api.pushes + api.pulls
        assertEquals(SyncRunResult.Disabled, run(db, api, allowed = false))
        assertEquals(requests, api.pushes + api.pulls)
        assertEquals(2, db.chatDao().getAllSessions(false).size)
        assertTrue(SyncStateStore(db).prepareAutomaticAccount("a", binding))
        assertEquals(2, RoomSyncStore(db).pendingBatch().size)
        run(db, api)
        assertEquals(4, api.rows.size)
    }

    @Test fun `登录另一个账号等待三选一不能自动改绑定或上传`() = runBlocking {
        val db = device(); seed(db); val state = SyncStateStore(db); val binding = Binding()
        state.prepareAutomaticAccount("a", binding)
        assertFalse(state.prepareAutomaticAccount("b", binding))
        assertEquals("a", binding.accountId)
        assertEquals("a", db.settingsDao().getValue(SyncStateStore.KEY_ACCOUNT))
        // 明确选择“上传到当前账号”后，后续重启不再重复询问或重置队列。
        state.prepareAccount("b", upload = true); binding.bindTo("b")
        assertTrue(state.prepareAutomaticAccount("b", binding))
        assertEquals("b", binding.accountId)
    }

    @Test fun `登录准备途中已退出不改绑定或启用同步`() = runBlocking {
        val db = device(); seed(db); val state = SyncStateStore(db); val binding = Binding()
        assertFalse(state.prepareAutomaticAccount("a", binding) { false })
        assertNull(binding.accountId)
        assertNull(db.settingsDao().getValue(SyncStateStore.KEY_ACCOUNT))
    }

    @Test fun `删除云端或epoch拒绝上传后重启登录不能重新上传`() = runBlocking {
        val db = device(); seed(db); val state = SyncStateStore(db); val binding = Binding()
        state.prepareAutomaticAccount("a", binding)
        val api = FakeSyncApi(); run(db, api)
        state.pauseAfterCloudReset(); api.clearCloud()
        assertFalse(SyncStateStore(db).prepareAutomaticAccount("a", binding))
        assertEquals(SyncRunResult.Disabled, run(db, api))
        assertTrue(api.rows.isEmpty())
        assertEquals(1, db.chatDao().getMessagesForSession("local").size)
        state.requireEpochDecision(api.epoch); state.rejectEpochUpload()
        assertNull(state.epochDecision())
        assertFalse(SyncStateStore(db).prepareAutomaticAccount("a", binding))
        // 只有再次明确选择上传，才重新协商 epoch 并上传本地副本。
        state.resumeAfterCloudReset()
        assertFalse(state.isPausedAfterCloudReset())
        assertEquals(SyncRunResult.Completed, run(db, api))
        assertEquals(2, api.rows.size)
    }

    @Test fun `升级旧版未开启同步的账号自动接管一次历史`() = runBlocking {
        val db = device(); seed(db); val state = SyncStateStore(db); val binding = Binding("a")
        db.chatDao().keepAllTextLocal()
        db.settingsDao().insertSetting(SystemSettingEntity(SyncStateStore.KEY_ACCOUNT, "a"))
        assertTrue(state.prepareAutomaticAccount("a", binding))
        val api = FakeSyncApi(); run(db, api)
        assertTrue(SyncStateStore(db).prepareAutomaticAccount("a", binding))
        assertTrue(RoomSyncStore(db).pendingBatch().isEmpty())
        assertEquals(2, api.rows.size)
    }

    @Test fun `首次开启不上传旧历史换账号重置快照旧记录仍本地`() = runBlocking {
        val db = device(); seed(db); val state = SyncStateStore(db)
        state.prepareAccount("a", false)
        assertTrue(RoomSyncStore(db).pendingBatch().isEmpty())
        seed(db, "new"); assertEquals(2, RoomSyncStore(db).pendingBatch().size)
        state.saveCursor(99, 5); state.prepareAccount("b", false)
        assertEquals(SyncCursorState(0, -1), state.readCursor())
        assertTrue(RoomSyncStore(db).pendingBatch().isEmpty())
        assertEquals(2, db.chatDao().getAllSessions(false).size)
    }

    @Test fun `批量UTF8限制生图草稿密钥工具附件永不上传`() = runBlocking {
        val db = device(); val s = seed(db, count = 40)
        val image = s.copy(id = "image", uuid = UUID.randomUUID().toString(), isImageGeneration = true)
        db.chatDao().writeSession(image); db.chatDao().writeMessages(listOf(message("image-message", image)))
        db.chatDao().writeDrafts(listOf(MessageDraftEntity(message("draft", s, "草稿秘密"))))
        db.settingsDao().insertSetting(SystemSettingEntity("api_key", "本地密钥"))
        val msgs = db.chatDao().getPendingSyncMessages().map { it.copy(text = "字".repeat(15000), executionStatus = "工具秘密", imageUrls = listOf("https://private.example/picture")) }
        db.chatDao().writeMessages(msgs)
        val batch = RoomSyncStore(db).pendingBatch()
        val body = syncJson.encodeToString(PushRequest.serializer(), PushRequest(batch.map { it.change }))
        assertTrue(body.toByteArray().size <= 1024 * 1024)
        assertTrue(batch.size < 41)
        listOf("工具秘密", "private.example", "本地密钥", "草稿秘密", "image-message").forEach { assertFalse(body.contains(it)) }
        val value = SyncPayloadMapper.settingValue("""{"conversationIds":["${s.uuid}"],"apiKey":"秘密","attachments":["图片"]}""")
        assertEquals(setOf("conversationIds"), (value as JsonObject).keys)
    }

    @Test fun `首条正好装满一兆时不多算逗号且超一字节不阻塞队列`() = runBlocking {
        val db = device(); val store = RoomSyncStore(db)
        val limit = 1024 * 1024
        fun bytes(changes: List<PushChange>) = syncJson.encodeToString(PushRequest.serializer(), PushRequest(changes)).toByteArray().size
        val base = session("boundary").copy(title = "中\"文")
        val padding = limit - bytes(listOf(SyncPayloadMapper.session(base)))
        val exact = base.copy(title = base.title + "a".repeat(padding))
        db.chatDao().writeSession(exact)
        val first = store.pendingBatch(1)
        assertEquals(limit, bytes(first.map { it.change }))
        db.chatDao().writeSession(exact.copy(title = exact.title + "a", updatedAt = exact.updatedAt + 1))
        assertTrue(store.pendingBatch(1).isEmpty())
        assertEquals(1, db.settingsDao().syncRejectedCount())
        val next = session("small")
        db.chatDao().writeSession(next)
        assertEquals(next.uuid, store.pendingBatch(1).single().change.id)
    }

    @Test fun `单条超限停止重试并报告失败数量`() = runBlocking {
        val db = device(); val s = seed(db)
        db.chatDao().writeMessages(listOf(message("large", s, "字".repeat(30000))))
        val store = RoomSyncStore(db)
        assertEquals(2, store.pendingBatch().size)
        assertEquals(1, db.settingsDao().syncRejectedCount())
        assertEquals(SyncStatus.LOCAL_ONLY, db.chatDao().getStoredMessage("large", "")!!.syncStatus)
    }

    @Test fun `旧版思考过程超限失败在修复后重新入队且保留本地完整内容`() = runBlocking {
        val db = device(); val s = seed(db); val state = SyncStateStore(db); val binding = Binding("same-account")
        db.settingsDao().insertSetting(SystemSettingEntity(SyncStateStore.KEY_ACCOUNT, "same-account"))
        db.settingsDao().insertSetting(SystemSettingEntity(SyncStateStore.KEY_AUTOMATIC_ACCOUNT, "same-account"))
        val large = message("large-reasoning", s, "正文").copy(
            reasoning = "思考".repeat(40000), syncStatus = SyncStatus.PENDING,
        )
        db.chatDao().writeMessages(listOf(large))
        db.chatDao().markMessageRejectedIfVersion(large.uuid, large.updatedAt)
        db.settingsDao().insertSetting(SystemSettingEntity(
            "sync_rejected:messages:${large.uuid}", "MESSAGE_PAYLOAD_TOO_LARGE",
        ))
        state.prepareAutomaticAccount("same-account", binding)
        val change = RoomSyncStore(db).pendingBatch().first { it.change.id == large.uuid }.change
        assertTrue(change.payload.toString().toByteArray().size <= 65536)
        assertEquals("正文", db.chatDao().getStoredMessage("large-reasoning", "")!!.text)
        assertEquals("思考".repeat(40000), db.chatDao().getStoredMessage("large-reasoning", "")!!.reasoning)
        assertEquals(0, db.settingsDao().syncRejectedCount())
        db.chatDao().markMessageRejectedIfVersion(large.uuid, large.updatedAt)
        db.settingsDao().insertSetting(SystemSettingEntity("sync_rejected:messages:${large.uuid}", "MESSAGE_PAYLOAD_TOO_LARGE"))
        state.prepareAutomaticAccount("same-account", binding)
        assertEquals(1, db.settingsDao().syncRejectedCount())
        assertEquals(SyncStatus.LOCAL_ONLY, db.chatDao().getMessageByUuid(large.uuid)!!.syncStatus)
    }

    @Test fun `消息接近服务器上限时本地先删可选大字段而不是发送后失败`() = runBlocking {
        val db = device(); val s = seed(db)
        val large = message("near-limit", s, "正文".repeat(1800)).copy(
            reasoning = "思考".repeat(30000), syncStatus = SyncStatus.PENDING,
        )
        db.chatDao().writeMessages(listOf(large))
        val change = RoomSyncStore(db).pendingBatch().single { it.change.id == large.uuid }.change
        assertTrue(change.payload.toString().toByteArray().size <= 60 * 1024)
        assertFalse(change.payload.containsKey("reasoning"))
        assertEquals(0, db.settingsDao().syncRejectedCount())
    }

    @Test fun `旧三条MCP和九条工作区失败修复后全量重传也不再发送非法key`() = runBlocking {
        val db = device(); val settings = db.settingsDao()
        val legacyMcp = listOf("mcp-cloudflare", "mcp-github", "mcp-gmail").map { id ->
            db.mcpConfigDao().insertConfig(McpServerConfigEntity(id, id, "https://mcp.example/mcp", "HTTP"))
            UserSettingEntity("mcp_servers", id, """{"name":"$id","endpoint":"https://mcp.example/mcp","transport":"HTTP","enabled":true}""", updatedAt = 100, syncStatus = SyncStatus.LOCAL_ONLY)
        }
        val legacyWorkspaces = (1..9).map { index ->
            UserSettingEntity("computer_workspaces", "ws_$index", """{"computerId":"00000000-0000-4000-8000-000000000001","remotePath":"/private/device/path","containerName":"device-container","runMode":"DIRECT"}""", updatedAt = 100, syncStatus = SyncStatus.LOCAL_ONLY)
        }
        val legacy = legacyMcp + legacyWorkspaces
        settings.upsertUserSettings(legacy)
        legacy.forEach { settings.insertSetting(SystemSettingEntity("sync_rejected:user_settings:${it.uuid}", "INVALID_USER_SETTING")) }
        val api = FakeSyncApi()
        // 先证明假服务器真的会拒绝原始 12 条记录，而非无条件接受测试数据。
        assertTrue(api.push(legacy.map(SyncPayloadMapper::userSetting)).results.all { it.error?.code == "INVALID_USER_SETTING" })
        assertEquals(SyncRunResult.Completed, run(db, api))
        assertEquals(0, settings.syncRejectedCount())
        val fixed = settings.getAllUserSettings()
        assertEquals(12, fixed.size)
        assertEquals(legacy.map { it.uuid }.toSet(), fixed.map { it.uuid }.toSet())
        assertTrue(fixed.all { isCanonicalUuid(it.key) && it.syncStatus == SyncStatus.SYNCED })
        assertTrue(fixed.none { it.value.contains("/private/device/path") || it.value.contains("device-container") })
        assertEquals(3, db.mcpConfigDao().getAllSnapshot().size)
        SyncStateStore(db).markAllLocalDataPending()
        run(db, api)
        assertEquals(12, api.rows.size)
        assertEquals(0, settings.syncRejectedCount())
        assertTrue(RoomSyncStore(db).pendingBatch().isEmpty())
        val pushes = api.pushes
        run(db, api)
        assertEquals(pushes, api.pushes)
    }

    @Test fun `工作区真实投影只改同步身份保留本机路径且引用会话UUID`() = runBlocking {
        val db = device(); val s = seed(db)
        val computer = com.android.everytalk.data.computer.Computer(
            id = UUID.randomUUID().toString(), displayName = "电脑", host = "example.org", port = 22, username = "user",
            authKind = com.android.everytalk.data.computer.ComputerAuthKind.PASSWORD,
            runMode = com.android.everytalk.data.computer.ComputerRunMode.DIRECT,
        ).toEntity(syncJson)
        db.computerDao().upsertComputer(computer)
        val workspace = ComputerWorkspaceEntity("ws_local", computer.id, s.id, "DIRECT", "/private/work", "local-container", null, "READY", 1, 1)
        db.computerDao().upsertWorkspace(workspace)
        val change = RoomSyncStore(db).pendingBatch().single { it.change.payload["kind"]?.jsonPrimitive?.content == "computer_workspaces" }.change
        assertTrue(isCanonicalUuid(change.payload.getValue("key").jsonPrimitive.content))
        val value = change.payload.getValue("value").jsonObject
        assertEquals(s.uuid, value.getValue("sessionId").jsonPrimitive.content)
        assertFalse(value.containsKey("remotePath")); assertFalse(value.containsKey("containerName"))
        assertEquals(workspace, db.computerDao().getWorkspaceById(workspace.id))
    }

    @Test fun `两设备MCP及模型配置拉取即生效且属性排序和等价数字不会回传`() = runBlocking {
        val a = device(); val b = device(); val api = FakeSyncApi()
        a.mcpConfigDao().insertConfig(McpServerConfigEntity("mcp-github", "GitHub", "https://mcp.example/mcp", "HTTP"))
        val modelId = UUID.randomUUID().toString()
        val config = com.android.everytalk.data.DataClass.ApiConfig(
            id = modelId, name = "模型", address = "https://model.example/v1", key = "本机密钥", model = "model", provider = "provider",
            channel = "Gemini", temperature = 0f,
            modelParameters = com.android.everytalk.data.DataClass.ModelParameters(
                resolvedCapability = com.android.everytalk.data.DataClass.ResolvedModelCapability(
                    modelId = "model", endpointIdentity = "https://model.example/v1",
                    contextWindowTokens = 128000, maxInputTokens = 120000, maxOutputTokens = 8192,
                    contextWindowSource = com.android.everytalk.data.DataClass.ModelCapabilitySource.LIVE_ENDPOINT,
                    maxOutputSource = com.android.everytalk.data.DataClass.ModelCapabilitySource.LIVE_ENDPOINT,
                    inputModalities = setOf("text", "image", "audio"), outputModalities = setOf("text", "image"),
                    supportsReasoning = false,
                ),
                apiProtocolOverride = com.android.everytalk.data.DataClass.ModelParameterProtocol.GEMINI,
                inputModalities = setOf("text", "image", "audio"),
                outputModalities = setOf("text", "image"),
                supportsReasoning = false,
                imageApiFormat = "gemini",
                imageAspectRatio = "16:9",
                imageQuality = "high",
                imageBatchSize = 2,
            ),
        ).toEntity()
        a.apiConfigDao().insertConfigs(listOf(config))
        run(a, api); run(b, api)
        assertEquals("https://mcp.example/mcp", b.mcpConfigDao().getConfigById("mcp-github")!!.url)
        assertEquals(1, b.mcpConfigDao().getAllSnapshot().size)
        val received = b.apiConfigDao().getConfigs(false).single()
        assertEquals(modelId, received.id); assertEquals("", received.key)
        assertEquals(config.modelParameters.apiProtocolOverride, received.modelParameters.apiProtocolOverride)
        assertEquals(config.modelParameters.inputModalities, received.modelParameters.inputModalities)
        assertEquals(config.modelParameters.outputModalities, received.modelParameters.outputModalities)
        assertEquals(config.modelParameters.supportsReasoning, received.modelParameters.supportsReasoning)
        assertEquals(config.modelParameters.imageApiFormat, received.modelParameters.imageApiFormat)
        assertEquals(config.modelParameters.imageAspectRatio, received.modelParameters.imageAspectRatio)
        assertEquals(config.modelParameters.imageQuality, received.modelParameters.imageQuality)
        assertEquals(config.modelParameters.imageBatchSize, received.modelParameters.imageBatchSize)
        assertEquals(config.modelParameters.resolvedCapability, received.modelParameters.resolvedCapability)
        val pushes = api.pushes
        repeat(3) { run(a, api); run(b, api) }
        assertEquals(pushes, api.pushes)
        assertTrue(RoomSyncStore(a).pendingBatch().isEmpty()); assertTrue(RoomSyncStore(b).pendingBatch().isEmpty())
        assertEquals("本机密钥", a.apiConfigDao().getConfigs(false).single().key)
    }

    @Test fun `canonical采用但上传期间新设置仍待同步`() = runBlocking {
        val db = device(); val s = seed(db)
        val setting = UserSettingEntity("group_members", "V29yaw.${s.uuid}", """{"groupName":"Work","conversationId":"${s.uuid}"}""", updatedAt = 100)
        db.settingsDao().upsertUserSettings(listOf(setting))
        val store = RoomSyncStore(db); val batch = store.pendingBatch(); val canonical = UUID.randomUUID().toString()
        val api = FakeSyncApi()
        val results = api.push(batch.map { it.change }).results.map { if (it.entity == "user_settings") it.copy(canonicalId = canonical) else it }
        db.settingsDao().upsertUserSettings(listOf(setting.copy(deleted = true, updatedAt = 101)))
        store.applyPush(PushResponse(results), batch)
        val local = db.settingsDao().getUserSetting(setting.kind, setting.key)!!
        assertEquals(canonical, local.uuid); assertTrue(local.deleted)
        assertEquals(SyncStatus.PENDING, local.syncStatus)
    }

    @Test fun `拉取被限流后排队同步与实时补查共用截止时间且过期可续传`() = runBlocking {
        val db = device()
        val state = SyncStateStore(db)
        state.saveCursor(0, 0)
        state.recordSecretsEpoch(0)
        var requests = 0
        val api = object : SyncApi by FakeSyncApi() {
            override suspend fun pull(since: Long, limit: Int): PullResponse {
                requests++
                if (requests == 1) throw SyncHttpException(429, 60, message = "模拟限流")
                return PullResponse(emptyList(), since, false, 0)
            }
        }
        suspend fun attempt() = runCatching { SyncEngine(api, RoomSyncStore(db), state).runOnce() }
        assertEquals(429, (attempt().exceptionOrNull() as SyncHttpException).statusCode)
        val deadline = state.retryAt()
        assertTrue(deadline > System.currentTimeMillis())
        assertFalse(LiveSync.caughtUp(state, api))
        assertEquals(429, (attempt().exceptionOrNull() as SyncHttpException).statusCode)
        assertEquals(1, requests)
        assertEquals(deadline, state.retryAt())
        db.settingsDao().insertSetting(SystemSettingEntity(SyncStateStore.KEY_RETRY_AT, "1"))
        assertEquals(SyncRunResult.Completed, attempt().getOrThrow())
        assertEquals(2, requests)
        assertEquals(0L, state.retryAt())
    }

    @Test fun `失败整页不推进游标RetryAfter跨实例持久化`() = runBlocking {
        val db = device(); val store = RoomSyncStore(db); val s = session()
        val bad = PushChange("unknown", UUID.randomUUID().toString(), false)
        assertTrue(runCatching { store.applyPullPage(page(SyncPayloadMapper.session(s), bad)) }.isFailure)
        assertNull(db.chatDao().getSessionByUuid(s.uuid))
        assertEquals(0L, SyncStateStore(db).readCursor().cursor)
        SyncStateStore(db).deferRetry(120)
        assertTrue(SyncStateStore(db).retryAt() >= System.currentTimeMillis() + 119000)
    }

    @Test fun `两设备同逻辑设置采用canonical记忆最后修改赢且不回传`() = runBlocking {
        val a = device(); val b = device(); val s = seed(a); val api = FakeSyncApi()
        val memory = MemoryEntity("memory", "OTHER", "旧记忆", "MANUAL", s.id, "local-0", 10, 100)
        a.memoryDao().insert(memory)
        val setting = UserSettingEntity("pinned_items", s.uuid, "{}", updatedAt = 100)
        a.settingsDao().upsertUserSettings(listOf(setting)); run(a, api)
        b.settingsDao().upsertUserSettings(listOf(setting.copy(uuid = UUID.randomUUID().toString(), updatedAt = 101)))
        run(b, api); run(a, api)
        val receivedGroup = b.settingsDao().getUserSetting(setting.kind, setting.key)
        requireNotNull(receivedGroup) { "rows=" + b.settingsDao().getAllUserSettings() }
        val serverCanonical = api.rows.values.first { it.entity == "user_settings" && it.payload["kind"]?.jsonPrimitive?.content == "pinned_items" }.id
        assertEquals(serverCanonical, receivedGroup.uuid)
        val localGroup = a.settingsDao().getUserSetting(setting.kind, setting.key)
        requireNotNull(localGroup) { "a-rows=" + a.settingsDao().getAllUserSettings() }
        assertEquals(setting.value, localGroup.value)
        val remoteMemory = b.memoryDao().getByUuid(memory.uuid)!!
        b.memoryDao().update(remoteMemory.copy(content = "新记忆", updatedAt = 102, syncUpdatedAt = 102, syncStatus = SyncStatus.PENDING))
        run(b, api); run(a, api)
        assertEquals("新记忆", a.memoryDao().getByUuid(memory.uuid)!!.content)
        assertTrue(RoomSyncStore(a).pendingBatch().isEmpty()); assertTrue(RoomSyncStore(b).pendingBatch().isEmpty())
    }

    @Test fun `记忆先于来源到达不丢UUID未来修改时间裁剪到服务器时间`() = runBlocking {
        val db = device(); val s = session(); val msg = message("m", s)
        val memory = MemoryEntity("memory", "OTHER", "长期记忆", "MANUAL", null, null, 10, Long.MAX_VALUE)
        val change = SyncPayloadMapper.memory(memory.copy(syncUpdatedAt = 9007199254740991L), s.uuid, msg.uuid)
        RoomSyncStore(db).applyPullPage(page(change))
        val received = db.memoryDao().getByUuid(memory.uuid)!!
        assertEquals(java.time.Instant.parse("2026-10-14T18:30:01Z").toEpochMilli(), received.clientModifiedAt)
        db.memoryDao().update(received.copy(content = "修改", syncStatus = SyncStatus.PENDING))
        val payload = RoomSyncStore(db).pendingBatch().single().change.payload
        assertEquals(s.uuid, payload["sourceConversationId"]!!.jsonPrimitive.content)
        assertEquals(msg.uuid, payload["sourceMessageId"]!!.jsonPrimitive.content)
    }

    @Test fun `实时拉取不被本机写入降级或推迟且退出取消防抖`() = kotlinx.coroutines.test.runTest {
        val debounce = com.android.everytalk.service.SyncDebounce(this)
        val checks = mutableListOf<Boolean>()
        fun request(local: Boolean) = debounce.request(local) { checks += it }
        request(false)
        kotlinx.coroutines.delay(900)
        request(true)
        kotlinx.coroutines.delay(101)
        assertEquals(listOf(false), checks)
        request(true); request(false)
        kotlinx.coroutines.delay(1_001)
        assertEquals(listOf(false, false), checks)
        request(true); request(true)
        kotlinx.coroutines.delay(1_001)
        assertEquals(listOf(false, false, true), checks)
        request(false); debounce.cancel()
        kotlinx.coroutines.delay(1_001)
        assertEquals(3, checks.size)
        request(false); debounce.onPullStarting()
        kotlinx.coroutines.delay(1_001)
        assertEquals(3, checks.size)
        request(false)
        kotlinx.coroutines.delay(1_001)
        assertEquals(listOf(false, false, true, false), checks)
        val scheduler = com.android.everytalk.service.SyncScheduler
        val running = listOf(WorkInfo.State.RUNNING)
        assertEquals(ExistingWorkPolicy.APPEND_OR_REPLACE, scheduler.immediatePolicy(running, false))
        assertEquals(ExistingWorkPolicy.KEEP, scheduler.immediatePolicy(running + WorkInfo.State.BLOCKED, false))
        assertEquals(ExistingWorkPolicy.KEEP, scheduler.immediatePolicy(running, true))
        assertEquals(ExistingWorkPolicy.REPLACE, scheduler.immediatePolicy(listOf(WorkInfo.State.ENQUEUED), false))
    }

    @Test fun `WorkRequest联网约束退避且LocalOnly不创建任何同步工作`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val request = com.android.everytalk.service.SyncScheduler.immediateWork(120000)
        assertEquals(androidx.work.NetworkType.CONNECTED, request.workSpec.constraints.requiredNetworkType)
        assertEquals(androidx.work.BackoffPolicy.EXPONENTIAL, request.workSpec.backoffPolicy)
        assertEquals(120000L, request.workSpec.initialDelay)
        val periodic = com.android.everytalk.service.SyncScheduler.periodicWork().workSpec
        assertEquals(900_000L, periodic.intervalDuration)
        assertEquals(periodic.intervalDuration, periodic.initialDelay)
        assertEquals(androidx.work.NetworkType.CONNECTED, periodic.constraints.requiredNetworkType)
        runCatching { androidx.work.WorkManager.initialize(context, androidx.work.Configuration.Builder().build()) }
        com.android.everytalk.service.SyncScheduler.scheduleIfEnabled(context)
        val manager = androidx.work.WorkManager.getInstance(context)
        assertTrue(manager.getWorkInfosForUniqueWork("everytalk-cloud-sync").get().isEmpty())
        assertTrue(manager.getWorkInfosForUniqueWork("everytalk-cloud-sync-periodic").get().isEmpty())
    }

    @Test fun `文件限流不阻塞普通配置和文字且资源变更下一轮继续同步`() = runBlocking {
        val a = device(); val b = device(); val session = seed(a); val api = FakeSyncApi()
        val setting = UserSettingEntity("memory_switches", "default", """{"memoryEnabled":true,"autoCaptureEnabled":false}""", updatedAt = 100)
        a.settingsDao().upsertUserSettings(listOf(setting))
        try {
            SyncEngine(api, RoomSyncStore(a), SyncStateStore(a), beforeComplete = {
                assertNotNull(api.rows["sessions" to session.uuid])
                assertTrue(api.rows.values.any { it.entity == "messages" })
                assertTrue(api.rows.values.any { it.entity == "user_settings" && it.payload["kind"]?.jsonPrimitive?.content == "memory_switches" })
                throw SyncHttpException(429, 60, "RATE_LIMITED", "模拟文件预约限流")
            }).runOnce()
            fail("应保留文件限流供 Worker 调度续传")
        } catch (error: SyncHttpException) { assertEquals(429, error.statusCode) }
        run(b, api)
        assertNotNull(b.chatDao().getSessionByUuid(session.uuid))
        assertEquals(1, b.chatDao().getMessagesForSession(b.chatDao().getSessionByUuid(session.uuid)!!.id).size)
        assertTrue(RoomSyncStore(a).pendingBatch().isEmpty())
        val room = RoomSyncStore(a)
        val store = object : SyncStore by room {
            override suspend fun pendingBatch(maxItems: Int): List<PendingChangeSnapshot> {
                assertEquals("资源就绪后不应再额外探测一条", 500, maxItems)
                return room.pendingBatch(maxItems)
            }
        }
        val result = SyncEngine(api, store, SyncStateStore(a), beforeComplete = {
            a.settingsDao().insertSetting(SystemSettingEntity("memory_enabled", "false"))
        }).runOnce()
        assertEquals(SyncRunResult.Completed, result)
        // 不在 A 上补跑第二轮，B 必须立刻能读到资源阶段产生的改动。
        assertTrue(room.pendingBatch().isEmpty())
        run(b, api)
        assertEquals("false", b.settingsDao().getValue("memory_enabled"))
        assertEquals(SyncRunResult.Completed, run(a, api))
    }

    @Test fun `限流续传保留截止时间且创建新尝试不累计指数退避`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        runCatching { androidx.work.WorkManager.initialize(context, androidx.work.Configuration.Builder().build()) }
        val manager = androidx.work.WorkManager.getInstance(context)
        val state = SyncStateStore(device())
        state.deferRetry(120)
        val deadline = state.retryAt()
        com.android.everytalk.service.SyncScheduler.continueResources(context, deadline - System.currentTimeMillis()).result.get()
        val first = manager.getWorkInfosForUniqueWork("everytalk-cloud-sync").get().single()
        assertEquals(0, first.runAttemptCount)
        assertTrue(first.nextScheduleTimeMillis >= deadline - 1000)
        assertEquals(androidx.work.NetworkType.CONNECTED, first.constraints.requiredNetworkType)
        com.android.everytalk.service.SyncScheduler.continueResources(context, 120000).result.get()
        val jobs = manager.getWorkInfosForUniqueWork("everytalk-cloud-sync").get()
        assertEquals(2, jobs.size)
        assertTrue(jobs.all { it.runAttemptCount == 0 })
        assertEquals(deadline, state.retryAt())
        manager.cancelUniqueWork("everytalk-cloud-sync").result.get()
        Unit
    }

    @Test fun `保存分组置顶不能删除其他配置且两设备取消再加入不复活旧快照`() = runBlocking {
        val a = device(); val b = device(); val s = seed(a); val api = FakeSyncApi()
        val context = ApplicationProvider.getApplicationContext<Context>()
        val source = com.android.everytalk.data.database.RoomDataSource(context, a)
        val config = UserSettingEntity("selected_models", "text", """{"configId":"model"}""", updatedAt = 100)
        a.settingsDao().upsertUserSettings(listOf(config))
        source.saveConversationGroups(mapOf("Work" to listOf(s.id)))
        source.savePinnedTextIds(setOf(s.id))
        assertFalse(a.settingsDao().getUserSetting(config.kind, config.key)!!.deleted)
        run(a, api); run(b, api)
        val bs = b.chatDao().getSessionByUuid(s.uuid)!!
        assertEquals(listOf(bs.id), b.settingsDao().getConversationGroups().single().conversationIds)
        assertEquals(listOf(bs.id), b.settingsDao().getPinnedIds(false))
        source.saveConversationGroups(mapOf("Work" to emptyList())); source.savePinnedTextIds(emptySet())
        run(a, api); run(b, api)
        assertTrue(b.settingsDao().getConversationGroups().flatMap { it.conversationIds }.isEmpty())
        assertTrue(b.settingsDao().getPinnedIds(false).isEmpty())
        source.saveConversationGroups(mapOf("Work" to listOf(s.id))); source.savePinnedTextIds(setOf(s.id))
        run(a, api); run(b, api)
        assertEquals(listOf(bs.id), b.settingsDao().getConversationGroups().single().conversationIds)
        assertEquals(listOf(bs.id), b.settingsDao().getPinnedIds(false))
        val pushes = api.pushes; run(b, api); run(a, api)
        assertEquals(pushes, api.pushes)
    }

    @Test fun `首次pull不能抹掉尚未投影的本地分组置顶且混合分组合并成员`() = runBlocking {
        val a = device(); val b = device(); val sa = seed(a, "a"); val sb = seed(b, "b"); val api = FakeSyncApi()
        a.settingsDao().insertConversationGroups(listOf(ConversationGroupEntity("Work", listOf(sa.id))))
        a.settingsDao().insertPinnedItems(listOf(PinnedItemEntity(sa.id, false)))
        b.settingsDao().insertConversationGroups(listOf(ConversationGroupEntity("Work", listOf(sb.id))))
        b.settingsDao().insertPinnedItems(listOf(PinnedItemEntity(sb.id, false)))
        run(a, api); run(b, api); run(a, api)
        assertEquals(2, a.settingsDao().getConversationGroups().single().conversationIds.size)
        assertEquals(2, b.settingsDao().getConversationGroups().single().conversationIds.size)
        assertEquals(2, a.settingsDao().getPinnedIds(false).size)
        assertEquals(2, b.settingsDao().getPinnedIds(false).size)
    }

    @Test fun `同步不能删掉分组里尚未落库的新建会话`() = runBlocking {
        val a = device(); val s = seed(a); val api = FakeSyncApi()
        a.settingsDao().insertConversationGroups(listOf(ConversationGroupEntity("Work", listOf(s.id, "chat_draft"))))
        run(a, api)
        assertTrue("chat_draft" in a.settingsDao().getConversationGroups().single().conversationIds)
    }

    @Test fun `已有消息补充思考和统计不覆盖正文且文字片段不带工具命令`() = runBlocking {
        val a = device(); val b = device(); val s = seed(a); val api = FakeSyncApi()
        val old = a.chatDao().getMessageByUuid(message("local-0", s).uuid)!!
        a.chatDao().writeMessages(listOf(old.copy(reasoning = null)))
        run(a, api); run(b, api)
        val trace = listOf(
            com.android.everytalk.data.DataClass.ExecutionTraceEvent.Content("先查一下"),
            com.android.everytalk.data.DataClass.ExecutionTraceEvent.Reasoning("中途思考"),
            com.android.everytalk.data.DataClass.ExecutionTraceEvent.Tool(com.android.everytalk.data.DataClass.ExecutionStep("tool", com.android.everytalk.data.DataClass.ExecutionStepType.Tool, "不可上传的工具命令")),
            com.android.everytalk.data.DataClass.ExecutionTraceEvent.Content("最后结论"),
        )
        val updated = old.copy(reasoning = "补充思考", executionTrace = trace, executionFinishedAt = 900,
            enabledToolIds = listOf("mcp"), tokenUsage = com.android.everytalk.data.network.TokenUsage(
                inputTokens = 10, outputTokens = 20, isFinal = true, source = com.android.everytalk.data.network.TokenUsageSource.OPENAI_CHAT),
            syncStatus = SyncStatus.PENDING)
        a.chatDao().writeMessages(listOf(updated))
        val body = RoomSyncStore(a).pendingBatch().single().change.payload.toString()
        assertTrue(body.contains("先查一下")); assertFalse(body.contains("不可上传的工具命令"))
        run(a, api); run(b, api)
        val restored = b.chatDao().getMessageByUuid(old.uuid)!!
        assertEquals(old.text, restored.text); assertEquals("补充思考", restored.reasoning)
        assertEquals(updated.tokenUsage, restored.tokenUsage); assertEquals(listOf("mcp"), restored.enabledToolIds)
        // 工具只同步占位（没有工具名时显示通用名），命令原文不随标题上传。
        assertEquals(4, restored.executionTrace.size)
        assertFalse(restored.executionTrace.toString().contains("不可上传的工具命令"))
        assertTrue(RoomSyncStore(b).pendingBatch().isEmpty())
    }

    @Test fun `附件修复不被旧响应确认且ignored必须回拉权威版本`() = runBlocking {
        val db = device(); val s = seed(db); val store = RoomSyncStore(db); val api = FakeSyncApi()
        val parent = db.chatDao().getMessageByUuid(message("local-0", s).uuid)!!
        val row = SyncAttachmentEntity(UUID.randomUUID().toString(), s.uuid, parent.uuid,
            "image.png", "image/png", 3, "a".repeat(64), UUID.randomUUID().toString(), "image", 0, updatedAt = 100)
        db.syncAttachmentDao().upsert(row)
        val batch = store.pendingBatch(); val response = api.push(batch.map { it.change })
        val next = row.copy(fileId = UUID.randomUUID().toString(), updatedAt = 200)
        db.syncAttachmentDao().upsert(next)
        val marker = "sync_rejected:attachments:${row.id}"
        db.settingsDao().insertSetting(SystemSettingEntity(marker, "FILE_NOT_READY"))
        store.applyPush(response, batch)
        store.applyPullPage(api.pull(0))
        assertEquals(next, db.syncAttachmentDao().get(row.id))
        assertEquals("FILE_NOT_READY", db.settingsDao().getValue(marker))
        val snapshot = store.pendingBatch().single { it.entity == SyncEntity.ATTACHMENTS }
        store.applyPush(PushResponse(listOf(PushResult(0, "attachments", row.id, "ignored", serverSeq = api.seq))), listOf(snapshot))
        assertNotEquals(SyncStatus.SYNCED, db.syncAttachmentDao().get(row.id)!!.syncStatus)
        assertEquals("FILE_NOT_READY", db.settingsDao().getValue(marker))
        // ignored 后暂停旧版本，确保低于本机时间的权威记录也能完成对账，而非重复推送二十次。
        store.applyPullPage(api.pull(0))
        assertEquals(row.fileId, db.syncAttachmentDao().get(row.id)!!.fileId)
        assertEquals(SyncStatus.SYNCED, db.syncAttachmentDao().get(row.id)!!.syncStatus)
        assertTrue(store.pendingBatch().isEmpty())
        store.applyPullPage(page(SyncPayloadMapper.attachment(row.copy(deleted = true)), since = api.seq))
        store.applyPullPage(page(SyncPayloadMapper.attachment(row), since = api.seq + 1))
        assertTrue(db.syncAttachmentDao().get(row.id)!!.deleted)
        assertNull(db.settingsDao().getValue(marker))
    }

    @Test fun `服务器绑定跨页晚到时保留原选择且用户明确取消不会复活`() = runBlocking {
        val db = device(); val s = session(); val store = RoomSyncStore(db)
        val computer = com.android.everytalk.data.computer.Computer(
            id = UUID.randomUUID().toString(), displayName = "远端", host = "example.org", port = 22, username = "user",
            authKind = com.android.everytalk.data.computer.ComputerAuthKind.PASSWORD,
            runMode = com.android.everytalk.data.computer.ComputerRunMode.DIRECT,
        ).toEntity(syncJson)
        val setting = UserSettingEntity("conversation_settings", s.uuid,
            """{"agentEnabled":true,"computerId":"${computer.id}"}""", updatedAt = 100)
        val computerValue = """{"displayName":"远端","provider":"SSH","host":"example.org","port":22,"username":"user","authKind":"PASSWORD","runMode":"DIRECT","sandboxImage":"","allowPrivateNetwork":false,"permissionMode":"FULL","createdAt":100}"""
        val previous = computer.copy(id = UUID.randomUUID().toString(), createdAt = 100, updatedAt = 100)
        db.computerDao().upsertComputer(previous)
        db.settingsDao().upsertUserSettings(listOf(UserSettingEntity("computers", previous.id, computerValue, updatedAt = 100, syncStatus = SyncStatus.SYNCED)))
        db.computerDao().selectComputer("cloud:${s.uuid}", previous.id)
        store.applyPullPage(page(SyncPayloadMapper.session(s), SyncPayloadMapper.userSetting(setting)))
        val local = db.chatDao().getSessionByUuid(s.uuid)!!
        assertNull(db.computerDao().getSelectedComputerId(local.id))
        // 无关的前台保存同样不能把等待中的远端 ID 投影成 null。
        SyncSettingsProjector(db).refresh()
        assertEquals(computer.id, syncJson.parseToJsonElement(db.settingsDao().getUserSetting("conversation_settings", s.uuid)!!.value).jsonObject["computerId"]!!.jsonPrimitive.content)
        assertTrue(store.pendingBatch().isEmpty())
        val computerSetting = UserSettingEntity("computers", computer.id,
            """{"displayName":"远端","provider":"SSH","host":"example.org","port":22,"username":"user","authKind":"PASSWORD","runMode":"DIRECT","sandboxImage":"","allowPrivateNetwork":false,"permissionMode":"FULL","createdAt":100}""", updatedAt = 100)
        store.applyPullPage(page(SyncPayloadMapper.userSetting(computerSetting), since = 2))
        assertEquals(computer.id, db.computerDao().getSelectedComputerId(local.id))
        val restoredPending = store.pendingBatch()
        assertTrue(restoredPending.toString(), restoredPending.isEmpty())
        db.withTransaction {
            SyncSettingsProjector(db).captureComputerSelection(local.id, null)
            db.computerDao().clearSelection(local.id)
        }
        store.restoreUnlockedSettings()
        assertNull(db.computerDao().getSelectedComputerId(local.id))
        val change = store.pendingBatch().single { it.change.payload["kind"]?.jsonPrimitive?.content == "conversation_settings" }.change
        assertEquals(JsonNull, change.payload.getValue("value").jsonObject["computerId"])
    }

    @Test fun `重复解锁整批置顶分组和服务器选择不回写也不刷新界面`() = runBlocking {
        val reads = java.util.concurrent.atomic.AtomicInteger()
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java)
            .setQueryCallback({ sql, _ ->
                if (sql.startsWith("SELECT", ignoreCase = true)) reads.incrementAndGet()
            }, java.util.concurrent.Executor { it.run() }).build().also(databases::add)
        val store = RoomSyncStore(db); val dao = db.settingsDao()
        val sessions = List(260) { session("replay-$it") }
        val computer = UUID.randomUUID().toString()
        val group = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("项目".toByteArray())
        fun setting(kind: String, key: String, value: String) = UserSettingEntity(kind, key, value, updatedAt = 100, syncStatus = SyncStatus.SYNCED)
        db.withTransaction {
            sessions.forEach { db.chatDao().writeSession(it) }
            dao.upsertUserSettings(sessions.flatMap { s -> listOf(
                setting("conversation_settings", s.uuid, """{"computerId":"$computer"}"""),
                setting("pinned_items", s.uuid, "{}"),
                setting("memory_documents", s.uuid, """{"content":"会话摘要","generatedAt":100}"""),
                setting("computer_workspaces", UUID.randomUUID().toString(),
                    """{"computerId":"$computer","sessionId":"${s.uuid}","createdAt":100}"""),
                setting("group_members", "$group.${s.uuid}", """{"conversationId":"${s.uuid}"}"""),
            ) } + listOf(
                setting("computers", computer, """{"displayName":"远端","host":"example.org","username":"user"}"""),
                setting("selected_models", "text", """{"configId":"current"}"""),
                setting("memory_switches", "default", """{"memoryEnabled":true}"""),
                setting("mcp_servers", UUID.randomUUID().toString(), """{"localId":"mcp-test","endpoint":"https://example.org/mcp"}"""),
                setting("web_search_configs", "a", "{}"), setting("web_search_configs", "b", "{}"),
            ))
        }
        val before = SyncLocalChanges.revision.value
        store.restoreUnlockedSettings()
        assertEquals(before + 1, SyncLocalChanges.revision.value)
        assertEquals(260, db.computerDao().getAllSelectionsSnapshot().size)
        assertEquals(260, dao.getPinnedIds(false).size)
        assertEquals(260, dao.getConversationGroups().single().conversationIds.size)
        assertEquals(260, db.computerDao().getAllWorkspacesSnapshot().size)
        assertEquals(260, db.memoryDao().getDocuments(MemoryDocumentEntity.KIND_CONVERSATION).size)
        val times = List(5) {
            reads.set(0)
            kotlin.system.measureTimeMillis { store.restoreUnlockedSettings() }
        }
        val replayReads = reads.get()
        println("replay260Ms=${times.sorted()[2]} reads=$replayReads notifications=${SyncLocalChanges.revision.value - before - 1}")
        assertEquals(before + 1, SyncLocalChanges.revision.value)
        val projector = SyncSettingsProjector(db, background = true)
        val projection = List(4) {
            reads.set(0)
            kotlin.system.measureTimeMillis { projector.refresh() }
        }
        println("settings260Ms=${projection.sorted()[2]} reads=${reads.get()}")
        assertTrue("解锁逐行查询：$replayReads", replayReads in 1 until sessions.size)
        assertTrue("投影逐行查询：${reads.get()}", reads.get() in 1 until sessions.size)
        dao.upsertUserSettings(listOf(setting("selected_models", "text", """{"configId":"next"}""")))
        store.restoreUnlockedSettings()
        assertEquals("next", dao.getValue("selected_api_config_id"))
        assertEquals(before + 2, SyncLocalChanges.revision.value)
    }

    @Test fun `满额模型和语音配置重复解锁只更新变化的行`() = runBlocking {
        val db = device(); val store = RoomSyncStore(db)
        val models = List(200) { i -> UserSettingEntity("api_configs", "model-$i",
            """{"model":"m$i","imageConfig":${i >= 160}}""", syncStatus = SyncStatus.SYNCED) }
        val voices = List(50) { i -> UserSettingEntity("voice_configs", UUID.randomUUID().toString(),
            """{"name":"voice-$i"}""", syncStatus = SyncStatus.SYNCED) }
        db.settingsDao().upsertUserSettings(models + voices)
        store.restoreUnlockedSettings()
        val config = db.apiConfigDao().getTextConfig("model-0")!!
        db.apiConfigDao().insertConfigs(listOf(config.copy(key = "local-only", isValid = true)))
        val sql = db.openHelper.writableDatabase
        sql.execSQL("CREATE TEMP TABLE config_writes (name TEXT)")
        for (table in listOf("api_configs", "voice_backend_configs")) {
            sql.execSQL("CREATE TEMP TRIGGER count_$table AFTER INSERT ON $table BEGIN INSERT INTO config_writes VALUES ('$table'); END")
        }
        repeat(3) {
            val elapsed = kotlin.system.measureTimeMillis { store.restoreUnlockedSettings() }
            println("restore 200 models + 50 voices: $elapsed ms")
        }
        db.settingsDao().upsertUserSettings(listOf(models.first().copy(value = """{"model":"updated"}""")))
        store.restoreUnlockedSettings()
        assertEquals(config.copy(model = "updated", key = "local-only", isValid = true), db.apiConfigDao().getTextConfig("model-0"))
        assertEquals(40, db.apiConfigDao().getConfigs(true).size)
        assertEquals(50, db.voiceConfigDao().getAll().size)
        sql.query("SELECT COUNT(*) FROM config_writes").use { cursor ->
            assertTrue(cursor.moveToFirst()); assertEquals(1, cursor.getInt(0))
        }
    }

    @Test fun `解锁重放先恢复服务器再恢复会话选择和工作区`() = runBlocking {
        val db = device(); val s = session(); db.chatDao().writeSession(s.copy(syncStatus = SyncStatus.SYNCED))
        val computerId = UUID.randomUUID().toString()
        val workspaceId = UUID.randomUUID().toString()
        db.settingsDao().upsertUserSettings(listOf(
            UserSettingEntity("conversation_settings", s.uuid, """{"agentEnabled":true,"computerId":"$computerId"}""", updatedAt = 100, syncStatus = SyncStatus.SYNCED),
            UserSettingEntity("computer_workspaces", workspaceId, """{"localId":"$workspaceId","computerId":"$computerId","sessionId":"${s.uuid}","runMode":"DIRECT","createdAt":100}""", updatedAt = 100, syncStatus = SyncStatus.SYNCED),
            UserSettingEntity("computers", computerId, """{"displayName":"远端","provider":"SSH","host":"example.org","port":22,"username":"user","authKind":"PASSWORD","runMode":"DIRECT","sandboxImage":"","allowPrivateNetwork":false,"permissionMode":"FULL","createdAt":100}""", updatedAt = 100, syncStatus = SyncStatus.SYNCED),
        ))
        val store = RoomSyncStore(db)
        store.restoreUnlockedSettings()
        assertEquals(computerId, db.computerDao().getSelectedComputerId(s.id))
        assertNotNull(db.computerDao().getWorkspace(computerId, s.id))
        val unlockedPending = store.pendingBatch()
        assertTrue(unlockedPending.toString(), unlockedPending.isEmpty())
        // 两步删除之间业务行还存在，但不能再把会话绑定到已删除的服务器。
        SyncSettingsProjector(db).markDeleted("computers", computerId)
        val computer = db.computerDao().getComputer(computerId)!!
        db.computerDao().upsertComputer(computer.copy(status = "DELETED"))
        store.restoreUnlockedSettings()
        assertNull(db.computerDao().getSelectedComputerId(s.id))
    }

    @Test fun `同页会话偏好每张表只写一次并保留本机字段且重放不重复写`() = runBlocking {
        val db = device(); val dao = db.settingsDao(); val store = RoomSyncStore(db)
        val models = "conversation_api_config_ids"
        val toggles = "conversation_function_toggle_states"
        dao.insertSetting(SystemSettingEntity(models, """{"other":"keep","s0":"old"}"""))
        dao.insertSetting(SystemSettingEntity(toggles, """{"s0":{"localOnly":true}}"""))
        val changes = (0 until 100).map { i ->
            val session = seed(db, "s$i", count = 0)
            PushChange("user_settings", UUID.randomUUID().toString(), false, buildJsonObject {
                put("kind", "conversation_settings"); put("key", session.uuid); put("clientModifiedAt", 1000)
                put("value", buildJsonObject {
                    put("modelId", if (i == 0) JsonNull else JsonPrimitive("m$i")); put("mcpEnabled", true)
                })
            })
        }
        db.withTransaction {
            // 用真实写入次数做断言，不受测试机器速度影响。
            val sql = db.openHelper.writableDatabase
            sql.execSQL("CREATE TEMP TABLE preference_writes (name TEXT)")
            sql.execSQL("""CREATE TEMP TRIGGER count_preference_writes AFTER INSERT ON system_settings
                WHEN NEW.`key` IN ('$models','$toggles') BEGIN INSERT INTO preference_writes VALUES(NEW.`key`); END""")
            repeat(2) { store.applyPullPage(page(*changes.toTypedArray())) }
            sql.query("SELECT COUNT(*), COUNT(DISTINCT name) FROM preference_writes").use {
                assertTrue(it.moveToFirst()); assertEquals(2, it.getInt(0)); assertEquals(2, it.getInt(1))
            }
        }
        val ids = syncJson.parseToJsonElement(dao.getValue(models)!!).jsonObject
        assertEquals(100, ids.size); assertFalse("s0" in ids); assertEquals(JsonPrimitive("keep"), ids["other"])
        val switches = syncJson.parseToJsonElement(dao.getValue(toggles)!!).jsonObject
        assertEquals(JsonPrimitive(true), switches.getValue("s0").jsonObject["localOnly"])
        for (i in 0 until 100) {
            if (i > 0) assertEquals(JsonPrimitive("m$i"), ids["s$i"])
            assertEquals(JsonPrimitive(true), switches.getValue("s$i").jsonObject["mcpEnabled"])
        }
    }

    @Test fun `配置和会话设置先于引用到达后自动生效且不回传`() = runBlocking {
        val db = device(); val s = session(); val store = RoomSyncStore(db)
        val modelId = UUID.randomUUID().toString()
        val setting = UserSettingEntity("conversation_settings", s.uuid,
            """{"modelId":"$modelId","systemPrompt":"系统提示词","promptEnabled":true,"mcpEnabled":true}""", updatedAt = 100)
        store.applyPullPage(page(SyncPayloadMapper.userSetting(setting)))
        store.applyPullPage(page(SyncPayloadMapper.session(s), since = 1))
        val local = db.chatDao().getSessionByUuid(s.uuid)!!
        val source = com.android.everytalk.data.database.RoomDataSource(ApplicationProvider.getApplicationContext(), db)
        assertEquals(modelId, source.loadConversationApiConfigIds()[local.id])
        assertEquals("系统提示词", source.loadConversationSettings()[s.uuid]!!.first)
        assertTrue(store.pendingBatch().isEmpty())
    }

    @Test fun `电脑工作区与自定义语音模型跨设备恢复且重复同步不回传`() = runBlocking {
        val a = device(); val b = device(); val s = seed(a); val api = FakeSyncApi()
        val computer = com.android.everytalk.data.computer.Computer(
            id = UUID.randomUUID().toString(), displayName = "工作电脑", host = "example.org", port = 2222, username = "user",
            authKind = com.android.everytalk.data.computer.ComputerAuthKind.PASSWORD,
            runMode = com.android.everytalk.data.computer.ComputerRunMode.DIRECT,
        ).toEntity(syncJson)
        a.computerDao().upsertComputer(computer)
        a.computerDao().upsertWorkspace(ComputerWorkspaceEntity("ws_test", computer.id, s.id, "DIRECT", "/local/path", "local-container", null, "READY", 1, 1))
        a.settingsDao().insertSetting(SystemSettingEntity("custom_models_stt_custom_platform", "first,second"))
        run(a, api); run(b, api)
        val received = b.computerDao().getAllSnapshot().single()
        assertEquals(computer.host, received.host); assertEquals(2222, received.port)
        assertEquals("MISSING", received.credentialState)
        val workspace = b.computerDao().getAllWorkspacesSnapshot().single()
        assertEquals(b.chatDao().getSessionByUuid(s.uuid)!!.id, workspace.conversationId)
        assertEquals("", workspace.hostPath); assertEquals("STOPPED", workspace.status)
        assertEquals("first,second", b.settingsDao().getValue("custom_models_stt_custom_platform"))
        val pushes = api.pushes
        repeat(2) { run(a, api); run(b, api) }
        assertEquals(pushes, api.pushes)
    }

    @Test fun `升级重放补传旧版漏传文字但不重传冲突内容或无限回传`() = runBlocking {
        val a = device(); val b = device(); val s = seed(a); val api = FakeSyncApi()
        val original = a.chatDao().getMessageByUuid(message("local-0", s).uuid)!!
        run(a, api); run(b, api)
        // 模拟旧设备存有完整文字，但旧上传协议遗漏了这一补充字段。
        a.chatDao().writeMessages(listOf(original.copy(
            syncStatus = SyncStatus.SYNCED, everSynced = true,
            executionTrace = listOf(com.android.everytalk.data.DataClass.ExecutionTraceEvent.Content("调用工具前的说明")),
        )))
        a.settingsDao().insertSetting(SystemSettingEntity("sync_projection_recovery_version", "2"))
        run(a, api); run(b, api)
        assertEquals("调用工具前的说明", (b.chatDao().getMessageByUuid(original.uuid)!!.executionTrace.single() as com.android.everytalk.data.DataClass.ExecutionTraceEvent.Content).text)
        val pushes = api.pushes
        repeat(2) { run(a, api); run(b, api) }
        assertEquals(pushes, api.pushes)
        assertEquals(0, a.settingsDao().syncRejectedCount())
    }

    @Test fun `真实模型自定义参数思考档位及清空跨设备保留且无回传`() = runBlocking {
        val a = device(); val b = device(); val api = FakeSyncApi()
        val source = com.android.everytalk.data.database.RoomDataSource(ApplicationProvider.getApplicationContext(), a)
        val config = com.android.everytalk.data.DataClass.ApiConfig(
            address = "https://example.org/v1", key = "sk-local-private-123456", model = "model", provider = "自定义", name = "测试配置",
            topP = 0.9f, maxTokens = 8192,
            toolsJson = """[{"type":"function","function":{"name":"weather","description":"天气"}}]""",
            modelParameters = com.android.everytalk.data.DataClass.ModelParameters(
                customReasoningEfforts = listOf("custom"),
                customParameters = listOf(com.android.everytalk.data.DataClass.CustomModelParameter("temperature", "0.5", com.android.everytalk.data.DataClass.CustomParameterType.NUMBER)),
            ),
        )
        source.saveApiConfigs(listOf(config)); source.saveSelectedConfigId(config.id)
        val projected = a.settingsDao().getUserSetting("api_configs", config.id)!!
        SyncContractSanitizer.validate(syncJson.parseToJsonElement(projected.value))
        assertFalse(projected.value.contains(config.key))
        run(a, api); run(b, api)
        val received = b.apiConfigDao().getConfigs(false).single()
        assertEquals(config.modelParameters.customParameters, received.modelParameters.customParameters)
        assertEquals(config.modelParameters.customReasoningEfforts, received.modelParameters.customReasoningEfforts)
        assertEquals(syncJson.parseToJsonElement(config.toolsJson!!), syncJson.parseToJsonElement(received.toolsJson!!))
        assertEquals(8192, received.maxTokens); assertEquals("", received.key)
        source.saveApiConfigs(listOf(config.copy(topP = null, maxTokens = null, toolsJson = null,
            modelParameters = config.modelParameters.copy(customParameters = emptyList(), customReasoningEfforts = emptyList()))))
        run(a, api); run(b, api)
        val cleared = b.apiConfigDao().getConfigs(false).single()
        assertNull(cleared.topP); assertNull(cleared.maxTokens)
        assertNull(cleared.toolsJson)
        assertTrue(cleared.modelParameters.customParameters!!.isEmpty())
        val pushes = api.pushes; run(a, api); run(b, api)
        assertEquals(pushes, api.pushes)
    }

    @Test fun `离线修改在保存时封存时间较早修改晚同步也不会抢赢`() = runBlocking {
        val a = device(); val b = device(); val api = FakeSyncApi()
        val config = com.android.everytalk.data.DataClass.ApiConfig("https://example.org/v1", "", "model", "custom", name = "早修改")
        val sourceA = com.android.everytalk.data.database.RoomDataSource(ApplicationProvider.getApplicationContext(), a)
        val sourceB = com.android.everytalk.data.database.RoomDataSource(ApplicationProvider.getApplicationContext(), b)
        sourceA.saveApiConfigs(listOf(config)); sourceB.saveApiConfigs(listOf(config.copy(name = "晚修改")))
        val early = a.settingsDao().getUserSetting("api_configs", config.id)!!
        val late = b.settingsDao().getUserSetting("api_configs", config.id)!!
        a.settingsDao().upsertUserSettings(listOf(early.copy(updatedAt = 100)))
        b.settingsDao().upsertUserSettings(listOf(late.copy(updatedAt = 200)))
        RoomSyncStore(a).prepareForSync()
        assertEquals(100L, a.settingsDao().getUserSetting("api_configs", config.id)!!.updatedAt)
        run(b, api); run(a, api); run(b, api)
        assertEquals("晚修改", a.apiConfigDao().getConfigs(false).single().name)
        assertEquals("晚修改", b.apiConfigDao().getConfigs(false).single().name)
        assertTrue(RoomSyncStore(a).pendingBatch().isEmpty())
    }

    @Test fun `删除配置和取消选中跨设备生效不会被投影复活`() = runBlocking {
        val a = device(); val b = device(); val api = FakeSyncApi()
        val source = com.android.everytalk.data.database.RoomDataSource(ApplicationProvider.getApplicationContext(), a)
        val config = com.android.everytalk.data.DataClass.ApiConfig("https://example.org/v1", "", "model", "custom", name = "删除测试")
        source.saveApiConfigs(listOf(config)); source.saveSelectedConfigId(config.id)
        run(a, api); run(b, api)
        source.saveApiConfigs(emptyList()); source.saveSelectedConfigId(null)
        run(a, api); run(b, api)
        assertTrue(b.apiConfigDao().getConfigs(false).isEmpty())
        assertNull(b.settingsDao().getValue("selected_api_config_id"))
        assertTrue(b.settingsDao().getUserSetting("api_configs", config.id)!!.deleted)
        assertTrue(RoomSyncStore(b).pendingBatch().isEmpty())
    }

    @Test fun `已同步删除墓碑不会被旧配置复活`() = runBlocking {
        val db = device()
        val serverId = UUID.randomUUID().toString()
        val oldValue = buildJsonObject {
            put("localId", serverId); put("displayName", "旧服务器"); put("provider", "SSH")
            put("host", "old.example"); put("port", 22); put("username", "user")
            put("authKind", "PASSWORD"); put("runMode", "DIRECT"); put("createdAt", 1)
        }
        db.settingsDao().upsertUserSettings(listOf(UserSettingEntity(
            "computers", serverId, "{}", updatedAt = 200, deleted = true, syncStatus = SyncStatus.SYNCED,
        )))

        val old = SyncRecord("user_settings", UUID.randomUUID().toString(), buildJsonObject {
            put("kind", "computers"); put("key", serverId); put("value", oldValue); put("clientModifiedAt", 100)
        }, updatedAt = "2026-10-14T18:30:01Z", deleted = false, serverSeq = 1)
        RoomSyncStore(db).applyPullPage(PullResponse(listOf(old), 1, false, 0))

        val tombstone = requireNotNull(db.settingsDao().getUserSetting("computers", serverId))
        assertTrue(tombstone.deleted)
        assertEquals(SyncStatus.SYNCED, tombstone.syncStatus)
        assertNull(db.computerDao().getComputer(serverId))
    }

    @Test fun `删除墓碑和业务行删除之间的同步刷新不会重新入队活动服务器`() = runBlocking {
        val db = device()
        val serverId = UUID.randomUUID().toString()
        val computer = com.android.everytalk.data.computer.Computer(
            id = serverId, displayName = "612", host = "old.example", port = 22,
            username = "user", authKind = com.android.everytalk.data.computer.ComputerAuthKind.PASSWORD,
            runMode = com.android.everytalk.data.computer.ComputerRunMode.DIRECT,
        ).toEntity(syncJson).copy(updatedAt = 100)
        db.computerDao().upsertComputer(computer)
        SyncSettingsProjector(db).markDeleted("computers", serverId)

        // 模拟删除流程尚未执行 dao.deleteComputer 时，同步 Worker 先进入刷新。
        SyncSettingsProjector(db).refresh()

        val setting = requireNotNull(db.settingsDao().getUserSetting("computers", serverId))
        assertTrue(setting.deleted)
        assertEquals(SyncStatus.PENDING, setting.syncStatus)
        assertTrue(RoomSyncStore(db).pendingBatch().any { it.change.deleted && it.change.id == setting.uuid })
    }

    @Test fun `删除服务器先写墓碑旧云端记录不会复活`() = runBlocking {
        val db = device()
        val serverId = UUID.randomUUID().toString()
        db.computerDao().upsertComputer(com.android.everytalk.data.computer.Computer(
            id = serverId, displayName = "612", host = "old.example", port = 22,
            username = "user", authKind = com.android.everytalk.data.computer.ComputerAuthKind.PASSWORD,
            runMode = com.android.everytalk.data.computer.ComputerRunMode.DIRECT,
        ).toEntity(syncJson))
        val serverValue = buildJsonObject {
            put("localId", serverId); put("displayName", "旧服务器"); put("provider", "SSH")
            put("host", "old.example"); put("port", 22); put("username", "user")
            put("authKind", "PASSWORD"); put("runMode", "DIRECT"); put("createdAt", 1)
        }
        db.settingsDao().upsertUserSettings(listOf(UserSettingEntity(
            "computers", serverId, serverValue.toString(), updatedAt = 100, syncStatus = SyncStatus.SYNCED,
        )))
        SyncSettingsProjector(db).markDeleted("computers", serverId)

        val tombstone = db.settingsDao().getUserSetting("computers", serverId)!!
        assertTrue(tombstone.deleted)
        assertEquals(SyncStatus.PENDING, tombstone.syncStatus)
        assertTrue(RoomSyncStore(db).pendingBatch().any { it.change.id == tombstone.uuid && it.change.deleted })

        // 旧快照晚到时，本地墓碑版本更高，不能重新创建服务器实体。
        val old = SyncRecord("user_settings", tombstone.uuid, buildJsonObject {
            put("kind", "computers"); put("key", serverId); put("value", serverValue); put("clientModifiedAt", 100)
        }, updatedAt = "2026-10-14T18:30:01Z", deleted = false, serverSeq = 1)
        RoomSyncStore(db).applyPullPage(PullResponse(listOf(old), 1, false, 0))
        assertNull(db.computerDao().getComputer(serverId))
        assertTrue(db.settingsDao().getUserSetting("computers", serverId)!!.deleted)
    }

    @Test fun `删除时本地尚无设置投影也会创建服务器墓碑`() = runBlocking {
        val db = device()
        val serverId = UUID.randomUUID().toString()
        SyncSettingsProjector(db).markDeleted("computers", serverId)

        val tombstone = db.settingsDao().getUserSetting("computers", serverId)
        requireNotNull(tombstone)
        assertTrue(tombstone.deleted)
        assertEquals(SyncStatus.PENDING, tombstone.syncStatus)
        assertEquals("{}", tombstone.value)
        assertTrue(RoomSyncStore(db).pendingBatch().any { it.change.deleted && it.change.id == tombstone.uuid })
    }

    @Test fun `旧版 Cloudflare 连接拒绝后只补传一次且删除沿用原键`() = runBlocking {
        val db = device(); val dao = db.settingsDao()
        val id = "cloudflare_${UUID.randomUUID()}"
        val computer = com.android.everytalk.data.computer.Computer(
            id = id, displayName = "CF", host = "cloudflare", port = 443, username = "cloudflare",
            provider = com.android.everytalk.data.computer.ComputerProvider.CLOUDFLARE,
            authKind = com.android.everytalk.data.computer.ComputerAuthKind.PASSWORD,
            runMode = com.android.everytalk.data.computer.ComputerRunMode.DIRECT,
        ).toEntity(syncJson)
        db.computerDao().upsertComputer(computer)
        val projector = SyncSettingsProjector(db, userId = "test", background = true)
        projector.refresh()
        val row = requireNotNull(dao.getUserSetting("computers", id))
        dao.insertSetting(SystemSettingEntity("sync_rejected:user_settings:${row.uuid}", "INVALID_USER_SETTING"))
        repeat(2) { attempt ->
            dao.upsertUserSettings(listOf(row.copy(syncStatus = SyncStatus.LOCAL_ONLY)))
            projector.refresh(onlyRejected = true)
            assertEquals(if (attempt == 0) SyncStatus.PENDING else SyncStatus.LOCAL_ONLY, dao.getUserSettingByUuid(row.uuid)?.syncStatus)
        }
        projector.markDeleted("computers", id)
        val deletion = RoomSyncStore(db).pendingBatch().single { it.change.id == row.uuid }.change
        assertTrue(deletion.deleted)
        assertEquals(id, deletion.payload["key"]?.jsonPrimitive?.content)
        assertEquals(JsonObject(emptyMap()), deletion.payload["value"])
        assertNotEquals(id, syncStableSettingKey("mcp_servers", id))
    }

    @Test fun `删除旧版非 UUID 服务器使用稳定同步 key`() = runBlocking {
        val db = device()
        val legacyId = "cloudflare_legacy-server"
        val syncKey = syncStableSettingKey("computers", legacyId)
        db.computerDao().upsertComputer(com.android.everytalk.data.computer.Computer(
            id = legacyId, displayName = "旧服务器", host = "old.example", port = 22,
            username = "user", authKind = com.android.everytalk.data.computer.ComputerAuthKind.PASSWORD,
            runMode = com.android.everytalk.data.computer.ComputerRunMode.DIRECT,
        ).toEntity(syncJson))
        db.settingsDao().upsertUserSettings(listOf(UserSettingEntity(
            "computers", syncKey, buildJsonObject { put("localId", legacyId) }.toString(),
            updatedAt = 100, deleted = false, syncStatus = SyncStatus.SYNCED,
        )))

        SyncSettingsProjector(db).markDeleted("computers", legacyId)

        val tombstone = requireNotNull(db.settingsDao().getUserSetting("computers", syncKey))
        assertTrue(tombstone.deleted)
        assertEquals(SyncStatus.PENDING, tombstone.syncStatus)
        assertNull(db.settingsDao().getUserSetting("computers", legacyId))
        assertTrue(RoomSyncStore(db).pendingBatch().any { it.change.deleted && it.change.id == tombstone.uuid })
    }

    @Test fun `网络等待期间修改服务器应用旧拉取页不会覆盖本地新值`() = runBlocking {
        val db = device()
        val api = FakeSyncApi()
        val computer = com.android.everytalk.data.computer.Computer(
            id = UUID.randomUUID().toString(), displayName = "旧名称", host = "old.example", port = 22,
            username = "user", authKind = com.android.everytalk.data.computer.ComputerAuthKind.PASSWORD,
            runMode = com.android.everytalk.data.computer.ComputerRunMode.DIRECT,
        ).toEntity(syncJson).copy(updatedAt = 100)
        db.computerDao().upsertComputer(computer)
        run(db, api)

        // 模拟网络请求进行中，用户已在本机输入新地址/密钥并落盘。
        db.computerDao().upsertComputer(computer.copy(displayName = "新名称", host = "new.example", updatedAt = 200))
        val page = api.pull(0)
        RoomSyncStore(db).applyPullPage(page)

        val local = db.computerDao().getComputer(computer.id)!!
        assertEquals("新名称", local.displayName)
        assertEquals("new.example", local.host)
        assertEquals(SyncStatus.PENDING,
            db.settingsDao().getUserSetting("computers", computer.id)!!.syncStatus)
    }

    @Test fun `已发送Skill标签与上下文统计恢复且不上传设备路径或草稿`() = runBlocking {
        val a = device(); val b = device(); val s = seed(a); val api = FakeSyncApi()
        val original = a.chatDao().getMessageByUuid(message("local-0", s).uuid)!!
        val parts = listOf(
            com.android.everytalk.data.DataClass.MessageContentPart.Text("请用"),
            com.android.everytalk.data.DataClass.MessageContentPart.SkillReference(com.android.everytalk.data.skill.MessageSkillReference(
                "skill-stable", "测试技能", com.android.everytalk.data.skill.SkillSourceType.LOCAL_IMPORT,
                sourcePath = "/private/device/path", contentHash = "frozen-version")),
        )
        val snapshot = com.android.everytalk.data.DataClass.ContextUsageSnapshot(original.id, "config-stable", 10, 20, 0, 30, 5, 4096, 128000,
            measuredInputTokens = 65, measuredTotalTokens = 100, activeContextTokensOverride = 120)
        a.chatDao().writeMessages(listOf(original.copy(contentParts = parts, contextUsageSnapshot = snapshot)))
        val payload = RoomSyncStore(a).pendingBatch().single { it.entity == SyncEntity.MESSAGES }.change.payload
        assertFalse(payload.toString().contains("/private/device/path"))
        run(a, api); run(b, api)
        val restored = b.chatDao().getMessageByUuid(original.uuid)!!
        assertEquals(2, restored.contentParts.size)
        assertEquals("skill-stable", (restored.contentParts.last() as com.android.everytalk.data.DataClass.MessageContentPart.SkillReference).reference.skillId)
        assertEquals(snapshot.copy(messageId = restored.id), restored.contextUsageSnapshot)
        assertTrue(RoomSyncStore(b).pendingBatch().isEmpty())
    }

    @Test fun `超限思考不能伪装为完整同步且其他消息照常同步`() = runBlocking {
        val a = device(); val b = device(); val s = seed(a); val api = FakeSyncApi()
        val large = message("large-thought", s, "正文完整").copy(reasoning = "思考".repeat(40000))
        a.chatDao().writeMessages(listOf(large))
        run(a, api); run(b, api)
        assertEquals("正文完整", b.chatDao().getMessageByUuid(large.uuid)!!.text)
        assertEquals(large.reasoning, a.chatDao().getMessageByUuid(large.uuid)!!.reasoning)
        assertEquals("MESSAGE_PAYLOAD_TOO_LARGE", a.settingsDao().getValue("sync_rejected:messages:${large.uuid}"))
        val pushes = api.pushes; run(a, api)
        assertEquals(pushes, api.pushes)
    }

    @Test fun `单运行锁并发引擎不会重复push`() = runBlocking {
        val db = device(); seed(db); val api = FakeSyncApi()
        kotlinx.coroutines.coroutineScope {
            val a = async { run(db, api) }
            val b = async { run(db, api) }
            a.await(); b.await()
        }
        assertEquals(1, api.pushes)
        assertTrue(RoomSyncStore(db).pendingBatch().isEmpty())
    }

    @Test fun `批量投影会话保留删除和显式空提示词且下一轮读取最新值`() = runBlocking {
        // 只计 SQL 模板，不记录配置内容。批量刷新不应随着会话数增加逐条回查设置。
        val reads = java.util.concurrent.atomic.AtomicInteger()
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java)
            .setQueryCallback({ sql, _ ->
                if (sql.startsWith("SELECT", ignoreCase = true)) reads.incrementAndGet()
            }, java.util.concurrent.Executor { it.run() })
            .build().also(databases::add)
        val settings = db.settingsDao(); val store = RoomSyncStore(db)
        val sessions = List(260) { session("batch-$it") }
        sessions.forEach { db.chatDao().writeSession(it) }
        val rows = sessions.mapIndexed { i, session ->
            UserSettingEntity("conversation_settings", session.uuid, if (i == 1) """{"systemPrompt":""}""" else "{}",
                deleted = i == 0, syncStatus = SyncStatus.SYNCED)
        }
        settings.upsertUserSettings(rows)
        db.chatDao().writeMessages(sessions.take(3).flatMap { s ->
            (1..3).map { n -> Message(id = "${s.id}-$n", text = "旧提示$n", sender = Sender.System,
                timestamp = n.toLong()).toEntity(s.id).copy(deleted = n == 3) }
        })
        // 没有会话实体的直写配置也要受保护，不能因为本轮没有业务投影而跳过。
        val detached = UserSettingEntity("conversation_settings", session("late").uuid, """{"systemPrompt":"晚到"}""")
        settings.upsertUserSettings(listOf(detached))
        val projector = SyncSettingsProjector(db, background = true)
        repeat(3) {
            reads.set(0)
            val elapsed = kotlin.system.measureTimeMillis { projector.refresh() }
            val count = reads.get()
            println("settings260Ms=$elapsed reads=$count")
            assertTrue("不应按会话逐条查库：$count", count in 1 until sessions.size)
            store.restoreUnlockedSettings()
        }
        assertEquals(detached, settings.getUserSetting(detached.kind, detached.key))
        settings.upsertUserSettings(listOf(detached.copy(value = """{"systemPrompt":"https://example.org/?token=private"}""")))
        SyncSettingsProjector(db, userId = "user", background = true).refresh()
        assertEquals("ACCOUNT_KEY_UNAVAILABLE", settings.getValue("sync_rejected:user_settings:${detached.uuid}"))
        suspend fun current(i: Int) = settings.getUserSetting("conversation_settings", sessions[i].uuid)!!
        assertEquals(rows[0], current(0)); assertEquals(rows[1], current(1))
        assertEquals("旧提示2", syncJson.parseToJsonElement(current(2).value).jsonObject["systemPrompt"]!!.jsonPrimitive.content)
        val edited = rows[2].copy(value = """{"systemPrompt":"编辑后"}""")
        settings.upsertUserSettings(listOf(edited)); projector.refresh()
        assertEquals(edited, current(2))
    }

    @Test fun `旧提示词回填后编辑或清空跨设备保留且功能标签不回传`() = runBlocking {
        val a = device(); val b = device(); val api = FakeSyncApi(); val s = seed(a)
        a.chatDao().writeMessages(listOf(Message(id = "old-system", text = "旧提示词", sender = Sender.System, timestamp = 1).toEntity(s.id)))
        val source = com.android.everytalk.data.database.RoomDataSource(ApplicationProvider.getApplicationContext(), a)
        source.setSetting("conversation_function_toggle_states", buildJsonObject {
            put(s.id, buildJsonObject { put("webSearchEnabled", true); put("mcpEnabled", true); put("agentEnabled", false); put("codeExecutionEnabled", false) })
        }.toString())
        run(a, api); run(b, api)
        assertEquals("旧提示词", b.settingsDao().getUserSetting("conversation_settings", s.uuid)!!.value.let { syncJson.parseToJsonElement(it).jsonObject["systemPrompt"]!!.jsonPrimitive.content })
        source.saveConversationSettings(s.id, "新的提示词", true)
        run(a, api); run(b, api)
        val sourceB = com.android.everytalk.data.database.RoomDataSource(ApplicationProvider.getApplicationContext(), b)
        assertEquals("新的提示词" to true, sourceB.loadConversationSettings()[s.uuid])
        source.saveConversationSettings(s.id, "", false)
        run(a, api); run(b, api)
        assertEquals("" to false, sourceB.loadConversationSettings()[s.uuid])
        val toggles = syncJson.parseToJsonElement(b.settingsDao().getValue("conversation_function_toggle_states")!!).jsonObject
        assertTrue(toggles.values.single().jsonObject["mcpEnabled"]!!.jsonPrimitive.boolean)
        assertTrue(RoomSyncStore(b).pendingBatch().isEmpty())
    }

    @Test fun `Skill来源版本恢复但缺文件不会进入可执行能力`() = runBlocking {
        val a = device(); val b = device(); val api = FakeSyncApi()
        val skill = SkillInstallationEntity("remote:owner/repo#demo", "Demo", "用途说明", "REMOTE", "owner/repo", "skills/demo", "a".repeat(64),
            true, "AUTO", null, 100, 100, null, 20)
        a.skillDao().upsertInstallation(skill)
        run(a, api); run(b, api)
        val received = b.skillDao().getInstallation(skill.skillId)!!
        assertEquals(skill.description, received.description)
        assertEquals(skill.sourceRepository, received.sourceRepository)
        assertEquals(skill.sourcePath, received.sourcePath)
        assertEquals(skill.currentHash, received.currentHash)
        assertEquals(0L, received.useCount)
        val repository = com.android.everytalk.data.skill.SkillRepository(ApplicationProvider.getApplicationContext(), b.skillDao())
        assertFalse(repository.hasVersionFiles(skill.skillId, skill.currentHash))
        assertTrue(repository.createSnapshot().automaticCatalog.isEmpty())
        val manual = com.android.everytalk.data.skill.MessageSkillReference(skill.skillId, skill.name,
            com.android.everytalk.data.skill.SkillSourceType.REMOTE, contentHash = skill.currentHash)
        assertTrue(repository.createSnapshot(listOf(manual)).manualReferences.isEmpty())
        assertTrue(RoomSyncStore(b).pendingBatch().isEmpty())
    }

    @Test fun `客户端不额外拒绝60到64KiB正文且假服务器限制消息合并总量`() = runBlocking {
        val a = device(); val b = device(); val api = FakeSyncApi(); val s = seed(a)
        val large = message("large-but-valid", s, "a".repeat(62 * 1024)).copy(reasoning = null)
        a.chatDao().writeMessages(listOf(large))
        run(a, api); run(b, api)
        assertEquals(large.text, b.chatDao().getMessageByUuid(large.uuid)!!.text)
        assertEquals(0, a.settingsDao().syncRejectedCount())
        val supplement = PushChange("messages", large.uuid, false, buildJsonObject { put("sessionId", s.uuid); put("reasoning", "x".repeat(4096)) })
        assertEquals("MESSAGE_PAYLOAD_TOO_LARGE", api.push(listOf(supplement)).results.single().error!!.code)
        assertFalse(api.rows.getValue("messages" to large.uuid).payload.containsKey("reasoning"))
    }

    @Test fun `旧补充请求缺会话ID失败修复后只恢复一次且携带合法父会话`() = runBlocking {
        val a = device(); val b = device(); val api = FakeSyncApi(); val s = seed(a)
        run(a, api); run(b, api)
        val original = a.chatDao().getMessageByUuid(message("local-0", s).uuid)!!
        a.chatDao().writeMessages(listOf(original.copy(executionTrace = listOf(com.android.everytalk.data.DataClass.ExecutionTraceEvent.Content("工具前的说明")))))
        a.chatDao().markMessagePendingByUuid(original.uuid)
        val store = RoomSyncStore(a)
        val batch = store.pendingBatch()
        val supplement = batch.single().change
        assertEquals(setOf("sessionId", "displaySegments"), supplement.payload.keys)
        assertEquals(s.uuid, supplement.payload["sessionId"]!!.jsonPrimitive.content)
        val legacy = supplement.copy(payload = JsonObject(supplement.payload - "sessionId"))
        val rejection = api.push(listOf(legacy))
        assertEquals("INVALID_SESSION_ID", rejection.results.single().error!!.code)
        store.applyPush(rejection, batch)
        val binding = Binding("same-account"); val state = SyncStateStore(a)
        a.settingsDao().insertSetting(SystemSettingEntity(SyncStateStore.KEY_ACCOUNT, "same-account"))
        a.settingsDao().insertSetting(SystemSettingEntity(SyncStateStore.KEY_AUTOMATIC_ACCOUNT, "same-account"))
        state.prepareAutomaticAccount("same-account", binding)
        run(a, api); run(b, api)
        assertEquals(0, a.settingsDao().syncRejectedCount())
        assertEquals("工具前的说明", (b.chatDao().getMessageByUuid(original.uuid)!!.executionTrace.single() as com.android.everytalk.data.DataClass.ExecutionTraceEvent.Content).text)
        a.chatDao().markMessageRejectedIfVersion(original.uuid, original.updatedAt)
        a.settingsDao().insertSetting(SystemSettingEntity("sync_rejected:messages:${original.uuid}", "INVALID_SESSION_ID"))
        state.prepareAutomaticAccount("same-account", binding)
        assertEquals(1, a.settingsDao().syncRejectedCount())
        assertEquals(SyncStatus.LOCAL_ONLY, a.chatDao().getMessageByUuid(original.uuid)!!.syncStatus)
    }

    @Test fun `长思考显示片段不重复正文且UTF16引用跨设备完整恢复`() = runBlocking {
        val a = device(); val b = device(); val api = FakeSyncApi(); val s = seed(a)
        val thought = "😀" + "a".repeat(40000)
        val trace = listOf(
            com.android.everytalk.data.DataClass.ExecutionTraceEvent.Reasoning("😀"),
            com.android.everytalk.data.DataClass.ExecutionTraceEvent.Reasoning(thought.drop(2)),
            com.android.everytalk.data.DataClass.ExecutionTraceEvent.Content("调用工具前的说明"),
            com.android.everytalk.data.DataClass.ExecutionTraceEvent.Content("最终答案"),
        )
        val msg = message("deduplicated", s, "最终答案").copy(reasoning = thought, executionTrace = trace)
        a.chatDao().writeMessages(listOf(msg))
        val payload = RoomSyncStore(a).pendingBatch().single { it.change.id == msg.uuid }.change.payload
        assertTrue(payload.toString().toByteArray(Charsets.UTF_8).size < 45000)
        assertFalse(payload["displaySegments"]!!.toString().contains("aaaa"))
        run(a, api); run(b, api)
        val restored = b.chatDao().getMessageByUuid(msg.uuid)!!
        assertEquals(thought, restored.reasoning); assertEquals(trace, restored.executionTrace)
        assertEquals(0, a.settingsDao().syncRejectedCount())
        assertTrue(RoomSyncStore(b).pendingBatch().isEmpty())
    }

    @Test fun `简版回复带工具占位，另一台设备在完整历史下完前也按正确步骤显示且不含命令`() = runBlocking {
        val a = device(); val b = device(); val api = FakeSyncApi(); val s = seed(a)
        val step = com.android.everytalk.data.DataClass.executionToolStep("call-1", "exec",
            buildJsonObject { put("command", "cat /root/secret-token.txt") }).copy(completed = true, started = true, durationMs = 2_000)
        val trace = listOf(
            com.android.everytalk.data.DataClass.ExecutionTraceEvent.Content("先查一下。"),
            com.android.everytalk.data.DataClass.ExecutionTraceEvent.Tool(step, 1_000, 3_000),
            com.android.everytalk.data.DataClass.ExecutionTraceEvent.Content("结论"),
        )
        val msg = message("with-tool", s, "先查一下。结论").copy(executionTrace = trace, executionSteps = listOf(step))
        a.chatDao().writeMessages(listOf(msg))
        val payload = RoomSyncStore(a).pendingBatch().single { it.change.id == msg.uuid }.change.payload
        assertFalse(payload.toString().contains("secret-token"))
        run(a, api); run(b, api)
        val restored = b.chatDao().getMessageByUuid(msg.uuid)!!
        assertEquals(listOf("Content", "Tool", "Content"), restored.executionTrace.map { it::class.simpleName })
        val placeholder = (restored.executionTrace[1] as com.android.everytalk.data.DataClass.ExecutionTraceEvent.Tool)
        assertEquals("执行命令", placeholder.step.title); assertTrue(placeholder.step.completed)
        assertEquals(2_000L, placeholder.step.durationMs); assertEquals(3_000L, placeholder.finishedAtMillis)
        assertEquals(1, restored.executionSteps.size)
        assertTrue(RoomSyncStore(b).pendingBatch().isEmpty())
    }

    @Test fun `旧版完整显示片段不被改写且不阻塞其他缺失统计补传`() = runBlocking {
        val a = device(); val b = device(); val api = FakeSyncApi(); val s = seed(a)
        val original = a.chatDao().getMessageByUuid(message("local-0", s).uuid)!!.copy(executionTrace = listOf(
            com.android.everytalk.data.DataClass.ExecutionTraceEvent.Reasoning("思考")))
        a.chatDao().writeMessages(listOf(original)); run(a, api); run(b, api)
        val old = api.rows.getValue("messages" to original.uuid)
        val literal = buildJsonArray { add(buildJsonObject { put("type", "reasoning"); put("text", "思考") }) }
        api.rows["messages" to original.uuid] = old.copy(payload = JsonObject(old.payload + ("displaySegments" to literal)), serverSeq = ++api.seq)
        a.chatDao().writeMessages(listOf(a.chatDao().getMessageByUuid(original.uuid)!!.copy(enabledToolIds = listOf("tool-name"))))
        a.settingsDao().deleteSetting(SyncStateStore.KEY_CURSOR)
        run(a, api); run(b, api)
        assertEquals(listOf("tool-name"), b.chatDao().getMessageByUuid(original.uuid)!!.enabledToolIds)
        assertEquals(literal, api.rows.getValue("messages" to original.uuid).payload["displaySegments"])
        assertTrue(RoomSyncStore(a).pendingBatch().isEmpty())
    }

    @Test fun `空同步同轮不重复全量投影且中途本地改配置立即重新封存`() = runBlocking {
        val reads = java.util.concurrent.atomic.AtomicInteger()
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java)
            .setQueryCallback({ sql, _ ->
                if (sql.contains("FROM user_settings", ignoreCase = true) && !sql.contains("sync_status = 'PENDING'", ignoreCase = true)) {
                    reads.incrementAndGet()
                }
            }, java.util.concurrent.Executor { it.run() }).build().also(databases::add)
        val store = RoomSyncStore(db)
        db.apiConfigDao().insertConfigs(listOf(com.android.everytalk.data.DataClass.ApiConfig(
            "https://example.org/v1", "", "m1", "OpenAI", "cfg-1", "模型",
        ).toEntity()))
        store.prepareForSync()
        val afterPrepare = reads.get()
        assertTrue(afterPrepare > 0)
        // 空拉取页和两次待上传检查期间没有任何写库，不能重复全表投影。
        reads.set(0)
        store.applyPullPage(PullResponse(emptyList(), 0, false, 1, 0))
        assertEquals(0, reads.get())
        assertTrue(store.pendingBatch().isNotEmpty())
        assertEquals(0, reads.get())
        // 模拟网络等待期间本机修改了配置：空页不写远端记录，无需提前投影；紧随其后的 pendingBatch 必须立刻封存新值。
        db.apiConfigDao().insertConfigs(listOf(com.android.everytalk.data.DataClass.ApiConfig(
            "https://example.org/v1", "", "m2", "OpenAI", "cfg-1", "模型",
        ).toEntity()))
        store.applyPullPage(PullResponse(emptyList(), 0, false, 1, 0))
        assertEquals(0, reads.get())
        val pending = store.pendingBatch().single { it.change.entity == "user_settings" && it.change.payload["key"]?.jsonPrimitive?.content == "cfg-1" }
        assertTrue(reads.get() > 0)
        assertEquals("m2", pending.change.payload.getValue("value").jsonObject["model"]?.jsonPrimitive?.content)
        // 非空 user_settings 页到达前若本机又有新修改，必须先投影封存，防止被较旧的远端页覆盖。
        reads.set(0)
        db.apiConfigDao().insertConfigs(listOf(com.android.everytalk.data.DataClass.ApiConfig(
            "https://example.org/v1", "", "m3", "OpenAI", "cfg-1", "模型",
        ).toEntity()))
        val remote = SyncPayloadMapper.userSetting(UserSettingEntity("api_configs", "cfg-1", """{"model":"stale"}""", updatedAt = 1))
        store.applyPullPage(page(remote, since = 0))
        assertTrue(reads.get() > 0)
        assertEquals("m3", db.apiConfigDao().getTextConfig("cfg-1")!!.model)
    }
}
