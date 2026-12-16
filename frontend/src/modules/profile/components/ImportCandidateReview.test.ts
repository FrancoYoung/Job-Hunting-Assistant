// @vitest-environment vue-renderer
import { createRenderer, h, nextTick } from 'vue'
import { expect, it, vi } from 'vitest'
import ImportCandidateReview from './ImportCandidateReview.vue'
import { parseText } from '../domain/text-import'
import { emptyProfile } from '../domain/profile'

interface Node {
  type: string; text: string; props: Record<string, any>; children: Node[]; parent: Node | null
  value?: unknown; checked?: boolean; listeners: Record<string, (event: unknown) => void>
  readonly options: Node[]; readonly multiple: boolean; readonly tagName: string
  getAttribute: (name: string) => unknown
  addEventListener: (name: string, listener: (event: unknown) => void) => void
}
const node = (text = '', type = ''): Node => ({ text, type, props: {}, children: [], parent: null, listeners: {},
  get options() { return this.children.filter(child => child.type === 'option') }, get multiple() { return Boolean(this.props.multiple) },
  get tagName() { return this.type.toUpperCase() }, getAttribute(name) { return this.props[name] },
  addEventListener(name, listener) { this.listeners[name] = listener } })
const remove = (child: Node) => { if (child.parent) child.parent.children.splice(child.parent.children.indexOf(child), 1); child.parent = null }
const insert = (child: Node, parent: Node, anchor?: Node | null) => { remove(child); parent.children.splice(anchor ? parent.children.indexOf(anchor) : parent.children.length, 0, child); child.parent = parent }
const renderer = createRenderer<Node, Node>({
  insert, remove, createElement: type => node('', type), createText: text => node(text), createComment: () => node(),
  patchProp: (child, key, _, value) => { child.props[key] = value; if (key === 'value') child.value = value },
  setText: (child, text) => { child.text = text }, setElementText: (child, text) => { child.text = text; child.children = [] },
  parentNode: child => child.parent, nextSibling: child => child.parent?.children[child.parent.children.indexOf(child) + 1] ?? null,
  insertStaticContent: (content, parent, anchor) => { const child = node(content); insert(child, parent, anchor); return [child, child] },
})
const all = (root: Node): Node[] => [root, ...root.children.flatMap(all)]
const text = (root: Node): string => root.text + root.children.map(text).join('')
it('edits require renewed confirmation and emit only selected candidates with untouched source evidence', async () => {
  const preview = parseText('项目经历\n选课系统\n负责页面。\n图书平台\n负责检索。'), document = emptyProfile()
  document.experiences = [structuredClone(preview.experiences[0]!)]
  const apply = vi.fn(), root = node()
  const app = renderer.createApp({ render: () => h(ImportCandidateReview, { preview, document, busy: false, onApply: apply }) })
  app.mount(root)
  try {
    await nextTick()
    expect(text(root)).toContain('已选 1 条经历')
    expect(text(root)).toContain('内容重复')
    const confirm = all(root).filter(n => n.type === 'input' && n.props.type === 'checkbox').at(-1)!
    confirm.checked = true; confirm.listeners.change!({ target: confirm }); await nextTick()
    const titleInput = all(root).filter(n => n.type === 'input' && n.props.maxlength === '200' && n.value === '图书平台')[0]!
    titleInput.value = '图书检索平台'; titleInput.listeners.input!({ target: titleInput }); await nextTick()
    const submit = all(root).find(n => n.type === 'button' && text(n).includes('将所选内容保存为待核对'))!
    expect(submit).toBeDefined()
    submit.props.onClick(); await nextTick()
    expect(apply).toHaveBeenCalledTimes(1)
    const [review, selected, confirmed] = apply.mock.calls[0]!
    expect(confirmed).toBe(false); expect(selected.factIds).toEqual([preview.experiences[1]!.factId])
    expect(review.experiences[1]).toMatchObject({ title: '图书检索平台', source: { excerpt: '图书平台\n负责检索。' } })
    expect(preview.experiences[1]!.title).toBe('图书平台')
  } finally { app.unmount() }
})
