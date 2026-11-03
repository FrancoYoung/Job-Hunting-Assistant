import { describe, expect, it } from 'vitest'
import type { CopilotConversation, CopilotResult } from '@/modules/ai-tools'
import { reviewForSnapshot } from './copilotReview'
import { blankResumeVersion } from './blankDraft'

describe('独立 AI 优化返回简历工作台', () => {
  const snapshot = { ...blankResumeVersion('').snapshot, resumeId: 'resume-1', versionId: 'version-1', revision: 'revision-1' }
  const result = { status: 'READY' } as CopilotResult
  const conversation = { source: 'MODULE_SNAPSHOT', base: snapshot, state: 'ENDED', result } as CopilotConversation
  it('仅把同一简历保存版本的已结束候选交给审核，不自动保存', () => {
    expect(reviewForSnapshot(conversation, snapshot)).toBe(result)
  })
  it('拒绝其他简历、历史版本、过期修订与手动来源的候选', () => {
    for (const base of [{ ...snapshot, resumeId: 'other' }, { ...snapshot, versionId: 'old' }, { ...snapshot, revision: 'old' }])
      expect(() => reviewForSnapshot({ ...conversation, base }, snapshot)).toThrow('已变化')
    expect(() => reviewForSnapshot({ ...conversation, source: 'LOCAL_USER_SUPPLIED' }, snapshot)).toThrow('已变化')
    expect(() => reviewForSnapshot({ ...conversation, state: 'OPEN', result: null }, snapshot)).toThrow('尚未生成')
  })
})
