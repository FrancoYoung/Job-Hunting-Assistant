import { describe, expect, it, vi } from 'vitest'
import { saveWithRecovery } from './saveRecovery'
import { blankResumeVersion } from './blankDraft'
import type { ResumeSave, ResumeView } from '../api/types'

function fixture() {
  const version = blankResumeVersion('minimal')
  Object.assign(version, { id: 'v1' })
  Object.assign(version.snapshot, { resumeId: 'r1', versionId: 'v1', revision: 's1', profileRevision: 'p1' })
  version.snapshot.sections = [{ sectionId: 'section', title: '课程项目', content: '负责页面开发。', factIds: ['f1'], kind: 'PROJECT' }]
  const body: ResumeSave = { baseRevision: 2, name: '我的简历', ...version }
  const remote: ResumeView = { id: 'r1', name: body.name, revision: 3, currentVersionId: 'v1', versions: [structuredClone(version)], storageMode: 'MYSQL' }
  remote.versions[0]!.snapshot.revision = 's2'
  return { body, remote }
}
describe('自动保存结果核对', () => {
  it('响应丢失时核对完整内容，恢复服务端已完成的保存', async () => {
    const { body, remote } = fixture(), save = vi.fn().mockRejectedValue(new TypeError('network'))
    expect(await saveWithRecovery('r1', body, save, vi.fn().mockResolvedValue(remote))).toBe(remote)
    expect(save).toHaveBeenCalledTimes(1)
  })
  it.each(['content', 'version', 'revision', 'contact', 'target', 'design'])('不会把其他内容当成已保存：%s', async kind => {
    const { body, remote } = fixture(), error = Object.assign(new Error('冲突'), { status: 409 })
    if (kind === 'content') remote.versions[0]!.snapshot.sections[0]!.content += '其他页面修改。'
    if (kind === 'version') remote.currentVersionId = 'v2'
    if (kind === 'revision') remote.revision = 2
    if (kind === 'contact') remote.versions[0]!.contact.email = 'fictional@example.com'
    if (kind === 'target') remote.versions[0]!.snapshot.targetId = 'other-target'
    if (kind === 'design') remote.versions[0]!.design.templateId = 'campus'
    const save = vi.fn().mockRejectedValue(error)
    await expect(saveWithRecovery('r1', body, save, vi.fn().mockResolvedValue(remote))).rejects.toBe(error)
    expect(save).toHaveBeenCalledTimes(1)
  })
  it('参数错误和身份错误不触发恢复读取或重复写入', async () => {
    const { body } = fixture(), read = vi.fn(), error = Object.assign(new Error('参数错误'), { status: 400 })
    await expect(saveWithRecovery('r1', body, vi.fn().mockRejectedValue(error), read)).rejects.toBe(error)
    expect(read).not.toHaveBeenCalled()
  })
})
