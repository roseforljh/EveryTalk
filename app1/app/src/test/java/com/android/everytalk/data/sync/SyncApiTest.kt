package com.android.everytalk.data.sync

import com.android.everytalk.data.account.*
import com.android.everytalk.data.agent.CloudAgentClient
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.*
import io.ktor.client.request.*
import io.ktor.http.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

/** 假 HTTP 服务验证 401/429、刷新故障、本地模式和缺失地址的实际请求边界。 */
@OptIn(ExperimentalCoroutinesApi::class)
class SyncApiTest {
    private val config = AccountAuthConfig("https://example.supabase.co", "sb_publishable_test-key", "everytalk://oauth/account")
    private val user = AccountUser("user-1", "hello@example.com", "2026-10-09T00:00:00Z")
    private class Secrets : AccountSecrets {
        val values = mutableMapOf<String, String>()
        override suspend fun read(reference: String) = values[reference]
        override suspend fun write(reference: String, value: String) { values[reference] = value }
        override suspend fun remove(reference: String) { values.remove(reference) }
    }
    private fun TestScope.http(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) =
        HttpClient(MockEngine(MockEngineConfig().apply {
            dispatcher = StandardTestDispatcher(testScheduler); addHandler(handler)
        })) { expectSuccess = false; followRedirects = false }
    private fun TestScope.account(http: HttpClient): AccountManager {
        val secrets = Secrets().apply { values[config.storageReference] = accountJson.encodeToString(
            AccountSession("old-access", "refresh-1", 9999999999999, user)) }
        return AccountManager(AccountAuthClient(config, http), secrets, backgroundScope, restoreOnCreate = false)
    }
    private val emptyPull = """{"changes":[],"next_cursor":0,"has_more":false,"epoch":0}"""
    private val refresh = """{"access_token":"new-access","refresh_token":"refresh-2","expires_in":3600,"token_type":"bearer","user":{"id":"user-1","email":"hello@example.com"}}"""

    @Test fun `拉取与临时云任务复用连接但令牌逐请求独立且本地模式不放行`() = runTest {
        // 真正走两套 Ktor 客户端；本机 HTTP 服务的对端端口可区分复用连接和重连。
        val ports = java.util.concurrent.ConcurrentLinkedQueue<Int>()
        val auth = java.util.concurrent.ConcurrentLinkedQueue<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            ports.add(exchange.remoteAddress.port)
            auth.add(exchange.requestHeaders.getFirst("Authorization").orEmpty())
            val body = (if (exchange.requestURI.path == "/sync/pull") emptyPull else """{"runs":[]}""").toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        val login = http { error("不应刷新登录") }
        try {
            server.start()
            val base = "http://127.0.0.1:${server.address.port}"
            var blocked = false
            val sync = KtorSyncApi(base, account(login), { blocked })
            sync.pull(0)
            for (access in listOf("first", "second")) {
                CloudAgentClient(base, { access }, { !blocked }).use { assertTrue(it.activeRuns().isEmpty()) }
            }
            sync.pull(0)
            blocked = true
            assertTrue(runCatching { sync.pull(0) }.isFailure)
            CloudAgentClient(base, { "blocked" }, { false }).use { assertTrue(runCatching { it.activeRuns() }.isFailure) }
            assertEquals(listOf("Bearer old-access", "Bearer first", "Bearer second", "Bearer old-access"), auth.toList())
            assertEquals(1, ports.distinct().size)
        } finally { server.stop(0); login.close() }
    }

    @Test fun `仅协商后压缩大批量推送且旧服务器小包保持明文`() = runTest {
        val large = listOf(PushChange("messages", "id", false, buildJsonObject { put("text", "多语言😀".repeat(1200)) }))
        val small = listOf(PushChange("messages", "id", true))
        var advertise = true
        val sent = mutableListOf<Pair<String?, String>>()
        val http = http { request ->
            if (request.url.encodedPath == "/sync/pull") {
                val headers = if (advertise) headersOf("X-EveryTalk-Push-Encoding", "gzip") else Headers.Empty
                respond(emptyPull, HttpStatusCode.OK, headers)
            } else {
                val encoding = request.headers[HttpHeaders.ContentEncoding]
                val bytes = request.body.toByteArray()
                val raw = if (encoding == "gzip") java.util.zip.GZIPInputStream(bytes.inputStream()).use { it.readBytes() } else bytes
                if (encoding != null) assertTrue(bytes.size < raw.size)
                sent.add(encoding to raw.decodeToString())
                respond("""{"results":[]}""", HttpStatusCode.OK)
            }
        }
        val api = KtorSyncApi("https://sync.example", account(http), { false }, httpClient = http)
        api.push(large)
        api.pull(0); api.push(large); api.push(small)
        advertise = false
        api.pull(0); api.push(large)
        assertEquals(listOf(null, "gzip", null, null), sent.map { it.first })
        assertEquals(listOf(large, large, small, large).map { syncJson.encodeToString(PushRequest(it)) }, sent.map { it.second })
        http.close()
    }

