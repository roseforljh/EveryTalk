package com.android.everytalk.data.sync

import android.util.Log
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.android.everytalk.data.database.AppDatabase
import com.android.everytalk.data.database.entities.ChatSessionEntity
import com.android.everytalk.data.database.entities.SyncStatus
import com.android.everytalk.data.database.entities.SystemSettingEntity
import com.android.everytalk.data.database.entities.UserSettingEntity
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.system.measureTimeMillis

/** 在独立内存库重放满页配置；用同一个测试 APK 对比前后版本，不依赖手机账号或已有会话。 */
@RunWith(AndroidJUnit4::class)
class SyncPreferenceRestoreTest {
    @Test fun restoreFullPage() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val dao = db.settingsDao()
            val models = "conversation_api_config_ids"
            val toggles = "conversation_function_toggle_states"
            val sessions = (0 until 500).map { ChatSessionEntity("s$it", 1, 1, false) }
            db.withTransaction {
                sessions.forEach { db.chatDao().writeSession(it) }
                dao.upsertUserSettings(sessions.mapIndexed { i, session ->
                    UserSettingEntity("conversation_settings", session.uuid,
                        """{"modelId":"m$i","mcpEnabled":true}""", syncStatus = SyncStatus.SYNCED)
                })
            }
            val store = RoomSyncStore(db)
            repeat(4) { round ->
                dao.insertSetting(SystemSettingEntity(models, """{"other":"keep"}"""))
                dao.insertSetting(SystemSettingEntity(toggles, """{"s0":{"localOnly":true}}"""))
                val ms = measureTimeMillis { store.restoreUnlockedSettings() }
                val ids = syncJson.parseToJsonElement(dao.getValue(models)!!).jsonObject
                val switches = syncJson.parseToJsonElement(dao.getValue(toggles)!!).jsonObject
                assertEquals(501, ids.size)
                assertEquals(JsonPrimitive("keep"), ids["other"])
                assertEquals(JsonPrimitive(true), switches.getValue("s0").jsonObject["localOnly"])
                sessions.forEachIndexed { i, session ->
                    assertEquals(JsonPrimitive("m$i"), ids[session.id])
                    assertEquals(JsonPrimitive(true), switches.getValue(session.id).jsonObject["mcpEnabled"])
                }
                Log.i("EtPreferenceTest", "round=$round count=${sessions.size} ms=$ms")
            }
        } finally {
            db.close()
        }
    }
}
