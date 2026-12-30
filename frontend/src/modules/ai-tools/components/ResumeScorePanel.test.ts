// @vitest-environment vue-renderer
import { h, nextTick, shallowRef } from 'vue'
import { afterEach, expect, it, vi } from 'vitest'
import { ApiError } from '@/shared/api/http'
import type { CopilotConversation } from '../api/copilot'
import { createScore, getScorePanel, listScores, type SavedScorePanel, type ScoreReport } from '../api/score'
import ResumeScorePanel from './ResumeScorePanel.vue'

vi.mock('../api/score', () => ({ getScorePanel: vi.fn(), listScores: vi.fn(), createScore: vi.fn(), optimizeScore: vi.fn() }))

import { node, renderer, renderedText, type TestNode } from './vueTestRenderer'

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
function panel(base: CopilotConversation['base'], ...reports: ScoreReport[]): SavedScorePanel {
  return { versionId: base.versionId, revision: base.revision, profileRevision: base.profileRevision,
    targetTitle: '', company: '', sections: [], reports }
}
function elements(root: TestNode, type: string): TestNode[] {
  return [...(root.type === type ? [root] : []), ...root.children.flatMap(child => elements(child, type))]
}
let stop: (() => void) | undefined
afterEach(() => { stop?.(); vi.resetAllMocks() })
function mount(value = conversation('version-one', 'facts-one')) {
  const current = shallowRef(value), root = node(), busy = vi.fn()
  const app = renderer.createApp({ setup: () => () => h(ResumeScorePanel, { conversation: current.value, onBusy: busy }) })
  app.mount(root)
  stop = () => app.unmount()
  const consent = () => elements(root, 'input').at(-1)!
  const authorize = async () => { const box = consent(); box.checked = true; box.listeners.change!(); await nextTick() }
  const click = (label: string) => {
    const button = elements(root, 'button').find(child => renderedText(child) === label)!
    expect(button.props.disabled).toBeFalsy()
    return (button.props.onClick as () => Promise<void>)()
  }
  return { current, root, busy, consent, authorize, click }
}

it('同一会话换版本会立即收起旧评分并读取当前评分', async () => {
  const old = conversation('version-one', 'facts-one'), next = conversation('version-two', 'facts-two')
  let release!: (result: SavedScorePanel) => void
  vi.mocked(getScorePanel).mockResolvedValueOnce(panel(old.base, report(old.base, 31)))
    .mockImplementationOnce(() => new Promise(resolve => { release = resolve }))
  const { current, root } = mount()
  await vi.waitFor(() => expect(renderedText(root)).toContain('基准版本 version-one'))
  current.value = next
  await nextTick()
  expect(getScorePanel).toHaveBeenCalledTimes(2)
  expect(renderedText(root)).not.toContain('基准版本 version-one')
  release(panel(next.base, report(next.base, 87)))
  await vi.waitFor(() => expect(renderedText(root)).toContain('基准版本 version-two'))
})

it.each(['成功', '失败'])('仅事实修订更新时，晚到的旧%s响应不覆盖当前评分', async outcome => {
  let resolveOld!: (result: SavedScorePanel) => void, rejectOld!: (error: Error) => void
  const old = conversation('version-one', 'facts-one'), next = conversation('version-one', 'facts-two')
  vi.mocked(getScorePanel).mockImplementationOnce(() => new Promise((resolve, reject) => { resolveOld = resolve; rejectOld = reject }))
    .mockResolvedValueOnce(panel(next.base, report(next.base, 87)))
  const { current, root, busy } = mount()
  current.value = next
  await vi.waitFor(() => expect(renderedText(root)).toContain('事实修订 facts-two'))
  if (outcome === '成功') resolveOld(panel(old.base, report(old.base, 31)))
  else rejectOld(new Error('旧评分请求失败'))
  await Promise.resolve()
  await nextTick()
  expect(renderedText(root)).toContain('事实修订 facts-two')
  expect(renderedText(root)).not.toContain('旧评分请求失败')
  expect(busy.mock.calls).toEqual([[true], [false]])
})

