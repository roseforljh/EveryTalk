import { mergeMcpApiKeyHeaders } from './settings-contract'
import { isObject } from './sync-core'
import type { JsonObject } from './types'

/**
 * 与安卓端 McpModels.kt `McpKeyProvider` 对齐的内置 API Key 服务定义。
 * 固定 `serverId` 防止重复添加；支持拼接 URL 模板或写入指定认证请求头。
 */
export interface McpKeyProviderSpec {
  id: 'parallel' | 'firecrawl' | 'exa' | 'brightdata' | 'tavily' | 'jina' | 'context7'
  serverId: string
  displayName: string
  description: string
  accentColor: string
  urlTemplate: string
  anonymousUrl?: string
  keyHeader?: string
  keyPrefix?: string
  keyRequired: boolean
  keyPageUrl: string
  webSearchProviderId?: 'exa' | 'tavily'
  tools: Array<{ name: string; description: string }>
}

export const MCP_KEY_PROVIDERS: McpKeyProviderSpec[] = [
  {
    id: 'parallel',
    serverId: 'mcp-parallel',
    displayName: 'Parallel',
    description: '高并发深度网络调研与结构化研究代理工具',
    accentColor: '#888888',
    urlTemplate: 'https://mcp.parallel.ai/mcp',
    keyHeader: 'Authorization',
    keyPrefix: 'Bearer ',
    keyRequired: false,
    keyPageUrl: 'https://platform.parallel.ai',
    tools: [{ name: 'parallel_deep_research', description: '并发检索并汇总多源网页技术资料' }],
  },
  {
    id: 'firecrawl',
    serverId: 'mcp-firecrawl',
    displayName: 'Firecrawl',
    description: '将任意网页高效抓取与清洗为 LLM 友好的 Markdown 文档',
    accentColor: '#FA5D19',
    urlTemplate: 'https://mcp.firecrawl.dev/{API_KEY}/v2/mcp',
    anonymousUrl: 'https://mcp.firecrawl.dev/v2/mcp',
    keyRequired: false,
    keyPageUrl: 'https://www.firecrawl.dev/app/api-keys',
    tools: [
      { name: 'firecrawl_scrape', description: '抓取单个网页并清理为干净的 Markdown 文本' },
      { name: 'firecrawl_map', description: '快速扫描并发现目标网站的所有子页面链接' },
    ],
  },
  {
    id: 'exa',
    serverId: 'mcp-exa',
    displayName: 'Exa',
    description: '面向开发与学术的语义网页检索及代码上下文工具',
    accentColor: '#6366F1',
    urlTemplate: 'https://mcp.exa.ai/mcp?exaApiKey={API_KEY}',
    anonymousUrl: 'https://mcp.exa.ai/mcp',
    keyRequired: false,
    keyPageUrl: 'https://dashboard.exa.ai/api-keys',
    webSearchProviderId: 'exa',
    tools: [
      { name: 'web_search_exa', description: '执行深度语义网页检索并返回高相关性摘要' },
      { name: 'get_code_context_exa', description: '检索 GitHub 与文档中的精准代码实现片段' },
    ],
  },
  {
    id: 'brightdata',
    serverId: 'mcp-brightdata',
    displayName: 'Bright Data',
    description: '支持大规模实时网页采集与反爬穿行的数据 MCP 服务',
    accentColor: '#397EFF',
    urlTemplate: 'https://mcp.brightdata.com/mcp?token={API_KEY}',
    keyRequired: true,
    keyPageUrl: 'https://brightdata.com/cp/setting/users',
    tools: [{ name: 'brightdata_scrape', description: '高可用采集动态渲染与受限网页正文' }],
  },
  {
    id: 'tavily',
    serverId: 'mcp-tavily',
    displayName: 'Tavily',
    description: '专为 AI 搜索与事实核查优化的实时网络检索引擎',
    accentColor: '#14B8A6',
    urlTemplate: 'https://mcp.tavily.com/mcp/?tavilyApiKey={API_KEY}',
    keyRequired: true,
    keyPageUrl: 'https://app.tavily.com/home',
    webSearchProviderId: 'tavily',
    tools: [{ name: 'tavily_search', description: '实时搜索新闻、文档并提取结构化网页证据' }],
  },
  {
    id: 'jina',
    serverId: 'mcp-jina',
    displayName: 'Jina Reader',
    description: '快速读取长网页、PDF 与文档并提取纯净上下文',
    accentColor: '#009191',
    urlTemplate: 'https://mcp.jina.ai/v1',
    keyHeader: 'Authorization',
    keyPrefix: 'Bearer ',
    keyRequired: false,
    keyPageUrl: 'https://jina.ai/api-dashboard/',
    tools: [{ name: 'jina_read_url', description: '解析网页正文并输出结构化阅读摘要' }],
  },
  {
    id: 'context7',
    serverId: 'mcp-context7',
    displayName: 'Context7',
    description: '按版本检索主流开源库最新官方文档与代码示例',
    accentColor: '#047857',
    urlTemplate: 'https://mcp.context7.com/mcp',
    keyHeader: 'CONTEXT7_API_KEY',
    keyRequired: false,
    keyPageUrl: 'https://context7.com/dashboard',
    tools: [
      { name: 'resolve-library-id', description: '将开源库名称解析为 Context7 标准文档标识符' },
      { name: 'get-library-docs', description: '按主题与版本获取指定开源库的最新官方文档' },
    ],
  },
]