    @Test fun `历史密钥响应仅接受本次请求的有效文件上限`() = runTest {
        var header: String? = "8192"
        val http = http {
            val headers = header?.let { headersOf("X-EveryTalk-Max-File-Bytes", it) } ?: Headers.Empty
            respond("""{"version":1,"secrets_epoch":0,"dek":"test"}""", HttpStatusCode.OK, headers)
        }
        val api = KtorSyncApi("https://sync.example", account(http), { false }, httpClient = http)
        assertEquals(8192L, api.recoverHistoryKey().fileLimitBytes)
        for (invalid in listOf(null, "0", "-1", "invalid")) {
            header = invalid
            assertNull(api.recoverHistoryKey().fileLimitBytes)
        }
        http.close()
    }

    @Test fun `跨缓冲区下载边写边校验且错误响应保留已有文件`() = runTest {
        val bytes = ByteArray(131_073) { it.toByte() }
        val hash = java.security.MessageDigest.getInstance("SHA-256").digest(bytes).toHexString()
        val info = SyncFileInfo(java.util.UUID.randomUUID().toString(), bytes.size.toLong(), hash, "application/octet-stream")
        var payload = bytes
        val http = http { respond(payload, HttpStatusCode.OK) }
        val api = KtorSyncApi("https://sync.example", account(http), { false }, httpClient = http)
        val target = kotlin.io.path.createTempFile().toFile()
        val part = java.io.File(target.parentFile, target.name + ".part")
        try {
            target.writeText("原文件")
            for (invalid in listOf(bytes.copyOf(bytes.size - 1), bytes + 1.toByte(), bytes.copyOf().apply { this[lastIndex] = 1 })) {
                payload = invalid
                assertTrue(runCatching { api.downloadFile(info, target) }.isFailure)
                assertEquals("原文件", target.readText())
                assertFalse(part.exists())
            }
            payload = bytes
            api.downloadFile(info, target)
            assertArrayEquals(bytes, target.readBytes())
            assertFalse(part.exists())
        } finally { http.close(); target.delete(); part.delete() }
    }

    @Test fun `文件引用按元数据重协商ready而不上传字节`() = runTest {
        val id = java.util.UUID.randomUUID().toString()
        val http = http { request ->
            assertEquals(HttpMethod.Post, request.method)
            assertEquals("/files/uploads", request.url.encodedPath)
            assertNotNull(request.headers["Idempotency-Key"])
            respond("""{"status":"ready","file_id":"$id"}""", HttpStatusCode.OK)
        }
        val api = KtorSyncApi("https://sync.example", account(http), { false }, httpClient = http)
        val info = SyncFileInfo(java.util.UUID.randomUUID().toString(), 3, "a".repeat(64), "image/png")
        assertEquals(info.copy(fileId = id), api.reserveReadyFile(info))
        http.close()
    }

    @Test fun `预约需要字节不算ready且网络返回前撤回权限不接受回执`() = runTest {
        var permitted = true
        var revoke = false
        val id = java.util.UUID.randomUUID().toString()
        val http = http {
            if (revoke) permitted = false
            respond("""{"status":"upload_required","file_id":"$id","upload_id":"$id"}""", HttpStatusCode.OK)
        }
        val api = KtorSyncApi("https://sync.example", account(http), { false }, httpClient = http, canRequest = { permitted })
        val info = SyncFileInfo(id, 3, "a".repeat(64), "image/png")
        assertNull(api.reserveReadyFile(info))
        revoke = true
        assertTrue(runCatching { api.reserveReadyFile(info) }.exceptionOrNull() is IllegalStateException)
        http.close()
    }

    @Test fun `401仅刷新一次成功恢复原请求`() = runTest {
        var syncCalls = 0; var refreshCalls = 0
        val http = http { request ->
            if (request.url.encodedPath == "/auth/v1/token") { refreshCalls++; respond(refresh, HttpStatusCode.OK) }
            else {
                assertEquals("/sync/pull", request.url.encodedPath)
                assertEquals(SYNC_VERSION, request.headers["X-EveryTalk-Sync-Version"])
                assertEquals("0", request.url.parameters["since"])
                syncCalls++
                assertEquals(if (syncCalls == 1) "Bearer old-access" else "Bearer new-access", request.headers["Authorization"])
                respond(if (syncCalls == 1) "{}" else emptyPull, if (syncCalls == 1) HttpStatusCode.Unauthorized else HttpStatusCode.OK)
            }
        }
        val manager = account(http)
        val api = KtorSyncApi("https://sync.example", manager, { false }, httpClient = http)
        assertEquals(0L, api.pull(0).epoch)
        assertEquals(2, syncCalls); assertEquals(1, refreshCalls)
        assertFalse(manager.state.value.sessionExpired)
        http.close()
    }

