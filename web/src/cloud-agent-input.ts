import { selectAgentSkills, type AgentSkillVersion } from './cloud-agent-skills'
import { unbase64 } from './crypto'
import { modelCapabilities } from './model-capabilities'
import { modelRequest, withNativeWebSearch, type ModelAttachment } from './model'
import { messageApiText } from './message-segments'
import { isObject } from './sync-core'
import type { JsonObject, StoredRecord, SyncState } from './types'
import type { ModelTools } from './model-tools'

const text = (value: unknown) => typeof value === 'string' ? value : ''
const protocolApis = { openai: 'openai-completions', responses: 'openai-responses', anthropic: 'anthropic-messages', gemini: 'google-generative-ai' }

/** 解码 Android DataOutputStream v1 凭据；只给本轮加密任务，不写回同步。 */
export function decodeSshCredential(encoded: string): JsonObject {
  let bytes: Uint8Array<ArrayBuffer>
  try {
    if (encoded.length > 100_000) throw new Error()
    bytes = unbase64(encoded)
  } catch { throw new Error('SSH 凭据编码无效，请在 Android 重新保存后同步') }
  const view = new DataView(bytes.buffer)
  let offset = 5
  const field = (nullable = false): string | undefined => {
    const size = view.getInt32(offset)
    offset += 4
    if (nullable && size === -1) return
    if (size < 0 || size > bytes.length - offset) throw new Error()
    const value = new TextDecoder('utf-8', { fatal: true, ignoreBOM: true }).decode(bytes.subarray(offset, offset + size))
    offset += size
    return value
  }
  try {
    if (view.getInt32(0) !== 1) throw new Error()
    const kind = view.getUint8(4), material = field()
    if (!material || (kind !== 1 && kind !== 2)) throw new Error()
    const passphrase = kind === 2 ? field(true) : undefined
    if (offset !== bytes.length) throw new Error()
    return kind === 1 ? { password: material } : { privateKey: material, ...(passphrase !== undefined ? { passphrase } : {}) }
  } catch { throw new Error('SSH 凭据格式无效，请在 Android 重新保存后同步') }
  finally { bytes.fill(0) }
}

export type CloudAgentTool = { name: string; description: string; parameters: JsonObject; binding: JsonObject; approval: 'always' | 'never'; replay: 'safe' | 'never'; deferred?: true }
const string = { type: 'string' }, integer = { type: 'integer' }, boolean = { type: 'boolean' }
function tool(name: string, description: string, binding: JsonObject, properties: JsonObject, required: string[] = [], gated = false): CloudAgentTool {
  return { name, description, binding, parameters: { type: 'object', properties, required }, approval: gated ? 'always' : 'never', replay: gated ? 'never' : 'safe' }
}

/** 只有已发现的 MCP 或可用 Skill 才改变普通聊天路由；旧会话开关不再参与。 */
export function cloudChatMode(image: boolean, options: JsonObject, records: StoredRecord[], userText: string, mcpReady = false): 'model' | 'tools' | 'computer' {
  if (image) return 'model'
  if (options.agentEnabled === true) return 'computer'
  return mcpReady || selectAgentSkills(records, userText).length ? 'tools' : 'model'
}

