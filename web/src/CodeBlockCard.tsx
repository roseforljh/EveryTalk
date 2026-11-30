'use client'

import { useEffect, useMemo, useState } from 'react'
import { Check, ChevronDown, Copy, Play, Terminal } from 'lucide-react'
import { tokenizeCodeLine } from './syntax-highlight'

export interface FullscreenCodeRequest {
  language: string
  code: string
  preview: boolean
}

const PREVIEWABLE_LANGUAGES = new Set(['html', 'htm', 'svg', 'xml'])

/** 判断代码片段是否支持 HTML / SVG 实时渲染预览。 */
export function isPreviewableCode(language: string, code: string): boolean {
  const normalizedLang = (language || '').trim().toLowerCase()
  return (
    PREVIEWABLE_LANGUAGES.has(normalizedLang) &&
    (normalizedLang !== 'xml' || code.includes('<svg') || code.includes('<html'))
  )
}

const PREVIEW_HIDE_SCROLLBAR_STYLE =
  '*{scrollbar-width:none;-ms-overflow-style:none;}*::-webkit-scrollbar{width:0;height:0;display:none;}'

/** 构造沙盒预览文档，隔离样式与脚本权限、隐藏内部滚动条并匹配当前主题画布色。 */
export function buildCodePreviewSrcDoc(language: string, code: string, isLight = false): string {
  const lang = language.toLowerCase()
  if (lang === 'svg' || (lang === 'xml' && code.trimStart().startsWith('<svg'))) {
    const scheme = isLight ? 'light' : 'dark'
    const bg = isLight ? '#EBEBEB' : '#1F1F1F'
    return `<!doctype html><html><head><meta name="color-scheme" content="${scheme}"><style>${PREVIEW_HIDE_SCROLLBAR_STYLE}html,body{margin:0;padding:8px;box-sizing:border-box;width:100%;height:100%;display:grid;place-items:center;background:${bg};overflow:auto;}svg{max-width:100%;max-height:100%;display:block;}</style></head><body>${code}</body></html>`
  }
  const styleTag = `<style>${PREVIEW_HIDE_SCROLLBAR_STYLE}</style>`
  if (/<head[\s>]/i.test(code)) {
    return code.replace(/<head([\s>])/i, `<head$1${styleTag}`)
  }
  return `${styleTag}${code}`
}

/** 在浏览器新标签页直接打开 HTML 或 SVG 独立实时预览。 */
export function openCodePreviewInNewTab(language: string, code: string, isLight = false): void {
  if (typeof window === 'undefined') return
  const lang = (language || '').trim().toLowerCase()
  const isSvg = lang === 'svg' || (lang === 'xml' && code.trimStart().startsWith('<svg'))
  const content = isSvg ? code : buildCodePreviewSrcDoc(lang, code, isLight)
  const mime = isSvg ? 'image/svg+xml;charset=utf-8' : 'text/html;charset=utf-8'
  const blobUrl = URL.createObjectURL(new Blob([content], { type: mime }))
  window.open(blobUrl, '_blank', 'noopener,noreferrer')
  window.setTimeout(() => URL.revokeObjectURL(blobUrl), 60_000)
}

/**
 * 代码块卡片组件（1:1 对齐安卓端 CodeBlockCard.kt）。
 * 顶部仅保留大写语言标签 + 纯图标复制钮（可预览代码附带双格滑动代码/预览切换胶囊）；
 * 单击代码主体即可进入全屏查看。
 */
