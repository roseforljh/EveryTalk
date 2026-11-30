import { isObject } from './sync-core'
import type { JsonObject, StoredRecord } from './types'

/** 浏览器语音接口的最小类型边界，避免把供应商语音密钥或音频写入同步数据。 */
export interface BrowserSpeechRecognitionEvent extends Event {
  results: { length: number; [index: number]: { [index: number]: { transcript: string } } }
}

export interface BrowserSpeechRecognitionErrorEvent extends Event {
  error: string
}

export interface BrowserSpeechRecognition {
  lang: string
  continuous: boolean
  interimResults: boolean
  onresult: ((event: BrowserSpeechRecognitionEvent) => void) | null
  onerror: ((event: BrowserSpeechRecognitionErrorEvent) => void) | null
  onend: (() => void) | null
  start: () => void
  stop: () => void
}

type SpeechRecognitionFactory = new () => BrowserSpeechRecognition
type VoiceWindow = Window & {
  SpeechRecognition?: SpeechRecognitionFactory
  webkitSpeechRecognition?: SpeechRecognitionFactory
}

export type VoiceSttPlatform = 'OpenAI' | 'SiliconFlow' | 'Google' | 'Browser'
export type VoiceChatPlatform = 'FollowActive' | 'OpenAI' | 'Google' | 'Anthropic' | 'SiliconFlow'
export type VoiceTtsPlatform = 'OpenAI' | 'SiliconFlow' | 'Gemini' | 'Minimax' | 'Browser'

/** 与安卓端 voice_configs 同步记录字段对齐的 Web 语音链路配置。 */
export interface VoicePipelineConfig {
  id: string
  name: string
  language: string
  sttPlatform: VoiceSttPlatform
  sttEndpoint: string
  sttModel: string
  sttApiKey: string
  chatPlatform: VoiceChatPlatform
  chatEndpoint: string
  chatModel: string
  chatApiKey: string
  ttsPlatform: VoiceTtsPlatform
  ttsEndpoint: string
  ttsModel: string
  voiceName: string
  ttsApiKey: string
}

export interface SpeechPlaybackHandle {
  stop: () => void
}

const STT_PLATFORMS = new Set<VoiceSttPlatform>(['OpenAI', 'SiliconFlow', 'Google', 'Browser'])
const CHAT_PLATFORMS = new Set<VoiceChatPlatform>(['FollowActive', 'OpenAI', 'Google', 'Anthropic', 'SiliconFlow'])
const TTS_PLATFORMS = new Set<VoiceTtsPlatform>(['OpenAI', 'SiliconFlow', 'Gemini', 'Minimax', 'Browser'])

const str = (value: unknown, fallback = ''): string => (typeof value === 'string' ? value : fallback)

/** 创建空白或默认语音配置模板。 */
export function createDefaultVoiceConfig(id = ''): VoicePipelineConfig {
  return {
    id,
    name: '默认语音方案',
    language: 'zh-CN',
    sttPlatform: 'OpenAI',
    sttEndpoint: 'https://api.openai.com/v1/audio/transcriptions',
    sttModel: 'whisper-1',
    sttApiKey: '',
    chatPlatform: 'FollowActive',
    chatEndpoint: '',
    chatModel: '',
    chatApiKey: '',
    ttsPlatform: 'OpenAI',
    ttsEndpoint: 'https://api.openai.com/v1/audio/speech',
    ttsModel: 'tts-1',
    voiceName: 'alloy',
    ttsApiKey: '',
  }
}

