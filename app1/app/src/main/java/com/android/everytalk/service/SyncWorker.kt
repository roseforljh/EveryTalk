package com.android.everytalk.service

import android.content.Context
import androidx.room.InvalidationTracker
import androidx.work.*
import com.android.everytalk.BuildConfig
import com.android.everytalk.data.auth.AuthRuntime
import com.android.everytalk.data.auth.AuthState
import com.android.everytalk.data.database.AppDatabase
import com.android.everytalk.data.sync.*
import com.android.everytalk.util.AppLogger
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.sync.withLock

/**
 * Worker 使用与 UI 相同的认证实例。LocalOnly/SessionExpired 不刷新、不上传，
 * 账号绑定、云端清空暂停与限流截止时间在每次请求前复查。
 */
class SyncWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val runtime = AuthRuntime.get(applicationContext)
        runtime.auth.startup.first { it.initialized }
        val user = (runtime.auth.state.value as? AuthState.SignedIn)?.user ?: return Result.success()
        val db = AppDatabase.getDatabase(applicationContext)
        val state = SyncStateStore(db)
        suspend fun permitted(): Boolean = runtime.auth.state.value.let {
            it is AuthState.SignedIn && it.user.id == user.id && !runtime.account.state.value.sessionExpired &&
                runtime.binding.readBoundAccountId() == user.id && state.isEnabled() && state.epochDecision() == null
        }
        if (!syncServerConfigured(BuildConfig.EVERYTALK_SYNC_BASE_URL) || !permitted()) {
            syncDiagnostic("worker skipped: configuration or account binding or cloud reset pause")
            return Result.success()
        }
        // 限流截止时间跨重启保留；到期前只安排后续任务，不能让多次 429 累积成数小时退避。
        if (state.retryAt() > System.currentTimeMillis()) {
            syncDiagnostic("worker waiting Retry-After")
            SyncScheduler.continueResources(applicationContext, state.retryAt() - System.currentTimeMillis())
            return Result.success()
        }
        val secrets = SyncSecretManager(applicationContext)
        val api = KtorSyncApi(BuildConfig.EVERYTALK_SYNC_BASE_URL, runtime.account,
            isLocalOnly = { runtime.auth.state.value !is AuthState.SignedIn },
            canRequest = { permitted() }, readSecretsEpoch = { state.readSecretsEpoch().coerceAtLeast(0L) })
        // 用单调时钟计整轮耗时，避免日志被覆盖或设备调时后无法对齐起止时间。
        val started = System.nanoTime()
        syncDiagnostic("worker start attempt=$runAttemptCount")
        val resources = SyncResourceSynchronizer(applicationContext, db, api, user.id)
        val credentials = SyncCredentialSynchronizer(applicationContext, db, api, secrets, user.id)
        // 文件传输被限流时只暂停文件这条线：文字、配置照常同步，不能跟着停一分钟。
        var resourcesWaitMillis: Long? = null
        SyncScheduler.activeWorkers.incrementAndGet()
        return try {
            // 逐行对账只在排障时开启：adb shell setprop log.tag.EveryTalkSync VERBOSE。
            // 日常 Debug 保留计数和耗时，不在每次拉取前读取全部历史、计算哈希并输出数百行日志。
            if (BuildConfig.DEBUG && android.util.Log.isLoggable("EveryTalkSync", android.util.Log.VERBOSE)) {
                syncTimed("inventory") { SyncInventoryDiagnostic.log(db) }
            }
            when (SyncEngine(
                api = api,
                beforePull = { SyncScheduler.onPullStarting() },
                duringFirstPull = { credentials.captureLocal(settingsPrepared = true) },
                beforePullPage = { credentials.captureLocal() },
                afterPull = {
                    // 后端未升级/未配置时明确显示缺项，但普通文字同步仍可继续，不能假报完整成功。
                    recoverService(db, "credentials") { credentials.recover() }
                },
                beforeComplete = {
                    recoverService(db, "resources") {
                        val wait = (db.settingsDao().getValue(RESOURCES_RESUME_AT)?.toLongOrNull() ?: 0L) - System.currentTimeMillis()
                        if (wait > 0) resourcesWaitMillis = wait.coerceAtMost(120_000)
                        else try { resources.synchronize() } catch (error: SyncHttpException) {
                            if (error.statusCode != 429) throw error
                            val millis = (error.retryAfterSeconds ?: 30).coerceIn(1, 120) * 1000L
                            db.settingsDao().insertSetting(com.android.everytalk.data.database.entities.SystemSettingEntity(
                                RESOURCES_RESUME_AT, (System.currentTimeMillis() + millis).toString()))
                            resourcesWaitMillis = millis
                            syncDiagnostic("resources rate limited waitMs=$millis")
                        }
                    }
                },
                store = RoomSyncStore(db, secrets, user.id),
                state = state,
                canSync = ::permitted,
                onSecretsEpochChanged = { secrets.clearCachedDek() },
            ).runOnce()) {
                SyncRunResult.MoreWork -> {
                    SyncScheduler.continueResources(applicationContext)
                    Result.success()
                }
                SyncRunResult.Completed -> {
                    if (resources.moreWork || resourcesWaitMillis != null) {
                        SyncScheduler.continueResources(applicationContext, resourcesWaitMillis ?: 1_000L)
                        return Result.success()
                    }
                    if (db.settingsDao().getByPrefix("sync_rejected:services:").isEmpty()) state.markSyncCompleted()
                    // 引擎已释放锁，重连补查可能刚写入新的限流时间，不能在这里清除。
                    val rejectionCodes = db.settingsDao().getByPrefix("sync_rejected:").groupingBy {
                        it.value.takeIf { code -> code.matches(Regex("[A-Za-z_]{1,64}")) } ?: "UNKNOWN"
                    }.eachCount()
                    if (rejectionCodes.isNotEmpty()) syncDiagnostic("rejected codes=$rejectionCodes")
                    if (BuildConfig.DEBUG) {
                        withContext(Dispatchers.IO) {
                            db.openHelper.readableDatabase.query("""
                                SELECT COUNT(*), COUNT(NULLIF(reasoning, '')),
                                       (SELECT COUNT(*) FROM chat_sessions WHERE deleted = 0),
                                       (SELECT COUNT(*) FROM user_settings WHERE deleted = 0)
                                FROM messages WHERE deleted = 0 AND sessionId IN
                                (SELECT id FROM chat_sessions WHERE deleted = 0
                                AND id NOT IN ('last_open_chat_v1', 'last_open_image_generation_v1'))
                            """.trimIndent()).use { cursor ->
                                if (cursor.moveToFirst()) syncDiagnostic("complete messages=${cursor.getLong(0)} withReasoning=${cursor.getLong(1)} sessions=${cursor.getLong(2)} settings=${cursor.getLong(3)} rejected=${db.settingsDao().syncRejectedCount()} totalMs=${(System.nanoTime() - started) / 1_000_000}")
                            }
                        }
                    }
                    Result.success()
                }
                else -> Result.success()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: SyncRefreshRejectedException) {
            // AccountManager 已将明确无效的刷新凭据转换为 SessionExpired；不清任何本地业务数据。
            Result.success()
        } catch (error: SyncHttpException) {
            syncDiagnostic("retry http=${error.statusCode}")
            if (error.statusCode == 429) {
                // pull/push 已在锁内记录截止时间。只给其他接口的 429 补记，不能重复加时或写到新账号。
                val deadline = SyncRuntimeLock.mutex.withLock {
                    if (!permitted()) return Result.success()
                    if (state.retryAt() == 0L) state.deferRetry((error.retryAfterSeconds ?: 30).coerceAtLeast(1))
                    state.retryAt()
                }
                SyncScheduler.continueResources(applicationContext, deadline - System.currentTimeMillis())
                return Result.success()
            }
            // 刷新成功后服务器仍报 401，按暂态请求失败重试，不能伪造 SessionExpired。
            Result.retry()
        } catch (_: SyncNotConfiguredException) {
            Result.success()
        } catch (error: Exception) {
            // 仅记录异常类型，不输出异常 message/stack，避免 URL 或数据内容进入 Release 日志。
            syncDiagnostic("retry error=${error.javaClass.simpleName}")
            if (com.android.everytalk.BuildConfig.DEBUG) AppLogger.error("Sync", "同步失败", error)
            AppLogger.warn("Sync", "同步暂未完成，等待重试")
            if (permitted()) Result.retry() else Result.success()
        } finally { SyncScheduler.activeWorkers.decrementAndGet(); resources.close(); api.close() }
    }

    private companion object { const val RESOURCES_RESUME_AT = "sync_resource_resume_at" }

    private suspend fun recoverService(db: AppDatabase, name: String, block: suspend () -> Unit) {
        val marker = "sync_rejected:services:$name"
        try { block(); db.settingsDao().deleteSetting(marker) }
        catch (error: SyncHttpException) {
            if (error.statusCode != 404 && error.serverCode !in setOf("ACCOUNT_KEY_NOT_CONFIGURED", "FILE_SERVICE_NOT_CONFIGURED", "LEGACY_KEY_REQUIRED")) throw error
            db.settingsDao().insertSetting(com.android.everytalk.data.database.entities.SystemSettingEntity(marker,
                error.serverCode?.takeIf { it.matches(Regex("[A-Z_]{1,64}")) } ?: "SERVER_UPGRADE_REQUIRED"))
        }
    }
}

