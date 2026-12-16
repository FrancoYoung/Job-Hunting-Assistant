// @vitest-environment vue-renderer
import { h, nextTick, shallowRef } from 'vue'
import { afterEach, expect, it, vi } from 'vitest'
import type { CopilotConversation } from '../api/copilot'
import { listScores, type ScoreReport } from '../api/score'
import ResumeScorePanel from './ResumeScorePanel.vue'

vi.mock('../api/score', () => ({ listScores: vi.fn(), createScore: vi.fn(), optimizeScore: vi.fn() }))

import { node, renderer, renderedText } from './vueTestRenderer'

function conversation(versionId: string, profileRevision: string): CopilotConversation {
  return { id: 'same-session', state: 'OPEN', source: 'MODULE_SNAPSHOT', expiresAt: '', messages: [],
    taskId: null, result: null, errorCode: null, errorMessage: null,
    base: { resumeId: 'r', versionId, revision: 'body', language: 'en', profileRevision, targetId: '', targetRevision: '', sections: [] } }
}
function report(base: CopilotConversation['base'], overall: number): ScoreReport {
  return { id: 'score-' + overall, conversationId: 'same-session', requestId: 'request', createdAt: '', expiresAt: '',
    source: 'MODULE_SNAPSHOT', resumeId: base.resumeId, baseVersionId: base.versionId, baseRevision: base.revision,
    profileRevision: base.profileRevision, target: null, targetStatus: 'NO_TARGET', contextHash: '', rubricVersion: '', model: '',
    overall, dimensions: [], requirements: [], suggestions: [] }
}
let stop: (() => void) | undefined
afterEach(() => { stop?.(); vi.resetAllMocks() })
function mount() {
  const current = shallowRef(conversation('version-one', 'facts-one')), root = node(), busy = vi.fn()
  const app = renderer.createApp({ setup: () => () => h(ResumeScorePanel, { conversation: current.value, onBusy: busy }) })
  app.mount(root)
  stop = () => app.unmount()
  return { current, root, busy }
}

it('同一会话换版本会立即收起旧评分并读取当前评分', async () => {
  const old = conversation('version-one', 'facts-one'), next = conversation('version-two', 'facts-two')
  let release!: (reports: ScoreReport[]) => void
  vi.mocked(listScores).mockResolvedValueOnce([report(old.base, 31)])
    .mockImplementationOnce(() => new Promise(resolve => { release = resolve }))
  const { current, root } = mount()
  await vi.waitFor(() => expect(renderedText(root)).toContain('基准版本 version-one'))
  current.value = next
  await nextTick()
  expect(listScores).toHaveBeenCalledTimes(2)
  expect(renderedText(root)).not.toContain('基准版本 version-one')
  release([report(next.base, 87)])
  await vi.waitFor(() => expect(renderedText(root)).toContain('基准版本 version-two'))
})

it.each(['成功', '失败'])('仅事实修订更新时，晚到的旧%s响应不覆盖当前评分', async outcome => {
  let resolveOld!: (reports: ScoreReport[]) => void, rejectOld!: (error: Error) => void
  const old = conversation('version-one', 'facts-one'), next = conversation('version-one', 'facts-two')
  vi.mocked(listScores).mockImplementationOnce(() => new Promise((resolve, reject) => { resolveOld = resolve; rejectOld = reject }))
    .mockResolvedValueOnce([report(next.base, 87)])
  const { current, root, busy } = mount()
  current.value = next
  await vi.waitFor(() => expect(renderedText(root)).toContain('事实修订 facts-two'))
  if (outcome === '成功') resolveOld([report(old.base, 31)])
  else rejectOld(new Error('旧评分请求失败'))
  await Promise.resolve()
  await nextTick()
  expect(renderedText(root)).toContain('事实修订 facts-two')
  expect(renderedText(root)).not.toContain('旧评分请求失败')
  expect(busy.mock.calls).toEqual([[true], [true], [false]])
})