    @Test fun `四次同步与云任务并发401只刷新一次且各自重试`() = runTest {
        val allStarted = CompletableDeferred<Unit>()
        var rejected = 0; var refreshed = 0; var retried = 0
        val http = http { request ->
            when {
                request.url.encodedPath == "/auth/v1/token" -> {
                    refreshed++
                    respond(refresh, HttpStatusCode.OK)
                }
                request.headers[HttpHeaders.Authorization] == "Bearer old-access" -> {
                    if (++rejected == 5) allStarted.complete(Unit)
                    allStarted.await()
                    respond("{}", HttpStatusCode.Unauthorized)
                }
                else -> {
                    assertEquals("Bearer new-access", request.headers[HttpHeaders.Authorization])
                    retried++
                    respond(if (request.url.encodedPath == "/v1/agent/runs") """{"runs":[]}""" else emptyPull, HttpStatusCode.OK)
                }
            }
        }
        try {
            val account = account(http)
            val api = KtorSyncApi("https://sync.example", account, { false }, httpClient = http)
            val cloud = com.android.everytalk.data.agent.CloudAgentClient("https://sync.example",
                { account.accessTokenForOwnedServer(rejectedToken = it) }, { true }, http)
            val active = async { cloud.activeRuns() }
            List(4) { async { api.pull(0) } }.awaitAll()
            assertTrue(active.await().isEmpty())
            assertEquals(5, rejected); assertEquals(5, retried); assertEquals(1, refreshed)
        } finally { http.close() }
    }

    @Test fun `共享同步客户端在发送瞬间转为本地模式时拒绝请求`() = runTest {
        val authHttp = http { respond("{}", HttpStatusCode.InternalServerError) }
        var checks = 0
        // 前两次是 request() 自身的前置检查，第三次由共享客户端的插件在联网前执行。
        val api = KtorSyncApi("https://sync.invalid", account(authHttp), { ++checks > 2 }, canRequest = { true })
        val error = runCatching { api.pull(0) }.exceptionOrNull()
        assertTrue("${error}", error is com.android.everytalk.data.network.LocalOnlyServerRequestException)
        assertEquals(3, checks)
        authHttp.close()
    }

    @Test fun `刷新明确拒绝过期断网超时和5xx保留会话`() = runTest {
        for (failure in listOf("reject", "offline", "timeout", "server")) {
            val http = http { request ->
                if (request.url.encodedPath != "/auth/v1/token") respond("{}", HttpStatusCode.Unauthorized)
                else when (failure) {
                    "reject" -> respond("""{"error_code":"refresh_token_not_found","msg":"invalid"}""", HttpStatusCode.BadRequest)
                    "offline" -> throw IOException("断网")
                    "timeout" -> throw java.net.SocketTimeoutException("超时")
                    else -> respond("{}", HttpStatusCode.ServiceUnavailable)
                }
            }
            val manager = account(http)
            val error = runCatching { KtorSyncApi("https://sync.example", manager, { false }, httpClient = http).pull(0) }.exceptionOrNull()
            assertNotNull(error)
            assertEquals(failure == "reject", manager.state.value.sessionExpired)
            if (failure == "reject") assertTrue(error is SyncRefreshRejectedException)
            else assertNotNull(manager.accessTokenForOwnedServer())
            http.close()
        }
    }

    @Test fun `429保留RetryAfter不立即重试第二次401也不伪造过期`() = runTest {
        for (status in listOf(HttpStatusCode.TooManyRequests, HttpStatusCode.Unauthorized)) {
            var calls = 0
            val http = http { request ->
                if (request.url.encodedPath == "/auth/v1/token") respond(refresh, HttpStatusCode.OK)
                else { calls++; respond("{}", status, headersOf("Retry-After", "120")) }
            }
            val manager = account(http)
            val error = runCatching { KtorSyncApi("https://sync.example", manager, { false }, httpClient = http).pull(0) }.exceptionOrNull() as SyncHttpException
            assertEquals(status.value, error.statusCode)
            assertEquals(120L, error.retryAfterSeconds)
            assertEquals(if (status == HttpStatusCode.Unauthorized) 2 else 1, calls)
            assertFalse(manager.state.value.sessionExpired)
            http.close()
        }
    }

