import { isObject } from './sync-core'
import type { JsonObject } from './types'

/** AI 消息里工具调用前后穿插的可见正文/思考片段。 */
export interface DisplaySegment { type: 'content' | 'reasoning'; text: string }
/** 用户消息里文字与 Skill 标签的顺序结构。 */
export type BodySegment =
  | { type: 'text'; text: string }
  | { type: 'skill'; skillId: string; displayName: string; sourceType: string }
  | { type: 'quote'; quotedText: string; sourceQuestion: string; sourceConversationId: string; sourceMessageId: string }

/** 归档回填后用于显示的完整内容。 */
export interface ArchiveDisplay { text: string; reasoning: string; segments?: DisplaySegment[] }

/**
 * 解析 Android 合同里的 displaySegments。
 * 片段可能只带 UTF-16 位置引用；越界或类型未知的片段直接丢弃，由调用方回退到原正文。
 */
export function displaySegments(payload: JsonObject): DisplaySegment[] | undefined {
  if (!Array.isArray(payload.displaySegments)) return undefined
  const segments: DisplaySegment[] = []
  for (const item of payload.displaySegments) {
    if (!isObject(item) || (item.type !== 'content' && item.type !== 'reasoning')) continue
    const type = item.type
    const source = type === 'reasoning' ? payload.reasoning : payload.text
    let text: string | undefined
    if (typeof item.text === 'string') text = item.text
    else if (typeof item.startUtf16 === 'number' && typeof item.lengthUtf16 === 'number' && typeof source === 'string' &&
      Number.isSafeInteger(item.startUtf16) && Number.isSafeInteger(item.lengthUtf16) &&
      item.startUtf16 >= 0 && item.lengthUtf16 >= 0 && item.startUtf16 + item.lengthUtf16 <= source.length) {
      text = source.slice(item.startUtf16, item.startUtf16 + item.lengthUtf16)
    }
    if (text !== undefined) segments.push({ type, text })
  }
  return segments.length ? segments : undefined
}

/** 解析 Android 合同里的 bodySegments；未知类型与空结构按缺省处理。 */
export function bodySegments(payload: JsonObject): BodySegment[] | undefined {
  if (!Array.isArray(payload.bodySegments)) return undefined
  const segments: BodySegment[] = []
  for (const item of payload.bodySegments) {
    if (!isObject(item)) continue
    if (item.type === 'text') segments.push({ type: 'text', text: typeof item.text === 'string' ? item.text : '' })
    else if (item.type === 'skill' && typeof item.skillId === 'string') segments.push({
      type: 'skill', skillId: item.skillId,
      displayName: typeof item.displayName === 'string' ? item.displayName : '',
      sourceType: typeof item.sourceType === 'string' ? item.sourceType : '',
    })
    else if (item.type === 'quote' && typeof item.quotedText === 'string' && item.quotedText.trim()) segments.push({
      type: 'quote', quotedText: item.quotedText,
      sourceQuestion: typeof item.sourceQuestion === 'string' ? item.sourceQuestion : '',
      sourceConversationId: typeof item.sourceConversationId === 'string' ? item.sourceConversationId : '',
      sourceMessageId: typeof item.sourceMessageId === 'string' ? item.sourceMessageId : '',
    })
  }
  return segments.length ? segments : undefined
}

/** 发给模型的正文：引用片段按安卓 toApiText 的格式放在问题前面，否则模型不知道用户在问哪段话。 */
export function messageApiText(payload: JsonObject): string {
  const text = typeof payload.text === 'string' ? payload.text : ''
  const quotes = (bodySegments(payload) ?? []).filter(part => part.type === 'quote')
  if (!quotes.length) return text
  const context = quotes.map(quote => [
    '<quoted_context>',
    ...(quote.sourceQuestion.trim() ? [`<source_question>\n${quote.sourceQuestion}\n</source_question>`] : []),
    `<quoted_text>\n${quote.quotedText}\n</quoted_text>`,
    '</quoted_context>',
  ].join('\n')).join('\n')
  return `用户引用了此前 AI 回复中的片段，source_question 是当时用户的提问：\n${context}${text.trim() ? `\n\n${text}` : ''}`
}

/**
 * 从 Android SyncHistoryArchive 中取出可显示的完整正文、思考和有序片段。
 * 归档里的 ExecutionTraceEvent 使用 kotlinx 默认类型判别字段，序列名可能带包名前缀。
 */
export function archiveDisplay(history: JsonObject): ArchiveDisplay | undefined {
  const message = history.message
  if (!isObject(message)) return undefined
  const text = typeof message.text === 'string' ? message.text : ''
  const reasoning = typeof message.reasoning === 'string' ? message.reasoning : ''
  const segments: DisplaySegment[] = []
  if (Array.isArray(message.executionTrace)) for (const event of message.executionTrace) {
    if (!isObject(event) || typeof event.type !== 'string' || typeof event.text !== 'string') continue
    const kind = event.type.slice(event.type.lastIndexOf('.') + 1)
    if (kind === 'Content' || kind === 'Reasoning') segments.push({ type: kind === 'Content' ? 'content' : 'reasoning', text: event.text })
  }
  if (!text && !reasoning && !segments.length) return undefined
  return { text, reasoning, ...(segments.length ? { segments } : {}) }
}
