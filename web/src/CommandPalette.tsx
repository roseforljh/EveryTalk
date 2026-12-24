'use client'

import { useDeferredValue, useEffect, useMemo, useRef, useState } from 'react'
import { MessageSquare, Moon, Plus, Search, Settings, Sparkles, Sun, User, X } from 'lucide-react'
import type { SettingsTab } from './SettingsPanel'
import type { StoredRecord } from './types'
import { cleanConversationTitle } from './conversation-title'
import { setThemeModePreference } from './theme-config'

interface SearchHit {
  sessionId: string
  sessionTitle: string
  messageId?: string
  senderLabel: string
  snippet: string
}

/**
 * Web 端全局命令面板与跨会话全文搜索（Ctrl/Cmd + K）。
 * 结合安卓端 ConversationSearchContent 的多源命中片段展示与 Web 桌面端快捷键效率优势。
 */
export function CommandPalette({
  open,
  onClose,
  sessions,
  records,
  onSelectHit,
  onNewChat,
  onOpenSettings,
  onOpenAppInfo,
  onOpenSystemPrompt,
}: {
  open: boolean
  onClose: () => void
  sessions: StoredRecord[]
  records: StoredRecord[]
  onSelectHit: (sessionId: string, messageId?: string) => void
  onNewChat: () => void
  onOpenSettings: (tab: SettingsTab) => void
  onOpenAppInfo?: () => void
  onOpenSystemPrompt: () => void
}) {
  const [query, setQuery] = useState('')
  const [activeIndex, setActiveIndex] = useState(0)
  const inputRef = useRef<HTMLInputElement>(null)

  useEffect(() => {
    if (open) {
      setQuery('')
      setActiveIndex(0)
      window.setTimeout(() => inputRef.current?.focus(), 30)
    }
  }, [open])

  const quickCommands = useMemo(
    () => [
      { id: 'new', label: '开启新对话', hint: '新建会话', Icon: Plus, run: () => onNewChat() },
      { id: 'theme-dark', label: '切换为深色 OLED 纯黑模式', hint: '外观主题', Icon: Moon, run: () => setThemeModePreference('dark') },
      { id: 'theme-light', label: '切换为浅色纯白模式', hint: '外观主题', Icon: Sun, run: () => setThemeModePreference('light') },
      { id: 'prompt', label: '编辑当前对话系统提示词', hint: '对话风格', Icon: Sparkles, run: () => onOpenSystemPrompt() },
      { id: 'settings-models', label: '管理平台、模型与工具设置', hint: '右上角设置', Icon: Settings, run: () => onOpenSettings('models') },
      {
        id: 'app-info',
        label: '打开账号、外观主题与关于中心',
        hint: '个人中心',
        Icon: User,
        run: () => (onOpenAppInfo ? onOpenAppInfo() : onOpenSettings('theme')),
      },
    ],
    [onNewChat, onOpenSettings, onOpenAppInfo, onOpenSystemPrompt]
  )

  // 全文扫描可延后并可中断，输入框本身始终即时响应。
  const deferredQuery = useDeferredValue(query)
  const searchHits = useMemo<SearchHit[]>(() => {
    const q = deferredQuery.trim().toLowerCase()
    if (!q) return []
    const hits: SearchHit[] = []
    const messagesBySession = new Map<string, StoredRecord[]>()
    for (const r of records) {
      if (r.entity !== 'messages' || r.deleted) continue
      const sid = typeof r.payload.sessionId === 'string' ? r.payload.sessionId : ''
      if (!sid) continue
      const list = messagesBySession.get(sid)
      if (list) list.push(r)
      else messagesBySession.set(sid, [r])
    }

    for (const s of sessions) {
      const title = cleanConversationTitle(typeof s.payload.title === 'string' ? s.payload.title : '')
      if (title.toLowerCase().includes(q)) {
        hits.push({ sessionId: s.id, sessionTitle: title, senderLabel: '标题', snippet: title })
      }
      const msgs = messagesBySession.get(s.id) ?? []
      for (const m of msgs) {
        const text = typeof m.payload.text === 'string' ? m.payload.text : ''
        const idx = text.toLowerCase().indexOf(q)
        if (idx >= 0) {
          const start = Math.max(0, idx - 26)
          const end = Math.min(text.length, idx + q.length + 74)
          const snippet = `${start > 0 ? '…' : ''}${text.slice(start, end).replace(/\s+/g, ' ')}${end < text.length ? '…' : ''}`
          hits.push({
            sessionId: s.id,
            sessionTitle: title,
            messageId: m.id,
            senderLabel: m.payload.sender === 'User' ? '用户' : 'AI',
            snippet,
          })
        }
        if (hits.length >= 24) break
      }
      if (hits.length >= 24) break
    }
    return hits
  }, [deferredQuery, sessions, records])

  const filteredCommands = useMemo(() => {
    const q = query.trim().toLowerCase()
    if (!q) return quickCommands
    return quickCommands.filter(cmd => cmd.label.toLowerCase().includes(q) || cmd.hint.toLowerCase().includes(q))
  }, [query, quickCommands])

  const totalItems = searchHits.length + filteredCommands.length

  if (!open) return null

  const triggerIndex = (idx: number) => {
    if (idx < searchHits.length) {
      const hit = searchHits[idx]
      onSelectHit(hit.sessionId, hit.messageId)
      onClose()
      return
    }
    const cmd = filteredCommands[idx - searchHits.length]
    if (cmd) {
      cmd.run()
      onClose()
    }
  }

  return (
    <div
      className="et-modal-backdrop"
      style={{ zIndex: 70 }}
      onClick={e => {
        if (e.target === e.currentTarget) onClose()
      }}
    >
      <section role="dialog" aria-modal="true" aria-label="全局命令与搜索" className="et-command-dialog">
        <div className="et-command-search-row">
          <Search size={18} />
          <input
            ref={inputRef}
            value={query}
            onChange={e => {
              setQuery(e.target.value)
              setActiveIndex(0)
            }}
            onKeyDown={e => {
              if (e.key === 'Escape') {
                e.preventDefault()
                onClose()
              } else if (e.key === 'ArrowDown' && totalItems > 0) {
                e.preventDefault()
                setActiveIndex(prev => (prev + 1) % totalItems)
              } else if (e.key === 'ArrowUp' && totalItems > 0) {
                e.preventDefault()
                setActiveIndex(prev => (prev - 1 + totalItems) % totalItems)
              } else if (e.key === 'Enter' && totalItems > 0) {
                e.preventDefault()
                triggerIndex(activeIndex)
              }
            }}
            placeholder="搜索历史对话内容、标题或输入快捷指令…"
          />
          {query && (
            <button type="button" className="et-drawer-search-clear" aria-label="清空" onClick={() => setQuery('')}>
              <X size={15} />
            </button>
          )}
          <kbd className="et-kbd">ESC</kbd>
        </div>

        <div className="et-command-list">
          {query.trim() && (
            <div className="et-command-group">
              <div className="et-command-group-title">消息与会话命中 ({searchHits.length})</div>
              {searchHits.length === 0 ? (
                <div className="et-command-empty">未在历史会话中匹配到「{query.trim()}」</div>
              ) : (
                searchHits.map((hit, idx) => (
                  <button
                    key={`${hit.sessionId}:${hit.messageId ?? 'title'}:${idx}`}
                    type="button"
                    className={`et-command-row ${idx === activeIndex ? 'is-active' : ''}`}
                    onClick={() => triggerIndex(idx)}
                  >
                    <MessageSquare size={15} />
                    <div className="et-command-row-body">
                      <div className="et-command-row-top">
                        <strong>{hit.sessionTitle}</strong>
                        <span className="et-command-badge">{hit.senderLabel}</span>
                      </div>
                      <small>{hit.snippet}</small>
                    </div>
                  </button>
                ))
              )}
            </div>
          )}

          {filteredCommands.length > 0 && (
            <div className="et-command-group">
              <div className="et-command-group-title">快捷操作</div>
              {filteredCommands.map((cmd, idx) => {
                const flatIndex = searchHits.length + idx
                const Icon = cmd.Icon
                return (
                  <button
                    key={cmd.id}
                    type="button"
                    className={`et-command-row ${flatIndex === activeIndex ? 'is-active' : ''}`}
                    onClick={() => triggerIndex(flatIndex)}
                  >
                    <Icon size={15} />
                    <div className="et-command-row-body">
                      <strong>{cmd.label}</strong>
                    </div>
                    <span className="et-command-badge">{cmd.hint}</span>
                  </button>
                )
              })}
            </div>
          )}
        </div>
      </section>
    </div>
  )
}