/** 解析已同步的 voice_configs 记录（兼容安卓端字段名与密文信封）。 */
export function parseVoiceConfig(record?: StoredRecord): VoicePipelineConfig {
  if (!record || !isObject(record.payload.value)) return createDefaultVoiceConfig()
  const v = record.payload.value
  const rawStt = str(v.sttPlatform, 'Browser') as VoiceSttPlatform
  const rawChat = str(v.chatPlatform, 'FollowActive') as VoiceChatPlatform
  const rawTts = str(v.ttsPlatform, 'Browser') as VoiceTtsPlatform
  return {
    id: str(record.payload.key, record.id),
    name: str(v.name, '默认语音方案'),
    language: normalizeVoiceLanguage(v.language),
    sttPlatform: STT_PLATFORMS.has(rawStt) ? rawStt : 'OpenAI',
    sttEndpoint: str(v.sttEndpoint),
    sttModel: str(v.sttModel),
    sttApiKey: str(v.sttApiKey),
    chatPlatform: CHAT_PLATFORMS.has(rawChat) ? rawChat : 'FollowActive',
    chatEndpoint: str(v.chatEndpoint),
    chatModel: str(v.chatModel),
    chatApiKey: str(v.chatApiKey),
    ttsPlatform: TTS_PLATFORMS.has(rawTts) ? rawTts : 'OpenAI',
    ttsEndpoint: str(v.ttsEndpoint),
    ttsModel: str(v.ttsModel),
    voiceName: str(v.voiceName, 'alloy'),
    ttsApiKey: str(v.ttsApiKey),
  }
}

/** 兼容 Chromium 前缀版本；不支持时返回 undefined，由界面给出明确提示。 */
export function getSpeechRecognition(scope: Window): BrowserSpeechRecognition | undefined {
  const target = scope as VoiceWindow
  const Factory = target.SpeechRecognition ?? target.webkitSpeechRecognition
  return Factory ? new Factory() : undefined
}

/** 只接受浏览器语言标签，避免把同步配置中的任意内容写入语音接口。 */
export function normalizeVoiceLanguage(value: unknown): string {
  const candidate = typeof value === 'string' ? value.trim() : ''
  return /^[a-z]{2,3}(?:-[A-Z]{2,4})?$/.test(candidate) ? candidate : 'zh-CN'
}

/** 朗读交给浏览器语音服务；调用方负责取消旧朗读和管理按钮状态。 */
export function speakText(scope: Window, text: string, language: string, onEnd: () => void): boolean {
  if (!scope.speechSynthesis || typeof SpeechSynthesisUtterance !== 'function' || !text.trim()) return false
  const utterance = new SpeechSynthesisUtterance(text)
  utterance.lang = language
  utterance.onend = onEnd
  utterance.onerror = onEnd
  scope.speechSynthesis.speak(utterance)
  return true
}

