import { describe, expect, it } from 'vitest'
import { matchingBlocker, recommendationBlocker } from './availability'

describe('匹配前置条件', () => {
  it('游客始终看到登录门槛，而不是会话过期', () => {
    expect(matchingBlocker(false, 'READY', true)).toContain('登录后')
    expect(matchingBlocker(false, 'READY', true)).not.toContain('过期')
  })
  it('区分等待 B 接入、缺少确认经历、依赖不可用和缺少 AI', () => {
    expect(matchingBlocker(true, 'NOT_READY', true)).toContain('尚未接入')
    expect(matchingBlocker(true, 'EMPTY', true)).toContain('尚无已确认')
    expect(matchingBlocker(true, 'UNAVAILABLE', true)).toContain('刷新')
    expect(matchingBlocker(true, null, true)).toContain('刷新')
    expect(matchingBlocker(true, 'READY', false)).toContain('AI 服务未配置')
    expect(matchingBlocker(true, 'READY', true)).toBe('')
  })

  it('根据已确认经历推荐岗位时可独立于 AI 分析', () => {
    expect(recommendationBlocker(false, 'READY')).toContain('登录')
    expect(recommendationBlocker(true, 'EMPTY')).toBe('')
    expect(matchingBlocker(true, 'EMPTY', true)).toContain('尚无已确认')
    expect(recommendationBlocker(true, 'UNAVAILABLE')).toContain('刷新功能状态')
    expect(recommendationBlocker(true, 'READY')).toBe('')
    expect(matchingBlocker(true, 'READY', false)).toContain('AI 服务未配置')
  })
})