it('自动采纳期间暂停评分，保存后在原对话用新版本、新岗位和新段落标题重新评分', async () => {
  const original = conversation('v3', '9')
  const saved = { ...original.base, versionId: 'v4', revision: 'revision-4' }
  const result = report(saved, 88)
  result.suggestions = [{ id: 's1', dimension: 'clarity', sectionId: 'project', issue: '细节不清', action: '核实职责', kind: 'CONFIRM_FACT', factIds: [] }]
  vi.mocked(getScorePanel).mockResolvedValueOnce({ ...panel(original.base, report(original.base, 25)), targetTitle: '旧岗位' })
    .mockResolvedValueOnce({ ...panel(saved), targetTitle: '测试开发工程师', company: '联想', sections: [{sectionId: 'project', title: '新版项目经历'}] })
  vi.mocked(createScore).mockResolvedValue(result)
  const ui = mount(original)
  await vi.waitFor(() => expect(renderedText(ui.root)).toContain('基准版本 v3'))
  await ui.authorize()
  ui.current.value = { ...original, state: 'ENDED', autoAdoption: {state: 'RUNNING', message: null},
    adoption: {status: 'NOT_ADOPTED', currentVersion: false, resumeId: 'r', versionId: null, versionNumber: 0, label: null, savedAt: null} }
  await nextTick()
  expect(renderedText(ui.root)).toContain('正在保存优化后的简历')
  expect(renderedText(ui.root)).not.toContain('基准版本 v3')
  expect(elements(ui.root, 'button')).toHaveLength(0)
  ui.current.value = { ...ui.current.value, autoAdoption: {state: 'DONE', message: null},
    adoption: { ...ui.current.value.adoption!, status: 'ADOPTED', currentVersion: true, versionId: 'v4', versionNumber: 4 } }
  await vi.waitFor(() => expect(renderedText(ui.root)).toContain('第 4 版'))
  expect(renderedText(ui.root)).toContain('联想 · 测试开发工程师')
  expect(renderedText(ui.root)).not.toContain('旧岗位')
  expect(ui.consent().checked).toBe(false)
  expect(createScore).not.toHaveBeenCalled()
  await ui.authorize()
  await ui.click('开始评分')
  expect(createScore).toHaveBeenCalledWith(original.id, {requestId: expect.any(String), externalProcessingConsent: true,
    expectedVersionId: 'v4', expectedRevision: 'revision-4'})
  expect(renderedText(ui.root)).toContain('基准版本 v4')
  expect(renderedText(ui.root)).toContain('新版项目经历')
  expect(ui.current.value.base.versionId).toBe('v3')
  expect(listScores).not.toHaveBeenCalled()
})

it('评分时被更新会重新读取面板，清掉授权和待重试请求，不自动提交新修订', async () => {
  const {base} = conversation('v4', '9')
  const updated = { ...base, revision: 'manual-save' }
  vi.mocked(getScorePanel).mockResolvedValueOnce(panel(base)).mockResolvedValueOnce(panel(updated))
  vi.mocked(createScore).mockRejectedValueOnce(new ApiError(409, 'STALE_SCORE', '简历发生变化')).mockResolvedValueOnce(report(updated, 99))
  const ui = mount()
  await vi.waitFor(() => expect(ui.consent().props.disabled).toBe(false))
  await ui.authorize()
  await ui.click('开始评分')
  expect(ui.consent().checked).toBe(false)
  expect(renderedText(ui.root)).toContain('重新授权评分')
  expect(renderedText(ui.root)).not.toContain('重试评分')
  expect(getScorePanel).toHaveBeenCalledTimes(2)
  expect(createScore).toHaveBeenCalledTimes(1)
  expect(ui.busy.mock.calls.at(-1)).toEqual([false])
  await ui.authorize()
  await ui.click('开始评分')
  const [first, second] = vi.mocked(createScore).mock.calls
  expect(second[1].requestId).not.toEqual(first[1].requestId)
  expect(second[1].expectedRevision).toBe('manual-save')
})

