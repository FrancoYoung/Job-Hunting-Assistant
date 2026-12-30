// @vitest-environment vue-renderer
import { createRenderer, markRaw, nextTick, ref } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import { afterEach, expect, it, vi } from 'vitest'
import * as api from '../api/business'
import JobDetailPage from './JobDetailPage.vue'
import JdAnalysisPage from './JdAnalysisPage.vue'

vi.mock('@/modules/account', () => ({
  useAccountSession: () => ({ epoch: ref(1), isAuthenticated: ref(true), user: ref({ role: 'STUDENT' }) }),
  useJobJourney: () => ({ target: vi.fn() }),
}))
vi.mock('../components/PostingEditor.vue', () => ({ default: { render: () => null } }))

// Render the actual page and result panel. Record which element receives focus, even if later removed.
const focus = vi.fn(), scrollIntoView = vi.fn()
class TestNode {
  parent: TestNode | null = null
  children: TestNode[] = []
  props: Record<string, unknown> = {}
  focus = focus
  scrollIntoView = scrollIntoView
  constructor(readonly tag = '', public text = '') { markRaw(this) }
  addEventListener() {}
}
function remove(node: TestNode) {
  if (node.parent) node.parent.children.splice(node.parent.children.indexOf(node), 1)
  node.parent = null
}
function insert(node: TestNode, parent: TestNode, anchor?: TestNode | null) {
  remove(node)
  parent.children.splice(anchor ? parent.children.indexOf(anchor) : parent.children.length, 0, node)
  node.parent = parent
}
const renderer = createRenderer<TestNode, TestNode>({
  insert, remove, createElement: tag => new TestNode(tag),
  createText: text => new TestNode('', text), createComment: () => new TestNode(),
  setText: (node, text) => { node.text = text },
  setElementText: (node, text) => { node.text = text; node.children = [] },
  patchProp: (node, key, _, value) => { node.props[key] = value },
  parentNode: node => node.parent, nextSibling: node => node.parent?.children[node.parent.children.indexOf(node) + 1] ?? null,
  insertStaticContent(html, parent, anchor) {
    const node = new TestNode('', html.replace(/<[^>]*>/g, ''))
    insert(node, parent, anchor)
    return [node, node]
  },
})
const all = (node: TestNode): TestNode[] => [node, ...node.children.flatMap(all)]
const text = (node: TestNode): string => node.text + node.children.map(text).join('')
function button(root: TestNode, label: string) {
  const node = all(root).find(n => n.tag === 'button' && text(n).trim() === label)
  if (!node) throw new Error('未找到按钮 ' + label)
  return node
}
async function click(root: TestNode, label: string) {
  const node = button(root, label)
  expect(node.props.disabled).toBeFalsy()
  const handler = node.props.onClick as () => unknown
  await handler()
  await nextTick()
}
function expectRevealed(root: TestNode, message: string) {
  const panel = all(root).find(n => n.tag === 'section' && n.props['aria-labelledby'] === 'jobs-match-title')
  if (!panel) throw new Error('未显示匹配结果面板')
  expect(text(panel)).toContain(message)
  expect(focus.mock.contexts.at(-1) === panel, '应将焦点移入结果区').toBe(true)
  expect(scrollIntoView.mock.contexts.at(-1) === panel, '应滚动到结果区').toBe(true)
  expect(scrollIntoView).toHaveBeenLastCalledWith(expect.objectContaining({ block: 'start' }))
}

