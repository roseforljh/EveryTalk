import type { CloudAgentTool } from './cloud-agent-input'
import type { ModelAttachment } from './model'
import { isObject } from './sync-core'
import type { JsonObject } from './types'

const string = { type: 'string' }, integer = { type: 'integer' }
const worker = { worker_name: string }, script = { ...worker, script: string }
const db = { database_id: string }, sql = { ...db, sql: string }
const namespace = { namespace_id: string }, kv = { ...namespace, key: string }
const bucket = { bucket: string }, object = { ...bucket, key: string }, queue = { queue_id: string }
const cursor = { cursor: string, limit: integer }
// 写操作和可能写入的 D1 查询不自动重放。审批的最终判定由服务端按操作和参数执行。
const operations: [string, string, JsonObject, string[], boolean?][] = [
  ['worker_list', '列出当前账号的 Workers', { page: integer, per_page: integer }, []],
  ['worker_read', '读取 Worker 源码', worker, ['worker_name']],
  ['worker_create', '创建 Worker', script, ['worker_name', 'script'], true],
  ['worker_update', '更新 Worker 源码', script, ['worker_name', 'script'], true],
  ['worker_deploy', '部署 Worker；未提供 script 时从本轮附件部署', { ...script, workspace_path: string }, ['worker_name'], true],
  ['worker_status', '查看 Worker 设置和部署状态', worker, ['worker_name']],
  ['worker_logs', '查看 Worker 日志会话摘要', worker, ['worker_name']],
  ['worker_health', '检查 Worker HTTPS 地址的状态', { url: string }, ['url']],
  ['worker_delete', '删除 Worker', worker, ['worker_name'], true],
  ['d1_list', '列出 D1 数据库', {}, []],
  ['d1_schema', '查看 D1 数据库结构', db, ['database_id']],
  ['d1_query', '执行 D1 查询', sql, ['database_id', 'sql'], true],
  ['d1_migration', '执行 D1 迁移', sql, ['database_id', 'sql'], true],
  ['kv_list_namespaces', '列出 KV 命名空间', {}, []],
  ['kv_list_keys', '列出 KV 键', { ...namespace, ...cursor }, ['namespace_id']],
  ['kv_get', '读取 KV 值', kv, ['namespace_id', 'key']],
  ['kv_put', '写入 KV 值', { ...kv, value: string }, ['namespace_id', 'key', 'value'], true],
  ['kv_delete', '删除 KV 键', kv, ['namespace_id', 'key'], true],
  ['r2_list_buckets', '列出 R2 桶', {}, []],
  ['r2_list_objects', '列出 R2 对象', { ...bucket, cursor: string, per_page: integer }, ['bucket']],
  ['r2_get_metadata', '读取 R2 对象元数据', object, ['bucket', 'key']],
  ['r2_upload', '将本轮指定文件上传到 R2；path 为对话中列出的文件名', { ...object, path: string }, ['bucket', 'key', 'path'], true],
  ['r2_delete', '删除 R2 对象', object, ['bucket', 'key'], true],
  ['durable_objects_list', '列出 Durable Objects 命名空间', {}, []],
  ['durable_objects_list_objects', '列出 Durable Objects 实例', { ...namespace, ...cursor }, ['namespace_id']],
  ['queues_list', '列出队列', {}, []],
  ['queues_get', '查看队列设置', queue, ['queue_id']],
  ['queues_metrics', '查看队列指标', queue, ['queue_id']],
  ['queues_peek', '查看队列摘要，不租赁、不删除消息', { ...queue, batch_size: integer }, ['queue_id']],
  ['queues_create', '创建队列', { name: string }, ['name'], true],
  ['queues_delete', '删除队列', queue, ['queue_id'], true],
  ['cron_list', '查看定时触发器', worker, ['worker_name']],
  ['cron_update', '修改定时触发器', { ...worker, schedules: { type: 'array', items: string } }, ['worker_name', 'schedules'], true],
]

const stringList = (value: unknown): string[] => {
  const list: unknown = typeof value === 'string' ? JSON.parse(value) : null
  if (!Array.isArray(list) || !list.length || list.length > 256 || list.some(item => typeof item !== 'string' || !item || item.length > 128 || item.includes('\u0000'))) throw new Error()
  return list as string[]
}

/** 只冻结所选账号和权限范围；访问／刷新令牌始终由后端从同一账号的同步记录读取。 */
export function cloudflareAgentTools(computers: { id: string; value: JsonObject }[], workspaceId: string): CloudAgentTool[] {
  if (!computers.length) return []
  const targets = Object.fromEntries(computers.map(({ id, value }) => {
    try {
      const bundle = value.providerCredential
      if (value.provider !== 'CLOUDFLARE' || !isObject(bundle) || !isObject(bundle.config) || !isObject(bundle.authorization) ||
          bundle.authorization.revoked !== false || bundle.config.authorizationId !== bundle.authorization.authorizationId ||
          typeof bundle.config.accountId !== 'string' || !/^[a-z0-9_-]{1,128}$/i.test(bundle.config.accountId)) throw new Error()
      return [id, { accountId: bundle.config.accountId, workspaceId, permissionMode: 'MANUAL',
        scopes: stringList(bundle.authorization.grantedScopesJson), capabilities: stringList(bundle.config.capabilitiesJson) }]
    } catch { throw new Error(`Cloudflare 电脑「${value.displayName || id}」缺少有效同步授权，请在 Android 重新授权并同步`) }
  }))
  const computer_id = { type: 'string', enum: Object.keys(targets) }
  return operations.map(([operation, description, properties, required, writes]): CloudAgentTool => ({
    name: `computer_${operation}`, description, binding: { kind: 'cloudflare', targets },
    parameters: { type: 'object', properties: { computer_id, ...properties }, required: computers.length > 1 ? ['computer_id', ...required] : required },
    approval: writes ? 'always' : 'never', replay: writes ? 'never' : 'safe',
  }))
}

/** 云端没有访问手机目录的权限，只冻结此次发送的文件；同名文件拒绝覆盖。 */
export function cloudflareWorkspace(attachments: ModelAttachment[]): Record<string, string> {
  const entries = new Map<string, string>()
  for (const { name, dataUrl } of attachments) {
    const path = name || 'attachment'
    if (!/^[^/\\:\u0000-\u001f]{1,255}$/.test(path) || /^\.{1,2}$|^\.env(?:\.|$)|\.(pem|key|p12)$/i.test(path)) throw new Error('Cloudflare 文件名无效或可能包含凭据')
    if (entries.has(path)) throw new Error(`Cloudflare 附件不能重名：${path}`)
    entries.set(path, dataUrl.slice(dataUrl.indexOf(',') + 1))
  }
  return Object.fromEntries(entries)
}
