interface RouteContext { name?: unknown; path?: string; query?: Record<string, unknown> }

/** A's current conflict link has no parameters; carry only its exact, validated intent reference. */
export function profileContinuationRedirect(destination: RouteContext, previous: RouteContext) {
  if (destination.name !== 'ProfilePage' && destination.path !== '/profile') return
  if (previous.name !== 'AccountContinuationPage') return
  const intentId = previous.query?.intentId
  if (typeof intentId !== 'string' || !/^[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}$/i.test(intentId)) return
  return { name: 'ProfileContinuationPage', query: { intentId }, replace: true }
}
