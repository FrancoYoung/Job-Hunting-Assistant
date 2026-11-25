import { createRenderer } from 'vue'

export interface TestNode {
  text: string
  parent: TestNode | null
  children: TestNode[]
  type: string
  props: Record<string, unknown>
  listeners: Record<string, () => void>
  checked?: boolean
  value?: unknown
  addEventListener(name: string, listener: () => void): void
}
export const node = (text = '', type = ''): TestNode => ({
  text, type, parent: null, children: [], props: {}, listeners: {},
  addEventListener(name, listener) { this.listeners[name] = listener },
})
function remove(child: TestNode) {
  if (child.parent) child.parent.children.splice(child.parent.children.indexOf(child), 1)
  child.parent = null
}
function insert(child: TestNode, parent: TestNode, anchor?: TestNode | null) {
  remove(child)
  parent.children.splice(anchor ? parent.children.indexOf(anchor) : parent.children.length, 0, child)
  child.parent = parent
}
export const renderer = createRenderer<TestNode, TestNode>({
  insert, remove, createElement: type => node('', type), createText: node, createComment: () => node(),
  patchProp(child, key, _, value) {
    child.props[key] = value
    if (key === 'value') child.value = value
  }, parentNode: child => child.parent,
  nextSibling: child => child.parent?.children[child.parent.children.indexOf(child) + 1] ?? null,
  setText: (child, text) => { child.text = text },
  setElementText: (child, text) => { child.text = text; child.children = [] },
  insertStaticContent(content, parent, anchor) { const child = node(content); insert(child, parent, anchor); return [child, child] },
})
export const renderedText = (root: TestNode): string => root.text + root.children.map(renderedText).join('')
