import { loadSkillManifest, type SkillEntry, type SkillPart } from './cloud-agent-skills'
import { digest } from './crypto'
import { uploadBytes, uploadChunkSize } from './resources'
import type { SyncClient } from './sync'
import { isObject } from './sync-core'
import type { AuthSession, JsonObject } from './types'

/**
 * 技能包的解析、打包与上传。格式与安卓 SkillPackageValidator / SyncResourceSynchronizer 相同，
 * 网页创建或导入的技能，手机同步后可以直接校验并使用。
 */

type Bytes = Uint8Array<ArrayBuffer>
export interface SkillFile { path: string; bytes: Bytes }
export interface SkillSource { sourceType: 'USER_CREATED' | 'LOCAL_IMPORT' | 'REMOTE'; packageId?: string; sourceRepository?: string; repositoryPath?: string }
export interface GithubSkill { source: string; commit: string; root: string; name: string; files: { path: string; repositoryPath: string; size: number }[] }

const MiB = 1024 * 1024
/** 云端任务每轮最多加载 16 MiB 技能文本；网页安装沿用同一上限，避免装上却用不了。 */
const MAX_BYTES = 16 * MiB
const MAX_FILES = 1000
const TEXT_EXTENSIONS = new Set(('md txt json yaml yml toml xml csv tsv kt kts java js ts tsx jsx py rb sh ps1 html css sql ini cfg conf properties').split(' '))
const isTextPath = (path: string): boolean => TEXT_EXTENSIONS.has(/\.([^./]+)$/.exec(path)?.[1].toLowerCase() ?? '')

/** 相对路径白名单；压缩包和仓库内容都不可信，不能逃逸出技能目录。 */
function assertSafePath(path: string): void {
  if (!path || path.length > 1024 || /[\\:\u0000-\u001f]/.test(path) || path.split('/').some(part => !part || part === '.' || part === '..')) throw new Error('技能包含无效的文件路径')
}

