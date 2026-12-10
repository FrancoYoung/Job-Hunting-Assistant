/** Lightweight segment-level diff for comparing resume text before and after AI edits. */
export interface DiffSegment {
  type: 'same' | 'del' | 'add'
  text: string
}

function tokenize(text: string): string[] {
  return text.match(/[A-Za-z0-9_+#.-]+|\s+|[\u4e00-\u9fff]|[^\s]/g) ?? []
}

export function diffResumeText(before: string, after: string): { left: DiffSegment[]; right: DiffSegment[] } {
  if (!before) return { left: [], right: after ? [{ type: 'add', text: after }] : [] }
  if (!after) return { left: [{ type: 'del', text: before }], right: [] }
  if (before === after) return { left: [{ type: 'same', text: before }], right: [{ type: 'same', text: after }] }

  const a = tokenize(before)
  const b = tokenize(after)
  // Guard quadratic memory for exceptionally long inputs.
  if (a.length * b.length > 90000) {
    return { left: [{ type: 'del', text: before }], right: [{ type: 'add', text: after }] }
  }
  const n = a.length, m = b.length
  const dp = new Int32Array((n + 1) * (m + 1))
  for (let i = n - 1; i >= 0; i--) {
    for (let j = m - 1; j >= 0; j--) {
      dp[i * (m + 1) + j] = a[i] === b[j]
        ? dp[(i + 1) * (m + 1) + (j + 1)]! + 1
        : Math.max(dp[(i + 1) * (m + 1) + j]!, dp[i * (m + 1) + (j + 1)]!)
    }
  }
  const left: DiffSegment[] = []
  const right: DiffSegment[] = []
  const push = (list: DiffSegment[], type: DiffSegment['type'], text: string) => {
    const last = list[list.length - 1]
    if (last && last.type === type) last.text += text
    else list.push({ type, text })
  }
  let i = 0, j = 0
  while (i < n && j < m) {
    if (a[i] === b[j]) {
      push(left, 'same', a[i]!)
      push(right, 'same', b[j]!)
      i++; j++
    } else if (dp[(i + 1) * (m + 1) + j]! >= dp[i * (m + 1) + (j + 1)]!) {
      push(left, 'del', a[i++]!)
    } else {
      push(right, 'add', b[j++]!)
    }
  }
  while (i < n) push(left, 'del', a[i++]!)
  while (j < m) push(right, 'add', b[j++]!)
  return { left, right }
}