export function CodeBlockCard({
  language,
  code,
  isStreaming = false,
  onOpenFullscreen,
}: {
  language: string
  code: string
  isStreaming?: boolean
  onOpenFullscreen: (item: FullscreenCodeRequest) => void
}) {
  const normalizedLang = (language || 'code').trim().toLowerCase()
  const canPreview = isPreviewableCode(normalizedLang, code)
  const [previewMode, setPreviewMode] = useState(false)
  const [copiedCode, setCopiedCode] = useState(false)
  const [expanded, setExpanded] = useState(false)
  const [isLightTheme, setIsLightTheme] = useState(false)

  useEffect(() => {
    const syncTheme = () => {
      const attr = document.documentElement.dataset.theme
      const light =
        attr === 'light' ||
        (!attr && typeof window.matchMedia === 'function' && window.matchMedia('(prefers-color-scheme: light)').matches)
      setIsLightTheme(light)
    }
    syncTheme()
    const observer = new MutationObserver(syncTheme)
    observer.observe(document.documentElement, { attributes: true, attributeFilter: ['data-theme'] })
    return () => observer.disconnect()
  }, [])

  const lines = useMemo(() => code.split('\n'), [code])
  const isTall = lines.length > 22
  const visibleLines = useMemo(() => {
    if (expanded || !isTall) return lines
    return isStreaming ? lines.slice(-22) : lines.slice(0, 22)
  }, [expanded, isTall, isStreaming, lines])

  const handleCopy = async () => {
    try {
      await navigator.clipboard.writeText(code)
      setCopiedCode(true)
      window.setTimeout(() => setCopiedCode(false), 1500)
    } catch {
      /* 忽略剪贴板受限 */
    }
  }

  return (
    <div className="et-code-card">
      <div className="et-code-header">
        <span className="et-code-lang">{normalizedLang || 'CODE'}</span>
        <div className="et-code-actions">
          <button
            type="button"
            className="et-code-icon-btn"
            aria-label={copiedCode ? '已复制' : '复制代码'}
            title={copiedCode ? '已复制' : '复制代码'}
            onClick={() => void handleCopy()}
          >
            {copiedCode ? <Check size={17} /> : <Copy size={17} />}
          </button>

          {canPreview && (
            <div className="et-code-preview-switch" role="group" aria-label="代码与预览切换">
              <span
                className={`et-code-switch-thumb ${previewMode ? 'is-preview' : ''}`}
                aria-hidden="true"
              />
              <button
                type="button"
                className={`et-code-switch-btn ${!previewMode ? 'is-active' : ''}`}
                aria-label="代码"
                aria-pressed={!previewMode}
                title="查看源码"
                onClick={() => setPreviewMode(false)}
              >
                <Terminal size={15} />
              </button>
              <button
                type="button"
                className={`et-code-switch-btn ${previewMode ? 'is-active' : ''}`}
                aria-label="预览"
                aria-pressed={previewMode}
                title="实时预览"
                onClick={() => setPreviewMode(true)}
              >
                <Play size={15} />
              </button>
            </div>
          )}
        </div>
      </div>

      {previewMode && canPreview ? (
        <iframe
          title={`${normalizedLang} 预览`}
          className="et-code-preview-frame"
          sandbox=""
          srcDoc={buildCodePreviewSrcDoc(normalizedLang, code, isLightTheme)}
        />
      ) : (
        <div
          className={`et-code-body ${isTall && !expanded ? 'is-clamped' : ''}`}
          title="点击全屏查看代码"
          onClick={() => {
            if (!window.getSelection()?.toString()) {
              onOpenFullscreen({ language: normalizedLang || 'code', code, preview: false })
            }
          }}
        >
          <pre className="et-code-pre">
            <code>
              {visibleLines.map((line, idx) => {
                const tokens = tokenizeCodeLine(line, normalizedLang)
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
          {isTall && !expanded && (
            <div className="et-code-fade-footer">
              <button
                type="button"
                className="et-code-expand-btn"
                onClick={e => {
                  e.stopPropagation()
                  setExpanded(true)
                }}
              >
                <ChevronDown size={14} />
                <span>展开全部 {lines.length} 行</span>
              </button>
            </div>
          )}
          {isTall && expanded && (
            <div className="et-code-collapse-footer">
              <button
                type="button"
                className="et-code-expand-btn"
                onClick={e => {
                  e.stopPropagation()
                  setExpanded(false)
                }}
              >
                <ChevronDown size={14} className="is-rotated" />
                <span>收起代码</span>
              </button>
            </div>
          )}
        </div>
      )}
    </div>
  )
}
