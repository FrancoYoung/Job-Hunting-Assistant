import { describe, expect, it } from 'vitest'
import { profileContinuationRedirect } from './continuation-navigation'

const intentId = '12345678-1234-4234-8234-123456789abc'
describe('A conflict entry into the B continuation page', () => {
  it('preserves only the exact intent ID when A links to the unparameterized profile route', () => {
    expect(profileContinuationRedirect({ name: 'ProfilePage', path: '/profile', query: {} }, {
      name: 'AccountContinuationPage', query: { intentId, receipt: 'must-not-leak', body: 'must-not-leak' },
    })).toEqual({ name: 'ProfileContinuationPage', query: { intentId }, replace: true })
  })
  it('does not hijack normal profile navigation or the PDF/preferences routes', () => {
    expect(profileContinuationRedirect({ name: 'ProfilePage' }, { name: 'PreferencesPage', query: { intentId } })).toBeUndefined()
    expect(profileContinuationRedirect({ name: 'PdfImportPage', path: '/profile/import' }, { name: 'AccountContinuationPage', query: { intentId } })).toBeUndefined()
    expect(profileContinuationRedirect({ name: 'PreferencesPage', path: '/profile/preferences' }, { name: 'AccountContinuationPage', query: { intentId } })).toBeUndefined()
    expect(profileContinuationRedirect({ name: 'ProfilePage' }, { name: 'ProfileContinuationPage', query: { intentId } })).toBeUndefined()
  })
  it.each([undefined, null, [intentId], 'https://example.invalid', `${intentId}/extra`, 'not-an-intent'])('does not forward malformed reference %j', value => {
    expect(profileContinuationRedirect({ name: 'ProfilePage' }, { name: 'AccountContinuationPage', query: { intentId: value } })).toBeUndefined()
  })
})