/**
 * 本地连续写入合并到最后一次；启动和云端通知必须拉取，不能被后续本地写入降级或无限推迟。
 * 等待结束后释放窗口，避免下一次通知取消已经开始的数据库检查。
 */
internal class SyncDebounce(private val scope: CoroutineScope) {
    private var waiting: Job? = null
    private var pullRequired = false

    @Synchronized
    fun request(dataChanged: Boolean, schedule: suspend (Boolean) -> Unit) {
        if (waiting?.isActive == true && pullRequired) return
        waiting?.cancel()
        pullRequired = !dataChanged
        waiting = scope.launch {
            delay(1_000)
            synchronized(this@SyncDebounce) {
                ensureActive()
                waiting = null
            }
            schedule(dataChanged)
        }
    }

    /** 本次请求即将读取服务器最新状态，只合并还在等待的拉取通知；发出之后的新通知仍排队。 */
    @Synchronized
    fun onPullStarting() {
        if (pullRequired) cancel()
    }

    /** 退后台前立即消费待防抖请求；返回 true 表示窗口内有待发同步，应直接入队不再等待。 */
    @Synchronized
    fun consumePending(): Boolean {
        val active = waiting?.isActive == true
        if (active) cancel()
        return active
    }

    @Synchronized
    fun cancel() {
        waiting?.cancel()
        waiting = null
    }
}

