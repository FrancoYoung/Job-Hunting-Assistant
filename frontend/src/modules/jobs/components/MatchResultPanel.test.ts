import { createSSRApp } from 'vue'
import { renderToString } from 'vue/server-renderer'
import { describe, expect, it } from 'vitest'
import MatchResultPanel from './MatchResultPanel.vue'
import type { MatchItem, MatchResult, MatchView } from '../model/matching'

const result = (): MatchResult => ({
  profileId: 'p-test', profileRevision: 'p-v1', targetId: 't-test', targetRevision: 't-v1',
  normalizationVersion: 'test-v1', rule: { version: 'jobs-match-v1-draft', corePercent: 80, bonusPercent: 20 },
  status: 'CALCULATED', score: 0, evidenceCoverage: 0, rejectedEvidence: [],
  items: [{
    requirement: { id: 'r1', key: 'redis', label: 'Redis 使用经验', group: 'BONUS', weight: 1,
      requiredLevel: null, sourceQuote: '有 Redis 使用经验优先', learningAdvice: '学习缓存与持久化' },
    status: 'UNKNOWN', reason: 'NO_EVIDENCE', credit: 0, evidence: [],
    action: 'SUPPLEMENT_FACTS', nextStep: '如有相关经历，请补充真实职责和实际操作。',
  }],
})
const render = (view: MatchView) => renderToString(createSSRApp(MatchResultPanel, { view }))

describe('岗位匹配结果的解释与状态', () => {
  it('未分析、加载和失败不显示虚构分数', async () => {
    for (const view of [{ state: 'idle' }, { state: 'loading' }, { state: 'error', message: '档案未就绪' }] as MatchView[]) {
      const html = await render(view)
      expect(html).not.toContain('/ 100')
      expect(html).not.toContain('有证据支持的能力匹配度')
    }
    expect(await render({ state: 'error', message: '档案未就绪' })).toContain('档案未就绪')
  })

  it('未知与明确不会分开，补充事实不变成学习建议', async () => {
    const html = await render({ state: 'ready', result: result(), stale: false })
    expect(html).toContain('未找到有效证据，不代表不会')
    expect(html).toContain('补充真实经历')
    expect(html).not.toContain('已明确不满足')
    expect(html).not.toContain('学习缓存与持久化')
    expect(html).toContain('暂无法判断匹配度')
    expect(html).not.toContain('/ 100')
    expect(html).toContain('不代表录用概率')
  })

  it('明确不满足时保留真实零分，并说明混合结果中待核对的数量', async () => {
    const data = result()
    data.items.push({ ...data.items[0], requirement: { ...data.items[0].requirement, id: 'r2', key: 'sql' },
      status: 'UNMET', reason: 'EXPLICIT_ABSENCE', action: 'LEARN' })
    const html = await render({ state: 'ready', result: data, stale: false })
    expect(html).toContain('0.0')
    expect(html).toContain('/ 100')
    expect(html).toContain('已判断 1 / 2 项')
    expect(html).not.toContain('暂无法判断匹配度')
  })
  it('无法计算与零分不同', async () => {
    const data = { ...result(), status: 'NOT_COMPUTABLE' as const, score: null, evidenceCoverage: null, items: [] }
    const html = await render({ state: 'ready', result: data, stale: false })
    expect(html).toContain('暂无可计算的技能要求')
    expect(html).not.toContain('/ 100')
  })

  it('显示原始证据与拒绝提示，并转义外部文本', async () => {
    const data = result()
    data.items[0].evidence = [{ key: 'redis', factId: 'fact-7', quote: '<script>alert(1)</script>', level: null, explicitlyAbsent: false }]
    data.rejectedEvidence = [{ key: 'java', factId: 'missing', reason: 'FACT_NOT_FOUND' }]
    const html = await render({ state: 'ready', result: data, stale: false })
    expect(html).toContain('fact-7')
    expect(html).toContain('查看 1 条事实依据')
    expect(html).toContain('&lt;script&gt;')
    expect(html).not.toContain('<script>')
    expect(html).toContain('未纳入匹配判断')
    expect(html).toContain('有 Redis 使用经验优先')
  })

  it('旧结果明确标记并显示计算依据版本', async () => {
    const html = await render({ state: 'ready', result: result(), stale: true })
    expect(html).toContain('以下为旧结果')
    expect(html).toContain('p-v1')
    expect(html).toContain('t-v1')
    expect(html).toContain('jobs-match-v1-draft')
  })

  it('冲突要求核对，已确认缺口给学习建议，已匹配提供选材提示', async () => {
    const scenarios: Pick<MatchItem, 'status' | 'reason' | 'action' | 'nextStep'>[] = [
      { status: 'UNKNOWN', reason: 'CONFLICT', action: 'RESOLVE_CONFLICT', nextStep: '先核对两条冲突事实。' },
      { status: 'UNMET', reason: 'EXPLICIT_ABSENCE', action: 'LEARN', nextStep: '学习缓存与持久化' },
      { status: 'MATCHED', reason: 'SUPPORTED', action: 'USE_EVIDENCE', nextStep: '保持原有事实。' },
    ]
    for (const scenario of scenarios) {
      const data = result()
      Object.assign(data.items[0], scenario)
      const html = await render({ state: 'ready', result: data, stale: false })
      expect(html).toContain(scenario.nextStep)
      if (scenario.action !== 'RESOLVE_CONFLICT') expect(html).not.toContain('前往个人经历库核对')
    }
  })
})
