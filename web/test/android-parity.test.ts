import { describe, expect, test } from 'bun:test'
import { createElement } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { deflateRawSync } from 'node:zlib'
import { buildSandboxedPreviewPage } from '../src/CodeBlockCard'
import { freezeAgentSkills, loadSkillManifest } from '../src/cloud-agent-skills'
import { enabledCloudMcpServers } from '../src/cloud-agent-mcp'
import { normalizeGeneratedTitle } from '../src/conversation-title'
import { digest } from '../src/crypto'
import { MarkdownContent, parseMarkdownBlocks } from '../src/MarkdownContent'
import { bodySegments, messageApiText } from '../src/message-segments'
import { readSearchResults } from '../src/search'
import { mergeSettingContract, settingContractToView, settingViewToContract } from '../src/settings-contract'
import { composeSkillMarkdown, describeSkill, discoverSkillRoots, parseGithubSource, readSkillUpload, unzip, uploadSkillVersion } from '../src/skill-package'
import type { SyncClient } from '../src/sync'
import type { AuthSession, JsonObject, StoredRecord } from '../src/types'

const bytes = (text: string) => new TextEncoder().encode(text)
const envelope = (ct: string): JsonObject => ({ $enc: 1, alg: 'AES-256-GCM', keyVersion: 1, nonce: 'AAAAAAAAAAAAAAAA', ct })

describe('网页改设置不能丢失安卓同步来的字段', () => {
  const computer: JsonObject = {
    displayName: '节点', provider: 'SSH', host: 'example.com', port: 22, username: 'root', authKind: 'PRIVATE_KEY', runMode: 'DIRECT', sandboxImage: '',
    allowPrivateNetwork: false, permissionMode: 'SMART', createdAt: 1, sshCredential: envelope('a'), sudoPassword: envelope('b'), sshTrust: envelope('c'), futureField: 'keep',
  }
  const save = (patch: JsonObject) => {
    const view = { ...settingContractToView('computer_servers', 'k', computer, {}), ...patch }
    return mergeSettingContract('computer_servers', computer, settingViewToContract('computer_servers', 'k', view).value)
  }

  test('服务器改名保留全部凭据、主机信任、智能权限和未知字段', () => {
    expect(save({ name: '新名字' })).toEqual({ ...computer, displayName: '新名字' })
  })

  test('连接目标变化时旧凭据不会发往新主机', () => {
    const next = save({ host: 'other.example.com' })
    for (const name of ['sshCredential', 'sudoPassword', 'sshTrust']) expect(next).not.toHaveProperty(name)
    expect(next.futureField).toBe('keep')
  })

  test('MCP 开关保留授权；换端点丢弃授权', () => {
    const mcp: JsonObject = { localId: 'mcp-gmail', name: 'Gmail', endpoint: 'https://a.example/mcp', transport: 'HTTP', enabled: true, oauthCredential: envelope('o') }
    const toggle = (patch: JsonObject) => mergeSettingContract('mcp_configs', mcp, settingViewToContract('mcp_configs', 'k', { ...settingContractToView('mcp_configs', 'k', mcp, {}), ...patch }).value)
    expect(toggle({ enabled: false })).toEqual({ ...mcp, enabled: false })
    expect(toggle({ url: 'https://b.example/mcp' })).not.toHaveProperty('oauthCredential')
    // 只改主机、密钥留空：旧密钥信封不能跟着发往新主机；同主机换路径则保留
    const keyed: JsonObject = { ...mcp, headers: envelope('h') }
    const move = (url: string) => mergeSettingContract('mcp_configs', keyed, settingViewToContract('mcp_configs', 'k', { ...settingContractToView('mcp_configs', 'k', keyed, {}), url }).value)
    expect(move('https://b.example/mcp')).not.toHaveProperty('headers')
    expect(move('https://a.example/v2/mcp')).toHaveProperty('headers')
    // 地址里的 Key 不随说明文字明文落到本机
    expect(settingViewToContract('mcp_configs', 'k', { url: 'https://a.example/?key=SECRET', description: 'https://a.example/?key=SECRET' }).extras.description).toBe('a.example')
  })

  test('地址加密成信封的 MCP 仍算已启用', () => {
    const row = (endpoint: unknown): StoredRecord => ({ key: 'k', entity: 'user_settings', id: 'i', deleted: false, payload: { kind: 'mcp_servers', key: 'k', value: { endpoint, enabled: true } as JsonObject } })
    expect(enabledCloudMcpServers([row(envelope('u')), row('https://a.example/mcp'), row('')])).toHaveLength(2)
  })
})

