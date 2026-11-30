import { expect, test } from 'bun:test'
import { createServer, type ServerResponse } from 'node:http'
import { generate, modelRequest, withNativeWebSearch } from '../src/model'
import { builtinTools } from '../src/builtin-tools'
import { commandCloudAgent, createCloudAgent, parseCloudAgentRun, watchCloudAgents } from '../src/cloud-agent'
import { cloudAgentInput, cloudChatMode, decodeSshCredential, skillAgentTools, sshAgentTools } from '../src/cloud-agent-input'
import { cloudflareAgentTools, cloudflareWorkspace } from '../src/cloud-agent-cloudflare'
import { freezeAgentSkills } from '../src/cloud-agent-skills'
import { freezeCloudMcp, getMcpDiscoveryStatus } from '../src/cloud-agent-mcp'
import { extractMcpApiKey } from '../src/settings-contract'
import { digest } from '../src/crypto'
import type { AuthSession, JsonObject, StoredRecord } from '../src/types'

const session: AuthSession = { access_token: 'test-token', refresh_token: '', expires_at: 0, user: { id: 'test-user' } }
const request = modelRequest({ address: 'https://example.com', model: 'm', apiKey: 'dummy' }, [], '')
const runPath = '/v1/chat/runs/ed84f2bc-eede-4299-9ff6-144810becc0a'
const frame = (text: string) => `data: ${JSON.stringify({ choices: [{ delta: { content: text } }] })}\n\n`

/** 只重定向相对地址，POST、读流和断线都通过真实的本机 HTTP 连接。 */
async function withHttp(handler: Parameters<typeof createServer>[1], run: () => Promise<void>): Promise<void> {
  const server = createServer({}, handler)
  await new Promise<void>((resolve, reject) => {
    server.once('error', reject)
    server.listen(0, '127.0.0.1', resolve)
  })
  const address = server.address()
  if (!address || typeof address === 'string') throw new Error('测试服务器没有监听端口')
  const original = globalThis.fetch
  globalThis.fetch = Object.assign((input: RequestInfo | URL, init?: RequestInit) => {
    const path = new URL(String(input), 'http://relay.invalid')
    return original(`http://127.0.0.1:${address.port}${path.pathname}${path.search}`, init)
  }, { preconnect: original.preconnect })
  try { await run() }
  finally {
    globalThis.fetch = original
    await new Promise<void>((resolve, reject) => {
      server.close(error => error ? reject(error) : resolve())
      server.closeAllConnections()
    })
  }
}

function created(response: ServerResponse): void {
  response.writeHead(200, { 'Content-Type': 'application/json' }).end(JSON.stringify({ id: runPath.split('/').at(-1), status: 200, content_type: 'text/event-stream' }))
}

test('MCP 慢服务不挡发送：超过等待预算先跳过，后台完成后下一次直接用缓存', async () => {
  const records: StoredRecord[] = [{ entity: 'user_settings', id: 'slow', key: 'user_settings:slow', deleted: false,
    payload: { kind: 'mcp_servers', key: 'slow', value: { localId: 'slow', name: 'slow', enabled: true, endpoint: 'https://example.com/slow', transport: 'HTTP' } } }]
  const held: ServerResponse[] = []
  let calls = 0
  await withHttp(async (req, response) => {
    if (req.method !== 'POST' || req.url !== `${agentPath}/mcp-tools`) { response.writeHead(403).end(); return }
    calls++
    for await (const _chunk of req) { /* 消耗请求体 */ }
    held.push(response)
  }, async () => {
    const signal = new AbortController().signal
    const started = Date.now()
    const first = await freezeCloudMcp(auth, session.user.id, records, signal, async value => value, 250)
    expect(first).toEqual({ tools: [], guide: '' })
    // 等待预算内没有工具也必须返回，不能把整条消息卡在发现上。
    expect(Date.now() - started).toBeLessThan(2_000)
    held[0]!.end(JSON.stringify({ tools: [{ name: 'read.note', description: '读取说明', inputSchema: { type: 'object' } }] }))
    let warmed: Awaited<ReturnType<typeof freezeCloudMcp>> = { tools: [], guide: '' }
    for (let i = 0; i < 20 && !warmed.tools.length; i++) {
      await new Promise(resolve => setTimeout(resolve, 100))
      warmed = await freezeCloudMcp(auth, session.user.id, records, signal, async value => value, 250)
    }
    expect(warmed.tools.map(tool => tool.binding.kind === 'mcp' && tool.binding.remoteName)).toEqual(['read.note'])
    // 缓存修好了就不再重复发现。
    expect(calls).toBe(1)
  })
})

