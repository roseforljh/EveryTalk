import { describe, expect, test } from 'bun:test'
import {
  normalizeVoiceLanguage,
  parseVoiceConfig,
  pcmToWavBlob,
  resolveSttEndpoint,
  resolveTtsEndpoint,
} from '../src/voice'

describe('浏览器与自定义语音配置边界', () => {
  test('只接受语言标签，异常值回到中文', () => {
    expect(normalizeVoiceLanguage('en-US')).toBe('en-US')
    expect(normalizeVoiceLanguage(' zh-CN ')).toBe('zh-CN')
    expect(normalizeVoiceLanguage('javascript:alert(1)')).toBe('zh-CN')
    expect(normalizeVoiceLanguage(undefined)).toBe('zh-CN')
  })

  test('parseVoiceConfig 可安全解析 voice_configs 同步记录并屏蔽异常枚举值', () => {
    const parsed = parseVoiceConfig({
      key: 'user_settings:voice-1',
      entity: 'user_settings',
      id: 'voice-1',
      deleted: false,
      payload: {
        kind: 'voice_configs',
        key: 'voice-1',
        value: {
          name: '硅基语音',
          language: 'en-US',
          sttPlatform: 'SiliconFlow',
          sttModel: 'FunAudioLLM/SenseVoiceSmall',
          chatPlatform: 'UnknownVendor',
          ttsPlatform: 'Gemini',
          voiceName: 'Kore',
        },
      },
    })
    expect(parsed.name).toBe('硅基语音')
    expect(parsed.language).toBe('en-US')
    expect(parsed.sttPlatform).toBe('SiliconFlow')
    expect(parsed.chatPlatform).toBe('FollowActive')
    expect(parsed.ttsPlatform).toBe('Gemini')
    expect(parsed.voiceName).toBe('Kore')
  })

  test('resolveSttEndpoint 与 resolveTtsEndpoint 正确补全各平台接口地址', () => {
    expect(resolveSttEndpoint('OpenAI', 'https://proxy.example.com', 'whisper-1')).toBe(
      'https://proxy.example.com/v1/audio/transcriptions',
    )
    expect(resolveSttEndpoint('Google', '', 'gemini-2.5-flash')).toBe(
      'https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent',
    )
    expect(resolveTtsEndpoint('Gemini', 'https://generativelanguage.googleapis.com/', 'gemini-2.5-flash-preview-tts')).toBe(
      'https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash-preview-tts:generateContent',
    )
    expect(resolveTtsEndpoint('SiliconFlow', 'https://api.siliconflow.cn/v1', 'FunAudioLLM/CosyVoice2-0.5B')).toBe(
      'https://api.siliconflow.cn/v1/audio/speech',
    )
  })

  test('pcmToWavBlob 会封装标准 44 字节 RIFF/WAVE 文件头', async () => {
    const wav = pcmToWavBlob(new Uint8Array([1, 2, 3, 4]), 24000)
    expect(wav.type).toBe('audio/wav')
    expect(wav.size).toBe(48)
    const header = new Uint8Array(await wav.slice(0, 12).arrayBuffer())
    expect(String.fromCharCode(...header.slice(0, 4))).toBe('RIFF')
    expect(String.fromCharCode(...header.slice(8, 12))).toBe('WAVE')
  })
})
