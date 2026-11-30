'use client'

/**
 * 主题与强调色管理器（对齐安卓端 AppThemeController 与 AccentPalette.kt）。
 * 支持跟随系统/深色/浅色模式，以及 10 种与安卓端完全一致的强调色配置。
 */

export type ThemeMode = 'system' | 'light' | 'dark'

export type AccentColorId =
  | 'default'
  | 'blue'
  | 'cyan'
  | 'green'
  | 'lime'
  | 'yellow'
  | 'orange'
  | 'pink'
  | 'magenta'
  | 'purple'
  | 'black'

export interface AccentColorSpec {
  id: AccentColorId
  label: string
  swatch: string
  isTinted: boolean
  lightBubble?: string
  darkBubble?: string
}

export const ACCENT_COLORS: AccentColorSpec[] = [
  { id: 'blue', label: '蓝色', swatch: '#3566F0', isTinted: true, lightBubble: '#EDF3FE', darkBubble: '#020562' },
  { id: 'cyan', label: '青色', swatch: '#00B1FF', isTinted: true, lightBubble: '#EBF7FE', darkBubble: '#032837' },
  { id: 'green', label: '绿色', swatch: '#04BB9F', isTinted: true, lightBubble: '#D7FFF5', darkBubble: '#032A23' },
  { id: 'lime', label: '青柠绿', swatch: '#B6D80B', isTinted: true, lightBubble: '#EFFED0', darkBubble: '#232D02' },
  { id: 'yellow', label: '黄色', swatch: '#FFCC38', isTinted: true, lightBubble: '#FFF7E2', darkBubble: '#C27B13' },
  { id: 'orange', label: '橙色', swatch: '#FF8066', isTinted: true, lightBubble: '#FFF2F0', darkBubble: '#550208' },
  { id: 'pink', label: '粉色', swatch: '#FA70AB', isTinted: true, lightBubble: '#FFF1F5', darkBubble: '#470126' },
  { id: 'magenta', label: '洋红色', swatch: '#DD6ADC', isTinted: true, lightBubble: '#FEF0FC', darkBubble: '#3F023C' },
  { id: 'purple', label: '紫色', swatch: '#A25BFF', isTinted: true, lightBubble: '#F6F1FE', darkBubble: '#2E0350' },
  { id: 'black', label: '黑色', swatch: '#000000', isTinted: false },
]

export const THEME_STORAGE_KEY = 'everytalk-theme'
export const ACCENT_STORAGE_KEY = 'everytalk-accent'

/** 读取本地保存的主题模式，非法值回落到跟随系统。 */
export function readStoredThemeMode(): ThemeMode {
  if (typeof window === 'undefined') return 'system'
  try {
    const saved = localStorage.getItem(THEME_STORAGE_KEY)
    if (saved === 'light' || saved === 'dark' || saved === 'system') return saved
  } catch {
    /* 忽略受限存储 */
  }
  return 'system'
}

/** 读取本地保存的强调色标识，非法值回落到默认。 */
export function readStoredAccentColor(): AccentColorId {
  if (typeof window === 'undefined') return 'default'
  try {
    const saved = localStorage.getItem(ACCENT_STORAGE_KEY)
    if (saved === 'default' || ACCENT_COLORS.some(item => item.id === saved)) {
      return saved as AccentColorId
    }
  } catch {
    /* 忽略受限存储 */
  }
  return 'default'
}

/** 判断当前生效是否为浅色模式。 */
export function resolveIsLightTheme(mode: ThemeMode): boolean {
  if (mode === 'light') return true
  if (mode === 'dark') return false
  if (typeof window === 'undefined') return false
  return window.matchMedia?.('(prefers-color-scheme: light)').matches ?? false
}

/** 计算十六进制颜色的相对亮度，用于判断按钮前景色应取纯黑还是纯白。 */
function hexLuminance(hex: string): number {
  const clean = hex.replace('#', '')
  if (clean.length !== 6) return 0
  const channels = [0, 2, 4].map(offset => {
    const c = parseInt(clean.slice(offset, offset + 2), 16) / 255
    return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4
  })
  return 0.2126 * channels[0] + 0.7152 * channels[1] + 0.0722 * channels[2]
}

/** 将主题模式与强调色同步应用到根节点并持久化。 */
export function applyThemeAndAccent(mode: ThemeMode, accentId: AccentColorId): void {
  if (typeof document === 'undefined') return
  const isLight = resolveIsLightTheme(mode)
  const root = document.documentElement
  root.dataset.theme = isLight ? 'light' : 'dark'
  root.dataset.accent = accentId

  const spec = ACCENT_COLORS.find(item => item.id === accentId)
  if (spec && spec.isTinted) {
    const bubble = isLight ? spec.lightBubble : spec.darkBubble
    const sendFg = hexLuminance(spec.swatch) > 0.5 ? '#000000' : '#FFFFFF'
    if (bubble) root.style.setProperty('--et-user-bubble-bg', bubble)
    root.style.setProperty('--et-send-bg', spec.swatch)
    root.style.setProperty('--et-send-fg', sendFg)
  } else {
    root.style.removeProperty('--et-user-bubble-bg')
    root.style.removeProperty('--et-send-bg')
    root.style.removeProperty('--et-send-fg')
  }
}

/** 持久化并应用主题模式。 */
export function setThemeModePreference(mode: ThemeMode, accentId?: AccentColorId): void {
  try {
    localStorage.setItem(THEME_STORAGE_KEY, mode)
    window.dispatchEvent(new Event('storage'))
  } catch {
    /* 忽略受限存储 */
  }
  applyThemeAndAccent(mode, accentId ?? readStoredAccentColor())
}

/** 持久化并应用强调色。 */
export function setAccentColorPreference(accentId: AccentColorId, mode?: ThemeMode): void {
  try {
    localStorage.setItem(ACCENT_STORAGE_KEY, accentId)
    window.dispatchEvent(new Event('storage'))
  } catch {
    /* 忽略受限存储 */
  }
  applyThemeAndAccent(mode ?? readStoredThemeMode(), accentId)
}
