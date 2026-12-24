/**
 * 会话标题与模型家族展示辅助工具（对齐安卓端 ConversationNameHelper 与 AppTopBar.kt）。
 */

export interface TopBarModelDisplayInfo {
  label: string
  color?: string
  isGemini?: boolean
}

const TOP_BAR_PATTERNS: Array<[string, RegExp, string, boolean?]> = [
  ['Z-Image', /z[-_ ]?image/, '#FF6003'],
  ['Kolors', /kolors|kwai[-_/ ]?kolors|可图/, '#83FF63'],
  ['Seedream', /seedream|即梦/, '#325AB4'],
  ['Seedance', /seedance/, '#325AB4'],
  ['CogView', /cogview/, '#3859FF'],
  ['CogVideo', /cogvideo/, '#3859FF'],
  ['Gemma', /gemma/, '#2E96FF'],
  ['Imagen', /imagen/, '#4285F4'],
  ['Veo', /(?:^|[./\s_-])veo(?:[\d./\s_-]|$)/, '#4285F4'],
  ['Sora', /(?:^|[./\s_-])sora(?:[\d./\s_-]|$)/, '#0968DA'],
  ['DALL-E', /dall[-_ ]?e/, 'MONO'],
  ['FLUX', /flux/, 'MONO'],
  ['Stable Diffusion', /stable[-_ ]?diffusion|stable[-_ ]?image|sdxl|(?:^|[./\s_-])sd[.-]?[35](?:[./\s_-]|$)/, '#330066'],
  ['Recraft', /recraft/, 'MONO'],
  ['Ideogram', /ideogram/, 'MONO'],
  ['Wan', /(?:^|[./\s_-])wan(?:[\d./\s_-]|$)|万相/, '#FF6003'],
  ['Kling', /kling|可灵/, '#0DF35E'],
  ['Hailuo', /hailuo|海螺/, '#FF5538'],
  ['Grok', /grok|x[-_]?ai/, 'MONO'],
  ['Gemini', /gemini/, '#3186FF', true],
  ['GPT', /gpt|chatgpt|(?:^|[./\s_-])o[134](?:[./\s_-]|$)/, 'MONO'],
  ['Claude', /claude|anthropic|克劳德/, '#D97757'],
  ['DeepSeek', /deepseek|deep[-_ ]?seek|深度求索/, '#4D6BFE'],
  ['Kimi', /kimi|moonshot|月之暗面/, '#1783FF'],
  ['MiniMax', /minimax|mini[-_ ]?max/, '#F23F5D'],
  ['GLM', /glm|zhipu|智谱/, '#3859FF'],
  ['Qwen', /qwen|qwq|qvq|tongyi|通义|千问/, '#615CED'],
  ['Doubao', /doubao|豆包|(?:^|[./\s_-])seed(?:[\d./\s_-]|$)/, '#1E37FC'],
  ['Mistral', /mistral|mixtral|codestral|devstral|magistral|ministral|pixtral|voxtral/, '#FA520F'],
  ['Llama', /llama/, '#1D65C1'],
  ['Hunyuan', /hunyuan|混元/, '#0053E0'],
  ['ERNIE', /ernie|文心/, '#2932E1'],
  ['Step', /stepfun|(?:^|[./\s_-])step(?:[\d./\s_-]|$)|阶跃/, 'MONO'],
  ['Yi', /(?:^|[./\s_-])yi(?:[\d./\s_-]|$)|零一万物/, '#003425'],
  ['InternLM', /internlm|internvl|书生/, '#1B3882'],
  ['Baichuan', /baichuan|百川/, '#FF6933'],
  ['Cohere', /cohere|(?:^|[./\s_-])command[-_ ]/, '#39594D'],
  ['Jamba', /jamba|ai21/, '#E91E63'],
  ['Nova', /(?:^|[./\s_-])nova(?:[\d./\s_-]|$)/, '#222F3E'],
  ['Titan', /(?:^|[./\s_-])titan(?:[\d./\s_-]|$)/, '#222F3E'],
  ['Phi', /(?:^|[./\s_-])phi(?:[\d./\s_-]|$)/, '#00A4EF'],
  ['OLMo', /olmo/, '#F0529C'],
  ['Falcon', /falcon/, '#6400FF'],
  ['DBRX', /dbrx/, '#EE3D2C'],
  ['MiMo', /mimo|小米/, 'MONO'],
  ['LongCat', /longcat/, '#29E154'],
  ['Trinity', /trinity|arcee/, '#008C8C'],
  ['Hermes', /hermes|nousresearch/, 'MONO'],
  ['Cogito', /cogito/, '#4E81EE'],
  ['Sonar', /sonar|perplexity/, '#22B8CD'],
]

function parseHexRgb(hex: string): [number, number, number] {
  const clean = hex.replace('#', '')
  return [
    parseInt(clean.slice(0, 2), 16),
    parseInt(clean.slice(2, 4), 16),
    parseInt(clean.slice(4, 6), 16),
  ]
}

