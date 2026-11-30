'use client'

import { Fragment, memo, useMemo, useState, type ReactNode } from 'react'
import { Check, ChevronRight, Copy, ExternalLink } from 'lucide-react'
import { CodeBlockCard, type FullscreenCodeRequest } from './CodeBlockCard'
import { MessageFileText, messageFileParts } from './MessageFileLink'
import type { StoredRecord } from './types'

/**
 * 轻量数学公式文本格式化器：将常见 LaTeX 符号与上下标转成清晰易读的数学排印。
 * 无外部运行时依赖，确保安全可控。
 */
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

type MdBlock =
  | { kind: 'heading'; level: number; text: string }
  | { kind: 'code'; language: string; code: string }
  | { kind: 'math'; content: string }
  | { kind: 'hr' }
  | { kind: 'blockquote'; lines: string[] }
  | { kind: 'list'; ordered: boolean; items: Array<{ level: number; text: string; checked?: boolean }> }
  | { kind: 'table'; headers: string[]; rows: string[][] }
  | { kind: 'details'; summary: string; body: string }
  | { kind: 'paragraph'; text: string }

function parseMarkdownBlocks(raw: string): MdBlock[] {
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

    // 8. 无序或有序列表（支持嵌套缩进与任务列表）
    const ulMatch = /^(\s*)([-*+])\s+(.*)$/.exec(line)
    const olMatch = /^(\s*)(\d+)[.)]\s+(.*)$/.exec(line)
    if (ulMatch || olMatch) {
      const ordered = Boolean(olMatch)
      const items: Array<{ level: number; text: string; checked?: boolean }> = []
      while (i < lines.length) {
        const m = ordered
          ? /^(\s*)(\d+)[.)]\s+(.*)$/.exec(lines[i])
          : /^(\s*)([-*+])\s+(.*)$/.exec(lines[i])
        if (!m) break
        const indent = m[1].replace(/\t/g, '  ').length
        const level = Math.floor(indent / 2)
        let text = m[3]
        let checked: boolean | undefined
        const taskMatch = /^\[( |x|X)\]\s+(.*)$/.exec(text)
        if (taskMatch) {
          checked = taskMatch[1].toLowerCase() === 'x'
          text = taskMatch[2]
        }
        items.push({ level, text, checked })
        i++
      }
      blocks.push({ kind: 'list', ordered, items })
      continue
    }

    // 9. 普通段落（合并连续普通文本行）
    const paraLines: string[] = [line]
    i++
    while (i < lines.length) {
      const next = lines[i]
      const nextTrim = next.trim()
      if (
        !nextTrim ||
        /^(`{3,}|~{3,})/.test(nextTrim) ||
        /^(#{1,6})\s+/.test(nextTrim) ||
        /^(?:---+|\*\*\*+|___+)\s*$/.test(nextTrim) ||
        /^\s*>\s?/.test(next) ||
        /^(\s*)([-*+]|\d+[.)])\s+/.test(next) ||
        nextTrim.startsWith('$$') ||
        nextTrim.startsWith('\\[') ||
        /^<details(?:\s|>)/i.test(nextTrim)
      ) {
        break
      }
      paraLines.push(next)
      i++
    }
    blocks.push({ kind: 'paragraph', text: paraLines.join('\n') })
  }

  return blocks
}

function isSafeExternalHref(url: string): boolean {
  try {
    const parsed = new URL(url)
    return parsed.protocol === 'http:' || parsed.protocol === 'https:' || parsed.protocol === 'mailto:'
  } catch {
    return false
  }
}

/** 渲染行内 Markdown：粗体、斜体、删除线、行内代码、行内公式、链接与内联文件附件。 */
function InlineMarkdown({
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
      /(`[^`\n]+`|\$\$?[^$\n]+?\$\$?|\\\([^)\n]+?\\\)|\*\*\*[^*\n]+?\*\*\*|\*\*[^*\n]+?\*\*|__[^_\n]+?__|~~[^~\n]+?~~|\*[^*\n]+?\*|\[[^\]\n]+\]\([^)\s]+\)|https?:\/\/[^\s<>()]+)/g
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
          <span key={key} className="et-md-inline-math" title={inner}>
            {formatTeXPreview(inner)}
          </span>
        )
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
}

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
  attachments = [],
  renderFile = () => null,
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
  const openFullscreen = onOpenFullscreen ?? (() => {})

  return (
    <div className="et-markdown">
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
              <div key={`math-${idx}`} className="et-md-math-block" title={block.content}>
                {formatTeXPreview(block.content)}
              </div>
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
                  const markerClass = item.level % 3 === 0 ? 'is-filled' : item.level % 3 === 1 ? 'is-hollow' : 'is-triangle'
                  return (
                    <li key={li} className="et-md-list-item" style={{ paddingLeft: `${item.level * 18}px` }}>
                      {block.ordered ? (
                        <span className="et-md-list-num">{li + 1}.</span>
                      ) : item.checked !== undefined ? (
                        <span className={`et-md-task-box ${item.checked ? 'is-checked' : ''}`}>
                          {item.checked && <Check size={11} />}
                        </span>
                      ) : (
                        <span className={`et-md-list-bullet ${markerClass}`} aria-hidden="true" />
                      )}
                      <span className="et-md-list-text">
                        <InlineMarkdown text={item.text} attachments={attachments} renderFile={renderFile} />
                      </span>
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
    </div>
  )
})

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
