import { App } from '@/src/app'
import '@/src/styles.css'

export const dynamic = 'force-dynamic'

export const metadata = { title: 'EveryTalk · 对话', robots: { index: false, follow: false } }

/** 登录门禁和本地数据库在浏览器中初始化；工作区自行渲染空会话背景。 */
export default function ChatPage() {
  return <App />
}