test('搜索能力声明不等于执行：模型不调用时不发搜索请求，Qwen 原生搜索不强制', async () => {
  const sends: string[] = []
  await withHttp(async (req, response) => {
    sends.push(req.url ?? '')
    if (req.method === 'POST' && req.url === '/v1/chat/runs') {
      const chunks: Buffer[] = []
      for await (const chunk of req) chunks.push(Buffer.from(chunk))
      expect(Buffer.concat(chunks).toString('utf8')).toContain('web_search')
      created(response)
    } else if (req.method === 'GET' && req.url === `${runPath}/stream?offset=0`) {
      response.writeHead(200, { 'Content-Type': 'text/event-stream' }).end(frame('不需要检索') + 'data: [DONE]\n\n')
    } else response.writeHead(404).end()
  }, async () => {
    const signal = new AbortController().signal
    const tools = builtinTools({ session: () => session, refreshSession: async () => session, signal,
      search: { provider: 'exa', apiKey: 'synthetic', onResults: () => { throw new Error('不应调用搜索') } } })
    expect((await generate(session, request, signal, () => undefined, undefined, tools)).text).toBe('不需要检索')
    expect(sends).not.toContain('/v1/search')
    const qwen = { address: 'https://example.com/v1', model: 'qwen-plus', apiKey: 'dummy' }
    expect(withNativeWebSearch(modelRequest(qwen, [], ''), qwen).body)
      .toMatchObject({ enable_search: true, search_options: { forced_search: false }, extra_body: { search_options: { forced_search: false } } })
  })
})

test('网络在 UTF-8 字符中间断开时按字节续接，不重复生成、不损坏正文', async () => {
  const first = Buffer.from(frame('前段'))
  const remaining = Buffer.from(frame('中文') + 'data: [DONE]\n\n')
  const boundary = remaining.indexOf(Buffer.from('中')) + 1
  const received = Buffer.concat([first, remaining.subarray(0, boundary)])
  let interrupted: ServerResponse | undefined
  const calls: string[] = [], updates: string[] = []
  await withHttp((req, response) => {
    calls.push(`${req.method} ${req.url}`)
    if (req.headers.authorization !== 'Bearer test-token') { response.writeHead(403).end(); return }
    if (req.url === '/v1/chat/runs') { req.resume(); created(response); return }
    if (req.url === `${runPath}/stream?offset=0`) {
      interrupted = response
      response.writeHead(200, { 'Content-Type': 'text/event-stream' }).write(received)
      return
    }
    if (req.url === `${runPath}/stream?offset=${received.length}`) {
      response.writeHead(200, { 'Content-Type': 'text/event-stream' }).end(remaining.subarray(boundary))
      return
    }
    response.writeHead(404).end()
  }, async () => {
    const result = await generate(session, request, AbortSignal.timeout(4_000), partial => {
      updates.push(partial.text)
      if (partial.text === '前段') interrupted?.destroy()
    })
    expect(result.text).toBe('前段中文')
    expect(updates).toEqual(['前段', '前段中文'])
    expect(calls).toEqual(['POST /v1/chat/runs', `GET ${runPath}/stream?offset=0`, `GET ${runPath}/stream?offset=${received.length}`])
  })
})

test('用户停止时取消后端任务，不把半段回复交给定稿逻辑', async () => {
  const stop = new AbortController()
  const deleted = Promise.withResolvers<string>()
  await withHttp((req, response) => {
    if (req.method === 'DELETE') { deleted.resolve(req.url ?? ''); response.writeHead(204).end(); return }
    if (req.method === 'POST') { req.resume(); created(response); return }
    response.writeHead(200, { 'Content-Type': 'text/event-stream' }).write(frame('未完成'))
  }, async () => {
    await expect(generate(session, request, AbortSignal.any([stop.signal, AbortSignal.timeout(4_000)]), () => stop.abort())).rejects.toThrow()
    expect(await deleted.promise).toBe(runPath)
  })
})