/** 与安卓 parseSkillFrontmatter 一致的最小 YAML 头解析。 */
export function parseSkillFrontmatter(markdown: string): Record<string, string> {
  const lines = markdown.split(/\r?\n/)
  if (lines[0]?.trim() !== '---') return {}
  const end = lines.findIndex((line, index) => index > 0 && line.trim() === '---')
  if (end < 0) return {}
  const result: Record<string, string> = {}
  let active = ''
  for (const line of lines.slice(1, end)) {
    const separator = line.indexOf(':')
    if (separator > 0 && !/^\s/.test(line)) {
      active = line.slice(0, separator).trim()
      const value = line.slice(separator + 1).trim().replace(/^["']+|["']+$/g, '')
      result[active] = value === '>' || value === '|' ? '' : value
    } else if (active && line.trim()) {
      result[active] = [result[active], line.trim()].filter(Boolean).join(' ')
    }
  }
  return result
}

/** 创建技能时的 SKILL.md；名称和描述压成单行，避免破坏文件头。 */
export function composeSkillMarkdown(name: string, description: string, rules: string): string {
  const line = (value: string) => value.replace(/\s+/g, ' ').trim()
  return `---\nname: ${line(name)}\ndescription: ${line(description)}\n---\n\n${rules.trim()}\n`
}

/** 版本哈希：按路径排序后依次写入「路径 NUL 文件哈希 NUL」。 */
async function treeHash(entries: Pick<SkillEntry, 'path' | 'sha256'>[]): Promise<string> {
  const sorted = [...entries].sort((a, b) => (a.path < b.path ? -1 : a.path > b.path ? 1 : 0))
  return digest(new TextEncoder().encode(sorted.map(entry => `${entry.path}\0${entry.sha256}\0`).join('')))
}

export async function describeSkill(files: SkillFile[], fallbackName: string): Promise<{ name: string; description: string; invocationMode: 'AUTO' | 'MANUAL_ONLY'; contentHash: string }> {
  files.forEach(file => assertSafePath(file.path))
  if (files.length > MAX_FILES || files.reduce((sum, file) => sum + file.bytes.length, 0) > MAX_BYTES) throw new Error('技能超过 1000 个文件或 16 MiB 上限')
  if (new Set(files.map(file => file.path)).size !== files.length) throw new Error('技能包含重复的文件路径')
  for (const file of files) if (isTextPath(file.path)) {
    if (file.bytes.length > 8 * MiB) throw new Error(`文本文件 ${file.path} 超过 8 MiB`)
    // 云端任务严格按 UTF-8 读取；现在不拦，装上后每次对话都会失败。
    try { new TextDecoder('utf-8', { fatal: true }).decode(file.bytes) } catch { throw new Error(`${file.path} 不是 UTF-8 编码，请转换后再添加`) }
  }
  const main = files.find(file => file.path === 'SKILL.md')
  if (!main?.bytes.length) throw new Error('技能根目录缺少 SKILL.md')
  const markdown = new TextDecoder().decode(main.bytes)
  const head = parseSkillFrontmatter(markdown)
  return {
    name: head.name?.trim() || fallbackName,
    description: head.description?.trim() || /^# (.+)$/m.exec(markdown)?.[1].trim() || '用户添加的 Skill',
    invocationMode: head['disable-model-invocation']?.toLowerCase() === 'true' ? 'MANUAL_ONLY' : 'AUTO',
    contentHash: await treeHash(await Promise.all(files.map(async file => ({ path: file.path, sha256: await digest(file.bytes) })))),
  }
}

/** 有限并发执行，避免几十个文件同时占满连接。 */
async function mapLimit<T, R>(items: T[], limit: number, work: (item: T) => Promise<R>): Promise<R[]> {
  const results = new Array<R>(items.length)
  let next = 0
  await Promise.all(Array.from({ length: Math.min(limit, items.length) }, async () => {
    while (next < items.length) {
      const index = next++
      results[index] = await work(items[index])
    }
  }))
  return results
}

const partJson = (part: SkillPart): JsonObject => ({ file_id: part.fileId, size: part.size, sha256: part.sha256, mime: 'application/octet-stream' })

/** 上传新文件并生成同步字段；kept 是编辑时沿用的旧文件，不重复上传。 */
export async function uploadSkillVersion(client: SyncClient, session: AuthSession, files: SkillFile[], kept: SkillEntry[], refreshSession?: () => Promise<AuthSession>): Promise<JsonObject> {
  const chunkSize = await uploadChunkSize(client, session, refreshSession)
  // 服务器每个账号只允许 2 个并发上传（还要留给附件同步），这里逐个上传；相同内容只传一次。
  const uploaded: SkillEntry[] = [], sent = new Map<string, SkillPart[]>()
  for (const file of files) {
    const sha256 = await digest(file.bytes)
    let parts = sent.get(sha256)
    if (!parts) {
      parts = []
      for (let offset = 0; offset < file.bytes.length; offset += chunkSize) parts.push(await uploadBytes(client, session, file.bytes.slice(offset, offset + chunkSize), 'application/octet-stream', refreshSession))
      sent.set(sha256, parts)
    }
    uploaded.push({ path: file.path, size: file.bytes.length, sha256, text: isTextPath(file.path), parts })
  }
  const entries = [...kept, ...uploaded].sort((a, b) => (a.path < b.path ? -1 : a.path > b.path ? 1 : 0))
  const manifest = new TextEncoder().encode(JSON.stringify(entries.map(entry => ({
    path: entry.path, size: entry.size, sha256: entry.sha256, text: entry.text, chunks: entry.parts.map(partJson),
  }))))
  const manifestRef = await uploadBytes(client, session, manifest, 'application/octet-stream', refreshSession)
  const fileRefs = [...new Set([...entries.flatMap(entry => entry.parts.map(part => part.fileId)), manifestRef.fileId])]
  if (fileRefs.length > 1024) throw new Error('技能文件数超过服务器上限')
  return { contentHash: await treeHash(entries), manifestRef: partJson(manifestRef), fileRefs }
}

/** 读取已同步技能的清单和 SKILL.md，供详情展示与编辑。 */
export async function readSkillVersion(settings: JsonObject, name: string, download: (part: SkillPart) => Promise<Bytes>): Promise<{ entries: SkillEntry[]; markdown: string }> {
  if (!Array.isArray(settings.fileManifest) && !isObject(settings.manifestRef)) throw new Error('技能文件还没有同步，请在安装它的设备上同步后重试')
  const entries = await loadSkillManifest(settings, name, download)
  const main = entries.find(entry => entry.path === 'SKILL.md')!
  const chunks = await Promise.all(main.parts.map(download))
  const bytes = new Uint8Array(await new Blob(chunks).arrayBuffer())
  if (await digest(bytes) !== main.sha256) throw new Error('技能文件校验失败')
  return { entries, markdown: new TextDecoder().decode(bytes) }
}

/** 解压 ZIP（仅存储与 deflate）。按中央目录读取，并在解压过程中限制总大小，防止压缩炸弹。 */
export async function unzip(bytes: Bytes): Promise<SkillFile[]> {
  const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength)
  let end = bytes.length - 22
  while (end >= 0 && end >= bytes.length - 65_557 && view.getUint32(end, true) !== 0x06054b50) end--
  if (end < 0 || view.getUint32(end, true) !== 0x06054b50) throw new Error('不是有效的 ZIP 文件')
  const count = view.getUint16(end + 10, true)
  let offset = view.getUint32(end + 16, true), total = 0
  if (count > MAX_FILES * 4) throw new Error('ZIP 文件数量过多')
  const files: SkillFile[] = []
  for (let index = 0; index < count; index++) {
    if (offset + 46 > bytes.length || view.getUint32(offset, true) !== 0x02014b50) throw new Error('ZIP 目录已损坏')
    const flags = view.getUint16(offset + 8, true), method = view.getUint16(offset + 10, true), packed = view.getUint32(offset + 20, true)
    const nameLength = view.getUint16(offset + 28, true), local = view.getUint32(offset + 42, true)
    const path = new TextDecoder().decode(bytes.subarray(offset + 46, offset + 46 + nameLength))
    offset += 46 + nameLength + view.getUint16(offset + 30, true) + view.getUint16(offset + 32, true)
    if (path.endsWith('/') || path.startsWith('__MACOSX/') || path.endsWith('.DS_Store')) continue
    assertSafePath(path)
    if (flags & 1) throw new Error('不支持加密的 ZIP 文件')
    if (method !== 0 && method !== 8) throw new Error('ZIP 使用了不支持的压缩方式')
    if (local + 30 > bytes.length || view.getUint32(local, true) !== 0x04034b50) throw new Error('ZIP 内容已损坏')
    const start = local + 30 + view.getUint16(local + 26, true) + view.getUint16(local + 28, true)
    if (start + packed > bytes.length) throw new Error('ZIP 内容已损坏')
    const source = new Blob([bytes.slice(start, start + packed)]).stream()
    const reader = (method === 8 ? source.pipeThrough(new DecompressionStream('deflate-raw')) : source).getReader()
    const chunks: Bytes[] = []
    for (;;) {
      const { value, done } = await reader.read()
      if (done) break
      total += value.length
      if (total > MAX_BYTES) { await reader.cancel().catch(() => undefined); throw new Error('ZIP 解压后超过 16 MiB 上限') }
      chunks.push(value as Bytes)
    }
    files.push({ path, bytes: new Uint8Array(await new Blob(chunks).arrayBuffer()) })
  }
  return files
}

/** 本地导入：Markdown 直接作为 SKILL.md；ZIP 以最浅一层 SKILL.md 所在目录为技能根目录。 */
export async function readSkillUpload(file: File): Promise<SkillFile[]> {
  if (file.size > 64 * MiB) throw new Error('技能文件过大')
  const bytes = new Uint8Array(await file.arrayBuffer())
  if (!/\.zip$/i.test(file.name)) return [{ path: 'SKILL.md', bytes }]
  const files = await unzip(bytes)
  const main = files.filter(item => item.path === 'SKILL.md' || item.path.endsWith('/SKILL.md')).sort((a, b) => a.path.split('/').length - b.path.split('/').length)[0]
  if (!main) throw new Error('压缩包里没有 SKILL.md')
  const root = main.path.slice(0, -'SKILL.md'.length)
  return files.filter(item => item.path.startsWith(root)).map(item => ({ ...item, path: item.path.slice(root.length) }))
}

const IGNORED_ROOTS = new Set('.git .github node_modules build dist references templates assets scripts examples example test tests'.split(' '))
const rootPreference = (root: string): number => (root === 'skills' || root.startsWith('skills/') ? 0 : root.startsWith('.') ? 2 : 1)

/** 从仓库文件列表找出独立技能；规则与安卓 SkillCatalogClient 相同：排除示例目录，同名副本优先标准 skills/ 路径。 */
export function discoverSkillRoots(paths: string[]): string[] {
  const roots = [...new Set(paths.filter(path => path === 'SKILL.md' || path.endsWith('/SKILL.md')).map(path => path.slice(0, -'SKILL.md'.length).replace(/\/$/, '')))]
    .filter(root => !root.split('/').some(part => IGNORED_ROOTS.has(part.toLowerCase())))
  const best = new Map<string, string>()
  for (const root of roots) {
    const name = root.split('/').at(-1)!.toLowerCase(), current = best.get(name)
    if (current === undefined || rootPreference(root) - rootPreference(current) < 0 || (rootPreference(root) === rootPreference(current) && root.length < current.length)) best.set(name, root)
  }
  return [...best.values()].sort()
}

function belongsTo(path: string, root: string, roots: string[]): boolean {
  if (!root) {
    if (path === 'SKILL.md') return true
    if (!['scripts', 'references', 'templates', 'assets'].includes(path.split('/')[0].toLowerCase())) return false
  } else if (!path.startsWith(`${root}/`)) return false
  return !roots.some(other => other !== root && other.length > root.length && path.startsWith(`${other}/`))
}

export function parseGithubSource(input: string): string {
  const match = /^(?:https?:\/\/(?:www\.)?github\.com\/)?([A-Za-z0-9_.-]+)\/([A-Za-z0-9_.-]+?)(?:\.git)?(?:[/?#].*)?$/.exec(input.trim())
  if (!match) throw new Error('请输入 GitHub 仓库，例如 vercel-labs/agent-skills')
  return `${match[1]}/${match[2]}`
}

async function githubJson(path: string): Promise<JsonObject> {
  const response = await fetch(`https://api.github.com/repos/${path}`, { headers: { Accept: 'application/vnd.github+json' }, credentials: 'omit', signal: AbortSignal.timeout(20_000) })
  if (response.status === 404) throw new Error('没有找到这个公开仓库')
  if (response.status === 403 || response.status === 429) throw new Error('GitHub 访问次数已达上限，请稍后再试')
  if (!response.ok) throw new Error(`读取 GitHub 仓库失败（HTTP ${response.status}）`)
  const body: unknown = await response.json()
  if (!isObject(body)) throw new Error('GitHub 返回内容无效')
  return body
}

/** 列出仓库内的技能，固定到当前提交，安装的内容与看到的一致。 */
export async function listGithubSkills(input: string): Promise<GithubSkill[]> {
  const source = parseGithubSource(input)
  const commit = String((await githubJson(`${source}/commits/HEAD`)).sha ?? '')
  if (!/^[0-9a-f]{40,64}$/.test(commit)) throw new Error('GitHub 返回内容无效')
  const tree = await githubJson(`${source}/git/trees/${commit}?recursive=1`)
  if (tree.truncated === true || !Array.isArray(tree.tree)) throw new Error('仓库文件过多，GitHub 未返回完整列表')
  const blobs = tree.tree.filter(isObject).filter(item => item.type === 'blob' && typeof item.path === 'string').map(item => ({ path: String(item.path), size: Number(item.size ?? 0) }))
  const roots = discoverSkillRoots(blobs.map(item => item.path))
  if (!roots.length) throw new Error('仓库里没有找到有效的 SKILL.md')
  return roots.map(root => ({
    source, commit, root, name: root.split('/').at(-1) || source.split('/')[1],
    files: blobs.filter(item => belongsTo(item.path, root, roots)).map(item => ({ path: root ? item.path.slice(root.length + 1) : item.path, repositoryPath: item.path, size: item.size })),
  }))
}

export async function downloadGithubSkill(skill: GithubSkill): Promise<SkillFile[]> {
  if (skill.files.length > MAX_FILES || skill.files.reduce((sum, file) => sum + file.size, 0) > MAX_BYTES) throw new Error('技能超过 1000 个文件或 16 MiB 上限')
  return mapLimit(skill.files, 6, async file => {
    const response = await fetch(`https://raw.githubusercontent.com/${skill.source}/${skill.commit}/${file.repositoryPath.split('/').map(encodeURIComponent).join('/')}`, { credentials: 'omit', signal: AbortSignal.timeout(60_000) })
    if (!response.ok) throw new Error(`下载 ${file.path} 失败（HTTP ${response.status}）`)
    return { path: file.path, bytes: new Uint8Array(await response.arrayBuffer()) }
  })
}
