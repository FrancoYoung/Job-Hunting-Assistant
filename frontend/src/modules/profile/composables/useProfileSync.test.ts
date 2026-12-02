import { describe, expect, it, vi } from 'vitest'
vi.mock('@/modules/account', () => ({ useAccountSession: vi.fn() }))
import { createProfileSync } from './useProfileSync'
import { createProfileDraft } from './useProfileDraft'
import { emptyProfile, newExperience } from '../domain/profile'
import type { ProfileDocument } from '../api/types'

function setup() {
  const values = new Map<string, string>()
  const draft = createProfileDraft({ getItem: key => values.get(key) ?? null, setItem: (key, value) => { values.set(key, value) }, removeItem: key => { values.delete(key) } }, async action => action())
  draft.reload()
  let remote = emptyProfile(), epoch: number | null = 1
  const api = {
    load: vi.fn(async () => structuredClone(remote)),
    preview: vi.fn(async (guest: ProfileDocument) => ({ account: structuredClone(remote), guest, conflict: remote.revision > 0 })),
    save: vi.fn(async (document: ProfileDocument, revision: number) => { remote = { ...structuredClone(document), profileId: 'account', revision: revision + 1 }; return structuredClone(remote) }),
    merge: vi.fn(async () => structuredClone(remote)),
  }
  return { draft, api, sync: createProfileSync(draft, api, () => epoch), remote: (doc: ProfileDocument) => { remote = doc }, identity: (value: number | null) => { epoch = value } }
}
describe('经历库自动保存协调', () => {
  it('空编辑器自动载入账号经历，普通修改只保存一次，无需替换确认', async () => {
    const { sync, draft, api, remote } = setup()
    const document = emptyProfile(); document.revision = 4
    document.experiences = [{ ...newExperience('PROJECT'), title: '虚构课程项目', originalText: '负责页面开发。', confirmed: true }]
    remote(document); await sync.initialize()
    expect(draft.state.document.experiences[0]?.title).toBe('虚构课程项目')
    expect(sync.synced.value).toBe(true); expect(draft.state.dirty).toBe(false)
    draft.state.document.experiences[0]!.originalText += '完成演示。'; draft.touch()
    expect(await sync.flush()).toBe(true)
    expect(api.save).toHaveBeenCalledTimes(1); expect(api.save.mock.calls[0]?.[1]).toBe(4)
    expect(sync.preview.value).toBeNull()
    await sync.flush(); expect(api.save).toHaveBeenCalledTimes(1)
  })
  it('不明来源的本机资料不会自动覆盖空账号', async () => {
    const { sync, draft, api } = setup()
    draft.state.document.basics.name = '原本机资料'; draft.touch(); await draft.save()
    await sync.initialize(); expect(sync.needsReview.value).toBe(true)
    draft.state.document.basics.city = '杭州'; draft.touch()
    expect(await sync.flush()).toBe(false)
    expect(api.save).not.toHaveBeenCalled(); expect(sync.preview.value).not.toBeNull()
    await sync.confirm('REPLACE'); expect(api.save).toHaveBeenCalledTimes(1)
  })
  it('账号已保存的资料在本机备份尚未完成时也视为已同步', async () => {
    const { sync, draft, api, remote } = setup()
    const document = emptyProfile()
    document.basics.name = '账号中的虚构同学'
    document.revision = 4
    remote(document)
    let finishBackup!: () => void
    vi.spyOn(draft, 'save').mockImplementationOnce(() => new Promise(resolve => { finishBackup = resolve }))

    const initializing = sync.initialize()
    await Promise.resolve()
    expect(draft.state.dirty).toBe(true)
    expect(sync.synced.value).toBe(true)
    expect(api.save).not.toHaveBeenCalled()
    finishBackup()
    await initializing
  })
  it('输入发生在初次读取期间也能继续保存，不会被迟到响应覆盖', async () => {
    const { sync, draft, api } = setup()
    let resolve!: (value: ProfileDocument) => void
    api.load.mockImplementationOnce(() => new Promise(done => { resolve = done }))
    const init = sync.initialize()
    draft.state.document.basics.name = '新输入'; draft.touch(); resolve(emptyProfile()); await init
    expect(draft.state.document.basics.name).toBe('新输入'); expect(sync.ready.value).toBe(true)
    expect(await sync.flush()).toBe(true)
  })
  it('读取期间切换身份会丢弃旧账号响应', async () => {
    const { sync, draft, api, identity } = setup()
    let resolve!: (value: ProfileDocument) => void
    api.load.mockImplementationOnce(() => new Promise(done => { resolve = done }))
    const init = sync.initialize(), old = emptyProfile(); old.basics.name = '旧账号'
    identity(2); resolve(old); await init
    expect(draft.state.document.basics.name).toBe(''); expect(sync.synced.value).toBe(false)
  })
  it('网络失败保留本机备份，重试可恢复且不会声称提前成功', async () => {
    const { sync, draft, api } = setup()
    await sync.initialize(); draft.state.document.basics.name = '待保存'; draft.touch()
    api.save.mockRejectedValueOnce(new Error('网络中断'))
    expect(await sync.flush()).toBe(false); expect(sync.error.value).toContain('网络中断')
    expect(draft.state.saved).toBe(true); expect(sync.synced.value).toBe(false)
    expect(await sync.flush()).toBe(true); expect(sync.error.value).toBe('')
  })
  it('读取失败后显示可重试错误，不发起账号写入', async () => {
    const { sync, api } = setup(); api.load.mockRejectedValueOnce(new Error('读取失败'))
    await sync.initialize(); expect(sync.error.value).toBe('读取失败')
    expect(sync.ready.value).toBe(false); expect(api.save).not.toHaveBeenCalled()
  })
  it('服务端的空 importId 和 JSON 属性顺序不触发伪冲突或重复保存', async () => {
    const { sync, draft, api, remote } = setup()
    draft.state.document.experiences = [{ ...newExperience('PROJECT'), title: '测试项目', originalText: '开发页面。', confirmed: true }]
    draft.touch(); await draft.save()
    const saved = draft.copy(); saved.revision = 9; saved.experiences[0]!.source.importId = null
    saved.basics = { confirmed: false, city: '', email: '', phone: '', name: '' }
    remote(saved); await sync.initialize()
    expect(sync.synced.value).toBe(true); expect(sync.needsReview.value).toBe(false)
    await sync.flush(); expect(api.save).not.toHaveBeenCalled()
  })
})
