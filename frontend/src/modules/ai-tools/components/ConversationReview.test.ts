// @vitest-environment vue-renderer
import { h, nextTick, ref, shallowRef } from 'vue'
import { afterEach, expect, it, vi } from 'vitest'
import { ApiError } from '@/shared/api/http'
import { confirmResume, getResume, getResumePdfFile, type ResumeView } from '@/modules/resume'
import { getConversation, type CopilotConversation } from '../api/copilot'
import ConversationReview from './ConversationReview.vue'
import { node, renderer, renderedText, type TestNode } from './vueTestRenderer'

const epoch = ref(1)
const journeyState = ref({ active: true, resumeId: 'r', targetId: 'target' })
const exported = vi.fn()
vi.mock('@/modules/account', () => ({ useAccountSession: () => ({ epoch }), useJobJourney: () => ({ state: journeyState, resume: vi.fn(), exported }) }))
vi.mock('@/modules/resume', () => ({
  confirmResume: vi.fn(), getResume: vi.fn(), getResumePdfFile: vi.fn(),
  pdfSummary: () => '', startPdfDownload: () => document.createElement('a').click(),
}))
vi.mock('../api/copilot', () => ({ getConversation: vi.fn() }))
vi.mock('vue-router', () => ({ RouterLink: { props: ['to'], template: '<a :data-version="to.query.versionId"><slot /></a>' } }))

function conversation(): CopilotConversation {
  const base = { resumeId: 'r', versionId: 'v1', revision: 'rev', language: 'zh-CN' as const, targetId: '', targetRevision: '', profileRevision: 'p',
    sections: ['a', 'b'].map(id => ({ sectionId: id, title: id, content: '之前', factIds: ['f'] })) }
  return { id: 'c', source: 'MODULE_SNAPSHOT', state: 'ENDED', expiresAt: '', base, messages: [], taskId: 't', errorCode: null, errorMessage: null,
    adoption: { status: 'NOT_ADOPTED', resumeId: 'r', versionId: null, versionNumber: 0, label: null, savedAt: null, currentVersion: false },
    result: { status: 'READY', requirements: [], source: 'MODULE_SNAPSHOT', checks: [], proposal: { taskId: 't', baseRevision: 'rev', baseVersionId: 'v1',
      candidate: { ...base, sections: base.sections.map(s => ({...s, content: '修改后'})) }, changes: [], conflicts: [] } } }
}
function elements(root: TestNode, type: string): TestNode[] {
  return [...(root.type === type ? [root] : []), ...root.children.flatMap(c => elements(c, type))]
}
let stop: (() => void) | undefined
afterEach(() => { stop?.(); stop = undefined; vi.useRealTimers(); vi.unstubAllGlobals(); vi.resetAllMocks() })
function mount(value = conversation()) {
  const current = shallowRef(value), root = node()
  const app = renderer.createApp({ setup: () => () => h(ConversationReview, {
    conversation: current.value, onUpdate: (v: CopilotConversation) => { current.value = v },
  }) })
  app.mount(root); stop = () => app.unmount()
  const boxes = () => elements(root, 'input')
  const submit = () => elements(root, 'button').find(b => /采纳|保存/.test(renderedText(b)))
  return { current, root, boxes, submit }
}
function click(button: TestNode | undefined) { expect(button).toBeDefined(); (button!.props.onClick as () => void)() }
function uncheck(box: TestNode) { box.checked = false; box.listeners.change!() }

