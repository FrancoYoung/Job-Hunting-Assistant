import { describe, expect, it, vi } from 'vitest'
import { createProfileDraft } from './useProfileDraft'
import { createAccountProfileLoad } from './useAccountProfileLoad'
import { emptyProfile, newExperience } from '../domain/profile'

function setup() {
  const memory = new Map<string, string>()
  const draft = createProfileDraft({ getItem: key => memory.get(key) ?? null, setItem: (key, value) => { memory.set(key, value) }, removeItem: key => { memory.delete(key) } }, async action => action())
  draft.reload(); draft.state.document.basics.name = '本机虚构草稿'; draft.touch()
  const remote = { ...emptyProfile(), revision: 8, experiences: [{ ...newExperience('PROJECT'), title: '账号项目', originalText: '课程实践', confirmed: true }] }
  let epoch: number | null = 1
  const read = vi.fn(async () => remote)
  const action = createAccountProfileLoad(draft, read, () => epoch)
  return { draft, remote, read, action, memory, changeIdentity: () => { epoch = 2 } }
}
describe('从账号读取经历', () => {
  it('先预览不覆盖，确认时备份旧草稿，保留本机修订语义且不写服务端', async () => {
    const { draft, remote, action, memory } = setup()
    await action.inspect()
    expect(draft.state.document.basics.name).toBe('本机虚构草稿')
    await action.confirm()
    expect(draft.state.document.experiences[0]?.title).toBe('账号项目')
    expect(draft.state.document.profileId).not.toBe(remote.profileId)
    expect(draft.state.document.revision).toBe(1)
    expect(draft.state.dirty).toBe(true)
    expect([...memory.values()][0]).toContain('本机虚构草稿')
    expect(action.message.value).toContain('账号资料未因载入而改变')
  })
  it('预览后改动内容或切换账号均阻止载入', async () => {
    for (const kind of ['edit', 'identity']) {
      const { draft, action, changeIdentity } = setup()
      await action.inspect()
      if (kind === 'edit') { draft.state.document.basics.name = '继续编辑'; draft.touch() } else changeIdentity()
      await action.confirm()
      expect(draft.state.document.experiences).toHaveLength(0)
      expect(action.error.value).not.toBe('')
    }
  })
  it('等待请求时切换身份，或本机备份失败，都不覆盖当前草稿', async () => {
    const identity = setup()
    identity.read.mockImplementation(async () => { identity.changeIdentity(); return identity.remote })
    await identity.action.inspect()
    expect(identity.action.preview.value).toBeNull()
    const failed = setup(); await failed.action.inspect()
    vi.spyOn(failed.draft, 'save').mockImplementation(async () => { failed.draft.state.error = '存储已满' })
    await failed.action.confirm()
    expect(failed.draft.state.document.basics.name).toBe('本机虚构草稿')
    expect(failed.action.error.value).toContain('存储已满')
  })
})
