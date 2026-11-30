import type { ExecutionStepItem } from './model'
import { isObject } from './sync-core'
import type { JsonObject } from './types'

/**
 * 执行轨迹事件，与安卓端 ExecutionTraceEvent 保持一一对应。
 */
export type ExecutionTraceEvent =
  | { type: 'reasoning'; text: string; startedAtMillis?: number; finishedAtMillis?: number }
  | { type: 'content'; text: string; startedAtMillis?: number; finishedAtMillis?: number }
  | { type: 'tool'; step: ExecutionStepItem; startedAtMillis?: number; finishedAtMillis?: number }

/**
 * 合并连续重复工具调用后的时间线条目（对应安卓端 ExecutionTimelineEntry）。
 */
export interface ExecutionTimelineEntry {
  step: ExecutionStepItem
  invocationCount: number
}

/**
 * 完整执行时间线节点（对应安卓端 OrderedExecutionItem）。
 */
export type OrderedExecutionItem =
  | { kind: 'reasoning'; text: string }
  | { kind: 'commentary'; text: string }
  | { kind: 'step'; entry: ExecutionTimelineEntry }

/**
 * 主界面执行区展开后的分段（对应安卓端 ExecutionProcessSection）。
 */
export type ExecutionProcessSection =
  | { kind: 'narrative'; text: string; isCommentary: boolean }
  | { kind: 'toolGroup'; entries: ExecutionTimelineEntry[] }

/**
 * 供消息渲染使用的统一执行过程视图（对齐安卓端 AiMessageExecutionGroup + ReasoningToggleAndContent）。
 */
export interface AiMessageExecutionView {
  /** 属于顶部总执行区的有序事件（包含思考、工具调用以及夹在工具之间的旁白）。 */
  processEvents: ExecutionTraceEvent[]
  /** 归属总执行区的工具步骤列表。 */
  steps: ExecutionStepItem[]
  /** 合并后的思考全文。 */
  reasoningText: string
  /** 最终对外展示的主正文（已剥离折叠进执行区的中间旁白）。 */
  contentText: string
  /** 总执行耗时（毫秒），无效或不足 1 秒按未产生耗时处理。 */
  durationMs?: number
  /** 是否存在可回看的执行过程。 */
  hasProcess: boolean
}

const COMPUTER_TOOL_NAMES = new Set([
  'exec',
  'local_bash',
  'terminal',
  'read_file',
  'write_file',
  'edit',
  'upload',
  'download',
  'open_port',
  'list_dir',
  'glob',
  'grep',
])

const GENERIC_EXECUTION_STATUS = new Set([
  '等待首个响应',
  '正在接收思考',
  '已收到思考，等待正文',
])

const textOf = (value: unknown): string => (typeof value === 'string' ? value : '')

const numOf = (value: unknown): number | undefined => {
  const num = typeof value === 'number' ? value : Number(value)
  return Number.isFinite(num) && num > 0 ? num : undefined
}

/** 将 MCP 内部前缀工具名转换为可读展示名（对应安卓端 McpToolLabels.display）。 */
export function displayToolLabel(raw: string): string {
  const trimmed = raw.trim()
  if (!trimmed) return ''
  if (trimmed.startsWith('mcp_')) {
    const parts = trimmed.slice(4).split('__').filter(Boolean)
    return parts.length >= 2 ? parts.slice(1).join(' / ') : trimmed.slice(4)
  }
  return trimmed
}

function readArgText(args: JsonObject | undefined, ...keys: string[]): string {
  if (!args) return ''
  for (const key of keys) {
    const value = args[key]
    if (typeof value === 'string' && value.trim()) return value.trim()
  }
  return ''
}

function parseJsonObject(raw: unknown): JsonObject | undefined {
  if (isObject(raw)) return raw
  if (typeof raw !== 'string') return undefined
  const trimmed = raw.trim()
  if (!trimmed.startsWith('{')) return undefined
  try {
    const parsed: unknown = JSON.parse(trimmed)
    return isObject(parsed) ? parsed : undefined
  } catch {
    return undefined
  }
}

