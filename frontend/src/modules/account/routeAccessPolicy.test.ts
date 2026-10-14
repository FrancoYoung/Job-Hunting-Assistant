import { nextTick, ref } from 'vue'
import { createMemoryHistory, createRouter, type RouteRecordRaw } from 'vue-router'
import { describe, expect, it, vi } from 'vitest'
import type { CurrentUser, SessionStatus } from './api/types'
import { canAccessRoute, installAccountRouteGuards, resolveAccountRedirect, routeAccessPolicy, type AccessSession } from './routeAccessPolicy'

const student: CurrentUser = { userId: 'student-demo', username: 'student_1', role: 'STUDENT' }
const component = { template: '<div />' }
const routes: RouteRecordRaw[] = [
  { path: '/account', name: 'AccountPage', component },
  { path: '/account/continuation', name: 'AccountContinuationPage', component },
  { path: '/profile', name: 'ProfilePage', component },
  { path: '/profile/import', name: 'PdfImportPage', component },
  { path: '/jobs/jd', name: 'JdAnalysisPage', component },
  { path: '/resumes/editor', name: 'ResumeEditorPage', component },
  { path: '/ai-tools', name: 'AiToolsPage', component },
  { path: '/ai-tools/photo', name: 'PhotoPage', component },
  { path: '/admin/users', name: 'UserAdminPage', component },
  { path: '/admin/jobs', name: 'JobAdminPage', component },
  { path: '/:pathMatch(.*)*', component },
]

function setup(initialStatus: SessionStatus = 'ANONYMOUS', initialUser: CurrentUser | null = null) {
  const status = ref<SessionStatus>(initialStatus)
  const user = ref<CurrentUser | null>(initialUser)
  const epoch = ref(0)
  const initialize = vi.fn().mockResolvedValue(undefined)
  const ensureGuest = vi.fn().mockImplementation(async () => { status.value = 'GUEST'; epoch.value += 1 })
  const session: AccessSession = { status, user, epoch, initialize, ensureGuest }
  const router = createRouter({ history: createMemoryHistory(), routes })
  const dispose = installAccountRouteGuards(router, session)
  return { router, status, user, epoch, initialize, ensureGuest, session, dispose }
}