const URL_HOST_PREFIXES = new Set(['mcp', 'api', 'www'])

/**
 * 去掉常见 `mcp.` / `api.` / `www.` 前缀后取主域名首段作为默认名称（对齐安卓 `mcpNameFromUrl`）。
 */
export function mcpNameFromUrl(rawUrl: string): string {
  const trimmed = rawUrl.trim()
  if (!trimmed) return ''
  try {
    const parsed = new URL(trimmed)
    const parts = parsed.hostname.split('.').filter(Boolean)
    let start = 0
    while (start < parts.length && URL_HOST_PREFIXES.has(parts[start].toLowerCase())) {
      start += 1
    }
    const label = parts[start] ?? ''
    return label ? `${label[0].toUpperCase()}${label.slice(1)}` : ''
  } catch {
    return ''
  }
}

/**
 * 校验 HTTP(S) URL，合法返回标准化 URL 字符串，否则返回 undefined。
 */
export function validateHttpMcpUrl(rawUrl: string): URL | undefined {
  const trimmed = rawUrl.trim()
  if (!trimmed) return undefined
  try {
    const parsed = new URL(trimmed)
    if ((parsed.protocol !== 'http:' && parsed.protocol !== 'https:') || !parsed.hostname) {
      return undefined
    }
    return parsed
  } catch {
    return undefined
  }
}

/**
 * 从 URL 自动判定传输协议：路径（去查询串和尾部斜杠）以 `/sse` 结尾走 `SSE`，否则走 `HTTP`。
 */
export function detectMcpTransport(url: string, existingUrl?: string, existingTransport?: string): 'SSE' | 'HTTP' {
  const trimmed = url.trim()
  if (existingUrl && existingUrl.trim() === trimmed && (existingTransport === 'SSE' || existingTransport === 'HTTP')) {
    return existingTransport
  }
  const withoutQuery = trimmed.split('?')[0].replace(/\/+$/, '')
  return withoutQuery.toLowerCase().endsWith('/sse') ? 'SSE' : 'HTTP'
}

/**
 * 构造第三方自定义 MCP 服务器的视图保存对象（对齐安卓 `buildMcpServerConfig`）。
 */
export function buildCustomMcpServerValue(params: {
  url: string
  name: string
  apiKey: string
  hasEncryptedHeaders: boolean
  keyTouched: boolean
  fallbackId: string
  existing?: JsonObject
}): JsonObject | undefined {
  const parsed = validateHttpMcpUrl(params.url)
  if (!parsed) return undefined

  const trimmedUrl = params.url.trim()
  const existing = params.existing ?? {}
  const existingUrl = typeof existing.url === 'string' ? existing.url : undefined
  const existingTransport = typeof existing.transportType === 'string' ? existing.transportType : undefined
  const transportType = detectMcpTransport(trimmedUrl, existingUrl, existingTransport)
  const resolvedName = params.name.trim() || mcpNameFromUrl(trimmedUrl)

  const nextValue: JsonObject = {
    ...existing,
    id: typeof existing.id === 'string' && existing.id ? existing.id : params.fallbackId,
    name: resolvedName,
    url: trimmedUrl,
    transportType,
    preset: 'CUSTOM',
    enabled: existing.enabled !== false,
    status: existing.enabled !== false ? 'connected' : 'idle',
    description: trimmedUrl,
    tools:
      Array.isArray(existing.tools) && existing.tools.length > 0
        ? existing.tools
        : [{ name: 'mcp_invoke_tool', description: '通过远程 MCP 协议端点调用自定义工具' }],
  }
  delete nextValue.apiKey

  if (!params.hasEncryptedHeaders || params.keyTouched) {
    const mergedHeaders = mergeMcpApiKeyHeaders(params.apiKey, existing.headers)
    if (mergedHeaders.length > 0 || existing.headers !== undefined) {
      nextValue.headers = mergedHeaders
    } else {
      delete nextValue.headers
    }
  }
  return nextValue
}