function mapStepType(rawType: unknown, toolName: string): ExecutionStepItem['type'] {
  if (toolName === 'web_search' || toolName === 'web_search_exa') return 'search'
  if (toolName === 'webfetch' || toolName === 'web_fetch' || toolName === 'web_fetch_exa') return 'web'
  if (COMPUTER_TOOL_NAMES.has(toolName)) return 'agent'
  const lower = textOf(rawType).toLowerCase()
  if (lower === 'search') return 'search'
  if (lower === 'web') return 'web'
  if (lower === 'agent') return 'agent'
  return 'tool'
}

/** 根据工具身份和参数生成与安卓端 ExecutionToolDisplay.kt 一致的步骤标题。 */
function resolveToolTitle(toolName: string, args: JsonObject | undefined, fallbackTitle: string): string {
  switch (toolName) {
    case 'memory': {
      switch (readArgText(args, 'action')) {
        case 'search_conversations': return '搜索聊天记录'
        case 'search': return '搜索记忆'
        case 'read_summary': return '读取会话摘要'
        case 'save': return '保存记忆'
        case 'update': return '更新记忆'
        case 'forget': return '删除记忆'
        default: return '记忆'
      }
    }
    case 'mcp_tool_search':
    case 'search_tools':
      return '搜索工具'
    case 'exec':
    case 'local_bash':
    case 'terminal':
      return '执行命令'
    case 'read_file': return '读取文件'
    case 'write_file': return '写入文件'
    case 'edit': return '编辑文件'
    case 'upload': return '上传文件'
    case 'download': return '下载文件'
    case 'open_port': return '开放端口'
    case 'web_search':
    case 'web_search_exa':
      return '搜索网页'
    case 'webfetch':
    case 'web_fetch':
    case 'web_fetch_exa':
      return '读取网页'
    default: {
      const cleaned = displayToolLabel(fallbackTitle || toolName)
      return cleaned || '调用工具'
    }
  }
}

/** 将安卓同步或归档中的任意工具步骤对象规整为统一的 ExecutionStepItem。 */
export function normalizeExecutionStep(raw: JsonObject, fallbackId: string): ExecutionStepItem {
  const toolName = textOf(raw.toolName || raw.tool).trim()
  const rawDetail = isObject(raw.detail) ? JSON.stringify(raw.detail) : textOf(raw.detail)
  const args = parseJsonObject(rawDetail)
  const type = mapStepType(raw.type ?? raw.stepType, toolName)
  const title = resolveToolTitle(toolName, args, textOf(raw.title))

  const rawLabels = Array.isArray(raw.labels)
    ? raw.labels.filter((item): item is string => typeof item === 'string' && item.trim().length > 0).map(item => item.trim())
    : []
  let labels = rawLabels
  if (!labels.length && args) {
    const op = toolName === 'memory'
      ? readArgText(args, 'query', 'q', 'conversation_id', 'id', 'content', 'action')
      : readArgText(args, 'command', 'cmd', 'path', 'destination_path', 'source_path', 'url', 'href', 'link', 'query', 'q', 'port', 'action')
    if (op) labels = [op.replace(/[\r\n]+/g, ' ').slice(0, 180)]
  }
  if (!labels.length && toolName && displayToolLabel(toolName) !== title) {
    labels = [displayToolLabel(toolName)]
  }

  let readableDetail = rawDetail.trim() || undefined
  if (args) {
    const command = readArgText(args, 'command', 'cmd')
    if (command) {
      const cwd = readArgText(args, 'cwd', 'working_directory')
      readableDetail = cwd ? `${command}\ncwd: ${cwd}` : command
    } else {
      readableDetail = JSON.stringify(args, null, 2)
    }
  }

  const startedAt = numOf(raw.startedAt ?? raw.startedAtMillis)
  const finishedAt = numOf(raw.finishedAt ?? raw.finishedAtMillis)
  const durationMs = numOf(raw.durationMs) ?? (startedAt && finishedAt && finishedAt >= startedAt ? finishedAt - startedAt : undefined)

  return {
    id: textOf(raw.id).trim() || fallbackId,
    type,
    title,
    labels,
    completed: raw.completed !== false,
    isError: raw.isError === true,
    ...(readableDetail ? { detail: readableDetail } : {}),
    ...(typeof raw.resultPreview === 'string' && raw.resultPreview.trim() ? { resultPreview: raw.resultPreview } : {}),
    ...(toolName ? { toolName } : {}),
    ...(durationMs ? { durationMs } : {}),
    ...(typeof raw.reasoningBefore === 'string' ? { reasoningBefore: raw.reasoningBefore } : {}),
  }
}

