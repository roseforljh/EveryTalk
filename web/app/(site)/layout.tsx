import { Noto_Sans_SC, Space_Grotesk } from 'next/font/google'
import Header from '@/components/layout/Header'
import Footer from '@/components/layout/Footer'
import Atmosphere from '@/components/3d/Atmosphere'
import SmoothScroll from '@/components/ui/SmoothScroll'
import ThemeProvider from '@/components/ui/ThemeProvider'
import LanguageProvider, { LocalizedText } from '@/components/ui/LanguageProvider'

// 中文字体的分片声明很大，只给官网加载；聊天页使用系统字体。
const notoSans = Noto_Sans_SC({
  weight: ['400', '500', '600', '700', '800'],
  preload: false,
  variable: '--font-noto',
})
const spaceGrotesk = Space_Grotesk({
  subsets: ['latin'],
  weight: ['500', '600', '700'],
  variable: '--font-space',
})

/**
 * 官网展示层、字体、主题与语言状态只包围官网路由，不进入聊天页的首屏资源；保持静态生成以支持 CDN 缓存。
 * 外层 display: contents 只负责传递字体变量，不产生布局盒子。
 */
export default function SiteLayout({ children }: { children: React.ReactNode }) {
  return <div className={`${notoSans.variable} ${spaceGrotesk.variable}`} style={{ display: 'contents' }}><ThemeProvider><LanguageProvider>
    <a href="#main-content" className="skip-link"><LocalizedText>跳到内容</LocalizedText></a>
    <Atmosphere />
    <SmoothScroll />
    <Header />
    <main id="main-content">{children}</main>
    <Footer />
  </LanguageProvider></ThemeProvider></div>
}
