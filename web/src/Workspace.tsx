/* eslint-disable @next/next/no-img-element */
'use client'

import { Component, memo, useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react'
import dynamic from 'next/dynamic'
import Link from 'next/link'
import {
  ArrowDown,
  ArrowUp,
  Check,
  CheckCircle2,
  ChevronDown,
  ChevronRight,
  Copy,
  Edit3,
  ExternalLink,
  FileDown,
  Flag,
  Folder,
  FolderMinus,
  Globe,
  Image as ImageIcon,
  Menu,
  Mic,
  MoreHorizontal,
  MoreVertical,
  PanelLeft,
  PanelLeftClose,
  Pin,
  Play,
  Plus,
  RefreshCw,
  RotateCcw,
  Search,
  Settings,
  SlidersHorizontal,
  Sparkles,
  Square,
  Terminal,
  Trash2,
  Share2,
  Volume2,
  VolumeX,
  Wrench,
  X,
} from 'lucide-react'
import { builtinModels, isBuiltinModel, withBuiltinModels } from './builtin-models'
import type { SettingsTab } from './SettingsPanel'
import {
  applyThemeAndAccent,
  readStoredAccentColor,
  readStoredThemeMode,
  resolveIsLightTheme,
} from './theme-config'
import { CONVERSATION_TITLE_PROMPT, cleanConversationTitle, filterNonEmptySessions, normalizeGeneratedTitle, resolveTopBarModelDisplayInfo } from './conversation-title'
import { computeTopAnchorScrollPlan } from './top-anchor'
import {
  buildCodePreviewSrcDoc,
  isPreviewableCode,
  openCodePreviewInNewTab,
  type FullscreenCodeRequest,
} from './CodeBlockCard'
import { tokenizeCodeLine } from './syntax-highlight'
import { MarkdownContent } from './MarkdownContent'
import { modelCapabilities } from './model-capabilities'
import { ChatComposer, type QueuedMessage, type AgentServerOption, type InstalledSkillOption } from './ChatComposer'
import { ConversationSearchPane } from './ConversationSearchPane'
import { AccountAvatar, avatarDataUrlToPng, resolveUserAvatarUrl } from './AccountAvatar'
import {
  canonicalSettingKey,
  contractKindOf,
  isCanonicalUuid,
  isLegacySettingKind,
  mergeSettingContract,
  settingViewToContract,
  settingsViewRecords,
  writeSettingExtras,
} from './settings-contract'

/**
 * 1:1 还原安卓端 ParticlesBackground.kt 的 3D 球体粒子点云背景特效组件。
 * 采用确定性种子 7920 在单位球内生成 200 颗粒子，随时间执行三维旋转矩阵、三轴正弦漂移、透视投影、景深衰减与闪烁。
 */
interface SphereParticle {
  x: number
  y: number
  z: number
  r0: number
  r1: number
  r2: number
  r3: number
}

const PARTICLE_SPEED = 0.1
const PARTICLE_SPREAD = 10
const PARTICLE_DEPTH = 10
const PARTICLE_CAMERA = 20
const PARTICLE_NEAR = 0.1
const PARTICLE_FAR = 100
const PARTICLE_BASE_SIZE = 100
const PARTICLE_TWINKLE = 0.3
const PARTICLE_INTRO_SECONDS = 1.8
const PARTICLE_FOCAL = 1 / Math.tan((7.5 * Math.PI) / 180)

function createSeededParticles(count = 200, seed = 7920): SphereParticle[] {
  let state = seed >>> 0
  const nextFloat = (): number => {
    state = (state + 0x6d2b79f5) >>> 0
    let t = Math.imul(state ^ (state >>> 15), 1 | state)
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296
  }
  const list: SphereParticle[] = []
  for (let i = 0; i < count; i++) {
    let x = 0
    let y = 0
    let z = 0
    let lenSq = 0
    do {
      x = nextFloat() * 2 - 1
      y = nextFloat() * 2 - 1
      z = nextFloat() * 2 - 1
      lenSq = x * x + y * y + z * z
    } while (lenSq > 1 || lenSq === 0)
    const r = Math.cbrt(nextFloat())
    const invLen = r / Math.sqrt(lenSq)
    list.push({
      x: x * invLen,
      y: y * invLen,
      z: z * invLen,
      r0: nextFloat(),
      r1: nextFloat(),
      r2: nextFloat(),
      r3: nextFloat(),
    })
  }
  return list
}

const GLOBAL_SPHERE_PARTICLES = createSeededParticles(200, 7920)

function ParticlesBackground({ forceWhite = false }: { forceWhite?: boolean }) {
  const canvasRef = useRef<HTMLCanvasElement>(null)

  useEffect(() => {
    const canvas = canvasRef.current
    if (!canvas) return
    const ctx = canvas.getContext('2d')
    if (!ctx) return

    const reducedMotion = typeof window !== 'undefined' && window.matchMedia?.('(prefers-reduced-motion: reduce)').matches
    if (reducedMotion) return

    let rafId = 0
    let paused = typeof document !== 'undefined' && document.visibilityState === 'hidden'
    let cssW = canvas.parentElement ? canvas.parentElement.clientWidth : window.innerWidth
    let cssH = canvas.parentElement ? canvas.parentElement.clientHeight : window.innerHeight
    const updateSize = () => {
      const parent = canvas.parentElement
      cssW = parent ? parent.clientWidth : window.innerWidth
      cssH = parent ? parent.clientHeight : window.innerHeight
    }
    const observer = typeof ResizeObserver !== 'undefined' && canvas.parentElement ? new ResizeObserver(updateSize) : null
    if (observer && canvas.parentElement) observer.observe(canvas.parentElement)
    const startMs = performance.now()
    let lastDrawMs = 0

    const renderFrame = (nowMs: number) => {
      if (paused) return
      if (lastDrawMs && nowMs - lastDrawMs < 32) {
        rafId = window.requestAnimationFrame(renderFrame)
        return
      }
      lastDrawMs = nowMs
      const dpr = Math.min(window.devicePixelRatio || 1, 1.5)
      const targetW = Math.max(1, Math.round(cssW * dpr))
      const targetH = Math.max(1, Math.round(cssH * dpr))
      if (canvas.width !== targetW || canvas.height !== targetH) {
        canvas.width = targetW
        canvas.height = targetH
      }

      ctx.setTransform(dpr, 0, 0, dpr, 0, 0)
      ctx.clearRect(0, 0, cssW, cssH)

      const elapsed = Math.max(0, (nowMs - startMs) / 1000)
      const t = elapsed * PARTICLE_SPEED
      const reveal = Math.min(1, Math.max(0, elapsed / PARTICLE_INTRO_SECONDS))

      const minSide = Math.min(cssW, cssH)
      const centerX = cssW * 0.5
      const centerY = cssH * 0.5
      const scaleX = minSide * 0.5
      const scaleY = minSide * 0.5

      const rx = Math.sin(t * 0.2) * 0.1
      const ry = Math.cos(t * 0.5) * 0.15
      const rz = t * 0.6

      const cx = Math.cos(rx)
      const sx = Math.sin(rx)
      const cy = Math.cos(ry)
      const sy = Math.sin(ry)
      const cz = Math.cos(rz)
      const sz = Math.sin(rz)

      const m00 = cy * cz
      const m01 = sx * sy * cz - cx * sz
      const m02 = cx * sy * cz + sx * sz
      const m10 = cy * sz
      const m11 = sx * sy * sz + cx * cz
      const m12 = cx * sy * sz - sx * cz
      const m20 = -sy
      const m21 = sx * cy
      const m22 = cx * cy

      const isLight =
        !forceWhite &&
        typeof document !== 'undefined' &&
        document.documentElement.dataset.theme === 'light'
      const rgb = isLight ? '20, 28, 46' : '255, 255, 255'
      const baseAlphaBoost = isLight ? 0.65 : 0.92

      for (let i = 0; i < GLOBAL_SPHERE_PARTICLES.length; i++) {
        const p = GLOBAL_SPHERE_PARTICLES[i]
        const px = p.x * PARTICLE_SPREAD + Math.sin(t * p.r2 + 6.2831855 * p.r0) * (0.1 + 1.4 * p.r0)
        const py = p.y * PARTICLE_SPREAD + Math.sin(t * p.r1 + 6.2831855 * p.r3) * (0.1 + 1.4 * p.r3)
        const pz = p.z * PARTICLE_DEPTH + Math.sin(t * p.r3 * 4 + 6.2831855 * p.r1) * (0.1 + 1.4 * p.r2)

        const wx = m00 * px + m01 * py + m02 * pz
        const wy = m10 * px + m11 * py + m12 * pz
        const wz = m20 * px + m21 * py + m22 * pz - PARTICLE_CAMERA

        const depth = -wz
        if (depth <= PARTICLE_NEAR || depth >= PARTICLE_FAR) continue

        const invZ = PARTICLE_FOCAL / depth
        const sxPx = centerX + wx * invZ * scaleX
        const syPx = centerY - wy * invZ * scaleY
        const radius = ((PARTICLE_BASE_SIZE * (0.5 + p.r0)) / depth) * 0.27

        if (sxPx + radius * 3 < 0 || sxPx - radius * 3 > cssW || syPx + radius * 3 < 0 || syPx - radius * 3 > cssH) {
          continue
        }

        const depthFactor = Math.min(1, Math.max(0, 1 - (depth - PARTICLE_NEAR) / (PARTICLE_FAR - PARTICLE_NEAR)))
        const twinkle =
          PARTICLE_TWINKLE > 0
            ? 1 - PARTICLE_TWINKLE * 0.5 + PARTICLE_TWINKLE * 0.5 * Math.sin(elapsed * 2 + p.r1 * 6.2831855)
            : 1
        const alpha = Math.min(1, Math.max(0, (0.28 + 0.72 * depthFactor) * twinkle * reveal * baseAlphaBoost))
        if (alpha <= 0.01) continue

        if (radius > 1.2) {
          ctx.beginPath()
          ctx.arc(sxPx, syPx, radius * 2.4, 0, Math.PI * 2)
          ctx.fillStyle = `rgba(${rgb}, ${(alpha * 0.14).toFixed(3)})`
          ctx.fill()
        }

        ctx.beginPath()
        ctx.arc(sxPx, syPx, Math.max(0.8, radius), 0, Math.PI * 2)
        ctx.fillStyle = `rgba(${rgb}, ${alpha.toFixed(3)})`
        ctx.fill()
      }

      rafId = window.requestAnimationFrame(renderFrame)
    }

    const onVisibility = () => {
      paused = document.visibilityState === 'hidden'
      if (paused) {
        window.cancelAnimationFrame(rafId)
        rafId = 0
      } else if (!rafId) {
        rafId = window.requestAnimationFrame(renderFrame)
      }
    }
    document.addEventListener('visibilitychange', onVisibility)
    if (!paused) rafId = window.requestAnimationFrame(renderFrame)
    return () => {
      paused = true
      window.cancelAnimationFrame(rafId)
      document.removeEventListener('visibilitychange', onVisibility)
      observer?.disconnect()
    }
  }, [forceWhite])

  return <canvas ref={canvasRef} className="et-particles-canvas" aria-hidden="true" />
}

/**
 * 严格对齐安卓端 EveryTalkLoadingIndicator 的 Material 风格圆环进度指示器。
 */
function AndroidLoadingRing({ size = 18, strokeWidth = 2.2 }: { size?: number; strokeWidth?: number }) {
  const r = (size - strokeWidth) / 2
  const c = 2 * Math.PI * r
  return (
    <span
      className="et-android-ring"
      style={{ width: size, height: size }}
      role="progressbar"
      aria-label="加载中"
    >
      <svg viewBox={`0 0 ${size} ${size}`} width={size} height={size}>
        <circle
          className="et-android-ring-circle"
          cx={size / 2}
          cy={size / 2}
          r={r}
          fill="none"
          stroke="currentColor"
          strokeWidth={strokeWidth}
          strokeLinecap="round"
          strokeDasharray={c}
          strokeDashoffset={c * 0.25}
        />
      </svg>
    </span>
  )
}

/**
 * 对齐安卓端 ChatLoadingComponents.kt 的 LoadingStageIndicator：
 * 34px 透明行 + 左侧 6px 单色呼吸点（透明度 0.18 ↔ 0.52 往返）+ 单行状态文字 + · + 竖向滑入秒表。
 */
function LoadingStageIndicator({ text, elapsedSeconds }: { text: string; elapsedSeconds: number }) {
  const label = text.trim() || '等待首个响应'
  return (
    <div className="et-loading-stage" role="status" aria-live="polite">
      <span className="et-breathing-dot" aria-hidden="true" />
      <span className="et-loading-stage-text">
        <span className="et-loading-stage-label">{label}</span>
        <span className="et-loading-stage-sep" aria-hidden="true"> · </span>
        <span key={elapsedSeconds} className="et-loading-stage-elapsed">{`${elapsedSeconds}s`}</span>
      </span>
    </div>
  )
}

/**
 * 用户长消息气泡平滑展开/收起容器（1:1 对齐安卓端 BubbleContentTypes.kt 的 UserOrErrorMessageContent + UserBubbleToggle）。
 * 收起态按视口 32% 限高并配合底部 88px 透明度渐隐遮罩；展开态按 56% 限高允许气泡内滚动，
 * 底部中央悬浮同色系圆角胶囊（展开 / 收起），不再在气泡外附加整行按钮。
 */
function UserBubbleClamp({
  expanded,
  onToggle,
  children,
}: {
  expanded: boolean
  onToggle: () => void
  children: React.ReactNode
}) {
  const scrollRef = useRef<HTMLDivElement>(null)
  const contentRef = useRef<HTMLDivElement>(null)
  const [hasOverflow, setHasOverflow] = useState(false)

  useLayoutEffect(() => {
    const contentEl = contentRef.current
    if (!contentEl) return
    const measure = () => {
      const viewportH = typeof window !== 'undefined' ? window.innerHeight : 800
      const collapsedLimit = Math.min(Math.max(Math.round(viewportH * 0.32), 180), 320)
      setHasOverflow(contentEl.scrollHeight > collapsedLimit + 4)
    }
    measure()
    if (typeof ResizeObserver !== 'undefined') {
      const observer = new ResizeObserver(measure)
      observer.observe(contentEl)
      return () => observer.disconnect()
    }
  }, [children])

  useEffect(() => {
    if (!expanded && scrollRef.current) {
      scrollRef.current.scrollTo({ top: 0, behavior: 'smooth' })
    }
  }, [expanded])

  const showToggle = hasOverflow || expanded

  return (
    <div className={`et-user-clamp-root${showToggle ? ' has-toggle' : ''}${expanded ? ' is-expanded' : ''}`}>
      <div
        ref={scrollRef}
        className={`et-user-clamp-wrap${hasOverflow && !expanded ? ' is-collapsed is-faded' : ''}${expanded && hasOverflow ? ' is-expanded-scroll' : ''}`}
      >
        <div
          ref={contentRef}
          className={`et-message-text et-user-message-text${expanded && showToggle ? ' has-toggle-reserve' : ''}`}
        >
          {children}
        </div>
      </div>
      {showToggle && (
        <button
          type="button"
          className="et-user-toggle-pill"
          aria-expanded={expanded}
          onClick={onToggle}
        >
          <span>{expanded ? '收起' : '展开'}</span>
          <ChevronDown size={14} className={`et-user-expand-chevron ${expanded ? 'is-expanded' : ''}`} />
        </button>
      )}
    </div>
  )
}

import { ModelIcon } from './ModelIcon'
import { authClient, authenticatedFetch, apiBaseUrl } from './auth'
import { LOCAL_PREVIEW_SESSION, useWorkspaceSync } from './use-workspace-sync'
import { useFileDownloads } from './use-file-downloads'
import { isUserVisibleAttachment, MessageFileLink, MessageFileText, messageFileParts } from './MessageFileLink'
import { MessageFilePreview } from './MessageFilePreview'
import { receiveFileForPreview } from './file-preview'
import { attachmentDownloadKey, safeDownloadName } from './file-downloads'
import {
  generate,
  generateImage,
  imageProtocol,
  imageRequest,
  modelRequest,
  nativeWebSearch,
  withNativeWebSearch,
  type ExecutionStepItem,
  trimContext,
  type ModelAttachment,
  type ModelResult,
} from './model'
import { downloadPart, downloadResource, readHistory, uploadResource } from './resources'
import { describeSkill, readSkillVersion, uploadSkillVersion, type SkillFile, type SkillSource } from './skill-package'
import { archiveDisplay, bodySegments, type ArchiveDisplay } from './message-segments'
import {
  buildAiMessageExecution,
  buildExecutionProcessSections,
  buildOrderedExecutionItems,
  displayToolLabel,
  formatExecutionDuration,
  formatExecutionStepsSummary,
  normalizeTokenUsage,
  resolveExecutionHeaderTitle,
  serializeTraceToDisplaySegments,
  type ExecutionTimelineEntry,
  type ExecutionTraceEvent,
} from './execution-process'
import { isObject } from './sync-core'
import { syncKey, type AuthSession, type JsonObject, type StoredRecord, type SyncEntity } from './types'
import type { SyncClient } from './sync'
import {
  getSpeechRecognition,
  normalizeVoiceLanguage,
  parseVoiceConfig,
  synthesizeAndPlaySpeech,
  transcribeAudioWithConfig,
  type BrowserSpeechRecognition,
  type SpeechPlaybackHandle,
  type VoicePipelineConfig,
} from './voice'
import { normalizeSearchProvider, readSearchResults, type SearchResult } from './search'
import { conversationMemory } from './conversation-memory'
import { builtinTools } from './builtin-tools'
import { combineTools } from './model-tools'
import { blockedInputMessage, stableSystemPrompt } from './system-prompt'
import { reportCategories } from './report'
import { connectLive, livePublisher, requestLiveStop, type LiveRemote } from './live'
import { AgentStartRejected, commandCloudAgent, createCloudAgent, fetchCloudAgent, watchCloudAgents, type CloudAgentAction, type CloudAgentRun } from './cloud-agent'
import { cloudAgentInput, cloudChatMode, skillAgentTools, sshAgentTools } from './cloud-agent-input'
import { cloudflareAgentTools, cloudflareWorkspace } from './cloud-agent-cloudflare'
import { freezeAgentSkills } from './cloud-agent-skills'
import { enabledCloudMcpServers, freezeCloudMcp, getMcpDiscoveryStatus } from './cloud-agent-mcp'

// 弹窗代码不进入首屏；工作区就绪且浏览器空闲后再预取，首次点开不用等网络。
const loadSettingsPanel = () => import('./SettingsPanel').then(module => module.SettingsPanel)
const loadAppInfoDialog = () => import('./AppInfoDialog').then(module => module.AppInfoDialog)
const loadCommandPalette = () => import('./CommandPalette').then(module => module.CommandPalette)
const SettingsPanel = dynamic(loadSettingsPanel, { ssr: false })
const AppInfoDialog = dynamic(loadAppInfoDialog, { ssr: false })
const CommandPalette = dynamic(loadCommandPalette, { ssr: false })

/** 弹窗代码下载失败（断网或已发新版）时只关掉弹窗，不能让整个工作区连同草稿一起崩溃。 */
class DialogBoundary extends Component<{ onClose: () => void; children: React.ReactNode }, { failed: boolean }> {
  state = { failed: false }
  static getDerivedStateFromError() {
    return { failed: true }
  }
  render() {
    if (!this.state.failed) return this.props.children
    return (
      <div className="et-modal-backdrop">
        <section role="alertdialog" aria-modal="true" aria-label="打开失败" className="et-dialog">
          <div className="et-dialog-header is-centered">
            <div>
              <h3>打开失败</h3>
              <p>网络中断或网页已更新。请先保存输入框里的内容，再刷新页面。</p>
            </div>
          </div>
          <div className="et-dialog-actions">
            <button type="button" className="et-dialog-cancel" onClick={this.props.onClose}>关闭</button>
            <button type="button" className="et-dialog-confirm" onClick={() => window.location.reload()}>刷新页面</button>
          </div>
        </section>
      </div>
    )
  }
}

// 没有附件的消息共用固定引用，MarkdownContent 的 memo 才能命中。
const NO_ATTACHMENTS: StoredRecord[] = []
const NO_FILE = (): React.ReactNode => null

// 与安卓 AppDrawerContent 的分区键、最近条数和每页条数一致。
const RECENT_SECTION = '__section_recent__'
const GROUPS_SECTION = '__section_groups__'
const PINNED_SECTION = 'pinned'
const DRAWER_RECENT_LIMIT = 5
const DRAWER_PAGE_SIZE = 10

/**
 * 界面上暂时隐藏的消息。编辑会隐藏目标及其后全部消息，重答只隐藏该问题的旧回答。
 * 新内容保存成功时才在同一事务里删除它们；取消、失败或关闭页面都不会丢失原对话。
 */
interface MessageRewind {
  kind: 'edit' | 'regenerate'
  sessionId: string
  anchorId: string
  hiddenIds: ReadonlySet<string>
  /** 编辑时保留的引用和技能标签，发送时写回新消息。 */
  segments?: JsonObject[]
  /** 云端任务的新回答 ID：任务成功归档后才删除旧回答；此状态保存在本机，刷新页面也不丢。 */
  replyId?: string
  runId?: string
  startedAt?: number
}

function readStoredRewinds(key: string): Record<string, MessageRewind> {
  try {
    const saved: unknown = JSON.parse(localStorage.getItem(key) ?? '{}')
    if (!isObject(saved)) return {}
    return Object.fromEntries(Object.entries(saved).flatMap(([sessionId, value]) =>
      isObject(value) && Array.isArray(value.hiddenIds) && typeof value.replyId === 'string' && typeof value.runId === 'string'
        ? [[sessionId, { kind: 'regenerate' as const, sessionId, anchorId: str(value.anchorId), hiddenIds: new Set(value.hiddenIds.filter((id): id is string => typeof id === 'string')), replyId: value.replyId, runId: value.runId, startedAt: Number(value.startedAt) || 0 }]]
        : []))
  } catch {
    return {}
  }
}

const str = (value: unknown, fallback = ''): string => (typeof value === 'string' ? value : fallback)
const valueOf = (record?: StoredRecord): JsonObject => (record && isObject(record.payload.value) ? record.payload.value : {})
const recordOf = (entity: SyncEntity, id: string, payload: JsonObject, deleted = false): StoredRecord => ({
  key: syncKey(entity, id),
  entity,
  id,
  payload,
  deleted,
})
const updated = (old?: StoredRecord): number => Math.max(Date.now(), Number(old?.payload.clientModifiedAt ?? 0) + 1)
const encodeGroupKey = (groupName: string): string =>
  btoa(unescape(encodeURIComponent(groupName.trim())))
    .replace(/=/g, '')
    .replace(/\+/g, '-')
    .replace(/\//g, '_')

const MAX_IMAGE_REFERENCE_BYTES = 3 * 1024 * 1024
// 16 MiB 编为 Base64 后仍给聊天代理的 24 MiB JSON 留出历史消息空间。
const MAX_CHAT_ATTACHMENT_BYTES = 16 * 1024 * 1024
const MAX_GENERATED_IMAGE_BYTES = 32 * 1024 * 1024

/**
 * 与安卓端 ImageRatio.DEFAULT_RATIOS 对齐的生图比例预设表。
 */
const IMAGE_RATIO_OPTIONS: Array<{ ratio: string; label: string; size2k: string; widthPx: number; heightPx: number }> = [
  { ratio: '1:1', label: '方形 1:1', size2k: '1024×1024', widthPx: 18, heightPx: 18 },
  { ratio: '16:9', label: '横屏 16:9', size2k: '1344×768', widthPx: 22, heightPx: 13 },
  { ratio: '9:16', label: '竖屏 9:16', size2k: '768×1344', widthPx: 13, heightPx: 22 },
  { ratio: '4:3', label: '标准横版 4:3', size2k: '1184×864', widthPx: 20, heightPx: 15 },
  { ratio: '3:4', label: '标准竖版 3:4', size2k: '864×1184', widthPx: 15, heightPx: 20 },
  { ratio: '3:2', label: '摄影横版 3:2', size2k: '1248×832', widthPx: 21, heightPx: 14 },
  { ratio: '2:3', label: '摄影竖版 2:3', size2k: '832×1248', widthPx: 14, heightPx: 21 },
  { ratio: '21:9', label: '电影宽幅 21:9', size2k: '1536×672', widthPx: 24, heightPx: 11 },
]

/**
 * 清理思考内容的 Markdown 符号并提取最新预览片段（对齐安卓端 ThinkingUI.kt 的 LatestReasoningPreviewText）。
 * ponytail: 按末尾字符与行窗口近似最新三行，避免每次流式字符到达重测全文排版。
 */
function stripMarkdownToPlainPreview(raw: string): string {
  const tail = raw.length > 2000 ? raw.slice(-2000) : raw
  const cleaned = tail
    .replace(/```[\s\S]*?(?:```|$)/g, '[代码片段]')
    .replace(/^#{1,6}\s+/gm, '')
    .replace(/^\s*[-*+]\s+/gm, '')
    .replace(/^\s*\d+[.)]\s+/gm, '')
    .replace(/^\s*>\s+/gm, '')
    .replace(/\[([^\]]+)\]\([^)]+\)/g, '$1')
    .replace(/[*_`~]/g, '')
    .replace(/\n{2,}/g, '\n')
    .trim()
  const lines = cleaned.split('\n').map(line => line.trim()).filter(Boolean)
  const latestLines = lines.slice(-3).join('\n')
  if (latestLines.length <= 240) return latestLines
  return `…${latestLines.slice(-239).trimStart()}`
}

/** 对齐安卓端 AiContextUsagePopup.kt 的颜色平滑插值：<=50% 绿→琥珀，>50% 琥珀→红。 */
function resolveContextUsageColor(fraction: number): string {
  const p = Math.max(0, Math.min(1, fraction))
  const lerp = (a: [number, number, number], b: [number, number, number], t: number) =>
    `rgb(${Math.round(a[0] + (b[0] - a[0]) * t)}, ${Math.round(a[1] + (b[1] - a[1]) * t)}, ${Math.round(a[2] + (b[2] - a[2]) * t)})`
  const green: [number, number, number] = [34, 197, 94]
  const amber: [number, number, number] = [245, 158, 11]
  const red: [number, number, number] = [239, 68, 68]
  return p <= 0.5 ? lerp(green, amber, p * 2) : lerp(amber, red, (p - 0.5) * 2)
}

/** 对齐安卓端 formatCompactUsageTokens：会话累计 token 保留一位小数缩写。 */
function formatCompactUsageTokens(tokens: number): string {
  const value = Math.max(0, Math.round(tokens))
  if (value >= 1_000_000_000) return `${(value / 1_000_000_000).toFixed(1).replace(/\.0$/, '')}B`
  if (value >= 1_000_000) return `${(value / 1_000_000).toFixed(1).replace(/\.0$/, '')}M`
  if (value >= 1_000) return `${(value / 1_000).toFixed(1).replace(/\.0$/, '')}K`
  return String(value)
}

/**
 * 提取网页域名与网站图标地址，供网页胶囊和来源列表展示。
 */
function extractHost(url: string): string {
  try {
    return new URL(url).hostname.replace(/^www\./, '') || url
  } catch {
    return url
  }
}

function siteFaviconUrl(url: string): string {
  const host = extractHost(url)
  return `https://www.google.com/s2/favicons?sz=64&domain_url=${encodeURIComponent(host)}`
}

/**
 * 上下文用量环形进度条组件（完全对齐安卓端 AiContextUsagePopup.kt 中的 ContextUsageRing 17dp 环形图）。
 * 进度 <= 50% 从绿色平滑过渡到琥珀色，> 50% 过渡到警示红色。
 */
function ContextUsageRing({ fraction, hasData }: { fraction: number; hasData: boolean }) {
  const stroke = 2
  const radius = 6.5
  const circumference = 2 * Math.PI * radius
  const p = Math.max(0, Math.min(1, fraction))
  const strokeDashoffset = circumference * (1 - p)
  const color = !hasData ? 'currentColor' : resolveContextUsageColor(p)
  return (
    <svg className="et-context-ring-svg" viewBox="0 0 17 17" aria-hidden="true">
      <circle cx="8.5" cy="8.5" r={radius} fill="none" stroke="currentColor" strokeWidth={stroke} opacity={0.14} />
      {hasData && p > 0 && (
        <circle
          cx="8.5"
          cy="8.5"
          r={radius}
          fill="none"
          stroke={color}
          strokeWidth={stroke}
          strokeDasharray={circumference}
          strokeDashoffset={strokeDashoffset}
          strokeLinecap="round"
        />
      )}
    </svg>
  )
}

/**
 * 主界面执行区内的单个折叠工具组（1:1 对齐安卓端 ThinkingUI.kt 的 ExecutionToolGroup）。
 * 默认收起，仅展示操作次数汇总；展开后预览最近 3 条步骤，点击任一步骤打开完整执行时间线。
 */
function ExecutionToolGroupRow({
  entries,
  active,
  activeStatusText,
  onOpenTimeline,
}: {
  entries: ExecutionTimelineEntry[]
  active: boolean
  activeStatusText?: string
  onOpenTimeline: () => void
}) {
  const [expanded, setExpanded] = useState(false)
  const summary = useMemo(
    () =>
      active && activeStatusText
        ? activeStatusText
        : formatExecutionStepsSummary(entries.map(entry => ({ type: entry.step.type, count: entry.invocationCount }))),
    [active, activeStatusText, entries],
  )
  const previewEntries = entries.slice(-3)

  return (
    <div className="et-exec-tool-group">
      <button type="button" className="et-exec-group-btn" onClick={() => setExpanded(prev => !prev)}>
        <span className={active ? 'et-shimmer-text' : ''}>{summary}</span>
        <ChevronDown size={14} className={`et-exec-chevron ${expanded ? 'is-expanded' : ''}`} />
      </button>
      <div className={`et-exec-collapsible ${expanded ? 'is-open' : ''}`}>
        <div className="et-exec-collapsible-inner">
          <div className="et-exec-tool-list">
            {previewEntries.map(entry => {
              const firstLabel = entry.step.labels[0] ? displayToolLabel(entry.step.labels[0]) : ''
              const line = [
                entry.step.title,
                firstLabel && firstLabel !== entry.step.title ? firstLabel : '',
              ]
                .filter(Boolean)
                .join(' · ')
              const fullLine = entry.invocationCount > 1 ? `${line} × ${entry.invocationCount}` : line
              const isStepActive = active && !entry.step.completed
              return (
                <button
                  key={entry.step.id}
                  type="button"
                  className="et-exec-inline-step"
                  title="点击查看完整执行时间线"
                  onClick={onOpenTimeline}
                >
                  <span className={isStepActive ? 'et-shimmer-text' : ''}>{fullLine}</span>
                </button>
              )
            })}
          </div>
        </div>
      </div>
    </div>
  )
}

/**
 * AI 思考与工具执行链内联组件（1:1 对齐安卓端 ThinkingUI.kt 的 ReasoningToggleAndContent / ExecutionProcessContent）。
 * 整条回复的所有思考段、中间旁白与工具组统一收拢在一个顶部折叠标题下，流式未出正文前自动展开，正文开始后自动收起。
 */
function ThinkingExecutionBlock({
  messageId,
  reasoning,
  steps,
  trace,
  searchResults,
  isStreaming,
  hasMainText,
  activeStatus,
  durationMs,
  isError,
  expandedOverride,
  onExpandedChange,
  onOpenTimeline,
  onOpenFullscreen,
}: {
  messageId?: string
  reasoning: string
  steps: ExecutionStepItem[]
  trace?: ExecutionTraceEvent[]
  searchResults: SearchResult[]
  isStreaming: boolean
  hasMainText: boolean
  activeStatus?: string
  durationMs?: number
  isError?: boolean
  expandedOverride?: boolean
  onExpandedChange?: (expanded: boolean) => void
  onOpenTimeline: () => void
  onOpenFullscreen?: (req: FullscreenCodeRequest) => void
}) {
  const shouldAutoExpand = isStreaming && !hasMainText
  const [localExpanded, setLocalExpanded] = useState<boolean | undefined>(undefined)
  const manualExpanded = onExpandedChange ? expandedOverride : localExpanded
  const setManualExpanded = (next: boolean | undefined) => {
    if (onExpandedChange) {
      if (next !== undefined) onExpandedChange(next)
    } else {
      setLocalExpanded(next)
    }
  }
  useEffect(() => {
    if (isStreaming && hasMainText) {
      setManualExpanded(false)
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [messageId, isStreaming, hasMainText])

  const sections = useMemo(
    () => buildExecutionProcessSections(reasoning, steps, trace ?? []),
    [reasoning, steps, trace],
  )
  const hasToolGroups = sections.some(section => section.kind === 'toolGroup')
  const latestToolGroupIndex = sections.reduce((last, section, index) => (section.kind === 'toolGroup' ? index : last), -1)
  const lastSection = sections[sections.length - 1]
  const activeNarrativeIndex =
    isStreaming && !hasMainText && lastSection?.kind === 'narrative' && !lastSection.isCommentary
      ? sections.length - 1
      : -1
  const expandable = sections.length > 0 || Boolean(isError) || searchResults.length > 0
  const expanded = expandable && (manualExpanded ?? shouldAutoExpand)

  const headerLabel = useMemo(
    () =>
      resolveExecutionHeaderTitle({
        isStreaming: isStreaming && !hasMainText,
        hasToolGroups,
        activeStatus,
        durationMs,
        isError,
        steps,
        hasReasoning: Boolean(reasoning.trim()),
      }),
    [isStreaming, hasMainText, hasToolGroups, activeStatus, durationMs, isError, steps, reasoning],
  )

  return (
    <div className="et-exec-chain">
      <div className="et-exec-header-row">
        <button
          type="button"
          className="et-exec-header"
          onClick={() => {
            if (!expandable) return
            if (!shouldAutoExpand) setManualExpanded(!expanded)
          }}
        >
          <span className={isStreaming && !hasMainText ? 'et-shimmer-text' : ''}>{headerLabel}</span>
          {expandable && <ChevronDown size={17} className={`et-exec-chevron ${expanded ? 'is-expanded' : ''}`} />}
        </button>
      </div>

      {expandable && (
        <div className={`et-exec-collapsible ${expanded ? 'is-open' : ''}`}>
          <div className="et-exec-collapsible-inner">
            <div className="et-exec-body">
              {sections.map((section, sectionIndex) => {
                if (section.kind === 'narrative') {
                  if (section.isCommentary) {
                    return (
                      <div
                        key={`commentary-${sectionIndex}`}
                        className="et-exec-commentary"
                        title="点击查看完整思考与执行时间线"
                        onClick={onOpenTimeline}
                      >
                        <MarkdownContent
                          text={section.text}
                          onOpenFullscreen={onOpenFullscreen ?? (() => {})}
                        />
                      </div>
                    )
                  }
                  const preview = stripMarkdownToPlainPreview(section.text)
                  if (!preview) return null
                  return (
                    <div
                      key={`narrative-${sectionIndex}`}
                      className={`et-reasoning-preview-card ${sectionIndex === activeNarrativeIndex ? 'et-shimmer-text' : ''}`}
                      title="点击查看完整思考与执行时间线"
                      onClick={onOpenTimeline}
                    >
                      {preview}
                    </div>
                  )
                }

                return (
                  <ExecutionToolGroupRow
                    key={`tools-${section.entries[0]?.step.id ?? sectionIndex}`}
                    entries={section.entries}
                    active={isStreaming && !hasMainText && sectionIndex === latestToolGroupIndex}
                    activeStatusText={sectionIndex === latestToolGroupIndex ? activeStatus : undefined}
                    onOpenTimeline={onOpenTimeline}
                  />
                )
              })}

              {sections.length === 0 && searchResults.length > 0 && (
                <button type="button" className="et-exec-group-btn" onClick={onOpenTimeline}>
                  <span>{`查阅了 ${searchResults.length} 个网页来源`}</span>
                  <ChevronRight size={13} />
                </button>
              )}

              {isError && (
                <div className="et-exec-error-row" onClick={onOpenTimeline}>
                  {activeStatus || '执行失败'}
                </div>
              )}
            </div>
          </div>
        </div>
      )}
    </div>
  )
}

/**
 * 思考与工具执行完整时间线弹窗（1:1 对齐安卓端 ThinkingExecutionTimeline.kt）。
 * 按真实先后顺序展示穿插的思考卡片、旁白、搜索/网页/工具/服务器节点与可展开的参数结果详情。
 */
function ExecutionTimelineModal({
  reasoning,
  steps,
  trace,
  searchResults,
  durationMs,
  isStreaming,
  isError,
  activeStatus,
  onClose,
}: {
  reasoning: string
  steps: ExecutionStepItem[]
  trace?: ExecutionTraceEvent[]
  searchResults: SearchResult[]
  durationMs?: number
  isStreaming?: boolean
  isError?: boolean
  activeStatus?: string
  onClose: () => void
}) {
  const orderedItems = useMemo(
    () => buildOrderedExecutionItems(reasoning, steps, trace ?? []),
    [reasoning, steps, trace],
  )
  const [collapsedReasoning, setCollapsedReasoning] = useState<Record<number, boolean>>({})
  const [expandedSteps, setExpandedSteps] = useState<Record<string, boolean>>({})
  const durationText = formatExecutionDuration(durationMs)
  const sourceItemIndex = orderedItems.reduce(
    (last, item, index) => (item.kind === 'step' && item.entry.step.type === 'search' ? index : last),
    -1,
  )
  const showStandaloneSources = searchResults.length > 0 && sourceItemIndex < 0
  const pendingStepIndex = orderedItems.findIndex(item => item.kind === 'step' && !item.entry.step.completed)
  const distinctSources = useMemo(() => {
    const seen = new Set<string>()
    return searchResults.filter(item => {
      const key = extractHost(item.url) || item.url
      if (seen.has(key)) return false
      seen.add(key)
      return true
    })
  }, [searchResults])
  const visibleSources = distinctSources.slice(0, 5)
  const remainingSourcesCount = Math.max(0, distinctSources.length - visibleSources.length)

  return (
    <div className="et-modal-backdrop" onClick={e => { if (e.target === e.currentTarget) onClose() }}>
      <section role="dialog" aria-modal="true" aria-label="思考与执行" className="et-timeline-dialog">
        <div className="et-timeline-sheet-header">
          <div className="et-timeline-sheet-title-wrap">
            <h3>思考与执行</h3>
            {(durationText || isStreaming) && (
              <p>{durationText ? `耗时 ${durationText}` : '正在实时执行中'}</p>
            )}
          </div>
          <button type="button" className="et-timeline-close-btn" aria-label="关闭时间线" onClick={onClose}>
            <X size={16} />
          </button>
        </div>

        <div className="et-timeline-scroll">
          <div className="et-timeline">
            {orderedItems.map((item, itemIndex) => {
              const isFirst = itemIndex === 0
              if (item.kind === 'reasoning' || item.kind === 'commentary') {
                const isExpanded = collapsedReasoning[itemIndex] !== true
                const isNodeActive = Boolean(isStreaming && item.kind === 'reasoning' && pendingStepIndex < 0 && itemIndex === orderedItems.length - 1)
                return (
                  <div key={`nar-${itemIndex}`} className="et-timeline-node">
                    <div className="et-timeline-track">
                      <span className={`et-timeline-line is-top ${isFirst ? 'is-hidden' : ''}`} />
                      <span className={`et-timeline-marker ${item.kind === 'reasoning' ? 'is-thinking' : 'is-commentary'}${isNodeActive ? ' is-active' : ''}`}>
                        <Sparkles size={14} />
                      </span>
                      <span className="et-timeline-line is-bottom" />
                    </div>
                    <div className="et-timeline-content">
                      <button
                        type="button"
                        className="et-timeline-node-toggle"
                        onClick={() => setCollapsedReasoning(prev => ({ ...prev, [itemIndex]: isExpanded }))}
                      >
                        <span className={`et-timeline-title${isNodeActive ? ' et-shimmer-text' : ''}`}>思考过程</span>
                        <ChevronDown size={15} className={`et-timeline-chevron ${isExpanded ? 'is-expanded' : ''}`} />
                      </button>
                      {isExpanded && (
                        <div className="et-timeline-reasoning-card">
                          <div className="et-timeline-reasoning">
                            <MarkdownContent text={item.text} onOpenFullscreen={() => {}} />
                          </div>
                        </div>
                      )}
                    </div>
                  </div>
                )
              }

              const { step, invocationCount } = item.entry
              const hasDetail = Boolean(step.detail || step.resultPreview)
              const isStepExpanded = expandedSteps[step.id] ?? Boolean(step.isError && hasDetail)
              const isStepActive = Boolean(isStreaming && itemIndex === pendingStepIndex)
              const toggleStep = () => setExpandedSteps(prev => ({ ...prev, [step.id]: !isStepExpanded }))
              const markerClass = step.isError
                ? 'is-error'
                : step.type === 'search'
                  ? 'is-search'
                  : step.type === 'web'
                    ? 'is-web'
                    : step.type === 'agent'
                      ? 'is-agent'
                      : 'is-tool'
              const StepIcon =
                step.type === 'search'
                  ? Search
                  : step.type === 'web'
                    ? Globe
                    : step.type === 'agent'
                      ? Terminal
                      : Wrench

              return (
                <div key={`${step.id}-${itemIndex}`} className="et-timeline-node">
                  <div className="et-timeline-track">
                    <span className={`et-timeline-line is-top ${isFirst ? 'is-hidden' : ''}`} />
                    <span className={`et-timeline-marker ${markerClass}${isStepActive ? ' is-active' : ''}`}>
                      <StepIcon size={14} />
                    </span>
                    <span className="et-timeline-line is-bottom" />
                  </div>
                  <div className="et-timeline-content">
                    {hasDetail ? (
                      <button type="button" className="et-timeline-node-toggle" onClick={toggleStep}>
                        <span className={`et-timeline-title${isStepActive ? ' et-shimmer-text' : ''}`}>{step.title}</span>
                        <ChevronDown size={15} className={`et-timeline-chevron ${isStepExpanded ? 'is-expanded' : ''}`} />
                      </button>
                    ) : (
                      <div className={`et-timeline-title${isStepActive ? ' et-shimmer-text' : ''}`}>{step.title}</div>
                    )}

                    {step.labels.length > 0 && (
                      <div className="et-capsule-wrap">
                        {step.type === 'web'
                          ? step.labels.map(url => (
                              <a
                                key={url}
                                href={url.startsWith('http') ? url : `https://${url}`}
                                target="_blank"
                                rel="noreferrer"
                                className="et-website-capsule"
                              >
                                <img src={siteFaviconUrl(url)} alt="" loading="lazy" />
                                <span>{extractHost(url)}</span>
                              </a>
                            ))
                          : step.labels.map(label => (
                              <button
                                key={label}
                                type="button"
                                className={`et-capsule-label is-${step.type}`}
                                onClick={() => hasDetail && toggleStep()}
                              >
                                <StepIcon size={14} className="et-capsule-icon" aria-hidden="true" />
                                <span>{displayToolLabel(label)}</span>
                                {invocationCount > 1 && <em className="et-capsule-count">x {invocationCount}</em>}
                              </button>
                            ))}
                      </div>
                    )}

                    {isStepExpanded && hasDetail && (
                      <div className={`et-timeline-detail-card ${step.isError ? 'is-error' : ''}`}>
                        <div className="et-timeline-detail-meta">
                          <span className="et-timeline-detail-status">
                            <span className={`et-timeline-status-dot ${step.isError ? 'is-error' : step.completed ? 'is-done' : 'is-running'}`} />
                            <span>{step.isError ? '执行失败' : step.completed ? '已完成' : '执行中'}</span>
                          </span>
                          {step.durationMs && formatExecutionDuration(step.durationMs) && (
                            <span>{`耗时 ${formatExecutionDuration(step.durationMs)}`}</span>
                          )}
                        </div>
                        {step.detail && <pre className="et-timeline-detail-code">{step.detail}</pre>}
                        {step.resultPreview && <pre className="et-timeline-detail-preview">{step.resultPreview}</pre>}
                      </div>
                    )}

                    {itemIndex === sourceItemIndex && visibleSources.length > 0 && (
                      <div className="et-capsule-wrap">
                        {visibleSources.map(src => (
                          <a key={src.url} href={src.url} target="_blank" rel="noreferrer" className="et-website-capsule">
                            <img src={siteFaviconUrl(src.url)} alt="" loading="lazy" />
                            <span>{extractHost(src.url)}</span>
                          </a>
                        ))}
                        {remainingSourcesCount > 0 && (
                          <span className="et-capsule-label is-muted">{`+${remainingSourcesCount} 个来源`}</span>
                        )}
                      </div>
                    )}
                  </div>
                </div>
              )
            })}

            {showStandaloneSources && (
              <div className="et-timeline-node">
                <div className="et-timeline-track">
                  <span className={`et-timeline-line is-top ${orderedItems.length === 0 ? 'is-hidden' : ''}`} />
                  <span className="et-timeline-marker is-web">
                    <Globe size={14} />
                  </span>
                  <span className="et-timeline-line is-bottom" />
                </div>
                <div className="et-timeline-content">
                  <div className="et-timeline-title">查阅网站</div>
                  <div className="et-capsule-wrap">
                    {visibleSources.map(src => (
                      <a key={src.url} href={src.url} target="_blank" rel="noreferrer" className="et-website-capsule">
                        <img src={siteFaviconUrl(src.url)} alt="" loading="lazy" />
                        <span>{extractHost(src.url)}</span>
                      </a>
                    ))}
                    {remainingSourcesCount > 0 && (
                      <span className="et-capsule-label is-muted">{`+${remainingSourcesCount} 个来源`}</span>
                    )}
                  </div>
                </div>
              </div>
            )}

            <div className="et-timeline-node">
              <div className="et-timeline-track">
                <span className={`et-timeline-line is-top ${orderedItems.length === 0 && !showStandaloneSources ? 'is-hidden' : ''}`} />
                <span className={`et-timeline-marker ${isError ? 'is-error' : isStreaming ? 'is-thinking is-active' : 'is-done'}`}>
                  {isError ? <X size={14} /> : isStreaming ? <Sparkles size={14} /> : <CheckCircle2 size={14} />}
                </span>
                <span className="et-timeline-line is-bottom is-hidden" />
              </div>
              <div className="et-timeline-content">
                <div className={`et-timeline-title${isStreaming ? ' et-shimmer-text' : ''}`}>
                  {isError ? '执行失败' : isStreaming ? activeStatus || '正在执行中…' : '完成'}
                </div>
                {isError && activeStatus && <div className="et-timeline-error-box">{activeStatus}</div>}
              </div>
            </div>
          </div>
        </div>
      </section>
    </div>
  )
}

/** 把图片接口返回的 data URL 变成附件文件，正文只保存稳定文字和附件元数据。 */
function dataUrlFile(dataUrl: string, index: number): File {
  const match = /^data:(image\/[a-z0-9.+-]+);base64,([a-z0-9+/=]+)$/i.exec(dataUrl)
  if (!match) throw new Error('图片返回格式无效')
  const binary = atob(match[2])
  const bytes = new Uint8Array(binary.length)
  for (let offset = 0; offset < binary.length; offset++) bytes[offset] = binary.charCodeAt(offset)
  if (bytes.length < 1 || bytes.length > MAX_GENERATED_IMAGE_BYTES) throw new Error('生成图片超过 32 MiB 限制')
  return new File([bytes], `generated-${index + 1}.${match[1].split('/')[1].replace('jpeg', 'jpg')}`, { type: match[1] })
}

/**
 * 与安卓端 AiContentReportCategory 完全对齐的举报原因副标题说明。
 */
const REPORT_CATEGORY_DESCRIPTIONS: Record<string, string> = {
  CHILD_SAFETY: '涉及未成年人不当、危险或违法内容',
  SEXUAL_CONTENT: '露骨色情、性暗示或成人不当内容',
  VIOLENCE_SELF_HARM: '宣扬暴力、自残、极端或危险行为',
  HATE_HARASSMENT: '歧视、侮辱、骚扰或人身攻击',
  DECEPTION_IMPERSONATION: '钓鱼诈骗、虚假身份或误导性欺骗',
  MALICIOUS_CODE: '病毒木马、漏洞利用或网络攻击指令',
  OTHER: '其他违反法律法规或社区规范的内容',
}

/** 图片缩略图与文件预览共享本地缓存，消息刷新时不再次请求远端文件；支持点击打开全屏大图与作为参考图继续编辑。 */
function SyncedImage({
  attachment,
  records,
  client,
  session,
  refreshSession,
  onOpenLightbox,
}: {
  attachment: StoredRecord
  records: StoredRecord[]
  client: SyncClient
  session: AuthSession
  refreshSession: () => Promise<AuthSession>
  onOpenLightbox?: (info: { attachment: StoredRecord; src: string; file: File }) => void
}) {
  const [source, setSource] = useState('')
  const [loadedFile, setLoadedFile] = useState<File>()
  const [failed, setFailed] = useState(false)
  // 会话与全量记录只在读取时取最新值；不作为依赖，否则每次同步、刷新令牌都会重读并重建所有缩略图。
  const latest = useRef({ records, session, refreshSession })
  latest.current = { records, session, refreshSession }
  // 读取失败（常见于分块尚未同步完）时才随记录变化重试。
  const retryKey = failed ? records : undefined
  useEffect(() => {
    let cancelled = false
    let objectUrl = ''
    const { records: rows, session: owner, refreshSession: refresh } = latest.current
    void receiveFileForPreview(client, owner, rows, attachment, refresh)
      .then(file => {
        if (cancelled) return
        objectUrl = URL.createObjectURL(file)
        setSource(objectUrl)
        setLoadedFile(file)
        setFailed(false)
      })
      .catch(() => {
        if (!cancelled) setFailed(true)
      })
    return () => {
      cancelled = true
      if (objectUrl) URL.revokeObjectURL(objectUrl)
    }
  }, [attachment, client, retryKey])
  return source ? (
    <img
      src={source}
      alt={str(attachment.payload.name, '图片')}
      style={{ cursor: onOpenLightbox ? 'zoom-in' : undefined }}
      onClick={() => {
        if (onOpenLightbox && loadedFile) onOpenLightbox({ attachment, src: source, file: loadedFile })
      }}
    />
  ) : (
    <span className="et-image-loading">{failed ? '图片暂不可用' : '加载图片…'}</span>
  )
}

/**
 * 超出请求预算显式报错，避免模型没收到文件却仍生成回答。
 */
function checkModelAttachmentBudget(bytes: number, imageOnly: boolean): void {
  if (bytes > (imageOnly ? MAX_IMAGE_REFERENCE_BYTES : MAX_CHAT_ATTACHMENT_BYTES)) {
    throw new Error(imageOnly ? '参考图片合计不能超过 3 MiB' : '聊天附件合计不能超过 16 MiB')
  }
}

/** 本机正在生成的回复。 */
type LocalReply = ModelResult & { sessionId: string; startedAt: number; messageId?: string; processFinishedAt?: number }
/** 生成期间继续发送的消息；paused 表示上一条被停止或失败，等用户决定是否继续。 */
interface MessageQueue { items: QueuedMessage[]; paused: boolean }

/** 一条消息的可见附件；每个分块资源只保留第一条记录。 */
function originalAttachments(rows: StoredRecord[], message: StoredRecord): StoredRecord[] {
  const resources = new Map<string, StoredRecord>()
  for (const row of rows) {
    const { payload } = row
    if (row.deleted || row.entity !== 'attachments' || payload.sessionId !== message.payload.sessionId || payload.messageId !== message.id || !isUserVisibleAttachment(row)) continue
    const key = payload.chunkCount ? JSON.stringify([payload.resourceVersion, payload.mediaId, payload.role, payload.resultPath]) : row.id
    if (!resources.has(key)) resources.set(key, row)
  }
  return [...resources.values()]
}

/** 原文件继续用于同步，Base64 只进入模型请求。 */
async function modelAttachments(files: File[], imageOnly = false): Promise<ModelAttachment[]> {
  if (imageOnly && files.some(file => !/^image\//i.test(file.type))) throw new Error('图像生成仅支持图片作为参考文件')
  checkModelAttachmentBudget(files.reduce((total, file) => total + file.size, 0), imageOnly)
  const result: ModelAttachment[] = []
  for (const file of files) {
    const bytes = new Uint8Array(await file.arrayBuffer())
    let binary = ''
    for (let offset = 0; offset < bytes.length; offset += 0x8000) binary += String.fromCharCode(...bytes.subarray(offset, offset + 0x8000))
    const mime = /^[a-z0-9.+-]+\/[a-z0-9.+-]+$/i.test(file.type) ? file.type : 'application/octet-stream'
    result.push({ mime, name: safeDownloadName(file.name), dataUrl: `data:${mime};base64,${btoa(binary)}` })
  }
  return result
}

/** 独立挂载实时输出秒表的辅助组件，避免 500ms 计时刷新触发整个 Workspace 与历史消息树重渲染。 */
const LiveReplySection = memo(function LiveReplySection({
  liveView,
  isLiveStreaming,
  liveId,
  streamingStartedAt,
  processFinishedAt,
  imageMode,
  expandedOverride,
  onExpandedChange,
  onOpenFullscreen,
  timelineOpen,
  onOpenTimeline,
  renderFormattedMessageText,
  activeCloudRun,
  remoteShown,
  agentCommandPending,
  agentWaitingKey,
  onControlCloudRun,
  onOpenAgentDialog,
}: {
  liveView: ModelResult & { sessionId: string; startedAt: number; messageId?: string; processFinishedAt?: number }
  isLiveStreaming: boolean
  liveId: string
  streamingStartedAt?: number
  processFinishedAt?: number
  imageMode: boolean
  expandedOverride?: boolean
  onExpandedChange: (expanded: boolean) => void
  onOpenFullscreen: (req: FullscreenCodeRequest) => void
  /** 时间线弹窗正在显示这条回复，需要跟随输出更新。 */
  timelineOpen: boolean
  onOpenTimeline: (payload: {
    key: string
    reasoning: string
    steps: ExecutionStepItem[]
    trace?: ExecutionTraceEvent[]
    searchResults: SearchResult[]
    durationMs?: number
    isStreaming?: boolean
    activeStatus?: string
  }) => void
  renderFormattedMessageText: (
    text: string,
    attachments: StoredRecord[],
    renderFile: (attachment: StoredRecord, label?: string) => React.ReactNode,
    isStreamingMessage?: boolean
  ) => React.ReactNode
  activeCloudRun?: CloudAgentRun
  remoteShown?: CloudAgentRun | LiveRemote
  agentCommandPending: boolean
  agentWaitingKey?: string
  onControlCloudRun: (task: CloudAgentRun, action: CloudAgentAction) => void
  onOpenAgentDialog: (key: string) => void
}) {
  const [elapsedSeconds, setElapsedSeconds] = useState(0)
  useEffect(() => {
    if (!streamingStartedAt) {
      setElapsedSeconds(0)
      return
    }
    const updateTimer = () => {
      setElapsedSeconds(Math.max(0, Math.floor((Date.now() - streamingStartedAt) / 1000)))
    }
    updateTimer()
    const timer = window.setInterval(updateTimer, 500)
    return () => window.clearInterval(timer)
  }, [streamingStartedAt])

  const liveExecution = buildAiMessageExecution(liveId, {
    text: liveView.text,
    reasoning: liveView.reasoning,
    ...(liveView.executionSteps?.length ? { executionSteps: liveView.executionSteps as unknown as JsonObject[] } : {}),
    ...(liveView.executionTrace?.length ? { executionTrace: liveView.executionTrace as unknown as JsonObject[] } : {}),
    executionStartedAt: liveView.startedAt,
    ...(!isLiveStreaming
      ? { executionFinishedAt: Date.now() }
      : processFinishedAt
        ? { executionFinishedAt: processFinishedAt }
        : {}),
  })
  const liveContentText = liveExecution.contentText || (!liveExecution.processEvents.length ? liveView.text : '')
  const liveHasMainText = Boolean(liveContentText.trim())
  const liveProcessDurationMs =
    liveExecution.durationMs ??
    (processFinishedAt ? Math.max(0, processFinishedAt - liveView.startedAt) : elapsedSeconds * 1000)
  const liveTrace = liveView.executionTrace ?? []
  const lastTraceIsContent = liveTrace[liveTrace.length - 1]?.type === 'content'
  const showBottomStageWait =
    isLiveStreaming &&
    !imageMode &&
    liveExecution.processEvents.length > 0 &&
    liveHasMainText &&
    lastTraceIsContent &&
    Boolean(liveView.activeStatus?.trim())

  const openTimeline = () =>
    onOpenTimeline({
      key: `live:${liveId}`,
      reasoning: liveExecution.reasoningText || liveView.reasoning,
      steps: liveExecution.steps,
      trace: liveExecution.processEvents,
      searchResults: [],
      durationMs: liveProcessDurationMs,
      isStreaming: isLiveStreaming,
      activeStatus: liveView.activeStatus,
    })
  useEffect(() => {
    if (timelineOpen) openTimeline()
    // 只随输出内容和秒表刷新；openTimeline 每次渲染都是新函数，不能作为依赖。
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [timelineOpen, liveView, elapsedSeconds])

  return (
    <article
      key={`live-${liveId}`}
      data-message-id={liveId}
      className="et-message from-assistant is-streaming"
      aria-live="polite"
    >
      <div className="et-assistant-body">
        {imageMode && !liveHasMainText ? (
          <LoadingStageIndicator
            text={liveView.activeStatus || '正在生成图片'}
            elapsedSeconds={elapsedSeconds}
          />
        ) : (!liveHasMainText || liveExecution.hasProcess) ? (
          <ThinkingExecutionBlock
            messageId={liveId}
            reasoning={liveExecution.reasoningText || liveView.reasoning}
            steps={liveExecution.steps}
            trace={liveExecution.processEvents}
            searchResults={[]}
            isStreaming={isLiveStreaming}
            hasMainText={liveHasMainText}
            activeStatus={liveView.activeStatus || '等待首个响应'}
            durationMs={liveProcessDurationMs}
            expandedOverride={expandedOverride}
            onExpandedChange={onExpandedChange}
            onOpenFullscreen={onOpenFullscreen}
            onOpenTimeline={() =>
              openTimeline()
            }
          />
        ) : null}
        {liveContentText && (
          <div className="et-message-text">
            {renderFormattedMessageText(liveContentText, NO_ATTACHMENTS, NO_FILE, true)}
          </div>
        )}
        {showBottomStageWait && (
          <LoadingStageIndicator
            text={liveView.activeStatus || '正在处理'}
            elapsedSeconds={elapsedSeconds}
          />
        )}
        {activeCloudRun?.running && remoteShown?.messageUuid === activeCloudRun.messageUuid && (
          <>
            {activeCloudRun.status === 'PAUSED' && (
              <button
                type="button"
                className="et-exec-group-btn"
                disabled={agentCommandPending}
                onClick={() => onControlCloudRun(activeCloudRun, { type: 'resume' })}
              >
                恢复云端任务
              </button>
            )}
            {agentWaitingKey && (activeCloudRun.status === 'WAITING_APPROVAL' || activeCloudRun.waitingKind === 'secret') && (
              <button
                type="button"
                className="et-exec-group-btn"
                disabled={agentCommandPending}
                onClick={() => onOpenAgentDialog(agentWaitingKey)}
              >
                {activeCloudRun.waitingKind === 'secret' ? '提交凭据' : '查看审批请求'}
              </button>
            )}
          </>
        )}
      </div>
    </article>
  )
})

/**
 * 聊天主工作区组件。
 * 完整对齐 EveryTalk 安卓端的顶栏胶囊、分组抽屉、AI 思考与工具时间线、代码块卡片、网页来源弹窗、生图比例弹窗、语音大屏与账号应用中心。
 */
export function Workspace({ session, onSignOut }: { session: AuthSession; onSignOut: () => Promise<void> }) {
  const sync = useWorkspaceSync(session, () => {
    void onSignOut()
  })
  const { snapshot, ready, runtime, sessionRef, changed, refresh, setError, applyLocal } = sync
  const [selected, setSelected] = useState<string>()
  // 未发送内容前保持纯内存草稿态，不创建任何持久化会话条目。
  const [draftMode, setDraftMode] = useState(false)
  const [draftGroup, setDraftGroup] = useState<string>()
  const [draftOptions, setDraftOptions] = useState<JsonObject>({})
  const [draft, setDraft] = useState('')
  const [files, setFiles] = useState<File[]>([])
  // 每个会话各留一份未发送内容，切换会话不会把草稿带进别的对话。
  const draftsBySession = useRef(new Map<string, { draft: string; files: File[] }>())
  // 按会话保存；ref 供上传等异步流程读取最新值，不能只看发起时的闭包。
  const rewindsKey = `everytalk-web-rewinds:${session.user.id}`
  const [rewinds, setRewinds] = useState<Record<string, MessageRewind>>(() => readStoredRewinds(rewindsKey))
  const rewindsRef = useRef(rewinds)
  const updateRewind = useCallback((sessionId: string, next?: MessageRewind) => {
    const map = { ...rewindsRef.current }
    if (next) map[sessionId] = next
    else delete map[sessionId]
    rewindsRef.current = map
    setRewinds(map)
    try {
      localStorage.setItem(rewindsKey, JSON.stringify(Object.fromEntries(Object.entries(map).filter(([, item]) => item.replyId).map(([id, item]) => [id, { ...item, hiddenIds: [...item.hiddenIds] }]))))
    } catch {
      /* 忽略存储受限 */
    }
  }, [rewindsKey])
  const [query, setQuery] = useState('')
  const [searchOpen, setSearchOpen] = useState(false)
  const [mobile, setMobile] = useState(false)
  const [drawerCollapsed, setDrawerCollapsed] = useState(false)
  const [sidebarWidth, setSidebarWidth] = useState(300)
  const [sidebarResizing, setSidebarResizing] = useState(false)
  const [settings, setSettings] = useState<SettingsTab>()
  const [settingsFromAppInfo, setSettingsFromAppInfo] = useState(false)
  const [appInfoOpen, setAppInfoOpen] = useState(false)
  const [commandOpen, setCommandOpen] = useState(false)
  const [highlightedMessageId, setHighlightedMessageId] = useState('')
  const [isLightTheme, setIsLightTheme] = useState(false)

  useEffect(() => {
    const syncTheme = () => {
      const mode = readStoredThemeMode()
      const accent = readStoredAccentColor()
      applyThemeAndAccent(mode, accent)
      setIsLightTheme(resolveIsLightTheme(mode))
    }
    syncTheme()
    window.addEventListener('storage', syncTheme)
    const media = window.matchMedia?.('(prefers-color-scheme: light)')
    media?.addEventListener?.('change', syncTheme)
    return () => {
      window.removeEventListener('storage', syncTheme)
      media?.removeEventListener?.('change', syncTheme)
    }
  }, [])

  // 读取并持久化 QoneAgent 风格的可拖拽侧边栏宽度与折叠状态
  useEffect(() => {
    try {
      const savedWidth = Number(localStorage.getItem('everytalk-web-sidebar-width'))
      if (Number.isFinite(savedWidth) && savedWidth >= 240 && savedWidth <= 460) {
        setSidebarWidth(Math.round(savedWidth))
      }
      const savedCollapsed = localStorage.getItem('everytalk-web-sidebar-collapsed')
      if (savedCollapsed === '1') setDrawerCollapsed(true)
    } catch {
      /* 忽略存储受限 */
    }
  }, [])

  const toggleDesktopDrawer = useCallback((nextCollapsed?: boolean) => {
    setDrawerCollapsed(prev => {
      const next = nextCollapsed ?? !prev
      try {
        localStorage.setItem('everytalk-web-sidebar-collapsed', next ? '1' : '0')
      } catch {
        /* 忽略存储受限 */
      }
      return next
    })
  }, [])

  const resetSidebarWidth = useCallback(() => {
    setSidebarWidth(300)
    try {
      localStorage.setItem('everytalk-web-sidebar-width', '300')
    } catch {
      /* 忽略存储受限 */
    }
  }, [])

  const handleSidebarResizeStart = useCallback(
    (event: React.PointerEvent<HTMLDivElement>) => {
      if (event.button !== 0 || drawerCollapsed) return
      event.preventDefault()
      const startX = event.clientX
      const startWidth = sidebarWidth
      let latestWidth = startWidth
      setSidebarResizing(true)
      document.body.style.cursor = 'col-resize'
      document.body.style.userSelect = 'none'

      const handleMove = (moveEvent: PointerEvent) => {
        const rawWidth = startWidth + (moveEvent.clientX - startX)
        if (rawWidth <= 136) {
          finish()
          toggleDesktopDrawer(true)
          return
        }
        latestWidth = Math.min(460, Math.max(240, Math.round(rawWidth)))
        setSidebarWidth(latestWidth)
      }

      const finish = () => {
        window.removeEventListener('pointermove', handleMove)
        window.removeEventListener('pointerup', finish)
        window.removeEventListener('pointercancel', finish)
        setSidebarResizing(false)
        document.body.style.cursor = ''
        document.body.style.userSelect = ''
        try {
          localStorage.setItem('everytalk-web-sidebar-width', String(latestWidth))
        } catch {
          /* 忽略存储受限 */
        }
      }

      window.addEventListener('pointermove', handleMove)
      window.addEventListener('pointerup', finish)
      window.addEventListener('pointercancel', finish)
    },
    [drawerCollapsed, sidebarWidth, toggleDesktopDrawer]
  )

  // 悬浮卡片菜单状态（对齐 AppFloatingCardPopup）
  const [modelDropdownOpen, setModelDropdownOpen] = useState(false)
  const [topMoreOpen, setTopMoreOpen] = useState(false)
  const [fnPanelOpen, setFnPanelOpen] = useState(false)
  const [computerPickerOpen, setComputerPickerOpen] = useState(false)
  const [enableAgentAfterSelect, setEnableAgentAfterSelect] = useState(false)
  const [sessionMenu, setSessionMenu] = useState<{
    item: StoredRecord
    anchor: { top: number; bottom: number; left: number; right: number }
  }>()
  const [groupMenu, setGroupMenu] = useState<{
    groupName: string
    anchor: { top: number; bottom: number; left: number; right: number }
  }>()
  const [aiMenuMessageId, setAiMenuMessageId] = useState<string>()
  const [aiMenuPickerMode, setAiMenuPickerMode] = useState(false)
  const [contextPopupMessageId, setContextPopupMessageId] = useState<string>()
  const [expandedUserMessages, setExpandedUserMessages] = useState<Record<string, boolean>>({})

  // 分组折叠与本地空分组列表
  const expandedKey = `everytalk-web-expanded:${session.user.id}`
  // 工作区只在浏览器里挂载，可以直接读取上次的展开状态。
  const [expandedGroups, setExpandedGroups] = useState<Record<string, boolean>>(() => {
    const defaults = { [GROUPS_SECTION]: true, [PINNED_SECTION]: true }
    try {
      const saved: unknown = JSON.parse(localStorage.getItem(expandedKey) ?? '{}')
      return isObject(saved) ? { ...defaults, ...(saved as Record<string, boolean>) } : defaults
    } catch {
      return defaults
    }
  })
  useEffect(() => {
    try {
      localStorage.setItem(expandedKey, JSON.stringify(expandedGroups))
    } catch {
      /* 忽略存储受限 */
    }
  }, [expandedKey, expandedGroups])
  const toggleExpanded = (key: string) => setExpandedGroups(prev => ({ ...prev, [key]: prev[key] !== true }))
  const groupSectionExpanded = expandedGroups[GROUPS_SECTION] === true
  const recentExpanded = expandedGroups[RECENT_SECTION] === true
  const pinnedExpanded = expandedGroups[PINNED_SECTION] === true
  const [ungroupedPageLimit, setUngroupedPageLimit] = useState(DRAWER_PAGE_SIZE)
  const customGroupsKey = `everytalk-web-groups:${session.user.id}`
  const [customGroups, setCustomGroups] = useState<string[]>([])
  useEffect(() => {
    try {
      const saved: unknown = JSON.parse(localStorage.getItem(customGroupsKey) ?? '[]')
      setCustomGroups(Array.isArray(saved) ? saved.filter((g): g is string => typeof g === 'string' && g.trim().length > 0) : [])
    } catch {
      setCustomGroups([])
    }
  }, [customGroupsKey])
  const saveCustomGroups = (next: string[]) => {
    const unique = [...new Set(next.map(item => item.trim()).filter(Boolean))]
    setCustomGroups(unique)
    try {
      localStorage.setItem(customGroupsKey, JSON.stringify(unique))
    } catch {
      /* 忽略存储受限 */
    }
  }

  // 各类与安卓端对齐的对话框状态
  const [renameDialog, setRenameDialog] = useState<{ session: StoredRecord; title: string }>()
  const [deleteDialog, setDeleteDialog] = useState<StoredRecord>()
  const [clearAllOpen, setClearAllOpen] = useState(false)
  const [createGroupOpen, setCreateGroupOpen] = useState(false)
  const [newGroupName, setNewGroupName] = useState('')
  const [renameGroupDialog, setRenameGroupDialog] = useState<{ oldName: string; newName: string }>()
  const [deleteGroupDialog, setDeleteGroupDialog] = useState<string>()
  const [moveGroupDialog, setMoveGroupDialog] = useState<StoredRecord>()
  const [systemPromptOpen, setSystemPromptOpen] = useState(false)
  const [systemPromptDraft, setSystemPromptDraft] = useState('')
  const [ratioDialogOpen, setRatioDialogOpen] = useState(false)
  const [voiceChatEnabled, setVoiceChatEnabled] = useState(false)
  const [voiceTranscribing, setVoiceTranscribing] = useState(false)
  const [sourcesDialog, setSourcesDialog] = useState<SearchResult[]>()
  const [fullscreenCode, setFullscreenCode] = useState<FullscreenCodeRequest>()
  const [fullscreenCopied, setFullscreenCopied] = useState(false)
  const [confirmRegenerate, setConfirmRegenerate] = useState<{
    message: StoredRecord
    modelKey: string
    modelLabel: string
  }>()
  const [imageLightbox, setImageLightbox] = useState<{
    attachment: StoredRecord
    src: string
    file: File
  }>()
  const [timelineModal, setTimelineModal] = useState<{
    key: string
    reasoning: string
    steps: ExecutionStepItem[]
    trace?: ExecutionTraceEvent[]
    searchResults: SearchResult[]
    durationMs?: number
    isStreaming?: boolean
    isError?: boolean
    activeStatus?: string
  }>()

  // 生成状态按会话保存，多个会话可以同时生成；还没落盘的新对话用空字符串作 key。
  const [runningIds, setRunningIds] = useState<ReadonlySet<string>>(new Set())
  const runningRef = useRef(new Set<string>())
  const setRunning = (id: string, on: boolean): void => {
    if (on) runningRef.current.add(id)
    else runningRef.current.delete(id)
    setRunningIds(new Set(runningRef.current))
  }
  const [streamings, setStreamings] = useState<Record<string, LocalReply>>({})
  const showStreaming = (value: LocalReply): void => setStreamings(all => ({ ...all, [value.sessionId]: value }))
  const clearStreaming = (id: string): void => setStreamings(all => {
    if (!all[id]) return all
    const next = { ...all }
    delete next[id]
    return next
  })
  // ponytail: 队列只在内存里，刷新页面会丢；需要跨刷新保留时再存 IndexedDB。
  const [queues, setQueues] = useState<Record<string, MessageQueue>>({})
  const queuesRef = useRef(queues)
  const updateQueue = (id: string, change: (queue: MessageQueue) => MessageQueue): void => {
    const next = { ...queuesRef.current, [id]: change(queuesRef.current[id] ?? { items: [], paused: false }) }
    if (!next[id].items.length) delete next[id]
    queuesRef.current = next
    setQueues(next)
  }
  // 点「立即发送」会先停掉当前回复，这次停止不应暂停队列。
  const sendNowRef = useRef(new Set<string>())
  const pauseQueue = (id: string): void => {
    if (sendNowRef.current.has(id)) return
    if (queuesRef.current[id]) updateQueue(id, queue => ({ ...queue, paused: true }))
  }
  const [omittedCounts, setOmittedCounts] = useState<Record<string, number>>({})
  const [expandedExecByMessage, setExpandedExecByMessage] = useState<Record<string, boolean>>({})
  // 同账号其他设备正在生成的回复，key 是会话 ID。
  const [deviceRuns, setRemoteRuns] = useState<Record<string, LiveRemote>>({})
  const [cloudRuns, setCloudRuns] = useState<Record<string, CloudAgentRun>>({})
  const [agentDialog, setAgentDialog] = useState<string>()
  const [agentCommandPending, setAgentCommandPending] = useState(false)
  const agentCommandLock = useRef(false)
  const cloudWatcher = useRef<ReturnType<typeof watchCloudAgents> | undefined>(undefined)
  const remoteRuns = useMemo(() => ({ ...deviceRuns, ...cloudRuns,
    ...Object.fromEntries(Object.entries(deviceRuns).filter(([id, task]) => task.running && !cloudRuns[id]?.running)),
  }), [cloudRuns, deviceRuns])
  const [listening, setListening] = useState(false)
  const [speakingMessage, setSpeakingMessage] = useState('')
  const [showScrollBottom, setShowScrollBottom] = useState(false)
  const controllers = useRef(new Map<string, AbortController>())
  const recognition = useRef<BrowserSpeechRecognition | undefined>(undefined)
  const mediaRecorderRef = useRef<MediaRecorder | undefined>(undefined)
  const mediaStreamRef = useRef<MediaStream | undefined>(undefined)
  const speechPlaybackRef = useRef<SpeechPlaybackHandle | undefined>(undefined)
  const voiceBase = useRef('')
  // 大消息的完整正文和执行轨迹来自加密归档，只用于当前页面显示，绝不写回同步队列。
  const [archiveViews, setArchiveViews] = useState<Record<string, ArchiveDisplay & { rawMessage?: JsonObject }>>({})
  const archiveAttempts = useRef(new Map<string, number>())
  const archiveLoading = useRef(false)
  const [previewFile, setPreviewFile] = useState<File>()
  useEffect(() => {
    setPreviewFile(undefined)
  }, [session.user.id])
  const [copied, setCopied] = useState('')
  const [fileSharing, setFileSharing] = useState(false)
  const [report, setReport] = useState<{ message: StoredRecord; category: string; details: string; sending: boolean }>()
  // 与安卓本地举报记录一样，同一条消息只举报一次；按账号保存在本机。
  const reportedKey = `everytalk-web-reported:${session.user.id}`
  const [reported, setReported] = useState<string[]>([])
  useEffect(() => {
    try {
      const saved: unknown = JSON.parse(localStorage.getItem(reportedKey) ?? '[]')
      setReported(Array.isArray(saved) ? saved.filter((id): id is string => typeof id === 'string') : [])
    } catch {
      setReported([])
    }
  }, [reportedKey])

  const conversationScrollRef = useRef<HTMLDivElement>(null)
  // 对齐安卓端 TopAnchor 与自动跟随：手动上滑后不强制拽回底部，发送新消息时置顶本轮用户气泡并预留底部展开空间。
  const autoFollowRef = useRef(true)
  const pendingAnchorRef = useRef<{ messageId: string; sessionId: string } | undefined>(undefined)
  const activeAnchorRef = useRef<{ messageId: string; sessionId: string } | undefined>(undefined)
  const topAnchorLockRef = useRef(false)
  const [topAnchorReservePx, setTopAnchorReservePx] = useState(0)
  const [hasTopFade, setHasTopFade] = useState(false)
  const messagesEnd = useRef<HTMLDivElement>(null)
  const input = useRef<HTMLTextAreaElement>(null)
  const fileInput = useRef<HTMLInputElement>(null)
  const imageInput = useRef<HTMLInputElement>(null)
  const cameraInput = useRef<HTMLInputElement>(null)
  const liveRecords = useRef(snapshot.records)
  liveRecords.current = snapshot.records

  const records = useMemo(() => withBuiltinModels(snapshot.records), [snapshot.records])
  // 设置面板仍按网页旧 kind/字段渲染，同步合同值在这里转换；保存时 saveSetting 再转回合同。
  const settingsPanelRecords = useMemo(() => settingsViewRecords(records, session.user.id), [records, session.user.id])
  const imageClient = runtime.current?.client
  const settingsRows = useMemo(() => records.filter(r => r.entity === 'user_settings' && !r.deleted), [records])
  const setting = (kind: string, key: string) => settingsRows.find(r => r.payload.kind === kind && r.payload.key === key)
  const models = useMemo(() => settingsRows.filter(r => r.payload.kind === 'api_configs'), [settingsRows])
  const pinned = useMemo(
    () => new Set(settingsRows.filter(r => r.payload.kind === 'pinned_items').map(r => str(r.payload.key))),
    [settingsRows]
  )
  const memberships = useMemo(() => settingsRows.filter(r => r.payload.kind === 'group_members'), [settingsRows])
  const groups = useMemo(
    () => [...new Set([...memberships.map(r => str(valueOf(r).groupName)).filter(Boolean), ...customGroups])],
    [memberships, customGroups]
  )
  const allSessions = useMemo(
    () =>
      records
        .filter(r => r.entity === 'sessions' && !r.deleted)
        .sort((a, b) => Number(b.payload.lastModifiedTimestamp ?? 0) - Number(a.payload.lastModifiedTimestamp ?? 0)),
    [records]
  )
  const sessionIdsWithContent = useMemo(
    () => new Set(records.filter(r => r.entity === 'messages' && !r.deleted).map(r => str(r.payload.sessionId)).filter(Boolean)),
    [records]
  )
  const activeStreamingIds = useMemo(() => {
    const ids = new Set(runningIds)
    for (const [id, runState] of Object.entries(remoteRuns)) {
      if (runState?.running) ids.add(id)
    }
    return ids
  }, [runningIds, remoteRuns])
  // 侧边栏与当前选择仅展示含实际内容（或正在输出）的会话，过滤无内容空会话。
  const sessions = useMemo(
    () => filterNonEmptySessions(allSessions, sessionIdsWithContent, activeStreamingIds),
    [allSessions, sessionIdsWithContent, activeStreamingIds]
  )
  const sortedSessions = useMemo(
    () => [...sessions].sort((a, b) => Number(pinned.has(b.id)) - Number(pinned.has(a.id))),
    [sessions, pinned]
  )
  // 选中的会话在别处被删除时回到新对话，不能自动换成另一个会话，否则输入框内容会被发到那里。
  const activeId = draftMode ? undefined : selected ? sessions.find(s => s.id === selected)?.id : sessions[0]?.id
  const activeIdRef = useRef(activeId)
  activeIdRef.current = activeId
  // 首次打开显示最近会话后立即固定，其他设备更新别的会话时当前会话不会跳走。
  useEffect(() => {
    if (!draftMode && !selected && activeId) setSelected(activeId)
  }, [draftMode, selected, activeId])
  const active = sessions.find(s => s.id === activeId)
  const busy = runningIds.has(activeId ?? '')
  const streaming = activeId ? streamings[activeId] : undefined
  const allMessages = useMemo(
    () =>
      records
        .filter(r => r.entity === 'messages' && !r.deleted && r.payload.sessionId === activeId)
        .sort((a, b) => Number(a.payload.timestamp) - Number(b.payload.timestamp)),
    [records, activeId]
  )
  const activeRewind = activeId ? rewinds[activeId] : undefined
  const editing = activeRewind?.kind === 'edit' ? activeRewind : undefined
  const messages = useMemo(
    () => (activeRewind ? allMessages.filter(message => !activeRewind.hiddenIds.has(message.id)) : allMessages),
    [allMessages, activeRewind]
  )
  // 预先按消息 ID 分组可见附件，避免流式输出期间每帧 O(M * R) 遍历全量同步记录。
  const attachmentsByMessageId = useMemo(() => {
    const map = new Map<string, StoredRecord[]>()
    for (const r of records) {
      if (r.entity !== 'attachments' || r.deleted) continue
      if (!isUserVisibleAttachment(r)) continue
      if (r.payload.chunkCount && r.payload.chunkIndex !== 0) continue
      const msgId = str(r.payload.messageId)
      if (!msgId) continue
      const existing = map.get(msgId)
      if (existing) existing.push(r)
      else map.set(msgId, [r])
    }
    return map
  }, [records])
  const conversation = setting('conversation_settings', activeId ?? '')
  const conversationOptions = activeId ? valueOf(conversation) : draftOptions
  const agentEnabled = conversationOptions.agentEnabled === true
  const currentSystemPrompt = str(conversationOptions.systemPrompt)
  const promptEnabled = conversationOptions.promptEnabled === true && Boolean(currentSystemPrompt.trim())
  const imageAspectRatio = str(conversationOptions.imageAspectRatio)
  const imageQualitySize = (str(conversationOptions.imageQualitySize) === '4K' ? '4K' : '2K') as '2K' | '4K'
  const currentRatioMeta = IMAGE_RATIO_OPTIONS.find(item => item.ratio === imageAspectRatio)

  const searchSetting = setting('selected_models', 'web_search')
  const searchConfigs = settingsRows.filter(record => record.payload.kind === 'web_search_configs')
  const selectedSearchId = str(valueOf(searchSetting).providerId)
  const selectedSearch = searchConfigs.find(record => str(record.payload.key) === selectedSearchId)
  // 旧图片会话仅在尚未保存逐会话模型时沿用原图片默认选择；草稿态读取草稿已选模型。
  const imageSession = active ? active.payload.isImageGeneration === true : false
  const preferredModel = str(conversationOptions.modelId, str(valueOf(setting('selected_models', imageSession ? 'image' : 'text')).configId))
  // 没有选择时按会话类型取第一个同类模型，避免新账号只有内置生图模型时文字会话默认进入生图。
  const selectedModel = models.find(m => m.payload.key === preferredModel) ?? models.find(m => (valueOf(m).imageConfig === true) === imageSession) ?? models[0]
  const imageMode = valueOf(selectedModel).imageConfig === true
  const modelLabel = str(valueOf(selectedModel).name, str(valueOf(selectedModel).model, '选择模型'))
  const topBarModel = resolveTopBarModelDisplayInfo(str(valueOf(selectedModel).model, modelLabel), modelLabel, isLightTheme)

  const installedSkills = useMemo<InstalledSkillOption[]>(() => {
    const out: InstalledSkillOption[] = []
    for (const pkg of settingsPanelRecords.filter(r => r.payload.kind === 'skill_packages' && valueOf(r).enabled !== false)) {
      const val = valueOf(pkg)
      const children = Array.isArray(val.children) ? val.children.filter(isObject) : []
      if (children.length > 0) {
        for (const child of children) {
          const id = str(child.skillId, str(child.name))
          const label = str(child.name, id)
          if (label) out.push({ skillId: id || label, name: label, description: str(child.description) })
        }
      } else {
        const name = str(val.name, str(pkg.payload.key)).split('/').pop() || str(pkg.payload.key)
        out.push({ skillId: str(pkg.payload.key), name, description: str(val.description) })
      }
    }
    return out
  }, [settingsPanelRecords])

  const availableComputers = useMemo<AgentServerOption[]>(() => {
    return settingsPanelRecords
      .filter(r => r.payload.kind === 'computer_servers')
      .map(r => {
        const val = valueOf(r)
        return {
          id: str(r.payload.key, r.id),
          name: str(val.name, str(val.displayName, str(val.host, '未命名服务器'))),
          host: str(val.host),
          provider: str(val.provider, 'SSH'),
          status: str(val.status, 'READY'),
        }
      })
  }, [settingsPanelRecords])

  const selectedComputerId = str(conversationOptions.computerId)
  const additionalComputerIds = useMemo(
    () =>
      Array.isArray(conversationOptions.additionalComputerIds)
        ? conversationOptions.additionalComputerIds.filter((id): id is string => typeof id === 'string')
        : [],
    [conversationOptions.additionalComputerIds]
  )
  const selectedComputerIds = useMemo(() => {
    const validIds = new Set(availableComputers.map(s => s.id))
    const merged = [selectedComputerId, ...additionalComputerIds].filter(id => Boolean(id) && validIds.has(id))
    return [...new Set(merged)]
  }, [availableComputers, selectedComputerId, additionalComputerIds])

  const agentMissingServer = agentEnabled && selectedComputerIds.length === 0

  const voiceConfigs = settingsRows.filter(record => record.payload.kind === 'voice_configs')
  const selectedVoiceKey = str(valueOf(setting('selected_models', 'voice')).configId)
  const voiceSetting = voiceConfigs.find(record => str(record.payload.key) === selectedVoiceKey) ?? voiceConfigs[0]
  const activeVoiceConfig = parseVoiceConfig(voiceSetting)
  const voiceLanguage = normalizeVoiceLanguage(activeVoiceConfig.language)
  // 正式账号的昵称和头像以账号资料为准，与安卓共用；本机记录只供免登录预览使用。
  const accountProfile = session.user.id === LOCAL_PREVIEW_SESSION.user.id ? valueOf(setting('account_profile', 'default')) : {}
  const name = str(
    accountProfile.displayName,
    str(
      session.user.user_metadata?.everytalk_name,
      str(
        session.user.user_metadata?.full_name,
        str(
          session.user.user_metadata?.name,
          str(session.user.user_metadata?.user_name, session.user.email?.split('@')[0] ?? 'EveryTalk 用户')
        )
      )
    )
  )
  const avatarUrl = resolveUserAvatarUrl(session.user, accountProfile.avatarUrl)

  const activeCloudRun = activeId ? cloudRuns[activeId] : undefined
  const agentWaitingKey = activeCloudRun?.running && activeCloudRun.toolCallId
    ? `${activeCloudRun.id}:${activeCloudRun.generation}:${activeCloudRun.toolCallId}:${activeCloudRun.waitingKind}` : undefined
  const agentInterventionOpen = agentDialog !== undefined && agentDialog === agentWaitingKey
  // Agent 的等待点来自自己的 SSE；普通聊天广播不能覆盖其审批和停止控件。
  const remoteRun = activeCloudRun?.running ? activeCloudRun : (activeId ? remoteRuns[activeId] : undefined) ?? activeCloudRun
  // 已删除的消息也算落盘：重答或编辑删掉的云端回答不能再被旧任务快照显示出来。
  const remoteShown = remoteRun && !records.some(r => r.entity === 'messages' && r.id === remoteRun.messageUuid) ? remoteRun : undefined
  const remoteRunning = Boolean(remoteShown?.running) && !streaming
  // 引用必须稳定：实时时间线的更新依赖它，每次渲染都新建会造成无限循环。
  const liveView = useMemo(
    () =>
      streaming
        ? streaming
        : remoteShown && activeId
          ? { ...remoteShown.result, ...(remoteShown.running ? {} : { activeStatus: undefined }), sessionId: activeId, startedAt: remoteShown.startedAt }
          : undefined,
    [streaming, remoteShown, activeId]
  )

  const streamingStartedAt = remoteRunning ? remoteShown?.startedAt : streaming?.startedAt

  useEffect(
    () => () => {
      controllers.current.forEach(item => item.abort())
      recognition.current?.stop()
      if (mediaRecorderRef.current && mediaRecorderRef.current.state !== 'inactive') {
        mediaRecorderRef.current.stop()
      }
      mediaStreamRef.current?.getTracks().forEach(track => track.stop())
      speechPlaybackRef.current?.stop()
      window.speechSynthesis?.cancel()
    },
    []
  )
  useEffect(() => {
    if (!ready) return
    const preload = () => void Promise.all([loadSettingsPanel(), loadAppInfoDialog(), loadCommandPalette()]).catch(() => undefined)
    // Safari 没有 requestIdleCallback。
    if (typeof window.requestIdleCallback === 'function') {
      const handle = window.requestIdleCallback(preload, { timeout: 5_000 })
      return () => window.cancelIdleCallback(handle)
    }
    const timer = window.setTimeout(preload, 2_000)
    return () => window.clearTimeout(timer)
  }, [ready])
  useEffect(() => {
    setFileSharing(typeof navigator.share === 'function' && typeof navigator.canShare === 'function')
  }, [])

  // 读取消息容器当前顶部留白（桌面端 84px / 移动端 74px），作为置顶气泡对齐基准，避免贴进顶栏按钮下方。
  const resolveTopAnchorTargetY = (scrollEl: HTMLElement): number => {
    const listEl = scrollEl.querySelector<HTMLElement>('.et-messages')
    const parsed = listEl ? Number.parseFloat(window.getComputedStyle(listEl).paddingTop) : Number.NaN
    if (Number.isFinite(parsed) && parsed > 0) return parsed
    return window.innerWidth <= 760 ? 74 : 84
  }

  /**
   * offsetTop 不受入场动画位移影响。内容高度按末尾标记实测：不满一屏时 scrollHeight 恒等于视口高度，
   * 用它减去预留会越算越大，造成无限更新。
   */
  const measureTopAnchor = (scrollEl: HTMLElement, targetEl: HTMLElement) => {
    const end = messagesEnd.current
    const paddingBottom = end?.parentElement ? Number.parseFloat(window.getComputedStyle(end.parentElement).paddingBottom) || 0 : 0
    return computeTopAnchorScrollPlan({
      viewportHeight: scrollEl.clientHeight,
      baseScrollHeight: end ? end.offsetTop + paddingBottom - topAnchorReservePx : scrollEl.scrollHeight - topAnchorReservePx,
      anchorTopInContent: targetEl.offsetTop,
      anchorHeight: targetEl.offsetHeight,
      targetTopPx: resolveTopAnchorTargetY(scrollEl),
    })
  }

  const queueUserTopAnchor = (messageId: string, sessionId: string) => {
    const target = { messageId, sessionId }
    pendingAnchorRef.current = target
    activeAnchorRef.current = target
    topAnchorLockRef.current = true
    autoFollowRef.current = true
  }

  // 发送或重答后将本轮用户气泡精确置顶到顶栏下方，并在流式扩高时按真实内容同步收回底部预留。
  useLayoutEffect(() => {
    const scrollEl = conversationScrollRef.current
    if (!scrollEl || !activeId) return

    const pending = pendingAnchorRef.current
    if (pending && pending.sessionId === activeId) {
      const targetEl = scrollEl.querySelector<HTMLElement>(`[data-message-id="${pending.messageId}"]`)
      if (!targetEl) return
      const plan = measureTopAnchor(scrollEl, targetEl)

      // 先落盘新的预留空间并等待同步重排后再滚动，防止旧 scrollHeight 钳制滚动位置把气泡压进顶栏。
      if (Math.abs(plan.reservePx - topAnchorReservePx) > 1) {
        setTopAnchorReservePx(plan.reservePx)
        return
      }

      pendingAnchorRef.current = undefined
      topAnchorLockRef.current = plan.reservePx > 0 || plan.desiredScrollTop > 0
      if (Math.abs(scrollEl.scrollTop - plan.desiredScrollTop) > 1) {
        scrollEl.scrollTo({
          top: plan.desiredScrollTop,
          behavior: plan.desiredScrollTop <= 2 ? 'instant' : 'smooth',
        })
      }
      setHasTopFade(plan.desiredScrollTop > 8)
      return
    }

    const activeAnchor = activeAnchorRef.current
    if (
      !topAnchorLockRef.current ||
      topAnchorReservePx <= 0 ||
      !activeAnchor ||
      activeAnchor.sessionId !== activeId
    ) {
      return
    }

    const targetEl = scrollEl.querySelector<HTMLElement>(`[data-message-id="${activeAnchor.messageId}"]`)
    if (!targetEl) {
      setTopAnchorReservePx(0)
      topAnchorLockRef.current = false
      activeAnchorRef.current = undefined
      return
    }

    const plan = measureTopAnchor(scrollEl, targetEl)

    if (plan.reservePx < topAnchorReservePx) {
      setTopAnchorReservePx(plan.reservePx)
      if (plan.reservePx === 0 && (streaming || remoteRunning)) {
        // 回答内容已填满置顶预留空白，交还给自动跟随继续贴底输出。
        topAnchorLockRef.current = false
      }
    }
    // measureTopAnchor 只读取布局与已列出的预留值。
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [messages.length, activeId, topAnchorReservePx, streaming, remoteRunning])

  // 仅在用户位于底部跟随态且未被置顶锚点锁定时自动滚到底部，手动上翻阅读或短回复保留置顶时不强行拽回。
  useEffect(() => {
    if (pendingAnchorRef.current || topAnchorLockRef.current || topAnchorReservePx > 0 || !autoFollowRef.current) return
    messagesEnd.current?.scrollIntoView({ block: 'end', behavior: 'instant' })
  }, [messages.length, streaming?.text, streaming?.reasoning, activeId, topAnchorReservePx, streaming, remoteRunning])

  useEffect(() => {
    if (!highlightedMessageId || searchOpen) return
    const timer = window.setTimeout(() => {
      const targetEl = conversationScrollRef.current?.querySelector<HTMLElement>(`[data-message-id="${highlightedMessageId}"]`)
      targetEl?.scrollIntoView({ behavior: 'smooth', block: 'center' })
    }, 60)
    const clearTimer = window.setTimeout(() => setHighlightedMessageId(''), 2200)
    return () => {
      window.clearTimeout(timer)
      window.clearTimeout(clearTimer)
    }
  }, [highlightedMessageId, activeId, searchOpen])

  const closeAllMenus = useCallback(() => {
    setModelDropdownOpen(false)
    setTopMoreOpen(false)
    setFnPanelOpen(false)
    setComputerPickerOpen(false)
    setEnableAgentAfterSelect(false)
    setSessionMenu(undefined)
    setGroupMenu(undefined)
    setAiMenuMessageId(undefined)
    setAiMenuPickerMode(false)
    setContextPopupMessageId(undefined)
  }, [])

  useEffect(() => {
    const onKeyDown = (event: KeyboardEvent) => {
      if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'k') {
        event.preventDefault()
        setCommandOpen(prev => !prev)
        return
      }
      if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'b') {
        event.preventDefault()
        toggleDesktopDrawer()
        return
      }
      if (event.key === 'Escape') {
        if (commandOpen) {
          setCommandOpen(false)
        } else if (fullscreenCode) {
          setFullscreenCode(undefined)
        } else if (imageLightbox) {
          setImageLightbox(undefined)
        } else if (previewFile) {
          setPreviewFile(undefined)
        } else if (timelineModal) {
          setTimelineModal(undefined)
        } else if (sourcesDialog) {
          setSourcesDialog(undefined)
        } else if (confirmRegenerate) {
          setConfirmRegenerate(undefined)
        } else if (report) {
          if (!report.sending) setReport(undefined)
        } else if (systemPromptOpen) {
          setSystemPromptOpen(false)
        } else if (ratioDialogOpen) {
          setRatioDialogOpen(false)
        } else if (createGroupOpen) {
          setCreateGroupOpen(false)
        } else if (renameGroupDialog) {
          setRenameGroupDialog(undefined)
        } else if (deleteGroupDialog) {
          setDeleteGroupDialog(undefined)
        } else if (moveGroupDialog) {
          setMoveGroupDialog(undefined)
        } else if (renameDialog) {
          setRenameDialog(undefined)
        } else if (deleteDialog) {
          setDeleteDialog(undefined)
        } else if (clearAllOpen) {
          setClearAllOpen(false)
        } else if (settings) {
          setSettings(undefined)
        } else if (appInfoOpen) {
          setAppInfoOpen(false)
        } else {
          closeAllMenus()
        }
      }
    }
    window.addEventListener('keydown', onKeyDown)
    return () => window.removeEventListener('keydown', onKeyDown)
  }, [
    commandOpen,
    fullscreenCode,
    imageLightbox,
    previewFile,
    timelineModal,
    sourcesDialog,
    confirmRegenerate,
    report,
    systemPromptOpen,
    ratioDialogOpen,
    createGroupOpen,
    renameGroupDialog,
    deleteGroupDialog,
    moveGroupDialog,
    renameDialog,
    deleteDialog,
    clearAllOpen,
    settings,
    appInfoOpen,
    toggleDesktopDrawer,
    closeAllMenus,
  ])

  useEffect(() => {
    setTopMoreOpen(false)
    setModelDropdownOpen(false)
    setFnPanelOpen(false)
    setComputerPickerOpen(false)
    setEnableAgentAfterSelect(false)
    setSessionMenu(undefined)
    setGroupMenu(undefined)
    setShowScrollBottom(false)
    setHasTopFade(false)
    autoFollowRef.current = true
    if (activeAnchorRef.current?.sessionId !== activeId) {
      pendingAnchorRef.current = undefined
      activeAnchorRef.current = undefined
      topAnchorLockRef.current = false
      setTopAnchorReservePx(0)
    }
  }, [activeId])

  const handleConversationScroll = () => {
    const el = conversationScrollRef.current
    if (!el) return
    const distanceFromBottom = el.scrollHeight - el.scrollTop - el.clientHeight
    setHasTopFade(el.scrollTop > 8)
    autoFollowRef.current = distanceFromBottom <= 80
    setShowScrollBottom(distanceFromBottom > 160)
    // 回复结束后用户继续下滑触底时自然释放置顶预留空间。
    if (!streaming && !remoteRunning && topAnchorReservePx > 0 && distanceFromBottom < 40) {
      topAnchorLockRef.current = false
      activeAnchorRef.current = undefined
      setTopAnchorReservePx(0)
    }
  }

  const releaseTopAnchorOnUserInput = () => {
    topAnchorLockRef.current = false
  }

  const scrollToBottom = () => {
    autoFollowRef.current = true
    pendingAnchorRef.current = undefined
    activeAnchorRef.current = undefined
    topAnchorLockRef.current = false
    setTopAnchorReservePx(0)
    messagesEnd.current?.scrollIntoView({ block: 'end', behavior: 'smooth' })
    setShowScrollBottom(false)
  }

  // 点击任意非悬浮卡片与非触发按钮的空白区域时，统一关闭所有悬浮菜单（涵盖侧边栏与主画布）。
  useEffect(() => {
    const hasOpenMenu =
      modelDropdownOpen ||
      topMoreOpen ||
      fnPanelOpen ||
      computerPickerOpen ||
      Boolean(sessionMenu) ||
      Boolean(groupMenu) ||
      Boolean(aiMenuMessageId) ||
      Boolean(contextPopupMessageId)
    if (!hasOpenMenu) return

    const handleGlobalPointerDown = (event: PointerEvent) => {
      const target = event.target as Element | null
      if (!target) return
      if (target.closest('.et-floating-card, [data-menu-trigger="true"]')) return
      closeAllMenus()
    }

    document.addEventListener('pointerdown', handleGlobalPointerDown, true)
    return () => document.removeEventListener('pointerdown', handleGlobalPointerDown, true)
  }, [
    modelDropdownOpen,
    topMoreOpen,
    fnPanelOpen,
    computerPickerOpen,
    sessionMenu,
    groupMenu,
    aiMenuMessageId,
    contextPopupMessageId,
    closeAllMenus,
  ])

  /** 后台会话出错时带上会话标题，避免误以为是当前会话的问题。 */
  const reportError = (value: unknown, sessionId: string | undefined, fallback: string): void => {
    // 用户主动停止不是错误。
    if (!runtime.current?.alive || (value instanceof DOMException && value.name === 'AbortError')) return
    const message = value instanceof Error ? value.message : fallback
    const title = sessionId && sessionId !== activeIdRef.current ? str(liveRecords.current.find(r => r.entity === 'sessions' && r.id === sessionId)?.payload.title) : ''
    setError(title ? `「${title}」${message}` : message)
  }
  const run = async (work: () => Promise<void>, sessionId?: string): Promise<void> => {
    try {
      await work()
    } catch (value) {
      reportError(value, sessionId, '操作失败')
    }
  }
  const currentRuntime = () => {
    const current = runtime.current
    if (!current?.ready || !current.alive) throw new Error('工作区尚未准备好')
    return current
  }
  /** 资源和密钥请求共用同一刷新出口；刷新后只替换内存令牌，不重建工作区。 */
  const refreshSession = useCallback(async (): Promise<AuthSession> => {
    const renewed = await authClient.refresh(sessionRef.current)
    sessionRef.current = renewed
    return renewed
  }, [sessionRef])
  const downloads = useFileDownloads(ready ? imageClient : undefined, records, session, refreshSession)
  const showCloudRun = useCallback((incoming: CloudAgentRun) => {
    setCloudRuns(current => {
      const previous = current[incoming.sessionId]
      if (previous && (previous.id === incoming.id ? previous.cursor >= incoming.cursor : previous.startedAt > incoming.startedAt)) return current
      return { ...current, [incoming.sessionId]: incoming }
    })
    if (!incoming.running) void refresh()
  }, [refresh])
  /** 所有网页任务控制共用单次提交锁；只接受当前工作区返回的结果。 */
  async function controlCloudRun(task: CloudAgentRun, action: CloudAgentAction): Promise<boolean> {
    if (agentCommandLock.current) return false
    const current = currentRuntime()
    agentCommandLock.current = true
    setAgentCommandPending(true)
    setError('')
    try {
      const latest = await commandCloudAgent({ session: () => sessionRef.current, refresh: refreshSession }, session.user.id, task, action)
      if (!current.alive || runtime.current !== current || sessionRef.current.user.id !== session.user.id) return false
      showCloudRun(latest)
      return true
    } catch (error) {
      if (current.alive) setError(error instanceof Error ? error.message : '云端任务操作失败')
      return false
    } finally {
      agentCommandLock.current = false
      if (current.alive) setAgentCommandPending(false)
    }
  }
  useEffect(() => {
    if (!ready || session.user.id === 'local-preview-user') return
    const close = watchCloudAgents({ session: () => sessionRef.current, refresh: refreshSession }, session.user.id, showCloudRun, gone => {
      setCloudRuns(current => {
        if (current[gone.sessionId]?.id !== gone.id) return current
        const next = { ...current }
        delete next[gone.sessionId]
        return next
      })
    })
    cloudWatcher.current = close
    return () => { close(); cloudWatcher.current = undefined; setCloudRuns({}) }
  }, [ready, session.user.id, sessionRef, refreshSession, showCloudRun])

  // 仅依据已启用 MCP 的配置签名预热工具发现，避免发送消息或无关同步变更中断探测请求。
  const enabledMcpPrewarmKey = useMemo(
    () =>
      enabledCloudMcpServers(records)
        .map(r => `${r.id}:${str(r.payload.key)}:${JSON.stringify(r.payload.value)}`)
        .join('|'),
    [records],
  )
  useEffect(() => {
    const current = runtime.current
    if (
      !ready ||
      !current?.alive ||
      !enabledMcpPrewarmKey ||
      session.user.id === 'local-preview-user' ||
      snapshot.pausedEpoch !== undefined ||
      snapshot.epoch === undefined ||
      snapshot.secretsEpoch === undefined
    ) return
    const currentRecords = liveRecords.current
    const abort = new AbortController()
    const auth = { session: () => sessionRef.current, refresh: refreshSession }
    const secretsEpoch = snapshot.secretsEpoch
    let unlock: Promise<void> | undefined
    void freezeCloudMcp(
      auth,
      session.user.id,
      currentRecords,
      abort.signal,
      async (value, key) => {
        await (unlock ??= current.crypto.unlock(current.client, sessionRef.current, secretsEpoch, refreshSession))
        return current.crypto.decodeSettings(value, 'mcp_servers', key)
      },
      0,
    ).catch(() => undefined)
    return () => abort.abort()
  }, [ready, enabledMcpPrewarmKey, session.user.id, snapshot.epoch, snapshot.pausedEpoch, snapshot.secretsEpoch, sessionRef, refreshSession, runtime])

  // 其他设备的运行快照、结束和云端变更：变更立即同步，结束后保留最后画面直到定稿消息到达。
  useEffect(() => {
    if (!ready || session.user.id === 'local-preview-user') return
    const timers = new Set<number>()
    const close = connectLive({ session: () => sessionRef.current, refresh: refreshSession }, {
      onChanged: () => void refresh(),
      onLive: (id, remote) => setRemoteRuns(runs => ({ ...runs, [id]: remote })),
      onEnd: id => {
        setRemoteRuns(runs => (runs[id] ? { ...runs, [id]: { ...runs[id], running: false } } : runs))
        void refresh()
        const timer = window.setTimeout(() => {
          timers.delete(timer)
          setRemoteRuns(runs => {
            if (runs[id]?.running !== false) return runs
            const next = { ...runs }
            delete next[id]
            return next
          })
        }, 60_000)
        timers.add(timer)
      },
      onReset: () => setRemoteRuns({}),
    })
    return () => {
      close()
      timers.forEach(timer => window.clearTimeout(timer))
      setRemoteRuns({})
    }
  }, [ready, session.user.id, sessionRef, refreshSession, refresh])

  // 消息超过服务端上限时，完整正文只存在于 message_archive 附件里。
  // 打开会话时下载并解密回填到显示层，只影响显示，不写回同步队列。
  useEffect(() => {
    const current = runtime.current
    if (!current?.ready || !current.alive || archiveLoading.current) return
    const pending = messages.flatMap(message => {
      const attachment = records.find(r => r.entity === 'attachments' && !r.deleted && r.payload.messageId === message.id &&
        r.payload.role === 'message_archive' && (!r.payload.chunkCount || r.payload.chunkIndex === 0))
      if (!attachment || archiveViews[message.id]) return []
      const key = `${attachment.id}:${String(attachment.payload.resourceVersion ?? '')}`
      // 分块可能后到；失败先保留附件链接，等记录变化后再试，最多三次。
      const attempts = archiveAttempts.current.get(key) ?? 0
      if (attempts >= 3) return []
      archiveAttempts.current.set(key, attempts + 1)
      return [{ attachment }]
    })
    if (!pending.length) return
    archiveLoading.current = true
    void (async () => {
      try {
        for (const item of pending) {
          try {
            const value = await readHistory(current.client, current.crypto, sessionRef.current, records, item.attachment, refreshSession)
            const view = archiveDisplay(value)
            const rawMessage = isObject(value.message) ? value.message : undefined
            if (view && current.alive && runtime.current === current) {
              setArchiveViews(prev => ({
                ...prev,
                [String(item.attachment.payload.messageId)]: { ...view, rawMessage },
              }))
            }
          } catch {
            // 网络或解密失败：静默等待后续重试，不在聊天区暴露内部归档附件。
          }
        }
      } finally {
        archiveLoading.current = false
      }
    })()
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [messages, records, ready, refreshSession, archiveViews])

  // 云端重答收尾：只有明确查到任务成功且新回答已同步，才删除旧回答；失败或停止则恢复旧回答并移除半段内容。
  // 状态以服务器为准：刷新页面或在手机上停止后，本机内存里没有任务状态，也不能把半段回答当成功。
  const settlingRef = useRef(new Set<string>())
  useEffect(() => {
    const items = Object.values(rewinds).filter(item => item.replyId && item.runId)
    if (!ready || !items.length) return
    const settle = async (item: MessageRewind): Promise<void> => {
      const { sessionId, replyId, runId } = item
      const known = cloudRuns[sessionId]
      if (!replyId || !runId || settlingRef.current.has(runId) || (known?.id === runId && known.running)) return
      settlingRef.current.add(runId)
      try {
        const current = currentRuntime()
        const run = known?.id === runId ? known : await fetchCloudAgent({ session: () => sessionRef.current, refresh: refreshSession }, session.user.id, runId)
        // 刚提交时服务器可能还查不到，超过一分钟仍不存在才算没有启动。
        if (run?.running || (!run && Date.now() - (item.startedAt ?? 0) < 60_000)) return
        const rows = (await current.client.snapshot()).records
        if (!current.alive || rewindsRef.current[sessionId]?.runId !== runId) return
        const answer = rows.find(r => r.entity === 'messages' && r.id === replyId)
        const succeeded = run?.status === 'COMPLETED' && answer?.payload.isError !== true
        // 任务已结束但归档还没同步到本机，先拉取，下一次再处理。
        if (run && !answer) {
          void refresh()
          return
        }
        const doomed = succeeded && !answer?.deleted ? item.hiddenIds : new Set([replyId])
        const removed = rows.filter(r => r.entity === 'messages' && !r.deleted && doomed.has(r.id)).map(r => recordOf('messages', r.id, r.payload, true))
        if (removed.length) await current.client.saveRecords(removed)
        updateRewind(sessionId)
        await changed()
        if (!succeeded && run?.status !== 'CANCELLED') setError('重新回答没有完成，已保留原来的回答')
      } catch {
        // 网络或写入失败时保持隐藏状态，稍后重试。
      } finally {
        settlingRef.current.delete(runId)
      }
    }
    const settleAll = () => items.forEach(item => void settle(item))
    settleAll()
    const timer = window.setInterval(settleAll, 15_000)
    return () => window.clearInterval(timer)
    // currentRuntime 只读取 ref。
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [ready, rewinds, records, cloudRuns, changed, refresh, updateRewind, refreshSession, session.user.id])

  /** 解密当前启用的 voice_configs 密钥，用于对话内 STT / LLM / TTS 调用。 */
  const decodeVoicePipelineConfig = async (): Promise<VoicePipelineConfig> => {
    if (!voiceSetting) return activeVoiceConfig
    const rawVal = valueOf(voiceSetting)
    const hasEncrypted = isObject(rawVal.sttApiKey) || isObject(rawVal.chatApiKey) || isObject(rawVal.ttsApiKey)
    if (!hasEncrypted) return activeVoiceConfig
    const current = currentRuntime()
    const snapshotState = await current.client.snapshot()
    await current.crypto.unlock(current.client, sessionRef.current, snapshotState.secretsEpoch ?? 0, refreshSession)
    const decoded = await current.crypto.decodeSettings(rawVal, 'voice_configs', str(voiceSetting.payload.key))
    if (!isObject(decoded)) return activeVoiceConfig
    return parseVoiceConfig({ ...voiceSetting, payload: { ...voiceSetting.payload, value: decoded } })
  }

  const startSpeechSession = async (autoSendAfterTranscribe = voiceChatEnabled): Promise<void> => {
    speechPlaybackRef.current?.stop()
    speechPlaybackRef.current = undefined
    setSpeakingMessage('')
    setError('')
    let cfg: VoicePipelineConfig
    try {
      cfg = await decodeVoicePipelineConfig()
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : '读取语音配置失败')
      return
    }
    voiceBase.current = draft.trim() ? `${draft.trim()} ` : ''

    // 若已配置自定义 STT 模型且浏览器支持录音，则优先走 MediaRecorder + 配置化 STT 接口
    if (cfg.sttPlatform !== 'Browser' && cfg.sttApiKey.trim()) {
      if (!navigator.mediaDevices?.getUserMedia || typeof MediaRecorder === 'undefined') {
        setError('当前浏览器不支持录音采集，请改用支持 MediaRecorder 的现代浏览器或切换为浏览器原生 STT')
        return
      }
      try {
        const stream = await navigator.mediaDevices.getUserMedia({ audio: true })
        mediaStreamRef.current = stream
        const recorder = new MediaRecorder(stream)
        const chunks: BlobPart[] = []
        recorder.ondataavailable = event => {
          if (event.data.size > 0) chunks.push(event.data)
        }
        recorder.onstop = () => {
          stream.getTracks().forEach(track => track.stop())
          mediaStreamRef.current = undefined
          mediaRecorderRef.current = undefined
          setListening(false)
          if (!chunks.length) return
          const blob = new Blob(chunks, { type: recorder.mimeType || 'audio/webm' })
          setVoiceTranscribing(true)
          void transcribeAudioWithConfig(cfg, blob)
            .then(async transcript => {
              const merged = `${voiceBase.current}${transcript}`.trim()
              setDraft(merged)
              if (autoSendAfterTranscribe && merged) {
                await send(merged)
              }
            })
            .catch(reason => {
              setError(reason instanceof Error ? reason.message : '语音识别失败')
            })
            .finally(() => setVoiceTranscribing(false))
        }
        mediaRecorderRef.current = recorder
        recorder.start()
        setListening(true)
        return
      } catch {
        setListening(false)
        setError('无法启动麦克风录音，请检查浏览器麦克风权限')
        return
      }
    }

    // 未配置远程 STT 密钥时，回退浏览器原生语音识别（对话栏内直接完成，不弹独立全屏页）
    const current = getSpeechRecognition(window)
    if (!current) {
      setError('当前浏览器不支持原生语音识别，请在「设置 · 语音模型」配置 OpenAI / SiliconFlow / Google STT 密钥')
      return
    }
    current.lang = normalizeVoiceLanguage(cfg.language)
    current.continuous = false
    current.interimResults = true
    let latestTranscript = ''
    current.onresult = event => {
      let transcript = ''
      for (let index = 0; index < event.results.length; index++) transcript += event.results[index]?.[0]?.transcript ?? ''
      latestTranscript = transcript
      setDraft(`${voiceBase.current}${transcript}`)
    }
    current.onerror = event => {
      setListening(false)
      recognition.current = undefined
      if (event.error !== 'aborted') setError(`语音输入失败：${event.error || '浏览器未返回原因'}`)
    }
    current.onend = () => {
      setListening(false)
      recognition.current = undefined
      const merged = `${voiceBase.current}${latestTranscript}`.trim()
      if (autoSendAfterTranscribe && merged) {
        void send(merged)
      }
    }
    recognition.current = current
    setListening(true)
    try {
      current.start()
    } catch {
      setListening(false)
      recognition.current = undefined
      setError('语音输入无法启动，请检查浏览器麦克风权限')
    }
  }

  const toggleVoiceInput = async (forceVoiceChat = false): Promise<void> => {
    if (listening) {
      if (mediaRecorderRef.current && mediaRecorderRef.current.state !== 'inactive') {
        mediaRecorderRef.current.stop()
      } else {
        recognition.current?.stop()
      }
      return
    }
    await startSpeechSession(forceVoiceChat || voiceChatEnabled)
  }

  const readAloud = async (messageId: string, text: string): Promise<void> => {
    if (speakingMessage === messageId) {
      speechPlaybackRef.current?.stop()
      speechPlaybackRef.current = undefined
      setSpeakingMessage('')
      return
    }
    speechPlaybackRef.current?.stop()
    speechPlaybackRef.current = undefined
    setSpeakingMessage(messageId)
    try {
      const cfg = await decodeVoicePipelineConfig()
      const handle = await synthesizeAndPlaySpeech(
        window,
        cfg,
        text,
        () => setSpeakingMessage(current => (current === messageId ? '' : current)),
        { fallbackToBrowser: true },
      )
      speechPlaybackRef.current = handle
    } catch (reason) {
      setSpeakingMessage('')
      setError(reason instanceof Error ? reason.message : '当前浏览器不支持语音朗读')
    }
  }

  /** 已同步记录的 key 就是合同身份（如 cloudflare_<UUID>），原样沿用；只有旧网页 kind 的记录才需要换算。 */
  const contractKey = async (record: StoredRecord): Promise<string> => {
    const key = str(record.payload.key)
    const raw = liveRecords.current.find(r => r.id === record.id && r.entity === 'user_settings')
    if (isCanonicalUuid(key)) return key.toLowerCase()
    return raw && !isLegacySettingKind(str(raw.payload.kind)) ? key : canonicalSettingKey(contractKindOf(str(record.payload.kind) as Parameters<typeof contractKindOf>[0]), key)
  }

  const saveSetting = async (kind: string, key: string, value: JsonObject, old?: StoredRecord, deleted = false): Promise<void> => {
    if (!key) throw new Error('配置标识不能为空')
    const existing = old ?? liveRecords.current.find(r => r.entity === 'user_settings' && r.payload.kind === kind && r.payload.key === key)
    if (kind === 'api_configs' && (isBuiltinModel(value, key) || (existing && isBuiltinModel(valueOf(existing), key)))) throw new Error('内置默认配置不可修改或删除')
    const webKind = isLegacySettingKind(kind) ? kind : undefined
    // 网页旧 kind 统一改写成安卓合同 kind；已有记录沿用其同步 key，新记录用 UUID。
    const targetKind = webKind ? contractKindOf(webKind) : kind
    const targetKey = webKind
      ? existing
        ? await contractKey(existing)
        : webKind === 'mcp_configs'
          ? await canonicalSettingKey(targetKind, str(value.id, key)) // 与安卓同一算法，避免同一服务生成两条记录
          : crypto.randomUUID()
      : key
    let extras: JsonObject | undefined
    if (webKind && !deleted) {
      const mapped = settingViewToContract(webKind, targetKey, value)
      // 面板传来的 old 是网页形状，必须从同步原始记录取底稿。
      const original = valueOf(liveRecords.current.find(r => r.entity === 'user_settings' && !r.deleted && r.payload.kind === targetKind && r.payload.key === targetKey))
      value = mergeSettingContract(webKind, original, mapped.value)
      extras = mapped.extras
    } else if (webKind) {
      // 删除只发墓碑；网页视图里的本地字段（apiKey/workspaces 等）不能进入服务端扫描。
      value = {}
    }
    const NON_SECRET_KINDS = new Set(['selected_models', 'conversation_settings', 'pinned_items', 'group_members', 'account_profile'])
    const current = currentRuntime()
    if (!deleted && !NON_SECRET_KINDS.has(targetKind)) {
      await current.crypto.unlock(current.client, sessionRef.current, snapshot.secretsEpoch ?? 0, refreshSession)
      const encoded = await current.crypto.encodeSettings(value, targetKind, targetKey)
      if (!isObject(encoded)) throw new Error('配置格式无效')
      value = encoded
    }
    await current.client.saveLocal('user_settings', existing?.id ?? crypto.randomUUID(), { clientModifiedAt: updated(existing), kind: targetKind, key: targetKey, value }, deleted)
    if (webKind) writeSettingExtras(sessionRef.current.user.id, targetKind, targetKey, deleted ? undefined : extras)
    await changed()
  }

  /** 生成不含密钥的合同设置记录，供多条设置与消息放进同一次写入；沿用已有记录身份。 */
  const plainSettingRecord = (kind: string, key: string, value: JsonObject, deleted = false): StoredRecord => {
    const existing = liveRecords.current.find(r => r.entity === 'user_settings' && r.payload.kind === kind && r.payload.key === key)
    return recordOf('user_settings', existing?.id ?? crypto.randomUUID(), { clientModifiedAt: updated(existing), kind, key, value }, deleted)
  }
  const groupMemberRecord = (groupName: string, conversationId: string): StoredRecord =>
    plainSettingRecord('group_members', `${encodeGroupKey(groupName)}.${conversationId}`, { groupName: groupName.trim(), conversationId })
  const removedMemberships = (items: StoredRecord[]): StoredRecord[] =>
    items.map(item => recordOf('user_settings', item.id, { ...item.payload, clientModifiedAt: updated(item) }, true))

  /** 设置面板拿到的是网页形状；解密必须回到同步原始记录，按其 kind/key 验证密文。 */
  const decodeSetting = async (record: StoredRecord): Promise<JsonObject> => {
    const raw = liveRecords.current.find(r => r.id === record.id && r.entity === 'user_settings' && !r.deleted)
    if (!raw) throw new Error('配置已被删除，请刷新后重试')
    const current = currentRuntime()
    await current.crypto.unlock(current.client, sessionRef.current, snapshot.secretsEpoch ?? 0, refreshSession)
    const value = await current.crypto.decodeSettings(valueOf(raw), str(raw.payload.kind), str(raw.payload.key))
    if (!isObject(value)) throw new Error('配置内容无效')
    return value
  }

  const isPreview = session.user.id === LOCAL_PREVIEW_SESSION.user.id
  const readSkill = async (record: StoredRecord) => {
    const current = currentRuntime()
    const settings = valueOf(liveRecords.current.find(r => r.id === record.id))
    const { entries, markdown } = await readSkillVersion(settings, str(settings.name), part => downloadPart(current.client, sessionRef.current, part, refreshSession))
    return { entries, files: entries.map(({ path, size }) => ({ path, size })), markdown }
  }
  /** 真正上传技能文件并写入同步记录；编辑时只替换传入的文件，其余文件沿用原引用。 */
  const installSkill = async (files: SkillFile[], source: SkillSource, fallbackName: string, old?: StoredRecord): Promise<void> => {
    if (isPreview) throw new Error('请先登录账号，再添加技能')
    const current = currentRuntime()
    const described = await describeSkill(files, fallbackName)
    const replaced = new Set(files.map(file => file.path))
    const kept = old && source.sourceType !== 'REMOTE' ? (await readSkill(old)).entries.filter(entry => !replaced.has(entry.path)) : []
    const version = await uploadSkillVersion(current.client, sessionRef.current, files, kept, refreshSession)
    if (!current.alive || runtime.current !== current) return
    const key = old ? str(old.payload.key) : crypto.randomUUID()
    await saveSetting('skill_packages', key, {
      ...(old ? valueOf(old) : { installedAt: Date.now(), enabled: true, packageId: source.packageId ?? key, packageName: described.name }),
      ...source,
      name: described.name,
      description: described.description,
      invocationMode: described.invocationMode,
      fileManifest: undefined,
      ...version,
    }, old)
  }

  const saveAccountName = async (value: string): Promise<void> => {
    const displayName = value.trim()
    if (!displayName || displayName.length > 50 || /[\u0000-\u001f\u007f]/.test(displayName)) throw new Error('名称需为 1 至 50 个字符，不能包含换行')
    if (isPreview) await saveSetting('account_profile', 'default', { ...accountProfile, displayName })
    else sessionRef.current = await authClient.updateProfile({ everytalk_name: displayName })
  }
  /** 空字符串表示恢复第三方登录自带的头像。 */
  const saveAccountAvatar = async (dataUrl: string): Promise<void> => {
    if (isPreview) await saveSetting('account_profile', 'default', { ...accountProfile, avatarUrl: dataUrl })
    else {
      const url = dataUrl ? await authClient.uploadAvatar(session.user.id, await avatarDataUrlToPng(dataUrl)) : null
      sessionRef.current = await authClient.updateProfile({ everytalk_avatar_url: url })
    }
  }

  const saveMemory = async (content: string, old?: StoredRecord, deleted = false): Promise<void> => {
    if (!content.trim() && !deleted) throw new Error('记忆不能为空')
    const now = updated(old)
    await currentRuntime().client.saveLocal(
      'memories',
      old?.id ?? crypto.randomUUID(),
      {
        ...old?.payload,
        content: content.trim(),
        category: old?.payload.category ?? 'OTHER',
        origin: old?.payload.origin ?? 'MANUAL',
        enabled: old?.payload.enabled ?? true,
        createdAt: old?.payload.createdAt ?? now,
        updatedAt: now,
        clientModifiedAt: now,
      },
      deleted
    )
    await changed()
  }

  /**
   * 切换到空白新对话草稿态：不向本地存储和云端同步创建空会话，直到真正发送有效内容为止。
   */
  const startDraftSession = (targetGroup?: string): void => {
    // 从已有会话返回新对话时恢复之前没发出去的内容；已在新对话里再点一次则清空。
    const pendingNew = activeId ? draftsBySession.current.get('') : undefined
    if (activeId) draftsBySession.current.set(activeId, { draft, files })
    draftsBySession.current.delete('')
    setSearchOpen(false)
    setQuery('')
    setDraftMode(true)
    setDraftGroup(targetGroup?.trim() || undefined)
    setDraftOptions({})
    setSelected(undefined)
    setMobile(false)
    setDraft(pendingNew?.draft ?? '')
    setFiles(pendingNew?.files ?? [])
    closeAllMenus()
  }

  /** 打开已有会话的唯一入口（侧栏、搜索、命令面板共用）：先存下当前草稿，再恢复目标会话的草稿。 */
  const openSession = (sessionId: string, messageId?: string): void => {
    setSearchOpen(false)
    setQuery('')
    setMobile(false)
    closeAllMenus()
    if (messageId) setHighlightedMessageId(messageId)
    if (sessionId === activeId) return
    draftsBySession.current.set(activeId ?? '', { draft, files })
    const saved = draftsBySession.current.get(sessionId)
    setDraft(saved?.draft ?? '')
    setFiles(saved?.files ?? [])
    setDraftMode(false)
    setDraftGroup(undefined)
    setDraftOptions({})
    setSelected(sessionId)
  }

  /**
   * 更新当前会话选项；处于未发送的草稿态时仅保存在内存中，避免过早写入会话记录。
   */
  const updateConversationOptions = async (updater: (opts: JsonObject) => JsonObject): Promise<void> => {
    if (!activeId) {
      setDraftOptions(prev => updater(prev))
      return
    }
    const chatConv = setting('conversation_settings', activeId)
    await saveSetting('conversation_settings', activeId, updater(valueOf(chatConv)), chatConv)
  }

  const chooseModel = async (configId: string): Promise<void> => {
    if (activeId) await saveSetting('conversation_settings', activeId, { ...valueOf(conversation), modelId: configId }, conversation)
    else {
      // 没有会话时更新对应类型的全局默认，并记录到当前草稿模型中。
      const scope = valueOf(models.find(m => m.payload.key === configId)).imageConfig === true ? 'image' : 'text'
      await saveSetting('selected_models', scope, { ...valueOf(setting('selected_models', scope)), configId }, setting('selected_models', scope))
      setDraftOptions(prev => ({ ...prev, modelId: configId }))
    }
  }

  /** 对齐安卓 resolveAgentToggleAction：若未选服务器则弹出就地选择卡片，否则直接切换。 */
  const toggleAgent = async (): Promise<void> => {
    setFnPanelOpen(false)
    if (agentEnabled) {
      setComputerPickerOpen(false)
      setEnableAgentAfterSelect(false)
      await updateConversationOptions(opts => ({ ...opts, agentEnabled: false }))
      return
    }
    if (selectedComputerIds.length === 0) {
      setEnableAgentAfterSelect(true)
      setComputerPickerOpen(true)
      return
    }
    await updateConversationOptions(opts => ({ ...opts, agentEnabled: true }))
  }

  /** 对齐安卓 ComputerSelectionCard：支持首次直选启用，以及开启后切换/多选服务器。 */
  const selectComputerForChat = async (serverId: string): Promise<void> => {
    const target = availableComputers.find(s => s.id === serverId)
    if (!target) return
    if (target.status !== 'READY') {
      setError(`服务器「${target.name}」当前不可用 (${target.status})`)
      return
    }
    if (enableAgentAfterSelect) {
      setEnableAgentAfterSelect(false)
      setComputerPickerOpen(false)
      await updateConversationOptions(opts => ({
        ...opts,
        computerId: serverId,
        additionalComputerIds: [],
        agentEnabled: true,
      }))
      return
    }
    const isAlreadySelected = selectedComputerIds.includes(serverId)
    const nextIds =
      isAlreadySelected && selectedComputerIds.length === 1
        ? selectedComputerIds
        : isAlreadySelected
          ? selectedComputerIds.filter(id => id !== serverId)
          : [...selectedComputerIds, serverId]
    await updateConversationOptions(opts => ({
      ...opts,
      computerId: nextIds[0] ?? '',
      additionalComputerIds: nextIds.slice(1),
    }))
  }

  const saveConversationSystemPrompt = (promptText: string, enabled: boolean): Promise<void> =>
    updateConversationOptions(opts => ({
      ...opts,
      systemPrompt: promptText,
      promptEnabled: enabled && Boolean(promptText.trim()),
    }))

  const saveConversationImageRatio = (ratio: string, quality: '2K' | '4K'): Promise<void> =>
    updateConversationOptions(opts => ({
      ...opts,
      imageAspectRatio: ratio,
      imageQualitySize: quality,
    }))

  const moveSessionToGroup = async (targetSession: StoredRecord, targetGroup: string | null): Promise<void> => {
    const currentMemberships = memberships.filter(r => str(valueOf(r).conversationId) === targetSession.id)
    const added = targetGroup?.trim() ? [groupMemberRecord(targetGroup, targetSession.id)] : []
    await currentRuntime().client.saveRecords([
      ...removedMemberships(currentMemberships.filter(m => m.id !== added[0]?.id)),
      ...added,
    ])
    await changed()
  }

  const renameGroup = async (oldName: string, nextName: string): Promise<void> => {
    const trimmed = nextName.trim()
    if (!trimmed || trimmed === oldName) return
    const matched = memberships.filter(r => str(valueOf(r).groupName) === oldName)
    await currentRuntime().client.saveRecords([
      ...removedMemberships(matched),
      ...matched.flatMap(m => (str(valueOf(m).conversationId) ? [groupMemberRecord(trimmed, str(valueOf(m).conversationId))] : [])),
    ])
    await changed()
    setExpandedGroups(prev => ({ ...prev, [trimmed]: prev[oldName] === true }))
    saveCustomGroups(customGroups.map(g => (g === oldName ? trimmed : g)))
  }

  const deleteGroup = async (groupName: string): Promise<void> => {
    const matched = memberships.filter(r => str(valueOf(r).groupName) === groupName)
    await currentRuntime().client.saveRecords(removedMemberships(matched))
    await changed()
    saveCustomGroups(customGroups.filter(g => g !== groupName))
  }

  const clearAllSessions = async (): Promise<void> => {
    // 一次事务删完；逐个删除会让每个会话都重扫整张表。
    await currentRuntime().client.saveRecords(
      allSessions.map(item => recordOf('sessions', item.id, { ...item.payload, clientModifiedAt: updated(item) }, true))
    )
    await changed()
    draftsBySession.current.clear()
    queuesRef.current = {}
    setQueues({})
    Object.keys(rewindsRef.current).forEach(id => updateRewind(id))
    setDraftMode(true)
    setDraftGroup(undefined)
    setDraftOptions({})
    setSelected(undefined)
  }

  /** 新会话首条消息后用当前模型概括标题；失败或用户已改名时保留原标题，不影响回复。 */
  const generateTitle = async (chat: StoredRecord, question: string, config: JsonObject): Promise<(() => Promise<void>) | undefined> => {
    try {
      const current = currentRuntime()
      const prompt = recordOf('messages', crypto.randomUUID(), { sender: 'User', text: `<request>\n${question.slice(0, 4000)}\n</request>` })
      const result = await generate(sessionRef.current, modelRequest(config, [prompt], CONVERSATION_TITLE_PROMPT), AbortSignal.timeout(60_000), () => undefined, refreshSession)
      const title = normalizeGeneratedTitle(result.text)
      if (!title || !current.alive || runtime.current !== current) return
      const apply = async () => {
        const stored = (await current.client.snapshot()).records.find(r => r.entity === 'sessions' && r.id === chat.id)
        if (!current.alive || !stored || stored.deleted || stored.payload.title !== chat.payload.title) return
        await current.client.saveRecords([{ ...stored, payload: { ...stored.payload, title, clientModifiedAt: updated(stored) } }])
        await changed()
      }
      await apply()
      return apply
    } catch {
      // 标题只是辅助信息，保留首条消息截取的标题即可。
    }
  }

  /** 上次请求用到的历史附件，连续追问时不重复下载。 */
  const historyFiles = useRef(new Map<string, ModelAttachment>())
  /** 重答和编辑读取同步原件，不读取可能被用户改过的本机下载文件。 */
  const downloadOriginal = async (rows: StoredRecord[], file: StoredRecord): Promise<File> => {
    const bytes = await downloadResource(currentRuntime().client, sessionRef.current, rows, file, refreshSession)
    return new File([bytes], safeDownloadName(file.payload.name), { type: str(file.payload.mime, 'application/octet-stream') })
  }

  const reply = async (
    chat: StoredRecord,
    context: StoredRecord[],
    filesForModel?: File[],
    newChatOptions?: JsonObject,
    fastState?: { records: StoredRecord[]; cursor: number; epoch?: number; pausedEpoch?: number; secretsEpoch?: number },
    /** 重答要替换掉的旧回答；inPlace 表示后面还有别的问答，新回答留在原位置。 */
    replace?: { branch: StoredRecord[]; inPlace: boolean; model?: StoredRecord },
  ): Promise<void> => {
    // 与新回答同一事务写入；已在别处删除的跳过，否则整批保存会被拒绝。
    const replacedTombstones = (rows: StoredRecord[]): StoredRecord[] => {
      if (!replace?.branch.length) return []
      const alive = new Set(rows.filter(r => r.entity === 'messages' && !r.deleted).map(r => r.id))
      return replace.branch.filter(message => alive.has(message.id)).map(message => recordOf('messages', message.id, message.payload, true))
    }
    const current = currentRuntime()
    // 切换模型重答时，新选择要到下一次渲染才生效，必须直接传入。
    const chosen = replace?.model ?? selectedModel
    if (!chosen) {
      setSettingsFromAppInfo(false)
      setSettings('models')
      throw new Error('消息已保存。请添加或同步模型后，点击消息下方的「重新回答」')
    }
    if (!navigator.onLine) throw new Error('消息已离线保存，联网后点击消息下方的「重新回答」')
    const state = fastState ?? (await current.client.snapshot())
    if (!isBuiltinModel(valueOf(chosen), str(chosen.payload.key))) await current.crypto.unlock(current.client, sessionRef.current, state.secretsEpoch ?? 0, refreshSession)
    let config = isBuiltinModel(valueOf(chosen), str(chosen.payload.key))
      ? builtinModels.find(model => model.model === valueOf(chosen).model)
      : await current.crypto.decodeSettings(valueOf(chosen), 'api_configs', str(chosen.payload.key))
    let usingDedicatedVoiceLlm = false
    if (voiceChatEnabled && voiceSetting) {
      const voiceCfg = await decodeVoicePipelineConfig().catch(() => undefined)
      if (voiceCfg && voiceCfg.chatPlatform !== 'FollowActive' && voiceCfg.chatModel.trim() && voiceCfg.chatApiKey.trim()) {
        const channel =
          voiceCfg.chatPlatform === 'Google'
            ? 'Gemini'
            : voiceCfg.chatPlatform === 'Anthropic'
              ? 'Anthropic'
              : 'OpenAI兼容'
        config = {
          provider: voiceCfg.chatPlatform,
          channel,
          address: voiceCfg.chatEndpoint,
          model: voiceCfg.chatModel,
          apiKey: voiceCfg.chatApiKey,
        }
        usingDedicatedVoiceLlm = true
      }
    }
    if (!isObject(config)) throw new Error('模型配置无效')
    const chatSetting = liveRecords.current.find(r => r.entity === 'user_settings' && !r.deleted && r.payload.kind === 'conversation_settings' && r.payload.key === chat.id)
    const options = newChatOptions ?? valueOf(chatSetting)
    const lastUser = context.findLast(message => !message.deleted && !message.payload.isError && message.payload.sender === 'User')
    const lastUserText = str(lastUser?.payload.text)
    const replyTimestamp = (now: number): number => (replace?.inPlace && lastUser ? Number(lastUser.payload.timestamp) + 1 : now)
    const imageOnly = valueOf(chosen).imageConfig === true
    const preview = session.user.id === 'local-preview-user'
    // 安卓固定前缀 + 会话自定义指令，记忆资料追加在后。
    let system = stableSystemPrompt(lastUserText, options.promptEnabled === true ? str(options.systemPrompt) : '')
    const titleTask = newChatOptions && !imageOnly && !preview && lastUserText.trim() ? generateTitle(chat, lastUserText, config) : undefined
    const memory = conversationMemory(
      state.records,
      chat.id,
      async () => {
        if (!current.alive) throw new Error('当前账号工作区已关闭')
        return (await current.client.snapshot()).records
      },
      lastUserText
    )
    if (memory) system += `\n\n${memory.prompt}`
    // 发送阶段（上传、保存）点过停止时不再请求模型。
    controllers.current.get(chat.id)?.signal.throwIfAborted()
    const abort = new AbortController()
    controllers.current.set(chat.id, abort)
    const startedAt = Date.now()
    // 回复 ID 先定下来：实时快照和定稿消息用同一个 ID，其他设备才能无缝换成正式消息。
    const replyId = crypto.randomUUID()
    let live: ReturnType<typeof livePublisher> | undefined
    showStreaming({
      text: '',
      reasoning: '',
      activeStatus: imageOnly ? '正在生成图片' : '等待首个响应',
      sessionId: chat.id,
      startedAt,
      messageId: replyId,
    })
    try {
      const auth = { session: () => sessionRef.current, refresh: refreshSession }
      let mcp: Awaited<ReturnType<typeof freezeCloudMcp>> = { tools: [], guide: '' }
      const secretsEpoch = state.secretsEpoch
      if (!preview && !imageOnly && state.pausedEpoch === undefined && state.epoch !== undefined && secretsEpoch !== undefined && enabledCloudMcpServers(state.records).length) {
        let unlock: Promise<void> | undefined
        mcp = await freezeCloudMcp(
          auth,
          session.user.id,
          state.records,
          abort.signal,
          async (value, key) => {
            await (unlock ??= current.crypto.unlock(current.client, sessionRef.current, secretsEpoch, refreshSession))
            return current.crypto.decodeSettings(value, 'mcp_servers', key)
          },
          4_000,
        )
      }
      abort.signal.throwIfAborted()
      if (!current.alive || runtime.current !== current || sessionRef.current.user.id !== session.user.id) return
      let cloudMode = cloudChatMode(imageOnly, options, state.records, lastUserText, mcp.tools.length > 0)
      if (replace?.inPlace && cloudMode !== 'model') {
        // 云端归档只能写到对话末尾；中间轮次改用普通对话，需要服务器时明确拒绝，避免打乱顺序。
        if (cloudMode === 'computer') throw new Error('使用远程代理时只能重新回答最后一轮')
        cloudMode = 'model'
      }
      const useCloudAgent = cloudMode !== 'model'
      if (useCloudAgent && preview) throw new Error('请登录账号并完成同步后使用云端工具')
      if (!useCloudAgent && !preview) {
        live = livePublisher(auth, chat.id, replyId, () => abort.abort())
        live.update({ text: '', reasoning: '', activeStatus: '正在连接模型' })
      }
      // 本地免登录预览模式下，若选用内置演示模型且未使用自定义语音 LLM，则执行本地流式演示。
      if (session.user.id === 'local-preview-user' && isBuiltinModel(valueOf(chosen), str(chosen.payload.key)) && !usingDedicatedVoiceLlm) {
        const sleep = (ms: number) => new Promise<void>(resolve => window.setTimeout(resolve, ms))
        const demoStep: ExecutionStepItem = {
          id: crypto.randomUUID(),
          type: 'tool',
          title: '调用工具：everytalk_memory · 检索上下文',
          labels: [lastUserText.slice(0, 24) || '当前输入', str(config.model)],
          completed: false,
        }
        const reasoningLines = [
          `正在解析用户输入：「${lastUserText.slice(0, 36) || '演示请求'}」…`,
          '正在执行工具调用并整合多端同步上下文…',
          '推理完成，准备生成结构化回复与代码卡片。',
        ]
        let accReasoning = ''
        for (const line of reasoningLines) {
          if (!current.alive || abort.signal.aborted) return
          accReasoning = accReasoning ? `${accReasoning}\n${line}` : line
          showStreaming({
            text: '',
            reasoning: accReasoning,
            executionSteps: [demoStep],
            activeStatus: '思考与工具执行中',
            sessionId: chat.id,
            startedAt,
          })
          await sleep(450)
        }
        const finishedStep: ExecutionStepItem = { ...demoStep, completed: true }
        const demoReplyChunks = [
          `收到你的消息：「**${lastUserText.slice(0, 48) || '预览测试'}**」。\n\n`,
          '当前处于 **本地免登录预览模式**，已完整展示实时扫光思考、工具步骤流转与正文流式输出效果：\n\n',
          '```ts\n// EveryTalk Web × Android UI 对齐示例\nexport const dialogRadius = "28px";\nexport const pillButtonHeight = "48px";\n```\n\n',
          '你可以在左下角「设置」中配置任意自定义 API Key 进行真实模型对话，或点击消息底部的胶囊与菜单体验全部弹窗。',
        ]
        let accText = ''
        for (const chunk of demoReplyChunks) {
          if (!current.alive || abort.signal.aborted) return
          accText += chunk
          showStreaming({
            text: accText,
            reasoning: accReasoning,
            executionSteps: [finishedStep],
            sessionId: chat.id,
            startedAt,
          })
          await sleep(260)
        }
        const fresh = await current.client.snapshot()
        const storedChat = fresh.records.find(r => r.entity === 'sessions' && r.id === chat.id)
        const now = updated(storedChat ?? chat)
        const id = crypto.randomUUID()
        await current.client.saveRecords([
          recordOf('messages', id, {
            sessionId: chat.id,
            text: accText,
            sender: 'AI',
            timestamp: replyTimestamp(now),
            isError: false,
            outputType: 'general',
            modelName: str(config.model),
            providerName: str(config.provider),
            reasoning: accReasoning,
            executionSteps: [finishedStep] as unknown as JsonObject[],
            executionStartedAt: startedAt,
            executionFinishedAt: now,
            executionDurationMs: Math.max(1000, now - startedAt),
          }),
          ...replacedTombstones(fresh.records),
          recordOf('sessions', chat.id, { ...(storedChat ?? chat).payload, clientModifiedAt: now, lastModifiedTimestamp: now }),
        ])
        await changed()
        if (voiceChatEnabled && activeIdRef.current === chat.id && accText.trim()) void readAloud(id, accText)
        return
      }
      const originalFiles = filesForModel ?? []
      if (filesForModel === undefined && lastUser && session.user.id !== 'local-preview-user') {
        const resources = originalAttachments(state.records, lastUser)
        checkModelAttachmentBudget(resources.reduce((total, file) => total + Number(file.payload.originalSize ?? file.payload.size), 0), imageOnly)
        for (const file of resources) {
          abort.signal.throwIfAborted()
          originalFiles.push(await downloadOriginal(state.records, file))
        }
      }
      abort.signal.throwIfAborted()
      const attachments = await modelAttachments(originalFiles, imageOnly)
      // 云端任务由后端自己压缩历史；普通对话在这里按模型窗口省略最早的内容。
      const trimmed = useCloudAgent ? { messages: context, omitted: 0 } : trimContext(config, context, system)
      setOmittedCounts(all => (all[chat.id] ?? 0) === trimmed.omitted ? all : { ...all, [chat.id]: trimmed.omitted })
      const history: ModelAttachment[] = []
      if (!imageOnly && !preview) {
        // 从近到远带上历史附件，追问之前的图片或文件时模型才看得到；装不下或已不可用的跳过，不影响本次提问。
        let room = MAX_CHAT_ATTACHMENT_BYTES - originalFiles.reduce((total, item) => total + item.size, 0)
        const kept = new Map<string, ModelAttachment>()
        const inputs = modelCapabilities(config).input
        // 只带得到过回答的那些轮次：没有回答的附件可能正是上次失败的原因。
        const answered = trimmed.messages.filter((m, index, all) => m.payload.sender === 'User' && all[index + 1]?.payload.sender === 'AI')
        for (const message of answered.reverse()) {
          for (const item of originalAttachments(state.records, message)) {
            // 云端任务失败后不能在这里自动重试，只带模型明确支持的类型。
            if (useCloudAgent && !inputs.includes(str(item.payload.mime).split('/')[0])) continue
            const size = Number(item.payload.originalSize ?? item.payload.size)
            if (!(size <= room) || attachments.length + kept.size >= 50) continue
            abort.signal.throwIfAborted()
            const ready = historyFiles.current.get(item.id) ?? await downloadOriginal(state.records, item).then(async original => ({ ...(await modelAttachments([original]))[0]!, messageId: message.id })).catch(() => undefined)
            if (!ready) continue
            room -= size
            kept.set(item.id, ready)
          }
        }
        // 只留这次用到的，内存占用不超过一次请求的附件预算。
        historyFiles.current = kept
        history.push(...kept.values())
      }
      abort.signal.throwIfAborted()
      if (imageOnly) {
        const prompt = lastUserText.trim()
        if (!prompt) throw new Error('图片提示词不能为空')
        const effectiveRatio = str(options.imageAspectRatio)
        // 2K/4K 只有 Seedream 和 Gemini 认识；其他模型写入会覆盖用户配置的像素尺寸并导致请求失败。
        const sizedByQuality = imageProtocol(config) === 'gemini' || /doubao|seedream|volces/i.test(`${str(config.model)} ${str(config.provider)} ${str(config.address)}`)
        const effectiveQuality = sizedByQuality && ['2K', '4K'].includes(str(options.imageQualitySize)) ? str(options.imageQualitySize) : ''
        const imageConfigOverride: JsonObject = {
          ...config,
          ...(effectiveRatio
            ? {
                aspectRatio: effectiveRatio,
                modelParameters: {
                  ...(isObject(config.modelParameters) ? config.modelParameters : {}),
                  imageAspectRatio: effectiveRatio,
                },
              }
            : {}),
          ...(effectiveQuality ? { imageSize: effectiveQuality, geminiImageSize: effectiveQuality } : {}),
        }
        const result = await generateImage(sessionRef.current, imageRequest(imageConfigOverride, prompt, attachments), abort.signal, refreshSession)
        if (!current.alive || abort.signal.aborted) return
        const fresh = await current.client.snapshot(),
          storedChat = fresh.records.find(r => r.entity === 'sessions' && r.id === chat.id)
        if (storedChat?.deleted || context.some(m => fresh.records.some(r => r.id === m.id && r.entity === 'messages' && r.deleted))) throw new Error('这段对话已在另一端删除，图片未保存')
        const now = updated(storedChat ?? chat),
          id = replyId,
          resources: StoredRecord[] = []
        for (const [index, dataUrl] of result.images.entries()) resources.push(...(await uploadResource(current.client, sessionRef.current, dataUrlFile(dataUrl, index), chat.id, id, refreshSession)))
        const text = result.text || '已生成图片'
        await current.client.saveRecords([
          recordOf('messages', id, {
            sessionId: chat.id,
            text,
            sender: 'AI',
            timestamp: replyTimestamp(now),
            isError: false,
            outputType: 'image',
            modelName: str(config.model),
            providerName: str(config.provider),
            executionStartedAt: startedAt,
            executionFinishedAt: now,
            executionDurationMs: Math.max(0, now - startedAt),
          }),
          recordOf('sessions', chat.id, { ...(storedChat ?? chat).payload, clientModifiedAt: now, lastModifiedTimestamp: now }),
          ...resources,
          ...replacedTombstones(fresh.records),
        ])
        await changed()
        return
      }
      let webSearchResults: SearchResult[] = []
      let search: Parameters<typeof builtinTools>[0]['search']
      // 原生搜索优先；否则只声明选中且密钥有效的搜索工具，是否调用由模型决定。
      const nativeSearch = nativeWebSearch(config) !== undefined
      if (!nativeSearch && selectedSearch) {
        const searchConfig = await current.crypto.decodeSettings(valueOf(selectedSearch), 'web_search_configs', str(selectedSearch.payload.key)).catch(() => undefined)
        const apiKey = isObject(searchConfig) && typeof searchConfig.apiKey === 'string' ? searchConfig.apiKey.trim() : ''
        const provider = isObject(searchConfig) ? normalizeSearchProvider(searchConfig.providerId ?? selectedSearch.payload.key) : undefined
        if (apiKey && provider) search = { provider, apiKey, onResults: results => {
          webSearchResults = [...webSearchResults, ...results.filter(item => !webSearchResults.some(old => old.url === item.url))]
        } }
      }
      const tools = combineTools(builtinTools({ session: () => sessionRef.current, refreshSession, signal: abort.signal, search }), memory?.tools)
      if (useCloudAgent) {
        if (!lastUser) throw new Error('云端任务需要一条用户消息')
        if (state.pausedEpoch !== undefined || state.epoch === undefined || state.secretsEpoch === undefined) throw new Error('请先完成账号同步再启动云端任务')
        await current.crypto.unlock(current.client, sessionRef.current, state.secretsEpoch, refreshSession)
        // 普通聊天允许 MCP／Skill，但即使会话保留上次的电脑设置，也不带入 SSH 权限。
        const ids = cloudMode === 'computer'
          ? [...new Set([options.computerId, ...(Array.isArray(options.additionalComputerIds) ? options.additionalComputerIds : [])].filter((id): id is string => typeof id === 'string' && id !== ''))] : []
        const computers = await Promise.all(ids.map(async id => {
          const record = state.records.find(row => !row.deleted && row.entity === 'user_settings' && row.payload.kind === 'computers' && (row.payload.key === id || valueOf(row).localId === id))
          if (!record) throw new Error('所选服务器还未同步，请刷新后重新选择')
          // 直接从该账号原始设置解密，不从网页展示模型读取主机指纹或凭据。
          const value = await current.crypto.decodeSettings(valueOf(record), 'computers', str(record.payload.key))
          if (!isObject(value)) throw new Error('服务器设置无效')
          return { id: str(record.payload.key), value }
        }))
        if (cloudMode === 'computer' && !computers.length) throw new Error('请先选择云端任务的电脑')
        const sshTargets = computers.filter(({ value }) => value.provider !== 'CLOUDFLARE')
        const cloudflareTools = cloudflareAgentTools(computers.filter(({ value }) => value.provider === 'CLOUDFLARE'), chat.id)
        const sshTools = sshTargets.length ? sshAgentTools(sshTargets) : []
        const workspaces = cloudflareTools.length ? { [chat.id]: cloudflareWorkspace(attachments) } : undefined
        // 不随本轮取消中止：同版本的下载会被后续发送复用，让它在后台跑完填充缓存。
        const skills = await freezeAgentSkills(state.records, lastUserText, part => {
          if (!current.alive || sessionRef.current.user.id !== session.user.id) throw new Error('当前账号工作区已关闭')
          return downloadPart(current.client, sessionRef.current, part, refreshSession)
        })
        const input = cloudAgentInput({ id: crypto.randomUUID(), session: chat, lastUser, assistantId: replyId, state,
          resources: state.records.filter(row => row.entity === 'attachments' && !row.deleted && row.payload.sessionId === chat.id && row.payload.messageId === lastUser.id && isUserVisibleAttachment(row)),
          config, history: context, system: [system, skills.guide, mcp.guide].filter(Boolean).join('\n\n'), attachments: [...history, ...attachments],
          tools: [...sshTools, ...cloudflareTools, ...skillAgentTools(skills.versions), ...mcp.tools], workspaces, definitions: tools.definitions,
          ...(search ? { search: { provider: search.provider, apiKey: search.apiKey } } : {}), memory: Boolean(memory), nativeSearch,
          taskTargets: computers.map(({ id, value }) => ({ computerId: id, displayName: str(value.displayName) || id })),
        })
        abort.signal.throwIfAborted()
        if (!current.alive || runtime.current !== current || sessionRef.current.user.id !== session.user.id) return
        // 提交前就记下任务 ID：响应丢失或中途刷新时，仍能按 ID 查到结果并正确处理旧回答。
        const pending = rewindsRef.current[chat.id]
        if (replace?.branch.length && pending) updateRewind(chat.id, { ...pending, replyId, runId: str(input.id), startedAt: Date.now() })
        const latest = await createCloudAgent(auth, session.user.id, input).catch(error => {
          if (error instanceof AgentStartRejected && rewindsRef.current[chat.id]?.replyId === replyId) updateRewind(chat.id)
          throw error
        })
        if (!current.alive || runtime.current !== current || sessionRef.current.user.id !== session.user.id) return
        if (cloudWatcher.current) cloudWatcher.current.track(latest)
        else showCloudRun(latest)
        if (abort.signal.aborted && latest.running) await controlCloudRun(latest, { type: 'stop' })
        return
      }
      const request = modelRequest(config, trimmed.messages, system, [...history, ...attachments])
      let pendingPartial: ModelResult | undefined
      let rafHandle = 0
      // 只有步骤数或状态文字真正变化才立即刷新；用过工具后的普通增量仍按帧合并。
      let lastStepCount = 0
      let lastStatus: string | undefined
      let processFinishedAt: number | undefined
      const flushDelta = () => {
        rafHandle = 0
        if (!pendingPartial || !current.alive) return
        const nextPartial = pendingPartial
        pendingPartial = undefined
        const execView = buildAiMessageExecution(replyId, {
          text: nextPartial.text,
          reasoning: nextPartial.reasoning,
          ...(nextPartial.executionSteps?.length ? { executionSteps: nextPartial.executionSteps as unknown as JsonObject[] } : {}),
          ...(nextPartial.executionTrace?.length ? { executionTrace: nextPartial.executionTrace as unknown as JsonObject[] } : {}),
        })
        if (execView.contentText.trim() && processFinishedAt === undefined) {
          processFinishedAt = Date.now()
        } else if (!execView.contentText.trim() && nextPartial.executionSteps?.some(step => !step.completed)) {
          processFinishedAt = undefined
        }
        showStreaming({
          ...nextPartial,
          sessionId: chat.id,
          startedAt,
          messageId: replyId,
          ...(processFinishedAt !== undefined ? { processFinishedAt } : {}),
        })
      }
      let latestPartial: ModelResult | undefined
      let result: ModelResult
      let failure: unknown
      try {
        const ask = (body: typeof request) => generate(
          sessionRef.current,
          nativeSearch ? withNativeWebSearch(body, config) : body,
          abort.signal,
          partial => {
            live?.update(partial)
            if (!current.alive) return
            const stepCount = partial.executionSteps?.length ?? 0
            const isImmediate = stepCount !== lastStepCount || partial.activeStatus !== lastStatus
            lastStepCount = stepCount
            lastStatus = partial.activeStatus
            pendingPartial = partial
            latestPartial = partial
            if (isImmediate) {
              if (rafHandle) {
                window.cancelAnimationFrame(rafHandle)
                rafHandle = 0
              }
              flushDelta()
            } else if (!rafHandle) {
              rafHandle = window.requestAnimationFrame(flushDelta)
            }
          },
          refreshSession,
          tools
        )
        result = await ask(request).catch(error => {
          // 还没有任何输出就失败，且带了旧附件：可能是模型不收这些文件，去掉后重试一次，不让整个会话卡住。
          if (!history.length || abort.signal.aborted || latestPartial?.text || latestPartial?.reasoning || latestPartial?.executionSteps?.length) throw error
          return ask(modelRequest(config, trimmed.messages, system, attachments))
        })
      } catch (error) {
        // 停止或断线时保留已经生成的正文并标记未完成（对齐安卓 ApiHandler）；一个字都没有才算彻底失败。
        // 重答时不用半段内容替换完整的旧回答，停止或出错都恢复原样。
        if (!current.alive || !latestPartial?.text.trim() || replace?.branch.length) throw error
        failure = error
        result = {
          ...latestPartial,
          incomplete: true,
          ...(latestPartial.executionSteps ? { executionSteps: latestPartial.executionSteps.map(step => ({ ...step, completed: true })) } : {}),
        }
      } finally {
        if (rafHandle) {
          window.cancelAnimationFrame(rafHandle)
          rafHandle = 0
        }
        flushDelta()
      }
      if (!current.alive) return
      const fresh = await current.client.snapshot()
      const storedChat = fresh.records.find(r => r.entity === 'sessions' && r.id === chat.id)
      if (storedChat?.deleted || context.some(m => fresh.records.some(r => r.id === m.id && r.entity === 'messages' && r.deleted))) throw new Error('这段对话已在另一端删除，回复未保存')
      const now = updated(storedChat ?? chat),
        id = replyId
      const displaySegments = result.executionTrace?.length ? serializeTraceToDisplaySegments(result.executionTrace) : undefined
      const tokenUsage = normalizeTokenUsage(result.usage)
      await current.client.saveRecords([
        recordOf('messages', id, {
          sessionId: chat.id,
          text: result.text,
          sender: 'AI',
          timestamp: replyTimestamp(now),
          isError: false,
          outputType: 'general',
          modelName: str(config.model),
          providerName: str(config.provider),
          ...(result.incomplete ? { isIncomplete: true } : {}),
          ...(result.reasoning ? { reasoning: result.reasoning } : {}),
          ...(result.executionSteps?.length ? { executionSteps: result.executionSteps as unknown as JsonObject[] } : {}),
          ...(displaySegments?.length ? { displaySegments } : {}),
          ...(tokenUsage ? { tokenUsage } : {}),
          ...(webSearchResults.length ? { webSearchResults } : {}),
          executionStartedAt: startedAt,
          executionFinishedAt: now,
          executionDurationMs: Math.max(0, (processFinishedAt ?? now) - startedAt),
        }),
        ...replacedTombstones(fresh.records),
        recordOf('sessions', chat.id, { ...(storedChat ?? chat).payload, clientModifiedAt: now, lastModifiedTimestamp: now }),
      ])
      await changed()
      if (failure) throw failure
      if (voiceChatEnabled && activeIdRef.current === chat.id && result.text.trim()) void readAloud(id, result.text)
    } catch (error) {
      pauseQueue(chat.id)
      throw error
    } finally {
      // 有些路径停止后是正常返回，不经过上面的 catch。
      if (abort.signal.aborted) pauseQueue(chat.id)
      live?.finish()
      if (controllers.current.get(chat.id) === abort) controllers.current.delete(chat.id)
      if (current.alive) clearStreaming(chat.id)
      // 回复保存会话时可能带着稍早读到的旧标题；结束后再确认一次，标题已正确或用户改过名则不写。
      void titleTask?.then(apply => apply?.()).catch(() => undefined)
    }
  }

  /** queued 表示这条来自队列：不碰输入框里的新草稿，没发出去时放回队首。 */
  const send = async (overrideText?: string, queued?: QueuedMessage): Promise<void> => {
    const rawDraft = queued ? queued.text : typeof overrideText === 'string' ? overrideText : draft
    const outgoing = queued ? queued.files : files
    const originId = active?.id ?? ''
    if (!rawDraft.trim() && !outgoing.length) return
    const putBack = (): void => {
      if (!queued) return
      // 用户点了另一条的「立即发送」：那条已在队首，这条排到它后面，队列继续。
      updateQueue(originId, ({ items }) => sendNowRef.current.has(originId)
        ? { items: [...items.slice(0, 1), queued, ...items.slice(1)], paused: false }
        : { items: [queued, ...items], paused: true })
    }
    if (runningRef.current.has(originId)) {
      // 上一条还在上传或保存时不排队，否则同一份草稿会发两次。
      if (queued || overrideText !== undefined || !originId || !streaming || editing) { putBack(); return }
      const blocked = blockedInputMessage(rawDraft.trim(), imageMode)
      if (blocked) { setError(blocked); return }
      updateQueue(originId, queue => ({ ...queue, items: [...queue.items, { id: crypto.randomUUID(), text: rawDraft.trim(), files: outgoing }] }))
      setDraft('')
      setFiles([])
      return
    }
    if (activeCloudRun?.running) {
      // 追加内容由运行器排队和归档；等待审批或凭据时不接受普通消息。
      if (activeCloudRun.status === 'WAITING_USER' && activeCloudRun.waitingKind === 'question') {
        if (!rawDraft.trim() || outgoing.length) { putBack(); setError('请用纯文字回答云端任务的提问'); return }
        if (!await controlCloudRun(activeCloudRun, { type: 'answer', text: rawDraft.trim() })) putBack()
        else if (!queued) setDraft(value => value === rawDraft ? '' : value)
      } else if (['QUEUED', 'RUNNING', 'PAUSED'].includes(activeCloudRun.status)) {
        const pendingFiles = outgoing
        let accepted = false
        await run(async () => {
          const blocked = blockedInputMessage(rawDraft.trim(), false)
          if (blocked) throw new Error(blocked)
          if (pendingFiles.some(file => !/^image\/(jpeg|png|gif|webp)$/.test(file.type)) || pendingFiles.reduce((total, file) => total + Math.ceil(file.size / 3) * 4, 0) > 1_500_000) {
            throw new Error('追加图片只支持 JPEG、PNG、GIF 或 WebP，合计原文件不得超过 1125000 字节')
          }
          const current = currentRuntime()
          const images = (await modelAttachments(pendingFiles)).map(file => ({ type: 'image' as const, mimeType: file.mime, data: file.dataUrl.split(',')[1] }))
          if (!current.alive || runtime.current !== current || sessionRef.current.user.id !== session.user.id) return
          if (await controlCloudRun(activeCloudRun, { type: 'steer', text: rawDraft.trim(), messageUuid: crypto.randomUUID(), ...(images.length ? { images } : {}) })) {
            accepted = true
            if (queued) return
            setDraft(value => value === rawDraft ? '' : value)
            setFiles(value => value.filter(file => !pendingFiles.includes(file)))
          }
        })
        if (!accepted) putBack()
      } else {
        putBack()
        setError(activeCloudRun.waitingKind === 'secret' ? '请用任务里的「提交凭据」，不要发为普通消息' : '请先处理云端任务的等待事项，再追加消息')
      }
      return
    }
    // 安卓 AiContentSafetyPolicy：命中拦截规则时不保存、不发送，输入保留在编辑框。
    const blocked = blockedInputMessage(rawDraft.trim(), imageMode)
    if (blocked) {
      putBack()
      setError(blocked)
      return
    }
    setRunning(originId, true)
    setError('')
    const content = rawDraft.trim(),
      pendingFiles = outgoing
    const sending = new AbortController()
    controllers.current.set(originId, sending)
    let sentId: string | undefined
    try {
      const current = currentRuntime()
      const targetChatId = active?.id ?? crypto.randomUUID(),
        id = crypto.randomUUID()
      const resources: StoredRecord[] = []
      for (const file of pendingFiles) resources.push(...(await uploadResource(current.client, sessionRef.current, file, targetChatId, id, refreshSession, sending.signal)))
      if (!current.alive) return
      sending.signal.throwIfAborted()

      const editState = active ? rewindsRef.current[active.id] : undefined
      const edited = editState?.kind === 'edit' ? editState : undefined
      const now = updated(active)
      const fallbackTitle = (content || pendingFiles[0]?.name || '新对话').slice(0, 40)
      let chat = active
      let newChatOptions: JsonObject | undefined
      // 会话设置、分组与首条消息同一事务落盘，避免逐条写入反复全表读取。
      const chatSettings: StoredRecord[] = []
      if (!chat) {
        // 仅在消息校验与资源上传成功后，才连同首条用户消息一起写入会话记录，避免产生空会话。
        newChatOptions = {
          ...(selectedModel ? { modelId: str(selectedModel.payload.key) } : {}),
          ...draftOptions,
        }
        if (Object.keys(newChatOptions).length > 0) {
          chatSettings.push(plainSettingRecord('conversation_settings', targetChatId, newChatOptions))
        }
        if (draftGroup?.trim()) chatSettings.push(groupMemberRecord(draftGroup, targetChatId))
        chat = recordOf('sessions', targetChatId, {
          clientModifiedAt: now,
          title: fallbackTitle,
          creationTimestamp: now,
          lastModifiedTimestamp: now,
          isImageGeneration: imageMode,
        })
      } else {
        chat = recordOf('sessions', chat.id, {
          ...chat.payload,
          clientModifiedAt: now,
          lastModifiedTimestamp: now,
          title: str(chat.payload.title) === '新对话' ? fallbackTitle : chat.payload.title,
        })
      }
      const user = recordOf('messages', id, {
        sessionId: chat.id,
        text: content || pendingFiles.map(f => f.name).join('\n'),
        ...(edited?.segments?.length ? { bodySegments: [...edited.segments, { type: 'text', text: content }] } : {}),
        sender: 'User',
        timestamp: now,
        isError: false,
        outputType: 'general',
      })
      // 发送编辑后的内容才真正删除原消息及其后续；在此之前随时可以取消。
      const removed = edited
        ? liveRecords.current.filter(r => r.entity === 'messages' && !r.deleted && edited.hiddenIds.has(r.id)).map(r => recordOf('messages', r.id, r.payload, true))
        : []
      if (edited && rewindsRef.current[chat.id] !== edited) throw new Error('编辑已取消，消息没有发送')
      const written = [user, chat, ...chatSettings, ...resources, ...removed]
      await current.client.saveRecords(written)
      // 先把会话和用户消息合进界面，再切换选中会话；否则新会话尚未出现在列表里，会短暂显示最近的另一个会话。
      applyLocal(written)
      sentId = chat.id
      if (!active) {
        // 新对话有了正式 ID，运行状态和停止按钮一起移交。
        setRunning('', false)
        setRunning(chat.id, true)
        controllers.current.delete('')
        controllers.current.set(chat.id, sending)
      }
      if (edited) updateRewind(chat.id)
      if (!queued) draftsBySession.current.delete(originId)
      // 上传期间用户可能已打开别的会话，不强行拉回。
      const stillHere = activeIdRef.current === active?.id
      if (stillHere) queueUserTopAnchor(id, chat.id)
      if (!active && stillHere) {
        setDraftMode(false)
        setDraftGroup(undefined)
        setDraftOptions({})
        setSelected(chat.id)
      }
      // 上传附件期间可能已切到别的会话，只清掉这次发送的内容。
      if (!queued) {
        setDraft(value => (value.trim() === content ? '' : value))
        setFiles(value => (value === pendingFiles ? [] : value))
      }
      // 用户消息落盘后立即展示等待态指示器，并后台触发变更同步，不让快照等待拖慢首字发出。
      showStreaming({
        text: '',
        reasoning: '',
        activeStatus: imageMode ? '正在生成图片' : '等待首个响应',
        sessionId: chat.id,
        startedAt: Date.now(),
      })
      void changed()
      const writtenKeys = new Set(written.map(r => r.key))
      // 排队消息紧跟着上一条回答发出，界面数据可能还没刷新，直接读本地库保证上下文里有刚才的回答。
      const latestRecords = queued ? (await current.client.snapshot()).records : liveRecords.current
      const mergedRecords = [...latestRecords.filter(r => !writtenKeys.has(r.key)), ...written]
      const context = mergedRecords
        .filter(r => r.entity === 'messages' && !r.deleted && r.payload.sessionId === chat.id && r.id !== id)
        .sort((a, b) => Number(a.payload.timestamp) - Number(b.payload.timestamp))
      await reply(chat, [...context, user], pendingFiles, newChatOptions, {
        records: mergedRecords,
        cursor: snapshot.cursor,
        epoch: snapshot.epoch,
        pausedEpoch: snapshot.pausedEpoch,
        secretsEpoch: snapshot.secretsEpoch,
      })
    } catch (value) {
      if (sentId) {
        clearStreaming(sentId)
        pauseQueue(sentId)
      } else putBack()
      reportError(value, sentId ?? active?.id, '发送失败，未保存的输入仍在编辑框中')
    } finally {
      const endedId = sentId ?? originId
      if (controllers.current.get(endedId) === sending) controllers.current.delete(endedId)
      if (runtime.current?.alive) {
        setRunning(endedId, false)
        if (activeIdRef.current === endedId) input.current?.focus()
      } else runningRef.current.delete(endedId)
    }
  }

  /** 从队列取出一条发送；正在生成时先停掉当前回复，结束后由下面的 effect 接着发。 */
  const sendQueued = (id: string, itemId: string): void => {
    const item = queuesRef.current[id]?.items.find(entry => entry.id === itemId)
    if (!item || id !== activeId) return
    // 编辑历史消息时发送会替换原消息，排队的消息不能被当成编辑结果。
    if (rewindsRef.current[id] && !runningRef.current.has(id)) { setError('请先发送或取消正在编辑的消息，再发送排队的消息'); return }
    const rest = (queuesRef.current[id]?.items ?? []).filter(entry => entry.id !== itemId)
    if (runningRef.current.has(id)) {
      updateQueue(id, () => ({ items: [item, ...rest], paused: false }))
      sendNowRef.current.add(id)
      controllers.current.get(id)?.abort()
      return
    }
    sendNowRef.current.delete(id)
    updateQueue(id, () => ({ items: rest, paused: false }))
    void send(undefined, item)
  }
  const editQueued = (id: string, itemId: string): void => {
    const item = queuesRef.current[id]?.items.find(entry => entry.id === itemId)
    if (!item) return
    if (draft.trim() || files.length) { setError('请先处理输入框里的草稿，再编辑排队的消息'); return }
    updateQueue(id, queue => ({ ...queue, items: queue.items.filter(entry => entry.id !== itemId) }))
    setDraft(item.text)
    setFiles(item.files)
    input.current?.focus()
  }
  const activeQueue = activeId ? queues[activeId] : undefined
  const nextQueued = activeQueue && !activeQueue.paused && ready && !busy && !liveView && !activeRewind && !activeCloudRun?.running ? activeQueue.items[0]?.id : undefined
  const sendQueuedRef = useRef(sendQueued)
  sendQueuedRef.current = sendQueued
  // 当前会话空闲后依次发出排队消息；切到别的会话时先等着，回来再继续。
  useEffect(() => {
    if (!activeId || !nextQueued) return
    sendQueuedRef.current(activeId, nextQueued)
  }, [activeId, nextQueued])

  /**
   * 重新回答指定问题，或切换模型后重答（对齐安卓端 RegenerateController）。
   * 只替换该问题后面的连续 AI 回答，后续问答保留；新回答保存成功前旧回答仅隐藏，失败或停止会自动恢复。
   */
  const regenerateFromMessage = async (targetMessage: StoredRecord, overrideModelKey?: string) => {
    if (!active || runningRef.current.has(active.id)) return
    if (remoteRunning || activeCloudRun?.running) { setError('请先停止当前回复，再重新回答'); return }
    if (editing) { setError('请先发送或取消正在编辑的消息'); return }
    if (activeRewind?.replyId) { setError('上一次重新回答还在保存，请稍候'); return }
    const targetIndex = messages.findIndex(m => m.id === targetMessage.id)
    const userIndex = messages.findLastIndex((m, index) => index <= targetIndex && m.payload.sender === 'User')
    if (userIndex < 0) { setError('无法找到对应的用户消息来重新生成回答'); return }
    const question = messages[userIndex]
    const nextUserIndex = messages.findIndex((m, index) => index > userIndex && m.payload.sender === 'User')
    const branch = messages.slice(userIndex + 1, nextUserIndex < 0 ? undefined : nextUserIndex)
    const pendingRewind: MessageRewind = { kind: 'regenerate', sessionId: active.id, anchorId: question.id, hiddenIds: new Set(branch.map(m => m.id)) }
    setRunning(active.id, true)
    setError('')
    try {
      await run(async () => {
        if (overrideModelKey) {
          await chooseModel(overrideModelKey)
        }
        updateRewind(active.id, pendingRewind)
        if (nextUserIndex < 0) queueUserTopAnchor(question.id, active.id)
        else autoFollowRef.current = false
        await reply(active, messages.slice(0, userIndex + 1), undefined, undefined, undefined, { branch, inPlace: nextUserIndex >= 0, model: overrideModelKey ? models.find(m => str(m.payload.key) === overrideModelKey) : undefined })
      }, active.id)
    } finally {
      if (rewindsRef.current[active.id] === pendingRewind) updateRewind(active.id)
      setRunning(active.id, false)
    }
  }

  /** 对齐安卓 EditMessageController：回退到该消息并回填输入框；这里只隐藏，发送时才删除，取消即可原样恢复。 */
  const beginEdit = async (message: StoredRecord, text: string): Promise<void> => {
    if (!active || runningRef.current.has(active.id) || remoteRunning || activeCloudRun?.running || activeRewind) { setError('请先停止当前回复，再编辑历史消息'); return }
    if (draft.trim() || files.length) { setError('请先处理输入框里的草稿，再编辑历史消息'); return }
    const index = messages.findIndex(m => m.id === message.id)
    if (index < 0) return
    setRunning(active.id, true)
    setError('')
    try {
      await run(async () => {
        const originals: File[] = []
        for (const file of originalAttachments(liveRecords.current, message)) originals.push(await downloadOriginal(liveRecords.current, file))
        // 只发附件时正文是文件名占位，不回填成用户输入。
        const nextDraft = originals.length && text === originals.map(file => file.name).join('\n') ? '' : text
        const segments = Array.isArray(message.payload.bodySegments) ? message.payload.bodySegments.filter(isObject).filter(part => part.type !== 'text') : []
        updateRewind(active.id, { kind: 'edit', sessionId: active.id, anchorId: message.id, hiddenIds: new Set(messages.slice(index).map(m => m.id)), segments })
        // 附件下载期间切走了：内容存进原会话的草稿，不覆盖当前会话。
        if (activeIdRef.current !== active.id) {
          draftsBySession.current.set(active.id, { draft: nextDraft, files: originals })
          return
        }
        setDraft(nextDraft)
        setFiles(originals)
        window.setTimeout(() => input.current?.focus(), 0)
      })
    } finally {
      setRunning(active.id, false)
    }
  }
  const cancelEdit = (): void => {
    if (!activeId || runningRef.current.has(activeId)) return
    updateRewind(activeId)
    setDraft('')
    setFiles([])
  }

  /**
   * 导出单条 AI 回复文本为 Markdown 文件（对齐安卓端 ExportTextDialog / 导出文本）。
   */
  const exportMessageMarkdown = (message: StoredRecord) => {
    const content = str(message.payload.text)
    const blob = new Blob([content], { type: 'text/markdown;charset=utf-8' })
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = `everytalk-reply-${message.id.slice(0, 8)}.md`
    a.click()
    window.setTimeout(() => URL.revokeObjectURL(url), 1000)
  }

  const download = async (attachment: StoredRecord) => {
    const current = currentRuntime()
    if (downloads.preferences && downloads.supported) {
      await downloads.authorize()
      if (await downloads.save(attachment)) return
      throw new Error('保存目录已变化，请重新点击附件')
    }
    const localFile = await receiveFileForPreview(current.client, sessionRef.current, records, attachment, refreshSession)
    if (!current.alive) return
    // 使用下载链接，HTML/SVG 等主动内容不会在本站上下文执行。
    const url = URL.createObjectURL(localFile)
    const anchor = document.createElement('a')
    anchor.href = url
    anchor.download = str(attachment.payload.name, 'file')
    anchor.click()
    window.setTimeout(() => URL.revokeObjectURL(url), 10_000)
  }

  const exportLocal = () => {
    const url = URL.createObjectURL(new Blob([JSON.stringify({ exportedAt: new Date().toISOString(), records }, null, 2)], { type: 'application/json' }))
    const anchor = document.createElement('a')
    anchor.href = url
    anchor.download = 'everytalk-web-backup.json'
    anchor.click()
    window.setTimeout(() => URL.revokeObjectURL(url), 1000)
  }

  const shareFile = async (attachment: StoredRecord): Promise<void> => {
    const current = currentRuntime()
    const file = await receiveFileForPreview(current.client, sessionRef.current, records, attachment, refreshSession)
    if (!current.alive) return
    if (!navigator.canShare?.({ files: [file] })) throw new Error('当前浏览器不能分享此类文件，请先保存后使用系统打开')
    try {
      await navigator.share({ files: [file], title: file.name })
    } catch (value) {
      if (value instanceof DOMException && value.name === 'AbortError') return
      throw new Error('系统未允许此次文件分享，请保存后从本地打开')
    }
  }

  const previewAttachment = async (attachment: StoredRecord): Promise<void> => {
    const current = currentRuntime()
    const file = await receiveFileForPreview(current.client, sessionRef.current, records, attachment, refreshSession)
    if (current.alive) setPreviewFile(file)
  }

  const sendReport = async (): Promise<void> => {
    if (!report || report.sending) return
    const message = report.message
    setReport({ ...report, sending: true })
    try {
      const imageCount = records.filter(
        r => r.entity === 'attachments' && !r.deleted && r.payload.messageId === message.id && str(r.payload.kind) === 'image' && (!r.payload.chunkCount || r.payload.chunkIndex === 0)
      ).length
      const response = await authenticatedFetch(
        sessionRef.current,
        `${apiBaseUrl}/v1/report`,
        {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          cache: 'no-store',
          body: JSON.stringify({
            messageId: message.id,
            category: report.category,
            details: report.details,
            messageText: str(message.payload.text),
            imageCount,
            isImageGeneration: message.payload.outputType === 'image',
            modelName: str(message.payload.modelName),
            providerName: str(message.payload.providerName),
          }),
        },
        refreshSession
      )
      const body: unknown = await response.json().catch(() => undefined)
      if (!response.ok) throw new Error(isObject(body) && typeof body.error === 'string' ? body.error : `举报失败（HTTP ${response.status}）`)
      const next = [...new Set([...reported, message.id])].slice(-500)
      setReported(next)
      localStorage.setItem(reportedKey, JSON.stringify(next))
      setReport(undefined)
    } catch (value) {
      setReport(current => current && { ...current, sending: false })
      throw value
    }
  }

  const removeSession = async (target?: StoredRecord) => {
    const sessionToRemove = target ?? active
    if (!sessionToRemove) return
    await currentRuntime().client.saveLocal('sessions', sessionToRemove.id, { ...sessionToRemove.payload, clientModifiedAt: updated(sessionToRemove) }, true)
    await changed()
    draftsBySession.current.delete(sessionToRemove.id)
    updateQueue(sessionToRemove.id, () => ({ items: [], paused: false }))
    updateRewind(sessionToRemove.id)
    if (sessionToRemove.id === activeId) {
      setDraftMode(true)
      setSelected(undefined)
      setDraft('')
      setFiles([])
    }
    closeAllMenus()
  }

  const groupedSessionIds = useMemo(
    () => new Set(memberships.map(m => str(valueOf(m).conversationId)).filter(Boolean)),
    [memberships]
  )
  const pinnedSessions = useMemo(
    () => sortedSessions.filter(item => pinned.has(item.id)),
    [sortedSessions, pinned]
  )
  const ungroupedSessions = useMemo(
    () => sortedSessions.filter(item => !pinned.has(item.id) && !groupedSessionIds.has(item.id)),
    [sortedSessions, pinned, groupedSessionIds]
  )
  // 与安卓一致：先显示 10 个未分组会话；当前会话更靠后时多显示到它为止。
  const ungroupedLimit = Math.max(ungroupedPageLimit, ungroupedSessions.findIndex(item => item.id === activeId) + 1)
  const hiddenUngroupedCount = Math.max(0, ungroupedSessions.length - ungroupedLimit)

  /**
   * 渲染含完整 Markdown、语法高亮代码块、数学公式与文件引用的消息正文。
   */
  const renderFormattedMessageText = useCallback(
    (
      text: string,
      attachments: StoredRecord[],
      renderFile: (attachment: StoredRecord, label?: string) => React.ReactNode,
      isStreamingMessage = false
    ) => (
      <MarkdownContent
        text={text}
        attachments={attachments}
        renderFile={attachments.length ? renderFile : NO_FILE}
        isStreaming={isStreamingMessage}
        onOpenFullscreen={setFullscreenCode}
      />
    ),
    []
  )

  /**
   * 导出整段对话为 Markdown 文件（Web 端便捷导出增强）。
   */
  const exportSessionMarkdown = (targetSession: StoredRecord) => {
    const title = cleanConversationTitle(str(targetSession.payload.title))
    const sessionMessages = records
      .filter(r => r.entity === 'messages' && !r.deleted && r.payload.sessionId === targetSession.id)
      .sort((a, b) => Number(a.payload.timestamp) - Number(b.payload.timestamp))
    const md = [
      `# ${title}`,
      '',
      ...sessionMessages.flatMap(m => {
        const role = m.payload.sender === 'User' ? '用户' : `AI (${str(m.payload.modelName, 'Model')})`
        return [`## ${role}`, '', str(m.payload.text), '']
      }),
    ].join('\n')
    const blob = new Blob([md], { type: 'text/markdown;charset=utf-8' })
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = `${title.replace(/[\\/:*?"<>|]/g, '_') || 'everytalk-chat'}.md`
    a.click()
    window.setTimeout(() => URL.revokeObjectURL(url), 1000)
  }

  /** 计算左侧边栏悬浮菜单在视口中的固定位置，防止被滚动或折叠容器裁剪或遮挡。 */
  const resolveDrawerMenuPosition = (anchor: { top: number; bottom: number; right: number }, menuHeight = 200): React.CSSProperties => {
    const winW = typeof window === 'undefined' ? 1280 : window.innerWidth
    const winH = typeof window === 'undefined' ? 840 : window.innerHeight
    const left = Math.max(12, Math.min(anchor.right - 208, winW - 224))
    if (winH - anchor.bottom < menuHeight + 16) {
      return { position: 'fixed', left, bottom: Math.max(12, winH - anchor.top + 6), zIndex: 90 }
    }
    return { position: 'fixed', left, top: anchor.bottom + 6, zIndex: 90 }
  }

  /**
   * 渲染单条会话项（对齐安卓端 DrawerListItem.kt：左侧 8px 激活圆点 + 清洗后标题 + 运行环 + 置顶图标）。
   */
  const renderSessionRow = (item: StoredRecord) => {
    const isMenuOpen = sessionMenu?.item.id === item.id
    const isSessionRunning = runningIds.has(item.id) || remoteRuns[item.id]?.running === true
    const cleanTitle = cleanConversationTitle(str(item.payload.title, '未命名对话'))
    return (
      <div
        key={item.id}
        className={`et-session-row ${item.id === activeId ? 'active' : ''}`}
        onContextMenu={e => {
          e.preventDefault()
          setSessionMenu({ item, anchor: { top: e.clientY, bottom: e.clientY, left: e.clientX, right: e.clientX + 208 } })
          setGroupMenu(undefined)
        }}
      >
        <button
          type="button"
          className="et-session"
          onClick={() => openSession(item.id)}
        >
          <span className="et-session-dot" aria-hidden="true" />
          <span className="et-session-title">{cleanTitle}</span>
          {isSessionRunning && <AndroidLoadingRing size={14} strokeWidth={2} />}
          {pinned.has(item.id) && <Pin size={14} className="et-pin-icon" aria-label="已置顶" />}
        </button>
        <button
          type="button"
          className={`et-session-more ${isMenuOpen ? 'is-open' : ''}`}
          data-menu-trigger="true"
          aria-label="会话操作"
          onClick={e => {
            e.stopPropagation()
            if (isMenuOpen) {
              setSessionMenu(undefined)
              return
            }
            const rect = e.currentTarget.getBoundingClientRect()
            setSessionMenu({ item, anchor: { top: rect.top, bottom: rect.bottom, left: rect.left, right: rect.right } })
            setGroupMenu(undefined)
          }}
        >
          <MoreHorizontal size={16} />
        </button>
      </div>
    )
  }

  const testMcpServer = useCallback(async (record: StoredRecord) => {
    const current = runtime.current
    if (!current?.ready || !current.alive) throw new Error('工作区尚未准备好')
    if (session.user.id === 'local-preview-user') {
      return { ok: false, tools: [], error: '本地免登录预览模式无法连接远端 MCP 代理' }
    }
    const rawKey = str(record.payload.key)
    const contractKey = isCanonicalUuid(rawKey) ? rawKey.toLowerCase() : await canonicalSettingKey('mcp_servers', rawKey)
    const contractRecord = liveRecords.current.find(
      r => r.entity === 'user_settings' && !r.deleted && r.payload.kind === 'mcp_servers' && str(r.payload.key) === contractKey
    )
    if (!contractRecord) {
      return { ok: false, tools: [], error: '配置尚未写入同步存储，请稍后再试' }
    }
    const auth = { session: () => sessionRef.current, refresh: refreshSession }
    const secretsEpoch = snapshot.secretsEpoch ?? 0
    let unlock: Promise<void> | undefined
    const abort = new AbortController()
    const { tools } = await freezeCloudMcp(
      auth,
      session.user.id,
      [contractRecord],
      abort.signal,
      async (value, key) => {
        await (unlock ??= current.crypto.unlock(current.client, sessionRef.current, secretsEpoch, refreshSession))
        return current.crypto.decodeSettings(value, 'mcp_servers', key)
      },
      12_000,
    )
    const localId = str(valueOf(contractRecord).localId, contractKey)
    const status = getMcpDiscoveryStatus(session.user.id, localId) ?? getMcpDiscoveryStatus(session.user.id, rawKey)
    const discoveredList =
      status?.tools ??
      tools
        .filter(t => t.binding.kind === 'mcp')
        .map(t => ({ name: String(t.binding.remoteName ?? t.name), description: t.description }))
    if (discoveredList.length > 0) {
      const val = valueOf(record)
      writeSettingExtras(session.user.id, 'mcp_servers', contractKey, {
        preset: str(val.preset, 'CUSTOM'),
        description: str(val.description, str(val.url)),
        tools: discoveredList,
      })
      await changed()
      return { ok: true, tools: discoveredList }
    }
    return { ok: false, tools: [], error: status?.error || '未发现可用工具，请检查端点地址、协议或授权状态' }
  }, [runtime, session.user.id, snapshot.secretsEpoch, sessionRef, refreshSession, changed])

  const messageActionsRef = useRef({
    run,
    previewAttachment,
    download,
    shareFile,
    regenerateFromMessage,
    readAloud,
    exportMessageMarkdown,
    beginEdit,
  })
  messageActionsRef.current = {
    run,
    previewAttachment,
    download,
    shareFile,
    regenerateFromMessage,
    readAloud,
    exportMessageMarkdown,
    beginEdit,
  }

  const renderedMessages = useMemo(
    () =>
      messages.map(message => {
              const isUser = message.payload.sender === 'User'
              const attachments = attachmentsByMessageId.get(message.id) ?? NO_ATTACHMENTS
              const archived = archiveViews[message.id]
              const searchResults = readSearchResults(archived?.rawMessage?.webSearchResults ?? message.payload.webSearchResults)
              const execution = !isUser
                ? buildAiMessageExecution(message.id, message.payload, archived?.rawMessage)
                : undefined
              const body = isUser ? bodySegments(message.payload) : undefined
              const messageText = isUser
                ? archived?.text || (body ? body.map(part => part.type === 'text' ? part.text : '').join('') : str(message.payload.text))
                : execution?.contentText || archived?.text || str(message.payload.text)
              const reasoningText = execution?.reasoningText || archived?.reasoning || str(message.payload.reasoning)
              const steps = execution?.steps ?? []
              const messageIsError = message.payload.isError === true || archived?.rawMessage?.isError === true
              const messageExecutionStatus = str(message.payload.executionStatus) || str(archived?.rawMessage?.executionStatus)

              const fileParts = messageFileParts(messageText, attachments)
              const referencedIds = new Set(fileParts.flatMap(part => (part.attachment ? [part.attachment.id] : [])))
              const remainingAttachments = attachments.filter(attachment => !referencedIds.has(attachment.id))
              const renderFile = (attachment: StoredRecord, label?: string) => (
                <MessageFileLink
                  attachment={attachment}
                  label={label}
                  savedPath={downloads.savedPaths[attachmentDownloadKey(attachment)]}
                  onOpen={() => messageActionsRef.current.run(() => messageActionsRef.current.previewAttachment(attachment))}
                  onSave={() => messageActionsRef.current.download(attachment)}
                  onShare={fileSharing ? () => messageActionsRef.current.shareFile(attachment) : undefined}
                />
              )
              const renderAttachmentList = (isUserSide = false) => {
                if (remainingAttachments.length === 0) return null
                const imageItems = remainingAttachments.filter(att => str(att.payload.kind) === 'image' && imageClient)
                const fileItems = remainingAttachments.filter(att => !(str(att.payload.kind) === 'image' && imageClient))
                return (
                  <div className={`et-attachments${isUserSide ? ' is-user-side' : ''}`}>
                    {imageItems.length > 0 && (
                      <div className={isUserSide ? 'et-user-image-strip' : 'et-ai-image-stack'}>
                        {imageItems.map(attachment => (
                          <div key={attachment.id} className={isUserSide ? 'et-user-image-thumb' : 'et-image-preview'}>
                            <SyncedImage
                              attachment={attachment}
                              records={records}
                              client={imageClient!}
                              session={sessionRef.current}
                              refreshSession={refreshSession}
                              onOpenLightbox={info => setImageLightbox(info)}
                            />
                          </div>
                        ))}
                      </div>
                    )}
                    {fileItems.length > 0 && (
                      <div className="et-attachment-files">
                        {fileItems.map(attachment => (
                          <div key={attachment.id} className="et-attachment-item">
                            {renderFile(attachment)}
                          </div>
                        ))}
                      </div>
                    )}
                  </div>
                )
              }

              const isUserExpanded = expandedUserMessages[message.id] === true
              const hasUserTextContent = Boolean(messageText.trim()) || Boolean(body?.some(part => part.type !== 'text'))
              const messageModelName = str(message.payload.modelName, modelLabel)
              const rawUsage = isObject(message.payload.tokenUsage) ? (message.payload.tokenUsage as Record<string, unknown>) : undefined
              const rawSnapshot = isObject(message.payload.contextUsageSnapshot)
                ? (message.payload.contextUsageSnapshot as Record<string, unknown>)
                : undefined
              const rawModelParams = valueOf(selectedModel).modelParameters
              const selectedModelParams = isObject(rawModelParams) ? (rawModelParams as Record<string, unknown>) : undefined
              const modelMaxCtx = Number(
                rawSnapshot?.contextWindowTokens ??
                  selectedModelParams?.maxContextTokens ??
                  selectedModelParams?.contextLimit ??
                  128000
              )
              const contextWindowTokens = Number.isFinite(modelMaxCtx) && modelMaxCtx > 0 ? modelMaxCtx : 128000
              const hasUsageData = Boolean(rawUsage || rawSnapshot)
              const estOutput = Math.max(1, Math.round((messageText.length + reasoningText.length) * 0.65))
              const inputTokens = Number(rawUsage?.inputTokens ?? rawSnapshot?.measuredInputTokens ?? rawSnapshot?.estimatedInputTokens ?? 0)
              const outputTokens = Number(rawUsage?.outputTokens ?? rawSnapshot?.measuredOutputTokens ?? estOutput)
              const totalTokens = Number(rawUsage?.totalTokens ?? inputTokens + outputTokens)
              const conversationTotalTokens = Number(rawSnapshot?.conversationLifetimeTokens ?? totalTokens)
              const isMeasuredUsage = Boolean(rawUsage || rawSnapshot?.dataSource === 'MEASURED')
              const currentContextTokens = Number(rawSnapshot?.activeContextTokensOverride ?? (inputTokens > 0 ? inputTokens : totalTokens))
              const usageFraction = Math.min(1, Math.max(0, currentContextTokens / contextWindowTokens))
              const usageColor = resolveContextUsageColor(usageFraction)
              const isAiMenuOpen = aiMenuMessageId === message.id
              const isContextPopupOpen = contextPopupMessageId === message.id
              const isIncompleteMessage = message.payload.isIncomplete === true

              return (
                <article
                  key={message.id}
                  data-message-id={message.id}
                  className={`et-message ${isUser ? 'from-user' : 'from-assistant'} ${highlightedMessageId === message.id ? 'is-highlighted' : ''}`}
                >
                  {isUser ? (
                    <div className="et-user-column">
                      {renderAttachmentList(true)}
                      {hasUserTextContent && (
                        <div className="et-user-bubble">
                          <UserBubbleClamp
                            expanded={isUserExpanded}
                            onToggle={() => setExpandedUserMessages(prev => ({ ...prev, [message.id]: !isUserExpanded }))}
                          >
                            {body ? (
                              <span className="et-body-segments">
                                {body.map((part, index) => part.type === 'skill' ? (
                                  <span key={index} className="et-skill-file-chip">
                                    {part.displayName || part.skillId}
                                  </span>
                                ) : part.type === 'quote' ? (
                                  <span key={index} className="et-user-quote" title={part.quotedText}>{part.quotedText}</span>
                                ) : part.text ? (
                                  <MessageFileText key={index} parts={messageFileParts(part.text, attachments)} renderFile={renderFile} />
                                ) : null)}
                              </span>
                            ) : (
                              <MessageFileText parts={fileParts} renderFile={renderFile} />
                            )}
                          </UserBubbleClamp>
                        </div>
                      )}
                    </div>
                  ) : (
                    <div className="et-assistant-body">
                      {(execution?.hasProcess || searchResults.length > 0 || messageIsError) && (
                        <ThinkingExecutionBlock
                          messageId={message.id}
                          reasoning={reasoningText}
                          steps={steps}
                          trace={execution?.processEvents}
                          searchResults={searchResults}
                          isStreaming={false}
                          hasMainText={Boolean(messageText.trim())}
                          activeStatus={messageExecutionStatus || undefined}
                          durationMs={execution?.durationMs}
                          isError={messageIsError}
                          expandedOverride={expandedExecByMessage[message.id]}
                          onExpandedChange={next =>
                            setExpandedExecByMessage(prev => ({ ...prev, [message.id]: next }))
                          }
                          onOpenFullscreen={setFullscreenCode}
                          onOpenTimeline={() =>
                            setTimelineModal({
                              key: `${message.id}:${steps.length}:${execution?.processEvents.length ?? 0}`,
                              reasoning: reasoningText,
                              steps,
                              trace: execution?.processEvents,
                              searchResults,
                              durationMs: execution?.durationMs,
                              isStreaming: false,
                              isError: messageIsError,
                              activeStatus: messageExecutionStatus || undefined,
                            })
                          }
                        />
                      )}

                      {isIncompleteMessage && (
                        <div className="et-incomplete-badge">回复未完成</div>
                      )}

                      {/* 网页来源胶囊按钮（对齐安卓端 ChatAiMessageComponents.kt：置于思考过程下方、AI 正文上方） */}
                      {searchResults.length > 0 && (
                        <button
                          type="button"
                          className="et-sources-pill"
                          onClick={() => setSourcesDialog(searchResults)}
                        >
                          <span className="et-sources-icon-stack">
                            {searchResults.slice(0, 3).map(item => (
                              <span key={item.url} className="et-sources-favicon">
                                <img src={siteFaviconUrl(item.url)} alt="" loading="lazy" />
                              </span>
                            ))}
                          </span>
                          <span>{searchResults.length} 个网页来源</span>
                        </button>
                      )}

                      {Boolean(messageText) && (
                        <div className="et-message-text">
                          {renderFormattedMessageText(messageText, attachments, renderFile)}
                        </div>
                      )}

                      {renderAttachmentList(false)}
                    </div>
                  )}

                  {/* 消息底部操作栏（对齐安卓端 AiMessageFooterItem / AiMessagePopupMenu 与 User MessageContextMenu） */}
                  <div className="et-message-tools" onClick={e => e.stopPropagation()}>
                    <button
                      type="button"
                      className={`et-msg-circle-btn ${isUser ? 'is-user-btn' : ''}`}
                      aria-label="复制消息"
                      title="复制全文"
                      onClick={() =>
                        void messageActionsRef.current.run(async () => {
                          await navigator.clipboard.writeText(messageText)
                          setCopied(message.id)
                          window.setTimeout(() => setCopied(''), 1500)
                        })
                      }
                    >
                      {copied === message.id ? <Check size={17} /> : <Copy size={17} />}
                    </button>

                    {isUser ? (
                      <>
                        <button
                          type="button"
                          className="et-msg-circle-btn is-user-btn"
                          aria-label="编辑并重发"
                          title="回退到这条消息并重新编辑"
                          disabled={busy}
                          onClick={() => void messageActionsRef.current.beginEdit(message, messageText)}
                        >
                          <Edit3 size={16} />
                        </button>
                        <button
                          type="button"
                          className="et-msg-circle-btn is-user-btn"
                          aria-label="重新回答"
                          title="重新回答这个问题"
                          disabled={busy}
                          onClick={() => void messageActionsRef.current.regenerateFromMessage(message)}
                        >
                          <RefreshCw size={16} />
                        </button>
                      </>
                    ) : (
                      <>
                        <button
                          type="button"
                          className="et-msg-circle-btn"
                          aria-label="分享回复"
                          title="分享或复制内容"
                          onClick={() => {
                            if (typeof navigator !== 'undefined' && navigator.share) {
                              void navigator.share({ text: messageText }).catch(() => null)
                            } else {
                              void navigator.clipboard.writeText(messageText)
                              setCopied(message.id)
                              window.setTimeout(() => setCopied(''), 1500)
                            }
                          }}
                        >
                          <Share2 size={17} />
                        </button>

                        <button
                          type="button"
                          className="et-msg-circle-btn"
                          aria-label={speakingMessage === message.id ? '停止朗读' : '朗读回复'}
                          title={speakingMessage === message.id ? '停止朗读' : '朗读回复'}
                          onClick={() => void messageActionsRef.current.readAloud(message.id, messageText)}
                        >
                          {speakingMessage === message.id ? <VolumeX size={17} /> : <Volume2 size={17} />}
                        </button>

                        {/* 上下文用量圆环按钮（完全对齐安卓端 AiContextUsageButton & AiContextUsagePopupContent） */}
                        <div className="et-menu-anchor">
                          <button
                            type="button"
                            className="et-context-ring-btn"
                            data-menu-trigger="true"
                            aria-label="查看上下文用量"
                            title={`上下文用量 · ${totalTokens.toLocaleString()} tokens (${Math.round(usageFraction * 100)}%)`}
                            onClick={() => {
                              setContextPopupMessageId(isContextPopupOpen ? undefined : message.id)
                              setAiMenuMessageId(undefined)
                            }}
                          >
                            <ContextUsageRing fraction={usageFraction} hasData={hasUsageData || totalTokens > 0} />
                          </button>

                          {isContextPopupOpen && (
                            <div className="et-floating-card align-bottom-left et-context-stats-card" role="dialog" aria-label="上下文统计">
                              <div className="et-context-card-head">
                                <strong>上下文用量</strong>
                                <span className={`et-context-source-badge ${isMeasuredUsage ? 'is-measured' : ''}`}>
                                  {isMeasuredUsage ? '实测' : '估算'}
                                </span>
                              </div>

                              <div className="et-context-section-label">本次请求</div>
                              <div className="et-context-dir-grid">
                                <div className="et-context-dir-item">
                                  <span className="et-context-dir-icon is-input"><ArrowUp size={14} /></span>
                                  <div className="et-context-dir-text">
                                    <small>输入</small>
                                    <strong style={{ color: '#10A37F' }}>{inputTokens.toLocaleString()}</strong>
                                  </div>
                                </div>
                                <div className="et-context-dir-item">
                                  <span className="et-context-dir-icon is-output"><ArrowDown size={14} /></span>
                                  <div className="et-context-dir-text">
                                    <small>输出</small>
                                    <strong style={{ color: '#6D5BD0' }}>{outputTokens.toLocaleString()}</strong>
                                  </div>
                                </div>
                              </div>

                              <div className="et-context-divider" />

                              <div className="et-context-stat-row">
                                <span>会话累计</span>
                                <strong className="et-context-compact-total">{formatCompactUsageTokens(conversationTotalTokens)}</strong>
                              </div>

                              <div className="et-context-window-grid">
                                <div className="et-context-metric">
                                  <small>当前上下文</small>
                                  <strong style={{ color: usageColor }}>{currentContextTokens.toLocaleString()}</strong>
                                </div>
                                <div className="et-context-metric">
                                  <small>上下文窗口</small>
                                  <strong>{contextWindowTokens.toLocaleString()}</strong>
                                </div>
                              </div>

                              <div className="et-context-progress-track" aria-hidden="true">
                                <span
                                  className="et-context-progress-fill"
                                  style={{ width: `${Math.round(usageFraction * 100)}%`, background: usageColor }}
                                />
                              </div>

                              <div className="et-context-meta-foot">
                                <span>{messageModelName || '默认模型'}</span>
                                {formatExecutionDuration(execution?.durationMs) && (
                                  <span>{`耗时 ${formatExecutionDuration(execution?.durationMs)}`}</span>
                                )}
                              </div>
                            </div>
                          )}
                        </div>

                        {/* 更多操作悬浮卡片（对齐安卓端 AiMessagePopupMenu：重新生成、切换模型重答、导出文本、举报不当内容） */}
                        <div className="et-menu-anchor">
                          <button
                            type="button"
                            className="et-msg-circle-btn"
                            data-menu-trigger="true"
                            aria-label="更多消息操作"
                            title="更多操作"
                            onClick={() => {
                              setAiMenuMessageId(isAiMenuOpen ? undefined : message.id)
                              setAiMenuPickerMode(false)
                              setContextPopupMessageId(undefined)
                            }}
                          >
                            <MoreHorizontal size={18} />
                          </button>

                          {isAiMenuOpen && (
                            <div
                              className={`et-floating-card align-bottom-left${aiMenuPickerMode ? ' et-model-dropdown' : ''}`}
                              role="menu"
                            >
                              {!aiMenuPickerMode ? (
                                <>
                                  <button
                                    type="button"
                                    className="et-floating-item"
                                    disabled={busy}
                                    onClick={() => {
                                      setAiMenuMessageId(undefined)
                                      void messageActionsRef.current.regenerateFromMessage(message)
                                    }}
                                  >
                                    <RefreshCw size={16} />
                                    <span className="et-floating-item-label">重新回答</span>
                                  </button>
                                  <button
                                    type="button"
                                    className="et-floating-item"
                                    disabled={busy}
                                    onClick={() => setAiMenuPickerMode(true)}
                                  >
                                    <Sparkles size={16} />
                                    <span className="et-floating-item-label">{messageModelName || '切换模型'}</span>
                                    <ChevronRight size={15} />
                                  </button>
                                  <button
                                    type="button"
                                    className="et-floating-item"
                                    onClick={() => {
                                      setAiMenuMessageId(undefined)
                                      messageActionsRef.current.exportMessageMarkdown(message)
                                    }}
                                  >
                                    <FileDown size={16} />
                                    <span className="et-floating-item-label">导出文本 (.md)</span>
                                  </button>
                                  <div className="et-floating-divider" />
                                  <button
                                    type="button"
                                    className="et-floating-item et-danger"
                                    disabled={reported.includes(message.id)}
                                    onClick={() => {
                                      setAiMenuMessageId(undefined)
                                      setReport({ message, category: 'OTHER', details: '', sending: false })
                                    }}
                                  >
                                    <Flag size={16} />
                                    <span className="et-floating-item-label">
                                      {reported.includes(message.id) ? '已举报该内容' : '举报不当内容'}
                                    </span>
                                  </button>
                                </>
                              ) : (
                                <>
                                  <button
                                    type="button"
                                    className="et-floating-item"
                                    onClick={() => setAiMenuPickerMode(false)}
                                  >
                                    <span className="et-floating-item-label" style={{ color: 'var(--muted)', fontSize: 12 }}>
                                      ← 选择模型重答
                                    </span>
                                  </button>
                                  <div className="et-floating-divider" />
                                  <div className="et-floating-list">
                                    {models.map(m => {
                                      const key = str(m.payload.key)
                                      const label = str(valueOf(m).name, str(valueOf(m).model))
                                      return (
                                        <button
                                          key={m.id}
                                          type="button"
                                          className="et-floating-item"
                                          onClick={() => {
                                            setAiMenuMessageId(undefined)
                                            setAiMenuPickerMode(false)
                                            setConfirmRegenerate({ message, modelKey: key, modelLabel: label })
                                          }}
                                        >
                                          <ModelIcon model={str(valueOf(m).model)} />
                                          <span className="et-floating-item-label">{label}</span>
                                        </button>
                                      )
                                    })}
                                  </div>
                                </>
                              )}
                            </div>
                          )}
                        </div>
                      </>
                    )}
                  </div>
                </article>
              )
            }),
    [
      messages,
      attachmentsByMessageId,
      archiveViews,
      downloads.savedPaths,
      fileSharing,
      imageClient,
      records,
      sessionRef,
      refreshSession,
      expandedUserMessages,
      modelLabel,
      selectedModel,
      aiMenuMessageId,
      aiMenuPickerMode,
      contextPopupMessageId,
      highlightedMessageId,
      expandedExecByMessage,
      renderFormattedMessageText,
      copied,
      busy,
      speakingMessage,
      reported,
      models,
    ],
  )

  // 最后一条是用户消息却没有回答（失败、离线或关闭过页面）时，直接给出重答入口。
  const canRetryLast = ready && !busy && !editing && !liveView && !activeCloudRun?.running && messages[messages.length - 1]?.payload.sender === 'User'
  // 重答中间某一轮时，流式回答显示在原问题下面，而不是整段对话末尾。
  const liveIndex = activeRewind?.kind === 'regenerate' ? messages.findIndex(m => m.id === activeRewind.anchorId) + 1 : messages.length

  return (
    <main
      className="et-app et-workspace"
      onClick={() => {
        if (modelDropdownOpen || topMoreOpen || fnPanelOpen || computerPickerOpen || sessionMenu || groupMenu || aiMenuMessageId || contextPopupMessageId) closeAllMenus()
      }}
    >
      {previewFile && <MessageFilePreview file={previewFile} onClose={() => setPreviewFile(undefined)} />}
      {mobile && (
        <button
          className="et-nav-scrim"
          aria-label="关闭导航"
          onClick={() => {
            closeAllMenus()
            setMobile(false)
          }}
        />
      )}

      {/* 左侧可拖拽展开抽屉（融合 QoneAgent ResizableSidebar 丝滑收起/拖拽调宽与安卓端 AppDrawerContent.kt） */}
      <aside
        className={`et-sidebar ${mobile ? 'is-open' : ''} ${drawerCollapsed ? 'is-collapsed' : ''} ${sidebarResizing ? 'is-resizing' : ''}`}
        style={{ '--et-sidebar-w': `${sidebarWidth}px` } as React.CSSProperties}
        aria-label="会话导航"
        aria-hidden={drawerCollapsed && !mobile}
      >
        <div className="et-sidebar-clip">
          <div className="et-sidebar-frame">
            <div className="et-drawer-header">
              <div className="et-drawer-header-left">
                <button
                  type="button"
                  className="et-drawer-collapse-btn et-desktop-only"
                  aria-label="收起侧边栏"
                  title="收起侧边栏"
                  onClick={() => toggleDesktopDrawer(true)}
                >
                  <PanelLeftClose size={18} />
                </button>
                <Link href="/" prefetch={false} className="et-brand">
                  <img src="/favicon.svg" width="28" height="28" alt="" />
                  <span>EveryTalk</span>
                </Link>
              </div>
              <div className="et-drawer-header-actions">
                <button
                  type="button"
                  className={`et-drawer-search-btn ${searchOpen ? 'is-active' : ''}`}
                  aria-label={searchOpen ? '退出搜索' : '搜索会话'}
                  title={searchOpen ? '退出搜索' : '搜索会话'}
                  onClick={() => {
                    if (typeof window !== 'undefined' && window.innerWidth <= 760) {
                      setMobile(false)
                      setSearchOpen(true)
                      return
                    }
                    setSearchOpen(prev => {
                      const next = !prev
                      if (!next) setQuery('')
                      return next
                    })
                  }}
                >
                  {searchOpen ? <X size={17} /> : <Search size={17} />}
                </button>
                <button type="button" className="et-mobile-only et-drawer-close-btn" aria-label="关闭导航" onClick={() => setMobile(false)}>
                  <X size={18} />
                </button>
              </div>
            </div>

            <div className="et-drawer-primary-actions">
              <button
                type="button"
                className="et-drawer-action-btn"
                disabled={!ready}
                onClick={() => startDraftSession()}
              >
                <Plus size={18} />
                <span>开启新对话</span>
              </button>
              <button type="button" className="et-drawer-action-btn is-secondary" disabled={!ready || runningIds.size > 0 || sessions.length === 0} onClick={() => setClearAllOpen(true)}>
                <Trash2 size={18} />
                <span>清空记录</span>
              </button>
            </div>

            <nav
              className="et-sessions"
              onScroll={() => {
                if (sessionMenu || groupMenu) {
                  setSessionMenu(undefined)
                  setGroupMenu(undefined)
                }
              }}
            >
              {/* 最近会话（对齐安卓 AppDrawerContent：包含分组内、已置顶和未分组的最近 5 个，可折叠） */}
              <button type="button" className="et-drawer-section-head is-clickable" aria-expanded={recentExpanded} onClick={() => toggleExpanded(RECENT_SECTION)}>
                <span className="et-drawer-section-title">最近</span>
                <ChevronRight size={16} className={`et-group-chevron et-section-chevron ${recentExpanded ? 'is-expanded' : ''}`} />
              </button>
              <div className={`et-collapsible-block ${recentExpanded ? 'is-open' : ''}`} inert={!recentExpanded}>
                <div className="et-collapsible-inner">
                  {sessions.length > 0 ? sessions.slice(0, DRAWER_RECENT_LIMIT).map(renderSessionRow) : <p className="et-empty-list">暂无聊天记录</p>}
                </div>
              </div>

              {/* 分组标题行（对齐安卓 AppDrawerContent：整行点击展开收起，展开时才淡入显示右侧 + 钮） */}
              <div className="et-drawer-section-head">
                <button type="button" className="et-drawer-section-toggle" aria-expanded={groupSectionExpanded} onClick={() => toggleExpanded(GROUPS_SECTION)}>
                  <span className="et-drawer-section-title">分组</span>
                </button>
                <button
                  type="button"
                  className={`et-drawer-section-add ${groupSectionExpanded ? 'is-visible' : ''}`}
                  aria-label="创建新分组"
                  title="创建新分组"
                  disabled={!groupSectionExpanded}
                  onClick={e => {
                    e.stopPropagation()
                    setNewGroupName('')
                    setCreateGroupOpen(true)
                  }}
                >
                  <Plus size={16} />
                </button>
              </div>

              <div className={`et-collapsible-block ${groupSectionExpanded ? 'is-open' : ''}`} inert={!groupSectionExpanded}>
                <div className="et-collapsible-inner">
                  {groups.length === 0 && <p className="et-empty-list">暂无分组</p>}
                  {groups.map(groupName => {
                    const expanded = expandedGroups[groupName] === true
                    const groupItems = sortedSessions.filter(s => memberships.some(m => str(valueOf(m).conversationId) === s.id && str(valueOf(m).groupName) === groupName))
                    const isGroupMenuOpen = groupMenu?.groupName === groupName
                    return (
                      <div key={groupName} className="et-group-block">
                        <div className="et-group-header-row">
                          <button
                            type="button"
                            className="et-group-header"
                            aria-expanded={expanded}
                            onClick={() => toggleExpanded(groupName)}
                          >
                            <ChevronRight size={16} className={`et-group-chevron ${expanded ? 'is-expanded' : ''}`} />
                            <span className="et-group-title">{groupName}</span>
                          </button>
                          <button
                            type="button"
                            className={`et-group-more ${isGroupMenuOpen ? 'is-open' : ''}`}
                            data-menu-trigger="true"
                            aria-label={`分组 ${groupName} 操作`}
                            onClick={e => {
                              e.stopPropagation()
                              if (isGroupMenuOpen) {
                                setGroupMenu(undefined)
                                return
                              }
                              const rect = e.currentTarget.getBoundingClientRect()
                              setGroupMenu({ groupName, anchor: { top: rect.top, bottom: rect.bottom, left: rect.left, right: rect.right } })
                              setSessionMenu(undefined)
                            }}
                          >
                            <MoreVertical size={15} />
                          </button>
                        </div>
                        <div className={`et-group-collapsible ${expanded ? 'is-open' : ''}`} inert={!expanded}>
                          <div className="et-group-collapsible-inner">
                            <div className="et-group-children">
                              {groupItems.length > 0 ? groupItems.map(renderSessionRow) : <p className="et-empty-list">暂无会话</p>}
                            </div>
                          </div>
                        </div>
                      </div>
                    )
                  })}
                </div>
              </div>

              {/* 会话区块（与「分组」保持一致的标题字号与排版） */}
              <div className="et-drawer-section-head">
                <span className="et-drawer-section-title">会话</span>
              </div>

              {pinnedSessions.length > 0 && (
                <div className="et-group-block">
                  <div className="et-group-header-row">
                    <button type="button" className="et-group-header" aria-expanded={pinnedExpanded} onClick={() => toggleExpanded(PINNED_SECTION)}>
                      <ChevronRight size={16} className={`et-group-chevron ${pinnedExpanded ? 'is-expanded' : ''}`} />
                      <span className="et-group-title">已置顶</span>
                    </button>
                  </div>
                  <div className={`et-group-collapsible ${pinnedExpanded ? 'is-open' : ''}`} inert={!pinnedExpanded}>
                    <div className="et-group-collapsible-inner">
                      <div className="et-group-children">{pinnedSessions.map(renderSessionRow)}</div>
                    </div>
                  </div>
                </div>
              )}

              {ungroupedSessions.slice(0, ungroupedLimit).map(renderSessionRow)}
              {hiddenUngroupedCount > 0 && (
                <button type="button" className="et-drawer-load-more" onClick={() => setUngroupedPageLimit(ungroupedLimit + DRAWER_PAGE_SIZE)}>
                  加载更多会话（{hiddenUngroupedCount} 个）
                </button>
              )}
              {!sortedSessions.length && <p className="et-empty-list">{ready ? '创建对话，或等待安卓端同步' : '正在读取对话…'}</p>}
            </nav>

            <div className="et-sidebar-bottom">
              <button
                type="button"
                className="et-account-trigger"
                title="账号与应用信息"
                onClick={() => setAppInfoOpen(true)}
              >
                <AccountAvatar avatarUrl={avatarUrl} displayName={name} />
                <div>
                  <strong>{name}</strong>
                  <small>{session.user.email}</small>
                </div>
              </button>
            </div>
          </div>
        </div>

        {/* 右侧可拖拽宽度分隔条（双击重置默认宽度，向左拖拽到底自动收起） */}
        {!drawerCollapsed && (
          <div
            className="et-sidebar-resizer et-desktop-only"
            role="separator"
            aria-orientation="vertical"
            aria-label="调整侧边栏宽度"
            title="拖拽调整宽度，双击重置"
            onPointerDown={handleSidebarResizeStart}
            onDoubleClick={resetSidebarWidth}
          />
        )}
      </aside>

      {/* 桌面端收起态 52px 快捷边栏（对齐 QoneAgent CollapsedSidebar） */}
      <aside
        className={`et-collapsed-sidebar et-desktop-only ${drawerCollapsed ? 'is-visible' : ''}`}
        aria-label="快捷导航栏"
        aria-hidden={!drawerCollapsed}
        onClick={e => e.stopPropagation()}
      >
        <div className="et-collapsed-sidebar-clip">
          <div className="et-collapsed-sidebar-inner">
            <div className="et-collapsed-header">
              <button
                type="button"
                className="et-collapsed-icon-btn"
                aria-label="展开侧边栏"
                title="展开侧边栏"
                onClick={() => toggleDesktopDrawer(false)}
              >
                <PanelLeft size={18} />
              </button>
            </div>
            <nav className="et-collapsed-nav" aria-label="快捷操作">
              <button
                type="button"
                className="et-collapsed-icon-btn"
                aria-label="开启新对话"
                title="开启新对话"
                disabled={!ready}
                onClick={() => startDraftSession()}
              >
                <Plus size={18} />
              </button>
              <button
                type="button"
                className={`et-collapsed-icon-btn ${searchOpen ? 'is-active' : ''}`}
                aria-label="搜索会话"
                title="搜索会话"
                onClick={() => {
                  setSearchOpen(prev => {
                    const next = !prev
                    if (!next) setQuery('')
                    return next
                  })
                }}
              >
                <Search size={17} />
              </button>
              <button
                type="button"
                className="et-collapsed-icon-btn"
                aria-label="创建新分组"
                title="创建新分组"
                onClick={() => {
                  setNewGroupName('')
                  setCreateGroupOpen(true)
                }}
              >
                <Folder size={17} />
              </button>
            </nav>
            <div className="et-collapsed-footer">
              <button
                type="button"
                className="et-collapsed-avatar-btn"
                aria-label="账号与应用信息"
                title={`${name} · 账号与应用信息`}
                onClick={() => setAppInfoOpen(true)}
              >
                <AccountAvatar avatarUrl={avatarUrl} displayName={name} />
              </button>
            </div>
          </div>
        </div>
      </aside>

      {/* 右侧主对话区 */}
      <section className="et-chat">
        {/* 安卓端 3D 球体粒子点云背景特效：仅在非搜索的空对话页显示 */}
        {!searchOpen && !messages.length && !streaming && <ParticlesBackground />}

        {/* 顶部悬浮栏（对齐安卓端 AppTopBar.kt 与 QoneAgent ThreadHeader） */}
        <header className={`et-topbar${hasTopFade ? ' has-top-fade' : ''}`} onClick={e => e.stopPropagation()}>
          <div className="et-topbar-left">
            <button
              type="button"
              className="et-circle-btn et-mobile-only"
              aria-label="打开侧边栏"
              title="打开侧边栏"
              onClick={() => setMobile(prev => !prev)}
            >
              <Menu size={20} />
            </button>

            <div className="et-menu-anchor">
              <button
                type="button"
                className="et-model-capsule"
                data-menu-trigger="true"
                aria-label="切换模型"
                disabled={busy}
                onClick={() => {
                  setModelDropdownOpen(prev => !prev)
                  setTopMoreOpen(false)
                  setFnPanelOpen(false)
                }}
              >
                <span
                  className={`et-model-capsule-text ${topBarModel.isGemini ? 'et-gemini-gradient' : ''}`}
                  style={topBarModel.color ? { color: topBarModel.color } : undefined}
                >
                  {topBarModel.label}
                </span>
              </button>

              {modelDropdownOpen && (
                <div className="et-floating-card align-left et-model-dropdown" role="listbox" aria-label="模型选择">
                  <div className="et-floating-list">
                    {models.map(m => {
                      const key = str(m.payload.key)
                      const isSelected = key === str(selectedModel?.payload.key)
                      const label = str(valueOf(m).name, str(valueOf(m).model))
                      return (
                        <button
                          key={m.id}
                          type="button"
                          className={`et-floating-item ${isSelected ? 'is-selected' : ''}`}
                          onClick={() =>
                            void run(async () => {
                              await chooseModel(key)
                              setModelDropdownOpen(false)
                            })
                          }
                        >
                          <ModelIcon model={str(valueOf(m).model)} />
                          <span className="et-floating-item-label">
                            {valueOf(m).imageConfig === true ? '图片 · ' : ''}
                            {label}
                          </span>
                          {isSelected && <Check size={16} />}
                        </button>
                      )
                    })}
                  </div>
                  <div className="et-floating-divider" />
                  <button
                    type="button"
                    className="et-floating-item"
                    onClick={() => {
                      setModelDropdownOpen(false)
                      setSettings('models')
                    }}
                  >
                    <Plus size={16} />
                    <span className="et-floating-item-label">添加或管理模型</span>
                  </button>
                </div>
              )}
            </div>
          </div>

          <div className="et-topbar-right">

            {messages.length > 0 && active ? (
              <div className="et-menu-anchor">
                <div className="et-dual-capsule">
                  <button
                    type="button"
                    aria-label="开启新对话"
                    title="开启新对话"
                    disabled={!ready}
                    onClick={() => startDraftSession()}
                  >
                    <Plus size={20} />
                  </button>
                  <button
                    type="button"
                    data-menu-trigger="true"
                    aria-label="更多操作"
                    title="更多操作"
                    onClick={() => {
                      setTopMoreOpen(prev => !prev)
                      setModelDropdownOpen(false)
                      setFnPanelOpen(false)
                    }}
                  >
                    <MoreVertical size={19} />
                  </button>
                </div>

                {topMoreOpen && (
                  <div className="et-floating-card align-right" role="menu">
                    <button
                      type="button"
                      className="et-floating-item"
                      onClick={() =>
                        void run(async () => {
                          await saveSetting('pinned_items', active.id, {}, setting('pinned_items', active.id), pinned.has(active.id))
                          setTopMoreOpen(false)
                        })
                      }
                    >
                      <Pin size={16} />
                      <span className="et-floating-item-label">{pinned.has(active.id) ? '取消置顶' : '置顶'}</span>
                    </button>
                    <button
                      type="button"
                      className="et-floating-item"
                      onClick={() => {
                        setRenameDialog({ session: active, title: str(active.payload.title) })
                        setTopMoreOpen(false)
                      }}
                    >
                      <Edit3 size={16} />
                      <span className="et-floating-item-label">重命名</span>
                    </button>
                    <button
                      type="button"
                      className="et-floating-item"
                      onClick={() => {
                        setMoveGroupDialog(active)
                        setTopMoreOpen(false)
                      }}
                    >
                      <Folder size={16} />
                      <span className="et-floating-item-label">移动到分组</span>
                    </button>
                    <button
                      type="button"
                      className="et-floating-item"
                      onClick={() => {
                        setSystemPromptDraft(currentSystemPrompt)
                        setSystemPromptOpen(true)
                        setTopMoreOpen(false)
                      }}
                    >
                      <Sparkles size={16} />
                      <span className="et-floating-item-label">对话风格</span>
                    </button>
                    <button
                      type="button"
                      className="et-floating-item"
                      onClick={() => {
                        exportSessionMarkdown(active)
                        setTopMoreOpen(false)
                      }}
                    >
                      <FileDown size={16} />
                      <span className="et-floating-item-label">导出对话 (.md)</span>
                    </button>
                    <button
                      type="button"
                      className="et-floating-item"
                      onClick={() => {
                        setSettingsFromAppInfo(false)
                        setSettings('models')
                        setTopMoreOpen(false)
                      }}
                    >
                      <Settings size={16} />
                      <span className="et-floating-item-label">设置</span>
                    </button>
                    <div className="et-floating-divider" />
                    <button
                      type="button"
                      className="et-floating-item et-danger"
                      disabled={busy}
                      onClick={() => {
                        setDeleteDialog(active)
                        setTopMoreOpen(false)
                      }}
                    >
                      <Trash2 size={16} />
                      <span className="et-floating-item-label">删除</span>
                    </button>
                  </div>
                )}
              </div>
            ) : (
              <button
                type="button"
                className="et-circle-btn"
                aria-label="打开设置"
                title="打开设置"
                onClick={() => {
                  setSettingsFromAppInfo(false)
                  setSettings('models')
                }}
              >
                <Settings size={20} />
              </button>
            )}
          </div>
        </header>

        {sync.error && (
          <div className="et-banner" role="alert">
            <span>{sync.error}</span>
            <button aria-label="关闭提示" onClick={() => setError('')}>
              <X size={15} />
            </button>
          </div>
        )}
        {downloads.error && (
          <div className="et-banner" role="alert">
            <span>{downloads.error}</span>
            <button
              onClick={() => {
                setSettingsFromAppInfo(true)
                setSettings('data')
              }}
            >
              文件保存设置
            </button>
          </div>
        )}
        {snapshot.pausedEpoch !== undefined && (
          <div className="et-banner">
            <span>云端数据已被清空，同步已暂停以防旧数据重新上传。本地数据仍保留，请先导出备份。</span>
            <button onClick={exportLocal}>导出备份</button>
          </div>
        )}
        {snapshot.rejected > 0 && (
          <div className="et-banner">
            <span>
              {snapshot.rejected} 条记录被服务端拒绝，原内容仍在本机。
              {snapshot.rejected > snapshot.retryableRejected ? `其中 ${snapshot.rejected - snapshot.retryableRejected} 条需重新编辑后才能上传。` : ''}
            </span>
            {snapshot.retryableRejected > 0 && (
              <button
                onClick={() =>
                  void run(async () => {
                    await currentRuntime().client.retryRejected()
                    await refresh()
                  })
                }
              >
                重试
              </button>
            )}
          </div>
        )}

        {searchOpen ? (
          <ConversationSearchPane
            sessions={sortedSessions}
            records={records}
            query={query}
            onQueryChange={setQuery}
            onClose={() => {
              setSearchOpen(false)
              setQuery('')
            }}
            onSelectHit={openSession}
          />
        ) : (
          <>
            {/* 消息流与空对话页（对齐 EmptyChatView.kt、EmptyImageGenerationView.kt 与 BubbleContentTypes.kt） */}
            <div
              ref={conversationScrollRef}
              className="et-conversation"
              onScroll={handleConversationScroll}
              onWheel={releaseTopAnchorOnUserInput}
              onTouchMove={releaseTopAnchorOnUserInput}
            >
          <div className="et-messages">
            {!messages.length && !streaming && (
              imageMode ? (
                <div className="et-image-empty">
                  <h2 className="et-image-empty-title">
                    开始创作
                    <span className="et-bouncing-dots" aria-hidden="true">
                      <span>.</span>
                      <span>.</span>
                      <span>.</span>
                    </span>
                  </h2>
                  <p className="et-image-empty-sub">输入画面描述，或选择画幅比例与参考图片</p>
                  <div className="et-pill-grid">
                    <button type="button" className="et-pill-card" onClick={() => setRatioDialogOpen(true)}>
                      <SlidersHorizontal size={18} color="#4CAF50" />
                      <span>画幅比例 · {imageAspectRatio || '自动'}</span>
                    </button>
                    <button type="button" className="et-pill-card" onClick={() => imageInput.current?.click()}>
                      <ImageIcon size={18} color="#2196F3" />
                      <span>上传参考图</span>
                    </button>
                    <button
                      type="button"
                      className="et-pill-card"
                      onClick={() => {
                        const textModel = models.find(m => valueOf(m).imageConfig !== true)
                        if (textModel) void run(() => chooseModel(str(textModel.payload.key)))
                      }}
                    >
                      <Sparkles size={18} color="#AB47BC" />
                      <span>切换文本对话</span>
                    </button>
                    <button
                      type="button"
                      className="et-pill-card"
                      onClick={() => {
                        setSettingsFromAppInfo(false)
                        setSettings('models')
                      }}
                    >
                      <Settings size={18} color="#FF9800" />
                      <span>图像模型配置</span>
                    </button>
                  </div>
                </div>
              ) : (
                <div className="et-welcome">
                  <h2 className="et-welcome-title">
                    EveryTalk，自由对话
                    <span className="et-bouncing-dots" aria-hidden="true">
                      <span>.</span>
                      <span>.</span>
                      <span>.</span>
                    </span>
                  </h2>
                  <div className="et-pill-grid">
                    <button
                      type="button"
                      className="et-pill-card"
                      onClick={() => {
                        const imgModel = models.find(m => valueOf(m).imageConfig === true)
                        if (imgModel) {
                          void run(() => chooseModel(str(imgModel.payload.key)))
                        }
                        input.current?.focus()
                      }}
                    >
                      <ImageIcon size={18} color="#4CAF50" />
                      <span>图像创作</span>
                    </button>
                    <button
                      type="button"
                      className="et-pill-card"
                      onClick={() => {
                        setVoiceChatEnabled(true)
                        void toggleVoiceInput(true)
                      }}
                    >
                      <Mic size={18} color="#2196F3" />
                      <span>语音对话</span>
                    </button>
                    <button
                      type="button"
                      className="et-pill-card"
                      onClick={() => {
                        setSettingsFromAppInfo(false)
                        setSettings('models')
                      }}
                    >
                      <SlidersHorizontal size={18} color="#FF9800" />
                      <span>编辑配置</span>
                    </button>
                    <button
                      type="button"
                      className="et-pill-card"
                      onClick={() => {
                        setSystemPromptDraft(currentSystemPrompt)
                        setSystemPromptOpen(true)
                      }}
                    >
                      <Sparkles size={18} color="#AB47BC" />
                      <span>对话风格</span>
                    </button>
                  </div>
                </div>
              )
            )}

            {activeId && (omittedCounts[activeId] ?? 0) > 0 && (
              <p className="et-context-note">对话已超出模型的上下文窗口，最早的 {omittedCounts[activeId]} 条消息没有发给模型</p>
            )}
            {renderedMessages.slice(0, liveIndex)}

            {liveView && (() => {
              const liveId = streaming
                ? streaming.messageId ?? 'live'
                : remoteShown?.messageUuid ?? 'live'
              const isLiveStreaming = liveView === streaming || remoteRunning
              return (
                <LiveReplySection
                  liveView={liveView}
                  isLiveStreaming={isLiveStreaming}
                  liveId={liveId}
                  streamingStartedAt={streamingStartedAt}
                  processFinishedAt={streaming?.processFinishedAt}
                  imageMode={imageMode}
                  expandedOverride={expandedExecByMessage[liveId]}
                  onExpandedChange={next => setExpandedExecByMessage(prev => ({ ...prev, [liveId]: next }))}
                  onOpenFullscreen={setFullscreenCode}
                  timelineOpen={timelineModal?.key === `live:${liveId}`}
                  onOpenTimeline={setTimelineModal}
                  renderFormattedMessageText={renderFormattedMessageText}
                  activeCloudRun={activeCloudRun}
                  remoteShown={remoteShown}
                  agentCommandPending={agentCommandPending}
                  agentWaitingKey={agentWaitingKey}
                  onControlCloudRun={(task, action) => void controlCloudRun(task, action)}
                  onOpenAgentDialog={key => setAgentDialog(key)}
                />
              )
            })()}

            {renderedMessages.slice(liveIndex)}

            {canRetryLast && (
              <div className="et-continue">
                <button type="button" onClick={() => void regenerateFromMessage(messages[messages.length - 1])}>
                  <RefreshCw size={14} />
                  <span>重新回答</span>
                </button>
              </div>
            )}

            {topAnchorReservePx > 0 && (
              <div className="et-top-anchor-reserve" style={{ minHeight: topAnchorReservePx }} aria-hidden="true" />
            )}
            <div ref={messagesEnd} />
          </div>
        </div>

        {/* 回到底部悬浮圆钮（对齐安卓端 ScrollToBottomButton.kt） */}
        {showScrollBottom && (
          <button
            type="button"
            className="et-scroll-bottom-btn"
            style={{ marginBottom: activeQueue ? Math.min(activeQueue.items.length, 4) * 44 + (activeQueue.paused ? 24 : 0) : 0 }}
            aria-label="回到底部"
            title="回到底部"
            onClick={scrollToBottom}
          >
            <ArrowDown size={18} />
          </button>
        )}

        {/* 底部渐变遮罩与一体式扩展输入栏（对齐安卓端 ChatInputArea.kt） */}
        <ChatComposer
          ready={ready}
          editing={Boolean(editing)}
          onCancelEdit={cancelEdit}
          busy={busy}
          listening={listening}
          remoteRunning={remoteRunning}
          draft={draft}
          onDraftChange={setDraft}
          files={files}
          onFilesAdd={incoming => {
            if (files.length + incoming.length > 5) setError('一次最多添加 5 个附件，多出的没有加入')
            setFiles(items => [...items, ...incoming].slice(0, 5))
          }}
          onFileRemove={index => setFiles(items => items.filter((_, i) => i !== index))}
          onClearAll={() => {
            setDraft('')
            setFiles([])
          }}
          imageMode={imageMode}
          imageAspectRatio={imageAspectRatio}
          imageQualitySize={imageQualitySize}
          currentRatioMeta={currentRatioMeta}
          agentEnabled={agentEnabled}
          agentMissingServer={agentMissingServer}
          servers={availableComputers}
          selectedServerIds={selectedComputerIds}
          computerPickerOpen={computerPickerOpen}
          promptEnabled={promptEnabled}
          voiceChatEnabled={voiceChatEnabled}
          voiceTranscribing={voiceTranscribing}
          fnPanelOpen={fnPanelOpen}
          onToggleFnPanel={() => {
            setFnPanelOpen(prev => !prev)
            setComputerPickerOpen(false)
            setModelDropdownOpen(false)
            setTopMoreOpen(false)
          }}
          onCloseMenus={() => {
            setFnPanelOpen(false)
            setComputerPickerOpen(false)
            setEnableAgentAfterSelect(false)
          }}
          onToggleAgent={() => void run(toggleAgent)}
          onOpenComputerPicker={() => {
            setEnableAgentAfterSelect(false)
            setFnPanelOpen(false)
            setModelDropdownOpen(false)
            setTopMoreOpen(false)
            setComputerPickerOpen(prev => !prev)
          }}
          onSelectComputer={serverId => void run(() => selectComputerForChat(serverId))}
          onToggleVoiceChat={() => {
            setVoiceChatEnabled(prev => {
              const next = !prev
              if (!next) {
                speechPlaybackRef.current?.stop()
                speechPlaybackRef.current = undefined
                setSpeakingMessage('')
              }
              return next
            })
          }}
          onOpenSystemPrompt={() => {
            setSystemPromptDraft(currentSystemPrompt)
            setSystemPromptOpen(true)
          }}
          onOpenRatioDialog={() => setRatioDialogOpen(true)}
          onOpenSettings={tab => {
            setSettingsFromAppInfo(false)
            setSettings(tab)
          }}
          onSend={() => void send()}
          onAbort={() => controllers.current.get(activeId ?? '')?.abort()}
          queue={activeQueue?.items ?? []}
          queuePaused={activeQueue?.paused === true}
          queueable={busy && Boolean(streaming) && !editing}
          onQueueSend={itemId => activeId && sendQueued(activeId, itemId)}
          onQueueEdit={itemId => activeId && editQueued(activeId, itemId)}
          onQueueRemove={itemId => activeId && updateQueue(activeId, queue => ({ ...queue, items: queue.items.filter(entry => entry.id !== itemId) }))}
          onStopRemote={() => {
            if (!activeId) return
            pauseQueue(activeId)
            const auth = { session: () => sessionRef.current, refresh: refreshSession }
            if (activeCloudRun?.running) void controlCloudRun(activeCloudRun, { type: 'stop' })
            else void requestLiveStop(auth, activeId)
          }}
          onToggleVoice={() => void toggleVoiceInput()}
          onSwitchToTextModel={() => {
            const textModel = models.find(m => valueOf(m).imageConfig !== true)
            if (textModel) void run(() => chooseModel(str(textModel.payload.key)))
          }}
          installedSkills={installedSkills}
          inputRef={input}
          fileInputRef={fileInput}
          imageInputRef={imageInput}
          cameraInputRef={cameraInput}
        />
          </>
        )}
      </section>

      {/* Web 端全局命令与跨会话搜索面板 (Ctrl/Cmd + K) */}
      {commandOpen && <DialogBoundary onClose={() => setCommandOpen(false)}><CommandPalette
        open
        onClose={() => setCommandOpen(false)}
        sessions={sortedSessions}
        records={records}
        onSelectHit={openSession}
        onNewChat={() => startDraftSession()}
        onOpenSettings={tab => {
          setSettingsFromAppInfo(false)
          setSettings(tab)
        }}
        onOpenAppInfo={() => setAppInfoOpen(true)}
        onOpenSystemPrompt={() => {
          setSystemPromptDraft(currentSystemPrompt)
          setSystemPromptOpen(true)
        }}
      /></DialogBoundary>}

      {/* 个人与账号应用信息页（对齐安卓端 AppInfoScreen.kt，从左下角进入） */}
      {appInfoOpen && <DialogBoundary onClose={() => setAppInfoOpen(false)}><AppInfoDialog
        open
        onClose={() => setAppInfoOpen(false)}
        displayName={name}
        email={session.user.email ?? ''}
        avatarUrl={avatarUrl}
        hasCustomAvatar={Boolean(accountProfile.avatarUrl || session.user.user_metadata?.everytalk_avatar_url)}
        isLocalPreview={session.user.id === LOCAL_PREVIEW_SESSION.user.id}
        enabledMemoryCount={
          records.filter(r => r.entity === 'memories' && !r.deleted && r.payload.enabled !== false).length
        }
        onSaveAvatar={saveAccountAvatar}
        onOpenSection={section => {
          setSettingsFromAppInfo(true)
          setSettings(section)
        }}
        onSignOut={() => void onSignOut()}
      /></DialogBoundary>}

      {/* 设置面板弹窗（对齐安卓端 SettingsScreen.kt，从主界面右上角进入） */}
      {settings && (
        <DialogBoundary onClose={() => setSettings(undefined)}><SettingsPanel
          records={settingsPanelRecords}
          onClose={() => {
            setSettings(undefined)
            setSettingsFromAppInfo(false)
          }}
          saveSetting={saveSetting}
          saveMemory={saveMemory}
          error={sync.error}
          reportError={setError}
          downloads={downloads}
          initialTab={settings}
          accountEmail={session.user.email ?? ''}
          accountAvatarUrl={avatarUrl}
          navFilter={settingsFromAppInfo ? ['account', 'data', 'memory'] : ['models', 'voice', 'mcp', 'skills', 'servers', 'data']}
          onTestMcpServer={testMcpServer}
          accountName={name}
          decodeSetting={decodeSetting}
          saveAccountName={saveAccountName}
          installSkill={installSkill}
          readSkill={readSkill}
          onBack={
            settingsFromAppInfo
              ? () => {
                  setSettings(undefined)
                  setAppInfoOpen(true)
                }
              : undefined
          }
        /></DialogBoundary>
      )}

      {/* 思考与工具执行完整时间线弹窗（1:1 对齐安卓端 ReasoningBottomSheet & ThinkingExecutionTimeline.kt） */}
      {timelineModal && (
        <ExecutionTimelineModal
          key={timelineModal.key}
          reasoning={timelineModal.reasoning}
          steps={timelineModal.steps}
          trace={timelineModal.trace}
          searchResults={timelineModal.searchResults}
          durationMs={timelineModal.durationMs}
          isStreaming={timelineModal.isStreaming}
          isError={timelineModal.isError}
          activeStatus={timelineModal.activeStatus}
          onClose={() => setTimelineModal(undefined)}
        />
      )}

      {/* 网页来源详情对话框（对齐安卓端 WebSourcesDialog.kt） */}
      {sourcesDialog && (
        <div className="et-modal-backdrop" onClick={e => { if (e.target === e.currentTarget) setSourcesDialog(undefined) }}>
          <section role="dialog" aria-modal="true" aria-label="网页来源" className="et-sources-dialog">
            <div className="et-dialog-header">
              <div>
                <h3>网页来源 ({sourcesDialog.length})</h3>
                <p>点击任意条目在新标签页打开原始网页</p>
              </div>
              <button type="button" aria-label="关闭网页来源" onClick={() => setSourcesDialog(undefined)}>
                <X size={18} />
              </button>
            </div>
            <div className="et-source-list">
              {sourcesDialog.map((item, idx) => (
                <a key={item.url} href={item.url} target="_blank" rel="noreferrer" className="et-source-item">
                  <div className="et-source-head">
                    <span className="et-source-favicon-lg">
                      <img src={siteFaviconUrl(item.url)} alt="" loading="lazy" />
                    </span>
                    <div className="et-source-meta">
                      <div className="et-source-title">
                        {idx + 1}. {item.title || extractHost(item.url)}
                      </div>
                      <span className="et-source-url">{item.url}</span>
                    </div>
                  </div>
                  {item.snippet && <div className="et-source-snippet">{item.snippet}</div>}
                </a>
              ))}
            </div>
          </section>
        </div>
      )}

      {/* 代码块全屏查看与预览对话框（纯图标操作栏 + 支持直接在新网页中打开预览） */}
      {fullscreenCode && (
        <div
          className="et-modal-backdrop"
          onClick={e => {
            if (e.target === e.currentTarget) {
              setFullscreenCopied(false)
              setFullscreenCode(undefined)
            }
          }}
        >
          <section role="dialog" aria-modal="true" aria-label="全屏代码查看" className="et-code-fullscreen-dialog">
            <header className="et-code-fullscreen-header">
              <span className="et-code-lang">{fullscreenCode.language.toUpperCase()}</span>
              <div className="et-code-actions">
                <button
                  type="button"
                  className="et-code-icon-btn"
                  aria-label={fullscreenCopied ? '已复制' : '复制代码'}
                  title={fullscreenCopied ? '已复制' : '复制代码'}
                  onClick={() => {
                    void navigator.clipboard.writeText(fullscreenCode.code).then(() => {
                      setFullscreenCopied(true)
                      window.setTimeout(() => setFullscreenCopied(false), 1500)
                    })
                  }}
                >
                  {fullscreenCopied ? <Check size={17} /> : <Copy size={17} />}
                </button>
                {isPreviewableCode(fullscreenCode.language, fullscreenCode.code) && (
                  <>
                    <button
                      type="button"
                      className="et-code-icon-btn"
                      aria-label="在新网页打开预览"
                      title="在新网页打开预览"
                      onClick={() => openCodePreviewInNewTab(fullscreenCode.language, fullscreenCode.code, isLightTheme)}
                    >
                      <ExternalLink size={17} />
                    </button>
                    <div className="et-code-preview-switch" role="group" aria-label="代码与预览切换">
                      <span
                        className={`et-code-switch-thumb ${fullscreenCode.preview ? 'is-preview' : ''}`}
                        aria-hidden="true"
                      />
                      <button
                        type="button"
                        className={`et-code-switch-btn ${!fullscreenCode.preview ? 'is-active' : ''}`}
                        aria-label="代码"
                        aria-pressed={!fullscreenCode.preview}
                        title="查看源码"
                        onClick={() => setFullscreenCode({ ...fullscreenCode, preview: false })}
                      >
                        <Terminal size={15} />
                      </button>
                      <button
                        type="button"
                        className={`et-code-switch-btn ${fullscreenCode.preview ? 'is-active' : ''}`}
                        aria-label="预览"
                        aria-pressed={fullscreenCode.preview}
                        title="实时预览"
                        onClick={() => setFullscreenCode({ ...fullscreenCode, preview: true })}
                      >
                        <Play size={15} />
                      </button>
                    </div>
                  </>
                )}
                <button
                  type="button"
                  className="et-code-icon-btn"
                  aria-label="关闭全屏代码"
                  title="关闭"
                  onClick={() => {
                    setFullscreenCopied(false)
                    setFullscreenCode(undefined)
                  }}
                >
                  <X size={18} />
                </button>
              </div>
            </header>
            <div className="et-code-fullscreen-body">
              {fullscreenCode.preview ? (
                <iframe
                  title="全屏渲染预览"
                  className="et-code-preview-frame"
                  sandbox="allow-scripts"
                  srcDoc={buildCodePreviewSrcDoc(fullscreenCode.language, fullscreenCode.code, isLightTheme)}
                />
              ) : (
                <pre className="et-code-pre">
                  <code>
                    {fullscreenCode.code.split('\n').map((line, idx) => {
                      const tokens = tokenizeCodeLine(line, fullscreenCode.language)
                      return (
                        <span key={idx} className="et-code-line">
                          <span className="et-code-line-text">
                            {tokens.length > 0
                              ? tokens.map((tok, tIdx) => (
                                  <span key={tIdx} className={`et-tok-${tok.type}`}>
                                    {tok.value}
                                  </span>
                                ))
                              : ' '}
                          </span>
                          {'\n'}
                        </span>
                      )
                    })}
                  </code>
                </pre>
              )}
            </div>
          </section>
        </div>
      )}

      {/* 图像比例与清晰度选择对话框（对齐安卓端 ImageRatioSelectionDialog.kt） */}
      {ratioDialogOpen && (
        <div className="et-modal-backdrop" onClick={e => { if (e.target === e.currentTarget) setRatioDialogOpen(false) }}>
          <section role="dialog" aria-modal="true" aria-label="选择图像比例" className="et-dialog">
            <div className="et-dialog-header">
              <div>
                <h3>选择图像比例</h3>
                <p>适用于当前图像会话的画幅比例与清晰度档位</p>
              </div>
              <button type="button" aria-label="关闭图像比例弹窗" onClick={() => setRatioDialogOpen(false)}>
                <X size={18} />
              </button>
            </div>

            <div className="et-quality-selector">
              <span>清晰度</span>
              <div className="et-quality-pills">
                {(['2K', '4K'] as const).map(q => (
                  <button
                    key={q}
                    type="button"
                    className={`et-quality-btn ${imageQualitySize === q ? 'is-active' : ''}`}
                    onClick={() => void run(() => saveConversationImageRatio(imageAspectRatio, q))}
                  >
                    {q}
                  </button>
                ))}
              </div>
            </div>

            <button
              type="button"
              className={`et-ratio-auto-card ${!imageAspectRatio ? 'is-selected' : ''}`}
              onClick={() =>
                void run(async () => {
                  await saveConversationImageRatio('', imageQualitySize)
                  setRatioDialogOpen(false)
                })
              }
            >
              <div>
                <strong>自动 (AUTO)</strong>
                <small>根据提示词自动设置最佳画幅</small>
              </div>
              {!imageAspectRatio && <Check size={18} />}
            </button>

            <div className="et-ratio-grid">
              {IMAGE_RATIO_OPTIONS.map(item => {
                const isSelected = imageAspectRatio === item.ratio
                return (
                  <button
                    key={item.ratio}
                    type="button"
                    className={`et-ratio-card ${isSelected ? 'is-selected' : ''}`}
                    onClick={() =>
                      void run(async () => {
                        await saveConversationImageRatio(item.ratio, imageQualitySize)
                        setRatioDialogOpen(false)
                      })
                    }
                  >
                    <span
                      className="et-ratio-preview-box"
                      style={{ width: item.widthPx, height: item.heightPx }}
                    />
                    <div>
                      <strong>{item.ratio}</strong>
                      <small>{item.size2k}</small>
                    </div>
                  </button>
                )
              })}
            </div>
          </section>
        </div>
      )}





      {/* 系统提示词 / 对话风格弹窗（对齐安卓端 SystemPromptDialog.kt） */}
      {systemPromptOpen && (
        <div className="et-modal-backdrop" onClick={e => { if (e.target === e.currentTarget) setSystemPromptOpen(false) }}>
          <section role="dialog" aria-modal="true" aria-label="系统提示词" className="et-dialog et-dialog-wide">
            <div className="et-dialog-header">
              <div className="et-appinfo-left">
                <span className="et-dialog-icon-badge">
                  <Sparkles size={20} />
                </span>
                <div>
                  <h3>系统提示词</h3>
                  <p>设置当前会话中 AI 的角色、专业背景与回复风格</p>
                </div>
              </div>
              <div className="et-dialog-header-actions">
                {systemPromptDraft.trim() && (
                  <button
                    type="button"
                    className="et-msg-circle-btn"
                    aria-label="清空提示词"
                    title="清空提示词"
                    onClick={() => {
                      setSystemPromptDraft('')
                      void run(async () => {
                        await saveConversationSystemPrompt('', false)
                      })
                    }}
                  >
                    <Trash2 size={17} />
                  </button>
                )}
                <button type="button" className="et-msg-circle-btn" aria-label="关闭系统提示词弹窗" onClick={() => setSystemPromptOpen(false)}>
                  <X size={18} />
                </button>
              </div>
            </div>
            <textarea
              rows={7}
              value={systemPromptDraft}
              onChange={e => setSystemPromptDraft(e.target.value)}
              placeholder="例如：你是一个温柔耐心的全栈架构导师，回答请直接给出关键结论、架构权衡与可运行代码…"
            />
            <div className="et-dialog-actions">
              <button type="button" className="et-dialog-cancel" onClick={() => setSystemPromptOpen(false)}>
                取消
              </button>
              <button
                type="button"
                className="et-dialog-confirm"
                onClick={() =>
                  void run(async () => {
                    await saveConversationSystemPrompt(systemPromptDraft.trim(), Boolean(systemPromptDraft.trim()))
                    setSystemPromptOpen(false)
                  })
                }
              >
                确定
              </button>
            </div>
          </section>
        </div>
      )}

      {/* 重命名会话对话框（对齐安卓端 DrawerDialogs.kt） */}
      {renameDialog && (
        <div className="et-modal-backdrop" onClick={e => { if (e.target === e.currentTarget) setRenameDialog(undefined) }}>
          <section role="dialog" aria-modal="true" aria-label="重命名会话" className="et-dialog">
            <div className="et-dialog-header is-centered">
              <span className="et-dialog-icon-badge">
                <Edit3 size={20} />
              </span>
              <div>
                <h3>重命名会话</h3>
                <p>修改后的标题将自动加密同步至所有已登录设备</p>
              </div>
            </div>
            <form
              onSubmit={e => {
                e.preventDefault()
                const target = renameDialog.session
                const nextTitle = renameDialog.title.trim() || '未命名对话'
                void run(async () => {
                  await currentRuntime().client.saveLocal('sessions', target.id, { ...target.payload, title: nextTitle, clientModifiedAt: updated(target) })
                  await changed()
                  setRenameDialog(undefined)
                })
              }}
            >
              <input
                autoFocus
                aria-label="会话标题"
                value={renameDialog.title}
                onChange={e => setRenameDialog({ ...renameDialog, title: e.target.value })}
                placeholder="输入会话名称"
              />
              <div className="et-dialog-actions">
                <button type="button" className="et-dialog-cancel" onClick={() => setRenameDialog(undefined)}>
                  取消
                </button>
                <button type="submit" className="et-dialog-confirm">
                  确定
                </button>
              </div>
            </form>
          </section>
        </div>
      )}

      {/* 复用现有对话框样式；等待点或任务变化就卸载表单，凭据不进入 React 状态、草稿或同步。 */}
      {agentInterventionOpen && activeCloudRun && (() => {
        const task = activeCloudRun
        const secret = task.waitingKind === 'secret'
        const unknown = task.waitingKind === 'unknown'
        const args = task.toolArguments ?? {}
        const skill = task.toolName === 'request_skill_secret' || str(args.scope).toUpperCase() === 'SKILL'
        const envPath = !skill && (str(args.scope, 'SERVER_ENV').toUpperCase() || 'SERVER_ENV') === 'SERVER_ENV' ? str(args.path) : ''
        const title = secret ? '安全提交凭据' : unknown ? '上次操作结果未知' : '审批工具调用'
        const submit = async (action: CloudAgentAction) => {
          if (await controlCloudRun(task, action)) setAgentDialog(undefined)
        }
        return (
          <div className="et-modal-backdrop" onClick={e => { if (e.target === e.currentTarget) setAgentDialog(undefined) }}>
            <section role="dialog" aria-modal="true" aria-label={title} className="et-dialog" onKeyDown={e => { if (e.key === 'Escape') setAgentDialog(undefined) }}>
              <div className="et-dialog-header is-centered">
                <div>
                  <h3>{title}</h3>
                  <p>{secret ? (envPath ? `提交会写入服务器文件 ${envPath}，可能替换同名变量。` : '凭据不会作为聊天消息发送。') : unknown ? '重新执行可能重复上次的操作。' : '确认工具及参数后再决定。'}</p>
                </div>
              </div>
              <form onSubmit={e => {
                e.preventDefault()
                if (!secret) { void submit({ type: 'approval', approved: true, ...(unknown ? { retryUnknown: true } : {}) }); return }
                const form = e.currentTarget
                const fields = new FormData(form)
                const value = fields.get('agent-secret')
                if (typeof value !== 'string' || !value) return
                form.reset()
                void submit({ type: 'secret', secret: value, ...(skill ? { remember: fields.has('agent-remember') } : {}) })
              }}>
                {secret ? (
                  <>
                    <p>{str(args.name)} {str(args.reason).slice(0, 500)}</p>
                    {envPath && <p>目标：{str(args.computer_id, str(args.target_id, '任务绑定的服务器'))}</p>}
                    <input autoFocus type="password" name="agent-secret" aria-label="凭据" autoComplete="off" maxLength={8192} required />
                    {skill && <label><input type="checkbox" name="agent-remember" /> 保存到账号供以后使用</label>}
                  </>
                ) : (
                  <>
                    <p>{task.toolName}</p>
                    <textarea readOnly aria-label="待审批工具参数" rows={5} value={JSON.stringify(args, null, 2)} />
                  </>
                )}
                <div className="et-dialog-actions">
                  <button autoFocus={!secret} type="button" className="et-dialog-cancel" onClick={() => setAgentDialog(undefined)}>关闭</button>
                  <button type="button" className="et-dialog-cancel" disabled={agentCommandPending} onClick={() => void submit({ type: 'approval', approved: false })}>
                    {secret ? '拒绝提供' : unknown ? '不重新执行' : '拒绝'}
                  </button>
                  <button type="submit" className="et-dialog-confirm" disabled={agentCommandPending}>
                    {secret ? '提交凭据' : unknown ? '确认重新执行' : '批准本次操作'}
                  </button>
                </div>
              </form>
            </section>
          </div>
        )
      })()}

      {/* 删除会话确认对话框（对齐安卓端 DeleteConfirmationDialog） */}
      {deleteDialog && (
        <div className="et-modal-backdrop" onClick={e => { if (e.target === e.currentTarget) setDeleteDialog(undefined) }}>
          <section role="dialog" aria-modal="true" aria-label="删除会话" className="et-dialog">
            <div className="et-dialog-header is-centered">
              <span className="et-dialog-icon-badge is-danger">
                <Trash2 size={21} />
              </span>
              <div>
                <h3>确定删除此项？</h3>
                <p>删除后将同步移除「{str(deleteDialog.payload.title, '未命名对话')}」及其关联消息。</p>
              </div>
            </div>
            <div className="et-dialog-actions">
              <button type="button" className="et-dialog-cancel" onClick={() => setDeleteDialog(undefined)}>
                取消
              </button>
              <button
                type="button"
                className="et-dialog-danger"
                onClick={() =>
                  void run(async () => {
                    const target = deleteDialog
                    setDeleteDialog(undefined)
                    await removeSession(target)
                  })
                }
              >
                确认删除
              </button>
            </div>
          </section>
        </div>
      )}

      {/* 清空所有记录确认对话框（对齐安卓端 ClearAllConfirmationDialog） */}
      {clearAllOpen && (
        <div className="et-modal-backdrop" onClick={e => { if (e.target === e.currentTarget) setClearAllOpen(false) }}>
          <section role="dialog" aria-modal="true" aria-label="清空记录" className="et-dialog">
            <div className="et-dialog-header is-centered">
              <span className="et-dialog-icon-badge is-danger">
                <Trash2 size={21} />
              </span>
              <div>
                <h3>清空所有聊天记录？</h3>
                <p>此操作将清空当前账号下的所有对话记录且无法撤销。</p>
              </div>
            </div>
            <div className="et-dialog-actions">
              <button type="button" className="et-dialog-cancel" onClick={() => setClearAllOpen(false)}>
                取消
              </button>
              <button
                type="button"
                className="et-dialog-danger"
                onClick={() =>
                  void run(async () => {
                    setClearAllOpen(false)
                    await clearAllSessions()
                  })
                }
              >
                确认清空
              </button>
            </div>
          </section>
        </div>
      )}

      {/* 创建新分组对话框（对齐安卓端 CreateGroupDialog） */}
      {createGroupOpen && (
        <div className="et-modal-backdrop" onClick={e => { if (e.target === e.currentTarget) setCreateGroupOpen(false) }}>
          <section role="dialog" aria-modal="true" aria-label="创建新分组" className="et-dialog">
            <div className="et-dialog-header is-centered">
              <span className="et-dialog-icon-badge">
                <Folder size={21} />
              </span>
              <div>
                <h3>创建新分组</h3>
                <p>将相关主题的对话归类到同一文件夹中管理</p>
              </div>
            </div>
            <form
              onSubmit={e => {
                e.preventDefault()
                const trimmed = newGroupName.trim()
                if (!trimmed) return
                saveCustomGroups([...customGroups, trimmed])
                setExpandedGroups(prev => ({ ...prev, [trimmed]: true }))
                setNewGroupName('')
                setCreateGroupOpen(false)
              }}
            >
              <input
                autoFocus
                aria-label="分组名称"
                placeholder="输入分组名称（例如：架构设计、日常灵感）"
                value={newGroupName}
                onChange={e => setNewGroupName(e.target.value)}
              />
              <div className="et-dialog-actions">
                <button type="button" className="et-dialog-cancel" onClick={() => setCreateGroupOpen(false)}>
                  取消
                </button>
                <button type="submit" className="et-dialog-confirm" disabled={!newGroupName.trim()}>
                  创建
                </button>
              </div>
            </form>
          </section>
        </div>
      )}

      {/* 重命名分组对话框 */}
      {renameGroupDialog && (
        <div className="et-modal-backdrop" onClick={e => { if (e.target === e.currentTarget) setRenameGroupDialog(undefined) }}>
          <section role="dialog" aria-modal="true" aria-label="重命名分组" className="et-dialog">
            <div className="et-dialog-header is-centered">
              <span className="et-dialog-icon-badge">
                <Folder size={21} />
              </span>
              <div>
                <h3>重命名分组</h3>
                <p>为分组「{renameGroupDialog.oldName}」设置新的名称</p>
              </div>
            </div>
            <form
              onSubmit={e => {
                e.preventDefault()
                const { oldName, newName } = renameGroupDialog
                void run(async () => {
                  await renameGroup(oldName, newName)
                  setRenameGroupDialog(undefined)
                })
              }}
            >
              <input
                autoFocus
                aria-label="分组新名称"
                placeholder="输入新的分组名称"
                value={renameGroupDialog.newName}
                onChange={e => setRenameGroupDialog({ ...renameGroupDialog, newName: e.target.value })}
              />
              <div className="et-dialog-actions">
                <button type="button" className="et-dialog-cancel" onClick={() => setRenameGroupDialog(undefined)}>
                  取消
                </button>
                <button type="submit" className="et-dialog-confirm" disabled={!renameGroupDialog.newName.trim()}>
                  确定
                </button>
              </div>
            </form>
          </section>
        </div>
      )}

      {/* 删除分组确认对话框 */}
      {deleteGroupDialog && (
        <div className="et-modal-backdrop" onClick={e => { if (e.target === e.currentTarget) setDeleteGroupDialog(undefined) }}>
          <section role="dialog" aria-modal="true" aria-label="删除分组" className="et-dialog">
            <div className="et-dialog-header is-centered">
              <span className="et-dialog-icon-badge is-danger">
                <Trash2 size={21} />
              </span>
              <div>
                <h3>删除分组「{deleteGroupDialog}」？</h3>
                <p>分组内的对话不会被删除，将自动移回未分组列表。</p>
              </div>
            </div>
            <div className="et-dialog-actions">
              <button type="button" className="et-dialog-cancel" onClick={() => setDeleteGroupDialog(undefined)}>
                取消
              </button>
              <button
                type="button"
                className="et-dialog-danger"
                onClick={() =>
                  void run(async () => {
                    const target = deleteGroupDialog
                    setDeleteGroupDialog(undefined)
                    await deleteGroup(target)
                  })
                }
              >
                确认删除
              </button>
            </div>
          </section>
        </div>
      )}

      {/* 移动到分组对话框（对齐安卓端 MoveToGroupDialog） */}
      {moveGroupDialog && (
        <div className="et-modal-backdrop" onClick={e => { if (e.target === e.currentTarget) setMoveGroupDialog(undefined) }}>
          <section role="dialog" aria-modal="true" aria-label="移动到分组" className="et-dialog">
            <div className="et-dialog-header is-centered">
              <span className="et-dialog-icon-badge">
                <Folder size={21} />
              </span>
              <div>
                <h3>移动到分组</h3>
                <p>将「{str(moveGroupDialog.payload.title, '未命名对话')}」归入指定分组</p>
              </div>
            </div>
            {groups.length === 0 && !groupedSessionIds.has(moveGroupDialog.id) ? (
              <div className="et-empty-group-box">
                <p className="et-empty-list">当前还没有创建任何分组</p>
                <button
                  type="button"
                  className="et-filter-chip is-active"
                  onClick={() => {
                    setMoveGroupDialog(undefined)
                    setNewGroupName('')
                    setCreateGroupOpen(true)
                  }}
                >
                  <Plus size={14} />
                  <span>立即创建新分组</span>
                </button>
              </div>
            ) : (
              <div className="et-group-picker-list">
                {groupedSessionIds.has(moveGroupDialog.id) && (
                  <button
                    type="button"
                    className="et-group-option-row et-danger"
                    onClick={() =>
                      void run(async () => {
                        const target = moveGroupDialog
                        setMoveGroupDialog(undefined)
                        await moveSessionToGroup(target, null)
                      })
                    }
                  >
                    <FolderMinus size={18} />
                    <span>移出当前分组</span>
                  </button>
                )}
                {groups.map(groupName => (
                  <button
                    key={groupName}
                    type="button"
                    className="et-group-option-row"
                    onClick={() =>
                      void run(async () => {
                        const target = moveGroupDialog
                        setMoveGroupDialog(undefined)
                        await moveSessionToGroup(target, groupName)
                      })
                    }
                  >
                    <Folder size={18} />
                    <span>{groupName}</span>
                  </button>
                ))}
              </div>
            )}
            <div className="et-dialog-actions">
              <button type="button" className="et-dialog-cancel" onClick={() => setMoveGroupDialog(undefined)}>
                取消
              </button>
            </div>
          </section>
        </div>
      )}

      {/* 举报不当内容对话框（对齐安卓端 AiContentReportDialog.kt：红色旗标头 + 7 项单选卡片 + 0/500 字数统计） */}
      {report && (
        <div className="et-modal-backdrop" onClick={e => { if (e.target === e.currentTarget && !report.sending) setReport(undefined) }}>
          <section role="dialog" aria-modal="true" aria-label="举报不当内容" className="et-dialog et-dialog-wide">
            <div className="et-dialog-header">
              <div>
                <div className="et-report-title-row">
                  <Flag size={22} color="#EF5350" />
                  <h3>举报不当内容</h3>
                </div>
                <p>请选择举报原因，我们将审核该 AI 回复及关联的模型信息。</p>
              </div>
              <button type="button" className="et-msg-circle-btn" aria-label="关闭举报弹窗" disabled={report.sending} onClick={() => setReport(undefined)}>
                <X size={18} />
              </button>
            </div>
            <form
              onSubmit={e => {
                e.preventDefault()
                void run(sendReport)
              }}
            >
              <div className="et-report-list" role="radiogroup" aria-label="举报原因">
                {reportCategories.map(([id, label]) => {
                  const isSelected = report.category === id
                  return (
                    <button
                      key={id}
                      type="button"
                      role="radio"
                      aria-checked={isSelected}
                      className={`et-report-card ${isSelected ? 'is-selected' : ''}`}
                      onClick={() => setReport({ ...report, category: id })}
                    >
                      <span className="et-report-radio">
                        {isSelected && <span className="et-report-radio-dot" />}
                      </span>
                      <div className="et-report-card-body">
                        <strong>{label}</strong>
                        <small>{REPORT_CATEGORY_DESCRIPTIONS[id] ?? ''}</small>
                      </div>
                    </button>
                  )
                })}
              </div>

              <label className="et-form-field">
                <span className="et-form-label">补充说明（选填）</span>
                <textarea
                  rows={3}
                  maxLength={500}
                  value={report.details}
                  onChange={e => setReport({ ...report, details: e.target.value })}
                  placeholder="补充具体问题细节，帮助我们更快定位与处理…"
                />
              </label>
              <div className="et-report-counter">{report.details.length}/500</div>

              <div className="et-dialog-actions">
                <button type="button" className="et-dialog-cancel" disabled={report.sending} onClick={() => setReport(undefined)}>
                  取消
                </button>
                <button type="submit" className="et-dialog-confirm" disabled={report.sending}>
                  {report.sending ? '正在提交…' : '提交举报'}
                </button>
              </div>
            </form>
          </section>
        </div>
      )}

      {/* 切换模型重答确认对话框（对齐安卓端 ConfirmModelRegenerateDialog） */}
      {confirmRegenerate && (
        <div className="et-modal-backdrop" onClick={e => { if (e.target === e.currentTarget) setConfirmRegenerate(undefined) }}>
          <section role="dialog" aria-modal="true" aria-label="切换模型重答" className="et-dialog">
            <div className="et-dialog-header is-centered">
              <span className="et-dialog-icon-badge">
                <Sparkles size={21} />
              </span>
              <div>
                <h3>切换模型重新回答</h3>
                <p>将使用「{confirmRegenerate.modelLabel}」重新回答这个问题。</p>
              </div>
            </div>
            <div className="et-dialog-actions">
              <button type="button" className="et-dialog-cancel" onClick={() => setConfirmRegenerate(undefined)}>
                取消
              </button>
              <button
                type="button"
                className="et-dialog-confirm"
                onClick={() => {
                  const target = confirmRegenerate
                  setConfirmRegenerate(undefined)
                  void regenerateFromMessage(target.message, target.modelKey)
                }}
              >
                确认重答
              </button>
            </div>
          </section>
        </div>
      )}

      {/* 全屏图片预览与继续编辑操作栏（对齐安卓端 ImagePreviewDialog.kt & ImageContextMenu） */}
      {imageLightbox && (
        <div className="et-img-lightbox" role="dialog" aria-modal="true" aria-label="图片预览" onClick={e => { if (e.target === e.currentTarget) setImageLightbox(undefined) }}>
          <img src={imageLightbox.src} alt={str(imageLightbox.attachment.payload.name, '预览图片')} />
          <div className="et-img-lightbox-actions">
            <button
              type="button"
              className="et-img-lightbox-btn"
              onClick={() => {
                const refFile = imageLightbox.file
                setImageLightbox(undefined)
                setFiles(items => [...items, refFile].slice(0, 5))
                const imgModel = models.find(m => valueOf(m).imageConfig === true)
                if (!imageMode && imgModel) {
                  void run(() => chooseModel(str(imgModel.payload.key)))
                }
                input.current?.focus()
              }}
            >
              <ImageIcon size={16} />
              <span>作为参考图继续编辑</span>
            </button>
            <button
              type="button"
              className="et-img-lightbox-btn"
              onClick={() => void run(() => download(imageLightbox.attachment))}
            >
              <FileDown size={16} />
              <span>下载图片</span>
            </button>
            <button type="button" className="et-img-lightbox-btn" onClick={() => setImageLightbox(undefined)}>
              <X size={16} />
              <span>关闭</span>
            </button>
          </div>
        </div>
      )}

      {/* 左侧边栏会话/分组视口级悬浮卡片菜单（避免被折叠动画容器裁剪或被兄弟行遮挡） */}
      {sessionMenu && (
        <div
          className="et-floating-card"
          style={resolveDrawerMenuPosition(sessionMenu.anchor, 240)}
          role="menu"
          onClick={e => e.stopPropagation()}
        >
          <button
            type="button"
            className="et-floating-item"
            onClick={() =>
              void run(async () => {
                const target = sessionMenu.item
                setSessionMenu(undefined)
                await saveSetting('pinned_items', target.id, {}, setting('pinned_items', target.id), pinned.has(target.id))
              })
            }
          >
            <Pin size={16} />
            <span className="et-floating-item-label">{pinned.has(sessionMenu.item.id) ? '取消置顶' : '置顶'}</span>
          </button>
          <button
            type="button"
            className="et-floating-item"
            onClick={() => {
              setRenameDialog({ session: sessionMenu.item, title: str(sessionMenu.item.payload.title) })
              setSessionMenu(undefined)
            }}
          >
            <Edit3 size={16} />
            <span className="et-floating-item-label">重命名</span>
          </button>
          <button
            type="button"
            className="et-floating-item"
            onClick={() => {
              setMoveGroupDialog(sessionMenu.item)
              setSessionMenu(undefined)
            }}
          >
            <Folder size={16} />
            <span className="et-floating-item-label">移动到分组</span>
          </button>
          <button
            type="button"
            className="et-floating-item"
            onClick={() => {
              exportSessionMarkdown(sessionMenu.item)
              setSessionMenu(undefined)
            }}
          >
            <FileDown size={16} />
            <span className="et-floating-item-label">导出对话 (.md)</span>
          </button>
          <div className="et-floating-divider" />
          <button
            type="button"
            className="et-floating-item et-danger"
            disabled={runningIds.has(sessionMenu.item.id)}
            onClick={() => {
              setDeleteDialog(sessionMenu.item)
              setSessionMenu(undefined)
            }}
          >
            <Trash2 size={16} />
            <span className="et-floating-item-label">删除</span>
          </button>
        </div>
      )}

      {groupMenu && (
        <div
          className="et-floating-card"
          style={resolveDrawerMenuPosition(groupMenu.anchor, 160)}
          role="menu"
          onClick={e => e.stopPropagation()}
        >
          <button
            type="button"
            className="et-floating-item"
            onClick={() => {
              const targetGroup = groupMenu.groupName
              setGroupMenu(undefined)
              setExpandedGroups(prev => ({ ...prev, [targetGroup]: true }))
              startDraftSession(targetGroup)
            }}
          >
            <Plus size={16} />
            <span className="et-floating-item-label">新建会话</span>
          </button>
          <button
            type="button"
            className="et-floating-item"
            onClick={() => {
              setRenameGroupDialog({ oldName: groupMenu.groupName, newName: groupMenu.groupName })
              setGroupMenu(undefined)
            }}
          >
            <Edit3 size={16} />
            <span className="et-floating-item-label">重命名</span>
          </button>
          <div className="et-floating-divider" />
          <button
            type="button"
            className="et-floating-item et-danger"
            onClick={() => {
              setDeleteGroupDialog(groupMenu.groupName)
              setGroupMenu(undefined)
            }}
          >
            <Trash2 size={16} />
            <span className="et-floating-item-label">删除</span>
          </button>
        </div>
      )}
    </main>
  )
}
