import { nextTick, ref } from 'vue'
import { createMemoryHistory, createRouter, type RouteRecordRaw } from 'vue-router'
import { describe, expect, it, vi } from 'vitest'
import type { CurrentUser, SessionStatus } from './api/types'
import { accountEntryLocation, canAccessRoute, installAccountRouteGuards, resolveAccountRedirect, routeAccessPolicy, type AccessSession } from './routeAccessPolicy'
import { createFeatureLoginPrompt } from './featureLoginPrompt'

const student: CurrentUser = { userId: 'student-demo', username: 'student_1', role: 'STUDENT' }
const component = { template: '<div />' }
const routes: RouteRecordRaw[] = [
  { path: '/', name: 'HomePage', component },
  { path: '/journey', name: 'JourneyPage', component },
  { path: '/jobs', name: 'JobsPage', component },
  { path: '/account', name: 'AccountPage', component },
  { path: '/account/continuation', name: 'AccountContinuationPage', component },
  { path: '/applications', name: 'ApplicationsPage', component },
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
  const prompt = createFeatureLoginPrompt()
  const dispose = installAccountRouteGuards(router, session, prompt)
  return { router, status, user, epoch, initialize, ensureGuest, session, prompt, dispose }
}

describe('account route policy', () => {
  it('the header preserves business query parameters and never creates an account redirect loop', () => {
    const { router, dispose } = setup()
    try {
      expect(accountEntryLocation(router.resolve('/jobs/jd?targetId=test#details'))).toEqual({ name: 'AccountPage', query: { redirect: '/jobs/jd?targetId=test#details' } })
      expect(accountEntryLocation(router.resolve('/account?redirect=/jobs/jd'))).toEqual({ name: 'AccountPage', query: { redirect: '/jobs/jd' } })
      expect(accountEntryLocation(router.resolve('/account'))).toEqual({ name: 'AccountPage', query: {} })
      expect(accountEntryLocation(router.resolve('/journey'))).toEqual({ name: 'AccountPage', query: { redirect: '/journey' } })
      expect(accountEntryLocation(router.resolve('/'))).toEqual({ name: 'AccountPage', query: { redirect: '/' } })
    } finally { dispose() }
  })
  it('requires login for experiences, resumes and all AI tools while jobs remain available to guests', () => {
    expect(routeAccessPolicy('/applications')).toBe('USER')
    expect(routeAccessPolicy('/community')).toBe('USER')
    expect(routeAccessPolicy('/profile/import')).toBe('USER')
    expect(routeAccessPolicy('/jobs/jd')).toBe('GUEST')
    expect(routeAccessPolicy('/resumes/editor')).toBe('USER')
    expect(routeAccessPolicy('/ai-tools')).toBe('USER')
    expect(routeAccessPolicy('/admin/jobs')).toBe('ADMIN')
    expect(routeAccessPolicy('/Admin/Users')).toBe('ADMIN')
    expect(routeAccessPolicy('/ai-tools/photo/')).toBe('USER')
    expect(routeAccessPolicy('/account/continuation')).toBe('USER')
  })

  it('creates a guest before browsing jobs and never repeats creation for guests', async () => {
    const { router, ensureGuest, dispose } = setup()
    try {
      await router.push('/jobs')
      expect(router.currentRoute.value.name).toBe('JobsPage')
      expect(ensureGuest).toHaveBeenCalledTimes(1)
      await router.push('/jobs/jd')
      expect(ensureGuest).toHaveBeenCalledTimes(1)
    } finally { dispose() }
  })

  it('keeps job browsing available when guest initialization is unavailable', async () => {
    const { router, status, ensureGuest, dispose } = setup()
    ensureGuest.mockImplementation(async () => { status.value = 'ERROR'; throw new Error('local mode') })
    try {
      await router.push('/jobs')
      expect(router.currentRoute.value.name).toBe('JobsPage')
      expect(router.currentRoute.value.query).toEqual({})
    } finally { dispose() }
  })

  it('prompts on protected entries including case-insensitive route matches, keeps the current page and preserves the selected destination', async () => {
    const { router, ensureGuest, prompt, session, dispose } = setup('GUEST')
    try {
      await router.push('/jobs/jd?keyword=test')
      for (const path of ['/profile', '/resumes/editor?resumeId=demo', '/ai-tools', '/applications?targetId=demo', '/Applications']) {
        await router.push(path)
        expect(router.currentRoute.value.fullPath).toBe('/jobs/jd?keyword=test')
        expect(prompt.destination.value).toBe(path)
        expect(canAccessRoute(router.resolve(path), session)).toBe(false)
        prompt.close()
        expect(prompt.destination.value).toBeNull()
      }
      expect(ensureGuest).not.toHaveBeenCalled()
    } finally { dispose() }
  })

  it('keeps the market homepage and journey public for both signed-out and signed-in visitors', async () => {
    for (const authenticated of [false, true]) {
      const { router, prompt, initialize, ensureGuest, dispose } = setup(authenticated ? 'AUTHENTICATED' : 'ANONYMOUS', authenticated ? student : null)
      try {
        await router.push('/')
        expect(router.currentRoute.value.name).toBe('HomePage')
        await router.push('/journey')
        expect(router.currentRoute.value.name).toBe('JourneyPage')
        expect(initialize).not.toHaveBeenCalled()
        expect(ensureGuest).not.toHaveBeenCalled()
        expect(prompt.destination.value).toBeNull()
      } finally { dispose() }
    }
  })

  it('protects a direct experience URL and returns to the selected feature after explicit login', async () => {
    const { router, status, user, prompt, session, dispose } = setup()
    try {
      await router.push('/profile/import?source=test')
      expect(router.currentRoute.value.name).toBe('JobsPage')
      expect(prompt.destination.value).toBe('/profile/import?source=test')
      const destination = prompt.destination.value
      prompt.close()
      await router.push({ name: 'AccountPage', query: { redirect: destination } })
      status.value = 'AUTHENTICATED'; user.value = student
      const redirect = resolveAccountRedirect(router, router.currentRoute.value.query.redirect, session)
      expect(redirect).toBe('/profile/import?source=test')
      await router.replace(redirect!)
      expect(router.currentRoute.value.name).toBe('PdfImportPage')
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

  it('hides an open private page on session loss and returns to jobs with a login prompt', async () => {
    const { router, status, user, epoch, session, prompt, dispose } = setup('AUTHENTICATED', student)
    try {
      await router.push('/profile')
      status.value = 'ANONYMOUS'
      user.value = null
      epoch.value += 1
      expect(canAccessRoute(router.currentRoute.value, session)).toBe(false)
      await nextTick()
      await vi.waitFor(() => expect(router.currentRoute.value.name).toBe('JobsPage'))
      expect(prompt.destination.value).toBe('/profile')
    } finally { dispose() }
  })

  it('leaves unknown routes on the 404 path and requires login for photo tools', async () => {
    const { router, initialize, prompt, dispose } = setup()
    try {
      await router.push('/resumes/unknown-route')
      expect(router.currentRoute.value.name).toBeUndefined()
      expect(prompt.destination.value).toBeNull()
      await router.push('/ai-tools/photo')
      expect(router.currentRoute.value.name).toBe('JobsPage')
      expect(prompt.destination.value).toBe('/ai-tools/photo')
      expect(initialize).toHaveBeenCalled()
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