/**
 * 判断一条 MCP 配置记录是否匹配内置 Key 服务（兼容按 ID、匿名端点或 URL 模板前缀匹配）。
 */
export function matchMcpKeyProvider(config: JsonObject): McpKeyProviderSpec | undefined {
  const localId = typeof config.id === 'string' ? config.id : ''
  const url = typeof config.url === 'string' ? config.url : ''
  return MCP_KEY_PROVIDERS.find(provider => {
    if (localId === provider.serverId) return true
    if (provider.anonymousUrl && url === provider.anonymousUrl) return true
    const urlPrefix = provider.urlTemplate.split('{API_KEY}')[0]
    return Boolean(urlPrefix) && url.startsWith(urlPrefix)
  })
}

/**
 * 从已保存的内置 Key 服务记录中提取回显密钥（匿名或同步加密信封时返回空串）。
 */
export function extractKeyProviderValue(provider: McpKeyProviderSpec, config: JsonObject): string {
  if (provider.keyHeader) {
    const entries: Array<[string, string]> = Array.isArray(config.headers)
      ? config.headers.filter((entry): entry is [string, string] => Array.isArray(entry) && typeof entry[0] === 'string' && typeof entry[1] === 'string')
      : isObject(config.headers) && !('$enc' in config.headers)
        ? Object.entries(config.headers).filter((entry): entry is [string, string] => typeof entry[1] === 'string')
        : []
    const hit = entries.find(entry => entry[0].toLowerCase() === provider.keyHeader!.toLowerCase())
    if (!hit) return ''
    const raw = hit[1]
    return provider.keyPrefix && raw.startsWith(provider.keyPrefix) ? raw.slice(provider.keyPrefix.length) : raw
  }
  const url = typeof config.url === 'string' ? config.url : ''
  if (provider.anonymousUrl && url === provider.anonymousUrl) return ''
  const [prefix, suffix = ''] = provider.urlTemplate.split('{API_KEY}')
  if (!prefix || !url.startsWith(prefix)) return ''
  const withoutPrefix = url.slice(prefix.length)
  return suffix && withoutPrefix.endsWith(suffix) ? withoutPrefix.slice(0, -suffix.length) : withoutPrefix
}

/**
 * 构造内置 Key 服务保存对象（对齐安卓 `McpKeyProvider.config` / `withKey`）。
 */
export function buildKeyProviderMcpValue(
  provider: McpKeyProviderSpec,
  apiKey: string,
  existing?: JsonObject
): JsonObject {
  const key = apiKey.trim()
  const url =
    !key && provider.anonymousUrl
      ? provider.anonymousUrl
      : provider.keyHeader
        ? provider.urlTemplate
        : provider.urlTemplate.replace('{API_KEY}', key)

  const headers: [string, string][] =
    provider.keyHeader && key ? [[provider.keyHeader, `${provider.keyPrefix ?? ''}${key}`]] : []

  const existingTools = Array.isArray(existing?.tools) && existing.tools.length > 0 ? existing.tools : provider.tools
  const base: JsonObject = existing && isObject(existing) ? { ...existing } : {}
  delete base.apiKey

  return {
    ...base,
    id: typeof base.id === 'string' && base.id ? base.id : provider.serverId,
    name: typeof base.name === 'string' && base.name.trim() ? base.name : provider.displayName,
    url,
    transportType: 'HTTP',
    preset: provider.id.toUpperCase(),
    enabled: true,
    status: 'connected',
    description: provider.description,
    tools: existingTools,
    ...(headers.length > 0 ? { headers } : { headers: [] }),
  }
}
