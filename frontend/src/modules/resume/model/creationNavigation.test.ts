import { createMemoryHistory, createRouter } from 'vue-router'
import { describe, expect, it } from 'vitest'
import { resumeCreationNavigation } from './creationNavigation'

async function navigation(path = '/resumes') {
  const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/resumes', component: {} }] })
  await router.push(path)
  return { router, ...resumeCreationNavigation(router) }
}
describe('resume creation navigation', () => {
  it('closes creation when My resumes removes the query, including repeated switches', async () => {
    const state = await navigation()
    for (let i = 0; i < 2; i++) {
      expect(state.creating.value).toBe(false)
      await state.router.push('/resumes?new=1')
      expect(state.creating.value).toBe(true)
      await state.router.push('/resumes')
      expect(state.creating.value).toBe(false)
    }
  })
  it('uses the same URL state for the header button, collapse, and history', async () => {
    const state = await navigation()
    await state.open()
    expect(state.router.currentRoute.value.fullPath).toBe('/resumes?new=1')
    expect(state.creating.value).toBe(true)
    await state.close()
    expect(state.creating.value).toBe(false)
    const back = new Promise<void>(resolve => { const stop = state.router.afterEach(() => { stop(); resolve() }) })
    state.router.back(); await back
    expect(state.creating.value).toBe(true)
    const forward = new Promise<void>(resolve => { const stop = state.router.afterEach(() => { stop(); resolve() }) })
    state.router.forward(); await forward
    expect(state.creating.value).toBe(false)
  })
  it('opens direct creation links and preserves a supplied job target', async () => {
    const state = await navigation('/resumes?targetId=fictional-target&new=1')
    expect(state.creating.value).toBe(true)
    await state.close()
    expect(state.creating.value).toBe(false)
    await state.router.push('/resumes?targetId=fictional-target')
    await state.open()
    expect(state.router.currentRoute.value.query.targetId).toBe('fictional-target')
    expect(state.creating.value).toBe(true)
  })
})
