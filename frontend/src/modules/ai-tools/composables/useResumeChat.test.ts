import { createRenderer, reactive, ref } from 'vue'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { CopilotConversation, CopilotInfo } from '../api/copilot'
import type { createWorkspace } from './useWorkspace'
const test = vi.hoisted(() => ({ route: null as unknown, workspace: null as unknown, epoch: null as unknown,
  get: vi.fn(), send: vi.fn(), sync: vi.fn(), finish: vi.fn(), push: vi.fn() }))
vi.mock('vue-router', () => ({ useRoute: () => test.route, useRouter: () => ({ replace: test.push, push: test.push }) }))
vi.mock('@/modules/account', () => ({ useAccountSession: () => ({ epoch: test.epoch }), useJobJourney: () => ({ conversation: vi.fn() }) }))
vi.mock('@/modules/resume', () => ({ getResume: vi.fn() }))
vi.mock('./useWorkspace', () => ({ useWorkspace: () => test.workspace }))
vi.mock('../api/copilot', () => ({ getConversation: test.get, sendCopilotMessage: test.send, endCopilot: test.finish,
  startCopilot: vi.fn(), analyzeExperiences: vi.fn(), deleteConversation: vi.fn(), syncCopilotAnswers: test.sync }))
vi.mock('../api/stream', () => ({ streamCopilotMessage: (id: string, requestId: string, content: string) => test.send(id, requestId, content) }))
import { composeQuestionAnswer, QUESTION_UNCERTAIN, toggleQuestionOptionValues, useResumeChat } from './useResumeChat'

const conversation = (id: string, resumeId: string) => ({ id, state: 'OPEN', source: 'MODULE_SNAPSHOT',
  base: { resumeId, versionId: `v-${resumeId}`, revision: 'rev', targetId: '', sections: [] }, messages: [], result: null }) as unknown as CopilotConversation
const renderer = createRenderer({ insert: () => {}, remove: () => {}, createElement: () => ({}), createText: () => ({}), createComment: () => ({}),
  setText: () => {}, setElementText: () => {}, parentNode: () => null, nextSibling: () => null, patchProp: () => {} })
