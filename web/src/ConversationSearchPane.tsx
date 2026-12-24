'use client'

import { useDeferredValue, useEffect, useMemo, useRef, useState } from 'react'
import { ChevronRight, Search, X } from 'lucide-react'
import { cleanConversationTitle } from './conversation-title'
import { bodySegments, displaySegments } from './message-segments'
import type { JsonObject, StoredRecord } from './types'

const MAX_SNIPPET_CHARS = 168
const MAX_VISIBLE_SNIPPETS = 24

/**
 * 搜索片段来源类型（对齐安卓 ConversationSearchSourceType）。
 */
export type SearchSnippetSource = 'TITLE' | 'USER' | 'AI' | 'SYSTEM'

/**
 * 单条搜索命中上下文片段（对齐安卓 ConversationSearchSnippet）。
 */
export type ConversationSearchSnippet = {
  source: SearchSnippetSource
  text: string
  occurrenceCount: number
  messageId: string
}

/**
 * 单会话搜索聚合结果（对齐安卓 ConversationSearchResult）。
 */
export type ConversationSearchResult = {
  sessionId: string
  title: string
  snippets: ConversationSearchSnippet[]
  totalOccurrences: number
  isTruncated: boolean
}

const sourceLabelMap: Record<SearchSnippetSource, string> = {
  TITLE: '标题',
  USER: '我',
  AI: 'AI',
  SYSTEM: '系统',
}

function normalizeSearchText(text: string): string {
  return text.replace(/\s+/g, ' ').trim()
}

function findOccurrences(text: string, query: string): number[] {
  if (!text || !query) return []
  const lowerText = text.toLowerCase()
  const lowerQuery = query.toLowerCase()
  const positions: number[] = []
  let cursor = 0
  while (cursor <= lowerText.length - lowerQuery.length) {
    const idx = lowerText.indexOf(lowerQuery, cursor)
    if (idx < 0) break
    positions.push(idx)
    cursor = idx + lowerQuery.length
  }
  return positions
}

/**
 * 为单段文本生成最多 168 字符、命中关键词居中的摘要片段。
 */
export function buildSearchSnippets(
  rawText: string,
  rawQuery: string,
  maxSnippetChars = MAX_SNIPPET_CHARS
): Array<{ text: string; occurrenceCount: number }> {
  const text = normalizeSearchText(rawText)
  const query = normalizeSearchText(rawQuery)
  if (!text || !query) return []

  const positions = findOccurrences(text, query)
  if (!positions.length) return []

  const limit = Math.max(maxSnippetChars, query.length)
  const contextBefore = Math.floor((limit - query.length) / 2)
  const snippets: Array<{ text: string; occurrenceCount: number }> = []
  let index = 0

  while (index < positions.length) {
    const first = positions[index]
    let start = Math.max(0, first - contextBefore)
    const end = Math.min(text.length, start + limit)
    if (end - start < limit) {
      start = Math.max(0, end - limit)
    }

    let nextIndex = index
    while (nextIndex < positions.length && positions[nextIndex] + query.length <= end) {
      nextIndex++
    }
    if (nextIndex === index) nextIndex++

    const prefix = start > 0 ? '…' : ''
    const suffix = end < text.length ? '…' : ''
    snippets.push({
      text: `${prefix}${text.slice(start, end)}${suffix}`,
      occurrenceCount: nextIndex - index,
    })
    index = nextIndex
  }

  return snippets
}

function extractMessageSearchText(payload: JsonObject): string {
  const isUser = payload.sender === 'User'
  const parts: string[] = []
  const plainText = typeof payload.text === 'string' ? payload.text : ''
  if (plainText) parts.push(plainText)

  if (isUser) {
    const body = bodySegments(payload)
    if (body?.length) {
      const joined = body.map(item => (item.type === 'text' ? item.text : item.type === 'quote' ? item.quotedText : item.displayName || item.skillId)).join(' ')
      if (joined && joined !== plainText) parts.push(joined)
    }
  } else {
    const segs = displaySegments(payload)
    if (segs?.length) {
      const joined = segs.map(item => item.text).join(' ')
      if (joined && joined !== plainText) parts.push(joined)
    }
  }

  const reasoning = typeof payload.reasoning === 'string' ? payload.reasoning : ''
  if (reasoning && !parts.some(p => p.includes(reasoning))) {
    parts.push(reasoning)
  }

  return parts.join('\n')
}

