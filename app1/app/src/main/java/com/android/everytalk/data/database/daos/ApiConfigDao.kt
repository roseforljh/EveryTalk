package com.android.everytalk.data.database.daos

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.android.everytalk.data.database.entities.ApiConfigEntity
import com.android.everytalk.data.database.entities.VoiceBackendConfigEntity

@Dao
interface ApiConfigDao {
    /** 同步逐条恢复时只解码目标模型，仍按类型隔离文字和生图的本机参数。 */
    @Query("SELECT * FROM api_configs WHERE id = :id AND isImageGenConfig = :isImageGen")
    suspend fun getConfig(id: String, isImageGen: Boolean): ApiConfigEntity?

    suspend fun getTextConfig(id: String): ApiConfigEntity? = getConfig(id, false)

    @Query("SELECT * FROM api_configs WHERE isImageGenConfig = :isImageGen")
    suspend fun getConfigs(isImageGen: Boolean): List<ApiConfigEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertConfigs(configs: List<ApiConfigEntity>)

    @Query("DELETE FROM api_configs WHERE isImageGenConfig = :isImageGen")
    suspend fun clearConfigs(isImageGen: Boolean)

    @Query("DELETE FROM api_configs WHERE id = :id")
    suspend fun deleteConfigById(id: String)

    @Transaction
    suspend fun replaceConfigs(isImageGen: Boolean, configs: List<ApiConfigEntity>) {
        clearConfigs(isImageGen)
        if (configs.isNotEmpty()) insertConfigs(configs)
    }
}

@Dao
interface VoiceConfigDao {
    @Query("SELECT * FROM voice_backend_configs WHERE id = :id")
    suspend fun getConfig(id: String): VoiceBackendConfigEntity?

    @Query("DELETE FROM voice_backend_configs WHERE id = :id")
    suspend fun deleteById(id: String)
    @Query("SELECT * FROM voice_backend_configs")
    suspend fun getAll(): List<VoiceBackendConfigEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(configs: List<VoiceBackendConfigEntity>)

    @Query("DELETE FROM voice_backend_configs")
    suspend fun clearAll()

    @Transaction
    suspend fun replaceAll(configs: List<VoiceBackendConfigEntity>) {
        clearAll()
        if (configs.isNotEmpty()) insertAll(configs)
    }
}