test('续接时刷新得到另一账号，立即停止读取且不用新账号取消旧任务', async () => {
  const deleted = Promise.withResolvers<string | undefined>()
  let reads = 0
  await withHttp((req, response) => {
    if (req.method === 'POST') { req.resume(); created(response); return }
    if (req.method === 'DELETE') { deleted.resolve(req.headers.authorization); response.writeHead(204).end(); return }
    reads++
    response.writeHead(401).end()
  }, async () => {
    let refreshed = 0
    await expect(generate(session, request, AbortSignal.timeout(3_000), () => {}, async () => {
      refreshed++
      return { ...session, access_token: 'other-token', user: { id: 'other-user' } }
    })).rejects.toThrow('登录已失效')
    expect(await deleted.promise).toBe('Bearer test-token')
    expect(reads).toBe(1)
    expect(refreshed).toBe(1)
  })
})

const agentPath = '/v1/agent/runs'
const agentId = '8b509c1c-8bb3-436e-8ce6-5562a8bcc980'
const auth = { session: () => session, refresh: async () => session }
const initialAgent = {
  version: 1, id: agentId, sessionUuid: '4e4beb35-7319-43c9-8c5d-13f89a21a202', assistantMessageUuid: 'd8dc890f-6270-47b6-bc4b-af295f286fd2',
  generation: 3, cursor: 5, status: 'WAITING_USER', snapshot: { text: '进度', startedAt: 10, waiting: { kind: 'question', toolCallId: 'ask-1', arguments: { question: '需要保留旧文件吗？' } } },
}

test('网页发现其他设备的云端任务，按 cursor 订阅直至正式定稿', async () => {
  const seen = Promise.withResolvers<void>()
  const calls: string[] = [], states: string[] = []
  await withHttp((req, response) => {
    calls.push(req.url ?? '')
    if (req.headers.authorization !== 'Bearer test-token') { response.writeHead(403).end(); return }
    if (req.url === agentPath) { response.setHeader('Content-Type', 'application/json'); response.end(JSON.stringify({ runs: [initialAgent] })); return }
    if (req.url === `${agentPath}/${agentId}/events?after=5`) {
      const completed = { ...initialAgent, cursor: 6, status: 'COMPLETED', snapshot: { text: '定稿', startedAt: 10 } }
      response.writeHead(200, { 'Content-Type': 'text/event-stream' }).end(`event: snapshot\ndata: ${JSON.stringify(initialAgent)}\n\nevent: run\ndata: ${JSON.stringify(completed)}\n\n`)
      return
    }
    response.writeHead(404).end()
  }, async () => {
    const close = watchCloudAgents(auth, session.user.id, task => {
      states.push(`${task.status}:${task.result.text}`)
      if (!task.running) seen.resolve()
    }, () => seen.reject(new Error('任务不应消失')))
    const timeout = AbortSignal.timeout(3_000)
    try {
      await Promise.race([seen.promise, new Promise((_, reject) => timeout.addEventListener('abort', () => reject(timeout.reason), { once: true }))])
      expect(calls).toEqual([agentPath, `${agentPath}/${agentId}/events?after=5`])
      expect(states).toEqual(['WAITING_USER:进度\n\n需要保留旧文件吗？', 'COMPLETED:定稿'])
    } finally { close() }
  })
})

test('Agent 回答与停止绑定当前任务代数，过时回答与凭据等待不会被误提交', async () => {
  const commands: unknown[] = []
  await withHttp(async (req, response) => {
    if (req.method !== 'POST' || req.url !== `${agentPath}/${agentId}/commands`) { response.writeHead(404).end(); return }
    const chunks: Buffer[] = []
    for await (const chunk of req) chunks.push(Buffer.from(chunk))
    commands.push(JSON.parse(Buffer.concat(chunks).toString('utf8')))
    if (commands.length === 1) { response.writeHead(409).end(); return }
    response.setHeader('Content-Type', 'application/json')
    response.end(JSON.stringify({ ...initialAgent, cursor: 7, status: 'CANCELLED', snapshot: { text: '停止', startedAt: 10 } }))
  }, async () => {
    const task = parseCloudAgentRun(initialAgent)!
    await expect(commandCloudAgent(auth, session.user.id, { ...task, waitingKind: 'secret' }, { type: 'answer', text: '不发送' })).rejects.toThrow('不再等待')
    await expect(commandCloudAgent(auth, session.user.id, task, { type: 'answer', text: '保留' })).rejects.toThrow('状态已变化')
    expect(await commandCloudAgent(auth, session.user.id, task, { type: 'stop' })).toMatchObject({ status: 'CANCELLED', running: false })
    expect(commands).toEqual([
      { commandId: expect.any(String), type: 'answer', generation: 3, toolCallId: 'ask-1', text: '保留' },
      { commandId: expect.any(String), type: 'stop', generation: 3 },
    ])
  })
})

