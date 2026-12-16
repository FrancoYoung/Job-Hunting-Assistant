import { expect, it, vi } from 'vitest'
import { request } from '@/shared/api/http'
import { forum } from './forum'

vi.mock('@/shared/api/http', () => ({ request: vi.fn() }))

it('keeps search and category separate', async () => {
  await forum.list('求职问答', 'C++ & AI?', 2)
  const url = new URL(vi.mocked(request).mock.lastCall![0], 'https://example.test')
  expect(Object.fromEntries(url.searchParams)).toEqual({ category: '求职问答', q: 'C++ & AI?', page: '2', view: 'latest' })
})

it('leaves authorship to the session and deletes only the selected comment', async () => {
  await forum.comment('post', '好建议', 'parent')
  expect(request).toHaveBeenLastCalledWith('/api/profile/forum/post/comments', expect.objectContaining({
    method: 'POST', body: JSON.stringify({ body: '好建议', replyTo: 'parent' }),
  }))
  await forum.remove('post', 'parent')
  expect(request).toHaveBeenLastCalledWith('/api/profile/forum/post/comments/parent', { method: 'DELETE' })
})

it('sets reactions explicitly so retries cannot toggle them twice', async () => {
  await forum.react('post', 'save', true)
  expect(request).toHaveBeenLastCalledWith('/api/profile/forum/post/reactions/save?enabled=true', { method: 'PUT' })
  await forum.react('post', 'like', false)
  expect(request).toHaveBeenLastCalledWith('/api/profile/forum/post/reactions/like?enabled=false', { method: 'PUT' })
})


it('links a saved reply to its discussion and scopes actions to the comment', async () => {
  const item = { postId: 'topic', id: 'reply' } as import('./forum').ForumComment
  await forum.reactComment(item, 'save', true)
  expect(request).toHaveBeenLastCalledWith('/api/profile/forum/topic/comments/reply/reactions/save?enabled=true', { method: 'PUT' })
  await forum.thread('topic', 0, 'reply')
  expect(request).toHaveBeenLastCalledWith('/api/profile/forum/topic?page=0&focus=reply')
})


it('records only the displayed notices and keeps reports scoped to the selected comment', async () => {
  await forum.seen(['notice'])
  expect(request).toHaveBeenLastCalledWith('/api/profile/forum/inbox', expect.objectContaining({
    method: 'PUT', body: JSON.stringify(['notice']),
  }))
  await forum.report('topic', 'reply', '广告')
  expect(request).toHaveBeenLastCalledWith('/api/profile/forum/topic/reports', expect.objectContaining({
    method: 'POST', body: JSON.stringify({ commentId: 'reply', reason: '广告' }),
  }))
})