it('把修改清单的段落标识替换成对应标题，保留理由中的标点和无关文本', () => {
  const view = conversation()
  const proposal = view.result!.proposal
  proposal.candidate!.sections[0].title = '课程项目'
  proposal.changes = ['a：依据目标岗位（companyTarget）调整表达', '说明：保留原文']
  proposal.conflicts = ['a: 请核对本人职责']
  const text = renderedText(mount(view).root)
  expect(text).toContain('课程项目 · 依据目标岗位调整表达')
  expect(text).toContain('说明：保留原文')
  expect(text).toContain('课程项目 · 请核对本人职责')
  expect(text).not.toContain('companyTarget')
})
it('同一候选刷新保留用户选择，有未完成请求时不会重复确认', async () => {
  const view = conversation()
  vi.mocked(getConversation).mockResolvedValue(view)
  vi.mocked(getResume).mockResolvedValue({revision: 7} as ResumeView)
  let reject!: (e: Error) => void
  vi.mocked(confirmResume).mockImplementation(() => new Promise((_, fail) => { reject = fail }))
  const ui = mount(view)
  uncheck(ui.boxes()[1]!); await nextTick()
  ui.current.value = structuredClone(view); await nextTick()
  expect(ui.boxes().map(x=>x.checked)).toEqual([true, false])
  click(ui.submit()); await vi.waitFor(() => expect(confirmResume).toHaveBeenCalledTimes(1))
  ui.current.value = structuredClone(view); await nextTick()
  expect(ui.boxes().every(x=>x.props.disabled)).toBe(true)
  click(ui.submit()); expect(confirmResume).toHaveBeenCalledTimes(1)
  reject(new ApiError(422,'RESUME_FACT_CHECK_FAILED','复核未通过'))
  await vi.waitFor(() => expect(ui.boxes().every(x=>!x.props.disabled)).toBe(true))
  expect(ui.boxes().map(x=>x.checked)).toEqual([true, false])
})

it.each([new ApiError(409,'RESUME_CONFIRMING','处理中'),new ApiError(0,'NETWORK_ERROR','断网')])('结果未确认时重试沿用冻结的修订和选择', async error => {
  const view = conversation(), ui=mount(view)
  vi.mocked(getConversation).mockResolvedValue(view)
  vi.mocked(getResume).mockResolvedValueOnce({revision: 7} as ResumeView)
  vi.mocked(confirmResume).mockRejectedValue(error)
  click(ui.submit()); await vi.waitFor(() => expect(renderedText(ui.root)).toContain('重试本次确认保存'))
  expect(ui.boxes().every(x=>x.props.disabled)).toBe(true)
  click(ui.submit()); await vi.waitFor(() => expect(confirmResume).toHaveBeenCalledTimes(2))
  expect(vi.mocked(confirmResume).mock.calls[0]).toEqual(['r',7,'t',['a','b']])
  expect(vi.mocked(confirmResume).mock.calls[1]).toEqual(vi.mocked(confirmResume).mock.calls[0])
  expect(getResume).toHaveBeenCalledTimes(1)
})

it('服务端采纳运行时仅轮询，卸载后结束轮询，旧会话不会触发自动确认', async () => {
  vi.useFakeTimers()
  const view = {...conversation(), allowAutonomousChanges: true}
  const ui=mount(view)
  expect(confirmResume).not.toHaveBeenCalled()
  ui.current.value = {...view,autoAdoption:{state:'RUNNING',message:null}}
  vi.mocked(getConversation).mockResolvedValue(ui.current.value)
  await nextTick()
  expect(ui.submit()).toBeUndefined()
  await vi.advanceTimersByTimeAsync(1200)
  expect(getConversation).toHaveBeenCalledTimes(1)
  const signal=vi.mocked(getConversation).mock.calls[0]![1]!
  epoch.value += 1;await nextTick()
  expect(signal.aborted).toBe(true)
  await vi.advanceTimersByTimeAsync(2500)
  stop?.();stop=undefined
  await vi.advanceTimersByTimeAsync(6000)
  expect(getConversation).toHaveBeenCalledTimes(1); expect(confirmResume).not.toHaveBeenCalled()
})

it('采纳结果不可查询时只读；明确自动失败后能手动选择', async () => {
  const base=conversation()
  const ui=mount({...base,adoption:{...base.adoption!,status:'UNAVAILABLE'},autoAdoption:{state:'FAILED',message:'无法发布'}})
  expect(renderedText(ui.root)).toContain('暂时无法确认采纳状态');expect(ui.submit()).toBeUndefined()
  expect(ui.boxes().every(x=>x.props.disabled)).toBe(true)
  ui.current.value={...base,autoAdoption:{state:'FAILED',message:'复核未通过'}};await nextTick()
  expect(renderedText(ui.root)).toContain('复核未通过');expect(ui.submit()).toBeDefined();expect(confirmResume).not.toHaveBeenCalled()
})