let stop: (() => void) | undefined
function mount() {
  let model!: ReturnType<typeof useResumeChat>
  const app = renderer.createApp({ setup() { model = useResumeChat(); return () => null } })
  app.mount({}); stop = () => app.unmount(); return model
}
beforeEach(() => {
  vi.clearAllMocks()
  test.route = reactive({ query: { resumeId: 'r1', conversationId: 'c1' } })
  test.epoch = ref(1)
  test.workspace = { resumes: ref([]), conversations: ref([]), info: ref({ configured: true } as CopilotInfo), drafts: new Map(), pending: new Map(), refresh: vi.fn(async () => {}) }
  test.get.mockImplementation(async id => conversation(id, id === 'c1' ? 'r1' : 'r2'))
})
afterEach(() => { stop?.(); stop = undefined })
function change() { (test.route as { query: unknown }).query = { resumeId: 'r2', conversationId: 'c2' } }
describe('会话切换与请求隔离', () => {
  it('结束后的第二次状态查询晚到，不能覆盖另一个简历的会话', async () => {
    const model = mount(); await vi.waitFor(() => expect(model.current.value?.id).toBe('c1'))
    const ended = { ...conversation('c1', 'r1'), state: 'ENDED' as const }
    test.finish.mockResolvedValue(ended)
    let release!: (value: CopilotConversation) => void
    test.get.mockImplementation(id => id === 'c1' ? new Promise(resolve => { release = resolve }) : Promise.resolve(conversation('c2', 'r2')))
    const action = model.act('finish')
    await vi.waitFor(() => expect(release).toBeTypeOf('function'))
    change(); await vi.waitFor(() => expect(model.current.value?.id).toBe('c2'))
    release(ended); await action
    expect(model.current.value?.id).toBe('c2'); expect(model.busy.value).toBe(false)
  })
  it('发送失败后重试使用同一消息 ID，工具页往返也不会丢失待确认请求', async () => {
    const model = mount(); await vi.waitFor(() => expect(model.current.value?.id).toBe('c1'))
    model.message.value = '精简项目描述'; test.send.mockRejectedValueOnce(new Error('网络中断'))
    await model.send()
    expect(model.message.value).toBe('精简项目描述')
    const requestId = test.send.mock.calls[0]![1]
    stop?.(); stop = undefined
    const returned = mount(); await vi.waitFor(() => expect(returned.current.value?.id).toBe('c1'))
    test.send.mockResolvedValue(conversation('c1', 'r1')); await returned.send()
    expect(test.send.mock.calls[1]![1]).toBe(requestId)
    expect(returned.message.value).toBe('')
  })
  it('不同会话有独立草稿，迟到的消息不会写入当前简历', async () => {
    const model = mount(); await vi.waitFor(() => expect(model.current.value?.id).toBe('c1'))
    model.message.value = '仅属于简历一的消息'
    let release!: (value: CopilotConversation) => void
    test.send.mockImplementation(() => new Promise(resolve => { release = resolve }))
    const action = model.send(); change()
    await vi.waitFor(() => expect(model.current.value?.id).toBe('c2'))
    expect(model.message.value).toBe('')
    release(conversation('c1', 'r1')); await action
    expect(model.current.value?.base.resumeId).toBe('r2'); expect(model.message.value).toBe('')
  })
  it('会话与路由指定简历不一致时拒绝展示，不能发送消息', async () => {
    test.get.mockResolvedValue(conversation('c1', 'other'))
    const model = mount(); await vi.waitFor(() => expect(model.error.value).toContain('不属于所选简历'))
    expect(model.current.value).toBeNull(); expect(model.canSend.value).toBe(false)
    expect((test.workspace as ReturnType<typeof createWorkspace>).pending.size).toBe(0)
  })
  it('服务端意外返回其他会话的最终结果时拒绝展示，并保留用户消息', async () => {
    const model = mount(); await vi.waitFor(() => expect(model.current.value?.id).toBe('c1'))
    model.message.value = '只修改这份简历'
    test.send.mockResolvedValue(conversation('other', 'other-resume'))
    await model.send()
    expect(model.current.value?.id).toBe('c1'); expect(model.message.value).toBe('只修改这份简历')
    expect(model.error.value).toContain('不属于当前简历会话')
  })
  it('新一轮问题复用 q1 标识时清空旧答案，避免误带到不同问题', async () => {
    const model = mount(); await vi.waitFor(() => expect(model.current.value?.id).toBe('c1'))
    model.current.value = { ...conversation('c1', 'r1'), questions: [{ id: 'q1', prompt: '旧问题', options: [] }] }
    await vi.waitFor(() => expect(model.current.value?.questions?.[0]?.prompt).toBe('旧问题'))
    model.questionAnswers.value = { q1: '旧答案' }; model.message.value = '请继续'
    test.send.mockResolvedValue({ ...conversation('c1', 'r1'), questions: [{ id: 'q1', prompt: '新的必要信息？', options: [] }] })
    await model.send()
    expect(model.questionAnswers.value).toEqual({})
  })
  it('旧评分请求不能在用户切换会话后强行切回旧会话，即使两者属于同一份简历', async () => {
    const model = mount(); await vi.waitFor(() => expect(model.current.value?.id).toBe('c1'))
    await model.acceptSuggestion(conversation('score-fork', 'r1'), 'different-conversation')
    expect(test.push).not.toHaveBeenCalled()
    let release!: () => void
    ;(test.workspace as ReturnType<typeof createWorkspace>).refresh = vi.fn(() => new Promise<void>(resolve => { release = resolve }))
    const action = model.acceptSuggestion(conversation('score-fork', 'r1'), 'c1')
    change(); await vi.waitFor(() => expect(model.current.value?.id).toBe('c2'))
    release(); await action; expect(test.push).not.toHaveBeenCalled()
  })
})

describe('问题卡片多选', () => {
  it('同一选项再次点击会取消选择，并按顺序合并自定义回答', () => {
    let selected = toggleQuestionOptionValues([], '前端开发')
    selected = toggleQuestionOptionValues(selected, '软件测试')
    expect(selected).toEqual(['前端开发', '软件测试'])
    expect(toggleQuestionOptionValues(selected, '前端开发')).toEqual(['软件测试'])
    expect(composeQuestionAnswer(['软件测试'], '有自动化测试经验')).toBe('软件测试；有自动化测试经验')
  })

  it('暂不确定仍然作为明确回答传递', () => {
    expect(composeQuestionAnswer([], QUESTION_UNCERTAIN)).toBe(QUESTION_UNCERTAIN)
  })

  it('提交多选答案会先自动同步事实，再继续发送下一轮输入', async () => {
    const model = mount(); await vi.waitFor(() => expect(model.current.value?.id).toBe('c1'))
    model.current.value = { ...conversation('c1', 'r1'), questions: [{ id: 'q1', prompt: '希望突出哪些方向？', options: ['前端开发', '自动化测试'] }] }
    await vi.waitFor(() => expect(model.current.value?.questions).toHaveLength(1))
    model.toggleQuestionOption('q1', '前端开发'); model.toggleQuestionOption('q1', '自动化测试')
    const synced = { ...conversation('c1', 'r1'), questions: [] }
    test.sync.mockResolvedValue(synced); test.send.mockResolvedValue(synced)
    await model.submitAnswers()
    expect(test.sync).toHaveBeenCalledWith('c1', [{ id: 'q1', question: '希望突出哪些方向？', answer: '前端开发；自动化测试' }], true)
    expect(test.send).toHaveBeenCalledWith('c1', expect.any(String), expect.stringContaining('前端开发；自动化测试'))
  })
})