/**
 * 跨会话检索会话标题与所有消息正文，构建按会话分组的高亮上下文结果。
 */
export function buildConversationSearchResults(
  sessions: StoredRecord[],
  records: StoredRecord[],
  rawQuery: string
): ConversationSearchResult[] {
  const query = normalizeSearchText(rawQuery)
  if (!query) return []

  const messagesBySession = new Map<string, StoredRecord[]>()
  for (const record of records) {
    if (record.entity !== 'messages' || record.deleted) continue
    const sessionId = typeof record.payload.sessionId === 'string' ? record.payload.sessionId : ''
    if (!sessionId) continue
    const list = messagesBySession.get(sessionId)
    if (list) list.push(record)
    else messagesBySession.set(sessionId, [record])
  }

  const results: ConversationSearchResult[] = []
  for (const session of sessions) {
    const title = cleanConversationTitle(typeof session.payload.title === 'string' ? session.payload.title : '未命名对话')
    const snippets: ConversationSearchSnippet[] = []
    let totalOccurrences = 0
    let visibleOccurrences = 0

    const titleHits = findOccurrences(normalizeSearchText(title), query).length
    if (titleHits > 0) {
      totalOccurrences += titleHits
      snippets.push({
        source: 'TITLE',
        text: normalizeSearchText(title),
        occurrenceCount: titleHits,
        messageId: '',
      })
      visibleOccurrences += titleHits
    }

    const sessionMessages = messagesBySession.get(session.id) ?? []
    for (const message of sessionMessages) {
      const source: SearchSnippetSource =
        message.payload.sender === 'User' ? 'USER' : message.payload.sender === 'System' ? 'SYSTEM' : 'AI'
      const text = extractMessageSearchText(message.payload)
      const msgSnippets = buildSearchSnippets(text, query)
      for (const item of msgSnippets) {
        totalOccurrences += item.occurrenceCount
        if (snippets.length < MAX_VISIBLE_SNIPPETS) {
          snippets.push({
            source,
            text: item.text,
            occurrenceCount: item.occurrenceCount,
            messageId: message.id,
          })
          visibleOccurrences += item.occurrenceCount
        }
      }
    }

    if (totalOccurrences > 0) {
      results.push({
        sessionId: session.id,
        title,
        snippets,
        totalOccurrences,
        isTruncated: visibleOccurrences < totalOccurrences,
      })
    }
  }

  return results
}

function HighlightedSearchText({ text, query }: { text: string; query: string }) {
  const normalizedQuery = normalizeSearchText(query)
  if (!normalizedQuery) return <>{text}</>

  const lowerText = text.toLowerCase()
  const lowerQuery = normalizedQuery.toLowerCase()
  const parts: Array<{ value: string; hit: boolean }> = []
  let cursor = 0

  while (cursor < text.length) {
    const idx = lowerText.indexOf(lowerQuery, cursor)
    if (idx < 0) {
      parts.push({ value: text.slice(cursor), hit: false })
      break
    }
    if (idx > cursor) {
      parts.push({ value: text.slice(cursor, idx), hit: false })
    }
    parts.push({ value: text.slice(idx, idx + normalizedQuery.length), hit: true })
    cursor = idx + normalizedQuery.length
  }

  return (
    <>
      {parts.map((part, idx) =>
        part.hit ? (
          <mark key={idx} className="et-search-highlight">
            {part.value}
          </mark>
        ) : (
          <span key={idx}>{part.value}</span>
        )
      )}
    </>
  )
}

/**
 * 安卓对齐的跨会话搜索全屏视图（对应 ConversationSearchContent.kt）。
 * 主列表展示可展开的命中会话与高亮上下文片段卡片，底部悬浮胶囊输入框固定于视图下方。
 */