/** 按已选账号记录冻结目标；不信任指纹占位符，也不把凭据放入模型可见参数。 */
export function sshAgentTools(computers: { id: string; value: JsonObject }[]): CloudAgentTool[] {
  const targets = Object.fromEntries(computers.map(({ id, value }) => {
    if (value.provider !== 'SSH' || value.runMode === 'CONTAINER' || value.allowPrivateNetwork === true) throw new Error('当前网页 Agent 只支持已同步的公网 SSH 直连服务器')
    const hostKey = isObject(value.sshTrust) ? text(value.sshTrust.blob) : ''
    const host = text(value.host), port = value.port, username = text(value.username)
    if (!hostKey || !text(value.sshCredential) || !host || !username || typeof port !== 'number' || !Number.isInteger(port) || port < 1 || port > 65535) {
      throw new Error(`服务器「${text(value.displayName) || id}」缺少有效连接资料；请在 Android 验证主机并同步凭据`)
    }
    return [id, { ...decodeSshCredential(text(value.sshCredential)), host, port, username, hostKey, workspace: '~' }]
  }))
  if (!computers.length) throw new Error('请先选择云端任务的服务器')
  const targetChoice = { type: 'string', enum: Object.keys(targets) }
  const ssh = (name: string, description: string, properties: JsonObject, required: string[], gated = true) => tool(name, description,
    { kind: 'ssh', operation: name, targets }, { computer_id: targetChoice, ...properties }, computers.length > 1 ? ['computer_id', ...required] : required, gated)
  return [
    ssh('read_file', '读取所选服务器的文件，按字节分页。', { path: string, offset: integer, limit: integer, encoding: { enum: ['utf8', 'base64'] } }, ['path'], false),
    ssh('download', '将所选服务器的文件保存为会话附件。', { source_path: string, suggested_name: string }, ['source_path'], false),
    ssh('exec', '在所选服务器执行命令。默认工作目录为登录用户的主目录。', { command: string, cwd: string, timeout_ms: integer, secret_names: { type: 'array', items: string } }, ['command']),
    ssh('write_file', '写入或追加所选服务器的文件。', { path: string, content: string, mode: { enum: ['overwrite', 'append'] }, encoding: { enum: ['utf8', 'base64'] }, create_parents: boolean }, ['path', 'content']),
    ssh('edit', '将文件中唯一匹配的原文替换为新内容。', { path: string, edits: { type: 'array', items: { type: 'object', properties: { oldText: string, newText: string }, required: ['oldText', 'newText'] } } }, ['path', 'edits']),
    ssh('upload', '将本轮附件或下载产物写入所选服务器。', { attachment_id: string, destination_path: string, overwrite: boolean }, ['attachment_id', 'destination_path']),
    ssh('terminal', '管理所选服务器上的交互终端。', { action: { enum: ['open', 'read', 'write', 'close'] }, terminal_id: string, input: string, cursor: integer, cwd: string }, ['action']),
    ssh('open_port', '为已经监听的服务申请预览地址。', { port: integer, protocol: { enum: ['http', 'https'] }, visibility: { enum: ['private', 'public'] }, expires_in_seconds: integer }, ['port']),
    tool('request_protected_secret', '向用户申请凭据，不要在对话中索取凭据正文。', { kind: 'secret', skills: [], targets },
      { name: string, reason: string, scope: { enum: ['SERVER_ENV', 'WORKSPACE', 'SSH', 'SUDO'] }, path: string, target_id: targetChoice }, ['name', 'reason']),
  ]
}

/** 只注册带完整版本校验的 Skill；密钥由后端受保护接口处理。 */
export function skillAgentTools(versions: AgentSkillVersion[]): CloudAgentTool[] {
  if (!versions.length) return []
  const identity = { skill_id: string, content_hash: string }
  // 脚本和同包文本按已校验的内容版本隔离，沙箱不会访问宿主机，也不会持久化到电脑。
  const files = Object.fromEntries(versions.filter(version => Object.keys(version.files).some(path => /^scripts\/.*\.sh$/i.test(path)))
    .flatMap(version => Object.entries(version.files).map(([path, content]) => [`skills/${version.contentHash}/${path}`, content])))
  if (Object.keys(files).length > 500 || Object.keys(files).some(path => path.length > 512 || path.split('/').length > 20)) {
    throw new Error('Skill 沙箱文件超出路径或数量上限，请停用不需要的 Skill')
  }
  const sandbox = Object.keys(files).length ? [
    tool('local_bash', '在本轮内存沙箱处理 Skill 文本文件。先读取 Skill 清单；用 source ./skills/<content_hash>/scripts/<文件名>.sh 运行受支持的 Shell 脚本。不得联网、访问宿主机或运行二进制。',
      { kind: 'bash', files }, { command: string, cwd: string, timeout_ms: integer, max_output_chars: integer }, ['command']),
    tool('export_workspace_file', '仅当用户明确要求交付文件时，将本轮沙箱里的文件挂到回复供下载。path 为沙箱根目录下的相对路径。不会直接写本机磁盘。',
      { kind: 'workspace_export' }, { path: string }, ['path'], true),
  ] : []
  return [
    tool('load_skill', '读取本轮已授权 Skill 的说明与文件清单。', { kind: 'skills', operation: 'load_skill', versions }, identity, Object.keys(identity)),
    tool('read_skill_file', '读取本轮已授权 Skill 的文本文件。', { kind: 'skills', operation: 'read_skill_file', versions }, { ...identity, path: string }, [...Object.keys(identity), 'path']),
    tool('request_skill_secret', '向用户申请该 Skill 所需的凭据；不要在对话中索取凭据正文。', { kind: 'secret', skills: versions.map(version => version.skillId), targets: {} },
      { skill_id: { type: 'string', enum: versions.map(version => version.skillId) }, name: string, reason: string }, ['skill_id', 'name', 'reason']),
    ...sandbox,
  ]
}

