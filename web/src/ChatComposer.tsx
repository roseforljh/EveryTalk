/* eslint-disable @next/next/no-img-element */
'use client'

import { useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react'
import {
  ArrowUp,
  Edit3,
  Camera,
  Check,
  FileText,
  Image as ImageIcon,
  Mic,
  Paperclip,
  Plus,
  Settings,
  SlidersHorizontal,
  Sparkles,
  Square,
  Terminal,
  UploadCloud,
  X,
} from 'lucide-react'
import type { SettingsTab } from './SettingsPanel'

export interface RatioMeta {
  ratio: string
  label: string
  size2k: string
  widthPx: number
  heightPx: number
}

export interface InstalledSkillOption {
  skillId: string
  name: string
  description: string
}

export interface AgentServerOption {
  id: string
  name: string
  host: string
  provider: string
  status: string
}

const COMPUTER_ACCENT_PALETTE = ['#009688', '#3B82F6', '#F59E0B', '#A855F7', '#EC4899', '#10B981']

export interface QueuedMessage { id: string; text: string; files: File[] }

/**
 * 底部输入栏组件（严格对齐安卓端最新 ChatInputArea.kt 一体式融合扩展胶囊设计）。
 * - 收起态：居中窄胶囊（52px 高，左右收窄），[ + ] [ 输入框 ] [ 语音/发送 ]；
 * - 展开态（聚焦、有草稿、有附件或有激活标签）：平滑扩宽与增高，文字区占上方，底部左 [+] + 功能标签 + 右发送钮；
 * - Web 增强：支持拖拽文件/图片上传、剪贴板粘贴图片、`/` 触发已安装技能补全列表。
 */
export function ChatComposer({
  queue,
  queuePaused,
  queueable,
  onQueueSend,
  onQueueEdit,
  onQueueRemove,
  ready,
  editing,
  onCancelEdit,
  busy,
  listening,
  remoteRunning,
  draft,
  onDraftChange,
  files,
  onFilesAdd,
  onFileRemove,
  onClearAll,
  imageMode,
  imageAspectRatio,
  imageQualitySize,
  currentRatioMeta,
  agentEnabled,
  agentMissingServer,
  servers,
  selectedServerIds,
  computerPickerOpen,
  promptEnabled,
  voiceChatEnabled,
  voiceTranscribing,
  fnPanelOpen,
  onToggleFnPanel,
  onCloseMenus,
  onToggleAgent,
  onOpenComputerPicker,
  onSelectComputer,
  onToggleVoiceChat,
  onOpenSystemPrompt,
  onOpenRatioDialog,
  onOpenSettings,
  onSend,
  onAbort,
  onStopRemote,
  onToggleVoice,
  onSwitchToTextModel,
  installedSkills,
  inputRef,
  fileInputRef,
  imageInputRef,
  cameraInputRef,
}: {
  /** 生成期间继续发送的消息，当前回复结束后依次发出。 */
  queue: QueuedMessage[]
  queuePaused: boolean
  queueable: boolean
  onQueueSend: (id: string) => void
  onQueueEdit: (id: string) => void
  onQueueRemove: (id: string) => void
  ready: boolean
  /** 正在编辑历史消息：原消息及后续回答只是隐藏，取消即可复原。 */
  editing: boolean
  onCancelEdit: () => void
  busy: boolean
  listening: boolean
  remoteRunning: boolean
  draft: string
  onDraftChange: (value: string) => void
  files: File[]
  onFilesAdd: (incoming: File[]) => void
  onFileRemove: (index: number) => void
  onClearAll: () => void
  imageMode: boolean
  imageAspectRatio: string
  imageQualitySize: '2K' | '4K'
  currentRatioMeta?: RatioMeta
  agentEnabled: boolean
  agentMissingServer: boolean
  servers: AgentServerOption[]
  selectedServerIds: string[]
  computerPickerOpen: boolean
  promptEnabled: boolean
  voiceChatEnabled: boolean
  voiceTranscribing?: boolean
  fnPanelOpen: boolean
  onToggleFnPanel: () => void
  onCloseMenus: () => void
  onToggleAgent: () => void
  onOpenComputerPicker: () => void
  onSelectComputer: (serverId: string) => void
  onToggleVoiceChat: () => void
  onOpenSystemPrompt: () => void
  onOpenRatioDialog: () => void
  onOpenSettings: (tab: SettingsTab) => void
  onSend: () => void
  onAbort: () => void
  onStopRemote: () => void
  onToggleVoice: () => void
  onSwitchToTextModel: () => void
  installedSkills: InstalledSkillOption[]
  inputRef: React.RefObject<HTMLTextAreaElement | null>
  fileInputRef: React.RefObject<HTMLInputElement | null>
  imageInputRef: React.RefObject<HTMLInputElement | null>
  cameraInputRef: React.RefObject<HTMLInputElement | null>
}) {
  const [multiline, setMultiline] = useState(false)
  const [draggingOver, setDraggingOver] = useState(false)
  const [selectedSkillIdx, setSelectedSkillIdx] = useState(0)
  const [dismissedSlash, setDismissedSlash] = useState(false)
  const filePreviews = useMemo(
    () =>
      files.map(file => ({
        file,
        isImage: file.type.startsWith('image/'),
        url: file.type.startsWith('image/') ? URL.createObjectURL(file) : '',
      })),
    [files]
  )

  useEffect(() => {
    return () => {
      filePreviews.forEach(item => {
        if (item.url) URL.revokeObjectURL(item.url)
      })
    }
  }, [filePreviews])

  // Slash 技能触发检测（对齐安卓端 ChatInputArea.kt findSkillSlashQuery）
  const slashMatch = useMemo(() => {
    if (imageMode || dismissedSlash) return undefined
    const m = /(?:^|\s)\/([^\s/]*)$/.exec(draft)
    if (!m) return undefined
    return { query: m[1].toLowerCase(), start: m.index + (m[0].startsWith(' ') ? 1 : 0) }
  }, [draft, imageMode, dismissedSlash])

  const skillCandidates = useMemo(() => {
    if (!slashMatch) return []
    const q = slashMatch.query
    return installedSkills
      .filter(s => !q || s.name.toLowerCase().includes(q) || s.description.toLowerCase().includes(q))
      .slice(0, 6)
  }, [slashMatch, installedSkills])

  useEffect(() => {
    setSelectedSkillIdx(0)
  }, [slashMatch?.query])

  const insertSkill = (skill: InstalledSkillOption) => {
    if (!slashMatch) return
    const prefix = draft.slice(0, slashMatch.start)
    onDraftChange(`${prefix}/${skill.name} `)
    setDismissedSlash(true)
    inputRef.current?.focus()
  }

  const hasActiveTags = Boolean(imageMode || agentEnabled || promptEnabled || voiceChatEnabled)
  const hasDraftContent = Boolean(draft.trim()) || files.length > 0
  const expanded = multiline || files.length > 0 || hasActiveTags

  // 单次 layoutEffect 合并单多行判断与高度测量，避免每次按键触发两次同步回流。
  useLayoutEffect(() => {
    const el = inputRef.current
    if (!el) return
    if (!draft) {
      el.style.height = '38px'
      if (multiline) setMultiline(false)
      return
    }
    el.style.height = '38px'
    const scrollHeight = el.scrollHeight
    const nextMultiline = draft.includes('\n') || scrollHeight > 44 || (multiline && (scrollHeight > 38 || draft.length >= 24))
    if (nextMultiline !== multiline) setMultiline(nextMultiline)
    el.style.height = `${Math.min(Math.max(scrollHeight, 38), 160)}px`
  }, [draft, multiline, inputRef])

  return (
    <div
      className={`et-composer-wrap ${draggingOver ? 'is-drag-over' : ''}`}
      onDragOver={e => {
        e.preventDefault()
        setDraggingOver(true)
      }}
      onDragLeave={e => {
        if (!e.currentTarget.contains(e.relatedTarget as Node)) {
          setDraggingOver(false)
        }
      }}
      onDrop={e => {
        e.preventDefault()
        setDraggingOver(false)
        const dropped = Array.from(e.dataTransfer.files ?? [])
        if (dropped.length > 0) onFilesAdd(dropped)
      }}
    >
      <div className="et-composer-area" onClick={e => e.stopPropagation()}>
        <input
          ref={fileInputRef}
          type="file"
          multiple
          className="et-hidden"
          onChange={e => {
            onFilesAdd(Array.from(e.target.files ?? []))
            e.target.value = ''
          }}
        />
        <input
          ref={imageInputRef}
          type="file"
          accept="image/*"
          multiple
          className="et-hidden"
          onChange={e => {
            onFilesAdd(Array.from(e.target.files ?? []))
            e.target.value = ''
          }}
        />
        <input
          ref={cameraInputRef}
          type="file"
          accept="image/*"
          capture="environment"
          className="et-hidden"
          onChange={e => {
            onFilesAdd(Array.from(e.target.files ?? []))
            e.target.value = ''
          }}
        />

        {draggingOver && (
          <div className="et-drop-hint">
            <UploadCloud size={18} />
            <span>松开鼠标即可添加到当前对话附件</span>
          </div>
        )}

        {editing && (
          <div className="et-edit-banner" role="status">
            <Edit3 size={14} />
            <span>正在编辑历史消息，发送后将替换它和后面的回答</span>
            <button type="button" title="复原原消息及后续回答" disabled={busy} onClick={onCancelEdit}>取消</button>
          </div>
        )}

        {queue.length > 0 && (
          <div className="et-queue" role="list" aria-label="排队的消息">
            {queuePaused && <p className="et-queue-hint">上一条回复没有完成，排队的消息已暂停</p>}
            {queue.map(item => (
              <div key={item.id} className="et-queue-item" role="listitem">
                <span className="et-queue-text">{item.text || item.files.map(file => file.name).join('、')}</span>
                {item.text && item.files.length > 0 && <span className="et-queue-files">{item.files.length} 个附件</span>}
                <button type="button" aria-label="立即发送" title={busy ? '停止当前回复并立即发送' : '立即发送'} onClick={() => onQueueSend(item.id)}><ArrowUp size={14} /></button>
                <button type="button" aria-label="编辑排队消息" title="编辑" onClick={() => onQueueEdit(item.id)}><Edit3 size={14} /></button>
                <button type="button" aria-label="删除排队消息" title="删除" onClick={() => onQueueRemove(item.id)}><X size={14} /></button>
              </div>
            ))}
          </div>
        )}

        {/* 待发送附件预览条（对齐安卓端 OptimizedMediaItemsList 100x80 卡片） */}
        <div className={`et-collapsible-block ${files.length > 0 ? 'is-open' : ''}`}>
          <div className="et-collapsible-inner">
            <div className="et-draft-files">
              {filePreviews.map(({ file, isImage, url }, index) => (
                <div key={`${file.name}:${index}`} className={`et-draft-file-card ${isImage ? 'is-image' : ''}`}>
                  {isImage && url ? (
                    <img src={url} alt={file.name} className="et-draft-file-thumb" />
                  ) : (
                    <FileText size={16} className="et-draft-file-icon" />
                  )}
                  <span title={file.name}>{file.name}</span>
                  <button
                    type="button"
                    className="et-draft-file-remove"
                    aria-label={`移除 ${file.name}`}
                    onClick={() => onFileRemove(index)}
                  >
                    <X size={12} />
                  </button>
                </div>
              ))}
            </div>
          </div>
        </div>

        {/* 一体式融合扩展胶囊（严格对齐 ChatInputArea.kt） */}
        <div className={`et-unified-composer ${expanded ? 'is-expanded' : 'is-collapsed'}`}>
          {/* Slash 技能快捷补全弹层 */}
          {skillCandidates.length > 0 && (
            <div className="et-floating-card align-bottom-left et-slash-popup" role="listbox" aria-label="可用技能列表">
              {skillCandidates.map((skill, idx) => (
                <button
                  key={skill.skillId}
                  type="button"
                  role="option"
                  aria-selected={idx === selectedSkillIdx}
                  className={`et-floating-item ${idx === selectedSkillIdx ? 'is-selected' : ''}`}
                  onMouseDown={e => {
                    e.preventDefault()
                    insertSkill(skill)
                  }}
                >
                  <Sparkles size={15} />
                  <div className="et-slash-item-text">
                    <strong>/{skill.name}</strong>
                    {skill.description && <small>{skill.description}</small>}
                  </div>
                </button>
              ))}
            </div>
          )}

          {/* 远程服务器就地选择卡片（1:1 对齐安卓端 ComputerSelectionCard） */}
          {computerPickerOpen && (
            <div className="et-floating-card align-bottom-left et-computer-picker" role="dialog" aria-label="选择远程服务器">
              {servers.length === 0 ? (
                <div className="et-computer-picker-empty">
                  <p>尚未添加远程服务器，请先配置 SSH 或 Cloudflare 节点</p>
                  <button
                    type="button"
                    className="et-primary-btn"
                    onClick={() => {
                      onCloseMenus()
                      onOpenSettings('servers')
                    }}
                  >
                    <Plus size={15} />
                    <span>添加远程服务器</span>
                  </button>
                </div>
              ) : (
                <>
                  <div className="et-computer-picker-grid">
                    {servers.map((srv, index) => {
                      const isSelected = selectedServerIds.includes(srv.id)
                      const isReady = srv.status === 'READY'
                      const accent = COMPUTER_ACCENT_PALETTE[index % COMPUTER_ACCENT_PALETTE.length]
                      return (
                        <button
                          key={srv.id}
                          type="button"
                          className={`et-computer-item ${isSelected ? 'is-selected' : ''} ${!isReady ? 'is-unavailable' : ''}`}
                          title={isReady ? `${srv.name} (${srv.host || srv.provider})` : `${srv.name} · 当前状态不可用 (${srv.status})`}
                          onClick={() => onSelectComputer(srv.id)}
                        >
                          <Terminal size={18} style={{ color: accent, opacity: isReady ? 1 : 0.42, flexShrink: 0 }} />
                          <span className="et-floating-item-label">{srv.name}</span>
                          {isSelected && <Check size={14} style={{ flexShrink: 0 }} />}
                        </button>
                      )
                    })}
                  </div>
                  <div className="et-floating-divider" style={{ margin: '6px 2px 4px' }} />
                  <button
                    type="button"
                    className="et-floating-item et-computer-manage"
                    onClick={() => {
                      onCloseMenus()
                      onOpenSettings('servers')
                    }}
                  >
                    <Settings size={14} />
                    <span className="et-floating-item-label">管理或添加服务器</span>
                  </button>
                </>
              )}
            </div>
          )}

          {/* 左侧 + 号功能菜单浮层 */}
          {fnPanelOpen && (
            <div className="et-floating-card align-bottom-left et-fn-panel" role="menu" aria-label="功能面板">
              {imageMode ? (
                <>
                  <button
                    type="button"
                    className="et-fn-row"
                    onClick={() => {
                      onCloseMenus()
                      onOpenRatioDialog()
                    }}
                  >
                    <span className="et-fn-icon" style={{ color: '#66B5FF' }}>
                      <SlidersHorizontal size={20} />
                    </span>
                    <span className="et-fn-label">画幅比例：{imageAspectRatio || '自动'}</span>
                  </button>
                  <button
                    type="button"
                    className="et-fn-row"
                    onClick={() => {
                      onCloseMenus()
                      onOpenRatioDialog()
                    }}
                  >
                    <span className="et-fn-icon" style={{ color: '#9C27B0' }}>
                      <Sparkles size={20} />
                    </span>
                    <span className="et-fn-label">图片清晰度：{imageQualitySize}</span>
                  </button>
                  <button
                    type="button"
                    className="et-fn-row"
                    onClick={() => {
                      onCloseMenus()
                      imageInputRef.current?.click()
                    }}
                  >
                    <span className="et-fn-icon" style={{ color: '#2CB334' }}>
                      <ImageIcon size={20} />
                    </span>
                    <span className="et-fn-label">选择参考图</span>
                  </button>
                  <button
                    type="button"
                    className="et-fn-row"
                    onClick={() => {
                      onCloseMenus()
                      cameraInputRef.current?.click()
                    }}
                  >
                    <span className="et-fn-icon" style={{ color: '#2196F3' }}>
                      <Camera size={20} />
                    </span>
                    <span className="et-fn-label">拍照</span>
                  </button>
                  <button
                    type="button"
                    className="et-fn-row"
                    onClick={() => {
                      onCloseMenus()
                      onOpenSettings('models')
                    }}
                  >
                    <span className="et-fn-icon" style={{ color: '#FF9800' }}>
                      <Settings size={20} />
                    </span>
                    <span className="et-fn-label">调整参数</span>
                  </button>
                </>
              ) : (
                <>
                  <button
                    type="button"
                    className="et-fn-row"
                    onClick={() => {
                      onCloseMenus()
                      imageInputRef.current?.click()
                    }}
                  >
                    <span className="et-fn-icon">
                      <ImageIcon size={20} />
                    </span>
                    <span className="et-fn-label">图片</span>
                  </button>
                  <button
                    type="button"
                    className="et-fn-row"
                    onClick={() => {
                      onCloseMenus()
                      cameraInputRef.current?.click()
                    }}
                  >
                    <span className="et-fn-icon">
                      <Camera size={20} />
                    </span>
                    <span className="et-fn-label">相机</span>
                  </button>
                  <button
                    type="button"
                    className="et-fn-row"
                    onClick={() => {
                      onCloseMenus()
                      fileInputRef.current?.click()
                    }}
                  >
                    <span className="et-fn-icon">
                      <Paperclip size={20} />
                    </span>
                    <span className="et-fn-label">附件</span>
                  </button>
                  <button type="button" className="et-fn-row" aria-pressed={voiceChatEnabled}
                    onClick={() => { onCloseMenus(); onToggleVoiceChat() }}>
                    <span className="et-fn-icon"><Mic size={19} /></span>
                    <span className="et-fn-label">语音对话</span>
                    {voiceChatEnabled && <Check size={16} color="#009688" />}
                  </button>
                  <button
                    type="button"
                    className="et-fn-row"
                    onClick={() => onToggleAgent()}
                  >
                    <span className="et-fn-icon" style={agentEnabled ? { color: '#009688' } : undefined}>
                      <Terminal size={19} />
                    </span>
                    <span className="et-fn-label" style={agentEnabled ? { color: '#009688', fontWeight: 600 } : undefined}>
                      远程代理
                    </span>
                    {agentEnabled && <Check size={16} color="#009688" />}
                  </button>
                  <button
                    type="button"
                    className="et-fn-row"
                    onClick={() => {
                      onCloseMenus()
                      onOpenSystemPrompt()
                    }}
                  >
                    <span className="et-fn-icon" style={promptEnabled ? { color: '#CE93D8' } : undefined}>
                      <Sparkles size={20} />
                    </span>
                    <span className="et-fn-label" style={promptEnabled ? { color: '#CE93D8', fontWeight: 600 } : undefined}>
                      系统提示词
                    </span>
                    {promptEnabled && <Check size={16} color="#CE93D8" />}
                  </button>
                </>
              )}
              {hasDraftContent && (
                <>
                  <div className="et-floating-divider" />
                  <button
                    type="button"
                    className="et-fn-row et-danger"
                    onClick={() => {
                      onCloseMenus()
                      onClearAll()
                    }}
                  >
                    <span className="et-fn-icon">
                      <X size={20} />
                    </span>
                    <span className="et-fn-label">清空内容</span>
                  </button>
                </>
              )}
            </div>
          )}

          {/* 文本输入区 */}
          <div className="et-unified-input-slot">
            <textarea
              ref={inputRef}
              value={draft}
              disabled={!ready || listening}
              aria-label="消息内容"
              rows={1}
              placeholder={
                voiceTranscribing
                  ? '正在调用 STT 识别语音…'
                  : listening
                    ? '正在聆听，再次点击麦克风结束并识别…'
                    : imageMode
                      ? '描述你想生成的图片…'
                      : voiceChatEnabled
                        ? '语音对话已开启 · 点击麦克风说话或直接输入…'
                        : ready
                          ? '发消息…  输入 / 插入技能'
                          : '正在打开工作区…'
              }
              onChange={e => {
                setDismissedSlash(false)
                onDraftChange(e.target.value)
              }}
              onPaste={e => {
                const pastedFiles = Array.from(e.clipboardData?.files ?? [])
                if (pastedFiles.length > 0) {
                  e.preventDefault()
                  onFilesAdd(pastedFiles)
                }
              }}
              onKeyDown={e => {
                if (skillCandidates.length > 0) {
                  if (e.key === 'ArrowDown') {
                    e.preventDefault()
                    setSelectedSkillIdx(prev => (prev + 1) % skillCandidates.length)
                    return
                  }
                  if (e.key === 'ArrowUp') {
                    e.preventDefault()
                    setSelectedSkillIdx(prev => (prev - 1 + skillCandidates.length) % skillCandidates.length)
                    return
                  }
                  if (e.key === 'Enter' && !e.shiftKey && !e.nativeEvent.isComposing) {
                    e.preventDefault()
                    insertSkill(skillCandidates[selectedSkillIdx] ?? skillCandidates[0])
                    return
                  }
                  if (e.key === 'Escape') {
                    e.preventDefault()
                    setDismissedSlash(true)
                    return
                  }
                }
                if (e.key === 'Escape' && editing && !busy) {
                  e.preventDefault()
                  onCancelEdit()
                  return
                }
                if (e.key === 'Enter' && !e.shiftKey && !e.nativeEvent.isComposing) {
                  e.preventDefault()
                  onSend()
                }
              }}
            />
          </div>

          {/* 左侧 + 按钮（收起态居中于左侧；展开态平滑移入底部行左下角） */}
          <div className="et-unified-plus-slot">
            <button
              type="button"
              className="et-plus-btn"
              data-menu-trigger="true"
              aria-label={fnPanelOpen ? '收起功能面板' : '打开更多功能'}
              title="更多功能"
              disabled={!ready || (busy && !queueable)}
              onClick={onToggleFnPanel}
            >
              <Plus size={22} className={`et-plus-icon ${fnPanelOpen ? 'is-open' : ''}`} />
            </button>
          </div>

          {/* 底部激活功能标签条（仅展开态展示） */}
          {expanded && (
            <div className="et-unified-tags-slot">
              <div className="et-active-tags">
                {imageMode && (
                  <div
                    className="et-active-tag is-ratio"
                    title={imageAspectRatio ? `画幅比例 ${imageAspectRatio} · 点击修改，点击 X 重置为自动` : '生图模式 · 点击选择画幅比例，点击 X 切回文本对话'}
                  >
                    <span className="et-active-tag-body" onClick={onOpenRatioDialog}>
                      <span
                        className="et-ratio-mini-box"
                        style={{
                          width: currentRatioMeta ? Math.round(currentRatioMeta.widthPx * 0.65) : 12,
                          height: currentRatioMeta ? Math.round(currentRatioMeta.heightPx * 0.65) : 12,
                        }}
                      />
                      <span>{imageAspectRatio ? `${imageAspectRatio} · ${imageQualitySize}` : `生图 · 自动 · ${imageQualitySize}`}</span>
                    </span>
                    <button
                      type="button"
                      className="et-active-tag-close"
                      aria-label={imageAspectRatio ? '重置画幅比例为自动' : '退出生图模式'}
                      onClick={e => {
                        e.stopPropagation()
                        if (imageAspectRatio) onOpenRatioDialog()
                        else onSwitchToTextModel()
                      }}
                    >
                      <X size={12} />
                    </button>
                  </div>
                )}

                {!imageMode && agentEnabled && (() => {
                  const selectedNames = servers
                    .filter(s => selectedServerIds.includes(s.id))
                    .map(s => s.name)
                  const agentTitle = selectedNames.length
                    ? `远程代理 (${selectedNames.join(', ')}) · 点击切换服务器，点击 X 关闭`
                    : '远程代理 · 点击选择服务器，点击 X 关闭'
                  return (
                    <div className="et-active-tag is-agent" title={agentTitle}>
                      <span className="et-active-tag-body" data-menu-trigger="true" onClick={onOpenComputerPicker}>
                        <Terminal size={13} />
                        <span>远程代理</span>
                      </span>
                      {agentMissingServer && <span className="et-tag-warning-dot" title="尚未选择可用服务器" />}
                      <button type="button" className="et-active-tag-close" aria-label="关闭远程代理" onClick={onToggleAgent}>
                        <X size={12} />
                      </button>
                    </div>
                  )
                })()}

                {promptEnabled && (
                  <div className="et-active-tag is-prompt" title="已启用系统提示词 · 点击编辑，点击 X 关闭">
                    <span className="et-active-tag-body" onClick={onOpenSystemPrompt}>
                      <Sparkles size={13} />
                      <span>系统提示词</span>
                    </span>
                    <button type="button" className="et-active-tag-close" aria-label="关闭系统提示词" onClick={onOpenSystemPrompt}>
                      <X size={12} />
                    </button>
                  </div>
                )}

                {!imageMode && voiceChatEnabled && (
                  <div className="et-active-tag is-voice" title="已开启语音对话模式 · 点击配置 STT/LLM/TTS，点击 X 关闭">
                    <span className="et-active-tag-body" onClick={() => onOpenSettings('voice')}>
                      <Mic size={13} />
                      <span>语音对话</span>
                    </span>
                    <button type="button" className="et-active-tag-close" aria-label="关闭语音对话" onClick={onToggleVoiceChat}>
                      <X size={12} />
                    </button>
                  </div>
                )}
              </div>
            </div>
          )}

          {/* 右侧发送/停止/语音圆钮（收起态居中于右侧；展开态平滑移入底部行右下角） */}
          <div className="et-unified-send-slot">
            {busy ? (
              <>
                <button type="button" className="et-send" aria-label="停止生成" title="停止生成" onClick={onAbort}>
                  <Square size={14} fill="currentColor" />
                </button>
                {queueable && hasDraftContent && (
                  <button type="button" className="et-send" aria-label="加入队列" title="当前回复结束后发送" onClick={onSend}>
                    <ArrowUp size={18} strokeWidth={2.5} />
                  </button>
                )}
              </>
            ) : remoteRunning && !hasDraftContent ? (
              <button
                type="button"
                className="et-send"
                aria-label="停止另一台设备上的生成"
                title="停止另一台设备上的生成"
                onClick={onStopRemote}
              >
                <Square size={14} fill="currentColor" />
              </button>
            ) : hasDraftContent ? (
              <button type="button" className="et-send" disabled={!ready} aria-label={imageMode ? '生成图片' : '发送消息'} onClick={onSend}>
                <ArrowUp size={18} strokeWidth={2.5} />
              </button>
            ) : (
              <button
                type="button"
                className={`et-send ${listening ? 'is-listening' : ''}`}
                disabled={!ready}
                aria-label={listening ? '停止语音输入' : '语音输入'}
                title={listening ? '停止语音输入' : '语音输入'}
                onClick={onToggleVoice}
              >
                <Mic size={18} />
              </button>
            )}
          </div>
        </div>
      </div>
    </div>
  )
}