/**
 * 从已持久化的 executionSteps 数组中解析标准化步骤。
 */
export function readNormalizedExecutionSteps(raw: unknown): ExecutionStepItem[] {
  if (!Array.isArray(raw)) return []
  return raw
    .filter(isObject)
    .map((item, index) => normalizeExecutionStep(item, `step-${index}`))
}

/**
 * 解析安卓端 SyncHistoryArchive.message.executionTrace 或 message.executionTrace。
 */
function parseRawTrace(rawTrace: unknown, idPrefix: string): ExecutionTraceEvent[] {
  if (!Array.isArray(rawTrace)) return []
  const events: ExecutionTraceEvent[] = []
  rawTrace.forEach((item, index) => {
    if (!isObject(item) || typeof item.type !== 'string') return
    const kind = item.type.slice(item.type.lastIndexOf('.') + 1)
    const startedAtMillis = numOf(item.startedAtMillis ?? item.startedAt)
    const finishedAtMillis = numOf(item.finishedAtMillis ?? item.finishedAt)
    if (kind === 'Reasoning' && typeof item.text === 'string' && item.text.trim()) {
      events.push({ type: 'reasoning', text: item.text, startedAtMillis, finishedAtMillis })
    } else if (kind === 'Content' && typeof item.text === 'string' && item.text.trim()) {
      events.push({ type: 'content', text: item.text, startedAtMillis, finishedAtMillis })
    } else if (kind === 'Tool' && isObject(item.step)) {
      events.push({
        type: 'tool',
        step: normalizeExecutionStep(item.step, `${idPrefix}:tool:${index}`),
        startedAtMillis,
        finishedAtMillis,
      })
    }
  })
  return events
}

/**
 * 解析同步记录中的 displaySegments，保留 reasoning、content 与 tool 占位事件（对齐安卓端 RoomSyncStore.kt）。
 */
export function traceFromDisplaySegments(payload: JsonObject, messageId = 'msg'): ExecutionTraceEvent[] {
  if (!Array.isArray(payload.displaySegments)) return []
  const events: ExecutionTraceEvent[] = []
  payload.displaySegments.forEach((item, index) => {
    if (!isObject(item) || typeof item.type !== 'string') return
    if (item.type === 'tool') {
      const startedAtMillis = numOf(item.startedAt ?? item.startedAtMillis)
      const finishedAtMillis = numOf(item.finishedAt ?? item.finishedAtMillis)
      const step = normalizeExecutionStep(
        {
          id: `sync:${messageId}:${index}`,
          stepType: item.stepType,
          tool: item.tool,
          title: item.title,
          detail: item.detail,
          resultPreview: item.resultPreview,
          started: item.started,
          completed: item.completed ?? (finishedAtMillis !== undefined),
          isError: item.isError,
          startedAt: startedAtMillis,
          finishedAt: finishedAtMillis,
          durationMs: item.durationMs,
        },
        `sync:${messageId}:${index}`,
      )
      events.push({ type: 'tool', step, startedAtMillis, finishedAtMillis })
      return
    }
    if (item.type !== 'reasoning' && item.type !== 'content') return
    const source = item.type === 'reasoning' ? payload.reasoning : payload.text
    let text: string | undefined
    if (typeof item.text === 'string') {
      text = item.text
    } else if (
      typeof item.startUtf16 === 'number' &&
      typeof item.lengthUtf16 === 'number' &&
      typeof source === 'string' &&
      Number.isSafeInteger(item.startUtf16) &&
      Number.isSafeInteger(item.lengthUtf16) &&
      item.startUtf16 >= 0 &&
      item.lengthUtf16 >= 0 &&
      item.startUtf16 + item.lengthUtf16 <= source.length
    ) {
      text = source.slice(item.startUtf16, item.startUtf16 + item.lengthUtf16)
    }
    if (text && text.trim()) {
      events.push({ type: item.type, text })
    }
  })
  return events
}