    @Test fun `本地模式撤回权限和缺地址都不访问token或HTTP`() = runTest {
        val http = http { error("不应请求认证或同步") }; val manager = account(http)
        for (url in listOf("", "broken", "https://u:p@example.com", "https://example.com?secret=x")) {
            assertFalse(syncServerConfigured(url))
            assertTrue(runCatching { KtorSyncApi(url, manager, { false }, httpClient = http).pull(0) }.exceptionOrNull() is SyncNotConfiguredException)
        }
        assertTrue(runCatching { KtorSyncApi("https://sync.example", manager, { true }, httpClient = http).pull(0) }.isFailure)
        val local = KtorSyncApi("https://sync.example", manager, { true }, httpClient = http)
        assertTrue(runCatching { local.recoverAccountKey(0) }.isFailure)
        assertTrue(runCatching { local.recoverHistoryKey() }.isFailure)
        assertTrue(runCatching { local.fileChunkBytes() }.isFailure)
        assertTrue(runCatching { KtorSyncApi("https://sync.example", manager, { false }, httpClient = http, canRequest = { false }).pull(0) }.isFailure)
        http.close()
    }

    @Test fun `账号密钥恢复接口带鉴权版本头且不走密码解锁`() = runTest {
        val dek = java.util.Base64.getEncoder().encodeToString(ByteArray(32) { it.toByte() })
        val paths = mutableListOf<String>()
        val http = http { request ->
            assertEquals("Bearer old-access", request.headers[HttpHeaders.Authorization])
            assertEquals("0.2.0", request.headers["X-EveryTalk-Sync-Version"])
            assertEquals(HttpMethod.Post, request.method)
            paths += request.url.encodedPath
            val body = request.body.toByteArray().toString(Charsets.UTF_8)
            when (request.url.encodedPath) {
                "/sync/account-key" -> {
                    assertEquals("""{"secrets_epoch":3,"existing_dek":"$dek"}""", body)
                    respond("""{"version":4,"secrets_epoch":3,"dek":"$dek"}""", HttpStatusCode.OK)
                }
                "/sync/history-key" -> respond("""{"version":1,"secrets_epoch":0,"dek":"$dek"}""", HttpStatusCode.OK)
                else -> error("意外接口")
            }
        }
        val api = KtorSyncApi("https://sync.example", account(http), { false }, httpClient = http)
        assertEquals(AccountSyncKey(4, 3, dek), api.recoverAccountKey(3, dek))
        assertEquals(AccountSyncKey(1, 0, dek), api.recoverHistoryKey())
        assertEquals(listOf("/sync/account-key", "/sync/history-key"), paths)
        http.close()
    }

    @Test fun `消息墓碑保留合同required的空payload`() {
        val request = PushRequest(listOf(PushChange("messages", "uuid", true)))
        for (format in listOf(syncJson, kotlinx.serialization.json.Json { encodeDefaults = false })) {
            val json = format.encodeToString(PushRequest.serializer(), request)
            assertTrue(json, json.contains("\"payload\":{}"))
        }
    }

    @Test fun `只有密文或crypto_keys请求携带密钥代次`() = runTest {
        val http = http { request ->
            assertEquals(SYNC_VERSION, request.headers["X-EveryTalk-Sync-Version"])
            if (request.url.encodedPath == "/sync/secrets") {
                assertNull(request.headers["X-EveryTalk-Secrets-Epoch"]); respond("", HttpStatusCode.NoContent)
            } else {
                val body = request.body.toByteArray().toString(Charsets.UTF_8)
                if (body.contains("memory_switches")) assertNull(request.headers["X-EveryTalk-Secrets-Epoch"])
                else assertEquals("7", request.headers["X-EveryTalk-Secrets-Epoch"])
                respond("{\"results\":[]}", HttpStatusCode.OK)
            }
        }
        val manager = account(http)
        val api = KtorSyncApi("https://sync.example", manager, { false }, httpClient = http,
            readSecretsEpoch = { 7L })
        api.push(listOf(PushChange("user_settings", "00000000-0000-4000-8000-000000000001", false,
            buildJsonObject { put("kind", "memory_switches") })))
        api.push(listOf(PushChange("user_settings", "00000000-0000-4000-8000-000000000002", false,
            buildJsonObject { put("kind", "crypto_keys"); put("value", buildJsonObject {
                put("wrappedDek", buildJsonObject { put("\$enc", 1); put("alg", "AES-256-GCM"); put("nonce", "AAAAAAAAAAAAAAAA"); put("ct", "AAAAAAAAAAAAAAAAAAAAAAAA"); put("keyVersion", 1) })
            }) })))
        api.deleteSecrets()
        http.close()
    }
}
