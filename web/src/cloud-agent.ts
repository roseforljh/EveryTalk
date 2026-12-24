import { apiBaseUrl, authenticatedFetch, SessionExpiredError } from './auth'
import { normalizeExecutionStep } from './execution-process'
import type { LiveAuth, LiveRemote } from './live'
import type { ExecutionStepItem, ModelTraceEvent } from './model'
import { isObject } from './sync-core'
import type { JsonObject } from './types'

const runPath = '/v1/agent/runs'
const uuid = /^[\da-f]{8}(?:-[\da-f]{4}){3}-[\da-f]{12}$/i
const terminal = new Set(['COMPLETED', 'FAILED', 'CANCELLED'])
const statuses = new Set(['QUEUED', 'RUNNING', 'PAUSED', 'WAITING_APPROVAL', 'WAITING_USER', 'WAITING_DEVICE', ...terminal])
const statusLabels: Record<string, string> = { QUEUED: '云端任务排队中', RUNNING: '云端执行中', PAUSED: '云端任务已暂停', WAITING_APPROVAL: '等待审批', WAITING_USER: '请在输入框回答云端任务的提问', WAITING_DEVICE: '等待发起任务的设备' }
const text = (value: unknown) => typeof value === 'string' ? value : ''

export interface CloudAgentRun extends LiveRemote {
  id: string
  sessionId: string
  generation: number
  cursor: number
  status: string
  toolCallId?: string
  waitingKind?: string
  toolName?: string
  toolArguments?: JsonObject
}

/** 云端快照只用于展示；正式消息由服务端归档和同步，浏览器不重新写入。 */
export function parseCloudAgentRun(value: unknown): CloudAgentRun | undefined {
  if (!isObject(value) || value.version !== 1 || ![value.id, value.sessionUuid, value.assistantMessageUuid].every(id => uuid.test(text(id))) ||
    !Number.isSafeInteger(value.generation) || Number(value.generation) < 0 || !Number.isSafeInteger(value.cursor) || Number(value.cursor) < 0 ||
    !statuses.has(text(value.status)) || !isObject(value.snapshot)) return
  const snapshot = value.snapshot
  const status = text(value.status), running = !terminal.has(status)
  const waiting = isObject(snapshot.waiting) ? snapshot.waiting : undefined
  const waitingKind = text(waiting?.kind)
  const question = waitingKind === 'question' && isObject(waiting?.arguments) ? text(waiting.arguments.question) : ''
  const rawTrace = Array.isArray(snapshot.trace) ? snapshot.trace : []
  const executionTrace: ModelTraceEvent[] = []
  const executionSteps: ExecutionStepItem[] = []
  rawTrace.forEach((item, index) => {
    if (!isObject(item)) return
    const startedAtMillis = typeof item.startedAt === 'number' ? item.startedAt : undefined
    const finishedAtMillis = typeof item.finishedAt === 'number' ? item.finishedAt : undefined
    if (item.kind === 'reasoning' && text(item.text).trim()) {
      executionTrace.push({ type: 'reasoning', text: text(item.text), startedAtMillis, finishedAtMillis })
      return
    }
    if (item.kind === 'content' && text(item.text).trim()) {
      executionTrace.push({ type: 'content', text: text(item.text), startedAtMillis, finishedAtMillis })
      return
    }
    if (item.kind === 'tool' && text(item.id) && text(item.name)) {
      const step = normalizeExecutionStep(
        {
          id: text(item.id),
          toolName: text(item.name),
          title: text(item.title) || text(item.name),
          detail: item.arguments ?? item.detail,
          resultPreview: text(item.resultPreview) || text(item.error),
          completed: typeof item.finishedAt === 'number',
          isError: item.isError === true,
          startedAt: startedAtMillis,
          finishedAt: finishedAtMillis,
        },
        `cloud:${index}`,
      )
      executionSteps.push(step)
      executionTrace.push({ type: 'tool', step, startedAtMillis, finishedAtMillis })
    }
  })
  return { id: text(value.id), sessionId: text(value.sessionUuid), messageUuid: text(value.assistantMessageUuid),
    generation: Number(value.generation), cursor: Number(value.cursor), status, running, startedAt: Number(snapshot.startedAt) || Date.now(),
    toolCallId: text(waiting?.toolCallId) || undefined, waitingKind: waitingKind || undefined,
    toolName: text(waiting?.toolName) || undefined, toolArguments: isObject(waiting?.arguments) ? waiting.arguments : undefined,
    result: {
      text: [text(snapshot.text) || (!running ? text(snapshot.error) : ''), question].filter(Boolean).join('\n\n'),
      reasoning: text(snapshot.reasoning),
      executionSteps,
      ...(executionTrace.length ? { executionTrace } : {}),
      ...(isObject(snapshot.usage) ? { usage: snapshot.usage } : {}),
      activeStatus: waitingKind === 'secret' ? '等待安全提交凭据' : status === 'RUNNING' ? text(snapshot.executionStatus) || statusLabels.RUNNING : statusLabels[status],
    },
  }
}