test('云任务暂停、恢复、未知操作审批和凭据分别遵守等待点及独立接口', async () => {
  const commands: { path: string; body: unknown }[] = []
  const view = (status: string, kind?: string) => ({ ...initialAgent, status, cursor: 8,
    snapshot: { text: '进度', startedAt: 10, ...(kind ? { waiting: { kind, toolCallId: 'tool-2', toolName: 'request_skill_secret', arguments: { name: 'TEST_VALUE' } } } : {}) },
  })
  await withHttp(async (req, response) => {
    if (req.method !== 'POST' || req.headers.authorization !== 'Bearer test-token') { response.writeHead(403).end(); return }
    const chunks: Buffer[] = []
    for await (const chunk of req) chunks.push(Buffer.from(chunk))
    const body = JSON.parse(Buffer.concat(chunks).toString('utf8'))
    commands.push({ path: req.url ?? '', body })
    response.setHeader('Content-Type', 'application/json')
    response.end(JSON.stringify(view(body.type === 'pause' ? 'PAUSED' : 'QUEUED')))
  }, async () => {
    const pending = parseCloudAgentRun(view('RUNNING'))!
    const paused = await commandCloudAgent(auth, session.user.id, pending, { type: 'pause' })
    expect(paused.status).toBe('PAUSED')
    expect((await commandCloudAgent(auth, session.user.id, paused, { type: 'resume' })).status).toBe('QUEUED')
    const unknown = parseCloudAgentRun(view('WAITING_APPROVAL', 'unknown'))!
    const steer = { type: 'steer' as const, messageUuid: crypto.randomUUID(), text: '', images: [{ type: 'image' as const, mimeType: 'image/png', data: 'YWJj' }] }
    await expect(commandCloudAgent(auth, session.user.id, unknown, steer)).rejects.toThrow('不再等待')
    await expect(commandCloudAgent(auth, session.user.id, pending, { ...steer, images: [{ ...steer.images[0], data: 'a'.repeat(1_500_004) }] })).rejects.toThrow('追加图片')
    expect((await commandCloudAgent(auth, session.user.id, pending, steer)).status).toBe('QUEUED')
    await expect(commandCloudAgent(auth, session.user.id, unknown, { type: 'approval', approved: true })).rejects.toThrow('不再等待')
    await commandCloudAgent(auth, session.user.id, unknown, { type: 'approval', approved: true, retryUnknown: true })
    const secret = parseCloudAgentRun(view('WAITING_USER', 'secret'))!
    await expect(commandCloudAgent(auth, session.user.id, secret, { type: 'approval', approved: true })).rejects.toThrow('不再等待')
    await expect(commandCloudAgent(auth, 'other-user', secret, { type: 'secret', secret: 'synthetic-only' })).rejects.toThrow('账号已变更')
    const latest = await commandCloudAgent(auth, session.user.id, secret, { type: 'secret', secret: 'synthetic-only', remember: false })
    expect(JSON.stringify(latest)).not.toContain('synthetic-only')
    const path = `${agentPath}/${agentId}`
    expect(commands).toEqual([
      { path: `${path}/commands`, body: { commandId: expect.any(String), generation: 3, type: 'pause' } },
      { path: `${path}/commands`, body: { commandId: expect.any(String), generation: 3, type: 'resume' } },
      { path: `${path}/commands`, body: { commandId: expect.any(String), generation: 3, ...steer } },
      { path: `${path}/commands`, body: { commandId: expect.any(String), generation: 3, toolCallId: 'tool-2', type: 'approval', approved: true, retryUnknown: true } },
      { path: `${path}/secret`, body: { commandId: expect.any(String), generation: 3, toolCallId: 'tool-2', type: 'secret', secret: 'synthetic-only', remember: false } },
    ])
  })
})

