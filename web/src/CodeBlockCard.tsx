'use client'

import { memo, useEffect, useMemo, useRef, useState } from 'react'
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

/**
 * 在浏览器新标签页打开 HTML 或 SVG 独立实时预览。
 * blob 页面与本站同源，代码必须再套一层无 allow-same-origin 的沙盒，不能让生成内容读到登录令牌和本地数据库。
 */
export function openCodePreviewInNewTab(language: string, code: string, isLight = false): void {
  if (typeof window === 'undefined') return
  const lang = (language || '').trim().toLowerCase()
  const blobUrl = URL.createObjectURL(new Blob([buildSandboxedPreviewPage(lang, code, isLight)], { type: 'text/html;charset=utf-8' }))
  window.open(blobUrl, '_blank', 'noopener,noreferrer')
  window.setTimeout(() => URL.revokeObjectURL(blobUrl), 60_000)
}

/** 卡片内预览：沙盒没有同源权限，只能由内容自己上报高度，父页面按来源窗口核对。 */
function buildInlinePreviewDoc(language: string, code: string, isLight: boolean): string {
  return `${buildCodePreviewSrcDoc(language, code, isLight)}<script>(()=>{const send=()=>parent.postMessage({everytalkPreviewHeight:Math.max(document.documentElement.offsetHeight,document.body?document.body.scrollHeight:0)},'*');new ResizeObserver(send).observe(document.documentElement);addEventListener('load',send);send()})()</script>`
}

/** 新标签页外壳：预览内容只存在于沙盒 iframe 的 srcdoc 中，拿到的是独立的空来源。 */
export function buildSandboxedPreviewPage(language: string, code: string, isLight = false): string {
  const srcDoc = buildCodePreviewSrcDoc(language, code, isLight).replace(/&/g, '&amp;').replace(/"/g, '&quot;')
  return `<!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>EveryTalk 预览</title><style>html,body,iframe{margin:0;width:100%;height:100%;border:0;display:block}</style></head><body><iframe sandbox="allow-scripts" srcdoc="${srcDoc}"></iframe></body></html>`
}

/**
 * 代码块卡片组件（1:1 对齐安卓端 CodeBlockCard.kt）。
 * 顶部仅保留大写语言标签 + 纯图标复制钮（可预览代码附带双格滑动代码/预览切换胶囊）；
 * 单击代码主体即可进入全屏查看。
 */
export const CodeBlockCard = memo(function CodeBlockCard({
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
  const previewFrame = useRef<HTMLIFrameElement>(null)
  const [previewHeight, setPreviewHeight] = useState(280)
  const previewing = previewMode && canPreview
  const previewDoc = useMemo(() => (previewing ? buildInlinePreviewDoc(normalizedLang, code, isLightTheme) : ''), [previewing, normalizedLang, code, isLightTheme])
  useEffect(() => {
    if (!previewing) return
    const onMessage = (event: MessageEvent) => {
      if (event.source !== previewFrame.current?.contentWindow) return
      const height = Number((event.data as { everytalkPreviewHeight?: unknown } | null)?.everytalkPreviewHeight)
      // 与安卓 CodeBlockCard 相同的 160–450 范围；忽略 2px 内的抖动，避免高度互相触发。
      if (Number.isFinite(height)) setPreviewHeight(old => { const next = Math.min(450, Math.max(160, Math.ceil(height))); return Math.abs(next - old) > 2 ? next : old })
    }
    window.addEventListener('message', onMessage)
    return () => window.removeEventListener('message', onMessage)
  }, [previewing])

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

      {previewing ? (
        <iframe
          ref={previewFrame}
          title={`${normalizedLang} 预览`}
          className="et-code-preview-frame"
          style={{ height: previewHeight }}
          sandbox="allow-scripts"
          srcDoc={previewDoc}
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
})