it('部分采纳读正式回执；旧回执缺明细或状态未知时只显示候选文本', async () => {
  const record = conversation()
  const receipt = {...record.adoption!, status: 'ADOPTED' as const, versionId: 'v2', selectedSectionIds: ['a']}
  const ui = mount({...record, adoption: receipt})
  expect(ui.boxes().map(box => box.props.checked)).toEqual([true, false])
  expect(renderedText(ui.root)).toContain('b · 未采纳')
  ui.current.value = {...record, adoption: {...receipt, selectedSectionIds: null}}
  await nextTick()
  expect(ui.boxes()).toHaveLength(0); expect(renderedText(ui.root)).toContain('未记录逐段采纳范围')
  ui.current.value = {...record, adoption: {...receipt, status: 'UNAVAILABLE'}}
  await nextTick()
  expect(ui.boxes()).toHaveLength(0); expect(renderedText(ui.root)).toContain('暂时无法确认采纳状态')
})

it('历史入口总是定位到该任务的采纳版本', () => {
  const view = conversation()
  view.adoption = { ...view.adoption!, status: 'ADOPTED', versionId: 'historical-v2', currentVersion: false }
  const ui = mount(view)
  expect(elements(ui.root, 'a').find(link => renderedText(link).includes('查看已保存版本'))?.props['data-version']).toBe('historical-v2')
})

function pdfFile() {
  return { blob: new Blob(['%PDF-']), revision: 'rev2', current: true, pages: 1, lastPageLines: 12 }
}
function downloadFixture() {
  const view = conversation()
  view.adoption = { ...view.adoption!, status: 'ADOPTED', versionId: 'v2' }
  const ui = mount(view)
  const clicked = vi.fn()
  vi.stubGlobal('document', { createElement: () => ({ click: clicked }) })
  const download = elements(ui.root, 'button').find(b => renderedText(b).includes('下载'))!
  return { ...ui, clicked, download: () => (download.props.onClick as () => Promise<void>)() }
}
it.each([
  ['v2', 'target', true],
  ['v3', 'target', false],
  ['v2', 'other', false],
])('当前版本 %s、下载版本绑定岗位 %s 时按实际版本登记向导', async (currentVersionId, targetId, shouldRecord) => {
  const ui = downloadFixture()
  vi.mocked(getResumePdfFile).mockResolvedValue(pdfFile())
  vi.mocked(getResume).mockResolvedValue({ currentVersionId, versions: [{ id: 'v2', snapshot: { targetId, revision: 'rev2' } }] } as ResumeView)
  await ui.download()
  expect(getResumePdfFile).toHaveBeenCalledWith('r', 'v2', undefined)
  expect(ui.clicked).toHaveBeenCalledOnce()
  expect(getResume).toHaveBeenCalledWith('r')
  if (shouldRecord) expect(exported).toHaveBeenCalledWith('r', 'v2', 'target', 'rev2')
  else expect(exported).not.toHaveBeenCalled()
})

it('手动编辑未改变版本号时，旧 PDF 不登记为最新导出', async () => {
  const ui = downloadFixture()
  vi.mocked(getResumePdfFile).mockResolvedValue(pdfFile())
  vi.mocked(getResume).mockResolvedValue({ currentVersionId: 'v2', versions: [{ id: 'v2', snapshot: { targetId: 'target', revision: 'rev3' } }] } as ResumeView)
  await ui.download()
  expect(ui.clicked).toHaveBeenCalledOnce()
  expect(exported).not.toHaveBeenCalled()
  expect(renderedText(ui.root)).toContain('简历有更新')
})
it('PDF 请求失败保留原进度并显示错误，下载后核对失败只提示进度', async () => {
  const ui = downloadFixture()
  vi.mocked(getResumePdfFile).mockRejectedValueOnce(new Error('PDF 服务暂不可用'))
  await ui.download()
  expect(ui.clicked).not.toHaveBeenCalled()
  expect(getResume).not.toHaveBeenCalled()
  expect(renderedText(ui.root)).toContain('PDF 服务暂不可用')
  vi.mocked(getResumePdfFile).mockResolvedValue(pdfFile())
  vi.mocked(getResume).mockRejectedValue(new Error('暂时无法查询'))
  await ui.download()
  expect(ui.clicked).toHaveBeenCalledOnce()
  expect(renderedText(ui.root)).toContain('已发起 PDF 下载，暂时无法核对向导进度')
  expect(exported).not.toHaveBeenCalled()
})
