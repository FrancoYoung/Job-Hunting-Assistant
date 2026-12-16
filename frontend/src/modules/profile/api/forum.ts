import { request } from '@/shared/api/http'

export const categories = ['简历交流', '面试经验', '实习校招', '求职问答'] as const
interface Entry {
  id: string
  body: string
  author: string
  createdAt: number
  canDelete: boolean
}
export interface Post extends Entry { category: string; title: string; count: number; likes: number; liked: boolean; saved: boolean }
export interface ForumComment extends Entry { likes: number; liked: boolean; saved: boolean; postId: string; postTitle: string; isReply: boolean; replyAuthor: string | null }
export interface Notice { id: string; postId: string; title: string; author: string; excerpt: string; createdAt: number; directReply: boolean; seen: boolean }
export interface Thread { post: Post; groups: { root: ForumComment; replies: ForumComment[]; total: number }[]; hasMore: boolean }

const base = '/api/profile/forum'
const json = (data: unknown) => ({
  method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(data),
})
export type Feed = 'latest' | 'hot' | 'mine' | 'saved' | 'unanswered'
export interface Activity { posts: number; comments: number; receivedLikes: number; recent: ForumComment[] }
export interface Report { id: string; postId: string; commentId: string | null; title: string; body: string; reason: string; createdAt: number }
export const forum = {
  activity: () => request<Activity>(base + '/activity'),
  seen: (ids: string[]) => request<void>(base + '/inbox', { ...json(ids), method: 'PUT' }),
  report: (id: string, commentId: string | undefined, reason: string) =>
    request<void>(base + '/' + id + '/reports', json({ commentId, reason })),
  reports: () => request<Report[]>(base + '/reports'),
  dismiss: (id: string) => request<void>(base + '/reports/' + id, { method: 'DELETE' }),
  inbox: () => request<Notice[]>(base + '/inbox'),
  list: (category: string, q: string, page: number, view: Feed = 'latest') =>
    request<Post[]>(base + '?' + new URLSearchParams({ category, q, page: String(page), view })),
  thread: (id: string, page: number, focus = '') =>
    request<Thread>(base + '/' + id + '?page=' + page + (focus ? '&focus=' + encodeURIComponent(focus) : '')),
  savedComments: (page: number) => request<ForumComment[]>(base + '/saved-comments?page=' + page),
  reactComment: (item: ForumComment, kind: 'like' | 'save', enabled: boolean) =>
    request<void>(base + '/' + item.postId + '/comments/' + item.id + '/reactions/' + kind + '?enabled=' + enabled, { method: 'PUT' }),
  publish: (data: Pick<Post, 'category' | 'title' | 'body'>) => request<string>(base, json(data)),
  comment: (id: string, body: string, replyTo?: string) =>
    request<void>(base + '/' + id + '/comments', json({ body, replyTo })),
  react: (id: string, kind: 'like' | 'save', enabled: boolean) =>
    request<void>(base + '/' + id + '/reactions/' + kind + '?enabled=' + enabled, { method: 'PUT' }),
  remove: (id: string, comment?: string) =>
    request<void>(base + '/' + id + (comment ? '/comments/' + comment : ''), { method: 'DELETE' }),
}