/**
 * 一条即时唯一任务用于启动/变更，一条 15 分钟唯一周期任务用于其他设备的变更。
 * 二者共享 SyncRuntimeLock；本地模式下两者均取消。数据变更防抖 1 秒且只在有 PENDING 时唤醒。
 */
object SyncScheduler {
    private const val NOW = "everytalk-cloud-sync"
    private const val PERIODIC = "everytalk-cloud-sync-periodic"
    // 周期和即时任务可能同时启动。先结束的任务不能把仍在同步的另一个任务标成空闲。
    internal val activeWorkers = java.util.concurrent.atomic.AtomicInteger()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val debounce = SyncDebounce(scope)
    private var observer: InvalidationTracker.Observer? = null
    private val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** 正常分批和 429 都用新任务续传；延迟遵守服务端截止时间，保留联网约束且重新从第零次尝试开始。 */
    internal fun continueResources(context: Context, delayMillis: Long = 1_000): Operation =
        WorkManager.getInstance(context).enqueueUniqueWork(NOW, ExistingWorkPolicy.APPEND_OR_REPLACE,
            immediateWork(delayMillis.coerceAtLeast(1_000)))

    fun start(context: Context) {
        val app = context.applicationContext
        if (observer != null) return
        val db = AppDatabase.getDatabase(app)
        observer = object : InvalidationTracker.Observer(
            "chat_sessions", "messages", "memories", "user_settings", "api_configs", "voice_backend_configs",
            "mcp_server_configs", "computers", "computer_workspaces", "system_settings", "skill_installations", "agent_compactions",
        ) {
            // 手动压缩没有普通 PENDING；直接调度，不能被后续表变更取消防抖后漏掉。
            // 同步执行期间自身写入 system_settings 游标/时间戳引起的单表失效不再自触发回声。
            override fun onInvalidated(tables: Set<String>) {
                if (activeWorkers.get() > 0 && tables == setOf("system_settings")) return
                if ("agent_compactions" in tables) requestNow(app) else request(app, dataChanged = true)
            }
        }.also { db.invalidationTracker.addObserver(it) }
        scope.launch {
            val runtime = AuthRuntime.get(app)
            runtime.auth.startup.first { it.initialized }
            runtime.auth.state.map { (it as? AuthState.SignedIn)?.user?.id }.distinctUntilChanged().collectLatest { accountId ->
                if (accountId == null) {
                    cancel(app)
                } else if (syncServerConfigured(BuildConfig.EVERYTALK_SYNC_BASE_URL)) {
                    // 在防抖任务之外准备历史数据，防止 Room 变更回调取消正在准备的事务。
                    val ready = SyncStateStore(db).prepareAutomaticAccount(accountId, runtime.binding) {
                        (runtime.auth.state.value as? AuthState.SignedIn)?.user?.id == accountId
                    }
                    if (ready) request(app)
                }
            }
        }
    }