function sameOperation(a: ExecutionStepItem, b: ExecutionStepItem): boolean {
  return (
    a.type === b.type &&
    (a.toolName ?? '') === (b.toolName ?? '') &&
    a.title === b.title &&
    a.labels.length === b.labels.length &&
    a.labels.every((label, index) => label === b.labels[index]) &&
    (a.detail ?? '') === (b.detail ?? '') &&
    Boolean(a.isError) === Boolean(b.isError) &&
    a.completed === b.completed
  )
}

function continuesSameTool(previous: ExecutionTimelineEntry | undefined, step: ExecutionStepItem): boolean {
  if (!previous) return false
  const prevName = previous.step.toolName || previous.step.labels[0]?.trim() || previous.step.title
  const nextName = step.toolName || step.labels[0]?.trim() || step.title
  return (
    (step.type === 'tool' || step.type === 'agent') &&
    previous.step.type === step.type &&
    sameOperation(previous.step, step) &&
    Boolean(nextName) &&
    nextName === prevName
  )
}

function appendTimelineEntry(entries: ExecutionTimelineEntry[], incoming: ExecutionTimelineEntry): ExecutionTimelineEntry[] {
  const previous = entries[entries.length - 1]
  if (!continuesSameTool(previous, incoming.step)) return [...entries, incoming]
  return [
    ...entries.slice(0, -1),
    { step: incoming.step, invocationCount: previous.invocationCount + incoming.invocationCount },
  ]
}

/**
 * 将事件轨迹、思考文本和步骤列表转换为有序时间线节点（1:1 对齐安卓端 orderedExecutionItems）。
 */
export function buildOrderedExecutionItems(
  reasoningText: string,
  steps: ExecutionStepItem[],
  trace: ExecutionTraceEvent[] = [],
): OrderedExecutionItem[] {
  const items: OrderedExecutionItem[] = []
  if (trace.length > 0) {
    for (const event of trace) {
      if (event.type === 'content' && event.text.trim()) {
        items.push({ kind: 'commentary', text: event.text })
      } else if (event.type === 'reasoning' && event.text.trim()) {
        items.push({ kind: 'reasoning', text: event.text })
      } else if (event.type === 'tool') {
        const previous = items[items.length - 1]
        if (previous?.kind === 'step' && continuesSameTool(previous.entry, event.step)) {
          items[items.length - 1] = {
            kind: 'step',
            entry: { step: event.step, invocationCount: previous.entry.invocationCount + 1 },
          }
        } else {
          items.push({ kind: 'step', entry: { step: event.step, invocationCount: 1 } })
        }
      }
    }
    return items
  }

  const hasOrderMetadata = steps.length > 0 && steps.every(step => step.reasoningBefore !== undefined)
  if (!hasOrderMetadata) {
    if (reasoningText.trim()) items.push({ kind: 'reasoning', text: reasoningText })
    let entries: ExecutionTimelineEntry[] = []
    for (const step of steps) entries = appendTimelineEntry(entries, { step, invocationCount: 1 })
    for (const entry of entries) items.push({ kind: 'step', entry })
    return items
  }

  let recordedPrefix = ''
  for (const step of steps) {
    if (step.reasoningBefore) {
      recordedPrefix += step.reasoningBefore
      if (step.reasoningBefore.trim()) items.push({ kind: 'reasoning', text: step.reasoningBefore })
    }
    const previous = items[items.length - 1]
    if (previous?.kind === 'step' && continuesSameTool(previous.entry, step)) {
      items[items.length - 1] = {
        kind: 'step',
        entry: { step, invocationCount: previous.entry.invocationCount + 1 },
      }
    } else {
      items.push({ kind: 'step', entry: { step, invocationCount: 1 } })
    }
  }
  const trailing = !recordedPrefix
    ? reasoningText
    : reasoningText.startsWith(recordedPrefix)
      ? reasoningText.slice(recordedPrefix.length)
      : ''
  if (trailing.trim()) items.push({ kind: 'reasoning', text: trailing })
  return items
}

