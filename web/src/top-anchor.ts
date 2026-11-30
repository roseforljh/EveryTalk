/**
 * 用户气泡置顶定位规划参数与计算结果（对齐安卓端 TopAnchorGeometry.kt / TopAnchorReservePolicy.kt）。
 */
export interface TopAnchorPlanInput {
  /** 消息容器视口高度（px） */
  viewportHeight: number
  /** 容器当前已有内容总高度，不含本次动态附加的置顶预留（px） */
  baseScrollHeight: number
  /** 目标用户消息顶部相对容器内容顶部的偏移（px） */
  anchorTopInContent: number
  /** 目标用户消息自身渲染高度（px） */
  anchorHeight: number
  /** 置顶后期望对齐到视口顶部下方的位置，通常等于消息列表 padding-top（px） */
  targetTopPx: number
  /** 超高用户气泡判定阈值，对齐安卓端 UserBubble 收起态上限 */
  tallAnchorThresholdPx?: number
  /** 超高用户气泡置顶后在顶栏下方保留的底部可见高度，对齐安卓端 96dp */
  tallAnchorVisibleHeightPx?: number
}

export interface TopAnchorScrollPlan {
  /** 置顶目标滚动位置（px） */
  desiredScrollTop: number
  /** 为保证目标能够稳稳停在 targetTopPx 所需追加的底部最小预留空间（px） */
  reservePx: number
}

/**
 * 计算用户消息置顶时的目标 scrollTop 与底部最小预留空间。
 *
 * 相比固定偏移扣减，这里严格依据目标节点在内容区内的真实纵向坐标、容器顶部避让高度
 * 以及扣除现有 reserve 后的真实内容高度来计算，确保：
 * 1. 普通用户气泡顶部紧贴顶栏下方留白起点（与首条消息位置完全一致），绝不钻入顶栏按钮后方；
 * 2. 超高用户气泡保留底部 96px 在顶栏下方，方便同时看见提问末尾与后续回复入口；
 * 3. 首条短消息已自然处于顶栏下方时不再追加无意义的底部滚动空白。
 */
export function computeTopAnchorScrollPlan(input: TopAnchorPlanInput): TopAnchorScrollPlan {
  const viewportHeight = Math.max(0, input.viewportHeight)
  const baseScrollHeight = Math.max(0, input.baseScrollHeight)
  const anchorTopInContent = Math.max(0, input.anchorTopInContent)
  const anchorHeight = Math.max(0, input.anchorHeight)
  const targetTopPx = Math.max(0, input.targetTopPx)
  const tallThreshold = Math.max(
    1,
    input.tallAnchorThresholdPx ?? Math.min(Math.max(Math.round(viewportHeight * 0.32), 180), 320),
  )
  const tallVisibleHeight = Math.max(0, input.tallAnchorVisibleHeightPx ?? 96)

  const anchorPointOffset =
    anchorHeight > tallThreshold ? Math.max(0, anchorHeight - tallVisibleHeight) : 0
  const desiredScrollTop = Math.max(0, Math.round(anchorTopInContent + anchorPointOffset - targetTopPx))

  if (desiredScrollTop <= 0) {
    return { desiredScrollTop: 0, reservePx: 0 }
  }

  const requiredScrollHeight = desiredScrollTop + viewportHeight
  const reservePx = Math.max(0, Math.ceil(requiredScrollHeight - baseScrollHeight))
  return { desiredScrollTop, reservePx }
}
