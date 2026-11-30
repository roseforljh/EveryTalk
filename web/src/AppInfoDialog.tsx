'use client'

import { useRef, useState } from 'react'
import Link from 'next/link'
import {
  ArrowLeft,
  Brain,
  Check,
  ChevronDown,
  ChevronRight,
  Database,
  Droplet,
  ExternalLink,
  Info,
  Languages,
  Lock,
  LogOut,
  Pencil,
  RotateCcw,
  ShieldCheck,
  Sparkles,
  SunMoon,
  Upload,
  User,
  X,
} from 'lucide-react'
import {
  ACCENT_COLORS,
  readStoredAccentColor,
  readStoredThemeMode,
  setAccentColorPreference,
  setThemeModePreference,
  type AccentColorId,
  type ThemeMode,
} from './theme-config'
import { AccountAvatar, prepareLocalAvatarDataUrl } from './AccountAvatar'

const APP_PROJECT_URL = 'https://github.com/roseforljh/KunTalkwithAi'

const THEME_LABELS: Record<ThemeMode, string> = {
  system: '跟随系统',
  light: '浅色模式',
  dark: '深色模式',
}

type AppLanguageOption = 'system' | 'zh-CN' | 'en'
const LANGUAGE_LABELS: Record<AppLanguageOption, string> = {
  system: '跟随系统',
  'zh-CN': '简体中文',
  en: 'English',
}
const LANGUAGE_STORAGE_KEY = 'everytalk-app-language'

function readStoredLanguage(): AppLanguageOption {
  try {
    const val = localStorage.getItem(LANGUAGE_STORAGE_KEY)
    if (val === 'zh-CN' || val === 'en' || val === 'system') return val
  } catch {
    /* 忽略受限存储 */
  }
  return 'zh-CN'
}

const SUBSCRIPTION_PLANS = [
  {
    name: 'Free',
    price: '免费使用',
    credit: '基础对话 · 本地加密同步 · 自定义 API Key',
    current: true,
  },
  {
    name: 'Pro',
    price: '敬请期待',
    credit: '云端多端托管模型与扩展存储配额',
    current: false,
  },
  {
    name: 'Max',
    price: '敬请期待',
    credit: '高并发智能体终端与深度研究配额',
    current: false,
  },
] as const

export interface AppInfoDialogProps {
  open: boolean
  onClose: () => void
  displayName: string
  email: string
  avatarUrl?: string
  hasCustomAvatar?: boolean
  isLocalPreview: boolean
  enabledMemoryCount: number
  onSaveAvatar?: (nextAvatarUrl: string) => Promise<void>
  onOpenSection: (section: 'account' | 'data' | 'memory') => void
  onSignOut: () => void
}

/**
 * 个人与账号中心弹窗（1:1 对齐安卓端 AppInfoScreen.kt / SubscriptionScreen.kt / AboutDialog）。
 * 由侧边栏左下角账号区域单击触发，负责账号信息、头像导入/恢复默认、订阅说明、外观主题/强调色、语言、数据管理、长期记忆、隐私政策与关于页。
 * 注意：模型平台、API Key、MCP、Skills 与远程电脑配置位于主界面右上角「设置」。
 */