/** 规范化用户输入的接口地址并自动补全对应 STT 路径；以 # 结尾时原样使用。 */
export function resolveSttEndpoint(platform: VoiceSttPlatform, rawAddress: string, model: string): string {
  const raw = rawAddress.trim()
  if (platform === 'Google') {
    const exact = raw.endsWith('#')
    const base = (exact ? raw.slice(0, -1) : raw || 'https://generativelanguage.googleapis.com').trim().replace(/\/+$/, '')
    if (exact) return base
    const chosenModel = encodeURIComponent((model.trim() || 'gemini-2.5-flash').replace(/^models\//, ''))
    if (/\/v1beta\/models\/[^/]+:generatecontent$/i.test(base)) return base
    return base.endsWith('/v1beta')
      ? `${base}/models/${chosenModel}:generateContent`
      : `${base}/v1beta/models/${chosenModel}:generateContent`
  }
  const fallback =
    platform === 'SiliconFlow'
      ? 'https://api.siliconflow.cn/v1/audio/transcriptions'
      : 'https://api.openai.com/v1/audio/transcriptions'
  if (!raw) return fallback
  if (raw.endsWith('#')) return raw.slice(0, -1).trim()
  const clean = raw.replace(/\/+$/, '')
  if (clean.endsWith('/audio/transcriptions')) return clean
  return clean.endsWith('/v1') ? `${clean}/audio/transcriptions` : `${clean}/v1/audio/transcriptions`
}

/** 规范化用户输入的接口地址并自动补全对应 TTS 路径；以 # 结尾时原样使用。 */
export function resolveTtsEndpoint(platform: VoiceTtsPlatform, rawAddress: string, model: string): string {
  const raw = rawAddress.trim()
  if (platform === 'Gemini') {
    const exact = raw.endsWith('#')
    const base = (exact ? raw.slice(0, -1) : raw || 'https://generativelanguage.googleapis.com').trim().replace(/\/+$/, '')
    if (exact) return base
    const chosenModel = encodeURIComponent((model.trim() || 'gemini-2.5-flash-preview-tts').replace(/^models\//, ''))
    if (/\/v1beta\/models\/[^/]+:generatecontent$/i.test(base)) return base
    return base.endsWith('/v1beta')
      ? `${base}/models/${chosenModel}:generateContent`
      : `${base}/v1beta/models/${chosenModel}:generateContent`
  }
  if (platform === 'Minimax') {
    if (!raw) return 'https://api.minimax.chat/v1/t2a_v2'
    return raw.endsWith('#') ? raw.slice(0, -1).trim() : raw.replace(/\/+$/, '')
  }
  const fallback =
    platform === 'SiliconFlow' ? 'https://api.siliconflow.cn/v1/audio/speech' : 'https://api.openai.com/v1/audio/speech'
  if (!raw) return fallback
  if (raw.endsWith('#')) return raw.slice(0, -1).trim()
  const clean = raw.replace(/\/+$/, '')
  if (clean.endsWith('/audio/speech')) return clean
  return clean.endsWith('/v1') ? `${clean}/audio/speech` : `${clean}/v1/audio/speech`
}

/** 将 Gemini 返回的 16-bit L16 PCM 原始字节流封装成标准 WAV Blob 以供原生 Audio 播放。 */
export function pcmToWavBlob(pcmBytes: Uint8Array, sampleRate = 24000, channels = 1, bitsPerSample = 16): Blob {
  const blockAlign = (channels * bitsPerSample) >> 3
  const byteRate = sampleRate * blockAlign
  const buffer = new ArrayBuffer(44 + pcmBytes.byteLength)
  const view = new DataView(buffer)
  const writeAscii = (offset: number, text: string) => {
    for (let i = 0; i < text.length; i++) view.setUint8(offset + i, text.charCodeAt(i))
  }
  writeAscii(0, 'RIFF')
  view.setUint32(4, 36 + pcmBytes.byteLength, true)
  writeAscii(8, 'WAVE')
  writeAscii(12, 'fmt ')
  view.setUint32(16, 16, true)
  view.setUint16(20, 1, true)
  view.setUint16(22, channels, true)
  view.setUint32(24, sampleRate, true)
  view.setUint32(28, byteRate, true)
  view.setUint16(32, blockAlign, true)
  view.setUint16(34, bitsPerSample, true)
  writeAscii(36, 'data')
  view.setUint32(40, pcmBytes.byteLength, true)
  new Uint8Array(buffer, 44).set(pcmBytes)
  return new Blob([buffer], { type: 'audio/wav' })
}

async function blobToBase64(blob: Blob): Promise<string> {
  const buffer = await blob.arrayBuffer()
  const bytes = new Uint8Array(buffer)
  let binary = ''
  const chunkSize = 0x8000
  for (let i = 0; i < bytes.length; i += chunkSize) {
    binary += String.fromCharCode(...bytes.subarray(i, i + chunkSize))
  }
  return btoa(binary)
}

function decodeBase64Bytes(raw: string): Uint8Array {
  const binary = atob(raw)
  const out = new Uint8Array(binary.length)
  for (let i = 0; i < binary.length; i++) out[i] = binary.charCodeAt(i)
  return out
}

function decodeHexBytes(hex: string): Uint8Array {
  const clean = hex.trim()
  const out = new Uint8Array(clean.length >> 1)
  for (let i = 0; i < out.length; i++) {
    out[i] = parseInt(clean.slice(i * 2, i * 2 + 2), 16)
  }
  return out
}

/** 清理 Markdown 标记，避免朗读符号噪声。 */
function stripMarkdownForSpeech(raw: string): string {
  return raw
    .replace(/```[\s\S]*?```/g, ' 代码块已略过。 ')
    .replace(/`([^`]+)`/g, '$1')
    .replace(/!\[[^\]]*\]\([^)]*\)/g, '')
    .replace(/\[([^\]]+)\]\([^)]*\)/g, '$1')
    .replace(/^#{1,6}\s+/gm, '')
    .replace(/[*_~>]/g, '')
    .replace(/\s+/g, ' ')
    .trim()
}

/** 使用已配置的 STT 模型将录音转写为文字。 */
export async function transcribeAudioWithConfig(
  config: VoicePipelineConfig,
  audioBlob: Blob,
  signal?: AbortSignal,
): Promise<string> {
  if (config.sttPlatform === 'Browser' || !config.sttApiKey.trim()) {
    throw new Error('当前未配置远程 STT 模型密钥')
  }
  const url = resolveSttEndpoint(config.sttPlatform, config.sttEndpoint, config.sttModel)
  if (config.sttPlatform === 'Google') {
    const audioBase64 = await blobToBase64(audioBlob)
    const response = await fetch(url, {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'x-goog-api-key': config.sttApiKey.trim(),
      },
      body: JSON.stringify({
        contents: [
          {
            parts: [
              { text: `请精确将这段音频转写为${config.language}文字，仅返回转写文本本身。` },
              { inline_data: { mime_type: audioBlob.type || 'audio/webm', data: audioBase64 } },
            ],
          },
        ],
      }),
      signal,
    })
    const payload: unknown = await response.json().catch(() => undefined)
    if (!response.ok) {
      throw new Error(`Google STT 请求失败（HTTP ${response.status}）`)
    }
    const candidates = isObject(payload) && Array.isArray(payload.candidates) ? payload.candidates : []
    const first = isObject(candidates[0]) ? candidates[0] : undefined
    const content = first && isObject(first.content) ? first.content : undefined
    const parts = content && Array.isArray(content.parts) ? content.parts : []
    const text = parts.map(p => (isObject(p) && typeof p.text === 'string' ? p.text : '')).join('').trim()
    if (!text) throw new Error('未从 Google STT 返回中识别到文字')
    return text
  }

  const form = new FormData()
  const ext = audioBlob.type.includes('mp4') ? 'm4a' : audioBlob.type.includes('wav') ? 'wav' : 'webm'
  form.append('file', audioBlob, `recording.${ext}`)
  form.append(
    'model',
    config.sttModel.trim() || (config.sttPlatform === 'SiliconFlow' ? 'FunAudioLLM/SenseVoiceSmall' : 'whisper-1'),
  )
  const shortLang = normalizeVoiceLanguage(config.language).split('-')[0]
  if (shortLang) form.append('language', shortLang)

  const response = await fetch(url, {
    method: 'POST',
    headers: { Authorization: `Bearer ${config.sttApiKey.trim()}` },
    body: form,
    signal,
  })
  const payload: unknown = await response.json().catch(() => undefined)
  if (!response.ok) {
    throw new Error(`STT 请求失败（HTTP ${response.status}）`)
  }
  const text = isObject(payload) && typeof payload.text === 'string' ? payload.text.trim() : ''
  if (!text) throw new Error('STT 接口未返回识别文字')
  return text
}

function playBlobAudio(_scope: Window, blob: Blob, onEnd: () => void): SpeechPlaybackHandle {
  const objectUrl = URL.createObjectURL(blob)
  const audio = new Audio(objectUrl)
  let settled = false
  const cleanup = () => {
    if (settled) return
    settled = true
    URL.revokeObjectURL(objectUrl)
    onEnd()
  }
  audio.onended = cleanup
  audio.onerror = cleanup
  void audio.play().catch(cleanup)
  return {
    stop: () => {
      audio.pause()
      cleanup()
    },
  }
}

/** 调用已配置的 TTS 模型合成语音并播放；可选自动回退浏览器原生朗读。 */
export async function synthesizeAndPlaySpeech(
  scope: Window,
  config: VoicePipelineConfig,
  rawText: string,
  onEnd: () => void,
  options?: { fallbackToBrowser?: boolean },
): Promise<SpeechPlaybackHandle> {
  const cleanText = stripMarkdownForSpeech(rawText)
  if (!cleanText) {
    onEnd()
    return { stop: () => {} }
  }
  if (config.ttsPlatform === 'Browser' || !config.ttsApiKey.trim()) {
    if (!speakText(scope, cleanText, normalizeVoiceLanguage(config.language), onEnd)) {
      onEnd()
    }
    return {
      stop: () => {
        scope.speechSynthesis?.cancel()
        onEnd()
      },
    }
  }

  try {
    const endpoint = resolveTtsEndpoint(config.ttsPlatform, config.ttsEndpoint, config.ttsModel)
    const apiKey = config.ttsApiKey.trim()

    if (config.ttsPlatform === 'Gemini') {
      const response = await fetch(endpoint, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', 'x-goog-api-key': apiKey },
        body: JSON.stringify({
          contents: [{ parts: [{ text: cleanText }] }],
          generationConfig: {
            responseModalities: ['AUDIO'],
            speechConfig: {
              voiceConfig: {
                prebuiltVoiceConfig: { voiceName: config.voiceName.trim() || 'Kore' },
              },
            },
          },
        }),
      })
      const payload: unknown = await response.json().catch(() => undefined)
      if (!response.ok) throw new Error(`Gemini TTS 请求失败（HTTP ${response.status}）`)
      const candidates = isObject(payload) && Array.isArray(payload.candidates) ? payload.candidates : []
      const first = isObject(candidates[0]) ? candidates[0] : undefined
      const content = first && isObject(first.content) ? first.content : undefined
      const parts = content && Array.isArray(content.parts) ? content.parts : []
      const inlinePart = parts.find(
        p => isObject(p) && (isObject(p.inlineData) || isObject(p.inline_data)),
      ) as JsonObject | undefined
      const inline = inlinePart && (isObject(inlinePart.inlineData) ? inlinePart.inlineData : (inlinePart.inline_data as JsonObject))
      const base64Audio = inline && typeof inline.data === 'string' ? inline.data : ''
      const mime = inline && typeof inline.mimeType === 'string' ? inline.mimeType : inline && typeof inline.mime_type === 'string' ? inline.mime_type : 'audio/L16;rate=24000'
      if (!base64Audio) throw new Error('Gemini TTS 未返回音频数据')
      const bytes = decodeBase64Bytes(base64Audio)
      const rateMatch = /rate=(\d+)/i.exec(mime)
      const blob =
        /pcm|l16/i.test(mime) || !/mpeg|mp3|wav|ogg|aac/i.test(mime)
          ? pcmToWavBlob(bytes, rateMatch ? Number(rateMatch[1]) : 24000)
          : new Blob([bytes.buffer as ArrayBuffer], { type: mime })
      return playBlobAudio(scope, blob, onEnd)
    }

    if (config.ttsPlatform === 'Minimax') {
      const response = await fetch(endpoint, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${apiKey}` },
        body: JSON.stringify({
          model: config.ttsModel.trim() || 'speech-02-turbo',
          text: cleanText,
          voice_setting: { voice_id: config.voiceName.trim() || 'male-qn-qingse' },
        }),
      })
      const payload: unknown = await response.json().catch(() => undefined)
      const dataObj = isObject(payload) && isObject(payload.data) ? payload.data : undefined
      const rawAudio = dataObj && typeof dataObj.audio === 'string' ? dataObj.audio : ''
      if (!response.ok || !rawAudio) throw new Error(`Minimax TTS 请求失败（HTTP ${response.status}）`)
      const bytes = /^[0-9a-f]+$/i.test(rawAudio) ? decodeHexBytes(rawAudio) : decodeBase64Bytes(rawAudio)
      return playBlobAudio(scope, new Blob([bytes.buffer as ArrayBuffer], { type: 'audio/mpeg' }), onEnd)
    }

    const defaultModel = config.ttsPlatform === 'SiliconFlow' ? 'FunAudioLLM/CosyVoice2-0.5B' : 'tts-1'
    const response = await fetch(endpoint, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${apiKey}` },
      body: JSON.stringify({
        model: config.ttsModel.trim() || defaultModel,
        input: cleanText,
        voice: config.voiceName.trim() || (config.ttsPlatform === 'SiliconFlow' ? 'alex' : 'alloy'),
        response_format: 'mp3',
      }),
    })
    if (!response.ok) throw new Error(`TTS 请求失败（HTTP ${response.status}）`)
    const audioBlob = await response.blob()
    return playBlobAudio(scope, audioBlob, onEnd)
  } catch (err) {
    if (options?.fallbackToBrowser && speakText(scope, cleanText, normalizeVoiceLanguage(config.language), onEnd)) {
      return {
        stop: () => {
          scope.speechSynthesis?.cancel()
          onEnd()
        },
      }
    }
    throw err
  }
}
