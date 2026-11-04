import { describe, expect, it } from 'vitest'
import { catalogTemplates, templateCategories, templatePreview } from './templateCatalog'
import { templates } from './templates'

describe('template catalog', () => {
  it('filters the existing catalog without inventing templates or empty categories', () => {
    expect(catalogTemplates('technical').map(item => item.id)).toEqual(['technical', 'technical-photo'])
    expect(catalogTemplates('campus').map(item => item.id)).toEqual(['minimal', 'campus', 'campus-photo'])
    expect(catalogTemplates('english').map(item => item.id)).toEqual(['english'])
    for (const category of templateCategories) {
      expect(catalogTemplates(category.id).length).toBeGreaterThan(0)
      expect(catalogTemplates(category.id).every(item => templates.includes(item))).toBe(true)
    }
    expect(catalogTemplates('unknown')).toEqual(templates)
  })
  it('adds five distinct photo layouts and permits entering an empty photo draft', () => {
    expect(catalogTemplates('photo').map(item => item.id)).toEqual(['minimal-photo', 'campus-photo', 'technical-photo', 'business-photo', 'sidebar-photo'])
    expect(templates).toHaveLength(11)
  })
  it('uses display-only examples with no confirmed fact references for every supported layout', () => {
    for (const template of templates) {
      const preview = templatePreview(template.id)
      expect(preview.design.templateId).toBe(template.id)
      expect(preview.snapshot.sections.length).toBeGreaterThan(3)
      expect(preview.snapshot.sections.every(section => section.factIds.length === 0)).toBe(true)
      expect(preview.contact.email).toMatch(/\.invalid$/)
    }
    expect(templatePreview('english').snapshot.language).toBe('en')
    expect(templatePreview('campus').snapshot.language).toBe('zh-CN')
  })
})
