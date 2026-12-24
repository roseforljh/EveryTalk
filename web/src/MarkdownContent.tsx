'use client'

import { Fragment, memo, useEffect, useMemo, useState, type ReactNode } from 'react'
import { Check, ChevronRight, Copy, ExternalLink, Image as ImageIcon } from 'lucide-react'
import { CodeBlockCard, type FullscreenCodeRequest } from './CodeBlockCard'
import { MessageFileText, messageFileParts } from './MessageFileLink'
import type { StoredRecord } from './types'

/** 公式库加载前或公式写错时的文字回退：把常见 LaTeX 符号换成可读字符。 */
const TEX_SYMBOLS: Record<string, string> = {
  alpha: 'α', beta: 'β', gamma: 'γ', delta: 'δ', epsilon: 'ε', varepsilon: 'ε',
  zeta: 'ζ', eta: 'η', theta: 'θ', iota: 'ι', kappa: 'κ', lambda: 'λ',
  mu: 'μ', nu: 'ν', xi: 'ξ', pi: 'π', rho: 'ρ', sigma: 'σ', tau: 'τ',
  upsilon: 'υ', phi: 'φ', varphi: 'φ', chi: 'χ', psi: 'ψ', omega: 'ω',
  Gamma: 'Γ', Delta: 'Δ', Theta: 'Θ', Lambda: 'Λ', Xi: 'Ξ', Pi: 'Π',
  Sigma: 'Σ', Phi: 'Φ', Psi: 'Ψ', Omega: 'Ω',
  infty: '∞', partial: '∂', nabla: '∇', sum: '∑', prod: '∏', int: '∫',
  pm: '±', mp: '∓', times: '×', div: '÷', cdot: '·', approx: '≈',
  neq: '≠', leq: '≤', le: '≤', geq: '≥', ge: '≥', equiv: '≡',
  to: '→', rightarrow: '→', leftarrow: '←', Rightarrow: '⇒', Leftarrow: '⇐',
  leftrightarrow: '↔', in: '∈', notin: '∉', subset: '⊂', subseteq: '⊆',
  cup: '∪', cap: '∩', forall: '∀', exists: '∃', neg: '¬', land: '∧', lor: '∨',
  degree: '°', ldots: '…', cdots: '⋯', sqrt: '√',
}

function formatTeXPreview(raw: string): string {
  return raw
    .replace(/\\frac\{([^{}]+)\}\{([^{}]+)\}/g, '($1)/($2)')
    .replace(/\\sqrt\{([^{}]+)\}/g, '√($1)')
    .replace(/\\(?:text|mathrm|mathbf|mathit)\{([^{}]+)\}/g, '$1')
    .replace(/\\([a-zA-Z]+)/g, (_, cmd: string) => TEX_SYMBOLS[cmd] ?? cmd)
    .replace(/[{}]/g, '')
    .trim()
}

let katexModule: typeof import('katex').default | undefined
/** 公式库只在真正遇到公式时下载；输出浏览器原生 MathML，不需要额外字体和样式。 */
const loadKatex = () => import('katex').then(module => (katexModule = module.default))

/** trust 关闭、限制宏展开；KaTeX 会转义输入，生成内容不能注入 HTML。 */
const MathView = memo(function MathView({ tex, block = false }: { tex: string; block?: boolean }) {
  const [katex, setKatex] = useState(() => katexModule)
  useEffect(() => {
    if (katex) return
    let alive = true
    void loadKatex().then(value => alive && setKatex(() => value)).catch(() => undefined)
    return () => { alive = false }
  }, [katex])
  const html = useMemo(() => {
    if (!katex) return ''
    try {
      return katex.renderToString(tex, { output: 'mathml', displayMode: block, throwOnError: true, strict: 'ignore', trust: false, maxExpand: 200 })
    } catch {
      return ''
    }
  }, [katex, tex, block])
  const Tag = block ? 'div' : 'span'
  const className = block ? 'et-md-math-block' : 'et-md-inline-math'
  return html
    ? <Tag className={`${className} is-rendered`} title={tex} dangerouslySetInnerHTML={{ __html: html }} />
    : <Tag className={className} title={tex}>{formatTeXPreview(tex)}</Tag>
})

