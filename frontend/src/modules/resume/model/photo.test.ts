import { describe, expect, it } from 'vitest'
import { photoCrop, photoPixels, validPhotoSize } from './photo'
import { blankResumeVersion } from './blankDraft'
import { photoTemplate, templateLayout } from './templates'
describe('resume photo geometry', () => {
  it('produces the exact 300 DPI raster for each paper size', () => {
    expect([photoPixels(25), photoPixels(35), photoPixels(49)]).toEqual([295, 413, 579])
    expect(validPhotoSize(19, 35)).toBe(false); expect(validPhotoSize(25, 71)).toBe(false)
    expect(validPhotoSize(25.5, 35)).toBe(false); expect(validPhotoSize(50, 70)).toBe(true)
  })
  it('crops a landscape image without stretching and keeps the chosen focus inside the source', () => {
    const left = photoCrop(1600, 900, 25, 35, 0), right = photoCrop(1600, 900, 25, 35, 100)
    expect(left.sx).toBe(0); expect(right.sx + right.cropWidth).toBeCloseTo(1600)
    expect(left.cropWidth / left.cropHeight).toBeCloseTo(295 / 413)
    expect(left.sy).toBeCloseTo(0)
  })
  it('retains vertical focus for tall photos and clamps zoom and offsets', () => {
    const bottom = photoCrop(600, 1400, 35, 49, 200, 200, 2)
    expect(bottom.sx + bottom.cropWidth).toBeCloseTo(600)
    expect(bottom.sy + bottom.cropHeight).toBeCloseTo(1400)
    expect(bottom.cropWidth / bottom.cropHeight).toBeCloseTo(413 / 579)
    expect(() => photoCrop(600, 1400, NaN, 49)).toThrow()
  })
  it('maps photo variants to existing layouts while starting without sample photos or facts', () => {
    for (const layout of ['minimal', 'campus', 'technical', 'business', 'sidebar']) {
      expect(photoTemplate(`${layout}-photo`)).toBe(true); expect(templateLayout(`${layout}-photo`)).toBe(layout)
      const draft = blankResumeVersion(`${layout}-photo`)
      expect(draft.design.templateId).toBe(`${layout}-photo`)
      expect(draft.design.photo).toBeUndefined(); expect(draft.snapshot.sections).toEqual([])
    }
    expect(photoTemplate('unknown-photo')).toBe(false)
  })
})
