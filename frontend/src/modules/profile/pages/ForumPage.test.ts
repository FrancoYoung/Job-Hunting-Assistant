// @vitest-environment vue-renderer
import { createRenderer, nextTick, ref } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import { afterEach, expect, it, vi } from 'vitest'
import { forum, type Post } from '../api/forum'
import ForumPage from './ForumPage.vue'

vi.mock('@/modules/account', () => ({
  useAccountSession: () => ({ epoch: ref(1), user: ref({ userId: 'student', username: '小林', role: 'STUDENT' }) }),
}))

// Use the client template and memory history so the buttons and links run their real handlers.
class TestNode {
  parent: TestNode | null = null
  children: TestNode[] = []
  props: Record<string, unknown> = {}
  style = { display: '' }
  constructor(readonly tag = '', public text = '') {}
  addEventListener() {}
}
function remove(node: TestNode) {
  if (node.parent) node.parent.children.splice(node.parent.children.indexOf(node), 1)
  node.parent = null
}
function insert(node: TestNode, parent: TestNode, anchor?: TestNode | null) {
  remove(node)
  parent.children.splice(anchor ? parent.children.indexOf(anchor) : parent.children.length, 0, node)
  node.parent = parent
}
const renderer = createRenderer<TestNode, TestNode>({
  insert, remove, createElement: tag => new TestNode(tag),
  createText: text => new TestNode('', text), createComment: () => new TestNode(),
  setText: (node, text) => { node.text = text },
  setElementText: (node, text) => { node.text = text; node.children = [] },
  patchProp: (node, key, _, value) => { node.props[key] = value },
  parentNode: node => node.parent, nextSibling: node => node.parent?.children[node.parent.children.indexOf(node) + 1] ?? null,
  insertStaticContent(html, parent, anchor) {
    const node = new TestNode('', html.replace(/<[^>]*>/g, ''))
    insert(node, parent, anchor)
    return [node, node]
  },
})
const all = (node: TestNode): TestNode[] => [node, ...node.children.flatMap(all)]
const text = (node: TestNode): string => node.text + node.children.map(text).join('')
function button(root: TestNode, label: string) {
  const found = all(root).find(n => n.tag === 'button' && (n.props['aria-label'] === label || text(n).trim() === label))
  if (!found) throw new Error('未找到按钮 ' + label)
  return found
}
async function click(root: TestNode, label: string) {
  const target = button(root, label)
  expect(target.props.disabled).toBeFalsy()
  const handler = target.props.onClick as (event: Partial<MouseEvent>) => unknown
  await handler({ stopPropagation() {}, preventDefault() {} })
  await nextTick()
}

const post: Post = {
  id: 'ea7ffe64-b34a-48a7-a4b3-7758e1302468', title: '简历里如何安排课程项目？',
  category: '简历交流', author: '小周', body: '想听听大家的建议。', createdAt: 1710000000000,
  count: 3, likes: 12, saved: false, liked: false, canDelete: false,
}
let unmount: (() => void) | undefined
afterEach(() => { unmount?.(); unmount = undefined; vi.restoreAllMocks() })
async function mount() {
  vi.spyOn(forum, 'inbox').mockResolvedValue([])
  const list = vi.spyOn(forum, 'list').mockImplementation(async (_category, _query, _page, view) =>
    [{ ...post, saved: view === 'saved' }])
  const react = vi.spyOn(forum, 'react').mockResolvedValue(undefined)
  const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/community', component: ForumPage }] })
  await router.push('/community')
  const root = new TestNode()
  const app = renderer.createApp(ForumPage).use(router)
  app.mount(root)
  unmount = () => app.unmount()
  const cards = () => all(root).filter(n => n.tag === 'article' && String(n.props.class).split(' ').includes('post-card'))
  await vi.waitFor(() => expect(cards()).toHaveLength(1))
  return { root, cards, list, react, router }
}

it('讨论卡片链接到帖子详情，切换排序保留所选分类', async () => {
  const { root, cards, list } = await mount()
  expect(list).toHaveBeenCalledWith('', '', 0, 'latest')
  const title = all(cards()[0]!).find(n => n.tag === 'a' && text(n).includes(post.title))
  expect(title?.props.href).toContain('post=' + post.id)
  expect(text(cards()[0]!)).toContain(post.author)
  expect(text(cards()[0]!)).toContain(post.body)
  await click(root, '简历交流')
  expect(list).toHaveBeenLastCalledWith('简历交流', '', 0, 'latest')
  await click(root, '热门')
  expect(list).toHaveBeenLastCalledWith('简历交流', '', 0, 'hot')
})

it('切换到我的帖子失败时不展示其他人的帖子，重试加载当前列表', async () => {
  const { cards, list, root } = await mount()
  list.mockRejectedValueOnce(new Error('暂时无法读取帖子'))
  await click(root, '我的帖子')
  expect(cards()).toHaveLength(0)
  expect(text(root)).toContain('暂时无法读取帖子')
  list.mockResolvedValueOnce([{ ...post, author: '小林' }])
  await click(root, '重新加载')
  expect(list).toHaveBeenLastCalledWith('', '', 0, 'mine')
  expect(text(cards()[0]!)).toContain('小林')
})

it('在列表直接点赞和收藏，更新计数与按钮但不跳转', async () => {
  const { cards, react, router } = await mount()
  await click(cards()[0]!, '点赞')
  expect(react).toHaveBeenLastCalledWith(post.id, 'like', true)
  expect(text(button(cards()[0]!, '取消点赞'))).toContain('13')
  await click(cards()[0]!, '收藏帖子')
  expect(react).toHaveBeenLastCalledWith(post.id, 'save', true)
  expect(button(cards()[0]!, '取消收藏')).toBeDefined()
  expect(router.currentRoute.value.query.post).toBeUndefined()
})

it('点赞被拒绝后保留原来的状态和计数，并显示失败原因', async () => {
  const { root, cards, react } = await mount()
  react.mockRejectedValueOnce(new Error('点赞失败，请稍后再试'))
  await click(cards()[0]!, '点赞')
  expect(text(root)).toContain('点赞失败，请稍后再试')
  expect(text(button(cards()[0]!, '点赞'))).toContain('12')
})

it('在我的收藏取消收藏后重新读取已收藏的帖子', async () => {
  const { root, cards, react, list } = await mount()
  await click(root, '我的收藏')
  expect(list).toHaveBeenLastCalledWith('', '', 0, 'saved')
  list.mockClear().mockResolvedValueOnce([])
  await click(cards()[0]!, '取消收藏')
  expect(react).toHaveBeenCalledWith(post.id, 'save', false)
  expect(list).toHaveBeenCalledWith('', '', 0, 'saved')
  expect(cards()).toHaveLength(0)
})

it('移动端切换到我的收藏时与侧栏同步，帖子和评论分开读取', async () => {
  const comments = vi.spyOn(forum, 'savedComments').mockResolvedValue([])
  const { root, cards, list } = await mount()
  const select = all(root).find(n => n.tag === 'select' && n.props['aria-label'] === '我的社区')!
  const change = select.props.onChange as (event: { target: { value: string } }) => void
  change({ target: { value: 'saved' } })
  await nextTick()
  expect(button(root, '我的收藏').props['aria-pressed']).toBe(true)
  expect(list).toHaveBeenLastCalledWith('', '', 0, 'saved')
  expect(comments).not.toHaveBeenCalled()
  await click(root, '评论')
  expect(comments).toHaveBeenCalledWith(0)
  expect(cards()).toHaveLength(0)
  await click(root, '帖子')
  expect(cards()).toHaveLength(1)
})