describe('account route policy', () => {
  it('covers the module prefixes while keeping the photo placeholder public', () => {
    expect(routeAccessPolicy('/profile/import')).toBe('GUEST')
    expect(routeAccessPolicy('/jobs/jd')).toBe('GUEST')
    expect(routeAccessPolicy('/resumes/editor')).toBe('USER')
    expect(routeAccessPolicy('/ai-tools')).toBe('USER')
    expect(routeAccessPolicy('/admin/jobs')).toBe('ADMIN')
    expect(routeAccessPolicy('/ai-tools/photo/')).toBe('PUBLIC')
    expect(routeAccessPolicy('/account/continuation')).toBe('USER')
  })

  it('creates a guest before entering the questionnaire and never repeats creation for guests', async () => {
    const { router, ensureGuest, dispose } = setup()
    try {
      await router.push('/profile')
      expect(router.currentRoute.value.name).toBe('ProfilePage')
      expect(ensureGuest).toHaveBeenCalledTimes(1)
      await router.push('/profile/import')
      expect(ensureGuest).toHaveBeenCalledTimes(1)
    } finally { dispose() }
  })

  it('routes a failed guest initialization to a clear account error instead of entering the form', async () => {
    const { router, status, ensureGuest, dispose } = setup()
    ensureGuest.mockImplementation(async () => { status.value = 'ERROR'; throw new Error('local mode') })
    try {
      await router.push('/profile/import')
      expect(router.currentRoute.value.name).toBe('AccountPage')
      expect(router.currentRoute.value.query).toMatchObject({ reason: 'guest-unavailable', redirect: '/profile/import' })
    } finally { dispose() }
  })

  it('requires login for resumes and AI without creating a guest or replaying a business action', async () => {
    const { router, ensureGuest, dispose } = setup('GUEST')
    try {
      await router.push('/resumes/editor?resumeId=demo')
      expect(router.currentRoute.value.name).toBe('AccountPage')
      expect(router.currentRoute.value.query.redirect).toBe('/resumes/editor?resumeId=demo')
      await router.push('/ai-tools')
      expect(router.currentRoute.value.name).toBe('AccountPage')
      expect(ensureGuest).not.toHaveBeenCalled()
    } finally { dispose() }
  })

  it('preserves only a valid opaque intent when redirecting its continuation page to login', async () => {
    const { router, dispose } = setup('GUEST')
    const intentId = '11111111-1111-4111-8111-111111111111'
    try {
      await router.push({ name: 'AccountContinuationPage', query: { intentId, guestId: 'not-allowed', experience: 'not-allowed' } })
      expect(router.currentRoute.value.query).toEqual({ intentId })
      await router.push({ name: 'AccountContinuationPage', query: { intentId: ['one', 'two'] } })
      expect(router.currentRoute.value.query).toEqual({ reason: 'invalid-intent' })
    } finally { dispose() }
  })

  it('does not allow an identity query error into a restricted page', async () => {
    const { router, initialize, status, dispose } = setup('LOADING')
    initialize.mockImplementation(async () => { status.value = 'ERROR' })
    try {
      await router.push('/resumes/editor')
      expect(router.currentRoute.value.name).toBe('AccountPage')
      expect(router.currentRoute.value.query.reason).toBe('identity-unavailable')
    } finally { dispose() }
  })

  it('rejects student access to admin pages without looping through login', async () => {
    const { router, initialize, dispose } = setup('AUTHENTICATED', student)
    try {
      await router.push('/admin/users')
      expect(router.currentRoute.value.name).toBe('AccountPage')
      expect(router.currentRoute.value.query).toEqual({ reason: 'forbidden' })
      expect(initialize).toHaveBeenCalledTimes(1)
    } finally { dispose() }
  })

  it('moves away from an admin page and hides it immediately when the session is revoked', async () => {
    const { router, status, epoch, session, dispose } = setup('AUTHENTICATED', { ...student, role: 'ADMIN' })
    try {
      await router.push('/admin/users')
      expect(router.currentRoute.value.name).toBe('UserAdminPage')
      status.value = 'DISABLED'
      epoch.value += 1
      expect(canAccessRoute(router.currentRoute.value, session)).toBe(false)
      await nextTick()
      await vi.waitFor(() => expect(router.currentRoute.value.name).toBe('AccountPage'))
    } finally { dispose() }
  })

  it('leaves the guest questionnaire after logout without immediately creating another guest', async () => {
    const { router, status, epoch, ensureGuest, dispose } = setup('GUEST')
    try {
      await router.push('/profile')
      status.value = 'ANONYMOUS'
      epoch.value += 1
      await nextTick()
      await vi.waitFor(() => expect(router.currentRoute.value.name).toBe('AccountPage'))
      expect(ensureGuest).not.toHaveBeenCalled()
    } finally { dispose() }
  })

  it('leaves unknown routes on the 404 path and the photo placeholder public', async () => {
    const { router, initialize, ensureGuest, dispose } = setup()
    try {
      await router.push('/resumes/unknown-route')
      expect(router.currentRoute.value.name).toBeUndefined()
      await router.push('/ai-tools/photo')
      expect(router.currentRoute.value.name).toBe('PhotoPage')
      expect(initialize).not.toHaveBeenCalled()
      expect(ensureGuest).not.toHaveBeenCalled()
    } finally { dispose() }
  })

  it('restores only registered internal paths that the signed-in account may enter', () => {
    const { router, session, dispose } = setup('AUTHENTICATED', student)
    try {
      expect(resolveAccountRedirect(router, '/resumes/editor?resumeId=demo', session)).toBe('/resumes/editor?resumeId=demo')
      for (const invalid of ['https://evil.example', '//evil.example', '/\\evil.example', '/profile\n', '/unknown', '/account', '/admin/users', ['/profile']]) {
        expect(resolveAccountRedirect(router, invalid, session)).toBeNull()
      }
    } finally { dispose() }
  })
})
