import { afterEach, expect, it, vi } from 'vitest'
import { getResumePdfFile, type ResumePdf } from '../api/client'
import { pdfSummary, startPdfDownload } from './pdf'

const epoch = { value: 1 }
vi.mock('@/modules/account', () => ({ useAccountSession: () => ({ epoch }) }))
function response(body = '%PDF-1.7', headers: Record<string, string> = {}) {
  return new Response(body, { headers: { 'Content-Type': 'application/pdf', 'X-Resume-Revision': 'rev1',
    'X-Resume-Current': 'true', 'X-Resume-Pages': '3', 'X-Resume-Last-Page-Lines': '2', ...headers } })
}
afterEach(() => { epoch.value = 1; vi.unstubAllGlobals(); vi.useRealTimers(); vi.restoreAllMocks() })

it('向服务器传递核对过的修订，展示真实页数和稀疏末页提示', async () => {
  const fetch = vi.fn(async () => response())
  vi.stubGlobal('fetch', fetch)
  const pdf = await getResumePdfFile('r/a', 'v1', 'rev1', true)
  expect(fetch).toHaveBeenCalledWith('/api/resume/r%2Fa/versions/v1/pdf?expectedRevision=rev1&currentOnly=true',
    { credentials: 'same-origin', cache: 'no-store' })
  expect(pdf).toMatchObject({ revision: 'rev1', pages: 3, current: true, lastPageLines: 2 })
  expect(pdfSummary(pdf)).toContain('共 3 页，末页仅 2 行')
  expect(pdfSummary({ pages: 1, lastPageLines: 1 })).toBe('共 1 页')
  expect(pdfSummary({ pages: 3, lastPageLines: 20 })).toBe('共 3 页')
  expect(pdfSummary({ pages: null, lastPageLines: null })).toBe('')
})
it('拒绝过期内容、非当前版本、异常响应和伪装为 PDF 的文本', async () => {
  vi.stubGlobal('fetch', vi.fn()
    .mockResolvedValueOnce(response())
    .mockResolvedValueOnce(response(undefined, { 'X-Resume-Current': 'false' }))
    .mockResolvedValueOnce(new Response(JSON.stringify({ code: 'RESUME_PDF_STALE', message: '内容已变更' }), { status: 409 }))
    .mockResolvedValueOnce(response('error')))
  await expect(getResumePdfFile('r', 'v', 'rev0')).rejects.toMatchObject({ code: 'RESUME_PDF_STALE' })
  await expect(getResumePdfFile('r', 'v', 'rev1', true)).rejects.toMatchObject({ code: 'RESUME_PDF_STALE' })
  await expect(getResumePdfFile('r', 'v')).rejects.toMatchObject({ status: 409, message: '内容已变更' })
  await expect(getResumePdfFile('r', 'v')).rejects.toThrow('内容无效')
})
it('允许历史下载但不冒充当前，响应途中切换账号则停止', async () => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValueOnce(response(undefined, { 'X-Resume-Current': 'false' }))
    .mockImplementationOnce(async () => { epoch.value++; return response() }))
  expect((await getResumePdfFile('r', 'v', 'rev1')).current).toBe(false)
  await expect(getResumePdfFile('r', 'v')).rejects.toThrow('登录身份已变化')
})
it('文件名过滤系统保留字符，下载异常同样释放链接', () => {
  vi.useFakeTimers()
  const link = { href: '', download: '', click: vi.fn().mockImplementation(() => { throw new Error('blocked') }) }
  vi.stubGlobal('document', { createElement: () => link })
  const revoke = vi.spyOn(URL, 'revokeObjectURL')
  expect(() => startPdfDownload({ blob: new Blob(['%PDF-']) } as ResumePdf, '校招/Vue')).toThrow('blocked')
  expect(link.download).toBe('校招-Vue.pdf')
  vi.runOnlyPendingTimers()
  expect(revoke).toHaveBeenCalledWith(link.href)
})