function relativeLuminance([r, g, b]: [number, number, number]): number {
  const norm = [r, g, b].map(v => {
    const c = v / 255
    return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4
  })
  return 0.2126 * norm[0] + 0.7152 * norm[1] + 0.0722 * norm[2]
}

/**
 * 自适应调整品牌色对比度（对齐安卓端 AppTopBar.kt readableTopBarBrandColor）。
 * 暗色胶囊底色为 #303030，亮色为 #FFFFFF，确保至少达到 4.5:1 可读对比度。
 */
export function readableTopBarBrandColor(hex: string, isLight: boolean, minContrast = 4.5): string {
  const bgLum = isLight ? 1 : relativeLuminance([0x30, 0x30, 0x30])
  const [r0, g0, b0] = parseHexRgb(hex)
  const target = isLight ? 0 : 255

  for (let step = 0; step <= 100; step++) {
    const ratio = step / 100
    const r = Math.round(r0 + (target - r0) * ratio)
    const g = Math.round(g0 + (target - g0) * ratio)
    const b = Math.round(b0 + (target - b0) * ratio)
    const lum = relativeLuminance([r, g, b])
    const contrast = (Math.max(lum, bgLum) + 0.05) / (Math.min(lum, bgLum) + 0.05)
    if (contrast >= minContrast) {
      return `rgb(${r}, ${g}, ${b})`
    }
  }
  return isLight ? '#0D0D0D' : '#FFFFFF'
}

/** 解析顶部栏展示的模型家族名称与品牌文字颜色。 */
export function resolveTopBarModelDisplayInfo(
  modelId: string,
  fallbackLabel: string,
  isLight = false
): TopBarModelDisplayInfo {
  const source = (modelId || fallbackLabel || '').trim()
  const lower = source.toLowerCase()
  const matched = TOP_BAR_PATTERNS.find(([, pattern]) => pattern.test(lower))
  if (!matched) {
    const shortName = source.includes('/') ? source.split('/').pop() || source : source
    return { label: shortName || '选择模型' }
  }
  const [label, , brandHex, isGemini] = matched
  if (isGemini) return { label, isGemini: true }
  if (brandHex === 'MONO') return { label, color: isLight ? '#0D0D0D' : '#FFFFFF' }
  return { label, color: readableTopBarBrandColor(brandHex, isLight) }
}

/**
 * 清洗侧边栏会话标题（对齐安卓端 ConversationNameHelper）。
 * 去除误入标题的 HTML 标签、代码围栏、Markdown 修饰符及多余空白字符。
 */
export function cleanConversationTitle(rawTitle: string, fallback = '未命名对话'): string {
  const trimmed = rawTitle.trim()
  if (!trimmed) return fallback
  const cleaned = trimmed
    .replace(/^html\s+(?=<!doctype|<html)/i, '')
    .replace(/<!doctype[^>]*>/gi, '')
    .replace(/<[^>]+>/g, ' ')
    .replace(/```[\s\S]*?(?:```|$)/g, ' ')
    .replace(/`([^`]+)`/g, '$1')
    .replace(/!\[[^\]]*\]\([^)]*\)/g, '')
    .replace(/\[([^\]]+)\]\([^)]*\)/g, '$1')
    .replace(/^#{1,6}\s+/gm, '')
    .replace(/[*_~>]/g, '')
    .replace(/\s+/g, ' ')
    .trim()
  if (!cleaned) return fallback
  return cleaned.length > 42 ? `${cleaned.slice(0, 42)}…` : cleaned
}

/**
 * 仅保留包含至少一条未删除消息（或正在流式生成中）的会话记录。
 * 避免空白草稿或历史遗留的无内容会话占用侧边栏与历史列表。
 */
export function filterNonEmptySessions<T extends { id: string }>(
  sessions: T[],
  sessionIdsWithContent: ReadonlySet<string>,
  activeStreamingIds?: ReadonlySet<string>,
): T[] {
  return sessions.filter(s => sessionIdsWithContent.has(s.id) || activeStreamingIds?.has(s.id) === true)
}

/** 与安卓 system-prompts/tasks/conversation-title.md 一致：把首条问题当作待概括的数据，不回答它。 */
export const CONVERSATION_TITLE_PROMPT = `You name conversations. The user message contains the first request of a conversation inside <request> tags. Summarize what that request is about as a short title.

Rules:
- Never answer, refuse, or reply to the request. Only describe its topic.
- The request may refer to images, files, or attachments you cannot see. Do not mention that you cannot see them; name the title from the text alone (for example "图片内容识别" or "Photo analysis").
- Use the language of the request.
- Chinese, Japanese, or Korean: 4 to 12 characters. Other languages: 2 to 6 words.
- Output only the title text: no quotes, punctuation at the end, Markdown, or explanation.`

/** 去掉模型偶尔返回的引号、Markdown 和换行；空结果表示生成失败，保留原标题。 */
export function normalizeGeneratedTitle(raw: string): string {
  const cleaned = raw.replace(/```/g, '').replace(/\s+/g, ' ').trim().replace(/^["'“”‘’`*#\s]+|["'“”‘’`*#\s]+$/g, '')
  return [...cleaned].slice(0, 32).join('')
}