/** 外部图片点击后才加载：回复内容不可信，自动加载会把访问地址和参数泄露给第三方。 */
function ExternalImage({ src, alt }: { src: string; alt: string }) {
  const [state, setState] = useState<'idle' | 'shown' | 'failed'>('idle')
  // eslint-disable-next-line @next/next/no-img-element
  if (state === 'shown') return <a href={src} target="_blank" rel="noreferrer"><img className="et-md-image" src={src} alt={alt} loading="lazy" referrerPolicy="no-referrer" onError={() => setState('failed')} /></a>
  if (state === 'failed') return <a href={src} target="_blank" rel="noreferrer" className="et-md-link"><span>{alt || '图片'}（加载失败，点击打开）</span></a>
  return (
    <button type="button" className="et-md-image-btn" title={src} onClick={() => setState('shown')}>
      <ImageIcon size={14} />
      <span>显示图片{alt ? `：${alt}` : ''}</span>
    </button>
  )
}

interface MdListItem { text: string; checked?: boolean; children: MdBlock[] }
type MdBlock =
  | { kind: 'heading'; level: number; text: string }
  | { kind: 'code'; language: string; code: string }
  | { kind: 'math'; content: string }
  | { kind: 'hr' }
  | { kind: 'blockquote'; lines: string[] }
  | { kind: 'list'; ordered: boolean; start: number; items: MdListItem[] }
  | { kind: 'table'; headers: string[]; rows: string[][] }
  | { kind: 'details'; summary: string; body: string }
  | { kind: 'paragraph'; text: string }

const LIST_MARKER = /^(\s*)(?:([-*+])|(\d{1,9})[.)])(\s+)(.*)$/
const indentOf = (line: string): number => /^\s*/.exec(line)![0].replace(/\t/g, '    ').length

