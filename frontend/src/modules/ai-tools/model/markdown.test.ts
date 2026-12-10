import { describe, expect, it } from 'vitest'
import { renderSafeMarkdown } from './markdown'
import { diffResumeText } from './textDiff'

describe('renderSafeMarkdown', () => {
  it('renders headings, bold, inline code, and lists while escaping HTML', () => {
    const html = renderSafeMarkdown([
      '## 优化建议',
      '1. 使用 **Spring Boot** 与 `Redis` 提升吞吐量',
      '2. 警惕 <script>alert(1)</script> 注入',
      '',
      '- 量化指标',
      '- 精简措辞',
    ].join('\n'))

    expect(html).toContain('<h4>优化建议</h4>')
    expect(html).toContain('<ol><li>使用 <strong>Spring Boot</strong> 与 <code>Redis</code> 提升吞吐量</li>')
    expect(html).toContain('&lt;script&gt;alert(1)&lt;/script&gt;')
    expect(html).not.toContain('<script>')
    expect(html).toContain('<ul><li>量化指标</li><li>精简措辞</li></ul>')
  })
})

describe('diffResumeText', () => {
  it('highlights removed and added segments across Chinese and English text', () => {
    const { left, right } = diffResumeText('负责后端开发，使用 Java 实现接口。', '主导核心后端开发，使用 Java 与 Redis 实现高并发接口。')
    expect(left.some(seg => seg.type === 'del' && seg.text.includes('负责'))).toBe(true)
    expect(right.some(seg => seg.type === 'add' && seg.text.includes('主导核心'))).toBe(true)
    expect(right.some(seg => seg.type === 'add' && seg.text.includes('Redis'))).toBe(true)
    expect(left.some(seg => seg.type === 'same' && seg.text.includes('Java'))).toBe(true)
  })
})