test('网页创建一次云任务，响应丢失后查询原 ID；活动列表为空仍能接收定稿', async () => {
  const id = initialAgent.sessionUuid, userId = crypto.randomUUID(), fileId = crypto.randomUUID()
  const stored = (entity: StoredRecord['entity'], id: string, payload: StoredRecord['payload']): StoredRecord => ({ entity, id, key: `${entity}:${id}`, payload, deleted: false })
  const chat = stored('sessions', id, { clientModifiedAt: 7 })
  const user = stored('messages', userId, { sessionId: id, text: '查看附件', sender: 'User', timestamp: 8 })
  const attachment = stored('attachments', crypto.randomUUID(), { clientModifiedAt: 9, sessionId: id, messageId: userId, fileId, size: 3, sha256: 'a'.repeat(64) })
  const password = Buffer.from('虚构凭据'), encoded = Buffer.alloc(9 + password.length)
  encoded.writeInt32BE(1); encoded[4] = 1; encoded.writeInt32BE(password.length, 5); password.copy(encoded, 9)
  expect(decodeSshCredential(encoded.toString('base64'))).toEqual({ password: '虚构凭据' })
  const computer = { provider: 'SSH', host: 'example.com', port: 22, username: 'test', sshCredential: encoded.toString('base64') }
  expect(() => sshAgentTools([{ id: 'target', value: { ...computer, hostKeyFingerprint: 'SHA256:preview' } }])).toThrow('缺少有效连接资料')
  const cfValue = { provider: 'CLOUDFLARE', providerCredential: { material: '{"access_token":"synthetic-cf-token","refresh_token":"synthetic-cf-refresh"}',
    config: { authorizationId: 'authorization', accountId: 'account-a', capabilitiesJson: '["WORKER_READ","R2_WRITE"]' },
    authorization: { authorizationId: 'authorization', revoked: false, grantedScopesJson: '["workers-scripts.read","workers-r2.write"]' } } }
  const cfTools = cloudflareAgentTools([{ id: 'cf', value: cfValue }], id)
  expect(cfTools).toHaveLength(33)
  expect(cfTools.find(tool => tool.name === 'computer_r2_upload')).toMatchObject({ approval: 'always', replay: 'never',
    binding: { targets: { cf: { accountId: 'account-a', permissionMode: 'MANUAL', workspaceId: id } } } })
  expect(() => cloudflareAgentTools([{ id: 'revoked', value: { ...cfValue, providerCredential: { ...cfValue.providerCredential, authorization: { ...cfValue.providerCredential.authorization, revoked: true } } } }], id)).toThrow('缺少有效同步授权')
  const files = [{ name: 'a.pdf', mime: 'application/pdf', dataUrl: 'data:application/pdf;base64,YWJj' }]
  expect(() => cloudflareWorkspace([{ ...files[0], name: '../a.pdf' }])).toThrow('文件名无效')
  expect(() => cloudflareWorkspace([...files, ...files])).toThrow('不能重名')
  const tools = [...sshAgentTools([{ id: 'target', value: { ...computer, sshTrust: { blob: 'c3ludGhldGlj' } } }]), ...cfTools]
  expect(tools.find(tool => tool.name === 'exec')).toMatchObject({ approval: 'always', replay: 'never' })
  expect(tools.find(tool => tool.name === 'read_file')).toMatchObject({ approval: 'never' })
  const input = cloudAgentInput({ id: agentId, session: chat, lastUser: user, assistantId: initialAgent.assistantMessageUuid,
    state: { cursor: 0, epoch: 2, secretsEpoch: 3 }, resources: [attachment], config: { address: 'https://example.com/v1/responses?mode=test', channel: 'OpenAI Responses', model: 'm', apiKey: 'test-model-key' },
    history: [user], system: '任务指引', attachments: files,
    tools, workspaces: { [id]: cloudflareWorkspace(files) }, definitions: [], nativeSearch: false,
    taskTargets: [{ computerId: 'target', displayName: 'Test' }, { computerId: 'cf', displayName: 'Cloudflare' }],
  })
  expect(input.submission).toMatchObject({ version: 1, changes: [{ id }, { id: userId }, { id: attachment.id }], files: [{ id: fileId, size: 3 }] })
  expect(input.endpoint).toBe('https://example.com/v1/responses?mode=test')
  expect(input.workspaces).toEqual({ [id]: { 'a.pdf': 'YWJj' } })
  expect(JSON.stringify(input)).not.toContain('synthetic-cf-')
  expect(JSON.stringify(input.messages)).toContain('[[everytalk-file:')
  expect(JSON.stringify(input.messages)).not.toContain('虚构凭据')
  const methods: string[] = [], statuses: string[] = [], done = Promise.withResolvers<void>()
  let submitted: unknown
  await withHttp(async (req, response) => {
    methods.push(`${req.method} ${req.url}`)
    if (req.headers.authorization !== 'Bearer test-token') { response.writeHead(403).end(); return }
    if (req.method === 'POST' && req.url === agentPath) {
      const chunks: Buffer[] = []
      for await (const chunk of req) chunks.push(Buffer.from(chunk))
      submitted = JSON.parse(Buffer.concat(chunks).toString('utf8'))
      response.destroy()
      return
    }
    const queued = { ...initialAgent, status: 'QUEUED', snapshot: { text: '', startedAt: 10 } }
    if (req.method === 'GET' && req.url === `${agentPath}/${agentId}`) { response.end(JSON.stringify(queued)); return }
    if (req.method === 'GET' && req.url === agentPath) { response.end(JSON.stringify({ runs: [] })); return }
    if (req.method === 'GET' && req.url === `${agentPath}/${agentId}/events?after=5`) {
      response.writeHead(200, { 'Content-Type': 'text/event-stream' }).end(`data: ${JSON.stringify({ ...queued, cursor: 6, status: 'COMPLETED' })}\n\n`)
      return
    }
    response.writeHead(404).end()
  }, async () => {
    const run = await createCloudAgent(auth, session.user.id, input)
    const close = watchCloudAgents(auth, session.user.id, current => {
      statuses.push(current.status)
      if (!current.running) done.resolve()
    }, () => done.reject(new Error('任务不应消失')))
    try {
      close.track(run)
      const timeout = AbortSignal.timeout(3_000)
      await Promise.race([done.promise, new Promise((_, reject) => timeout.addEventListener('abort', () => reject(timeout.reason), { once: true }))])
      expect(statuses).toEqual(['QUEUED', 'COMPLETED'])
      expect(methods.filter(method => method.startsWith('POST'))).toEqual([`POST ${agentPath}`])
      expect(methods).toContain(`GET ${agentPath}/${agentId}`)
      expect(submitted).toEqual(input)
    } finally { close() }
  })
})