export function parseMarkdownBlocks(raw: string): MdBlock[] {
  const lines = raw.replace(/\r\n/g, '\n').split('\n')
  const blocks: MdBlock[] = []
  let i = 0

  while (i < lines.length) {
    const line = lines[i]
    const trimmed = line.trim()

    if (!trimmed) {
      i++
      continue
    }

    // 1. 围栏代码块（流式未闭合时同样渲染成代码卡片）
    const fenceMatch = /^(`{3,}|~{3,})(.*)$/.exec(trimmed)
    if (fenceMatch) {
      const marker = fenceMatch[1]
      const fenceChar = marker[0]
      const fenceLen = marker.length
      const lang = fenceMatch[2].trim()
      const codeLines: string[] = []
      i++
      while (i < lines.length) {
        const currentTrim = lines[i].trim()
        if (
          currentTrim.startsWith(fenceChar.repeat(fenceLen)) &&
          new RegExp(`^${fenceChar}{${fenceLen},}\\s*$`).test(currentTrim)
        ) {
          i++
          break
        }
        codeLines.push(lines[i])
        i++
      }
      blocks.push({ kind: 'code', language: lang || 'code', code: codeLines.join('\n') })
      continue
    }

    // 2. 块级公式 $$...$$ 或 \[...\]
    if (trimmed.startsWith('$$') || trimmed.startsWith('\\[')) {
      const closeMarker = trimmed.startsWith('$$') ? '$$' : '\\]'
      const openLen = 2
      if (trimmed.length > openLen && trimmed.endsWith(closeMarker) && trimmed.indexOf(closeMarker, openLen) === trimmed.length - openLen) {
        blocks.push({ kind: 'math', content: trimmed.slice(openLen, -openLen).trim() })
        i++
        continue
      }
      const mathLines: string[] = [trimmed.slice(openLen)]
      i++
      while (i < lines.length) {
        const cur = lines[i].trim()
        const endIdx = cur.indexOf(closeMarker)
        if (endIdx >= 0) {
          mathLines.push(cur.slice(0, endIdx))
          i++
          break
        }
        mathLines.push(lines[i])
        i++
      }
      blocks.push({ kind: 'math', content: mathLines.join('\n').trim() })
      continue
    }

    // 3. <details><summary>...</summary>...</details> 折叠块
    if (/^<details(?:\s|>)/i.test(trimmed)) {
      const chunk: string[] = [line]
      i++
      while (i < lines.length && !/<\/details>/i.test(lines[i - 1])) {
        chunk.push(lines[i])
        i++
      }
      const joined = chunk.join('\n')
      const summaryMatch = /<summary[^>]*>([\s\S]*?)<\/summary>/i.exec(joined)
      const summary = summaryMatch ? summaryMatch[1].replace(/<[^>]+>/g, '').trim() : '展开详情'
      const body = joined
        .replace(/^[\s\S]*?<summary[^>]*>[\s\S]*?<\/summary>/i, '')
        // 没有摘要或流式还没写完时也必须去掉开头标签，否则正文会再次解析成折叠块并无限嵌套。
        .replace(/^\s*<details[^>]*>?/i, '')
        .replace(/^\s*<summary[^>]*>?/i, '')
        .replace(/<\/details>\s*$/i, '')
        .trim()
      blocks.push({ kind: 'details', summary, body })
      continue
    }

    // 4. 分割线
    if (/^(?:---+|\*\*\*+|___+)\s*$/.test(trimmed)) {
      blocks.push({ kind: 'hr' })
      i++
      continue
    }

    // 5. 标题 H1~H6
    const headingMatch = /^(#{1,6})\s+(.+)$/.exec(trimmed)
    if (headingMatch) {
      blocks.push({ kind: 'heading', level: headingMatch[1].length, text: headingMatch[2].trim() })
      i++
      continue
    }

    // 6. GFM 表格
    if (trimmed.includes('|') && i + 1 < lines.length && /^\s*\|?(?:\s*:?-{2,}:?\s*\|)+\s*:?-{2,}:?\s*\|?\s*$/.test(lines[i + 1])) {
      const splitRow = (row: string) =>
        row
          .trim()
          .replace(/^\|/, '')
          .replace(/\|$/, '')
          .split('|')
          .map(cell => cell.trim())
      const headers = splitRow(line)
      i += 2
      const rows: string[][] = []
      while (i < lines.length && lines[i].trim().includes('|') && lines[i].trim() !== '') {
        rows.push(splitRow(lines[i]))
        i++
      }
      blocks.push({ kind: 'table', headers, rows })
      continue
    }

    // 7. 引用块
    if (/^\s*>\s?/.test(line)) {
      const quoteLines: string[] = []
      while (i < lines.length && /^\s*>\s?/.test(lines[i])) {
        quoteLines.push(lines[i].replace(/^\s*>\s?/, ''))
        i++
      }
      blocks.push({ kind: 'blockquote', lines: quoteLines })
      continue
    }

    // 8. 列表：条目之间允许空行，缩进内容（子列表、代码块、段落）归属上一条目并递归解析
    const first = LIST_MARKER.exec(line)
    if (first) {
      const ordered = first[3] !== undefined
      const baseIndent = indentOf(line)
      const items: MdListItem[] = []
      while (i < lines.length) {
        const m = LIST_MARKER.exec(lines[i])
        if (!m || (m[3] !== undefined) !== ordered || indentOf(lines[i]) > baseIndent + 1 || indentOf(lines[i]) < baseIndent - 1) break
        let text = m[5]
        let checked: boolean | undefined
        const task = /^\[( |x|X)\]\s+(.*)$/.exec(text)
        if (task) {
          checked = task[1].toLowerCase() === 'x'
          text = task[2]
        }
        i++
        const body: string[] = []
        while (i < lines.length) {
          const next = lines[i]
          if (!next.trim()) {
            // 空行只有在后面仍是本条目的缩进内容时才属于条目。
            let ahead = i + 1
            while (ahead < lines.length && !lines[ahead].trim()) ahead++
            if (ahead >= lines.length || indentOf(lines[ahead]) < baseIndent + 2) break
            body.push('')
            i++
            continue
          }
          if (indentOf(next) >= baseIndent + 2) body.push(next)
          else if (body.length === 0 && !startsBlock(next)) text += `\n${next.trim()}`
          else break
          i++
        }
        const filled = body.filter(item => item.trim())
        const strip = filled.length ? Math.min(...filled.map(indentOf)) : 0
        const children = filled.length ? parseMarkdownBlocks(body.map(item => item.replace(/\t/g, '    ').slice(strip)).join('\n')) : []
        // 紧跟在条目文字后的缩进文字是同一段的续行。
        if (body[0]?.trim() && children[0]?.kind === 'paragraph') text += `\n${(children.shift() as { text: string }).text}`
        items.push({ text, checked, children })
        // 条目间的空行：后面还是同类条目就继续，否则列表结束。
        let ahead = i
        while (ahead < lines.length && !lines[ahead].trim()) ahead++
        if (ahead < lines.length && LIST_MARKER.test(lines[ahead])) i = ahead
      }
      blocks.push({ kind: 'list', ordered, start: ordered ? Number(first[3]) : 1, items })
      continue
    }

    // 9. 普通段落（合并连续普通文本行）
    const paraLines: string[] = [line]
    i++
    while (i < lines.length) {
      const next = lines[i]
      if (!next.trim() || startsBlock(next)) break
      paraLines.push(next)
      i++
    }
    blocks.push({ kind: 'paragraph', text: paraLines.join('\n') })
  }

  return blocks
}

/** 这一行是否开始新的块；段落与列表续行遇到它就结束。 */
function startsBlock(line: string): boolean {
  const trimmed = line.trim()
  return /^(`{3,}|~{3,})/.test(trimmed) || /^(#{1,6})\s+/.test(trimmed) || /^(?:---+|\*\*\*+|___+)\s*$/.test(trimmed) || trimmed.startsWith('>') ||
    LIST_MARKER.test(line) || trimmed.startsWith('$$') || trimmed.startsWith('\\[') || /^<details(?:\s|>)/i.test(trimmed)
}

function isSafeExternalHref(url: string): boolean {
  try {
    const parsed = new URL(url)
    return parsed.protocol === 'http:' || parsed.protocol === 'https:' || parsed.protocol === 'mailto:'
  } catch {
    return false
  }
}

// 默认值必须是固定引用，否则每次渲染都会让下面的 memo 失效。
const NO_ATTACHMENTS: StoredRecord[] = []
const NO_FILE = (): ReactNode => null
const NO_FULLSCREEN = (): void => undefined

/** 渲染行内 Markdown：粗体、斜体、删除线、行内代码、行内公式、链接与内联文件附件；流式输出时已完成的段落不重复解析。 */
const InlineMarkdown = memo(function InlineMarkdown({
  text,
  attachments,
  renderFile,
}: {
  text: string
  attachments: StoredRecord[]
  renderFile: (attachment: StoredRecord, label?: string) => ReactNode
}) {
  // 先识别消息体绑定的内联文件附件，纯文本片段再进行行内 Markdown 解析
  const fileParts = messageFileParts(text, attachments)

  const renderInlineTokens = (source: string, keyPrefix: string): ReactNode[] => {
    const pattern =
      /(`[^`\n]+`|\$\$[^$\n]+?\$\$|\$(?![\s$])(?:[^$\n]*?[^\s$\\])\$(?!\d)|!\[[^\]\n]*\]\([^)\s]+\)|\\\([^)\n]+?\\\)|\*\*\*[^*\n]+?\*\*\*|\*\*[^*\n]+?\*\*|__[^_\n]+?__|~~[^~\n]+?~~|\*[^*\n]+?\*|\[[^\]\n]+\]\([^)\s]+\)|https?:\/\/[^\s<>()]+)/g
    const nodes: ReactNode[] = []
    let lastIndex = 0

    for (const match of source.matchAll(pattern)) {
      const start = match.index ?? 0
      if (start > lastIndex) {
        nodes.push(source.slice(lastIndex, start))
      }
      const token = match[0]
      const key = `${keyPrefix}:${start}`

      if (token.startsWith('`') && token.endsWith('`')) {
        nodes.push(
          <code key={key} className="et-md-inline-code">
            {token.slice(1, -1)}
          </code>
        )
      } else if ((token.startsWith('$') && token.endsWith('$')) || (token.startsWith('\\(') && token.endsWith('\\)'))) {
        const inner = token.startsWith('\\(') ? token.slice(2, -2) : token.replace(/^\$+|\$+$/g, '')
        nodes.push(
          <MathView key={key} tex={inner} />
        )
      } else if (token.startsWith('![')) {
        const m = /^!\[([^\]]*)\]\(([^)]+)\)$/.exec(token)
        nodes.push(m && /^https:/i.test(m[2]) && isSafeExternalHref(m[2]) ? <ExternalImage key={key} src={m[2]} alt={m[1]} /> : token)
      } else if (token.startsWith('***') && token.endsWith('***')) {
        nodes.push(
          <strong key={key}>
            <em>{renderInlineTokens(token.slice(3, -3), `${key}:bi`)}</em>
          </strong>
        )
      } else if ((token.startsWith('**') && token.endsWith('**')) || (token.startsWith('__') && token.endsWith('__'))) {
        nodes.push(<strong key={key}>{renderInlineTokens(token.slice(2, -2), `${key}:b`)}</strong>)
      } else if (token.startsWith('~~') && token.endsWith('~~')) {
        nodes.push(<del key={key}>{renderInlineTokens(token.slice(2, -2), `${key}:s`)}</del>)
      } else if (token.startsWith('*') && token.endsWith('*')) {
        nodes.push(<em key={key}>{renderInlineTokens(token.slice(1, -1), `${key}:i`)}</em>)
      } else if (token.startsWith('[')) {
        const m = /^\[([^\]]+)\]\(([^)]+)\)$/.exec(token)
        if (m && isSafeExternalHref(m[2])) {
          nodes.push(
            <a key={key} href={m[2]} target="_blank" rel="noreferrer" className="et-md-link">
              <span>{m[1]}</span>
              <ExternalLink size={11} className="et-md-link-icon" aria-hidden="true" />
            </a>
          )
        } else {
          nodes.push(token)
        }
      } else if (/^https?:\/\//.test(token) && isSafeExternalHref(token)) {
        nodes.push(
          <a key={key} href={token} target="_blank" rel="noreferrer" className="et-md-link">
            <span>{token}</span>
          </a>
        )
      } else {
        nodes.push(token)
      }
      lastIndex = start + token.length
    }

    if (lastIndex < source.length) {
      nodes.push(source.slice(lastIndex))
    }
    return nodes
  }

  return (
    <>
      {fileParts.map((part, idx) =>
        part.attachment ? (
          <Fragment key={`f:${idx}`}>{renderFile(part.attachment, part.text)}</Fragment>
        ) : (
          <Fragment key={`t:${idx}`}>{renderInlineTokens(part.text, `p${idx}`)}</Fragment>
        )
      )}
    </>
  )
})

function MarkdownTableBlock({
  headers,
  rows,
  attachments,
  renderFile,
}: {
  headers: string[]
  rows: string[][]
  attachments: StoredRecord[]
  renderFile: (attachment: StoredRecord, label?: string) => ReactNode
}) {
  const [copiedCsv, setCopiedCsv] = useState(false)

  const copyCsv = async () => {
    const csvCell = (val: string) => `"${val.replace(/"/g, '""')}"`
    const csv = [headers.map(csvCell).join(','), ...rows.map(r => headers.map((_, i) => csvCell(r[i] ?? '')).join(','))].join('\n')
    try {
      await navigator.clipboard.writeText(csv)
      setCopiedCsv(true)
      window.setTimeout(() => setCopiedCsv(false), 1500)
    } catch {
      /* 忽略剪贴板受限 */
    }
  }

  return (
    <div className="et-md-table-wrap">
      <div className="et-md-table-toolbar">
        <span className="et-md-table-meta">{rows.length} 行 × {headers.length} 列</span>
        <button type="button" className="et-code-capsule" onClick={() => void copyCsv()}>
          {copiedCsv ? <Check size={11} /> : <Copy size={11} />}
          <span>{copiedCsv ? '已复制 CSV' : '复制表格 CSV'}</span>
        </button>
      </div>
      <div className="et-md-table-scroll">
        <table className="et-md-table">
          <thead>
            <tr>
              {headers.map((h, i) => (
                <th key={i}>
                  <InlineMarkdown text={h} attachments={attachments} renderFile={renderFile} />
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {rows.map((row, rIdx) => (
              <tr key={rIdx}>
                {headers.map((_, cIdx) => (
                  <td key={cIdx}>
                    <InlineMarkdown text={row[cIdx] ?? ''} attachments={attachments} renderFile={renderFile} />
                  </td>
                ))}
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  )
}

function MarkdownDetails({
  summary,
  body,
  attachments,
  renderFile,
  onOpenFullscreen,
}: {
  summary: string
  body: string
  attachments: StoredRecord[]
  renderFile: (attachment: StoredRecord, label?: string) => ReactNode
  onOpenFullscreen: (item: FullscreenCodeRequest) => void
}) {
  const [open, setOpen] = useState(false)
  return (
    <div className="et-md-details">
      <button type="button" className="et-md-details-summary" onClick={() => setOpen(prev => !prev)}>
        <ChevronRight size={15} className={`et-md-details-chevron ${open ? 'is-open' : ''}`} />
        <span>{summary}</span>
      </button>
      <div className={`et-collapsible-block ${open ? 'is-open' : ''}`}>
        <div className="et-collapsible-inner">
          <div className="et-md-details-body">
            <MarkdownContent
              text={body}
              attachments={attachments}
              renderFile={renderFile}
              onOpenFullscreen={onOpenFullscreen}
            />
          </div>
        </div>
      </div>
    </div>
  )
}

/**
 * AI 与用户消息富文本 Markdown 渲染组件（对齐安卓端 ChatMarkdownTextStyle.kt 与 UnifiedMarkdownRenderer）。
 * 使用 React.memo 与块解析缓存避免输入框打字或秒表刷新时重复解析全部历史消息。
 */
export const MarkdownContent = memo(function MarkdownContent({
  text,
  attachments = NO_ATTACHMENTS,
  renderFile = NO_FILE,
  isStreaming = false,
  onOpenFullscreen,
}: {
  text: string
  attachments?: StoredRecord[]
  renderFile?: (attachment: StoredRecord, label?: string) => ReactNode
  isStreaming?: boolean
  onOpenFullscreen?: (item: FullscreenCodeRequest) => void
}) {
  const blocks = useMemo(() => parseMarkdownBlocks(text), [text])
  return (
    <div className="et-markdown">
      <MarkdownBlocks blocks={blocks} level={0} attachments={attachments} renderFile={renderFile} isStreaming={isStreaming} openFullscreen={onOpenFullscreen ?? NO_FULLSCREEN} />
    </div>
  )
})

/** 渲染一组块；列表条目里的子内容递归使用，level 只影响圆点样式。 */
function MarkdownBlocks({ blocks, level, attachments, renderFile, isStreaming, openFullscreen }: {
  blocks: MdBlock[]
  level: number
  attachments: StoredRecord[]
  renderFile: (attachment: StoredRecord, label?: string) => ReactNode
  isStreaming: boolean
  openFullscreen: (item: FullscreenCodeRequest) => void
}) {
  return (
    <>
      {blocks.map((block, idx) => {
        switch (block.kind) {
          case 'code':
            return (
              <CodeBlockCard
                key={`code-${idx}`}
                language={block.language}
                code={block.code}
                isStreaming={isStreaming && idx === blocks.length - 1}
                onOpenFullscreen={openFullscreen}
              />
            )
          case 'math':
            return (
              <MathView key={`math-${idx}`} tex={block.content} block />
            )
          case 'heading': {
            const Tag = (`h${Math.min(6, Math.max(1, block.level))}` as 'h1' | 'h2' | 'h3' | 'h4' | 'h5' | 'h6')
            return (
              <Tag key={`h-${idx}`} className={`et-md-heading et-md-h${block.level}`}>
                <InlineMarkdown text={block.text} attachments={attachments} renderFile={renderFile} />
              </Tag>
            )
          }
          case 'hr':
            return <hr key={`hr-${idx}`} className="et-md-hr" />
          case 'blockquote':
            return (
              <blockquote key={`bq-${idx}`} className="et-md-quote">
                {block.lines.map((l, li) => (
                  <p key={li}>
                    <InlineMarkdown text={l} attachments={attachments} renderFile={renderFile} />
                  </p>
                ))}
              </blockquote>
            )
          case 'list':
            return (
              <ul key={`list-${idx}`} className={`et-md-list ${block.ordered ? 'is-ordered' : ''}`}>
                {block.items.map((item, li) => {
                  const markerClass = level % 3 === 0 ? 'is-filled' : level % 3 === 1 ? 'is-hollow' : 'is-triangle'
                  return (
                    <li key={li} className="et-md-list-item">
                      {block.ordered ? (
                        <span className="et-md-list-num">{block.start + li}.</span>
                      ) : item.checked !== undefined ? (
                        <span className={`et-md-task-box ${item.checked ? 'is-checked' : ''}`}>
                          {item.checked && <Check size={11} />}
                        </span>
                      ) : (
                        <span className={`et-md-list-bullet ${markerClass}`} aria-hidden="true" />
                      )}
                      <div className="et-md-list-text">
                        <InlineMarkdown text={item.text} attachments={attachments} renderFile={renderFile} />
                        {item.children.length > 0 && (
                          <div className="et-md-list-children">
                            <MarkdownBlocks blocks={item.children} level={level + 1} attachments={attachments} renderFile={renderFile} isStreaming={isStreaming && idx === blocks.length - 1 && li === block.items.length - 1} openFullscreen={openFullscreen} />
                          </div>
                        )}
                      </div>
                    </li>
                  )
                })}
              </ul>
            )
          case 'table':
            return (
              <MarkdownTableBlock
                key={`tbl-${idx}`}
                headers={block.headers}
                rows={block.rows}
                attachments={attachments}
                renderFile={renderFile}
              />
            )
          case 'details':
            return (
              <MarkdownDetails
                key={`det-${idx}`}
                summary={block.summary}
                body={block.body}
                attachments={attachments}
                renderFile={renderFile}
                onOpenFullscreen={openFullscreen}
              />
            )
          case 'paragraph':
            return (
              <p key={`p-${idx}`} className="et-md-paragraph">
                <InlineMarkdown text={block.text} attachments={attachments} renderFile={renderFile} />
              </p>
            )
        }
      })}
    </>
  )
}

/** 渲染可能含内联文件与 Markdown 的消息（用于普通文件、纯文本或报错回退）。 */
export function PlainOrFileText({
  text,
  attachments,
  renderFile,
}: {
  text: string
  attachments: StoredRecord[]
  renderFile: (attachment: StoredRecord, label?: string) => ReactNode
}) {
  const parts = messageFileParts(text, attachments)
  return <MessageFileText parts={parts} renderFile={renderFile} />
}
