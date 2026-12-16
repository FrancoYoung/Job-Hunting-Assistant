import { watch, type Ref } from 'vue'
import type { RouteLocationNormalized, Router } from 'vue-router'
import type { CurrentUser, SessionStatus } from './api/types'
import { isWorkflowId } from './workflowReferences'
import { requiresFeatureLogin, useFeatureLoginPrompt } from './featureLoginPrompt'

export type RouteAccess = 'PUBLIC' | 'GUEST' | 'USER' | 'ADMIN'
type AccessRoute = Pick<RouteLocationNormalized, 'path' | 'matched' | 'fullPath' | 'query'> & { name: RouteLocationNormalized['name'] | null }
export interface AccessSession {
  status: Readonly<Ref<SessionStatus>>
  user: Readonly<Ref<CurrentUser | null>>
  epoch: Readonly<Ref<number>>
  initialize: (options?: { force?: boolean }) => Promise<void>
  ensureGuest: () => Promise<void>
}

/** A owns the entry policy; B/C/D/E keep their route definitions and resource authorization. */
export function routeAccessPolicy(path: string): RouteAccess {
  const normalized = path.toLowerCase().replace(/\/+$/, '') || '/'
  if (normalized === '/account/continuation') return 'USER'
  if (/^\/admin(?:\/|$)/.test(normalized)) return 'ADMIN'
  if (requiresFeatureLogin(normalized)) return 'USER'
  if (/^\/jobs(?:\/|$)/.test(normalized)) return 'GUEST'
  return 'PUBLIC'
}

function isNotFound(route: AccessRoute): boolean {
  return !route.matched.length || route.matched.some((record) => record.path.includes(':pathMatch'))
}

export function canAccessRoute(route: AccessRoute, session: Pick<AccessSession, 'status' | 'user'>): boolean {
  if (isNotFound(route)) return true
  const access = routeAccessPolicy(route.path)
  if (access === 'PUBLIC') return true
  const authenticated = session.status.value === 'AUTHENTICATED' && Boolean(session.user.value)
  if (access === 'ADMIN') return authenticated && session.user.value?.role === 'ADMIN'
  if (access === 'USER') return authenticated
  // Job browsing remains available when the optional guest session cannot be created.
  // Private routes still require a confirmed user identity.
  return authenticated || session.status.value === 'GUEST' || (access === 'GUEST' && session.status.value === 'ERROR')
}

/** Returns only a registered internal destination that the confirmed account may enter. */
export function resolveAccountRedirect(router: Router, value: unknown, session: Pick<AccessSession, 'status' | 'user'>): string | null {
  if (typeof value !== 'string' || !/^\/(?!\/)/.test(value) || /[\\\u0000-\u001f\u007f]/.test(value)) return null
  const destination = router.resolve(value)
  if (!destination.name || destination.name === 'AccountPage' || isNotFound(destination) || !canAccessRoute(destination, session)) return null
  return destination.fullPath
}

/** Keep the current business page when opening login from the global header. */
export function accountEntryLocation(route: Pick<RouteLocationNormalized, 'path' | 'fullPath' | 'query'>) {
  if (route.path === '/account') return { name: 'AccountPage', query: route.query }
  if (route.path === '/account/continuation' && isWorkflowId(route.query.intentId))
    return { name: 'AccountPage', query: { intentId: route.query.intentId } }
  return { name: 'AccountPage', query: route.path === '/' || /^\/(?:journey|applications|community|profile|jobs|resumes|ai-tools)(?:\/|$)/.test(route.path) ? { redirect: route.fullPath } : {} }
}

function accountDestination(route: AccessRoute, reason?: string, preserveDestination = true) {
  if (route.name === 'AccountContinuationPage' && route.query.intentId !== undefined) {
    const valid = isWorkflowId(route.query.intentId)
    return { name: 'AccountPage', query: { ...(valid && preserveDestination ? { intentId: route.query.intentId } : {}),
      ...(!valid ? { reason: 'invalid-intent' } : reason ? { reason } : {}) }, replace: true }
  }
  return {
    name: 'AccountPage',
    query: { ...(preserveDestination && route.name ? { redirect: route.fullPath } : {}), ...(reason ? { reason } : {}) },
    replace: true,
  }
}

export function installAccountRouteGuards(router: Router, session: AccessSession, prompt = useFeatureLoginPrompt()): () => void {
  const removeGuard = router.beforeEach(async (to, from) => {
    if (isNotFound(to) || routeAccessPolicy(to.path) === 'PUBLIC') return true
    await session.initialize()
    if (canAccessRoute(to, session)) return true
    if ((session.status.value === 'ERROR' || session.status.value === 'LOADING') && routeAccessPolicy(to.path) !== 'GUEST') return accountDestination(to, 'identity-unavailable')
    if (session.status.value === 'DISABLED') return accountDestination(to, 'account-restricted', false)
    const policy = routeAccessPolicy(to.path)
    if (policy === 'ADMIN' && session.status.value === 'AUTHENTICATED') return accountDestination(to, 'forbidden', false)
    if (policy === 'USER' && requiresFeatureLogin(to.path)) {
      prompt.open(to.fullPath)
      if (from.name && canAccessRoute(from, session)) return false
      return { path: '/jobs', replace: true }
    }
    if (policy === 'GUEST' && session.status.value === 'ANONYMOUS') {
      try { await session.ensureGuest() }
      catch { return true }
      return canAccessRoute(to, session) ? true : accountDestination(to, 'guest-unavailable')
    }
    return accountDestination(to)
  })

  const stopWatch = watch([session.status, session.user, session.epoch], () => {
    // A pending identity query hides the view; only its confirmed result triggers navigation.
    if (session.status.value === 'LOADING') return
    const current = router.currentRoute.value
    if (canAccessRoute(current, session)) return
    if (requiresFeatureLogin(current.path) && !['ERROR', 'DISABLED'].includes(session.status.value)) {
      prompt.open(current.fullPath)
      void router.replace('/jobs').catch(() => {})
      return
    }
    const forbidden = routeAccessPolicy(current.path) === 'ADMIN' && session.status.value === 'AUTHENTICATED'
    void router.replace(accountDestination(current, forbidden ? 'forbidden' : undefined, !forbidden)).catch(() => {})
  })
  return () => { removeGuard(); stopWatch() }
}