test('手动 Skill 只在明确选择时下载，文件和版本都符合 Android 摘要才注册工具', async () => {
  const encoder = new TextEncoder()
  const md = encoder.encode('# 示例 Skill'), script = encoder.encode('echo hello'), fileId = crypto.randomUUID(), scriptId = crypto.randomUUID(), manifestId = crypto.randomUUID()
  const sha256 = await digest(md), scriptHash = await digest(script)
  const contentHash = await digest(encoder.encode(`SKILL.md\0${sha256}\0scripts/report.sh\0${scriptHash}\0`))
  const manifest = encoder.encode(JSON.stringify([
    { path: 'SKILL.md', size: md.length, sha256, text: true, chunks: [{ file_id: fileId, size: md.length, sha256 }] },
    { path: 'scripts/report.sh', size: script.length, sha256: scriptHash, text: true, chunks: [{ file_id: scriptId, size: script.length, sha256: scriptHash }] },
  ]))
  const record: StoredRecord = { entity: 'user_settings', id: 'setting', key: 'user_settings:setting', deleted: false, payload: {
    kind: 'skills', key: 'skill-id', value: { name: '示例 Skill', invocationMode: 'MANUAL_ONLY', contentHash, fileRefs: [fileId, scriptId, manifestId],
      manifestRef: { file_id: manifestId, size: manifest.length, sha256: await digest(manifest) } },
  } }
  // 手动技能仅在本轮点选后改变路由；保留的旧电脑 ID 不授予 SSH 权限。
  expect(cloudChatMode(false, { computerId: 'old-target' }, [record], '普通对话')).toBe('model')
  expect(cloudChatMode(false, { computerId: 'old-target' }, [record], '/示例 Skill 请处理')).toBe('tools')
  expect(cloudChatMode(true, { mcpEnabled: true }, [record], '/示例 Skill')).toBe('model')
  const requested: string[] = []
  let tamper = false
  await withHttp((req, response) => {
    const path = req.url ?? ''
    requested.push(path)
    if (path === `/files/${manifestId}`) response.end(manifest)
    else if (path === `/files/${fileId}`) response.end(md)
    else if (path === `/files/${scriptId}`) response.end(tamper ? new Uint8Array(script.length) : script)
    else response.writeHead(404).end()
  }, async () => {
    const download = async ({ fileId }: { fileId: string }) => new Uint8Array(await (await fetch(`/files/${fileId}`)).arrayBuffer())
    expect(await freezeAgentSkills([record], '没有点选 /示例 Skill额外', download)).toEqual({ versions: [], guide: '' })
    expect(requested).toEqual([])
    const frozen = await freezeAgentSkills([record], '/示例 Skill 请处理', download)
    expect(frozen.versions).toMatchObject([{ skillId: 'skill-id', contentHash, files: { 'SKILL.md': '# 示例 Skill' } }])
    expect(frozen.guide).toContain('"explicitly_selected":true')
    const tools = skillAgentTools(frozen.versions)
    expect(tools.map(tool => tool.name)).toEqual(['load_skill', 'read_skill_file', 'request_skill_secret', 'local_bash', 'export_workspace_file'])
    expect(tools.find(tool => tool.name === 'local_bash')?.binding).toMatchObject({ kind: 'bash', files: { [`skills/${contentHash}/scripts/report.sh`]: 'echo hello' } })
    expect(tools.at(-1)).toMatchObject({ approval: 'always', replay: 'never', binding: { kind: 'workspace_export' } })
    expect(requested.toSorted()).toEqual([`/files/${manifestId}`, `/files/${fileId}`, `/files/${scriptId}`].toSorted())
    // 同一版本再次发送直接用已校验的缓存，不再逐个重下文件。
    expect((await freezeAgentSkills([record], '/示例 Skill', download)).versions).toEqual(frozen.versions)
    expect(requested).toHaveLength(3)
    tamper = true
    const other = { ...record, payload: { ...record.payload, key: 'other-skill' } }
    await expect(freezeAgentSkills([other], '/示例 Skill', download)).rejects.toThrow('文件校验失败')
  })
})

