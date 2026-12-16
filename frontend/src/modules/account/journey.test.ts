import { describe, expect, it } from 'vitest'
import { createJourneyStore, journeyProgress, matchesJourneyConversation, readJourney } from './journey'

function fixture() {
  const values = new Map<string, string>()
  const store = createJourneyStore(() => ({ getItem: key => values.get(key) ?? null, setItem: (key, value) => { values.set(key, value) } }))
  return { store, values }
}
const ready = { completeness: { complete: true, missing: [] }, targetId: 'target-a', loadedTargetId: 'target-a', resumeId: 'resume-a',
  versionId: 'version-a', resumeRevision: 'rev1', resumeTargetId: 'target-a', sections: 2, exported: null }
describe('guided application journey', () => {
  it('isolates each account, preserves progress on reload, and keeps no content or credentials', () => {
    const { store, values } = fixture()
    store.bindOwner('alice'); store.start(3); store.target('target-a'); store.resume('resume-a', 'version-a'); store.reload()
    expect(store.state.value).toMatchObject({ active: true, step: 3, targetId: 'target-a', resumeId: 'resume-a' })
    store.bindOwner('bob'); expect(store.state.value.targetId).toBe('')
    store.bindOwner('alice'); expect(store.state.value.resumeId).toBe('resume-a')
    const keys = Object.keys(JSON.parse([...values.values()][0]!))
    expect(keys.sort()).toEqual(['active', 'conversationId', 'exported', 'resumeId', 'step', 'targetId', 'versionId'])
  })
  it('only transfers the intent to continue from a guest session after login', () => {
    const { store } = fixture()
    store.bindOwner(null); store.start(2); store.target('guest-target'); store.resume('guest-resume', 'guest-version')
    expect(store.state.value.targetId).toBe('')
    store.bindOwner('alice'); expect(store.state.value.active).toBe(true); expect(store.state.value.step).toBe(1)
    expect(store.state.value.resumeId).toBe('')
  })
  it('does not capture ordinary business browsing while guidance is off', () => {
    const { store } = fixture(); store.bindOwner('alice'); store.target('target-a'); store.resume('resume-a', 'v1')
    expect(store.state.value.resumeId).toBe(''); expect(store.state.value.targetId).toBe('')
  })
  it('changing target retains the resume but invalidates previous conversation and PDF completion', () => {
    const { store } = fixture(); store.bindOwner('alice'); store.start(); store.target('target-a'); store.resume('resume-a', 'v1')
    store.conversation('chat-a', 'resume-a', 'v1'); store.exported('resume-a', 'v1', 'target-a', 'rev1'); store.target('target-b')
    expect(store.state.value).toMatchObject({ resumeId: 'resume-a', targetId: 'target-b', conversationId: '', exported: null })
  })
  it('requires a PDF receipt for the exact current resume version and selected target', () => {
    const exported = { resumeId: 'resume-a', versionId: 'version-a', targetId: 'target-a', revision: 'rev1' }
    expect(journeyProgress({ ...ready, exported })).toEqual([true, true, true, true])
    expect(journeyProgress({ ...ready, exported, resumeRevision: 'rev2' })).toEqual([true, true, true, false])
    expect(journeyProgress({ ...ready, exported, versionId: 'version-b' })).toEqual([true, true, true, false])
    expect(journeyProgress({ ...ready, exported, resumeTargetId: 'target-b' })).toEqual([true, true, false, false])
    expect(journeyProgress({ ...ready, exported, loadedTargetId: '' })).toEqual([true, false, false, false])
  })
  it('keeps the first step pending until the saved profile passes its required-field check', () => {
    expect(journeyProgress({ ...ready, completeness: null, sections: 0 })).toEqual([false, true, false, false])
    const missing = [{ field: 'contact' as const, message: '填写并确认至少一种联系方式' }]
    expect(journeyProgress({ ...ready, completeness: { complete: false, missing } })).toEqual([false, true, true, false])
    expect(journeyProgress({ ...ready, completeness: { complete: true, missing } })[0]).toBe(false)
    expect(journeyProgress(ready)).toEqual([true, true, true, false])
  })
  it('rejects old AI suggestions after an in-place edit even when the version ID is unchanged', () => {
    const base = { resumeId: 'resume-a', versionId: 'v1', revision: 'rev1', targetId: 'target-a', targetRevision: 't1' }
    expect(matchesJourneyConversation(base, base, 'target-a')).toBe(true)
    expect(matchesJourneyConversation(base, { ...base, revision: 'rev2' }, 'target-a')).toBe(false)
    expect(matchesJourneyConversation(base, { ...base, targetRevision: 't2' }, 'target-a')).toBe(false)
    expect(matchesJourneyConversation(base, base, 'target-b')).toBe(false)
  })
  it('preserves the chosen résumé and receipt when another conversation is opened in history', () => {
    const { store } = fixture()
    store.bindOwner('alice')
    store.start(4)
    store.target('target-a')
    store.resume('resume-a', 'v2', 'target-a')
    store.conversation('current', 'resume-a', 'v2', 'target-a')
    store.exported('resume-a', 'v2', 'target-a', 'rev1')
    store.conversation('other', 'resume-b', 'v1', 'target-b')
    store.conversation('other-resume', 'resume-b', 'v1', 'target-a')
    store.conversation('old-version', 'resume-a', 'v1', 'target-a')
    expect(store.state.value).toMatchObject({
      targetId: 'target-a', resumeId: 'resume-a', versionId: 'v2', conversationId: 'current',
      exported: { targetId: 'target-a', resumeId: 'resume-a', versionId: 'v2' },
    })
    store.target('target-b')
    store.conversation('previous-job', 'resume-a', 'v2', 'target-a')
    expect(store.state.value.conversationId).toBe('')
  })
  it('a new saved version clears export completion; loading old AI history cannot undo a current export', () => {
    const { store } = fixture(); store.bindOwner('alice'); store.start(); store.target('target-a'); store.resume('resume-a', 'v1')
    store.exported('resume-a', 'v1', 'target-a', 'rev1'); store.resume('resume-a', 'v2'); expect(store.state.value.exported).toBeNull()
    store.exported('resume-a', 'v2', 'target-a', 'rev1'); store.conversation('old-chat', 'resume-a', 'v1', 'target-a')
    expect(store.state.value.versionId).toBe('v2'); expect(store.state.value.exported?.versionId).toBe('v2')
  })
  it('ignores PDF completion from another resume or target', () => {
    const { store } = fixture(); store.bindOwner('alice'); store.start(); store.target('target-a'); store.resume('resume-a', 'v1')
    store.exported('resume-b', 'v1', 'target-a', 'rev1'); expect(store.state.value.exported).toBeNull()
    store.exported('resume-a', 'v1', 'target-b', 'rev1'); expect(store.state.value.exported).toBeNull()
  })
  it('keeps legacy journey references without trusting unversioned or mismatched PDF records', () => {
    const row = { active: true, step: 3, targetId: 't', resumeId: 'r', versionId: 'v', conversationId: 'chat' }
    expect(readJourney({ ...row, exported: { resumeId: 'r', versionId: 'v', targetId: 't' } })).toEqual({ ...row, exported: null })
    expect(readJourney({ ...row, exported: { resumeId: 'r', versionId: 'old', targetId: 't', revision: 'a' } }).exported).toBeNull()
  })
  it('clears a receipt after a same-version edit and ignores older version downloads', () => {
    const { store } = fixture()
    store.bindOwner('alice'); store.start(); store.target('t'); store.resume('r', 'v', 't', 'a')
    store.exported('r', 'v', 't', 'a'); store.reload()
    store.resume('r', 'v', 't', 'a')
    expect(store.state.value.exported?.revision).toBe('a')
    store.resume('r', 'v', 't', 'b')
    expect(store.state.value.exported).toBeNull()
    store.exported('r', 'old', 't', 'a')
    expect(store.state.value.versionId).toBe('v')
    expect(store.state.value.exported).toBeNull()
  })
  it('handles corrupt or unavailable storage without preventing the current journey', () => {
    const store = createJourneyStore(() => { throw new Error('denied') })
    store.bindOwner('alice'); store.start(2); expect(store.state.value.step).toBe(2); expect(store.storageError.value).toBeTruthy()
    expect(readJourney({ step: 99, targetId: 'https://bad.test', resumeId: { name: 'private' }, exported: 'invalid' })).toMatchObject({ step: 1, targetId: '', resumeId: '', exported: null })
  })
})