/**
 * 将有序执行节点归组为主界面执行区的分段（1:1 对齐安卓端 executionProcessSections）。
 * 相邻思考合并为单段预览，相邻旁白合并为普通正文段，相邻工具合并为单个折叠工具组。
 */
export function buildExecutionProcessSections(
  reasoningText: string,
  steps: ExecutionStepItem[],
  trace: ExecutionTraceEvent[] = [],
): ExecutionProcessSection[] {
  const sections: ExecutionProcessSection[] = []
  for (const item of buildOrderedExecutionItems(reasoningText, steps, trace)) {
    const previous = sections[sections.length - 1]
    if (item.kind === 'reasoning') {
      if (previous?.kind === 'narrative' && !previous.isCommentary) {
        sections[sections.length - 1] = { ...previous, text: `${previous.text}\n${item.text}` }
      } else {
        sections.push({ kind: 'narrative', text: item.text, isCommentary: false })
      }
    } else if (item.kind === 'commentary') {
      if (previous?.kind === 'narrative' && previous.isCommentary) {
        sections[sections.length - 1] = { ...previous, text: `${previous.text}\n${item.text}` }
      } else {
        sections.push({ kind: 'narrative', text: item.text, isCommentary: true })
      }
    } else {
      if (previous?.kind === 'toolGroup') {
        sections[sections.length - 1] = {
          kind: 'toolGroup',
          entries: appendTimelineEntry(previous.entries, item.entry),
        }
      } else {
        sections.push({ kind: 'toolGroup', entries: [item.entry] })
      }
    }
  }
  return sections
}

/** 将网页实时 executionTrace 序列化为安卓兼容的 displaySegments，供持久化与跨端还原使用。 */
export function serializeTraceToDisplaySegments(trace: ExecutionTraceEvent[]): JsonObject[] {
  return trace.map(event => {
    if (event.type === 'tool') {
      return {
        type: 'tool',
        stepType: event.step.type,
        tool: event.step.toolName ?? event.step.title,
        ...(event.step.title ? { title: event.step.title } : {}),
        ...(event.step.detail ? { detail: event.step.detail } : {}),
        ...(event.step.resultPreview ? { resultPreview: event.step.resultPreview } : {}),
        completed: event.step.completed,
        isError: event.step.isError === true,
        ...(event.startedAtMillis !== undefined ? { startedAt: event.startedAtMillis } : {}),
        ...(event.finishedAtMillis !== undefined ? { finishedAt: event.finishedAtMillis } : {}),
        ...(event.step.durationMs !== undefined ? { durationMs: event.step.durationMs } : {}),
      }
    }
    return {
      type: event.type,
      text: event.text,
      ...(event.startedAtMillis !== undefined ? { startedAt: event.startedAtMillis } : {}),
      ...(event.finishedAtMillis !== undefined ? { finishedAt: event.finishedAtMillis } : {}),
    }
  })
}

/** 从各类上游 usage 结构提取规范化 tokenUsage（供持久化与上下文环显示）。 */
export function normalizeTokenUsage(rawUsage: unknown): JsonObject | undefined {
  if (!isObject(rawUsage)) return undefined
  const input =
    numOf(rawUsage.inputTokens ?? rawUsage.input_tokens ?? rawUsage.prompt_tokens ?? rawUsage.promptTokenCount) ?? 0
  const output =
    numOf(rawUsage.outputTokens ?? rawUsage.output_tokens ?? rawUsage.completion_tokens ?? rawUsage.candidatesTokenCount) ?? 0
  const total = numOf(rawUsage.totalTokens ?? rawUsage.total_tokens ?? rawUsage.totalTokenCount) ?? input + output
  if (input === 0 && output === 0 && total === 0) return undefined
  return { inputTokens: input, outputTokens: output, totalTokens: total, source: 'MEASURED' }
}

