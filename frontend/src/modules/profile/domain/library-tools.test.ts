import { describe, expect, it } from 'vitest'
import type { Experience } from '../api/types'
import { emptyProfile, newExperience } from './profile'
import {
  backupText,
  csvText,
  findDuplicates,
  orderEntries,
  parseBackup,
  planImport,
  restoreSelected,
  selectNew,
} from './library-tools'

function project(title: string, fields: Partial<Experience> = {}): Experience {
  return {
    ...newExperience('PROJECT'),
    title,
    originalText: '完成了选课服务',
    confirmed: true,
    ...fields,
  }
}

describe('经历备份', () => {
  it('只把选中的经历写入备份，不携带原件编号或识别时的其他个人资料', () => {
    const entry = project('选课系统', {
      source: { origin: 'PDF_IMPORT', importId: 'private-id', excerpt: 'private-text' },
    })
    const backup = backupText([entry])
    expect(backup).not.toContain('private-id')
    expect(backup).not.toContain('private-text')
    expect(JSON.parse(backup).basics.name).toBe('')
    expect(entry.source.importId).toBe('private-id')
  })

  it('兼容原有整份资料备份，导入时生成新编号并重新核对', () => {
    const data = emptyProfile()
    data.basics.name = '测试用户'
    data.migrationKeys = ['migration-key']
    data.experiences.push(project('选课系统'))
    const [restored] = parseBackup('\uFEFF' + JSON.stringify(data))
    expect(restored?.factId).not.toBe(data.experiences[0]?.factId)
    expect(restored?.confirmed).toBe(false)
    expect(restored?.source).toEqual({ origin: 'TEXT_IMPORT', excerpt: '完成了选课服务' })
    expect(JSON.stringify(restored)).not.toContain('测试用户')
    expect(JSON.stringify(restored)).not.toContain('migration-key')
  })

  it('不会把问答补充作为常规项目追加', () => {
    const text = backupText([
      project('问答补充：技术细节'),
      project('背景', { module: 'CUSTOM', customModule: '对话补充' }),
      project('实际项目'),
    ])
    expect(parseBackup(text).map((row) => row.title)).toEqual(['实际项目'])
  })

  it.each(['', '[]', 'null', '{"experiences":[]}'])('拒绝损坏或不完整的 JSON %s', (text) => {
    expect(() => parseBackup(text)).toThrow()
  })

  it('拒绝重复的经历编号，避免两行同时响应一个勾选框', () => {
    const row = project('选课')
    const doc = { ...emptyProfile(), experiences: [row, row] }
    expect(() => parseBackup(JSON.stringify(doc))).toThrow()
  })

  it('拒绝结束时间早于开始时间的输入', () => {
    const row = project('实习', { startDate: '2026-08', endDate: '2026-07' })
    expect(() => parseBackup(JSON.stringify({ ...emptyProfile(), experiences: [row] }))).toThrow()
  })
})

describe('导入预览与经历查重', () => {
  it('疑似重复项必须主动选择，完全重复项即使选中也不追加', () => {
    const existing = project('Java 服务')
    const copy = project(' java   服务 ')
    const similar = project('Java 服务', { originalText: '独立重构课程查询' })
    const fresh = project('新项目')
    const candidates = [copy, similar, fresh]
    const selected = selectNew([existing], candidates)
    expect([...selected]).toEqual([fresh.factId])
    const plan = planImport([existing], candidates, new Set(candidates.map((row) => row.factId)))
    expect(plan.matches.get(copy.factId)?.kind).toBe('exact')
    expect(plan.matches.get(similar.factId)?.kind).toBe('possible')
    expect(plan.accepted).toEqual([similar, fresh])
  })

  it('取消第一个副本后允许选中第二个副本', () => {
    const a = project('项目一')
    const b = project('项目一')
    expect(planImport([], [a, b], new Set([b.factId])).accepted).toEqual([b])
  })

  it('容量上限包含当前不可见的经历', () => {
    const full = Array.from({ length: 200 }, (_, i) => project('项目' + i))
    const extra = project('新条目')
    expect(selectNew(full, [extra]).size).toBe(0)
    expect(planImport(full, [extra], new Set([extra.factId])).remaining).toBe(-1)
    expect(full).toHaveLength(200)
  })

  it('优先显示完全匹配，区分不同类别的同名经历', () => {
    const first = project('系统', { originalText: '初版' })
    const second = project('系统')
    const third = project('系统')
    const unrelated = project('系统', { module: 'HONOR' })
    const result = findDuplicates([first, second, third, unrelated])
    expect(result).toHaveLength(2)
    expect(result[1]?.match.entry).toBe(second)
  })
})

describe('CSV 导出', () => {
  it('保留逗号、换行、双引号及中文编码提示', () => {
    const csv = csvText([project('组件,测试', { originalText: '第一行\n"第二行"' })])
    expect(csv.startsWith('\uFEFF')).toBe(true)
    expect(csv).toContain('"组件,测试"')
    expect(csv).toContain('"第一行\n""第二行"""')
  })

  it.each(['=1+1', '+123', '-42', '@SUM(A1)', '\t=1', '  ＝1'])('将公式样式单元格作为文本 %s', (value) => {
    expect(csvText([project(value)])).toContain('"\'' + value + '"')
  })
})

describe('排序和选择性恢复', () => {
  it('日期缺失始终放最后，不修改源列表', () => {
    const a = project('早', { startDate: '2024-01' })
    const b = project('晚', { startDate: '2026-02' })
    const c = project('无日期')
    const rows = [c, a, b]
    expect(orderEntries(rows, 'recent')).toEqual([b, a, c])
    expect(orderEntries(rows, 'oldest')).toEqual([a, b, c])
    expect(rows).toEqual([c, a, b])
  })

  it('按编号恢复同名经历，未选择的修改和新增项保持原状', () => {
    const a = project('同名')
    const b = project('同名')
    const c = project('新增')
    const oldA = { ...a, originalText: '第一版' }
    const oldB = { ...b, originalText: '另一份' }
    const result = restoreSelected([a, b, c], [oldA, oldB], new Set([a.factId]))
    expect(result).toEqual([oldA, b, c])
    expect(a.originalText).toBe('完成了选课服务')
  })

  it('只有显式选中的新增项会被移除，找回的经历追加在末尾', () => {
    const keep = project('保留')
    const recover = project('恢复')
    const remove = project('移除')
    const result = restoreSelected([keep, remove], [recover], new Set([recover.factId, remove.factId]))
    expect(result).toEqual([keep, recover])
  })
})