test('MCP 自动发现：只声明已启用且可用的工具，大服务按需加载，调用仍需审批', async () => {
  const records: StoredRecord[] = ['custom', 'mcp-github', 'large', 'offline', 'disabled'].map(localId => ({ entity: 'user_settings', id: localId,
    key: `user_settings:${localId}`, deleted: false, payload: { kind: 'mcp_servers', key: localId,
      value: { localId, name: localId, enabled: localId !== 'disabled', endpoint: localId === 'mcp-github' ? 'https://api.githubcopilot.com/mcp/x/all' : `https://example.com/${localId}`,
        transport: localId === 'custom' ? 'SSE' : 'HTTP', headers: [['Authorization', 'Bearer synthetic-header']],
        ...(localId === 'mcp-github' ? { oauthCredential: 'synthetic-oauth' } : {}) } },
  }))
  const inputs: ({ url: string } & Record<string, unknown>)[] = []
  await withHttp(async (req, response) => {
    if (req.method !== 'POST' || req.url !== `${agentPath}/mcp-tools` || req.headers.authorization !== 'Bearer test-token') { response.writeHead(403).end(); return }
    const chunks: Buffer[] = []
    for await (const chunk of req) chunks.push(Buffer.from(chunk))
    const input = JSON.parse(Buffer.concat(chunks).toString('utf8'))
    inputs.push(input)
    if (input.url.endsWith('/offline')) { response.writeHead(503).end(); return }
    const tool = { name: 'read.note', description: '读取说明', inputSchema: { type: 'object' } }
    response.end(JSON.stringify({ tools: input.url.endsWith('/large') ? Array.from({ length: 25 }, (_, index) => ({ ...tool, name: `read.${index}` })) : [tool] }))
  }, async () => {
    const signal = new AbortController().signal
    const { tools, guide } = await freezeCloudMcp(auth, session.user.id, records, signal, async value => value)
    expect(tools).toHaveLength(28)
    expect(new Set(tools.map(tool => tool.name)).size).toBe(tools.length)
    expect(tools.filter(tool => tool.binding.kind === 'mcp' && !tool.deferred).map(tool => [tool.approval, tool.replay, tool.binding.remoteName]))
      .toEqual(Array(2).fill(['always', 'never', 'read.note']))
    expect(tools.filter(tool => tool.deferred)).toHaveLength(25)
    expect(tools.at(-1)).toMatchObject({ name: 'tool_search', binding: { kind: 'discovery' }, approval: 'never' })
    expect(guide).toContain('"name":"large","count":25')
    expect(inputs).toHaveLength(4)
    expect(inputs.some(item => item.url.endsWith('/disabled'))).toBe(false)
    expect(inputs).toContainEqual({ url: 'https://example.com/custom', transport: 'sse', headers: { Authorization: 'Bearer synthetic-header' } })
    expect(inputs).toContainEqual({ url: 'https://api.githubcopilot.com/mcp/x/all', transport: 'streamable_http', headers: {}, oauth: { provider: 'github', localId: 'mcp-github' } })
    expect(JSON.stringify([tools, inputs])).not.toContain('synthetic-oauth')
    const unavailable = await freezeCloudMcp(auth, session.user.id, records.slice(3), signal, async value => value)
    expect(unavailable).toEqual({ tools: [], guide: '' })
    expect(cloudChatMode(false, { mcpEnabled: true }, records, '普通对话')).toBe('model')
    expect(cloudChatMode(false, { mcpEnabled: false, computerId: 'old-target' }, records, '使用已开启的工具', tools.length > 0)).toBe('tools')
    expect(cloudChatMode(false, { agentEnabled: true }, records, '', true)).toBe('computer')
    expect(cloudChatMode(true, {}, records, '', true)).toBe('model')
  })
})

