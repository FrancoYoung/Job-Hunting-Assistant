import { accountRequest as request } from './accountRequest'

export type Outfit = 'none' | 'dark-suit' | 'gray-suit'
export interface OutfitOptions { outfit: Outfit; outfitScale: number; outfitX: number; outfitY: number }
export interface PhotoVariant extends OutfitOptions { width: number; height: number; background: string; beauty: number }
export interface PhotoAsset {
  id: string; createdAt: string; originalAvailable: boolean
  preview: PhotoVariant | null; saved: PhotoVariant | null
}
export interface PhotoOptions extends Partial<OutfitOptions> { size: 'one-inch' | 'two-inch'; background: string; beauty: number }
export interface PhotoSession { engineAvailable: boolean; outfitAvailable: boolean; csrfHeader: string; csrfToken: string; mode: string }
const root = '/api/ai-tools/photos'
let session: PhotoSession | null = null

export async function openPhotoSession(): Promise<PhotoSession> {
  session = await request<PhotoSession>(`${root}/session`)
  return session
}
async function mutate<T>(url: string, init: RequestInit): Promise<T> {
  return request<T>(url, init)
}
export const listPhotos = () => request<PhotoAsset[]>(root)
export const uploadPhoto = (image: Blob) => mutate<PhotoAsset>(root, {
  method: 'POST', headers: { 'Content-Type': image.type }, body: image,
})
export const generatePhoto = (id: string, options: PhotoOptions) => mutate<PhotoAsset>(`${root}/${encodeURIComponent(id)}/generate`, {
  method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(options),
})
export interface PhotoStroke { kind: 'region' | 'brush'; mode: 'erase' | 'restore'; x: number; y: number; radius: number }
export interface PhotoCrop { x: number; y: number; width: number; height: number }
export interface PhotoEdit {
  size: 'one-inch' | 'two-inch'; background: string; outfit: Outfit
  scale: number; x: number; y: number; rotation: number; collar: number; feather: number
  edits: PhotoStroke[]; crop: PhotoCrop
}
export interface GarmentLayer { image: string; x: number; y: number; width: number; height: number }
export interface PhotoLayers {
  width: number; height: number; source: string; mask: string; matte: string; locked: string; neck: string
  anchorX: number; anchorY: number; chin: number; neckBottom: number
  garments: Record<'dark-suit' | 'gray-suit', GarmentLayer>
}
export const preparePhotoEditor = (id: string) => mutate<PhotoLayers>(`${root}/${encodeURIComponent(id)}/editor`, { method: 'POST' })
export const renderPhotoEditor = (id: string, commands: PhotoEdit) => mutate<PhotoAsset>(`${root}/${encodeURIComponent(id)}/editor/render`, {
  method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(commands),
})
export const savePhoto = (id: string) => mutate<PhotoAsset>(`${root}/${encodeURIComponent(id)}/save`, { method: 'POST' })
export const deleteOriginal = (id: string) => mutate<PhotoAsset>(`${root}/${encodeURIComponent(id)}/original`, { method: 'DELETE' })
export const deletePhoto = (id: string) => mutate<void>(`${root}/${encodeURIComponent(id)}`, { method: 'DELETE' })
export const photoImageUrl = (id: string, kind: 'original' | 'preview' | 'saved', revision = 0, download = false) =>
  `${root}/${encodeURIComponent(id)}/images/${kind}?v=${revision}&download=${download}`

/** Apply camera orientation and strip metadata before sending to the server. */
export async function preparePhoto(file: File): Promise<Blob> {
  if (!['image/jpeg', 'image/png'].includes(file.type)) throw new Error('请选择 JPG 或 PNG 格式的照片。')
  if (file.size > 8 * 1024 * 1024) throw new Error('照片不能超过 8 MB。')
  const bitmap = await createImageBitmap(file, { imageOrientation: 'from-image' })
  try {
    if (bitmap.width < 100 || bitmap.height < 100 || bitmap.width > 6000 || bitmap.height > 6000 || bitmap.width * bitmap.height > 12_000_000) {
      throw new Error('照片至少 100×100 像素，最多 1200 万像素，单边不超过 6000 像素。')
    }
    const scale = Math.min(1, 2000 / Math.max(bitmap.width, bitmap.height))
    const canvas = document.createElement('canvas')
    canvas.width = Math.floor(bitmap.width * scale); canvas.height = Math.floor(bitmap.height * scale)
    const context = canvas.getContext('2d')
    if (!context) throw new Error('浏览器无法处理图片，请换一个浏览器重试。')
    context.fillStyle = '#ffffff'; context.fillRect(0, 0, canvas.width, canvas.height)
    context.drawImage(bitmap, 0, 0, canvas.width, canvas.height)
    return await new Promise<Blob>((resolve, reject) => canvas.toBlob(
      value => value ? resolve(value) : reject(new Error('图片读取失败，请重试。')), 'image/jpeg', 0.94,
    ))
  } finally { bitmap.close() }
}