/**
 * 汇总单条 AI 消息的执行区视图（对应安卓端 AiMessageExecutionGroup + foldedNarratives）。
 * 同一回复中位于最终正文之前的所有思考、工具调用与中间旁白统一收拢到顶部一个总执行区，
 * 彻底避免多轮工具调用把界面撑出多个重复的“思考过程 >”。
 */
export function buildAiMessageExecution(
  messageId: string,
  payload: JsonObject,
  archivedMessage?: JsonObject,
): AiMessageExecutionView {
  const archiveTrace = archivedMessage ? parseRawTrace(archivedMessage.executionTrace, messageId) : []
  const payloadTrace = parseRawTrace(payload.executionTrace, messageId)
  const directTrace = Array.isArray(payload.executionTrace)
    ? (payload.executionTrace as unknown[]).flatMap((item, index): ExecutionTraceEvent[] => {
        if (!isObject(item) || typeof item.type !== 'string') return []
        const startedAtMillis = numOf(item.startedAtMillis ?? item.startedAt)
        const finishedAtMillis = numOf(item.finishedAtMillis ?? item.finishedAt)
        if (item.type === 'reasoning' && typeof item.text === 'string' && item.text.trim()) {
          return [{ type: 'reasoning', text: item.text, startedAtMillis, finishedAtMillis }]
        }
        if (item.type === 'content' && typeof item.text === 'string' && item.text.trim()) {
          return [{ type: 'content', text: item.text, startedAtMillis, finishedAtMillis }]
        }
        if (item.type === 'tool' && isObject(item.step)) {
          return [{ type: 'tool', step: normalizeExecutionStep(item.step, `${messageId}:direct:${index}`), startedAtMillis, finishedAtMillis }]
        }
        return []
      })
    : []
  const segmentTrace = traceFromDisplaySegments(payload, messageId)
  const trace = archiveTrace.length ? archiveTrace : payloadTrace.length ? payloadTrace : directTrace.length ? directTrace : segmentTrace

  const rawText = (archivedMessage && textOf(archivedMessage.text)) || textOf(payload.text)
  const rawReasoning = (archivedMessage && textOf(archivedMessage.reasoning)) || textOf(payload.reasoning)
  const fallbackSteps = readNormalizedExecutionSteps(
    (archivedMessage && Array.isArray(archivedMessage.executionSteps) ? archivedMessage.executionSteps : undefined) ??
      payload.executionSteps,
  )

  let lastProcessIndex = -1
  for (let index = trace.length - 1; index >= 0; index--) {
    if (trace[index].type === 'reasoning' || trace[index].type === 'tool') {
      lastProcessIndex = index
      break
    }
  }

  const processEvents = lastProcessIndex >= 0 ? trace.slice(0, lastProcessIndex + 1) : []
  const trailingContent = lastProcessIndex >= 0
    ? trace
        .slice(lastProcessIndex + 1)
        .filter((event): event is Extract<ExecutionTraceEvent, { type: 'content' }> => event.type === 'content')
        .map(event => event.text)
        .join('')
        .replace(/^[\r\n]+|[\r\n]+$/g, '')
    : ''

  const traceSteps = processEvents
    .filter((event): event is Extract<ExecutionTraceEvent, { type: 'tool' }> => event.type === 'tool')
    .map(event => event.step)
  const steps = traceSteps.length ? traceSteps : fallbackSteps

  const traceReasoning = processEvents
    .filter((event): event is Extract<ExecutionTraceEvent, { type: 'reasoning' }> => event.type === 'reasoning')
    .map(event => event.text)
    .join('\n')
  const reasoningText = traceReasoning.trim() ? traceReasoning : rawReasoning
  const contentText = trailingContent || rawText

  // 耗时计算对齐安卓端：优先显式 durationMs，其次 executionFinishedAt - timestamp/executionStartedAt，最后取轨迹时间跨度
  const explicitDuration = numOf(payload.executionDurationMs)
  const startedAt = numOf(payload.executionStartedAt ?? payload.timestamp ?? archivedMessage?.timestamp)
  const finishedAt = numOf(payload.executionFinishedAt ?? archivedMessage?.executionFinishedAt)
  let durationMs = explicitDuration
  if (!durationMs && startedAt && finishedAt && finishedAt > startedAt) {
    durationMs = finishedAt - startedAt
  }
  if (!durationMs && processEvents.length > 0) {
    const starts = processEvents.map(event => event.startedAtMillis).filter((v): v is number => v !== undefined)
    const ends = processEvents.map(event => event.finishedAtMillis).filter((v): v is number => v !== undefined)
    if (starts.length && ends.length) {
      const span = Math.max(...ends) - Math.min(...starts)
      if (span > 0) durationMs = span
    }
  }

  const hasProcess = Boolean(processEvents.length > 0 || reasoningText.trim() || steps.length > 0)
  return {
    processEvents,
    steps,
    reasoningText,
    contentText,
    durationMs,
    hasProcess,
  }
}