function agentFetch(auth: LiveAuth, accountId: string, path: string, init?: RequestInit): Promise<Response> {
  const session = auth.session()
  if (session.user.id !== accountId) throw new Error('云端任务账号已变更')
  return authenticatedFetch(session, `${apiBaseUrl}${runPath}${path}`, { cache: 'no-store', redirect: 'error', ...init }, auth.refresh)
}

/** 云端任务会携带模型和执行目标凭据，禁止降级到 HTTP 或跟随重定向。 */
function requireHttps(): void {
  const base = new URL(apiBaseUrl || '/', typeof location === 'undefined' ? 'https://localhost' : location.href)
  if (base.protocol !== 'https:' || base.username || base.password) throw new Error('云端任务凭据只能通过 HTTPS 提交')
}

/** 本轮只创建指定的 run；响应丢失时按原 ID 查询，不重新发起任务。 */
export async function createCloudAgent(auth: LiveAuth, accountId: string, input: JsonObject): Promise<CloudAgentRun> {
  requireHttps()
  const id = text(input.id), sessionId = text(input.sessionUuid)
  if (![id, sessionId].every(value => uuid.test(value))) throw new Error('云端任务标识无效')
  const body = JSON.stringify(input)
  if (new Blob([body]).size > 64 * 1024 * 1024) throw new Error('云端任务输入超过 64 MiB')
  const parse = async (response: Response) => {
    const current = parseCloudAgentRun(await response.json())
    if (!current || current.id !== id || current.sessionId !== sessionId || current.messageUuid !== input.assistantMessageUuid) throw new Error('云端任务回执无效')
    return current
  }
  try {
    const response = await agentFetch(auth, accountId, '', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body, signal: AbortSignal.timeout(30_000) })
    if (response.ok) return await parse(response)
    if (response.status < 500) {
      await response.body?.cancel().catch(() => undefined)
      if (response.status === 401) throw new SessionExpiredError()
      throw new AgentStartRejected(response.status)
    }
    await response.body?.cancel().catch(() => undefined)
  } catch (error) {
    if (error instanceof SessionExpiredError || error instanceof AgentStartRejected) throw error
  }
  if (auth.session().user.id !== accountId) throw new SessionExpiredError()
  try {
    const response = await agentFetch(auth, accountId, `/${id}`, { signal: AbortSignal.timeout(10_000) })
    if (response.ok) return await parse(response)
    await response.body?.cancel().catch(() => undefined)
  } catch (error) {
    if (error instanceof SessionExpiredError) throw error
  }
  throw new Error('未能确认云端任务是否已启动，请先刷新查看任务状态，不要重复提交')
}

export class AgentStartRejected extends Error {
  constructor(status: number) {
    super(status === 404 ? '当前后端没有启用云端任务' : status === 409 ? '云端任务或账号同步状态已变化，请刷新后重试' : `云端任务创建失败（HTTP ${status}）`)
  }
}

/** 按 ID 查询任务最终状态；不存在返回 undefined，网络或服务异常抛错由调用方稍后重试。 */
export async function fetchCloudAgent(auth: LiveAuth, accountId: string, id: string): Promise<CloudAgentRun | undefined> {
  const response = await agentFetch(auth, accountId, `/${id}`, { signal: AbortSignal.timeout(10_000) })
  if (!response.ok) {
    await response.body?.cancel().catch(() => undefined)
    if (response.status === 404) return undefined
    throw new Error(`云端任务查询失败（HTTP ${response.status}）`)
  }
  const run = parseCloudAgentRun(await response.json())
  if (!run || run.id !== id) throw new Error('云端任务回执无效')
  return run
}

