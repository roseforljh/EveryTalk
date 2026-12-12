package com.android.everytalk.data.sync

import com.android.everytalk.data.account.AccountManager
import com.android.everytalk.data.account.AccountAuthException
import com.android.everytalk.data.network.LocalOnlyServerRequestException
import com.android.everytalk.data.network.readTextAtMost
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.parameter
import io.ktor.client.request.setBody
import io.ktor.client.request.header
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.content.OutgoingContent
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.writeFully
import io.ktor.utils.io.readAvailable
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.GZIPOutputStream
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName
import java.net.URI
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal interface SyncApi {
    suspend fun push(changes: List<PushChange>): PushResponse
    suspend fun pull(since: Long, limit: Int = 500): PullResponse
    suspend fun deleteSecrets() = Unit
    suspend fun recoverAccountKey(epoch: Long, existingDek: String? = null): AccountSyncKey = throw SyncNotConfiguredException()
    suspend fun recoverHistoryKey(): AccountSyncKey = throw SyncNotConfiguredException()
    suspend fun fileChunkBytes(): Long = 4L * 1024 * 1024
    suspend fun uploadFile(file: File, mime: String): SyncFileInfo = throw SyncNotConfiguredException()
    /** 只重新协商已有内容；返回 null 表示服务端需要字节，不能把预约当成上传成功。 */
    suspend fun reserveReadyFile(info: SyncFileInfo): SyncFileInfo? = null
    suspend fun downloadFile(info: SyncFileInfo, target: File) { throw SyncNotConfiguredException() }
}

@Serializable internal data class AccountSyncKey(
    val version: Long,
    @SerialName("secrets_epoch") val secretsEpoch: Long,
    val dek: String,
    // 仅历史密钥的 HTTP 响应头携带，不写入密钥 JSON，也不跨请求缓存。
    @kotlinx.serialization.Transient val fileLimitBytes: Long? = null,
)
@Serializable internal data class SyncFileInfo(@SerialName("file_id") val fileId: String, val size: Long, val sha256: String, val mime: String)
@Serializable private data class SyncUploadTicket(val status: String, @SerialName("file_id") val fileId: String,
    @SerialName("upload_id") val uploadId: String? = null)

/** 地址缺失或无效时关闭同步；禁止用户信息、查询参数和片段进入服务器根地址。 */
internal fun syncServerConfigured(raw: String): Boolean = runCatching {
    val uri = URI(raw.trim())
    uri.scheme in setOf("https", "http") && !uri.host.isNullOrBlank() &&
        uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null
}.getOrDefault(false)

/**
 * 每个请求携带发起实例的本地模式判断。共享客户端缺少该标记时一律拒绝，漏传也不会放行。
 */
private val SyncLocalOnlyCheck = io.ktor.util.AttributeKey<() -> Boolean>("EveryTalkSyncLocalOnly")

// 实时 SSE、普通同步和云任务的进程级引擎仅共享连接池，各自保留调度器、超时和登录门禁。
// 同域请求可复用空闲连接，HTTP/2 还可并发复用；长连接不占附件下载的调度名额。
internal val syncConnectionPool by lazy { okhttp3.ConnectionPool() }

/**
 * 进程内共享、永不关闭的同步客户端。每轮 Worker、文件打开和云端任务复用已建立的 TLS 连接，
 * 公网链路上省去约 1 秒握手。Ktor 关闭引擎会清空连接池并停掉线程池，所以只能共享整个客户端。
 * 空闲线程 60 秒、空闲连接 5 分钟后由 OkHttp 自行回收。
 */
private val sharedSyncClient: HttpClient by lazy {
    HttpClient(OkHttp) {
        // OkHttp 默认同一域名最多 5 个并发调用；资源恢复按 8 路并发下载，这里与之对齐。
        engine { config {
            connectionPool(syncConnectionPool)
            dispatcher(okhttp3.Dispatcher().apply { maxRequestsPerHost = 8 })
        } }
        followRedirects = false
        expectSuccess = false
        install(HttpTimeout) { requestTimeoutMillis = 30_000; connectTimeoutMillis = 15_000 }
        install(createClientPlugin("EveryTalkSyncLocalOnlyGuard") {
            onRequest { request, _ ->
                if (request.attributes.getOrNull(SyncLocalOnlyCheck)?.invoke() != false) {
                    throw LocalOnlyServerRequestException(request.url.buildString())
                }
            }
        })
    }
}