export function ConversationSearchPane(props: {
  sessions: StoredRecord[]
  records: StoredRecord[]
  query: string
  onQueryChange: (value: string) => void
  onClose: () => void
  onSelectHit: (sessionId: string, messageId?: string) => void
}) {
  const { sessions, records, query, onQueryChange, onClose, onSelectHit } = props
  const inputRef = useRef<HTMLInputElement>(null)
  const [expandedIds, setExpandedIds] = useState<Record<string, boolean>>({})

  // 全文扫描可延后并可中断，输入框本身始终即时响应。
  const normalizedQuery = normalizeSearchText(useDeferredValue(query))
  const results = useMemo(
    () => buildConversationSearchResults(sessions, records, normalizedQuery),
    [sessions, records, normalizedQuery]
  )

  useEffect(() => {
    const timer = window.setTimeout(() => inputRef.current?.focus(), 60)
    return () => window.clearTimeout(timer)
  }, [])

  useEffect(() => {
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        event.preventDefault()
        onClose()
      }
    }
    window.addEventListener('keydown', onKeyDown)
    return () => window.removeEventListener('keydown', onKeyDown)
  }, [onClose])

  return (
    <div className="et-search-pane" role="region" aria-label="会话搜索">
      <div className="et-search-results">
        {!normalizedQuery ? (
          <div className="et-search-empty-hint">
            <Search size={24} />
            <p>输入关键词搜索对话标题与历史消息内容</p>
          </div>
        ) : results.length === 0 ? (
          <div className="et-search-empty-hint">
            <p>未找到相关对话或消息</p>
          </div>
        ) : (
          <div className="et-search-result-list">
            {results.map(result => {
              const expanded = expandedIds[result.sessionId] === true
              return (
                <section key={result.sessionId} className="et-search-card">
                  <button
                    type="button"
                    className="et-search-card-head"
                    aria-expanded={expanded}
                    onClick={() =>
                      setExpandedIds(prev => ({
                        ...prev,
                        [result.sessionId]: !expanded,
                      }))
                    }
                  >
                    <div className="et-search-card-meta">
                      <strong className="et-search-card-title">
                        <HighlightedSearchText text={result.title} query={normalizedQuery} />
                      </strong>
                      <span className="et-search-card-count">共 {result.totalOccurrences} 处匹配</span>
                    </div>
                    <ChevronRight size={20} className={`et-search-card-chevron ${expanded ? 'is-expanded' : ''}`} />
                  </button>

                  {expanded && (
                    <div className="et-search-snippets">
                      {result.snippets.map((snippet, index) => {
                        const firstMsgHit =
                          snippet.messageId || result.snippets.find(item => item.messageId)?.messageId || ''
                        const sourceLabel = sourceLabelMap[snippet.source]
                        return (
                          <button
                            key={`${result.sessionId}-${index}`}
                            type="button"
                            className="et-search-snippet-card"
                            onClick={() => onSelectHit(result.sessionId, firstMsgHit)}
                          >
                            <span className="et-search-snippet-source">
                              {snippet.occurrenceCount > 1
                                ? `${sourceLabel} · ${snippet.occurrenceCount} 处匹配`
                                : sourceLabel}
                            </span>
                            <span className="et-search-snippet-text">
                              <HighlightedSearchText text={snippet.text} query={normalizedQuery} />
                            </span>
                          </button>
                        )
                      })}
                      {result.isTruncated && (
                        <p className="et-search-truncated">仅展示前 {MAX_VISIBLE_SNIPPETS} 条命中片段</p>
                      )}
                    </div>
                  )}
                </section>
              )
            })}
          </div>
        )}
      </div>

      {/* 底部悬浮胶囊搜索栏（对齐安卓 ConversationSearchInput） */}
      <div className="et-search-dock">
        <div className="et-search-pill">
          <Search size={18} className="et-search-pill-icon" />
          <input
            ref={inputRef}
            type="text"
            value={query}
            onChange={event => onQueryChange(event.target.value)}
            aria-label="搜索历史对话"
            placeholder="搜索历史对话与消息内容…"
          />
          {query && (
            <button
              type="button"
              className="et-drawer-search-clear"
              aria-label="清空搜索关键词"
              title="清空"
              onClick={() => {
                onQueryChange('')
                inputRef.current?.focus()
              }}
            >
              <X size={15} />
            </button>
          )}
          <button
            type="button"
            className="et-search-close-btn"
            aria-label="退出搜索"
            title="退出搜索 (Esc)"
            onClick={onClose}
          >
            退出
          </button>
        </div>
      </div>
    </div>
  )
}