/** 请求经过已认证的后端发现工具；不打开第三方网页，也不在浏览器直接连接 MCP。 */
export async function discoverCloudMcp(auth: LiveAuth, accountId: string, binding: JsonObject, signal: AbortSignal): Promise<unknown[]> {
  requireHttps()
  const response = await agentFetch(auth, accountId, '/mcp-tools', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(binding),
    signal: AbortSignal.any([signal, AbortSignal.timeout(30_000)]) })
  if (!response.ok) {
    await response.body?.cancel().catch(() => undefined)
    if (response.status === 401) throw new SessionExpiredError()
    throw new Error(response.status === 409 ? '授权已失效，请在 Android 重新授权' : response.status === 404 ? '后端未启用 MCP 工具发现' : `工具发现失败（HTTP ${response.status}）`)
  }
  const result: unknown = await response.json()
  if (!isObject(result) || !Array.isArray(result.tools) || result.tools.length > 256) throw new Error('工具清单响应无效')
  return result.tools
}

export type CloudAgentAction = { type: 'stop' | 'pause' | 'resume' } | { type: 'answer'; text: string } |
  { type: 'steer'; messageUuid: string; text: string; images?: { type: 'image'; mimeType: string; data: string }[] } |
  { type: 'approval'; approved: boolean; retryUnknown?: boolean } | { type: 'secret'; secret: string; remember?: boolean }

/** 操作绑定服务端代数和等待点。凭据仅走专用接口，失败时不输出回执正文或凭据内容。 */
export async function commandCloudAgent(auth: LiveAuth, accountId: string, run: CloudAgentRun, action: CloudAgentAction): Promise<CloudAgentRun> {
  const kind = run.waitingKind
  const waiting = action.type === 'answer' || action.type === 'approval' || action.type === 'secret'
  if (!uuid.test(run.id) || !run.running || (waiting && !run.toolCallId) ||
    (action.type === 'pause' && !['QUEUED', 'RUNNING'].includes(run.status)) || (action.type === 'resume' && run.status !== 'PAUSED') ||
    (action.type === 'answer' && (run.status !== 'WAITING_USER' || kind !== 'question' || !action.text.trim())) ||
    (action.type === 'steer' && !['QUEUED', 'RUNNING', 'PAUSED'].includes(run.status)) ||
    (action.type === 'approval' && !(run.status === 'WAITING_APPROVAL' && (kind === 'approval' || kind === 'unknown' && (!action.approved || action.retryUnknown === true)) ||
      run.status === 'WAITING_USER' && kind === 'secret' && !action.approved)) ||
    (action.type === 'secret' && (run.status !== 'WAITING_USER' || kind !== 'secret'))) throw new Error('云端任务已不再等待这项操作')
  if (action.type === 'secret') {
    if (!action.secret || action.secret.length > 8192 || action.secret.includes('\u0000')) throw new Error('凭据为空或格式无效')
    requireHttps()
  }
  if (action.type === 'steer') {
    requireHttps()
    if (!uuid.test(action.messageUuid) || action.text.length > 100_000 || action.text.includes('\u0000') || !action.text.trim() && !action.images?.length) throw new Error('追加内容为空或超过长度上限')
    const images = action.images ?? []
    if (images.length > 8 || images.reduce((size, image) => size + image.data.length, 0) > 1_500_000 ||
        images.some(image => !/^image\/(jpeg|png|gif|webp)$/.test(image.mimeType) || !image.data)) throw new Error('追加图片只支持 JPEG、PNG、GIF 或 WebP，合计原文件不得超过 1125000 字节')
  }
  const body: JsonObject = { commandId: crypto.randomUUID(), generation: run.generation, ...action, ...(waiting ? { toolCallId: run.toolCallId } : {}) }
  const endpoint = action.type === 'secret' ? 'secret' : 'commands'
  const response = await agentFetch(auth, accountId, `/${run.id}/${endpoint}`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body), signal: AbortSignal.timeout(action.type === 'secret' ? 75_000 : 15_000) })
  if (!response.ok) {
    const failure: unknown = await response.json().catch(() => undefined)
    const code = isObject(failure) && isObject(failure.error) ? failure.error.code : undefined
    if (code === 'SECRET_DELIVERY_FAILED') throw new Error('目标服务器没有确认写入凭据，请确认目标状态后再试')
    if (code === 'SECRET_TARGET_MISSING') throw new Error('没有可用的凭据保存目标')
    if (code === 'AGENT_SECRET_IN_PROGRESS') throw new Error('另一设备正在处理这项凭据请求')
    if (code === 'AGENT_STEER_IMAGES_UNSUPPORTED') throw new Error('当前模型不支持追加图片，请只发文字')
    throw new Error(response.status === 409 ? '云端任务状态已变化，请查看最新状态后再试' : `云端任务操作失败（HTTP ${response.status}）`)
  }
  const latest = parseCloudAgentRun(await response.json())
  if (!latest || latest.id !== run.id || latest.sessionId !== run.sessionId) throw new Error('云端任务操作返回了无效状态')
  return latest
}

