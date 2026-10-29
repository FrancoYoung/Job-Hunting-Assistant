import { vi } from 'vitest'
import type { SavedResumeRevisionV1 } from '../api/contracts-v1'
import { workspaceApi, type ExportView, type ResumeView, type MutationReceipt, type WorkspaceApi } from '../api/workspace'
import { blankDocument } from './document'

export function documentFixture() {
  const value = blankDocument()
  value.header.name = '测试姓名'; value.header.headline = '测试方向'
  value.sections[0].title = '测试模块'; value.sections[0].entries[0].title = '测试条目'
  value.sections[0].entries[0].bullets[0].text = '仅供状态测试的描述'
  return value
}
export const savedFixture = (revision = 'r1', resumeId = 'resume-1'): SavedResumeRevisionV1 => ({
  ownerUserId: 'owner-1', resumeId, versionId: 'version-1', revision, document: documentFixture(), basis: null,
})
export const viewFixture = (content: SavedResumeRevisionV1 | null = savedFixture()): ResumeView => ({
  resume: { resumeId: content?.resumeId ?? 'resume-1', title: '测试简历', currentVersionId: content?.versionId ?? null,
    currentRevision: content?.revision ?? null, createdAt: '2026-10-28T00:00:00Z', updatedAt: '2026-10-28T00:00:00Z' }, content,
})
export const receiptFixture = (revision = 'r2'): MutationReceipt => ({
  operationId: 'operation-1', kind: 'SAVE', resumeId: 'resume-1', versionId: 'version-1', revision, taskId: null, appliedAt: '2026-10-28T01:00:00Z',
})
export const exportFixture = (changes: Partial<ExportView> = {}): ExportView => ({
  exportId: 'export-1', resumeId: 'resume-1', versionId: 'version-1', revision: 'r1', inputHash: 'input-sha256',
  status: 'SUCCEEDED', errorCode: null, createdAt: '2026-10-28T00:00:00Z', updatedAt: '2026-10-28T00:00:00Z',
  current: true, scope: 'SAVED', pdfSha256: 'pdf-sha256', ...changes,
})
export function apiFixture() {
  return { ...workspaceApi, get: vi.fn<WorkspaceApi['get']>().mockResolvedValue(viewFixture()),
    save: vi.fn<WorkspaceApi['save']>().mockResolvedValue(receiptFixture()),
    revision: vi.fn<WorkspaceApi['revision']>().mockResolvedValue(savedFixture('r2')),
    exports: vi.fn<WorkspaceApi['exports']>().mockResolvedValue([]),
    export: vi.fn<WorkspaceApi['export']>().mockResolvedValue(exportFixture()),
    exportStatus: vi.fn<WorkspaceApi['exportStatus']>().mockResolvedValue(exportFixture()),
    pdf: vi.fn<WorkspaceApi['pdf']>().mockResolvedValue(new Blob(['%PDF-test'], { type: 'application/pdf' })),
  }
}
export function deferred<T>() {
  let resolve!: (value: T) => void, reject!: (cause: unknown) => void
  const promise = new Promise<T>((yes, no) => { resolve = yes; reject = no })
  return { promise, resolve, reject }
}
