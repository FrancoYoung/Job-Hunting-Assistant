import { describe, expect, it } from 'vitest'
import { blankSection, documentIssue, move, normalizeDocument } from './document'
import { documentFixture } from './fixtures.test-support'

describe('structured resume inputs', () => {
  it('normalizes optional empties without dropping fact binding or changing text', () => {
    const draft = documentFixture(), entry = draft.sections[0].entries[0]
    entry.subtitle = ''; entry.period = ''; entry.bullets[0].factIds = ['fact-original']; entry.bullets[0].verification = 'CONFIRMED'
    draft.header.contacts.push({ label: '邮箱', value: 'test@example.com', url: '' })
    const result = normalizeDocument(draft)
    expect(result.sections[0].entries[0]).toMatchObject({ subtitle: null, period: null, bullets: entry.bullets })
    expect(result.header.contacts[0].url).toBeNull()
    expect(draft.header.contacts[0].url).toBe('')
  })
  it('moves complete modules with stable ids and rejects out-of-bound moves', () => {
    const draft = documentFixture(), first = draft.sections[0], second = blankSection()
    draft.sections.push(second); move(draft.sections, 1, -1)
    expect(draft.sections.map(value => value.sectionId)).toEqual([second.sectionId, first.sectionId])
    move(draft.sections, 0, -1); expect(draft.sections[0].sectionId).toBe(second.sectionId)
  })
  it('requires content and enforces the frozen readable layout range before saving', () => {
    const draft = documentFixture()
    expect(documentIssue(draft)).toBeNull()
    draft.layout.fontSizePt = 8; expect(documentIssue(draft)).toContain('范围')
    draft.layout.fontSizePt = 10.5; draft.layout.lineHeight = Number.NaN; expect(documentIssue(draft)).toContain('范围')
    draft.layout.lineHeight = 1.15; draft.sections[0].entries[0].bullets[0].text = ' '
    expect(documentIssue(draft)).toContain('描述')
  })
})
