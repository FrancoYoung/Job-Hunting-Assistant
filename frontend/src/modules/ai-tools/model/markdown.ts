/** Lightweight XSS-safe Markdown renderer for AI assistant chat turns. */
function escapeHtml(text: string): string {
  return text
    .replaceAll('&', '&amp;')
    .replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;')
    .replaceAll('"', '&quot;')
    .replaceAll("'", '&#39;')
}

function formatInline(line: string): string {
  let out = escapeHtml(line)
  out = out.replace(/`([^`\n]+)`/g, '<code>$1</code>')
  out = out.replace(/\*\*([^*\n]+)\*\*/g, '<strong>$1</strong>')
  out = out.replace(/(^|[^*])\*([^*\n]+)\*(?!\*)/g, '$1<em>$2</em>')
  return out
}

export function renderSafeMarkdown(input: string): string {
  if (!input) return ''
  const lines = input.replaceAll('\r\n', '\n').split('\n')
  const blocks: string[] = []
  let listType: 'ul' | 'ol' | null = null
  let listItems: string[] = []
  let paragraph: string[] = []

  const flushParagraph = () => {
    if (!paragraph.length) return
    blocks.push(`<p>${paragraph.map(formatInline).join('<br>')}</p>`)
    paragraph = []
  }
  const flushList = () => {
    if (!listType || !listItems.length) return
    blocks.push(`<${listType}>${listItems.map(item => `<li>${formatInline(item)}</li>`).join('')}</${listType}>`)
    listType = null
    listItems = []
  }

  for (const rawLine of lines) {
    const line = rawLine.trimEnd()
    const trimmed = line.trim()
    if (!trimmed) {
      flushParagraph()
      flushList()
      continue
    }
    const heading = /^(#{1,4})\s+(.+)$/.exec(trimmed)
    if (heading) {
      flushParagraph()
      flushList()
      const level = Math.min(4, heading[1]!.length + 2)
      blocks.push(`<h${level}>${formatInline(heading[2]!)}</h${level}>`)
      continue
    }
    const unordered = /^[-*•]\s+(.+)$/.exec(trimmed)
    if (unordered) {
      flushParagraph()
      if (listType !== 'ul') { flushList(); listType = 'ul' }
      listItems.push(unordered[1]!)
      continue
    }
    const ordered = /^\d+[.、)]\s+(.+)$/.exec(trimmed)
    if (ordered) {
      flushParagraph()
      if (listType !== 'ol') { flushList(); listType = 'ol' }
      listItems.push(ordered[1]!)
      continue
    }
    flushList()
    paragraph.push(line)
  }
  flushParagraph()
  flushList()
  return blocks.join('')
}