    internal fun onPullStarting() = debounce.onPullStarting()

    fun request(context: Context, dataChanged: Boolean = false) {
        val app = context.applicationContext
        debounce.request(dataChanged) { checkPending -> scheduleIfEnabled(app, checkPending) }
    }

    /**
     * 应用退到后台时立刻把同步任务交给 WorkManager，不走 1 秒防抖和待上传检查：
     * 用户改完马上划掉应用，进程活不到防抖结束，任务没入队，修改就要等下次打开才上传。
     */
    fun requestNow(context: Context) {
        val app = context.applicationContext
        scope.launch { scheduleIfEnabled(app) }
    }

    /**
     * 退到后台时立即把待防抖或本机已有 PENDING 的改动交给 WorkManager：
     * 用户改完马上划掉应用也能及时上传；未改数据时不再无故发起空拉取。
     */
    fun flushPending(context: Context) {
        val app = context.applicationContext
        val hadPendingDebounce = debounce.consumePending()
        scope.launch { scheduleIfEnabled(app, dataChanged = !hadPendingDebounce) }
    }

    private suspend fun hasPendingSyncWork(db: AppDatabase): Boolean =
        db.chatDao().getPendingSyncSessions(1).isNotEmpty() ||
            db.chatDao().getPendingSyncMessageRows(1).isNotEmpty() ||
            db.memoryDao().getPendingSyncMemories(1).isNotEmpty() ||
            db.settingsDao().getPendingUserSettings(1).isNotEmpty() ||
            db.syncAttachmentDao().getPending(1).isNotEmpty()

    suspend fun scheduleIfEnabled(context: Context, dataChanged: Boolean = false) {
        val runtime = AuthRuntime.get(context)
        val user = (runtime.auth.state.value as? AuthState.SignedIn)?.user ?: return
        val db = AppDatabase.getDatabase(context)
        val state = SyncStateStore(db)
        if (!syncServerConfigured(BuildConfig.EVERYTALK_SYNC_BASE_URL) ||
            !state.isEnabled() || state.epochDecision() != null ||
            runtime.binding.readBoundAccountId() != user.id) return
        // 优先用 5 条单行 PENDING 查询快检，有待传记录时不再先跑全量配置投影。
        if (dataChanged && !hasPendingSyncWork(db) && RoomSyncStore(db).pendingBatch(1).isEmpty()) return
        val manager = WorkManager.getInstance(context)
        val immediate = immediateWork((state.retryAt() - System.currentTimeMillis()).coerceAtLeast(0))
        val states = withContext(Dispatchers.IO) {
            manager.getWorkInfosForUniqueWork(NOW).get().map { it.state }
        }
        manager.enqueueUniqueWork(NOW, immediatePolicy(states, dataChanged), immediate)
        manager.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, periodicWork())
    }

    // WorkManager 默认会立即执行首次周期任务。已有即时任务负责首轮，周期补拉应从下一周期开始。
    internal fun periodicWork(): PeriodicWorkRequest =
        PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES).setConstraints(constraints)
            .setInitialDelay(15, TimeUnit.MINUTES)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build()

    /**
     * 没有正在运行的任务时替换旧退避，仍遵守持久化的 Retry-After。运行中的 Worker 会复查本机待办，
     * 但可能已拉完末页；新到的云端通知需要补一次拉取，已有排队或等待前序完成的任务则复用。
     */
    internal fun immediatePolicy(states: List<WorkInfo.State>, dataChanged: Boolean): ExistingWorkPolicy = when {
        WorkInfo.State.RUNNING !in states -> ExistingWorkPolicy.REPLACE
        dataChanged || WorkInfo.State.BLOCKED in states || WorkInfo.State.ENQUEUED in states -> ExistingWorkPolicy.KEEP
        else -> ExistingWorkPolicy.APPEND_OR_REPLACE
    }

    /** 调度与测试共用真实 WorkRequest，明确验证联网约束和指数退避。 */
    internal fun immediateWork(delayMillis: Long): OneTimeWorkRequest = OneTimeWorkRequestBuilder<SyncWorker>()
        .setConstraints(constraints).setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
        .setInitialDelay(delayMillis.coerceAtLeast(0), TimeUnit.MILLISECONDS).build()

    @Synchronized
    fun cancel(context: Context) {
        debounce.cancel()
        val manager = WorkManager.getInstance(context.applicationContext)
        manager.cancelUniqueWork(NOW)
        manager.cancelUniqueWork(PERIODIC)
    }
}

