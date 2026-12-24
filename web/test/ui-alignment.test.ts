import { describe, expect, it } from 'bun:test'
import { createElement } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { MarkdownContent } from '../src/MarkdownContent'
import { CodeBlockCard, buildCodePreviewSrcDoc, isPreviewableCode } from '../src/CodeBlockCard'
import { AppInfoDialog } from '../src/AppInfoDialog'
import { AccountAvatar, resolveUserAvatarUrl, sanitizeProfileAvatarUrl } from '../src/AccountAvatar'
import { cleanConversationTitle, filterNonEmptySessions, resolveTopBarModelDisplayInfo } from '../src/conversation-title'
import { tokenizeCodeLine } from '../src/syntax-highlight'
import { ACCENT_COLORS } from '../src/theme-config'

/**
 * 验证 Web 端与安卓端对齐后的核心渲染与展示规则。
 */
describe('Web 与安卓 UI 对齐核心模块', () => {
  it('cleanConversationTitle 会剥离 HTML 与 Markdown 噪声并保留可读标题', () => {
    expect(cleanConversationTitle('html <!DOCTYPE html> <html lang="zh"><title>测试页</title></html>')).toBe(
      '测试页',
    )
    expect(cleanConversationTitle('### **标题**：`foo` 与 [链接](https://example.com)')).toBe(
      '标题：foo 与 链接',
    )
    expect(cleanConversationTitle('   ')).toBe('未命名对话')
  })

  it('resolveTopBarModelDisplayInfo 能识别模型品牌并给出高对比度胶囊色', () => {
    const deepseek = resolveTopBarModelDisplayInfo('deepseek-r1', 'Fallback', true)
    expect(deepseek.label).toBe('DeepSeek')
    expect(deepseek.color).toMatch(/^rgb\(\d+,\s*\d+,\s*\d+\)$/)

    const gemini = resolveTopBarModelDisplayInfo('gemini-2.5-pro', 'Fallback', false)
    expect(gemini.label).toBe('Gemini')
    expect(gemini.isGemini).toBe(true)

    const qwen = resolveTopBarModelDisplayInfo('qwen3-coder-plus', 'Fallback', false)
    expect(qwen.label).toBe('Qwen')
    expect(qwen.color).toBeTruthy()
  })

  it('tokenizeCodeLine 支持关键字、字符串与注释词法切片', () => {
    const tokens = tokenizeCodeLine('const answer = "42" // 计算结果', 'ts')
    expect(tokens.some(token => token.type === 'keyword' && token.value === 'const')).toBe(true)
    expect(tokens.some(token => token.type === 'string' && token.value === '"42"')).toBe(true)
    expect(tokens.some(token => token.type === 'comment' && token.value.includes('计算结果'))).toBe(true)
  })

  it('MarkdownContent 可渲染标题、代码块、表格与行内代码而非输出原始符号', () => {
    const html = renderToStaticMarkup(
      createElement(MarkdownContent, {
        text: [
          '## 结果概览',
          '',
          '使用 `t` 参数刷新缓存。',
          '',
          '| 节点 | 状态 |',
          '| --- | --- |',
          '| de9929 | 在线 |',
          '',
          '```ts',
          'export const ok = true',
          '```',
        ].join('\n'),
        onOpenFullscreen: () => {},
      }),
    )

    expect(html).toContain('<h2')
    expect(html).toContain('结果概览')
    expect(html).toContain('<code class="et-md-inline-code">t</code>')
    expect(html).toContain('<table')
    expect(html).toContain('复制表格 CSV')
    expect(html).toContain('et-code-card')
  })

  it('CodeBlockCard 仅对 HTML/SVG 等可预览语言展示预览开关并生成沙箱文档', () => {
    expect(buildCodePreviewSrcDoc('svg', '<svg><circle r="10"/></svg>')).toContain('<!doctype html>')
    expect(buildCodePreviewSrcDoc('svg', '<svg><circle r="10"/></svg>')).toContain('scrollbar-width:none')
    expect(buildCodePreviewSrcDoc('html', '<html><head></head><body>ok</body></html>')).toContain('scrollbar-width:none')
    const htmlCard = renderToStaticMarkup(
      createElement(CodeBlockCard, { language: 'html', code: '<p>Hello</p>', onOpenFullscreen: () => {} }),
    )
    const pyCard = renderToStaticMarkup(
      createElement(CodeBlockCard, { language: 'python', code: 'print(1)', onOpenFullscreen: () => {} }),
    )
    expect(htmlCard).toContain('et-code-preview-switch')
    expect(htmlCard).toContain('aria-label="预览"')
    expect(pyCard).not.toContain('et-code-preview-switch')
    expect(pyCard).not.toContain('et-code-capsule')
    expect(pyCard.match(/<button /g)).toHaveLength(1)
    expect(isPreviewableCode('xml', '<svg></svg>')).toBe(true)
    expect(isPreviewableCode('xml', '<config></config>')).toBe(false)
    expect(isPreviewableCode('html', '<div></div>')).toBe(true)
    expect(isPreviewableCode('ts', 'const a = 1')).toBe(false)
  })

  it('ACCENT_COLORS 包含与安卓端一致的 10 套强调色板', () => {
    expect(ACCENT_COLORS).toHaveLength(10)
    expect(ACCENT_COLORS[0]?.id).toBe('blue')
    expect(ACCENT_COLORS.some(item => item.id === 'black')).toBe(true)
  })

  it('AppInfoDialog 完整呈现安卓端个人与账号应用信息页分组结构而非模型配置页', () => {
    const html = renderToStaticMarkup(
      createElement(AppInfoDialog, {
        open: true,
        onClose: () => {},
        displayName: '测试用户',
        email: 'user@example.com',
        isLocalPreview: false,
        enabledMemoryCount: 4,
        onOpenSection: () => {},
        onSignOut: () => {},
      }),
    )
    expect(html).toContain('测试用户')
    expect(html).toContain('账号管理')
    expect(html).toContain('订阅与套餐')
    expect(html).toContain('主题')
    expect(html).toContain('强调色')
    // 网页还没有英文文案，不展示切换后没有效果的语言选项
    expect(html).not.toContain('选择界面语言')
    expect(html).toContain('数据管理与自动保存')
    expect(html).toContain('长期记忆管理')
    expect(html).toContain('隐私政策')
    expect(html).toContain('关于 EveryTalk')
    expect(html).not.toContain('平台与模型')
  })

  it('resolveUserAvatarUrl 与 AccountAvatar 同步 Google 头像并拦截不安全协议', () => {
    const googleUrl = 'https://lh3.googleusercontent.com/a/example-avatar=s96-c'
    expect(
      resolveUserAvatarUrl({
        id: 'u1',
        email: 'user@gmail.com',
        user_metadata: { picture: googleUrl },
      }),
    ).toBe(googleUrl)

    expect(
      resolveUserAvatarUrl({
        id: 'u2',
        email: 'user@gmail.com',
        user_metadata: { avatar_url: 'http://insecure.example.com/a.png' },
        identities: [{ provider: 'google', identity_data: { picture: googleUrl } }],
      }),
    ).toBe(googleUrl)

    expect(
      resolveUserAvatarUrl({
        id: 'u3',
        user_metadata: { avatar_url: 'javascript:alert(1)' },
      }),
    ).toBeUndefined()

    const avatarHtml = renderToStaticMarkup(
      createElement(AccountAvatar, { avatarUrl: googleUrl, displayName: 'Qone71' }),
    )
    expect(avatarHtml).toContain(`src="${googleUrl}"`)
    expect(avatarHtml).toContain('referrerPolicy="no-referrer"')

    const dataPng = 'data:image/png;base64,iVBORw0KGgoAAAANSUhEUg=='
    expect(sanitizeProfileAvatarUrl(dataPng)).toBe(dataPng)
    expect(sanitizeProfileAvatarUrl('data:image/svg+xml;base64,PHN2Zz4=')).toBeUndefined()
  })

  it('filterNonEmptySessions 会过滤无内容空会话并保留有消息或流式中的会话', () => {
    const items = [{ id: 's-empty' }, { id: 's-msg' }, { id: 's-streaming' }]
    const withContent = new Set(['s-msg'])
    const streaming = new Set(['s-streaming'])
    expect(filterNonEmptySessions(items, withContent, streaming).map(item => item.id)).toEqual([
      's-msg',
      's-streaming',
    ])
  })

  it('设置表单统一使用 AppSelect 且远程服务器不再出现 Docker 容器隔离选项', async () => {
    const fs = await import('node:fs')
    const path = await import('node:path')
    const settingsSrc = fs.readFileSync(path.join(process.cwd(), 'src', 'SettingsPanel.tsx'), 'utf8')
    const paramsSrc = fs.readFileSync(path.join(process.cwd(), 'src', 'ModelParametersFields.tsx'), 'utf8')
    expect(settingsSrc).not.toContain('<select')
    expect(paramsSrc).not.toContain('<select')
    expect(settingsSrc).not.toContain('运行隔离模式')
    expect(settingsSrc).not.toContain('Docker 容器隔离')
  })

  it('聊天页配置防缓存且全流程交互组件对齐安卓端规范，不再渲染完整历史按钮', async () => {
    const fs = await import('node:fs')
    const path = await import('node:path')
    const chatPageSrc = fs.readFileSync(path.join(process.cwd(), 'app', 'chat', 'page.tsx'), 'utf8')
    const nextConfigSrc = fs.readFileSync(path.join(process.cwd(), 'next.config.mjs'), 'utf8')
    const workspaceSrc = fs.readFileSync(path.join(process.cwd(), 'src', 'Workspace.tsx'), 'utf8')
    expect(chatPageSrc).toContain("dynamic = 'force-dynamic'")
    expect(nextConfigSrc).toContain('no-store')
    expect(workspaceSrc).not.toContain('完整历史')
    expect(workspaceSrc).toContain('LoadingStageIndicator')
    expect(workspaceSrc).toContain('et-user-toggle-pill')
    expect(workspaceSrc).toContain('et-context-dir-grid')
  })

  it('ConversationSearchPane 可跨标题与消息提取高亮摘要并聚合命中次数', async () => {
    const { buildConversationSearchResults } = await import('../src/ConversationSearchPane')
    const sessions = [
      {
        id: 's-1',
        key: 's-1',
        entity: 'sessions' as const,
        version: 1,
        deleted: false,
        payload: { title: '赛博朋克 16:9 海报设计' },
      },
      {
        id: 's-2',
        key: 's-2',
        entity: 'sessions' as const,
        version: 1,
        deleted: false,
        payload: { title: '日常笔记' },
      },
    ]
    const records = [
      ...sessions,
      {
        id: 'm-1',
        key: 'm-1',
        entity: 'messages' as const,
        version: 1,
        deleted: false,
        payload: { sessionId: 's-1', sender: 'User', text: '请用 16:9 画幅生成霓虹街道，确认 16:9 参数。' },
      },
      {
        id: 'm-2',
        key: 'm-2',
        entity: 'messages' as const,
        version: 1,
        deleted: false,
        payload: { sessionId: 's-2', sender: 'Model', text: '这是一条普通笔记。' },
      },
    ]
    const results = buildConversationSearchResults(sessions, records, '16:9')
    expect(results).toHaveLength(1)
    expect(results[0]?.sessionId).toBe('s-1')
    expect(results[0]?.totalOccurrences).toBe(3)
    expect(results[0]?.snippets.map(item => item.source)).toEqual(['TITLE', 'USER'])
    expect(results[0]?.snippets[1]?.messageId).toBe('m-1')
  })

  it('MCP 添加与内置 Key 服务逻辑对齐最新安卓 McpDialogs 与 McpKeyProvider', async () => {
    const {
      mcpNameFromUrl,
      detectMcpTransport,
      buildCustomMcpServerValue,
      buildKeyProviderMcpValue,
      matchMcpKeyProvider,
      MCP_KEY_PROVIDERS,
    } = await import('../src/mcp-presets')

    expect(mcpNameFromUrl('https://mcp.example.com/mcp')).toBe('Example')
    expect(mcpNameFromUrl('https://api.github.com/sse')).toBe('Github')
    expect(detectMcpTransport('https://example.com/v1/sse?token=1')).toBe('SSE')
    expect(detectMcpTransport('https://example.com/mcp')).toBe('HTTP')
    expect(detectMcpTransport('https://example.com/mcp', 'https://example.com/mcp', 'SSE')).toBe('SSE')

    const custom = buildCustomMcpServerValue({
      url: 'https://mcp.acme.dev/sse',
      name: '',
      apiKey: 'secret-token',
      hasEncryptedHeaders: false,
      keyTouched: true,
      fallbackId: 'mcp-test-1',
    })
    expect(custom?.name).toBe('Acme')
    expect(custom?.transportType).toBe('SSE')
    expect(custom?.headers).toEqual([['Authorization', 'Bearer secret-token']])

    const context7 = MCP_KEY_PROVIDERS.find(p => p.id === 'context7')
    expect(context7).toBeDefined()
    if (!context7) return
    const ctxVal = buildKeyProviderMcpValue(context7, 'ctx-key')
    expect(ctxVal.url).toBe('https://mcp.context7.com/mcp')
    expect(ctxVal.headers).toEqual([['CONTEXT7_API_KEY', 'ctx-key']])
    expect(matchMcpKeyProvider(ctxVal)?.id).toBe('context7')
  })

  it('receiveFileForPreview 可直接解码内联 dataUrl SVG 附件用于图片渲染与预览', async () => {
    const { receiveFileForPreview } = await import('../src/file-preview')
    const svg = '<svg xmlns="http://www.w3.org/2000/svg" width="10" height="10"></svg>'
    const record = {
      id: 'att-svg-1',
      key: 'att-svg-1',
      entity: 'attachments' as const,
      version: 1,
      deleted: false,
      payload: {
        name: 'demo.svg',
        mimeType: 'image/svg+xml',
        dataUrl: `data:image/svg+xml;utf8,${encodeURIComponent(svg)}`,
      },
    }
    const stubClient = {
      downloadPreferences: async () => undefined,
      cachedAttachment: async () => undefined,
      cacheAttachment: async () => undefined,
    } as unknown as Parameters<typeof receiveFileForPreview>[0]
    const stubSession = { user: { id: 'u1' } } as Parameters<typeof receiveFileForPreview>[1]
    const file = await receiveFileForPreview(stubClient, stubSession, [record], record, async () => stubSession)
    expect(file.name).toBe('demo.svg')
    expect(file.type).toBe('image/svg+xml')
    expect(await file.text()).toBe(svg)
  })

  it('computeTopAnchorScrollPlan 对齐安卓置顶几何与长气泡/渐隐保护规则', async () => {
    const { computeTopAnchorScrollPlan } = await import('../src/top-anchor')

    // 1. 首条短消息本身位于 paddingTop（74px），不应产生多余滚动与空白预留
    expect(
      computeTopAnchorScrollPlan({
        viewportHeight: 900,
        baseScrollHeight: 280,
        anchorTopInContent: 74,
        anchorHeight: 48,
        targetTopPx: 74,
      }),
    ).toEqual({ desiredScrollTop: 0, reservePx: 0 })

    // 2. 多轮对话中的常规气泡：精确停在 targetTopPx（如 74px），并补足刚好把气泡顶到该位置的底部空白
    expect(
      computeTopAnchorScrollPlan({
        viewportHeight: 900,
        baseScrollHeight: 1400,
        anchorTopInContent: 1200,
        anchorHeight: 80,
        targetTopPx: 74,
      }),
    ).toEqual({ desiredScrollTop: 1126, reservePx: 626 })

    // 3. 流式输出增长后（baseScrollHeight 变大），底部预留按真实增高同量收缩，填满视口后归零
    expect(
      computeTopAnchorScrollPlan({
        viewportHeight: 900,
        baseScrollHeight: 2100,
        anchorTopInContent: 1200,
        anchorHeight: 80,
        targetTopPx: 74,
      }),
    ).toEqual({ desiredScrollTop: 1126, reservePx: 0 })

    // 4. 超长用户气泡（大于收起阈值）：对齐气泡底部上方 96px 到顶栏下方，露出提问末尾与回复入口
    expect(
      computeTopAnchorScrollPlan({
        viewportHeight: 900,
        baseScrollHeight: 1600,
        anchorTopInContent: 1000,
        anchorHeight: 496,
        targetTopPx: 74,
      }),
    ).toEqual({ desiredScrollTop: 1326, reservePx: 626 })
  })
})
