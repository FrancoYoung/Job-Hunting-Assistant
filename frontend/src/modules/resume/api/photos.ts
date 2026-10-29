import { ApiError, request } from '@/shared/api/http'
import type { MutationReceipt } from './workspace'
export interface PhotoOption { assetId: string; sha256: string; label: string; widthPx: number; heightPx: number }
export interface PhotoOptions { ready: boolean; items: PhotoOption[] }
export interface PhotoRequest { operationId: string; expectedVersionId: string; expectedRevision: string; assetId: string; expectedSha256: string }
const path = (id: string) => `/api/resume/v1/resumes/${encodeURIComponent(id)}`
export const photoApi = {
  options: (id: string) => request<PhotoOptions>(`${path(id)}/photo-options`),
  apply: (id: string, input: PhotoRequest) => request<MutationReceipt>(`${path(id)}/photo`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(input) }),
  file: async (id: string, assetId: string, sha256: string): Promise<Blob> => {
    let response: Response
    try { response = await fetch(`${path(id)}/photo-options/${encodeURIComponent(assetId)}/file?${new URLSearchParams({ sha256 })}`, { credentials: 'same-origin', cache: 'no-store', redirect: 'error', headers: { Accept: 'image/png, application/json' } }) }
    catch { throw new ApiError(0, 'NETWORK_ERROR', '连接中断') }
    if (!response.ok) {
      let code = 'PHOTO_UNAVAILABLE'
      try { const body = await response.json(); if (typeof body.code === 'string') code = body.code } catch { /* Do not display arbitrary server text. */ }
      throw new ApiError(response.status, code, '照片不可读取')
    }
    if (!response.headers.get('Content-Type')?.startsWith('image/png')) throw new ApiError(502, 'INVALID_CONTENT', '照片格式不符合约定')
    return response.blob()
  },
}
export type PhotoApi = typeof photoApi
export function photoError(error: unknown): string {
  const code = error instanceof ApiError ? error.code : ''
  if (code === 'REVISION_CONFLICT') return '简历已变化，未应用照片；请载入最新内容后重新选择。'
  if (code === 'RESOURCE_NOT_FOUND') return '照片不存在、已删除，或不属于当前账号。'
  if (code === 'PHOTO_CHANGED') return '照片内容已变化，未应用到简历；请刷新照片列表并重新选择。'
  if (code === 'NETWORK_ERROR') return '连接中断，可重试本次应用；不会重复创建修订。'
  return '照片服务暂不可用，已有正文和照片保持不变。'
}