test('MCP 兼容对象请求头、下划线头名、自定义端口及省略 type 的 tool inputSchema', async () => {
  const records: StoredRecord[] = [{
    entity: 'user_settings',
    id: 'compat-mcp',
    key: 'user_settings:compat-mcp',
    deleted: false,
    payload: {
      kind: 'mcp_servers',
      key: 'compat-mcp',
      value: {
        localId: 'compat-mcp',
        name: 'Context7 Custom',
        enabled: true,
        endpoint: 'https://mcp.example.com:8443/mcp',
        transport: 'HTTP',
        headers: { CONTEXT7_API_KEY: 'ctx-key', Authorization: 'Bearer tok-123' },
      },
    },
  }]
  const seen: JsonObject[] = []
  await withHttp(async (req, response) => {
    if (req.method !== 'POST' || req.url !== `${agentPath}/mcp-tools`) { response.writeHead(404).end(); return }
    const chunks: Buffer[] = []
    for await (const chunk of req) chunks.push(Buffer.from(chunk))
    seen.push(JSON.parse(Buffer.concat(chunks).toString('utf8')) as JsonObject)
    response.setHeader('Content-Type', 'application/json')
    response.end(JSON.stringify({
      tools: [
        { name: 'ping', description: '无参探测', inputSchema: {} },
        { name: 'query-docs', description: '查询文档', inputSchema: { properties: { q: { type: 'string' } } } },
      ],
    }))
  }, async () => {
    const signal = new AbortController().signal
    const { tools } = await freezeCloudMcp(auth, session.user.id, records, signal, async value => value, 2_000)
    expect(seen).toHaveLength(1)
    expect(seen[0]).toEqual({
      url: 'https://mcp.example.com:8443/mcp',
      transport: 'streamable_http',
      headers: { CONTEXT7_API_KEY: 'ctx-key', Authorization: 'Bearer tok-123' },
    })
    expect(tools).toHaveLength(2)
    expect(tools[0]?.parameters).toEqual({ type: 'object', properties: {} })
    expect(tools[1]?.parameters).toEqual({ type: 'object', properties: { q: { type: 'string' } } })
    expect(getMcpDiscoveryStatus(session.user.id, 'compat-mcp')?.ok).toBe(true)
    expect(extractMcpApiKey({ Authorization: 'Bearer tok-123' })).toEqual({ apiKey: 'tok-123', hasEncryptedHeaders: false })
  })
})
