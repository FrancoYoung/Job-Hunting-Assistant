import { describe, expect, it, vi } from 'vitest'
import { createProfileDraft } from './useProfileDraft'
import { createAccountProfileSave } from './useAccountProfileSave'
import { emptyProfile } from '../domain/profile'
import type { MigrationPreview, ProfileDocument } from '../api/types'

function setup() {
  const values = new Map<string, string>()
  const draft = createProfileDraft({ getItem: key => values.get(key) ?? null, setItem: (key, value) => { values.set(key, value) }, removeItem: key => { values.delete(key) } }, async action => action())
  draft.reload(); draft.state.document.basics.name = '虚构同学'; draft.touch()
  const api = {
    preview: vi.fn(async (guest: ProfileDocument): Promise<MigrationPreview> => ({ account: emptyProfile(), guest, conflict: false })),
    save: vi.fn(async (document: ProfileDocument, revision: number) => ({ ...document, revision: revision + 1 })),
    merge: vi.fn(async () => ({ ...emptyProfile(), revision: 8 })),
  }
  let epoch: number | null = 1
  const action = createAccountProfileSave(draft, api, () => epoch)
  return { draft, api, action, values, identity: (value: number | null) => { epoch = value } }
}
describe('保存到账号', () => {
  it('首次保存同时保留浏览器备份，并真正写入账号', async () => {
    const { action, draft, api, values } = setup()
    await action.save()
    expect(values.size).toBe(1); expect(draft.state.dirty).toBe(false)
    expect(api.save).toHaveBeenCalledWith(draft.copy(), 0)
    expect(action.message.value).toContain('已保存到账号 · 修订 1')
    expect(action.preview.value).toBeNull(); expect(draft.state.busy).toBe(false)
  })
  it('已有资料必须核对后确认，替换走普通保存并携带账号修订', async () => {
    const { action, api } = setup()
    api.preview.mockImplementation(async guest => ({ guest, account: { ...emptyProfile(), revision: 7 }, conflict: true }))
    await action.save()
    expect(action.preview.value?.account.revision).toBe(7); expect(api.save).not.toHaveBeenCalled()
    await action.confirm('REPLACE')
    expect(api.save.mock.calls[0]?.[1]).toBe(7); expect(api.merge).not.toHaveBeenCalled()
    expect(action.message.value).toContain('修订 8')
  })
  it('内容未变化不会增加账号修订或使既有简历依据失效', async () => {
    const { action, api } = setup()
    api.preview.mockImplementation(async guest => ({ guest, account: { ...guest, profileId: 'account-profile', revision: 7, migrationKeys: ['old'] }, conflict: true }))
    await action.save()
    expect(api.save).not.toHaveBeenCalled(); expect(api.merge).not.toHaveBeenCalled()
    expect(action.preview.value).toBeNull(); expect(action.message.value).toContain('无需重复保存')
  })
  it('从同一账号基线进行日常编辑无需再次确认替换', async () => {
    const { action, api, draft } = setup()
    const original = { ...draft.copy(), revision: 7 }
    action.remember(original)
    draft.state.document.basics.name = '更新姓名'; draft.touch()
    api.preview.mockImplementation(async guest => ({ guest, account: original, conflict: true }))
    await action.save()
    expect(api.save).toHaveBeenCalledWith(expect.anything(), 7)
    expect(action.preview.value).toBeNull()
  })
  it('已知基线遇到其他页面更新时仍要求核对', async () => {
    const { action, api, draft } = setup()
    action.remember({ ...draft.copy(), revision: 7 })
    api.preview.mockImplementation(async guest => ({ guest, account: { ...emptyProfile(), revision: 8 }, conflict: true }))
    await action.save()
    expect(action.preview.value?.account.revision).toBe(8)
    expect(api.save).not.toHaveBeenCalled()
  })
  it('不明来源草稿即便账号为空，也可以强制核对再保存', async () => {
    const { action, api } = setup()
    await action.save(true)
    expect(action.preview.value).not.toBeNull(); expect(api.save).not.toHaveBeenCalled()
    await action.confirm('REPLACE'); expect(api.save).toHaveBeenCalledTimes(1)
  })
  it('仅在用户选择合并时调用既有迁移接口', async () => {
    const { action, api } = setup()
    api.preview.mockImplementation(async guest => ({ guest, account: { ...emptyProfile(), revision: 7 }, conflict: true }))
    await action.save(); await action.confirm('MERGE')
    expect(api.save).not.toHaveBeenCalled(); expect(api.merge).toHaveBeenCalledWith(expect.objectContaining({ expectedRevision: 7, strategy: 'MERGE' }))
  })
  it('预览期间继续输入时保留修改并阻止保存旧内容', async () => {
    const { action, api, draft } = setup()
    api.preview.mockImplementation(async guest => { draft.state.document.basics.name = '更新的虚构姓名'; draft.touch(); return { guest, account: emptyProfile(), conflict: false } })
    await action.save()
    expect(api.save).not.toHaveBeenCalled(); expect(draft.state.dirty).toBe(true)
    expect(action.error.value).toContain('资料已经变化')
  })
  it('预览后资料或身份变化，不能确认旧预览', async () => {
    for (const change of ['draft', 'identity']) {
      const { action, api, draft, identity } = setup()
      api.preview.mockImplementation(async guest => ({ guest, account: { ...emptyProfile(), revision: 7 }, conflict: true }))
      await action.save()
      if (change === 'draft') { draft.state.document.basics.name = '另一个虚构姓名'; draft.touch() } else identity(2)
      await action.confirm('REPLACE')
      expect(api.save).not.toHaveBeenCalled(); expect(action.message.value).toBe(''); expect(action.error.value).not.toBe('')
    }
  })
  it('服务端修订冲突不会声称保存成功，本机备份仍在', async () => {
    const { action, api, values } = setup()
    api.save.mockRejectedValue(new Error('账号资料已在其他页面更新'))
    await action.save()
    expect(action.message.value).toBe(''); expect(action.error.value).toContain('其他页面更新'); expect(values.size).toBe(1)
  })
  it('游客和本机存储失败均不能发出账号写入', async () => {
    const guest = setup(); guest.identity(null); await guest.action.save()
    expect(guest.api.preview).not.toHaveBeenCalled(); expect(guest.api.save).not.toHaveBeenCalled()
    const broken = setup(); vi.spyOn(broken.draft, 'save').mockResolvedValue(undefined)
    await broken.action.save(); expect(broken.api.preview).not.toHaveBeenCalled()
  })
})
