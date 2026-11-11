import { describe, expect, it } from 'vitest'
import { groupConversations } from './workspace'
import type { ConversationSummary } from '../api/copilot'
import type { ResumeSummary } from '@/modules/resume'
const resume = (id: string, name = '同名简历'): ResumeSummary => ({ id, name, currentVersionId: `v-${id}`, revision: 1, updatedAt: '', storageMode: 'MYSQL' })
const conversation = (id: string, resumeId: string | null, title = '项目润色'): ConversationSummary => ({ id, resumeId, versionId: 'v1', title, state: 'OPEN', source: resumeId ? 'MODULE_SNAPSHOT' : 'LOCAL_USER_SUPPLIED', createdAt: id, expiresAt: '' })
describe('以简历为单位组织会话', () => {
  it('同名简历仍按稳定 ID 分开，旧版本会话保留在原简历下', () => {
    const groups = groupConversations([resume('r1'), resume('r2')], [conversation('c1', 'r1'), { ...conversation('c2', 'r1'), versionId: 'old' }, conversation('c3', 'r2')])
    expect(groups.map(g => g.conversations.map(c => c.id))).toEqual([['c2', 'c1'], ['c3']])
  })
  it('删除的简历和独立资料记录可回看，但不能冒充现有简历开启会话', () => {
    const groups = groupConversations([resume('r1')], [conversation('c1', 'deleted'), conversation('c2', null)])
    expect(groups.find(g => g.id === 'deleted')?.available).toBe(false)
    expect(groups.find(g => g.id === '__independent__')?.conversations[0]?.resumeId).toBeNull()
  })
  it('搜索会话标题或简历名称，保持原始列表与会话顺序不变', () => {
    const list = [conversation('c1', 'r1', '英文翻译'), conversation('c2', 'r1')]
    expect(groupConversations([resume('r1', '前端实习')], list, '英文')[0]?.conversations.map(c => c.id)).toEqual(['c1'])
    expect(groupConversations([resume('r1', '前端实习')], list, '前端')[0]?.conversations).toHaveLength(2)
    expect(list.map(c => c.id)).toEqual(['c1', 'c2'])
  })
})