/**
 * 只发送合同 JSON 和当前账号 token；禁用重定向以防凭据发往别的服务器。
 * 每次取 token 和发送请求前复查登录态、账号绑定和云端清空暂停状态。
 * 401 仅强制刷新一次，刷新网络故障继续向外抛出供 WorkManager 重试。
 * 未传入客户端时使用进程共享客户端，close() 不关闭它；传入的客户端由调用方负责关闭。
 */
internal class KtorSyncApi(
    baseUrl: String,
    private val accountManager: AccountManager,
    private val isLocalOnly: () -> Boolean,
    private val json: Json = syncJson,
    httpClient: HttpClient? = null,
    private val canRequest: suspend () -> Boolean = { !isLocalOnly() },
    private val readSecretsEpoch: suspend () -> Long = { 0L },
) : SyncApi, AutoCloseable {
    private val base = baseUrl.trim().trimEnd('/')
    // 能力只跟随当前服务实例；没有明确协商时继续使用旧版 JSON。
    @Volatile private var gzipPush = false
    private val client = httpClient ?: sharedSyncClient

    override suspend fun push(changes: List<PushChange>): PushResponse =
        json.decodeFromString(
            request(
                "/sync/push",
                syncJson.encodeToString(PushRequest.serializer(), PushRequest(changes)),
                includeSecretsEpoch = encryptedPush(changes),
            ),
        )

    override suspend fun pull(since: Long, limit: Int): PullResponse {
        require(since >= 0 && limit in 1..500)
        var advertised = false
        val body = request("/sync/pull", since = since, limit = limit, onSuccessHeaders = { headers ->
            advertised = headers["X-EveryTalk-Push-Encoding"] == "gzip"
        })
        return json.decodeFromString<PullResponse>(body).also { gzipPush = advertised }
    }

    override suspend fun deleteSecrets() {
        request("/sync/secrets", method = HttpMethod.Delete, includeSecretsEpoch = false)
    }

    override suspend fun recoverAccountKey(epoch: Long, existingDek: String?): AccountSyncKey = json.decodeFromString(request(
        "/sync/account-key", body = kotlinx.serialization.json.buildJsonObject {
            put("secrets_epoch", kotlinx.serialization.json.JsonPrimitive(epoch))
            existingDek?.let { put("existing_dek", kotlinx.serialization.json.JsonPrimitive(it)) }
        }.toString()))
    override suspend fun recoverHistoryKey(): AccountSyncKey {
        var limit: Long? = null
        val body = request("/sync/history-key", body = "{}", onSuccessHeaders = { headers ->
            limit = headers["X-EveryTalk-Max-File-Bytes"]?.toLongOrNull()?.takeIf { it > 0 }
        })
        return json.decodeFromString<AccountSyncKey>(body).copy(fileLimitBytes = limit)
    }

    override suspend fun fileChunkBytes(): Long = json.parseToJsonElement(request("/files/quota")).jsonObject
        .getValue("max_file_bytes").jsonPrimitive.content.toLong().coerceAtMost(4L * 1024 * 1024).also { require(it > 0) }

    override suspend fun uploadFile(file: File, mime: String): SyncFileInfo {
        val size = file.length()
        require(size > 0)
        val hash = syncFileHash(file)
        val ticket = reserveFile(size, hash, mime)
        if (ticket.status == "ready") return SyncFileInfo(ticket.fileId, size, hash, mime)
        require(ticket.status == "upload_required")
        val uploadId = requireNotNull(ticket.uploadId)
        require(UUID.fromString(uploadId).toString() == uploadId)
        val result: SyncFileInfo = json.decodeFromString(request("/files/uploads/$uploadId", method = HttpMethod.Put, upload = file))
        require(result == SyncFileInfo(ticket.fileId, size, hash, mime)) { "文件上传校验失败" }
        return result
    }

    override suspend fun reserveReadyFile(info: SyncFileInfo): SyncFileInfo? {
        val ticket = reserveFile(info.size, info.sha256, info.mime)
        return if (ticket.status == "ready") info.copy(fileId = ticket.fileId) else null
    }

    /** 预约和重协商共用同一内容身份；需要上传时继续使用服务器返回的 uploadId。 */
    private suspend fun reserveFile(size: Long, hash: String, mime: String): SyncUploadTicket {
        require(size > 0 && hash.matches(Regex("[0-9a-f]{64}")))
        val idempotency = UUID.nameUUIDFromBytes("$hash:$size:$mime".toByteArray()).toString()
        val ticket: SyncUploadTicket = json.decodeFromString(request("/files/uploads", body = kotlinx.serialization.json.buildJsonObject {
            put("size", kotlinx.serialization.json.JsonPrimitive(size)); put("sha256", kotlinx.serialization.json.JsonPrimitive(hash))
            put("mime", kotlinx.serialization.json.JsonPrimitive(mime))
        }.toString(), idempotency = idempotency))
        require(UUID.fromString(ticket.fileId).toString() == ticket.fileId)
        require(ticket.status in setOf("ready", "upload_required"))
        return ticket
    }

    override suspend fun downloadFile(info: SyncFileInfo, target: File) {
        require(UUID.fromString(info.fileId).toString() == info.fileId && info.size > 0 && info.sha256.matches(Regex("[0-9a-f]{64}")))
        val temporary = File(target.parentFile, target.name + ".part")
        target.parentFile?.mkdirs()
        try {
            val hash = request("/files/${info.fileId}", download = temporary, expectedSize = info.size)
            require(temporary.length() == info.size && hash == info.sha256) { "文件下载校验失败" }
            // 同目录原子替换，旧缓存损坏时也能修复；移动失败仍保留旧文件。
            java.nio.file.Files.move(temporary.toPath(), target.toPath(),
                java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        } finally { temporary.delete() }
    }

    private suspend fun token(rejectedToken: String? = null): String = try {
        accountManager.accessTokenForOwnedServer(rejectedToken = rejectedToken) ?: throw SyncRefreshRejectedException("缺少登录会话")
    } catch (error: AccountAuthException) {
        if (error.invalidSession) throw SyncRefreshRejectedException("刷新登录会话被拒绝")
        throw error
    }

    private suspend fun request(
        path: String,
        body: String? = null,
        since: Long = 0,
        limit: Int = 500,
        method: HttpMethod? = null,
        includeSecretsEpoch: Boolean = false,
        idempotency: String? = null,
        upload: File? = null,
        download: File? = null,
        expectedSize: Long = 0,
        onSuccessHeaders: ((io.ktor.http.Headers) -> Unit)? = null,
    ): String {
        if (!syncServerConfigured(base)) throw SyncNotConfiguredException()
        check(canRequest() && !isLocalOnly()) { "同步权限已撤回" }
        var access = token()
        // 小包不启动压缩器。只压缩同步变更，不碰密钥接口和文件流；401 重试复用相同字节。
        val compressed = if (path == "/sync/push" && gzipPush && body != null && body.length >= MIN_GZIP_PUSH_CHARS) {
            val raw = body.toByteArray()
            val output = ByteArrayOutputStream()
            GZIPOutputStream(output).use { it.write(raw) }
            if (output.size() < raw.size) output.toByteArray() else null
        } else null
        repeat(2) { attempt ->
            check(canRequest() && !isLocalOnly()) { "同步权限已撤回" }
            val response = client.prepareRequest(base + path) {
                this.method = method ?: if (body == null) HttpMethod.Get else HttpMethod.Post
                attributes.put(SyncLocalOnlyCheck, isLocalOnly)
                bearerAuth(access)
                header("X-EveryTalk-Sync-Version", SYNC_VERSION)
                // 服务器据此只通知其他设备拉取，不把本机的推送再推回本机。
                header("X-EveryTalk-Device", LiveSync.deviceId)
                if (includeSecretsEpoch) {
                    header("X-EveryTalk-Secrets-Epoch", readSecretsEpoch().toString())
                }
                idempotency?.let { header("Idempotency-Key", it) }
                if (upload != null) {
                    setBody(object : OutgoingContent.WriteChannelContent() {
                        override val contentType = ContentType.Application.OctetStream
                        override val contentLength = upload.length()
                        override suspend fun writeTo(channel: ByteWriteChannel) {
                            upload.inputStream().use { input ->
                                val buffer = ByteArray(64 * 1024)
                                while (true) { val count = input.read(buffer); if (count < 0) break; channel.writeFully(buffer, 0, count) }
                            }
                        }
                    })
                } else if (body != null) {
                    contentType(ContentType.Application.Json)
                    if (compressed != null) {
                        header("Content-Encoding", "gzip")
                        setBody(compressed)
                    } else setBody(body)
                } else if (path == "/sync/pull" && this.method == HttpMethod.Get) {
                    parameter("since", since); parameter("limit", limit)
                }
            }.execute { response ->
                if (response.status.value in 200..299) onSuccessHeaders?.invoke(response.headers)
                if (download != null && response.status.value in 200..299) {
                    val channel = response.bodyAsChannel()
                    // 下载时直接对写入的字节计算摘要，不再从磁盘重读整个分块。只有校验和权限检查都通过才发布。
                    val digest = java.security.MessageDigest.getInstance("SHA-256")
                    java.security.DigestOutputStream(download.outputStream(), digest).use { output ->
                        val buffer = ByteArray(64 * 1024); var total = 0L
                        while (true) {
                            val count = channel.readAvailable(buffer)
                            if (count < 0) break
                            total += count
                            check(total <= expectedSize) { "文件响应超过声明长度" }
                            output.write(buffer, 0, count)
                        }
                        check(total == expectedSize) { "文件下载中断" }
                    }
                    Triple(response.status.value, null, digest.digest().toHexString())
                } else
                Triple(response.status.value, response.headers["Retry-After"]?.toLongOrNull(),
                    response.readTextAtMost(40L * 1024 * 1024))
            }
            // 网络往返期间可能已退出或换账号，禁止把旧账号回执继续写入当前快照。
            check(canRequest() && !isLocalOnly()) { "同步权限已撤回" }
            if (response.first == 401 && attempt == 0) {
                check(canRequest()) { "同步权限已撤回" }
                access = token(rejectedToken = access)
            } else {
                if (response.first in 200..299) return response.third
                val code = runCatching {
                    json.parseToJsonElement(response.third).jsonObject["error"]?.jsonObject?.get("code")?.jsonPrimitive?.content
                }.getOrNull()
                throw SyncHttpException(response.first, response.second?.coerceAtLeast(0), code,
                    "同步服务返回 HTTP ${response.first}")
            }
        }
        error("同步请求未完成")
    }

    /** 共享客户端不随单次同步关闭；外部传入的客户端由调用方关闭。保留接口供调用处统一 use {}。 */
    override fun close() = Unit

    private fun encryptedPush(changes: List<PushChange>): Boolean = changes.any { change ->
        change.entity == "user_settings" && (change.payload["kind"]?.jsonPrimitive?.content == "crypto_keys" || containsEnvelope(change.payload))
    }

    private fun containsEnvelope(element: JsonElement): Boolean = when (element) {
        is kotlinx.serialization.json.JsonObject -> element.containsKey("\$enc") || element.values.any(::containsEnvelope)
        is kotlinx.serialization.json.JsonArray -> element.any(::containsEnvelope)
        else -> false
    }
}

internal fun syncFileHash(file: File): String = java.security.MessageDigest.getInstance("SHA-256").let { digest ->
    file.inputStream().use { input -> val bytes = ByteArray(64 * 1024); while (true) {
        val count = input.read(bytes); if (count < 0) break; digest.update(bytes, 0, count)
    } }
    digest.digest().toHexString()
}

internal val syncJson = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }
private const val MIN_GZIP_PUSH_CHARS = 4096
internal const val SYNC_VERSION = "0.2.0"

