/* eslint-disable @next/next/no-img-element */
'use client'

import { useState } from 'react'
import type { AuthUser, JsonObject } from './types'

/**
 * 校验并清洗头像 URL（严格对齐安卓端 AccountAuthModels.kt avatarUrl 安全规则）。
 * 仅允许长度 <= 2048 的纯 HTTPS 网址，拒绝 http/data/javascript 及包含用户名密码的 URL。
 */
export function sanitizeAvatarUrl(raw: unknown): string | undefined {
  if (typeof raw !== 'string') return undefined
  const value = raw.trim()
  if (!value || value.length > 2048) return undefined
  try {
    const uri = new URL(value)
    if (uri.protocol !== 'https:' || !uri.host || uri.username || uri.password) return undefined
    return uri.toString()
  } catch {
    return undefined
  }
}

const SAFE_RASTER_DATA_URL_RE = /^data:image\/(?:png|jpeg|webp);base64,[A-Za-z0-9+/=]+$/

/**
 * 校验本地应用内上传并裁切后的光栅 DataURL 头像（拒绝 SVG 等可执行文本格式）。
 */
export function sanitizeProfileAvatarUrl(raw: unknown): string | undefined {
  const httpsUrl = sanitizeAvatarUrl(raw)
  if (httpsUrl) return httpsUrl
  if (typeof raw !== 'string') return undefined
  const value = raw.trim()
  if (value.length <= 120_000 && SAFE_RASTER_DATA_URL_RE.test(value)) return value
  return undefined
}

/** 将用户本地选择的图片居中方形裁切并压缩为安全的 192×192 WebP/PNG 头像。 */
export function prepareLocalAvatarDataUrl(file: File): Promise<string> {
  return new Promise((resolve, reject) => {
    if (!file.type.startsWith('image/') || file.type === 'image/svg+xml') {
      reject(new Error('仅支持 PNG、JPG、WebP 等本地位图图片'))
      return
    }
    const reader = new FileReader()
    reader.onerror = () => reject(new Error('读取本地图片失败'))
    reader.onload = () => {
      const result = typeof reader.result === 'string' ? reader.result : ''
      if (!result) {
        reject(new Error('图片内容为空'))
        return
      }
      const img = new Image()
      img.onerror = () => reject(new Error('无法解析所选图片格式'))
      img.onload = () => {
        const size = 192
        const side = Math.min(img.naturalWidth || size, img.naturalHeight || size)
        const sx = Math.max(0, Math.floor(((img.naturalWidth || size) - side) / 2))
        const sy = Math.max(0, Math.floor(((img.naturalHeight || size) - side) / 2))
        const canvas = document.createElement('canvas')
        canvas.width = size
        canvas.height = size
        const ctx = canvas.getContext('2d')
        if (!ctx) {
          reject(new Error('当前浏览器不支持头像裁切'))
          return
        }
        ctx.drawImage(img, sx, sy, side, side, 0, 0, size, size)
        const webp = canvas.toDataURL('image/webp', 0.86)
        const out = webp.startsWith('data:image/webp') ? webp : canvas.toDataURL('image/png')
        const safe = sanitizeProfileAvatarUrl(out)
        if (!safe) {
          reject(new Error('生成的头像体积过大，请换一张小一点的图片'))
          return
        }
        resolve(safe)
      }
      img.src = result
    }
    reader.readAsDataURL(file)
  })
}

/** 账号头像统一保存为 PNG（与安卓一致）；输入是已裁切校验过的本地位图。 */
export async function avatarDataUrlToPng(dataUrl: string): Promise<Blob> {
  const bitmap = await createImageBitmap(await (await fetch(dataUrl)).blob())
  const canvas = document.createElement('canvas')
  canvas.width = bitmap.width
  canvas.height = bitmap.height
  canvas.getContext('2d')?.drawImage(bitmap, 0, 0)
  bitmap.close()
  return new Promise((resolve, reject) => canvas.toBlob(blob => (blob ? resolve(blob) : reject(new Error('头像转换失败'))), 'image/png'))
}

function pickAvatarFromRecord(record?: JsonObject): string | undefined {
  if (!record) return undefined
  for (const key of ['everytalk_avatar_url', 'avatar_url', 'picture']) {
    const valid = sanitizeAvatarUrl(record[key])
    if (valid) return valid
  }
  return undefined
}

/**
 * 解析当前用户的同步头像地址（对齐安卓端 AccountUser.avatarUrl）。
 * 优先级：应用内自定义资料 -> user_metadata (everytalk_avatar_url / avatar_url / picture) -> OAuth identities (Google/GitHub)。
 */
export function resolveUserAvatarUrl(user?: AuthUser | null, profileAvatarUrl?: unknown): string | undefined {
  const fromProfile = sanitizeProfileAvatarUrl(profileAvatarUrl)
  if (fromProfile) return fromProfile
  if (!user) return undefined
  const fromMeta = pickAvatarFromRecord(user.user_metadata)
  if (fromMeta) return fromMeta
  if (Array.isArray(user.identities)) {
    for (const identity of user.identities) {
      const fromIdentity = pickAvatarFromRecord(identity?.identity_data)
      if (fromIdentity) return fromIdentity
    }
  }
  return undefined
}

/**
 * 共享账号头像组件（对齐安卓端 AccountAvatar.kt）。
 * 始终保留首字母渐变圆底占位；存在 Google/GitHub 等有效头像 URL 时通过 no-referrer 安全加载并平滑淡入，失败自动退回首字母。
 */
export function AccountAvatar({
  avatarUrl,
  displayName,
  className = 'et-avatar',
  size,
}: {
  avatarUrl?: string
  displayName: string
  className?: string
  size?: number
}) {
  const [failedUrl, setFailedUrl] = useState('')
  const [loadedUrl, setLoadedUrl] = useState('')
  const showImage = Boolean(avatarUrl) && failedUrl !== avatarUrl
  const ready = showImage && loadedUrl === avatarUrl
  const initial = (displayName.trim() || 'E').slice(0, 1).toUpperCase()

  return (
    <span
      className={className}
      style={size ? { width: size, height: size, fontSize: Math.max(12, Math.round(size * 0.4)) } : undefined}
    >
      <span className="et-avatar-fallback" aria-hidden={ready}>
        {initial}
      </span>
      {showImage && (
        <img
          src={avatarUrl}
          alt={displayName || '用户头像'}
          referrerPolicy="no-referrer"
          className={`et-avatar-img ${ready ? 'is-ready' : ''}`}
          onLoad={() => setLoadedUrl(avatarUrl!)}
          onError={() => setFailedUrl(avatarUrl!)}
        />
      )}
    </span>
  )
}
