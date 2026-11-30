import { apiBaseUrl, authenticatedFetch, SessionExpiredError } from './auth'
import { isObject } from './sync-core'
import type { AuthSession } from './types'

const STREAM_IDLE_MS = 120_000
const JSON_HEADERS = { 'Content-Type': 'application/json' }

/** 等待期间允许立即取消；断线重试只读已创建的任务，绝不重新提交生成。 */
function retryDelay(ms: number, signal: AbortSignal): Promise<void> {
  signal.throwIfAborted()
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => { signal.removeEventListener('abort', abort); resolve() }, ms)
    function abort() { clearTimeout(timer); reject(signal.reason) }
    signal.addEventListener('abort', abort, { once: true })
  })
}

async function* responseBytes(response: Response): AsyncGenerator<Uint8Array> {
  const reader = response.body?.getReader()
  if (!reader) throw new Error('模型响应为空')
  try {
    for (;;) {
      const { done, value } = await reader.read()
      if (done) return
      yield value
    }
  } finally { await reader.cancel().catch(() => undefined); reader.releaseLock() }
}

/** 从收到的原始字节续接，同一个 UTF-8 解码器和 SSE 解析器由调用方跨连接复用。 */
export async function openModelTurn(session: AuthSession, body: string, signal: AbortSignal, refreshSession?: () => Promise<AuthSession>): Promise<{ contentType: string; bytes: AsyncIterable<Uint8Array> }> {
  if (new Blob([body]).size > 24 * 1024 * 1024) throw new Error('聊天请求超过 24 MiB，请减少附件或历史内容')
  let current = session
  const fetchAuth = (path: string, init: RequestInit) => authenticatedFetch(current, `${apiBaseUrl}${path}`, { cache: 'no-store', redirect: 'error', ...init }, refreshSession && (async () => {
    const refreshed = await refreshSession()
    // authenticatedFetch 会拒绝跨账号；此处也不能把不匹配的令牌留给后续清理或续接。
    if (refreshed.user.id === session.user.id) current = refreshed
    return refreshed
  }))
  const post = { method: 'POST', headers: JSON_HEADERS, body, signal }
  const creation = await fetchAuth('/v1/chat/runs', post)
  // 旧服务明确没有路由时才走旧入口；网络失败或上游报错不能重发，以免重复计费。
  if (creation.status === 404 || creation.status === 405) {
    await creation.body?.cancel().catch(() => undefined)
    const direct = await fetchAuth('/v1/chat', post)
    if (!direct.ok) { await direct.body?.cancel().catch(() => undefined); throw new Error(`模型请求失败（HTTP ${direct.status}）`) }
    return { contentType: direct.headers.get('content-type') ?? '', bytes: responseBytes(direct) }
  }
  if (!creation.ok) { await creation.body?.cancel().catch(() => undefined); throw new Error(`模型任务创建失败（HTTP ${creation.status}）`) }
  const run: unknown = await creation.json()
  if (!isObject(run) || typeof run.id !== 'string' || !/^[\da-f]{8}(?:-[\da-f]{4}){3}-[\da-f]{12}$/i.test(run.id) || !Number.isInteger(run.status) || typeof run.content_type !== 'string') throw new Error('模型任务响应无效')
  const path = `/v1/chat/runs/${run.id}`
  let cleaned = false
  const stop = () => {
    if (cleaned) return
    cleaned = true
    signal.removeEventListener('abort', stop)
    void fetchAuth(path, { method: 'DELETE', signal: AbortSignal.timeout(5_000) }).then(response => response.body?.cancel()).catch(() => undefined)
  }
  if (signal.aborted) { stop(); signal.throwIfAborted() }
  if (Number(run.status) < 200 || Number(run.status) >= 300) { stop(); throw new Error(`模型请求失败（HTTP ${run.status}），请检查密钥、余额和模型名称`) }
  signal.addEventListener('abort', stop, { once: true })
  async function* stream(): AsyncGenerator<Uint8Array> {
    let offset = 0, failures = 0, complete = false
    try {
      for (;;) {
        signal.throwIfAborted()
        const idle = new AbortController()
        const connection = AbortSignal.any([signal, idle.signal])
        let timer = setTimeout(() => idle.abort(), STREAM_IDLE_MS)
        let response: Response | undefined
        try { response = await fetchAuth(`${path}/stream?offset=${offset}`, { signal: connection }) }
        catch (error) {
          signal.throwIfAborted()
          if (error instanceof SessionExpiredError) throw error
        } finally { clearTimeout(timer) }
        if (response?.ok) {
          const reader = response.body?.getReader()
          if (!reader) throw new Error('模型任务响应为空')
          try {
            for (;;) {
              timer = setTimeout(() => idle.abort(), STREAM_IDLE_MS)
              const chunk = await reader.read().finally(() => clearTimeout(timer))
              if (chunk.done) { complete = true; return }
              offset += chunk.value.byteLength
              failures = 0
              yield chunk.value
            }
          } catch { signal.throwIfAborted() }
          finally { await reader.cancel().catch(() => undefined); reader.releaseLock() }
        } else if (response) {
          await response.body?.cancel().catch(() => undefined)
          if (response.status < 500 && response.status !== 429) throw new Error(`模型任务无法续接（HTTP ${response.status}）`)
        }
        if (++failures > 5) throw new Error('模型连接多次中断，未将不完整回复上传')
        await retryDelay(Math.min(250 * 2 ** (failures - 1), 4_000), signal)
      }
    } finally {
      signal.removeEventListener('abort', stop)
      if (!complete) stop()
    }
  }
  return { contentType: run.content_type, bytes: stream() }
}