export function AppInfoDialog({
  open,
  onClose,
  displayName,
  email,
  avatarUrl,
  hasCustomAvatar = false,
  isLocalPreview,
  enabledMemoryCount,
  onSaveAvatar,
  onOpenSection,
  onSignOut,
}: AppInfoDialogProps) {
  const [subView, setSubView] = useState<'main' | 'subscription'>('main')
  const [themeMenuOpen, setThemeMenuOpen] = useState(false)
  const [accentMenuOpen, setAccentMenuOpen] = useState(false)
  const [languageMenuOpen, setLanguageMenuOpen] = useState(false)
  const [aboutOpen, setAboutOpen] = useState(false)
  const [avatarDialogOpen, setAvatarDialogOpen] = useState(false)
  const [avatarBusy, setAvatarBusy] = useState(false)
  const [avatarError, setAvatarError] = useState('')
  const avatarFileRef = useRef<HTMLInputElement>(null)
  const [planNotice, setPlanNotice] = useState('')
  const [themeMode, setThemeMode] = useState<ThemeMode>(() =>
    typeof window !== 'undefined' ? readStoredThemeMode() : 'system'
  )
  const [accentId, setAccentId] = useState<AccentColorId>(() =>
    typeof window !== 'undefined' ? readStoredAccentColor() : 'black'
  )
  const [language, setLanguage] = useState<AppLanguageOption>(() =>
    typeof window !== 'undefined' ? readStoredLanguage() : 'zh-CN'
  )

  if (!open) return null

  const activeAccent = ACCENT_COLORS.find(item => item.id === accentId) ?? ACCENT_COLORS[ACCENT_COLORS.length - 1]

  const closeAllMenus = () => {
    setThemeMenuOpen(false)
    setAccentMenuOpen(false)
    setLanguageMenuOpen(false)
  }

  return (
    <div
      className="et-modal-backdrop"
      onClick={e => {
        if (e.target === e.currentTarget) {
          closeAllMenus()
          onClose()
        }
      }}
    >
      <section
        role="dialog"
        aria-modal="true"
        aria-label={subView === 'subscription' ? '订阅与套餐' : '账号与应用信息'}
        className="et-appinfo-dialog"
        onClick={() => closeAllMenus()}
      >
        {subView === 'subscription' && (
          <button
            type="button"
            className="et-circle-btn et-appinfo-float-back"
            aria-label="返回个人中心"
            onClick={() => {
              setPlanNotice('')
              setSubView('main')
            }}
          >
            <ArrowLeft size={18} />
          </button>
        )}
        <button
          type="button"
          className="et-circle-btn et-appinfo-float-close"
          aria-label="关闭"
          onClick={onClose}
        >
          <X size={18} />
        </button>

        {subView === 'subscription' ? (
          <div className="et-appinfo-scroll et-appinfo-subview">
            <div className="et-appinfo-sub-intro">
              <h3>订阅与套餐</h3>
              <p>当前版本支持完整本地功能与端到端同步，付费增值套餐暂未开放。</p>
            </div>
            <div className="et-appinfo-plan-list">
              {SUBSCRIPTION_PLANS.map(plan => (
                <div key={plan.name} className={`et-appinfo-plan-card ${plan.current ? 'is-current' : ''}`}>
                  <div className="et-appinfo-plan-head">
                    <strong>{plan.name}</strong>
                    <span className="et-model-type-badge">{plan.current ? '当前方案' : plan.price}</span>
                  </div>
                  <p>{plan.credit}</p>
                  {!plan.current && (
                    <button
                      type="button"
                      className="et-filter-chip"
                      onClick={() => setPlanNotice(`${plan.name} 套餐暂未开放订阅，当前免费方案已包含全部核心功能。`)}
                    >
                      {isLocalPreview && <Lock size={13} />}
                      <span>了解方案</span>
                    </button>
                  )}
                </div>
              ))}
            </div>
            {planNotice && (
              <div className="et-appinfo-notice" role="status">
                <span>{planNotice}</span>
              </div>
            )}
          </div>
        ) : (
          <div className="et-appinfo-scroll">
            {/* 居中用户头像与身份信息（对齐 AppIdentityHeader） */}
            <div className="et-appinfo-identity">
              <button
                type="button"
                className="et-appinfo-avatar-btn"
                title="更换或恢复默认头像"
                onClick={e => {
                  e.stopPropagation()
                  closeAllMenus()
                  setAvatarError('')
                  setAvatarDialogOpen(true)
                }}
              >
                <AccountAvatar
                  avatarUrl={avatarUrl}
                  displayName={displayName}
                  className="et-appinfo-avatar-circle"
                />
                <span className="et-appinfo-avatar-edit" aria-hidden="true">
                  <Pencil size={13} />
                </span>
              </button>
              <strong className="et-appinfo-name">{displayName}</strong>
              <span className="et-appinfo-email">
                {email}
                {isLocalPreview ? ' · 本地免登录预览' : ''}
              </span>
            </div>

            {/* 卡片组 1：账号与订阅 */}
            <div className="et-appinfo-group-card">
              <button
                type="button"
                className="et-appinfo-row"
                onClick={() => {
                  onClose()
                  onOpenSection('account')
                }}
              >
                <User size={20} className="et-appinfo-row-icon" />
                <span className="et-appinfo-row-title">账号管理</span>
                <ChevronRight size={18} className="et-appinfo-row-arrow" />
              </button>
              <div className="et-appinfo-divider" />
              <button
                type="button"
                className="et-appinfo-row"
                onClick={() => setSubView('subscription')}
              >
                <Sparkles size={20} className="et-appinfo-row-icon" />
                <span className="et-appinfo-row-title">订阅与套餐</span>
                {isLocalPreview && <Lock size={16} className="et-appinfo-row-lock" />}
                <ChevronRight size={18} className="et-appinfo-row-arrow" />
              </button>
            </div>

            {/* 卡片组 2：外观设置（主题模式 + 10 色强调色） */}
            <div className="et-appinfo-group-card">
              <div className="et-appinfo-row-anchor" onClick={e => e.stopPropagation()}>
                <button
                  type="button"
                  className="et-appinfo-row"
                  aria-expanded={themeMenuOpen}
                  onClick={() => {
                    setAccentMenuOpen(false)
                    setLanguageMenuOpen(false)
                    setThemeMenuOpen(prev => !prev)
                  }}
                >
                  <SunMoon size={20} className="et-appinfo-row-icon" />
                  <span className="et-appinfo-row-title">主题</span>
                  <span className="et-appinfo-row-value">{THEME_LABELS[themeMode]}</span>
                  <ChevronDown size={17} className={`et-appinfo-row-chevron ${themeMenuOpen ? 'is-open' : ''}`} />
                </button>
                {themeMenuOpen && (
                  <div className="et-floating-card align-right et-appinfo-popup" role="menu" aria-label="选择主题模式">
                    {(['system', 'light', 'dark'] as ThemeMode[]).map(mode => (
                      <button
                        key={mode}
                        type="button"
                        role="menuitemradio"
                        aria-checked={themeMode === mode}
                        className="et-floating-item"
                        onClick={() => {
                          setThemeMode(mode)
                          setThemeModePreference(mode, accentId)
                          setThemeMenuOpen(false)
                        }}
                      >
                        <span className="et-floating-item-label">{THEME_LABELS[mode]}</span>
                        {themeMode === mode && <Check size={16} />}
                      </button>
                    ))}
                  </div>
                )}
              </div>

              <div className="et-appinfo-divider" />

              <div className="et-appinfo-row-anchor" onClick={e => e.stopPropagation()}>
                <button
                  type="button"
                  className="et-appinfo-row"
                  aria-expanded={accentMenuOpen}
                  onClick={() => {
                    setThemeMenuOpen(false)
                    setLanguageMenuOpen(false)
                    setAccentMenuOpen(prev => !prev)
                  }}
                >
                  <Droplet size={20} className="et-appinfo-row-icon" />
                  <span className="et-appinfo-row-title">强调色</span>
                  <span className="et-appinfo-row-value et-appinfo-accent-val">
                    <span className="et-appinfo-accent-dot" style={{ background: activeAccent.swatch }} />
                    <span>{activeAccent.label}</span>
                  </span>
                  <ChevronDown size={17} className={`et-appinfo-row-chevron ${accentMenuOpen ? 'is-open' : ''}`} />
                </button>
                {accentMenuOpen && (
                  <div className="et-floating-card align-right et-appinfo-popup et-appinfo-accent-popup" role="menu" aria-label="选择强调色">
                    {ACCENT_COLORS.map(item => (
                      <button
                        key={item.id}
                        type="button"
                        role="menuitemradio"
                        aria-checked={accentId === item.id}
                        className="et-floating-item"
                        onClick={() => {
                          setAccentId(item.id)
                          setAccentColorPreference(item.id, themeMode)
                          setAccentMenuOpen(false)
                        }}
                      >
                        <span className="et-appinfo-accent-dot" style={{ background: item.swatch }} />
                        <span className="et-floating-item-label">{item.label}</span>
                        {accentId === item.id && <Check size={16} />}
                      </button>
                    ))}
                  </div>
                )}
              </div>
            </div>

            {/* 卡片组 3：语言、数据管理、记忆管理、隐私政策与关于 */}
            <div className="et-appinfo-group-card">
              <div className="et-appinfo-row-anchor" onClick={e => e.stopPropagation()}>
                <button
                  type="button"
                  className="et-appinfo-row"
                  aria-expanded={languageMenuOpen}
                  onClick={() => {
                    setThemeMenuOpen(false)
                    setAccentMenuOpen(false)
                    setLanguageMenuOpen(prev => !prev)
                  }}
                >
                  <Languages size={20} className="et-appinfo-row-icon" />
                  <span className="et-appinfo-row-title">语言</span>
                  <span className="et-appinfo-row-value">{LANGUAGE_LABELS[language]}</span>
                  <ChevronDown size={17} className={`et-appinfo-row-chevron ${languageMenuOpen ? 'is-open' : ''}`} />
                </button>
                {languageMenuOpen && (
                  <div className="et-floating-card align-right et-appinfo-popup" role="menu" aria-label="选择界面语言">
                    {(['system', 'zh-CN', 'en'] as AppLanguageOption[]).map(opt => (
                      <button
                        key={opt}
                        type="button"
                        role="menuitemradio"
                        aria-checked={language === opt}
                        className="et-floating-item"
                        onClick={() => {
                          setLanguage(opt)
                          try {
                            localStorage.setItem(LANGUAGE_STORAGE_KEY, opt)
                          } catch {
                            /* 忽略存储受限 */
                          }
                          setLanguageMenuOpen(false)
                        }}
                      >
                        <span className="et-floating-item-label">{LANGUAGE_LABELS[opt]}</span>
                        {language === opt && <Check size={16} />}
                      </button>
                    ))}
                  </div>
                )}
              </div>

              <div className="et-appinfo-divider" />

              <button
                type="button"
                className="et-appinfo-row"
                onClick={() => {
                  onClose()
                  onOpenSection('data')
                }}
              >
                <Database size={20} className="et-appinfo-row-icon" />
                <span className="et-appinfo-row-title">数据管理与自动保存</span>
                <ChevronRight size={18} className="et-appinfo-row-arrow" />
              </button>

              <div className="et-appinfo-divider" />

              <button
                type="button"
                className="et-appinfo-row"
                onClick={() => {
                  onClose()
                  onOpenSection('memory')
                }}
              >
                <Brain size={20} className="et-appinfo-row-icon" />
                <span className="et-appinfo-row-title">长期记忆管理</span>
                {enabledMemoryCount > 0 && <span className="et-appinfo-row-value">{enabledMemoryCount} 条</span>}
                <ChevronRight size={18} className="et-appinfo-row-arrow" />
              </button>

              <div className="et-appinfo-divider" />

              <Link href="/privacy-policy" target="_blank" rel="noreferrer" className="et-appinfo-row et-appinfo-link-row">
                <ShieldCheck size={20} className="et-appinfo-row-icon" />
                <span className="et-appinfo-row-title">隐私政策</span>
                <ExternalLink size={16} className="et-appinfo-row-arrow" />
              </Link>

              <div className="et-appinfo-divider" />

              <button
                type="button"
                className="et-appinfo-row"
                onClick={() => setAboutOpen(true)}
              >
                <Info size={20} className="et-appinfo-row-icon" />
                <span className="et-appinfo-row-title">关于 EveryTalk</span>
                <ChevronRight size={18} className="et-appinfo-row-arrow" />
              </button>
            </div>

            <button
              type="button"
              className="et-appinfo-signout-btn"
              onClick={() => {
                onClose()
                onSignOut()
              }}
            >
              <LogOut size={17} />
              <span>{isLocalPreview ? '进入账号登录页' : '退出当前登录'}</span>
            </button>
          </div>
        )}

        {/* 关于 EveryTalk 弹窗（对齐安卓端 ChatScreenDialogs.kt AboutDialog） */}
        {aboutOpen && (
          <div
            className="et-modal-backdrop"
            onClick={e => {
              if (e.target === e.currentTarget) setAboutOpen(false)
            }}
          >
            <section role="dialog" aria-modal="true" aria-label="关于 EveryTalk" className="et-dialog">
              <div className="et-dialog-header">
                <h3>关于 EveryTalk</h3>
                <button type="button" className="et-circle-btn" aria-label="关闭" onClick={() => setAboutOpen(false)}>
                  <X size={18} />
                </button>
              </div>
              <div className="et-about-body">
                <p className="et-about-version">EveryTalk Web · 与安卓端端到端同步版</p>
                <p>一款聚焦多模型对话、MCP 工具调用、远程代理终端与端到端加密云同步的轻量化 AI 工作区。</p>
                <p>
                  开源仓库：{' '}
                  <a href={APP_PROJECT_URL} target="_blank" rel="noreferrer">
                    EveryTalk (GitHub)
                  </a>
                </p>
              </div>
              <div className="et-dialog-actions">
                <button type="button" className="et-btn et-btn-outline" onClick={() => setAboutOpen(false)}>
                  关闭
                </button>
              </div>
            </section>
          </div>
        )}

        {/* 更换头像对话框：支持从本地导入图片或恢复默认头像 */}
        {avatarDialogOpen && (
          <div
            className="et-modal-backdrop"
            onClick={e => {
              if (e.target === e.currentTarget && !avatarBusy) setAvatarDialogOpen(false)
            }}
          >
            <section role="dialog" aria-modal="true" aria-label="设置头像" className="et-dialog et-avatar-dialog">
              <div className="et-dialog-header">
                <h3>设置头像</h3>
                <button
                  type="button"
                  className="et-circle-btn"
                  aria-label="关闭"
                  disabled={avatarBusy}
                  onClick={() => setAvatarDialogOpen(false)}
                >
                  <X size={18} />
                </button>
              </div>
              <div className="et-avatar-dialog-body">
                <AccountAvatar
                  avatarUrl={avatarUrl}
                  displayName={displayName}
                  className="et-appinfo-avatar-circle"
                />
                <p className="et-muted">
                  {hasCustomAvatar
                    ? '当前正在使用本地自定义头像，可重新选择图片或恢复为默认头像。'
                    : '选择一张本地图片作为自定义头像，或恢复为默认账号头像。'}
                </p>
                {avatarError && (
                  <p className="et-error" role="alert">
                    {avatarError}
                  </p>
                )}
              </div>
              <input
                ref={avatarFileRef}
                type="file"
                accept="image/png,image/jpeg,image/webp,image/gif"
                className="et-hidden"
                onChange={async e => {
                  const file = e.target.files?.[0]
                  e.target.value = ''
                  if (!file || !onSaveAvatar) return
                  setAvatarBusy(true)
                  setAvatarError('')
                  try {
                    const dataUrl = await prepareLocalAvatarDataUrl(file)
                    await onSaveAvatar(dataUrl)
                    setAvatarDialogOpen(false)
                  } catch (err) {
                    setAvatarError(err instanceof Error ? err.message : '头像保存失败')
                  } finally {
                    setAvatarBusy(false)
                  }
                }}
              />
              <div className="et-dialog-actions et-avatar-dialog-actions">
                <button
                  type="button"
                  className="et-dialog-cancel"
                  disabled={avatarBusy}
                  onClick={async () => {
                    if (!onSaveAvatar) {
                      setAvatarDialogOpen(false)
                      return
                    }
                    setAvatarBusy(true)
                    setAvatarError('')
                    try {
                      await onSaveAvatar('')
                      setAvatarDialogOpen(false)
                    } catch (err) {
                      setAvatarError(err instanceof Error ? err.message : '恢复默认头像失败')
                    } finally {
                      setAvatarBusy(false)
                    }
                  }}
                >
                  <RotateCcw size={15} />
                  <span>恢复默认</span>
                </button>
                <button
                  type="button"
                  className="et-dialog-confirm"
                  disabled={avatarBusy}
                  onClick={() => avatarFileRef.current?.click()}
                >
                  <Upload size={15} />
                  <span>{avatarBusy ? '处理中…' : '本地导入'}</span>
                </button>
              </div>
            </section>
          </div>
        )}
      </section>
    </div>
  )
}
