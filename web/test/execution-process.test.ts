import { describe, expect, test } from 'bun:test'
import {
  buildAiMessageExecution,
  buildExecutionProcessSections,
  buildOrderedExecutionItems,
  formatExecutionDuration,
  formatExecutionStepsSummary,
  normalizeTokenUsage,
  resolveExecutionHeaderTitle,
  serializeTraceToDisplaySegments,
} from '../src/execution-process'
import { parseCloudAgentRun } from '../src/cloud-agent'

describe('执行过程（对齐安卓端 ThinkingUI / ThinkingExecutionTimeline）', () => {
  test('多轮思考与工具调用合并为单个执行过程，不再拆成多个思考过程标题', () => {
    const payload = {
      text: '结论：NekoBox 已归档。',
      reasoning: '想1想2想3想4想5想6想7',
      timestamp: 1_700_000_000_000,
      executionFinishedAt: 1_700_000_018_500,
      displaySegments: [
        { type: 'reasoning', startUtf16: 0, lengthUtf16: 2 },
        { type: 'tool', stepType: 'Search', tool: 'web_search', completed: true },
        { type: 'reasoning', startUtf16: 2, lengthUtf16: 2 },
        { type: 'tool', stepType: 'Web', tool: 'webfetch', completed: true },
        { type: 'reasoning', startUtf16: 4, lengthUtf16: 2 },
        { type: 'tool', stepType: 'Search', tool: 'web_search', completed: true },
        { type: 'reasoning', startUtf16: 6, lengthUtf16: 2 },
        { type: 'content', text: '结论：NekoBox 已归档。' },
      ],
    }

    const view = buildAiMessageExecution('m-nekobox', payload)
    expect(view.hasProcess).toBe(true)
    expect(view.steps).toHaveLength(3)
    expect(view.steps.map(s => s.type)).toEqual(['search', 'web', 'search'])
    expect(view.contentText).toBe('结论：NekoBox 已归档。')
    expect(view.durationMs).toBe(18_500)

    const title = resolveExecutionHeaderTitle({
      isStreaming: false,
      hasToolGroups: true,
      durationMs: view.durationMs,
      steps: view.steps,
      hasReasoning: Boolean(view.reasoningText),
    })
    expect(title).toBe('耗时 18秒')

    const sections = buildExecutionProcessSections(view.reasoningText, view.steps, view.processEvents)
    expect(sections.map(s => s.kind)).toEqual([
      'narrative',
      'toolGroup',
      'narrative',
      'toolGroup',
      'narrative',
      'toolGroup',
      'narrative',
    ])
  })

  test('归档轨迹保留中间旁白并合并连续相同工具调用次数', () => {
    const archivedMessage = {
      text: '我先查一下最终结果',
      reasoning: '先检查',
      executionTrace: [
        { type: 'com.android.everytalk.data.DataClass.ExecutionTraceEvent.Reasoning', text: '先检查' },
        { type: 'com.android.everytalk.data.DataClass.ExecutionTraceEvent.Content', text: '我先查一下' },
        {
          type: 'com.android.everytalk.data.DataClass.ExecutionTraceEvent.Tool',
          step: { id: 't1', type: 'Agent', toolName: 'exec', title: '执行命令', detail: '{"command":"ls -la"}', completed: true },
        },
        {
          type: 'com.android.everytalk.data.DataClass.ExecutionTraceEvent.Tool',
          step: { id: 't2', type: 'Agent', toolName: 'exec', title: '执行命令', detail: '{"command":"ls -la"}', completed: true },
        },
        { type: 'com.android.everytalk.data.DataClass.ExecutionTraceEvent.Content', text: '最终结果' },
      ],
    }

    const view = buildAiMessageExecution('m-archive', { text: '截断正文' }, archivedMessage)
    expect(view.contentText).toBe('最终结果')
    const ordered = buildOrderedExecutionItems(view.reasoningText, view.steps, view.processEvents)
    expect(ordered).toHaveLength(3)
    expect(ordered[1]).toEqual({ kind: 'commentary', text: '我先查一下' })
    expect(ordered[2]?.kind).toBe('step')
    if (ordered[2]?.kind === 'step') {
      expect(ordered[2].entry.invocationCount).toBe(2)
      expect(ordered[2].entry.step.type).toBe('agent')
      expect(ordered[2].entry.step.labels).toEqual(['ls -la'])
    }
  })

  test('耗时和步骤汇总文案与安卓端字符串一致', () => {
    expect(formatExecutionDuration(500)).toBeUndefined()
    expect(formatExecutionDuration(12_000)).toBe('12秒')
    expect(formatExecutionDuration(75_000)).toBe('1分15秒')
    expect(formatExecutionDuration(3_720_000)).toBe('1小时2分')
    expect(formatExecutionStepsSummary([{ type: 'search', count: 2 }])).toBe('搜索了 2 次网页')
    expect(formatExecutionStepsSummary([{ type: 'web', count: 3 }])).toBe('读取了 3 个网页')
    expect(formatExecutionStepsSummary([{ type: 'agent', count: 4 }])).toBe('执行了 4 项服务器操作')
    expect(formatExecutionStepsSummary([{ type: 'tool', count: 2 }])).toBe('调用了 2 个工具')
    expect(formatExecutionStepsSummary([{ type: 'search' }, { type: 'web' }])).toBe('执行了 2 项操作')
  })

  test('流式阶段标题能从等待首个响应平滑切换到正在接收思考与处理计时', () => {
    expect(
      resolveExecutionHeaderTitle({
        isStreaming: true,
        hasToolGroups: false,
        activeStatus: '等待首个响应',
        steps: [],
        hasReasoning: false,
      }),
    ).toBe('等待首个响应')

    expect(
      resolveExecutionHeaderTitle({
        isStreaming: true,
        hasToolGroups: false,
        activeStatus: '等待首个响应',
        steps: [],
        hasReasoning: true,
      }),
    ).toBe('正在接收思考')

    expect(
      resolveExecutionHeaderTitle({
        isStreaming: true,
        hasToolGroups: true,
        activeStatus: '搜索网页',
        durationMs: 4200,
        steps: [{ id: 's1', type: 'search', title: '搜索网页', labels: ['q'], completed: false }],
        hasReasoning: true,
      }),
    ).toBe('正在处理 · 4秒')
  })

  test('网页执行轨迹序列化回传与 Token 用量规范化可完整还原多轮过程', () => {
    const trace = [
      { type: 'reasoning' as const, text: '先思考需求', startedAtMillis: 1000, finishedAtMillis: 2500 },
      {
        type: 'tool' as const,
        step: {
          id: 't1',
          type: 'search' as const,
          toolName: 'web_search',
          title: '搜索网页',
          labels: ['EveryTalk'],
          detail: '{"query":"EveryTalk"}',
          resultPreview: '找到 3 条结果',
          completed: true,
          durationMs: 600,
        },
        startedAtMillis: 2600,
        finishedAtMillis: 3200,
      },
      { type: 'content' as const, text: '我先汇总如下：', startedAtMillis: 3300, finishedAtMillis: 3500 },
      { type: 'reasoning' as const, text: '再次检查正文', startedAtMillis: 3600, finishedAtMillis: 4000 },
      { type: 'content' as const, text: '最终结论文本', startedAtMillis: 4100, finishedAtMillis: 5000 },
    ]
    const displaySegments = serializeTraceToDisplaySegments(trace)
    const view = buildAiMessageExecution('m-web-rt', {
      text: '我先汇总如下：最终结论文本',
      reasoning: '先思考需求\n再次检查正文',
      displaySegments,
      executionStartedAt: 1000,
      executionFinishedAt: 5000,
    })
    expect(view.contentText).toBe('最终结论文本')
    expect(view.steps).toHaveLength(1)
    expect(view.steps[0]?.title).toBe('搜索网页')
    expect(view.processEvents.some(e => e.type === 'content' && e.text === '我先汇总如下：')).toBe(true)

    expect(normalizeTokenUsage({ prompt_tokens: 120, completion_tokens: 45, total_tokens: 165 })).toEqual({
      inputTokens: 120,
      outputTokens: 45,
      totalTokens: 165,
      source: 'MEASURED',
    })
  })

  test('parseCloudAgentRun 保留完整 executionTrace 思考、旁白与标准化工具参数', () => {
    const run = parseCloudAgentRun({
      version: 1,
      id: '11111111-1111-4111-8111-111111111111',
      sessionUuid: '22222222-2222-4222-8222-222222222222',
      assistantMessageUuid: '33333333-3303-4333-8333-333333333333',
      generation: 1,
      cursor: 2,
      status: 'RUNNING',
      snapshot: {
        startedAt: 1700000000000,
        reasoning: '分析中',
        text: '先看目录最终输出',
        executionStatus: '正在执行命令',
        trace: [
          { kind: 'reasoning', text: '分析中', startedAt: 1700000000000, finishedAt: 1700000000500 },
          { kind: 'content', text: '先看目录', startedAt: 1700000000600, finishedAt: 1700000000700 },
          {
            kind: 'tool',
            id: 'call-1',
            name: 'exec',
            arguments: { command: 'ls -la' },
            resultPreview: 'total 12',
            startedAt: 1700000000800,
            finishedAt: 1700000001200,
          },
          { kind: 'content', text: '最终输出', startedAt: 1700000001300 },
        ],
      },
    })
    expect(run).toBeDefined()
    expect(run?.result.executionTrace).toHaveLength(4)
    expect(run?.result.executionSteps?.[0]?.type).toBe('agent')
    expect(run?.result.executionSteps?.[0]?.title).toBe('执行命令')
    expect(run?.result.executionSteps?.[0]?.labels).toEqual(['ls -la'])
  })
})
