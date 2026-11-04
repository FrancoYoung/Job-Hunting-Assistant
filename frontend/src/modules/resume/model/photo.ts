export const photoPresets = [
  { id: 'one-inch', label: '一寸 · 25 × 35 mm', widthMm: 25, heightMm: 35 },
  { id: 'two-inch', label: '二寸 · 35 × 49 mm', widthMm: 35, heightMm: 49 },
]
export const photoPixels = (mm: number) => Math.round(mm * 300 / 25.4)
export function validPhotoSize(width: number, height: number) {
  return Number.isInteger(width) && width >= 20 && width <= 50 && Number.isInteger(height) && height >= 28 && height <= 70
}
/** Cover the requested paper dimensions without stretching the original image. */
export function photoCrop(sourceWidth: number, sourceHeight: number, widthMm: number, heightMm: number, x = 50, y = 50, zoom = 1) {
  if (!validPhotoSize(widthMm, heightMm) || sourceWidth < 1 || sourceHeight < 1 || ![sourceWidth, sourceHeight, x, y, zoom].every(Number.isFinite)) throw new Error('照片尺寸无效。')
  const width = photoPixels(widthMm), height = photoPixels(heightMm)
  const scale = Math.max(width / sourceWidth, height / sourceHeight) * Math.max(1, Math.min(3, zoom))
  const cropWidth = width / scale, cropHeight = height / scale
  return { width, height, sx: (sourceWidth - cropWidth) * Math.max(0, Math.min(100, x)) / 100,
    sy: (sourceHeight - cropHeight) * Math.max(0, Math.min(100, y)) / 100, cropWidth, cropHeight }
}