describe('技能包与安卓格式一致', () => {
  const markdown = composeSkillMarkdown('demo', '说明\n第二行', '# 规则')

  test('创建的 SKILL.md 可解析出名称与单行描述', async () => {
    const skill = await describeSkill([{ path: 'SKILL.md', bytes: bytes(markdown) }], 'fallback')
    expect(skill).toMatchObject({ name: 'demo', description: '说明 第二行', invocationMode: 'AUTO' })
    // 安卓 treeHash：路径 NUL 文件哈希 NUL
    expect(skill.contentHash).toBe(await digest(bytes(`SKILL.md\0${await digest(bytes(markdown))}\0`)))
  })

  test('上传结果能被云端任务的校验流程原样读回', async () => {
    const stored = new Map<string, Uint8Array<ArrayBuffer>>()
    const client = {
      cloudJson: async (_: AuthSession, path: string) => path === '/files/quota' ? { max_file_bytes: 16 } : { status: 'upload_required', file_id: crypto.randomUUID(), upload_id: crypto.randomUUID() },
      fileRequest: async (_: AuthSession, __: string, init: RequestInit) => {
        const body = init.body as Uint8Array<ArrayBuffer>
        const sha256 = await digest(body)
        stored.set(sha256, body)
        return new Response(JSON.stringify({ sha256, size: body.length, file_id: lastId }))
      },
    }
    let lastId = ''
    const base = client.cloudJson
    client.cloudJson = async (session, path) => { const value = await base(session, path); if ('file_id' in value) lastId = value.file_id!; return value }
    // 串行上传单个文件，lastId 与回执一一对应
    const version = await uploadSkillVersion(client as unknown as SyncClient, {} as AuthSession, [{ path: 'SKILL.md', bytes: bytes(markdown) }], [])
    const entries = await loadSkillManifest(version, 'demo', async part => stored.get(part.sha256)!)
    expect(entries).toMatchObject([{ path: 'SKILL.md', text: true, size: bytes(markdown).length }])
    expect(entries[0].parts.length).toBeGreaterThan(1)
  })

  test('ZIP 导入剥掉外层目录，拒绝路径逃逸', async () => {
    const zip = (entries: [string, string][]) => {
      const locals: Buffer[] = [], centrals: Buffer[] = []
      let offset = 0
      for (const [name, text] of entries) {
        const data = deflateRawSync(Buffer.from(text)), path = Buffer.from(name)
        const local = Buffer.alloc(30); local.writeUInt32LE(0x04034b50, 0); local.writeUInt16LE(8, 8); local.writeUInt32LE(data.length, 18); local.writeUInt32LE(Buffer.byteLength(text), 22); local.writeUInt16LE(path.length, 26)
        const central = Buffer.alloc(46); central.writeUInt32LE(0x02014b50, 0); central.writeUInt16LE(8, 10); central.writeUInt32LE(data.length, 20); central.writeUInt32LE(Buffer.byteLength(text), 24); central.writeUInt16LE(path.length, 28); central.writeUInt32LE(offset, 42)
        locals.push(local, path, data); centrals.push(central, path); offset += 30 + path.length + data.length
      }
      const directory = Buffer.concat(centrals), end = Buffer.alloc(22)
      end.writeUInt32LE(0x06054b50, 0); end.writeUInt16LE(entries.length, 8); end.writeUInt16LE(entries.length, 10); end.writeUInt32LE(directory.length, 12); end.writeUInt32LE(offset, 16)
      return new Uint8Array(Buffer.concat([...locals, directory, end]))
    }
    const files = await readSkillUpload(new File([zip([['pkg/SKILL.md', markdown], ['pkg/scripts/run.sh', 'echo 1'], ['other.txt', 'x']])], 'a.zip'))
    expect(files.map(file => file.path)).toEqual(['SKILL.md', 'scripts/run.sh'])
    expect(new TextDecoder().decode(files[0].bytes)).toBe(markdown)
    await expect(unzip(zip([['../evil', 'x']]))).rejects.toThrow('无效的文件路径')
    await expect(unzip(bytes('not a zip'))).rejects.toThrow('ZIP')
  })

  test('非 UTF-8 文本在安装时拦下；已同步的坏技能不影响普通消息', async () => {
    await expect(describeSkill([{ path: 'SKILL.md', bytes: bytes(markdown) }, { path: 'a.csv', bytes: new Uint8Array([0xd6, 0xd0]) }], 'x')).rejects.toThrow('UTF-8')
    const bad: StoredRecord = { key: 'k', entity: 'user_settings', id: 'i', deleted: false, payload: { kind: 'skills', key: 'bad', value: { name: 'bad', contentHash: 'a'.repeat(64), fileManifest: [] } } }
    const load = async () => { throw new Error('不应下载') }
    expect((await freezeAgentSkills([bad], '你好', load)).versions).toEqual([])
    await expect(freezeAgentSkills([bad], '/bad 你好', load)).rejects.toThrow()
    // 带脚本且文件过多的自动技能同样跳过，不能等到生成工具时才失败
    const empty = await digest(new Uint8Array()), body = bytes('x'), sha256 = await digest(body)
    const entries = [{ path: 'SKILL.md', size: 1, sha256, text: true, chunks: [{ file_id: crypto.randomUUID(), size: 1, sha256 }] }, ...Array.from({ length: 501 }, (_, i) => ({ path: `scripts/${String(i).padStart(3, '0')}.sh`, size: 0, sha256: empty, text: true, chunks: [] }))]
    const contentHash = await digest(bytes(entries.map(entry => `${entry.path}\0${entry.sha256}\0`).join('')))
    const huge: StoredRecord = { key: 'h', entity: 'user_settings', id: 'h', deleted: false, payload: { kind: 'skills', key: 'huge', value: { name: 'huge', contentHash, fileManifest: entries } } }
    expect((await freezeAgentSkills([huge], '你好', async () => body)).versions).toEqual([])
    await expect(freezeAgentSkills([huge], '/huge 你好', async () => body)).rejects.toThrow('超过')
  })

  test('仓库技能发现忽略示例并对同名副本去重', () => {
    expect(discoverSkillRoots(['skills/a/SKILL.md', '.claude/skills/a/SKILL.md', 'examples/b/SKILL.md', 'c/SKILL.md', 'README.md'])).toEqual(['c', 'skills/a'])
    expect(parseGithubSource('https://github.com/o/r.git')).toBe('o/r')
    expect(() => parseGithubSource('javascript:alert(1)')).toThrow()
  })
})

