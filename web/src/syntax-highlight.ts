/**
 * 轻量多语言代码词法高亮器（对齐安卓端 SyntaxHighlightTheme.kt）。
 * 使用 One Dark Pro（暗色）与 One Light（亮色）配色体系，无运行时外部依赖。
 */

export type SyntaxTokenType =
  | 'keyword'
  | 'string'
  | 'number'
  | 'comment'
  | 'operator'
  | 'punctuation'
  | 'function'
  | 'type'
  | 'tag'
  | 'attribute'
  | 'boolean'
  | 'plain'

export interface SyntaxToken {
  type: SyntaxTokenType
  value: string
}

const COMMON_KEYWORDS = new Set([
  'as', 'async', 'await', 'break', 'case', 'catch', 'class', 'const', 'continue',
  'data', 'default', 'def', 'defer', 'delete', 'do', 'elif', 'else', 'enum',
  'except', 'export', 'extends', 'finally', 'fn', 'for', 'from', 'fun', 'func',
  'function', 'go', 'if', 'impl', 'import', 'in', 'interface', 'internal', 'is',
  'lambda', 'let', 'match', 'mut', 'namespace', 'new', 'object', 'override',
  'package', 'pass', 'private', 'protected', 'pub', 'public', 'raise', 'return',
  'sealed', 'select', 'static', 'struct', 'super', 'suspend', 'switch', 'this',
  'throw', 'throws', 'trait', 'try', 'type', 'typeof', 'use', 'val', 'var',
  'void', 'when', 'where', 'while', 'with', 'yield',
  'SELECT', 'FROM', 'WHERE', 'INSERT', 'INTO', 'VALUES', 'UPDATE', 'SET',
  'DELETE', 'CREATE', 'TABLE', 'ALTER', 'DROP', 'JOIN', 'LEFT', 'RIGHT',
  'INNER', 'ON', 'GROUP', 'BY', 'ORDER', 'LIMIT', 'AS', 'AND', 'OR', 'NOT',
])

const BOOLEAN_LITERALS = new Set(['true', 'false', 'True', 'False', 'null', 'None', 'nil', 'undefined'])

/** 对单行代码执行轻量词法切分，所有字符均以纯文本输出，防止 XSS。 */
export function tokenizeCodeLine(line: string, language: string): SyntaxToken[] {
  const lang = language.toLowerCase()
  const isMarkup = lang === 'html' || lang === 'xml' || lang === 'svg' || lang === 'vue'
  const isHashComment = lang === 'python' || lang === 'py' || lang === 'bash' || lang === 'sh' || lang === 'yaml' || lang === 'yml' || lang === 'dockerfile' || lang === 'toml'
  const isSql = lang === 'sql'

  const tokens: SyntaxToken[] = []
  let index = 0

  const push = (type: SyntaxTokenType, value: string) => {
    if (!value) return
    const prev = tokens[tokens.length - 1]
    if (prev && prev.type === type) {
      prev.value += value
    } else {
      tokens.push({ type, value })
    }
  }

  while (index < line.length) {
    const ch = line[index]

    // 注释检测
    if (
      line.startsWith('//', index) ||
      (isHashComment && ch === '#') ||
      (isSql && line.startsWith('--', index))
    ) {
      push('comment', line.slice(index))
      break
    }

    if (line.startsWith('<!--', index)) {
      const end = line.indexOf('-->', index + 4)
      const slice = end >= 0 ? line.slice(index, end + 3) : line.slice(index)
      push('comment', slice)
      index += slice.length
      continue
    }

    if (line.startsWith('/*', index)) {
      const end = line.indexOf('*/', index + 2)
      const slice = end >= 0 ? line.slice(index, end + 2) : line.slice(index)
      push('comment', slice)
      index += slice.length
      continue
    }

    // 字符串检测
    if (ch === '"' || ch === "'" || ch === '`') {
      let end = index + 1
      while (end < line.length) {
        if (line[end] === '\\') {
          end += 2
          continue
        }
        if (line[end] === ch) {
          end += 1
          break
        }
        end += 1
      }
      push('string', line.slice(index, end))
      index = end
      continue
    }

    // HTML / XML 标签检测
    if (isMarkup && ch === '<' && /[A-Za-z/?!]/.test(line[index + 1] ?? '')) {
      const match = line.slice(index).match(/^<\/?[A-Za-z0-9:_-]+/)
      if (match) {
        push('tag', match[0])
        index += match[0].length
        continue
      }
    }

    // 装饰器与注解 (@Component / @app.route)
    if (ch === '@' && /[A-Za-z_]/.test(line[index + 1] ?? '')) {
      const match = line.slice(index).match(/^@[A-Za-z0-9_.]+/)
      if (match) {
        push('attribute', match[0])
        index += match[0].length
        continue
      }
    }

    // 数字字面量（含十六进制与浮点数）
    if (/\d/.test(ch)) {
      const match = line.slice(index).match(/^(?:0x[0-9a-fA-F]+|\d+(?:\.\d+)?)/)
      const val = match?.[0] ?? ch
      push('number', val)
      index += val.length
      continue
    }

    // 标识符、关键字、函数名与大驼峰类型名
    if (/[A-Za-z_$]/.test(ch)) {
      const match = line.slice(index).match(/^[A-Za-z_$][A-Za-z0-9_$]*/)
      const val = match?.[0] ?? ch
      const rest = line.slice(index + val.length).trimStart()
      let type: SyntaxTokenType = 'plain'
      if (BOOLEAN_LITERALS.has(val)) {
        type = 'boolean'
      } else if (COMMON_KEYWORDS.has(val) || (isSql && COMMON_KEYWORDS.has(val.toUpperCase()))) {
        type = 'keyword'
      } else if (rest.startsWith('(')) {
        type = 'function'
      } else if (isMarkup && rest.startsWith('=')) {
        type = 'attribute'
      } else if (/^[A-Z][A-Za-z0-9_]*$/.test(val) && val.length > 1) {
        type = 'type'
      }
      push(type, val)
      index += val.length
      continue
    }

    // 运算符与标点
    if ('=+-*/%!<>|&^~?:'.includes(ch)) {
      push('operator', ch)
      index += 1
      continue
    }

    if ('{}[]().,;'.includes(ch)) {
      push('punctuation', ch)
      index += 1
      continue
    }

    push('plain', ch)
    index += 1
  }

  return tokens
}
