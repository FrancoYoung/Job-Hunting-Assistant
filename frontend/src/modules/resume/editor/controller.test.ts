import { describe, expect, it, vi } from 'vitest'
import { ApiError } from '@/shared/api/http'
import type { MutationReceipt, ResumeView } from '../api/workspace'
import { EditorController } from './controller'
import { cloneDocument } from './document'
import { apiFixture, deferred, documentFixture, receiptFixture, savedFixture, viewFixture } from './fixtures.test-support'

describe('resume editor saved revision boundary', () => {
  it('uses blank inputs for an empty draft, never invented biography', async () => {
    const api = apiFixture(); api.get.mockResolvedValue(viewFixture(null))
    const editor = new EditorController(api); await editor.load('resume-1')
    expect(editor.state.draft.header.name).toBe('')
    expect(editor.state.draft.sections[0].entries[0].bullets[0].text).toBe('')
    expect(editor.dirty).toBe(false)
    await editor.save(true)
    expect(api.save).not.toHaveBeenCalled(); expect(api.export).not.toHaveBeenCalled()
    expect(editor.state.error).toContain('姓名')
  })
  it('reuses the saved revision when nothing changed', async () => {
    const api = apiFixture(), editor = new EditorController(api)
    await editor.load('resume-1'); await editor.save(true)
    expect(api.save).not.toHaveBeenCalled()
    expect(api.export).toHaveBeenCalledWith('resume-1', 'version-1', 'r1')
    expect(editor.saved?.revision).toBe('r1')
    editor.clear()
  })
  it('keeps local inputs and retries an ambiguous failure with the same operation id', async () => {
    const api = apiFixture(), editor = new EditorController(api)
    await editor.load('resume-1'); editor.state.draft.header.name = '修改后的姓名'
    const committed = { ...savedFixture('r2'), document: cloneDocument(editor.state.draft) }
    api.save.mockRejectedValueOnce(new ApiError(0, 'NETWORK_ERROR', '连接中断'))
    api.revision.mockResolvedValue(committed)
    await editor.save(true)
    expect(editor.state.draft.header.name).toBe('修改后的姓名')
    expect(editor.saved?.revision).toBe('r1'); expect(editor.dirty).toBe(true)
    expect(api.export).not.toHaveBeenCalled()
    await editor.save(false)
    expect(api.save.mock.calls[0][1]).toEqual(api.save.mock.calls[1][1])
    expect(editor.saved?.revision).toBe('r2'); expect(editor.dirty).toBe(false)
  })
  it('recovers an uncertain earlier submission before saving edits typed after its response was lost', async () => {
    const api = apiFixture(), editor = new EditorController(api)
    await editor.load('resume-1'); editor.state.draft.header.headline = '已提交但响应丢失'
    const committed = { ...savedFixture('r2'), document: cloneDocument(editor.state.draft) }
    api.save.mockRejectedValueOnce(new ApiError(0, 'NETWORK_ERROR', 'lost')); api.revision.mockResolvedValueOnce(committed)
    await editor.save(false); editor.state.draft.header.headline = '响应丢失后继续输入'
    await editor.save(false)
    expect(api.save.mock.calls[1][1]).toEqual(api.save.mock.calls[0][1])
    expect(editor.saved?.document.header.headline).toBe('已提交但响应丢失')
    expect(editor.state.draft.header.headline).toBe('响应丢失后继续输入'); expect(editor.dirty).toBe(true)
    expect(editor.state.notice).toContain('已核实上次保存')
    const latest = { ...savedFixture('r3'), document: cloneDocument(editor.state.draft) }
    api.save.mockResolvedValueOnce(receiptFixture('r3')); api.revision.mockResolvedValueOnce(latest)
    await editor.save(false)
    expect(api.save.mock.calls[2][1].expectedRevision).toBe('r2')
    expect(api.save.mock.calls[2][1].operationId).not.toBe(api.save.mock.calls[0][1].operationId)
    expect(editor.saved?.revision).toBe('r3'); expect(editor.dirty).toBe(false)
  })
  it('recovers a known commit after revision loading fails even if the current draft is incomplete', async () => {
    const api = apiFixture(), editor = new EditorController(api)
    await editor.load('resume-1'); editor.state.draft.header.name = '上次提交'
    const committed = { ...savedFixture('r2'), document: cloneDocument(editor.state.draft) }
    api.revision.mockRejectedValueOnce(new ApiError(503, 'STORAGE_UNAVAILABLE', 'read failed')).mockResolvedValueOnce(committed)
    await editor.save(false); editor.state.draft.header.name = ''
    await editor.save(false)
    expect(api.save.mock.calls[1][1]).toEqual(api.save.mock.calls[0][1])
    expect(editor.saved?.revision).toBe('r2'); expect(editor.state.draft.header.name).toBe(''); expect(editor.dirty).toBe(true)
  })
  it('does not replace edits typed while saving and compiles only the committed snapshot', async () => {
    const api = apiFixture(), editor = new EditorController(api), save = deferred<MutationReceipt>()
    await editor.load('resume-1'); editor.state.draft.header.name = '提交时的内容'
    const sent = cloneDocument(editor.state.draft)
    api.save.mockReturnValue(save.promise); api.revision.mockResolvedValue({ ...savedFixture('r2'), document: sent })
    const generate = vi.spyOn(editor.preview, 'generate').mockResolvedValue()
    const saving = editor.save(true)
    editor.state.draft.header.name = '保存期间继续输入'
    save.resolve(receiptFixture()); await saving
    expect(api.save.mock.calls[0][1].document.header.name).toBe('提交时的内容')
    expect(editor.state.draft.header.name).toBe('保存期间继续输入')
    expect(editor.saved?.document.header.name).toBe('提交时的内容')
    expect(editor.dirty).toBe(true)
    expect(editor.preview.target?.revision).toBe('r2'); expect(generate).toHaveBeenCalledOnce()
    expect(api.revision).toHaveBeenCalledWith('resume-1', 'version-1', 'r2')
  })
  it('keeps the concurrency base after revision conflict until the user reloads', async () => {
    const api = apiFixture(), editor = new EditorController(api)
    await editor.load('resume-1'); editor.state.draft.header.name = '我的输入'
    api.save.mockRejectedValue(new ApiError(409, 'REVISION_CONFLICT', 'conflict'))
    await editor.save(false)
    expect(editor.saved?.revision).toBe('r1'); expect(editor.state.draft.header.name).toBe('我的输入')
    expect(editor.state.error).toContain('其他页面更新'); expect(editor.dirty).toBe(true)
  })
  it('invalidates private reads and writes when the account or selected resume changes', async () => {
    const api = apiFixture(), editor = new EditorController(api), old = deferred<ResumeView>()
    api.get.mockReturnValueOnce(old.promise).mockResolvedValueOnce(viewFixture(savedFixture('r9', 'resume-2')))
    const first = editor.load('resume-1'); await editor.load('resume-2')
    old.resolve(viewFixture()); await first
    expect(editor.state.view?.resume.resumeId).toBe('resume-2')
    const write = deferred<MutationReceipt>(); api.save.mockReturnValue(write.promise)
    editor.state.draft = documentFixture(); editor.state.draft.header.name = '旧账号输入'
    const saving = editor.save(false); editor.clear(); write.resolve(receiptFixture()); await saving
    expect(editor.state.view).toBeNull(); expect(editor.state.draft.header.name).toBe('')
    expect(api.revision).not.toHaveBeenCalled(); expect(editor.preview.state.url).toBe('')
  })
})
