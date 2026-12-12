package com.android.everytalk.data.auth

import android.content.Context
import com.android.everytalk.data.account.AccountManager
import com.android.everytalk.data.database.AppDatabase
import com.android.everytalk.data.sync.SyncStateStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * 页面和 WorkManager 共用进程内唯一认证实例与刷新锁。
 * 本地模式由 AuthRepository 读取 DataStore 后直接结束初始化，不刷新 token。
 */
internal class AuthRuntime private constructor(context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val account = AccountManager.create(context, scope, restoreOnCreate = false)
    val auth = AuthRepository(account, DataStoreAuthModeStore(context), scope, onLogout = {
        com.android.everytalk.service.SyncScheduler.cancel(context)
    })
    val binding = DataStoreSyncAccountBindingStore(context)
    private val configured = com.android.everytalk.data.sync.syncServerConfigured(com.android.everytalk.BuildConfig.EVERYTALK_SYNC_BASE_URL)
    private val syncState by lazy { SyncStateStore(AppDatabase.getDatabase(context)) }

    /** 续期与云端任务使用同一账号边界，网络往返前后都要重新核对绑定和暂停状态。 */
    suspend fun cloudPermitted(accountId: String): Boolean =
        configured && (auth.state.value as? AuthState.SignedIn)?.user?.id == accountId &&
            !account.state.value.sessionExpired && binding.readBoundAccountId() == accountId && syncState.isEnabled()

    companion object {
        @Volatile private var instance: AuthRuntime? = null
        /** 网络层没有 Context；进程内尚未创建认证实例时视为未登录。 */
        fun current(): AuthRuntime? = instance
        fun get(context: Context): AuthRuntime = instance ?: synchronized(this) {
            instance ?: AuthRuntime(context.applicationContext).also { instance = it }
        }
    }
}