it('刷新时同一版本发生保存也会清除旧授权和失败请求', async () => {
  const {base} = conversation('v4', '9')
  vi.mocked(getScorePanel).mockResolvedValueOnce(panel(base)).mockResolvedValueOnce(panel({ ...base, revision: 'manual-save' }))
  vi.mocked(createScore).mockRejectedValue(new ApiError(504, 'AI_TIMEOUT', '超时'))
  const ui = mount()
  await vi.waitFor(() => expect(ui.consent().props.disabled).toBe(false))
  await ui.authorize()
  await ui.click('开始评分')
  expect(renderedText(ui.root)).toContain('重试评分')
  await ui.click('刷新评分结果')
  expect(renderedText(ui.root)).not.toContain('重试评分')
  expect(ui.consent().checked).toBe(false)
})

it('自动采纳后旧评分请求即使晚到也不会覆盖最新面板或恢复旧授权', async () => {
  const original = conversation('v3', '9'), saved = { ...original.base, versionId: 'v4', revision: 'new' }
  vi.mocked(getScorePanel).mockResolvedValueOnce(panel(original.base)).mockResolvedValueOnce(panel(saved, report(saved, 83)))
  let release!: (result: ScoreReport) => void
  vi.mocked(createScore).mockImplementationOnce(() => new Promise(resolve => { release = resolve }))
  const ui = mount(original)
  await vi.waitFor(() => expect(ui.consent().props.disabled).toBe(false))
  await ui.authorize()
  const late = ui.click('开始评分')
  ui.current.value = { ...original, state: 'ENDED', autoAdoption: {state: 'DONE', message: null},
    adoption: { status: 'ADOPTED', currentVersion: true, resumeId: 'r', versionId: 'v4', versionNumber: 4, label: null, savedAt: null } }
  await vi.waitFor(() => expect(renderedText(ui.root)).toContain('基准版本 v4'))
  release(report(original.base, 33))
  await late
  await nextTick()
  expect(renderedText(ui.root)).not.toContain('基准版本 v3')
  expect(renderedText(ui.root)).toContain('基准版本 v4')
  expect(ui.consent().checked).toBe(false)
  expect(ui.busy.mock.calls).toEqual([[true], [false], [true], [false]])
})

it('最新简历的经历依据确实过期时保留服务端提示，修复后可手动刷新恢复', async () => {
  const {base} = conversation('v4', '9')
  const message = '请在简历编辑页使用最新经历依据，保存后刷新评分结果。'
  vi.mocked(getScorePanel).mockResolvedValueOnce(panel(base))
    .mockRejectedValueOnce(new ApiError(409, 'STALE_SCORE', message)).mockResolvedValueOnce(panel({ ...base, profileRevision: '10' }))
  vi.mocked(createScore).mockRejectedValueOnce(new ApiError(409, 'STALE_SCORE', message))
  const ui = mount()
  await vi.waitFor(() => expect(ui.consent().props.disabled).toBe(false))
  await ui.authorize()
  await ui.click('开始评分')
  expect(renderedText(ui.root)).toContain(message)
  expect(ui.consent().props.disabled).toBe(true)
  expect(getScorePanel).toHaveBeenCalledTimes(2)
  await ui.click('刷新评分结果')
  expect(renderedText(ui.root)).not.toContain(message)
  expect(ui.consent().props.disabled).toBe(false)
  expect(ui.consent().checked).toBe(false)
})

it('手动资料继续读取原对话报告，不传正式简历的版本参数', async () => {
  const input = { ...conversation('local', 'local'), source: 'LOCAL_USER_SUPPLIED' }
  vi.mocked(listScores).mockResolvedValue([report(input.base, 45)])
  vi.mocked(createScore).mockResolvedValue(report(input.base, 75))
  const ui = mount(input)
  await vi.waitFor(() => expect(renderedText(ui.root)).toContain('基准版本 local'))
  await ui.authorize()
  await ui.click('重新评分')
  expect(createScore).toHaveBeenCalledWith(input.id, {requestId: expect.any(String), externalProcessingConsent: true})
  expect(getScorePanel).not.toHaveBeenCalled()
})