const resource = <T,>(id: string, value: T): api.Resource<T> => ({ id, value, revision: 3, updatedAt: '2026-12-01T12:00:00Z' })
const posting = { ...api.emptyPosting(), title: '测试开发', status: 'ACTIVE' }
const assessment = resource<api.Assessment>('match', { snapshotId: 'snapshot', result: {
  profileId: 'profile', profileRevision: '2', targetId: 'snapshot', targetRevision: '3', normalizationVersion: 'v1',
  rule: { version: 'v1', corePercent: 80, bonusPercent: 20 }, status: 'CALCULATED', score: 100, evidenceCoverage: 100,
  items: [{
    requirement: { id: 'r', key: 'java', label: 'Java', group: 'CORE', weight: 1, requiredLevel: null, sourceQuote: 'Java', learningAdvice: '' },
    status: 'MATCHED', reason: 'SUPPORTED', credit: 1, action: 'USE_EVIDENCE', nextStep: '说明测试用例的设计',
    evidence: [{ key: 'java', factId: 'f', quote: '用 Java 编写单元测试', level: 2, explicitlyAbsent: false }],
  }], rejectedEvidence: [],
} })
const analysis = { assessment, snapshot: resource('snapshot', { sourceType: 'RECRUITMENT', sourceId: 'first', sourceRevision: 3, target: posting }) }
let unmount: (() => void) | undefined
afterEach(() => {
  unmount?.()
  unmount = undefined
  vi.restoreAllMocks()
  vi.clearAllMocks()
  vi.unstubAllGlobals()
})
async function mount(jd = false) {
  vi.stubGlobal('window', { scrollTo: vi.fn() })
  vi.spyOn(api, 'capabilities').mockResolvedValue({ storage: 'MYSQL', aiConfigured: true, sourceConfigured: false })
  vi.spyOn(api, 'profileReadiness').mockResolvedValue({ status: 'READY' })
  vi.spyOn(api, 'getPosting').mockImplementation(async (_, id) => resource(id, { ...posting, title: id }))
  vi.spyOn(api, 'listJdAnalyses').mockResolvedValue([])
  vi.spyOn(api, 'getJd').mockResolvedValue(resource('jd', { status: 'CONFIRMED', candidate: posting, rawText: '测试开发', parser: '', errorCode: '' }))
  const analyze = vi.spyOn(api, 'analyzeTarget').mockResolvedValue(analysis)
  const latest = vi.spyOn(api, 'latestMatch').mockResolvedValue({ assessment, stale: true })
  const component = jd ? JdAnalysisPage : JobDetailPage
  const router = createRouter({ history: createMemoryHistory(), routes: [
    { path: '/jobs/positions/:id', component: JobDetailPage }, { path: '/jobs/jd', component: JdAnalysisPage },
    { path: '/:pathMatch(.*)*', component: JobDetailPage },
  ] })
  await router.push(jd ? '/jobs/jd?analysis=jd' : '/jobs/positions/first')
  const root = new TestNode()
  const app = renderer.createApp(component).use(router)
  app.mount(root)
  unmount = () => app.unmount()
  await vi.waitFor(() => expect(button(root, '分析经历匹配').props.disabled).toBeFalsy())
  function deferMatch() {
    let release!: () => void
    analyze.mockReturnValueOnce(new Promise(resolve => { release = () => resolve(analysis) }))
    return release
  }
  return { root, analyze, latest, router, deferMatch }
}

it('职位匹配完成后定位到真实证据，重新查看结果不会重复分析', async () => {
  const { root, analyze, deferMatch } = await mount()
  const release = deferMatch()
  const pending = click(root, '分析经历匹配')
  await nextTick()
  expect(analyze).toHaveBeenCalledWith('RECRUITMENT', 'first', 3)
  expect(text(root)).toContain('正在核对岗位要求和经历证据')
  expect(focus).not.toHaveBeenCalled()
  release()
  await pending
  expectRevealed(root, '用 Java 编写单元测试')
  focus.mockClear()
  scrollIntoView.mockClear()
  await click(root, '查看匹配结果')
  expectRevealed(root, '100.0')
  expect(analyze).toHaveBeenCalledTimes(1)
})

it.each([
  { page: '职位', type: 'RECRUITMENT', id: 'first' },
  { page: '已确认 JD', type: 'JD', id: 'jd' },
])('$page 查看最近分析直接定位到已有结果并标出过期状态', async ({ type, id }) => {
  const { root, latest, analyze } = await mount(type === 'JD')
  await click(root, '查看最近分析')
  expect(latest).toHaveBeenCalledExactlyOnceWith(type, id)
  expect(analyze).not.toHaveBeenCalled()
  expectRevealed(root, '以下为旧结果')
})

it('分析失败后定位到错误提示，重试成功会移除旧错误', async () => {
  const { root, analyze } = await mount()
  analyze.mockRejectedValueOnce(new Error('档案已更新'))
  await click(root, '分析经历匹配')
  expectRevealed(root, '档案已更新')
  focus.mockClear()
  scrollIntoView.mockClear()
  await click(root, '分析经历匹配')
  expectRevealed(root, '用 Java 编写单元测试')
  expect(text(root)).not.toContain('档案已更新')
})

it('切换职位后迟到的分析既不覆盖新职位也不抢焦点', async () => {
  const { root, analyze, router, deferMatch } = await mount()
  const release = deferMatch()
  const pending = click(root, '分析经历匹配')
  await nextTick()
  expect(analyze).toHaveBeenCalledOnce()
  await router.push('/jobs/positions/second')
  await vi.waitFor(() => expect(text(root)).toContain('second'))
  focus.mockClear()
  scrollIntoView.mockClear()
  release()
  await pending
  expect(text(root)).not.toContain('用 Java 编写单元测试')
  expect(focus).not.toHaveBeenCalled()
  expect(scrollIntoView).not.toHaveBeenCalled()
})

it('重新打开已确认的 JD 后仅主动匹配才定位到结果', async () => {
  const { root, analyze } = await mount(true)
  expect(focus).not.toHaveBeenCalled()
  expect(scrollIntoView).not.toHaveBeenCalled()
  await click(root, '分析经历匹配')
  expect(analyze).toHaveBeenCalledWith('JD', 'jd', 3)
  expectRevealed(root, '用 Java 编写单元测试')
})