/** 将耗时毫秒格式化为安卓端中文文案，不足 1 秒返回 undefined。 */
export function formatExecutionDuration(durationMs?: number): string | undefined {
  if (typeof durationMs !== 'number' || !Number.isFinite(durationMs) || durationMs < 1000) return undefined
  const totalSeconds = Math.floor(durationMs / 1000)
  const hours = Math.floor(totalSeconds / 3600)
  const minutes = Math.floor((totalSeconds % 3600) / 60)
  const seconds = totalSeconds % 60
  if (hours > 0) return `${hours}小时${minutes}分`
  if (minutes > 0) return `${minutes}分${seconds}秒`
  return `${seconds}秒`
}

/** 按步骤类型汇总工具操作文案（1:1 对齐安卓端 executionStepsSummary）。 */
export function formatExecutionStepsSummary(steps: Array<{ type: ExecutionStepItem['type']; count?: number }>): string {
  const count = steps.reduce((sum, item) => sum + Math.max(1, item.count ?? 1), 0)
  const types = new Set(steps.map(item => item.type))
  if (types.size === 1) {
    if (types.has('agent')) return `执行了 ${count} 项服务器操作`
    if (types.has('tool')) return `调用了 ${count} 个工具`
    if (types.has('search')) return `搜索了 ${count} 次网页`
    if (types.has('web')) return `读取了 ${count} 个网页`
  }
  return `执行了 ${count} 项操作`
}

/** 生成执行区顶部折叠标题（1:1 对齐安卓端 ThinkingUI.kt）。 */
export function resolveExecutionHeaderTitle(params: {
  isStreaming: boolean
  hasToolGroups: boolean
  activeStatus?: string
  durationMs?: number
  isError?: boolean
  steps: ExecutionStepItem[]
  hasReasoning: boolean
}): string {
  const elapsedText = formatExecutionDuration(params.durationMs)
  const activeText = params.activeStatus?.trim()
  if (params.isStreaming && !params.hasToolGroups) {
    if (activeText && !GENERIC_EXECUTION_STATUS.has(activeText)) return activeText
    if (params.hasReasoning) return '正在接收思考'
    return activeText || '等待首个响应'
  }
  if (params.isStreaming) {
    return elapsedText ? `正在处理 · ${elapsedText}` : '正在处理'
  }
  if (params.isError) {
    return elapsedText ? `执行异常 · ${elapsedText}` : '执行失败'
  }
  if (elapsedText) {
    return `耗时 ${elapsedText}`
  }
  if (params.steps.length > 0) {
    return formatExecutionStepsSummary(params.steps)
  }
  if (params.hasReasoning) {
    return '思考过程'
  }
  return '执行过程'
}