/** 只轮询发现新任务；已有任务使用 SSE 更新，重连用最后收到的 cursor。关闭网页只关订阅，不停止任务。 */
export function watchCloudAgents(auth: LiveAuth, accountId: string, onRun: (run: CloudAgentRun) => void, onGone: (run: CloudAgentRun) => void): (() => void) & { track: (run: CloudAgentRun) => void } {
  const close = new AbortController()
  const tracked = new Map<string, { run: CloudAgentRun; connected: boolean }>()
  let timer: ReturnType<typeof setTimeout> | undefined
  let supported = true
  function apply(entry: { run: CloudAgentRun }, latest: CloudAgentRun): void {
    if (close.signal.aborted || latest.id !== entry.run.id || latest.sessionId !== entry.run.sessionId || latest.cursor <= entry.run.cursor) return
    entry.run = latest
    onRun(latest)
  }
  async function follow(entry: { run: CloudAgentRun; connected: boolean }): Promise<void> {
    entry.connected = true
    const idle = new AbortController()
    let timeout = setTimeout(() => idle.abort(), 30_000)
    try {
      const response = await agentFetch(auth, accountId, `/${entry.run.id}/events?after=${entry.run.cursor}`, { signal: AbortSignal.any([close.signal, idle.signal]) })
      if (!response.ok || !response.body) {
        await response.body?.cancel().catch(() => undefined)
        if (response.status === 404 && !close.signal.aborted) { tracked.delete(entry.run.id); onGone(entry.run) }
        return
      }
      const reader = response.body.pipeThrough(new TextDecoderStream()).getReader()
      let buffer = ''
      try {
        while (!close.signal.aborted) {
          const chunk = await reader.read()
          if (chunk.done) break
          clearTimeout(timeout)
          timeout = setTimeout(() => idle.abort(), 30_000)
          buffer += chunk.value.replace(/\r/g, '')
          let boundary: number
          while ((boundary = buffer.indexOf('\n\n')) >= 0) {
            const data = buffer.slice(0, boundary).split('\n').filter(line => line.startsWith('data:')).map(line => line.slice(5).trimStart()).join('\n')
            buffer = buffer.slice(boundary + 2)
            if (!data) continue
            const latest = parseCloudAgentRun(JSON.parse(data))
            if (latest) apply(entry, latest)
            if (!entry.run.running) return
          }
          if (buffer.length > 32 * 1024 * 1024) throw new Error('云端任务快照过大')
        }
      } finally { await reader.cancel().catch(() => undefined); reader.releaseLock() }
    } catch { /* 订阅断开后保留上一次快照，下次发现周期从原位置续接。 */ }
    finally { clearTimeout(timeout); entry.connected = false }
  }
  /** 网页刚创建的任务立即订阅；不能等下轮活动列表，否则可能错过快速完成的任务。 */
  function track(latest: CloudAgentRun): void {
    if (close.signal.aborted) return
    let entry = tracked.get(latest.id)
    if (!entry) {
      onRun(latest)
      if (!latest.running) return
      entry = { run: latest, connected: false }
      tracked.set(latest.id, entry)
    } else apply(entry, latest)
    if (entry.run.running && !entry.connected) void follow(entry)
  }
  async function discover(): Promise<void> {
    try {
      const response = await agentFetch(auth, accountId, '', { signal: AbortSignal.any([close.signal, AbortSignal.timeout(15_000)]) })
      if (response.status === 404) supported = false
      if (!response.ok) { await response.body?.cancel().catch(() => undefined); return }
      const value: unknown = await response.json()
      if (close.signal.aborted || !isObject(value) || !Array.isArray(value.runs)) return
      for (const raw of value.runs) {
        const latest = parseCloudAgentRun(raw)
        if (latest?.running) track(latest)
      }
      for (const [id, entry] of tracked) {
        if (!entry.run.running) tracked.delete(id)
        else if (!entry.connected) void follow(entry)
      }
    } catch { /* 本轮失败不会结束任务。 */ }
    finally { if (supported && !close.signal.aborted) timer = setTimeout(() => void discover(), 10_000) }
  }
  void discover()
  return Object.assign(() => { clearTimeout(timer); close.abort() }, { track })
}