describe('消息内容与安卓显示一致', () => {
  const render = (text: string) => renderToStaticMarkup(createElement(MarkdownContent, { text }))

  test('有序列表隔空行、含代码块或从 3 开始时编号正确', () => {
    const numbers = (text: string) => [...render(text).matchAll(/et-md-list-num">(\d+)\./g)].map(match => match[1])
    expect(numbers('1. a\n\n2. b\n\n3. c')).toEqual(['1', '2', '3'])
    expect(numbers('1. a\n\n   ```js\n   x\n   ```\n\n2. b')).toEqual(['1', '2'])
    expect(numbers('3. a\n4. b')).toEqual(['3', '4'])
    expect(parseMarkdownBlocks('- a\n  1. b\n  2. c\n- d')).toMatchObject([{ kind: 'list', ordered: false, items: [{ text: 'a', children: [{ ordered: true, items: [{ text: 'b' }, { text: 'c' }] }] }, { text: 'd' }] }])
    expect(parseMarkdownBlocks('- a\n\n段落')).toMatchObject([{ kind: 'list' }, { kind: 'paragraph', text: '段落' }])
  })

  test('折叠块缺少摘要或流式未写完时不会无限嵌套', () => {
    for (const text of ['<details>\nfoo\n</details>', '<details>', '<details>\n<summary>未写', '<details open>\n<summary>标题</summary>\n\n正文\n</details>']) expect(render(text)).toContain('et-md-details')
  })

  test('金额不当成公式，图片点击后才加载且只接受 HTTPS', () => {
    expect(render('价格 $5 到 $10')).toContain('$5 到 $10')
    expect(render('$x^2$')).toContain('et-md-inline-math')
    expect(render('![图](https://a.example/x.png)')).toContain('显示图片：图')
    expect(render('![图](https://a.example/x.png)')).not.toContain('<img')
    expect(render('![图](javascript:alert)')).not.toContain('显示图片')
  })

  test('安卓来源字段 href 与引用片段可用', () => {
    expect(readSearchResults([{ title: 't', href: 'https://a.example/', snippet: 's' }])).toHaveLength(1)
    const payload: JsonObject = { text: '为什么？', bodySegments: [{ type: 'quote', quotedText: '原文片段', sourceQuestion: '旧问题' }, { type: 'text', text: '为什么？' }] }
    expect(bodySegments(payload)?.[0]).toMatchObject({ type: 'quote', quotedText: '原文片段' })
    expect(messageApiText(payload)).toContain('<quoted_text>\n原文片段\n</quoted_text>')
    expect(messageApiText(payload).endsWith('为什么？')).toBe(true)
    expect(messageApiText({ text: 'x' })).toBe('x')
  })

  test('新标签页预览始终在无同源权限的沙盒里，代码不能提前闭合属性', () => {
    const page = buildSandboxedPreviewPage('html', '<p title="x">1</p>"></iframe><script>steal()</script>')
    expect(page).toContain('sandbox="allow-scripts"')
    expect(page).not.toContain('allow-same-origin')
    expect(page.split('srcdoc="')[1].split('"')[0]).toContain('steal()')
  })

  test('自动标题去掉引号、标记和换行', () => {
    expect(normalizeGeneratedTitle('"**图片内容识别**"\n')).toBe('图片内容识别')
    expect(normalizeGeneratedTitle('  ``` ')).toBe('')
  })
})
