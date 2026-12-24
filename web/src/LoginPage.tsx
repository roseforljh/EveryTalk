/* eslint-disable @next/next/no-img-element */
'use client'

import { useEffect, useState } from 'react'
import Link from 'next/link'
import { ArrowLeft, ArrowRight, KeyRound, Mail } from 'lucide-react'
import { authClient, configuredAuth } from './auth'
import { LOCAL_PREVIEW_SESSION } from './use-workspace-sync'
import type { AuthSession } from './types'

/** 提供邮箱验证码、第三方登录和本地模式入口；登录前保留条款确认。 */
export function LoginPage({ onLogin, error: initialError = '' }: { onLogin: (session: AuthSession) => void; error?: string }) {
  const [email, setEmail] = useState('')
  const [code, setCode] = useState('')
  const [sent, setSent] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState(initialError)
  const [cooldown, setCooldown] = useState(0)
  const [oauthProviders, setOauthProviders] = useState<Set<string>>(new Set())
  const [termsAccepted, setTermsAccepted] = useState(false)
  const [pendingAction, setPendingAction] = useState<'email' | 'google' | 'github'>()
  const [guestConfirmOpen, setGuestConfirmOpen] = useState(false)
  const configured = configuredAuth()

  useEffect(() => {
    if (!cooldown) return
    const id = setTimeout(() => setCooldown(c => c - 1), 1000)
    return () => clearTimeout(id)
  }, [cooldown])
  useEffect(() => setError(initialError), [initialError])
  useEffect(() => {
    void authClient.availableOAuthProviders().then(setOauthProviders)
  }, [])

  const run = async (action: () => Promise<void>) => {
    setBusy(true)
    setError('')
    try {
      await action()
    } catch (value) {
      setError(value instanceof Error ? value.message : '操作失败，请稍后重试')
    } finally {
      setBusy(false)
    }
  }
  const send = async () => {
    await authClient.sendEmailCode(email)
    setSent(true)
    setCooldown(60)
  }

  const executeAuth = (kind: 'email' | 'google' | 'github') => {
    if (kind === 'email') void run(send)
    else void run(() => authClient.startOAuth(kind))
  }

  const requestWithTerms = (kind: 'email' | 'google' | 'github') => {
    if (termsAccepted) {
      executeAuth(kind)
    } else {
      setPendingAction(kind)
    }
  }

  return (
    <main className="et-app et-login">
      <Link className="et-login-home" href="/" prefetch={false}>
        <ArrowLeft size={16} aria-hidden="true" />
        返回官网
      </Link>
      <section className="et-login-card" aria-labelledby="login-title">
        <header className="et-login-header">
          <img src="/favicon.svg" alt="" className="et-login-penguin" width="56" height="56" />
          <h1 id="login-title">{sent ? '输入邮箱验证码' : '登录 EveryTalk'}</h1>
          <p className="et-muted">{sent ? '请查收邮件，并输入其中的验证码。' : '登录后可在不同设备间同步配置和对话记录。'}</p>
        </header>
        {!configured && <p className="et-notice" role="alert">账号服务尚未配置，请查看部署说明。</p>}
        <form
          onSubmit={event => {
            event.preventDefault()
            if (!sent) {
              requestWithTerms('email')
              return
            }
            void run(async () => {
              onLogin(await authClient.verifyEmailCode(email, code))
            })
          }}
        >
          <label>
            邮箱地址
            <span className="et-input-field">
              <Mail size={18} aria-hidden="true" />
              <input
                type="email"
                required
                autoComplete="email"
                value={email}
                disabled={busy || sent}
                onChange={event => setEmail(event.target.value)}
                placeholder="you@example.com"
              />
            </span>
          </label>
          {sent && (
            <label>
              邮箱验证码
              <span className="et-input-field">
                <KeyRound size={18} aria-hidden="true" />
                <input
                  required
                  autoFocus
                  autoComplete="one-time-code"
                  inputMode="numeric"
                  value={code}
                  onChange={event => setCode(event.target.value)}
                  placeholder="输入邮件中的验证码"
                />
              </span>
            </label>
          )}
          {error && <p className="et-error" role="alert">{error}</p>}
          <button type="submit" className="et-primary et-login-submit" disabled={busy || !configured}>
            {busy ? '处理中…' : sent ? '登录' : '发送验证码'}
            {!busy && <ArrowRight size={18} aria-hidden="true" />}
          </button>
          {sent && (
            <div className="et-inline">
              <button type="button" disabled={busy || cooldown > 0} onClick={() => void run(send)}>
                {cooldown ? `${cooldown} 秒后重新发送` : '重新发送'}
              </button>
              <button
                type="button"
                disabled={busy}
                onClick={() => {
                  setSent(false)
                  setCode('')
                }}
              >
                更换邮箱
              </button>
            </div>
          )}
        </form>
        {!sent && oauthProviders.size > 0 && (
          <>
            <div className="et-divider">或</div>
            <div className="et-oauth">
              {oauthProviders.has('google') && (
                <button
                  type="button"
                  className="et-outline et-oauth-button"
                  aria-label="使用 Google 登录"
                  disabled={busy}
                  onClick={() => requestWithTerms('google')}
                >
                  {/* 复用安卓 ic_google_sign_in 的品牌原色，不做主题着色。 */}
                  <svg viewBox="0 0 24 24" width="22" height="22" aria-hidden="true">
                    <path fill="#4285F4" d="M22.56,12.25c0,-0.73 -0.06,-1.42 -0.19,-2.09H12v3.96h5.92c-0.26,1.28 -1.04,2.36 -2.21,3.09v2.57h3.57c2.08,-1.92 3.28,-4.74 3.28,-7.53z" />
                    <path fill="#34A853" d="M12,23c2.97,0 5.46,-0.98 7.28,-2.67l-3.57,-2.77c-0.98,0.66 -2.23,1.06 -3.71,1.06c-2.87,0 -5.3,-1.94 -6.17,-4.54H2.15v2.84C3.96,20.53 7.68,23 12,23z" />
                    <path fill="#FBBC05" d="M5.83,14.09c-0.22,-0.66 -0.35,-1.36 -0.35,-2.09s0.13,-1.43 0.35,-2.09V7.07H2.15C1.4,8.55 1,10.22 1,12s0.4,3.45 1.15,4.93l3.68,-2.84z" />
                    <path fill="#EA4335" d="M12,5.38c1.62,0 3.06,0.56 4.21,1.64l3.15,-3.15C17.45,2.09 14.97,1 12,1C7.68,1 3.96,3.47 2.15,7.07l3.68,2.84c0.87,-2.6 3.3,-4.53 6.17,-4.53z" />
                  </svg>
                </button>
              )}
              {oauthProviders.has('github') && (
                <button
                  type="button"
                  className="et-outline et-oauth-button"
                  aria-label="使用 GitHub 登录"
                  disabled={busy}
                  onClick={() => requestWithTerms('github')}
                >
                  {/* 复用安卓 ic_github 的 Octocat 轮廓，在深浅主题中使用对应前景色。 */}
                  <svg viewBox="0 0 24 24" width="22" height="22" fill="currentColor" aria-hidden="true">
                    <path d="M12 0.297c-6.63 0-12 5.373-12 12 0 5.303 3.438 9.8 8.205 11.385 0.6 0.113 0.82-0.258 0.82-0.577 0-0.285-0.01-1.04-0.015-2.04-3.338 0.724-4.042-1.61-4.042-1.61C4.422 18.07 3.633 17.7 3.633 17.7c-1.087-0.744 0.084-0.729 0.084-0.729 1.205 0.084 1.838 1.236 1.838 1.236 1.07 1.835 2.809 1.305 3.495 0.998 0.108-0.776 0.417-1.305 0.76-1.605-2.665-0.3-5.466-1.332-5.466-5.93 0-1.31 0.465-2.38 1.235-3.22-0.135-0.303-0.54-1.523 0.105-3.176 0 0 1.005-0.322 3.3 1.23 0.96-0.267 1.98-0.399 3-0.405 1.02 0.006 2.04 0.138 3 0.405 2.28-1.552 3.285-1.23 3.285-1.23 0.645 1.653 0.24 2.873 0.12 3.176 0.765 0.84 1.23 1.91 1.23 3.22 0 4.61-2.805 5.625-5.475 5.92 0.42 0.36 0.81 1.096 0.81 2.22 0 1.606-0.015 2.896-0.015 3.286 0 0.315 0.21 0.69 0.825 0.57C20.565 22.092 24 17.592 24 12.297c0-6.627-5.373-12-12-12" />
                  </svg>
                </button>
              )}
            </div>
          </>
        )}
        <button type="button" className="et-login-guest" onClick={() => setGuestConfirmOpen(true)}>
          不登录继续使用
        </button>
        <p className="et-login-foot">
          登录即表示同意 <Link href="/terms-of-service" prefetch={false}>服务条款</Link> 与 <Link href="/privacy-policy" prefetch={false}>隐私政策</Link>
        </p>
      </section>

      {/* 条款确认弹窗（对齐安卓端 AccountScreen.kt） */}
      {pendingAction && (
        <div className="et-modal-backdrop" onClick={e => { if (e.target === e.currentTarget) setPendingAction(undefined) }}>
          <section role="dialog" aria-modal="true" aria-label="确认服务条款" className="et-dialog">
            <div className="et-dialog-header is-centered">
              <div>
                <h3>服务条款与隐私说明</h3>
                <p>继续登录即表示您同意 EveryTalk 服务条款与隐私政策，端到端加密密钥仅由您本人掌握。</p>
              </div>
            </div>
            <div className="et-dialog-actions">
              <button type="button" className="et-dialog-cancel" onClick={() => setPendingAction(undefined)}>
                取消
              </button>
              <button
                type="button"
                className="et-dialog-confirm"
                onClick={() => {
                  const action = pendingAction
                  setTermsAccepted(true)
                  setPendingAction(undefined)
                  executeAuth(action)
                }}
              >
                同意并继续
              </button>
            </div>
          </section>
        </div>
      )}

      {/* 免登录确认弹窗（对齐安卓端 AccountScreen.kt） */}
      {guestConfirmOpen && (
        <div className="et-modal-backdrop" onClick={e => { if (e.target === e.currentTarget) setGuestConfirmOpen(false) }}>
          <section role="dialog" aria-modal="true" aria-label="不登录继续使用" className="et-dialog">
            <div className="et-dialog-header is-centered">
              <div>
                <h3>不登录继续使用？</h3>
                <p>您的配置、对话历史与附件仅保存在当前浏览器本地，不会同步至其他设备，清理浏览器数据将导致丢失。</p>
              </div>
            </div>
            <div className="et-dialog-actions">
              <button type="button" className="et-dialog-cancel" onClick={() => setGuestConfirmOpen(false)}>
                返回登录
              </button>
              <button
                type="button"
                className="et-dialog-confirm"
                onClick={() => {
                  setGuestConfirmOpen(false)
                  onLogin(LOCAL_PREVIEW_SESSION)
                }}
              >
                继续使用
              </button>
            </div>
          </section>
        </div>
      )}
    </main>
  )
}