/** 使用普通聊天已验证的协议与参数构造 Agent 输入，原文件由后端转换为供应商附件。 */
export function cloudAgentInput(input: {
  id: string; session: StoredRecord; lastUser: StoredRecord; assistantId: string; state: SyncState; resources: StoredRecord[];
  config: JsonObject; history: StoredRecord[]; system: string; attachments: ModelAttachment[];
  tools: CloudAgentTool[]; workspaces?: Record<string, Record<string, string>>; definitions: ModelTools['definitions']; search?: { provider: string; apiKey: string };
  memory?: boolean; nativeSearch: boolean; taskTargets: { computerId: string; displayName: string }[];
}): JsonObject {
  const { state, config, history, system, lastUser, resources } = input
  if (state.pausedEpoch !== undefined || state.epoch === undefined || state.secretsEpoch === undefined) throw new Error('完成首次账号同步后才能启动云端任务')
  let request = modelRequest(config, history, system, input.attachments)
  if (input.nativeSearch) request = withNativeWebSearch(request, config)
  const { body, protocol } = request
  const endpoint = new URL(request.target)
  if (endpoint.protocol !== 'https:' || endpoint.username || endpoint.password || endpoint.port || endpoint.hash) throw new Error('云端模型需要不含登录信息的标准 HTTPS 地址')
  const base = endpoint.origin + (protocol === 'gemini' ? endpoint.pathname.split('/models/')[0] : endpoint.pathname.replace(/\/(?:chat\/completions|responses|messages)$/, ''))
  const parameters = isObject(config.modelParameters) ? config.modelParameters : {}
  const generation = isObject(body.generationConfig) ? body.generationConfig : {}
  const thinking = isObject(generation.thinkingConfig) ? generation.thinkingConfig : {}
  const capability = modelCapabilities(config)
  const effort = text(body.reasoning_effort ?? (isObject(body.reasoning) ? body.reasoning.effort : undefined) ?? parameters.reasoningEffort).toLowerCase() || 'medium'
  const level = parameters.reasoningMode === 'DISABLED' || capability.reasoning === false || ['none', 'off'].includes(effort)
    ? 'off' : ['minimal', 'low', 'medium', 'high', 'xhigh', 'max'].includes(effort) ? effort : 'medium'
  const maxTokens = Number(body.max_tokens ?? body.max_completion_tokens ?? body.max_output_tokens ?? generation.maxOutputTokens) || 4096
  const files: Record<string, { name: string; mimeType: string; data: string }> = {}
  if (input.attachments.length > 100) throw new Error('一次云端任务最多支持 100 个附件')
  const blocksOf = (messageId: string) => input.attachments.filter(file => (file.messageId ?? lastUser.id) === messageId).flatMap(file => {
    const id = crypto.randomUUID()
    const data = file.dataUrl.slice(file.dataUrl.indexOf(',') + 1)
    files[id] = { name: file.name || 'attachment', mimeType: file.mime, data }
    const block = /^image\//i.test(file.mime) ? { type: 'image', mimeType: file.mime, data } : { type: 'text', text: `[[everytalk-file:${id}]]` }
    return [block, { type: 'text', text: `附件 ${files[id].name} 的 attachment_id: ${id}` }]
  })
  const timestamp = Date.now()
  const messages = [...(system ? [{ role: 'system', content: system, timestamp }] : []), ...history.filter(row => !row.deleted && !row.payload.isError).map(row => {
    const blocks = blocksOf(row.id)
    return { role: row.payload.sender === 'User' ? 'user' : 'assistant', timestamp: Number(row.payload.timestamp) || timestamp,
      content: blocks.length ? [{ type: 'text', text: messageApiText(row.payload) }, ...blocks] : messageApiText(row.payload) }
  })]
  const tools = [...input.tools]
  for (const definition of input.definitions) {
    const binding = definition.name === 'get_current_datetime' ? { kind: 'time' } : definition.name === 'webfetch' ? { kind: 'webfetch' } :
      definition.name === 'web_search' && input.search ? { kind: 'search', ...input.search } : definition.name === 'everytalk_memory' && input.memory ? { kind: 'memory', userText: text(lastUser.payload.text) } : undefined
    if (binding) tools.push({ ...definition, binding, approval: 'never', replay: 'safe' })
  }
  tools.push(tool('request_user_input', '需要用户补充任务信息时暂停并询问。', { kind: 'question' }, { question: string }, ['question']))
  const extraBody = protocol === 'openai' ? Object.fromEntries(Object.entries(body).filter(([key]) => !['model', 'messages', 'stream', 'max_tokens', 'max_completion_tokens'].includes(key))) :
    protocol === 'gemini' && Object.keys(thinking).length ? { generationConfig: { thinkingConfig: thinking } } : undefined
  const changes = [input.session, lastUser, ...resources].map(({ id, entity, payload, deleted }) => ({ id, entity, payload, deleted }))
  const fileRefs = [...new Map(resources.map(({ payload }) => {
    if (typeof payload.fileId !== 'string' || typeof payload.sha256 !== 'string' || !Number.isSafeInteger(payload.size) || Number(payload.size) <= 0) throw new Error('附件尚未同步完整，请稍后重试')
    return [payload.fileId, { id: payload.fileId, sha256: payload.sha256, size: payload.size }]
  })).values()]
  return { version: 1, id: input.id, sessionUuid: input.session.id, userMessageUuid: lastUser.id, assistantMessageUuid: input.assistantId,
    epoch: state.epoch, secretsEpoch: state.secretsEpoch, timestamp, timezone: Intl.DateTimeFormat().resolvedOptions().timeZone, apiKey: request.apiKey,
    model: { api: protocolApis[protocol], id: text(config.model), baseUrl: base, reasoning: level !== 'off', input: capability.input.includes('image') || input.attachments.some(item => item.mime.startsWith('image/')) ? ['text', 'image'] : ['text'],
      maxTokens, contextWindow: Number(parameters.contextLimit) || 128_000, ...(protocol === 'anthropic' ? { compat: { forceAdaptiveThinking: isObject(body.thinking) && body.thinking.type === 'adaptive' } } : {}) },
    endpoint: request.target, providerName: text(config.provider), sourceAddress: text(config.address), thinkingLevel: level, maxTokens, messages, tools,
    ...(protocol === 'gemini' && input.nativeSearch ? { nativeTools: [{ googleSearch: {} }] } : {}), ...(extraBody ? { extraBody } : {}),
    ...(Object.keys(files).length ? { files } : {}), ...(input.workspaces ? { workspaces: input.workspaces } : {}),
    taskTargets: input.taskTargets, submission: { version: 1, changes, files: fileRefs },
  }
}
