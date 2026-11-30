'use client'

import { useEffect, useId, useLayoutEffect, useRef, useState } from 'react'
import { createPortal } from 'react-dom'
import { Check, ChevronDown } from 'lucide-react'

/**
 * 下拉选项条目定义。
 */
export type AppSelectOption = {
  value: string
  label: string
}

type PopoverPosition = {
  left: number
  width: number
  top?: number
  bottom?: number
  maxHeight: number
  placement: 'bottom' | 'top'
}

/**
 * 计算悬浮菜单相对视口的定位坐标。
 * 优先向下展开，下方空间不足且上方空间更大时自动向上翻转，防止被弹窗或视口裁切。
 */
function computePopoverPosition(trigger: HTMLElement, optionCount: number): PopoverPosition {
  const rect = trigger.getBoundingClientRect()
  const estimatedHeight = Math.min(optionCount * 42 + 16, 280)
  const spaceBelow = window.innerHeight - rect.bottom - 10
  const spaceAbove = rect.top - 10
  const placeTop = spaceBelow < estimatedHeight && spaceAbove > spaceBelow
  const width = Math.max(rect.width, 160)
  const left = Math.max(8, Math.min(rect.left, window.innerWidth - width - 8))

  if (placeTop) {
    return {
      left,
      width,
      bottom: window.innerHeight - rect.top + 6,
      maxHeight: Math.max(120, Math.min(280, spaceAbove)),
      placement: 'top',
    }
  }
  return {
    left,
    width,
    top: rect.bottom + 6,
    maxHeight: Math.max(120, Math.min(280, spaceBelow)),
    placement: 'bottom',
  }
}

/**
 * 统一风格的自绘下拉选择组件。
 * 替代原生 select 控件在不同浏览器与系统下弹出的生硬系统菜单，对齐 EveryTalk 圆角毛玻璃悬浮卡片规范。
 */
export function AppSelect(props: {
  value: string
  options: AppSelectOption[]
  onChange: (value: string) => void
  disabled?: boolean
  ariaLabel?: string
  placeholder?: string
}) {
  const { value, options, onChange, disabled = false, ariaLabel, placeholder = '请选择' } = props
  const [open, setOpen] = useState(false)
  const [pos, setPos] = useState<PopoverPosition>()
  const triggerRef = useRef<HTMLButtonElement>(null)
  const menuRef = useRef<HTMLDivElement>(null)
  const listboxId = useId()

  const selectedOption = options.find(item => item.value === value)
  const displayLabel = selectedOption?.label ?? (value || placeholder)

  // 打开时同步计算一次浮层定位，避免首帧闪烁。
  useLayoutEffect(() => {
    if (!open || !triggerRef.current) return
    setPos(computePopoverPosition(triggerRef.current, options.length))
  }, [open, options.length])

  // 打开时监听外部点击、Escape 键与窗口滚动/尺寸变化。
  useEffect(() => {
    if (!open) return

    const handlePointerDown = (event: PointerEvent) => {
      const target = event.target as Node | null
      if (!target) return
      if (triggerRef.current?.contains(target) || menuRef.current?.contains(target)) return
      setOpen(false)
    }

    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        event.stopPropagation()
        setOpen(false)
        triggerRef.current?.focus()
      }
    }

    const handleViewportChange = (event: Event) => {
      if (event.type === 'scroll' && event.target instanceof Node && menuRef.current?.contains(event.target)) {
        return
      }
      if (!triggerRef.current) {
        setOpen(false)
        return
      }
      setPos(computePopoverPosition(triggerRef.current, options.length))
    }

    document.addEventListener('pointerdown', handlePointerDown, true)
    document.addEventListener('keydown', handleKeyDown, true)
    window.addEventListener('resize', handleViewportChange)
    window.addEventListener('scroll', handleViewportChange, true)
    return () => {
      document.removeEventListener('pointerdown', handlePointerDown, true)
      document.removeEventListener('keydown', handleKeyDown, true)
      window.removeEventListener('resize', handleViewportChange)
      window.removeEventListener('scroll', handleViewportChange, true)
    }
  }, [open, options.length])

  const portalHost =
    typeof document !== 'undefined' ? (triggerRef.current?.closest('.et-app') ?? document.body) : null

  return (
    <>
      <button
        ref={triggerRef}
        type="button"
        role="combobox"
        aria-expanded={open}
        aria-controls={listboxId}
        aria-label={ariaLabel}
        data-options={options.map(item => item.value).join(',')}
        disabled={disabled}
        className={`et-select-trigger ${open ? 'is-open' : ''}`}
        onClick={() => {
          if (disabled) return
          setOpen(prev => !prev)
        }}
      >
        <span className="et-select-trigger-label">{displayLabel}</span>
        <ChevronDown size={16} className={`et-select-chevron ${open ? 'is-open' : ''}`} />
      </button>

      {open &&
        pos &&
        portalHost &&
        createPortal(
          <div
            ref={menuRef}
            id={listboxId}
            role="listbox"
            aria-label={ariaLabel}
            className={`et-select-popover ${pos.placement === 'top' ? 'is-top' : 'is-bottom'}`}
            style={{
              left: pos.left,
              width: pos.width,
              top: pos.top,
              bottom: pos.bottom,
              maxHeight: pos.maxHeight,
            }}
          >
            {options.map(option => {
              const selected = option.value === value
              return (
                <button
                  key={option.value}
                  type="button"
                  role="option"
                  aria-selected={selected}
                  className={`et-select-option ${selected ? 'is-selected' : ''}`}
                  onClick={() => {
                    setOpen(false)
                    if (option.value !== value) {
                      onChange(option.value)
                    }
                  }}
                >
                  <span className="et-select-option-label">{option.label}</span>
                  {selected && <Check size={15} className="et-select-check" />}
                </button>
              )
            })}
          </div>,
          portalHost
        )}
    </>
  )
}
